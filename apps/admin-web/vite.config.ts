import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) }
  },
  build: {
    rollupOptions: {
      output: {
        // 把体积大、更新频率低的第三方库拆成可长期缓存的 vendor 包
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          if (id.includes('/vue/') || id.includes('vue-router') || id.includes('/pinia/')) return 'vendor-vue'
        }
      }
    }
  },
  server: {
    port: 5173,
    proxy: {
      // 开发期由 Vite 代理到 Java，保持与生产 Nginx 相同的同源 /api 语义。
      // ZYAI_DEV_API_TARGET 只在本机联调时指向已启动的容器端口，默认仍是 8080。
      '/api': {
        target: process.env.ZYAI_DEV_API_TARGET ?? 'http://127.0.0.1:8080',
        changeOrigin: false
      }
    }
  }
})
