export function formatDateTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function formatTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function formatNumber(value) {
  const num = Number(value || 0)
  return Number.isFinite(num) ? num.toLocaleString('zh-CN') : '0'
}

export function formatDuration(ms) {
  if (ms === null || ms === undefined) return '—'
  const num = Number(ms)
  if (num < 1000) return `${Math.round(num)} ms`
  return `${(num / 1000).toFixed(2)} s`
}

export function formatFileSize(bytes) {
  const num = Number(bytes || 0)
  if (num < 1024) return `${num} B`
  if (num < 1024 * 1024) return `${(num / 1024).toFixed(1)} KB`
  return `${(num / 1024 / 1024).toFixed(2)} MB`
}

export function truncate(text, max = 80) {
  const str = String(text || '').replace(/\s+/g, ' ').trim()
  if (str.length <= max) return str
  return `${str.slice(0, max)}…`
}

export function scoreText(value, digits = 4) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '—'
  return Number(value).toFixed(digits)
}

export const STATUS_LABELS = {
  pending: '待处理',
  processing: '处理中',
  parsing: '解析中',
  chunking: '切片中',
  indexing: '向量化中',
  ready: '就绪',
  archived: '已归档',
  failed: '失败',
  disabled: '已停用',
  indexed: '已索引',
  RUNNING: '运行中',
  COMPLETED: '已完成',
  FAILED: '失败',
  IDLE: '空闲'
}

export function statusLabel(status) {
  return STATUS_LABELS[status] || status || '—'
}

export function statusTone(status) {
  if (['ready', 'indexed', 'COMPLETED', '成功'].includes(status)) return 'green'
  if (['failed', 'FAILED', 'error'].includes(status)) return 'red'
  if (['parsing', 'chunking', 'indexing', 'processing', 'pending', 'RUNNING'].includes(status)) return 'amber'
  if (['archived', 'disabled', 'IDLE'].includes(status)) return 'gray'
  return 'blue'
}

export function roleLabel(role) {
  return role === 'admin' ? '管理员' : '普通用户'
}

export function chunkRoleLabel(role) {
  return role === 'assistant' ? '助手' : '用户'
}

export function prettyJson(value) {
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}

export async function copyText(text) {
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(text)
    return true
  }
  const area = document.createElement('textarea')
  area.value = text
  document.body.appendChild(area)
  area.select()
  document.execCommand('copy')
  document.body.removeChild(area)
  return true
}
