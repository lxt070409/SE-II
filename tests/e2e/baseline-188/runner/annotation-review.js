import { expect } from '@playwright/test';
import { api, action, btn, click, mark, claim, pathOf, text, wb, reload } from './annotation-helpers.js';

// UC-15 复测使用两份单独的冲突文书，真实接口只负责准备数据及故意无效的请求。
async function prepare(a, b, j, kind) {
  const first = await claim(a, kind);
  const d = first.docId,
    doc = pathOf(d);
  const segments = text.map((_, i) => ({
    id: 's' + (i + 1),
    charStart: [0, 10, 16][i],
    charEnd: [10, 16, 24][i],
  }));
  const propositions = text.map((t, i) => ({
    id: 'p' + (i + 1),
    code: 'P' + (i + 1),
    text: t,
    segmentId: segments[i].id,
    labelCode: 'SF',
  }));
  for (const p of [a, b]) {
    await api(p, doc + '/segments', 'PUT', { expectedVersion: 0, segments });
    await api(p, doc + '/propositions', 'PUT', { expectedVersion: 1, propositions });
  }
  const { candidates } = await api(j, doc + '/segmentation-candidates');
  const expectedVersions = Object.fromEntries(candidates.map((x) => [x.annotatorId, x.version]));
  await api(j, doc + '/segmentation', 'POST', { expectedVersions, segments });
  for (const p of [a, b]) await api(p, doc + '/submissions', 'POST', { expectedVersion: 3, round: 'PROPOSITION' });
  await api(j, doc + '/proposition-freeze', 'POST');
  let sid;
  for (const p of [a, b]) {
    const draft = await api(p, wb(d));
    const refs = draft.propositions.map((x) => ({ kind: 'PROPOSITION', id: x.id }));
    const relations = [1, 2].map((i) => ({
      id: 'r' + i,
      code: 'R' + i,
      type: p === a ? 'S' : 'A',
      fromRef: refs[0],
      toRef: refs[i],
    }));
    const saved = await api(p, doc + '/relations', 'PUT', { expectedVersion: draft.version, relations });
    const res = await api(p, doc + '/submissions', 'POST', { expectedVersion: saved.version, round: 'RELATION' });
    if (p === a) sid = res.submission.submissionId;
  }
  return { d, doc, sid };
}
export async function review(a, b, j) {
  const astral = await claim(a, 'UTF');
  expect(astral.textSnapshot.length).toBe(4);
  await api(
    a,
    pathOf(astral.docId) + '/segments',
    'PUT',
    {
      expectedVersion: 0,
      segments: [
        { id: 'x', charStart: 0, charEnd: 2 },
        { id: 'y', charStart: 2, charEnd: 4 },
      ],
    },
    400,
    3003,
  );
  expect((await api(a, wb(astral.docId))).version).toBe(0);
  await mark(a, 'UC07-UTF16', '在代理对中间切分返回 400/3003，版本仍为 0');
  for (const kind of ['A', 'M']) {
    const { d, doc, sid } = await prepare(a, b, j, kind);
    const [from, to] = kind === 'A' ? ['P1', 'P2'] : ['P2', 'P1'];
    const before = await reload(a);
    expect(before.activeSubmissionId).toBe(sid);
    await expect(btn(a, '撤回提交')).toBeEnabled();
    await j.goto('/adjudication/' + d + '?round=2');
    const card = (k) =>
      j.locator('.item-stack > *').filter({ has: j.locator('.item-key').filter({ hasText: k }) });
    const choice = card('R1').locator('.version-box').filter({ hasText: 'S(P1 → P2)' });
    await click(choice, '采纳此版本');
    const r2 = card('R2');
    await r2.locator('select').first().selectOption('CREATE_NEW');
    await r2.locator('select').nth(1).selectOption(kind);
    await r2.getByPlaceholder('例如 P1 或 R1').fill(from);
    await r2.getByPlaceholder('例如 P2 或 R2').fill(to);
    const result = await action(j, '/adjudications', () => click(j, '提交已修改项 (2 项)'));
    expect(result.remainingCount).toBe(0);
    if (kind === 'A') {
      const decided = await reload(a);
      expect(decided.activeSubmissionId).toBeNull();
      const withdraw = btn(a, '撤回提交');
      await expect(withdraw).toHaveCount(0);
      await api(
        a,
        doc + '/submissions/withdraw',
        'POST',
        { submissionId: sid, expectedVersion: decided.version },
        409,
        4002,
      );
      await mark(a, 90, '已有裁定，activeSubmissionId 为空，撤回入口隐藏，接口 409/4002');
    }
    for (const objectKey of ['P1', 'P2']) {
      await api(
        j,
        doc + '/adjudications',
        'POST',
        {
          expectedRound: 2,
          itemType: 'RELATION',
          decisions: [{ itemKey: 'R2', decision: 'CREATE_NEW', relationType: 'A', subjectKey: 'P2', objectKey }],
        },
        400,
        3002,
      );
    }
    await click(j, '最终冻结定稿');
    const frozen = await action(j, '/freeze', () => click(j, '确认不可逆最终冻结'));
    expect(frozen.relationCount).toBe(2);
    await expect(j.getByText('文书已冻结定稿 · 只读')).toBeVisible();
    await mark(
      j,
      'UC15-' + kind,
      '文书 ' +
        d +
        ' 保存 S(P1,P2) 和 ' +
        kind +
        '(' +
        from +
        ',' +
        to +
        ')，反向 A 和自环均 400/3002，最终冻结 2 条',
    );
  }
}
