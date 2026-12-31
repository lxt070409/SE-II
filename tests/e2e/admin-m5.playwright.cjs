#!/usr/bin/env node
/**
 * A 域 UC-01～06 真实浏览器 + API 验收脚本（M5）
 *
 * 运行前置：
 *   1. 独立验收库已按 schema.sql + seed.sql 初始化；
 *   2. 后端真实服务运行于 http://127.0.0.1:8080/api/v1（prod 或开发 profile 均可，真实 JWT）；
 *   3. 前端真实接口模式运行于 http://127.0.0.1:5173（VITE_USE_MOCK=false）；
 *   4. 本机已安装 Edge 与 Playwright（全局安装时设置 NODE_PATH=$(npm root -g)）。
 *
 * 运行：
 *   NODE_PATH=$(npm root -g) node tests/e2e/admin-m5.playwright.cjs
 *   （PowerShell: $env:NODE_PATH = (npm root -g); node tests/e2e/admin-m5.playwright.cjs）
 *
 * 说明：脚本只写入 tests/e2e/evidence/admin-m5/ 下的截图与 run-log.json；
 *       不记录口令、令牌或数据库凭据；不修改仓库文件；使用唯一时间戳避免与上一轮数据冲突。
 */
const { chromium } = require('playwright');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execSync } = require('node:child_process');

const BASE = process.env.BASE_URL || 'http://127.0.0.1:5173';
const API = process.env.API_URL || 'http://127.0.0.1:8080/api/v1';
const EVIDENCE = path.join(__dirname, 'evidence', 'admin-m5');
const FIXTURES = path.join(__dirname, 'fixtures', 'admin-m5');
const VIEWPORT = { width: 1440, height: 960 };

fs.mkdirSync(EVIDENCE, { recursive: true });

const now = new Date();
const stamp = now.toISOString().replace(/[-:TZ.]/g, '').slice(0, 14);
const titleMain = 'M5-A域验收-' + stamp;
const casePrefix = 'M5-' + stamp;

const log = {
  runAt: now.toISOString(),
  baseUrl: BASE,
  apiUrl: API,
  branch: null,
  commit: null,
  environment: { node: process.version, platform: process.platform },
  cases: {},
  checks: [],
  evidence: [],
  observations: [],
  failures: [],
  consoleErrors: [],
  pageErrors: [],
};

try {
  log.branch = execSync('git rev-parse --abbrev-ref HEAD', { cwd: path.join(__dirname, '..', '..') }).toString().trim();
  log.commit = execSync('git rev-parse --short HEAD', { cwd: path.join(__dirname, '..', '..') }).toString().trim();
} catch { /* 非 git 环境不阻塞 */ }

function ensureCase(id, title) {
  if (!log.cases[id]) log.cases[id] = { title, status: 'PASS', checks: [] };
  return log.cases[id];
}
const CASE_TITLES = {
  'A-01-01': 'UC-01 创建任务（正常/必填校验/基本信息可修改）',
  'A-01-02': 'UC-01 四类配置未齐备前不可发布，直接发布返回 2003',
  'A-01-03': 'UC-01 草稿在管理端可见/标注员不可见/默认16标签/未登记指南不可用',
  'A-02-01': 'UC-02 纯文本导入与候选范围（含空正文、重复文书）',
  'A-02-02': 'UC-02 提取范围确认/指纹/越界校验/未确认不可分配',
  'A-02-03': 'UC-02 TXT/DOCX/PDF 上传解析与失败/类型/大小边界',
  'A-03-01': 'UC-03 标签配置保存/只读冻结与非法配置',
  'A-03-02': 'UC-03 两级标签树与非命题规则',
  'A-04-01': 'UC-04 分配正常保存与非法分配',
  'A-04-02': 'UC-04 发布前调整分配',
  'A-04-03': 'UC-04 发布后分配只读',
  'A-05-01': 'UC-05 新建用户与筛选',
  'A-05-02': 'UC-05 停用/恢复启用与边界',
  'A-05-03': 'UC-05 班级/成员管理与边界',
  'A-06-01': 'UC-06 发布任务与冻结',
  'A-06-02': 'UC-06 标注员领取并进入工作台',
  'A-06-03': 'UC-06 我的任务/文书范围/未登录与非管理员访问',
};
for (const [id, title] of Object.entries(CASE_TITLES)) ensureCase(id, title);

function check(id, name, condition, detail = '') {
  const c = ensureCase(id, CASE_TITLES[id] || id);
  const ok = Boolean(condition);
  c.checks.push({ at: new Date().toISOString(), name, pass: ok, detail });
  log.checks.push({ id, name, pass: ok, detail });
  if (!ok) {
    c.status = 'FAIL';
    throw new Error('[' + id + '] ' + name + (detail ? ': ' + detail : ''));
  }
}

function note(id, detail) {
  const c = ensureCase(id, CASE_TITLES[id] || id);
  c.checks.push({ at: new Date().toISOString(), name: '记录', pass: true, detail });
  log.checks.push({ id, name: '记录', pass: true, detail });
}

async function shot(page, name) {
  const rel = path.join('tests', 'e2e', 'evidence', 'admin-m5', name).replace(/\\/g, '/');
  await page.screenshot({ path: path.join(EVIDENCE, name), fullPage: true });
  if (!log.evidence.includes(rel)) log.evidence.push(rel);
  return rel;
}

async function rawApi(method, route, token, body) {
  const headers = {};
  if (token) headers.Authorization = 'Bearer ' + token;
  let payload;
  if (body instanceof FormData) {
    payload = body;
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  const res = await fetch(API + route, { method, headers, body: payload });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* ignore */ }
  return {
    status: res.status,
    code: json && typeof json === 'object' && 'code' in json ? json.code : null,
    message: json && typeof json === 'object' && 'message' in json ? json.message : null,
    data: json && typeof json === 'object' && 'data' in json ? json.data : null,
    raw: json,
  };
}

async function okApi(id, name, method, route, token, body) {
  const res = await rawApi(method, route, token, body);
  check(id, name, res.status === 200 && res.code === 0,
    '实际 HTTP ' + res.status + ' / code ' + res.code + ' / message ' + (res.message || ''));
  return res.data;
}

async function errApi(id, name, method, route, token, body, expectStatus, expectCode) {
  const res = await rawApi(method, route, token, body);
  check(id, name, res.status === expectStatus && res.code === expectCode,
    '期望 ' + expectStatus + '/' + expectCode + '，实际 ' + res.status + '/' + res.code + '（' + (res.message || '') + '）');
  return res;
}

async function loginApi(loginName, password, roleCode) {
  const body = { loginName, password };
  if (roleCode) body.roleCode = roleCode;
  return rawApi('POST', '/auth/login', null, body);
}

async function apiDataOrThrow(id, name, method, route, token, body) {
  return okApi(id, name, method, route, token, body);
}

async function waitApiClick(page, locator, method, pathname, timeout = 20000) {
  const [resp] = await Promise.all([
    page.waitForResponse((r) => {
      if (r.request().method() !== method) return false;
      const p = new URL(r.url()).pathname;
      return p === '/api/v1' + pathname;
    }, { timeout }),
    locator.click(),
  ]);
  const text = await resp.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* ignore */ }
  return { resp, json, status: resp.status(), code: json ? json.code : null, data: json ? json.data : null, message: json ? json.message : null };
}

function field(scope, label) {
  return scope.locator('label').filter({ hasText: label }).locator('input, textarea, select').first();
}

function sha256(obj) {
  return crypto.createHash('sha256').update(obj).digest('hex');
}

function formWithFile(bytes, filename, mime) {
  const fd = new FormData();
  fd.append('file', new Blob([bytes], { type: mime }), filename);
  return fd;
}

function attachPageDiagnostics(page, label) {
  page.on('pageerror', (err) => log.pageErrors.push({ page: label, message: String(err && err.message ? err.message : err) }));
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const t = msg.text();
      // 预期内的 4xx 接口负例可能被浏览器记为资源失败；留档但不直接判失败。
      log.consoleErrors.push({ page: label, text: t.slice(0, 300) });
    }
  });
}

(async () => {
  const fixtures = {
    txt: path.join(FIXTURES, 'sample.txt'),
    docx: path.join(FIXTURES, 'sample.docx'),
    pdf: path.join(FIXTURES, 'sample.pdf'),
  };
  for (const [k, p] of Object.entries(fixtures)) {
    if (!fs.existsSync(p)) throw new Error('缺少上传样例 ' + k + ': ' + p);
  }
  const txtContent = fs.readFileSync(fixtures.txt, 'utf8');

  const browser = await chromium.launch({ channel: 'msedge', headless: true });

  let ctxAdmin;
  let ctxAnn;
  let adminToken;
  let annotatorToken;

  try {
    // ---------- API 基线：真实登录 ----------
    const adminLogin = await loginApi('admin', 'admin123', 'ADMIN');
    check('A-01-01', 'admin 真实登录成功且激活角色 ADMIN', adminLogin.status === 200 && adminLogin.code === 0 && adminLogin.data && adminLogin.data.activeRole === 'ADMIN',
      'HTTP ' + adminLogin.status + ' / code ' + adminLogin.code + ' / activeRole ' + (adminLogin.data && adminLogin.data.activeRole));
    adminToken = adminLogin.data.token;
    const annLogin = await loginApi('annotator', 'annotator123', 'ANNOTATOR');
    check('A-06-02', 'annotator 真实登录成功且激活角色 ANNOTATOR', annLogin.status === 200 && annLogin.code === 0 && annLogin.data && annLogin.data.activeRole === 'ANNOTATOR',
      'HTTP ' + annLogin.status + ' / code ' + annLogin.code + ' / activeRole ' + (annLogin.data && annLogin.data.activeRole));
    annotatorToken = annLogin.data.token;
    const mineBefore = await apiDataOrThrow('A-06-03', '读取登录用户当前我的任务', 'GET', '/tasks/mine?page=1&size=100', annotatorToken);
    const beforeIds = (mineBefore.items || []).map((t) => t.taskId);

    // ---------- 浏览器：管理员登录 ----------
    ctxAdmin = await browser.newContext({ viewport: VIEWPORT, locale: 'zh-CN' });
    const page = await ctxAdmin.newPage();
    attachPageDiagnostics(page, 'admin');

    await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
    await page.locator('input[name="loginName"]').fill('admin');
    await page.locator('input[name="password"]').fill('admin123');
    await page.getByRole('button', { name: '登录系统' }).click();
    await page.waitForURL((u) => !u.pathname.startsWith('/login'), { timeout: 15000 });

    // ---------- UC-01 创建任务 ----------
    await page.goto(BASE + '/admin/tasks/new', { waitUntil: 'domcontentloaded' });
    await page.getByRole('button', { name: '保存草稿并进入配置' }).waitFor();

    // 必填负例：不填直接提交，HTML 校验拦截
    await page.getByRole('button', { name: '保存草稿并进入配置' }).click();
    await page.waitForTimeout(400);
    check('A-01-01', '标题/案由留空时前端拦截，不创建任务', new URL(page.url()).pathname === '/admin/tasks/new' && (await page.locator('input[required]').first().evaluate((el) => !el.checkValidity())) === true);
    await page.locator('h1, h2').first().waitFor({ timeout: 10000 }).catch(() => {});

    await field(page, '任务标题 *').fill(titleMain);
    await field(page, '案由 *').fill('买卖合同纠纷');
    await field(page, '指南版本 *').fill('GUIDE-2026.1');
    await field(page, '计划开始时间').fill('2026-12-31T09:00');
    await field(page, '计划截止时间').fill('2026-12-31T18:00');
    await field(page, '任务说明').fill('M5 A域浏览器验收自动创建');
    const createResp = await waitApiClick(page, page.getByRole('button', { name: '保存草稿并进入配置' }), 'POST', '/tasks');
    check('A-01-01', '向导提交创建任务返回 code=0 且状态 DRAFT、无任务号', createResp.status === 200 && createResp.code === 0 && createResp.data && createResp.data.status === 'DRAFT' && createResp.data.taskNo === null,
      'HTTP ' + createResp.status + ' / code ' + createResp.code + ' / status ' + (createResp.data && createResp.data.status) + ' / taskNo ' + (createResp.data && createResp.data.taskNo));
    const taskId = createResp.data.taskId;
    await page.waitForURL('**/admin/tasks/' + taskId, { timeout: 15000 });
    await page.getByText(titleMain, { exact: true }).first().waitFor({ timeout: 10000 });
    check('A-01-01', '创建后跳转任务详情并显示草稿', (await page.locator('body').innerText()).includes('草稿（未占号）'));
    await shot(page, 'uc01-task-draft.png');

    // 基本信息可继续修改保存
    await field(page, '任务说明').fill('M5 A域浏览器验收自动创建（已编辑）');
    const saveBasicResp = await waitApiClick(page, page.getByRole('button', { name: '保存基本信息' }), 'PUT', '/tasks/' + taskId);
    check('A-01-01', '草稿基本信息可修改保存', saveBasicResp.status === 200 && saveBasicResp.code === 0 && saveBasicResp.data.description.includes('已编辑'));
    const taskAfterBasic = await apiDataOrThrow('A-01-01', '读取基本信息持久化结果', 'GET', '/tasks/' + taskId, adminToken);
    check('A-01-01', '基本信息修改已持久化且仍为草稿无任务号', taskAfterBasic.description.includes('已编辑') && taskAfterBasic.status === 'DRAFT' && taskAfterBasic.taskNo === null);

    // 时间/指南/必填 API 负例
    const endBefore = await rawApi('POST', '/tasks', adminToken, {
      title: 'M5-A域时间负例-' + stamp, cause: '买卖合同纠纷', guideVersion: 'GUIDE-2026.1', startAt: '2026-12-31T18:00:00', endAt: '2026-12-31T09:00:00',
    });
    check('A-01-01', '结束早于开始返回 400/9002', endBefore.status === 400 && endBefore.code === 9002, '实际 ' + endBefore.status + '/' + endBefore.code);
    const blankTitle = await rawApi('POST', '/tasks', adminToken, {
      title: '   ', cause: '买卖合同纠纷', guideVersion: 'GUIDE-2026.1',
    });
    check('A-01-01', '标题为空白返回参数错误 400', blankTitle.status === 400, '实际 ' + blankTitle.status + '/' + blankTitle.code);
    const badGuide = await rawApi('POST', '/tasks', adminToken, {
      title: 'M5-A域指南负例-' + stamp, cause: '买卖合同纠纷', guideVersion: 'GUIDE-2099.9',
    });
    check('A-01-03', '未登记指南版本不能用于创建任务（400/2003）', badGuide.status === 400 && badGuide.code === 2003,
      '实际 ' + badGuide.status + '/' + badGuide.code);

    // 发布前未齐备
    await page.getByRole('button', { name: '发布' }).click();
    await page.locator('.issues-box').waitFor({ timeout: 10000 });
    const publishBtn = page.getByRole('button', { name: '发布任务' });
    check('A-01-02', '四类配置未齐备时发布按钮禁用并列出缺失项', (await publishBtn.isDisabled()) === true && (await page.locator('.issues-box').innerText()).length > 4);
    await shot(page, 'uc01-publish-blocked.png');
    await errApi('A-01-02', '未齐备直接 POST publish 返回 400/2003', 'POST', '/tasks/' + taskId + '/publish', adminToken, undefined, 400, 2003);
    await page.getByRole('button', { name: '文书与提取确认' }).click();

    // 管理端任务列表可见草稿；标注员我的任务不可见
    const taskList = await apiDataOrThrow('A-01-03', '管理端任务列表包含新草稿', 'GET', '/tasks?page=1&size=100', adminToken);
    check('A-01-03', '管理端任务列表包含该草稿任务', (taskList.items || []).some((t) => t.taskId === taskId && t.status === 'DRAFT' && t.taskNo === null));
    const mineWhileDraft = await apiDataOrThrow('A-01-03', '草稿任务不出现在标注员我的任务', 'GET', '/tasks/mine?page=1&size=100', annotatorToken);
    check('A-01-03', '草稿任务不出现在标注员 /tasks/mine', !(mineWhileDraft.items || []).some((t) => t.taskId === taskId));
    const adminListPage = await ctxAdmin.newPage();
    attachPageDiagnostics(adminListPage, 'admin-tasks');
    await adminListPage.goto(BASE + '/admin/tasks', { waitUntil: 'domcontentloaded' });
    await adminListPage.locator('table tbody tr').filter({ hasText: titleMain }).first().waitFor({ timeout: 10000 });
    check('A-01-03', '管理端任务列表页面显示该草稿', (await adminListPage.locator('table tbody tr').filter({ hasText: titleMain }).count()) >= 1);
    await shot(adminListPage, 'uc01-admin-task-list.png');
    await adminListPage.close();

    // 默认 16 标签 + 未登记指南 setLabels 负例
    const defaultLabels = await apiDataOrThrow('A-01-03', '创建后自动带默认标签配置', 'GET', '/tasks/' + taskId + '/labels', adminToken);
    const defaultCodes = (defaultLabels.labels || []).map((l) => l.code);
    const expectedCodes = ['SF','GF','SM','SM-C','GM','GM-L','GM-I','GM-U','GM-M','GM-O','IS','AS','SS','JG','JD','Non-O'];
    check('A-01-03', '默认 16 项标签配置完整', defaultCodes.length === 16 && expectedCodes.every((c) => defaultCodes.includes(c)),
      '实际 ' + defaultCodes.length + ' 项: ' + defaultCodes.join(','));
    const labelsForNeg = defaultLabels.labels.map((l) => ({ ...l }));
    await errApi('A-01-03', '未登记指南 setLabels 返回 400/2003', 'PUT', '/tasks/' + taskId + '/labels', adminToken,
      { guideVersion: 'GUIDE-2099.9', labels: labelsForNeg }, 400, 2003);

    // ---------- T2 负例草稿任务（API 准备） ----------
    const t2 = await apiDataOrThrow('A-04-01', '准备负例草稿任务', 'POST', '/tasks', adminToken, {
      title: 'M5-A域负例任务-' + stamp, cause: '买卖合同纠纷', guideVersion: 'GUIDE-2026.1',
    });
    const t2Id = t2.taskId;
    check('A-01-03', '第二个草稿任务同样无任务号', t2.status === 'DRAFT' && t2.taskNo === null);

    // 损坏 PDF：保存为 FAILED 并返回可读提示
    const brokenPdf = await rawApi('POST', '/tasks/' + t2Id + '/documents', adminToken,
      (() => { const fd = formWithFile(Buffer.from('%PDF-1.4 broken'), 'broken.pdf', 'application/pdf'); return fd; })());
    check('A-02-03', '损坏 PDF 保存为 FAILED 且给出可读兜底提示', brokenPdf.status === 200 && brokenPdf.code === 0 && brokenPdf.data && brokenPdf.data.extractStatus === 'FAILED' && String(brokenPdf.data.extractMessage || '').includes('PDF'),
      '实际 ' + brokenPdf.status + '/' + brokenPdf.code + ' status=' + (brokenPdf.data && brokenPdf.data.extractStatus) + ' message=' + (brokenPdf.data && brokenPdf.data.extractMessage));
    const t2BrokenDocId = brokenPdf.data.docId;

    // 不支持后缀 / 空文件 / 超大文件 / 空正文
    const unsupported = await rawApi('POST', '/tasks/' + t2Id + '/documents', adminToken,
      formWithFile(Buffer.from('hello'), 'bad.exe', 'application/octet-stream'));
    check('A-02-03', '不支持后缀返回 400/2014', unsupported.status === 400 && unsupported.code === 2014, '实际 ' + unsupported.status + '/' + unsupported.code);
    const emptyFile = await rawApi('POST', '/tasks/' + t2Id + '/documents', adminToken,
      formWithFile(Buffer.alloc(0), 'empty.txt', 'text/plain'));
    check('A-02-03', '空文件返回 422/2012', emptyFile.status === 422 && emptyFile.code === 2012, '实际 ' + emptyFile.status + '/' + emptyFile.code);
    const bigBuf = Buffer.alloc(20 * 1024 * 1024 + 1, 0x61);
    const tooBig = await rawApi('POST', '/tasks/' + t2Id + '/documents', adminToken,
      formWithFile(bigBuf, 'too-big.txt', 'text/plain'));
    check('A-02-03', '超过 20MB 返回 413/2015', tooBig.status === 413 && tooBig.code === 2015, '实际 ' + tooBig.status + '/' + tooBig.code);

    const t2Text = '（2026）验收民初字第9002号\n原告：甲。被告：乙。\n本院认为，合同依法成立并生效。';
    const emptyText = await rawApi('POST', '/tasks/' + t2Id + '/documents', adminToken, {
      caseNo: casePrefix + '-EMPTY', cause: '买卖合同纠纷', court: '验收法院', docVersion: 'V1', text: '   ',
    });
    check('A-02-01', '纯文本空白被请求校验拦截（400/9002），空正文不可导入', emptyText.status === 400 && (emptyText.code === 9002 || emptyText.code === 2021), '实际 ' + emptyText.status + '/' + emptyText.code);
    const t2DocResp = await apiDataOrThrow('A-04-01', '准备负例任务已确认文书', 'POST', '/tasks/' + t2Id + '/documents', adminToken, {
      caseNo: casePrefix + '-T2', cause: '买卖合同纠纷', court: '验收法院', docVersion: 'V1', text: t2Text,
    });
    const t2DocId = t2DocResp.docId;
    const t2Extract = await apiDataOrThrow('A-02-02', '读取负例任务提取候选', 'GET', '/tasks/' + t2Id + '/documents/' + t2DocId + '/extract', adminToken);
    check('A-02-01', '纯文本导入候选范围包含「本院认为」0.98 置信度', t2Extract.candidates.length > 0 && t2Extract.candidates.some((c) => c.confidence === 0.98 && c.charStart === t2Text.indexOf('本院认为')));
    const c0 = t2Extract.candidates[0];
    await apiDataOrThrow('A-02-02', '确认负例任务文书提取范围', 'PUT', '/tasks/' + t2Id + '/documents/' + t2DocId + '/extract', adminToken, {
      charStart: c0.charStart, charEnd: c0.charEnd, text: t2Extract.text, note: 'M5 负例任务确认',
    });

    // 未确认（损坏 PDF）文书不可分配
    await errApi('A-02-02', '未确认文书分配返回 409/2005', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2BrokenDocId, annotatorIds: [2, 6], adjudicatorId: 3 }],
    }, 409, 2005);

    // ---------- UC-02 主任务：纯文本导入 ----------
    await page.getByRole('button', { name: '纯文本粘贴导入' }).click();
    const textForm = page.locator('form.text-import');
    await textForm.waitFor({ timeout: 10000 });
    await textForm.getByRole('button', { name: '保存纯文本文书' }).click();
    await page.waitForTimeout(300);
    check('A-02-01', '空白纯文本前端拦截并提示', (await page.locator('.adm-error').innerText()).includes('请粘贴文书正文'));

    const pasteText = '（2026）验收民初字第9001号\n原告：甲。被告：乙。\n本院认为，合同依法成立并生效，双方应当按照约定全面履行义务。';
    const pasteCase = casePrefix + '-PASTE';
    await textForm.locator('textarea').fill(pasteText);
    await field(textForm, '案号（默认自动生成）').fill(pasteCase);
    await field(textForm, '案由').fill('买卖合同纠纷');
    await field(textForm, '法院').fill('验收法院');
    await field(textForm, '文书版本').fill('V1');
    const textImportResp = await waitApiClick(page, textForm.getByRole('button', { name: '保存纯文本文书' }), 'POST', '/tasks/' + taskId + '/documents');
    check('A-02-01', '纯文本导入成功，状态 PARSED，源格式 PASTE', textImportResp.status === 200 && textImportResp.code === 0 && textImportResp.data.extractStatus === 'PARSED' && textImportResp.data.sourceFormat === 'PASTE' && textImportResp.data.charStart === pasteText.indexOf('本院认为'),
      'HTTP ' + textImportResp.status + ' / status ' + (textImportResp.data && textImportResp.data.extractStatus) + ' / start ' + (textImportResp.data && textImportResp.data.charStart));
    const docPasteId = textImportResp.data.docId;
    const mainDocs = await apiDataOrThrow('A-02-01', '读取主任务文书列表', 'GET', '/tasks/' + taskId + '/documents?page=1&size=50', adminToken);
    check('A-02-01', '文书列表包含纯文本文书且提取状态 PARSED', (mainDocs.items || []).some((d) => d.docId === docPasteId && d.extractStatus === 'PARSED' && d.caseNo === pasteCase));
    const dupDoc = await rawApi('POST', '/tasks/' + taskId + '/documents', adminToken, {
      caseNo: pasteCase, cause: '买卖合同纠纷', court: '验收法院', docVersion: 'V1', text: pasteText,
    });
    check('A-02-01', '相同案号+版本重复导入返回 409/2016', dupDoc.status === 409 && dupDoc.code === 2016, '实际 ' + dupDoc.status + '/' + dupDoc.code);
    await shot(page, 'uc02-text-imported.png');

    // ---------- UC-02 提取确认（纯文本） ----------
    const docRowPaste = page.locator('.adm-card').filter({ hasText: '文书列表' }).locator('tbody tr').filter({ hasText: pasteCase }).first();
    await docRowPaste.getByRole('button', { name: '确认提取范围' }).click();
    const extractPanel = page.locator('section.adm-card').filter({ hasText: '提取范围确认 · 文书 #' + docPasteId });
    await extractPanel.waitFor({ timeout: 10000 });
    check('A-02-02', '提取面板展示候选范围（本院认为 98%）', (await extractPanel.locator('.candidate-list button').count()) > 0 && (await extractPanel.locator('.candidate-list').innerText()).includes('98%'));
    await shot(page, 'uc02-extract-panel.png');
    // 非法区间：前端拦截
    await field(extractPanel, '起始偏移 charStart（0 基）').fill('10');
    await field(extractPanel, '结束偏移 charEnd（左闭右开）').fill('5');
    await extractPanel.getByRole('button', { name: '确认提取范围' }).click();
    await page.waitForTimeout(250);
    check('A-02-02', '起止越界/倒置前端拦截', (await page.locator('.adm-error').innerText()).includes('提取范围须满足'));
    // 套用候选并确认
    await extractPanel.locator('.candidate-list button').first().click();
    await field(extractPanel, '备注').fill('M5 浏览器验收确认');
    const confirmResp = await waitApiClick(page, extractPanel.getByRole('button', { name: '确认提取范围' }), 'PUT', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract');
    check('A-02-02', '确认提取范围成功并转为 CONFIRMED', confirmResp.status === 200 && confirmResp.code === 0 && confirmResp.data.extractStatus === 'CONFIRMED' && confirmResp.data.charStart === pasteText.indexOf('本院认为'),
      'HTTP ' + confirmResp.status + ' / code ' + confirmResp.code + ' / status ' + (confirmResp.data && confirmResp.data.extractStatus));
    await page.waitForTimeout(400);
    const pasteRowAfter = page.locator('.adm-card').filter({ hasText: '文书列表' }).locator('tbody tr').filter({ hasText: pasteCase }).first();
    check('A-02-02', '列表回显 CONFIRMED 状态', (await pasteRowAfter.innerText()).includes('CONFIRMED'));
    const extractAfter = await apiDataOrThrow('A-02-02', '读取已确认提取详情', 'GET', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract', adminToken);
    check('A-02-02', '记录 64 位 SHA-256 文本指纹且与正文一致', /^[a-f0-9]{64}$/.test(extractAfter.textFingerprint || '') && extractAfter.textFingerprint === sha256(pasteText),
      'fingerprint=' + extractAfter.textFingerprint);
    await errApi('A-02-02', 'API 越界范围返回 400/2006', 'PUT', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract', adminToken,
      { charStart: 10, charEnd: 5 }, 400, 2006);
    await errApi('A-02-02', 'API 起点等于终点返回 400/2006', 'PUT', '/tasks/' + taskId + '/documents/' + docPasteId + '/extract', adminToken,
      { charStart: 5, charEnd: 5 }, 400, 2006);
    await shot(page, 'uc02-confirmed.png');

    // ---------- UC-02 文件上传（TXT/DOCX/PDF） ----------
    const uploadedDocIds = {};
    for (const fixture of [
      { key: 'TXT', file: fixtures.txt, name: 'sample.txt', caseNo: casePrefix + '-TXT' },
      { key: 'DOCX', file: fixtures.docx, name: 'sample.docx', caseNo: casePrefix + '-DOCX' },
      { key: 'PDF', file: fixtures.pdf, name: 'sample.pdf', caseNo: casePrefix + '-PDF' },
    ]) {
      const form = page.locator('form').filter({ has: page.locator('input[type=file]') }).first();
      await form.locator('input[type=file]').setInputFiles(fixture.file);
      await field(form, '案号（默认取文件名）').fill(fixture.caseNo);
      await field(form, '案由（默认同任务案由）').fill('买卖合同纠纷');
      await field(form, '法院').fill('验收法院');
      await field(form, '文书版本').fill('V1');
      const uploadResp = await waitApiClick(page, form.getByRole('button', { name: '上传并解析' }), 'POST', '/tasks/' + taskId + '/documents');
      check('A-02-03', fixture.key + ' 上传解析成功（PARSED）', uploadResp.status === 200 && uploadResp.code === 0 && uploadResp.data.extractStatus === 'PARSED' && uploadResp.data.sourceFormat === fixture.key,
        'HTTP ' + uploadResp.status + ' / status ' + (uploadResp.data && uploadResp.data.extractStatus) + ' / format ' + (uploadResp.data && uploadResp.data.sourceFormat));
      const docId = uploadResp.data.docId;
      uploadedDocIds[fixture.key] = docId;
      await page.waitForTimeout(400);
      const row = page.locator('.adm-card').filter({ hasText: '文书列表' }).locator('tbody tr').filter({ hasText: fixture.caseNo }).first();
      await row.waitFor({ timeout: 10000 });
      check('A-02-03', fixture.key + ' 导入后文书列表显示 PARSED', (await row.innerText()).includes('PARSED'));
      await row.getByRole('button', { name: '确认提取范围' }).click();
      const panel = page.locator('section.adm-card').filter({ hasText: '提取范围确认 · 文书 #' + docId });
      await panel.waitFor({ timeout: 10000 });
      const candidateBtn = panel.locator('.candidate-list button').first();
      check('A-02-03', fixture.key + ' 解析得到候选范围', (await candidateBtn.count()) === 1);
      await candidateBtn.click();
      const panelConfirm = await waitApiClick(page, panel.getByRole('button', { name: '确认提取范围' }), 'PUT', '/tasks/' + taskId + '/documents/' + docId + '/extract');
      check('A-02-03', fixture.key + ' 提取范围确认成功', panelConfirm.status === 200 && panelConfirm.code === 0 && panelConfirm.data.extractStatus === 'CONFIRMED');
      const ext = await apiDataOrThrow('A-02-03', fixture.key + ' 读取确认后的正文快照', 'GET', '/tasks/' + taskId + '/documents/' + docId + '/extract', adminToken);
      if (fixture.key === 'TXT') {
        check('A-02-03', 'TXT 源文件内容未被改写且正文快照一致', ext.text === txtContent && fs.readFileSync(fixtures.txt, 'utf8') === txtContent);
      } else {
        check('A-02-03', fixture.key + ' 正文快照可读且保留「本院认为」', String(ext.text || '').includes('本院认为'),
          'text head=' + String(ext.text || '').slice(0, 80));
      }
      await shot(page, 'uc02-upload-' + fixture.key.toLowerCase() + '.png');
    }
    const docTxtId = uploadedDocIds.TXT;
    const docDocxId = uploadedDocIds.DOCX;
    const docPdfId = uploadedDocIds.PDF;
    const docIds = [docPasteId, docTxtId, docDocxId, docPdfId];

    // ---------- UC-03 标签配置 ----------
    await page.getByRole('button', { name: '标签配置' }).click();
    await page.getByRole('button', { name: '保存标签配置' }).waitFor({ timeout: 10000 });
    const labelsCard = page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' });
    check('A-03-01', '标签页初始为草稿可编辑且显示 16 行', (await page.locator('.adm-badge').filter({ hasText: '草稿可编辑' }).count()) >= 1 && (await labelsCard.locator('tbody tr').count()) === 16,
      'rows=' + (await labelsCard.locator('tbody tr').count()));
    await shot(page, 'uc03-labels.png');

    // 修改 SF 显示名并保存
    const sfRow = labelsCard.locator('tbody tr').first();
    check('A-03-01', '标签第一行为 SF 且可编辑', (await sfRow.locator('td').nth(0).locator('input').inputValue()) === 'SF');
    const sfNameInput = sfRow.locator('td').nth(1).locator('input');
    await sfNameInput.fill('事实主张（验收）');
    const labelSaveResp = await waitApiClick(page, page.getByRole('button', { name: '保存标签配置' }), 'PUT', '/tasks/' + taskId + '/labels');
    check('A-03-01', '标签配置保存成功并回显显示名', labelSaveResp.status === 200 && labelSaveResp.code === 0 && (labelSaveResp.data.labels || []).some((l) => l.code === 'SF' && l.displayName === '事实主张（验收）'));
    await shot(page, 'uc03-labels-saved.png');

    const labelsNow = await apiDataOrThrow('A-03-01', '读取当前标签配置', 'GET', '/tasks/' + taskId + '/labels', adminToken);
    const validLabels = labelsNow.labels.map((l) => ({ code: l.code, displayName: l.displayName, level: l.level, parentCode: l.parentCode, category: l.category, sortNo: l.sortNo }));
    const emptyLabelsResp = await rawApi('PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: 'GUIDE-2026.1', labels: [] });
    check('A-03-01', '标签列表为空被拒绝（400/9002）', emptyLabelsResp.status === 400 && (emptyLabelsResp.code === 9002 || emptyLabelsResp.code === 2007), '实际 ' + emptyLabelsResp.status + '/' + emptyLabelsResp.code);
    await errApi('A-03-01', '标签代码重复返回 400/2007', 'PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: 'GUIDE-2026.1', labels: [...validLabels, { ...validLabels[0] }] }, 400, 2007);
    await errApi('A-03-02', 'GM 缺二级标签返回 400/2007', 'PUT', '/tasks/' + taskId + '/labels', adminToken, {
      guideVersion: 'GUIDE-2026.1', labels: validLabels.filter((l) => !(l.parentCode === 'GM')),
    }, 400, 2007);
    await errApi('A-03-02', 'SM 下非 SM-C 二级返回 400/2007', 'PUT', '/tasks/' + taskId + '/labels', adminToken, {
      guideVersion: 'GUIDE-2026.1', labels: validLabels.map((l) => l.code === 'SM-C' ? { ...l, code: 'SM-X' } : l),
    }, 400, 2007);
    const emptyGuideResp = await rawApi('PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: '', labels: validLabels });
    check('A-03-01', '指南版本为空被拒绝（400/9002）', emptyGuideResp.status === 400 && (emptyGuideResp.code === 9002 || emptyGuideResp.code === 2007), '实际 ' + emptyGuideResp.status + '/' + emptyGuideResp.code);
    const longGuideResp = await rawApi('PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: 'G'.repeat(33), labels: validLabels });
    check('A-03-01', '指南版本超过 32 字符被拒绝（400/9002）', longGuideResp.status === 400 && (longGuideResp.code === 9002 || longGuideResp.code === 2007), '实际 ' + longGuideResp.status + '/' + longGuideResp.code);

    // A-03-02 标签树规则核对（API）
    const level1Prop = labelsNow.labels.filter((l) => l.level === 1 && l.category === 'PROPOSITION').map((l) => l.code).sort();
    const level1Non = labelsNow.labels.filter((l) => l.level === 1 && l.category === 'NON_PROPOSITION').map((l) => l.code).sort();
    const gmChildren = labelsNow.labels.filter((l) => l.parentCode === 'GM').map((l) => l.code).sort();
    const smChild = labelsNow.labels.filter((l) => l.parentCode === 'SM').map((l) => l.code).sort();
    check('A-03-02', '命题一级仅 SF/GF/SM/GM', JSON.stringify(level1Prop) === JSON.stringify(['GF','GM','SF','SM']) && labelsNow.labels.filter((l) => l.level === 2).every((l) => l.category === 'PROPOSITION'),
      'level1Prop=' + level1Prop.join(','));
    check('A-03-02', '非命题一级仅 IS/AS/SS/JG/JD/Non-O', JSON.stringify(level1Non) === JSON.stringify(['AS','IS','JD','JG','Non-O','SS']), 'level1Non=' + level1Non.join(','));
    check('A-03-02', 'GM 挂 GM-L/I/U/M/O，SM 挂 SM-C', JSON.stringify(gmChildren) === JSON.stringify(['GM-I','GM-L','GM-M','GM-O','GM-U']) && JSON.stringify(smChild) === JSON.stringify(['SM-C']),
      'gm=' + gmChildren.join(',') + ' sm=' + smChild.join(','));

    // ---------- UC-04 分配（UI + API 负例） ----------
    await page.getByRole('button', { name: '人员分配' }).click();
    const assignBlocks = page.locator('.assign-doc');
    await assignBlocks.first().waitFor({ timeout: 10000 });
    check('A-04-01', '分配页展示 4 份已确认文书', (await assignBlocks.count()) === 4, '实际 ' + (await assignBlocks.count()));

    function assignBlock(docId) {
      return page.locator('.assign-doc').filter({ hasText: '文书 #' + docId + ' ·' }).first();
    }

    async function saveAssignmentFor(docId, pickAnnotators, adjudicatorId) {
      const block = assignBlock(docId);
      for (const name of pickAnnotators) {
        const cb = block.locator('label.check-item').filter({ hasText: name }).locator('input[type=checkbox]');
        if (!(await cb.isChecked())) await cb.check();
      }
      await block.locator('select').selectOption(String(adjudicatorId));
      return waitApiClick(page, block.getByRole('button', { name: '保存该文书分配' }), 'POST', '/tasks/' + taskId + '/assignments');
    }

    // 第一份：仅选 1 名标注员 -> 前端拦截
    const block0 = assignBlock(docPasteId);
    await block0.locator('label.check-item').filter({ hasText: '标注员甲（annotator）' }).locator('input').check();
    await block0.locator('select').selectOption('3');
    await block0.getByRole('button', { name: '保存该文书分配' }).click();
    await page.waitForTimeout(250);
    check('A-04-01', '仅 1 名标注员前端拦截', (await page.locator('.adm-error').innerText()).includes('须选择 2～5 名标注员'));
    const beforeAssign = await apiDataOrThrow('A-04-01', '未满足条件未写入分配', 'GET', '/tasks/' + taskId + '/assignments', adminToken);
    check('A-04-01', '前端拦截后未产生分配记录', (beforeAssign.items || []).length === 0);

    // 补齐 2 名标注员并保存
    const firstSave = await saveAssignmentFor(docPasteId, ['标注员甲（annotator）', '标注员乙（annotator2）'], 3);
    check('A-04-01', '文书 1 分配 2 标注员+1 裁定人成功（createdCount=3）', firstSave.status === 200 && firstSave.code === 0 && firstSave.data.createdCount === 3,
      'HTTP ' + firstSave.status + ' / createdCount ' + (firstSave.data && firstSave.data.createdCount));
    await page.waitForTimeout(400);

    for (const docId of docIds.slice(1)) {
      const r = await saveAssignmentFor(docId, ['标注员甲（annotator）', '标注员乙（annotator2）'], 3);
      check('A-04-01', '文书 #' + docId + ' 分配成功（createdCount=3）', r.status === 200 && r.code === 0 && r.data.createdCount === 3,
        'HTTP ' + r.status + ' / createdCount ' + (r.data && r.data.createdCount));
      await page.waitForTimeout(350);
    }
    const afterAssign = await apiDataOrThrow('A-04-01', '四份文书分配生效', 'GET', '/tasks/' + taskId + '/assignments', adminToken);
    check('A-04-01', '主任务生效分配共 12 条（4 份 × 3）', (afterAssign.items || []).filter((a) => a.assignmentRole === 'ANNOTATOR').length === 8 && (afterAssign.items || []).filter((a) => a.assignmentRole === 'ADJUDICATOR').length === 4 && (afterAssign.items || []).length === 12,
      'total=' + (afterAssign.items || []).length);
    const assignTableRows = page.locator('.adm-card').filter({ hasText: '当前生效分配' }).locator('tbody tr');
    check('A-04-01', '页面当前生效分配显示 12 条', (await assignTableRows.count()) === 12, 'rows=' + (await assignTableRows.count()));
    await shot(page, 'uc04-assignments.png');

    // T2 分配 API 负例
    const t2AssignOk = await apiDataOrThrow('A-04-01', '准备 T2 合法分配', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2DocId, annotatorIds: [2, 6], adjudicatorId: 3 }],
    });
    check('A-04-01', 'T2 合法分配 createdCount=3', t2AssignOk.createdCount === 3);
    await errApi('A-04-01', '同一文书批次重复返回 400/2008', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [
        { docId: t2DocId, annotatorIds: [2, 6], adjudicatorId: 3 },
        { docId: t2DocId, annotatorIds: [2, 6], adjudicatorId: 3 },
      ],
    }, 400, 2008);
    await errApi('A-04-01', '标注员重复返回 400/2008', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2DocId, annotatorIds: [2, 2], adjudicatorId: 3 }],
    }, 400, 2008);
    const tooManyAnnotators = await rawApi('POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2DocId, annotatorIds: [1, 2, 3, 4, 5, 6], adjudicatorId: 0 }],
    });
    check('A-04-01', '标注员超过 5 人被拒绝（400/9002）', tooManyAnnotators.status === 400 && (tooManyAnnotators.code === 9002 || tooManyAnnotators.code === 2008), '实际 ' + tooManyAnnotators.status + '/' + tooManyAnnotators.code);
    await errApi('A-04-01', '文书不存在返回 404/2004', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: 99999999, annotatorIds: [2, 6], adjudicatorId: 3 }],
    }, 404, 2004);
    await errApi('A-04-01', '无标注员角色（学生）返回 400/2018', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2DocId, annotatorIds: [2, 5], adjudicatorId: 3 }],
    }, 400, 2018);
    const dualUser = await apiDataOrThrow('A-04-01', '创建标注员+裁定者双角色用户用于兼任负例', 'POST', '/users', adminToken, {
      loginName: 'm5dual' + stamp, displayName: '验收双角色', userType: 'N', roleCodes: ['ANNOTATOR', 'ADJUDICATOR'],
    });
    const dualId = dualUser.userId;
    await errApi('A-04-01', '裁定人同时列为标注员返回 400/2008', 'POST', '/tasks/' + t2Id + '/assignments', adminToken, {
      assignments: [{ docId: t2DocId, annotatorIds: [2, dualId], adjudicatorId: dualId }],
    }, 400, 2008);

    const t2Assignments = await apiDataOrThrow('A-04-01', '读取 T2 分配用于调整负例', 'GET', '/tasks/' + t2Id + '/assignments?docId=' + t2DocId, adminToken);
    const t2Items = t2Assignments.items || [];
    const ann2Item = t2Items.find((a) => a.assigneeId === 2 && a.assignmentRole === 'ANNOTATOR');
    const ann6Item = t2Items.find((a) => a.assigneeId === 6 && a.assignmentRole === 'ANNOTATOR');
    const adj3Item = t2Items.find((a) => a.assigneeId === 3 && a.assignmentRole === 'ADJUDICATOR');
    check('A-04-01', 'T2 分配仍为 2 标注员+1 裁定人', t2Items.length === 3 && ann2Item && ann6Item && adj3Item);
    await errApi('A-04-02', '调整分配目标无角色返回 400/2018', 'PUT', '/tasks/' + t2Id + '/assignments/' + ann2Item.assignmentId, adminToken, {
      assigneeId: 5, assignmentRole: 'ANNOTATOR',
    }, 400, 2018);
    await errApi('A-04-02', '同人同角色重复返回 400/2008', 'PUT', '/tasks/' + t2Id + '/assignments/' + ann2Item.assignmentId, adminToken, {
      assigneeId: 6, assignmentRole: 'ANNOTATOR',
    }, 400, 2008);
    await errApi('A-04-02', '将标注员改为裁定人导致人数越界返回 400/2008', 'PUT', '/tasks/' + t2Id + '/assignments/' + ann2Item.assignmentId, adminToken, {
      assigneeId: 3, assignmentRole: 'ADJUDICATOR',
    }, 400, 2008);
    await errApi('A-04-02', '不存在分配记录返回 404/2024', 'PUT', '/tasks/' + t2Id + '/assignments/99999999', adminToken, {
      assigneeId: 2, assignmentRole: 'ANNOTATOR',
    }, 404, 2024);
    const t2Still = await apiDataOrThrow('A-04-02', '调整负例后 T2 分配未变化', 'GET', '/tasks/' + t2Id + '/assignments?docId=' + t2DocId, adminToken);
    check('A-04-02', 'T2 负例未改变分配', (t2Still.items || []).length === 3);

    // 主任务 UI 调整：将文书 4 的 annotator2 替换为 admin（user 1）
    const doc4 = docPdfId;
    const assignTable = page.locator('.adm-card').filter({ hasText: '当前生效分配' });
    const targetRow = assignTable.locator('tbody tr').filter({ hasText: '#' + doc4 }).filter({ hasText: '（ID 6）' }).first();
    await targetRow.waitFor({ timeout: 10000 });
    await targetRow.locator('select').selectOption('1');
    const [reassignRaw] = await Promise.all([
      page.waitForResponse((r) => {
        if (r.request().method() !== 'PUT') return false;
        const p = new URL(r.url()).pathname;
        return p.startsWith('/api/v1/tasks/' + taskId + '/assignments/');
      }, { timeout: 20000 }),
      targetRow.getByRole('button', { name: '替换' }).click(),
    ]);
    const reassignJson = await reassignRaw.json();
    const reassignResp = { status: reassignRaw.status(), code: reassignJson.code, data: reassignJson.data, message: reassignJson.message };
    check('A-04-02', '替换文书 4 的标注员为系统管理员成功', reassignResp.status === 200 && reassignResp.code === 0 && reassignResp.data.assigneeId === 1);
    await page.waitForTimeout(500);
    const afterReassign = await apiDataOrThrow('A-04-02', '读取调整后主任务分配', 'GET', '/tasks/' + taskId + '/assignments', adminToken);
    const doc4Items = (afterReassign.items || []).filter((a) => a.docId === doc4);
    check('A-04-02', '文书 4 调整后仍为 2 标注员+1 裁定人，旧标注员已撤销', doc4Items.filter((a) => a.assignmentRole === 'ANNOTATOR').map((a) => a.assigneeId).sort().join(',') === '1,2' && doc4Items.filter((a) => a.assignmentRole === 'ADJUDICATOR').map((a) => a.assigneeId).join(',') === '3' && doc4Items.length === 3,
      JSON.stringify(doc4Items.map((a) => [a.assigneeId, a.assignmentRole])));
    await shot(page, 'uc04-reassigned.png');

    // ---------- UC-05 用户管理 ----------
    await page.goto(BASE + '/admin/users', { waitUntil: 'domcontentloaded' });
    await page.getByRole('button', { name: '新建用户' }).waitFor({ timeout: 10000 });
    const newLogin = 'm5u' + stamp;
    await page.getByRole('button', { name: '新建用户' }).click();
    const createModal = page.locator('.modal-card');
    await createModal.waitFor({ timeout: 10000 });
    await field(createModal, '登录名 *（3～64 位）').fill(newLogin);
    await field(createModal, '显示名 *').fill('验收用户' + stamp.slice(-4));
    await field(createModal, '用户类型').selectOption('N');
    await createModal.locator('label.check-item').filter({ hasText: '标注员（ANNOTATOR）' }).locator('input').check();
    await createModal.locator('label.check-item').filter({ hasText: '学生（STUDENT）' }).locator('input').check();
    const userCreateResp = await waitApiClick(page, createModal.getByRole('button', { name: '创建用户' }), 'POST', '/users');
    check('A-05-01', '新建用户成功且角色可兼任', userCreateResp.status === 200 && userCreateResp.code === 0 && userCreateResp.data.status === 'ACTIVE' && userCreateResp.data.roles.includes('ANNOTATOR') && userCreateResp.data.roles.includes('STUDENT') && userCreateResp.data.roles.length === 2,
      'HTTP ' + userCreateResp.status + ' / roles ' + (userCreateResp.data && userCreateResp.data.roles));
    await page.waitForTimeout(500);
    const userSearch = page.locator('form.adm-toolbar').first();
    await field(userSearch, '关键字').fill(newLogin);
    const searchResp = await waitApiClick(page, userSearch.getByRole('button', { name: '查询' }), 'GET', '/users');
    check('A-05-01', '按关键字查询到新用户', searchResp.status === 200 && searchResp.code === 0 && (searchResp.data.items || []).some((u) => u.loginName === newLogin));
    const newUserRow = page.locator('table tbody tr').filter({ hasText: newLogin }).first();
    await newUserRow.waitFor({ timeout: 10000 });
    check('A-05-01', '用户列表展示正常状态与两个角色标签', (await newUserRow.innerText()).includes('正常') && (await newUserRow.innerText()).includes('标注员') && (await newUserRow.innerText()).includes('学生'));
    await shot(page, 'uc05-users-created.png');
    await errApi('A-05-01', '登录名重复返回 409/2011', 'POST', '/users', adminToken, { loginName: newLogin, displayName: '重复登录名', userType: 'N', roleCodes: ['STUDENT'] }, 409, 2011);
    const emptyRoles = await rawApi('POST', '/users', adminToken, { loginName: 'm5empty' + stamp, displayName: '空角色', userType: 'N', roleCodes: [] });
    check('A-05-01', '角色为空被拒绝（400/9002）', emptyRoles.status === 400 && (emptyRoles.code === 9002 || emptyRoles.code === 2017), '实际 ' + emptyRoles.status + '/' + emptyRoles.code);
    await errApi('A-05-01', '非法角色码返回 400/2017', 'POST', '/users', adminToken, { loginName: 'm5badrole' + stamp, displayName: '非法角色', userType: 'N', roleCodes: ['BOGUS'] }, 400, 2017);
    const shortLogin = await rawApi('POST', '/users', adminToken, { loginName: 'ab', displayName: '短登录名', userType: 'N', roleCodes: ['STUDENT'] });
    check('A-05-01', '登录名过短返回 400 参数错误', shortLogin.status === 400 && (shortLogin.code === 2017 || shortLogin.code === 9002), '实际 ' + shortLogin.status + '/' + shortLogin.code);

    // 用户停用/恢复
    await field(userSearch, '关键字').fill('annotator2');
    await waitApiClick(page, userSearch.getByRole('button', { name: '查询' }), 'GET', '/users');
    await page.waitForTimeout(400);
    const ann2Row = page.locator('table tbody tr').filter({ hasText: 'annotator2' }).first();
    await ann2Row.waitFor({ timeout: 10000 });
    await ann2Row.getByRole('button', { name: '停用' }).click();
    const statusModal = page.locator('.modal-card');
    await statusModal.waitFor({ timeout: 10000 });
    check('A-05-02', '停用确认弹窗提示不删除历史数据', (await statusModal.innerText()).includes('停用不会删除账号与历史数据'));
    const disableResp = await waitApiClick(page, statusModal.getByRole('button', { name: '停用', exact: true }), 'PATCH', '/users/6/status');
    check('A-05-02', '停用用户成功', disableResp.status === 200 && disableResp.code === 0 && disableResp.data.status === 'DISABLED');
    await page.waitForTimeout(500);
    const ann2RowDisabled = page.locator('table tbody tr').filter({ hasText: 'annotator2' }).first();
    check('A-05-02', '列表状态变为已停用且仍保留账号', (await ann2RowDisabled.innerText()).includes('已停用'));
    const loginDisabled = await loginApi('annotator2', 'annotator2pass', 'ANNOTATOR');
    check('A-05-02', '停用用户不可登录（401/1004）', loginDisabled.status === 401 && loginDisabled.code === 1004, '实际 ' + loginDisabled.status + '/' + loginDisabled.code);
    await ann2RowDisabled.getByRole('button', { name: '恢复启用' }).click();
    const restoreModal = page.locator('.modal-card');
    await restoreModal.waitFor({ timeout: 10000 });
    const enableResp = await waitApiClick(page, restoreModal.getByRole('button', { name: '恢复启用', exact: true }), 'PATCH', '/users/6/status');
    check('A-05-02', '恢复启用成功', enableResp.status === 200 && enableResp.code === 0 && enableResp.data.status === 'ACTIVE');
    const loginRestored = await loginApi('annotator2', 'annotator2pass', 'ANNOTATOR');
    check('A-05-02', '恢复后可重新登录', loginRestored.status === 200 && loginRestored.code === 0 && loginRestored.data.activeRole === 'ANNOTATOR');
    await errApi('A-05-02', '管理员停用自己返回 403/1002', 'PATCH', '/users/1/status', adminToken, { status: 'DISABLED' }, 403, 1002);
    await errApi('A-05-02', '不存在用户返回 404/2009', 'PATCH', '/users/999999/status', adminToken, { status: 'DISABLED' }, 404, 2009);

    // ---------- UC-05 班级管理 ----------
    await page.goto(BASE + '/admin/classes', { waitUntil: 'domcontentloaded' });
    await page.getByRole('button', { name: '新建班级' }).waitFor({ timeout: 10000 });
    const className = 'M5验收班级-' + stamp;
    await page.getByRole('button', { name: '新建班级' }).click();
    const classModal = page.locator('.modal-card');
    await classModal.waitFor({ timeout: 10000 });
    await field(classModal, '班级名称 *').fill(className);
    await field(classModal, '负责教师 *').selectOption('4');
    await field(classModal, '学期').fill('2026秋');
    await field(classModal, '说明').fill('M5 A域班级验收');
    const classCreateResp = await waitApiClick(page, classModal.getByRole('button', { name: '创建班级' }), 'POST', '/classes');
    check('A-05-03', '新建班级成功并绑定启用教师', classCreateResp.status === 200 && classCreateResp.code === 0 && classCreateResp.data.teacherId === 4 && classCreateResp.data.className === className);
    const classId = classCreateResp.data.classId;
    await page.waitForTimeout(500);
    const classRow = page.locator('table tbody tr').filter({ hasText: className }).first();
    await classRow.waitFor({ timeout: 10000 });
    await classRow.getByRole('button', { name: '管理成员' }).click();
    await page.getByText('成员管理 · ' + className).waitFor({ timeout: 10000 });
    const memberCard = page.locator('.adm-card').filter({ hasText: '成员管理 · ' + className }).first();
    await page.getByRole('button', { name: '添加学生' }).click();
    const addModal = page.locator('.modal-card');
    await addModal.waitFor({ timeout: 10000 });
    await addModal.locator('label.student-item').filter({ hasText: '学生甲（student）' }).locator('input').check();
    const addMemberResp = await waitApiClick(page, addModal.getByRole('button', { name: '加入班级' }), 'POST', '/classes/' + classId + '/members');
    check('A-05-03', '班级添加学生成功', addMemberResp.status === 200 && addMemberResp.code === 0);
    await page.waitForTimeout(500);
    const membersResp = await apiDataOrThrow('A-05-03', '读取班级成员', 'GET', '/classes/' + classId + '/members?includeLeft=false&page=1&size=50', adminToken);
    check('A-05-03', '成员列表包含在班学生', (membersResp.items || []).some((m) => m.studentId === 5 && m.status === 'ACTIVE'));
    const memberRow = memberCard.locator('table tbody tr').filter({ hasText: '学生甲' }).first();
    await memberRow.waitFor({ timeout: 10000 });
    check('A-05-03', '成员区显示在班状态', (await memberRow.innerText()).includes('在班'));
    await shot(page, 'uc05-classes.png');
    const leftResp = await waitApiClick(page, memberRow.getByRole('button', { name: '标记退出' }), 'PATCH', '/classes/' + classId + '/members/5');
    check('A-05-03', '标记退出成功（LEFT）', leftResp.status === 200 && leftResp.code === 0 && leftResp.data.status === 'LEFT');
    const membersLeft = await apiDataOrThrow('A-05-03', '退出后成员默认过滤', 'GET', '/classes/' + classId + '/members?includeLeft=false&page=1&size=50', adminToken);
    check('A-05-03', '退出学生不再出现在默认成员列表', !(membersLeft.items || []).some((m) => m.studentId === 5));
    const membersAll = await apiDataOrThrow('A-05-03', '显示已退出成员包含历史记录', 'GET', '/classes/' + classId + '/members?includeLeft=true&page=1&size=50', adminToken);
    const leftMember = (membersAll.items || []).find((m) => m.studentId === 5);
    check('A-05-03', '历史成员记录保留 LEFT 与退出时间', leftMember && leftMember.status === 'LEFT' && Boolean(leftMember.leftAt));
    await memberCard.locator('label.check-item').filter({ hasText: '显示已退出成员' }).locator('input[type=checkbox]').check();
    await page.waitForTimeout(500);
    const leftRow = memberCard.locator('table tbody tr').filter({ hasText: '学生甲' }).first();
    await leftRow.waitFor({ timeout: 10000 });
    check('A-05-03', '勾选显示已退出成员后列表可见且状态为已退出', (await leftRow.innerText()).includes('已退出'));
    await shot(page, 'uc05-classes-left.png');
    const restoreMemberResp = await waitApiClick(page, leftRow.getByRole('button', { name: '恢复在班' }), 'PATCH', '/classes/' + classId + '/members/5');
    check('A-05-03', '恢复在班成功', restoreMemberResp.status === 200 && restoreMemberResp.code === 0 && restoreMemberResp.data.status === 'ACTIVE');
    await errApi('A-05-03', '无教师角色创建班级返回 400/2022', 'POST', '/classes', adminToken, { className: 'M5教师负例' + stamp, teacherId: 5 }, 400, 2022);
    await errApi('A-05-03', '非学生加入班级返回 400/2023', 'POST', '/classes/' + classId + '/members', adminToken, { studentIds: [2] }, 400, 2023);
    await errApi('A-05-03', '不存在成员更新返回 404/2019', 'PATCH', '/classes/' + classId + '/members/999999', adminToken, { status: 'LEFT' }, 404, 2019);
    const afterClass = await apiDataOrThrow('A-05-03', '班级维护不改变任务分配', 'GET', '/tasks/' + taskId + '/assignments', adminToken);
    check('A-05-03', '班级成员关系未产生任何任务分配', (afterClass.items || []).length === 12);

    // ---------- UC-06 提前：草稿任务领取负例（发布前） ----------
    await errApi('A-06-02', '草稿任务领取返回 409/2002', 'POST', '/tasks/' + taskId + '/documents/' + docPasteId + '/claim', annotatorToken, undefined, 409, 2002);

    // ---------- UC-06 发布 ----------
    await page.goto(BASE + '/admin/tasks/' + taskId, { waitUntil: 'domcontentloaded' });
    await page.getByRole('button', { name: '发布' }).click();
    await page.locator('.ready-box').filter({ hasText: '四类配置齐备，可以发布' }).waitFor({ timeout: 10000 });
    await shot(page, 'uc06-ready-to-publish.png');
    await page.getByRole('button', { name: '发布任务' }).click();
    const publishModal = page.locator('.modal-card');
    await publishModal.waitFor({ timeout: 10000 });
    const publishResp = await waitApiClick(page, publishModal.getByRole('button', { name: '确认发布' }), 'POST', '/tasks/' + taskId + '/publish');
    check('A-06-01', '发布成功生成任务号 TASK-YYYYMMDD-nn、状态 ACTIVE', publishResp.status === 200 && publishResp.code === 0 && /^TASK-\d{8}-\d{2}$/.test(publishResp.data.taskNo || '') && publishResp.data.status === 'ACTIVE',
      'HTTP ' + publishResp.status + ' / taskNo ' + (publishResp.data && publishResp.data.taskNo) + ' / status ' + (publishResp.data && publishResp.data.status));
    const mainTaskNo = publishResp.data.taskNo;
    await page.waitForTimeout(600);
    const bodyPublished = await page.locator('body').innerText();
    check('A-06-01', '发布后页面显示已发布与新任务号', bodyPublished.includes('任务已发布') && bodyPublished.includes(mainTaskNo));
    check('A-06-01', '发布后基本信息与标签只读标记可见', bodyPublished.includes('已发布 · 只读'));
    await shot(page, 'uc06-published.png');

    // 发布后标签冻结
    await page.getByRole('button', { name: '标签配置' }).click();
    await page.locator('.adm-badge').filter({ hasText: '已冻结（只读）' }).waitFor({ timeout: 10000 });
    const labelInputsDisabled = await page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' }).locator('input').evaluateAll((els) => els.length > 0 && els.every((e) => e.disabled));
    check('A-03-01', '发布后标签页只读（全部输入禁用）', labelInputsDisabled);
    await errApi('A-03-01', '发布后保存标签返回 409/2020', 'PUT', '/tasks/' + taskId + '/labels', adminToken, { guideVersion: labelsNow.guideVersion, labels: validLabels }, 409, 2020);
    await shot(page, 'uc06-labels-frozen.png');

    // 发布后分配只读
    await page.getByRole('button', { name: '人员分配' }).click();
    await page.waitForTimeout(400);
    const assignPageText = await page.locator('body').innerText();
    check('A-04-03', '发布后人员分配页无调整入口/无保存按钮', (await page.getByRole('button', { name: '替换' }).count()) === 0 && (await page.getByRole('button', { name: '保存该文书分配' }).count()) === 0 && assignPageText.includes('当前生效分配（12）'));
    await errApi('A-04-03', '发布后 POST assignments 返回 409/2002', 'POST', '/tasks/' + taskId + '/assignments', adminToken, {
      assignments: [{ docId: docPasteId, annotatorIds: [2, 6], adjudicatorId: 3 }],
    }, 409, 2002);
    const mainAssignments = await apiDataOrThrow('A-04-03', '读取发布后生效分配', 'GET', '/tasks/' + taskId + '/assignments', adminToken);
    const firstAssign = (mainAssignments.items || [])[0];
    await errApi('A-04-03', '发布后 PUT assignment 返回 409/2002', 'PUT', '/tasks/' + taskId + '/assignments/' + firstAssign.assignmentId, adminToken, {
      assigneeId: 6, assignmentRole: 'ANNOTATOR',
    }, 409, 2002);

    // ---------- UC-06 标注员侧 ----------
    await errApi('A-06-03', '未登录访问管理端任务接口返回 401/1001', 'GET', '/tasks?page=1&size=10', null, undefined, 401, 1001);
    const mineAfter = await apiDataOrThrow('A-06-03', '发布后标注员我的任务含主任务', 'GET', '/tasks/mine?page=1&size=100', annotatorToken);
    check('A-06-03', '/tasks/mine 返回已发布主任务且不含草稿负例任务', (mineAfter.items || []).some((t) => t.taskId === taskId && t.status === 'ACTIVE') && !(mineAfter.items || []).some((t) => t.taskId === t2Id));
    check('A-06-03', '发布前 /tasks/mine 不含主任务', !beforeIds.includes(taskId));
    const unassignedDoc = await apiDataOrThrow('A-06-03', '准备一份未分配给标注员的已确认文书', 'POST', '/tasks/' + t2Id + '/documents', adminToken, {
      caseNo: casePrefix + '-UNASSIGNED', cause: '买卖合同纠纷', court: '验收法院', docVersion: 'V1',
      text: '（2026）验收民初字第9003号\n原告：甲。被告：乙。\n本院认为，未分配给标注员的文书不应出现在我的文书。',
    });
    const unassignedExtract = await apiDataOrThrow('A-06-03', '读取未分配文书候选范围', 'GET', '/tasks/' + t2Id + '/documents/' + unassignedDoc.docId + '/extract', adminToken);
    await apiDataOrThrow('A-06-03', '确认未分配文书提取范围', 'PUT', '/tasks/' + t2Id + '/documents/' + unassignedDoc.docId + '/extract', adminToken, {
      charStart: unassignedExtract.candidates[0].charStart, charEnd: unassignedExtract.candidates[0].charEnd, note: 'M5 未分配文书',
    });
    const myDocs = await apiDataOrThrow('A-06-03', '标注员我的文书仅返回本人已确认文书', 'GET', '/tasks/mine/documents?page=1&size=100', annotatorToken);
    check('A-06-03', '我的文书包含 4 份主任务文书且不含未分配给本人的文书', docIds.every((id) => (myDocs.items || []).some((d) => d.docId === id)) && !(myDocs.items || []).some((d) => d.docId === unassignedDoc.docId), 'total=' + myDocs.total);
    await errApi('A-06-02', '未分配用户（admin）领取主任务文书 1 返回 403/1002', 'POST', '/tasks/' + taskId + '/documents/' + docPasteId + '/claim', adminToken, undefined, 403, 1002);
    await errApi('A-06-02', '领取不存在文书返回 404/2004', 'POST', '/tasks/' + taskId + '/documents/99999999/claim', annotatorToken, undefined, 404, 2004);

    ctxAnn = await browser.newContext({ viewport: VIEWPORT, locale: 'zh-CN' });
    const page2 = await ctxAnn.newPage();
    attachPageDiagnostics(page2, 'annotator');
    await page2.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
    await page2.locator('input[name="loginName"]').fill('annotator');
    await page2.locator('input[name="password"]').fill('annotator123');
    await page2.getByRole('button', { name: '登录系统' }).click();
    await page2.waitForURL((u) => !u.pathname.startsWith('/login'), { timeout: 15000 });
    await page2.goto(BASE + '/my-tasks', { waitUntil: 'domcontentloaded' });
    await page2.locator('table tbody tr').filter({ hasText: titleMain }).first().waitFor({ timeout: 10000 });
    const myTasksText = await page2.locator('body').innerText();
    check('A-06-03', '标注员我的任务页面显示已发布主任务且不含草稿负例任务', myTasksText.includes(titleMain) && !myTasksText.includes('M5-A域负例任务-' + stamp));
    const taskRowAnn = page2.locator('table tbody tr').filter({ hasText: titleMain }).first();
    await taskRowAnn.getByRole('button', { name: '查看我的文书' }).click();
    const docCardAnn = page2.locator('.adm-card').filter({ hasText: '查看全部任务文书' }).first();
    const docTableAnn = docCardAnn.locator('table tbody tr');
    await docTableAnn.filter({ hasText: pasteCase }).first().waitFor({ timeout: 10000 });
    await page2.waitForTimeout(500);
    const annDocRows = await docTableAnn.count();
    check('A-06-03', '查看我的文书显示 4 份分配给本人的已确认文书', annDocRows === 4, 'rows=' + annDocRows);
    await shot(page2, 'uc06-my-tasks.png');
    const claimRow = docTableAnn.filter({ hasText: pasteCase }).first();
    const claimResp = await waitApiClick(page2, claimRow.getByRole('button', { name: '领取并进入工作台' }), 'POST', '/tasks/' + taskId + '/documents/' + docPasteId + '/claim');
    check('A-06-02', '领取本人既有分配文书成功（不抢占）', claimResp.status === 200 && claimResp.code === 0);
    await page2.waitForURL('**/workbench/documents/' + docPasteId + '**', { timeout: 15000 });
    await page2.locator('.wb-page').waitFor({ timeout: 15000 });
    await page2.locator('.wb-columns').waitFor({ timeout: 15000 });
    const wbText = await page2.locator('.wb-page').innerText();
    check('A-06-02', '领取后进入工作台页面并完成文书载入', wbText.includes('Doc #' + docPasteId) && wbText.includes('命题轮（关系未开放）') && wbText.includes('一、裁判理由与切分') && !wbText.includes('正在按契约载入标注工作台'));
    await shot(page2, 'uc06-workbench.png');

    // 非 ADMIN 激活角色访问管理端页面被路由守卫拦截
    await page2.goto(BASE + '/admin/tasks', { waitUntil: 'domcontentloaded' });
    await page2.waitForTimeout(800);
    check('A-06-03', '标注员访问 /admin/tasks 被路由守卫拦回', new URL(page2.url()).pathname !== '/admin/tasks', '落地路径 ' + new URL(page2.url()).pathname);
    await shot(page2, 'uc06-annotator-admin-denied.png');

    // 观察项（不判失败）：新建用户可选初始口令未落库（A/D 跨域缺口）
    log.observations.push('UC-05 新建用户初始口令字段为可选；当前 UserService 未写入 sys_user_credential，新建用户暂不能用于真实登录；本次验收未以新用户登录，已列为已知限制/后续接口缺口。');
    log.observations.push('UC-06 未确认文书领取 409/2005 经正常发布流程不可达（发布要求全部文书 CONFIRMED）；由 TaskServiceTest 单元测试覆盖。');

    log.result = 'PASS';
    console.log('ADMIN-M5 PLAYWRIGHT ACCEPTANCE: PASS');
    console.log('Cases: ' + Object.values(log.cases).filter((c) => c.status === 'PASS').length + '/' + Object.keys(log.cases).length);
    console.log('Evidence: ' + log.evidence.length + ' screenshots');
  } catch (err) {
    log.result = 'FAIL';
    log.failures.push({ message: String(err && err.stack ? err.stack : err) });
    console.error('ADMIN-M5 PLAYWRIGHT ACCEPTANCE: FAIL');
    console.error(String(err && err.message ? err.message : err));
    try {
      if (ctxAdmin) {
        const pages = ctxAdmin.pages();
        if (pages.length) await shot(pages[pages.length - 1], 'failure-admin.png');
      }
      if (ctxAnn) {
        const pages = ctxAnn.pages();
        if (pages.length) await shot(pages[pages.length - 1], 'failure-annotator.png');
      }
    } catch { /* ignore failure screenshot */ }
    process.exitCode = 1;
  } finally {
    try { await browser.close(); } catch { /* ignore */ }
    log.finishedAt = new Date().toISOString();
    fs.writeFileSync(path.join(EVIDENCE, 'run-log.json'), JSON.stringify(log, null, 2), 'utf8');
  }
})();
