<script setup>
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'
import { copyText, formatDuration, prettyJson, scoreText, truncate } from '../utils/format.js'
import { notify } from '../utils/toast.js'

const props = defineProps({
  trace: { type: Object, default: null }
})

const request = computed(() => props.trace?.request || null)
const retrieval = computed(() => props.trace?.retrieval || null)
const prompt = computed(() => props.trace?.prompt || null)
const generation = computed(() => props.trace?.generation || null)

const requestRows = computed(() => {
  const r = request.value
  if (!r) return []
  return [
    { label: '问题', value: r.question, wide: true },
    { label: '检索范围 accessScope', value: r.accessScope },
    { label: '历史条数', value: r.historyCount },
    { label: '向量召回 denseTopK', value: r.denseTopK },
    { label: '相似度阈值 similarityThreshold', value: r.similarityThreshold },
    { label: '关键词召回 keywordTopK', value: r.keywordTopK },
    { label: 'RRF 常数 rrfK', value: r.rrfK },
    { label: '粗召回保留 candidateTopK', value: r.candidateTopK },
    { label: 'rerank 取回 rerankTopN', value: r.rerankTopN },
    { label: 'rerank 最低分 rerankMinScore', value: r.rerankMinScore },
    { label: '上下文 token 上限', value: r.contextMaxTokens },
    { label: '上下文切片上限', value: r.contextMaxChunks }
  ]
})

function rankText(value) {
  const n = Number(value)
  if (!Number.isFinite(n) || n <= 0) return '未命中'
  return `#${n}`
}

function showValue(value) {
  if (value === null || value === undefined || value === '') return '—'
  return value
}

async function copyTrace() {
  try {
    await copyText(prettyJson(props.trace))
    notify('已复制 debug JSON', 'success')
  } catch {
    notify('复制失败', 'error')
  }
}
</script>

<template>
  <div v-if="trace" class="debug-panel">
    <div class="debug-toolbar">
      <span class="debug-title">完整请求数据链路</span>
      <button class="btn btn-sm" type="button" @click="copyTrace">
        <AppIcon name="copy" :size="14" /> 复制 JSON
      </button>
    </div>

    <!-- 1. 请求参数 -->
    <section class="trace-card">
      <header class="trace-card-header">
        <span class="step-no">1</span>
        <h4>请求参数</h4>
      </header>
      <div v-if="request" class="req-grid">
        <div v-for="row in requestRows" :key="row.label" class="req-item" :class="{ wide: row.wide }">
          <span class="req-label">{{ row.label }}</span>
          <span class="req-value">{{ showValue(row.value) }}</span>
        </div>
      </div>
      <div v-else class="muted">无请求参数</div>
    </section>

    <!-- 2. 检索链路 -->
    <section class="trace-card">
      <header class="trace-card-header">
        <span class="step-no">2</span>
        <h4>混合检索与重排</h4>
        <span v-if="retrieval" class="trace-elapsed">{{ formatDuration(retrieval.elapsedMs) }}</span>
      </header>

      <template v-if="retrieval">
        <div v-if="retrieval.skipReason" class="skip-banner">
          <strong>检索跳过/降级：</strong>{{ retrieval.skipReason }}
        </div>
        <div v-if="retrieval.keywordDegraded" class="warn-banner">
          <strong>关键词召回降级：</strong>{{ retrieval.keywordError || '已降级为仅向量检索' }}
        </div>

        <div class="count-row">
          <div class="count-chip"><span>向量</span><strong>{{ retrieval.denseCandidates?.length || 0 }}</strong></div>
          <div class="count-chip"><span>关键词</span><strong>{{ retrieval.keywordCandidates?.length || 0 }}</strong></div>
          <div class="count-chip"><span>RRF 融合</span><strong>{{ retrieval.fusedCandidates?.length || 0 }}</strong></div>
          <div class="count-chip"><span>Rerank</span><strong>{{ retrieval.rerankCandidates?.length || 0 }}</strong></div>
          <div class="count-chip"><span>精排保留</span><strong>{{ retrieval.finalCandidates?.length || 0 }}</strong></div>
          <div class="count-chip"><span>进入上下文</span><strong>{{ retrieval.contextCandidates?.length || 0 }}</strong></div>
        </div>

        <!-- dense -->
        <details class="trace-details" open>
          <summary>向量召回 <em>{{ retrieval.denseCandidates?.length || 0 }}</em></summary>
          <div v-if="!retrieval.denseCandidates?.length" class="none-text">无向量召回结果</div>
          <div v-for="(item, idx) in retrieval.denseCandidates" :key="`d-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score">score {{ scoreText(item.score) }}</span>
              <span class="cand-id">doc {{ item.documentId }} / v{{ item.versionId }} / chunk {{ item.chunkIndex }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 260) }}</div>
          </div>
        </details>

        <!-- keyword -->
        <details class="trace-details">
          <summary>
            关键词召回 <em>{{ retrieval.keywordCandidates?.length || 0 }}</em>
            <span v-if="retrieval.keywordDegraded" class="mini-badge warn">已降级</span>
          </summary>
          <div v-if="retrieval.keywordError" class="error-inline">{{ retrieval.keywordError }}</div>
          <div v-if="!retrieval.keywordCandidates?.length" class="none-text">无关键词召回结果</div>
          <div v-for="(item, idx) in retrieval.keywordCandidates" :key="`k-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score">kw_score {{ scoreText(item.score) }}</span>
              <span class="cand-id">doc {{ item.documentId }} / v{{ item.versionId }} / chunk {{ item.chunkIndex }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 260) }}</div>
          </div>
        </details>

        <!-- fused -->
        <details class="trace-details">
          <summary>RRF 融合排序 <em>{{ retrieval.fusedCandidates?.length || 0 }}</em></summary>
          <div v-if="!retrieval.fusedCandidates?.length" class="none-text">无融合结果</div>
          <div v-for="(item, idx) in retrieval.fusedCandidates" :key="`f-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score strong">RRF {{ scoreText(item.fusionScore) }}</span>
              <span class="cand-id">向量 {{ rankText(item.denseRank) }} · 关键词 {{ rankText(item.keywordRank) }} · 粗排 #{{ item.coarseRank }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 220) }}</div>
          </div>
        </details>

        <!-- rerank candidates -->
        <details class="trace-details">
          <summary>Rerank 精排明细 <em>{{ retrieval.rerankCandidates?.length || 0 }}</em></summary>
          <div v-if="!retrieval.rerankCandidates?.length" class="none-text">无 rerank 明细（可能未进入精排）</div>
          <div v-for="(item, idx) in retrieval.rerankCandidates" :key="`r-${item.chunkId}-${idx}`" class="cand" :class="{ dropped: item.kept === false }">
            <div class="cand-head">
              <span class="cand-rank">精排 {{ item.rerankOrder || idx + 1 }}</span>
              <span class="cand-score strong">rerank {{ scoreText(item.rerankScore) }}</span>
              <span class="cand-id">粗排 #{{ item.coarseRank }} · doc {{ item.documentId }} / chunk {{ item.chunkIndex }}</span>
              <span v-if="item.kept" class="mini-badge ok">保留</span>
              <span v-else class="mini-badge drop">丢弃{{ item.dropReason ? ` · ${item.dropReason}` : '' }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 220) }}</div>
          </div>
        </details>

        <!-- final -->
        <details class="trace-details" open>
          <summary>最终保留（阈值过滤后） <em>{{ retrieval.finalCandidates?.length || 0 }}</em></summary>
          <div v-if="!retrieval.finalCandidates?.length" class="none-text">没有通过最低分阈值的切片</div>
          <div v-for="(item, idx) in retrieval.finalCandidates" :key="`fin-${item.chunkId}-${idx}`" class="cand kept">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score strong">rerank {{ scoreText(item.rerankScore) }}</span>
              <span class="cand-id">粗排 #{{ item.coarseRank }} · doc {{ item.documentId }} / chunk {{ item.chunkIndex }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 240) }}</div>
          </div>
        </details>

        <!-- context -->
        <details class="trace-details">
          <summary>上下文组装结果 <em>{{ retrieval.contextCandidates?.length || 0 }}</em></summary>
          <div v-if="!retrieval.contextCandidates?.length" class="none-text">无上下文切片</div>
          <div v-for="(item, idx) in retrieval.contextCandidates" :key="`ctx-${item.chunkId}-${idx}`" class="cand kept">
            <div class="cand-head">
              <span class="cand-rank">引用 [{{ item.citationIndex }}]</span>
              <span class="cand-id">{{ item.documentTitle }} v{{ item.versionNo }} · chunk {{ item.chunkIndex }}</span>
              <span class="cand-score">召回 {{ scoreText(item.retrievalScore) }} / 精排 {{ scoreText(item.rerankScore) }}</span>
            </div>
            <div class="cand-heading">{{ item.headingPath || '（无标题章节）' }}</div>
            <div class="cand-text" :title="item.text">{{ truncate(item.text, 280) }}</div>
          </div>
        </details>
      </template>
      <div v-else class="muted">无检索链路数据</div>
    </section>

    <!-- 3. prompt -->
    <section class="trace-card">
      <header class="trace-card-header">
        <span class="step-no">3</span>
        <h4>Prompt 组装</h4>
      </header>
      <template v-if="prompt">
        <div class="count-row">
          <div class="count-chip"><span>上下文 token</span><strong>{{ prompt.contextTokens ?? 0 }}</strong></div>
          <div class="count-chip"><span>引用数</span><strong>{{ prompt.citationCount ?? 0 }}</strong></div>
          <div class="count-chip"><span>历史条数</span><strong>{{ prompt.historyCount ?? 0 }}</strong></div>
        </div>
        <details class="prompt-details" open>
          <summary>systemPrompt</summary>
          <pre class="code-block">{{ prompt.systemPrompt || '—' }}</pre>
        </details>
        <details class="prompt-details" open>
          <summary>userPrompt</summary>
          <pre class="code-block">{{ prompt.userPrompt || '—' }}</pre>
        </details>
        <details class="prompt-details">
          <summary>contextText（注入的检索资料）</summary>
          <pre class="code-block">{{ prompt.contextText || '—' }}</pre>
        </details>
        <details v-if="prompt.historyText" class="prompt-details">
          <summary>historyText（短期记忆）</summary>
          <pre class="code-block">{{ prompt.historyText }}</pre>
        </details>
      </template>
      <div v-else class="muted">无 prompt 数据</div>
    </section>

    <!-- 4. generation -->
    <section class="trace-card">
      <header class="trace-card-header">
        <span class="step-no">4</span>
        <h4>模型生成</h4>
      </header>
      <div v-if="generation" class="gen-grid">
        <div class="gen-item"><span>模型</span><strong>{{ generation.model || '—' }}</strong></div>
        <div class="gen-item"><span>是否回答</span><strong>{{ generation.answered ? '是' : '否（兜底话术）' }}</strong></div>
        <div class="gen-item"><span>prompt tokens</span><strong>{{ generation.promptTokens }}</strong></div>
        <div class="gen-item"><span>completion tokens</span><strong>{{ generation.completionTokens }}</strong></div>
        <div class="gen-item"><span>总 tokens</span><strong>{{ generation.totalTokens }}</strong></div>
        <div class="gen-item"><span>生成耗时</span><strong>{{ formatDuration(generation.latencyMs) }}</strong></div>
      </div>
      <div v-else class="muted">无生成数据</div>
    </section>
  </div>
  <div v-else class="empty-state">
    <strong>暂无调试链路</strong>
    请在会话中开启 Debug 模式（仅管理员）后重新提问。
  </div>
</template>

<style scoped>
.debug-panel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.debug-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.debug-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--text-soft);
}
.trace-card {
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  padding: 14px 16px;
}
.trace-card-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.trace-card-header h4 {
  font-size: 14px;
  font-weight: 700;
}
.step-no {
  width: 22px;
  height: 22px;
  border-radius: 7px;
  background: var(--primary-soft);
  color: var(--primary-ink);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 800;
  flex: none;
}
.trace-elapsed {
  margin-left: auto;
  font-size: 12px;
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}
.req-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 12px;
}
.req-item {
  display: flex;
  flex-direction: column;
  gap: 1px;
  padding: 6px 8px;
  border-radius: 8px;
  background: var(--surface-muted);
  min-width: 0;
}
.req-item.wide {
  grid-column: 1 / -1;
}
.req-label {
  font-size: 11px;
  color: var(--text-muted);
}
.req-value {
  font-size: 12.5px;
  font-weight: 600;
  word-break: break-word;
}
.skip-banner,
.warn-banner {
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 12px;
  margin-bottom: 10px;
  word-break: break-word;
}
.skip-banner {
  background: var(--warning-soft);
  color: #92400e;
}
.warn-banner {
  background: var(--danger-soft);
  color: #991b1b;
}
.count-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.count-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 9px;
  border-radius: 8px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  font-size: 12px;
  color: var(--text-soft);
}
.count-chip strong {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.trace-details,
.prompt-details {
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 8px 10px;
  margin-bottom: 8px;
  background: #fcfdff;
}
.trace-details > summary,
.prompt-details > summary {
  cursor: pointer;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--text-soft);
  user-select: none;
  display: flex;
  align-items: center;
  gap: 6px;
}
.trace-details > summary em {
  font-style: normal;
  font-size: 11px;
  padding: 0 6px;
  border-radius: 999px;
  background: #e2e8f0;
  color: #475569;
  font-variant-numeric: tabular-nums;
}
.prompt-details[open] > summary,
.trace-details[open] > summary {
  margin-bottom: 8px;
}
.none-text {
  font-size: 12px;
  color: var(--text-muted);
  padding: 6px 2px;
}
.error-inline {
  font-size: 12px;
  color: var(--danger);
  margin-bottom: 6px;
  word-break: break-word;
}
.cand {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--surface);
  margin-bottom: 6px;
}
.cand:last-child {
  margin-bottom: 0;
}
.cand.dropped {
  opacity: 0.72;
  background: #fafafa;
}
.cand.kept {
  border-left: 3px solid var(--primary);
}
.cand-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 11.5px;
}
.cand-rank {
  font-weight: 800;
  color: var(--text);
}
.cand-score {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 6px;
  background: #eff6ff;
  color: #1d4ed8;
}
.cand-score.strong {
  background: var(--primary-soft);
  color: var(--primary-ink);
}
.cand-id {
  color: var(--text-muted);
  font-size: 11px;
}
.cand-heading {
  font-size: 11.5px;
  color: var(--text-soft);
  margin-top: 4px;
  font-weight: 600;
}
.cand-text {
  font-size: 12px;
  color: var(--text-soft);
  line-height: 1.55;
  margin-top: 4px;
  white-space: pre-wrap;
  word-break: break-word;
}
.mini-badge {
  font-size: 10.5px;
  padding: 1px 6px;
  border-radius: 999px;
  font-weight: 700;
}
.mini-badge.ok {
  background: var(--success-soft);
  color: #166534;
}
.mini-badge.drop {
  background: #fee2e2;
  color: #991b1b;
}
.mini-badge.warn {
  background: var(--warning-soft);
  color: #92400e;
}
.prompt-details .code-block {
  max-height: 260px;
  overflow: auto;
}
.gen-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.gen-item {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--surface-muted);
  font-size: 12px;
}
.gen-item span {
  color: var(--text-muted);
}
.gen-item strong {
  font-weight: 600;
  text-align: right;
  word-break: break-word;
}
@media (max-width: 520px) {
  .req-grid,
  .gen-grid {
    grid-template-columns: 1fr;
  }
}
</style>
