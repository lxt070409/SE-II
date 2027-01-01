// @ts-check
// 188 项交互基线 · A 域（管理端）B-019 ~ B-066
// 覆盖：UC-01 任务管理、UC-02 文书导入与提取确认、UC-03 标签配置、
//       UC-04 人员分配与发布、UC-05 用户与班级、UC-06 我的任务
// 运行：npx playwright test runner/specs/a-admin.spec.js
// 说明：A 域均以 admin/admin123（ADMIN）登录，依赖真实后端 + 前端 dev。
//       依赖具体业务数据（已发布任务、已导入文书、已确认提取、已分配人员、
//       已冻结等）的用例用 test.skip 标注前置条件，实机验收按前置准备数据后放开；
//       页面可达 / 列表加载 / 表单渲染 / 前端必填校验类用真实断言。
import { test, expect } from '@playwright/test';

async function login(page, user, pass) {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
  await expect(page).not.toHaveURL(/\/login/);
}

test.describe('UC-01 任务管理（/admin/tasks、/admin/tasks/new）', () => {
  test('B-019 任务列表加载', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('任务号');
    await expect(page.getByRole('link', { name: '新建任务' })).toBeVisible();
  });

  test('B-020 任务列表筛选', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks');
    // 筛选工具栏（状态/案由/关键词 + 查询）渲染并可提交查询
    await expect(page.locator('.adm-toolbar')).toBeVisible();
    await page.locator('.adm-toolbar select').first().selectOption('ACTIVE');
    await page.getByPlaceholder('任务标题或编号').fill('买卖合同');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page.locator('.adm-table')).toBeVisible();
  });

  test('B-021 新建任务表单', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/new');
    await expect(page.getByLabel(/任务标题/)).toBeVisible();
    await expect(page.getByLabel(/案由/)).toBeVisible();
    await expect(page.getByLabel(/指南版本/)).toBeVisible();
    await expect(page.getByLabel(/计划开始时间/)).toBeVisible();
    await expect(page.getByLabel(/计划截止时间/)).toBeVisible();
    await expect(page.getByRole('button', { name: '保存草稿并进入配置' })).toBeVisible();
  });

  test('B-022 标题空校验', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/new');
    // required 校验：标题为空提交被浏览器拦截，停留原页
    await page.getByRole('button', { name: '保存草稿并进入配置' }).click();
    await expect(page).toHaveURL(/\/admin\/tasks\/new/);
  });

  test('B-023 案由空校验', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/new');
    await page.getByLabel(/任务标题/).fill('验收临时任务标题');
    // required 校验：案由为空提交被浏览器拦截
    await page.getByRole('button', { name: '保存草稿并进入配置' }).click();
    await expect(page).toHaveURL(/\/admin\/tasks\/new/);
  });

  test('B-024 时间非法校验', async ({ page }) => {
    test.skip(); // 前置：结束早于开始由后端 400 校验，前端无拦截；需真实提交产生草稿
  });

  test('B-025 创建草稿任务', async ({ page }) => {
    test.skip(); // 前置：依赖后端创建草稿并跳转详情（/admin/tasks/:taskId），会写入任务数据
  });
});

test.describe('UC-02 文书导入与提取确认（/admin/tasks/:id）', () => {
  test('B-026 任务详情页签', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/3'); // seed task3（DRAFT，零文书）
    await expect(page.locator('.adm-tabs')).toBeVisible();
    const tabs = page.locator('.adm-tab');
    await expect(tabs).toHaveCount(4); // 文书/标签/分配/发布
    await expect(tabs.nth(0)).toHaveText('文书与提取确认');
    await expect(tabs.nth(1)).toHaveText('标签配置');
    await expect(tabs.nth(2)).toHaveText('人员分配');
  });

  test('B-027 发布前置缺失提示', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/3'); // seed task3（DRAFT，零确认文书）
    await page.locator('.adm-tab', { hasText: '发布' }).click();
    // 缺文书/缺分配 → 列出缺失项
    await expect(page.locator('.issues-box')).toBeVisible();
    await expect(page.locator('.issues-box')).toContainText('发布前仍需完成');
  });

  test('B-028 发布任务', async ({ page }) => {
    test.skip(); // 前置：需四类配置齐备的草稿任务，发布后生成任务号状态 ACTIVE
  });

  test('B-029 任务号格式', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks');
    // seed task1 已发布，任务号 TASK-YYYYMMDD-nn
    await expect(page.locator('.adm-table')).toContainText(/TASK-\d{8}-\d{2}/);
  });

  test('B-030 发布后标签只读', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/1'); // seed task1（ACTIVE 已发布）
    await page.locator('.adm-tab', { hasText: '标签配置' }).click();
    await expect(page.locator('.adm-card').filter({ hasText: '标签配置（UC-03）' })).toContainText('已冻结（只读）');
    // 标签输入框禁用
    await expect(page.locator('.cell-input').first()).toBeDisabled();
  });

  test('B-031 导入文书-粘贴', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，进入文书页签粘贴正文生成 PARSED 记录
  });

  test('B-032 空白正文校验', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，验证空白正文 400/2021 EXTRACT_TEXT_EMPTY
  });

  test('B-033 重复文书校验', async ({ page }) => {
    test.skip(); // 前置：需已导入文书，验证重复导入 409/2016 DUPLICATE_DOCUMENT
  });

  test('B-034 确认提取范围', async ({ page }) => {
    test.skip(); // 前置：需已导入文书，确认后状态 CONFIRMED 并记录指纹
  });

  test('B-035 提取范围越界', async ({ page }) => {
    test.skip(); // 前置：需已导入文书并打开提取范围，验证 400/2006 EXTRACT_RANGE_INVALID
  });

  test('B-036 未确认禁止分配', async ({ page }) => {
    test.skip(); // 前置：需未确认文书，验证 400/2005 EXTRACT_NOT_CONFIRMED
  });

  test('B-037 文件上传', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，上传 TXT/DOCX/PDF 解析
  });

  test('B-038 不支持后缀', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，上传非法后缀验证 400/2014 UNSUPPORTED_FILE_TYPE
  });

  test('B-039 超大文件', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，上传超限文件验证 400/2015 FILE_TOO_LARGE
  });

  test('B-040 解析失败提示', async ({ page }) => {
    test.skip(); // 前置：需一份解析失败文书，验证状态 FAILED 提示
  });
});

test.describe('UC-03 标签配置（/admin/tasks/:id）', () => {
  test('B-041 默认标签展示', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/3'); // seed task3（DRAFT，含默认 16 标签）
    await page.locator('.adm-tab', { hasText: '标签配置' }).click();
    await expect(page.locator('.adm-table')).toBeVisible();
    // 16 条默认标签（表头 1 行 + 16 数据行）
    await expect(page.locator('.adm-table tbody tr')).toHaveCount(16);
  });

  test('B-042 标签指南版本选择', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，验证可修改显示名与排序
  });

  test('B-043 保存标签配置', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，保存后回显
  });

  test('B-044 标签非法校验', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，验证 400/2007 LABEL_CONFIG_INVALID
  });

  test('B-045 标签树规则', async ({ page }) => {
    test.skip(); // 前置：需草稿任务，验证 GM 缺二级拦截
  });
});

test.describe('UC-04 人员分配与发布（/admin/tasks/:id）', () => {
  test('B-046 分配标注员', async ({ page }) => {
    test.skip(); // 前置：需已确认文书，选 2-5 标注员 + 1 裁定人
  });

  test('B-047 分配人数越界', async ({ page }) => {
    test.skip(); // 前置：需已确认文书，验证 400/2008 ASSIGNMENT_INVALID
  });

  test('B-048 分配角色冲突', async ({ page }) => {
    test.skip(); // 前置：需已确认文书，验证 400/2008 拦截
  });

  test('B-049 调整分配', async ({ page }) => {
    test.skip(); // 前置：需已有生效分配，旧分配撤销新分配生效
  });

  test('B-050 发布后分配只读', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/tasks/1'); // seed task1（ACTIVE 已发布）
    await page.locator('.adm-tab', { hasText: '人员分配' }).click();
    await expect(page.locator('.adm-card').filter({ hasText: '当前生效分配' })).toBeVisible();
    // 发布后无「替换」调整入口
    await expect(page.getByRole('button', { name: '替换' })).toHaveCount(0);
  });
});

test.describe('UC-05 用户与班级（/admin/users、/admin/classes）', () => {
  test('B-051 用户列表', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/users');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('登录名');
    await expect(page.getByRole('button', { name: '新建用户' })).toBeVisible();
  });

  test('B-052 新建用户', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/users');
    await page.getByRole('button', { name: '新建用户' }).click();
    const dialog = page.getByRole('dialog', { name: '新建用户' });
    await expect(dialog).toBeVisible();
    const loginName = `u_${Date.now()}`;
    await dialog.getByLabel(/登录名/).fill(loginName);
    await dialog.getByLabel(/显示名/).fill('验收临时用户');
    await dialog.getByLabel(/初始口令/).fill('pass123456');
    await dialog.locator('.role-fieldset input[type="checkbox"]').first().check();
    await dialog.getByRole('button', { name: '创建用户' }).click();
    await expect(dialog).toBeHidden();
  });

  test('B-053 登录名重复', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/users');
    await page.getByRole('button', { name: '新建用户' }).click();
    const dialog = page.getByRole('dialog', { name: '新建用户' });
    await expect(dialog).toBeVisible();
    await dialog.getByLabel(/登录名/).fill('admin'); // seed 已存在 admin
    await dialog.getByLabel(/显示名/).fill('重复登录名测试');
    await dialog.locator('.role-fieldset input[type="checkbox"]').first().check();
    await dialog.getByRole('button', { name: '创建用户' }).click();
    // 后端 409/2011 DUPLICATE_LOGIN_NAME → 表单内报错
    await expect(dialog.locator('.adm-error')).toBeVisible();
    await expect(dialog.locator('.adm-error')).toContainText('登录名已存在');
  });

  test('B-054 角色非法', async ({ page }) => {
    test.skip(); // 前置：需构造非法角色码，验证 400/2017 ROLE_INVALID
  });

  test('B-055 停用用户', async ({ page }) => {
    test.skip(); // 前置：需存在可停用的非本人账号，停用后不可登录
  });

  test('B-056 恢复启用', async ({ page }) => {
    test.skip(); // 前置：需存在已停用账号，恢复后状态启用
  });

  test('B-057 停用自己', async ({ page }) => {
    test.skip(); // 前置：需对当前登录账号触发停用，验证 403/1002 拦截
  });

  test('B-058 班级列表', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/classes');
    await expect(page.locator('.adm-table')).toBeVisible();
    await expect(page.locator('.adm-table')).toContainText('班级名称');
    await expect(page.getByRole('button', { name: '新建班级' })).toBeVisible();
  });

  test('B-059 新建班级', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/classes');
    await page.getByRole('button', { name: '新建班级' }).click();
    const dialog = page.getByRole('dialog', { name: '新建班级' });
    await expect(dialog).toBeVisible();
    const className = `验收班级_${Date.now()}`;
    await dialog.getByLabel(/班级名称/).fill(className);
    // 负责教师默认选中第一个 TEACHER（seed teacher 启用）
    await dialog.getByRole('button', { name: '创建班级' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.locator('.adm-table')).toContainText(className);
  });

  test('B-060 教师非法', async ({ page }) => {
    test.skip(); // 前置：需构造非法负责教师，验证 400/2022 CLASS_TEACHER_INVALID
  });

  test('B-061 管理成员', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/admin/classes');
    // seed 班级 1 存在，点「管理成员」进入成员列表
    await page.getByRole('button', { name: '管理成员' }).first().click();
    await expect(page.locator('.adm-card-head')).toContainText('成员管理');
    // 成员表（含「学生 ID」表头）
    await expect(page.getByRole('table').filter({ hasText: '学生 ID' })).toBeVisible();
  });

  test('B-062 成员角色非法', async ({ page }) => {
    test.skip(); // 前置：需构造非 STUDENT 成员，验证 400/2023 拦截
  });
});

test.describe('UC-06 我的任务（/my-tasks）', () => {
  test('B-063 我的任务列表', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/my-tasks');
    await expect(page.getByRole('heading', { name: /我参与的任务/ })).toBeVisible();
    await expect(page.locator('.adm-table').first()).toBeVisible();
  });

  test('B-064 查看我的文书', async ({ page }) => {
    await login(page, 'admin', 'admin123');
    await page.goto('/my-tasks');
    await expect(page.getByRole('heading', { name: /我的文书/ })).toBeVisible();
    await expect(page.locator('.adm-table').nth(1)).toBeVisible();
  });

  test('B-065 领取文书', async ({ page }) => {
    test.skip(); // 前置：需分配给我本人的已确认文书，领取进入工作台
  });

  test('B-066 越权领取', async ({ page }) => {
    test.skip(); // 前置：需构造非本人文书领取场景，验证 403/1002 拦截
  });
});
