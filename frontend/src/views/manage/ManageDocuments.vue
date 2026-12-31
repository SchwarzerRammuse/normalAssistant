<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import BaseModal from '../../components/BaseModal.vue'
import { docsApi } from '../../api/index.js'
import { formatDateTime, formatFileSize, formatNumber, statusLabel, statusTone, truncate } from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const router = useRouter()

const docs = ref([])
const loading = ref(false)
const loaded = ref(false)

const drawerOpen = ref(false)
const selectedId = ref(null)
const selectedDetail = ref(null)
const detailLoading = ref(false)

const activatingId = ref(null)
const retryingId = ref(null)

let pollTimer = null

function isBusyStatus(status) {
  return ['pending', 'processing', 'parsing', 'chunking', 'indexing'].includes(status)
}

function hasPendingWork() {
  if (docs.value.some((d) => isBusyStatus(d.document?.status))) return true
  return docs.value.some((d) => (d.versions || []).some((v) => isBusyStatus(v.status)))
}

function syncPolling() {
  const pending = hasPendingWork()
  if (pending && !pollTimer) {
    pollTimer = setInterval(pollTick, 3500)
  } else if (!pending && pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

async function pollTick() {
  await load({ silent: true })
  if (drawerOpen.value && selectedId.value) {
    await loadDetail(selectedId.value, { silent: true })
  }
  syncPolling()
}

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
})

async function load({ silent = false } = {}) {
  if (!silent) loading.value = true
  try {
    const list = await docsApi.list()
    docs.value = Array.isArray(list) ? list : []
  } catch (error) {
    if (!silent) notifyError(error, '加载文档列表失败')
  } finally {
    loading.value = false
    loaded.value = true
    syncPolling()
  }
}

function updateDocInList(detail) {
  if (!detail?.document) return
  const idx = docs.value.findIndex((d) => d.document.id === detail.document.id)
  if (idx >= 0) docs.value[idx] = detail
  else docs.value.unshift(detail)
  syncPolling()
}

async function loadDetail(id, { silent = false } = {}) {
  if (!id) return
  if (!silent) detailLoading.value = true
  try {
    const detail = await docsApi.get(id)
    if (selectedId.value === id) selectedDetail.value = detail
    updateDocInList(detail)
  } catch (error) {
    if (!silent) notifyError(error, '加载文档详情失败')
  } finally {
    if (!silent) detailLoading.value = false
  }
}

onMounted(() => load())

function openDetail(detail) {
  const id = detail.document.id
  selectedId.value = id
  selectedDetail.value = detail
  drawerOpen.value = true
  loadDetail(id)
}

function closeDrawer() {
  drawerOpen.value = false
  selectedId.value = null
  selectedDetail.value = null
}

const stats = computed(() => {
  let versions = 0
  let busy = 0
  for (const d of docs.value) {
    versions += (d.versions || []).length
    if (isBusyStatus(d.document?.status)) busy++
  }
  return {
    total: docs.value.length,
    ready: docs.value.filter((d) => d.document?.status === 'ready').length,
    busy,
    versions
  }
})

function activeVersion(detail) {
  return (detail?.versions || []).find((v) => v.id === detail?.document?.activeVersionId) || null
}

const sortedVersions = computed(() => {
  return [...(selectedDetail.value?.versions || [])].sort((a, b) => Number(b.versionNo) - Number(a.versionNo))
})

// ---------- 上传文档 ----------
const uploadOpen = ref(false)
const uploadTitle = ref('')
const uploadFile = ref(null)
const uploading = ref(false)
const uploadError = ref('')

function openUpload() {
  uploadTitle.value = ''
  uploadFile.value = null
  uploadError.value = ''
  uploadOpen.value = true
}

function validateFile(file) {
  if (!file) return '请选择文件'
  if (!/\.(md|txt|docx)$/i.test(file.name || '')) return '仅支持 .md、.txt、.docx 文件'
  if (file.size > 50 * 1024 * 1024) return '文件不能超过 50MB'
  if (file.size === 0) return '文件内容为空'
  return ''
}

function pickUploadFile(event) {
  const file = event.target.files?.[0] || null
  uploadError.value = ''
  if (file) {
    const err = validateFile(file)
    if (err) {
      uploadError.value = err
      uploadFile.value = null
      event.target.value = ''
      return
    }
  }
  uploadFile.value = file
}

function dropUploadFile(event) {
  const file = event.dataTransfer?.files?.[0] || null
  uploadError.value = ''
  if (!file) return
  const err = validateFile(file)
  if (err) {
    uploadError.value = err
    return
  }
  uploadFile.value = file
}

async function submitUpload() {
  uploadError.value = ''
  const err = validateFile(uploadFile.value)
  if (err) {
    uploadError.value = err
    return
  }
  uploading.value = true
  try {
    const created = await docsApi.upload(uploadFile.value, uploadTitle.value.trim() || undefined)
    uploadOpen.value = false
    notify('文档已上传，后台正在解析、切片与向量化', 'success')
    if (created?.document?.id) {
      openDetail(created)
      loadDetail(created.document.id, { silent: true })
    }
    await load({ silent: true })
  } catch (error) {
    uploadError.value = error?.message || '上传失败'
  } finally {
    uploading.value = false
  }
}

// ---------- 上传新版本 ----------
const versionUploadOpen = ref(false)
const versionFile = ref(null)
const versionUploading = ref(false)
const versionError = ref('')

function openVersionUpload() {
  versionFile.value = null
  versionError.value = ''
  versionUploadOpen.value = true
}

function pickVersionFile(event) {
  const file = event.target.files?.[0] || null
  versionError.value = ''
  if (file) {
    const err = validateFile(file)
    if (err) {
      versionError.value = err
      versionFile.value = null
      event.target.value = ''
      return
    }
  }
  versionFile.value = file
}

function dropVersionFile(event) {
  const file = event.dataTransfer?.files?.[0] || null
  versionError.value = ''
  if (!file) return
  const err = validateFile(file)
  if (err) {
    versionError.value = err
    return
  }
  versionFile.value = file
}

async function submitVersionUpload() {
  versionError.value = ''
  const err = validateFile(versionFile.value)
  if (err) {
    versionError.value = err
    return
  }
  if (!selectedId.value) return
  versionUploading.value = true
  try {
    const detail = await docsApi.uploadVersion(selectedId.value, versionFile.value)
    selectedDetail.value = detail
    updateDocInList(detail)
    versionUploadOpen.value = false
    notify('新版本已上传，后台正在解析与向量化', 'success')
    await load({ silent: true })
  } catch (error) {
    versionError.value = error?.message || '上传新版本失败'
  } finally {
    versionUploading.value = false
  }
}

// ---------- 激活 / 回滚 / 重试 ----------
async function activateVersion(version) {
  if (!selectedId.value) return
  activatingId.value = version.id
  try {
    const detail = await docsApi.activateVersion(selectedId.value, version.id)
    selectedDetail.value = detail
    updateDocInList(detail)
    if (version.status === 'archived') {
      notify(`已提交 v${version.versionNo} 的回滚任务，重新索引完成后自动切换为激活版本`, 'success', 4500)
    } else {
      notify(`已激活 v${version.versionNo}`, 'success')
    }
    load({ silent: true })
  } catch (error) {
    notifyError(error, '激活版本失败')
  } finally {
    activatingId.value = null
  }
}

async function retryVersion(version) {
  if (!selectedId.value) return
  retryingId.value = version.id
  try {
    const detail = await docsApi.retryVersion(selectedId.value, version.id)
    selectedDetail.value = detail
    updateDocInList(detail)
    notify(`已重新提交 v${version.versionNo} 的索引任务`, 'success')
    load({ silent: true })
  } catch (error) {
    notifyError(error, '重试失败')
  } finally {
    retryingId.value = null
  }
}

function goVector(version) {
  router.push({ name: 'manage-vector', query: { versionId: version.id } })
}

// ---------- 删除文档 ----------
const deleteTarget = ref(null)
const deleting = ref(false)

async function confirmDelete() {
  if (!deleteTarget.value) return
  const id = deleteTarget.value.id
  deleting.value = true
  try {
    await docsApi.deleteDocument(id)
    if (selectedId.value === id) closeDrawer()
    deleteTarget.value = null
    notify('文档已删除（含源文件、切片与向量）', 'success')
    await load()
  } catch (error) {
    notifyError(error, '删除文档失败')
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档与版本</h1>
        <p class="page-sub">上传 Markdown / TXT / DOCX，自动解析、切片并向量化；支持版本历史、激活切换、回滚与重试</p>
      </div>
      <div class="toolbar">
        <button class="btn" type="button" :disabled="loading" @click="load()">
          <span v-if="loading" class="spinner"></span>
          <AppIcon v-else name="refresh" :size="16" /> 刷新
        </button>
        <button class="btn btn-primary" type="button" @click="openUpload">
          <AppIcon name="upload" :size="16" /> 上传文档
        </button>
      </div>
    </div>

    <div class="mini-stats">
      <div class="mini-stat"><span>文档总数</span><strong>{{ stats.total }}</strong></div>
      <div class="mini-stat"><span>就绪</span><strong>{{ stats.ready }}</strong></div>
      <div class="mini-stat"><span>处理中</span><strong>{{ stats.busy }}</strong></div>
      <div class="mini-stat"><span>版本总数</span><strong>{{ stats.versions }}</strong></div>
    </div>

    <p v-if="stats.busy" class="polling-tip">
      <span class="spinner"></span> 有 {{ stats.busy }} 个文档正在处理，列表每 3.5 秒自动刷新…
    </p>

    <div class="table-wrap">
      <table class="data-table doc-table">
        <thead>
          <tr>
            <th>文档</th>
            <th>状态</th>
            <th>当前激活版本</th>
            <th>版本数</th>
            <th>更新时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="loading && !loaded">
            <td colspan="6"><div class="loading-line"><span class="spinner"></span> 加载中…</div></td>
          </tr>
          <tr v-else-if="!docs.length">
            <td colspan="6">
              <div class="empty-state">
                <strong>还没有文档</strong>
                点击右上角「上传文档」，上传一份 .md / .txt / .docx 文件开始构建知识库。
              </div>
            </td>
          </tr>
          <tr v-for="detail in docs" :key="detail.document.id" class="clickable-row" @click="openDetail(detail)">
            <td>
              <div class="doc-cell">
                <span class="doc-icon"><AppIcon name="file" :size="19" /></span>
                <div class="doc-main">
                  <strong>{{ detail.document.title }}</strong>
                  <span>
                    #{{ detail.document.id }} ·
                    {{ activeVersion(detail)?.originalFilename || '尚未生成激活版本' }}
                  </span>
                </div>
              </div>
            </td>
            <td>
              <span class="badge" :class="`badge-${statusTone(detail.document.status)}`">
                <span v-if="isBusyStatus(detail.document.status)" class="spinner tiny"></span>
                {{ statusLabel(detail.document.status) }}
              </span>
            </td>
            <td>
              <template v-if="activeVersion(detail)">
                <span class="ver-badge">v{{ activeVersion(detail).versionNo }}</span>
                <span class="soft"> {{ activeVersion(detail).chunkCount ?? 0 }} 切片 · {{ formatFileSize(activeVersion(detail).fileSize) }}</span>
              </template>
              <span v-else class="muted">—</span>
            </td>
            <td>{{ detail.versions?.length || 0 }}</td>
            <td class="soft">{{ formatDateTime(detail.document.updatedAt) }}</td>
            <td @click.stop>
              <div class="table-actions">
                <button class="btn btn-sm btn-teal-ghost" type="button" @click="openDetail(detail)">
                  <AppIcon name="layers" :size="14" /> 版本管理
                </button>
                <button class="btn btn-sm btn-danger-ghost" type="button" @click="deleteTarget = detail.document">
                  <AppIcon name="trash" :size="14" /> 删除
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- 文档详情 / 版本历史 -->
    <BaseDrawer
      :open="drawerOpen"
      :title="selectedDetail?.document?.title || '文档详情'"
      :subtitle="selectedDetail ? `文档 #${selectedDetail.document.id} · 共 ${selectedDetail.versions?.length || 0} 个版本` : ''"
      width="720px"
      @close="closeDrawer"
    >
      <div v-if="detailLoading && !selectedDetail" class="loading-line"><span class="spinner"></span> 加载文档详情…</div>
      <template v-else-if="selectedDetail">
        <div class="doc-meta-card">
          <div class="doc-meta-item">
            <span>文档状态</span>
            <strong>
              <span class="badge" :class="`badge-${statusTone(selectedDetail.document.status)}`">
                {{ statusLabel(selectedDetail.document.status) }}
              </span>
            </strong>
          </div>
          <div class="doc-meta-item">
            <span>可见范围</span>
            <strong>{{ selectedDetail.document.visibility || 'PUBLIC' }}</strong>
          </div>
          <div class="doc-meta-item">
            <span>创建时间</span>
            <strong>{{ formatDateTime(selectedDetail.document.createdAt) }}</strong>
          </div>
          <div class="doc-meta-item">
            <span>最后更新</span>
            <strong>{{ formatDateTime(selectedDetail.document.updatedAt) }}</strong>
          </div>
        </div>

        <div class="section-head">
          <h4>版本历史（{{ sortedVersions.length }}）</h4>
          <div class="toolbar">
            <button class="btn btn-sm" type="button" @click="loadDetail(selectedId)">
              <AppIcon name="refresh" :size="14" /> 刷新详情
            </button>
            <button class="btn btn-sm btn-primary" type="button" @click="openVersionUpload">
              <AppIcon name="upload" :size="14" /> 上传新版本
            </button>
          </div>
        </div>

        <div v-if="!sortedVersions.length" class="empty-state">
          <strong>暂无版本</strong>
          上传新版本以生成切片与向量。
        </div>

        <div class="version-list">
          <div
            v-for="ver in sortedVersions"
            :key="ver.id"
            class="version-card"
            :class="{ active: ver.id === selectedDetail.document.activeVersionId }"
          >
            <div class="version-head">
              <div class="version-title">
                <strong>v{{ ver.versionNo }}</strong>
                <span v-if="ver.id === selectedDetail.document.activeVersionId" class="badge badge-teal">当前激活</span>
                <span class="badge" :class="`badge-${statusTone(ver.status)}`">
                  <span v-if="isBusyStatus(ver.status)" class="spinner tiny"></span>
                  {{ statusLabel(ver.status) }}
                </span>
              </div>
              <span class="version-time">{{ formatDateTime(ver.createdAt) }}</span>
            </div>

            <div class="version-file">
              <AppIcon name="file" :size="15" />
              <span class="version-filename">{{ ver.originalFilename }}</span>
              <span class="muted">{{ formatFileSize(ver.fileSize) }} · {{ ver.fileType }}</span>
            </div>

            <div class="version-stats">
              <span>切片 <strong>{{ formatNumber(ver.chunkCount) }}</strong></span>
              <span>字符 <strong>{{ formatNumber(ver.charCount) }}</strong></span>
              <span>token <strong>{{ formatNumber(ver.tokenCount) }}</strong></span>
              <span v-if="ver.indexedAt">索引完成于 {{ formatDateTime(ver.indexedAt) }}</span>
            </div>

            <div v-if="ver.errorMessage" class="version-error">{{ ver.errorMessage }}</div>

            <div class="version-actions">
              <button
                v-if="ver.status === 'ready' && ver.id !== selectedDetail.document.activeVersionId"
                class="btn btn-sm btn-primary"
                type="button"
                :disabled="activatingId === ver.id"
                @click="activateVersion(ver)"
              >
                {{ activatingId === ver.id ? '激活中…' : '设为激活版本' }}
              </button>
              <button
                v-if="ver.status === 'archived'"
                class="btn btn-sm"
                type="button"
                :disabled="activatingId === ver.id"
                :title="'旧版本回滚：重新解析、切片、向量化，完成后自动切换为激活版本'"
                @click="activateVersion(ver)"
              >
                {{ activatingId === ver.id ? '提交中…' : '回滚到此版本' }}
              </button>
              <button
                v-if="ver.status === 'failed'"
                class="btn btn-sm"
                type="button"
                :disabled="retryingId === ver.id"
                @click="retryVersion(ver)"
              >
                <AppIcon name="refresh" :size="14" /> {{ retryingId === ver.id ? '重试中…' : '重试索引' }}
              </button>
              <button class="btn btn-sm" type="button" @click="goVector(ver)">
                <AppIcon name="layers" :size="14" /> 查看切片
              </button>
              <span class="version-path mono" :title="ver.relativePath">{{ truncate(ver.relativePath, 32) }}</span>
            </div>
          </div>
        </div>

        <p class="hint drawer-hint">
          说明：上传新版本后不会自动替换当前激活版本，待新版本处理完成（ready）后点击「设为激活版本」切换；旧版本归档后可通过「回滚到此版本」重新索引并自动切回。
        </p>
      </template>
      <div v-else class="empty-state"><strong>请选择文档</strong></div>
    </BaseDrawer>

    <!-- 上传文档弹窗 -->
    <BaseModal :open="uploadOpen" title="上传文档" width="520px" @close="uploadOpen = false">
      <form @submit.prevent="submitUpload">
        <div class="field">
          <label class="label" for="doc-title">文档标题（可选）</label>
          <input id="doc-title" v-model="uploadTitle" class="input" type="text" maxlength="120" placeholder="留空则使用文件名" />
        </div>
        <div class="field">
          <label class="label">文档文件</label>
          <div
            class="dropzone"
            :class="{ hasfile: Boolean(uploadFile) }"
            @dragover.prevent
            @drop.prevent="dropUploadFile"
          >
            <input
              id="doc-file"
              class="file-input"
              type="file"
              accept=".md,.txt,.docx"
              @change="pickUploadFile"
            />
            <template v-if="uploadFile">
              <span class="file-pill-icon"><AppIcon name="file" :size="20" /></span>
              <div class="file-pill-main">
                <strong>{{ uploadFile.name }}</strong>
                <span>{{ formatFileSize(uploadFile.size) }} · 点击可重新选择</span>
              </div>
            </template>
            <template v-else>
              <span class="drop-icon"><AppIcon name="upload" :size="22" /></span>
              <div class="drop-main">
                <strong>点击选择或拖拽文件到此处</strong>
                <span>支持 .md / .txt / .docx，单个文件不超过 50MB</span>
              </div>
            </template>
          </div>
        </div>
        <p v-if="uploadError" class="error-box">{{ uploadError }}</p>
        <div class="form-actions">
          <button type="button" class="btn" :disabled="uploading" @click="uploadOpen = false">取消</button>
          <button type="submit" class="btn btn-primary" :disabled="uploading || !uploadFile">
            <span v-if="uploading" class="spinner spinner-light"></span>
            {{ uploading ? '上传中…' : '上传并开始处理' }}
          </button>
        </div>
      </form>
    </BaseModal>

    <!-- 上传新版本弹窗 -->
    <BaseModal
      :open="versionUploadOpen"
      :title="`上传新版本 · ${selectedDetail?.document?.title || ''}`"
      width="520px"
      @close="versionUploadOpen = false"
    >
      <form @submit.prevent="submitVersionUpload">
        <div class="field">
          <label class="label">新版本文件</label>
          <div class="dropzone" :class="{ hasfile: Boolean(versionFile) }" @dragover.prevent @drop.prevent="dropVersionFile">
            <input
              id="version-file"
              class="file-input"
              type="file"
              accept=".md,.txt,.docx"
              @change="pickVersionFile"
            />
            <template v-if="versionFile">
              <span class="file-pill-icon"><AppIcon name="file" :size="20" /></span>
              <div class="file-pill-main">
                <strong>{{ versionFile.name }}</strong>
                <span>{{ formatFileSize(versionFile.size) }} · 点击可重新选择</span>
              </div>
            </template>
            <template v-else>
              <span class="drop-icon"><AppIcon name="upload" :size="22" /></span>
              <div class="drop-main">
                <strong>点击选择或拖拽文件到此处</strong>
                <span>新版本将生成独立的切片与向量，不影响当前激活版本</span>
              </div>
            </template>
          </div>
        </div>
        <p v-if="versionError" class="error-box">{{ versionError }}</p>
        <div class="form-actions">
          <button type="button" class="btn" :disabled="versionUploading" @click="versionUploadOpen = false">取消</button>
          <button type="submit" class="btn btn-primary" :disabled="versionUploading || !versionFile">
            <span v-if="versionUploading" class="spinner spinner-light"></span>
            {{ versionUploading ? '上传中…' : '上传新版本' }}
          </button>
        </div>
      </form>
    </BaseModal>

    <!-- 删除确认 -->
    <BaseModal :open="Boolean(deleteTarget)" title="删除文档" width="440px" @close="deleteTarget = null">
      <p class="delete-text">确定删除文档「<strong>{{ deleteTarget?.title }}</strong>」吗？</p>
      <p class="delete-warn">该文档的全部版本、源文件、切片以及 Qdrant 向量都会被永久删除，无法恢复。</p>
      <div class="form-actions">
        <button type="button" class="btn" :disabled="deleting" @click="deleteTarget = null">取消</button>
        <button type="button" class="btn btn-danger" :disabled="deleting" @click="confirmDelete">
          {{ deleting ? '删除中…' : '确认删除' }}
        </button>
      </div>
    </BaseModal>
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
.polling-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--primary-ink);
  background: #f0fdfa;
  border: 1px solid var(--primary-soft);
  padding: 8px 12px;
  border-radius: 10px;
  margin-bottom: 12px;
}
.clickable-row {
  cursor: pointer;
}
.doc-cell {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 240px;
}
.doc-icon {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--primary-soft);
  color: var(--primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.doc-main {
  min-width: 0;
}
.doc-main strong {
  display: block;
  font-size: 13.5px;
  font-weight: 650;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 320px;
}
.doc-main span {
  display: block;
  font-size: 12px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 320px;
}
.ver-badge {
  display: inline-flex;
  padding: 1px 7px;
  border-radius: 6px;
  background: #e0f2fe;
  color: #075985;
  font-size: 12px;
  font-weight: 700;
}
.spinner.tiny {
  width: 11px;
  height: 11px;
  border-width: 1.5px;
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

/* Drawer 内部 */
.doc-meta-card {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-muted);
  margin-bottom: 18px;
}
.doc-meta-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.doc-meta-item > span {
  font-size: 11px;
  color: var(--text-muted);
  font-weight: 600;
}
.doc-meta-item strong {
  font-size: 12.5px;
  font-weight: 600;
  word-break: break-word;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.section-head h4 {
  font-size: 14px;
  font-weight: 700;
}
.version-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.version-card {
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 14px;
  background: var(--surface);
}
.version-card.active {
  border-color: #99f6e4;
  background: #f7fefd;
  box-shadow: 0 0 0 1px rgba(20, 184, 166, 0.12);
}
.version-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}
.version-title {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}
.version-title strong {
  font-size: 15px;
  font-weight: 800;
}
.version-time {
  font-size: 11.5px;
  color: var(--text-muted);
  flex: none;
}
.version-file {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--text-soft);
  margin-bottom: 8px;
  min-width: 0;
}
.version-filename {
  font-weight: 600;
  color: var(--text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 300px;
}
.version-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  font-size: 12px;
  color: var(--text-muted);
  margin-bottom: 10px;
}
.version-stats strong {
  color: var(--text-soft);
  font-variant-numeric: tabular-nums;
}
.version-error {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--danger-soft);
  color: #991b1b;
  font-size: 12px;
  line-height: 1.6;
  margin-bottom: 10px;
  word-break: break-word;
}
.version-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.version-path {
  margin-left: auto;
  font-size: 11px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 220px;
}
.drawer-hint {
  margin-top: 16px;
  line-height: 1.7;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
}

/* 上传 */
.dropzone {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 18px;
  border: 1.5px dashed var(--border-strong);
  border-radius: 12px;
  background: var(--surface-muted);
  cursor: pointer;
  transition: all 0.15s ease;
}
.dropzone:hover {
  border-color: var(--primary);
  background: #f0fdfa;
}
.dropzone.hasfile {
  border-style: solid;
  border-color: var(--primary);
  background: #f0fdfa;
}
.file-input {
  position: absolute;
  inset: 0;
  opacity: 0;
  cursor: pointer;
  width: 100%;
  height: 100%;
}
.drop-icon,
.file-pill-icon {
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: var(--surface);
  border: 1px solid var(--border);
  color: var(--primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.drop-main,
.file-pill-main {
  min-width: 0;
}
.drop-main strong,
.file-pill-main strong {
  display: block;
  font-size: 13px;
  font-weight: 600;
  word-break: break-all;
}
.drop-main span,
.file-pill-main span {
  display: block;
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}
.error-box {
  background: var(--danger-soft);
  color: #991b1b;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  margin-top: 4px;
}
.delete-text {
  font-size: 14px;
  line-height: 1.7;
}
.delete-warn {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--danger);
  line-height: 1.6;
}
@media (max-width: 720px) {
  .mini-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .doc-meta-card {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
