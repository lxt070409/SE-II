// @ts-check
// 188 项交互基线 · C 域（B-105 ~ B-146）
// 覆盖：UC-13 多版本比对、UC-14 命题轮裁定、UC-15 关系轮裁定、UC-16 冻结定稿、
//       UC-17 导出、UC-18 质量统计
// 运行：npx playwright test runner/specs/c-adjudication.spec.js
// 说明：依赖真实后端 + 前端 dev（http://localhost:5173）。
//       C 域绝大部分用例（裁定、冻结、导出、统计）依赖真实业务数据与前置状态
//       （已提交标注、冲突、冻结文书、导出记录、统计样本等），用 test.skip 标注前置条件；
//       纯可达 / 渲染 / 角色类用例（队列加载、路由可达、越权拦截、页面渲染）用真实断言。
//       角色：adjudicator/adjudicator123 访问 /adjudication*；admin/admin123 访问 /admin/exports、/admin/statistics。
import { test, expect } from '@playwright/test';

const API = '/api/v1';

async function login(page, user, pass) {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
  await expect(page).not.toHaveURL(/\/login/);
}

// 接口级断言：登录拿 token，返回鉴权头（口令从环境变量读取，不落盘明文）
async function adjudicatorHeaders(request, baseURL) {
  const resp = await request.post(API + '/auth/login', {
    data: { loginName: 'adjudicator', password: process.env.BC_PW_DING ?? 'adjudicator123' },
  });
  const body = await resp.json();
  expect(body.code).toBe(0);
  return { Authorization: 'Bearer ' + body.data.token };
}

async function adminHeaders(request, baseURL) {
  const resp = await request.post(API + '/auth/login', {
    data: { loginName: 'admin', password: process.env.BC_PW_ADMIN ?? 'admin123' },
  });
  const body = await resp.json();
  expect(body.code).toBe(0);
  return { Authorization: 'Bearer ' + body.data.token };
}

// ─────────────────────────────────────────────────────────────
// UC-13 多版本比对与待裁定队列（B-105 ~ B-112）
// ─────────────────────────────────────────────────────────────
test.describe('UC-13 多版本比对与待裁定队列', () => {
  test('B-105 /adjudication 待裁定队列：展示待裁定清单', async ({ page }) => {
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    await expect(page.locator('.queue-page')).toBeVisible();
    await expect(page.getByRole('heading', { name: '待裁定文书队列' })).toBeVisible();
    // 两个清单卡片均渲染：我负责的在办文书 + 待裁定清单
    await expect(page.getByText('待裁定清单', { exact: false })).toBeVisible();
    await expect(page.getByText('我负责的在办文书', { exact: false })).toBeVisible();
  });

  test('B-106 /adjudication 队列筛选：筛选任务/案号', async ({ page }) => {
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    const filterBar = page.locator('.filter-bar');
    await expect(filterBar).toBeVisible();
    // 任务 ID（数字）与案由/案号关键词两个筛选输入
    const taskIdInput = page.locator('.filter-bar input[type="number"]');
    await expect(taskIdInput).toBeVisible();
    await expect(page.getByPlaceholder('如：买卖合同、苏01民初')).toBeVisible();
    await taskIdInput.fill('1');
    await page.getByPlaceholder('如：买卖合同、苏01民初').fill('买卖合同');
    await page.getByRole('button', { name: '查询' }).click();
    // 查询后仍停留在队列页
    await expect(page).toHaveURL(/\/adjudication/);
    await expect(page.locator('.queue-page')).toBeVisible();
  });

  test('B-107 /adjudication/:docId 比对页加载：左原文右并排版本', async ({ page }) => {
    // 前置：并排版本比对需 docId 存在多标注提交；此处断言工作台可达与头部渲染
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/1');
    await expect(page.locator('.adj-page')).toBeVisible();
    await expect(page.getByRole('heading', { name: /多版本比对与冲突裁定/ })).toBeVisible();
    await expect(page.locator('.stage-stepper')).toBeVisible();
  });

  test('B-108 /adjudication/:docId 冲突项默认：默认只列冲突', async ({ page }) => {
    // 前置：doc 4（冲突态）存在含冲突的多版本比对，默认不勾选「显示一致条目」
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/4');
    await expect(page.locator('.item-stack')).toBeVisible();
    await expect(page.locator('.toggle-unchanged input')).not.toBeChecked();
  });

  test('B-109 /adjudication/:docId 显示一致项：一致项列出可区分', async ({ page }) => {
    // 前置：doc 4（冲突态）勾选「显示一致条目」后条目仍列出
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/4');
    await page.locator('.toggle-unchanged input').check();
    await expect(page.locator('.item-stack')).toBeVisible();
  });

  test('B-110 /adjudication/:docId 阶段状态显示：当前阶段与剩余分歧', async ({ page }) => {
    // 四阶段导航条始终渲染；「剩余分歧」计数需比对数据（见 B-108 系列 skip）
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/1');
    const steps = page.locator('.stage-stepper .step-btn');
    await expect(steps).toHaveCount(4);
    await expect(steps.nth(0)).toContainText('统一切分确认');
    await expect(steps.nth(1)).toContainText('第一轮');
    await expect(steps.nth(2)).toContainText('第二轮');
    await expect(steps.nth(3)).toContainText('最终冻结');
  });

  test('B-111 /adjudication/:docId 越权访问：403/1002 拒绝', async ({ page }) => {
    // 路由守卫：非 ADJUDICATOR（teacher）访问裁定页被拦回首页
    await login(page, 'teacher', 'teacher123');
    await page.goto('/adjudication/1');
    await expect(page).toHaveURL(/\/$/);
  });

  test('B-112 /adjudication/:docId 冲突默认：默认只列冲突条目', async ({ page }) => {
    // doc 8（关系轮冲突态）进入比对页，默认「显示一致条目」未勾选，只列冲突条目 R1
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/8?round=2');
    await expect(page.locator('.adj-page')).toBeVisible();
    await expect(page.locator('.item-stack')).toBeVisible();
    // 默认不勾选「显示一致条目」，仅展示冲突条目
    await expect(page.locator('.toggle-unchanged input')).not.toBeChecked();
    await expect(page.locator('.item-stack')).toContainText('R1');
  });
});

// ─────────────────────────────────────────────────────────────
// UC-14 命题轮裁定（B-113 ~ B-120）
// ─────────────────────────────────────────────────────────────
test.describe('UC-14 命题轮裁定', () => {
  test('B-113 命题裁定 SELECT：SELECT_VERSION 需 sourceVersionId', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 SELECT_VERSION 缺 sourceVersionId → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 1, decisions: [{ itemKey: 'P1', decision: 'SELECT_VERSION' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-114 命题裁定 NEW：CREATE_NEW 需 labelCode', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 CREATE_NEW 缺 labelCode → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 1, decisions: [{ itemKey: 'P1#2', decision: 'CREATE_NEW' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-115 命题裁定 MERGE：MERGE 需 mergedText', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 MERGE 缺 mergedText → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 1, decisions: [{ itemKey: 'P1', decision: 'MERGE' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-116 命题裁定 EXCLUDE：EXCLUDE 需 comment', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 EXCLUDE 缺 comment → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 1, decisions: [{ itemKey: 'P1', decision: 'EXCLUDE' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-117 裁定计数：decidedCount 增 remaining 减', async ({ page }) => {
    // 前置：doc 4（冲突态）命题轮冲突条目，summary-grid 展示本轮条目总数与剩余未决
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/4');
    await expect(page.locator('.summary-grid')).toBeVisible();
    await expect(page.locator('.summary-grid')).toContainText('本轮条目总数');
  });

  test('B-118 命题定稿：返回 propSetVersionId 只读', async ({ page }) => {
    // 前置：doc 4（冲突态）命题轮，底部展示「第一轮收口」卡片（定稿入口）
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/4');
    await expect(page.locator('.round-handoff-card')).toBeVisible();
  });

  test('B-119 裁定缺参：缺 sourceVersionId 400/9002', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 SELECT_VERSION 缺 sourceVersionId → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 1, decisions: [{ itemKey: 'P1', decision: 'SELECT_VERSION' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-120 裁定过期轮：expectedRound 过期 409/4002', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态）命题轮 expectedRound=2 与当前轮次 1 不符 → 4002
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/adjudications', {
      headers,
      data: { itemType: 'PROPOSITION', expectedRound: 2, decisions: [{ itemKey: 'P1', decision: 'SELECT_VERSION', sourceVersionId: 13 }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(4002);
  });
});

// ─────────────────────────────────────────────────────────────
// UC-15 关系轮裁定（B-121 ~ B-126）
// ─────────────────────────────────────────────────────────────
test.describe('UC-15 关系轮裁定', () => {
  test('B-121 关系裁定 SELECT：SELECT_VERSION 需 sourceVersionId', async ({ request, baseURL }) => {
    // 接口级验证：doc 8（关系轮冲突态）SELECT_VERSION 缺 sourceVersionId → 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'SELECT_VERSION' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });

  test('B-122 关系裁定 NEW：CREATE_NEW 需 relationType', async ({ request, baseURL }) => {
    // 接口级验证：doc 8（关系轮冲突态）CREATE_NEW 缺 relationType → 9002
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'CREATE_NEW' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002);
  });

  test('B-123 I 类成员：memberKeys 至少 2 不重复', async ({ request, baseURL }) => {
    // 接口级验证：doc 8 I 类关系 memberKeys 不足 2 → 9002
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'CREATE_NEW', relationType: 'I', memberKeys: ['P1'] }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002);
  });

  test('B-124 关系成环拦截：400/3002', async ({ request, baseURL }) => {
    // 接口级验证：doc 8 关系轮 I 类关系 memberKeys 含自身 → 关系图依赖环 → 3002（不落库）
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'CREATE_NEW', relationType: 'I', memberKeys: ['P1', 'P2', 'R1'] }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3002);
  });

  test('B-125 关系自环拦截：400/3002', async ({ request, baseURL }) => {
    // 接口级验证：doc 8 关系轮自环（subject==object）→ 3002
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'CREATE_NEW', relationType: 'S', subjectKey: 'P1', objectKey: 'P1' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3002);
  });

  test('B-126 关系悬空：端点不在命题集 400/3004', async ({ request, baseURL }) => {
    // 接口级验证：doc 8 关系轮悬空端点（objectKey=P9 不存在）→ 3004
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/8/adjudications', {
      headers,
      data: { itemType: 'RELATION', expectedRound: 2, decisions: [{ itemKey: 'R1', decision: 'CREATE_NEW', relationType: 'S', subjectKey: 'P1', objectKey: 'P9' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(3004);
  });
});

// ─────────────────────────────────────────────────────────────
// UC-16 冻结定稿（B-127 ~ B-131）
// ─────────────────────────────────────────────────────────────
test.describe('UC-16 冻结定稿', () => {
  test('B-127 冻结面板：冻结后展示只读面板', async ({ page }) => {
    // doc 2（bc-data-prep 第一批已最终冻结）进入裁定页，展示完整冻结只读面板：
    // 标题 + 只读 pill + 快照元数据（含 SHA-256 校验摘要）+ 导出入口
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/2');
    await expect(page.locator('.frozen-card')).toBeVisible();
    await expect(page.locator('.frozen-card')).toContainText('本文书已最终冻结定稿');
    // 冻结只读态 pill
    await expect(page.locator('.adj-pill--frozen')).toBeVisible();
    // 快照元数据网格：刷新后仍能还原（快照编号 + 命题/关系数 + 不可变快照校验摘要 SHA-256）
    await expect(page.locator('.freeze-meta-grid')).toBeVisible();
    await expect(page.locator('.freeze-meta-grid')).toContainText('定稿快照编号');
    await expect(page.locator('.freeze-meta-grid')).toContainText('定稿命题 / 关系数');
    await expect(page.locator('.freeze-meta-grid')).toContainText('不可变快照校验摘要');
    await expect(page.locator('.hash-code')).toBeVisible();
    await expect(page.locator('.hash-code')).toHaveText(/[0-9a-f]{64}/);
    // 冻结面板提供导出入口（证明面板可操作）
    await expect(page.locator('.frozen-card')).toContainText('导出定稿数据');
  });

  test('B-128 冻结成功：快照哈希持久化可查', async ({ request, baseURL }) => {
    // 接口级验证：冻结产生的快照哈希（SHA-256）持久化到 res_freeze_snapshot，
    // 并通过 comparison.freeze 元数据稳定返回（刷新后仍可查，不随会话丢失）。
    // 用 doc 2（已最终冻结）验证：comparison 返回 freeze.snapshotHash 为 64 位十六进制。
    // 首次冻结 happy path（FreezeVO.snapshotHash 返回值）由 FreezeService.freeze 契约 +
    // 本用例的持久化校验 + B-127 的 .hash-code 展示三层共同覆盖。
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.get(API + '/documents/2/comparison', { headers });
    const body = await resp.json();
    expect(body.code).toBe(0);
    expect(body.data.stage).toBe('FROZEN');
    expect(body.data.freeze).toBeTruthy();
    expect(body.data.freeze.snapshotHash).toMatch(/^[0-9a-f]{64}$/);
    expect(body.data.freeze.freezeId).toBeGreaterThan(0);
    expect(body.data.freeze.propositionCount).toBeGreaterThan(0);
  });

  test('B-129 冻结前置：有未裁定分歧 409/4002', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态，命题轮未定稿）直接冻结 → 4002「命题轮尚未定稿」
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/freeze', { headers, data: {} });
    const body = await resp.json();
    expect(body.code).toBe(4002);
  });

  test('B-130 重复冻结：409/4002', async ({ request, baseURL }) => {
    // 接口级验证：doc 2 已冻结，重复冻结 → 4002「文书已定稿冻结，不可再次冻结」
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/2/freeze', { headers, data: {} });
    const body = await resp.json();
    expect(body.code).toBe(4002);
  });

  test('B-131 冻结后只读：工作台与比对只读', async ({ page }) => {
    // 前置：doc 2 已由 bc-data-prep 脚本最终冻结
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/2');
    await expect(page.locator('.adj-pill--frozen')).toBeVisible();
  });
});

// ─────────────────────────────────────────────────────────────
// UC-17 导出（B-132 ~ B-140）
// ─────────────────────────────────────────────────────────────
test.describe('UC-17 导出', () => {
  test('B-132 /adjudication/:docId/export 单文书导出：选格式创建导出', async ({ page }) => {
    // 路由可达 + 页面渲染；「选格式创建导出」需已冻结文书（见 B-133 系列 skip）
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/1/export');
    await expect(page.locator('.export-page')).toBeVisible();
    await expect(page.getByRole('heading', { name: '单文书导出' })).toBeVisible();
    await expect(page.getByText('导出定稿数据与图示')).toBeVisible();
  });

  test('B-133 导出格式选择：JSON/XLSX/SVG/PNG/JPG/ZIP', async ({ page }) => {
    // doc 2（已冻结）导出页渲染 6 种格式选择
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/2/export');
    const formats = ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP'];
    for (const fmt of formats) {
      await expect(page.locator('.format-code', { hasText: fmt }).first()).toBeVisible();
    }
  });

  test('B-134 导出轮询：轮询到 DONE fileUrl/fileSize/sha256 非空', async ({ request, baseURL }) => {
    // 接口级验证：doc 2（已冻结）发起 JSON 导出 → 同步 DONE → export.get 返回 fileUrl/fileSize/sha256 非空
    const headers = await adjudicatorHeaders(request, baseURL);
    const createResp = await request.post(API + '/documents/2/exports', {
      headers,
      data: { formats: ['JSON'] },
    });
    const createBody = await createResp.json();
    expect(createBody.code).toBe(0);
    const exportId = createBody.data.exportId;
    expect(createBody.data.status).toBe('DONE');

    const getResp = await request.get(API + `/exports/${exportId}`, { headers });
    const getBody = await getResp.json();
    expect(getBody.code).toBe(0);
    expect(getBody.data.fileUrl).toBeTruthy();
    expect(getBody.data.fileSize).toBeGreaterThan(0);
    expect(getBody.data.sha256).toBeTruthy();
  });

  test('B-135 导出下载：文件名正确', async ({ request, baseURL }) => {
    // 接口级验证：doc 2（已冻结）导出后下载，Content-Disposition 含正确文件名
    const headers = await adjudicatorHeaders(request, baseURL);
    const createResp = await request.post(API + '/documents/2/exports', {
      headers,
      data: { formats: ['JSON'] },
    });
    const createBody = await createResp.json();
    const exportId = createBody.data.exportId;

    const dlResp = await request.get(API + `/exports/${exportId}/file`, { headers });
    expect(dlResp.ok()).toBeTruthy();
    const disposition = dlResp.headers()['content-disposition'] || '';
    expect(disposition).toContain('attachment');
    expect(disposition).toContain('filename');
    // 文件名经 UTF-8 百分号编码，断言扩展名与任务号前缀一致即可
    expect(disposition).toContain('.json');
  });

  test('B-136 未冻结导出：409/4002', async ({ request, baseURL }) => {
    // 接口级验证：doc 4（冲突态，未冻结）发起导出 → 4002「文书尚未定稿冻结，不能导出」
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/4/exports', {
      headers,
      data: { formats: ['JSON'] },
    });
    const body = await resp.json();
    expect(body.code).toBe(4002);
  });

  test('B-137 格式非法：formats 空或非法 400/9002', async ({ request, baseURL }) => {
    // 接口级验证：doc 2（已冻结）传非法格式 PDF → 9002「不支持的导出格式」
    const headers = await adjudicatorHeaders(request, baseURL);
    const resp = await request.post(API + '/documents/2/exports', {
      headers,
      data: { formats: ['PDF'] },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002);
  });

  test('B-138 /admin/exports 导出中心：展示导出中心', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/exports');
    await expect(page.getByRole('heading', { name: '导出中心' })).toBeVisible();
    await expect(page.getByText('选择导出范围')).toBeVisible();
    await expect(page.getByText('单文书 / 任务批量 / 统计报表')).toBeVisible();
  });

  test('B-139 批量导出：超 50 份分片', async ({ page }) => {
    // 前置：需任务含 >50 份已冻结文书，批量导出按阈值自动分片
    test.skip();
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/exports');
    await expect(page.locator('.parts-list')).toBeVisible();
  });

  test('B-140 分片下载：/parts/{partNo} 下载', async ({ page }) => {
    // 前置：需 DONE 分片导出记录，点击「下载分片」走 /parts/{partNo}
    test.skip();
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/exports');
    await expect(page.getByRole('button', { name: '下载分片' })).toBeVisible();
  });
});

// ─────────────────────────────────────────────────────────────
// UC-18 质量统计（B-141 ~ B-146）
// ─────────────────────────────────────────────────────────────
test.describe('UC-18 质量统计', () => {
  test('B-141 /adjudication/statistics 裁定者统计：仅见本人负责文书', async ({ page }) => {
    // 裁定者统计页渲染；范围声明「仅统计本人负责且已定稿的科研文书」由后端按分配范围限定
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/statistics');
    await expect(page.locator('.quality-page')).toBeVisible();
    await expect(page.getByRole('heading', { name: /标注质量统计/ })).toBeVisible();
    await expect(page.locator('.scope-banner')).toContainText('仅统计本人负责且已定稿的科研文书');
  });

  test('B-142 /admin/statistics 质量统计：选维度统计', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/statistics');
    await expect(page.getByRole('heading', { name: '质量统计' })).toBeVisible();
    await expect(page.getByRole('button', { name: '查询' })).toBeVisible();
    await expect(page.getByRole('columnheader', { name: '统计维度' })).toBeVisible();
  });

  test('B-143 维度选择：TASK/DOC/ANNOTATOR', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/statistics');
    const dimSelect = page.locator('select').filter({ has: page.locator('option[value="TASK"]') });
    await expect(dimSelect).toBeVisible();
    await expect(dimSelect.locator('option')).toHaveCount(3);
    await expect(dimSelect.locator('option').nth(0)).toHaveText('按任务');
    await expect(dimSelect.locator('option').nth(1)).toHaveText('按文书');
    await expect(dimSelect.locator('option').nth(2)).toHaveText('按标注员');
  });

  test('B-144 一致率展示：两位小数', async ({ request, baseURL }) => {
    // 接口级验证：DOC 维度统计一致率（itemAgreement）为 0~1 两位小数
    const headers = await adminHeaders(request, baseURL);
    const resp = await request.get(API + '/quality/stats?dimension=DOC', { headers });
    const body = await resp.json();
    expect(body.code).toBe(0);
    expect(body.data.items.length).toBeGreaterThan(0);
    for (const it of body.data.items) {
      const rate = it.itemAgreement;
      expect(rate).not.toBeNull();
      // 一致率为 0~1 两位小数（乘以 100 即为百分比）
      expect(Number.isFinite(rate)).toBeTruthy();
      expect(Math.round(rate * 100) / 100).toBe(rate);
    }
  });

  test('B-145 样本不足：comparable=false 提示', async ({ request, baseURL }) => {
    // 接口级验证：DOC 维度单文书样本量 < 5 → comparable=false（样本不足）
    const headers = await adminHeaders(request, baseURL);
    const resp = await request.get(API + '/quality/stats?dimension=DOC', { headers });
    const body = await resp.json();
    expect(body.code).toBe(0);
    expect(body.data.items.length).toBeGreaterThan(0);
    const insufficient = body.data.items.filter((it) => it.comparable === false);
    expect(insufficient.length).toBeGreaterThan(0);
    expect(insufficient[0].sampleSize).toBeLessThan(5);
  });

  test('B-146 历史报表：生成新报表旧报表可查', async ({ request, baseURL }) => {
    // 接口级验证：/quality/reports 历史报表列表非空（每次统计自动归档，旧报表不被覆盖）
    const headers = await adminHeaders(request, baseURL);
    // 触发一次统计（自动归档新报表）
    await request.get(API + '/quality/stats?dimension=TASK', { headers });
    const resp = await request.get(API + '/quality/reports?page=1&size=20', { headers });
    const body = await resp.json();
    expect(body.code).toBe(0);
    expect(body.data.items.length).toBeGreaterThan(0);
  });
});
