import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) }
  },
  server: {
    port: 5173,
    proxy: {
      // 开发期由 Vite 代理到 Java，保持与生产 Nginx 相同的同源 /api 语义
      '/api': { target: 'http://127.0.0.1:8080', changeOrigin: false }
    }
  }
})
