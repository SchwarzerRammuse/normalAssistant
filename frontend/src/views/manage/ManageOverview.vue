<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import { configsApi, docsApi, manageApi, manageConversationsApi } from '../../api/index.js'
import { formatDateTime, formatNumber, statusLabel, statusTone, truncate } from '../../utils/format.js'
import { notify } from '../../utils/toast.js'

const loading = ref(false)
const loaded = ref(false)
const users = ref([])
const docs = ref([])
const conversations = ref([])
const configs = ref({ definitions: [], global: [], conversationOverrides: [] })
const errors = ref([])

async function load() {
  loading.value = true
  errors.value = []
  const results = await Promise.allSettled([
    manageApi.listUsers(),
    docsApi.list(),
    manageConversationsApi.list(),
    configsApi.get()
  ])
  const labels = ['用户', '文档', '会话', '运行参数']
  results.forEach((result, idx) => {
    if (result.status === 'fulfilled') {
      if (idx === 0) users.value = Array.isArray(result.value) ? result.value : []
      if (idx === 1) docs.value = Array.isArray(result.value) ? result.value : []
      if (idx === 2) conversations.value = Array.isArray(result.value) ? result.value : []
      if (idx === 3) configs.value = result.value || { definitions: [], global: [], conversationOverrides: [] }
    } else {
      errors.value.push(`${labels[idx]}统计加载失败：${result.reason?.message || '未知错误'}`)
    }
  })
  loading.value = false
  loaded.value = true
}

onMounted(load)

const stats = computed(() => {
  const adminCount = users.value.filter((u) => u.role === 'admin').length
  const normalCount = users.value.filter((u) => u.role !== 'admin').length
  const disabledCount = users.value.filter((u) => u.enabled === false || u.enabled === 0).length
  let totalVersions = 0
  let activeChunks = 0
  let docReady = 0
  let docBusy = 0
  for (const detail of docs.value) {
    const doc = detail.document || {}
    const versions = detail.versions || []
    totalVersions += versions.length
    if (doc.status === 'ready') docReady++
    if (['pending', 'processing'].includes(doc.status)) docBusy++
    const active = versions.find((v) => v.id === doc.activeVersionId)
    activeChunks += Number(active?.chunkCount || 0)
  }
  const debugOn = conversations.value.filter((c) => c.debugEnabled).length
  const globalOverrides = configs.value.global?.length || 0
  const localOverrides = configs.value.conversationOverrides?.length || 0
  return [
    { label: '用户总数', value: users.value.length, note: `管理员 ${adminCount} · 普通用户 ${normalCount} · 停用 ${disabledCount}`, icon: 'users', tone: 'teal' },
    { label: '文档数', value: docs.value.length, note: `就绪 ${docReady} · 处理中 ${docBusy} · 版本 ${totalVersions}`, icon: 'file', tone: 'blue' },
    { label: '生效版本切片', value: formatNumber(activeChunks), note: '各文档当前激活版本切片总数', icon: 'layers', tone: 'purple' },
    { label: '会话总数', value: conversations.value.length, note: `开启 Debug ${debugOn} 个`, icon: 'chat', tone: 'amber' },
    { label: '运行参数覆盖', value: globalOverrides + localOverrides, note: `Global ${globalOverrides} · 会话覆盖 ${localOverrides}`, icon: 'sliders', tone: 'green' }
  ]
})

const recentDocs = computed(() =>
  [...docs.value]
    .sort((a, b) => String(b.document?.updatedAt || '').localeCompare(String(a.document?.updatedAt || '')))
    .slice(0, 5)
)

const recentConversations = computed(() =>
  [...conversations.value]
    .sort((a, b) => String(b.updatedAt || '').localeCompare(String(a.updatedAt || '')))
    .slice(0, 6)
)

const userMap = computed(() => {
  const map = new Map()
  for (const u of users.value) map.set(u.id, u.username)
  return map
})

function activeVersion(detail) {
  return (detail.versions || []).find((v) => v.id === detail.document?.activeVersionId) || null
}

const quickLinks = [
  { name: 'manage-documents', title: '文档与版本', desc: '上传 md / txt / docx，激活或重试版本索引', icon: 'file', tone: 'teal' },
  { name: 'manage-vector', title: '切片与向量', desc: '查看切片、触发索引、调整 HNSW 参数', icon: 'layers', tone: 'blue' },
  { name: 'manage-configs', title: '运行参数', desc: '全局与会话级覆盖检索、rerank、上下文与配额', icon: 'sliders', tone: 'purple' },
  { name: 'manage-retrieval', title: '检索调试', desc: '输入查询查看向量、关键词、RRF、rerank 全链路', icon: 'search', tone: 'amber' }
]
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">概览</h1>
        <p class="page-sub">知识库、会话与运行参数的当前状态一览</p>
      </div>
      <button class="btn" type="button" :disabled="loading" @click="load">
        <span v-if="loading" class="spinner"></span>
        <AppIcon v-else name="refresh" :size="16" /> 刷新数据
      </button>
    </div>

    <div v-if="errors.length" class="error-panel">
      <strong>部分数据加载失败</strong>
      <ul>
        <li v-for="msg in errors" :key="msg">{{ msg }}</li>
      </ul>
    </div>

    <div class="stat-grid overview-stats">
      <div v-for="item in stats" :key="item.label" class="stat-card">
        <div class="stat-top">
          <span class="stat-label">{{ item.label }}</span>
          <span class="stat-icon" :class="item.tone"><AppIcon :name="item.icon" :size="17" /></span>
        </div>
        <div class="stat-value">{{ item.value }}</div>
        <div class="stat-note">{{ item.note }}</div>
      </div>
    </div>

    <div class="overview-grid">
      <section class="card card-pad">
        <div class="section-head">
          <h2 class="section-title"><AppIcon name="file" :size="16" /> 最近文档</h2>
          <router-link :to="{ name: 'manage-documents' }" class="more-link">全部文档 →</router-link>
        </div>
        <div v-if="loading && !loaded" class="loading-line"><span class="spinner"></span> 加载中…</div>
        <div v-else-if="!recentDocs.length" class="empty-state">
          <strong>还没有文档</strong>
          前往「文档与版本」上传第一份文档。
        </div>
        <div v-else class="recent-list">
          <div v-for="detail in recentDocs" :key="detail.document.id" class="recent-item">
            <div class="recent-main">
              <div class="recent-title">{{ detail.document.title }}</div>
              <div class="recent-sub">
                v{{ activeVersion(detail)?.versionNo ?? '—' }} · {{ activeVersion(detail)?.chunkCount ?? 0 }} 个切片 ·
                更新于 {{ formatDateTime(detail.document.updatedAt) }}
              </div>
            </div>
            <span class="badge" :class="`badge-${statusTone(detail.document.status)}`">
              {{ statusLabel(detail.document.status) }}
            </span>
          </div>
        </div>
      </section>

      <section class="card card-pad">
        <div class="section-head">
          <h2 class="section-title"><AppIcon name="chat" :size="16" /> 最近会话</h2>
          <router-link :to="{ name: 'manage-conversations' }" class="more-link">全部会话 →</router-link>
        </div>
        <div v-if="loading && !loaded" class="loading-line"><span class="spinner"></span> 加载中…</div>
        <div v-else-if="!recentConversations.length" class="empty-state">
          <strong>还没有会话</strong>
          用户在 chat 端发起提问后会出现在这里。
        </div>
        <div v-else class="recent-list">
          <div v-for="conv in recentConversations" :key="conv.id" class="recent-item">
            <div class="recent-main">
              <div class="recent-title">{{ truncate(conv.title || '未命名会话', 36) }}</div>
              <div class="recent-sub">
                {{ userMap.get(conv.userId) || `用户#${conv.userId}` }} · {{ formatDateTime(conv.updatedAt) }}
              </div>
            </div>
            <span class="badge" :class="conv.debugEnabled ? 'badge-amber' : 'badge-gray'">
              {{ conv.debugEnabled ? 'DEBUG' : '普通' }}
            </span>
          </div>
        </div>
      </section>
    </div>

    <section class="quick-section">
      <h2 class="section-title"><AppIcon name="sparkles" :size="16" /> 快捷入口</h2>
      <div class="quick-grid">
        <router-link v-for="item in quickLinks" :key="item.name" :to="{ name: item.name }" class="quick-card">
          <span class="quick-icon" :class="item.tone"><AppIcon :name="item.icon" :size="18" /></span>
          <div>
            <strong>{{ item.title }}</strong>
            <p>{{ item.desc }}</p>
          </div>
          <AppIcon name="chevronRight" :size="16" class="quick-arrow" />
        </router-link>
      </div>
    </section>
  </div>
</template>

<style scoped>
.error-panel {
  background: var(--danger-soft);
  border: 1px solid #fecaca;
  color: #991b1b;
  border-radius: 12px;
  padding: 12px 16px;
  margin-bottom: 18px;
  font-size: 13px;
}
.error-panel ul {
  margin: 6px 0 0;
  padding-left: 18px;
}
.overview-stats {
  margin-bottom: 20px;
}
.stat-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.stat-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.stat-icon.teal {
  background: #ccfbf1;
  color: #0f766e;
}
.stat-icon.blue {
  background: #dbeafe;
  color: #1d4ed8;
}
.stat-icon.purple {
  background: #ede9fe;
  color: #6d28d9;
}
.stat-icon.amber {
  background: #fef3c7;
  color: #b45309;
}
.stat-icon.green {
  background: #dcfce7;
  color: #15803d;
}
.overview-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  margin-bottom: 22px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 6px;
}
.section-head .section-title {
  margin-bottom: 0;
}
.more-link {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--primary);
}
.recent-list {
  display: flex;
  flex-direction: column;
}
.recent-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 2px;
  border-bottom: 1px solid var(--border);
}
.recent-item:last-child {
  border-bottom: none;
}
.recent-main {
  flex: 1;
  min-width: 0;
}
.recent-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.recent-sub {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.quick-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.quick-card {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  color: var(--text);
  box-shadow: var(--shadow-sm);
  transition: all 0.15s ease;
  position: relative;
}
.quick-card:hover {
  border-color: var(--primary);
  transform: translateY(-1px);
  box-shadow: var(--shadow-md);
}
.quick-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.quick-icon.teal {
  background: #ccfbf1;
  color: #0f766e;
}
.quick-icon.blue {
  background: #dbeafe;
  color: #1d4ed8;
}
.quick-icon.purple {
  background: #ede9fe;
  color: #6d28d9;
}
.quick-icon.amber {
  background: #fef3c7;
  color: #b45309;
}
.quick-card strong {
  display: block;
  font-size: 13.5px;
  margin-bottom: 2px;
}
.quick-card p {
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.5;
  padding-right: 14px;
}
.quick-arrow {
  position: absolute;
  right: 10px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--text-muted);
}
@media (max-width: 1100px) {
  .quick-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 820px) {
  .overview-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 560px) {
  .quick-grid {
    grid-template-columns: 1fr;
  }
}
</style>
