// @ts-check
import { request } from '@playwright/test';

/**
 * 登录辅助：真实 JWT 登录，把令牌与角色写入 storageState。
 *
 * 后端地址从环境变量读取，默认 http://localhost:8080/api/v1。
 * 验收要求真实登录，不伪造记录；本辅助仅封装登录动作，不绕过鉴权。
 */

const API_BASE = process.env.API_BASE ?? 'http://localhost:8080/api/v1';

/**
 * @param {string} loginName
 * @param {string} password
 * @param {string} [activeRole] 兼任账号登录时选择进入的角色码
 * @returns {Promise<{token: string, user: any}>}
 */
export async function login(loginName, password, activeRole) {
  const ctx = await request.newContext({ baseURL: API_BASE });
  const body = activeRole ? { loginName, password, activeRole } : { loginName, password };
  const resp = await ctx.post('/auth/login', { data: body });
  if (!resp.ok()) {
    const text = await resp.text();
    throw new Error(`登录失败 ${resp.status()}: ${text}`);
  }
  const payload = await resp.json();
  // 契约约定：成功 code=0，data 内含 token 与 user
  const data = payload?.data ?? payload;
  await ctx.dispose();
  return { token: data?.token, user: data?.user ?? data };
}

/**
 * 生成 storageState 文件（供 playwright 复用登录态）。
 * @param {import('@playwright/test').Browser} browser
 * @param {{loginName: string, password: string, activeRole?: string}} cred
 * @param {string} frontendBase 前端地址，用于种下 token 的 origin
 * @param {string} outFile
 */
export async function saveState(browser, cred, frontendBase, outFile) {
  const { token } = await login(cred.loginName, cred.password, cred.activeRole);
  const ctx = await browser.newContext({ baseURL: frontendBase });
  const origin = new URL(frontendBase).origin;
  await ctx.addInitScript((t) => {
    localStorage.setItem('xilitai.token', t);
  }, token);
  await ctx.storageState({ path: outFile });
  await ctx.close();
}

/**
 * 常见演示账号（来自 seed，仅角色标识，不含口令本身）。
 */
export const SEED_ACCOUNTS = {
  admin: { loginName: 'admin', activeRole: 'ADMIN' },
  annotator: { loginName: 'annotator', activeRole: 'ANNOTATOR' },
  adjudicator: { loginName: 'adjudicator', activeRole: 'ADJUDICATOR' },
  teacher: { loginName: 'teacher', activeRole: 'TEACHER' },
  student: { loginName: 'student', activeRole: 'STUDENT' },
};
