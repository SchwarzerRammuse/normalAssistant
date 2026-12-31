<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import { docsApi, vectorApi } from '../../api/index.js'
import {
  formatDateTime,
  formatNumber,
  scoreText,
  statusLabel,
  statusTone,
  truncate
} from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const route = useRoute()
const router = useRouter()

const docs = ref([])
const loadingDocs = ref(false)
const loadingVersionData = ref(false)
const selectedVersionId = ref(route.query.versionId ? Number(route.query.versionId) : null)

const versionOptions = computed(() => {
  const options = []
  for (const detail of docs.value) {
    const doc = detail.document || {}
    for (const version of detail.versions || []) {
      options.push({
        versionId: version.id,
        versionNo: version.versionNo,
        status: version.status,
        chunkCount: version.chunkCount,
        documentId: doc.id,
        documentTitle: doc.title || `文档 #${doc.id}`,
        originalFilename: version.originalFilename,
        createdAt: version.createdAt
      })
    }
  }
  return options
})

const selectedOption = computed(() => versionOptions.value.find((o) => o.versionId === selectedVersionId.value) || null)

// ---------- 切片 ----------
const chunks = ref([])
const chunkTotal = ref(0)
const page = ref(0)
const pageSize = ref(10)
const statusFilter = ref('')
const keyword = ref('')
const loadingChunks = ref(false)
const expanded = ref(new Set())
let chunkSeq = 0

const totalPages = computed(() => Math.max(1, Math.ceil(chunkTotal.value / pageSize.value)))

const stats = ref(null)

// ---------- 索引任务 ----------
const indexStatus = ref(null)
const startingMode = ref('')
let indexTimer = null

// ---------- HNSW 设置 ----------
const settings = ref(null)
const settingsLoading = ref(false)
const savingSettings = ref(false)
const settingsForm = reactive({ m: '', efConstruct: '', efSearch: '' })

function isRunningState(state) {
  return state === 'RUNNING'
}

async function loadVersions() {
  loadingDocs.value = true
  try {
    const list = await docsApi.list()
    docs.value = Array.isArray(list) ? list : []
  } catch (error) {
    notifyError(error, '加载文档版本列表失败')
  } finally {
    loadingDocs.value = false
  }
  const exists = selectedVersionId.value && versionOptions.value.some((o) => o.versionId === selectedVersionId.value)
  if (!exists) {
    const preferred = versionOptions.value.find((o) => o.status === 'ready') || versionOptions.value[0] || null
    selectedVersionId.value = preferred?.versionId || null
    syncQuery(selectedVersionId.value)
  }
}

function syncQuery(id) {
  const query = id ? { versionId: String(id) } : {}
  const current = route.query.versionId ? String(route.query.versionId) : ''
  if ((id ? String(id) : '') !== current) {
    router.replace({ name: 'manage-vector', query })
  }
}

async function loadStats() {
  const id = selectedVersionId.value
  if (!id) {
    stats.value = null
    return
  }
  try {
    const res = await vectorApi.stats(id)
    if (selectedVersionId.value === id) stats.value = res
  } catch (error) {
    if (selectedVersionId.value === id) stats.value = null
  }
}

async function loadChunks() {
  const id = selectedVersionId.value
  if (!id) {
    chunks.value = []
    chunkTotal.value = 0
    return
  }
  const seq = ++chunkSeq
  loadingChunks.value = true
  try {
    const res = await vectorApi.chunks(id, {
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: pageSize.value
    })
    if (seq === chunkSeq && selectedVersionId.value === id) {
      chunks.value = Array.isArray(res?.items) ? res.items : []
      chunkTotal.value = Number(res?.total || 0)
      page.value = Number(res?.page || 0)
      pageSize.value = Number(res?.size || pageSize.value)
    }
  } catch (error) {
    if (seq === chunkSeq) notifyError(error, '加载切片失败')
  } finally {
    if (seq === chunkSeq) loadingChunks.value = false
  }
}

async function loadIndexStatus() {
  const id = selectedVersionId.value
  if (!id) {
    indexStatus.value = null
    stopIndexPolling()
    return
  }
  try {
    const res = await vectorApi.indexStatus(id)
    if (selectedVersionId.value !== id) return
    indexStatus.value = res
    if (isRunningState(res?.state)) ensureIndexPolling()
    else stopIndexPolling()
  } catch (error) {
    if (selectedVersionId.value === id) indexStatus.value = null
  }
}

async function loadVersionData() {
  if (!selectedVersionId.value) {
    chunks.value = []
    chunkTotal.value = 0
    stats.value = null
    indexStatus.value = null
    stopIndexPolling()
    return
  }
  loadingVersionData.value = true
  try {
    await Promise.all([loadStats(), loadChunks(), loadIndexStatus()])
  } finally {
    loadingVersionData.value = false
  }
}

async function refreshAll() {
  await loadVersions()
  await loadVersionData()
}

function resetChunkFilters() {
  statusFilter.value = ''
  keyword.value = ''
  page.value = 0
  expanded.value = new Set()
}

function onVersionChange(event) {
  const value = event.target.value ? Number(event.target.value) : null
  if (value === selectedVersionId.value) return
  stopIndexPolling()
  selectedVersionId.value = value
  resetChunkFilters()
  chunks.value = []
  chunkTotal.value = 0
  stats.value = null
  indexStatus.value = null
  syncQuery(value)
  loadVersionData()
}

watch(
  () => route.query.versionId,
  (value) => {
    const id = value ? Number(value) : null
    if (id && id !== selectedVersionId.value && versionOptions.value.some((o) => o.versionId === id)) {
      stopIndexPolling()
      selectedVersionId.value = id
      resetChunkFilters()
      chunks.value = []
      chunkTotal.value = 0
      stats.value = null
      indexStatus.value = null
      loadVersionData()
    }
  }
)

// ---------- 索引操作与轮询 ----------
function stopIndexPolling() {
  if (indexTimer) {
    clearInterval(indexTimer)
    indexTimer = null
  }
}

function ensureIndexPolling() {
  if (indexTimer) return
  indexTimer = setInterval(async () => {
    const id = selectedVersionId.value
    if (!id) {
      stopIndexPolling()
      return
    }
    try {
      const st = await vectorApi.indexStatus(id)
      if (selectedVersionId.value !== id) return
      indexStatus.value = st
      if (!isRunningState(st?.state)) {
        stopIndexPolling()
        await Promise.all([loadStats(), loadChunks()])
        const currentId = selectedVersionId.value
        await loadVersions()
        if (selectedVersionId.value === currentId) loadIndexStatus()
        if (st?.state === 'COMPLETED') notify('向量索引任务完成', 'success')
        else if (st?.state === 'FAILED') notify(st.errorMessage || '向量索引任务失败', 'error', 5000)
      }
    } catch {
      stopIndexPolling()
    }
  }, 1600)
}

async function startIndexing(retryFailed) {
  const id = selectedVersionId.value
  if (!id || startingMode.value) return
  startingMode.value = retryFailed ? 'failed' : 'all'
  try {
    const st = await vectorApi.startIndex(id, retryFailed)
    if (selectedVersionId.value !== id) return
    indexStatus.value = st
    if (isRunningState(st?.state)) {
      notify(retryFailed ? '已提交失败切片重试任务' : '已提交索引任务，正在后台向量化…', 'info')
      ensureIndexPolling()
    } else if (st?.state === 'FAILED') {
      notify(st.errorMessage || '索引任务失败', 'error', 5000)
    } else {
      notify(Number(st?.processed || 0) === 0 && Number(st?.expected || 0) === 0 ? '没有需要处理的切片' : '索引任务已完成', 'success')
      await Promise.all([loadStats(), loadChunks()])
      await loadVersions()
    }
  } catch (error) {
    notifyError(error, '启动索引失败')
  } finally {
    startingMode.value = ''
  }
}

// ---------- 切片筛选与展开 ----------
function applyFilter() {
  page.value = 0
  loadChunks()
}

function resetFilter() {
  statusFilter.value = ''
  keyword.value = ''
  page.value = 0
  loadChunks()
}

function goPage(delta) {
  const target = page.value + delta
  if (target < 0 || target >= totalPages.value) return
  page.value = target
  loadChunks()
}

function toggleExpand(id) {
  const next = new Set(expanded.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expanded.value = next
}

function previewText(text, max = 240) {
  const str = String(text || '')
  return str.length > max ? `${str.slice(0, max)}…` : str
}

// ---------- HNSW 设置 ----------
function fillSettingsForm(data) {
  settingsForm.m = data?.m ?? ''
  settingsForm.efConstruct = data?.efConstruct ?? ''
  settingsForm.efSearch = data?.efSearch ?? ''
}

async function loadSettings() {
  settingsLoading.value = true
  try {
    const data = await vectorApi.getSettings()
    settings.value = data
    fillSettingsForm(data)
  } catch (error) {
    notifyError(error, '加载 HNSW 参数失败')
  } finally {
    settingsLoading.value = false
  }
}

async function saveSettings() {
  const m = Number(settingsForm.m)
  const efConstruct = Number(settingsForm.efConstruct)
  const efSearch = Number(settingsForm.efSearch)
  if (![m, efConstruct, efSearch].every((v) => Number.isInteger(v) && v > 0)) {
    notify('m、efConstruct、efSearch 都必须是正整数', 'error')
    return
  }
  savingSettings.value = true
  try {
    const updated = await vectorApi.updateSettings({ m, efConstruct, efSearch })
    settings.value = updated
    fillSettingsForm(updated)
    notify('HNSW 参数已保存', 'success')
  } catch (error) {
    notifyError(error, '保存 HNSW 参数失败')
  } finally {
    savingSettings.value = false
  }
}

onMounted(async () => {
  await loadVersions()
  loadSettings()
  await loadVersionData()
})

onBeforeUnmount(() => stopIndexPolling())
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">切片与向量</h1>
        <p class="page-sub">查看文档版本切片、触发/重试向量索引、观察任务进度，并维护 Qdrant HNSW 参数</p>
      </div>
      <button class="btn" type="button" :disabled="loadingDocs || loadingVersionData" @click="refreshAll">
        <span v-if="loadingDocs || loadingVersionData" class="spinner"></span>
        <AppIcon v-else name="refresh" :size="16" /> 刷新
      </button>
    </div>

    <div v-if="loadingDocs && !docs.length" class="card card-pad">
      <div class="loading-line"><span class="spinner"></span> 加载文档版本…</div>
    </div>

    <div v-else-if="!versionOptions.length" class="card card-pad">
      <div class="empty-state">
        <strong>暂无可查看的文档版本</strong>
        请先到「文档与版本」上传文档，系统会解析生成切片后出现在这里。
        <div style="margin-top: 14px">
          <router-link :to="{ name: 'manage-documents' }" class="btn btn-primary">
            <AppIcon name="upload" :size="16" /> 去上传文档
          </router-link>
        </div>
      </div>
    </div>

    <template v-else>
      <!-- 版本选择 -->
      <div class="card card-pad version-bar">
        <label class="label version-label" for="version-select">选择文档版本</label>
        <select id="version-select" class="select version-select" :value="selectedVersionId ?? ''" @change="onVersionChange">
          <option value="" disabled>请选择一个版本</option>
          <option v-for="opt in versionOptions" :key="opt.versionId" :value="opt.versionId">
            {{ opt.documentTitle }} · v{{ opt.versionNo }} · {{ statusLabel(opt.status) }} · {{ opt.chunkCount ?? 0 }} 切片（#{{ opt.versionId }}）
          </option>
        </select>
        <template v-if="selectedOption">
          <span class="badge" :class="`badge-${statusTone(selectedOption.status)}`">
            <span v-if="['pending', 'parsing', 'chunking', 'indexing'].includes(selectedOption.status)" class="spinner tiny"></span>
            {{ statusLabel(selectedOption.status) }}
          </span>
          <span class="soft version-file" :title="selectedOption.originalFilename">{{ selectedOption.originalFilename }}</span>
        </template>
      </div>

      <div class="vector-grid">
        <div class="vector-main">
          <!-- 索引任务 -->
          <section class="card card-pad index-card">
            <div class="section-head">
              <h3 class="card-title"><AppIcon name="activity" :size="17" /> 索引任务</h3>
              <div class="toolbar">
                <button class="btn btn-sm" type="button" :disabled="!selectedVersionId" @click="loadVersionData">
                  <AppIcon name="refresh" :size="14" /> 刷新状态
                </button>
                <button
                  class="btn btn-sm btn-primary"
                  type="button"
                  :disabled="!selectedVersionId || startingMode !== '' || isRunningState(indexStatus?.state)"
                  @click="startIndexing(false)"
                >
                  <span v-if="startingMode === 'all'" class="spinner spinner-light"></span>
                  <AppIcon v-else name="layers" :size="14" />
                  {{ isRunningState(indexStatus?.state) ? '索引进行中…' : '开始 / 继续索引' }}
                </button>
                <button
                  class="btn btn-sm"
                  type="button"
                  :disabled="!selectedVersionId || startingMode !== '' || isRunningState(indexStatus?.state) || !(stats?.failed > 0)"
                  :title="stats?.failed > 0 ? '仅重新向量化 failed 状态的切片' : '当前没有 failed 状态的切片'"
                  @click="startIndexing(true)"
                >
                  <span v-if="startingMode === 'failed'" class="spinner"></span>
                  <AppIcon v-else name="refresh" :size="14" /> 重试失败切片{{ stats?.failed ? `（${stats.failed}）` : '' }}
                </button>
              </div>
            </div>

            <div v-if="indexStatus" class="index-body">
              <div class="index-state-row">
                <span class="badge" :class="`badge-${statusTone(indexStatus.state)}`">
                  <span v-if="isRunningState(indexStatus.state)" class="spinner tiny"></span>
                  {{ statusLabel(indexStatus.state) }}
                </span>
                <span class="index-progress-text">
                  已处理 <strong>{{ indexStatus.processed ?? 0 }}</strong> / 预期 <strong>{{ indexStatus.expected ?? 0 }}</strong>
                </span>
                <span v-if="indexStatus.startedAt" class="muted">开始 {{ formatDateTime(indexStatus.startedAt) }}</span>
                <span v-if="indexStatus.finishedAt" class="muted">结束 {{ formatDateTime(indexStatus.finishedAt) }}</span>
              </div>
              <div class="progress-track">
                <div
                  class="progress-fill"
                  :class="{ done: indexStatus.state === 'COMPLETED', failed: indexStatus.state === 'FAILED' }"
                  :style="{
                    width: isRunningState(indexStatus.state)
                      ? `${indexStatus.expected > 0 ? Math.min(100, Math.round(((indexStatus.processed || 0) / indexStatus.expected) * 100)) : 8}%`
                      : indexStatus.state === 'COMPLETED' ? '100%' : indexStatus.state === 'FAILED' ? '100%' : '0%'
                  }"
                ></div>
              </div>
              <div v-if="indexStatus.errorMessage" class="index-error">{{ indexStatus.errorMessage }}</div>
              <div v-if="indexStatus.counts" class="count-chips">
                <span class="chip">总计 <strong>{{ indexStatus.counts.total }}</strong></span>
                <span class="chip">待处理 <strong>{{ indexStatus.counts.pending }}</strong></span>
                <span class="chip ok">已索引 <strong>{{ indexStatus.counts.indexed }}</strong></span>
                <span class="chip bad">失败 <strong>{{ indexStatus.counts.failed }}</strong></span>
                <span class="chip">归档 <strong>{{ indexStatus.counts.archived }}</strong></span>
              </div>
            </div>
            <div v-else class="empty-state small">
              <strong>暂无索引任务记录</strong>
              当前版本尚未启动过向量化，点击「开始 / 继续索引」创建任务。
            </div>
            <p class="hint index-hint">
              说明：向量索引异步执行，任务运行期间本页每 1.6 秒轮询一次状态；索引全部成功后，版本才会进入 ready 状态并可用于检索。
            </p>
          </section>

          <!-- 切片列表 -->
          <section class="card card-pad chunks-card">
            <div class="section-head">
              <h3 class="card-title"><AppIcon name="book" :size="17" /> 切片列表</h3>
              <span class="soft">共 {{ formatNumber(chunkTotal) }} 条</span>
            </div>

            <div class="chunk-filters">
              <select v-model="statusFilter" class="select filter-status" @change="applyFilter">
                <option value="">全部状态</option>
                <option value="pending">待处理 pending</option>
                <option value="indexed">已索引 indexed</option>
                <option value="failed">失败 failed</option>
                <option value="archived">已归档 archived</option>
              </select>
              <div class="search-box">
                <AppIcon name="search" :size="15" />
                <input
                  v-model="keyword"
                  class="search-input"
                  type="text"
                  placeholder="按切片内容关键词搜索"
                  @keydown.enter.prevent="applyFilter"
                />
              </div>
              <button class="btn" type="button" :disabled="loadingChunks" @click="applyFilter">
                <AppIcon name="search" :size="15" /> 查询
              </button>
              <button class="btn btn-ghost" type="button" @click="resetFilter">重置</button>
            </div>

            <div v-if="loadingChunks && !chunks.length" class="loading-line"><span class="spinner"></span> 加载切片…</div>
            <div v-else-if="!chunks.length" class="empty-state">
              <strong>没有符合条件的切片</strong>
              {{ statusFilter || keyword ? '尝试调整筛选条件' : '该版本可能尚未完成解析与切片，请查看索引任务状态' }}
            </div>
            <div v-else class="chunk-list" :class="{ dim: loadingChunks }">
              <div v-for="chunk in chunks" :key="chunk.id" class="chunk-card">
                <div class="chunk-head">
                  <span class="chunk-index">#{{ chunk.chunkIndex }}</span>
                  <span class="badge" :class="`badge-${statusTone(chunk.embeddingStatus)}`">{{ statusLabel(chunk.embeddingStatus) }}</span>
                  <span class="chunk-meta">{{ chunk.tokenCount }} tokens</span>
                  <span v-if="chunk.headingPath" class="chunk-heading" :title="chunk.headingPath">{{ chunk.headingPath }}</span>
                  <span v-if="chunk.blockStart !== null && chunk.blockStart !== undefined" class="chunk-meta">
                    块 {{ chunk.blockStart }}–{{ chunk.blockEnd }}
                  </span>
                  <button class="btn btn-sm chunk-toggle" type="button" @click="toggleExpand(chunk.id)">
                    {{ expanded.has(chunk.id) ? '收起' : '展开全文' }}
                  </button>
                </div>
                <div class="chunk-text" :class="{ expanded: expanded.has(chunk.id) }">
                  {{ expanded.has(chunk.id) ? chunk.text : previewText(chunk.text, 240) }}
                </div>
                <div class="chunk-foot">
                  <span class="mono">hash {{ (chunk.contentHash || '—').slice(0, 14) }}{{ (chunk.contentHash || '').length > 14 ? '…' : '' }}</span>
                  <span v-if="chunk.qdrantPointId" class="mono" :title="chunk.qdrantPointId">point {{ truncate(chunk.qdrantPointId, 24) }}</span>
                  <span v-else class="muted">尚未写入 Qdrant</span>
                  <span class="muted">ID #{{ chunk.id }}</span>
                </div>
              </div>
            </div>

            <div v-if="chunkTotal > 0" class="pagination">
              <span class="soft">第 {{ page + 1 }} / {{ totalPages }} 页 · 每页 {{ pageSize }} 条</span>
              <div class="pagination-btns">
                <button class="btn btn-sm" type="button" :disabled="page <= 0 || loadingChunks" @click="goPage(-1)">上一页</button>
                <button class="btn btn-sm" type="button" :disabled="page >= totalPages - 1 || loadingChunks" @click="goPage(1)">下一页</button>
              </div>
            </div>
          </section>
        </div>

        <aside class="vector-side">
          <!-- 切片统计 -->
          <section class="card card-pad side-card">
            <div class="section-head">
              <h3 class="card-title"><AppIcon name="sliders" :size="17" /> 切片状态统计</h3>
              <button class="icon-btn" type="button" title="刷新统计" @click="loadStats">
                <AppIcon name="refresh" :size="15" />
              </button>
            </div>
            <div v-if="stats" class="side-stats">
              <div class="side-stat"><span>总计</span><strong>{{ formatNumber(stats.total) }}</strong></div>
              <div class="side-stat amber"><span>待处理</span><strong>{{ formatNumber(stats.pending) }}</strong></div>
              <div class="side-stat green"><span>已索引</span><strong>{{ formatNumber(stats.indexed) }}</strong></div>
              <div class="side-stat red"><span>失败</span><strong>{{ formatNumber(stats.failed) }}</strong></div>
              <div class="side-stat gray"><span>已归档</span><strong>{{ formatNumber(stats.archived) }}</strong></div>
            </div>
            <div v-else class="loading-line"><span class="spinner"></span> 加载统计…</div>
          </section>

          <!-- HNSW 参数 -->
          <section class="card card-pad side-card">
            <div class="section-head">
              <h3 class="card-title"><AppIcon name="sliders" :size="17" /> HNSW 向量索引参数</h3>
              <button class="icon-btn" type="button" title="重新加载参数" :disabled="settingsLoading" @click="loadSettings">
                <AppIcon name="refresh" :size="15" />
              </button>
            </div>
            <div v-if="settingsLoading && !settings" class="loading-line"><span class="spinner"></span> 加载参数…</div>
            <form v-else @submit.prevent="saveSettings">
              <div class="field">
                <label class="label" for="hnsw-m">m（每层最大连接数）</label>
                <input id="hnsw-m" v-model="settingsForm.m" class="input" type="number" min="1" step="1" />
              </div>
              <div class="field">
                <label class="label" for="hnsw-efc">efConstruct（构建索引时候选数）</label>
                <input id="hnsw-efc" v-model="settingsForm.efConstruct" class="input" type="number" min="1" step="1" />
              </div>
              <div class="field">
                <label class="label" for="hnsw-efs">efSearch（查询时候选数）</label>
                <input id="hnsw-efs" v-model="settingsForm.efSearch" class="input" type="number" min="1" step="1" />
              </div>
              <p v-if="settings?.note" class="hint settings-note">{{ settings.note }}</p>
              <p class="hint">最近更新：{{ formatDateTime(settings?.updatedAt) }}</p>
              <button class="btn btn-primary btn-block" type="submit" :disabled="savingSettings || settingsLoading">
                <span v-if="savingSettings" class="spinner spinner-light"></span>
                {{ savingSettings ? '保存中…' : '保存 HNSW 参数' }}
              </button>
            </form>
          </section>
        </aside>
      </div>
    </template>
  </div>
</template>

<style scoped>
.version-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
  padding: 14px 18px;
}
.version-label {
  margin: 0;
  flex: none;
}
.version-select {
  width: min(560px, 100%);
  height: 36px;
  padding: 0 10px;
}
.version-file {
  font-size: 12.5px;
  max-width: 260px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.vector-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 330px;
  gap: 16px;
  align-items: start;
}
.vector-main {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}
.vector-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 8px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.spinner.tiny {
  width: 11px;
  height: 11px;
  border-width: 1.5px;
}
.index-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.index-state-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 12.5px;
}
.index-progress-text {
  color: var(--text-soft);
}
.index-progress-text strong {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.progress-track {
  height: 8px;
  border-radius: 999px;
  background: #e2e8f0;
  overflow: hidden;
}
.progress-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #14b8a6, #2dd4bf);
  transition: width 0.4s ease;
}
.progress-fill.done {
  background: linear-gradient(90deg, #16a34a, #4ade80);
}
.progress-fill.failed {
  background: linear-gradient(90deg, #dc2626, #f87171);
}
.index-error {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--danger-soft);
  color: #991b1b;
  font-size: 12px;
  word-break: break-word;
}
.count-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}
.chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 8px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  font-size: 12px;
  color: var(--text-soft);
}
.chip strong {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.chip.ok strong {
  color: #15803d;
}
.chip.bad strong {
  color: #b91c1c;
}
.index-hint {
  margin-top: 12px;
  line-height: 1.7;
}
.empty-state.small {
  padding: 22px 14px;
}
.chunk-filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.filter-status {
  width: 170px;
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
  min-width: 180px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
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
.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: opacity 0.15s ease;
}
.chunk-list.dim {
  opacity: 0.6;
}
.chunk-card {
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 12px 14px;
  background: var(--surface);
}
.chunk-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.chunk-index {
  font-size: 14px;
  font-weight: 800;
  color: var(--text);
}
.chunk-meta {
  font-size: 11.5px;
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}
.chunk-heading {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--text-soft);
  max-width: 300px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.chunk-toggle {
  margin-left: auto;
}
.chunk-text {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.7;
  color: var(--text-soft);
  padding: 10px 12px;
  border-radius: 9px;
  background: var(--surface-muted);
  border: 1px solid #eef2f7;
  max-height: 150px;
  overflow: hidden;
}
.chunk-text.expanded {
  max-height: 420px;
  overflow-y: auto;
  background: #fbfefd;
  border-color: #d5f5ef;
  color: var(--text);
}
.chunk-foot {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 8px;
  font-size: 11px;
  color: var(--text-muted);
}
.pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 14px;
  flex-wrap: wrap;
}
.pagination-btns {
  display: flex;
  gap: 8px;
}
.side-card .section-head {
  margin-bottom: 12px;
}
.side-stats {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.side-stat {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
  font-size: 13px;
}
.side-stat span {
  color: var(--text-soft);
  font-weight: 600;
}
.side-stat strong {
  font-size: 17px;
  font-weight: 750;
  font-variant-numeric: tabular-nums;
}
.side-stat.amber strong {
  color: #b45309;
}
.side-stat.green strong {
  color: #15803d;
}
.side-stat.red strong {
  color: #b91c1c;
}
.side-stat.gray strong {
  color: #475569;
}
.settings-note {
  margin-bottom: 6px;
  line-height: 1.65;
}
@media (max-width: 1100px) {
  .vector-grid {
    grid-template-columns: 1fr;
  }
  .vector-side {
    display: grid;
    grid-template-columns: 1fr 1fr;
    align-items: start;
  }
}
@media (max-width: 700px) {
  .vector-side {
    grid-template-columns: 1fr;
  }
  .filter-status {
    width: 100%;
  }
}
</style>
