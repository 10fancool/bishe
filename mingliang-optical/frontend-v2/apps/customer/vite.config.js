import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { elementComponents } from '../../vite-components.js'
import { fileURLToPath, URL } from 'node:url'

const at = (p) => fileURLToPath(new URL(p, import.meta.url))

export default defineConfig({
  plugins: [vue(), elementComponents()],
  // 环境变量统一放在 frontend-v2/.env，三个端共用一份
  envDir: at('../..'),
  resolve: {
    // 共享包直接指向源码：改 tokens 或组件后无需重新构建包
    alias: {
      '@': at('./src'),
      '@ml/ui': at('../../packages/ui/src'),
      '@ml/api': at('../../packages/api/src'),
      '@ml/shared': at('../../packages/shared/src'),
      '@ml/composables': at('../../packages/composables/src')
    },
    // 避免共享包各自解析出一份 Vue 实例
    dedupe: ['vue']
  },
  server: {
    port: 5181,
    strictPort: true,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true }
    }
  }
})
