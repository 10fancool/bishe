import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { elementComponents } from '../../vite-components.js'
import { fileURLToPath, URL } from 'node:url'

const at = (p) => fileURLToPath(new URL(p, import.meta.url))

export default defineConfig({
  plugins: [vue(), elementComponents()],
  envDir: at('../..'),
  resolve: {
    alias: {
      '@': at('./src'),
      '@ml/ui': at('../../packages/ui/src'),
      '@ml/api': at('../../packages/api/src'),
      '@ml/shared': at('../../packages/shared/src'),
      '@ml/composables': at('../../packages/composables/src')
    },
    dedupe: ['vue']
  },
  server: {
    port: 5182,
    strictPort: true,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true }
    }
  }
})
