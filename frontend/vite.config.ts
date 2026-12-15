import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig(({ mode }) => {
  const demo = mode === 'local-demo';
  return {
    plugins: [react()],
    server: {
      port: demo ? 15173 : 5173,
      strictPort: true,
      proxy: {
        '/api': demo ? 'http://127.0.0.1:18081' : 'http://127.0.0.1:8081',
        ...(demo ? { '^/(login|logout|default-ui\\.css)(\\?|$)': 'http://127.0.0.1:18081' } : {}),
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
      include: ['src/**/*.test.{ts,tsx}'],
      clearMocks: true,
      restoreMocks: true,
    },
  };
});
