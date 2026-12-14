import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// Dev server proxies so the browser only talks to one origin:
//   /api/*       -> Spring Boot backend (the only API the UI will call in the MVP)
//   /data-api/*  -> FastAPI data-service (Day 1 only, for the health badge)
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/data-api': {
        target: 'http://localhost:8000',
        rewrite: (path) => path.replace(/^\/data-api/, ''),
      },
    },
  },
})
