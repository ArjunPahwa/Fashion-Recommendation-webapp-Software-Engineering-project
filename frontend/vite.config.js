import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The dev server proxies /api to Spring Boot on 8080, so the browser only
// ever talks to one origin. That is deliberate: without it the frontend would
// need CORS configured in SecurityConfiguration, which means relaxing a
// security setting to work around a development-only inconvenience.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.js'],
  },
});
