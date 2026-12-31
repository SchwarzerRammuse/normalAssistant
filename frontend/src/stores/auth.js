import { computed, reactive } from 'vue'
import { authApi } from '../api/index.js'
import { clearSession, getStoredUser, getToken, setSession } from '../api/http.js'

const state = reactive({
  token: getToken(),
  user: getStoredUser(),
  ready: false
})

export const authState = state
export const isAuthenticated = computed(() => Boolean(state.token && state.user))
export const isAdmin = computed(() => state.user?.role === 'admin')

let bootstrapPromise = null

export const auth = {
  async bootstrap() {
    if (state.ready) return
    if (bootstrapPromise) return bootstrapPromise
    bootstrapPromise = (async () => {
      if (!state.token) {
        state.ready = true
        return
      }
      try {
        const user = await authApi.me()
        state.user = user
        setSession(state.token, user)
      } catch {
        state.token = ''
        state.user = null
        clearSession()
      } finally {
        state.ready = true
      }
    })()
    return bootstrapPromise
  },

  async login(username, password) {
    const session = await authApi.login(username, password)
    setSession(session.token, session.user)
    state.token = session.token
    state.user = session.user
    return session.user
  },

  async register(username, password) {
    const session = await authApi.register(username, password)
    setSession(session.token, session.user)
    state.token = session.token
    state.user = session.user
    return session.user
  },

  logout() {
    clearSession()
    state.token = ''
    state.user = null
  },

  handleUnauthorized() {
    clearSession()
    state.token = ''
    state.user = null
  }
}
