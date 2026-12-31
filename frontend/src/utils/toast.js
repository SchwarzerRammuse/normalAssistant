import { reactive } from 'vue'

export const toasts = reactive([])
let seq = 0

export function notify(message, type = 'info', duration = 3200) {
  const id = ++seq
  toasts.push({ id, message: String(message || ''), type })
  if (duration > 0) {
    setTimeout(() => dismissToast(id), duration)
  }
  return id
}

export function dismissToast(id) {
  const index = toasts.findIndex((item) => item.id === id)
  if (index >= 0) toasts.splice(index, 1)
}

export function notifyError(error, fallback = '操作失败') {
  const message = error?.message || fallback
  notify(message, 'error', 4500)
}
