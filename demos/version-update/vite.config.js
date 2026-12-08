import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath } from 'node:url'

export default defineConfig({
  root: fileURLToPath(new URL('.', import.meta.url)),
  base: './',
  plugins: [vue()],
  server: {
    host: '127.0.0.1',
    port: 5193,
    strictPort: true,
    fs: { allow: [fileURLToPath(new URL('../..', import.meta.url))] }
  },
  build: {
    outDir: fileURLToPath(new URL('../../.runtime/version-update-demo-dist', import.meta.url)),
    emptyOutDir: false
  }
})
