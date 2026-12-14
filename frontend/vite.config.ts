import { rmSync } from 'node:fs';
import { fileURLToPath, URL } from 'node:url';
import { defineConfig, type Plugin } from 'vite';
import vue from '@vitejs/plugin-vue';

/** 生产构建后移除 MSW worker，保证 dist/ 不含模拟运行文件（DEV 仍由 public/ 提供）。 */
function excludeMockWorkerInBuild(): Plugin {
  return {
    name: 'exclude-msw-worker-in-build',
    apply: 'build',
    closeBundle() {
      const workerPath = fileURLToPath(new URL('./dist/mockServiceWorker.js', import.meta.url));
      rmSync(workerPath, { force: true });
    },
  };
}

export default defineConfig({
  plugins: [vue(), excludeMockWorkerInBuild()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
});
