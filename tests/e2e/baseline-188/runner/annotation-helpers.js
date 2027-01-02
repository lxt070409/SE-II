import { expect } from '@playwright/test';
import { appendFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { join } from 'node:path';

export const out = process.env.OUT;
export const task = Number(process.env.ANNOTATION_TASK);
export const text = ['甲称“已付；未欠”。', '乙出示收据。', '法院确认已支付。'];
export const btn = (p, name) => p.getByRole('button', { name, exact: true });
export const click = (p, name) => btn(p, name).click();
export const pathOf = (d) => '/documents/' + d;
export const wb = (d) => '/tasks/' + task + pathOf(d) + '/workbench';
const sha = task && out ? execFileSync('git', ['rev-parse', '--short', 'HEAD'], { encoding: 'utf8' }).trim() : '';
const now = () => new Date().toISOString();
const tokens = new WeakMap();
const seen = new Set();

function log(file, row) {
  appendFileSync(join(out, file + '.jsonl'), JSON.stringify({ time: now(), sha, task, ...row }) + '\n');
}
export async function mark(p, id, actual) {
  const key = typeof id === 'number' ? 'B-' + String(id).padStart(3, '0') : id;
  expect(seen.has(key), key).toBe(false);
  seen.add(key);
  const file = key + '.png';
  await p.screenshot({
    path: join(out, file),
    fullPage: true,
    animations: 'disabled',
    mask: [p.locator('input[type=password],input[name=loginName],.user-info,.auth-user')],
  });
  log('checks', {
    key,
    actual,
    file,
    result: [83, 101].includes(id) ? '另核箭头可见性' : '通过',
  });
  console.log(key, actual);
}
export function complete() {
  for (let n = 67; n <= 104; n++) expect(seen.has('B-' + String(n).padStart(3, '0')), String(n)).toBe(true);
}
export async function signIn(browser, baseURL, user) {
  const context = await browser.newContext({
    baseURL,
    locale: 'zh-CN',
    serviceWorkers: 'block',
    viewport: { width: 1720, height: 1030 },
  });
  const p = await context.newPage();
  p.setDefaultTimeout(6000);
  p.on('pageerror', (err) => log('errors', { message: err.message }));
  p.on('response', async (r) => {
    const path = new URL(r.url()).pathname;
    if (!path.startsWith('/api/v1/') || path.includes('/auth/')) return;
    const data = await r.json().catch(() => null);
    log('network', {
      path,
      method: r.request().method(),
      status: r.status(),
      code: data?.code,
      version: data?.data?.version,
      submission: data?.data?.submission?.submissionId,
    });
  });
  await p.goto('/login');
  await p.locator('[name=loginName]').fill(user);
  const key = user === 'edge_judge_other' ? 'adjudicator' : user;
  await p.locator('[name=password]').fill(process.env['PW_' + key]);
  const session = await action(p, '/auth/login', () => click(p, '登录系统'));
  await expect(p).not.toHaveURL(/\/login/);
  expect(session.token?.length > 0).toBe(true);
  expect(session.activeRole).toBe(key === 'adjudicator' ? 'ADJUDICATOR' : 'ANNOTATOR');
  log('network', { path: '/api/v1/auth/login', method: 'POST', status: 200, code: 0, role: session.activeRole });
  tokens.set(p, session.token);
  return p;
}
// 从同一登录会话通过 Vite 代理发出 UI 正常情况下不提供的非法请求。
export async function api(p, path, method = 'GET', data, status = 200, code = 0) {
  const r = await p.request.fetch('/api/v1' + path, {
    method,
    data,
    headers: { Authorization: 'Bearer ' + tokens.get(p) },
  });
  const body = await r.json();
  log('network', {
    path: '/api/v1' + path,
    method,
    status: r.status(),
    code: body.code,
    version: body.data?.version,
  });
  expect([r.status(), body.code], path + ' ' + body.message).toEqual([status, code]);
  return body.data;
}
export async function action(p, path, fn, status = 200, code = 0) {
  const [r] = await Promise.all([p.waitForResponse((r) => new URL(r.url()).pathname.endsWith(path)), fn()]);
  const body = await r.json();
  expect([r.status(), body.code], path + ' ' + body.message).toEqual([status, code]);
  return body.data;
}
export async function claim(p, tag = '主') {
  await p.goto('/my-tasks');
  const title = '标验-' + task + '-' + tag;
  const taskRow = p.locator('tbody tr').filter({ has: p.getByText('M5 标注验收-' + task, { exact: true }) });
  if (!(await p.getByText(title, { exact: true }).count())) {
    await p.getByRole('button', { name: '查看我的文书' }).first().waitFor();
    if (!(await p.getByText(title, { exact: true }).count())) await click(taskRow, '查看我的文书');
  }
  const row = p.locator('tr').filter({ hasText: title });
  return action(p, '/workbench', () => click(row, '领取并进入工作台'));
}
export async function reload(p) {
  return action(p, '/workbench', () => p.reload());
}
export async function submit(p) {
  await click(p, '提交本轮');
  const result = await action(p, '/submissions', () => click(p, '保存并提交'));
  await expect(p.getByText('已提交 · 只读', { exact: true })).toBeVisible();
  return result.submission.submissionId;
}
export async function queue(p, progress, round = '命题轮') {
  await action(p, '/adjudication/queue', () => p.goto('/adjudication'));
  await p.locator('input[type=number]').fill(String(task));
  await p.locator('.filter-bar input[type=text]').fill('标验-' + task + '-主');
  const data = await action(p, '/adjudication/queue', () => click(p, '查询'));
  const row = p.locator('tr').filter({ has: p.locator('.round-pill') });
  if (!progress) {
    expect(data.items).toHaveLength(0);
    await expect(p.getByText(/当前筛选条件下暂无待裁定文书/)).toBeVisible();
  } else {
    expect(data.items).toHaveLength(1);
    await expect(row).toHaveCount(1);
    expect(data.items[0].taskId).toBe(task);
    await expect(row).toContainText(round);
    await expect(row).toContainText('标验-' + task + '-主');
    await expect(row.locator('.progress-pill')).toHaveText(progress + ' / 2');
  }
}

export async function add(p, type, one, two, invalid) {
  const selects = p.locator('.rel-form select');
  await selects.first().selectOption(type);
  if (type === 'I') {
    const boxes = p.locator('.identity-check input');
    for (const i of [one, two]) await boxes.nth(i - 1).check();
  } else {
    await selects.nth(1).selectOption({ index: one - 1 });
    await selects.nth(2).selectOption({ index: two - 1 });
  }
  const send = async () => {
    await click(p, '新增并保存关系');
    const warning = btn(p, '确认为合理例外并保存');
    if (await warning.isVisible()) await warning.click();
  };
  if (invalid) {
    const before = await p.locator('.rel-item').count();
    await send();
    await expect(p.getByText(invalid).first()).toBeVisible();
    await expect(p.locator('.rel-item')).toHaveCount(before);
  } else await action(p, '/relations', send);
}
export async function removeLast(p) {
  await action(p, '/relations', () => click(p.locator('.rel-item').last(), '移除'));
}
