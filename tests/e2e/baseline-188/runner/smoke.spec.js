// @ts-check
import { test, expect } from '@playwright/test';

/**
 * 冒烟检查（D-D1-02 出口要求：至少 1 条冒烟可通过）
 *
 * 两条：
 * 1. 页面可达性冒烟 —— 不依赖后端，验证 Edge channel + baseURL 骨架可用。
 * 2. 登录冒烟 —— 依赖真实后端，验证登录表单与跳转（验收环境执行）。
 *
 * 运行：npm run smoke（默认跳过依赖后端的登录冒烟，避免无后端时误报失败）
 * 完整：SMOKE_FULL=1 npm run smoke
 */

test('冒烟：前端首页可达', async ({ page }) => {
  await page.goto('/');
  // 未登录应被守卫拦回登录页（或首页本身已渲染）
  await expect(page).toHaveURL(/\/login|\/$/);
});

test.describe('登录冒烟（需真实后端）', () => {
  test.skip(!process.env.SMOKE_FULL, '默认跳过，设 SMOKE_FULL=1 且后端就绪后执行');

  test('冒烟：真实登录跳转', async ({ page }) => {
    await page.goto('/login');
    await page.getByLabel(/登录名|账号|loginName/i).fill(process.env.SMOKE_USER ?? 'teacher');
    await page.getByLabel(/口令|密码|password/i).fill(process.env.SMOKE_PASS ?? 'teacher123');
    await page.getByRole('button', { name: /登录|login/i }).click();
    await expect(page).not.toHaveURL(/\/login/);
  });
});
