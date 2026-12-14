import { HttpResponse, delay, http } from 'msw';
import {
  AnnotationRef,
  AnnotationRound,
  AnnotationSubmissionIssue,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  LabelConfigItem,
  SubmissionStatus,
  type AdjudicationQueueItem,
  type AnnotationProposition,
  type AnnotationRelation,
  type AnnotationSegment,
  type AnnotationSubmission,
  type SavePropositionsRequest,
  type SaveRelationsRequest,
  type SaveSegmentsRequest,
  type SubmitAnnotationRequest,
  type WithdrawAnnotationRequest,
} from '@/api/generated';
import { validateSegmentsCoverage } from '@/utils/segmentation';
import { registerAnnotationMockController } from './annotationMockBridge';

interface MockDocumentDraft {
  taskId: number;
  docId: number;
  caseNo: string;
  cause: string;
  assignmentId: number;
  guideVersion: string;
  docVersion: string;
  uniformTextVersion: string;
  textSnapshot: string;
  round: AnnotationRound;
  version: number;
  updatedBy: number;
  updatedAt: string;
  readOnly: boolean;
  relationsEditable: boolean;
  labels: LabelConfigItem[];
  segments: AnnotationSegment[];
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
  latestSubmission: AnnotationSubmission | null;
}

const DEFAULT_LABELS: LabelConfigItem[] = [
  { code: 'SF', displayName: '个别事实判断', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 1 },
  { code: 'GF', displayName: '一般事实判断', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 2 },
  { code: 'SM', displayName: '个别规范判断', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 3 },
  { code: 'SM-C', displayName: '合同及合同解释', level: LabelConfigItem.level._2, parentCode: 'SM', category: LabelConfigItem.category.PROPOSITION, sortNo: 4 },
  { code: 'GM-L', displayName: '一般规范·法条', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 5 },
  { code: 'GM-I', displayName: '一般规范·法理', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 6 },
  { code: 'IS', displayName: '争议焦点', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 11 },
  { code: 'AS', displayName: '态度声明', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 12 },
  { code: 'SS', displayName: '总结性陈述', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 13 },
  { code: 'JG', displayName: '判决依据', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 14 },
  { code: 'JD', displayName: '判决结果', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 15 },
  { code: 'Non-O', displayName: '其他非论证', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 16 },
];

function buildInitialDraft(taskId = 1, docId = 101): MockDocumentDraft {
  const rawClauses = [
    '本案争议焦点在于被告逾期交货是否构成根本违约。',
    '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效，其中约定“标的物应于十日内交付验收”。',
    '被告未在约定期间内交付设备，经催告后仍未履行。',
    '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
    '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
    '综上，本院对原告要求被告承担违约责任的诉讼请求予以支持。',
  ];

  const textSnapshot = rawClauses.join('');
  const segments: AnnotationSegment[] = [];
  let cursor = 0;
  rawClauses.forEach((clause, idx) => {
    const start = cursor;
    const end = cursor + clause.length;
    segments.push({ id: `seg_${idx + 1}`, charStart: start, charEnd: end });
    cursor = end;
  });

  const propositions: AnnotationProposition[] = [
    { id: 'prop_1', code: 'P1', segmentId: 'seg_1', text: rawClauses[0], labelCode: 'IS', subLabelCode: null },
    { id: 'prop_2', code: 'P2', segmentId: 'seg_2', text: rawClauses[1], labelCode: 'SM', subLabelCode: 'SM-C' },
    { id: 'prop_3', code: 'P3', segmentId: 'seg_3', text: rawClauses[2], labelCode: 'SF', subLabelCode: null },
    { id: 'prop_4', code: 'P4', segmentId: 'seg_4', text: rawClauses[3], labelCode: 'GM-L', subLabelCode: null },
    { id: 'prop_5', code: 'P5', segmentId: 'seg_5', text: rawClauses[4], labelCode: 'SM', subLabelCode: null },
    { id: 'prop_6', code: 'P6', segmentId: 'seg_6', text: rawClauses[5], labelCode: 'AS', subLabelCode: null },
  ];

  const relations: AnnotationRelation[] = [
    {
      id: 'rel_1',
      code: 'R1',
      type: DirectedAnnotationRelation.type.J,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_3' },
    },
    {
      id: 'rel_2',
      code: 'R2',
      type: DirectedAnnotationRelation.type.M,
      fromRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_4' },
      toRef: { kind: AnnotationRef.kind.RELATION, id: 'rel_1' },
    },
    {
      id: 'rel_3',
      code: 'R3',
      type: DirectedAnnotationRelation.type.S,
      fromRef: { kind: AnnotationRef.kind.RELATION, id: 'rel_2' },
      toRef: { kind: AnnotationRef.kind.PROPOSITION, id: 'prop_5' },
    },
  ];

  return {
    taskId,
    docId,
    caseNo: '(2026)苏01民初101号',
    cause: '买卖合同纠纷',
    assignmentId: 5001,
    guideVersion: 'v1.2',
    docVersion: 'v1',
    uniformTextVersion: 'ut-2026-01',
    textSnapshot,
    round: AnnotationRound.RELATION,
    version: 3,
    updatedBy: 2,
    updatedAt: new Date().toISOString(),
    readOnly: false,
    relationsEditable: true,
    labels: DEFAULT_LABELS.map((item) => ({ ...item })),
    segments,
    propositions,
    relations,
    latestSubmission: null,
  };
}

function buildInitialQueue(): AdjudicationQueueItem[] {
  return [
    {
      taskId: 1,
      docId: 101,
      caseNo: '(2026)苏01民初101号',
      cause: '买卖合同纠纷',
      round: AnnotationRound.PROPOSITION,
      uniformTextVersion: 'ut-2026-01',
      submittedCount: 2,
      assignedCount: 2,
      latestSubmittedAt: '2026-12-14T09:30:00+08:00',
    },
    {
      taskId: 1,
      docId: 102,
      caseNo: '(2026)苏01民初102号',
      cause: '民间借贷纠纷',
      round: AnnotationRound.RELATION,
      uniformTextVersion: 'ut-2026-02',
      submittedCount: 2,
      assignedCount: 3,
      latestSubmittedAt: '2026-12-14T11:15:00+08:00',
    },
    {
      taskId: 2,
      docId: 201,
      caseNo: '(2026)苏01民终088号',
      cause: '建设工程施工合同纠纷',
      round: AnnotationRound.PROPOSITION,
      uniformTextVersion: 'ut-2026-03',
      submittedCount: 3,
      assignedCount: 3,
      latestSubmittedAt: '2026-12-14T14:20:00+08:00',
    },
  ];
}

const drafts = new Map<number, MockDocumentDraft>();
let queueItems: AdjudicationQueueItem[] = buildInitialQueue();
let nextSubmissionId = 9001;
let simulateUnavailable = false;

function getOrCreateDraft(docId: number, taskId = 1): MockDocumentDraft {
  const existing = drafts.get(docId);
  if (existing) {
    return existing;
  }
  const created = buildInitialDraft(taskId, docId);
  drafts.set(docId, created);
  return created;
}

function ok<T>(data: T) {
  return HttpResponse.json({ code: 0, message: '成功', data });
}

function fail(code: number, message: string, status: number, data: unknown = null) {
  return HttpResponse.json({ code, message, data }, { status });
}

function unavailableResponse() {
  return fail(3005, '标注接口在 M1 尚未开放持久化（模拟 501）', 501);
}

function versionConflictResponse(draft: MockDocumentDraft) {
  return fail(3001, '版本已更新，请刷新', 409, {
    currentVersion: draft.version,
    updatedBy: draft.updatedBy,
    updatedAt: draft.updatedAt,
  });
}

function detectRelationErrors(
  relations: AnnotationRelation[],
  propositions: AnnotationProposition[],
): { code: number; message: string } | null {
  const propIds = new Set(propositions.map((p) => p.id));
  const relIds = new Set(relations.map((r) => r.id));

  const exists = (ref: AnnotationRef): boolean =>
    ref.kind === AnnotationRef.kind.PROPOSITION ? propIds.has(ref.id) : relIds.has(ref.id);

  const adj = new Map<string, string[]>();
  const addEdge = (fromKey: string, toKey: string) => {
    const list = adj.get(fromKey) ?? [];
    list.push(toKey);
    adj.set(fromKey, list);
  };

  for (const rel of relations) {
    const selfKey = `R:${rel.id}`;
    if (rel.type === IdentityAnnotationRelation.type.I) {
      if (!Array.isArray(rel.memberRefs) || rel.memberRefs.length < 2) {
        return { code: 9002, message: `同一关系 ${rel.code} 至少需要两个成员` };
      }
      const seen = new Set<string>();
      for (const m of rel.memberRefs) {
        if (!exists(m)) {
          return { code: 9002, message: `关系 ${rel.code} 引用了不存在的端点 ${m.id}` };
        }
        const key = `${m.kind === AnnotationRef.kind.PROPOSITION ? 'P' : 'R'}:${m.id}`;
        if (key === selfKey) {
          return { code: 3002, message: `关系 ${rel.code} 存在自环引用` };
        }
        if (seen.has(key)) {
          return { code: 9002, message: `同一关系 ${rel.code} 存在重复成员` };
        }
        seen.add(key);
        addEdge(selfKey, key);
      }
    } else {
      if (!exists(rel.fromRef) || !exists(rel.toRef)) {
        return { code: 9002, message: `关系 ${rel.code} 引用了不存在的端点` };
      }
      const fromKey = `${rel.fromRef.kind === AnnotationRef.kind.PROPOSITION ? 'P' : 'R'}:${rel.fromRef.id}`;
      const toKey = `${rel.toRef.kind === AnnotationRef.kind.PROPOSITION ? 'P' : 'R'}:${rel.toRef.id}`;
      if (fromKey === toKey || fromKey === selfKey || toKey === selfKey) {
        return { code: 3002, message: `关系 ${rel.code} 存在自环` };
      }
      addEdge(fromKey, toKey);
      if (rel.fromRef.kind === AnnotationRef.kind.RELATION) addEdge(selfKey, fromKey);
      if (rel.toRef.kind === AnnotationRef.kind.RELATION) addEdge(selfKey, toKey);
    }
  }

  const state = new Map<string, number>();
  const hasCycle = (node: string): boolean => {
    state.set(node, 1);
    for (const next of adj.get(node) ?? []) {
      const st = state.get(next) ?? 0;
      if (st === 1) return true;
      if (st === 0 && hasCycle(next)) return true;
    }
    state.set(node, 2);
    return false;
  };

  for (const node of adj.keys()) {
    if ((state.get(node) ?? 0) === 0 && hasCycle(node)) {
      return { code: 3002, message: '关系图存在有向环或嵌套依赖环，已阻断保存' };
    }
  }
  return null;
}

function collectSubmissionIssues(
  draft: MockDocumentDraft,
  round: AnnotationRound,
): AnnotationSubmissionIssue[] {
  const issues: AnnotationSubmissionIssue[] = [];
  const segErr = validateSegmentsCoverage(draft.segments, draft.textSnapshot.length);
  if (segErr) {
    issues.push({ kind: AnnotationSubmissionIssue.kind.SEGMENT, id: null, message: segErr });
  }
  for (const prop of draft.propositions) {
    if (!prop.labelCode) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.PROPOSITION,
        id: prop.id,
        message: `命题 ${prop.code} 尚未选择要素标签`,
      });
    }
  }
  if (round === AnnotationRound.RELATION && draft.relations.length === 0) {
    issues.push({
      kind: AnnotationSubmissionIssue.kind.RELATION,
      id: null,
      message: '关系轮提交前至少需建立一条论证关系',
    });
  }
  const relErr = detectRelationErrors(draft.relations, draft.propositions);
  if (relErr) {
    issues.push({
      kind: AnnotationSubmissionIssue.kind.RELATION,
      id: null,
      message: relErr.message,
    });
  }
  return issues;
}

/** 仅供 DEV 联调面板使用：模拟他人并发写入导致服务端 version + 1，以真实触发 409 / 3001 */
export function simulateRemoteVersionBump(docId: number): number {
  const draft = getOrCreateDraft(docId);
  draft.version += 1;
  draft.updatedBy = 99;
  draft.updatedAt = new Date().toISOString();
  return draft.version;
}

/** 仅供 DEV 联调面板使用：切换模拟 501 / 3005（M1 后端空壳状态） */
export function setSimulateAnnotationUnavailable(enabled: boolean): void {
  simulateUnavailable = enabled;
}

export function isSimulateAnnotationUnavailable(): boolean {
  return simulateUnavailable;
}

/** 仅供 DEV 联调面板使用：重置所有标注 Mock 数据 */
export function resetAnnotationMockState(): void {
  drafts.clear();
  queueItems = buildInitialQueue();
  simulateUnavailable = false;
}

registerAnnotationMockController({
  bumpVersion: simulateRemoteVersionBump,
  setUnavailable: setSimulateAnnotationUnavailable,
  isUnavailable: isSimulateAnnotationUnavailable,
  reset: resetAnnotationMockState,
});

export const annotationHandlers = [
  http.get('/api/v1/tasks/:taskId/documents/:docId/workbench', async ({ params }) => {
    await delay(140);
    if (simulateUnavailable) return unavailableResponse();
    const taskId = Number(params.taskId);
    const docId = Number(params.docId);
    if (!Number.isInteger(taskId) || taskId < 1 || !Number.isInteger(docId) || docId < 1) {
      return fail(9002, 'taskId 或 docId 必须为正整数', 400);
    }
    const draft = getOrCreateDraft(docId, taskId);
    return ok({
      taskId: draft.taskId,
      docId: draft.docId,
      assignmentId: draft.assignmentId,
      guideVersion: draft.guideVersion,
      docVersion: draft.docVersion,
      uniformTextVersion: draft.uniformTextVersion,
      textSnapshot: draft.textSnapshot,
      charStart: 0,
      charEnd: draft.textSnapshot.length,
      round: draft.round,
      version: draft.version,
      readOnly: draft.readOnly,
      relationsEditable: draft.relationsEditable,
      labels: draft.labels,
      segments: draft.segments,
      propositions: draft.propositions,
      relations: draft.relations,
    });
  }),

  http.get('/api/v1/documents/:docId/segments', async ({ params }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    return ok({ version: draft.version, segments: draft.segments });
  }),

  http.put('/api/v1/documents/:docId/segments', async ({ params, request }) => {
    await delay(160);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    if (draft.readOnly) return fail(2002, '当前轮次已提交进入只读态，请先撤回', 409);
    const body = (await request.json()) as Partial<SaveSegmentsRequest>;
    if (typeof body.expectedVersion !== 'number' || body.expectedVersion < 0 || !Array.isArray(body.segments)) {
      return fail(9002, '缺少有效的 expectedVersion 或 segments', 400);
    }
    const segErr = validateSegmentsCoverage(body.segments, draft.textSnapshot.length);
    if (segErr) return fail(3003, segErr, 400);
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    draft.segments = body.segments;
    draft.version += 1;
    draft.updatedBy = 2;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, segments: draft.segments });
  }),

  http.get('/api/v1/documents/:docId/propositions', async ({ params }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    return ok({ version: draft.version, propositions: draft.propositions });
  }),

  http.put('/api/v1/documents/:docId/propositions', async ({ params, request }) => {
    await delay(160);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    if (draft.readOnly) return fail(2002, '当前轮次已提交进入只读态，请先撤回', 409);
    const body = (await request.json()) as Partial<SavePropositionsRequest>;
    if (typeof body.expectedVersion !== 'number' || body.expectedVersion < 0 || !Array.isArray(body.propositions)) {
      return fail(9002, '缺少有效的 expectedVersion 或 propositions', 400);
    }
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    draft.propositions = body.propositions;
    draft.version += 1;
    draft.updatedBy = 2;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, propositions: draft.propositions });
  }),

  http.get('/api/v1/documents/:docId/relations', async ({ params }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    return ok({ version: draft.version, relations: draft.relations });
  }),

  http.put('/api/v1/documents/:docId/relations', async ({ params, request }) => {
    await delay(160);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    if (draft.readOnly) return fail(2002, '当前轮次已提交进入只读态，请先撤回', 409);
    const body = (await request.json()) as Partial<SaveRelationsRequest>;
    if (typeof body.expectedVersion !== 'number' || body.expectedVersion < 0 || !Array.isArray(body.relations)) {
      return fail(9002, '缺少有效的 expectedVersion 或 relations', 400);
    }
    const relErr = detectRelationErrors(body.relations, draft.propositions);
    if (relErr) return fail(relErr.code, relErr.message, 400);
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    draft.relations = body.relations;
    draft.version += 1;
    draft.updatedBy = 2;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, relations: draft.relations });
  }),

  http.post('/api/v1/documents/:docId/submissions', async ({ params, request }) => {
    await delay(180);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    if (draft.readOnly) return fail(2002, '当前轮次已提交，请勿重复提交', 409);
    const body = (await request.json()) as Partial<SubmitAnnotationRequest>;
    if (typeof body.expectedVersion !== 'number' || !body.round) {
      return fail(9002, '缺少 expectedVersion 或 round', 400);
    }
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    const issues = collectSubmissionIssues(draft, body.round);
    if (issues.length > 0) {
      return fail(3004, `存在 ${issues.length} 项校验问题，请修正后再提交`, 400, { issues });
    }

    const now = new Date().toISOString();
    const submission: AnnotationSubmission = {
      submissionId: nextSubmissionId++,
      docId: draft.docId,
      round: body.round,
      version: draft.version,
      status: SubmissionStatus.SUBMITTED,
      submittedBy: 2,
      submittedAt: now,
    };
    draft.latestSubmission = submission;
    draft.readOnly = true;
    draft.version += 1;
    draft.updatedAt = now;

    const existingQueue = queueItems.find((item) => item.docId === draft.docId);
    if (existingQueue) {
      existingQueue.round = body.round;
      existingQueue.latestSubmittedAt = now;
    } else {
      queueItems.unshift({
        taskId: draft.taskId,
        docId: draft.docId,
        caseNo: draft.caseNo,
        cause: draft.cause,
        round: body.round,
        uniformTextVersion: draft.uniformTextVersion,
        submittedCount: 1,
        assignedCount: 2,
        latestSubmittedAt: now,
      });
    }
    return ok({ submission, version: draft.version });
  }),

  http.post('/api/v1/documents/:docId/submissions/withdraw', async ({ params, request }) => {
    await delay(160);
    if (simulateUnavailable) return unavailableResponse();
    const draft = getOrCreateDraft(Number(params.docId));
    const body = (await request.json()) as Partial<WithdrawAnnotationRequest>;
    if (typeof body.expectedVersion !== 'number' || typeof body.submissionId !== 'number') {
      return fail(9002, '缺少 submissionId 或 expectedVersion', 400);
    }
    if (!draft.latestSubmission || draft.latestSubmission.submissionId !== body.submissionId) {
      return fail(2004, '未找到可撤回的本人提交记录', 404);
    }
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    draft.latestSubmission = {
      ...draft.latestSubmission,
      status: SubmissionStatus.WITHDRAWN,
    };
    draft.readOnly = false;
    draft.version += 1;
    draft.updatedAt = new Date().toISOString();
    return ok({ submission: draft.latestSubmission, version: draft.version });
  }),

  http.get('/api/v1/adjudication/queue', async ({ request }) => {
    await delay(140);
    if (simulateUnavailable) return unavailableResponse();
    const url = new URL(request.url);
    const page = Math.max(1, Number(url.searchParams.get('page') ?? 1) || 1);
    const size = Math.min(100, Math.max(1, Number(url.searchParams.get('size') ?? 20) || 20));
    const taskIdParam = url.searchParams.get('taskId');
    const causeParam = (url.searchParams.get('cause') ?? '').trim();

    let filtered = queueItems.slice();
    if (taskIdParam) {
      const targetTaskId = Number(taskIdParam);
      if (Number.isFinite(targetTaskId)) {
        filtered = filtered.filter((item) => item.taskId === targetTaskId);
      }
    }
    if (causeParam) {
      filtered = filtered.filter(
        (item) => item.cause.includes(causeParam) || (item.caseNo ?? '').includes(causeParam),
      );
    }
    const start = (page - 1) * size;
    return ok({
      items: filtered.slice(start, start + size),
      total: filtered.length,
      page,
      size,
    });
  }),
];
