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

async function login(page, user, pass) {
  await page.goto('/login');
  await page.locator('input[name="loginName"]').fill(user);
  await page.locator('input[name="password"]').fill(pass);
  await page.locator('button.submit').click();
  await expect(page).not.toHaveURL(/\/login/);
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
    test.skip(); // 依赖 doc #103 首次进入的空草稿；version 为内部版本号，无 UI 直接展示
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/103?taskId=1');
  });

  test('B-069 切分保存', async ({ page }) => {
    test.skip(); // 依赖真实切分落盘并核对引号内分号保留边界
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/103?taskId=1');
  });

  test('B-070 引号内落刀拦截', async ({ page }) => {
    test.skip(); // 依赖精准落刀面板在引号内落刀，验证界面阻止或 400/3003
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/103?taskId=1');
  });

  test('B-071 同版本竞争', async ({ page }) => {
    test.skip(); // 依赖双窗口同版本并发保存，验证仅一次成功另一次版本冲突
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/103?taskId=1');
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
    test.skip(); // 依赖片段标注有效标签并保存刷新，文字片段一致
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-074 GM 缺二级暂存', async ({ page }) => {
    test.skip(); // 依赖选中 GM 不填二级标签，暂存允许但提交被阻止
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-075 命题草稿隔离', async ({ page }) => {
    test.skip(); // 依赖甲乙双账号分别保存，个人草稿相互隔离
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-076 命题提交', async ({ page }) => {
    test.skip(); // 依赖有效标签命题提交成功，进入只读
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });
});

test.describe('UC-09 论证关系标注', () => {
  test('B-077 关系建立', async ({ page }) => {
    test.skip(); // 依赖命题定稿后建立 S(P1,P3) 并保存刷新
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-078 关系成环拦截', async ({ page }) => {
    test.skip(); // 依赖建立反向 A(P3,P1) 触发成环硬阻断
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-079 关系调序判重', async ({ page }) => {
    test.skip(); // 依赖调序重复 I 集合触发判重拦截
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-103 命题锁定', async ({ page }) => {
    // 前置：doc 2 命题已定稿冻结，工作台进入关系轮，命题只读
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/2?taskId=1');
    await expect(page.locator('.wb-page')).toBeVisible();
    await expect(page.locator('.wb-page')).toContainText('关系轮');
  });

  test('B-104 端点文本一致', async ({ page }) => {
    test.skip(); // 依赖已建关系，核对 P1-P3 文本与原文一致
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });
});

test.describe('UC-10 实时论证图示', () => {
  test('B-080 论证图示加载', async ({ page }) => {
    test.skip(); // 依赖命题与关系数据，图示显示命题与边
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-081 图示缩放拖动', async ({ page }) => {
    test.skip(); // 依赖图示节点，缩放（放大/缩小/复位）与拖动画布正常响应
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-082 图示列表切换', async ({ page }) => {
    test.skip(); // 依赖图示节点，切列表视图再返回图示，状态一致
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-083 导出 SVG', async ({ page }) => {
    test.skip(); // 依赖图示节点，导出 SVG 独立打开文字箭头可辨
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-084 删除关系同步', async ({ page }) => {
    test.skip(); // 依赖已建关系，删除后图与列表同步更新
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });

  test('B-101 图示颜色方向', async ({ page }) => {
    test.skip(); // 依赖图示节点与有向边，文字箭头颜色方向可辨
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/102?taskId=1');
  });
});

test.describe('UC-11 提交与撤回', () => {
  test('B-085 提交后只读', async ({ page }) => {
    test.skip(); // 依赖甲提交后重载，进入只读视图（显示「撤回提交」入口）
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-086 提交后撤回', async ({ page }) => {
    test.skip(); // 依赖裁定开始前撤回，恢复可编辑状态
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-087 重新提交新 ID', async ({ page }) => {
    test.skip(); // 依赖撤回后重新提交，产生新提交记录 ID
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-088 他人撤回拦截', async ({ page }) => {
    test.skip(); // 依赖乙登录尝试撤回甲的提交记录，应被拦截
    await login(page, 'annotator2', 'annotator2pass');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-089 过期版本提交', async ({ page }) => {
    test.skip(); // 依赖过期版本提交触发 400/3001 版本冲突拦截
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });

  test('B-090 裁定后禁止撤回', async ({ page }) => {
    test.skip(); // 依赖已有裁定，不再显示「撤回提交」入口
    await login(page, 'annotator', 'annotator123');
    await page.goto('/workbench/documents/101?taskId=1');
  });
});

test.describe('UC-12 待裁定清单与冻结', () => {
  test('B-091 待裁定清单', async ({ page }) => {
    // 前置：doc 3/4（进行中态 + 冲突态）已提交命题轮，待裁定清单展示 2 条
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    await expect(page.locator('.queue-page')).toBeVisible();
    await expect(page.getByText('待裁定清单', { exact: false })).toBeVisible();
    // 「待裁定清单」表格（含「提交进度」列头）有 doc 3 与 doc 4 两行
    const queueTable = page.locator('.queue-table').filter({ has: page.getByRole('columnheader', { name: '提交进度' }) });
    await expect(queueTable.locator('tbody tr')).toHaveCount(2);
  });

  test('B-092 撤回移出清单', async ({ page }) => {
    test.skip(); // 依赖甲撤回后该轮移出待裁定清单
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });

  test('B-093 两人提交显示', async ({ page }) => {
    // 前置：doc 3/4 甲乙均已提交，待裁定清单提交进度显示 2/2
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
    await expect(page.locator('.queue-page')).toBeVisible();
    // 定位「待裁定清单」表格（含「提交进度」列）里的进度徽标
    const queueTable = page.locator('.queue-table').filter({ has: page.getByRole('columnheader', { name: '提交进度' }) });
    const progressPill = queueTable.locator('.progress-pill').first();
    await expect(progressPill).toHaveText('2 / 2');
    await expect(progressPill).toHaveClass(/progress-pill--ready/);
  });

  test('B-094 无分歧定稿', async ({ page }) => {
    test.skip(); // 依赖无分歧显式确认，命题定稿
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });

  test('B-095 越权数据隔离', async ({ page }) => {
    // 真实断言：seed 无「丙」标注员账号，以非标注员角色（teacher）验证越权路由拦截；
    // 第三方标注员的数据隔离需补账号后实机放开。
    await login(page, 'teacher', 'teacher123');
    await page.goto('/workbench/documents/103?taskId=1');
    // 越权访问被拦回首页（而非跳转 ?denied=1）
    await expect(page).toHaveURL(/\/$/);
  });

  test('B-096 部分提交禁冻结', async ({ page }) => {
    test.skip(); // 依赖部分提交（1/2）时冻结被阻止
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });

  test('B-097 冻结移出清单', async ({ page }) => {
    test.skip(); // 依赖最终冻结后文书移出待裁定清单
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });

  test('B-098 命题轮移出', async ({ page }) => {
    test.skip(); // 依赖命题定稿后仅剩关系轮
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });

  test('B-099 关系轮提交', async ({ page }) => {
    test.skip(); // 依赖甲乙关系轮提交后关系轮进入清单
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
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
    test.skip(); // 依赖切换关系轮后只显示第 2 轮提交
    await login(page, 'adjudicator', 'adjudicator123');
    await page.goto('/adjudication');
  });
});
