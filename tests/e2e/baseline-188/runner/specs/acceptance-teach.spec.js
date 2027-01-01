// @ts-check
// UC-19~24 浏览器验收流程（D 域，DLV-04 辅助）
// 依据：tests/e2e/teach-login.md 的正式验收记录表 + 各用例正常操作/预期
// 运行：npx playwright test specs/acceptance-teach.spec.js --project=edge
// 说明：真实登录 + 真实前端/后端（VITE_USE_MOCK=false）。依赖真实业务数据
//       （已固化样例、已发布练习、冻结文书等）的步骤用 test.skip 标注前置条件；
//       会污染库状态的操作（提交作答、撤回等）默认 skip，实机验收按需放开。
import { test, expect } from '@playwright/test';

async function login(page, user, pass) {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
  await expect(page).not.toHaveURL(/\/login/);
}

test.describe('UC-24 登录', () => {
  test('D-24-01 teacher 登录成功跳转默认首页', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    // 登录后路由守卫重定向到 home（/）
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByText('教师').first()).toBeVisible();
  });

  test('D-24-02 admin 兼任账号登录进入默认首页', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    // admin 兼任 ADMIN+ANNOTATOR，登录后落在 home，可再导航进管理端
    await expect(page).not.toHaveURL(/\/login/);
    await expect(page).toHaveURL(/\/$/);
  });

  test('D-24-03 登录后刷新保持登录态', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await expect(page).not.toHaveURL(/\/login/);
    await page.reload();
    await expect(page).not.toHaveURL(/\/login/);
  });
});

test.describe('UC-19 制作标准答案', () => {
  test('D-19-01 样例列表可达（教师）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples');
    await expect(page.getByRole('heading', { name: '标准答案样例' })).toBeVisible();
    await expect(page.getByRole('link', { name: '新建样例' })).toBeVisible();
  });

  test('D-19-02 新建样例-自编表单渲染与名称空校验', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await expect(page.locator('#sampleName')).toBeVisible();
    await expect(page.locator('#sourceType')).toBeVisible();
    await expect(page.getByRole('button', { name: '保存样例' })).toBeVisible();
    // 名称空：提交被前端拦截
    await page.getByRole('button', { name: '保存样例' }).click();
    await expect(page.getByText('样例名称不能为空')).toBeVisible();
  });

  test('D-19-03 样例详情固化状态回显（依赖 seed 样例 1）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/1');
    await expect(page.getByText('合同解除权行使示例')).toBeVisible();
    // 已固化样例置为只读，展示固化状态
    await expect(page.getByText(/SOLIDIFIED|已固化|只读/).first()).toBeVisible();
  });

  test('D-19-04 from-freeze 派生（依赖冻结文书）', async ({ page }) => {
    // 前置：DEF-001 已修复（/teach/frozen-documents 对齐契约），本机已插入冻结快照 seed（doc_id=1）
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/samples/new');
    await page.locator('#sourceType').selectOption('F');
    await expect(page.getByText(/共 \d+ 份已冻结文书/)).toBeVisible();
    // 来源文书下拉应能选到冻结文书 1（案号 1001 号）
    await page.locator('#frozenDoc').selectOption('1');
    await expect(page.getByText(/案号 \(2026\)京0105民初1001号/)).toBeVisible();
  });
});

test.describe('UC-20 发布练习', () => {
  test('D-20-01 练习列表可达 + 发布练习入口（教师）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises');
    await expect(page.getByRole('heading', { name: '练习管理' })).toBeVisible();
    await expect(page.getByRole('button', { name: '发布练习' })).toBeVisible();
  });

  test('D-20-02 练习详情展示材料（教师不泄露 explanation）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('合同解除权练习')).toBeVisible();
    await expect(page.getByText('练习材料')).toBeVisible();
    // 教师预览提示
    await expect(page.getByText(/教师预览/)).toBeVisible();
  });
});

test.describe('UC-21 作答练习', () => {
  test('D-21-01 学生看到发布给本人的练习', async ({ page }) => {
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises');
    await expect(page.getByRole('heading', { name: '我的练习' })).toBeVisible();
    // seed 练习 1 已发布，学生应能看到（是否发布给该学生取决于发布对象，宽松断言列表页可达）
    await expect(page.getByText('合同解除权练习').first()).toBeVisible();
  });

  test('D-21-02 学生作答区渲染（教师不可见作答区）', async ({ page }) => {
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('我的作答')).toBeVisible();
    await expect(page.getByRole('button', { name: '保存草稿' })).toBeVisible();
    await expect(page.getByRole('button', { name: '提交作答' })).toBeVisible();
  });

  test('D-21-03 学生保存草稿（已实测通过；有数据副作用，单跑）', async ({ page }) => {
    // 说明：保存草稿功能已实测通过（点「保存草稿」→ 断言「草稿已保存」，真实写库新建 attemptNo=2 DRAFT）。
    // 副作用：saveAnswerInternal 会在已提交后新建一条 DRAFT，成为「最新作答」，
    //         遮蔽已提交比对（findLatestAnswer 取最新轮次）→ 见 DEF-002。
    // 因此本用例与 D-22 数据互斥，默认 skip，实机验收单独跑并清理。
    test.skip();
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await page.getByRole('button', { name: '保存草稿' }).click();
    await expect(page.getByText('草稿已保存')).toBeVisible();
  });
});

test.describe('UC-22 查看比对结果', () => {
  test('D-22-01 学生提交后比对反馈区渲染（feedbackPolicy=F1）', async ({ page }) => {
    // seed：学生 5 已提交第 1 轮并生成比对（tch_comparison），练习 1 feedbackPolicy=F1 完整反馈
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
  });

  test('D-22-02 比对汇总与逐条结论内容（F1 完整反馈）', async ({ page }) => {
    // 预期（seed tch_comparison）：命题 OK×2 + LD×1 + MI×1；关系 RM×1
    // 注意：propCounts/relCounts 含 count=0 项（MU/RD/RR/RT/RX），前端仍渲染 chip，
    //       故不断言 chip 总数，只断言非零结论内容与汇总数字。
    await login(page, 'student', 'student123');
    await page.goto('/teach/exercises/1');
    await expect(page.getByText('比对反馈')).toBeVisible();
    // 汇总统计数字（命题结论=4，关系差异=1）
    const stats = page.locator('.stat-num');
    await expect(stats).toHaveCount(2);
    await expect(stats.first()).toHaveText('4'); // 命题结论
    await expect(stats.nth(1)).toHaveText('1'); // 关系差异
    // 非零结论 chips
    await expect(page.getByText('一致 2')).toBeVisible();
    await expect(page.getByText('漏标 1')).toBeVisible();
    await expect(page.getByText('标签不一致 1')).toBeVisible();
    await expect(page.getByText('关系缺失 1')).toBeVisible();
    // 逐条比对表格（F 策略含 explanation，5 条结论）
    await expect(page.locator('.table tbody tr')).toHaveCount(5);
  });
});

test.describe('UC-23 查看班级学情', () => {
  test('D-23-01 学情页表单渲染（教师）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/stats');
    await expect(page.getByRole('heading', { name: '班级学情' })).toBeVisible();
    await expect(page.locator('#classId')).toBeVisible();
    await expect(page.locator('#exerciseId')).toBeVisible();
  });

  test('D-23-02 跟进练习页表单渲染（教师）', async ({ page }) => {
    await login(page, 'teacher', 'teacher123');
    await page.goto('/teach/followup');
    await expect(page.getByRole('heading', { name: '跟进练习' })).toBeVisible();
    await expect(page.locator('#sourceExerciseId')).toBeVisible();
    await expect(page.locator('#weakPointType')).toBeVisible();
  });
});
