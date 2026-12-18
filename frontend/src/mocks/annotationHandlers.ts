import { HttpResponse, delay, http } from 'msw';
import {
  AnnotationRef,
  AnnotationRound,
  AnnotationSubmissionIssue,
  DirectedAnnotationRelation,
  LabelConfigItem,
  SubmissionStatus,
  type AdjudicationQueueItem,
  type AnnotationProposition,
  type AnnotationRelation,
  type AnnotationSegment,
  type AnnotationSubmission,
  type PublishSegmentationRequest,
  type ReviewDocument,
  type SavePropositionsRequest,
  type SaveRelationsRequest,
  type SaveSegmentsRequest,
  type SegmentationCandidate,
  type SubmitAnnotationRequest,
  type WithdrawAnnotationRequest,
} from '@/api/generated';
import { validateRelationsGraph } from '@/utils/relationGraph';
import { sliceSegmentText, validateSegmentsCoverage } from '@/utils/segmentation';
import { registerAnnotationMockController } from './annotationMockBridge';

interface MockDocumentDraft {
  userId: number;
  taskId: number;
  docId: number;
  caseNo: string;
  cause: string;
  assignmentId: number;
  guideVersion: string;
  docVersion: string;
  uniformTextVersion: string | null;
  textSnapshot: string;
  charStart: number;
  charEnd: number;
  round: AnnotationRound;
  version: number;
  updatedBy: number;
  updatedAt: string;
  readOnly: boolean;
  frozen: boolean;
  relationsEditable: boolean;
  labels: LabelConfigItem[];
  segments: AnnotationSegment[];
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
  submissions: AnnotationSubmission[];
}

interface MockQueueEntry {
  taskId: number;
  docId: number;
  caseNo: string | null;
  cause: string;
  round: AnnotationRound;
  uniformTextVersion: string | null;
  assignedCount: number;
  submittedAtByUser: Map<number, string>;
}

interface PublishedUniformRecord {
  version: string;
  segments: AnnotationSegment[];
}

export interface PublishUniformOptions {
  sourceUserId?: number;
  segments?: AnnotationSegment[];
  adjudicatorId?: number;
}

export interface SwitchRelationRoundOptions {
  sourceUserId?: number;
  frozenPropositions?: AnnotationProposition[];
  adjudicatorId?: number;
}

const ID_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;
const MOCK_USER_IDS: Record<string, number> = {
  admin: 1,
  annotator: 2,
  adjudicator: 3,
  teacher: 4,
  student: 5,
  annotator2: 6,
};

// 与 backend/src/main/resources/db/seed.sql 的 res_label_config、TaskService#insertDefaultLabels 及
// GuideDrawer.vue 逐码同显示名（SRS 表 93 / BR-B06 口径）；改这里必须同步这三处，见
// docs/decisions/2026-12-15-A-demo-accounts-and-doc-baseline.md。
const DEFAULT_LABELS: LabelConfigItem[] = [
  { code: 'SF', displayName: '个别事实判断', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 10 },
  { code: 'GF', displayName: '一般事实判断', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 20 },
  { code: 'SM', displayName: '实质理由', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 30 },
  { code: 'SM-C', displayName: '合同及合同解释', level: LabelConfigItem.level._2, parentCode: 'SM', category: LabelConfigItem.category.PROPOSITION, sortNo: 31 },
  { code: 'GM', displayName: '形式理由', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.PROPOSITION, sortNo: 40 },
  { code: 'GM-L', displayName: '法律条文', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 41 },
  { code: 'GM-I', displayName: '法律解释', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 42 },
  { code: 'GM-U', displayName: '习惯与行业惯例', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 43 },
  { code: 'GM-M', displayName: '道德与价值观念', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 44 },
  { code: 'GM-O', displayName: '其他', level: LabelConfigItem.level._2, parentCode: 'GM', category: LabelConfigItem.category.PROPOSITION, sortNo: 45 },
  { code: 'IS', displayName: '争议焦点', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 50 },
  { code: 'AS', displayName: '主张', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 51 },
  { code: 'SS', displayName: '支持性陈述', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 52 },
  { code: 'JG', displayName: '裁判结论', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 53 },
  { code: 'JD', displayName: '裁判理由说明', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 54 },
  { code: 'Non-O', displayName: '其他非论证单元', level: LabelConfigItem.level._1, parentCode: null, category: LabelConfigItem.category.NON_PROPOSITION, sortNo: 55 },
];

const RAW_CLAUSES = [
  '本案争议焦点在于被告逾期交货是否构成根本违约。',
  '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效，其中约定“标的物应于十日内交付验收”。',
  '被告未在约定期间内交付设备，经催告后仍未履行。',
  '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
  '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
  '综上，本院对原告要求被告承担违约责任的诉讼请求予以支持。',
];

function extractUserId(request: Request): number {
  const auth = request.headers.get('Authorization') ?? '';
  const match = auth.match(/^Bearer\s+mock\.([A-Za-z0-9_-]+)\./);
  if (match && match[1] in MOCK_USER_IDS) {
    return MOCK_USER_IDS[match[1]];
  }
  return 2;
}

function buildClausesSegments(rangeStart: number): AnnotationSegment[] {
  const segments: AnnotationSegment[] = [];
  let cursor = rangeStart;
  RAW_CLAUSES.forEach((clause, idx) => {
    const start = cursor;
    const end = cursor + clause.length;
    segments.push({ id: `seg_${idx + 1}`, charStart: start, charEnd: end });
    cursor = end;
  });
  return segments;
}

function rangeKey(seg: Pick<AnnotationSegment, 'charStart' | 'charEnd'>): string {
  return `${seg.charStart}:${seg.charEnd}`;
}

/** 对齐后端 AnnotationRoundService#alignPropositions：仅保留区间与原文未变的命题并重绑新 segmentId。 */
function alignDraftPropositions(
  draft: MockDocumentDraft,
  oldSegments: AnnotationSegment[],
  unifiedSegments: AnnotationSegment[],
): AnnotationProposition[] {
  const oldRangeBySegId = new Map<string, string>(oldSegments.map((s) => [s.id, rangeKey(s)]));
  const unifiedByRange = new Map<string, AnnotationSegment>(
    unifiedSegments.map((s) => [rangeKey(s), s]),
  );
  const kept: AnnotationProposition[] = [];
  for (const prop of draft.propositions) {
    const oldRange = oldRangeBySegId.get(prop.segmentId);
    if (!oldRange) continue;
    const targetSeg = unifiedByRange.get(oldRange);
    if (!targetSeg) continue;
    const expectedText = sliceSegmentText(
      draft.textSnapshot,
      draft.charStart,
      draft.charEnd,
      targetSeg.charStart,
      targetSeg.charEnd,
    );
    if (prop.text !== expectedText) continue;
    kept.push({ ...prop, segmentId: targetSeg.id });
  }
  return kept;
}

const publishedByDoc = new Map<number, PublishedUniformRecord>();
const roundByDoc = new Map<number, AnnotationRound>();
const frozenPropositionsByDoc = new Map<number, AnnotationProposition[]>();

function defaultUniformVersionForDoc(docId: number): string | null {
  // Doc 103（切分草稿 + 非零偏移样例）与 Doc 105（全新空白草稿 v0）默认未发布统一切分
  if (docId === 103 || docId === 105) return null;
  return `ut-2026-${String(docId).padStart(2, '0')}`;
}

function buildInitialDraft(userId: number, taskId: number, docId: number): MockDocumentDraft {
  // Doc 103 预留非零起始偏移样例，验证工作台 [charStart, charEnd) 兼容性
  const prefix = docId === 103 ? '（文书头部摘要）' : '';
  const bodyText = RAW_CLAUSES.join('');
  const textSnapshot = prefix + bodyText;
  const rangeStart = prefix.length;
  const rangeEnd = textSnapshot.length;

  const published = publishedByDoc.get(docId);
  const uniformTextVersion = published ? published.version : defaultUniformVersionForDoc(docId);

  // Doc 105 1:1 复现真实后端首次打开文书的初始态：version=0、单整段 s1、propositions=[]
  if (docId === 105 && !published) {
    const singleSeg: AnnotationSegment[] = [{ id: 's1', charStart: rangeStart, charEnd: rangeEnd }];
    return {
      userId,
      taskId,
      docId,
      caseNo: `(2026)苏01民初${docId}号`,
      cause: '买卖合同纠纷',
      assignmentId: 5000 + docId,
      guideVersion: 'v1.2',
      docVersion: 'v1',
      uniformTextVersion: null,
      textSnapshot,
      charStart: rangeStart,
      charEnd: rangeEnd,
      round: roundByDoc.get(docId) ?? AnnotationRound.PROPOSITION,
      version: 0,
      updatedBy: userId,
      updatedAt: new Date().toISOString(),
      readOnly: false,
      frozen: false,
      relationsEditable: false,
      labels: DEFAULT_LABELS.map((item) => ({ ...item })),
      segments: singleSeg,
      propositions: [],
      relations: [],
      submissions: [],
    };
  }

  const segments = published
    ? published.segments.map((s) => ({ ...s }))
    : buildClausesSegments(rangeStart);

  if (uniformTextVersion && !published) {
    publishedByDoc.set(docId, {
      version: uniformTextVersion,
      segments: segments.map((s) => ({ ...s })),
    });
  }

  const frozenCanonical = frozenPropositionsByDoc.get(docId);
  const propositions: AnnotationProposition[] = frozenCanonical
    ? frozenCanonical.map((p) => ({ ...p }))
    : published
      ? segments.map((seg, idx) => ({
          id: `prop_${idx + 1}`,
          code: `P${idx + 1}`,
          segmentId: seg.id,
          text: sliceSegmentText(textSnapshot, rangeStart, rangeEnd, seg.charStart, seg.charEnd),
          labelCode: idx === 0 ? 'IS' : idx === 1 ? 'SM' : idx === 2 ? 'SF' : idx === 3 ? 'GM' : idx === 4 ? 'SM' : 'AS',
          subLabelCode: idx === 1 ? 'SM-C' : idx === 3 ? 'GM-L' : null,
        }))
      : [
          { id: 'prop_1', code: 'P1', segmentId: 'seg_1', text: RAW_CLAUSES[0], labelCode: 'IS', subLabelCode: null },
          { id: 'prop_2', code: 'P2', segmentId: 'seg_2', text: RAW_CLAUSES[1], labelCode: 'SM', subLabelCode: 'SM-C' },
          { id: 'prop_3', code: 'P3', segmentId: 'seg_3', text: RAW_CLAUSES[2], labelCode: 'SF', subLabelCode: null },
          { id: 'prop_4', code: 'P4', segmentId: 'seg_4', text: RAW_CLAUSES[3], labelCode: 'GM', subLabelCode: 'GM-L' },
          { id: 'prop_5', code: 'P5', segmentId: 'seg_5', text: RAW_CLAUSES[4], labelCode: 'SM', subLabelCode: null },
          { id: 'prop_6', code: 'P6', segmentId: 'seg_6', text: RAW_CLAUSES[5], labelCode: 'AS', subLabelCode: null },
        ];

  // Doc 101（及奇数 docId）默认命题轮；Doc 102（及偶数 docId）默认关系轮（命题已冻结）
  const round =
    roundByDoc.get(docId) ?? (docId % 2 === 0 ? AnnotationRound.RELATION : AnnotationRound.PROPOSITION);
  const isRelationRound = round === AnnotationRound.RELATION;

  const relations: AnnotationRelation[] = isRelationRound && !frozenCanonical
    ? [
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
      ]
    : [];

  return {
    userId,
    taskId,
    docId,
    caseNo: `(2026)苏01民初${docId}号`,
    cause: docId === 102 ? '民间借贷纠纷' : '买卖合同纠纷',
    assignmentId: 5000 + docId,
    guideVersion: 'v1.2',
    docVersion: 'v1',
    uniformTextVersion,
    textSnapshot,
    charStart: rangeStart,
    charEnd: rangeEnd,
    round,
    version: 3,
    updatedBy: userId,
    updatedAt: new Date().toISOString(),
    readOnly: false,
    frozen: false,
    relationsEditable: isRelationRound,
    labels: DEFAULT_LABELS.map((item) => ({ ...item })),
    segments,
    propositions,
    relations,
    submissions: [],
  };
}

function buildInitialQueueMap(): Map<string, MockQueueEntry> {
  const entries: MockQueueEntry[] = [
    {
      taskId: 1,
      docId: 101,
      caseNo: '(2026)苏01民初101号',
      cause: '买卖合同纠纷',
      round: AnnotationRound.PROPOSITION,
      uniformTextVersion: 'ut-2026-101',
      assignedCount: 2,
      submittedAtByUser: new Map([[101, '2026-12-14T09:30:00+08:00']]),
    },
    {
      taskId: 1,
      docId: 102,
      caseNo: '(2026)苏01民初102号',
      cause: '民间借贷纠纷',
      round: AnnotationRound.RELATION,
      uniformTextVersion: 'ut-2026-102',
      assignedCount: 3,
      submittedAtByUser: new Map([[101, '2026-12-14T11:15:00+08:00'], [102, '2026-12-14T11:15:00+08:00']]),
    },
    {
      taskId: 2,
      docId: 201,
      caseNo: '(2026)苏01民终088号',
      cause: '建设工程施工合同纠纷',
      round: AnnotationRound.PROPOSITION,
      uniformTextVersion: 'ut-2026-201',
      assignedCount: 3,
      submittedAtByUser: new Map([[101, '2026-12-14T14:20:00+08:00'], [102, '2026-12-14T14:20:00+08:00']]),
    },
  ];
  const map = new Map<string, MockQueueEntry>();
  for (const e of entries) {
    map.set(queueKey(e.taskId, e.docId, e.round), e);
  }
  return map;
}

const drafts = new Map<string, MockDocumentDraft>();
// 对齐 res_document 的全局主键。打开另一个工作台不能改变已发出写请求的目标。
const taskByDocument = new Map<number, number>([
  [101, 1],
  [102, 1],
  [103, 1],
  [104, 1],
  [105, 1],
  [201, 2],
]);
let queueMap = buildInitialQueueMap();
let nextSubmissionId = 9001;
let simulateUnavailable = false;
const publishedVersionIdByDoc = new Map<number, number>([
  [101, 5001],
  [102, 5002],
  [104, 5004],
  [105, 5005],
  [201, 5021],
]);
let nextSegmentVersionId = 5010;

function draftKey(userId: number, taskId: number, docId: number): string {
  return `${userId}:${taskId}:${docId}`;
}

function queueKey(taskId: number, docId: number, round: AnnotationRound): string {
  return `${taskId}:${docId}:${round}`;
}

// 其它临时演示文书（如 999）默认归入任务 1。
function resolveTaskId(docId: number): number {
  return taskByDocument.get(docId) ?? 1;
}

function getOrCreateDraft(userId: number, taskId: number, docId: number): MockDocumentDraft {
  const key = draftKey(userId, taskId, docId);
  const existing = drafts.get(key);
  if (existing) return existing;
  const created = buildInitialDraft(userId, taskId, docId);
  drafts.set(key, created);
  return created;
}

function ok<T>(data: T) {
  return HttpResponse.json({ code: 0, message: '成功', data });
}

function fail(code: number, message: string, status: number, data: unknown = null) {
  return HttpResponse.json({ code, message, data }, { status });
}

function unavailableResponse() {
  return fail(3005, '标注域业务服务尚未开放（模拟 501）', 501);
}

function versionConflictResponse(draft: MockDocumentDraft) {
  return fail(3001, '版本已更新，请刷新', 409, {
    currentVersion: draft.version,
    updatedBy: draft.updatedBy,
    updatedAt: draft.updatedAt,
  });
}

function getNonPropositionCodes(labels: LabelConfigItem[]): Set<string> {
  return new Set(
    labels
      .filter((l) => l.category === LabelConfigItem.category.NON_PROPOSITION)
      .map((l) => l.code),
  );
}

function getPropositionLevel1Codes(labels: LabelConfigItem[]): Set<string> {
  return new Set(
    labels
      .filter(
        (l) =>
          l.level === LabelConfigItem.level._1 &&
          l.category === LabelConfigItem.category.PROPOSITION,
      )
      .map((l) => l.code),
  );
}

function validateLabelPair(
  labels: LabelConfigItem[],
  labelCode: string | null,
  subLabelCode: string | null,
  complete = false,
): string | null {
  if (labelCode === null) {
    if (subLabelCode !== null) return '未选择一级标签时不允许设置二级子标签';
    return complete ? '请标注一级标签' : null;
  }
  const primary = labels.find((l) => l.code === labelCode && l.level === LabelConfigItem.level._1);
  if (!primary) {
    return `非法的一级标签：${labelCode}`;
  }
  if (complete && labelCode === 'GM' && subLabelCode === null) {
    return 'GM 必须选择二级标签';
  }
  if (subLabelCode === null) return null;
  if (labelCode !== 'GM' && labelCode !== 'SM') {
    return `一级标签 ${labelCode} 不允许设置二级子标签`;
  }
  const sub = labels.find(
    (l) => l.code === subLabelCode && l.level === LabelConfigItem.level._2 && l.parentCode === labelCode,
  );
  return sub ? null : `二级子标签 ${subLabelCode} 不属于 ${labelCode}`;
}

function validatePropositionsList(
  propositions: unknown,
  draft: MockDocumentDraft,
): string | null {
  if (!Array.isArray(propositions)) return 'propositions 必须为数组';
  const segIds = new Set(draft.segments.map((s) => s.id));
  const seenIds = new Set<string>();
  const seenSegIds = new Set<string>();

  for (const raw of propositions) {
    if (!raw || typeof raw !== 'object') return '命题条目必须为对象';
    const prop = raw as Partial<AnnotationProposition>;
    if (typeof prop.id !== 'string' || !ID_PATTERN.test(prop.id)) return '命题 id 非法';
    if (seenIds.has(prop.id)) return `命题 ID 重复：${prop.id}`;
    seenIds.add(prop.id);

    if (typeof prop.code !== 'string' || prop.code.trim().length === 0 || prop.code.length > 32) {
      return `命题 ${prop.id} 的 code 非法`;
    }
    if (typeof prop.segmentId !== 'string' || !segIds.has(prop.segmentId)) {
      return `命题 ${prop.code} 引用了不存在的片段 ${String(prop.segmentId)}`;
    }
    if (seenSegIds.has(prop.segmentId)) {
      return `片段 ${prop.segmentId} 被多个命题重复绑定`;
    }
    seenSegIds.add(prop.segmentId);

    if (typeof prop.text !== 'string') return `命题 ${prop.code} 的 text 必须为字符串`;
    if (prop.labelCode !== null && typeof prop.labelCode !== 'string') return `命题 ${prop.code} 的 labelCode 非法`;
    if (prop.subLabelCode !== null && typeof prop.subLabelCode !== 'string') return `命题 ${prop.code} 的 subLabelCode 非法`;
    const lblErr = validateLabelPair(draft.labels, prop.labelCode ?? null, prop.subLabelCode ?? null, false);
    if (lblErr) return `命题 ${prop.code}：${lblErr}`;
  }
  return null;
}

function sameRanges(left: AnnotationSegment[], right: AnnotationSegment[]): boolean {
  if (left.length !== right.length) return false;
  for (let i = 0; i < left.length; i++) {
    if (left[i].charStart !== right[i].charStart || left[i].charEnd !== right[i].charEnd) {
      return false;
    }
  }
  return true;
}

function collectSubmissionIssues(
  draft: MockDocumentDraft,
  round: AnnotationRound,
): { issues: AnnotationSubmissionIssue[]; cycleMessage: string | null } {
  const issues: AnnotationSubmissionIssue[] = [];
  const published = publishedByDoc.get(draft.docId);

  if (
    !draft.uniformTextVersion ||
    !published ||
    published.version !== draft.uniformTextVersion ||
    !sameRanges(draft.segments, published.segments)
  ) {
    issues.push({
      kind: AnnotationSubmissionIssue.kind.DOCUMENT,
      id: null,
      message: '请先确认并采用已发布的统一切分版本',
    });
  }

  const segErr = validateSegmentsCoverage(draft.segments, draft.textSnapshot, {
    rangeStart: draft.charStart,
    rangeEnd: draft.charEnd,
    checkQuoteProtect: true,
    allowGaps: false,
  });
  if (segErr) {
    issues.push({ kind: AnnotationSubmissionIssue.kind.SEGMENT, id: null, message: segErr });
  }

  // 两次 PUT 之间可能中断。按切分反查，空命题数组也不能绕过提交校验。
  const bySegment = new Map(draft.propositions.map((p) => [p.segmentId, p]));
  for (const segment of draft.segments) {
    const prop = bySegment.get(segment.id);
    if (!prop) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.SEGMENT,
        id: segment.id,
        message: `片段 ${segment.id} 缺少对应命题，请重新载入并补齐标注`,
      });
    } else if (
      prop.text !==
      sliceSegmentText(
        draft.textSnapshot,
        draft.charStart,
        draft.charEnd,
        segment.charStart,
        segment.charEnd,
      )
    ) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.PROPOSITION,
        id: prop.id,
        message: `命题 ${prop.code} 与当前片段原文不一致，请重新载入并核对`,
      });
    }
  }
  const segIds = new Set(draft.segments.map((s) => s.id));
  for (const prop of draft.propositions) {
    if (!segIds.has(prop.segmentId)) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.PROPOSITION,
        id: prop.id,
        message: `命题 ${prop.code} 绑定了不存在的片段 ${prop.segmentId}`,
      });
    }
    const lblErr = validateLabelPair(draft.labels, prop.labelCode, prop.subLabelCode, true);
    if (lblErr) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.PROPOSITION,
        id: prop.id,
        message: `命题 ${prop.code}：${lblErr}`,
      });
    }
  }
  if (draft.propositions.length === 0) {
    issues.push({
      kind: AnnotationSubmissionIssue.kind.DOCUMENT,
      id: null,
      message: '请先完成至少一条命题',
    });
  }

  if (round === AnnotationRound.RELATION) {
    if (draft.relations.length === 0) {
      issues.push({
        kind: AnnotationSubmissionIssue.kind.RELATION,
        id: null,
        message: '关系轮请先建立论证关系',
      });
    }
  } else if (draft.relations.length > 0) {
    issues.push({
      kind: AnnotationSubmissionIssue.kind.RELATION,
      id: null,
      message: '命题轮不能包含关系',
    });
  }

  let cycleMessage: string | null = null;
  if (issues.length === 0 && draft.relations.length > 0) {
    const relErr = validateRelationsGraph(draft.relations, {
      propositions: draft.propositions,
      nonPropositionCodes: getNonPropositionCodes(draft.labels),
      propositionLevel1Codes: getPropositionLevel1Codes(draft.labels),
    });
    if (relErr) {
      if (relErr.code === 3002) {
        cycleMessage = relErr.message;
      } else {
        issues.push({
          kind: AnnotationSubmissionIssue.kind.RELATION,
          id: null,
          message: relErr.message,
        });
      }
    }
  }
  return { issues, cycleMessage };
}

function parsePositiveInt(raw: string | readonly string[] | undefined): number | null {
  const n = Number(raw);
  return Number.isInteger(n) && n >= 1 ? n : null;
}

function isValidVersion(v: unknown): v is number {
  return typeof v === 'number' && Number.isInteger(v) && v >= 0;
}

function isValidRound(r: unknown): r is AnnotationRound {
  return r === AnnotationRound.PROPOSITION || r === AnnotationRound.RELATION;
}

/** 仅供 DEV 联调面板与回归测试使用：模拟他人并发写入导致服务端 version + 1 */
export function simulateRemoteVersionBump(docId: number, taskId?: number, userId = 2): number {
  const resolvedTask = taskId ?? resolveTaskId(docId);
  const draft = getOrCreateDraft(userId, resolvedTask, docId);
  draft.version += 1;
  draft.updatedBy = 99;
  draft.updatedAt = new Date().toISOString();
  return draft.version;
}

/**
 * 仅供 DEV 联调面板与回归测试使用：模拟裁定者发布统一切分（对齐 AnnotationRoundService#publish）。
 * - 显式选用候选切分（customSegments 或指定 sourceUserId 的草稿，不再随意取首个草稿）；
 * - 分配统一片段 ID（u_1..u_n），对所有标注员草稿同步递增 version、按区间重绑/清理命题引用。
 */
export function publishMockUniformSegmentation(
  docId: number,
  taskId?: number,
  optionsOrSegments?: PublishUniformOptions | AnnotationSegment[],
): string {
  const resolvedTask = taskId ?? resolveTaskId(docId);
  const opts: PublishUniformOptions = Array.isArray(optionsOrSegments)
    ? { segments: optionsOrSegments }
    : (optionsOrSegments ?? {});
  const sourceUserId = opts.sourceUserId ?? 2;
  const adjudicatorId = opts.adjudicatorId ?? 3;
  const baseDraft = getOrCreateDraft(sourceUserId, resolvedTask, docId);

  // 对齐后端 AnnotationRoundService#publish：统一切分已发布或已进入关系轮时禁止重复发布
  if (
    publishedByDoc.has(docId) ||
    baseDraft.uniformTextVersion !== null ||
    roundByDoc.get(docId) === AnnotationRound.RELATION ||
    baseDraft.round === AnnotationRound.RELATION
  ) {
    throw new Error('统一切分已发布且已锁定，不允许重复发布');
  }

  const chosen = (opts.segments ?? baseDraft.segments).map((s) => ({ ...s }));
  const segErr = validateSegmentsCoverage(chosen, baseDraft.textSnapshot, {
    rangeStart: baseDraft.charStart,
    rangeEnd: baseDraft.charEnd,
    checkQuoteProtect: true,
    allowGaps: false,
  });
  if (segErr) {
    throw new Error(`发布统一切分失败：${segErr}`);
  }

  const unified: AnnotationSegment[] = chosen.map((seg, idx) => ({
    id: `u_${idx + 1}`,
    charStart: seg.charStart,
    charEnd: seg.charEnd,
  }));
  const version = `ut-2026-${String(docId).padStart(2, '0')}`;
  publishedByDoc.set(docId, { version, segments: unified.map((s) => ({ ...s })) });
  if (!publishedVersionIdByDoc.has(docId)) {
    publishedVersionIdByDoc.set(docId, nextSegmentVersionId++);
  }

  const now = new Date().toISOString();
  for (const draft of drafts.values()) {
    if (draft.docId === docId && draft.taskId === resolvedTask) {
      const oldSegments = draft.segments;
      draft.uniformTextVersion = version;
      draft.segments = unified.map((s) => ({ ...s }));
      draft.propositions = alignDraftPropositions(draft, oldSegments, unified);
      draft.version += 1;
      draft.updatedBy = adjudicatorId;
      draft.updatedAt = now;
    }
  }
  return version;
}

/**
 * 仅供 DEV 联调面板与回归测试使用：模拟命题轮定稿冻结后开启关系轮（对齐 AnnotationRoundService#openRelations）。
 * - 禁止在已处于关系轮时重复换轮（避免清空关系或无故推进版本）；
 * - 将全部标注员草稿升级至 RELATION 轮、写入统一冻结命题（fp_1..fp_n）、清空关系；
 * - 推进命题轮 SUBMITTED 与 IN_REVIEW 提交为 ADJUDICATED，移除旧命题轮待裁定队列项，并递增 version。
 */
export function switchMockToRelationRound(
  docId: number,
  taskId?: number,
  options: SwitchRelationRoundOptions = {},
): void {
  const resolvedTask = taskId ?? resolveTaskId(docId);
  const sourceUserId = options.sourceUserId ?? 2;
  const adjudicatorId = options.adjudicatorId ?? 3;
  const baseDraft = getOrCreateDraft(sourceUserId, resolvedTask, docId);

  if (
    roundByDoc.get(docId) === AnnotationRound.RELATION ||
    baseDraft.round === AnnotationRound.RELATION ||
    [...drafts.values()].some(
      (d) => d.docId === docId && d.taskId === resolvedTask && d.round === AnnotationRound.RELATION,
    )
  ) {
    throw new Error('当前文书已处于关系轮，不允许重复换轮');
  }

  if (!publishedByDoc.has(docId)) {
    publishMockUniformSegmentation(docId, resolvedTask, { sourceUserId, adjudicatorId });
  }
  const published = publishedByDoc.get(docId)!;
  const basePropBySeg = new Map(baseDraft.propositions.map((p) => [p.segmentId, p]));

  const canonical: AnnotationProposition[] = options.frozenPropositions
    ? options.frozenPropositions.map((p) => ({ ...p }))
    : published.segments.map((seg, idx) => {
        const matched = basePropBySeg.get(seg.id);
        const defaultLabel =
          idx === 0 ? 'IS' : idx === 1 ? 'SM' : idx === 2 ? 'SF' : idx === 3 ? 'GM' : idx === 4 ? 'SM' : 'AS';
        const defaultSub = idx === 1 ? 'SM-C' : idx === 3 ? 'GM-L' : null;
        const labelCode = matched?.labelCode ?? defaultLabel;
        const subLabelCode =
          matched?.labelCode
            ? matched.labelCode === 'GM' && !matched.subLabelCode
              ? 'GM-L'
              : matched.subLabelCode
            : defaultSub;
        return {
          id: `fp_${idx + 1}`,
          code: `P${idx + 1}`,
          segmentId: seg.id,
          text: sliceSegmentText(
            baseDraft.textSnapshot,
            baseDraft.charStart,
            baseDraft.charEnd,
            seg.charStart,
            seg.charEnd,
          ),
          labelCode,
          subLabelCode,
        };
      });

  frozenPropositionsByDoc.set(docId, canonical.map((p) => ({ ...p })));
  roundByDoc.set(docId, AnnotationRound.RELATION);
  // 移除已定稿的命题轮待裁定队列条目，对齐真实队列过滤
  queueMap.delete(queueKey(resolvedTask, docId, AnnotationRound.PROPOSITION));

  const now = new Date().toISOString();
  for (const draft of drafts.values()) {
    if (draft.docId === docId && draft.taskId === resolvedTask) {
      for (const sub of draft.submissions) {
        if (
          sub.round === AnnotationRound.PROPOSITION &&
          (sub.status === SubmissionStatus.SUBMITTED || sub.status === SubmissionStatus.IN_REVIEW)
        ) {
          sub.status = SubmissionStatus.ADJUDICATED;
        }
      }
      draft.round = AnnotationRound.RELATION;
      draft.readOnly = false;
      draft.relationsEditable = true;
      draft.segments = published.segments.map((s) => ({ ...s }));
      draft.propositions = canonical.map((p) => ({ ...p }));
      draft.relations = [];
      draft.version += 1;
      draft.updatedBy = adjudicatorId;
      draft.updatedAt = now;
    }
  }
}

/** 仅供 DEV 联调面板与回归测试使用：模拟裁定者已开始裁定，使后续撤回返回 409/4002 */
export function setMockSubmissionInReview(docId: number, taskId?: number, userId = 2): boolean {
  const resolvedTask = taskId ?? resolveTaskId(docId);
  const draft = drafts.get(draftKey(userId, resolvedTask, docId));
  if (!draft) return false;
  const target = [...draft.submissions]
    .reverse()
    .find((s) => s.submittedBy === userId && s.round === draft.round && s.status === SubmissionStatus.SUBMITTED);
  if (!target) return false;
  target.status = SubmissionStatus.IN_REVIEW;
  return true;
}

export function setSimulateAnnotationUnavailable(enabled: boolean): void {
  simulateUnavailable = enabled;
}

export function isSimulateAnnotationUnavailable(): boolean {
  return simulateUnavailable;
}

export function resetAnnotationMockState(): void {
  drafts.clear();
  publishedByDoc.clear();
  publishedVersionIdByDoc.clear();
  publishedVersionIdByDoc.set(101, 5001);
  publishedVersionIdByDoc.set(102, 5002);
  publishedVersionIdByDoc.set(104, 5004);
  publishedVersionIdByDoc.set(105, 5005);
  publishedVersionIdByDoc.set(201, 5021);
  nextSegmentVersionId = 5010;
  roundByDoc.clear();
  frozenPropositionsByDoc.clear();
  queueMap = buildInitialQueueMap();
  nextSubmissionId = 9001;
  simulateUnavailable = false;
}

/** 对齐后端 AnnotationRoundService.agreement：两人完全相同区间数 / 较大片段数 × 100（保留 2 位小数）。 */
function computeSegmentationAgreement(a: AnnotationSegment[], b: AnnotationSegment[]): number {
  const ranges = new Set(a.map((s) => `${s.charStart}:${s.charEnd}`));
  let matches = 0;
  for (const s of b) {
    const key = `${s.charStart}:${s.charEnd}`;
    if (ranges.delete(key)) matches += 1;
  }
  const denom = Math.max(a.length, b.length);
  return denom === 0 ? 0 : Math.round(((matches * 100) / denom) * 100) / 100;
}

registerAnnotationMockController({
  bumpVersion: (docId: number, taskId?: number, userId?: number) =>
    simulateRemoteVersionBump(docId, taskId, userId),
  publishUniformSegmentation: (docId: number, taskId?: number, sourceUserId?: number) =>
    publishMockUniformSegmentation(docId, taskId, { sourceUserId }),
  switchToRelationRound: (docId: number, taskId?: number, sourceUserId?: number) =>
    switchMockToRelationRound(docId, taskId, { sourceUserId }),
  setSubmissionInReview: (docId: number, taskId?: number, userId?: number) =>
    setMockSubmissionInReview(docId, taskId, userId),
  setUnavailable: setSimulateAnnotationUnavailable,
  isUnavailable: isSimulateAnnotationUnavailable,
  reset: resetAnnotationMockState,
});

export const annotationHandlers = [
  http.get('/api/v1/tasks/:taskId/documents/:docId/workbench', async ({ params, request }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const taskId = parsePositiveInt(params.taskId);
    const docId = parsePositiveInt(params.docId);
    if (!taskId || !docId) return fail(9002, 'taskId 或 docId 必须为正整数', 400);

    const userId = extractUserId(request);
    if (resolveTaskId(docId) !== taskId) return fail(2004, '文书不属于当前任务', 404);
    const draft = getOrCreateDraft(userId, taskId, docId);
    const activeSubmission = draft.frozen
      ? null
      : draft.submissions.find(
          (submission) =>
            submission.submittedBy === userId &&
            submission.round === draft.round &&
            submission.status === SubmissionStatus.SUBMITTED,
        )?.submissionId ?? null;
    return ok({
      taskId: draft.taskId,
      docId: draft.docId,
      assignmentId: draft.assignmentId,
      guideVersion: draft.guideVersion,
      docVersion: draft.docVersion,
      uniformTextVersion: draft.uniformTextVersion,
      textSnapshot: draft.textSnapshot,
      charStart: draft.charStart,
      charEnd: draft.charEnd,
      round: draft.round,
      version: draft.version,
      readOnly: draft.readOnly || draft.frozen,
      activeSubmissionId: activeSubmission,
      relationsEditable: !draft.frozen && draft.relationsEditable,
      labels: draft.labels,
      segments: draft.segments,
      propositions: draft.propositions,
      relations: draft.relations,
    });
  }),

  http.get('/api/v1/documents/:docId/segments', async ({ params, request }) => {
    await delay(80);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);
    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    return ok({ version: draft.version, segments: draft.segments });
  }),

  http.put('/api/v1/documents/:docId/segments', async ({ params, request }) => {
    await delay(110);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    const body = (await request.json().catch(() => null)) as Partial<SaveSegmentsRequest> | null;
    if (!body || !isValidVersion(body.expectedVersion) || !Array.isArray(body.segments)) {
      return fail(9002, '缺少有效的 expectedVersion 或 segments', 400);
    }
    if (draft.frozen) return fail(4002, '文书已定稿，不允许修改', 409);
    // 对齐后端 AnnotationWorkspaceService#edit：先 CAS 版本锁（409/3001），再校验轮次与统一切分锁定（409/2002）
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);
    if (draft.readOnly || draft.round === AnnotationRound.RELATION) {
      return fail(2002, '当前轮次或提交状态禁止修改切分', 409);
    }
    if (draft.uniformTextVersion !== null || publishedByDoc.has(docId)) {
      return fail(2002, '统一切分已发布，不能再修改切分', 409);
    }

    // 对齐后端 validateDraftSegments：草稿保存允许区间间隙，仍强制检查有序、无重叠、引号与代理对保护
    const segErr = validateSegmentsCoverage(body.segments, draft.textSnapshot, {
      rangeStart: draft.charStart,
      rangeEnd: draft.charEnd,
      checkQuoteProtect: true,
      allowGaps: true,
    });
    if (segErr) return fail(3003, segErr, 400);

    draft.segments = body.segments.map((s) => ({ ...s }));
    draft.version += 1;
    draft.updatedBy = userId;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, segments: draft.segments });
  }),

  http.get('/api/v1/documents/:docId/propositions', async ({ params, request }) => {
    await delay(80);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);
    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    return ok({ version: draft.version, propositions: draft.propositions });
  }),

  http.put('/api/v1/documents/:docId/propositions', async ({ params, request }) => {
    await delay(110);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    const body = (await request.json().catch(() => null)) as Partial<SavePropositionsRequest> | null;
    if (!body || !isValidVersion(body.expectedVersion) || !Array.isArray(body.propositions)) {
      return fail(9002, '缺少有效的 expectedVersion 或 propositions', 400);
    }
    if (draft.frozen) return fail(4002, '文书已定稿，不允许修改', 409);
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);
    if (draft.readOnly || draft.round === AnnotationRound.RELATION) {
      return fail(2002, '当前轮次或提交状态禁止修改命题', 409);
    }

    const propErr = validatePropositionsList(body.propositions, draft);
    if (propErr) return fail(9002, propErr, 400);

    draft.propositions = body.propositions.map((p) => ({ ...p }));
    draft.version += 1;
    draft.updatedBy = userId;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, propositions: draft.propositions });
  }),

  http.get('/api/v1/documents/:docId/relations', async ({ params, request }) => {
    await delay(80);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);
    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    return ok({ version: draft.version, relations: draft.relations });
  }),

  http.put('/api/v1/documents/:docId/relations', async ({ params, request }) => {
    await delay(110);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    const body = (await request.json().catch(() => null)) as Partial<SaveRelationsRequest> | null;
    if (!body || !isValidVersion(body.expectedVersion) || !Array.isArray(body.relations)) {
      return fail(9002, '缺少有效的 expectedVersion 或 relations', 400);
    }
    if (draft.frozen) return fail(4002, '文书已定稿，不允许修改', 409);
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);
    if (draft.readOnly || !draft.relationsEditable) {
      return fail(2002, '当前轮次或只读状态禁止编辑关系', 409);
    }

    const relErr = validateRelationsGraph(body.relations, {
      propositions: draft.propositions,
      nonPropositionCodes: getNonPropositionCodes(draft.labels),
      propositionLevel1Codes: getPropositionLevel1Codes(draft.labels),
    });
    if (relErr) return fail(relErr.code, relErr.message, 400);

    draft.relations = body.relations;
    draft.version += 1;
    draft.updatedBy = userId;
    draft.updatedAt = new Date().toISOString();
    return ok({ version: draft.version, relations: draft.relations });
  }),

  http.post('/api/v1/documents/:docId/submissions', async ({ params, request }) => {
    await delay(130);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    const body = (await request.json().catch(() => null)) as Partial<SubmitAnnotationRequest> | null;
    if (!body || !isValidVersion(body.expectedVersion) || !isValidRound(body.round)) {
      return fail(9002, '缺少有效的 expectedVersion 或合法 round 枚举', 400);
    }
    if (draft.frozen) return fail(4002, '文书已定稿，不允许提交', 409);
    // 对齐后端 AnnotationSubmissionService#submit：先版本锁（旧版本重复提交返回 409/3001），再查状态与轮次
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);
    if (draft.readOnly) return fail(2002, '当前轮次已提交，请勿重复提交', 409);
    if (body.round !== draft.round) {
      return fail(2002, `当前工作台处于 ${draft.round} 轮，不可提交 ${body.round} 轮`, 409);
    }

    const qk = queueKey(draft.taskId, draft.docId, body.round);
    const entry = queueMap.get(qk);
    if (entry && !entry.submittedAtByUser.has(userId) && entry.submittedAtByUser.size >= entry.assignedCount) {
      return fail(2002, '本轮分配的标注员已全部提交', 409);
    }

    const { issues, cycleMessage } = collectSubmissionIssues(draft, body.round);
    if (cycleMessage) {
      return fail(3002, cycleMessage, 400);
    }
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
      submittedBy: userId,
      submittedAt: now,
    };
    draft.submissions.push(submission);
    draft.readOnly = true;
    draft.version += 1;
    draft.updatedBy = userId;
    draft.updatedAt = now;

    if (entry) {
      entry.submittedAtByUser.set(userId, now);
    } else {
      queueMap.set(qk, {
        taskId: draft.taskId,
        docId: draft.docId,
        caseNo: draft.caseNo,
        cause: draft.cause,
        round: body.round,
        uniformTextVersion: draft.uniformTextVersion,
        assignedCount: 2,
        submittedAtByUser: new Map([[userId, now]]),
      });
    }
    return ok({ submission, version: draft.version });
  }),

  http.post('/api/v1/documents/:docId/submissions/withdraw', async ({ params, request }) => {
    await delay(120);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const userId = extractUserId(request);
    const draft = getOrCreateDraft(userId, resolveTaskId(docId), docId);
    const body = (await request.json().catch(() => null)) as Partial<WithdrawAnnotationRequest> | null;
    if (
      !body ||
      !isValidVersion(body.expectedVersion) ||
      typeof body.submissionId !== 'number' ||
      !Number.isInteger(body.submissionId) ||
      body.submissionId < 1
    ) {
      return fail(9002, '缺少有效的 submissionId 或 expectedVersion', 400);
    }
    if (draft.frozen) return fail(4002, '文书已定稿，不允许撤回', 409);
    // 对齐后端 AnnotationSubmissionService#withdraw：
    // 先版本锁（409/3001），再仅检索本人当前轮次的有效（非 WITHDRAWN）提交；
    // 已撤销的旧 ID、重提后的旧 ID 或未知 ID 均返回 404/9003；IN_REVIEW/ADJUDICATED 返回 409/4002。
    if (body.expectedVersion !== draft.version) return versionConflictResponse(draft);

    const activeEntry = [...draft.submissions]
      .reverse()
      .find(
        (s) =>
          s.submittedBy === userId &&
          s.round === draft.round &&
          s.status !== SubmissionStatus.WITHDRAWN,
      );
    if (!activeEntry || activeEntry.submissionId !== body.submissionId) {
      return fail(9003, '未找到本人当前轮次的提交', 404);
    }
    if (!draft.readOnly || activeEntry.status !== SubmissionStatus.SUBMITTED) {
      return fail(4002, '裁定已开始或文书已定稿，不允许撤回', 409);
    }

    activeEntry.status = SubmissionStatus.WITHDRAWN;
    draft.readOnly = false;
    draft.version += 1;
    draft.updatedBy = userId;
    draft.updatedAt = new Date().toISOString();

    const qk = queueKey(draft.taskId, draft.docId, activeEntry.round);
    const entry = queueMap.get(qk);
    if (entry) {
      entry.submittedAtByUser.delete(userId);
      if (entry.submittedAtByUser.size === 0) {
        queueMap.delete(qk);
      }
    }
    return ok({ submission: { ...activeEntry }, version: draft.version });
  }),

  http.get('/api/v1/adjudication/queue', async ({ request }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const url = new URL(request.url);
    const page = parsePositiveInt(url.searchParams.get('page') ?? '1');
    const size = parsePositiveInt(url.searchParams.get('size') ?? '20');
    const taskIdParam = url.searchParams.get('taskId');
    if (!page || !size || size > 100 || (taskIdParam !== null && !parsePositiveInt(taskIdParam))) {
      return fail(9002, '分页或任务参数非法', 400);
    }
    const causeParam = (url.searchParams.get('cause') ?? '').trim();

    let filtered: AdjudicationQueueItem[] = [...queueMap.values()]
      .filter((entry) => entry.submittedAtByUser.size > 0)
      .map((entry) => ({
        taskId: entry.taskId,
        docId: entry.docId,
        caseNo: entry.caseNo,
        cause: entry.cause,
        round: entry.round,
        uniformTextVersion: entry.uniformTextVersion,
        submittedCount: entry.submittedAtByUser.size,
        assignedCount: entry.assignedCount,
        latestSubmittedAt: [...entry.submittedAtByUser.values()].reduce((latest, time) =>
          Date.parse(time) > Date.parse(latest) ? time : latest,
        ),
      }));

    if (taskIdParam) filtered = filtered.filter((item) => item.taskId === Number(taskIdParam));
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

  // ── B 域统一切分发布三端点（annotation.listReviewDocuments / listSegmentationCandidates / publishSegmentation） ──
  http.get('/api/v1/documents/review', async ({ request }) => {
    await delay(80);
    if (simulateUnavailable) return unavailableResponse();
    const url = new URL(request.url);
    const taskIdParam = url.searchParams.get('taskId');
    if (taskIdParam !== null && !parsePositiveInt(taskIdParam)) {
      return fail(9002, 'taskId 非法', 400);
    }
    const causeParam = (url.searchParams.get('cause') ?? '').trim();

    const baseDocs: ReviewDocument[] = [
      {
        taskId: 1,
        docId: 103,
        caseNo: '(2026)苏01民初103号',
        cause: '买卖合同纠纷（待确认统一切分）',
        annotatorCount: 2,
        segmentVersionId: publishedVersionIdByDoc.get(103) ?? null,
      },
      {
        taskId: 1,
        docId: 101,
        caseNo: '(2026)苏01民初101号',
        cause: '买卖合同纠纷（命题轮含 P1/P1#2 分歧）',
        annotatorCount: 2,
        segmentVersionId: publishedVersionIdByDoc.get(101) ?? null,
      },
      {
        taskId: 1,
        docId: 102,
        caseNo: '(2026)苏01民初102号',
        cause: '民间借贷纠纷（关系轮裁定）',
        annotatorCount: 2,
        segmentVersionId: publishedVersionIdByDoc.get(102) ?? null,
      },
      {
        taskId: 1,
        docId: 104,
        caseNo: '(2026)苏01民初104号',
        cause: '买卖合同纠纷（零分歧一致样例）',
        annotatorCount: 2,
        segmentVersionId: publishedVersionIdByDoc.get(104) ?? null,
      },
      {
        taskId: 2,
        docId: 105,
        caseNo: '(2026)苏01民初105号',
        cause: '买卖合同纠纷（命题轮全员已提交）',
        annotatorCount: 2,
        segmentVersionId: publishedVersionIdByDoc.get(105) ?? 5005,
      },
    ];

    let items = baseDocs;
    if (taskIdParam) items = items.filter((d) => d.taskId === Number(taskIdParam));
    if (causeParam) {
      items = items.filter(
        (d) => d.cause.includes(causeParam) || (d.caseNo ?? '').includes(causeParam),
      );
    }
    return ok({ items });
  }),

  http.get('/api/v1/documents/:docId/segmentation-candidates', async ({ params }) => {
    await delay(80);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const taskId = resolveTaskId(docId);
    const draftA = getOrCreateDraft(2, taskId, docId);
    const draftB = getOrCreateDraft(6, taskId, docId);
    if (
      publishedByDoc.has(docId) ||
      publishedVersionIdByDoc.has(docId) ||
      draftA.uniformTextVersion !== null ||
      draftA.round === AnnotationRound.RELATION
    ) {
      return fail(4002, '统一切分已经发布', 409);
    }

    const candidates: SegmentationCandidate[] = [
      { annotatorId: 2, version: draftA.version, segments: draftA.segments.map((s) => ({ ...s })) },
      { annotatorId: 6, version: draftB.version, segments: draftB.segments.map((s) => ({ ...s })) },
    ];
    const consistency = computeSegmentationAgreement(candidates[0].segments, candidates[1].segments);
    return ok({ docId, consistency, candidates });
  }),

  http.post('/api/v1/documents/:docId/segmentation', async ({ params, request }) => {
    await delay(100);
    if (simulateUnavailable) return unavailableResponse();
    const docId = parsePositiveInt(params.docId);
    if (!docId) return fail(9002, 'docId 非法', 400);

    const body = (await request.json().catch(() => null)) as Partial<PublishSegmentationRequest> | null;
    if (!body || !body.expectedVersions || !Array.isArray(body.segments) || body.segments.length === 0) {
      return fail(9002, '缺少有效的 expectedVersions 或 segments', 400);
    }

    const taskId = resolveTaskId(docId);
    const draftA = getOrCreateDraft(2, taskId, docId);
    const draftB = getOrCreateDraft(6, taskId, docId);
    if (
      publishedByDoc.has(docId) ||
      publishedVersionIdByDoc.has(docId) ||
      draftA.uniformTextVersion !== null
    ) {
      return fail(4002, '统一切分已锁定', 409);
    }

    const currentVersions: Record<string, number> = {
      '2': draftA.version,
      '6': draftB.version,
    };
    const expectedKeys = Object.keys(body.expectedVersions);
    if (
      expectedKeys.length !== 2 ||
      body.expectedVersions['2'] !== currentVersions['2'] ||
      body.expectedVersions['6'] !== currentVersions['6']
    ) {
      return fail(4002, '切分已变化，请重新比对', 409);
    }

    const segErr = validateSegmentsCoverage(body.segments, draftA.textSnapshot, {
      rangeStart: draftA.charStart,
      rangeEnd: draftA.charEnd,
      checkQuoteProtect: true,
      allowGaps: false,
    });
    if (segErr) {
      return fail(3003, segErr, 400);
    }

    try {
      publishMockUniformSegmentation(docId, taskId, { segments: body.segments });
    } catch (err: unknown) {
      return fail(4002, err instanceof Error ? err.message : '统一切分发布失败', 409);
    }
    const segmentVersionId = publishedVersionIdByDoc.get(docId) ?? nextSegmentVersionId++;
    publishedVersionIdByDoc.set(docId, segmentVersionId);
    return ok({ docId, segmentVersionId });
  }),
];
