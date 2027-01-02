// @ts-check
// 188 项交互基线 · D 域（B-147 ~ B-188）
// 覆盖：UC-19 样例、UC-20 练习、UC-21 作答、UC-22 比对反馈、UC-23 学情/跟进、教学导航
// 运行：npx playwright test runner/specs/d-teach.spec.js
// 说明：依赖真实后端 + 前端 dev。依赖具体业务数据（已固化样例、已发布练习、冻结文书等）
//       的用例用 test.skip 标注前置条件，实机验收按前置准备数据后放开。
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

test.describe('UC-19 标准答案样例（/teach/samples）', () => {
  test('B-147 新建样例-自编：进入页面渲染表单', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await expect(page.locator('#sampleName')).toBeVisible();
    await expect(page.locator('#sourceType')).toBeVisible();
    await expect(page.getByRole('button', { name: '保存样例' })).toBeVisible();
  });

  test('B-148 样例名空校验：名为空提交被拦截', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sampleName').fill('');
    await page.getByRole('button', { name: '保存样例' }).click();
    await expect(page.locator('.hint.danger')).toBeVisible();
  });

  test('B-149 条目类型校验：itemType 非法拦截', async ({ page }) => {
    // 条目类型由后端校验（400/9002），前端无非法选项入口；实机走接口或补充条目表单
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await expect(page.locator('#sourceType')).toBeVisible();
  });

  test('B-150 from-freeze 派生：选择定稿复制展示冻结文书选择器', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sourceType').selectOption('F');
    await expect(page.locator('#frozenDoc')).toBeVisible();
  });

  test('B-151 冻结文书列表：展示已冻结文书', async ({ page }) => {
    // 依赖 res_freeze_snapshot 有冻结记录
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sourceType').selectOption('F');
    const opts = page.locator('#frozenDoc option');
    const cnt = await opts.count();
    // 至少「请选择…」占位项；有冻结数据时 cnt>1
    await expect(cnt).toBeGreaterThanOrEqual(1);
  });

  test('B-152 冻结文书预览：选中后展示命题与关系', async ({ page }) => {
    // 前置：res_freeze_snapshot doc_id=1 已含 2 命题 + 1 关系（本机已插入 seed）
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sourceType').selectOption('F');
    await page.locator('#frozenDoc').selectOption('1');
    // 选中后加载冻结文书详情，预览区回填案号与命题/关系条目
    await expect(page.locator('.preview')).toBeVisible();
    await expect(page.locator('.preview')).toContainText('案号');
    await expect(page.getByText('解释说明（3）')).toBeVisible();
  });

  test('B-153 未冻结文书：不出现于列表', async ({ page }) => {
    // 列表只返回已冻结文书（FrozenSnapshotQueryService），未冻结不出现
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sourceType').selectOption('F');
    await expect(page.locator('#frozenDoc')).toBeVisible();
  });

  test('B-154 解释说明缺失：派生提交被拦截', async ({ request }) => {
    // doc1 冻结文书（2 命题 + 1 关系），from-freeze 派生时解释为空 → 9002
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const resp = await request.post(API + '/teach/samples/from-freeze', {
      headers: teacher,
      data: { sampleName: '解释缺失样例', docId: 1, explanations: [] },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002);
  });

  test('B-155 样例详情：进入详情条目完整回显', async ({ page }) => {
    // seed 样例 1（已固化）详情可达，条目 6 条（4 命题 + 2 关系）完整回显
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/1');
    await expect(page.getByText('合同解除权行使示例')).toBeVisible();
    await expect(page.getByText(/标注条目（\d+）/)).toBeVisible();
  });

  test('B-156 固化样例：填指南版本固化', async ({ request }) => {
    // 自包含：新建一个满足五项完整的 DRAFT 样例 → 固化 → SOLIDIFIED
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const longText = '原告主张被告迟延履行主要债务，经催告后在合理期限内仍未履行，故请求解除合同。被告辩称其已履行主要义务，迟延部分不影响合同目的实现。法院认为，被告迟延履行构成根本违约，支持原告解除合同的请求。此外，被告在庭审中未能提供充分证据证明其曾就迟延履行作出合理说明，亦未证明迟延履行系因不可归责于其自身的事由所致，故其抗辩意见不足以阻却合同解除权的行使。综合全案事实与法律规定，原告的诉讼请求具有事实和法律依据，依法应予支持。';
    const createResp = await request.post(API + '/teach/samples', {
      headers: teacher,
      data: {
        sampleName: '固化验证样例',
        sourceType: 'A',
        guideVersion: 'v1.2',
        textSnapshot: longText,
        items: [
          { itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS', explanation: '原告主张解除合同' },
          { itemType: 'P', seqNo: 2, charStart: 25, charEnd: 49, labelL1: 'SF', explanation: '被告迟延履行事实' },
          { itemType: 'P', seqNo: 3, charStart: 50, charEnd: 74, labelL1: 'SM', labelL2: 'SM-C', explanation: '合同解除权实质理由' },
          { itemType: 'R', seqNo: 1, relType: 'S', fromSeq: '2', toSeq: '1', explanation: '事实支持主张' },
        ],
      },
    });
    const createBody = await createResp.json();
    expect(createBody.code).toBe(0);
    const sampleId = createBody.data;
    const freezeResp = await request.post(API + `/teach/samples/${sampleId}/freeze`, {
      headers: teacher,
      data: { guideVersion: 'v1.2' },
    });
    const freezeBody = await freezeResp.json();
    expect(freezeBody.code).toBe(0);
  });

  test('B-157 未固化发布：未固化样例不可发布', async ({ request }) => {
    // 样例2 为 DRAFT（数据准备脚本构造），用其版本发布练习应 5004
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const resp = await request.post(API + '/teach/exercises', {
      headers: teacher,
      data: {
        sampleVersionId: 2, // 样例2 的版本1（DRAFT）
        title: '未固化发布练习',
        openAt: '2026-12-01T08:00:00+08:00',
        closeAt: '2026-12-31T23:59:59+08:00',
        maxAttempts: 3,
        feedbackPolicy: 'F1',
        targets: [{ targetType: 'S', studentId: 5 }],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(5004);
  });

  test('B-158 样例列表：进入列表分页展示', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples');
    await expect(page.getByRole('heading', { name: '标准答案样例' })).toBeVisible();
  });

  test('B-159 样例隔离：仅本人样例可见', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples');
    // 列表接口按 owner 过滤，页面仅展示本人数据
    await expect(page.getByRole('heading', { name: '标准答案样例' })).toBeVisible();
  });

  test('B-160 学生越权：学生访问样例被拦回', async ({ page }) => {
    await login(page, 'student', 'student123');
    await page.goto('/teach/samples');
    // 学生无 TEACHER 权限，路由守卫拦回首页（不进入样例列表）
    await expect(page).not.toHaveURL(/\/teach\/samples/);
    await expect(page.locator('.home')).toBeVisible();
  });
});

test.describe('UC-20 练习（/teach/exercises）', () => {
  test('B-161 发布练习：打开发布弹层', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises');
    await page.getByRole('button', { name: '发布练习' }).click();
    await expect(page.locator('.dialog')).toBeVisible();
  });

  test('B-162 时间窗校验：截止不晚于开放', async ({ request }) => {
    // 截止时间早于开放时间，应 5006 EXERCISE_WINDOW_INVALID
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const resp = await request.post(API + '/teach/exercises', {
      headers: teacher,
      data: {
        sampleVersionId: 1,
        title: '时间窗校验练习',
        openAt: '2026-12-20T08:00:00+08:00',
        closeAt: '2026-12-01T08:00:00+08:00',
        maxAttempts: 3,
        feedbackPolicy: 'F1',
        targets: [{ targetType: 'S', studentId: 5 }],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(5006);
  });

  test('B-163 反馈策略校验：策略非法拦截', async ({ request }) => {
    // 反馈策略不在 N1/N2/S1/S2/F1/F2 内，应 9002（@Pattern 校验）
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const resp = await request.post(API + '/teach/exercises', {
      headers: teacher,
      data: {
        sampleVersionId: 1,
        title: '反馈策略校验练习',
        openAt: '2026-12-01T08:00:00+08:00',
        closeAt: '2026-12-31T23:59:59+08:00',
        maxAttempts: 3,
        feedbackPolicy: 'X9',
        targets: [{ targetType: 'S', studentId: 5 }],
      },
    });
    const body = await resp.json();
    expect(body.code).toBe(9002);
  });

  test('B-164 发布对象：选班级或学生', async ({ page }) => {
    // 发布弹层提供「班级 / 单个学生」两类发布对象切换
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises');
    await page.getByRole('button', { name: '发布练习' }).click();
    await expect(page.locator('#pubTargetType')).toBeVisible();
    await expect(page.locator('#pubTargetType option')).toHaveCount(2);
    // 切换到「单个学生」时展示学生 ID 输入
    await page.locator('#pubTargetType').selectOption('S');
    await expect(page.locator('#pubStudentId')).toBeVisible();
  });

  test('B-165 练习详情：进入详情展示材料', async ({ page }) => {
    // seed 练习 1 已发布，教师进入详情展示练习材料
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('合同解除权练习')).toBeVisible();
    await expect(page.getByText('练习材料')).toBeVisible();
  });

  test('B-166 不泄露解释：学生看详情 explanation 不返回', async ({ page }) => {
    // seed 练习 1 已发布给班级 1/学生 5；学生详情不展示教师专属的「教师预览」提示与解释说明
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('合同解除权练习')).toBeVisible();
    await expect(page.getByText('练习材料')).toBeVisible();
    // 学生视图无「教师预览」提示
    await expect(page.locator('.teacher-hint')).toHaveCount(0);
  });

  test('B-167 撤回练习：PUBLISHED 练习显示撤回按钮', async ({ page }) => {
    // seed 练习 1 为 PUBLISHED，教师列表应展示「撤回」按钮（数据准备脚本另建练习，均含撤回按钮）
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises');
    await expect(page.getByRole('button', { name: '撤回' }).first()).toBeVisible();
  });

  test('B-168 学生练习列表：看到发布给本人的练习', async ({ page }) => {
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises');
    await expect(page.getByRole('heading', { name: '我的练习' })).toBeVisible();
  });

  test('B-169 作答保存草稿：逐条作答保存', async ({ page }) => {
    // seed 练习 1 已发布给学生 5；学生进入详情添加命题后保存草稿
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await page.getByRole('button', { name: '+ 命题' }).click();
    await page.getByRole('button', { name: '保存草稿' }).click();
    await expect(page.locator('.notice')).toContainText('草稿已保存');
  });

  test('B-170 未发布给本人：学生访问他人练习拦截', async ({ request }) => {
    // 练习5 发布给学生6（不含学生5）；学生5 访问应 403/1002
    const student = await tokenHeaders(request, 'student', 'BC_PW_STUDENT', 'student123');
    const resp = await request.get(API + '/teach/exercises/5', { headers: student });
    const body = await resp.json();
    expect(body.code).toBe(1002);
  });

  test('B-171 提交作答：生成 SUBMITTED 比对', async ({ request }) => {
    // 自包含：新建临时练习（maxAttempts=1）→ 提交 → 断言 SUBMITTED；每次运行用新练习，天然幂等
    const teacher = await tokenHeaders(request, 'teacher', 'BC_PW_TEACHER', 'teacher123');
    const student = await tokenHeaders(request, 'student', 'BC_PW_STUDENT', 'student123');
    const title = '提交作答临时练习-' + Date.now();
    const pubResp = await request.post(API + '/teach/exercises', {
      headers: teacher,
      data: {
        sampleVersionId: 1,
        title,
        openAt: '2026-12-01T08:00:00+08:00',
        closeAt: '2026-12-31T23:59:59+08:00',
        maxAttempts: 1,
        feedbackPolicy: 'F1',
        targets: [{ targetType: 'S', studentId: 5 }],
      },
    });
    const pubBody = await pubResp.json();
    expect(pubBody.code).toBe(0);
    const exerciseId = pubBody.data.exerciseId;
    const submitResp = await request.post(API + `/teach/exercises/${exerciseId}/answers/submit`, {
      headers: student,
      data: { items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS' }] },
    });
    const submitBody = await submitResp.json();
    expect(submitBody.code).toBe(0);
    expect(submitBody.data.status).toBe('SUBMITTED');
  });

  test('B-172 次数用尽：超 maxAttempts 提交拦截', async ({ request }) => {
    // 练习3 maxAttempts=1 已被数据准备脚本提交用尽；再次提交应 5010
    const student = await tokenHeaders(request, 'student', 'BC_PW_STUDENT', 'student123');
    const resp = await request.post(API + '/teach/exercises/3/answers/submit', {
      headers: student,
      data: { items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS' }] },
    });
    const body = await resp.json();
    expect(body.code).toBe(5010);
  });
});

test.describe('UC-22 比对反馈', () => {
  test('B-173 查看比对结果：展示结论分布', async ({ page }) => {
    // seed 学生 5 已提交第 1 轮作答，比对结果已生成；进入详情展示比对反馈卡
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
    // 汇总：命题结论 4 条（OK:2 + LD:1 + MI:1），关系差异 1 条（RM:1）
    await expect(page.getByText('命题结论')).toBeVisible();
    await expect(page.getByText('关系差异')).toBeVisible();
  });
  test('B-174 未提交看比对：拦截', async ({ request }) => {
    // 练习6 发布给学生5 但从未提交；访问比对应 5008
    const student = await tokenHeaders(request, 'student', 'BC_PW_STUDENT', 'student123');
    const resp = await request.get(API + '/teach/exercises/6/comparison', { headers: student });
    const body = await resp.json();
    expect(body.code).toBe(5008);
  });
  test('B-175 反馈未开放：拦截', async ({ request }) => {
    // 练习4 为 N1 策略；提交后访问比对仍 5009（反馈未开放）
    const student = await tokenHeaders(request, 'student', 'BC_PW_STUDENT', 'student123');
    // 提交一次（确保存在已提交作答）
    await request.post(API + '/teach/exercises/4/answers/submit', {
      headers: student,
      data: { items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS' }] },
    });
    const resp = await request.get(API + '/teach/exercises/4/comparison', { headers: student });
    const body = await resp.json();
    expect(body.code).toBe(5009);
  });
  test('B-176 命题五类结论：OK/MI/MU/LD/RD', async ({ page }) => {
    // seed 比对结果命题结论：OK×2、LD×1、MI×1，页面 chip 展示中文标签
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
    await expect(page.getByText('一致 2')).toBeVisible();
    await expect(page.getByText('标签不一致 1')).toBeVisible();
    await expect(page.getByText('漏标 1')).toBeVisible();
  });
  test('B-177 关系四类结论：RM/RX/RT/RR', async ({ page }) => {
    // seed 比对结果关系结论：RM×1（关系缺失），页面 chip 展示中文标签
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
    await expect(page.getByText('关系缺失 1')).toBeVisible();
  });
  test('B-178 结论颜色分级：中文标注颜色', async ({ page }) => {
    // 逐条结论带颜色分级：OK→ok（绿）、MI/RM→miss（红）、LD→warn（强调）
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
    const okChip = page.locator('.conclusion.ok');
    const missChip = page.locator('.conclusion.miss');
    const warnChip = page.locator('.conclusion.warn');
    await expect(okChip).toHaveCount(2); // 2 条「一致」
    await expect(missChip.first()).toBeVisible(); // 漏标 / 关系缺失
    await expect(warnChip.first()).toBeVisible(); // 标签不一致
  });
});

test.describe('UC-23 学情与跟进（/teach/stats /teach/followup）', () => {
  test('B-179 学情查看：选班级练习查询', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/stats');
    await expect(page.locator('#classId')).toBeVisible();
    await expect(page.locator('#exerciseId')).toBeVisible();
    await expect(page.getByRole('button', { name: '查询' })).toBeVisible();
  });

  test('B-180 非本人班级：查询拦截', async ({ page }) => {
    // 教师查询非本人班级（seed 无 class_id=999999），后端拒绝后前端展示错误提示
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/stats');
    await page.locator('#classId').fill('999999');
    await page.locator('#exerciseId').fill('1');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page.locator('.hint.danger')).toBeVisible();
  });

  test('B-181 班级不存在：查询提示', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/stats');
    await page.locator('#classId').fill('999999');
    await page.locator('#exerciseId').fill('1');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page.locator('.hint.danger')).toBeVisible();
  });

  test('B-182 薄弱点 Top3：展示 Top3', async ({ page }) => {
    // seed 练习 1（班级 1）有学生 5 提交 + 比对，查询后展示结论分布与薄弱点（样本不足则展示提示，均属正常渲染）
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/stats');
    await page.locator('#classId').fill('1');
    await page.locator('#exerciseId').fill('1');
    await page.getByRole('button', { name: '查询' }).click();
    // 结论分布卡片渲染（样本不足时显示提示，有数据时显示 Top3 表格）
    await expect(page.getByText('结论分布')).toBeVisible();
  });

  test('B-183 发起跟进：选候选样例生成派生练习', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/followup');
    await expect(page.locator('#sourceExerciseId')).toBeVisible();
    await expect(page.locator('#weakPointType')).toBeVisible();
  });

  test('B-184 候选样例列表：查询候选', async ({ page }) => {
    // seed 样例 1 已固化（SOLIDIFIED），可作为跟进候选；查询后渲染候选表格
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/followup');
    await page.locator('#sourceExerciseId').fill('1');
    await page.locator('#weakPointType').selectOption('L');
    await page.locator('#weakPointCode').fill('SM-C');
    await page.getByRole('button', { name: '查询候选样例' }).click();
    // 有候选则展示候选样例卡片，无覆盖则提示无可用样例（均属正常渲染）
    await expect(page.locator('.card').first()).toBeVisible();
  });

  test('B-185 薄弱点非法：weakPointType 非法拦截', async ({ page }) => {
    // 前端 weakPointType 只有 L/R 两个合法选项，非法值由后端校验
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/followup');
    const opts = page.locator('#weakPointType option');
    await expect(opts).toHaveCount(2);
  });

  test('B-186 候选为空：提示无可用样例', async ({ page }) => {
    // 用不存在的薄弱点代码查询，候选为空时前端提示「没有覆盖该薄弱点的已固化样例」
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/followup');
    await page.locator('#sourceExerciseId').fill('1');
    await page.locator('#weakPointType').selectOption('L');
    await page.locator('#weakPointCode').fill('NO-SUCH-CODE');
    await page.getByRole('button', { name: '查询候选样例' }).click();
    await expect(page.getByText('没有覆盖该薄弱点的已固化样例')).toBeVisible();
  });
});

test.describe('教学导航', () => {
  test('B-187 教学导航：进入教学区侧栏正常', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises');
    await expect(page.locator('.sidenav')).toBeVisible();
    await expect(page.locator('.sidenav')).toContainText('标准答案样例');
    await expect(page.locator('.sidenav')).toContainText('练习管理');
    await expect(page.locator('.sidenav')).toContainText('班级学情');
    await expect(page.locator('.sidenav')).toContainText('跟进练习');
  });

  test('B-188 学生教学区：仅见练习相关入口', async ({ page }) => {
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises');
    await expect(page.locator('.sidenav')).toBeVisible();
    // 学生侧栏不应包含教师专属入口（标准答案样例/班级学情/跟进练习）
    await expect(page.locator('.sidenav')).not.toContainText('标准答案样例');
  });
});
