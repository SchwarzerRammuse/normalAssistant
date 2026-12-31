import { request, streamChat } from './http.js'

function qs(params) {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params || {})) {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, value)
    }
  }
  const text = search.toString()
  return text ? `?${text}` : ''
}

export const authApi = {
  login: (username, password) => request('/api/auth/login', { method: 'POST', body: { username, password } }),
  register: (username, password) => request('/api/auth/register', { method: 'POST', body: { username, password } }),
  me: () => request('/api/auth/me'),
  changePassword: (oldPassword, newPassword) =>
    request('/api/auth/password', { method: 'PUT', body: { oldPassword, newPassword } })
}

export const chatApi = {
  listConversations: () => request('/api/conversations'),
  createConversation: (title = null) => request('/api/conversations', { method: 'POST', body: { title } }),
  getConversation: (id) => request(`/api/conversations/${id}`),
  renameConversation: (id, title) => request(`/api/conversations/${id}`, { method: 'PATCH', body: { title } }),
  deleteConversation: (id) => request(`/api/conversations/${id}`, { method: 'DELETE' }),
  setDebug: (id, enabled) => request(`/api/conversations/${id}/debug`, { method: 'PUT', body: { enabled } }),
  listMessages: (id) => request(`/api/conversations/${id}/messages`),
  streamMessage: (id, question, handlers) => streamChat(id, question, handlers)
}

export const manageApi = {
  listUsers: () => request('/api/manage/users'),
  createUser: (payload) => request('/api/manage/users', { method: 'POST', body: payload }),
  updateUser: (id, payload) => request(`/api/manage/users/${id}`, { method: 'PUT', body: payload }),
  deleteUser: (id) => request(`/api/manage/users/${id}`, { method: 'DELETE' })
}

export const docsApi = {
  list: () => request('/api/manage/documents'),
  get: (id) => request(`/api/manage/documents/${id}`),
  upload: (file, title) => {
    const form = new FormData()
    form.append('file', file)
    if (title) form.append('title', title)
    return request('/api/manage/documents', { method: 'POST', body: form })
  },
  uploadVersion: (documentId, file) => {
    const form = new FormData()
    form.append('file', file)
    return request(`/api/manage/documents/${documentId}/versions`, { method: 'POST', body: form })
  },
  activateVersion: (documentId, versionId) =>
    request(`/api/manage/documents/${documentId}/versions/${versionId}/activate`, { method: 'POST' }),
  retryVersion: (documentId, versionId) =>
    request(`/api/manage/documents/${documentId}/versions/${versionId}/retry`, { method: 'POST' }),
  deleteDocument: (id) => request(`/api/manage/documents/${id}`, { method: 'DELETE' })
}

export const vectorApi = {
  chunks: (versionId, params) => request(`/api/manage/vector/versions/${versionId}/chunks${qs(params)}`),
  stats: (versionId) => request(`/api/manage/vector/versions/${versionId}/chunk-stats`),
  startIndex: (versionId, retryFailed = false) =>
    request(`/api/manage/vector/versions/${versionId}/index?retryFailed=${retryFailed}`, { method: 'POST' }),
  indexStatus: (versionId) => request(`/api/manage/vector/versions/${versionId}/index/status`),
  getSettings: () => request('/api/manage/vector/settings'),
  updateSettings: (settings) => request('/api/manage/vector/settings', { method: 'PUT', body: settings })
}

export const configsApi = {
  get: () => request('/api/manage/configs'),
  putGlobal: (values) => request('/api/manage/configs/global', { method: 'PUT', body: { values } }),
  deleteGlobal: (key) => request(`/api/manage/configs/global${qs({ key })}`, { method: 'DELETE' }),
  putConversation: (conversationId, values) =>
    request(`/api/manage/configs/conversations/${conversationId}`, { method: 'PUT', body: { values } }),
  deleteConversation: (conversationId, key) =>
    request(`/api/manage/configs/conversations/${conversationId}${qs({ key })}`, { method: 'DELETE' })
}

export const manageConversationsApi = {
  list: (userId) => request(`/api/manage/conversations${qs({ userId })}`),
  get: (id) => request(`/api/manage/conversations/${id}`),
  messages: (id) => request(`/api/manage/conversations/${id}/messages`),
  setDebug: (id, enabled) =>
    request(`/api/manage/conversations/${id}/debug`, { method: 'PUT', body: { enabled } })
}

export const retrievalApi = {
  search: (query) => request(`/api/manage/retrieval/search${qs({ query })}`)
}
