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
  testDir: '..',
  testMatch: '**/*.spec.js',
  testIgnore: '**/node_modules/**',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1, // 验收按序执行，避免共享测试数据竞争
  retries: 0,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  use: {
    baseURL,
    // 关闭 trace/video/screenshot 失败留存：避免每个用例收尾清理产物时触发
    // 沙箱「批量删除守卫」，导致用例被误判失败。验收只取 PASS/FAIL 干净结果。
    trace: 'off',
    screenshot: 'off',
    video: 'off',
    locale: 'zh-CN',
  },
  projects: [
    {
      name: 'edge',
      use: {
        ...devices['Desktop Edge'],
        channel: 'msedge',
        // 不在此处全局指定 storageState，否则未预先生成 state 文件时所有用例都会在启动即报 ENOENT。
        // 需要登录态的用例请用 helpers/login.js 显式登录或自行 goto('/login') 走真实登录流程。
      },
    },
  ],
});
