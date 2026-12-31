<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import { configsApi, manageConversationsApi } from '../../api/index.js'
import { formatDateTime, truncate } from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const loading = ref(false)
const loaded = ref(false)
const overview = ref({ definitions: [], global: [], conversationOverrides: [] })
const conversations = ref([])

const drafts = reactive({})
const savingKey = ref('')
const deletingKey = ref('')

const convForm = reactive({ conversationId: '', key: '', value: '' })
const addingLocal = ref(false)
const deletingLocalId = ref('')

function applyOverview(data) {
  const normalized = {
    definitions: data?.definitions || [],
    global: data?.global || [],
    conversationOverrides: data?.conversationOverrides || []
  }
  overview.value = normalized
  const globalMap = new Map(normalized.global.map((e) => [e.configKey, e]))
  for (const def of normalized.definitions) {
    const entry = globalMap.get(def.key)
    drafts[def.key] = entry ? entry.configValue : def.defaultValue
  }
  if (!convForm.key && normalized.definitions.length) {
    convForm.key = normalized.definitions[0].key
  }
}

async function loadConfigs() {
  loading.value = true
  try {
    const data = await configsApi.get()
    applyOverview(data)
  } catch (error) {
    notifyError(error, '加载运行参数失败')
  } finally {
    loading.value = false
    loaded.value = true
  }
}

async function loadConversations() {
  try {
    const list = await manageConversationsApi.list()
    conversations.value = Array.isArray(list) ? list : []
  } catch {
    conversations.value = []
  }
}

onMounted(async () => {
  await Promise.all([loadConfigs(), loadConversations()])
})

const globalMap = computed(() => new Map((overview.value.global || []).map((e) => [e.configKey, e])))
const convMap = computed(() => {
  const map = new Map()
  for (const c of conversations.value) map.set(c.id, c)
  return map
})

const rows = computed(() =>
  (overview.value.definitions || []).map((def) => ({
    ...def,
    override: globalMap.value.get(def.key) || null,
    draft: drafts[def.key] ?? def.defaultValue
  }))
)

const typeLabel = {
  int: '整数',
  long: '长整数',
  double: '小数'
}

function rangeText(def) {
  const fmt = (n) => (Number.isInteger(Number(n)) ? String(Number(n)) : String(n))
  return `${fmt(def.min)} ~ ${fmt(def.max)}`
}

function isDirty(def) {
  const entry = globalMap.value.get(def.key)
  const current = entry ? entry.configValue : def.defaultValue
  return String(drafts[def.key] ?? '').trim() !== String(current)
}

async function saveGlobal(row) {
  const raw = String(drafts[row.key] ?? '').trim()
  if (!raw) {
    notify(`${row.key} 不能为空`, 'error')
    return
  }
  savingKey.value = row.key
  try {
    const data = await configsApi.putGlobal({ [row.key]: raw })
    applyOverview(data)
    notify(`已保存全局参数 ${row.key}`, 'success')
  } catch (error) {
    notifyError(error, '保存失败')
  } finally {
    savingKey.value = ''
  }
}

async function clearGlobal(row) {
  if (!row.override) return
  deletingKey.value = row.key
  try {
    const data = await configsApi.deleteGlobal(row.key)
    applyOverview(data)
    notify(`已清除 ${row.key} 的全局覆盖，恢复默认值`, 'success')
  } catch (error) {
    notifyError(error, '清除覆盖失败')
  } finally {
    deletingKey.value = ''
  }
}

function restoreDraft(row) {
  const entry = globalMap.value.get(row.key)
  drafts[row.key] = entry ? entry.configValue : row.defaultValue
}

const overrideRows = computed(() => {
  const defMap = new Map((overview.value.definitions || []).map((d) => [d.key, d]))
  return [...(overview.value.conversationOverrides || [])]
    .sort((a, b) => (a.scopeId - b.scopeId) || a.configKey.localeCompare(b.configKey))
    .map((entry) => {
      const conv = convMap.value.get(entry.scopeId)
      return {
        ...entry,
        conversationTitle: conv?.title || `会话 #${entry.scopeId}`,
        definition: defMap.get(entry.configKey) || null
      }
    })
})

async function addLocalOverride() {
  const convId = convForm.conversationId ? Number(convForm.conversationId) : null
  const key = convForm.key
  const raw = String(convForm.value ?? '').trim()
  if (!convId) {
    notify('请选择要覆盖的会话', 'error')
    return
  }
  if (!key) {
    notify('请选择参数', 'error')
    return
  }
  if (!raw) {
    notify('请输入参数值', 'error')
    return
  }
  addingLocal.value = true
  try {
    const data = await configsApi.putConversation(convId, { [key]: raw })
    applyOverview(data)
    convForm.value = ''
    notify(`已为会话 #${convId} 设置 ${key} 覆盖（local 优先）`, 'success')
  } catch (error) {
    notifyError(error, '设置会话覆盖失败')
  } finally {
    addingLocal.value = false
  }
}

async function deleteLocalOverride(entry) {
  const token = `${entry.scopeId}-${entry.configKey}`
  deletingLocalId.value = token
  try {
    const data = await configsApi.deleteConversation(entry.scopeId, entry.configKey)
    applyOverview(data)
    notify(`已移除会话 #${entry.scopeId} 的 ${entry.configKey} 覆盖`, 'success')
  } catch (error) {
    notifyError(error, '移除会话覆盖失败')
  } finally {
    deletingLocalId.value = ''
  }
}

function selectedDefinition() {
  return (overview.value.definitions || []).find((d) => d.key === convForm.key) || null
}
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">运行参数</h1>
        <p class="page-sub">管理检索、rerank、上下文与配额参数：application.yml 默认值 → global 全局覆盖 → conversation 会话级覆盖（local 优先）</p>
      </div>
      <button class="btn" type="button" :disabled="loading" @click="loadConfigs">
        <span v-if="loading" class="spinner"></span>
        <AppIcon v-else name="refresh" :size="16" /> 刷新
      </button>
    </div>

    <div class="precedence-banner">
      <div class="prec-step"><span class="prec-tag">1</span><div><strong>默认值</strong><span>application.yml</span></div></div>
      <AppIcon name="chevronRight" :size="16" class="prec-arrow" />
      <div class="prec-step"><span class="prec-tag">2</span><div><strong>Global 覆盖</strong><span>全站生效</span></div></div>
      <AppIcon name="chevronRight" :size="16" class="prec-arrow" />
      <div class="prec-step highlight"><span class="prec-tag">3</span><div><strong>会话 Local 覆盖</strong><span>优先级最高</span></div></div>
    </div>

    <div class="mini-stats">
      <div class="mini-stat"><span>参数定义</span><strong>{{ overview.definitions.length }}</strong></div>
      <div class="mini-stat"><span>Global 覆盖</span><strong>{{ overview.global.length }}</strong></div>
      <div class="mini-stat"><span>会话级覆盖</span><strong>{{ overview.conversationOverrides.length }}</strong></div>
      <div class="mini-stat"><span>可覆盖会话</span><strong>{{ conversations.length }}</strong></div>
    </div>

    <!-- Global 参数 -->
    <section class="card card-pad section-block">
      <div class="section-head">
        <div>
          <h2 class="card-title"><AppIcon name="sliders" :size="17" /> Global 参数</h2>
          <p class="hint">每行单独保存；保存后立即对后续检索/生成生效。清除覆盖后恢复 application.yml 默认值。</p>
        </div>
      </div>

      <div v-if="loading && !loaded" class="loading-line"><span class="spinner"></span> 加载参数定义…</div>
      <div v-else-if="!rows.length" class="empty-state"><strong>没有参数定义</strong></div>
      <div v-else class="param-list">
        <div v-for="row in rows" :key="row.key" class="param-row" :class="{ overridden: Boolean(row.override) }">
          <div class="param-info">
            <div class="param-key-line">
              <code class="param-key">{{ row.key }}</code>
              <span class="badge badge-gray">{{ typeLabel[row.valueType] || row.valueType }}</span>
              <span class="badge badge-blue">范围 {{ rangeText(row) }}</span>
              <span v-if="row.override" class="badge badge-amber">全局覆盖中</span>
              <span v-else class="badge badge-gray">使用默认值</span>
            </div>
            <p class="param-desc">{{ row.description }}</p>
            <div class="param-meta">
              <span>默认值 <strong>{{ row.defaultValue }}</strong></span>
              <span v-if="row.override">覆盖值 <strong>{{ row.override.configValue }}</strong> · 更新于 {{ formatDateTime(row.override.updatedAt) }}</span>
            </div>
          </div>
          <div class="param-controls">
            <input
              v-model="drafts[row.key]"
              class="input param-input"
              :class="{ dirty: isDirty(row) }"
              type="text"
              :placeholder="row.defaultValue"
              @keydown.enter.prevent="saveGlobal(row)"
            />
            <div class="param-btns">
              <button
                class="btn btn-sm btn-primary"
                type="button"
                :disabled="savingKey === row.key || deletingKey === row.key"
                @click="saveGlobal(row)"
              >
                <span v-if="savingKey === row.key" class="spinner spinner-light"></span>
                {{ savingKey === row.key ? '保存中…' : '保存' }}
              </button>
              <button
                v-if="row.override"
                class="btn btn-sm"
                type="button"
                :disabled="deletingKey === row.key || savingKey === row.key"
                @click="clearGlobal(row)"
              >
                {{ deletingKey === row.key ? '清除中…' : '清除覆盖' }}
              </button>
              <button v-if="isDirty(row)" class="btn btn-sm btn-ghost" type="button" @click="restoreDraft(row)">还原输入</button>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 会话级覆盖 -->
    <section class="card card-pad section-block">
      <div class="section-head">
        <div>
          <h2 class="card-title"><AppIcon name="chat" :size="17" /> 会话级 Local 覆盖</h2>
          <p class="hint">只对指定会话生效，同一参数同时存在 global 与 local 时以 local 为准；适合单独调试某个会话的检索参数或 token 配额。</p>
        </div>
      </div>

      <form class="local-form" @submit.prevent="addLocalOverride">
        <div class="local-field grow">
          <label class="label" for="local-conv">会话</label>
          <select id="local-conv" v-model="convForm.conversationId" class="select">
            <option value="">请选择会话</option>
            <option v-for="conv in conversations" :key="conv.id" :value="conv.id">
              {{ truncate(conv.title || '未命名会话', 28) }}（#{{ conv.id }} · {{ formatDateTime(conv.updatedAt) }}）
            </option>
          </select>
        </div>
        <div class="local-field">
          <label class="label" for="local-key">参数</label>
          <select id="local-key" v-model="convForm.key" class="select">
            <option v-for="def in overview.definitions" :key="def.key" :value="def.key">{{ def.key }}</option>
          </select>
        </div>
        <div class="local-field value-field">
          <label class="label" for="local-value">值</label>
          <input id="local-value" v-model="convForm.value" class="input" type="text" placeholder="输入覆盖值" />
        </div>
        <button class="btn btn-primary local-submit" type="submit" :disabled="addingLocal || !conversations.length">
          <span v-if="addingLocal" class="spinner spinner-light"></span>
          <AppIcon v-else name="plus" :size="16" /> {{ addingLocal ? '保存中…' : '添加会话覆盖' }}
        </button>
      </form>
      <p v-if="selectedDefinition()" class="hint local-hint">
        {{ selectedDefinition().description }}；类型 {{ typeLabel[selectedDefinition().valueType] || selectedDefinition().valueType }}，范围 {{ rangeText(selectedDefinition()) }}，默认值 {{ selectedDefinition().defaultValue }}
      </p>
      <p v-if="!conversations.length" class="hint local-hint">当前还没有任何会话可覆盖，用户发起对话后再来设置。</p>

      <div v-if="!overrideRows.length" class="empty-state small">
        <strong>暂无会话级覆盖</strong>
        所有会话均使用 global 覆盖或默认参数。
      </div>
      <div v-else class="table-wrap local-table">
        <table class="data-table">
          <thead>
            <tr>
              <th>会话</th>
              <th>参数</th>
              <th>覆盖值</th>
              <th>描述</th>
              <th>更新时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in overrideRows" :key="`${entry.scopeId}-${entry.configKey}`">
              <td>
                <router-link :to="{ name: 'manage-conversations', query: { conversationId: entry.scopeId } }" class="conv-link">
                  {{ truncate(entry.conversationTitle, 26) }}
                </router-link>
                <div class="muted mono">#{{ entry.scopeId }}</div>
              </td>
              <td><code class="param-key">{{ entry.configKey }}</code></td>
              <td><strong class="override-val">{{ entry.configValue }}</strong></td>
              <td class="soft desc-cell">{{ entry.definition?.description || '—' }}</td>
              <td class="soft">{{ formatDateTime(entry.updatedAt) }}</td>
              <td>
                <button
                  class="btn btn-sm btn-danger-ghost"
                  type="button"
                  :disabled="deletingLocalId === `${entry.scopeId}-${entry.configKey}`"
                  @click="deleteLocalOverride(entry)"
                >
                  {{ deletingLocalId === `${entry.scopeId}-${entry.configKey}` ? '移除中…' : '移除' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.precedence-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.prec-step {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 6px 12px;
  border-radius: 9px;
  background: var(--surface-muted);
}
.prec-step.highlight {
  background: var(--primary-soft);
}
.prec-tag {
  width: 21px;
  height: 21px;
  border-radius: 7px;
  background: #fff;
  border: 1px solid var(--border);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 800;
  color: var(--text-soft);
  flex: none;
}
.prec-step.highlight .prec-tag {
  background: var(--primary);
  border-color: var(--primary);
  color: #fff;
}
.prec-step strong {
  display: block;
  font-size: 12.5px;
  font-weight: 700;
}
.prec-step span:not(.prec-tag) {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}
.prec-arrow {
  color: var(--text-muted);
}
.mini-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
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
.section-block {
  margin-bottom: 16px;
}
.section-head {
  margin-bottom: 14px;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.param-list {
  display: flex;
  flex-direction: column;
  gap: 0;
  border: 1px solid var(--border);
  border-radius: 12px;
  overflow: hidden;
}
.param-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--border);
  background: var(--surface);
}
.param-row:last-child {
  border-bottom: none;
}
.param-row.overridden {
  background: #fffdf7;
}
.param-info {
  flex: 1;
  min-width: 0;
}
.param-key-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.param-key {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
  background: #f1f5f9;
  padding: 2px 7px;
  border-radius: 6px;
}
.param-desc {
  font-size: 12.5px;
  color: var(--text-soft);
  margin-top: 5px;
  line-height: 1.55;
}
.param-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  font-size: 11.5px;
  color: var(--text-muted);
  margin-top: 4px;
}
.param-meta strong {
  color: var(--text-soft);
  font-weight: 700;
}
.param-controls {
  display: flex;
  flex-direction: column;
  gap: 7px;
  width: 280px;
  flex: none;
}
.param-input {
  height: 36px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
}
.param-input.dirty {
  border-color: #f59e0b;
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.12);
}
.param-btns {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.local-form {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  flex-wrap: wrap;
  padding: 14px;
  border-radius: 12px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  margin-bottom: 6px;
}
.local-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  width: 240px;
}
.local-field.grow {
  flex: 1;
  min-width: 220px;
  width: auto;
}
.local-field.value-field {
  width: 150px;
}
.local-field .select,
.local-field .input {
  height: 36px;
  padding: 0 10px;
}
.local-submit {
  height: 36px;
}
.local-hint {
  margin: 6px 2px 14px;
  line-height: 1.6;
}
.local-table {
  margin-top: 10px;
}
.conv-link {
  font-weight: 600;
  color: var(--primary-ink);
}
.conv-link:hover {
  text-decoration: underline;
}
.override-val {
  color: #92400e;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
}
.desc-cell {
  font-size: 12px;
  max-width: 280px;
}
.empty-state.small {
  padding: 24px 14px;
}
.btn-danger-ghost {
  color: var(--danger);
  border-color: #fecaca;
  background: #fff;
}
.btn-danger-ghost:hover:not(:disabled) {
  background: var(--danger-soft);
  border-color: #fca5a5;
  color: #991b1b;
}
@media (max-width: 900px) {
  .param-row {
    flex-direction: column;
    align-items: stretch;
  }
  .param-controls {
    width: 100%;
  }
  .mini-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
