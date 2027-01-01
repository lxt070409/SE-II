// @ts-check
// 188 项交互基线 · 公共域（B-001 ~ B-018）
// 覆盖：登录、路由守卫、顶部导航、令牌持久化
// 运行：npm run smoke 之外，用 npx playwright test specs/common.spec.js
// 说明：依赖真实后端与前端 dev（http://localhost:5173）。部分反例（锁定/过期/伪造令牌）
//       需特殊前置条件，用 test.skip 标注，实机验收时按前置条件放开。
import { test, expect } from '@playwright/test';

const BASE = 'http://localhost:5173';

// 登录辅助：真实登录并等待跳离 /login
async function login(page, user = 'teacher', pass = 'teacher123') {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
}

test.describe('登录页（/login）', () => {
  test('B-001 页面加载：渲染登录表单', async ({ page }) => {
    await page.goto('/login');
    await expect(page.locator('input[name="loginName"]')).toBeVisible();
    await expect(page.locator('input[name="password"]')).toBeVisible();
    await expect(page.locator('button.submit')).toBeVisible();
  });

  test('B-002 登录名空校验：提交被前端拦截', async ({ page }) => {
    await page.goto('/login');
    await page.locator('input[name="password"]').fill('teacher123');
    await page.locator('button.submit').click();
    // required 校验：仍停留在登录页，未跳转
    await expect(page).toHaveURL(/\/login/);
  });

  test('B-003 口令空校验：提交被前端拦截', async ({ page }) => {
    await page.goto('/login');
    await page.locator('input[name="loginName"]').fill('teacher');
    await page.locator('button.submit').click();
    await expect(page).toHaveURL(/\/login/);
  });

  test('B-004 口令错误：显示统一失败文案', async ({ page }) => {
    await login(page, 'teacher', 'wrongpass123');
    await expect(page.locator('.error')).toBeVisible();
    await expect(page).toHaveURL(/\/login/);
  });

  test.skip('B-005 账号锁定：连续 5 次失败后锁定 15 分钟', async ({ page }) => {
    // 前置：需一个可被锁定的账号，且执行 5 次失败登录后验证 423/ACCOUNT_LOCKED 文案
    for (let i = 0; i < 5; i++) {
      await login(page, 'teacher', 'wrongpass123');
      await page.waitForTimeout(200);
    }
    await login(page, 'teacher', 'teacher123');
    await expect(page.locator('.error')).toBeVisible();
  });

  test('B-006 登录成功跳转：签发 JWT 跳默认首页', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
  });

  test('B-007 多角色选择：admin 兼任账号登录后可切换', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await expect(page).not.toHaveURL(/\/login/);
    // admin 兼任 ANNOTATOR，顶栏出现角色切换入口
    await expect(page.locator('.role-switcher')).toBeVisible();
  });

  test('B-008 已登录访问登录页：重定向首页', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
    await page.goto('/login');
    await expect(page).not.toHaveURL(/\/login/);
  });
});

test.describe('全局路由守卫', () => {
  test('B-009 未登录拦截：访问受保护页拦回 /login', async ({ page }) => {
    await page.goto('/teach/exercises');
    await expect(page).toHaveURL(/\/login/);
  });

  test('B-010 角色越权拦截：非授权角色访问受限页拦回首页', async ({ page }) => {
    await login(page, 'student', 'student123');
    await expect(page).not.toHaveURL(/\/login/);
    // 学生无 TEACHER 权限，访问教师端点应被拦回首页（不进入目标页）
    await page.goto('/teach/stats');
    await expect(page).not.toHaveURL(/\/teach\/stats/);
    await expect(page.locator('.home')).toBeVisible();
  });

  test('B-011 404 页：访问不存在路径渲染 NotFoundView', async ({ page }) => {
    await page.goto('/no-such-page');
    await expect(page.locator('.not-found')).toBeVisible();
  });
});

test.describe('顶部导航', () => {
  test('B-012 当前用户与角色展示', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page.locator('.name')).toContainText('教师');
  });

  test('B-013 登出：清除令牌回到 /login', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
    await page.getByRole('button', { name: '退出' }).click();
    await expect(page).toHaveURL(/\/login/);
  });

  test('B-014 角色切换：admin 兼任账号切换激活角色', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await expect(page.locator('.role-switcher')).toBeVisible();
    // 切换后快捷入口随之变化（至少切换动作本身可完成）
    const chips = page.locator('.role-chip');
    const count = await chips.count();
    await expect(count).toBeGreaterThan(1);
    await chips.first().click();
  });

  test('B-015 刷新保持登录：/auth/me 返回 200 保持登录', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
    await page.reload();
    await expect(page).not.toHaveURL(/\/login/);
  });
});

test.describe('令牌', () => {
  test.skip('B-016 令牌过期：过期令牌拦回登录', async ({ page }) => {
    // 前置：需构造已过期 JWT 注入 localStorage 后访问受保护页，验证被拦回
    // 实机按 JWT 结构生成过期 token 写入 localStorage 后放开本用例
  });

  test.skip('B-017 伪造令牌：伪造 Bearer 访问返回 401', async ({ page }) => {
    // 前置：需构造伪造 token 触发后端 401/1001；纯前端难模拟，实机建议用 curl 验证
  });

  test('B-018 首页加载：登录后访问 / 渲染工作台首页', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
    await page.goto('/');
    await expect(page.locator('.home')).toBeVisible();
  });
});
