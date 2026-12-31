// @ts-check
import { defineConfig, devices } from '@playwright/test';

/**
 * 188 项交互基线跑器配置
 * - 使用本机 Edge（channel: msedge），匹配验收环境要求
 * - baseURL 默认 http://localhost:5173（前端 dev，/api 代理到 8080）
 * - 通过环境变量覆盖：BASE_URL / 后端地址
 */
const baseURL = process.env.BASE_URL ?? 'http://localhost:5173';

export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.js',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1, // 验收按序执行，避免共享测试数据竞争
  retries: 0,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  use: {
    baseURL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
    locale: 'zh-CN',
  },
  projects: [
    {
      name: 'edge',
      use: {
        ...devices['Desktop Edge'],
        channel: 'msedge',
        // 复用登录态，避免重复登录；auth 状态由 helpers/login.js 生成
        storageState: 'state/admin.json',
      },
    },
  ],
});
