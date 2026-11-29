import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath } from 'node:url'

export default defineConfig({
  root: fileURLToPath(new URL('.', import.meta.url)),
  base: './',
  plugins: [vue()],
  server: {
    host: '127.0.0.1', port: 5192, strictPort: true,
    fs: { allow: [fileURLToPath(new URL('../..', import.meta.url))] },
    watch: { ignored: ['**/backend-java/**', '**/.runtime/**'] }
  },
  build: {
    outDir: fileURLToPath(new URL('../../.runtime/early-workbench-demo-dist', import.meta.url)),
    emptyOutDir: false
  }
})
