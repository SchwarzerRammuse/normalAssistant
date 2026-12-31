<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import { retrievalApi } from '../../api/index.js'
import { formatDuration, scoreText, truncate } from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const HISTORY_KEY = 'na_retrieval_history'

const query = ref('')
const searching = ref(false)
const searched = ref(false)
const outcome = ref(null)
const error = ref('')
const history = ref([])

onMounted(() => {
  try {
    const raw = localStorage.getItem(HISTORY_KEY)
    const list = raw ? JSON.parse(raw) : []
    if (Array.isArray(list)) history.value = list.filter((x) => typeof x === 'string').slice(0, 8)
  } catch {
    history.value = []
  }
})

const chunks = computed(() => outcome.value?.chunks || [])
const trace = computed(() => outcome.value?.trace || null)

const traceCounts = computed(() => {
  const t = trace.value
  if (!t) return []
  return [
    { label: '向量召回', value: t.denseCandidates?.length || 0 },
    { label: '关键词召回', value: t.keywordCandidates?.length || 0 },
    { label: 'RRF 融合', value: t.fusedCandidates?.length || 0 },
    { label: 'Rerank 候选', value: t.rerankCandidates?.length || 0 },
    { label: 'Rerank 最终结果', value: t.finalCandidates?.length || 0 }
  ]
})

function remember(q) {
  const next = [q, ...history.value.filter((x) => x !== q)].slice(0, 8)
  history.value = next
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(next))
  } catch {
    // 忽略存储失败
  }
}

async function search(q) {
  const text = (q ?? query.value).trim()
  if (!text) {
    error.value = '请输入要调试的查询问题'
    return
  }
  if (searching.value) return
  query.value = text
  error.value = ''
  searching.value = true
  try {
    const res = await retrievalApi.search(text)
    outcome.value = res || null
    searched.value = true
    remember(text)
  } catch (err) {
    error.value = err?.message || '检索调试失败'
    notifyError(err, '检索调试失败')
  } finally {
    searching.value = false
  }
}

function useHistory(item) {
  query.value = item
  search(item)
}

function clearHistory() {
  history.value = []
  try {
    localStorage.removeItem(HISTORY_KEY)
  } catch {
    // ignore
  }
  notify('已清空搜索历史', 'success')
}

function rankText(value) {
  const n = Number(value)
  if (!Number.isFinite(n) || n <= 0) return '未命中'
  return `#${n}`
}

function scoreOrDash(value) {
  return scoreText(value)
}
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">检索调试</h1>
        <p class="page-sub">直接对当前知识库执行一次完整混合检索，查看向量召回、关键词召回、RRF 融合、rerank 精排的全部中间结果</p>
      </div>
    </div>

    <section class="card card-pad search-card">
      <form class="search-form" @submit.prevent="search()">
        <div class="search-input-wrap">
          <AppIcon name="search" :size="18" />
          <input
            v-model="query"
            class="search-input"
            type="text"
            placeholder="输入一个查询问题，例如：系统的主要功能有哪些？"
            :disabled="searching"
          />
        </div>
        <button class="btn btn-primary search-btn" type="submit" :disabled="searching || !query.trim()">
          <span v-if="searching" class="spinner spinner-light"></span>
          <AppIcon v-else name="search" :size="16" />
          {{ searching ? '检索中…' : '开始检索' }}
        </button>
      </form>
      <p class="hint search-hint">
        说明：使用当前 global 生效参数（不叠加任何会话 local 覆盖），检索范围为全部 PUBLIC 文档；不会写入会话/消息，也不调用大模型。
      </p>

      <div v-if="history.length" class="history-row">
        <span class="history-label">最近查询</span>
        <div class="history-chips">
          <button v-for="item in history" :key="item" class="history-chip" type="button" :disabled="searching" @click="useHistory(item)">
            {{ truncate(item, 26) }}
          </button>
          <button class="history-clear" type="button" @click="clearHistory">清空</button>
        </div>
      </div>
    </section>

    <div v-if="error" class="error-panel">
      <AppIcon name="info" :size="16" /> {{ error }}
    </div>

    <!-- 未检索引导 -->
    <section v-if="!searched && !searching" class="card card-pad guide-card">
      <h3 class="guide-title">一次检索会经过哪些步骤？</h3>
      <div class="flow-steps">
        <div class="flow-step">
          <span class="flow-no">1</span>
          <strong>向量召回</strong>
          <p>问题向量化后在 Qdrant 中做 HNSW 近似检索，按 similarityThreshold 过滤，取 denseTopK 条。</p>
        </div>
        <AppIcon name="chevronRight" :size="18" class="flow-arrow" />
        <div class="flow-step">
          <span class="flow-no">2</span>
          <strong>关键词召回</strong>
          <p>MySQL 全文索引 MATCH … AGAINST 自然语言模式打分，取 keywordTopK 条。</p>
        </div>
        <AppIcon name="chevronRight" :size="18" class="flow-arrow" />
        <div class="flow-step">
          <span class="flow-no">3</span>
          <strong>RRF 融合</strong>
          <p>按两路排名做倒数排名融合，按 coarseRank 取前 candidateTopK 条进入精排。</p>
        </div>
        <AppIcon name="chevronRight" :size="18" class="flow-arrow" />
        <div class="flow-step">
          <span class="flow-no">4</span>
          <strong>Rerank 精排</strong>
          <p>问题与候选切片逐条送入 rerank 模型打分，按 rerankMinScore 过滤并取前 topN 条。</p>
        </div>
      </div>
    </section>

    <div v-if="searching" class="card card-pad">
      <div class="loading-line"><span class="spinner"></span> 正在执行向量召回、关键词召回、RRF 融合与 rerank 精排…</div>
    </div>

    <template v-if="searched && outcome && trace">
      <!-- 概览 -->
      <section class="card card-pad summary-card">
        <div class="summary-head">
          <div>
            <h3 class="card-title"><AppIcon name="activity" :size="17" /> 检索结果概览</h3>
            <p class="summary-query">查询：<strong>{{ query }}</strong></p>
          </div>
          <div class="summary-elapsed">
            <span>总耗时</span>
            <strong>{{ formatDuration(trace.elapsedMs) }}</strong>
          </div>
        </div>
        <div class="summary-chips">
          <span v-for="c in traceCounts" :key="c.label" class="sum-chip">
            {{ c.label }} <strong>{{ c.value }}</strong>
          </span>
          <span class="sum-chip param">denseTopK <strong>{{ trace.denseTopK }}</strong></span>
          <span class="sum-chip param">keywordTopK <strong>{{ trace.keywordTopK }}</strong></span>
          <span class="sum-chip param">rrfK <strong>{{ trace.rrfK }}</strong></span>
          <span class="sum-chip param">candidateTopK <strong>{{ trace.candidateTopK }}</strong></span>
        </div>
        <div v-if="trace.skipReason" class="warn-banner"><strong>检索跳过/降级：</strong>{{ trace.skipReason }}</div>
        <div v-if="trace.keywordDegraded" class="error-banner">
          <strong>关键词召回降级：</strong>{{ trace.keywordError || '仅使用向量召回结果' }}
        </div>
      </section>

      <!-- 最终结果 -->
      <section class="card card-pad section-card">
        <div class="section-head">
          <h3 class="card-title"><AppIcon name="check" :size="17" /> Rerank 最终结果（{{ chunks.length }}）</h3>
          <span class="hint">已通过最低分阈值与 topN 限制，进入上下文的就是这些切片</span>
        </div>
        <div v-if="!chunks.length" class="empty-state">
          <strong>没有切片通过 rerank 筛选</strong>
          可以检查 rerank.min_score / rerank.top_n 等运行参数，或确认知识库中是否有相关文档。
        </div>
        <div v-else class="final-list">
          <div v-for="(item, idx) in chunks" :key="`${item.chunk.chunkId}-${idx}`" class="final-card">
            <div class="final-head">
              <span class="final-rank">#{{ idx + 1 }}</span>
              <span class="rerank-badge">rerank {{ scoreText(item.rerankScore) }}</span>
              <span class="meta-pill">向量排名 #{{ item.vectorRank }}</span>
              <span class="meta-pill">精排排名 #{{ item.rerankRank }}</span>
              <span class="meta-pill">召回分 {{ scoreOrDash(item.chunk.score) }}</span>
            </div>
            <div class="final-meta">
              <span>doc {{ item.chunk.documentId }} / v{{ item.chunk.versionId }} / chunk #{{ item.chunk.chunkIndex }}</span>
              <span>{{ item.chunk.tokenCount }} tokens</span>
              <span v-if="item.chunk.headingPath">章节：{{ item.chunk.headingPath }}</span>
            </div>
            <div class="final-text">{{ item.chunk.text }}</div>
            <details class="cand-more">
              <summary>查看底层标识</summary>
              <div class="id-line"><span>pointId</span><code>{{ item.chunk.pointId }}</code></div>
              <div class="id-line"><span>chunkId</span><code>{{ item.chunk.chunkId }}</code></div>
              <div class="id-line"><span>visibility</span><code>{{ item.chunk.visibility }}</code> · owner {{ item.chunk.ownerUserId }}</div>
            </details>
          </div>
        </div>
      </section>

      <!-- 链路明细 -->
      <section class="card card-pad section-card">
        <div class="section-head">
          <h3 class="card-title"><AppIcon name="layers" :size="17" /> 检索链路明细</h3>
          <span class="hint">按执行顺序展示每一阶段候选及其分数</span>
        </div>

        <!-- dense -->
        <details class="trace-details" open>
          <summary>① 向量召回 <em>{{ trace.denseCandidates?.length || 0 }}</em></summary>
          <div v-if="!trace.denseCandidates?.length" class="none-text">无向量召回结果（可能全部低于 similarityThreshold，或知识库为空）</div>
          <div v-for="(item, idx) in trace.denseCandidates" :key="`d-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score">score {{ scoreText(item.score) }}</span>
              <span class="cand-id">doc {{ item.documentId }} / v{{ item.versionId }} / chunk {{ item.chunkIndex }} · {{ item.tokenCount }} tokens</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text">{{ truncate(item.text, 280) }}</div>
            <details v-if="item.text && item.text.length > 280" class="cand-more">
              <summary>展开全文</summary>
              <div class="cand-full">{{ item.text }}</div>
            </details>
          </div>
        </details>

        <!-- keyword -->
        <details class="trace-details" open>
          <summary>
            ② 关键词召回 <em>{{ trace.keywordCandidates?.length || 0 }}</em>
            <span v-if="trace.keywordDegraded" class="mini-badge warn">已降级</span>
          </summary>
          <div v-if="trace.keywordError" class="error-inline">{{ trace.keywordError }}</div>
          <div v-if="!trace.keywordCandidates?.length" class="none-text">无关键词召回结果（可能查询词未命中全文索引，或全部低于最小分）</div>
          <div v-for="(item, idx) in trace.keywordCandidates" :key="`k-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score">kw_score {{ scoreText(item.score) }}</span>
              <span class="cand-id">doc {{ item.documentId }} / v{{ item.versionId }} / chunk {{ item.chunkIndex }} · {{ item.tokenCount }} tokens</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text">{{ truncate(item.text, 280) }}</div>
            <details v-if="item.text && item.text.length > 280" class="cand-more">
              <summary>展开全文</summary>
              <div class="cand-full">{{ item.text }}</div>
            </details>
          </div>
        </details>

        <!-- fused -->
        <details class="trace-details" open>
          <summary>③ RRF 融合排序 <em>{{ trace.fusedCandidates?.length || 0 }}</em></summary>
          <div v-if="!trace.fusedCandidates?.length" class="none-text">无融合结果</div>
          <div v-for="(item, idx) in trace.fusedCandidates" :key="`f-${item.chunkId}-${idx}`" class="cand">
            <div class="cand-head">
              <span class="cand-rank">粗排 #{{ item.coarseRank || idx + 1 }}</span>
              <span class="cand-score strong">RRF {{ scoreText(item.fusionScore) }}</span>
              <span class="cand-id">向量 {{ rankText(item.denseRank) }} · 关键词 {{ rankText(item.keywordRank) }} · doc {{ item.documentId }} / chunk {{ item.chunkIndex }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text">{{ truncate(item.text, 240) }}</div>
            <details v-if="item.text && item.text.length > 240" class="cand-more">
              <summary>展开全文</summary>
              <div class="cand-full">{{ item.text }}</div>
            </details>
          </div>
        </details>

        <!-- rerank candidates -->
        <details class="trace-details" open>
          <summary>④ Rerank 精排明细 <em>{{ trace.rerankCandidates?.length || 0 }}</em></summary>
          <div v-if="!trace.rerankCandidates?.length" class="none-text">无 rerank 明细（候选为空或精排被跳过）</div>
          <div
            v-for="(item, idx) in trace.rerankCandidates"
            :key="`r-${item.chunkId}-${idx}`"
            class="cand"
            :class="{ dropped: item.kept === false, kept: item.kept }"
          >
            <div class="cand-head">
              <span class="cand-rank">精排 #{{ item.rerankOrder || idx + 1 }}</span>
              <span class="cand-score strong">rerank {{ scoreText(item.rerankScore) }}</span>
              <span class="cand-id">粗排 #{{ item.coarseRank }} · doc {{ item.documentId }} / chunk {{ item.chunkIndex }}</span>
              <span v-if="item.kept" class="mini-badge ok">保留</span>
              <span v-else class="mini-badge drop">丢弃{{ item.dropReason ? ` · ${item.dropReason}` : '' }}</span>
            </div>
            <div v-if="item.headingPath" class="cand-heading">{{ item.headingPath }}</div>
            <div class="cand-text">{{ truncate(item.text, 240) }}</div>
            <details v-if="item.text && item.text.length > 240" class="cand-more">
              <summary>展开全文</summary>
              <div class="cand-full">{{ item.text }}</div>
            </details>
          </div>
        </details>

        <!-- final candidates trace -->
        <details class="trace-details">
          <summary>⑤ Rerank 最终切片（含完整字段） <em>{{ trace.finalCandidates?.length || 0 }}</em></summary>
          <div v-if="!trace.finalCandidates?.length" class="none-text">无最终切片</div>
          <div v-for="(item, idx) in trace.finalCandidates" :key="`fin-${item.chunk.chunkId}-${idx}`" class="cand kept">
            <div class="cand-head">
              <span class="cand-rank">#{{ idx + 1 }}</span>
              <span class="cand-score strong">rerank {{ scoreText(item.rerankScore) }}</span>
              <span class="cand-id">vectorRank #{{ item.vectorRank }} · rerankRank #{{ item.rerankRank }} · doc {{ item.chunk.documentId }} / v{{ item.chunk.versionId }} / chunk {{ item.chunk.chunkIndex }}</span>
            </div>
            <div class="cand-heading">{{ item.chunk.headingPath || '（无标题章节）' }}</div>
            <div class="cand-text">{{ truncate(item.chunk.text, 300) }}</div>
            <details v-if="item.chunk.text && item.chunk.text.length > 300" class="cand-more">
              <summary>展开全文</summary>
              <div class="cand-full">{{ item.chunk.text }}</div>
            </details>
          </div>
        </details>
      </section>
    </template>
  </div>
</template>

<style scoped>
.search-card {
  margin-bottom: 16px;
}
.search-form {
  display: flex;
  gap: 10px;
  align-items: stretch;
}
.search-input-wrap {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 0 14px;
  border: 1px solid var(--border-strong);
  border-radius: 12px;
  background: var(--surface);
  color: var(--text-muted);
  min-width: 0;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.search-input-wrap:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(20, 184, 166, 0.12);
  color: var(--primary);
}
.search-input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  height: 44px;
  color: var(--text);
  font-size: 14.5px;
  min-width: 0;
}
.search-btn {
  height: 44px;
  padding: 0 22px;
  border-radius: 12px;
  flex: none;
}
.search-hint {
  margin-top: 10px;
  line-height: 1.65;
}
.history-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed var(--border);
  flex-wrap: wrap;
}
.history-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-muted);
  flex: none;
}
.history-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}
.history-chip {
  border: 1px solid var(--border);
  background: var(--surface-muted);
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 12px;
  color: var(--text-soft);
  cursor: pointer;
  transition: all 0.14s ease;
}
.history-chip:hover:not(:disabled) {
  border-color: var(--primary);
  color: var(--primary-ink);
  background: #f0fdfa;
}
.history-clear {
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-size: 12px;
  cursor: pointer;
  text-decoration: underline;
}
.error-panel {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--danger-soft);
  border: 1px solid #fecaca;
  color: #991b1b;
  border-radius: 12px;
  padding: 11px 16px;
  margin-bottom: 16px;
  font-size: 13px;
}
.guide-card {
  margin-top: 4px;
}
.guide-title {
  font-size: 15px;
  font-weight: 700;
  margin-bottom: 16px;
}
.flow-steps {
  display: flex;
  align-items: stretch;
  gap: 8px;
}
.flow-step {
  flex: 1;
  min-width: 0;
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 14px;
  background: var(--surface-muted);
}
.flow-no {
  width: 24px;
  height: 24px;
  border-radius: 8px;
  background: var(--primary);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 800;
  margin-bottom: 8px;
}
.flow-step strong {
  display: block;
  font-size: 13.5px;
  margin-bottom: 4px;
}
.flow-step p {
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.6;
}
.flow-arrow {
  align-self: center;
  color: var(--text-muted);
  flex: none;
}
.summary-card {
  margin-top: 4px;
  margin-bottom: 16px;
}
.summary-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 8px;
}
.summary-query {
  font-size: 13px;
  color: var(--text-soft);
  margin-top: 5px;
  word-break: break-word;
}
.summary-elapsed {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex: none;
}
.summary-elapsed span {
  font-size: 11px;
  color: var(--text-muted);
  font-weight: 600;
}
.summary-elapsed strong {
  font-size: 20px;
  font-weight: 750;
  color: var(--primary-ink);
  font-variant-numeric: tabular-nums;
}
.summary-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}
.sum-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 8px;
  background: #f0fdfa;
  border: 1px solid var(--primary-soft);
  font-size: 12px;
  color: var(--primary-ink);
  font-weight: 600;
}
.sum-chip strong {
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}
.sum-chip.param {
  background: var(--surface-muted);
  border-color: var(--border);
  color: var(--text-soft);
  font-weight: 500;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
}
.warn-banner,
.error-banner {
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 9px;
  font-size: 12.5px;
  word-break: break-word;
}
.warn-banner {
  background: var(--warning-soft);
  color: #92400e;
}
.error-banner {
  background: var(--danger-soft);
  color: #991b1b;
}
.section-card {
  margin-bottom: 16px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.final-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.final-card {
  border: 1px solid var(--border);
  border-left: 3px solid var(--primary);
  border-radius: 12px;
  padding: 13px 14px;
  background: var(--surface);
}
.final-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  margin-bottom: 6px;
}
.final-rank {
  font-size: 15px;
  font-weight: 800;
  color: var(--text);
}
.rerank-badge {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
  font-weight: 700;
  padding: 2px 8px;
  border-radius: 7px;
  background: var(--primary-soft);
  color: var(--primary-ink);
}
.meta-pill {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 6px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  color: var(--text-soft);
  font-variant-numeric: tabular-nums;
}
.final-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 5px 14px;
  font-size: 11.5px;
  color: var(--text-muted);
  margin-bottom: 8px;
}
.final-text {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--text);
  padding: 11px 13px;
  border-radius: 9px;
  background: #fbfefd;
  border: 1px solid #d5f5ef;
  max-height: 320px;
  overflow-y: auto;
}
.trace-details {
  border: 1px solid var(--border);
  border-radius: 11px;
  padding: 8px 10px;
  margin-bottom: 9px;
  background: #fcfdff;
}
.trace-details:last-child {
  margin-bottom: 0;
}
.trace-details > summary {
  cursor: pointer;
  font-size: 13px;
  font-weight: 700;
  color: var(--text-soft);
  user-select: none;
  display: flex;
  align-items: center;
  gap: 6px;
}
.trace-details[open] > summary {
  margin-bottom: 9px;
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
.none-text {
  font-size: 12.5px;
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
  padding: 9px 10px;
  border-radius: 9px;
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
  font-size: 12.5px;
  color: var(--text-soft);
  line-height: 1.6;
  margin-top: 4px;
  white-space: pre-wrap;
  word-break: break-word;
}
.cand-more {
  margin-top: 6px;
  font-size: 11.5px;
}
.cand-more summary {
  cursor: pointer;
  color: var(--primary);
  font-weight: 600;
  user-select: none;
}
.cand-full {
  margin-top: 6px;
  padding: 9px 11px;
  border-radius: 8px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.65;
  color: var(--text-soft);
  font-size: 12.5px;
  max-height: 260px;
  overflow-y: auto;
}
.id-line {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin-top: 4px;
  font-size: 11px;
  color: var(--text-muted);
}
.id-line span {
  width: 72px;
  flex: none;
}
.id-line code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  word-break: break-all;
  color: var(--text-soft);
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
@media (max-width: 820px) {
  .search-form {
    flex-direction: column;
  }
  .search-btn {
    width: 100%;
  }
  .flow-steps {
    flex-direction: column;
  }
  .flow-arrow {
    transform: rotate(90deg);
  }
}
</style>
