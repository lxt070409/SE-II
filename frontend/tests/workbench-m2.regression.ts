import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import test from 'node:test';
import { pathToFileURL } from 'node:url';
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
  getWorkbench,
  listAdjudicationQueue,
  savePropositions,
  saveRelations,
  saveSegments,
  submitAnnotation,
  withdrawAnnotation,
} from '@/api/annotation';
import {
  AnnotationRef,
  AnnotationRound,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';
import { ApiError } from '@/api/http';
import {
  annotationHandlers,
  publishMockUniformSegmentation,
  resetAnnotationMockState,
  setMockSubmissionInReview,
  simulateRemoteVersionBump,
  switchMockToRelationRound,
} from '@/mocks/annotationHandlers';
import { registerMockWorkerReadyBarrier } from '@/mocks/annotationMockBridge';
import {
  createMockWorkerRecoveryController,
  MOCK_WORKER_RECOVERY_FAILED_MESSAGE,
} from '@/mocks/mockWorkerRecovery';
import { useAnnotationStore } from '@/stores/annotation';
import {
  evaluateRelationWarnings,
  formatNestedRelationExpression,
  isDuplicateRelation,
} from '@/utils/argumentRules';
import { buildStandaloneSvgMarkup } from '@/utils/diagramExport';
import { computeArgumentDiagramLayout, computeHighlightChain } from '@/utils/diagramLayout';
import { recoverPropositions, replaceAllSegmentsWithSync } from '@/utils/draftIntegrity';
import { validateRelationsGraph } from '@/utils/relationGraph';
import {
  analyzeSplitPoints,
  computeSentenceBoundarySegments,
  validateSegmentsCoverage,
} from '@/utils/segmentation';
import { createWorkbenchLeaveGuard } from '@/utils/workbenchLeaveGuard';

const server = setupServer(...annotationHandlers);

function setSession(loginName: string, userId: number, displayName: string): void {
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: `mock.${loginName}.1`,
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ANNOTATOR',
      user: {
        userId,
        loginName,
        displayName,
        userType: 'N',
        roles: ['ANNOTATOR'],
      },
    }),
  );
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
  setSession('annotator', 2, '标注员甲');
  resetAnnotationMockState();
  setActivePinia(createPinia());
});

test('M2-UC07：自由落刀切点分析正确识别代理对整体、标点推荐点与引号保护禁区', () => {
  const text = '甲😀称：“乙。丙”丁，戊。';
  const seg = { id: 's1', charStart: 0, charEnd: text.length };
  const tokens = analyzeSplitPoints(text, seg, true);

  // 代理对 emoji 必须作为单个 glyph token 出现，不拆成 2 个 UTF-16 单元
  assert.equal(tokens[1].glyph, '😀');
  assert.equal(tokens[1].endOffset - tokens[1].startOffset, 2);

  // 引号内的“。”之后间隙必须被标记为 protected
  const innerPeriod = tokens.find((t) => t.glyph === '。' && t.startOffset < 10);
  assert.equal(innerPeriod?.afterGapState, 'protected');

  // 引号外的“，”之后间隙应标记为 safe-punct
  const outerComma = tokens.find((t) => t.glyph === '，');
  assert.equal(outerComma?.afterGapState, 'safe-punct');
});

test('M2-UC07：句号/分号首次自动切分遵守引号保护且支持 Store 精准落刀与撤销（含非零范围）', async () => {
  const text = '法院认为“甲诉称乙违约。丙作证。”依法应予支持；本院准许。';
  const segs = computeSentenceBoundarySegments(text, 0, text.length, true);
  assert.equal(segs.length, 2);
  assert.equal(text.slice(segs[0].charStart, segs[0].charEnd), '法院认为“甲诉称乙违约。丙作证。”依法应予支持；');
  assert.equal(text.slice(segs[1].charStart, segs[1].charEnd), '本院准许。');

  const store = useAnnotationStore();
  // Doc 103 未发布统一切分且 charStart = 8
  await store.loadWorkbench(1, 103);
  assert.equal(store.uniformTextVersion, null);
  assert.equal(store.canEditSegments, true);

  const seg2 = store.segments[1];
  const tokens = analyzeSplitPoints(store.textSnapshot, seg2, true, store.charStart, store.charEnd);
  const commaToken = tokens.find((t) => t.glyph === '，' && t.afterGapState === 'safe-punct');
  assert.ok(commaToken);
  assert.equal(store.splitSegmentAtOffsetLocal(seg2.id, commaToken.endOffset, true), true);
  assert.equal(store.segments.length, 7);
  assert.equal(store.propositions.length, 7);

  // 尝试在引号内落刀必须被拒绝
  const protectedToken = tokens.find((t) => t.afterGapState === 'protected');
  assert.ok(protectedToken);
  assert.equal(store.splitSegmentAtOffsetLocal(seg2.id, protectedToken.endOffset, true), false);

  // 撤销一次恢复 6 段 + 6 命题
  assert.equal(store.undoDraftLocal(), true);
  assert.equal(store.segments.length, 6);
  assert.equal(store.propositions.length, 6);

  // 一键句分号首次切分并保存
  assert.equal(store.autoSplitBySentencesLocal(true), true);
  assert.equal(await store.saveAllDirty(), true);
});

test('M2-对齐后端：草稿允许间隙保存、提交需全覆盖与统一切分，uniformTextVersion 非空严格锁切分', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);
  const originalSegments = store.segments.map((s) => ({ ...s }));

  // 留白（删除中间一段造成间隙）：草稿 PUT 允许保存（对齐 validateDraftSegments）
  const gappedSegments = [originalSegments[0], originalSegments[2]];
  assert.equal(
    validateSegmentsCoverage(gappedSegments, store.textSnapshot, {
      rangeStart: store.charStart,
      rangeEnd: store.charEnd,
      checkQuoteProtect: true,
      allowGaps: true,
    }),
    null,
  );
  assert.notEqual(
    validateSegmentsCoverage(gappedSegments, store.textSnapshot, {
      rangeStart: store.charStart,
      rangeEnd: store.charEnd,
      checkQuoteProtect: true,
      allowGaps: false,
    }),
    null,
  );

  const savedGapped = await saveSegments(103, {
    expectedVersion: store.version,
    segments: gappedSegments,
  });
  assert.equal(savedGapped.version, 4);

  // 未发布统一切分且存在间隙时提交：400/3004 必须包含 DOCUMENT（统一切分）与 SEGMENT（未覆盖）
  await store.loadWorkbench(1, 103);
  assert.equal(await store.submitCurrentRound(), false);
  assert.equal(store.lastErrorCode, 3004);
  assert.equal(store.reloadSuggested, true);
  assert.ok(store.submissionIssues.some((i) => i.kind === 'DOCUMENT' && i.message.includes('统一切分')));
  assert.ok(store.submissionIssues.some((i) => i.kind === 'SEGMENT'));

  // 恢复完整覆盖并发布统一切分，重载后切分锁定但命题仍可编辑提交
  assert.equal(await store.saveSegments(originalSegments), true);
  const utVer = publishMockUniformSegmentation(103, 1, originalSegments);
  await store.loadWorkbench(1, 103);
  assert.equal(store.uniformTextVersion, utVer);
  assert.equal(store.canEditSegments, false);
  assert.equal(store.canEditPropositions, true);

  // 前端与 MSW 均阻止修改已锁定的切分
  assert.equal(store.splitSegmentLocal('seg_2', true), false);
  assert.equal(store.mergeSegmentLocal('seg_1'), false);
  assert.equal(store.autoSplitBySentencesLocal(true), false);
  assert.equal(await store.saveSegments(), false);
  await assert.rejects(
    () => saveSegments(103, { expectedVersion: store.version, segments: store.segments }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 2002,
  );

  // 补齐恢复后的命题标签并提交成功
  for (const prop of store.propositions.filter((p) => !p.labelCode)) {
    store.updatePropositionLabelLocal(prop.id, 'SF', null);
  }
  assert.equal(await store.submitCurrentRound(), true);
  assert.equal(store.readOnly, true);
});

test('M2-对齐后端：全新空白文书（version=0, propositions=[]）静默初始化命题行，不误报中断恢复告警', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 105);

  assert.equal(store.version, 0);
  assert.equal(store.uniformTextVersion, null);
  assert.equal(store.segments.length, 1);
  assert.equal(store.propositions.length, 1);
  assert.equal(store.recoveredDraft, false);
  assert.equal(store.dirty.propositions, false);

  // 首次句分号切分并串行落盘（v0 -> v1 segments -> v2 propositions）
  assert.equal(store.autoSplitBySentencesLocal(true), true);
  assert.equal(store.segments.length, 6);
  assert.equal(await store.saveAllDirty(), true);
  assert.equal(store.version, 2);
  assert.equal(store.dirty.segments, false);
  assert.equal(store.dirty.propositions, false);
});

test('M2-对齐后端：保留全部 16 个 v1.2 标签；GM 缺二级草稿允许保存、提交被 400/3004 定位拦截', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);

  assert.equal(store.labels.length, 16);
  const codes = new Set(store.labels.map((l) => l.code));
  for (const expected of [
    'SF', 'GF', 'SM', 'SM-C',
    'GM', 'GM-L', 'GM-I', 'GM-U', 'GM-M', 'GM-O',
    'IS', 'AS', 'SS', 'JG', 'JD', 'Non-O',
  ]) {
    assert.ok(codes.has(expected), `missing label ${expected}`);
  }

  // 将 P4 改为仅一级 GM（无二级）：保存草稿应成功
  assert.equal(store.updatePropositionLabelLocal('prop_4', 'GM', null), true);
  assert.equal(await store.savePropositions(), true);
  assert.equal(store.dirty.propositions, false);

  // 提交本轮必须被 400/3004 拦截并定位到 prop_4（GM 必须选择二级标签）
  assert.equal(await store.submitCurrentRound(), false);
  assert.equal(store.lastErrorCode, 3004);
  assert.ok(
    store.submissionIssues.some(
      (i) => i.kind === 'PROPOSITION' && i.id === 'prop_4' && i.message.includes('GM 必须选择二级标签'),
    ),
  );

  // 补选二级标签 GM-U 后提交成功
  assert.equal(store.updatePropositionLabelLocal('prop_4', 'GM', 'GM-U'), true);
  assert.equal(await store.submitCurrentRound(), true);
});

test('M2-UC09 与后端对齐：M/I 无向判重、S/A/J 有向判环、嵌套形式化表达与警告不阻断', async () => {
  const props: AnnotationProposition[] = [
    { id: 'p2', code: 'P2', segmentId: 's2', text: '合同有效', labelCode: 'SM', subLabelCode: 'SM-C' },
    { id: 'p3', code: 'P3', segmentId: 's3', text: '逾期交货', labelCode: 'SF', subLabelCode: null },
    { id: 'p4', code: 'P4', segmentId: 's4', text: '民法典第577条', labelCode: 'GM', subLabelCode: 'GM-L' },
    { id: 'p5', code: 'P5', segmentId: 's5', text: '承担违约责任', labelCode: 'SM', subLabelCode: null },
    { id: 'p1', code: 'P1', segmentId: 's1', text: '争议焦点', labelCode: 'IS', subLabelCode: null },
  ];
  const rels: AnnotationRelation[] = [
    {
      id: 'r1',
      code: 'R1',
      type: DirectedAnnotationRelation.type.J,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p3' },
    },
    {
      id: 'r2',
      code: 'R2',
      type: DirectedAnnotationRelation.type.M,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p4' },
      toRef: { kind: AnnotationRef.kind.RELATION, id: 'r1' },
    },
    {
      id: 'r3',
      code: 'R3',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.RELATION, id: 'r2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p5' },
    },
  ];

  // 递归展开嵌套表达式
  assert.equal(formatNestedRelationExpression(rels[2], props, rels), 'S(M(P4, J(P2, P3)), P5)');

  // M 是无向关系：S(P2, P3) + M(P3, P2) 不构成有向环，必须放行！
  const sAndReverseM: AnnotationRelation[] = [
    {
      id: 'rs',
      code: 'R1',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
    },
    {
      id: 'rm',
      code: 'R2',
      type: DirectedAnnotationRelation.type.M,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
    },
  ];
  assert.equal(validateRelationsGraph(sAndReverseM), null);
  const wb102 = await getWorkbench(1, 102);
  const savedSM = await saveRelations(102, { expectedVersion: wb102.version, relations: sAndReverseM });
  assert.equal(savedSM.version, 4);

  // M 无向判重：M(P2, P3) 与 M(P3, P2) 重复（400/9002 + isDuplicateRelation=true）
  const mA: AnnotationRelation = {
    id: 'm1',
    code: 'R1',
    type: DirectedAnnotationRelation.type.M,
    fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
    toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
  };
  const mB: AnnotationRelation = {
    id: 'm2',
    code: 'R2',
    type: DirectedAnnotationRelation.type.M,
    fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
    toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
  };
  assert.equal(isDuplicateRelation(mB, [mA]), true);
  assert.equal(validateRelationsGraph([mA, mB])?.code, 9002);
  await assert.rejects(
    () => saveRelations(102, { expectedVersion: savedSM.version, relations: [mA, mB] }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );

  // M 自环返回 400/3002
  const mSelf: AnnotationRelation = {
    id: 'ms',
    code: 'R1',
    type: DirectedAnnotationRelation.type.M,
    fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
    toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
  };
  assert.equal(validateRelationsGraph([mSelf])?.code, 3002);

  // S + J 有向环返回 400/3002
  const sjCycle: AnnotationRelation[] = [
    {
      id: 'cs1',
      code: 'R1',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
    },
    {
      id: 'cj2',
      code: 'R2',
      type: DirectedAnnotationRelation.type.J,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
    },
  ];
  assert.equal(validateRelationsGraph(sjCycle)?.code, 3002);

  // I 无序判重
  const idA: AnnotationRelation = {
    id: 'ri1',
    code: 'R4',
    type: IdentityAnnotationRelation.type.I,
    memberRefs: [
      { kind: AnnotationRef.kind.PROPOSITION, id: 'p2' },
      { kind: AnnotationRef.kind.PROPOSITION, id: 'p5' },
    ],
  };
  const idB: AnnotationRelation = {
    id: 'ri2',
    code: 'R5',
    type: IdentityAnnotationRelation.type.I,
    memberRefs: [
      { kind: AnnotationRef.kind.PROPOSITION, id: 'p5' },
      { kind: AnnotationRef.kind.PROPOSITION, id: 'p2' },
    ],
  };
  assert.equal(isDuplicateRelation(idB, [idA]), true);
  assert.equal(validateRelationsGraph([idA, idB])?.code, 9002);

  // 警告不阻断：M 两端均非一般规范触发 RULE-M-ENDPOINT；S 指向 GM-L 触发 RULE-SA-TARGET
  const warnM = evaluateRelationWarnings(
    {
      id: 'rw1',
      code: 'R6',
      type: DirectedAnnotationRelation.type.M,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p3' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p5' },
    },
    props,
    rels,
  );
  assert.ok(warnM.some((w) => w.ruleCode === 'RULE-M-ENDPOINT'));

  const warnS = evaluateRelationWarnings(
    {
      id: 'rw2',
      code: 'R7',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p3' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p4' },
    },
    props,
    rels,
  );
  assert.ok(warnS.some((w) => w.ruleCode === 'RULE-SA-TARGET'));
});

test('M2-对齐后端：双标注员（annotator / annotator2）独立草稿双提交入队，裁定中撤回 409/4002 并清空句柄', async () => {
  publishMockUniformSegmentation(103, 1);

  // 标注员甲（id=2）标注并提交
  const storeA = useAnnotationStore();
  await storeA.loadWorkbench(1, 103);
  storeA.updatePropositionLabelLocal('prop_3', 'GF', null);
  assert.equal(await storeA.submitCurrentRound(), true);
  assert.ok(storeA.activeSubmissionId);

  const q1 = (await listAdjudicationQueue({ taskId: 1 })).items.find((i) => i.docId === 103);
  assert.equal(q1?.submittedCount, 1);
  assert.equal(q1?.assignedCount, 2);

  // 切换标注员乙（id=6）：看到自己独立的草稿，不受甲影响
  setSession('annotator2', 6, '标注员乙');
  setActivePinia(createPinia());
  const storeB = useAnnotationStore();
  await storeB.loadWorkbench(1, 103);
  assert.equal(storeB.readOnly, false);
  assert.equal(storeB.activeSubmissionId, null);
  assert.equal(storeB.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'SF');

  assert.equal(await storeB.submitCurrentRound(), true);
  assert.ok(storeB.activeSubmissionId);
  const q2 = (await listAdjudicationQueue({ taskId: 1 })).items.find((i) => i.docId === 103);
  assert.equal(q2?.submittedCount, 2);

  // 裁定者开始裁定后，乙撤回必须命中 409/4002，并立刻清空 activeSubmissionId 且建议重载
  assert.equal(setMockSubmissionInReview(103, 1, 6), true);
  assert.equal(await storeB.withdrawLatestSubmission(), false);
  assert.equal(storeB.lastErrorCode, 4002);
  assert.equal(storeB.reloadSuggested, true);
  assert.equal(storeB.activeSubmissionId, null);
  assert.equal(storeB.readOnly, true);

  // 重载工作台确认服务端也返回 activeSubmissionId=null；切至关系轮重载后可编辑关系
  await storeB.loadWorkbench(1, 103);
  assert.equal(storeB.activeSubmissionId, null);
  switchMockToRelationRound(103, 1);
  await storeB.loadWorkbench(1, 103);
  assert.equal(storeB.round, AnnotationRound.RELATION);
  assert.equal(storeB.canEditRelations, true);
});

test('M2-UC10：SVG 图示区分主结论/前提角色并正确计算上下游高亮论证链', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 102);

  const layout = computeArgumentDiagramLayout(
    store.propositions,
    store.relations,
    store.nonPropositionCodes,
  );

  // P5 是最终被 R3 支持的节点且无出边 -> 主结论
  const p5Node = layout.nodes.find((n) => n.key === 'P:prop_5');
  assert.equal(p5Node?.role, 'conclusion');

  // P2 / P3 / P4 作为前提进入 R1 / R2 -> 前提
  const p4Node = layout.nodes.find((n) => n.key === 'P:prop_4');
  assert.equal(p4Node?.role, 'premise');

  // 选中 P5 向上追溯整条论证链：应覆盖 P5, R3, R2, P4, R1, P2, P3
  const chain = computeHighlightChain('P:prop_5', layout.edges);
  assert.equal(chain.active, true);
  for (const key of ['P:prop_5', 'R:rel_3', 'R:rel_2', 'P:prop_4', 'R:rel_1', 'P:prop_2', 'P:prop_3']) {
    assert.ok(chain.nodeKeys.has(key), `missing ${key} in highlight chain`);
  }
  assert.equal(chain.edgeIds.size, layout.edges.length);
});

test('复审1：重复文本“甲。甲。”重切按区间一对一保留标签与 ID，前插片段不冲突且二次重切幂等', async () => {
  const repeatedText = '甲。甲。';
  const initialTriplet = {
    segments: [
      { id: 's0', charStart: 0, charEnd: 2 },
      { id: 's1', charStart: 2, charEnd: 4 },
    ],
    propositions: [
      { id: 'p0', code: 'P1', segmentId: 's0', text: '甲。', labelCode: 'SF', subLabelCode: null },
      { id: 'p1', code: 'P2', segmentId: 's1', text: '甲。', labelCode: 'SM', subLabelCode: null },
    ],
    relations: [
      {
        id: 'r1',
        code: 'R1',
        type: DirectedAnnotationRelation.type.S,
        fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p0' },
        toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'p1' },
      },
    ],
  };

  const reSplitSegs = computeSentenceBoundarySegments(repeatedText, 0, repeatedText.length, true);
  const pass1 = replaceAllSegmentsWithSync(initialTriplet, reSplitSegs, repeatedText, 0, repeatedText.length);
  assert.deepEqual(
    pass1.segments.map((s) => s.id),
    ['s0', 's1'],
  );
  assert.deepEqual(
    pass1.propositions.map((p) => ({ id: p.id, label: p.labelCode, seg: p.segmentId })),
    [
      { id: 'p0', label: 'SF', seg: 's0' },
      { id: 'p1', label: 'SM', seg: 's1' },
    ],
  );
  assert.equal(pass1.relations.length, 1);

  // 连续重切第二次仍完全保持 ID、标签与关系引用
  const pass2 = replaceAllSegmentsWithSync(pass1, reSplitSegs, repeatedText, 0, repeatedText.length);
  assert.deepEqual(pass2.propositions, pass1.propositions);
  assert.deepEqual(pass2.relations, pass1.relations);

  // 前插新片段：旧片段 [2, 4) 原 ID 为 prop_1，必须预留给 [2, 4)，新增前段分配 prop_2
  const insertedText = '前。后。';
  const beforeInsert = {
    segments: [{ id: 'seg_old', charStart: 2, charEnd: 4 }],
    propositions: [
      { id: 'prop_1', code: 'P1', segmentId: 'seg_old', text: '后。', labelCode: 'SM', subLabelCode: 'SM-C' },
    ],
    relations: [],
  };
  const afterInsertSegs = computeSentenceBoundarySegments(insertedText, 0, insertedText.length, true);
  const afterInsert = replaceAllSegmentsWithSync(
    beforeInsert,
    afterInsertSegs,
    insertedText,
    0,
    insertedText.length,
  );
  assert.equal(afterInsert.propositions[0].id, 'prop_2');
  assert.equal(afterInsert.propositions[0].labelCode, null);
  assert.equal(afterInsert.propositions[1].id, 'prop_1');
  assert.equal(afterInsert.propositions[1].labelCode, 'SM');
  assert.equal(afterInsert.propositions[1].subLabelCode, 'SM-C');

  // 结合 Store 与 MSW：在 Doc 103 改标签、连续两次一键重切、保存并重载，标签与 ID 不漂移
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 103);
  store.updatePropositionLabelLocal('prop_3', 'GF', null);
  assert.equal(store.autoSplitBySentencesLocal(true), true);
  assert.equal(store.autoSplitBySentencesLocal(true), true);
  assert.equal(store.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
  assert.equal(await store.saveAllDirty(), true);
  await store.loadWorkbench(1, 103);
  assert.equal(store.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
});

test('复审2：离开/切换文书/关闭页保护覆盖取消离开、保存失败、3001 冲突、明确放弃与保存后离开', async () => {
  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  const guard = createWorkbenchLeaveGuard({
    isReady: () => store.ready,
    hasUnsavedChanges: () => store.hasUnsavedChanges,
    isSaving: () => store.saveStatus === 'saving',
    hasConflict: () => Boolean(store.conflictInfo),
    saveAllDirty: () => store.saveAllDirty(),
  });

  // 无修改时直接放行，beforeunload 不拦截
  assert.equal(await guard.requestNavigation(), true);
  assert.equal(guard.modalOpen.value, false);
  let prevented = false;
  const cleanEvent = { preventDefault: () => { prevented = true; }, returnValue: '' };
  assert.equal(guard.handleBeforeUnload(cleanEvent), false);
  assert.equal(prevented, false);

  // 修改标签后进入未保存态：beforeunload 拦截
  store.updatePropositionLabelLocal('prop_3', 'GF', null);
  const dirtyEvent = { preventDefault: () => { prevented = true; }, returnValue: 'x' };
  assert.equal(guard.handleBeforeUnload(dirtyEvent), true);
  assert.equal(prevented, true);
  assert.equal(dirtyEvent.returnValue, '');

  // 1) 取消离开：停留原页并保留草稿
  const pCancel = guard.requestNavigation();
  assert.equal(guard.modalOpen.value, true);
  // 重复触发导航不叠加弹窗
  assert.equal(await guard.requestNavigation(), false);
  guard.cancelLeave();
  assert.equal(await pCancel, false);
  assert.equal(guard.modalOpen.value, false);
  assert.equal(store.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
  assert.equal(store.dirty.propositions, true);

  // 2) 保存并离开遇 501 失败：必须拦在当前页并保留草稿
  server.use(
    http.put('/api/v1/documents/:docId/propositions', () =>
      HttpResponse.json({ code: 3005, message: '服务暂不可用', data: null }, { status: 501 }),
    { once: true }),
  );
  const pFail = guard.requestNavigation();
  assert.equal(await guard.confirmSaveAndLeave(), false);
  assert.equal(await pFail, false);
  assert.equal(store.dirty.propositions, true);
  assert.equal(store.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');

  // 3) 保存并离开遇 409/3001 冲突：必须留在当前页显示冲突，且冲突态再次保存仍阻止离开
  simulateRemoteVersionBump(101, 1, 2);
  const pConflict = guard.requestNavigation();
  assert.equal(await guard.confirmSaveAndLeave(), false);
  assert.equal(await pConflict, false);
  assert.equal(store.conflictInfo?.currentVersion, 4);
  const pConflictSave = guard.requestNavigation();
  assert.equal(await guard.confirmSaveAndLeave(), false);
  assert.equal(await pConflictSave, false);

  // 4) 冲突态显式选择「放弃修改并离开」：放行导航
  const pDiscard = guard.requestNavigation();
  guard.confirmDiscardAndLeave();
  assert.equal(await pDiscard, true);

  // 5) 重新载入、修改并选择「保存并离开」：成功落盘并放行
  await store.loadWorkbench(1, 101);
  store.updatePropositionLabelLocal('prop_3', 'GF', null);
  const pSaveOk = guard.requestNavigation();
  assert.equal(await guard.confirmSaveAndLeave(), true);
  assert.equal(await pSaveOk, true);
  assert.equal(store.dirty.propositions, false);
  assert.equal((await getWorkbench(1, 101)).propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
});

test('复审3：run-tests.mjs 使用 esbuild JS API 与项目缓存回退（兼容 Windows 且多文件发现）', () => {
  const runnerPath = resolve(process.cwd(), 'scripts', 'run-tests.mjs');
  const source = readFileSync(runnerPath, 'utf8');
  const codeOnly = source.replace(/\/\/[^\n]*/g, '');
  assert.match(codeOnly, /import esbuild from ['"]esbuild['"]/);
  assert.match(codeOnly, /esbuild\.buildSync\(/);
  assert.match(codeOnly, /node_modules.*cache/);
  assert.match(codeOnly, /tmpdir\(\)/);
  assert.match(codeOnly, /\.endsWith\(['"]\.regression\.ts['"]\)/);
  assert.equal(codeOnly.includes('.bin'), false);
});

test('复审4：导出 SVG 剥离 scoped 属性、内嵌解析后的样式与浅色背景，不出现黑底黑字或未解析变量', () => {
  const sampleVueSvg =
    '<svg data-v-abc123="" class="diagram-svg" viewBox="0 0 640 360">' +
    '<defs data-v-abc123=""><marker id="xl-arrow"><path d="M 0 1 L 10 5 L 0 9 z" fill="var(--brand-600)"/></marker></defs>' +
    '<g class="diagram-edges"><line x1="10" y1="20" x2="100" y2="120" stroke="var(--rel-s)"/></g>' +
    '<g class="diagram-nodes">' +
    '<g data-v-abc123="" class="prop-node prop-node--sm"><rect data-v-abc123="" class="prop-box" x="10" y="10" width="156" height="58" rx="8"/>' +
    '<text data-v-abc123="" class="prop-code" x="20" y="30">P2 · SM-C</text>' +
    '<text data-v-abc123="" class="prop-snippet" x="20" y="50">原告与被告签订…</text></g>' +
    '</g></svg>';

  const tokenValues: Record<string, string> = {
    '--surface-solid': '#ffffff',
    '--border-glass-strong': 'rgba(74, 118, 174, 0.50)',
    '--brand-900': '#152b4d',
    '--brand-600': '#26549e',
    '--brand-500': '#356ec6',
    '--text-primary': '#14233a',
    '--text-secondary': '#384e6c',
    '--tag-sf-bg': '#e6f2fe',
    '--tag-sf-border': '#b2d3f6',
    '--tag-gf-bg': '#ededfc',
    '--tag-gf-border': '#c5c4f2',
    '--tag-sm-bg': '#e6f6ee',
    '--tag-sm-border': '#a6ddc1',
    '--tag-gm-bg': '#fef4e0',
    '--tag-gm-border': '#eccd90',
    '--tag-non-bg': '#eef2f6',
    '--tag-non-border': '#cfd8e3',
    '--rel-s': '#1d5fa3',
    '--font-mono': '"JetBrains Mono", monospace',
    '--font-sans': '"Noto Sans SC", sans-serif',
  };

  const exported = buildStandaloneSvgMarkup(sampleVueSvg, 640, 360, (name) => tokenValues[name] ?? '');
  assert.match(exported, /xmlns="http:\/\/www\.w3\.org\/2000\/svg"/);
  assert.match(exported, /width="640"/);
  assert.match(exported, /height="360"/);
  assert.equal(/data-v-/.test(exported), false);
  assert.equal(/var\(--/.test(exported), false);
  assert.match(exported, /<style type="text\/css">/);
  assert.match(exported, /\.prop-node--sm \.prop-box \{ fill: #e6f6ee; stroke: #a6ddc1; \}/);
  assert.match(exported, /\.prop-snippet \{[^}]*fill: #384e6c;/);
  assert.match(exported, /<\/defs><style type="text\/css">[\s\S]*<\/style><rect class="diagram-export-bg" x="0" y="0" width="640" height="360" rx="8"\/>/);
});

test('复审5：MSW 两人不同切分发布/换轮递增版本并重绑命题，旧版重复提交 3001 与错撤回 ID 9003 对齐真库', async () => {
  // 标注员甲（id=2）在 Doc 103 拆分 seg_2 为 7 段并补标保存（v3 -> v4 seg -> v5 prop）
  const storeA = useAnnotationStore();
  await storeA.loadWorkbench(1, 103);
  assert.equal(storeA.splitSegmentLocal('seg_2', true), true);
  for (const p of storeA.propositions.filter((item) => !item.labelCode)) {
    storeA.updatePropositionLabelLocal(p.id, 'SM', 'SM-C');
  }
  assert.equal(await storeA.saveAllDirty(), true);
  assert.equal(storeA.version, 5);
  assert.equal(storeA.segments.length, 7);

  // 标注员乙（id=6）保持 6 段并将 P3 标为 GF 保存（v3 -> v4）
  setSession('annotator2', 6, '标注员乙');
  setActivePinia(createPinia());
  const storeB = useAnnotationStore();
  await storeB.loadWorkbench(1, 103);
  assert.equal(storeB.segments.length, 6);
  storeB.updatePropositionLabelLocal('prop_3', 'GF', null);
  assert.equal(await storeB.savePropositions(), true);
  assert.equal(storeB.version, 4);

  // 显式选用标注员甲（id=2）的 7 段候选发布统一切分
  const utVer = publishMockUniformSegmentation(103, 1, { sourceUserId: 2 });
  assert.equal(utVer, 'ut-2026-103');

  // 乙用旧版本 v4 保存命题必须命中 409/3001（发布已将乙版本推升至 v5）
  await assert.rejects(
    () => savePropositions(103, { expectedVersion: 4, propositions: storeB.propositions }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 3001,
  );

  // 乙重载至 v5：统一切分采用 u_1..u_7；未变区间 P3 保留 GF，被拆分的原 S2 已清空并恢复为 2 条待标命题
  await storeB.loadWorkbench(1, 103);
  assert.equal(storeB.version, 5);
  assert.equal(storeB.segments[0].id, 'u_1');
  assert.equal(storeB.segments.length, 7);
  assert.equal(storeB.recoveredDraft, true);
  assert.equal(storeB.propositions.find((p) => p.id === 'prop_3')?.labelCode, 'GF');
  assert.equal(storeB.propositions.filter((p) => !p.labelCode).length, 2);

  // 乙补标并提交（v5 -> v6 prop -> v7 submit）
  for (const p of storeB.propositions.filter((item) => !item.labelCode)) {
    storeB.updatePropositionLabelLocal(p.id, 'SF', null);
  }
  assert.equal(await storeB.submitCurrentRound(), true);
  assert.equal(storeB.version, 7);

  // 切回甲：旧版本 v5 写命题必须 409/3001；重载至 v6，全部 7 条命题已重绑到 u_1..u_7 且无误报恢复
  setSession('annotator', 2, '标注员甲');
  setActivePinia(createPinia());
  const storeAReload = useAnnotationStore();
  await storeAReload.loadWorkbench(1, 103);
  assert.equal(storeAReload.version, 6);
  assert.equal(storeAReload.segments[0].id, 'u_1');
  assert.equal(storeAReload.recoveredDraft, false);
  assert.equal(await storeAReload.submitCurrentRound(), true);
  assert.equal(storeAReload.version, 7);

  // 换轮开启关系轮：递增版本（v7 -> v8）、写入冻结命题 fp_1..fp_7、清空旧提交句柄
  switchMockToRelationRound(103, 1, { sourceUserId: 2 });
  await assert.rejects(
    () => saveRelations(103, { expectedVersion: 7, relations: [] }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 3001,
  );
  await storeAReload.loadWorkbench(1, 103);
  assert.equal(storeAReload.version, 8);
  assert.equal(storeAReload.round, AnnotationRound.RELATION);
  assert.equal(storeAReload.activeSubmissionId, null);
  assert.equal(storeAReload.propositions[0].id, 'fp_1');
  assert.equal(storeAReload.canEditRelations, true);

  // 对齐真库错误码：已提交后携旧版本重复提交返回 409/3001（携当前版本返回 409/2002）
  const wb101 = await getWorkbench(1, 101);
  assert.equal(wb101.version, 3);
  const sub101 = await submitAnnotation(101, {
    expectedVersion: 3,
    round: AnnotationRound.PROPOSITION,
  });
  assert.equal(sub101.version, 4);

  await assert.rejects(
    () => submitAnnotation(101, { expectedVersion: 3, round: AnnotationRound.PROPOSITION }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 3001,
  );
  await assert.rejects(
    () => submitAnnotation(101, { expectedVersion: 4, round: AnnotationRound.PROPOSITION }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 2002,
  );

  // 当前版本携不存在的 submissionId 撤回返回 404/9003；携旧版本撤回返回 409/3001
  await assert.rejects(
    () => withdrawAnnotation(101, { submissionId: 999999, expectedVersion: 4 }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );
  await assert.rejects(
    () => withdrawAnnotation(101, { submissionId: sub101.submission.submissionId, expectedVersion: 3 }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 3001,
  );
});

test('二审1：重复文本“前。甲。甲。”乱序重切后命题 PUT 501 中断，重载保留原 segmentId 且不互换 SF/SM；新区间避开旧 ID 且不误连旧关系', async () => {
  // 1) 纯函数验证：乱序 segmentId（seg_1, seg_3, seg_2）在相同区间重切时必须原样复用，避免中断重载错位
  const text = '前。甲。甲。';
  const orderedWithSwappedIds = {
    segments: [
      { id: 'seg_1', charStart: 0, charEnd: 2 },
      { id: 'seg_3', charStart: 2, charEnd: 4 },
      { id: 'seg_2', charStart: 4, charEnd: 6 },
    ],
    propositions: [
      { id: 'prop_1', code: 'P1', segmentId: 'seg_1', text: '前。', labelCode: 'IS', subLabelCode: null },
      { id: 'prop_3', code: 'P3', segmentId: 'seg_3', text: '甲。', labelCode: 'SF', subLabelCode: null },
      { id: 'prop_2', code: 'P2', segmentId: 'seg_2', text: '甲。', labelCode: 'SM', subLabelCode: null },
    ],
    relations: [],
  };
  const reSplit = computeSentenceBoundarySegments(text, 0, text.length, true);
  const synced = replaceAllSegmentsWithSync(orderedWithSwappedIds, reSplit, text, 0, text.length);
  assert.deepEqual(
    synced.segments.map((s) => s.id),
    ['seg_1', 'seg_3', 'seg_2'],
  );
  assert.equal(
    recoverPropositions(synced.segments, orderedWithSwappedIds.propositions, text, 0, text.length),
    null,
  );

  // 2) 纯函数验证：区间变更时新增 segmentId / propId 均避开全部旧 ID，被移除命题的旧关系必须裁剪而非误连新建命题
  const mergedBefore = {
    segments: [
      { id: 'seg_1', charStart: 0, charEnd: 4 },
      { id: 'seg_2', charStart: 4, charEnd: 6 },
    ],
    propositions: [
      { id: 'prop_1', code: 'P1', segmentId: 'seg_1', text: '前。甲。', labelCode: 'SF', subLabelCode: null },
      { id: 'prop_2', code: 'P2', segmentId: 'seg_2', text: '甲。', labelCode: 'SM', subLabelCode: null },
    ],
    relations: [
      {
        id: 'rel_1',
        code: 'R1',
        type: DirectedAnnotationRelation.type.S,
        fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_1' },
        toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      },
    ],
  };
  const splitSynced = replaceAllSegmentsWithSync(mergedBefore, reSplit, text, 0, text.length);
  assert.deepEqual(
    splitSynced.segments.map((s) => s.id),
    ['seg_3', 'seg_4', 'seg_2'],
  );
  assert.deepEqual(
    splitSynced.propositions.map((p) => ({ id: p.id, seg: p.segmentId, label: p.labelCode })),
    [
      { id: 'prop_3', seg: 'seg_3', label: null },
      { id: 'prop_4', seg: 'seg_4', label: null },
      { id: 'prop_2', seg: 'seg_2', label: 'SM' },
    ],
  );
  assert.equal(splitSynced.relations.length, 0);

  // 若切分落盘但命题 PUT 中断，recoverPropositions 仅保留 [4,6) 的 SM，[0,2) 与 [2,4) 置空待标
  const recovered = recoverPropositions(splitSynced.segments, mergedBefore.propositions, text, 0, text.length);
  assert.ok(recovered);
  assert.deepEqual(
    recovered.map((p) => ({ seg: p.segmentId, text: p.text, label: p.labelCode })),
    [
      { seg: 'seg_3', text: '前。', label: null },
      { seg: 'seg_4', text: '甲。', label: null },
      { seg: 'seg_2', text: '甲。', label: 'SM' },
    ],
  );

  // 3) Store + MSW 全链路复现：先拆出 seg_1/seg_3/seg_2 并标 IS/SF/SM 保存，再重切且让命题 PUT 501，重载验证无静默互换
  let docVersion = 0;
  let serverSegments = [{ id: 'seg_1', charStart: 0, charEnd: 6 }];
  let serverProps: AnnotationProposition[] = [];
  let failNextPropPut = false;

  const baseWb = await getWorkbench(1, 105);
  server.use(
    http.get('/api/v1/tasks/:taskId/documents/109/workbench', () =>
      HttpResponse.json({
        code: 0,
        message: 'ok',
        data: {
          ...baseWb,
          docId: 109,
          title: '重复文本中断恢复测试文书',
          textSnapshot: text,
          charStart: 0,
          charEnd: text.length,
          uniformTextVersion: null,
          version: docVersion,
          segments: serverSegments.map((s) => ({ ...s })),
          propositions: serverProps.map((p) => ({ ...p })),
          relations: [],
        },
      }),
    ),
    http.put('/api/v1/documents/109/segments', async ({ request }) => {
      const body = (await request.json()) as { expectedVersion: number; segments: typeof serverSegments };
      assert.equal(body.expectedVersion, docVersion);
      docVersion += 1;
      serverSegments = body.segments.map((s) => ({ ...s }));
      return HttpResponse.json({
        code: 0,
        message: 'ok',
        data: { version: docVersion, segments: serverSegments.map((s) => ({ ...s })) },
      });
    }),
    http.put('/api/v1/documents/109/propositions', async ({ request }) => {
      if (failNextPropPut) {
        failNextPropPut = false;
        return HttpResponse.json({ code: 3005, message: '模拟命题落盘中断', data: null }, { status: 501 });
      }
      const body = (await request.json()) as { expectedVersion: number; propositions: AnnotationProposition[] };
      assert.equal(body.expectedVersion, docVersion);
      docVersion += 1;
      serverProps = body.propositions.map((p) => ({ ...p }));
      return HttpResponse.json({
        code: 0,
        message: 'ok',
        data: { version: docVersion, propositions: serverProps.map((p) => ({ ...p })) },
      });
    }),
  );

  const store = useAnnotationStore();
  await store.loadWorkbench(1, 109);
  assert.equal(store.splitSegmentAtOffsetLocal('seg_1', 4, true), true);
  assert.equal(store.splitSegmentAtOffsetLocal('seg_1', 2, true), true);
  assert.deepEqual(
    store.segments.map((s) => [s.id, s.charStart, s.charEnd]),
    [
      ['seg_1', 0, 2],
      ['seg_3', 2, 4],
      ['seg_2', 4, 6],
    ],
  );
  const propBySeg = (segId: string): AnnotationProposition => {
    const found = store.propositions.find((p) => p.segmentId === segId);
    assert.ok(found, `missing prop for ${segId}`);
    return found;
  };
  assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_1').id, 'IS', null), true);
  assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_3').id, 'SF', null), true);
  assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_2').id, 'SM', null), true);
  assert.equal(await store.saveAllDirty(), true);

  // 触发按句分号一键重切，并强制让命题 PUT 失败 501（切分 PUT 已先成功）
  assert.equal(store.autoSplitBySentencesLocal(true), true);
  failNextPropPut = true;
  assert.equal(await store.saveAllDirty(), false);

  // 重载工作台：三段区间对应标签仍严格为 IS / SF / SM，绝不静默互换
  await store.loadWorkbench(1, 109);
  assert.deepEqual(
    store.segments.map((s) => [s.id, s.charStart, s.charEnd]),
    [
      ['seg_1', 0, 2],
      ['seg_3', 2, 4],
      ['seg_2', 4, 6],
    ],
  );
  const reloadedByRange = new Map(
    store.segments.map((seg) => [
      `${seg.charStart}:${seg.charEnd}`,
      store.propositions.find((p) => p.segmentId === seg.id)?.labelCode ?? null,
    ]),
  );
  assert.equal(reloadedByRange.get('0:2'), 'IS');
  assert.equal(reloadedByRange.get('2:4'), 'SF');
  assert.equal(reloadedByRange.get('4:6'), 'SM');
});

test('二审2：MSW 禁止重复发布与重复换轮清空关系、换轮推进 IN_REVIEW 并移除旧命题轮队列、旧撤回 ID 返回 404/9003', async () => {
  // 1) 已发布统一切分的文书禁止重复发布，且版本号不被推进
  const wb101Before = await getWorkbench(1, 101);
  assert.throws(() => publishMockUniformSegmentation(101, 1), /不允许重复发布/);
  assert.equal((await getWorkbench(1, 101)).version, wb101Before.version);

  // 2) Doc 103 首次发布成功，二次发布必须抛出且不递增版本
  const utVer = publishMockUniformSegmentation(103, 1);
  assert.equal(utVer, 'ut-2026-103');
  const wb103AfterPublish = await getWorkbench(1, 103);
  assert.throws(() => publishMockUniformSegmentation(103, 1), /不允许重复发布/);
  assert.equal((await getWorkbench(1, 103)).version, wb103AfterPublish.version);

  // 3) 甲、乙均提交后将甲置为 IN_REVIEW，换轮应推进 SUBMITTED+IN_REVIEW 并从待裁定队列移除旧命题轮记录
  const storeA = useAnnotationStore();
  await storeA.loadWorkbench(1, 103);
  assert.equal(await storeA.submitCurrentRound(), true);

  setSession('annotator2', 6, '标注员乙');
  setActivePinia(createPinia());
  const storeB = useAnnotationStore();
  await storeB.loadWorkbench(1, 103);
  assert.equal(await storeB.submitCurrentRound(), true);

  assert.equal(setMockSubmissionInReview(103, 1, 2), true);
  const queueBeforeSwitch = await listAdjudicationQueue({ taskId: 1 });
  assert.ok(
    queueBeforeSwitch.items.some((i) => i.docId === 103 && i.round === AnnotationRound.PROPOSITION),
  );

  switchMockToRelationRound(103, 1, { sourceUserId: 2 });
  const queueAfterSwitch = await listAdjudicationQueue({ taskId: 1 });
  assert.equal(
    queueAfterSwitch.items.some((i) => i.docId === 103 && i.round === AnnotationRound.PROPOSITION),
    false,
  );

  // 4) 关系轮已保存 1 条关系后，重复调用 switchMockToRelationRound 必须抛错，不得清空关系或递增版本
  setSession('annotator', 2, '标注员甲');
  setActivePinia(createPinia());
  const wbRel = await getWorkbench(1, 103);
  assert.equal(wbRel.round, AnnotationRound.RELATION);
  const keptRel: AnnotationRelation = {
    id: 'rel_keep',
    code: 'R1',
    type: DirectedAnnotationRelation.type.S,
    fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: wbRel.propositions[1].id },
    toRef: { kind: AnnotationRef.kind.PROPOSITION, id: wbRel.propositions[2].id },
  };
  const savedRel = await saveRelations(103, {
    expectedVersion: wbRel.version,
    relations: [keptRel],
  });
  assert.throws(() => switchMockToRelationRound(103, 1), /不允许重复换轮/);
  const wbRelAfter = await getWorkbench(1, 103);
  assert.equal(wbRelAfter.version, savedRel.version);
  assert.equal(wbRelAfter.relations.length, 1);
  assert.equal(wbRelAfter.relations[0].id, 'rel_keep');

  // 5) 撤回语义对齐真库：已撤回 ID 再次撤回与重提后撤回旧 ID 均返回 404/9003，IN_REVIEW 仍返回 409/4002
  const wb101 = await getWorkbench(1, 101);
  const sub1 = await submitAnnotation(101, {
    expectedVersion: wb101.version,
    round: AnnotationRound.PROPOSITION,
  });
  const withdrawn1 = await withdrawAnnotation(101, {
    submissionId: sub1.submission.submissionId,
    expectedVersion: sub1.version,
  });
  await assert.rejects(
    () =>
      withdrawAnnotation(101, {
        submissionId: sub1.submission.submissionId,
        expectedVersion: withdrawn1.version,
      }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );

  const sub2 = await submitAnnotation(101, {
    expectedVersion: withdrawn1.version,
    round: AnnotationRound.PROPOSITION,
  });
  await assert.rejects(
    () =>
      withdrawAnnotation(101, {
        submissionId: sub1.submission.submissionId,
        expectedVersion: sub2.version,
      }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );

  assert.equal(setMockSubmissionInReview(101, 1, 2), true);
  await assert.rejects(
    () =>
      withdrawAnnotation(101, {
        submissionId: sub2.submission.submissionId,
        expectedVersion: sub2.version,
      }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );
});

test('二审3：run-tests.mjs 目录创建与打包权限错误回退行为验证（mkdir/mkdtemp/build/清理失败/非权限错）', async () => {
  interface RunnerModule {
    isPermissionError: (error: unknown) => boolean;
    prepareBundlesWithFallback: (opts: {
      primaryRoot: string;
      fallbackRoot: string;
      buildIntoDir: (dir: string) => string[];
      mkdir: (path: string, options?: { recursive?: boolean }) => void;
      mkdtemp: (prefix: string) => string;
      rm: (path: string, options?: { recursive?: boolean; force?: boolean }) => void;
    }) => { dir: string; bundles: string[] };
  }
  const runnerUrl = pathToFileURL(resolve(process.cwd(), 'scripts', 'run-tests.mjs')).href;
  const runner = (await import(runnerUrl)) as RunnerModule;

  const permErr = (code: string, msg = code): NodeJS.ErrnoException =>
    Object.assign(new Error(msg), { code });

  assert.equal(runner.isPermissionError(permErr('EACCES')), true);
  assert.equal(runner.isPermissionError(permErr('EPERM')), true);
  assert.equal(runner.isPermissionError(permErr('EROFS')), true);
  assert.equal(runner.isPermissionError(new Error('Access is denied')), true);
  assert.equal(runner.isPermissionError(new Error('syntax error')), false);

  const primaryRoot = resolve(process.cwd(), '__test_primary_cache__');
  const fallbackRoot = resolve(process.cwd(), '__test_fallback_cache__');

  // 1) mkdirSync 遇 EACCES 回退到 fallbackRoot
  const mkdirCalls1: string[] = [];
  const res1 = runner.prepareBundlesWithFallback({
    primaryRoot,
    fallbackRoot,
    mkdir: (p) => {
      mkdirCalls1.push(p);
      if (p === primaryRoot) throw permErr('EACCES');
    },
    mkdtemp: (prefix) => `${prefix}ok1`,
    rm: () => undefined,
    buildIntoDir: (dir) => [join(dir, 'a.cjs')],
  });
  assert.deepEqual(mkdirCalls1, [primaryRoot, fallbackRoot]);
  assert.equal(res1.dir, join(fallbackRoot, 'xilitai-fe-test-ok1'));

  // 2) mkdtempSync 遇 EACCES 回退到 fallbackRoot
  const mkdtempCalls2: string[] = [];
  const res2 = runner.prepareBundlesWithFallback({
    primaryRoot,
    fallbackRoot,
    mkdir: () => undefined,
    mkdtemp: (prefix) => {
      mkdtempCalls2.push(prefix);
      if (dirname(prefix) === primaryRoot) throw permErr('EACCES');
      return `${prefix}ok2`;
    },
    rm: () => undefined,
    buildIntoDir: (dir) => [join(dir, 'b.cjs')],
  });
  assert.equal(mkdtempCalls2.length, 2);
  assert.equal(res2.dir, join(fallbackRoot, 'xilitai-fe-test-ok2'));

  // 3) buildIntoDir 遇 EPERM 且清理 rmSync 也抛 EACCES：清理异常被吞掉，仍成功回退
  const removed3: string[] = [];
  const res3 = runner.prepareBundlesWithFallback({
    primaryRoot,
    fallbackRoot,
    mkdir: () => undefined,
    mkdtemp: (prefix) => `${prefix}ok3`,
    rm: (p) => {
      removed3.push(p);
      throw permErr('EACCES', 'cleanup denied');
    },
    buildIntoDir: (dir) => {
      if (dirname(dir) === primaryRoot) throw permErr('EPERM');
      return [join(dir, 'c.cjs')];
    },
  });
  assert.deepEqual(removed3, [join(primaryRoot, 'run-ok3')]);
  assert.equal(res3.dir, join(fallbackRoot, 'xilitai-fe-test-ok3'));

  // 4) 非权限错误（如编译语法错）必须直接抛出，不静默触发回退
  let fallbackTouched = false;
  assert.throws(
    () =>
      runner.prepareBundlesWithFallback({
        primaryRoot,
        fallbackRoot,
        mkdir: (p) => {
          if (p === fallbackRoot) fallbackTouched = true;
        },
        mkdtemp: (prefix) => `${prefix}ok4`,
        rm: () => undefined,
        buildIntoDir: () => {
          throw new Error('TS syntax failure');
        },
      }),
    /TS syntax failure/,
  );
  assert.equal(fallbackTouched, false);
});

test('二审4：MSW 取消刷新恢复屏障在就绪前挂起 API 请求，就绪后无缝放行', async () => {
  let releaseBarrier: () => void = () => undefined;
  let barrierResolved = false;
  const barrierPromise = new Promise<void>((resolveBarrier) => {
    releaseBarrier = () => {
      barrierResolved = true;
      resolveBarrier();
    };
  });

  let fetchedAfterBarrier = false;
  server.use(
    http.get('/api/v1/tasks/:taskId/documents/101/workbench', ({ request }) => {
      fetchedAfterBarrier = barrierResolved;
      void request;
      return HttpResponse.json({
        code: 0,
        message: 'ok',
        data: {
          taskId: 1,
          docId: 101,
          title: '屏障验证',
          textSnapshot: '测试。',
          charStart: 0,
          charEnd: 3,
          round: AnnotationRound.PROPOSITION,
          uniformTextVersion: 'ut-1',
          version: 3,
          readOnly: false,
          activeSubmissionId: null,
          segments: [{ id: 'seg_1', charStart: 0, charEnd: 3 }],
          propositions: [],
          relations: [],
          labels: [],
        },
      });
    }),
  );

  registerMockWorkerReadyBarrier(() => barrierPromise);
  try {
    const reqPromise = getWorkbench(1, 101);
    await new Promise((r) => setTimeout(r, 20));
    assert.equal(fetchedAfterBarrier, false);
    releaseBarrier();
    const wb = await reqPromise;
    assert.equal(wb.docId, 101);
    assert.equal(fetchedAfterBarrier, true);
  } finally {
    registerMockWorkerReadyBarrier(null);
  }
});

test('终审1：重复文本“前。甲。甲。”乱序落盘 v2 后连续合并并正序重拆（直接保存、再次自动切分、仅合后两段）遇命题 PUT 501 重载均不串标', async () => {
  const text = '前。甲。甲。';
  const baseWb = await getWorkbench(1, 105);

  const setupRepeatedDoc = async () => {
    let docVersion = 0;
    let serverSegments = [{ id: 'seg_1', charStart: 0, charEnd: text.length }];
    let serverProps: AnnotationProposition[] = [];
    let failNextPropPut = false;

    server.use(
      http.get('/api/v1/tasks/:taskId/documents/110/workbench', () =>
        HttpResponse.json({
          code: 0,
          message: 'ok',
          data: {
            ...baseWb,
            docId: 110,
            title: '连续合并重拆中断恢复测试文书',
            textSnapshot: text,
            charStart: 0,
            charEnd: text.length,
            uniformTextVersion: null,
            version: docVersion,
            segments: serverSegments.map((s) => ({ ...s })),
            propositions: serverProps.map((p) => ({ ...p })),
            relations: [],
          },
        }),
      ),
      http.put('/api/v1/documents/110/segments', async ({ request }) => {
        const body = (await request.json()) as { expectedVersion: number; segments: typeof serverSegments };
        assert.equal(body.expectedVersion, docVersion);
        docVersion += 1;
        serverSegments = body.segments.map((s) => ({ ...s }));
        return HttpResponse.json({
          code: 0,
          message: 'ok',
          data: { version: docVersion, segments: serverSegments.map((s) => ({ ...s })) },
        });
      }),
      http.put('/api/v1/documents/110/propositions', async ({ request }) => {
        if (failNextPropPut) {
          failNextPropPut = false;
          return HttpResponse.json({ code: 3005, message: '模拟命题落盘中断', data: null }, { status: 501 });
        }
        const body = (await request.json()) as { expectedVersion: number; propositions: AnnotationProposition[] };
        assert.equal(body.expectedVersion, docVersion);
        docVersion += 1;
        serverProps = body.propositions.map((p) => ({ ...p }));
        return HttpResponse.json({
          code: 0,
          message: 'ok',
          data: { version: docVersion, propositions: serverProps.map((p) => ({ ...p })) },
        });
      }),
    );

    setActivePinia(createPinia());
    const store = useAnnotationStore();
    await store.loadWorkbench(1, 110);
    assert.equal(store.splitSegmentAtOffsetLocal('seg_1', 4, true), true);
    assert.equal(store.splitSegmentAtOffsetLocal('seg_1', 2, true), true);
    const propBySeg = (segId: string): AnnotationProposition => {
      const found = store.propositions.find((p) => p.segmentId === segId);
      assert.ok(found, `missing prop for ${segId}`);
      return found;
    };
    assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_1').id, 'IS', null), true);
    assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_3').id, 'SF', null), true);
    assert.equal(store.updatePropositionLabelLocal(propBySeg('seg_2').id, 'SM', null), true);
    assert.equal(await store.saveAllDirty(), true);
    await store.loadWorkbench(1, 110);
    assert.deepEqual(
      store.segments.map((s) => [s.id, s.charStart, s.charEnd]),
      [
        ['seg_1', 0, 2],
        ['seg_3', 2, 4],
        ['seg_2', 4, 6],
      ],
    );

    const readLabelsByRange = () =>
      new Map(
        store.segments.map((seg) => [
          `${seg.charStart}:${seg.charEnd}`,
          store.propositions.find((p) => p.segmentId === seg.id)?.labelCode ?? null,
        ]),
      );

    return {
      store,
      propBySeg,
      readLabelsByRange,
      triggerNextPropFail: () => {
        failNextPropPut = true;
      },
    };
  };

  // 路径 1：合并两次 -> 按正序手动重拆 -> 标 IS/SF/SM -> 直接 saveAllDirty() 且命题 PUT 501 -> 重载
  {
    const ctx = await setupRepeatedDoc();
    assert.equal(ctx.store.mergeSegmentLocal('seg_1'), true);
    assert.equal(ctx.store.mergeSegmentLocal('seg_1'), true);
    assert.equal(ctx.store.splitSegmentAtOffsetLocal('seg_1', 2, true), true);
    assert.equal(ctx.store.splitSegmentAtOffsetLocal(ctx.store.segments[1].id, 4, true), true);
    for (const [i, seg] of ctx.store.segments.entries()) {
      assert.equal(
        ctx.store.updatePropositionLabelLocal(ctx.propBySeg(seg.id).id, ['IS', 'SF', 'SM'][i], null),
        true,
      );
    }
    ctx.triggerNextPropFail();
    assert.equal(await ctx.store.saveAllDirty(), false);
    await ctx.store.loadWorkbench(1, 110);
    const labels = ctx.readLabelsByRange();
    assert.equal(labels.get('0:2'), 'IS');
    assert.equal(labels.get('2:4'), 'SF');
    assert.equal(labels.get('4:6'), 'SM');
  }

  // 路径 2：合并两次 -> 按正序手动重拆 -> 标 IS/SF/SM -> 再点一键自动切分 -> 命题 PUT 501 -> 重载
  {
    const ctx = await setupRepeatedDoc();
    assert.equal(ctx.store.mergeSegmentLocal('seg_1'), true);
    assert.equal(ctx.store.mergeSegmentLocal('seg_1'), true);
    assert.equal(ctx.store.splitSegmentAtOffsetLocal('seg_1', 2, true), true);
    assert.equal(ctx.store.splitSegmentAtOffsetLocal(ctx.store.segments[1].id, 4, true), true);
    for (const [i, seg] of ctx.store.segments.entries()) {
      assert.equal(
        ctx.store.updatePropositionLabelLocal(ctx.propBySeg(seg.id).id, ['IS', 'SF', 'SM'][i], null),
        true,
      );
    }
    assert.equal(ctx.store.autoSplitBySentencesLocal(true), true);
    ctx.triggerNextPropFail();
    assert.equal(await ctx.store.saveAllDirty(), false);
    await ctx.store.loadWorkbench(1, 110);
    const labels = ctx.readLabelsByRange();
    assert.equal(labels.get('0:2'), 'IS');
    assert.equal(labels.get('2:4'), 'SF');
    assert.equal(labels.get('4:6'), 'SM');
  }

  // 路径 3：仅合并后两段（seg_3 + seg_2）-> 一键自动切分 -> 命题 PUT 501 -> 重载（第二段不得误继承 SM）
  {
    const ctx = await setupRepeatedDoc();
    assert.equal(ctx.store.mergeSegmentLocal('seg_3'), true);
    assert.equal(ctx.store.autoSplitBySentencesLocal(true), true);
    ctx.triggerNextPropFail();
    assert.equal(await ctx.store.saveAllDirty(), false);
    await ctx.store.loadWorkbench(1, 110);
    const labels = ctx.readLabelsByRange();
    assert.equal(labels.get('0:2'), 'IS');
    assert.equal(labels.get('2:4'), 'SF');
    assert.equal(labels.get('4:6'), 'SM');
  }

  // 路径 4：首次切分 PUT 成功但命题 PUT 501 后，不重载继续编辑再拆出原 [4,6) 区间，旧锚点仍未提前丢失
  {
    const ctx = await setupRepeatedDoc();
    assert.equal(ctx.store.mergeSegmentLocal('seg_3'), true); // [2,6)
    assert.equal(ctx.store.splitSegmentAtOffsetLocal('seg_3', 3, true), true); // [2,3), [3,6)
    ctx.triggerNextPropFail();
    assert.equal(await ctx.store.saveAllDirty(), false); // PUT segments 成功，PUT propositions 501
    // 命题尚未成功落盘，此时继续拆分 [3,6) -> [3,4), [4,6)，旧锚点必须继续保护 seg_2 归属 [4,6)
    const tailSeg = ctx.store.segments[ctx.store.segments.length - 1];
    assert.equal(ctx.store.splitSegmentAtOffsetLocal(tailSeg.id, 4, true), true);
    ctx.triggerNextPropFail();
    assert.equal(await ctx.store.saveAllDirty(), false);
    await ctx.store.loadWorkbench(1, 110);
    const labels = ctx.readLabelsByRange();
    assert.equal(labels.get('0:2'), 'IS');
    assert.equal(labels.get('2:3'), null);
    assert.equal(labels.get('3:4'), null);
    assert.equal(labels.get('4:6'), 'SM');
    assert.equal(ctx.store.recoveredDraft, true);
  }
});

test('终审2：DEV+MSW 恢复失败时阻断业务请求透传代理、定时器无未捕获拒绝、保留失败态且重试恢复后正常放行', async () => {
  let startShouldFail = false;
  let startCalls = 0;
  let stopCalls = 0;
  const scheduledTimers: Array<() => void> = [];

  const controller = createMockWorkerRecoveryController<{ onUnhandledRequest: string }>({
    start: async () => {
      startCalls += 1;
      if (startShouldFail) {
        throw new Error('ServiceWorker registration failed');
      }
    },
    stop: () => {
      stopCalls += 1;
    },
    scheduleTimer: (fn) => {
      scheduledTimers.push(fn);
    },
  });

  let networkHits = 0;
  server.use(
    http.put('/api/v1/documents/101/propositions', async ({ request }) => {
      networkHits += 1;
      const body = (await request.json()) as { expectedVersion: number; propositions: AnnotationProposition[] };
      return HttpResponse.json({
        code: 0,
        message: 'ok',
        data: { version: body.expectedVersion + 1, propositions: body.propositions },
      });
    }),
  );

  await controller.start({ onUnhandledRequest: 'bypass' });
  assert.equal(controller.getState(), 'ready');
  assert.equal(startCalls, 1);

  const store = useAnnotationStore();
  await store.loadWorkbench(1, 101);
  store.updatePropositionLabelLocal('prop_3', 'GF', null);

  registerMockWorkerReadyBarrier(() => controller.ensureReady());
  try {
    // 模拟取消浏览器刷新后 worker.start 持续失败：定时器吸收拒绝不崩溃，但状态必须保留 failed
    startShouldFail = true;
    controller.handleBeforeUnload();
    assert.equal(controller.getState(), 'needs_recovery');
    assert.equal(scheduledTimers.length, 1);
    scheduledTimers.shift()?.();
    await new Promise((r) => setTimeout(r, 15));
    assert.equal(controller.getState(), 'failed');
    assert.equal(stopCalls, 1);

    // 恢复仍失败时发起保存：必须由屏障拦截并报 503，绝不可发出真实 fetch 透传到代理
    assert.equal(await store.savePropositions(), false);
    assert.equal(networkHits, 0);
    assert.equal(controller.getState(), 'failed');
    assert.equal(store.dirty.propositions, true);
    assert.equal(store.lastErrorCode, 503);
    assert.equal(store.lastError, MOCK_WORKER_RECOVERY_FAILED_MESSAGE);
    // 重试前会先调用 stop() 清理 MSW 2.x 失败后可能残留的 ENABLED 内部状态
    assert.equal(stopCalls, 2);

    // 恢复条件就绪后重试保存：先 stop() 重置再 start() 成功 -> 状态回 ready -> 请求正常发出落盘
    startShouldFail = false;
    assert.equal(await store.savePropositions(), true);
    assert.equal(controller.getState(), 'ready');
    assert.equal(networkHits, 1);
    assert.equal(store.dirty.propositions, false);
    assert.equal(stopCalls, 3);
  } finally {
    registerMockWorkerReadyBarrier(null);
  }

  // 注销屏障（模拟 VITE_USE_MOCK=false 真实后端模式）：请求直接放行不受 MSW 状态机影响
  store.updatePropositionLabelLocal('prop_3', 'SF', null);
  assert.equal(await store.savePropositions(), true);
  assert.equal(networkHits, 2);
});

test('M5 UC-10：支持和反对箭头停在目标外沿，嵌套目标与无向连线保持各自形态', () => {
  const props = ['p1', 'p2', 'p3'].map((id, i) => ({
    id, code: 'P' + (i + 1), segmentId: 's' + i, text: id, labelCode: 'SF', subLabelCode: null,
  }));
  const prop = (id: string) => ({ kind: AnnotationRef.kind.PROPOSITION, id });
  const rel = (id: string) => ({ kind: AnnotationRef.kind.RELATION, id });
  const { S, A, J, M } = DirectedAnnotationRelation.type;
  const relations: AnnotationRelation[] = [
    { id: 's', code: 'R1', type: S, fromRef: prop('p1'), toRef: prop('p3') },
    { id: 'a', code: 'R2', type: A, fromRef: prop('p2'), toRef: prop('p3') },
    { id: 'j', code: 'R3', type: J, fromRef: prop('p1'), toRef: prop('p2') },
    { id: 'm', code: 'R4', type: M, fromRef: prop('p1'), toRef: rel('j') },
    { id: 'i', code: 'R5', type: IdentityAnnotationRelation.type.I, memberRefs: [prop('p1'), prop('p2')] },
    { id: 'nested', code: 'R6', type: S, fromRef: prop('p3'), toRef: rel('j') },
    { id: 'set', code: 'R7', type: A, fromRef: prop('p2'), toRef: rel('i') },
  ];
  const { nodes, edges } = computeArgumentDiagramLayout(props, relations, new Set());
  const arrows = edges.filter((edge) => edge.arrow);
  assert.deepEqual(arrows.map((edge) => edge.relId), ['s', 'a', 'nested', 'set']);
  for (const edge of arrows) {
    const target = nodes.find((n) => n.key === edge.toKey)!;
    const dx = edge.x2 - target.x;
    const dy = edge.y2 - target.y;
    const clearance = target.kind === 'PROPOSITION'
      ? Math.max(Math.abs(dx) - target.w / 2, Math.abs(dy) - target.h / 2)
      : target.relType === 'I'
        ? Math.max(Math.abs(dx) - 16, Math.abs(dy) - 13)
        : Math.hypot(dx, dy) - 15;
    assert.ok(clearance >= 3 && clearance <= 10, edge.id);
    assert.ok(Math.abs(dx * (edge.y1 - target.y) - dy * (edge.x1 - target.x)) < 1e-6);
    assert.ok(dy * (edge.y1 - target.y) > 0);
  }
});
