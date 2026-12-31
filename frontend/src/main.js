import { createApp } from 'vue'
import App from './App.vue'
import router from './router/index.js'
import { auth } from './stores/auth.js'
import './assets/styles.css'

window.addEventListener('na:unauthorized', () => {
  auth.handleUnauthorized()
  if (router.currentRoute.value.path !== '/login') {
    router.replace({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
  }
})

createApp(App).use(router).mount('#app')
