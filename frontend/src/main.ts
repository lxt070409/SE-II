import { createApp } from 'vue';
import { createPinia } from 'pinia';
import App from './App.vue';
import router from './router';
import './styles/tokens.css';
import './styles/base.css';

async function enableMocking(): Promise<void> {
  if (!import.meta.env.DEV || import.meta.env.VITE_USE_MOCK === 'false') {
    return;
  }
  const { startMockWorker } = await import('./mocks/browser');
  await startMockWorker({
    onUnhandledRequest: 'bypass',
    serviceWorker: {
      url: import.meta.env.BASE_URL + 'mockServiceWorker.js',
    },
  });
}

async function bootstrap(): Promise<void> {
  await enableMocking();
  const app = createApp(App);
  app.use(createPinia());
  app.use(router);
  app.mount('#app');
}

bootstrap().catch((error: unknown) => {
  console.error('应用启动失败', error);
});
