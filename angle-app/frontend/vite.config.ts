import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

/**
 * The React app lives under /app on the Spring server, next to the Thymeleaf
 * pages it is gradually replacing.
 *
 * - `npm run dev`   → http://localhost:5173/app/  (proxies /api to Spring :9010)
 * - `npm run build` → writes straight into Spring's static/app/, so the jar
 *                     serves it at http://localhost:9010/app/ (SpaController).
 */
export default defineConfig({
  base: '/app/',
  plugins: [react()],
  build: {
    outDir: '../src/main/resources/static/app',
    emptyOutDir: true
  },
  server: {
    port: 5173,
    proxy: {
      // Same-origin in the browser → the ANGLE_SESSION cookie (set when you log
      // in on :9010 — cookies ignore the port) rides along, no CORS needed.
      '/api': { target: 'http://localhost:9010', changeOrigin: true },
      // CSRF token for the sign-in pages; their forms then post to :9010 directly.
      '/auth/session': { target: 'http://localhost:9010', changeOrigin: true }
    }
  }
})
