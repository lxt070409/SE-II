import assert from 'node:assert/strict';
import test from 'node:test';
import { createPinia, setActivePinia } from 'pinia';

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
  AdjudicationDecisionItem,
  AdjudicationRequest,
  ComparisonFormVO,
  ComparisonItemVO,
  ComparisonVO,
  IntervalIssueVO,
  compareDocument,
  freezeDocument,
  submitAdjudication,
  type NormalizedComparisonItem,
} from '@/api/adjudication';
import { listReviewDocuments, listSegmentationCandidates } from '@/api/annotation';
import { ApiError } from '@/api/http';
import {
  adjudicationHandlers,
  resetAdjudicationMockState,
  simulateMockOpenRelationRound,
} from '@/mocks/adjudicationHandlers';
import {
  annotationHandlers,
  resetAnnotationMockState,
  simulateRemoteVersionBump,
} from '@/mocks/annotationHandlers';
import { useAdjudicationStore } from '@/stores/adjudication';
import {
  analyzePropositionCoverage,
  sanitizeDecisionForRequest,
  validateAdjudicationBatch,
  validateAdjudicationDecisions,
} from '@/utils/adjudicationRules';
import { createWorkbenchLeaveGuard } from '@/utils/workbenchLeaveGuard';

const server = setupServer(...annotationHandlers, ...adjudicationHandlers);

function setAdjudicatorSession(): void {
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.adjudicator.ADJUDICATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ADJUDICATOR',
      user: {
        userId: 3,
        loginName: 'adjudicator',
        displayName: '裁定者',
        userType: 'J',
        roles: ['ADJUDICATOR'],
      },
    }),
  );
}

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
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
  setAdjudicatorSession();
  resetAnnotationMockState();
  resetAdjudicationMockState();
  setActivePinia(createPinia());
});

test('M3-UC07：在办文书清单、统一切分候选一致率、版本变化拒绝(409/4002)与确认发布锁定（优先用 review.segmentVersionId）', async () => {
  const reviewBefore = await listReviewDocuments({ taskId: 1 });
  const doc103Before = reviewBefore.items.find((d) => d.docId === 103);
  assert.ok(doc103Before);
  assert.equal(doc103Before.segmentVersionId, null);

  const store = useAdjudicationStore();
  await store.loadWorkspace(103);
  assert.equal(store.activeStage, 'SEGMENTATION');
  assert.equal(store.segAlreadyPublished, false);
  assert.equal(store.segCandidates.length, 2);
  assert.equal(store.segConsistency, 100);
  assert.equal(store.lastError, '');

  simulateRemoteVersionBump(103, 1, 2);
  assert.equal(await store.publishSelectedSegmentation(), false);
  assert.match(store.segError, /切分已变化/);

  await store.loadSegmentationStage(103);
  assert.equal(await store.publishSelectedSegmentation(), true);
  assert.ok(store.segPublishedVersionId !== null && store.segPublishedVersionId > 0);
  assert.equal(store.segAlreadyPublished, true);

  await assert.rejects(
    () => listSegmentationCandidates(103),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );
  const reviewAfter = await listReviewDocuments({ taskId: 1 });
  const publishedVer = reviewAfter.items.find((d) => d.docId === 103)?.segmentVersionId;
  assert.equal(publishedVer, store.segPublishedVersionId);

  server.use(
    http.get('/api/v1/documents/103/segmentation-candidates', () =>
      HttpResponse.json({ code: 4002, message: '当前阶段不可切分', data: null }, { status: 409 }),
    { once: true }),
  );
  await store.loadWorkspace(103);
  assert.equal(store.segAlreadyPublished, true);
  assert.equal(store.segPublishedVersionId, publishedVer);
  assert.equal(store.isFrozen, false);
});

test('M3-UC13：分轮比对返回 stage/adjudicable/remainingCount/intervalCheck，round=2 propositionConflicts=0 对齐真实 C', async () => {
  const compConflictsOnly = await compareDocument(105, { round: 1, includeUnchanged: false });
  assert.equal(compConflictsOnly.round, 1);
  assert.equal(compConflictsOnly.stage, ComparisonVO.stage.PROPOSITION_ADJUDICATION);
  assert.equal(compConflictsOnly.adjudicable, true);
  assert.equal(compConflictsOnly.remainingCount, 3);
  assert.equal(compConflictsOnly.intervalCheck?.complete, false);
  assert.equal(compConflictsOnly.intervalCheck?.segmentCount, 5);
  assert.deepEqual(
    compConflictsOnly.items.map((i) => i.itemKey),
    ['P1', 'P1#2', 'P3'],
  );

  const compR2 = await compareDocument(102, { round: 2, includeUnchanged: true });
  assert.equal(compR2.round, 2);
  assert.equal(compR2.stage, ComparisonVO.stage.RELATION_ADJUDICATION);
  assert.equal(compR2.adjudicable, true);
  assert.equal(compR2.intervalCheck, null);
  assert.equal(compR2.summary.propositionConflicts, 0);
  assert.equal(compR2.summary.relationConflicts, 1);

  await assert.rejects(
    () => compareDocument(105, { round: 2 }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );
  await assert.rejects(
    () => compareDocument(105, { round: 3 }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );
});

test('M3-二审1-防默认覆盖历史：重载已裁 R201=EXCLUDE 时不预填不重交，部分已裁仅改 R1 不覆盖 R201，未知历史分歧不冒充图示预览', async () => {
  // 模拟服务端真实库：201 条关系分歧，R201 在库中已存 EXCLUDE；重载时 compare 不回显逐条决定
  const dbDecisions = new Map<string, { decision: string; sourceVersionId: number | null }>([
    ['R201', { decision: 'EXCLUDE', sourceVersionId: null }],
  ]);
  for (let i = 1; i <= 200; i += 1) {
    dbDecisions.set(`R${i}`, { decision: 'SELECT_VERSION', sourceVersionId: 11 });
  }
  const items201: NormalizedComparisonItem[] = Array.from({ length: 201 }, (_, idx) => ({
    itemKey: `R${idx + 1}`,
    itemType: ComparisonItemVO.itemType.RELATION,
    conflict: true,
    forms: [
      { versionId: 11, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.S, subjectKey: 'P1', objectKey: 'P2' },
      { versionId: 12, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.A, subjectKey: 'P1', objectKey: 'P2' },
    ],
  }));

  let postCount = 0;
  const postedBatches: AdjudicationRequest[] = [];

  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 503, caseNo: '(2026)苏01民初503号', cause: '防覆盖测试', annotatorCount: 2, segmentVersionId: 5503 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          items: [
            { taskId: 1, docId: 503, caseNo: '(2026)苏01民初503号', cause: '防覆盖测试', round: 'RELATION', uniformTextVersion: 'ut-503', submittedCount: 2, assignedCount: 2, latestSubmittedAt: '2026-12-18T09:00:00+08:00' },
          ],
          total: 1,
          page: 1,
          size: 100,
        },
      }),
    ),
    http.get('/api/v1/documents/503/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 503,
            docNo: '(2026)苏01民初503号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-18T09:00:00',
          },
        });
      }
      const remaining = items201.filter((i) => !dbDecisions.has(i.itemKey)).length;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 503,
          docNo: '(2026)苏01民初503号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: remaining,
          intervalCheck: null,
          versions: [
            { versionId: 11, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-18T08:30:00' },
            { versionId: 12, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-18T08:31:00' },
          ],
          items: items201,
          summary: { totalItems: 201, conflictItems: 201, propositionConflicts: 0, relationConflicts: 201 },
          computedAt: '2026-12-18T09:00:00',
        },
      });
    }),
    http.post('/api/v1/documents/503/adjudications', async ({ request }) => {
      postCount += 1;
      const body = (await request.json()) as AdjudicationRequest;
      postedBatches.push(body);
      for (const d of body.decisions) {
        dbDecisions.set(d.itemKey, { decision: d.decision, sourceVersionId: d.sourceVersionId ?? null });
      }
      const remaining = items201.filter((i) => !dbDecisions.has(i.itemKey)).length;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 503,
          round: 2,
          itemType: 'RELATION',
          decidedCount: 201 - remaining,
          remainingCount: remaining,
          allDecided: remaining === 0,
          updatedAt: '2026-12-18T09:05:00',
        },
      });
    }),
  );

  // 场景 A：全部已裁（remainingCount=0）重载后不预填、不覆盖、无需重交即可直接进入冻结
  const store = useAdjudicationStore();
  await store.loadWorkspace(503, { round: 2 });
  assert.deepEqual(Object.keys(store.activeDraftDecisions), []);
  assert.equal(store.hasUnsavedChanges, false);
  assert.equal(store.round2RemainingConflicts, 0);
  // 未知历史逐项决定时，图示绝不用第 1 候选冒充已保存预览
  assert.equal(store.diagramState.status, 'unresolved_conflict_history');
  assert.equal(store.diagramState.canRenderDiagram, false);
  // 未修改点击提交 -> 0 次 POST，库中 R201 仍为 EXCLUDE / null
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(postCount, 0);
  assert.deepEqual(dbDecisions.get('R201'), { decision: 'EXCLUDE', sourceVersionId: null });
  // 服务端 remainingCount=0 & adjudicable=true & 全量完整 -> 无需重交即开放最终冻结
  assert.equal(store.canFinalFreeze, true);

  // 场景 B：部分已裁（R1 未裁，R201 已存 EXCLUDE），仅显式编辑 R1 提交 -> 仅发 R1，R201 在库中纹丝不动
  dbDecisions.delete('R1');
  await store.loadWorkspace(503, { round: 2 });
  assert.equal(store.round2RemainingConflicts, 1);
  assert.equal(store.canFinalFreeze, false);
  store.updateDraftDecision('R1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 12 });
  assert.equal(await store.submitActiveRoundDecisions(), true);
  assert.equal(postCount, 1);
  assert.deepEqual(postedBatches[0].decisions.map((d) => d.itemKey), ['R1']);
  assert.deepEqual(dbDecisions.get('R1'), { decision: 'SELECT_VERSION', sourceVersionId: 12 });
  assert.deepEqual(dbDecisions.get('R201'), { decision: 'EXCLUDE', sourceVersionId: null });
  assert.equal(store.round2RemainingConflicts, 0);
  assert.equal(store.canFinalFreeze, true);
});

test('M3-二审2-全量比对失败禁冻：首次打开与保存后重查若 round=2 includeUnchanged=true 失败或截断，UI 与 Action 均禁冻（POST /freeze 0 次）且可重试恢复', async () => {
  let failFullGet = true;
  let truncateFullGet = false;
  let freezeCalls = 0;

  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 502, caseNo: '(2026)苏01民初502号', cause: '全量失败禁冻', annotatorCount: 2, segmentVersionId: 5502 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/502/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      const includeUnchanged = url.searchParams.get('includeUnchanged') === 'true';
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 502,
            docNo: '(2026)苏01民初502号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-18T09:00:00',
          },
        });
      }
      if (includeUnchanged && failFullGet) {
        return HttpResponse.error();
      }
      const fullItems = [
        { itemKey: 'R1', itemType: 'RELATION', conflict: false, forms: [{ versionId: 21, present: true, text: null, labelCode: null, relationType: 'S', subjectKey: 'P1', objectKey: 'P2' }, { versionId: 22, present: true, text: null, labelCode: null, relationType: 'S', subjectKey: 'P1', objectKey: 'P2' }] },
        { itemKey: 'R2', itemType: 'RELATION', conflict: false, forms: [{ versionId: 21, present: true, text: null, labelCode: null, relationType: 'I', subjectKey: null, objectKey: null }, { versionId: 22, present: true, text: null, labelCode: null, relationType: 'I', subjectKey: null, objectKey: null }] },
      ];
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 502,
          docNo: '(2026)苏01民初502号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 0,
          intervalCheck: null,
          versions: [
            { versionId: 21, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-18T08:30:00' },
            { versionId: 22, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-18T08:31:00' },
          ],
          items: includeUnchanged ? (truncateFullGet ? [fullItems[0]] : fullItems) : [],
          summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
          computedAt: '2026-12-18T09:00:00',
        },
      });
    }),
    http.post('/api/v1/documents/502/freeze', () => {
      freezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );

  // 1) 首次打开仅中断 round=2&includeUnchanged=true -> 必须暂停图示且禁止冻结（POST /freeze = 0）
  const store = useAdjudicationStore();
  await store.loadWorkspace(502, { round: 2 });
  assert.equal(store.round2FullItemsState.status, 'failed');
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.diagramState.status, 'full_items_incomplete');
  assert.equal(store.diagramState.canRenderDiagram, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  // 2) 全量返回条目截断（仅返 1 条但 summary.totalItems=2）-> 仍判定不完整并禁冻
  failFullGet = false;
  truncateFullGet = true;
  assert.equal(await store.retryFullItemsLoad(2), false);
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  // 3) 恢复全量后重试 -> 检出 R2=I(null,null)，仍暂停图示并禁冻
  truncateFullGet = false;
  assert.equal(await store.retryFullItemsLoad(2), true);
  assert.equal(store.round2FullItemsComplete, true);
  assert.deepEqual(store.incompleteIdentityRelations.map((i) => i.itemKey), ['R2']);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  // 4) 保存后静默重查全量失败 -> 立禁冻结（POST /freeze = 0）
  server.resetHandlers();
  let doc104FreezeCalls = 0;
  await store.loadWorkspace(104);
  assert.equal(store.canFinalFreeze, true);
  store.updateDraftDecision('R2', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 811 });
  server.use(
    http.get('/api/v1/documents/104/comparison', ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('round') === '2' && url.searchParams.get('includeUnchanged') === 'true') {
        return HttpResponse.error();
      }
      return undefined;
    }),
    http.post('/api/v1/documents/104/freeze', () => {
      doc104FreezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );
  await store.submitActiveRoundDecisions();
  assert.equal(store.round2FullItemsState.status, 'failed');
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(doc104FreezeCalls, 0);
});

test('M3-二审3-正式PR46命题定稿与阶段只读：intervalCheck 门禁、无体 POST /proposition-freeze、AWAITING_RELATION_SUBMISSION 与 FROZEN 重载全只读', async () => {
  const store = useAdjudicationStore();
  let propFreezeCalled = 0;
  let finalFreezeCalled = 0;

  await store.loadWorkspace(105, { round: 1 });
  assert.equal(store.serverStage, ComparisonVO.stage.PROPOSITION_ADJUDICATION);
  assert.equal(store.round1RemainingConflicts, 3);
  assert.equal(store.round1IntervalCheck?.complete, false);
  assert.equal(store.canFreezePropositions, false);
  assert.equal(store.canFinalFreeze, false);

  // 显式选择 3 项：保留 P1、剔除 P1#2、合并 P3
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });
  store.updateDraftDecision('P1#2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '同区间重复项' });
  store.updateDraftDecision('P3', {
    decision: AdjudicationDecisionItem.decision.MERGE,
    mergedText: '被告未在约定期间内交付设备，经催告后仍未履行。',
    labelCode: 'SF',
  });
  assert.equal(await store.submitActiveRoundDecisions(), true);

  // 提交后自动重查 -> remainingCount=0 且 intervalCheck.complete=true (5/5) -> 允许显式命题定稿，最终冻结仍禁用
  assert.equal(store.round1RemainingConflicts, 0);
  assert.equal(store.round1IntervalCheck?.complete, true);
  assert.equal(store.round1IntervalCheck?.segmentCount, 5);
  assert.equal(store.round1IntervalCheck?.propositionCount, 5);
  assert.equal(store.canFreezePropositions, true);
  assert.equal(store.canFinalFreeze, false);

  // 调用正式 POST /proposition-freeze（验证无请求体，且绝不调用 /freeze）
  server.use(
    http.post('/api/v1/documents/105/proposition-freeze', async ({ request }) => {
      propFreezeCalled += 1;
      const bodyText = await request.text();
      assert.equal(bodyText, '');
      return undefined;
    }),
    http.post('/api/v1/documents/105/freeze', () => {
      finalFreezeCalled += 1;
      return undefined;
    }),
  );
  assert.equal(await store.freezeCurrentPropositions(), true);
  assert.equal(propFreezeCalled, 1);
  assert.equal(finalFreezeCalled, 0);
  assert.ok((store.propositionFreezeInfo?.propSetVersionId ?? 0) > 0);
  assert.equal(store.serverStage, ComparisonVO.stage.AWAITING_RELATION_SUBMISSION);
  assert.equal(store.isAwaitingRelationSubmission, true);
  assert.equal(store.isRound1Historical, true);
  assert.equal(store.isActiveRoundReadOnly, true);

  // 直接重新打开 ?round=1（AWAITING_RELATION_SUBMISSION & adjudicable=false）：不可编辑、不可提交、不可重冻
  await store.loadWorkspace(105, { round: 1 });
  assert.equal(store.serverStage, ComparisonVO.stage.AWAITING_RELATION_SUBMISSION);
  assert.equal(store.round1Comparison?.adjudicable, false);
  assert.equal(store.isActiveRoundReadOnly, true);
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '禁止' }, 1);
  assert.equal(store.activeDraftDecisions.P1, undefined);
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(await store.freezeCurrentPropositions(), false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(finalFreezeCalled, 0);

  // 模拟双人提交关系轮 -> 完成裁定 -> 页面最终冻结（返回 taskStatus=ACTIVE）
  simulateMockOpenRelationRound(105);
  await store.loadWorkspace(105, { round: 2 });
  assert.equal(store.serverStage, ComparisonVO.stage.RELATION_ADJUDICATION);
  assert.equal(store.round2RemainingConflicts, 1);
  assert.equal(store.canFinalFreeze, false);

  const r2 = store.visibleItems.find((i) => i.itemKey === 'R2')!;
  store.updateDraftDecision('R2', {
    decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
    sourceVersionId: r2.forms.find((f) => f.present)!.versionId,
  });
  assert.equal(await store.submitActiveRoundDecisions(), true);
  assert.equal(store.round2RemainingConflicts, 0);
  assert.equal(store.canFinalFreeze, true);

  assert.equal(await store.freezeCurrentDocument({ comment: '终审' }), true);
  assert.equal(store.isFrozen, true);
  assert.equal(store.freezeInfo?.taskStatus, 'FROZEN');
  assert.equal(store.freezeInfo?.snapshotHash.length, 64);

  // 重载已冻结文书 ?round=2（服务端返回 stage=FROZEN, adjudicable=false, remainingCount=0）：立刻只读，禁止一切写操作
  let decideAfterReload = 0;
  let freezeAfterReload = 0;
  server.use(
    http.post('/api/v1/documents/105/adjudications', () => {
      decideAfterReload += 1;
      return HttpResponse.json({ code: 4002, message: '已冻结', data: null }, { status: 409 });
    }),
    http.post('/api/v1/documents/105/freeze', () => {
      freezeAfterReload += 1;
      return HttpResponse.json({ code: 4002, message: '已冻结', data: null }, { status: 409 });
    }),
  );
  await store.loadWorkspace(105, { round: 2 });
  assert.equal(store.serverStage, ComparisonVO.stage.FROZEN);
  assert.equal(store.isFrozen, true);
  assert.equal(store.isActiveRoundReadOnly, true);
  assert.equal(store.canFinalFreeze, false);
  store.updateDraftDecision('R2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '非法' }, 2);
  assert.equal(store.activeDraftDecisions.R2, undefined);
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(decideAfterReload, 0);
  assert.equal(freezeAfterReload, 0);
});

test('M3-二审4a-分批断网强制重查与结果未知保护：第 2 批断网（未落库 / 已落库丢响应 / 重查也断网）均保留草稿并触发自动重查', async () => {
  const items201: NormalizedComparisonItem[] = Array.from({ length: 201 }, (_, idx) => ({
    itemKey: `R${idx + 1}`,
    itemType: ComparisonItemVO.itemType.RELATION,
    conflict: true,
    forms: [
      { versionId: 41, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.S, subjectKey: 'P1', objectKey: 'P2' },
      { versionId: 42, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.A, subjectKey: 'P1', objectKey: 'P2' },
    ],
  }));

  const db = new Set<string>();
  let mode: 'fail_before_commit' | 'commit_then_drop' | 'offline_all' = 'fail_before_commit';
  let postIndex = 0;
  let comparisonRecheckHits = 0;
  let freezeCalls = 0;

  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 504, caseNo: '(2026)苏01民初504号', cause: '分批断网', annotatorCount: 2, segmentVersionId: 5504 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/504/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 504,
            docNo: '(2026)苏01民初504号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-18T09:00:00',
          },
        });
      }
      if (postIndex > 0) comparisonRecheckHits += 1;
      if (mode === 'offline_all' && postIndex >= 2) {
        return HttpResponse.error();
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 504,
          docNo: '(2026)苏01民初504号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 201 - db.size,
          intervalCheck: null,
          versions: [
            { versionId: 41, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-18T08:30:00' },
            { versionId: 42, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-18T08:31:00' },
          ],
          items: items201,
          summary: { totalItems: 201, conflictItems: 201, propositionConflicts: 0, relationConflicts: 201 },
          computedAt: '2026-12-18T09:00:00',
        },
      });
    }),
    http.post('/api/v1/documents/504/adjudications', async ({ request }) => {
      postIndex += 1;
      const body = (await request.json()) as AdjudicationRequest;
      if (postIndex === 2) {
        if (mode === 'commit_then_drop') {
          for (const d of body.decisions) db.add(d.itemKey);
        }
        return HttpResponse.error();
      }
      for (const d of body.decisions) db.add(d.itemKey);
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 504,
          round: 2,
          itemType: 'RELATION',
          decidedCount: db.size,
          remainingCount: 201 - db.size,
          allDecided: db.size === 201,
          updatedAt: '2026-12-18T09:05:00',
        },
      });
    }),
    http.post('/api/v1/documents/504/freeze', () => {
      freezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );

  // 场景 A：第 2 批发出前断网（未落库）-> 自动重查触发，前 200 已确认，R201 草稿保留，服务端剩余 1
  const store = useAdjudicationStore();
  await store.loadWorkspace(504, { round: 2 });
  for (let i = 1; i <= 200; i += 1) {
    store.updateDraftDecision(`R${i}`, { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 41 });
  }
  store.updateDraftDecision('R201', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '剔除201' });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.ok(comparisonRecheckHits >= 1);
  assert.equal(Object.keys(store.activeSubmittedDecisions).length, 200);
  assert.equal(store.activeDraftDecisions.R201?.decision, AdjudicationDecisionItem.decision.EXCLUDE);
  assert.equal(store.round2RemainingConflicts, 1);
  assert.match(store.lastError, /前 200 \/ 201 条已确认落库/);
  assert.match(store.lastError, /剩余未决 1 项/);

  // 场景 B：第 2 批服务端已提交 200 但响应中断 -> 自动重查回显剩余未决 0 项，草稿保留不盲重发
  db.clear();
  postIndex = 0;
  comparisonRecheckHits = 0;
  mode = 'commit_then_drop';
  await store.loadWorkspace(504, { round: 2 });
  for (let i = 1; i <= 200; i += 1) {
    store.updateDraftDecision(`R${i}`, { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 41 });
  }
  store.updateDraftDecision('R201', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '剔除201' });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.ok(comparisonRecheckHits >= 1);
  assert.equal(store.round2RemainingConflicts, 0);
  assert.equal(store.activeDraftDecisions.R201?.decision, AdjudicationDecisionItem.decision.EXCLUDE);
  assert.match(store.lastError, /剩余未决 0 项/);

  // 场景 C：第 2 批断网且自动重查也失败 -> 标记 unverifiedSubmitByRound[2]=true 且禁冻（0 POST /freeze）
  db.clear();
  postIndex = 0;
  comparisonRecheckHits = 0;
  mode = 'offline_all';
  await store.loadWorkspace(504, { round: 2 });
  for (let i = 1; i <= 200; i += 1) {
    store.updateDraftDecision(`R${i}`, { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 41 });
  }
  store.updateDraftDecision('R201', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '剔除201' });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.ok(comparisonRecheckHits >= 1);
  assert.equal(store.unverifiedSubmitByRound[2], true);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);
});

test('M3-二审4b-同文书query切轮草稿保护：从 ?round=2 切至同文书 ?round=1 触发未保存确认弹窗，取消保留 R201 草稿', async () => {
  const store = useAdjudicationStore();
  await store.loadWorkspace(102, { round: 2 });
  store.updateDraftDecision('R2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '未提交草稿' });
  assert.equal(store.hasUnsavedChanges, true);

  const guard = createWorkbenchLeaveGuard({
    isReady: () => store.ready && !store.isFrozen,
    hasUnsavedChanges: () => store.hasUnsavedChanges,
    isSaving: () => store.submitting,
    hasConflict: () => false,
    saveAllDirty: () => store.submitActiveRoundDecisions(),
  });

  // 模拟 AdjudicationView onBeforeRouteUpdate：同 docId 但 query.round 变化（2 -> 1）须触发拦截弹窗
  const shouldGuard = (
    to: { params: { docId: string }; query: { stage?: string; round?: string } },
    from: { params: { docId: string }; query: { stage?: string; round?: string } },
  ) => {
    const sameDoc = to.params.docId === from.params.docId;
    const sameStage = String(to.query.stage ?? '') === String(from.query.stage ?? '');
    const sameRound = String(to.query.round ?? '') === String(from.query.round ?? '');
    if (sameDoc && sameStage && sameRound) return true;
    return guard.requestNavigation();
  };

  // 同文书同 query 放行
  assert.equal(
    shouldGuard({ params: { docId: '102' }, query: { round: '2' } }, { params: { docId: '102' }, query: { round: '2' } }),
    true,
  );

  // 同文书 ?round=2 -> ?round=1 触发保护弹窗，取消后保留未保存草稿
  const navPromise = shouldGuard(
    { params: { docId: '102' }, query: { round: '1' } },
    { params: { docId: '102' }, query: { round: '2' } },
  );
  assert.equal(guard.modalOpen.value, true);
  guard.cancelLeave();
  assert.equal(await navPromise, false);
  assert.equal(store.activeDraftDecisions.R2?.decision, AdjudicationDecisionItem.decision.EXCLUDE);
  assert.equal(store.hasUnsavedChanges, true);
});

test('M3-阻断1a-收齐门禁：1/2 单人提交、2/3 未收齐及缺少分配元数据时，绝不显示全员一致且禁止最终冻结', async () => {
  let freezeHit = 0;
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 202, caseNo: '(2026)苏01民初202号', cause: '测试文书2', annotatorCount: 2, segmentVersionId: 5002 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          items: [
            { taskId: 1, docId: 202, caseNo: '(2026)苏01民初202号', cause: '测试文书2', round: 'RELATION', uniformTextVersion: 'ut-202', submittedCount: 1, assignedCount: 2, latestSubmittedAt: '2026-12-17T12:00:00+08:00' },
          ],
          total: 1,
          page: 1,
          size: 100,
        },
      }),
    ),
    http.get('/api/v1/documents/202/comparison', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 202,
          docNo: '(2026)苏01民初202号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 0,
          intervalCheck: null,
          versions: [{ versionId: 901, annotatorId: 2, annotatorName: '标注员甲', round: 2, submittedAt: '2026-12-17T12:00:00+08:00' }],
          items: [],
          summary: { totalItems: 0, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
          computedAt: '2026-12-17T12:01:00+08:00',
        },
      }),
    ),
    http.post('/api/v1/documents/202/freeze', () => {
      freezeHit += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );

  const store = useAdjudicationStore();
  await store.loadWorkspace(202, { round: 2 });
  assert.equal(store.round2Completeness.status, 'waiting');
  assert.equal(store.round2ZeroConflict, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeHit, 0);

  server.resetHandlers();
  await store.loadWorkspace(102, { round: 2 });
  assert.equal(store.round2Completeness.status, 'waiting');
  assert.equal(store.canFinalFreeze, false);

  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [] } }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
  );
  await store.loadWorkspace(104);
  assert.equal(store.round2Completeness.status, 'unknown');
  assert.equal(store.round2ZeroConflict, false);
  assert.equal(store.canFinalFreeze, false);
});

test('M3-阻断1b-阶段与未保存修改门禁：从关系切回第一轮禁冻；保存后再编辑成环不提交立禁冻结', async () => {
  const store = useAdjudicationStore();
  let freezeCalls = 0;
  server.use(
    http.post('/api/v1/documents/104/freeze', () => {
      freezeCalls += 1;
      return HttpResponse.json({ code: 9003, message: '路由未上线', data: null }, { status: 404 });
    }),
  );

  await store.loadWorkspace(104);
  assert.equal(store.activeStage, 'RELATION');
  assert.equal(store.canFinalFreeze, true);

  store.activeStage = 'PROPOSITION';
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  store.activeStage = 'RELATION';
  await store.loadComparison(104, { round: 2, includeUnchanged: true, preserveOtherRound: true });
  assert.equal(store.canFinalFreeze, true);

  store.updateDraftDecision('R2', {
    decision: AdjudicationDecisionItem.decision.CREATE_NEW,
    relationType: AdjudicationDecisionItem.relationType.S,
    subjectKey: 'P5',
    objectKey: 'R1',
  });
  assert.equal(store.hasUnsavedChanges, true);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  store.discardUnsavedChanges(2);
  assert.equal(store.hasUnsavedChanges, false);
  assert.equal(store.canFinalFreeze, true);
});

test('M3-阻断2-定稿映射与草稿优先：无权威映射暂停图示不连 GF；提供权威映射后草稿优先覆盖已保存预览', async () => {
  const store = useAdjudicationStore();
  await store.loadWorkspace(105, { round: 1 });
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });
  store.updateDraftDecision('P1#2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '排除重复' });
  store.updateDraftDecision('P3', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });
  assert.equal(await store.submitActiveRoundDecisions(), true);
  assert.equal(await store.freezeCurrentPropositions(), true);

  simulateMockOpenRelationRound(105);
  await store.loadWorkspace(105, { round: 2 });
  const r2 = store.visibleItems.find((i) => i.itemKey === 'R2')!;
  store.updateDraftDecision('R2', {
    decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
    sourceVersionId: r2.forms[0].versionId,
  });
  assert.equal(await store.submitActiveRoundDecisions(), true);
  // 第一轮曾有分歧且缺少权威定稿命题映射 -> 诚实暂停图示，绝不错连或伪造 SM
  assert.equal(store.diagramState.status, 'missing_authoritative_propositions');
  assert.equal(store.diagramState.canRenderDiagram, false);

  // 提供权威定稿命题映射后渲染成功，且修改草稿立即覆盖已保存结论用于预览
  store.authoritativePropositions = [
    { itemKey: 'P1', stableId: 'fp_1', text: '焦点', labelCode: 'IS' },
    { itemKey: 'P2', stableId: 'fp_2', text: '合同', labelCode: 'SM-C' },
    { itemKey: 'P3', stableId: 'fp_3', text: '违约事实', labelCode: 'SF' },
    { itemKey: 'P4', stableId: 'fp_4', text: '法条', labelCode: 'GM-L' },
    { itemKey: 'P5', stableId: 'fp_5', text: '结论', labelCode: 'SM' },
  ];
  assert.equal(store.diagramState.canRenderDiagram, true);
  assert.equal(store.diagramState.relations.find((r) => r.id === 'R2')?.type, 'M');

  store.updateDraftDecision('R2', {
    decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
    sourceVersionId: r2.forms[1].versionId,
  });
  assert.equal(store.diagramState.relations.find((r) => r.id === 'R2')?.type, 'S');
  assert.equal(store.canFinalFreeze, false);
});

test('M3-阻断3a-最小DTO与501字原文：SELECT_VERSION 与 EXCLUDE 绝不夹带 mergedText，501 字命题 200 通过', async () => {
  const longText501 = `${'甲'.repeat(500)}。`;
  const capturedPayloads: AdjudicationRequest[] = [];
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 303, caseNo: '(2026)苏01民初303号', cause: '501字测试', annotatorCount: 2, segmentVersionId: 5303 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/303/comparison', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 303,
          docNo: '(2026)苏01民初303号',
          round: 1,
          stage: 'PROPOSITION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 2,
          intervalCheck: { complete: false, segmentCount: 1, propositionCount: 0, issues: [{ charStart: 0, charEnd: 501, problem: IntervalIssueVO.problem.MISSING }] },
          versions: [
            { versionId: 31, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-17T10:00:00' },
            { versionId: 32, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-17T10:01:00' },
          ],
          items: [
            { itemKey: 'P1', itemType: 'PROPOSITION', conflict: true, forms: [{ versionId: 31, present: true, text: longText501, labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 32, present: false, text: null, labelCode: null, relationType: null, subjectKey: null, objectKey: null }] },
            { itemKey: 'P1#2', itemType: 'PROPOSITION', conflict: true, forms: [{ versionId: 31, present: false, text: null, labelCode: null, relationType: null, subjectKey: null, objectKey: null }, { versionId: 32, present: true, text: longText501, labelCode: 'GF', relationType: null, subjectKey: null, objectKey: null }] },
          ],
          summary: { totalItems: 2, conflictItems: 2, propositionConflicts: 2, relationConflicts: 0 },
          computedAt: '2026-12-17T10:05:00',
        },
      }),
    ),
    http.post('/api/v1/documents/303/adjudications', async ({ request }) => {
      const body = (await request.json()) as AdjudicationRequest;
      capturedPayloads.push(body);
      for (const d of body.decisions) {
        if (typeof d.mergedText === 'string' && d.mergedText.length > 500) {
          return HttpResponse.json({ code: 9002, message: 'mergedText 长度不能超过 500', data: null }, { status: 400 });
        }
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { docId: 303, round: 1, itemType: 'PROPOSITION', decidedCount: 2, remainingCount: 0, allDecided: false, updatedAt: '2026-12-17T10:06:00' },
      });
    }),
  );

  const store = useAdjudicationStore();
  await store.loadWorkspace(303, { round: 1 });
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.MERGE, mergedText: longText501 });
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 31 });
  store.updateDraftDecision('P1#2', { decision: AdjudicationDecisionItem.decision.MERGE, mergedText: longText501 });
  store.updateDraftDecision('P1#2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '排除多余候选' });

  assert.equal(await store.submitActiveRoundDecisions(), true);
  assert.equal(capturedPayloads.length, 1);
  for (const d of capturedPayloads[0].decisions) {
    assert.equal('mergedText' in d, false);
  }
  const dto = sanitizeDecisionForRequest(AdjudicationRequest.itemType.PROPOSITION, {
    itemKey: 'P1',
    decision: AdjudicationDecisionItem.decision.MERGE,
    mergedText: longText501,
  });
  assert.equal(
    validateAdjudicationBatch(AdjudicationRequest.itemType.PROPOSITION, [dto], store.effectiveRound1Items, {}, new Set())?.code,
    9002,
  );
});

test('M3-阻断4a-提交中刷新不卡死与写令牌隔离：延迟 200 期间点刷新立即复位 submitting，旧回包绝不解锁新提交', async () => {
  const firstPostGate = deferred<void>();
  const secondPostGate = deferred<void>();
  let postCount = 0;

  server.use(
    http.post('/api/v1/documents/105/adjudications', async () => {
      postCount += 1;
      const idx = postCount;
      if (idx === 1) await firstPostGate.promise;
      if (idx === 2) await secondPostGate.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { docId: 105, round: 1, itemType: 'PROPOSITION', decidedCount: 1, remainingCount: 2, allDecided: false, updatedAt: '2026-12-17T11:00:00' },
      });
    }),
  );

  const store = useAdjudicationStore();
  await store.loadWorkspace(105, { round: 1 });
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });

  const firstSubmit = store.submitActiveRoundDecisions({ itemKeys: ['P1'] });
  assert.equal(store.submitting, true);

  await store.loadWorkspace(105, { round: 1 });
  assert.equal(store.submitting, false);

  store.updateDraftDecision('P3', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });
  const secondSubmit = store.submitActiveRoundDecisions({ itemKeys: ['P3'] });
  assert.equal(store.submitting, true);

  firstPostGate.resolve();
  assert.equal(await firstSubmit, false);
  assert.equal(store.submitting, true);
  assert.equal(store.activeSubmittedDecisions.P1, undefined);

  secondPostGate.resolve();
  assert.equal(await secondSubmit, true);
  assert.equal(store.submitting, false);
  assert.ok(store.activeSubmittedDecisions.P3);
});

test('M3-阻断4b-延迟全量比对不污染新文书阶段：延迟 Doc 101 includeUnchanged=true 后切到 Doc 102 关系轮，释放旧响应不改 activeStage', async () => {
  const slowFull101 = deferred<void>();
  let delayedHit = false;

  server.use(
    http.get('/api/v1/documents/101/comparison', async ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('includeUnchanged') === 'true') {
        delayedHit = true;
        await slowFull101.promise;
      }
      return undefined;
    }),
  );

  const store = useAdjudicationStore();
  const load101 = store.loadWorkspace(101, { round: 1 });
  while (!delayedHit) {
    await new Promise((r) => setTimeout(r, 15));
  }

  await store.loadWorkspace(102, { round: 2 });
  assert.equal(store.docId, 102);
  assert.equal(store.activeStage, 'RELATION');

  slowFull101.resolve();
  await load101;
  assert.equal(store.docId, 102);
  assert.equal(store.activeStage, 'RELATION');
  assert.equal(store.comparison?.docId, 102);
});

test('M3-阻断5-多成员同一关系缺失与正确成环检测：同向 S/A 平行边放行、反向与自环报 3002', async () => {
  const parallelItems: NormalizedComparisonItem[] = [
    {
      itemKey: 'R1',
      itemType: ComparisonItemVO.itemType.RELATION,
      conflict: true,
      forms: [
        { versionId: 1, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.S, subjectKey: 'P1', objectKey: 'P2' },
        { versionId: 2, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.A, subjectKey: 'P1', objectKey: 'P2' },
      ],
    },
    {
      itemKey: 'R2',
      itemType: ComparisonItemVO.itemType.RELATION,
      conflict: true,
      forms: [
        { versionId: 1, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.A, subjectKey: 'P2', objectKey: 'P3' },
        { versionId: 2, present: true, text: null, labelCode: null, relationType: ComparisonFormVO.relationType.S, subjectKey: 'P2', objectKey: 'P3' },
      ],
    },
  ];
  const propSet = new Set(['P1', 'P2', 'P3']);

  assert.equal(
    validateAdjudicationDecisions(
      AdjudicationRequest.itemType.RELATION,
      [
        { itemKey: 'R1', decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 1 },
        { itemKey: 'R2', decision: AdjudicationDecisionItem.decision.CREATE_NEW, relationType: AdjudicationDecisionItem.relationType.A, subjectKey: 'P1', objectKey: 'P2' },
      ],
      parallelItems,
      {},
      propSet,
    ),
    null,
  );

  assert.equal(
    validateAdjudicationDecisions(
      AdjudicationRequest.itemType.RELATION,
      [
        { itemKey: 'R1', decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 1 },
        { itemKey: 'R2', decision: AdjudicationDecisionItem.decision.CREATE_NEW, relationType: AdjudicationDecisionItem.relationType.A, subjectKey: 'P2', objectKey: 'P1' },
      ],
      parallelItems,
      {},
      propSet,
    )?.code,
    3002,
  );

  assert.equal(
    validateAdjudicationDecisions(
      AdjudicationRequest.itemType.RELATION,
      [{ itemKey: 'R2', decision: AdjudicationDecisionItem.decision.CREATE_NEW, relationType: AdjudicationDecisionItem.relationType.S, subjectKey: 'P1', objectKey: 'P1' }],
      parallelItems,
      {},
      propSet,
    )?.code,
    3002,
  );
});

test('M3-校验对齐C域与404区分：EXCLUDE/GM/轮次锁/嵌套环拦截，区分 404/9003 与 404/2004', async () => {
  const store = useAdjudicationStore();
  await store.loadWorkspace(105, { round: 1 });

  store.updateDraftDecision('P1#2', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '   ' });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(store.lastErrorCode, 3004);

  store.clearDraftDecision('P1#2');
  store.updateDraftDecision('P3', { decision: AdjudicationDecisionItem.decision.CREATE_NEW, labelCode: 'GM' });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(store.lastErrorCode, 9002);

  await assert.rejects(
    () =>
      submitAdjudication(105, {
        itemType: AdjudicationRequest.itemType.PROPOSITION,
        expectedRound: 99,
        decisions: [{ itemKey: 'P1', decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 }],
      }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );

  await store.loadWorkspace(102, { round: 2 });
  store.updateDraftDecision('R2', {
    decision: AdjudicationDecisionItem.decision.CREATE_NEW,
    relationType: AdjudicationDecisionItem.relationType.S,
    subjectKey: 'P5',
    objectKey: 'R2',
  });
  assert.equal(await store.submitActiveRoundDecisions(), false);
  assert.equal(store.lastErrorCode, 3002);

  // 区分 404/9003 与 404/2004
  await store.loadWorkspace(104);
  server.use(
    http.post('/api/v1/documents/104/freeze', () =>
      HttpResponse.json({ code: 9003, message: '请求的资源不存在', data: null }, { status: 404 }),
    { once: true }),
  );
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.match(store.freezeUnavailableNotice, /尚未开放/);

  server.use(
    http.post('/api/v1/documents/104/freeze', () =>
      HttpResponse.json({ code: 2004, message: '文书不存在', data: null }, { status: 404 }),
    { once: true }),
  );
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(store.freezeUnavailableNotice, '');
  assert.match(store.lastError, /文书不存在/);

  const r1All = await compareDocument(105, { round: 1, includeUnchanged: true });
  assert.ok(analyzePropositionCoverage(r1All.items, {}, 5).segmentMismatchWarning);
});

test('M3-零分歧两轮流程：第一轮零分歧需显式调用 proposition-freeze，第二轮 Doc #104 零分歧直接冻结并只读', async () => {
  // 1) 第一轮零分歧（stage=PROPOSITION_ADJUDICATION, remainingCount=0, intervalCheck.complete=true）需显式确认定稿
  let propFreezeHit = 0;
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 506, caseNo: '(2026)苏01民初506号', cause: '首轮零分歧', annotatorCount: 2, segmentVersionId: 5506 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/506/comparison', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 506,
          docNo: '(2026)苏01民初506号',
          round: 1,
          stage: propFreezeHit > 0 ? 'AWAITING_RELATION_SUBMISSION' : 'PROPOSITION_ADJUDICATION',
          adjudicable: propFreezeHit === 0,
          remainingCount: 0,
          intervalCheck: propFreezeHit > 0 ? null : { complete: true, segmentCount: 2, propositionCount: 2, issues: [] },
          versions: [
            { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
            { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
          ],
          items: [
            { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
            { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
          ],
          summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
          computedAt: '2026-12-18T09:00:00',
        },
      }),
    ),
    http.post('/api/v1/documents/506/proposition-freeze', () => {
      propFreezeHit += 1;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { docId: 506, propSetVersionId: 6506, propositionCount: 2, frozenAt: '2026-12-18T09:05:00' },
      });
    }),
  );

  const store = useAdjudicationStore();
  await store.loadWorkspace(506, { round: 1 });
  assert.equal(store.round1ZeroConflict, true);
  assert.equal(store.canFreezePropositions, true);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentPropositions(), true);
  assert.equal(propFreezeHit, 1);
  assert.equal(store.isAwaitingRelationSubmission, true);
  assert.equal(store.isActiveRoundReadOnly, true);

  // 2) 第二轮 Doc #104 全员 2/2 零分歧：SVG 可用并可直接最终冻结
  server.resetHandlers();
  await store.loadWorkspace(104);
  assert.equal(store.round2ZeroConflict, true);
  assert.equal(store.diagramState.canRenderDiagram, true);
  assert.equal(store.canFinalFreeze, true);
  assert.equal(await store.freezeCurrentDocument({ comment: '零分歧定稿' }), true);
  assert.equal(store.isFrozen, true);
  await assert.rejects(
    () => freezeDocument(104),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );
});

test('M3-防误锁与4002重查：4002（含冻结/定稿文案）优先展示原文并重查权威状态，绝不凭文字误锁', async () => {
  const store = useAdjudicationStore();
  await store.loadWorkspace(105, { round: 1 });
  store.updateDraftDecision('P1', { decision: AdjudicationDecisionItem.decision.SELECT_VERSION, sourceVersionId: 701 });

  let r1Refresh = 0;
  server.use(
    http.post('/api/v1/documents/105/adjudications', () =>
      HttpResponse.json(
        { code: 4002, message: '命题区间 [0,24) 存在重复覆盖，无法定稿', data: null },
        { status: 409 },
      ),
    { once: true }),
    http.get('/api/v1/documents/105/comparison', ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('round') === '1' && url.searchParams.get('includeUnchanged') === 'false') {
        r1Refresh += 1;
      }
      return undefined;
    }),
  );
  assert.equal(await store.submitActiveRoundDecisions({ itemKeys: ['P1'] }), false);
  assert.equal(store.isFrozen, false);
  assert.equal(store.lastErrorCode, 4002);
  assert.equal(store.lastError, '命题区间 [0,24) 存在重复覆盖，无法定稿');
  assert.ok(r1Refresh >= 1);

  await store.loadWorkspace(104);
  let r2Refresh = 0;
  server.use(
    http.post('/api/v1/documents/104/freeze', () =>
      HttpResponse.json(
        { code: 4002, message: '存在未覆盖的统一切分区间 [12,24)，禁止最终冻结定稿', data: null },
        { status: 409 },
      ),
    { once: true }),
    http.get('/api/v1/documents/104/comparison', ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('round') === '2' && url.searchParams.get('includeUnchanged') === 'false') {
        r2Refresh += 1;
      }
      return undefined;
    }),
  );
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(store.isFrozen, false);
  assert.equal(store.lastErrorCode, 4002);
  assert.equal(store.lastError, '存在未覆盖的统一切分区间 [12,24)，禁止最终冻结定稿');
  assert.ok(r2Refresh >= 1);
});

test('M3-终审1-手动切全量与刷新失败禁冻：先成功再勾选全量失败清空旧态禁冻并可重试恢复，含截断/旧令牌隔离与勾选后刷新失败恢复', async () => {
  const store = useAdjudicationStore();
  let freezeCalls = 0;

  // 场景 A：Doc #104 正常进入双人零分歧关系轮 -> 图示就绪且可冻
  await store.loadWorkspace(104, { round: 2 });
  assert.equal(store.activeStage, 'RELATION');
  assert.equal(store.round2FullItemsState.status, 'loaded');
  assert.equal(store.round2FullItemsComplete, true);
  assert.equal(store.diagramState.canRenderDiagram, true);
  assert.equal(store.canFinalFreeze, true);

  // 此时才中断 round=2&includeUnchanged=true 的 GET，模拟勾选「显示一致条目」
  let blockFullGet = true;
  let truncateFullGet = false;
  server.use(
    http.get('/api/v1/documents/104/comparison', ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('round') === '2' && url.searchParams.get('includeUnchanged') === 'true') {
        if (blockFullGet) {
          return HttpResponse.error();
        }
        if (truncateFullGet) {
          return HttpResponse.json({
            code: 0,
            message: '成功',
            data: {
              docId: 104,
              docNo: '(2026)苏01民初104号',
              round: 2,
              stage: 'RELATION_ADJUDICATION',
              adjudicable: true,
              remainingCount: 0,
              intervalCheck: null,
              versions: [
                { versionId: 811, annotatorId: 2, annotatorName: '标注员甲', round: 2, submittedAt: '2026-12-18T08:30:00' },
                { versionId: 812, annotatorId: 6, annotatorName: '标注员乙', round: 2, submittedAt: '2026-12-18T08:31:00' },
              ],
              items: [
                {
                  itemKey: 'R1',
                  itemType: 'RELATION',
                  conflict: false,
                  forms: [
                    { versionId: 811, present: true, text: null, labelCode: null, relationType: 'J', subjectKey: 'P2', objectKey: 'P3' },
                    { versionId: 812, present: true, text: null, labelCode: null, relationType: 'J', subjectKey: 'P2', objectKey: 'P3' },
                  ],
                },
              ],
              summary: { totalItems: 3, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
              computedAt: '2026-12-18T09:00:00',
            },
          });
        }
      }
      return undefined;
    }),
    http.post('/api/v1/documents/104/freeze', () => {
      freezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );

  await assert.rejects(() =>
    store.loadComparison(104, { round: 2, includeUnchanged: true, preserveOtherRound: true }),
  );
  // 必须清除旧全量数据、暂停图示、UI 与 Action 均禁冻（POST /freeze 0 次）
  assert.equal(store.round2FullItemsState.status, 'failed');
  assert.deepEqual(store.round2FullItemsState.items, []);
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.diagramState.status, 'full_items_incomplete');
  assert.equal(store.diagramState.canRenderDiagram, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  // 场景 B：主请求返回截断全量（1/3 条）仍禁止冻结
  blockFullGet = false;
  truncateFullGet = true;
  await store.loadComparison(104, { round: 2, includeUnchanged: true, preserveOtherRound: true });
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.diagramState.status, 'full_items_incomplete');
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  // 解除故障后点击「重试全量比对」恢复图示、清空错误并重新放行冻结
  truncateFullGet = false;
  assert.equal(await store.retryFullItemsLoad(2), true);
  assert.equal(store.round2FullItemsState.status, 'loaded');
  assert.equal(store.round2FullItemsComplete, true);
  assert.equal(store.diagramState.canRenderDiagram, true);
  assert.equal(store.lastError, '');
  assert.equal(store.canFinalFreeze, true);

  // 场景 C：已勾选 includeUnchanged=true 后点击刷新（loadWorkspace）且主请求失败 -> 留在 RELATION 禁冻且可通过重试恢复
  blockFullGet = true;
  assert.equal(store.includeUnchanged, true);
  await store.loadWorkspace(104, { round: 2 });
  assert.equal(store.activeStage, 'RELATION');
  assert.equal(store.round2Comparison, null);
  assert.equal(store.round2FullItemsState.status, 'failed');
  assert.equal(store.round2FullItemsComplete, false);
  assert.equal(store.canFinalFreeze, false);
  assert.ok(store.lastError.length > 0);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(freezeCalls, 0);

  blockFullGet = false;
  assert.equal(await store.retryFullItemsLoad(2), true);
  assert.equal(store.round2FullItemsComplete, true);
  assert.equal(store.diagramState.canRenderDiagram, true);
  assert.equal(store.lastError, '');
  assert.equal(store.canFinalFreeze, true);

  // 场景 D：旧 loadComparison 请求迟到失败时，因令牌已过期不得覆盖新请求的 loaded 状态
  const slowFailGate = deferred<void>();
  let slowFailHit = false;
  server.use(
    http.get('/api/v1/documents/104/comparison', async ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('round') === '2' && url.searchParams.get('includeUnchanged') === 'true' && !slowFailHit) {
        slowFailHit = true;
        await slowFailGate.promise;
        return HttpResponse.error();
      }
      return undefined;
    }),
  );
  const staleLoad = store.loadComparison(104, { round: 2, includeUnchanged: true, preserveOtherRound: true });
  while (!slowFailHit) {
    await new Promise((r) => setTimeout(r, 10));
  }
  await store.loadComparison(104, { round: 2, includeUnchanged: true, preserveOtherRound: true });
  assert.equal(store.round2FullItemsState.status, 'loaded');
  assert.equal(store.canFinalFreeze, true);

  slowFailGate.resolve();
  await assert.rejects(() => staleLoad);
  assert.equal(store.round2FullItemsState.status, 'loaded');
  assert.equal(store.round2FullItemsComplete, true);
  assert.equal(store.canFinalFreeze, true);
});

test('M3-终审2-缺权威字段默认禁冻：两轮缺失 stage / adjudicable / remainingCount 或首轮缺失 intervalCheck 均严格禁止不可逆操作', async () => {
  // 1) 第二轮：即便第一轮返回完整 stage=RELATION_ADJUDICATION，只要第二轮删掉 stage / adjudicable / remainingCount 任一或全部，均禁冻（0 POST /freeze）
  const r2OmitCases: Array<{ label: string; omit: Array<'stage' | 'adjudicable' | 'remainingCount'> }> = [
    { label: '缺stage', omit: ['stage'] },
    { label: '缺adjudicable', omit: ['adjudicable'] },
    { label: '缺remainingCount', omit: ['remainingCount'] },
    { label: '三者皆缺', omit: ['stage', 'adjudicable', 'remainingCount'] },
  ];

  let r2Omit: Array<'stage' | 'adjudicable' | 'remainingCount'> = [];
  let r2FreezeCalls = 0;

  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 507, caseNo: '(2026)苏01民初507号', cause: '缺字段加固', annotatorCount: 2, segmentVersionId: 5507 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/507/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 507,
            docNo: '(2026)苏01民初507号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-18T09:00:00',
          },
        });
      }
      const payload: Record<string, unknown> = {
        docId: 507,
        docNo: '(2026)苏01民初507号',
        round: 2,
        stage: 'RELATION_ADJUDICATION',
        adjudicable: true,
        remainingCount: 0,
        intervalCheck: null,
        versions: [
          { versionId: 21, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-18T08:30:00' },
          { versionId: 22, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-18T08:31:00' },
        ],
        items: [
          { itemKey: 'R1', itemType: 'RELATION', conflict: false, forms: [{ versionId: 21, present: true, text: null, labelCode: null, relationType: 'S', subjectKey: 'P1', objectKey: 'P2' }, { versionId: 22, present: true, text: null, labelCode: null, relationType: 'S', subjectKey: 'P1', objectKey: 'P2' }] },
        ],
        summary: { totalItems: 1, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
        computedAt: '2026-12-18T09:00:00',
      };
      for (const k of r2Omit) delete payload[k];
      return HttpResponse.json({ code: 0, message: '成功', data: payload });
    }),
    http.post('/api/v1/documents/507/freeze', () => {
      r2FreezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: null });
    }),
  );

  const store = useAdjudicationStore();
  for (const tc of r2OmitCases) {
    r2Omit = tc.omit;
    await store.loadWorkspace(507, { round: 2 });
    assert.equal(store.canFinalFreeze, false, `第二轮 ${tc.label} 必须禁冻`);
    assert.match(store.freezeDisabledReason, /缺少|刷新重查/, `第二轮 ${tc.label} 须提示字段不足`);
    assert.equal(await store.freezeCurrentDocument(), false);
    assert.equal(r2FreezeCalls, 0);
  }
  r2Omit = [];
  await store.loadWorkspace(507, { round: 2 });
  assert.equal(store.canFinalFreeze, true);

  // 2) 第一轮零分歧：缺失 stage / adjudicable / remainingCount / intervalCheck 任一项均禁 proposition-freeze
  const r1OmitCases: Array<{ label: string; omit: Array<'stage' | 'adjudicable' | 'remainingCount' | 'intervalCheck'> }> = [
    { label: '缺stage', omit: ['stage'] },
    { label: '缺adjudicable', omit: ['adjudicable'] },
    { label: '缺remainingCount', omit: ['remainingCount'] },
    { label: '缺intervalCheck', omit: ['intervalCheck'] },
  ];
  let r1Omit: Array<'stage' | 'adjudicable' | 'remainingCount' | 'intervalCheck'> = [];
  let r1PropFreezeCalls = 0;

  server.use(
    http.get('/api/v1/documents/508/comparison', () => {
      const payload: Record<string, unknown> = {
        docId: 508,
        docNo: '(2026)苏01民初508号',
        round: 1,
        stage: 'PROPOSITION_ADJUDICATION',
        adjudicable: true,
        remainingCount: 0,
        intervalCheck: { complete: true, segmentCount: 2, propositionCount: 2, issues: [] },
        versions: [
          { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-18T08:00:00' },
          { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-18T08:01:00' },
        ],
        items: [
          { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
          { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '命题2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
        ],
        summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
        computedAt: '2026-12-18T09:00:00',
      };
      for (const k of r1Omit) delete payload[k];
      return HttpResponse.json({ code: 0, message: '成功', data: payload });
    }),
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 1, docId: 508, caseNo: '(2026)苏01民初508号', cause: '首轮缺字段加固', annotatorCount: 2, segmentVersionId: 5508 }] },
      }),
    ),
    http.post('/api/v1/documents/508/proposition-freeze', () => {
      r1PropFreezeCalls += 1;
      return HttpResponse.json({ code: 0, message: 'ok', data: { docId: 508, propSetVersionId: 6508, propositionCount: 2, frozenAt: '2026-12-18T09:05:00' } });
    }),
  );

  for (const tc of r1OmitCases) {
    r1Omit = tc.omit;
    await store.loadWorkspace(508, { round: 1 });
    assert.equal(store.canFreezePropositions, false, `第一轮 ${tc.label} 必须禁命题定稿`);
    assert.match(store.propositionFreezeDisabledReason, /缺少|刷新重查/, `第一轮 ${tc.label} 须提示字段不足`);
    assert.equal(await store.freezeCurrentPropositions(), false);
    assert.equal(r1PropFreezeCalls, 0);
  }
  r1Omit = [];
  await store.loadWorkspace(508, { round: 1 });
  assert.equal(store.canFreezePropositions, true);
});

test('I 关系裁定校验：成员键至少两个、唯一、须为有效条目，且不得填写端点', () => {
  const roundItems: NormalizedComparisonItem[] = [
    {
      itemKey: 'R1',
      itemType: ComparisonItemVO.itemType.RELATION,
      conflict: true,
      forms: [
        {
          versionId: 1,
          present: true,
          text: null,
          labelCode: null,
          relationType: ComparisonFormVO.relationType.I,
          subjectKey: null,
          objectKey: null,
          memberKeys: ['P2', 'P1'],
        },
        {
          versionId: 2,
          present: true,
          text: null,
          labelCode: null,
          relationType: ComparisonFormVO.relationType.I,
          subjectKey: null,
          objectKey: null,
          memberKeys: ['P1', 'P2'],
        },
      ],
    },
  ];
  const validProps = new Set(['P1', 'P2']);
  const validate = (raw: Parameters<typeof validateAdjudicationDecisions>[1][number]) =>
    validateAdjudicationDecisions(
      AdjudicationRequest.itemType.RELATION,
      [raw],
      roundItems,
      {},
      validProps,
    );

  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
      sourceVersionId: 1,
    }),
    null,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType: AdjudicationDecisionItem.relationType.I,
      memberKeys: ['P2', 'P1'],
    }),
    null,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.MERGE,
      mergedText: '合并 I',
      relationType: AdjudicationDecisionItem.relationType.I,
      memberKeys: ['P1'],
    })?.code,
    9002,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType: AdjudicationDecisionItem.relationType.I,
      memberKeys: ['P1', 'P1'],
    })?.code,
    9002,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType: AdjudicationDecisionItem.relationType.I,
      memberKeys: ['P1', 'P9'],
    })?.code,
    3004,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType: AdjudicationDecisionItem.relationType.I,
      subjectKey: 'P1',
      objectKey: 'P2',
      memberKeys: ['P1', 'P2'],
    })?.code,
    9002,
  );
  assert.equal(
    validate({
      itemKey: 'R1',
      decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType: AdjudicationDecisionItem.relationType.S,
      subjectKey: 'P1',
      objectKey: 'P2',
      memberKeys: ['P1', 'P2'],
    })?.code,
    9002,
  );

  const sanitized = sanitizeDecisionForRequest(AdjudicationRequest.itemType.RELATION, {
    itemKey: 'R1',
    decision: AdjudicationDecisionItem.decision.CREATE_NEW,
    relationType: AdjudicationDecisionItem.relationType.I,
    memberKeys: [' P2 ', 'P1'],
  });
  assert.deepEqual(sanitized.memberKeys, ['P1', 'P2']);
  assert.equal(sanitized.subjectKey, undefined);
  assert.equal(sanitized.objectKey, undefined);
});

test('M3-PR56-语义修正与验收行为保持：冻结省略 createStandardAnswer，保留三成员 I、缺交禁冻、零关系冻结与任务状态联动', async () => {
  const store = useAdjudicationStore();

  // 1) 冻结请求省略 createStandardAnswer（即便旧调用方误传 true 亦被清理），且保留任务状态联动（非末份 ACTIVE / 末份 FROZEN）
  const capturedFreezeBodies: Array<Record<string, unknown>> = [];
  server.use(
    http.post('/api/v1/documents/104/freeze', async ({ request }) => {
      const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;
      capturedFreezeBodies.push(body);
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          freezeId: 9104,
          docId: 104,
          round: 2,
          snapshotHash: 'a'.repeat(64),
          propositionCount: 5,
          relationCount: 2,
          frozenAt: '2026-12-22T10:00:00Z',
          taskStatus: 'ACTIVE',
        },
      });
    }, { once: true }),
  );
  await store.loadWorkspace(104, { round: 2 });
  assert.equal(
    await store.freezeCurrentDocument({ createStandardAnswer: true, comment: '科研定稿说明' }),
    true,
  );
  assert.equal(capturedFreezeBodies.length, 1);
  assert.equal('createStandardAnswer' in capturedFreezeBodies[0], false);
  assert.equal(capturedFreezeBodies[0].comment, '科研定稿说明');
  assert.equal(store.freezeInfo?.taskStatus, 'ACTIVE');

  // 2) 三成员 I 关系（memberKeys=['P1','P2','P3']）完整识别、图示就绪且允许冻结
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 2, docId: 601, caseNo: '(2026)苏01民初601号', cause: '三成员I与零关系验收', annotatorCount: 2, segmentVersionId: 6601 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/601/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 601,
            docNo: '(2026)苏01民初601号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-22T09:00:00Z' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-22T09:01:00Z' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '事实1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '事实1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '事实2', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '事实2', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P3', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '结论3', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '结论3', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 3, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-22T09:05:00Z',
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 601,
          docNo: '(2026)苏01民初601号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 0,
          intervalCheck: null,
          versions: [
            { versionId: 11, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-22T09:10:00Z' },
            { versionId: 12, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-22T09:11:00Z' },
          ],
          items: [
            {
              itemKey: 'R1',
              itemType: 'RELATION',
              conflict: false,
              forms: [
                { versionId: 11, present: true, text: null, labelCode: null, relationType: 'I', subjectKey: null, objectKey: null, memberKeys: ['P1', 'P2', 'P3'] },
                { versionId: 12, present: true, text: null, labelCode: null, relationType: 'I', subjectKey: null, objectKey: null, memberKeys: ['P1', 'P2', 'P3'] },
              ],
            },
          ],
          summary: { totalItems: 1, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
          computedAt: '2026-12-22T09:12:00Z',
        },
      });
    }),
    http.post('/api/v1/documents/601/freeze', async ({ request }) => {
      const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;
      assert.equal('createStandardAnswer' in body, false);
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          freezeId: 9601,
          docId: 601,
          round: 2,
          snapshotHash: 'b'.repeat(64),
          propositionCount: 3,
          relationCount: 1,
          frozenAt: '2026-12-22T09:15:00Z',
          taskStatus: 'ACTIVE',
        },
      });
    }),
  );

  await store.loadWorkspace(601, { round: 2 });
  assert.deepEqual(store.incompleteIdentityRelations, []);
  assert.equal(store.diagramState.status, 'ready');
  assert.equal(store.diagramState.canRenderDiagram, true);
  const relI = store.diagramState.relations[0];
  assert.ok(relI && 'memberRefs' in relI);
  assert.deepEqual(
    relI.memberRefs.map((m) => m.id),
    ['P1', 'P2', 'P3'],
  );
  assert.equal(store.canFinalFreeze, true);
  assert.equal(await store.freezeCurrentDocument(), true);
  assert.equal(store.freezeInfo?.relationCount, 1);
  assert.equal(store.freezeInfo?.taskStatus, 'ACTIVE');

  // 3) 缺交关系轮（1/2）禁止冻结，且直调后端 409/4002 保留缺交者提示
  let missingFreezePostCount = 0;
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 2, docId: 602, caseNo: '(2026)苏01民初602号', cause: '缺交禁冻与零关系末份冻结', annotatorCount: 2, segmentVersionId: 6602 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          items: [
            { taskId: 2, docId: 602, caseNo: '(2026)苏01民初602号', cause: '缺交禁冻', round: 'RELATION', uniformTextVersion: 'ut-602', submittedCount: 1, assignedCount: 2, latestSubmittedAt: '2026-12-22T09:20:00Z' },
          ],
          total: 1,
          page: 1,
          size: 100,
        },
      }),
    ),
    http.get('/api/v1/documents/602/comparison', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 602,
          docNo: '(2026)苏01民初602号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: 0,
          intervalCheck: null,
          versions: [{ versionId: 21, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-22T09:20:00Z' }],
          items: [],
          summary: { totalItems: 0, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
          computedAt: '2026-12-22T09:21:00Z',
        },
      }),
    ),
    http.post('/api/v1/documents/602/freeze', () => {
      missingFreezePostCount += 1;
      return HttpResponse.json(
        { code: 4002, message: '尚有标注员未提交关系轮：annotator2', data: null },
        { status: 409 },
      );
    }),
  );

  await store.loadWorkspace(602, { round: 2 });
  assert.equal(store.round2Completeness.isComplete, false);
  assert.equal(store.canFinalFreeze, false);
  assert.equal(await store.freezeCurrentDocument(), false);
  assert.equal(missingFreezePostCount, 0);
  await assert.rejects(
    () => freezeDocument(602, {}),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002 && /annotator2/.test(err.message),
  );

  // 4) 零关系冻结（所有关系均 EXCLUDE 后 remainingCount=0）且作为任务末份文书冻结后 taskStatus 联动转为 FROZEN
  let r603Remaining = 1;
  server.use(
    http.get('/api/v1/documents/review', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ taskId: 2, docId: 603, caseNo: '(2026)苏01民初603号', cause: '零关系末份冻结', annotatorCount: 2, segmentVersionId: 6603 }] },
      }),
    ),
    http.get('/api/v1/adjudication/queue', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { items: [], total: 0, page: 1, size: 100 } }),
    ),
    http.get('/api/v1/documents/603/comparison', ({ request }) => {
      const url = new URL(request.url);
      const round = Number(url.searchParams.get('round') ?? '2');
      if (round === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            docId: 603,
            docNo: '(2026)苏01民初603号',
            round: 1,
            stage: 'RELATION_ADJUDICATION',
            adjudicable: false,
            remainingCount: 0,
            intervalCheck: null,
            versions: [
              { versionId: 1, annotatorId: 2, annotatorName: '甲', round: 1, submittedAt: '2026-12-22T09:00:00Z' },
              { versionId: 2, annotatorId: 6, annotatorName: '乙', round: 1, submittedAt: '2026-12-22T09:01:00Z' },
            ],
            items: [
              { itemKey: 'P1', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '事实1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '事实1', labelCode: 'SF', relationType: null, subjectKey: null, objectKey: null }] },
              { itemKey: 'P2', itemType: 'PROPOSITION', conflict: false, forms: [{ versionId: 1, present: true, text: '结论2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }, { versionId: 2, present: true, text: '结论2', labelCode: 'SM', relationType: null, subjectKey: null, objectKey: null }] },
            ],
            summary: { totalItems: 2, conflictItems: 0, propositionConflicts: 0, relationConflicts: 0 },
            computedAt: '2026-12-22T09:05:00Z',
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: 603,
          docNo: '(2026)苏01民初603号',
          round: 2,
          stage: 'RELATION_ADJUDICATION',
          adjudicable: true,
          remainingCount: r603Remaining,
          intervalCheck: null,
          versions: [
            { versionId: 31, annotatorId: 2, annotatorName: '甲', round: 2, submittedAt: '2026-12-22T09:30:00Z' },
            { versionId: 32, annotatorId: 6, annotatorName: '乙', round: 2, submittedAt: '2026-12-22T09:31:00Z' },
          ],
          items: [
            {
              itemKey: 'R1',
              itemType: 'RELATION',
              conflict: true,
              forms: [
                { versionId: 31, present: true, text: null, labelCode: null, relationType: 'S', subjectKey: 'P1', objectKey: 'P2' },
                { versionId: 32, present: true, text: null, labelCode: null, relationType: 'A', subjectKey: 'P1', objectKey: 'P2' },
              ],
            },
          ],
          summary: { totalItems: 1, conflictItems: 1, propositionConflicts: 0, relationConflicts: 1 },
          computedAt: '2026-12-22T09:32:00Z',
        },
      });
    }),
    http.post('/api/v1/documents/603/adjudications', () => {
      r603Remaining = 0;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { docId: 603, round: 2, itemType: 'RELATION', decidedCount: 1, remainingCount: 0, allDecided: true, updatedAt: '2026-12-22T09:33:00Z' },
      });
    }),
    http.post('/api/v1/documents/603/freeze', async ({ request }) => {
      const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;
      assert.equal('createStandardAnswer' in body, false);
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          freezeId: 9603,
          docId: 603,
          round: 2,
          snapshotHash: 'c'.repeat(64),
          propositionCount: 2,
          relationCount: 0,
          frozenAt: '2026-12-22T09:35:00Z',
          taskStatus: 'FROZEN',
        },
      });
    }),
  );

  await store.loadWorkspace(603, { round: 2 });
  store.updateDraftDecision('R1', { decision: AdjudicationDecisionItem.decision.EXCLUDE, comment: '经复核无实质论证支持关系' });
  assert.equal(await store.submitActiveRoundDecisions(), true);
  assert.equal(store.round2RemainingConflicts, 0);
  assert.equal(store.canFinalFreeze, true);
  assert.equal(await store.freezeCurrentDocument(), true);
  assert.equal(store.freezeInfo?.relationCount, 0);
  assert.equal(store.freezeInfo?.taskStatus, 'FROZEN');
});

test('UC-15：同向平行边与反序 M 可裁定，反向边、M 自环和嵌套循环均拦截', async () => {
  // 102 已有 J(P2,P3) 和 S(R2,P5)。用同一组输入分别验证页面规则和独立 MSW 接口。
  const { items } = await compareDocument(102, { round: 2, includeUnchanged: true });
  const keys = new Set(['P1', 'P2', 'P3', 'P4', 'P5']);
  const { A, M } = AdjudicationDecisionItem.relationType;
  const check = async (
    relationType: AdjudicationDecisionItem.relationType,
    subjectKey: string,
    objectKey: string,
    expected: 3002 | null,
  ) => {
    const decisions = [{
      itemKey: 'R2', decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      relationType, subjectKey, objectKey,
    }];
    const itemType = AdjudicationRequest.itemType.RELATION;
    assert.equal(validateAdjudicationDecisions(itemType, decisions, items, {}, keys)?.code ?? null, expected);
    const save = () => submitAdjudication(102, { itemType, expectedRound: 2, decisions });
    if (expected === null) {
      assert.equal((await save()).remainingCount, 0);
    } else {
      await assert.rejects(save, (e: unknown) => e instanceof ApiError && e.status === 400 && e.code === expected);
    }
  };

  await check(A, 'P2', 'P3', null);
  await check(M, 'P3', 'P2', null);
  await check(A, 'P3', 'P2', 3002);
  await check(M, 'P2', 'P2', 3002);
  await check(M, 'R3', 'P5', 3002);
  await check(M, 'P4', 'R1', null);

  // R3 已引用 R2，同一集合也不能反过来包含 R3。
  const itemType = AdjudicationRequest.itemType.RELATION;
  const decisions = [{
    itemKey: 'R2',
    decision: AdjudicationDecisionItem.decision.CREATE_NEW,
    relationType: AdjudicationDecisionItem.relationType.I,
    memberKeys: ['R3', 'P5'],
  }];
  assert.equal(validateAdjudicationDecisions(itemType, decisions, items, {}, keys)?.code, 3002);
  await assert.rejects(
    () => submitAdjudication(102, { itemType, expectedRound: 2, decisions }),
    (e: unknown) => e instanceof ApiError && e.status === 400 && e.code === 3002,
  );
});
