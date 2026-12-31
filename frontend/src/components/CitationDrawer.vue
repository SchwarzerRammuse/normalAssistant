<script setup>
import { computed } from 'vue'
import BaseDrawer from './BaseDrawer.vue'
import { scoreText } from '../utils/format.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  citation: { type: Object, default: null },
  citations: { type: Array, default: () => [] }
})
const emit = defineEmits(['close', 'select'])

const hasCitations = computed(() => Array.isArray(props.citations) && props.citations.length > 0)

function selectByIndex(citation) {
  emit('select', citation)
}
</script>

<template>
  <BaseDrawer
    :open="open"
    title="引用详情"
    :subtitle="citation ? `第 ${citation.index} 条引用 · ${citation.documentTitle || '未知文档'}` : ''"
    width="560px"
    @close="emit('close')"
  >
    <template v-if="citation">
      <div v-if="hasCitations" class="cite-tabs">
        <button
          v-for="item in citations"
          :key="item.index"
          type="button"
          class="cite-tab"
          :class="{ active: item.index === citation.index }"
          @click="selectByIndex(item)"
        >
          [{{ item.index }}]
        </button>
      </div>

      <div class="cite-meta-grid">
        <div class="cite-meta-item">
          <span class="cite-meta-label">文档</span>
          <span class="cite-meta-value">{{ citation.documentTitle || '—' }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">版本</span>
          <span class="cite-meta-value">v{{ citation.versionNo ?? '—' }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">切片序号</span>
          <span class="cite-meta-value">#{{ citation.chunkIndex ?? '—' }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">章节路径</span>
          <span class="cite-meta-value">{{ citation.headingPath || '（无标题章节）' }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">块区间</span>
          <span class="cite-meta-value">{{ citation.blockStart ?? '—' }} – {{ citation.blockEnd ?? '—' }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">召回分</span>
          <span class="cite-meta-value">{{ scoreText(citation.retrievalScore) }}</span>
        </div>
        <div class="cite-meta-item">
          <span class="cite-meta-label">精排分</span>
          <span class="cite-meta-value">{{ scoreText(citation.rerankScore) }}</span>
        </div>
      </div>

      <div class="cite-text-label">命中原文片段</div>
      <div class="cite-text">{{ citation.text }}</div>

      <details class="cite-ids">
        <summary>查看底层标识</summary>
        <div class="cite-id-list">
          <div><span>chunkId</span><code>{{ citation.chunkId }}</code></div>
          <div><span>documentId</span><code>{{ citation.documentId }}</code></div>
          <div><span>versionId</span><code>{{ citation.versionId }}</code></div>
        </div>
      </details>
    </template>
    <div v-else class="empty-state">
      <strong>未选择引用</strong>
      点击回答中的引用编号查看来源片段。
    </div>
  </BaseDrawer>
</template>

<style scoped>
.cite-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 16px;
}
.cite-tab {
  padding: 4px 10px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-soft);
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.14s ease;
}
.cite-tab:hover {
  border-color: var(--primary);
  color: var(--primary);
}
.cite-tab.active {
  background: var(--primary);
  border-color: var(--primary);
  color: #fff;
}
.cite-meta-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 14px;
  padding: 14px;
  border-radius: 12px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  margin-bottom: 16px;
}
.cite-meta-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.cite-meta-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  text-transform: uppercase;
  letter-spacing: 0.04em;
}
.cite-meta-value {
  font-size: 13px;
  color: var(--text);
  word-break: break-word;
}
.cite-text-label {
  font-size: 12px;
  font-weight: 700;
  color: var(--text-soft);
  margin-bottom: 8px;
}
.cite-text {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.75;
  font-size: 14px;
  padding: 16px;
  border-radius: 12px;
  border: 1px solid var(--border);
  border-left: 3px solid var(--primary);
  background: #fbfefd;
  color: #1e293b;
  max-height: 52vh;
  overflow-y: auto;
}
.cite-ids {
  margin-top: 16px;
  font-size: 12px;
  color: var(--text-soft);
}
.cite-ids summary {
  cursor: pointer;
  font-weight: 600;
  user-select: none;
}
.cite-id-list {
  margin-top: 8px;
  display: grid;
  gap: 5px;
}
.cite-id-list div {
  display: flex;
  gap: 8px;
  align-items: baseline;
}
.cite-id-list span {
  width: 86px;
  flex: none;
  color: var(--text-muted);
}
.cite-id-list code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  word-break: break-all;
  color: var(--text-soft);
}
</style>
