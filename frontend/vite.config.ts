import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// The browser talks to one origin; /api/* is proxied to the Spring Boot backend.
// The frontend never calls the data-service or the databases directly.
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
