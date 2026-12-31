<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../components/AppIcon.vue'
import AnswerContent from '../components/AnswerContent.vue'
import BaseModal from '../components/BaseModal.vue'
import BaseDrawer from '../components/BaseDrawer.vue'
import CitationDrawer from '../components/CitationDrawer.vue'
import DebugTracePanel from '../components/DebugTracePanel.vue'
import { chatApi } from '../api/index.js'
import { auth, authState, isAdmin } from '../stores/auth.js'
import { formatDateTime, formatDuration, formatNumber, formatTime, roleLabel, truncate } from '../utils/format.js'
import { notify, notifyError } from '../utils/toast.js'

const route = useRoute()
const router = useRouter()

const user = computed(() => authState.user)
const initial = computed(() => (user.value?.username || '?').slice(0, 1).toUpperCase())

const conversations = ref([])
const loadingConversations = ref(false)
const activeId = ref(route.params.conversationId ? Number(route.params.conversationId) : null)
const activeConversation = computed(() => conversations.value.find((c) => c.id === activeId.value) || null)
const debugEnabled = computed(() => Boolean(activeConversation.value?.debugEnabled))

const messages = ref([])
const loadingMessages = ref(false)
const input = ref('')
const sending = ref(false)
const streamingText = ref('')

const messagesEl = ref(null)
const inputEl = ref(null)
const sidebarOpen = ref(false)

// 引用抽屉与调试抽屉状态：必须先于 immediate watcher 初始化，避免 resetOverlays 访问未初始化变量
const citationOpen = ref(false)
const activeCitation = ref(null)
const citationList = ref([])
const debugOpen = ref(false)
const debugTrace = ref(null)
const debugMeta = ref('')

let abortController = null
let loadSeq = 0
let loadedForId = null
let justCreatedId = null

const SUGGESTIONS = [
  '总结一下已入库文档的主要内容',
  '文档中有哪些关键结论和注意事项？',
  '请解释文档里最重要的概念',
  '帮我列出文档中的要点清单'
]

// ---------- 加载会话与消息 ----------
async function loadConversations() {
  loadingConversations.value = true
  try {
    const list = await chatApi.listConversations()
    conversations.value = Array.isArray(list) ? list : []
  } catch (error) {
    notifyError(error, '加载会话列表失败')
  } finally {
    loadingConversations.value = false
  }
}

async function loadMessages(id, { silent = false } = {}) {
  if (!id) {
    messages.value = []
    return
  }
  const seq = ++loadSeq
  if (!silent) loadingMessages.value = true
  try {
    const list = await chatApi.listMessages(id)
    if (seq === loadSeq && activeId.value === id) {
      messages.value = Array.isArray(list) ? list : []
      loadedForId = id
    }
  } catch (error) {
    if (seq === loadSeq) {
      if (error?.status === 404) {
        notify('会话不存在或已被删除', 'error')
        messages.value = []
        await router.replace('/chat')
      } else {
        notifyError(error, '加载消息失败')
      }
    }
  } finally {
    if (!silent && seq === loadSeq) loadingMessages.value = false
  }
  if (seq === loadSeq) scrollToBottom()
}

function resetOverlays() {
  debugOpen.value = false
  debugTrace.value = null
  debugMeta.value = ''
  citationOpen.value = false
  activeCitation.value = null
  citationList.value = []
}

watch(
  () => route.params.conversationId,
  async (value) => {
    const id = value ? Number(value) : null
    if (justCreatedId !== null && id === justCreatedId) {
      justCreatedId = null
      activeId.value = id
      loadedForId = id
      return
    }
    if (sending.value) {
      abortController?.abort()
      sending.value = false
      streamingText.value = ''
      abortController = null
    }
    resetOverlays()
    activeId.value = id
    loadedForId = null
    if (id) {
      await loadMessages(id)
    } else {
      loadSeq++
      messages.value = []
      loadingMessages.value = false
    }
  },
  { immediate: true }
)

onMounted(async () => {
  await loadConversations()
  autoResize()
})

onBeforeUnmount(() => {
  abortController?.abort()
})

// ---------- 滚动与输入 ----------
function scrollToBottom(smooth = false) {
  nextTick(() => {
    const el = messagesEl.value
    if (!el) return
    el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
  })
}

function autoResize() {
  const el = inputEl.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 180)}px`
}

function useSuggestion(text) {
  input.value = text
  nextTick(() => {
    autoResize()
    inputEl.value?.focus()
  })
}

function onKeydown(event) {
  if (event.key !== 'Enter') return
  if (event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  send()
}

// ---------- 会话操作 ----------
function selectConversation(id) {
  if (sending.value || id === activeId.value) return
  sidebarOpen.value = false
  router.push(`/chat/${id}`)
}

function startNewChat() {
  if (sending.value) return
  sidebarOpen.value = false
  if (!activeId.value && route.path === '/chat') {
    input.value = ''
    nextTick(() => {
      autoResize()
      inputEl.value?.focus()
    })
    return
  }
  router.push('/chat')
  nextTick(() => inputEl.value?.focus())
}

async function createConversationForQuestion(question) {
  const title = truncate(question, 26) || '新会话'
  const conv = await chatApi.createConversation(title)
  conversations.value.unshift(conv)
  activeId.value = conv.id
  loadedForId = conv.id
  messages.value = []
  justCreatedId = conv.id
  try {
    await router.replace(`/chat/${conv.id}`)
  } catch {
    justCreatedId = null
  }
  return conv
}

const renameTarget = ref(null)
const renameTitle = ref('')
const renameSaving = ref(false)

function openRename(conv) {
  if (sending.value) return
  renameTarget.value = conv
  renameTitle.value = conv.title || ''
}

async function submitRename() {
  const title = renameTitle.value.trim()
  if (!title) {
    notify('会话标题不能为空', 'error')
    return
  }
  const id = renameTarget.value?.id
  if (!id) return
  renameSaving.value = true
  try {
    const updated = await chatApi.renameConversation(id, title)
    const idx = conversations.value.findIndex((c) => c.id === id)
    if (idx >= 0) {
      conversations.value[idx] = {
        ...conversations.value[idx],
        ...(updated && typeof updated === 'object' ? updated : {}),
        title: updated?.title || title
      }
    }
    renameTarget.value = null
    notify('会话已重命名', 'success')
  } catch (error) {
    notifyError(error, '重命名失败')
  } finally {
    renameSaving.value = false
  }
}

const deleteTarget = ref(null)
const deleting = ref(false)

function askDelete(conv) {
  if (sending.value) return
  deleteTarget.value = conv
}

async function confirmDelete() {
  const conv = deleteTarget.value
  if (!conv) return
  deleting.value = true
  try {
    await chatApi.deleteConversation(conv.id)
    conversations.value = conversations.value.filter((c) => c.id !== conv.id)
    deleteTarget.value = null
    notify('会话已删除', 'success')
    if (activeId.value === conv.id) {
      resetOverlays()
      activeId.value = null
      loadedForId = null
      messages.value = []
      await router.replace('/chat')
    }
  } catch (error) {
    notifyError(error, '删除会话失败')
  } finally {
    deleting.value = false
  }
}

function logout() {
  abortController?.abort()
  auth.logout()
  router.replace('/login')
}

// ---------- Debug 开关 ----------
const debugSaving = ref(false)

async function onToggleDebug(event) {
  const target = event.target.checked
  const id = activeId.value
  if (!id || !isAdmin.value) {
    event.target.checked = debugEnabled.value
    return
  }
  debugSaving.value = true
  try {
    const updated = await chatApi.setDebug(id, target)
    const idx = conversations.value.findIndex((c) => c.id === id)
    if (idx >= 0) {
      conversations.value[idx] = {
        ...conversations.value[idx],
        ...(updated && typeof updated === 'object' ? updated : {}),
        debugEnabled: updated?.debugEnabled ?? target
      }
    }
    notify(target ? '已开启 Debug 模式：本会话后续回答将记录完整链路' : '已关闭 Debug 模式', 'success')
  } catch (error) {
    event.target.checked = debugEnabled.value
    notifyError(error, '切换 Debug 模式失败')
  } finally {
    debugSaving.value = false
  }
}

// ---------- 发送与流式回答 ----------
async function send() {
  const question = input.value.trim()
  if (!question || sending.value || loadingMessages.value) return
  if (question.length > 4000) {
    notify('问题过长，最多 4000 个字符', 'error')
    return
  }
  input.value = ''
  nextTick(autoResize)
  sending.value = true
  streamingText.value = ''

  let convId = activeId.value
  if (!convId) {
    try {
      const conv = await createConversationForQuestion(question)
      convId = conv.id
    } catch (error) {
      sending.value = false
      input.value = question
      nextTick(autoResize)
      notifyError(error, '创建会话失败')
      return
    }
  }

  messages.value.push({
    id: `temp-${Date.now()}`,
    role: 'user',
    content: question,
    createdAt: new Date().toISOString(),
    citations: [],
    usage: {}
  })
  scrollToBottom(true)

  const controller = new AbortController()
  abortController = controller
  let donePayload = null
  let failed = null
  let aborted = false
  try {
    await chatApi.streamMessage(convId, question, {
      signal: controller.signal,
      onDelta: (text) => {
        if (text) {
          streamingText.value += text
          scrollToBottom()
        }
      },
      onDone: (payload) => {
        donePayload = payload
      }
    })
  } catch (error) {
    if (error?.name === 'AbortError') aborted = true
    else failed = error
  }

  if (abortController === controller) abortController = null
  sending.value = false
  streamingText.value = ''
  loadConversations()

  if (activeId.value === convId) {
    if (failed) notifyError(failed, '发送失败')
    else if (aborted) notify('已停止生成', 'info')
    await loadMessages(convId, { silent: true })
    if (!aborted && !failed && donePayload?.answer && donePayload.answer.answered === false) {
      notify('未检索到足够相关的文档片段，本轮使用兜底回复', 'info', 4200)
    }
    if ((aborted || failed) && !messages.value.some((m) => m.role === 'user' && m.content === question)) {
      if (!input.value) {
        input.value = question
        nextTick(autoResize)
      }
    }
  } else if (failed) {
    notifyError(failed, '发送失败')
  }
}

function stopGeneration() {
  if (!sending.value) return
  abortController?.abort()
}

// ---------- 引用与调试链路 ----------
function openCitation(msg, citation) {
  citationList.value = msg.citations || []
  activeCitation.value = citation
  citationOpen.value = true
}

function selectCitation(citation) {
  activeCitation.value = citation
}

function openCitationsOfMessage(msg) {
  const first = msg.citations?.[0]
  if (first) openCitation(msg, first)
}

function openDebug(msg) {
  if (!msg.debugTrace) return
  debugTrace.value = msg.debugTrace
  debugMeta.value = `${formatDateTime(msg.createdAt)} · ${msg.model || '模型'} · ${formatNumber(msg.usage?.totalTokens)} tokens`
  debugOpen.value = true
}
</script>

<template>
  <div class="chat-shell">
    <!-- 侧边栏 -->
    <aside class="chat-sidebar" :class="{ open: sidebarOpen }">
      <div class="sidebar-brand">
        <span class="brand-logo">N</span>
        <div>
          <strong>normalAssistant</strong>
          <span>私有知识问答助手</span>
        </div>
        <button class="icon-btn sidebar-close" type="button" aria-label="关闭侧栏" @click="sidebarOpen = false">
          <AppIcon name="close" :size="18" />
        </button>
      </div>

      <button class="btn btn-primary btn-block new-chat-btn" type="button" :disabled="sending" @click="startNewChat">
        <AppIcon name="plus" :size="17" /> 新建会话
      </button>

      <div class="conv-section-title">
        <span>会话列表</span>
        <span class="conv-count">{{ conversations.length }}</span>
      </div>

      <div class="conv-list">
        <div v-if="loadingConversations" class="conv-loading"><span class="spinner"></span> 加载中…</div>
        <div v-else-if="!conversations.length" class="conv-empty">
          还没有会话<br />
          发送第一条消息即可创建
        </div>
        <div
          v-for="conv in conversations"
          :key="conv.id"
          class="conv-item"
          :class="{ active: conv.id === activeId, disabled: sending }"
          @click="selectConversation(conv.id)"
        >
          <span class="conv-icon"><AppIcon name="chat" :size="15" /></span>
          <div class="conv-main">
            <div class="conv-title">
              <span class="conv-title-text">{{ conv.title || '未命名会话' }}</span>
              <span v-if="conv.debugEnabled" class="debug-tag">DEBUG</span>
            </div>
            <div class="conv-time">{{ formatDateTime(conv.updatedAt) }}</div>
          </div>
          <div class="conv-actions" @click.stop>
            <button class="icon-btn icon-btn-sm" type="button" title="重命名" :disabled="sending" @click="openRename(conv)">
              <AppIcon name="edit" :size="14" />
            </button>
            <button class="icon-btn icon-btn-sm danger" type="button" title="删除" :disabled="sending" @click="askDelete(conv)">
              <AppIcon name="trash" :size="14" />
            </button>
          </div>
        </div>
      </div>

      <div class="sidebar-foot">
        <div class="user-card">
          <span class="avatar">{{ initial }}</span>
          <div class="user-meta">
            <strong>{{ user?.username }}</strong>
            <span class="user-role">{{ roleLabel(user?.role) }}</span>
          </div>
          <button class="icon-btn sidebar-logout" type="button" title="退出登录" @click="logout">
            <AppIcon name="logout" :size="17" />
          </button>
        </div>
        <router-link v-if="isAdmin" to="/manage" class="manage-link">
          <AppIcon name="grid" :size="16" /> 管理后台
        </router-link>
      </div>
    </aside>

    <div v-if="sidebarOpen" class="sidebar-overlay" @click="sidebarOpen = false"></div>

    <!-- 主区域 -->
    <main class="chat-main">
      <header class="chat-header">
        <button class="icon-btn mobile-menu" type="button" aria-label="打开会话列表" @click="sidebarOpen = true">
          <AppIcon name="menu" :size="20" />
        </button>
        <div class="chat-title-wrap">
          <h1>{{ activeConversation?.title || '新会话' }}</h1>
          <p v-if="activeConversation">
            创建于 {{ formatDateTime(activeConversation.createdAt) }} · 共 {{ messages.length }} 条消息
          </p>
          <p v-else>向私有知识库提问，开启一段新对话</p>
        </div>
        <div class="chat-header-actions">
          <label
            v-if="isAdmin"
            class="debug-switch"
            :class="{ disabled: !activeId || sending || debugSaving }"
            :title="activeId ? '仅管理员可见：开启后记录本会话每次回答的完整检索与生成链路' : '发送第一条消息创建会话后可开启'"
          >
            <input
              type="checkbox"
              :checked="debugEnabled"
              :disabled="!activeId || sending || debugSaving"
              @change="onToggleDebug"
            />
            <span class="switch-track"><span class="switch-thumb"></span></span>
            <span class="debug-switch-text">Debug 模式</span>
          </label>
          <span v-if="isAdmin && !activeId" class="hint">创建会话后可开启 Debug</span>
        </div>
      </header>

      <div ref="messagesEl" class="messages-scroll">
        <div class="messages-inner">
          <div v-if="loadingMessages" class="loading-line"><span class="spinner"></span> 加载消息…</div>

          <template v-else>
            <!-- 欢迎页 -->
            <div v-if="!messages.length && !sending" class="welcome">
              <div class="welcome-badge"><AppIcon name="sparkles" :size="26" /></div>
              <h2>{{ activeId ? '继续向知识库提问' : '今天想了解什么？' }}</h2>
              <p>
                回答会优先引用已入库的文档片段，并附带 [1]、[2] 引用标记，点击即可查看原文、版本与章节。
              </p>
              <div class="suggestion-grid">
                <button
                  v-for="item in SUGGESTIONS"
                  :key="item"
                  type="button"
                  class="suggestion-card"
                  @click="useSuggestion(item)"
                >
                  <AppIcon name="search" :size="15" />
                  <span>{{ item }}</span>
                </button>
              </div>
            </div>

            <!-- 消息列表 -->
            <template v-for="msg in messages" :key="msg.id">
              <div class="msg-row" :class="msg.role">
                <span class="msg-avatar" :class="msg.role">
                  <template v-if="msg.role === 'assistant'">N</template>
                  <template v-else>{{ initial }}</template>
                </span>
                <div class="msg-body">
                  <div class="msg-meta">
                    <span class="msg-author">{{ msg.role === 'assistant' ? '知识库助手' : user?.username }}</span>
                    <span class="msg-time">{{ formatTime(msg.createdAt) }}</span>
                  </div>
                  <div class="msg-bubble" :class="msg.role">
                    <AnswerContent
                      v-if="msg.role === 'assistant'"
                      :content="msg.content"
                      :citations="msg.citations || []"
                      @cite="openCitation(msg, $event)"
                    />
                    <div v-else class="user-text">{{ msg.content }}</div>
                  </div>
                  <div v-if="msg.role === 'assistant'" class="msg-foot">
                    <span v-if="msg.model === 'none'" class="badge badge-amber">知识库未命中</span>
                    <span v-if="msg.model && msg.model !== 'none'" class="badge badge-gray">{{ msg.model }}</span>
                    <button
                      v-if="msg.citations?.length"
                      type="button"
                      class="meta-btn"
                      @click="openCitationsOfMessage(msg)"
                    >
                      <AppIcon name="book" :size="13" /> 引用 {{ msg.citations.length }} 条
                    </button>
                    <span v-if="msg.usage?.totalTokens" class="meta-text">
                      tokens {{ formatNumber(msg.usage.totalTokens) }}（{{ formatNumber(msg.usage.promptTokens) }} + {{ formatNumber(msg.usage.completionTokens) }}）
                    </span>
                    <span v-if="msg.latencyMs !== null && msg.latencyMs !== undefined" class="meta-text">
                      耗时 {{ formatDuration(msg.latencyMs) }}
                    </span>
                    <button v-if="isAdmin && msg.debugTrace" type="button" class="debug-link" @click="openDebug(msg)">
                      <AppIcon name="activity" :size="13" /> 查看调试链路
                    </button>
                  </div>
                </div>
              </div>
            </template>

            <!-- 流式生成中 -->
            <div v-if="sending" class="msg-row assistant">
              <span class="msg-avatar assistant">N</span>
              <div class="msg-body">
                <div class="msg-meta">
                  <span class="msg-author">知识库助手</span>
                  <span class="msg-time streaming-label">检索并生成中…</span>
                </div>
                <div class="msg-bubble assistant">
                  <div v-if="streamingText" class="streaming-text">{{ streamingText }}<span class="cursor"></span></div>
                  <div v-else class="typing"><span></span><span></span><span></span></div>
                </div>
              </div>
            </div>
          </template>
        </div>
      </div>

      <footer class="composer-wrap">
        <div class="composer">
          <textarea
            ref="inputEl"
            v-model="input"
            class="composer-input"
            rows="1"
            placeholder="输入你的问题，Enter 发送，Shift + Enter 换行"
            :disabled="sending || loadingMessages"
            @input="autoResize"
            @keydown="onKeydown"
          ></textarea>
          <button v-if="sending" type="button" class="send-btn stop" title="停止生成" @click="stopGeneration">
            <AppIcon name="stop" :size="15" />
          </button>
          <button
            v-else
            type="button"
            class="send-btn"
            title="发送"
            :disabled="!input.trim() || loadingMessages"
            @click="send"
          >
            <AppIcon name="send" :size="17" />
          </button>
        </div>
        <p class="composer-tip">回答基于已入库文档生成，请通过引用核对原文 · Enter 发送 / Shift + Enter 换行</p>
      </footer>
    </main>

    <!-- 重命名弹窗 -->
    <BaseModal :open="Boolean(renameTarget)" title="重命名会话" width="420px" @close="renameTarget = null">
      <form @submit.prevent="submitRename">
        <div class="field">
          <label class="label" for="rename-input">会话标题</label>
          <input
            id="rename-input"
            v-model="renameTitle"
            class="input"
            type="text"
            maxlength="80"
            placeholder="请输入会话标题"
          />
        </div>
        <div class="form-actions">
          <button type="button" class="btn" @click="renameTarget = null">取消</button>
          <button type="submit" class="btn btn-primary" :disabled="renameSaving || !renameTitle.trim()">
            {{ renameSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </form>
    </BaseModal>

    <!-- 删除确认 -->
    <BaseModal :open="Boolean(deleteTarget)" title="删除会话" width="420px" @close="deleteTarget = null">
      <p class="delete-text">
        确定删除会话「<strong>{{ deleteTarget?.title || '未命名会话' }}</strong>」吗？
      </p>
      <p class="delete-warn">会话及其全部聊天记录、引用与调试链路将被永久删除，无法恢复。</p>
      <div class="form-actions">
        <button type="button" class="btn" :disabled="deleting" @click="deleteTarget = null">取消</button>
        <button type="button" class="btn btn-danger" :disabled="deleting" @click="confirmDelete">
          {{ deleting ? '删除中…' : '确认删除' }}
        </button>
      </div>
    </BaseModal>

    <!-- 引用详情抽屉 -->
    <CitationDrawer
      :open="citationOpen"
      :citation="activeCitation"
      :citations="citationList"
      @select="selectCitation"
      @close="citationOpen = false"
    />

    <!-- 调试链路抽屉 -->
    <BaseDrawer
      :open="debugOpen"
      title="调试链路 Debug Trace"
      :subtitle="debugMeta"
      width="700px"
      @close="debugOpen = false"
    >
      <DebugTracePanel :trace="debugTrace" />
    </BaseDrawer>
  </div>
</template>

<style scoped>
.chat-shell {
  height: 100%;
  display: flex;
  background: var(--bg);
  overflow: hidden;
}

/* ---------- Sidebar ---------- */
.chat-sidebar {
  width: 288px;
  flex: none;
  background: var(--sidebar-bg);
  color: var(--sidebar-text);
  display: flex;
  flex-direction: column;
  padding: 16px 12px 12px;
  min-height: 0;
  z-index: 40;
}
.sidebar-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 6px 16px;
}
.brand-logo {
  width: 36px;
  height: 36px;
  border-radius: 11px;
  background: linear-gradient(135deg, #2dd4bf, #0d9488);
  color: #042f2e;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 800;
  font-size: 18px;
  flex: none;
}
.sidebar-brand strong {
  display: block;
  color: #f1f5f9;
  font-size: 14px;
  letter-spacing: 0.01em;
}
.sidebar-brand span {
  display: block;
  font-size: 11px;
  color: var(--sidebar-muted);
}
.sidebar-close {
  display: none;
  margin-left: auto;
  color: var(--sidebar-muted);
}
.sidebar-close:hover {
  background: rgba(148, 163, 184, 0.14);
  color: #fff;
}
.new-chat-btn {
  background: #14b8a6;
  border-color: #14b8a6;
  color: #042f2e;
  font-weight: 700;
  box-shadow: none;
  margin-bottom: 18px;
}
.new-chat-btn:hover:not(:disabled) {
  background: #2dd4bf;
  border-color: #2dd4bf;
}
.conv-section-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 8px 8px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--sidebar-muted);
}
.conv-count {
  padding: 0 6px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.16);
  font-size: 11px;
  color: #cbd5e1;
}
.conv-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-right: 2px;
  min-height: 0;
}
.conv-list::-webkit-scrollbar-thumb {
  background: rgba(148, 163, 184, 0.22);
}
.conv-loading,
.conv-empty {
  padding: 26px 12px;
  text-align: center;
  font-size: 12px;
  color: var(--sidebar-muted);
  line-height: 1.8;
}
.conv-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}
.conv-item {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 8px;
  border-radius: 10px;
  cursor: pointer;
  transition: background 0.14s ease;
  border: 1px solid transparent;
}
.conv-item:hover {
  background: var(--sidebar-bg-soft);
}
.conv-item.active {
  background: rgba(20, 184, 166, 0.14);
  border-color: rgba(45, 212, 191, 0.28);
}
.conv-item.disabled {
  cursor: not-allowed;
  opacity: 0.72;
}
.conv-icon {
  width: 28px;
  height: 28px;
  border-radius: 8px;
  background: rgba(148, 163, 184, 0.12);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #94a3b8;
  flex: none;
}
.conv-item.active .conv-icon {
  background: rgba(45, 212, 191, 0.18);
  color: #5eead4;
}
.conv-main {
  flex: 1;
  min-width: 0;
}
.conv-title {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
}
.conv-title-text {
  font-size: 13px;
  font-weight: 500;
  color: #e2e8f0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.conv-item.active .conv-title-text {
  color: #f0fdfa;
  font-weight: 600;
}
.debug-tag {
  flex: none;
  font-size: 9px;
  font-weight: 800;
  letter-spacing: 0.04em;
  padding: 1px 4px;
  border-radius: 4px;
  background: rgba(251, 191, 36, 0.18);
  color: #fbbf24;
}
.conv-time {
  font-size: 11px;
  color: #64748b;
  margin-top: 1px;
}
.conv-actions {
  display: flex;
  gap: 2px;
  opacity: 0;
  transition: opacity 0.14s ease;
  flex: none;
}
.conv-item:hover .conv-actions,
.conv-item.active .conv-actions {
  opacity: 1;
}
.icon-btn-sm {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  color: #94a3b8;
}
.icon-btn-sm:hover:not(:disabled) {
  background: rgba(148, 163, 184, 0.18);
  color: #f1f5f9;
}
.icon-btn-sm.danger:hover:not(:disabled) {
  background: rgba(248, 113, 113, 0.16);
  color: #fca5a5;
}
.sidebar-foot {
  padding-top: 10px;
  border-top: 1px solid rgba(148, 163, 184, 0.16);
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.user-card {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 4px 4px;
}
.avatar {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: linear-gradient(135deg, #38bdf8, #6366f1);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 13px;
  flex: none;
}
.user-meta {
  flex: 1;
  min-width: 0;
}
.user-meta strong {
  display: block;
  color: #f1f5f9;
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.user-role {
  font-size: 11px;
  color: var(--sidebar-muted);
}
.sidebar-logout {
  color: #94a3b8;
}
.sidebar-logout:hover {
  background: rgba(248, 113, 113, 0.16);
  color: #fca5a5;
}
.manage-link {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 10px;
  background: rgba(148, 163, 184, 0.12);
  color: #cbd5e1;
  font-size: 13px;
  font-weight: 600;
  transition: all 0.15s ease;
}
.manage-link:hover {
  background: rgba(45, 212, 191, 0.16);
  color: #5eead4;
}
.sidebar-overlay {
  display: none;
}

/* ---------- Main ---------- */
.chat-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.chat-header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 26px;
  border-bottom: 1px solid var(--border);
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(8px);
  flex: none;
}
.mobile-menu {
  display: none;
}
.chat-title-wrap {
  flex: 1;
  min-width: 0;
}
.chat-title-wrap h1 {
  font-size: 16px;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.chat-title-wrap p {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 1px;
}
.chat-header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}
.debug-switch {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  user-select: none;
  font-size: 13px;
  color: var(--text-soft);
  font-weight: 500;
}
.debug-switch.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.debug-switch input {
  position: absolute;
  opacity: 0;
  width: 0;
  height: 0;
}
.switch-track {
  width: 36px;
  height: 20px;
  border-radius: 999px;
  background: #cbd5e1;
  position: relative;
  transition: background 0.18s ease;
  display: inline-block;
}
.switch-thumb {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.25);
  transition: transform 0.18s ease;
}
.debug-switch input:checked + .switch-track {
  background: #f59e0b;
}
.debug-switch input:checked + .switch-track .switch-thumb {
  transform: translateX(16px);
}
.debug-switch input:focus-visible + .switch-track {
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.25);
}

/* ---------- Messages ---------- */
.messages-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 26px 20px 10px;
  min-height: 0;
  scroll-behavior: auto;
}
.messages-inner {
  max-width: 820px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 22px;
}
.welcome {
  text-align: center;
  padding: 56px 16px 30px;
  display: flex;
  flex-direction: column;
  align-items: center;
}
.welcome-badge {
  width: 58px;
  height: 58px;
  border-radius: 18px;
  background: linear-gradient(135deg, #ccfbf1, #dbeafe);
  color: var(--primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 18px;
  box-shadow: 0 8px 24px rgba(15, 118, 110, 0.12);
}
.welcome h2 {
  font-size: 26px;
  font-weight: 750;
  letter-spacing: -0.02em;
  margin-bottom: 10px;
}
.welcome p {
  max-width: 520px;
  color: var(--text-soft);
  font-size: 14px;
  line-height: 1.75;
}
.suggestion-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-top: 28px;
  width: min(640px, 100%);
}
.suggestion-card {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 12px 14px;
  border-radius: 12px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-soft);
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: all 0.15s ease;
  box-shadow: var(--shadow-sm);
}
.suggestion-card:hover {
  border-color: var(--primary);
  color: var(--primary-ink);
  background: #f0fdfa;
  transform: translateY(-1px);
}
.suggestion-card .app-icon {
  color: var(--primary);
}

.msg-row {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.msg-row.user {
  flex-direction: row-reverse;
}
.msg-avatar {
  width: 34px;
  height: 34px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 13px;
  flex: none;
  margin-top: 22px;
}
.msg-avatar.assistant {
  background: linear-gradient(135deg, #0f766e, #14b8a6);
  color: #ecfeff;
}
.msg-avatar.user {
  background: linear-gradient(135deg, #38bdf8, #6366f1);
  color: #fff;
}
.msg-body {
  min-width: 0;
  max-width: min(86%, 720px);
  display: flex;
  flex-direction: column;
}
.msg-row.user .msg-body {
  align-items: flex-end;
}
.msg-meta {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 5px;
  padding: 0 2px;
}
.msg-row.user .msg-meta {
  flex-direction: row-reverse;
}
.msg-author {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--text-soft);
}
.msg-time {
  font-size: 11px;
  color: var(--text-muted);
}
.streaming-label {
  color: var(--primary);
}
.msg-bubble {
  padding: 13px 16px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 1.75;
  box-shadow: var(--shadow-sm);
}
.msg-bubble.assistant {
  background: var(--surface);
  border: 1px solid var(--border);
  border-top-left-radius: 5px;
  color: var(--text);
}
.msg-bubble.user {
  background: linear-gradient(135deg, #0f766e, #0e7490);
  color: #f0fdfa;
  border-top-right-radius: 5px;
  box-shadow: 0 4px 14px rgba(15, 118, 110, 0.2);
}
.user-text {
  white-space: pre-wrap;
  word-break: break-word;
}
.msg-foot {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 7px;
  padding: 0 2px;
}
.meta-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 7px;
  border: 1px solid var(--primary-soft);
  background: #f0fdfa;
  color: var(--primary-ink);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s ease;
}
.meta-btn:hover {
  background: var(--primary);
  border-color: var(--primary);
  color: #fff;
}
.meta-text {
  font-size: 11.5px;
  color: var(--text-muted);
}
.debug-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: none;
  background: transparent;
  padding: 2px 4px;
  color: #b45309;
  font-size: 11.5px;
  font-weight: 700;
  cursor: pointer;
  border-radius: 6px;
}
.debug-link:hover {
  background: var(--warning-soft);
  text-decoration: underline;
}
.streaming-text {
  white-space: pre-wrap;
  word-break: break-word;
}
.cursor {
  display: inline-block;
  width: 7px;
  height: 15px;
  margin-left: 2px;
  background: var(--primary);
  vertical-align: -2px;
  border-radius: 1px;
  animation: blink 0.9s steps(2, start) infinite;
}
@keyframes blink {
  to {
    visibility: hidden;
  }
}
.typing {
  display: inline-flex;
  gap: 5px;
  padding: 4px 0;
}
.typing span {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #94a3b8;
  animation: bounce 1.2s infinite ease-in-out;
}
.typing span:nth-child(2) {
  animation-delay: 0.15s;
}
.typing span:nth-child(3) {
  animation-delay: 0.3s;
}
@keyframes bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.5;
  }
  30% {
    transform: translateY(-5px);
    opacity: 1;
  }
}

/* ---------- Composer ---------- */
.composer-wrap {
  flex: none;
  padding: 12px 20px 16px;
  background: linear-gradient(180deg, rgba(245, 247, 251, 0), var(--bg) 28%);
}
.composer {
  max-width: 820px;
  margin: 0 auto;
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 10px 10px 10px 16px;
  border: 1px solid var(--border-strong);
  border-radius: 18px;
  background: var(--surface);
  box-shadow: 0 8px 26px rgba(15, 23, 42, 0.07);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.composer:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(20, 184, 166, 0.12), 0 8px 26px rgba(15, 23, 42, 0.07);
}
.composer-input {
  flex: 1;
  border: none;
  outline: none;
  resize: none;
  background: transparent;
  padding: 5px 0;
  line-height: 1.6;
  font-size: 14px;
  max-height: 180px;
  min-height: 30px;
}
.composer-input:disabled {
  opacity: 0.65;
}
.send-btn {
  width: 38px;
  height: 38px;
  border-radius: 12px;
  border: none;
  background: var(--primary);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex: none;
  transition: all 0.15s ease;
}
.send-btn:hover:not(:disabled) {
  background: var(--primary-hover);
}
.send-btn:disabled {
  background: #e2e8f0;
  color: #94a3b8;
  cursor: not-allowed;
}
.send-btn.stop {
  background: #ef4444;
  color: #fff;
}
.send-btn.stop:hover {
  background: #dc2626;
}
.composer-tip {
  max-width: 820px;
  margin: 8px auto 0;
  text-align: center;
  font-size: 11.5px;
  color: var(--text-muted);
}

.delete-text {
  font-size: 14px;
  line-height: 1.7;
  color: var(--text);
}
.delete-warn {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--danger);
  line-height: 1.6;
}

@media (max-width: 860px) {
  .chat-sidebar {
    position: fixed;
    inset: 0 auto 0 0;
    transform: translateX(-105%);
    transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
    box-shadow: 14px 0 40px rgba(15, 23, 42, 0.3);
  }
  .chat-sidebar.open {
    transform: translateX(0);
  }
  .sidebar-close {
    display: inline-flex;
  }
  .sidebar-overlay {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(15, 23, 42, 0.42);
    z-index: 35;
  }
  .mobile-menu {
    display: inline-flex;
  }
  .chat-header {
    padding: 12px 14px;
  }
  .messages-scroll {
    padding: 18px 12px 8px;
  }
  .msg-body {
    max-width: calc(100% - 44px);
  }
  .suggestion-grid {
    grid-template-columns: 1fr;
  }
  .composer-wrap {
    padding: 8px 12px 12px;
  }
  .debug-switch-text {
    display: none;
  }
}
</style>
