import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发/冒烟时通过 VITE_PROXY_TARGET 指向后端，默认 IDEA 本地启动的 8080 端口
const proxyTarget = process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [vue()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: proxyTarget,
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true
  }
})
