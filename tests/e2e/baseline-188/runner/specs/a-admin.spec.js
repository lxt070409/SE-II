// @ts-check
// 188 项交互基线 · A 域（管理端）B-019 ~ B-066
// 覆盖：UC-01 任务管理、UC-02 文书导入与提取确认、UC-03 标签配置、
//       UC-04 人员分配与发布、UC-05 用户与班级、UC-06 我的任务
// 运行（需先按 tests/e2e/baseline-188/README.md 准备独立验收库与前后端）：
//   $env:BASE_URL='http://127.0.0.1:5173'
//   npx playwright test specs/a-admin.spec.js --project=edge
// 说明：A 域以 admin/admin123（ADMIN）登录，依赖真实后端 + 真实接口前端（VITE_USE_MOCK=false）。
//       用例按序执行并创建带时间戳的独立数据；证据截图写入 tests/e2e/baseline-188/evidence/。
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const EVIDENCE_DIR = path.resolve(__dirname, '../../evidence');
const FIXTURE_DIR = path.resolve(__dirname, '../../../fixtures/admin-m5');
const API_BASE = process.env.API_BASE_URL ?? 'http://127.0.0.1:8080/api/v1';
const STAMP = Date.now();
const ADMIN = { loginName: 'admin', password: 'admin123' };

test.describe.configure({ mode: 'serial' });

let adminToken = '';
let taskId = 0;
let taskTitle = '';
let pasteCase = '';
let pasteText = '';
let docPasteId = 0;
let unconfirmedDocId = 0;
let publishedTaskId = 0;
let publishedTaskNo = '';
let publishedDocId = 0;
let publishedCase = '';
let newLogin = '';
let classId = 0;
let className = '';

function sha256(text) {
  return crypto.createHash('sha256').update(text, 'utf8').digest('hex');
}

async function shot(page, id) {
  fs.mkdirSync(EVIDENCE_DIR, { recursive: true });
  await page.screenshot({ path: path.join(EVIDENCE_DIR, id + '.png'), fullPage: false });
}

async function rawApi(method, route, token, body) {
  const headers = { Accept: 'application/json' };
  if (token) headers.Authorization = 'Bearer ' + token;
  const init = { method, headers };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(body);
  }
  const resp = await fetch(API_BASE + route, init);
  let json = null;
  try { json = await resp.json(); } catch { /* non-json */ }
  return { status: resp.status, code: json?.code, message: json?.message, data: json?.data };
}

async function apiOk(method, route, token, body) {
  const r = await rawApi(method, route, token, body);
  expect(r.status, method + ' ' + route + ' should return HTTP 200: ' + JSON.stringify(r)).toBe(200);
  expect(r.code, method + ' ' + route + ' business code: ' + JSON.stringify(r)).toBe(0);
  return r.data;
}

async function apiErr(method, route, token, body, statuses, codes) {
  const r = await rawApi(method, route, token, body);
  expect(statuses, method + ' ' + route + ' HTTP status (got ' + r.status + '/' + r.code + ' ' + r.message + ')').toContain(r.status);
  expect(codes, method + ' ' + route + ' error code (got ' + r.status + '/' + r.code + ' ' + r.message + ')').toContain(r.code);
  return r;
}

async function login(page, user, pass) {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
  await expect(page).not.toHaveURL(/\/login/);
}

function field(scope, label) {
  return scope.locator('label').filter({ hasText: label }).locator('input, textarea, select').first();
}

async function waitApiClick(page, locator, method, routePrefix) {
  const [resp] = await Promise.all([
    page.waitForResponse((r) => {
      const u = new URL(r.url());
      return r.request().method() === method && u.pathname.startsWith('/api/v1' + routePrefix);
    }, { timeout: 20000 }),
    locator.click(),
  ]);
  const json = await resp.json().catch(() => null);
  return { status: resp.status(), code: json?.code, message: json?.message, data: json?.data };
}

async function openTaskDetail(page, id) {
  await login(page, ADMIN.loginName, ADMIN.password);
  await page.goto('/admin/tasks/' + id);
  await expect(page.getByRole('button', { name: '文书与提取确认' })).toBeVisible();
}

async function createConfiguredDraft(suffix, text) {
  const title = 'A基线发布-' + STAMP;
  const task = await apiOk('POST', '/tasks', adminToken, {
    title, cause: '买卖合同纠纷', description: '188 基线发布准备', guideVersion: 'GUIDE-2026.1',
    startAt: '2027-01-02T09:00:00', endAt: '2027-01-03T18:00:00',
  });
  const caseNo = 'B028-' + STAMP + '-' + suffix;
  const doc = await apiOk('POST', '/tasks/' + task.taskId + '/documents', adminToken, {
    caseNo, cause: '买卖合同纠纷', court: '基线验收法院', docVersion: 'V1', text,
  });
  const ext = await apiOk('GET', '/tasks/' + task.taskId + '/documents/' + doc.docId + '/extract', adminToken);
  const cand = ext.candidates[0];
  await apiOk('PUT', '/tasks/' + task.taskId + '/documents/' + doc.docId + '/extract', adminToken, {
    charStart: cand.charStart, charEnd: cand.charEnd, note: '基线发布前提确认',
  });
  await apiOk('POST', '/tasks/' + task.taskId + '/assignments', adminToken, {
    assignments: [{ docId: doc.docId, annotatorIds: [2, 6], adjudicatorId: 3 }],
  });
  return { taskId: task.taskId, docId: doc.docId, caseNo, title };
}

test.beforeAll(async () => {
  const session = await rawApi('POST', '/auth/login', null, { ...ADMIN, roleCode: 'ADMIN' });
  expect(session.status, '真实后端与验收库必须可用: ' + JSON.stringify(session)).toBe(200);
  expect(session.code).toBe(0);
  adminToken = session.data.token;
});

test.describe('UC-01 任务管理（/admin/tasks、/admin/tasks/new）', () => {
  test('B-019 任务列表加载', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('任务号');
    await expect(page.getByRole('link', { name: '新建任务' })).toBeVisible();
    await shot(page, 'B-019');
  });

  test('B-020 任务列表筛选', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks');
    await expect(page.locator('.adm-toolbar')).toBeVisible();
    await page.locator('.adm-toolbar select').first().selectOption('ACTIVE');
    await page.getByPlaceholder('任务标题或编号').fill('买卖合同');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page.locator('.adm-table')).toBeVisible();
    await shot(page, 'B-020');
  });

  test('B-021 新建任务表单', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks/new');
    await expect(page.getByLabel(/任务标题/)).toBeVisible();
    await expect(page.getByLabel(/案由/)).toBeVisible();
    await expect(page.getByLabel(/指南版本/)).toBeVisible();
    await expect(page.getByLabel(/计划开始时间/)).toBeVisible();
    await expect(page.getByLabel(/计划截止时间/)).toBeVisible();
    await expect(page.getByRole('button', { name: '保存草稿并进入配置' })).toBeVisible();
    await shot(page, 'B-021');
  });

  test('B-022 标题空校验', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks/new');
    await page.getByRole('button', { name: '保存草稿并进入配置' }).click();
    await expect(page).toHaveURL(/\/admin\/tasks\/new/);
    await shot(page, 'B-022');
  });

  test('B-023 案由空校验', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks/new');
    await page.getByLabel(/任务标题/).fill('验收临时任务标题');
    await page.getByRole('button', { name: '保存草稿并进入配置' }).click();
    await expect(page).toHaveURL(/\/admin\/tasks\/new/);
    await shot(page, 'B-023');
  });

  test('B-024 时间非法校验', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks/new');
    await page.getByLabel(/任务标题/).fill('B024-时间负例-' + STAMP);
    await page.getByLabel(/案由/).fill('买卖合同纠纷');
    await page.getByLabel(/计划开始时间/).fill('2027-01-10T18:00');
    await page.getByLabel(/计划截止时间/).fill('2027-01-10T09:00');
    const r = await waitApiClick(page, page.getByRole('button', { name: '保存草稿并进入配置' }), 'POST', '/tasks');
    expect(r.status).toBe(400);
    expect(r.code).toBe(9002);
    await expect(page.locator('.adm-error')).toContainText('结束时间必须晚于开始时间');
    await expect(page).toHaveURL(/\/admin\/tasks\/new/);
    await shot(page, 'B-024');
  });

  test('B-025 创建草稿任务', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/tasks/new');
    taskTitle = 'A基线草稿-' + STAMP;
    await page.getByLabel(/任务标题/).fill(taskTitle);
    await page.getByLabel(/案由/).fill('买卖合同纠纷');
    await page.getByLabel(/指南版本/).fill('GUIDE-2026.1');
    await page.getByLabel(/计划开始时间/).fill('2027-01-02T09:00');
    await page.getByLabel(/计划截止时间/).fill('2027-01-02T18:00');
    await page.getByLabel(/任务说明/).fill('A 域 188 基线真实浏览器验收草稿');
    const r = await waitApiClick(page, page.getByRole('button', { name: '保存草稿并进入配置' }), 'POST', '/tasks');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    taskId = r.data.taskId;
    expect(taskId).toBeGreaterThan(0);
    expect(r.data.status).toBe('DRAFT');
    expect(r.data.taskNo).toBeFalsy();
    await page.waitForURL('**/admin/tasks/' + taskId);
    await expect(page.locator('body')).toContainText(taskTitle);
    await expect(page.locator('body')).toContainText('草稿（未占号）');
    await expect(field(page, '任务标题 *')).toHaveValue(taskTitle);
    await shot(page, 'B-025');
  });
});

test.describe('UC-02 文书导入与提取确认（/admin/tasks/:id）', () => {
  test('B-026 任务详情页签', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    for (const tab of ['文书与提取确认', '标签配置', '人员分配', '发布']) {
      await expect(page.getByRole('button', { name: tab })).toBeVisible();
    }
    await expect(page.locator('body')).toContainText(taskTitle);
    await shot(page, 'B-026');
  });

  test('B-027 发布前置缺失提示', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '发布' }).click();
    await expect(page.locator('.issues-box')).toBeVisible();
    await expect(page.locator('.issues-box')).toContainText('发布前仍需完成');
    const issues = await page.locator('.issues-box li').allInnerTexts();
    expect(issues.length).toBeGreaterThan(0);
    await expect(page.getByRole('button', { name: '发布任务' })).toBeDisabled();
    await shot(page, 'B-027');
  });

  test('B-028 发布任务', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    pasteText = '（2027）基线民初字第28号\n原告：甲公司。被告：乙公司。\n本院认为，合同依法成立并生效，双方应当按照约定全面履行义务。';
    const prep = await createConfiguredDraft('publish', pasteText);
    publishedTaskId = prep.taskId;
    publishedDocId = prep.docId;
    publishedCase = prep.caseNo;
    await openTaskDetail(page, publishedTaskId);
    await page.getByRole('button', { name: '发布' }).click();
    await expect(page.locator('.ready-box')).toContainText('四类配置齐备');
    await page.getByRole('button', { name: '发布任务' }).click();
    const dialog = page.locator('.modal-card');
    await expect(dialog).toContainText('确认发布任务');
    const r = await waitApiClick(page, dialog.locator('.xl-btn--primary'), 'POST', '/tasks/' + publishedTaskId + '/publish');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    publishedTaskNo = r.data.taskNo;
    expect(publishedTaskNo).toMatch(/^TASK-\d{8}-\d{2}$/);
    expect(r.data.status).toBe('ACTIVE');
    await expect(page.locator('body')).toContainText('任务已发布');
    await expect(page.locator('body')).toContainText(publishedTaskNo);
    await shot(page, 'B-028');
  });

  test('B-029 任务号格式', async ({ page }) => {
    expect(publishedTaskId).toBeGreaterThan(0);
    await openTaskDetail(page, publishedTaskId);
    await expect(page.locator('body')).toContainText(publishedTaskNo);
    const task = await apiOk('GET', '/tasks/' + publishedTaskId, adminToken);
    expect(task.taskNo).toBe(publishedTaskNo);
    expect(task.taskNo).toMatch(/^TASK-\d{8}-\d{2}$/);
    await shot(page, 'B-029');
  });

  test('B-030 发布后标签只读', async ({ page }) => {
    expect(publishedTaskId).toBeGreaterThan(0);
    const labelsInfo = await apiOk('GET', '/tasks/' + publishedTaskId + '/labels', adminToken);
    await openTaskDetail(page, publishedTaskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    const labelsCard = page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first();
    await expect(labelsCard).toContainText('已冻结（只读）');
    const inputs = labelsCard.locator('input, select');
    const count = await inputs.count();
    expect(count).toBeGreaterThan(0);
    for (let i = 0; i < count; i++) {
      await expect(inputs.nth(i)).toBeDisabled();
    }
    const payload = { guideVersion: labelsInfo.guideVersion, labels: labelsInfo.labels.map((l) => ({ code: l.code, displayName: l.displayName, level: l.level, parentCode: l.parentCode, category: l.category, sortNo: l.sortNo })) };
    await apiErr('PUT', '/tasks/' + publishedTaskId + '/labels', adminToken, payload, [409], [2020]);
    await shot(page, 'B-030');
  });

  test('B-031 导入文书-粘贴', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    pasteText = '（2027）基线民初字第31号\n原告：甲公司。被告：乙公司。\n本院认为，合同依法成立并生效，双方应当按照约定全面履行义务。';
    pasteCase = 'B031-' + STAMP + '-PASTE';
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '纯文本粘贴导入' }).click();
    const form = page.locator('form.text-import');
    await form.locator('textarea').fill(pasteText);
    await field(form, '案号（默认自动生成）').fill(pasteCase);
    await field(form, '案由').fill('买卖合同纠纷');
    await field(form, '法院').fill('基线验收法院');
    await field(form, '文书版本').fill('V1');
    const r = await waitApiClick(page, page.getByRole('button', { name: '保存纯文本文书' }), 'POST', '/tasks/' + taskId + '/documents');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    expect(r.data.extractStatus).toBe('PARSED');
    expect(r.data.sourceFormat).toBe('PASTE');
    docPasteId = r.data.docId;
    await expect(page.locator('.adm-table')).toContainText(pasteCase);
    await shot(page, 'B-031');
  });

  test('B-032 空白正文校验', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '纯文本粘贴导入' }).click();
    const form = page.locator('form.text-import');
    await form.locator('textarea').fill('   ');
    await page.getByRole('button', { name: '保存纯文本文书' }).click();
    await expect(page.locator('.adm-error')).toContainText('请粘贴文书正文');
    await apiErr('POST', '/tasks/' + taskId + '/documents', adminToken, {
      caseNo: 'B032-' + STAMP + '-BLANK', cause: '买卖合同纠纷', docVersion: 'V1', text: '   ',
    }, [400], [9002, 2021]);
    await shot(page, 'B-032');
  });

  test('B-033 重复文书校验', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '纯文本粘贴导入' }).click();
    const form = page.locator('form.text-import');
    await form.locator('textarea').fill(pasteText);
    await field(form, '案号（默认自动生成）').fill(pasteCase);
    await field(form, '案由').fill('买卖合同纠纷');
    await field(form, '法院').fill('基线验收法院');
    await field(form, '文书版本').fill('V1');
    const r = await waitApiClick(page, page.getByRole('button', { name: '保存纯文本文书' }), 'POST', '/tasks/' + taskId + '/documents');
    expect(r.status).toBe(409);
    expect(r.code).toBe(2016);
    await expect(page.locator('.adm-error')).toBeVisible();
    await shot(page, 'B-033');
  });

  test('B-034 确认提取范围', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    const row = page.locator('.adm-table tbody tr').filter({ hasText: pasteCase }).first();
    await row.getByRole('button', { name: /确认提取范围|查看\/调整/ }).click();
    const panel = page.locator('.adm-card').filter({ hasText: '提取范围确认 · 文书 #' + docPasteId }).first();
    await expect(panel).toBeVisible();
    await panel.locator('.candidate-list button').first().click();
    await field(panel, '备注').fill('基线验收确认提取范围');
    const r = await waitApiClick(page, panel.getByRole('button', { name: '确认提取范围' }), 'PUT', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    expect(r.data.extractStatus).toBe('CONFIRMED');
    const ext = await apiOk('GET', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract', adminToken);
    expect(ext.textFingerprint).toBe(sha256(pasteText));
    await expect(page.locator('.adm-table tbody tr').filter({ hasText: pasteCase }).first()).toContainText('CONFIRMED');
    await shot(page, 'B-034');
  });

  test('B-035 提取范围越界', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    const doc = await apiOk('POST', '/tasks/' + taskId + '/documents', adminToken, {
      caseNo: 'B035-' + STAMP + '-RANGE', cause: '买卖合同纠纷', court: '基线验收法院', docVersion: 'V1',
      text: '（2027）基线民初字第35号\n原告：甲公司。被告：乙公司。\n本院认为，提取范围必须满足左闭右开且不越界。',
    });
    unconfirmedDocId = doc.docId;
    await openTaskDetail(page, taskId);
    const row = page.locator('.adm-table tbody tr').filter({ hasText: 'B035-' + STAMP + '-RANGE' }).first();
    await row.getByRole('button', { name: '确认提取范围' }).click();
    const panel = page.locator('.adm-card').filter({ hasText: '提取范围确认 · 文书 #' + unconfirmedDocId }).first();
    await field(panel, '起始偏移').fill('10');
    await field(panel, '结束偏移').fill('5');
    await panel.getByRole('button', { name: '确认提取范围' }).click();
    await expect(page.locator('.adm-error')).toContainText('提取范围须满足');
    await apiErr('PUT', '/tasks/' + taskId + '/documents/' + unconfirmedDocId + '/extract', adminToken, {
      charStart: 10, charEnd: 5, note: '越界负例',
    }, [400], [2006]);
    await shot(page, 'B-035');
  });

  test('B-036 未确认禁止分配', async ({ page }) => {
    expect(unconfirmedDocId).toBeGreaterThan(0);
    await apiErr('POST', '/tasks/' + taskId + '/assignments', adminToken, {
      assignments: [{ docId: unconfirmedDocId, annotatorIds: [2, 6], adjudicatorId: 3 }],
    }, [409, 400], [2005]);
    await openTaskDetail(page, taskId);
    await expect(page.locator('.adm-table tbody tr').filter({ hasText: 'B035-' + STAMP + '-RANGE' }).first()).toContainText('PARSED');
    await shot(page, 'B-036');
  });

  test('B-037 文件上传', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    const cases = [
      { file: 'sample.txt', format: 'TXT', caseNo: 'B037-' + STAMP + '-TXT' },
      { file: 'sample.docx', format: 'DOCX', caseNo: 'B037-' + STAMP + '-DOCX' },
      { file: 'sample.pdf', format: 'PDF', caseNo: 'B037-' + STAMP + '-PDF' },
    ];
    for (const c of cases) {
      const form = page.locator('form').filter({ has: page.locator('input[type=file]') }).first();
      await form.locator('input[type=file]').setInputFiles(path.join(FIXTURE_DIR, c.file));
      await field(form, '案号（默认取文件名）').fill(c.caseNo);
      await field(form, '案由（默认同任务案由）').fill('买卖合同纠纷');
      await field(form, '法院').fill('基线验收法院');
      await field(form, '文书版本').fill('V1');
      const r = await waitApiClick(page, page.getByRole('button', { name: '上传并解析' }), 'POST', '/tasks/' + taskId + '/documents');
      expect(r.status).toBe(200);
      expect(r.code).toBe(0);
      expect(r.data.extractStatus).toBe('PARSED');
      expect(r.data.sourceFormat).toBe(c.format);
      const row = page.locator('.adm-table tbody tr').filter({ hasText: c.caseNo }).first();
      await expect(row).toContainText('PARSED');
      await row.getByRole('button', { name: '确认提取范围' }).click();
      const panel = page.locator('.adm-card').filter({ hasText: '提取范围确认 · 文书 #' + r.data.docId }).first();
      await expect(panel.locator('.candidate-list button').first()).toBeVisible();
      await panel.getByRole('button', { name: '关闭' }).click();
    }
    await shot(page, 'B-037');
  });

  test('B-038 不支持后缀', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    const form = page.locator('form').filter({ has: page.locator('input[type=file]') }).first();
    await form.locator('input[type=file]').setInputFiles({ name: 'bad.exe', mimeType: 'application/octet-stream', buffer: Buffer.from('not a document') });
    await field(form, '案号（默认取文件名）').fill('B038-' + STAMP + '-BAD');
    const r = await waitApiClick(page, page.getByRole('button', { name: '上传并解析' }), 'POST', '/tasks/' + taskId + '/documents');
    expect(r.status).toBe(400);
    expect(r.code).toBe(2014);
    await expect(page.locator('.adm-error')).toBeVisible();
    await shot(page, 'B-038');
  });

  test('B-039 超大文件', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    const form = page.locator('form').filter({ has: page.locator('input[type=file]') }).first();
    await form.locator('input[type=file]').setInputFiles({ name: 'too-big.txt', mimeType: 'text/plain', buffer: Buffer.alloc(20 * 1024 * 1024 + 1, 0x61) });
    await field(form, '案号（默认取文件名）').fill('B039-' + STAMP + '-BIG');
    const r = await waitApiClick(page, page.getByRole('button', { name: '上传并解析' }), 'POST', '/tasks/' + taskId + '/documents');
    expect(r.status).toBe(413);
    if (r.code !== undefined) expect(r.code).toBe(2015);
    // 413 时浏览器响应体可能被截断；用同一接口直接复核业务码与错误消息
    const fd = new FormData();
    fd.append('file', new Blob([Buffer.alloc(20 * 1024 * 1024 + 1, 0x61)], { type: 'text/plain' }), 'too-big-direct.txt');
    const direct = await fetch(API_BASE + '/tasks/' + taskId + '/documents?caseNo=' + encodeURIComponent('B039-' + STAMP + '-DIRECT'), {
      method: 'POST', headers: { Authorization: 'Bearer ' + adminToken }, body: fd,
    });
    expect(direct.status).toBe(413);
    const directJson = await direct.json();
    expect(directJson.code).toBe(2015);
    await expect(page.locator('.adm-error')).toBeVisible();
    await shot(page, 'B-039');
  });

  test('B-040 解析失败提示', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    const caseNo = 'B040-' + STAMP + '-BROKEN';
    const form = page.locator('form').filter({ has: page.locator('input[type=file]') }).first();
    await form.locator('input[type=file]').setInputFiles({ name: 'broken.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4 broken') });
    await field(form, '案号（默认取文件名）').fill(caseNo);
    const r = await waitApiClick(page, page.getByRole('button', { name: '上传并解析' }), 'POST', '/tasks/' + taskId + '/documents');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    expect(r.data.extractStatus).toBe('FAILED');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: caseNo }).first();
    await expect(row).toContainText('FAILED');
    await expect(row).toContainText('PDF');
    await expect(page.locator('body')).toContainText('解析失败');
    await shot(page, 'B-040');
  });
});

test.describe('UC-03 标签配置（/admin/tasks/:id）', () => {
  test('B-041 默认标签展示', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    const labelsCard = page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first();
    const rows = labelsCard.locator('tbody tr');
    await expect(rows).toHaveCount(16);
    const codes = [];
    for (let i = 0; i < 16; i++) codes.push(await rows.nth(i).locator('.cell-input').first().inputValue());
    for (const code of ['SF', 'GF', 'SM', 'SM-C', 'GM', 'GM-L', 'GM-I', 'GM-U', 'GM-M', 'GM-O', 'IS', 'AS', 'SS', 'JG', 'JD', 'Non-O']) {
      expect(codes, 'default label ' + code).toContain(code);
    }
    await expect(labelsCard).toContainText('草稿可编辑');
    await shot(page, 'B-041');
  });

  test('B-042 标签指南版本选择', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    const labelsCard = page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first();
    const guide = field(labelsCard, '指南版本');
    await expect(guide).toBeEnabled();
    await expect(guide).toHaveValue('GUIDE-2026.1');
    const firstRow = labelsCard.locator('tbody tr').first();
    const nameInput = firstRow.locator('.cell-input').nth(1);
    const sortInput = firstRow.locator('.sort-input');
    await expect(nameInput).toBeEnabled();
    await expect(sortInput).toBeEnabled();
    const before = await nameInput.inputValue();
    expect(before.length).toBeGreaterThan(0);
    await nameInput.fill('事实要素·基线');
    await sortInput.fill('11');
    await expect(nameInput).toHaveValue('事实要素·基线');
    await expect(sortInput).toHaveValue('11');
    await shot(page, 'B-042');
  });

  test('B-043 保存标签配置', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    const labelsCard = page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first();
    const firstRow = labelsCard.locator('tbody tr').first();
    await expect(firstRow.locator('.cell-input').first()).toHaveValue('SF');
    await firstRow.locator('.cell-input').nth(1).fill('事实要素·基线');
    await firstRow.locator('.sort-input').fill('11');
    const r = await waitApiClick(page, page.getByRole('button', { name: '保存标签配置' }), 'PUT', '/tasks/' + taskId + '/labels');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await expect(page.locator('body')).toContainText('标签配置已保存');
    const labelsInfo = await apiOk('GET', '/tasks/' + taskId + '/labels', adminToken);
    const sf = labelsInfo.labels.find((l) => l.code === 'SF');
    expect(sf.displayName).toBe('事实要素·基线');
    expect(sf.sortNo).toBe(11);
    await expect(firstRow.locator('.cell-input').nth(1)).toHaveValue('事实要素·基线');
    await shot(page, 'B-043');
  });

  test('B-044 标签非法校验', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    const labelsInfo = await apiOk('GET', '/tasks/' + taskId + '/labels', adminToken);
    const payload = { guideVersion: labelsInfo.guideVersion, labels: labelsInfo.labels.map((l) => ({ code: l.code, displayName: l.displayName, level: l.level, parentCode: l.parentCode, category: l.category, sortNo: l.sortNo })) };
    payload.labels[1].code = payload.labels[0].code;
    await apiErr('PUT', '/tasks/' + taskId + '/labels', adminToken, payload, [400], [2007]);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    await expect(page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first()).toContainText('草稿可编辑');
    await shot(page, 'B-044');
  });

  test('B-045 标签树规则', async ({ page }) => {
    expect(taskId).toBeGreaterThan(0);
    const labelsInfo = await apiOk('GET', '/tasks/' + taskId + '/labels', adminToken);
    const base = () => labelsInfo.labels.map((l) => ({ code: l.code, displayName: l.displayName, level: l.level, parentCode: l.parentCode, category: l.category, sortNo: l.sortNo }));
    const noGmChild = base().filter((l) => l.parentCode !== 'GM');
    expect(noGmChild.some((l) => l.code === 'GM')).toBe(true);
    await apiErr('PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: labelsInfo.guideVersion, labels: noGmChild }, [400], [2007]);
    const badSmChild = base();
    const smChild = badSmChild.find((l) => l.parentCode === 'SM');
    expect(smChild).toBeTruthy();
    smChild.code = 'SM-X';
    await apiErr('PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: labelsInfo.guideVersion, labels: badSmChild }, [400], [2007]);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '标签配置' }).click();
    await expect(page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).first()).toContainText('草稿可编辑');
    await shot(page, 'B-045');
  });
});

test.describe('UC-04 人员分配与发布（/admin/tasks/:id）', () => {
  test('B-046 分配标注员', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '人员分配' }).click();
    const block = page.locator('.assign-doc').filter({ hasText: '文书 #' + docPasteId + ' ' }).first();
    await expect(block).toBeVisible();
    const labels = block.locator('label.check-item');
    for (let i = 0; i < await labels.count(); i++) {
      const cb = labels.nth(i).locator('input[type=checkbox]');
      const text = await labels.nth(i).innerText();
      if (text.includes('（annotator）') || text.includes('（annotator2）')) await cb.check();
      else if (await cb.isChecked()) await cb.uncheck();
    }
    await block.locator('select').selectOption('3');
    const r = await waitApiClick(page, block.getByRole('button', { name: '保存该文书分配' }), 'POST', '/tasks/' + taskId + '/assignments');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    expect(r.data.createdCount).toBe(3);
    const list = await apiOk('GET', '/tasks/' + taskId + '/assignments', adminToken);
    const active = list.items.filter((a) => a.docId === docPasteId);
    expect(active.find((a) => a.assignmentRole === 'ADJUDICATOR').assigneeId).toBe(3);
    expect(active.filter((a) => a.assignmentRole === 'ANNOTATOR').map((a) => a.assigneeId).sort()).toEqual([2, 6]);
    await expect(block).toContainText('2 标注员 / 1 裁定人');
    await shot(page, 'B-046');
  });

  test('B-047 分配人数越界', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '人员分配' }).click();
    const block = page.locator('.assign-doc').filter({ hasText: '文书 #' + docPasteId + ' ' }).first();
    const labels = block.locator('label.check-item');
    let checked = 0;
    for (let i = 0; i < await labels.count(); i++) {
      const cb = labels.nth(i).locator('input[type=checkbox]');
      if (await cb.isChecked()) {
        checked++;
        if (checked > 1) await cb.uncheck();
      }
    }
    await block.getByRole('button', { name: '保存该文书分配' }).click();
    await expect(page.locator('.adm-error')).toContainText('须选择 2～5 名标注员');
    const extra = await apiOk('POST', '/users', adminToken, { loginName: 'b047_' + STAMP, displayName: 'B047临时标注员', userType: 'N', roleCodes: ['ANNOTATOR'] });
    const sessions = await rawApi('POST', '/auth/login', null, { loginName: 'admin', password: 'admin123', roleCode: 'ADMIN' });
    expect(sessions.status).toBe(200);
    const r = await rawApi('POST', '/tasks/' + taskId + '/assignments', adminToken, {
      assignments: [{ docId: docPasteId, annotatorIds: [1, 2, 6, extra.userId, 2, 6], adjudicatorId: 3 }],
    });
    expect([400]).toContain(r.status);
    expect([9002, 2008]).toContain(r.code);
    await shot(page, 'B-047');
  });

  test('B-048 分配角色冲突', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    const dual = await apiOk('POST', '/users', adminToken, { loginName: 'b048_' + STAMP, displayName: 'B048双角色', userType: 'N', roleCodes: ['ANNOTATOR', 'ADJUDICATOR'] });
    const r = await rawApi('POST', '/tasks/' + taskId + '/assignments', adminToken, {
      assignments: [{ docId: docPasteId, annotatorIds: [2, 6, dual.userId], adjudicatorId: dual.userId }],
    });
    expect(r.status).toBe(400);
    expect(r.code).toBe(2008);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '人员分配' }).click();
    await expect(page.locator('.assign-doc').filter({ hasText: '文书 #' + docPasteId + ' ' }).first()).toContainText('2 标注员 / 1 裁定人');
    await shot(page, 'B-048');
  });

  test('B-049 调整分配', async ({ page }) => {
    expect(docPasteId).toBeGreaterThan(0);
    await openTaskDetail(page, taskId);
    await page.getByRole('button', { name: '人员分配' }).click();
    const activeCard = page.locator('.adm-card').filter({ hasText: '当前生效分配' }).first();
    const row = activeCard.locator('tbody tr').filter({ hasText: '#' + docPasteId }).filter({ hasText: '（ID 6）' }).first();
    await expect(row).toBeVisible();
    await expect(row).toContainText('标注员');
    await row.locator('select').selectOption('1');
    const r = await waitApiClick(page, row.getByRole('button', { name: '替换' }), 'PUT', '/tasks/' + taskId + '/assignments/');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    const list = await apiOk('GET', '/tasks/' + taskId + '/assignments', adminToken);
    const active = list.items.filter((a) => a.docId === docPasteId);
    expect(active.find((a) => a.assignmentRole === 'ADJUDICATOR').assigneeId).toBe(3);
    expect(active.filter((a) => a.assignmentRole === 'ANNOTATOR').map((a) => a.assigneeId).sort()).toEqual([1, 2]);
    expect(active.some((a) => a.assigneeId === 6)).toBe(false);
    const rowAfter = activeCard.locator('tbody tr').filter({ hasText: '#' + docPasteId }).filter({ hasText: '（ID 1）' }).first();
    await expect(rowAfter).toContainText('标注员');
    await shot(page, 'B-049');
  });

  test('B-050 发布后分配只读', async ({ page }) => {
    expect(publishedTaskId).toBeGreaterThan(0);
    await openTaskDetail(page, publishedTaskId);
    await page.getByRole('button', { name: '人员分配' }).click();
    await expect(page.locator('body')).toContainText('当前生效分配');
    await expect(page.getByRole('button', { name: '替换' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: '保存该文书分配' })).toHaveCount(0);
    const list = await apiOk('GET', '/tasks/' + publishedTaskId + '/assignments', adminToken);
    const active = list.items;
    expect(active.length).toBeGreaterThan(0);
    await apiErr('POST', '/tasks/' + publishedTaskId + '/assignments', adminToken, {
      assignments: [{ docId: publishedDocId, annotatorIds: [2, 6], adjudicatorId: 3 }],
    }, [409], [2002]);
    await apiErr('PUT', '/tasks/' + publishedTaskId + '/assignments/' + active[0].assignmentId, adminToken, {
      assigneeId: 1, assignmentRole: active[0].assignmentRole,
    }, [409], [2002]);
    await shot(page, 'B-050');
  });
});

test.describe('UC-05 用户与班级（/admin/users、/admin/classes）', () => {
  test('B-051 用户列表', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('登录名');
    await expect(page.getByRole('button', { name: '新建用户' })).toBeVisible();
    await shot(page, 'B-051');
  });

  test('B-052 新建用户', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await page.getByRole('button', { name: '新建用户' }).click();
    const dialog = page.getByRole('dialog', { name: '新建用户' });
    await expect(dialog).toBeVisible();
    newLogin = 'm5a_' + STAMP;
    await dialog.getByLabel(/登录名/).fill(newLogin);
    await dialog.getByLabel(/显示名/).fill('基线临时用户');
    await dialog.getByLabel(/初始口令/).fill('pass123456');
    await dialog.locator('.role-fieldset input[type="checkbox"]').first().check();
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '创建用户' }), 'POST', '/users');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await expect(dialog).toBeHidden();
    await field(page, '关键字').fill(newLogin);
    await waitApiClick(page, page.getByRole('button', { name: '查询' }), 'GET', '/users');
    await expect(page.locator('.adm-table tbody tr').filter({ hasText: newLogin }).first()).toBeVisible();
    await shot(page, 'B-052');
  });

  test('B-053 登录名重复', async ({ page }) => {
    expect(newLogin).toBeTruthy();
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await page.getByRole('button', { name: '新建用户' }).click();
    const dialog = page.getByRole('dialog', { name: '新建用户' });
    await dialog.getByLabel(/登录名/).fill(newLogin);
    await dialog.getByLabel(/显示名/).fill('重复登录名负例');
    await dialog.locator('.role-fieldset input[type="checkbox"]').first().check();
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '创建用户' }), 'POST', '/users');
    expect(r.status).toBe(409);
    expect(r.code).toBe(2011);
    await expect(dialog.locator('.adm-error')).toBeVisible();
    await shot(page, 'B-053');
  });

  test('B-054 角色非法', async ({ page }) => {
    await apiErr('POST', '/users', adminToken, { loginName: 'b054a_' + STAMP, displayName: '非法角色', userType: 'N', roleCodes: ['BOGUS'] }, [400], [2017]);
    await apiErr('POST', '/users', adminToken, { loginName: 'b054b_' + STAMP, displayName: '空角色', userType: 'N', roleCodes: [] }, [400], [9002]);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await expect(page.locator('.adm-table')).toContainText('登录名');
    await shot(page, 'B-054');
  });

  test('B-055 停用用户', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await field(page, '关键字').fill('annotator2');
    await waitApiClick(page, page.getByRole('button', { name: '查询' }), 'GET', '/users');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: 'annotator2' }).first();
    await expect(row).toContainText('正常');
    await row.getByRole('button', { name: '停用' }).click();
    const dialog = page.locator('.modal-card');
    await expect(dialog).toContainText('确认停用该账号');
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '停用', exact: true }), 'PATCH', '/users/6/status');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await expect(row).toContainText('已停用');
    await apiErr('POST', '/auth/login', null, { loginName: 'annotator2', password: 'annotator2pass', roleCode: 'ANNOTATOR' }, [401], [1004]);
    await shot(page, 'B-055');
  });

  test('B-056 恢复启用', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await field(page, '关键字').fill('annotator2');
    await waitApiClick(page, page.getByRole('button', { name: '查询' }), 'GET', '/users');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: 'annotator2' }).first();
    await expect(row).toContainText('已停用');
    await row.getByRole('button', { name: '恢复启用' }).click();
    const dialog = page.locator('.modal-card');
    await expect(dialog).toContainText('确认恢复启用该账号');
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '恢复启用', exact: true }), 'PATCH', '/users/6/status');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await expect(row).toContainText('正常');
    const session = await rawApi('POST', '/auth/login', null, { loginName: 'annotator2', password: 'annotator2pass', roleCode: 'ANNOTATOR' });
    expect(session.status).toBe(200);
    expect(session.code).toBe(0);
    await shot(page, 'B-056');
  });

  test('B-057 停用自己', async ({ page }) => {
    await apiErr('PATCH', '/users/1/status', adminToken, { status: 'DISABLED' }, [403], [1002]);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/users');
    await expect(page.locator('.adm-table')).toContainText('管理员');
    await shot(page, 'B-057');
  });

  test('B-058 班级列表', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/classes');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('班级名称');
    await expect(page.getByRole('button', { name: '新建班级' })).toBeVisible();
    await shot(page, 'B-058');
  });

  test('B-059 新建班级', async ({ page }) => {
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/classes');
    await page.getByRole('button', { name: '新建班级' }).click();
    const dialog = page.getByRole('dialog', { name: '新建班级' });
    className = 'A基线班级-' + STAMP;
    await dialog.getByLabel(/班级名称/).fill(className);
    await dialog.getByLabel(/负责教师/).selectOption('4');
    await dialog.getByLabel(/学期/).fill('2026-2027');
    await dialog.getByLabel(/说明/).fill('A 域 188 基线班级');
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '创建班级' }), 'POST', '/classes');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    classId = r.data.classId;
    await expect(dialog).toBeHidden();
    await expect(page.locator('.adm-table tbody tr').filter({ hasText: className }).first()).toBeVisible();
    await shot(page, 'B-059');
  });

  test('B-060 教师非法', async ({ page }) => {
    await apiErr('POST', '/classes', adminToken, { className: 'B060-' + STAMP, teacherId: 5, term: '2026-2027' }, [400], [2022]);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/classes');
    await expect(page.locator('.adm-table')).toContainText('班级名称');
    await shot(page, 'B-060');
  });

  test('B-061 添加班级成员', async ({ page }) => {
    expect(classId).toBeGreaterThan(0);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/classes');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: className }).first();
    await row.getByRole('button', { name: '管理成员' }).click();
    const card = page.locator('.adm-card').filter({ hasText: '成员管理 · ' + className }).first();
    await expect(card).toBeVisible();
    await card.getByRole('button', { name: '添加学生' }).click();
    const dialog = page.getByRole('dialog', { name: '添加学生 · ' + className });
    await expect(dialog).toBeVisible();
    await dialog.locator('.student-item').filter({ hasText: '学生甲' }).first().locator('input[type=checkbox]').check();
    const r = await waitApiClick(page, dialog.getByRole('button', { name: '加入班级' }), 'POST', '/classes/' + classId + '/members');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await expect(card).toContainText('学生甲');
    await expect(card.locator('tbody tr').filter({ hasText: '学生甲' }).first()).toContainText('在班');
    await shot(page, 'B-061');
  });

  test('B-062 成员非法角色', async ({ page }) => {
    expect(classId).toBeGreaterThan(0);
    await apiErr('POST', '/classes/' + classId + '/members', adminToken, { studentIds: [2] }, [400], [2023]);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/admin/classes');
    await expect(page.locator('.adm-table')).toContainText(className);
    await shot(page, 'B-062');
  });
});

test.describe('UC-06 我的任务（/my-tasks、/workbench/documents/:docId）', () => {
  test('B-063 标注员我的任务', async ({ page }) => {
    expect(publishedTaskId).toBeGreaterThan(0);
    await login(page, 'annotator', 'annotator123');
    await page.goto('/my-tasks');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: 'A基线发布-' + STAMP }).first();
    await expect(row).toBeVisible();
    await expect(row).toContainText(publishedTaskNo);
    await expect(page.locator('body')).not.toContainText(taskTitle);
    await shot(page, 'B-063');
  });

  test('B-064 查看我的文书', async ({ page }) => {
    expect(publishedTaskId).toBeGreaterThan(0);
    await login(page, 'annotator', 'annotator123');
    await page.goto('/my-tasks');
    const row = page.locator('.adm-table tbody tr').filter({ hasText: 'A基线发布-' + STAMP }).first();
    const r = await waitApiClick(page, row.getByRole('button', { name: '查看我的文书' }), 'GET', '/tasks/mine/documents');
    expect(r.status).toBe(200);
    const card = page.locator('.adm-card').filter({ hasText: '查看全部任务文书' }).first();
    await expect(card).toContainText(publishedCase);
    await expect(card.locator('tbody tr').filter({ hasText: publishedCase }).first()).toContainText('CONFIRMED');
    await shot(page, 'B-064');
  });

  test('B-065 领取进入工作台', async ({ page }) => {
    expect(publishedDocId).toBeGreaterThan(0);
    await login(page, 'annotator', 'annotator123');
    await page.goto('/my-tasks');
    const taskRow = page.locator('.adm-table tbody tr').filter({ hasText: 'A基线发布-' + STAMP }).first();
    await waitApiClick(page, taskRow.getByRole('button', { name: '查看我的文书' }), 'GET', '/tasks/mine/documents');
    const card = page.locator('.adm-card').filter({ hasText: '查看全部任务文书' }).first();
    const docRow = card.locator('tbody tr').filter({ hasText: publishedCase }).first();
    const r = await waitApiClick(page, docRow.getByRole('button', { name: '领取并进入工作台' }), 'POST', '/tasks/' + publishedTaskId + '/documents/' + publishedDocId + '/claim');
    expect(r.status).toBe(200);
    expect(r.code).toBe(0);
    await page.waitForURL('**/workbench/documents/' + publishedDocId + '**', { timeout: 15000 });
    await page.locator('.wb-columns').waitFor({ timeout: 15000 });
    const wbText = await page.locator('.wb-page').innerText();
    expect(wbText).toContain('Doc #' + publishedDocId);
    expect(wbText).toContain('命题轮');
    expect(wbText).toContain('一、裁判理由与切分');
    expect(wbText).not.toContain('正在按契约载入标注工作台');
    await shot(page, 'B-065');
  });

  test('B-066 未分配不可领取', async ({ page }) => {
    expect(publishedDocId).toBeGreaterThan(0);
    await apiErr('POST', '/tasks/' + publishedTaskId + '/documents/' + publishedDocId + '/claim', adminToken, undefined, [403], [1002]);
    await login(page, ADMIN.loginName, ADMIN.password);
    await page.goto('/my-tasks');
    await expect(page.locator('body')).not.toContainText(publishedTaskNo);
    await shot(page, 'B-066');
  });
});
