import assert from 'node:assert/strict';
import test from 'node:test';
import { createPinia, setActivePinia } from 'pinia';

// MSW v2 相对路径在 Node 测试环境下通过 location.origin 解析
(globalThis as unknown as { location: URL }).location = new URL('http://localhost/');
const storage = new Map<string, string>();
(globalThis as unknown as { localStorage: Storage }).localStorage = {
  get length() {
    return storage.size;
  },
  clear: () => storage.clear(),
  getItem: (k: string) => storage.get(k) ?? null,
  key: (i: number) => [...storage.keys()][i] ?? null,
  removeItem: (k: string) => {
    storage.delete(k);
  },
  setItem: (k: string, v: string) => {
    storage.set(k, v);
  },
};

import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import {
  getWorkbench,
  listAdjudicationQueue,
  parseOptionalTaskId,
  savePropositions,
  saveRelations,
  submitAnnotation,
  withdrawAnnotation,
} from '@/api/annotation';
import {
  ERROR_CODE_MESSAGES,
  extractSubmissionIssues,
  extractVersionConflict,
} from '@/api/errorMessages';
import {
  AnnotationRef,
  AnnotationRound,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  SubmissionStatus,
} from '@/api/generated';
import { ApiError } from '@/api/http';
import {
  annotationHandlers,
  publishMockUniformSegmentation,
  resetAnnotationMockState,
  setSimulateAnnotationUnavailable,
  simulateRemoteVersionBump,
} from '@/mocks/annotationHandlers';
import { useAnnotationStore } from '@/stores/annotation';
import { computeArgumentDiagramLayout } from '@/utils/diagramLayout';
import { validateRelationsGraph } from '@/utils/relationGraph';
import {
  findRecommendedSplitOffset,
  isProtectedSplitOffset,
  sliceSegmentText,
  validateSegmentsCoverage,
} from '@/utils/segmentation';

const server = setupServer(...annotationHandlers);

function setMockToken(loginName = 'annotator'): void {
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: `mock.${loginName}.1`,
      user: { id: 2, loginName, displayName: loginName },
      roles: ['ANNOTATOR', 'ADJUDICATOR'],
      activeRole: 'ANNOTATOR',
    }),
  );
}

async function rawFetch(path: string, init: RequestInit = {}) {
  const res = await fetch(`http://localhost/api/v1${path}`, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: 'Bearer mock.annotator.1',
      ...(init.headers ?? {}),
    },
    ...init,
  });
  const body = (await res.json()) as { code: number; message: string; data: any };
  return { status: res.status, body };
}

test.before(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

test.after(() => {
  server.close();
});

test.beforeEach(() => {
  server.resetHandlers();
  storage.clear();
  setMockToken('annotator');
  resetAnnotationMockState();
  setActivePinia(createPinia());
});

test('阻断1a：并发 saveSegments 与 savePropositions 串行排队且双双成功', async () => {
  const store = useAnnotationStore();
  // Doc 103 处于未发布统一切分阶段，允许同时编辑切分与命题
  await store.loadWorkbench(1, 103);
  assert.equal(store.version, 3);

  const [r1, r2] = await Promise.all([store.saveSegments(), store.savePropositions()]);
  assert.equal(r1, true);
  assert.equal(r2, true);
  assert.equal(store.version, 5);
  assert.equal(store.conflictInfo, null);
});

test('阻断1b：保存请求在途未返回时本地继续修改标签为 GF，迟到回包不覆盖新编辑且保留脏标记', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);

  store.updatePropositionLabelLocal('prop_3', 'SM', null);
  const savePromise = store.savePropositions();
  // 等 15ms 确保携带着 SM 的 HTTP 请求已真正发出在途（MSW 延迟 110ms）
  await new Promise((resolve) => setTimeout(resolve, 15));
  store.updatePropositionLabelLocal('prop_3', 'GF', null);

  const ok = await savePromise;
  assert.equal(ok, true);
  assert.equal(store.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
  assert.equal(store.dirty.propositions, true);

  // 再次保存应将最新的 GF 写入服务端并清除脏标记
  assert.equal(await store.savePropositions(), true);
  assert.equal(store.dirty.propositions, false);
  const serverRes = await rawFetch('/documents/101/propositions');
  assert.equal(serverRes.body.data.propositions.find((p: any) => p.id === 'prop_3')?.labelCode, 'GF');
});

test('阻断1c/1d：保存 101 后立即切 102 隔离迟到响应；切文书遇 501 清空旧文书并禁止写入', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  const pSave101 = store.savePropositions();
  await store.loadWorkbench(1, 102);
  await pSave101;

  assert.equal(store.docId, 102);
  assert.equal(store.version, 3);
  assert.equal(store.round, AnnotationRound.RELATION);

  setSimulateAnnotationUnavailable(true);
  await assert.rejects(() => store.loadWorkbench(1, 101));
  assert.equal(store.ready, false);
  assert.equal(store.segments.length, 0);
  assert.equal(store.canEditSegmentsAndPropositions, false);
  assert.equal(store.canEditRelations, false);
  assert.equal(await store.saveSegments(), false);
  assert.equal(await store.submitCurrentRound(), false);
});

test('阻断2：清空 P2 标签未先保存直接提交，提交前自动落盘并命中 400/3004 逐项定位', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  store.updatePropositionLabelLocal('prop_2', null, null);
  assert.equal(store.dirty.propositions, true);

  const ok = await store.submitCurrentRound();
  assert.equal(ok, false);
  assert.equal(store.readOnly, false);
  assert.equal(store.dirty.propositions, false);
  assert.equal(store.submissionIssues.length, 1);
  assert.equal(store.submissionIssues[0].id, 'prop_2');
});

test('阻断3：409/3001 冲突保留新增/删除关系与命题本地草稿，支持基于最新版本重放或显式放弃', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 102);
  assert.equal(store.round, AnnotationRound.RELATION);

  simulateRemoteVersionBump(102, 1);
  store.addRelationLocal({
    id: 'rel_candidate',
    code: 'R4',
    type: IdentityAnnotationRelation.type.I,
    memberRefs: [
      { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
    ],
  });
  const okAdd = await store.saveRelations();
  assert.equal(okAdd, false);
  assert.equal(store.conflictInfo?.currentVersion, 4);
  assert.ok(store.relations.some((r) => r.id === 'rel_candidate'));

  // 基于最新版本重放草稿后成功落盘
  const replayed = await store.replayDraftOnLatestVersion();
  assert.equal(replayed, true);
  assert.equal(store.version, 5);
  assert.ok(store.relations.some((r) => r.id === 'rel_candidate'));

  // 删除关系遇冲突保留删除意向，显式放弃后恢复服务端快照
  simulateRemoteVersionBump(102, 1);
  store.removeRelationLocal('rel_candidate');
  assert.equal(await store.saveRelations(), false);
  assert.equal(store.conflictInfo?.currentVersion, 6);
  assert.equal(store.relations.some((r) => r.id === 'rel_candidate'), false);

  await store.discardDraftAndReload();
  assert.equal(store.version, 6);
  assert.ok(store.relations.some((r) => r.id === 'rel_candidate'));
});

test('阻断4：切分合并/拆分/撤销三元组同步完整，无悬空引用且严格落实轮次锁', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);

  // 确认 GM 父标签存在且 P4 归属 GM / GM-L
  assert.ok(store.labels.some((l) => l.code === 'GM' && l.level === 1));
  const p4 = store.propositions.find((p) => p.id === 'prop_4');
  assert.equal(p4?.labelCode, 'GM');
  assert.equal(p4?.subLabelCode, 'GM-L');

  // 合并前两段：P2 同步移除、P1 文本更新为两段合并全文，再保存成功
  assert.equal(store.mergeSegmentLocal('seg_1'), true);
  assert.equal(store.segments.length, 5);
  assert.equal(store.propositions.length, 5);
  assert.equal(store.propositions.some((p) => p.segmentId === 'seg_2'), false);
  assert.equal(await store.saveAllDirty(), true);

  // 撤销同步恢复 6 段 + 6 命题
  assert.equal(store.undoDraftLocal(), true);
  assert.equal(store.segments.length, 6);
  assert.equal(store.propositions.length, 6);
  assert.equal(await store.saveAllDirty(), true);

  // 命题轮拒绝编辑关系
  assert.equal(store.canEditRelations, false);
  await assert.rejects(
    () =>
      saveRelations(103, {
        expectedVersion: store.version,
        relations: [],
      }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 2002,
  );

  // 悬空 segmentId 与非法轮次 UNKNOWN 均被 MSW 拦截
  const badProp = await rawFetch('/documents/103/propositions', {
    method: 'PUT',
    body: JSON.stringify({
      expectedVersion: store.version,
      propositions: [{ id: 'p_x', code: 'PX', segmentId: 'seg_missing', text: 'x', labelCode: 'SF', subLabelCode: null }],
    }),
  });
  assert.equal(badProp.status, 400);
  assert.equal(badProp.body.code, 9002);

  const badRound = await rawFetch('/documents/103/submissions', {
    method: 'POST',
    body: JSON.stringify({ expectedVersion: store.version, round: 'UNKNOWN' }),
  });
  assert.equal(badRound.status, 400);
  assert.equal(badRound.body.code, 9002);
});

test('阻断5a：UTF-16 代理对强保护、引号切点拒绝、重复片段 ID 拒绝及非零工作台范围支持', async () => {
  // 关闭保护时 "甲😀乙" 也绝不能返回偏移 2（高代理与低代理之间）
  const emojiText = '甲😀乙';
  const offset = findRecommendedSplitOffset(
    emojiText,
    { id: 's1', charStart: 0, charEnd: emojiText.length },
    false,
  );
  assert.notEqual(offset, 2);
  assert.equal(isProtectedSplitOffset(emojiText, 2, false), true);

  // 重复 ID 与引号内切点必须被拒绝
  const quoteText = '甲“乙，丙”丁。';
  assert.notEqual(
    validateSegmentsCoverage(
      [
        { id: 's1', charStart: 0, charEnd: 3 },
        { id: 's2', charStart: 3, charEnd: quoteText.length },
      ],
      quoteText,
      { checkQuoteProtect: true },
    ),
    null,
  );
  assert.notEqual(
    validateSegmentsCoverage(
      [
        { id: 'dup', charStart: 0, charEnd: 1 },
        { id: 'dup', charStart: 1, charEnd: quoteText.length },
      ],
      quoteText,
      { checkQuoteProtect: false },
    ),
    null,
  );

  // Doc 103 非零起始区间 [8, length) 正常切片与保存
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);
  assert.ok(store.charStart > 0);
  const firstSlice = sliceSegmentText(
    store.textSnapshot,
    store.charStart,
    store.charEnd,
    store.segments[0].charStart,
    store.segments[0].charEnd,
  );
  assert.ok(firstSlice.startsWith('本案争议焦点'));
  assert.equal(await store.saveSegments(), true);
});

test('阻断5b：双图判环对齐 Java Validator（I(P2,P3)=R1 与 S(P2,R1) 不误报 3002）且拒绝非法结构', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 102);

  // 核心反例：R1 = I(P2, P3) 与 R2 = S(P2, R1) 在双图下均无环，必须通过！
  const validNested = [
    {
      id: 'rel_i',
      code: 'R1',
      type: IdentityAnnotationRelation.type.I,
      memberRefs: [
        { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
        { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
      ],
    },
    {
      id: 'rel_s',
      code: 'R2',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      toRef: { kind: AnnotationRef.kind.RELATION, id: 'rel_i' },
    },
  ];
  assert.equal(validateRelationsGraph(validNested), null);
  const saved = await saveRelations(102, { expectedVersion: store.version, relations: validNested });
  assert.equal(saved.version, 4);

  // 重复关系 ID、缺 fromRef/toRef 返回 400/9002 而非 500
  const dupId = await rawFetch('/documents/102/relations', {
    method: 'PUT',
    body: JSON.stringify({
      expectedVersion: 4,
      relations: [validNested[0], { ...validNested[1], id: 'rel_i' }],
    }),
  });
  assert.equal(dupId.status, 400);
  assert.equal(dupId.body.code, 9002);

  const missingFrom = await rawFetch('/documents/102/relations', {
    method: 'PUT',
    body: JSON.stringify({
      expectedVersion: 4,
      relations: [{ id: 'r_bad', code: 'R9', type: 'S' }],
    }),
  });
  assert.equal(missingFrom.status, 400);
  assert.equal(missingFrom.body.code, 9002);

  // 嵌套依赖环返回 400/3002
  const depCycle = await rawFetch('/documents/102/relations', {
    method: 'PUT',
    body: JSON.stringify({
      expectedVersion: 4,
      relations: [
        {
          id: 'r1',
          code: 'R1',
          type: 'I',
          memberRefs: [
            { kind: 'PROPOSITION', id: 'prop_2' },
            { kind: 'RELATION', id: 'r2' },
          ],
        },
        {
          id: 'r2',
          code: 'R2',
          type: 'S',
          fromRef: { kind: 'PROPOSITION', id: 'prop_3' },
          toRef: { kind: 'RELATION', id: 'r1' },
        },
      ],
    }),
  });
  assert.equal(depCycle.status, 400);
  assert.equal(depCycle.body.code, 3002);
});

test('阻断6：文书 999 提交入队、撤回后移出队列且拒绝重复撤回', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 999);
  const submitted = await submitAnnotation(999, {
    expectedVersion: store.version,
    round: AnnotationRound.PROPOSITION,
  });
  assert.equal(submitted.submission.status, SubmissionStatus.SUBMITTED);

  const qAfterSubmit = await listAdjudicationQueue({ taskId: 1 });
  assert.ok(qAfterSubmit.items.some((i) => i.docId === 999));

  const withdrawn = await withdrawAnnotation(999, {
    submissionId: submitted.submission.submissionId,
    expectedVersion: submitted.version,
  });
  assert.equal(withdrawn.submission.status, SubmissionStatus.WITHDRAWN);

  const qAfterWithdraw = await listAdjudicationQueue({ taskId: 1 });
  assert.equal(qAfterWithdraw.items.some((i) => i.docId === 999), false);

  // 重复撤回已撤销的 submissionId 必须被拒绝（对齐真库 current_round 置空返回 404/9003）
  await assert.rejects(
    () =>
      withdrawAnnotation(999, {
        submissionId: submitted.submission.submissionId,
        expectedVersion: withdrawn.version,
      }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );
});

test('工程项：任务隔离、ErrorCode 文案与严格解包、SVG 纯函数分层布局', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  assert.equal(await store.savePropositions(), true);
  assert.equal(store.version, 4);

  // doc_id 是全局主键，不能将同一文书挂到另一任务下。
  await assert.rejects(() => store.loadWorkbench(9, 101),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 2004);
  assert.equal(store.ready, false);
  await store.loadWorkbench(2, 201);
  assert.equal(store.taskId, 2);
  assert.equal(store.version, 3);
  assert.equal((await getWorkbench(1, 101)).version, 4);

  // 错误码与严格解包校验
  assert.match(ERROR_CODE_MESSAGES[1003], /登录已过期/);
  assert.match(ERROR_CODE_MESSAGES[2003], /任务配置不完整/);
  assert.match(ERROR_CODE_MESSAGES[2005], /提取尚未确认/);
  assert.match(ERROR_CODE_MESSAGES[9003], /请求的资源不存在/);

  // 缺少 updatedBy 不伪造 0
  const badConflict = new ApiError(3001, 'conflict', 409, { currentVersion: 5, updatedAt: '2026-12-14T00:00:00Z' });
  assert.equal(extractVersionConflict(badConflict), null);
  const wrongStatusConflict = new ApiError(3001, 'conflict', 400, { currentVersion: 5, updatedBy: 2, updatedAt: '2026-12-14T00:00:00Z' });
  assert.equal(extractVersionConflict(wrongStatusConflict), null);

  // issues 过滤非法 kind
  const mixedIssues = new ApiError(3004, 'invalid', 400, {
    issues: [
      { kind: 'PROPOSITION', id: 'prop_2', message: '缺标签' },
      { kind: 'BOGUS', id: null, message: '非法种类' },
    ],
  });
  const parsed = extractSubmissionIssues(mixedIssues);
  assert.equal(parsed.length, 1);
  assert.equal(parsed[0].id, 'prop_2');

  // SVG 纯函数布局检查
  await store.loadWorkbench(1, 102);
  const layout = computeArgumentDiagramLayout(
    store.propositions,
    store.relations,
    store.nonPropositionCodes,
  );
  assert.equal(layout.excludedPropositions.length, 2); // IS + AS
  assert.ok(layout.nodes.some((n) => n.kind === 'RELATION' && n.id === 'rel_3'));
  assert.ok(layout.edges.length >= 6);
});

test('提交从排队起锁定编辑，保存和提交请求期间均不能改草稿', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  store.updatePropositionLabelLocal('prop_2', 'GF', null);
  const attempted: boolean[] = [];
  const onRequest = ({ request }: { request: Request }) => {
    if (request.method === 'PUT' || request.method === 'POST') {
      attempted.push(store.updatePropositionLabelLocal('prop_2', null, null));
    }
  };
  server.events.on('request:start', onRequest);
  try {
    const result = store.submitCurrentRound();
    assert.equal(store.submitting, true);
    assert.equal(store.mergeSegmentLocal('seg_1'), false);
    assert.equal(await store.submitCurrentRound(), false);
    assert.equal(await result, true);
  } finally {
    server.events.removeListener('request:start', onRequest);
  }
  assert.deepEqual(attempted, [false, false]);
  assert.equal(store.hasUnsavedChanges, false);
  assert.equal(store.submitting, false);
  assert.equal(store.propositions[1].labelCode, 'GF');
  assert.equal((await getWorkbench(1, 101)).propositions[1].labelCode, 'GF');
});

test('无本地编辑时冲突重载最新内容，解除保存状态，不自动重提', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  const remote = await getWorkbench(1, 101);
  remote.propositions[1].labelCode = 'GF';
  remote.propositions[1].subLabelCode = null;
  await savePropositions(101, { expectedVersion: remote.version, propositions: remote.propositions });
  assert.equal(await store.submitCurrentRound(), false);
  assert.equal(store.conflictInfo?.currentVersion, 4);
  assert.equal(store.submitting, false);
  assert.equal(await store.replayDraftOnLatestVersion(), true);
  assert.equal(store.saveStatus, 'idle');
  assert.equal(store.version, 4);
  assert.equal(store.propositions[1].labelCode, 'GF');
  assert.equal(store.readOnly, false);
  assert.equal(store.conflictInfo, null);
  assert.equal(await store.submitCurrentRound(), true);
});

test('删除被引用关系和添加自环均不改变草稿，也不清除先前的有效编辑', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 102);
  assert.equal(store.removeRelationLocal('rel_1'), false);
  assert.equal(store.relations.length, 3);
  assert.equal(store.removeRelationLocal('rel_3'), true);
  const ref = { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' };
  assert.equal(store.addRelationLocal({
    id: 'bad', code: 'R4', type: DirectedAnnotationRelation.type.S, fromRef: ref, toRef: ref,
  }), false);
  assert.equal(store.dirty.relations, true);
  assert.equal(await store.submitCurrentRound(), true);
  assert.deepEqual((await getWorkbench(1, 102)).relations, store.relations);
  assert.deepEqual(store.relations.map((r) => r.id), ['rel_1', 'rel_2']);
});

test('切分写入后命题 PUT 失败，服务端 3004 定位，重载修复后才能提交', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);
  assert.equal(store.splitSegmentLocal('seg_2', true), true);
  const missing = store.segments[2].id;
  server.use(http.put('/api/v1/documents/:docId/propositions', () =>
    HttpResponse.json({ code: 3005, message: '不可用', data: null }, { status: 501 }),
  { once: true }));
  assert.equal(await store.submitCurrentRound(), false);
  assert.equal(store.canEditSegmentsAndPropositions, true);
  assert.equal(store.version, 4);
  const partial = await getWorkbench(1, 103);
  assert.equal(partial.segments.length, 7);
  assert.equal(partial.propositions.length, 6);
  await assert.rejects(
    () => submitAnnotation(103, { expectedVersion: 4, round: AnnotationRound.PROPOSITION }),
    (e: unknown) => {
      const issues = extractSubmissionIssues(e);
      return issues.some((i) => i.kind === 'SEGMENT' && i.id === missing)
        && issues.some((i) => i.kind === 'PROPOSITION' && i.id === 'prop_2');
    },
  );
  // 发布统一切分后重载，验证中断修复与补标提交全流程
  publishMockUniformSegmentation(103, 1);
  await store.loadWorkbench(1, 103);
  assert.equal(store.recoveredDraft, true);
  assert.equal(store.propositions.length, 7);
  assert.equal(store.propositions[0].labelCode, 'IS');
  assert.equal(await store.submitCurrentRound(), false);
  assert.equal(store.submissionIssues.length, 2);
  for (const prop of store.propositions.filter((p) => !p.labelCode)) {
    store.updatePropositionLabelLocal(prop.id, 'SF', null);
  }
  assert.equal(await store.submitCurrentRound(), true);
  assert.equal(store.recoveredDraft, false);
});

test('命题集合清空后不能提交空快照', async () => {
  const data = await getWorkbench(1, 101);
  const saved = await savePropositions(101, { expectedVersion: data.version, propositions: [] });
  await assert.rejects(
    () => submitAnnotation(101, { expectedVersion: saved.version, round: data.round }),
    (e: unknown) => {
      const issues = extractSubmissionIssues(e);
      return (
        issues.filter((i) => i.kind === 'SEGMENT').length === data.segments.length &&
        issues.some((i) => i.kind === 'DOCUMENT' && i.message.includes('至少一条命题'))
      );
    },
  );
});

test('重载后按本人可撤回 ID 撤回，已有队列恢复原人数和时间', async () => {
  const item = async () => (await listAdjudicationQueue()).items.find((i) => i.docId === 101)!;
  const initial = await item();
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  assert.equal(store.activeSubmissionId, null);
  assert.equal(await store.submitCurrentRound(), true);
  const id = store.activeSubmissionId;
  assert.ok(id);
  const current = await item();
  assert.equal(current.submittedCount, initial.submittedCount + 1);
  assert.ok(current.submittedCount <= current.assignedCount);
  setActivePinia(createPinia());
  const reopened = useAnnotationStore();
  await reopened.loadWorkbench(1, 101);
  assert.equal(reopened.activeSubmissionId, id);
  assert.equal(await reopened.withdrawLatestSubmission(), true);
  assert.equal((await getWorkbench(1, 101)).activeSubmissionId, null);
  assert.deepEqual(await item(), initial);
  assert.equal(await reopened.withdrawLatestSubmission(), false);
});

test('错误任务无法重定向在途写入，分页拒绝非整数', async () => {
  const data = await getWorkbench(1, 101);
  const saving = savePropositions(101, { expectedVersion: data.version, propositions: data.propositions });
  await assert.rejects(() => getWorkbench(9, 101), { status: 404, code: 2004 });
  await saving;
  assert.equal((await getWorkbench(1, 101)).version, 4);
  await assert.rejects(() => listAdjudicationQueue({ page: 1.5 }), { status: 400, code: 9002 });
});

test('关闭偏好也不得推荐引号或括号中的非法切点', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);
  let seg = store.segments[1];
  for (let n = 0; n < 3; n++) {
    assert.ok(store.splitSegmentLocal(seg.id, false));
    seg = store.segments[store.segments.findIndex((s) => s.id === seg.id) + 1];
    assert.equal(isProtectedSplitOffset(store.textSnapshot, seg.charStart, true, store.charStart, store.charEnd), false);
  }
  assert.equal(await store.saveAllDirty(), true);
});

test('反审B1：任务 ID 筛选兼容 Vue number 输入且不抛 trim 异常', async () => {
  assert.equal(parseOptionalTaskId(1), 1);
  assert.equal(parseOptionalTaskId(' 2 '), 2);
  assert.equal(parseOptionalTaskId(''), undefined);
  assert.equal(parseOptionalTaskId(null), undefined);
  assert.equal(parseOptionalTaskId(undefined), undefined);

  const store = useAnnotationStore();
  await store.fetchAdjudicationQueue({ page: 1, taskId: parseOptionalTaskId(1) });
  assert.equal(store.queueError, '');
  assert.equal(store.queueTotal, 2);
  assert.ok(store.queueItems.every((item) => item.taskId === 1));
});

test('反审B2：冲突重放遇 501 失败时不提前改写 version 或清除 conflictInfo，防止后续静默覆盖', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  assert.equal(store.version, 3);

  store.updatePropositionLabelLocal('prop_2', 'GF', null);
  simulateRemoteVersionBump(101, 1); // 远端升至 v4
  assert.equal(await store.savePropositions(), false);
  assert.equal(store.version, 3);
  assert.equal(store.conflictInfo?.currentVersion, 4);

  server.use(
    http.put('/api/v1/documents/:docId/propositions', () =>
      HttpResponse.json({ code: 3005, message: '临时不可用', data: null }, { status: 501 }),
    { once: true }),
  );
  assert.equal(await store.replayDraftOnLatestVersion(), false);
  assert.equal(store.version, 3);
  assert.equal(store.conflictInfo?.currentVersion, 4);
  assert.equal(store.dirty.propositions, true);

  // 普通保存仍携 v3，必须继续命中 409/3001，绝不静默覆盖远端 v4
  assert.equal(await store.savePropositions(), false);
  assert.equal(store.saveStatus, 'conflict');
  assert.equal(store.version, 3);

  // 再次显式重放成功后升级至 v5 并清除冲突
  assert.equal(await store.replayDraftOnLatestVersion(), true);
  assert.equal(store.version, 5);
  assert.equal(store.conflictInfo, null);
  assert.equal(store.dirty.propositions, false);
});

test('反审B3：并发重复调用 withdrawLatestSubmission 受同步锁保护，首次失败不发重复请求', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  assert.equal(await store.submitCurrentRound(), true);
  const subId = store.activeSubmissionId;
  assert.ok(subId);

  let withdrawRequests = 0;
  const onReq = ({ request }: { request: Request }) => {
    if (request.url.endsWith('/submissions/withdraw')) withdrawRequests += 1;
  };
  server.events.on('request:start', onReq);
  server.use(
    http.post('/api/v1/documents/:docId/submissions/withdraw', () =>
      HttpResponse.json({ code: 3005, message: '临时失败', data: null }, { status: 501 }),
    { once: true }),
  );
  try {
    const p1 = store.withdrawLatestSubmission();
    assert.equal(store.withdrawing, true);
    const p2 = store.withdrawLatestSubmission();
    const [r1, r2] = await Promise.all([p1, p2]);
    assert.equal(r1, false);
    assert.equal(r2, false);
    assert.equal(withdrawRequests, 1);
    assert.equal(store.withdrawing, false);
    assert.equal(store.readOnly, true);
    assert.equal(store.activeSubmissionId, subId);

    // 显式重试应成功撤回
    assert.equal(await store.withdrawLatestSubmission(), true);
    assert.equal(withdrawRequests, 2);
    assert.equal(store.readOnly, false);
    assert.equal(store.activeSubmissionId, null);
  } finally {
    server.events.removeListener('request:start', onReq);
  }
});

test('反审边界：提取区外前缀未闭合括号不污染内部切点，且单段 rangeEnd 越界被拒绝', () => {
  const prefix = '（头部未闭合摘要';
  const body = '正文第一句，正文第二句。';
  const fullText = prefix + body;
  const rangeStart = prefix.length;
  const rangeEnd = fullText.length;
  const splitOffset = findRecommendedSplitOffset(
    fullText,
    { id: 's1', charStart: rangeStart, charEnd: rangeEnd },
    true,
    rangeStart,
    rangeEnd,
  );
  assert.equal(splitOffset, rangeStart + '正文第一句，'.length);
  assert.equal(isProtectedSplitOffset(fullText, rangeStart + '正文第一句，'.length, true, rangeStart, rangeEnd), false);

  const overRangeErr = validateSegmentsCoverage(
    [{ id: 's1', charStart: 0, charEnd: 100 }],
    '短文本',
    { rangeStart: 0, rangeEnd: 100, checkQuoteProtect: true },
  );
  assert.notEqual(overRangeErr, null);
});
