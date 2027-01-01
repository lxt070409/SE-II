import { checkArrows } from './annotation-arrows.js';
import { review } from './annotation-review.js';
import { graph } from './annotation-graph.js';
import { test, expect } from '@playwright/test';
import {
  add,
  removeLast,
  out,
  task,
  text,
  btn,
  click,
  pathOf,
  wb,
  mark,
  complete,
  signIn,
  api,
  action,
  claim,
  reload,
  submit,
  queue,
} from './annotation-helpers.js';

test.use({ trace: 'off', video: 'off', screenshot: 'off' });
test('标注工作台 B-067～104 双轮验收', async ({ browser, baseURL }) => {
  test.setTimeout(180000);
  test.skip(!task || !out, '需在一次性验收库建立 annotation-fixture.sql 数据');
  expect(new URL(baseURL).hostname).toMatch(/^(localhost|127\.0\.0\.1)$/);
  expect(test.info().project.use.channel).toBe('msedge');
  console.log('Edge', browser.version(), 'Task', task);
  // 四个独立的 Edge 会话。甲的第二个窗口在同一上下文内打开。
  const [a, b, j, c] = await Promise.all(
    ['annotator', 'annotator2', 'adjudicator', 'edge_judge_other'].map((u) => signIn(browser, baseURL, u)),
  );
  const start = await claim(a);
  const d = start.docId,
    doc = pathOf(d),
    get = (p) => api(p, wb(d));
  expect(start.version).toBe(0);
  expect(start.taskId).toBe(task);
  await expect(a.locator('h1')).toContainText('标注工作台');
  expect((await claim(b)).docId).toBe(d);
  await mark(a, 67, '甲乙从我的任务领取文书 ' + d + ' 并进入工作台');
  expect(start.propositions).toHaveLength(0);
  await mark(a, 68, '工作台 GET version=0，命题为空');
  const other = await a.context().newPage();
  other.setDefaultTimeout(6000);
  const second = await action(other, '/workbench', () => other.goto(a.url()));
  expect(second.version).toBe(0);
  for (const p of [a, b, other]) {
    const split = btn(p, '句号/分号首次切分');
    if (!(await split.isVisible())) await click(p, '展开精准落刀');
    await expect(p.locator('[aria-label^="偏移 6 处于引号"]')).toBeDisabled();
    await split.click();
    await expect(p.locator('.prop-text')).toHaveText(text);
  }
  const cuts = [
    { id: 'x', charStart: 0, charEnd: 6 },
    { id: 'y', charStart: 6, charEnd: 24 },
  ];
  await api(a, doc + '/segments', 'PUT', { expectedVersion: 0, segments: cuts }, 400, 3003);
  await mark(a, 70, '引号内偏移 6 按钮禁用，切分 PUT 400/3003');
  const save = '保存切分与命题';
  const results = await Promise.all(
    [a, other].map(async (p) => {
      const [r] = await Promise.all([p.waitForResponse((r) => r.url().endsWith('/segments')), click(p, save)]);
      return [r.status(), (await r.json()).code];
    }),
  );
  expect(results.slice().sort()).toEqual([
    [200, 0],
    [409, 3001],
  ]);
  const loser = results[0][0] === 200 ? other : a;
  await expect(loser.getByText(/版本冲突（3001）/)).toBeVisible();
  await expect(loser.locator('.prop-text')).toHaveText(text);
  await mark(loser, 71, '两个 v0 窗口同时保存，仅一次 200，另一次 409/3001，冲突窗口保留三段草稿');
  await expect.poll(async () => (await get(a)).version).toBe(2);
  if (loser === a) {
    await click(a, '放弃本地并刷新');
    await action(a, '/workbench', () => click(a, '确认放弃并刷新'));
  }
  await other.close();
  await action(b, '/propositions', () => click(b, save));
  for (const p of [a, b]) {
    const saved = await reload(p);
    expect(saved.segments.map((s) => [s.charStart, s.charEnd])).toEqual([
      [0, 10],
      [10, 16],
      [16, 24],
    ]);
    expect(saved.propositions.map((x) => x.text)).toEqual(text);
  }
  await mark(a, 69, '双方保存后重载区间 [0,10)、[10,16)、[16,24)，引号内分号保留');
  await j.goto('/adjudication/' + d);
  await j.locator('input[name=segmentation-candidate][value="2"]').check();
  await click(j, '发布统一切分');
  await action(j, '/segmentation', () => click(j, '确认发布'));
  for (const p of [a, b]) {
    const saved = await reload(p);
    expect(saved.uniformTextVersion).toBeTruthy();
    expect(saved.segments.map((s) => s.charEnd)).toEqual([10, 16, 24]);
    await expect(p.getByText(/统一切分锁定/).first()).toBeVisible();
    await expect(btn(p, '句号/分号首次切分').and(p.locator(':enabled'))).toHaveCount(0);
  }
  await mark(a, 72, '丁发布甲的候选，甲乙重载一致，切分锁定');
  // UC-08 命题草稿隔离、校验与重载。
  const labels = async (p, first) => {
    for (const [i, value] of [first, 'SF', 'GF'].entries())
      await p.locator('.prop-select').nth(i).selectOption(value);
    await action(p, '/propositions', () => click(p, '保存命题'));
  };
  await labels(a, 'GM');
  await labels(b, 'SF');
  const gm = await reload(a);
  expect(gm.propositions[0].labelCode).toBe('GM');
  expect((await reload(b)).propositions[0].labelCode).toBe('SF');
  await mark(b, 75, '双方重载后第一段分别为 GM、SF，互不覆盖');
  await click(a, '提交本轮');
  const invalid = await action(a, '/submissions', () => click(a, '保存并提交'), 400, 3004);
  expect(invalid.issues.length).toBeGreaterThan(0);
  await expect(a.getByText(/提交校验未通过/).first()).toBeVisible();
  await mark(a, 74, 'GM 缺二级允许保存，提交 400/3004，issues 定位命题');
  await labels(a, 'SF');
  const ann = await reload(a);
  expect(ann.propositions.map((x) => x.labelCode)).toEqual(['SF', 'SF', 'GF']);
  await expect(a.locator('.prop-text')).toHaveText(text);
  await mark(a, 73, 'SF、SF、GF 保存重载，三段文本完全相同');
  // UC-11、12 提交与撤回，按裁定者权限查看队列。
  const sid = await submit(a);
  expect(sid).toBeGreaterThan(0);
  await mark(a, 76, '命题提交成功，ID ' + sid);
  const readonly = await reload(a);
  expect(readonly.readOnly).toBe(true);
  expect(readonly.activeSubmissionId).toBe(sid);
  await expect(btn(a, '撤回提交')).toBeEnabled();
  await expect(a.locator('.prop-select').first()).toBeDisabled();
  await mark(a, 85, '重载只读，可撤回 ID ' + sid);
  await api(a, doc + '/submissions', 'POST', { round: 'PROPOSITION', expectedVersion: ann.version }, 409, 3001);
  await mark(a, 89, '过期提交返回 HTTP 409/3001，与契约一致');
  await queue(j, 1);
  await mark(j, 91, '按任务号和案号筛选，命题进度 1/2');
  await queue(c, 0);
  await mark(c, 95, '未分配的裁定者按同一条件查询为空');
  await api(
    b,
    doc + '/submissions/withdraw',
    'POST',
    { submissionId: sid, expectedVersion: (await get(b)).version },
    404,
    9003,
  );
  expect((await get(a)).activeSubmissionId).toBe(sid);
  await mark(b, 88, '乙撤回甲的提交被拒绝，甲的记录仍有效');
  await click(a, '撤回提交');
  await action(a, '/withdraw', () => click(a, '确认撤回'));
  await expect(a.locator('.prop-select').first()).toBeEnabled();
  await mark(a, 86, '甲撤回本人提交后恢复编辑');
  await queue(j, 0);
  await mark(j, 92, '撤回唯一提交后命题轮移出队列');
  const sid2 = await submit(a);
  expect(sid2).toBeGreaterThan(sid);
  await mark(a, 87, '重新提交生成新 ID ' + sid2 + '，原 ID ' + sid);
  await submit(b);
  await queue(j, 2);
  await mark(j, 93, '两人命题提交后进度 2/2');
  await j.getByRole('link', { name: '进入裁定', exact: true }).click();
  await click(j, '确认命题定稿并开启关系轮');
  const frozen = await action(j, '/proposition-freeze', () => click(j, '确认定稿并开启关系轮'));
  expect(frozen.propositionCount).toBe(3);
  await expect(j.getByText(/等待关系提交/).first()).toBeVisible();
  await mark(j, 94, '零分歧显式命题定稿，3 条命题，未最终冻结');
  await queue(j, 0);
  await mark(j, 98, '命题定稿后、关系提交前队列为空');
  // UC-09、10 定稿引用、关系约束与图示。
  const rel = await reload(a);
  expect(rel.round).toBe('RELATION');
  const relB = await reload(b);
  expect(relB.propositions.map((x) => x.id)).toEqual(rel.propositions.map((x) => x.id));
  for (const p of [a, b]) {
    await expect(p.locator('.prop-select:enabled')).toHaveCount(0);
    await expect(p.locator('.prop-text')).toHaveText(text);
    await expect(p.locator('.prop-code').filter({ hasText: /^P[123]$/ })).toHaveCount(3);
  }
  await mark(a, 103, '第二轮两人共用定稿命题，标签不可编辑');
  await mark(b, 104, 'P1～P3 逐段核对原始文本一致');
  const ids = rel.propositions.map((x) => x.id);
  for (const p of [a, b]) {
    await add(p, 'S', 1, 3);
    await add(p, 'S', 2, 3);
    const saved = await reload(p);
    expect(saved.relations.map((r) => [r.type, r.fromRef.id, r.toRef.id])).toEqual([
      ['S', ids[0], ids[2]],
      ['S', ids[1], ids[2]],
    ]);
  }
  await mark(a, 77, '两条 S 关系重载后仍为 P1→P3 和 P2→P3');
  await add(a, 'A', 3, 1, /有向论证关系.*存在循环/);
  expect((await get(a)).relations).toHaveLength(2);
  await mark(a, 78, '反向 A(P3,P1) 触发循环提示，服务端仍只有两条关系');
  await add(a, 'I', 1, 2);
  await add(a, 'I', 2, 1, /已存在完全同型的重复关系/);
  const withI = await get(a);
  expect(withI.relations.filter((r) => r.type === 'I')).toHaveLength(1);
  await mark(a, 79, 'I(P1,P2) 保存，反序添加拦截，库中只有一条 I');
  await removeLast(a);
  const versionBeforeGraph = (await get(a)).version;
  await graph(a);
  // 图示操作不应写入。仅移除、恢复各写一次。
  const afterGraph = await get(a);
  expect(afterGraph.version).toBe(versionBeforeGraph + 2);
  expect(afterGraph.readOnly).toBe(false);
  // UC-11、12 关系轮收齐前后与最终冻结。
  await submit(a);
  await queue(j, 1, '关系轮');
  await mark(j, 99, '第一位标注员提交关系后关系轮入队');
  await j.getByRole('link', { name: '进入裁定', exact: true }).click();
  await expect(j.getByText(/标注提交尚未收齐/).first()).toBeVisible();
  await expect(btn(j, '最终冻结定稿')).toBeDisabled();
  await api(j, doc + '/freeze', 'POST', {}, 409, 4002);
  await mark(j, 96, '关系轮仅 1/2 时冻结禁用，直接请求也拒绝');
  await submit(b);
  await queue(j, 2, '关系轮');
  await mark(j, 102, '仅出现第二轮，进度 2/2');
  await j.getByRole('link', { name: '进入裁定', exact: true }).click();
  await click(j, '最终冻结定稿');
  const snap = await action(j, '/freeze', () => click(j, '确认不可逆最终冻结'));
  expect(snap.relationCount).toBe(2);
  await queue(j, 0);
  await mark(j, 97, '两人关系一致，显式冻结后文书移出队列');
  const locked = await reload(a);
  expect(locked.readOnly).toBe(true);
  await expect(btn(a, '撤回提交')).toHaveCount(0);
  await api(
    a,
    doc + '/relations',
    'PUT',
    { expectedVersion: locked.version, relations: locked.relations },
    409,
    4002,
  );
  await mark(a, 100, '最终冻结后只读，关系写入 409/4002');

  // B-090 需要真正有分歧且已裁定，另用两份冲突文书复核 UC-15。
  await review(a, b, j);
  complete();
  for (const p of [a, b, j, c]) await p.context().close();
});

test('B-083 / B-101 有向边箭头不得被结论框遮挡', async ({ browser, baseURL }) => {
  test.skip(!task || !out, '需先完成相同任务的双轮验收');
  expect(new URL(baseURL).hostname).toMatch(/^(localhost|127\.0\.0\.1)$/);
  expect(test.info().project.use.channel).toBe('msedge');
  await checkArrows(browser, baseURL);
});
