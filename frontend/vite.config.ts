import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => ({
  cacheDir: mode === 'demo'
    ? 'node_modules/.vite-demo'
    : process.env.CROWPAY_E2E_DB ? 'node_modules/.vite-e2e' : 'node_modules/.vite',
  server: {
    host: 'localhost',
    port: 5178,
    strictPort: true,
    proxy: { '/api': `http://127.0.0.1:${process.env.CROWPAY_API_PORT ?? '8082'}` },
  },
  devtools: {
    // Remove this `apply` property to enable devtools for build as well
    apply: 'serve',
  },
  plugins: [react()],
}))
