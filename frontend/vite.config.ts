import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';
import { localBackendOrigin } from './localBackendOrigin.ts';

const apiProxy = {
  '/api': {
    target: localBackendOrigin(process.env.HINNARADAR_BACKEND_PORT),
    changeOrigin: true,
  },
};

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: apiProxy,
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
    proxy: apiProxy,
  },
  test: {
    include: ['src/**/*.test.{ts,tsx}'],
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    clearMocks: true,
  },
});
