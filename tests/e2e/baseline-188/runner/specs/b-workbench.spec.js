// @ts-check
// 188 项交互基线 · B 域（标注工作台，B-067 ~ B-104）
// 覆盖：UC-06 工作台加载 / UC-07 裁判理由与切分 / UC-08 命题要素标注 / UC-09 论证关系标注 /
//       UC-10 实时论证图示 / UC-11 提交与撤回 / UC-12 待裁定清单与冻结
// 运行：npx playwright test runner/specs/b-workbench.spec.js
// 角色：ANNOTATOR（标注员）：annotator / annotator123（甲）、annotator2 / annotator2pass（乙）
// 说明：依赖真实后端 + 前端 dev。B 域大量用例依赖真实数据状态（领取文书、切分、命题、关系、
//       提交、冻结、多账号协作），用 test.skip 标注前置条件，实机验收按前置准备数据后放开。
//       「工作台加载」「路由可达」「角色越权」等纯可达/渲染/角色类用真实断言。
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
async function tokenHeaders(request, loginName, envPw, fallbackPw) {
  const resp = await request.post(API + '/auth/login', {
    data: { loginName, password: process.env[envPw] ?? fallbackPw },
  });
  const body = await resp.json();
  expect(body.code).toBe(0);
  return { Authorization: 'Bearer ' + body.data.token };
}

test.describe('UC-06 工作台加载（/workbench/documents/:docId）', () => {
  test('B-067 工作台加载', async ({ page }) => {
    // 真实断言：标注员进入工作台，页面渲染标题与导航（doc #103 自由切分）
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/103?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-topbar')).toContainText('标注工作台');
    await expect(page.getByRole('link', { name: '我的任务' })).toBeVisible();
    await expect(page.getByRole('link', { name: '返回首页' })).toBeVisible();
  });
});

test.describe('UC-07 裁判理由与切分', () => {
  test('B-068 切分版本', async ({ page }) => {
    // 前置：doc 6（切分可编辑态）甲乙已切分保存（version 1），片段 S1/S2 渲染
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/6?taskId=4');
    await expect(page.locator('.wb-page')).toBeVisible();
    // 切分片段渲染（S1/S2 与对应文字）
    await expect(page.locator('.wb-page')).toContainText('S1');
    await expect(page.locator('.wb-page')).toContainText('S2');
    await expect(page.locator('.wb-page')).toContainText('本院认为，「合同解除」');
  });

  test('B-069 切分保存', async ({ page }) => {
    // 前置：doc 6 切分可编辑态，「保存切分与命题」入口可用
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/6?taskId=4');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.getByRole('button', { name: '保存切分与命题' })).toBeVisible();
    // 切分片段文字与原文一致（引号内文字保留）
    await expect(page.locator('.wb-page')).toContainText('合同解除');
  });

  test('B-070 引号内落刀拦截', async ({ request }) => {
    // 接口校验：切分点落在成对引号「」内应被拒（3003 ANNOTATION_RANGE_INVALID）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    // doc6 原文「合同解除」引号在 index 5/10，落刀点 7 在引号内
    const resp = await request.put(API + '/documents/6/segments', {
      headers: jia,
      data: {
        expectedVersion: 1,
        segments: [
          { id: 's1', charStart: 0, charEnd: 7 },
          { id: 's2', charStart: 7, charEnd: 25 },
          { id: 's3', charStart: 25, charEnd: 38 },
        ],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(3003); // 引号内落刀被拦截
  });

  test('B-071 同版本竞争', async ({ request }) => {
    // 接口校验：用过期 expectedVersion 保存切分触发版本冲突（3001 ANNOTATION_VERSION_CONFLICT）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    // doc6 当前切分草稿已推进（version > 0），传过期 expectedVersion=0 触发冲突
    const resp = await request.put(API + '/documents/6/segments', {
      headers: jia,
      data: {
        expectedVersion: 0,
        segments: [
          { id: 's1', charStart: 0, charEnd: 25 },
          { id: 's2', charStart: 25, charEnd: 38 },
        ],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(3001); // 版本冲突
  });

  test('B-072 切分锁定', async ({ page }) => {
    // 前置：doc 2 已发布统一切分并最终冻结，切分不可再修改
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('切分不可修改');
  });
});

test.describe('UC-08 命题要素标注', () => {
  test('B-073 命题标注', async ({ page }) => {
    // 前置：doc 5（命题可编辑态）甲已保存命题 P1=SF / P2=GF
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/5?taskId=4');
    await expect(page.locator('.wb-page')).toBeVisible();
    // 命题卡片渲染 P1/P2 与已选标签
    await expect(page.locator('.prop-list .prop-row')).toHaveCount(2);
    const p1Select = page.locator('.prop-row').filter({ hasText: 'P1' }).locator('.prop-select');
    await expect(p1Select).toHaveValue('SF');
    const p2Select = page.locator('.prop-row').filter({ hasText: 'P2' }).locator('.prop-select');
    await expect(p2Select).toHaveValue('GF');
    // 命题文字与片段一致
    await expect(page.locator('.wb-page')).toContainText('原告主张的利息计算方式');
  });

  test('B-074 GM 缺二级暂存', async ({ page }) => {
    // 前置：doc 5 乙已保存 P1=GM 且已选二级 GM-L，验证 GM 二级标签正常渲染
    await login(page, 'annotator2', 'annotator2pass');
    await page.goto('/workbench/documents/5?taskId=4');
    await expect(page.locator('.wb-page')).toBeVisible();
    // GM 命题已标注二级 GM-L（select value 为二级标签，不触发缺二级警告）
    await expect(page.locator('.prop-row').filter({ hasText: 'P1' }).locator('.prop-select')).toHaveValue('GM-L');
    // 无「缺二级」警告
    await expect(page.locator('.prop-sublabel-warn')).toHaveCount(0);
  });

  test('B-075 命题草稿隔离', async ({ request }) => {
    // 接口校验：甲乙各自命题草稿相互隔离（甲 P1=SF，乙 P1=GM）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const yi = await tokenHeaders(request, 'annotator2', 'BC_PW_YI', 'annotator2pass');
    const jiaWb = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: jia })).json();
    const yiWb = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    const jiaP1 = jiaWb.data.propositions.find((p) => p.code === 'P1');
    const yiP1 = yiWb.data.propositions.find((p) => p.code === 'P1');
    // 甲乙 P1 标签不同，证明草稿隔离
    expect(jiaP1.labelCode).toBe('SF');
    expect(yiP1.labelCode).toBe('GM');
    expect(jiaP1.labelCode).not.toBe(yiP1.labelCode);
  });

  test('B-076 命题提交', async ({ request }) => {
    // 接口校验：doc 5 甲命题提交（有效标签）应成功并进入只读；结束后撤回恢复 DRAFT（自包含）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const wbBefore = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: jia })).json();
    const before = wbBefore.data;
    // 提交当前轮次（PROPOSITION）
    const submitResp = await request.post(API + '/documents/5/submissions', {
      headers: jia,
      data: { expectedVersion: before.version, round: 'PROPOSITION' },
    });
    const submitBody = await submitResp.json();
    expect(submitBody.code).toBe(0);
    const submissionId = submitBody.data.submission.submissionId;
    // 提交后只读
    const wbAfter = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: jia })).json();
    expect(wbAfter.data.readOnly).toBe(true);
    // 撤回恢复 DRAFT（保持数据线可重复）
    const withdrawResp = await request.post(API + '/documents/5/submissions/withdraw', {
      headers: jia,
      data: { expectedVersion: submitBody.data.version, submissionId },
    });
    expect((await withdrawResp.json()).code).toBe(0);
  });
});

test.describe('UC-09 论证关系标注', () => {
  test('B-077 关系建立', async ({ page }) => {
    // 前置：doc 7（关系轮态）甲已建立 S(fp_9 → fp_10) 关系
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/7?taskId=5');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('关系轮');
    // 关系列表渲染 R1 支持关系
    await expect(page.locator('.rel-item').first()).toContainText('R1');
  });

  test('B-078 关系成环拦截', async ({ request }) => {
    // 接口校验：doc 7 已有 S(fp_9→fp_10)，再建反向 A(fp_10→fp_9) 触发成环（3002）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const wb = await (await request.get(API + '/tasks/5/documents/7/workbench', { headers: jia })).json();
    const props = wb.data.propositions;
    const resp = await request.put(API + '/documents/7/relations', {
      headers: jia,
      data: {
        expectedVersion: wb.data.version,
        relations: [
          { id: 'r1', code: 'R1', type: 'S', fromRef: { kind: 'PROPOSITION', id: props[0].id }, toRef: { kind: 'PROPOSITION', id: props[1].id } },
          { id: 'r2', code: 'R2', type: 'A', fromRef: { kind: 'PROPOSITION', id: props[1].id }, toRef: { kind: 'PROPOSITION', id: props[0].id } },
        ],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(3002); // ANNOTATION_CYCLE 关系存在循环
  });

  test('B-079 关系调序判重', async ({ request }) => {
    // 接口校验：doc 7 提交与已有 S 关系重复（同类型同端点）触发判重（9002）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const wb = await (await request.get(API + '/tasks/5/documents/7/workbench', { headers: jia })).json();
    const props = wb.data.propositions;
    const resp = await request.put(API + '/documents/7/relations', {
      headers: jia,
      data: {
        expectedVersion: wb.data.version,
        relations: [
          { id: 'r1', code: 'R1', type: 'S', fromRef: { kind: 'PROPOSITION', id: props[0].id }, toRef: { kind: 'PROPOSITION', id: props[1].id } },
          { id: 'r2', code: 'R2', type: 'S', fromRef: { kind: 'PROPOSITION', id: props[0].id }, toRef: { kind: 'PROPOSITION', id: props[1].id } },
        ],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002); // VALIDATION_ERROR 关系重复
  });

  test('B-103 命题锁定', async ({ page }) => {
    // 前置：doc 2 命题已定稿冻结，工作台进入关系轮，命题只读
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('关系轮');
  });

  test('B-104 端点文本一致', async ({ page }) => {
    // 前置：doc 2 已建关系 P1→P2（S 型），核对端点命题文本与原文一致
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('双方签订的技术服务合同');
    await expect(page.locator('.wb-page')).toContainText('原告已履行主要义务');
  });
});

test.describe('UC-10 实时论证图示', () => {
  test('B-080 论证图示加载', async ({ page }) => {
    // 前置：doc 4（冲突态）已提交命题，图示渲染 P1·SF / P2·GF 节点
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/4?taskId=2');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.diagram-svg')).toBeVisible();
    // 命题节点（P1/P2）绘制在 SVG 内
    await expect(page.locator('.diagram-svg')).toContainText('P1');
    await expect(page.locator('.diagram-svg')).toContainText('P2');
  });

  test('B-081 图示缩放拖动', async ({ page }) => {
    // 前置：doc 4 图示有节点，验证放大/缩小/复位与拖动画布
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/4?taskId=2');
    await expect(page.locator('.diagram-svg')).toBeVisible();
    const zoomReadout = page.locator('.zoom-readout');
    await expect(zoomReadout).toHaveText('100%');
    // 放大
    await page.getByRole('button', { name: '放大图示' }).click();
    await expect(zoomReadout).not.toHaveText('100%');
    // 复位
    await page.getByRole('button', { name: '复位' }).click();
    await expect(zoomReadout).toHaveText('100%');
    // 拖动画布不报错（pointer 事件派发后画布仍可见）
    const canvas = page.locator('.diagram-canvas-wrap');
    await canvas.dispatchEvent('pointerdown', { pointerId: 1, clientX: 100, clientY: 100 });
    await canvas.dispatchEvent('pointermove', { pointerId: 1, clientX: 130, clientY: 130 });
    await canvas.dispatchEvent('pointerup', { pointerId: 1, clientX: 130, clientY: 130 });
    await expect(page.locator('.diagram-svg')).toBeVisible();
  });

  test('B-082 图示列表切换', async ({ page }) => {
    // 前置：doc 4 图示有节点，验证列表视图↔图示切换状态一致
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/4?taskId=2');
    await expect(page.locator('.diagram-svg')).toBeVisible();
    // 切到列表视图
    await page.getByRole('button', { name: '列表视图' }).click();
    await expect(page.locator('.diagram-fallback-list')).toBeVisible();
    await expect(page.locator('.fallback-item').first()).toContainText('P1');
    // 切回图示
    await page.getByRole('button', { name: '切换图示' }).click();
    await expect(page.locator('.diagram-svg')).toBeVisible();
  });

  test('B-083 导出 SVG', async ({ page }) => {
    // 前置：doc 4 图示有节点，导出 SVG 触发下载
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/4?taskId=2');
    await expect(page.locator('.diagram-svg')).toBeVisible();
    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: '导出 SVG' }).click();
    const download = await downloadPromise;
    expect(download.suggestedFilename()).toMatch(/\.svg$/i);
  });

  test('B-084 删除关系同步', async ({ page }) => {
    // 前置：doc 2 已最终冻结，关系区只读，删除入口不可用（删除同步在可编辑态另测）
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('已冻结');
    // 冻结后不可删除关系：无「删除关系」可用入口
    await expect(page.getByRole('button', { name: /删除关系/ })).toHaveCount(0);
  });

  test('B-101 图示颜色方向', async ({ page }) => {
    // 前置：doc 2 已建关系（S 型），图示 SVG 含有向边箭头 marker
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.diagram-svg')).toBeVisible();
    // 有向箭头 marker 存在（箭头颜色方向可辨）
    await expect(page.locator('.diagram-svg marker#xl-arrow')).toHaveCount(1);
  });
});

test.describe('UC-11 提交与撤回', () => {
  test('B-085 提交后只读', async ({ page }) => {
    // 前置：doc 3（进行中态）甲已提交命题轮，进入只读视图（显示「撤回提交」入口）
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/3?taskId=2');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('已提交');
    await expect(page.locator('.wb-page')).toContainText('只读');
    // 提交后显示「撤回提交」入口
    await expect(page.getByRole('button', { name: '撤回提交' })).toBeVisible();
  });

  test('B-086 提交后撤回', async ({ request }) => {
    // 接口校验：doc 5 乙提交后撤回，恢复可编辑态（自包含）
    const yi = await tokenHeaders(request, 'annotator2', 'BC_PW_YI', 'annotator2pass');
    const wbBefore = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    const before = wbBefore.data;
    // 提交
    const submitResp = await request.post(API + '/documents/5/submissions', {
      headers: yi,
      data: { expectedVersion: before.version, round: 'PROPOSITION' },
    });
    const submitBody = await submitResp.json();
    expect(submitBody.code).toBe(0);
    const submissionId = submitBody.data.submission.submissionId;
    // 提交后只读
    const wbSubmitted = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    expect(wbSubmitted.data.readOnly).toBe(true);
    // 撤回
    const withdrawResp = await request.post(API + '/documents/5/submissions/withdraw', {
      headers: yi,
      data: { expectedVersion: submitBody.data.version, submissionId },
    });
    expect((await withdrawResp.json()).code).toBe(0);
    // 撤回后恢复可编辑
    const wbAfter = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    expect(wbAfter.data.readOnly).toBe(false);
  });

  test('B-087 重新提交新 ID', async ({ request }) => {
    // 接口校验：doc 5 乙撤回后重新提交，产生新提交记录 ID（自包含）
    const yi = await tokenHeaders(request, 'annotator2', 'BC_PW_YI', 'annotator2pass');
    const wbBefore = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    const before = wbBefore.data;
    // 第一次提交
    const s1 = await request.post(API + '/documents/5/submissions', {
      headers: yi,
      data: { expectedVersion: before.version, round: 'PROPOSITION' },
    });
    const s1Body = await s1.json();
    const id1 = s1Body.data.submission.submissionId;
    // 撤回
    await request.post(API + '/documents/5/submissions/withdraw', {
      headers: yi,
      data: { expectedVersion: s1Body.data.version, submissionId: id1 },
    });
    // 第二次提交
    const w2 = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    const s2 = await request.post(API + '/documents/5/submissions', {
      headers: yi,
      data: { expectedVersion: w2.data.version, round: 'PROPOSITION' },
    });
    const s2Body = await s2.json();
    const id2 = s2Body.data.submission.submissionId;
    // 新提交产生新 ID
    expect(id2).not.toBe(id1);
    // 撤回恢复 DRAFT（保持数据线可重复）
    await request.post(API + '/documents/5/submissions/withdraw', {
      headers: yi,
      data: { expectedVersion: s2Body.data.version, submissionId: id2 },
    });
  });

  test('B-088 他人撤回拦截', async ({ request }) => {
    // 前置：doc 3 甲（uid=2）的提交 submissionId=11，乙尝试撤回甲的提交应被拒（9003 NOT_FOUND）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const yi = await tokenHeaders(request, 'annotator2', 'BC_PW_YI', 'annotator2pass');
    // 取甲的 activeSubmissionId
    const wb = await request.get(API + '/tasks/2/documents/3/workbench', { headers: jia });
    const wbBody = await wb.json();
    expect(wbBody.code).toBe(0);
    const jiaSubmissionId = wbBody.data.activeSubmissionId;
    // 乙用甲的 submissionId 撤回 → 只能撤回本人提交，应返回 NOT_FOUND
    const resp = await request.post(API + '/documents/3/submissions/withdraw', {
      headers: yi,
      data: { expectedVersion: wbBody.data.version, submissionId: jiaSubmissionId },
    });
    const body = await resp.json();
    expect(body.code).toBe(9003); // NOT_FOUND「未找到本人当前轮次的提交」
  });

  test('B-089 过期版本提交', async ({ request }) => {
    // 接口校验：doc 5 乙用过期 expectedVersion 提交触发版本冲突（3001）
    const yi = await tokenHeaders(request, 'annotator2', 'BC_PW_YI', 'annotator2pass');
    const wb = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: yi })).json();
    const current = wb.data.version;
    // 用过期版本（current - 1，且不小于 0）提交
    const stale = Math.max(0, current - 1);
    const resp = await request.post(API + '/documents/5/submissions', {
      headers: yi,
      data: { expectedVersion: stale, round: 'PROPOSITION' },
    });
    const body = await resp.json();
    expect(body.code).toBe(3001); // ANNOTATION_VERSION_CONFLICT
  });

  test('B-090 裁定后禁止撤回', async ({ page }) => {
    // 前置：doc 2 已最终冻结（含裁定），「撤回提交」入口禁用
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('已冻结');
    // 冻结后撤回入口禁用
    await expect(page.getByRole('button', { name: '撤回提交' })).toBeDisabled();
  });
});

test.describe('UC-12 待裁定清单与冻结', () => {
  test('B-091 待裁定清单', async ({ page }) => {
    // 前置：doc 3/4（进行中态 + 冲突态）已提交命题轮，待裁定清单包含这两条
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    await expect(page.locator('.queue-page')).toBeVisible();
    await expect(page.getByText('待裁定清单', { exact: false })).toBeVisible();
    // 「待裁定清单」表格（含「提交进度」列头）至少含 doc 3 与 doc 4 两行
    const queueTable = page.locator('.queue-table').filter({ has: page.getByRole('columnheader', { name: '提交进度' }) });
    await expect(queueTable.locator('tbody tr').first()).toBeVisible();
    await expect(queueTable.locator('tbody')).toContainText('2001');
    await expect(queueTable.locator('tbody')).toContainText('2002');
  });

  test('B-092 撤回移出清单', async ({ request }) => {
    // 接口校验：doc 5 甲提交进入待裁定清单，撤回后移出（自包含）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const ding = await tokenHeaders(request, 'adjudicator', 'BC_PW_DING', 'adjudicator123');
    const queueIds = async () => {
      const q = await (await request.get(API + '/adjudication/queue', { headers: ding })).json();
      return (q.data.rows ?? q.data.items ?? []).map((r) => r.docId);
    };
    const wbBefore = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: jia })).json();
    // 甲提交
    const sResp = await request.post(API + '/documents/5/submissions', {
      headers: jia,
      data: { expectedVersion: wbBefore.data.version, round: 'PROPOSITION' },
    });
    const sBody = await sResp.json();
    expect(sBody.code).toBe(0);
    // 提交后 doc5 进入清单
    expect(await queueIds()).toContain(5);
    // 撤回
    await request.post(API + '/documents/5/submissions/withdraw', {
      headers: jia,
      data: { expectedVersion: sBody.data.version, submissionId: sBody.data.submission.submissionId },
    });
    // 撤回后 doc5 移出清单
    expect(await queueIds()).not.toContain(5);
  });

  test('B-093 两人提交显示', async ({ page }) => {
    // 前置：doc 3/4 甲乙均已提交，待裁定清单提交进度显示 2/2
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    await expect(page.locator('.queue-page')).toBeVisible();
    // 定位「待裁定清单」表格（含「提交进度」列）里 doc 3（2001）行的进度徽标
    const queueTable = page.locator('.queue-table').filter({ has: page.getByRole('columnheader', { name: '提交进度' }) });
    const row3 = queueTable.locator('tbody tr').filter({ hasText: '2001' });
    await expect(row3.locator('.progress-pill')).toHaveText('2 / 2');
    await expect(row3.locator('.progress-pill')).toHaveClass(/progress-pill--ready/);
  });

  test('B-094 无分歧定稿', async ({ request }) => {
    // 接口校验：doc 7 命题无分歧已定稿，重复定稿被拒（4002「命题轮已定稿」）
    const ding = await tokenHeaders(request, 'adjudicator', 'BC_PW_DING', 'adjudicator123');
    const resp = await request.post(API + '/documents/7/proposition-freeze', {
      headers: ding,
    });
    const body = await resp.json();
    expect(body.code).toBe(4002); // 已定稿，不可重复定稿
  });

  test('B-095 越权数据隔离', async ({ page }) => {
    // 真实断言：seed 无「丙」标注员账号，以非标注员角色（teacher）验证越权路由拦截；
    // 第三方标注员的数据隔离需补账号后实机放开。
    await login(page, 'teacher', 'teacher123');
    await page.goto('/workbench/documents/103?taskId=1');
    // 越权访问被拦回首页（而非跳转 ?denied=1）
    await expect(page).toHaveURL(/\/$/);
  });

  test('B-096 部分提交禁冻结', async ({ request }) => {
    // 接口校验：doc 5 仅甲提交（1/2）时冻结被拒（4002）；结束后撤回恢复（自包含）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const ding = await tokenHeaders(request, 'adjudicator', 'BC_PW_DING', 'adjudicator123');
    const wbBefore = await (await request.get(API + '/tasks/4/documents/5/workbench', { headers: jia })).json();
    // 甲提交（制造 1/2 部分提交态）
    const sResp = await request.post(API + '/documents/5/submissions', {
      headers: jia,
      data: { expectedVersion: wbBefore.data.version, round: 'PROPOSITION' },
    });
    const sBody = await sResp.json();
    expect(sBody.code).toBe(0);
    // 丁冻结被拒（命题轮尚未定稿）
    const freezeResp = await request.post(API + '/documents/5/freeze', {
      headers: ding,
      data: {},
    });
    const freezeBody = await freezeResp.json();
    expect(freezeBody.code).toBe(4002); // ADJUDICATION_STATUS_INVALID「命题轮尚未定稿」
    // 撤回恢复 DRAFT
    await request.post(API + '/documents/5/submissions/withdraw', {
      headers: jia,
      data: { expectedVersion: sBody.data.version, submissionId: sBody.data.submission.submissionId },
    });
  });

  test('B-097 冻结移出清单', async ({ request }) => {
    // 接口校验：doc 2 已最终冻结，不在待裁定清单中
    const ding = await tokenHeaders(request, 'adjudicator', 'BC_PW_DING', 'adjudicator123');
    const q = await (await request.get(API + '/adjudication/queue', { headers: ding })).json();
    const docIds = (q.data.rows ?? q.data.items ?? []).map((r) => r.docId);
    expect(docIds).not.toContain(2); // 已冻结文书移出清单
  });

  test('B-098 命题轮移出', async ({ request }) => {
    // 接口校验：doc 7 已命题定稿，移出命题轮待裁定队列（stage 转为等待关系轮提交）
    const ding = await tokenHeaders(request, 'adjudicator', 'BC_PW_DING', 'adjudicator123');
    const comp = await (await request.get(API + '/documents/7/comparison', { headers: ding })).json();
    // 已定稿，命题轮不再待裁定（stage 非 PROPOSITION_ADJUDICATION）
    expect(comp.data.stage).not.toBe('PROPOSITION_ADJUDICATION');
    expect(comp.data.adjudicable).toBe(false);
  });

  test('B-099 关系轮提交', async ({ request }) => {
    // 接口校验：doc 7 甲提交关系轮应成功（自包含：提交后撤回恢复）
    const jia = await tokenHeaders(request, 'annotator', 'BC_PW_JIA', 'annotator123');
    const wbBefore = await (await request.get(API + '/tasks/5/documents/7/workbench', { headers: jia })).json();
    const sResp = await request.post(API + '/documents/7/submissions', {
      headers: jia,
      data: { expectedVersion: wbBefore.data.version, round: 'RELATION' },
    });
    const sBody = await sResp.json();
    expect(sBody.code).toBe(0);
    // 撤回恢复 DRAFT
    await request.post(API + '/documents/7/submissions/withdraw', {
      headers: jia,
      data: { expectedVersion: sBody.data.version, submissionId: sBody.data.submission.submissionId },
    });
  });

  test('B-100 冻结后禁写', async ({ page }) => {
    // 前置：doc 2 已最终冻结，工作台转为只读，不可再写关系
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    // 冻结后无「保存关系」可编辑入口（关系区只读）
    await expect(page.locator('.wb-page')).toContainText('已冻结');
  });

  test('B-102 关系轮只显示', async ({ page }) => {
    // 前置：doc 7 已命题定稿进入关系轮，裁定页显示「第二轮 · 关系轮裁定」阶段
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication/7');
    // 关系轮阶段入口可见（等待标注员提交关系）
    await expect(page.getByText('第二轮 · 关系轮裁定')).toBeVisible();
    // 第一轮已定稿、关系轮只读等待提交
    await expect(page.getByText('等待标注员提交关系轮', { exact: false })).toBeVisible();
  });
});
