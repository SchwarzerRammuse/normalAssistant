<script setup>
import { computed } from 'vue'

const props = defineProps({
  content: { type: String, default: '' },
  citations: { type: Array, default: () => [] }
})
const emit = defineEmits(['cite'])

const segments = computed(() => {
  const text = props.content || ''
  const citationMap = new Map((props.citations || []).map((c) => [Number(c.index), c]))
  const result = []
  const pattern = /\[(\d+)\]/g
  let lastIndex = 0
  let match
  while ((match = pattern.exec(text)) !== null) {
    if (match.index > lastIndex) {
      result.push({ type: 'text', text: text.slice(lastIndex, match.index) })
    }
    const index = Number(match[1])
    const citation = citationMap.get(index)
    if (citation) {
      result.push({ type: 'cite', index, citation })
    } else {
      result.push({ type: 'text', text: match[0] })
    }
    lastIndex = pattern.lastIndex
  }
  if (lastIndex < text.length) {
    result.push({ type: 'text', text: text.slice(lastIndex) })
  }
  return result
})

function openCitation(segment) {
  emit('cite', segment.citation)
}
</script>

<template>
  <div class="answer-content">
    <template v-for="(segment, idx) in segments" :key="idx">
      <button
        v-if="segment.type === 'cite'"
        class="cite-ref"
        type="button"
        :title="`查看引用 [${segment.index}]：${segment.citation.documentTitle || ''}`"
        @click="openCitation(segment)"
      >
        {{ segment.index }}
      </button>
      <span v-else>{{ segment.text }}</span>
    </template>
  </div>
</template>

<style scoped>
.answer-content {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.75;
}
.cite-ref {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  margin: 0 2px;
  border: none;
  border-radius: 6px;
  background: var(--primary-soft);
  color: var(--primary-ink);
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
  cursor: pointer;
  vertical-align: 1px;
  transition: all 0.14s ease;
}
.cite-ref:hover {
  background: var(--primary);
  color: #fff;
}
</style>
