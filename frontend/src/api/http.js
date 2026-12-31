export const TOKEN_KEY = 'na_token'
export const USER_KEY = 'na_user'

export class ApiError extends Error {
  constructor(message, status = 0, code = '') {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function getStoredUser() {
  const raw = localStorage.getItem(USER_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw)
  } catch {
    return null
  }
}

export function setSession(token, user) {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

function buildHeaders(body, extraHeaders = {}) {
  const headers = { ...extraHeaders }
  const token = getToken()
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined && body !== null && !(body instanceof FormData)) {
    headers['Content-Type'] = headers['Content-Type'] || 'application/json'
  }
  return headers
}

async function parseErrorResponse(response) {
  let code = ''
  let message = `请求失败（HTTP ${response.status}）`
  try {
    const text = await response.text()
    if (text) {
      const data = JSON.parse(text)
      if (data?.code) code = data.code
      if (data?.message) message = data.message
    }
  } catch {
    // 非 JSON 错误响应，保留默认文案
  }
  return new ApiError(message, response.status, code)
}

function handleUnauthorized(status) {
  if (status === 401 && getToken()) {
    clearSession()
    window.dispatchEvent(new CustomEvent('na:unauthorized'))
  }
}

export async function request(path, options = {}) {
  const { method = 'GET', body, signal, headers: extraHeaders } = options
  let requestBody = body
  if (body !== undefined && body !== null && !(body instanceof FormData) && typeof body !== 'string') {
    requestBody = JSON.stringify(body)
  }
  let response
  try {
    response = await fetch(path, {
      method,
      headers: buildHeaders(requestBody, extraHeaders),
      body: requestBody,
      signal
    })
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认服务已启动', 0, 'NETWORK_ERROR')
  }
  if (!response.ok) {
    const error = await parseErrorResponse(response)
    handleUnauthorized(response.status)
    throw error
  }
  if (response.status === 204) return null
  const text = await response.text()
  if (!text) return null
  try {
    return JSON.parse(text)
  } catch {
    return text
  }
}

function parseSseBlock(block, handlers) {
  const lines = block.split(/\r?\n/)
  let event = 'message'
  const dataLines = []
  for (const line of lines) {
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (!dataLines.length) return
  const rawData = dataLines.join('\n')
  let payload
  try {
    payload = JSON.parse(rawData)
  } catch {
    payload = rawData
  }
  if (event === 'delta') {
    handlers.onDelta?.(typeof payload === 'string' ? payload : payload?.text || '')
  } else if (event === 'done') {
    handlers.onDone?.(payload)
  } else if (event === 'error') {
    const message = payload?.message || '流式生成失败'
    throw new ApiError(message, 502, payload?.code || 'STREAM_ERROR')
  }
}

/**
 * 通过 fetch 读取 POST SSE 流：后端事件为 delta（文本增量）、done（落库后的完整 ChatExchange）、error。
 * 支持 AbortSignal 停止生成。
 */
export async function streamChat(conversationId, question, { signal, onDelta, onDone } = {}) {
  const token = getToken()
  const headers = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream'
  }
  if (token) headers.Authorization = `Bearer ${token}`

  let response
  try {
    response = await fetch(`/api/conversations/${conversationId}/messages/stream`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ question }),
      signal
    })
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认服务已启动', 0, 'NETWORK_ERROR')
  }
  if (!response.ok) {
    const error = await parseErrorResponse(response)
    handleUnauthorized(response.status)
    throw error
  }
  if (!response.body) {
    throw new ApiError('浏览器不支持流式响应', 0, 'NO_STREAM')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let completed = false
  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let boundary
      while ((boundary = buffer.indexOf('\n\n')) >= 0) {
        const block = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        if (!block.trim()) continue
        parseSseBlock(block, {
          onDelta,
          onDone: (payload) => {
            completed = true
            onDone?.(payload)
          }
        })
      }
    }
    buffer += decoder.decode()
    if (buffer.trim()) {
      parseSseBlock(buffer, {
        onDelta,
        onDone: (payload) => {
          completed = true
          onDone?.(payload)
        }
      })
    }
  } finally {
    try {
      reader.releaseLock()
    } catch {
      // 忽略释放异常
    }
  }
  if (!completed && !signal?.aborted) {
    throw new ApiError('流式响应意外结束', 502, 'STREAM_INCOMPLETE')
  }
}
