<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import DebugTracePanel from '../../components/DebugTracePanel.vue'
import { manageApi, manageConversationsApi } from '../../api/index.js'
import { formatDateTime, formatDuration, formatNumber, roleLabel, scoreText, truncate } from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const route = useRoute()

const users = ref([])
const conversations = ref([])
const loading = ref(false)
const loaded = ref(false)
const userFilter = ref('')
const keyword = ref('')
const debugFilter = ref('')

const userMap = computed(() => {
  const map = new Map()
  for (const u of users.value) map.set(u.id, u)
  return map
})

async function loadUsers() {
  try {
    const list = await manageApi.listUsers()
    users.value = Array.isArray(list) ? list : []
  } catch {
    users.value = []
  }
}

async function loadConversations() {
  loading.value = true
  try {
    const list = await manageConversationsApi.list(userFilter.value ? Number(userFilter.value) : undefined)
    conversations.value = Array.isArray(list) ? list : []
  } catch (error) {
    notifyError(error, '加载会话列表失败')
  } finally {
    loading.value = false
    loaded.value = true
  }
  maybeAutoOpen()
}

let autoOpened = false
function maybeAutoOpen() {
  if (autoOpened) return
  const queryId = route.query.conversationId ? Number(route.query.conversationId) : null
  if (!queryId) return
  const target = conversations.value.find((c) => c.id === queryId)
  if (target) {
    autoOpened = true
    openConversation(target)
  }
}

onMounted(async () => {
  await Promise.all([loadUsers(), loadConversations()])
})

const filteredConversations = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return conversations.value.filter((c) => {
    if (debugFilter.value === 'on' && !c.debugEnabled) return false
    if (debugFilter.value === 'off' && c.debugEnabled) return false
    if (kw) {
      const uname = userMap.value.get(c.userId)?.username || ''
      const hay = `${c.title || ''} ${uname} ${c.id}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const counts = computed(() => ({
  total: conversations.value.length,
  debugOn: conversations.value.filter((c) => c.debugEnabled).length,
  users: new Set(conversations.value.map((c) => c.userId)).size
}))

function usernameOf(userId) {
  return userMap.value.get(userId)?.username || `用户 #${userId}`
}

// ---------- 会话详情 ----------
const drawerOpen = ref(false)
const selected = ref(null)
const messages = ref([])
const loadingMessages = ref(false)
let msgSeq = 0

async function openConversation(conv) {
  selected.value = conv
  drawerOpen.value = true
  messages.value = []
  loadingMessages.value = true
  const seq = ++msgSeq
  try {
    const [detail, list] = await Promise.all([
      manageConversationsApi.get(conv.id),
      manageConversationsApi.messages(conv.id)
    ])
    if (seq !== msgSeq) return
    if (detail) selected.value = detail
    messages.value = Array.isArray(list) ? list : []
  } catch (error) {
    if (seq === msgSeq) notifyError(error, '加载会话消息失败')
  } finally {
    if (seq === msgSeq) loadingMessages.value = false
  }
}

function closeDrawer() {
  drawerOpen.value = false
  selected.value = null
  messages.value = []
  debugDrawerOpen.value = false
  debugTarget.value = null
}

// ---------- 切换 Debug ----------
const debugBusyId = ref(null)

async function toggleDebug(conv, event) {
  if (!conv || debugBusyId.value) return
  if (event) event.stopPropagation()
  const target = !conv.debugEnabled
  debugBusyId.value = conv.id
  try {
    const updated = await manageConversationsApi.setDebug(conv.id, target)
    const idx = conversations.value.findIndex((c) => c.id === conv.id)
    if (idx >= 0) {
      conversations.value[idx] = {
        ...conversations.value[idx],
        ...(updated && typeof updated === 'object' ? updated : {}),
        debugEnabled: updated?.debugEnabled ?? target
      }
    }
    if (selected.value?.id === conv.id) {
      selected.value = { ...selected.value, debugEnabled: updated?.debugEnabled ?? target }
    }
    notify(`会话 #${conv.id} 已${target ? '开启' : '关闭'} Debug 模式`, 'success')
  } catch (error) {
    notifyError(error, '切换 Debug 模式失败')
  } finally {
    debugBusyId.value = null
  }
}

// ---------- 查看调试链路 ----------
const debugDrawerOpen = ref(false)
const debugTarget = ref(null)

function openDebug(msg) {
  if (!msg?.debugTrace) return
  debugTarget.value = msg
  debugDrawerOpen.value = true
}

const debugSubtitle = computed(() => {
  const msg = debugTarget.value
  if (!msg) return ''
  return `${formatDateTime(msg.createdAt)} · ${msg.model || '模型'} · ${formatNumber(msg.usage?.totalTokens)} tokens · ${formatDuration(msg.latencyMs)}`
})
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">会话与调试</h1>
        <p class="page-sub">查看所有用户的会话与聊天记录（含引用与 debugTrace），并可按会话切换 Debug 模式</p>
      </div>
      <button class="btn" type="button" :disabled="loading" @click="loadConversations">
        <span v-if="loading" class="spinner"></span>
        <AppIcon v-else name="refresh" :size="16" /> 刷新
      </button>
    </div>

    <div class="mini-stats">
      <div class="mini-stat"><span>会话总数</span><strong>{{ counts.total }}</strong></div>
      <div class="mini-stat"><span>开启 Debug</span><strong>{{ counts.debugOn }}</strong></div>
      <div class="mini-stat"><span>涉及用户</span><strong>{{ counts.users }}</strong></div>
      <div class="mini-stat"><span>当前筛选结果</span><strong>{{ filteredConversations.length }}</strong></div>
    </div>

    <div class="toolbar filter-bar">
      <select v-model="userFilter" class="select filter-select" @change="loadConversations">
        <option value="">全部用户</option>
        <option v-for="u in users" :key="u.id" :value="u.id">{{ u.username }}（{{ roleLabel(u.role) }}）</option>
      </select>
      <select v-model="debugFilter" class="select filter-select">
        <option value="">全部调试状态</option>
        <option value="on">仅开启 Debug</option>
        <option value="off">仅未开启 Debug</option>
      </select>
      <div class="search-box">
        <AppIcon name="search" :size="15" />
        <input v-model="keyword" class="search-input" type="text" placeholder="搜索会话标题、用户名或 ID" />
      </div>
      <div class="toolbar-spacer"></div>
    </div>

    <div class="table-wrap">
      <table class="data-table">
        <thead>
          <tr>
            <th>ID</th>
            <th>会话标题</th>
            <th>归属用户</th>
            <th>Debug 模式</th>
            <th>创建时间</th>
            <th>更新时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="loading && !loaded">
            <td colspan="7"><div class="loading-line"><span class="spinner"></span> 加载会话…</div></td>
          </tr>
          <tr v-else-if="!filteredConversations.length">
            <td colspan="7">
              <div class="empty-state">
                <strong>{{ conversations.length ? '没有匹配的会话' : '还没有会话' }}</strong>
                {{ conversations.length ? '调整筛选条件后重试' : '用户在 chat 端发起提问后，会话会出现在这里。' }}
              </div>
            </td>
          </tr>
          <tr v-for="conv in filteredConversations" :key="conv.id" class="clickable-row" @click="openConversation(conv)">
            <td class="mono muted">#{{ conv.id }}</td>
            <td>
              <strong class="conv-title">{{ truncate(conv.title || '未命名会话', 40) }}</strong>
            </td>
            <td>
              <span class="user-pill">
                <span class="avatar-mini">{{ (usernameOf(conv.userId) || '?').slice(0, 1).toUpperCase() }}</span>
                {{ usernameOf(conv.userId) }}
              </span>
            </td>
            <td>
              <span class="badge" :class="conv.debugEnabled ? 'badge-amber' : 'badge-gray'">
                {{ conv.debugEnabled ? '已开启 DEBUG' : '普通' }}
              </span>
            </td>
            <td class="soft">{{ formatDateTime(conv.createdAt) }}</td>
            <td class="soft">{{ formatDateTime(conv.updatedAt) }}</td>
            <td @click.stop>
              <div class="table-actions">
                <button class="btn btn-sm btn-teal-ghost" type="button" @click="openConversation(conv)">
                  <AppIcon name="eye" :size="14" /> 查看消息
                </button>
                <button
                  class="btn btn-sm"
                  :class="conv.debugEnabled ? 'btn-warn-ghost' : ''"
                  type="button"
                  :disabled="debugBusyId === conv.id"
                  @click="toggleDebug(conv, $event)"
                >
                  <span v-if="debugBusyId === conv.id" class="spinner"></span>
                  {{ debugBusyId === conv.id ? '处理中…' : conv.debugEnabled ? '关闭 Debug' : '开启 Debug' }}
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- 会话消息抽屉 -->
    <BaseDrawer
      :open="drawerOpen"
      :title="selected?.title || '会话详情'"
      :subtitle="selected ? `会话 #${selected.id} · 用户 ${usernameOf(selected.userId)} · ${messages.length} 条消息` : ''"
      width="780px"
      @close="closeDrawer"
    >
      <template v-if="selected">
        <div class="conv-meta-card">
          <div class="conv-meta-item">
            <span>归属用户</span>
            <strong>{{ usernameOf(selected.userId) }}（#{{ selected.userId }}）</strong>
          </div>
          <div class="conv-meta-item">
            <span>创建时间</span>
            <strong>{{ formatDateTime(selected.createdAt) }}</strong>
          </div>
          <div class="conv-meta-item">
            <span>Debug 模式</span>
            <strong>
              <span class="badge" :class="selected.debugEnabled ? 'badge-amber' : 'badge-gray'">
                {{ selected.debugEnabled ? '已开启' : '未开启' }}
              </span>
            </strong>
          </div>
          <div class="conv-meta-item meta-action">
            <button
              class="btn btn-sm"
              :class="selected.debugEnabled ? 'btn-warn-ghost' : 'btn-primary'"
              type="button"
              :disabled="debugBusyId === selected.id"
              @click="toggleDebug(selected)"
            >
              <span v-if="debugBusyId === selected.id" class="spinner"></span>
              {{ debugBusyId === selected.id ? '处理中…' : selected.debugEnabled ? '关闭本会话 Debug' : '开启本会话 Debug' }}
            </button>
          </div>
        </div>

        <div class="section-head">
          <h4>聊天记录（{{ messages.length }}）</h4>
          <button class="btn btn-sm" type="button" @click="openConversation(selected)">
            <AppIcon name="refresh" :size="14" /> 刷新消息
          </button>
        </div>

        <div v-if="loadingMessages" class="loading-line"><span class="spinner"></span> 加载消息与调试链路…</div>
        <div v-else-if="!messages.length" class="empty-state">
          <strong>该会话暂无消息</strong>
          用户尚未在此会话中提问。
        </div>
        <div v-else class="msg-list">
          <div v-for="msg in messages" :key="msg.id" class="admin-msg" :class="msg.role">
            <div class="admin-msg-head">
              <span class="badge" :class="msg.role === 'assistant' ? 'badge-teal' : 'badge-blue'">
                {{ msg.role === 'assistant' ? '助手' : '用户' }}
              </span>
              <span class="msg-id mono muted">#{{ msg.id }}</span>
              <span class="muted">{{ formatDateTime(msg.createdAt) }}</span>
              <template v-if="msg.role === 'assistant'">
                <span v-if="msg.model" class="badge badge-gray">{{ msg.model }}</span>
                <span v-if="msg.usage?.totalTokens" class="meta-text">
                  tokens {{ formatNumber(msg.usage.totalTokens) }}（{{ formatNumber(msg.usage.promptTokens) }} + {{ formatNumber(msg.usage.completionTokens) }}）
                </span>
                <span v-if="msg.latencyMs !== null && msg.latencyMs !== undefined" class="meta-text">
                  {{ formatDuration(msg.latencyMs) }}
                </span>
              </template>
            </div>
            <div class="admin-msg-content">{{ msg.content }}</div>

            <details v-if="msg.role === 'assistant' && msg.citations?.length" class="admin-details">
              <summary>引用 {{ msg.citations.length }} 条</summary>
              <div class="admin-cites">
                <div v-for="c in msg.citations" :key="c.index" class="admin-cite">
                  <div class="admin-cite-head">
                    <span class="cite-no">[{{ c.index }}]</span>
                    <strong>{{ c.documentTitle }} v{{ c.versionNo }}</strong>
                    <span class="muted">chunk #{{ c.chunkIndex }}</span>
                    <span class="cite-score">召回 {{ scoreText(c.retrievalScore) }} / 精排 {{ scoreText(c.rerankScore) }}</span>
                  </div>
                  <div v-if="c.headingPath" class="admin-cite-heading">{{ c.headingPath }}</div>
                  <div class="admin-cite-text">{{ c.text }}</div>
                </div>
              </div>
            </details>

            <div v-if="msg.role === 'assistant'" class="admin-msg-foot">
              <button v-if="msg.debugTrace" class="debug-link" type="button" @click="openDebug(msg)">
                <AppIcon name="activity" :size="14" /> 查看调试链路 Debug Trace
              </button>
              <span v-else class="meta-text">无调试链路（生成时未开启 Debug，或为未命中兜底回复）</span>
            </div>
          </div>
        </div>
      </template>
    </BaseDrawer>

    <!-- 调试链路抽屉（叠在会话抽屉之上） -->
    <BaseDrawer
      :open="debugDrawerOpen"
      title="调试链路 Debug Trace"
      :subtitle="debugSubtitle"
      width="720px"
      @close="debugDrawerOpen = false"
    >
      <DebugTracePanel :trace="debugTarget?.debugTrace || null" />
    </BaseDrawer>
  </div>
</template>

<style scoped>
.mini-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.mini-stat {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.mini-stat span {
  font-size: 12px;
  color: var(--text-muted);
  font-weight: 600;
}
.mini-stat strong {
  font-size: 22px;
  font-weight: 750;
  letter-spacing: -0.02em;
}
.filter-bar {
  margin-bottom: 14px;
}
.filter-select {
  width: 200px;
  height: 36px;
  padding: 0 10px;
}
.search-box {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 11px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--surface);
  height: 36px;
  color: var(--text-muted);
  flex: 1;
  min-width: 200px;
  max-width: 380px;
}
.search-box:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(20, 184, 166, 0.12);
  color: var(--primary);
}
.search-input {
  border: none;
  outline: none;
  background: transparent;
  width: 100%;
  height: 100%;
  color: var(--text);
}
.clickable-row {
  cursor: pointer;
}
.conv-title {
  font-weight: 650;
  font-size: 13.5px;
}
.user-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
}
.avatar-mini {
  width: 22px;
  height: 22px;
  border-radius: 7px;
  background: linear-gradient(135deg, #38bdf8, #6366f1);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10.5px;
  font-weight: 700;
  flex: none;
}
.btn-teal-ghost {
  color: var(--primary-ink);
  border-color: var(--primary-soft);
  background: #f0fdfa;
}
.btn-teal-ghost:hover:not(:disabled) {
  background: var(--primary-soft);
  border-color: #99f6e4;
}
.btn-warn-ghost {
  color: #92400e;
  border-color: #fde68a;
  background: #fffbeb;
}
.btn-warn-ghost:hover:not(:disabled) {
  background: var(--warning-soft);
  border-color: #fcd34d;
}

/* Drawer 内容 */
.conv-meta-card {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr auto;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-muted);
  margin-bottom: 18px;
  align-items: center;
}
.conv-meta-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.conv-meta-item > span {
  font-size: 11px;
  color: var(--text-muted);
  font-weight: 600;
}
.conv-meta-item strong {
  font-size: 12.5px;
  font-weight: 600;
  word-break: break-word;
}
.meta-action {
  align-items: flex-end;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}
.section-head h4 {
  font-size: 14px;
  font-weight: 700;
}
.msg-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.admin-msg {
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 13px 14px;
  background: var(--surface);
}
.admin-msg.user {
  background: #f8fafc;
}
.admin-msg-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  margin-bottom: 8px;
  font-size: 11.5px;
}
.msg-id {
  font-size: 11px;
}
.meta-text {
  font-size: 11.5px;
  color: var(--text-muted);
}
.admin-msg-content {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--text);
}
.admin-details {
  margin-top: 10px;
  border-top: 1px dashed var(--border);
  padding-top: 8px;
}
.admin-details summary {
  cursor: pointer;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--primary-ink);
  user-select: none;
}
.admin-cites {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
}
.admin-cite {
  border: 1px solid var(--border);
  border-radius: 9px;
  padding: 9px 10px;
  background: var(--surface-muted);
}
.admin-cite-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
}
.cite-no {
  font-weight: 800;
  color: var(--primary-ink);
  background: var(--primary-soft);
  padding: 0 5px;
  border-radius: 5px;
}
.cite-score {
  margin-left: auto;
  font-size: 11px;
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}
.admin-cite-heading {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--text-soft);
  margin-top: 4px;
}
.admin-cite-text {
  margin-top: 5px;
  font-size: 12.5px;
  line-height: 1.65;
  color: var(--text-soft);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 160px;
  overflow-y: auto;
}
.admin-msg-foot {
  margin-top: 9px;
  padding-top: 8px;
  border-top: 1px dashed var(--border);
}
.debug-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid #fde68a;
  background: #fffbeb;
  color: #92400e;
  padding: 5px 10px;
  border-radius: 8px;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.14s ease;
}
.debug-link:hover {
  background: var(--warning-soft);
  border-color: #fcd34d;
}
@media (max-width: 720px) {
  .mini-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .filter-select {
    width: 100%;
  }
  .conv-meta-card {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
