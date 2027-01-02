/**
 * 冲突裁定与定稿冻结 API（UC-13～16）。
 * 严格以 contracts/openapi.yaml 生成的 src/api/generated 类型为唯一契约来源：
 * - GET  /documents/{docId}/comparison          (adjudication.compare)
 * - POST /documents/{docId}/adjudications       (adjudication.decide)
 * - POST /documents/{docId}/proposition-freeze  (adjudication.freezeProposition)
 * - POST /documents/{docId}/freeze              (adjudication.freeze)
 */

import { request } from './http';
import {
  AdjudicationDecisionItem,
  AdjudicationRequest,
  AdjudicationRoundVO,
  ComparisonFormVO,
  ComparisonItemVO,
  ComparisonVO,
  FreezeSummaryVO,
  FreezeVO,
  IntervalIssueVO,
  type ComparisonSummaryVO,
  type ComparisonVersionVO,
  type FreezeRequest,
  type IntervalCheckVO,
  type PropositionFreezeVO,
} from './generated';

export type AdjudicationItemType = AdjudicationRequest.itemType;
export type AdjudicationDecisionAction = AdjudicationDecisionItem.decision;
export type AdjudicationRelationType = AdjudicationDecisionItem.relationType;
export type FreezeTaskStatus = FreezeVO.taskStatus;
export type ServerAdjudicationStage = ComparisonVO.stage;
export type IntervalIssueProblem = IntervalIssueVO.problem;

export {
  AdjudicationDecisionItem,
  AdjudicationRequest,
  AdjudicationRoundVO,
  ComparisonFormVO,
  ComparisonItemVO,
  ComparisonVO,
  FreezeVO,
  IntervalIssueVO,
};

export type { FreezeRequest };

export interface NormalizedComparisonVersion {
  versionId: number;
  annotatorId: number;
  annotatorName: string | null;
  round: number;
  submittedAt: string | null;
}

export interface NormalizedComparisonForm {
  versionId: number;
  present: boolean;
  text: string | null;
  labelCode: string | null;
  relationType: ComparisonFormVO.relationType | null;
  subjectKey: string | null;
  objectKey: string | null;
  memberKeys?: string[];
}

export interface NormalizedComparisonItem {
  itemKey: string;
  itemType: ComparisonItemVO.itemType;
  conflict: boolean;
  forms: NormalizedComparisonForm[];
}

export interface NormalizedComparisonSummary {
  totalItems: number;
  conflictItems: number;
  propositionConflicts: number;
  relationConflicts: number;
}

export interface NormalizedIntervalIssue {
  charStart: number;
  charEnd: number;
  problem: IntervalIssueVO.problem;
}

export interface NormalizedIntervalCheck {
  complete: boolean;
  segmentCount: number;
  propositionCount: number;
  issues: NormalizedIntervalIssue[];
}

export interface NormalizedComparison {
  docId: number;
  docNo: string | null;
  round: number;
  stage: ComparisonVO.stage | null;
  adjudicable: boolean | null;
  remainingCount: number | null;
  intervalCheck: NormalizedIntervalCheck | null;
  versions: NormalizedComparisonVersion[];
  items: NormalizedComparisonItem[];
  summary: NormalizedComparisonSummary;
  computedAt: string;
  freeze: NormalizedFreezeResult | null;
}

export interface NormalizedAdjudicationRound {
  docId: number;
  round: number;
  itemType: AdjudicationRoundVO.itemType;
  decidedCount: number;
  remainingCount: number;
  allDecided: boolean;
  updatedAt: string;
}

export interface NormalizedPropositionFreezeResult {
  docId: number;
  propSetVersionId: number;
  propositionCount: number;
  frozenAt: string;
}

/** 严格限定只消费 OpenAPI FreezeVO 声明的元数据字段，不臆测快照内部 JSON 结构。 */
export interface NormalizedFreezeResult {
  freezeId: number;
  docId: number;
  round: number;
  snapshotHash: string;
  propositionCount: number;
  relationCount: number;
  frozenAt: string;
  taskStatus: FreezeVO.taskStatus | null;
}

export interface CompareQuery {
  round?: number;
  includeUnchanged?: boolean;
}

const VALID_SERVER_STAGES = new Set<string>(Object.values(ComparisonVO.stage));
const VALID_INTERVAL_PROBLEMS = new Set<string>(Object.values(IntervalIssueVO.problem));

function normalizeIntervalCheck(raw: IntervalCheckVO | null | undefined): NormalizedIntervalCheck | null {
  if (!raw || typeof raw !== 'object') return null;
  const issues: NormalizedIntervalIssue[] = Array.isArray(raw.issues)
    ? raw.issues.map((issue) => ({
        charStart: Number(issue.charStart ?? 0),
        charEnd: Number(issue.charEnd ?? 0),
        problem:
          typeof issue.problem === 'string' && VALID_INTERVAL_PROBLEMS.has(issue.problem)
            ? (issue.problem as IntervalIssueVO.problem)
            : IntervalIssueVO.problem.UNMATCHED,
      }))
    : [];
  return {
    complete: Boolean(raw.complete),
    segmentCount: Number(raw.segmentCount ?? 0),
    propositionCount: Number(raw.propositionCount ?? 0),
    issues,
  };
}

function normalizeComparison(raw: ComparisonVO, fallbackDocId: number): NormalizedComparison {
  const versions: NormalizedComparisonVersion[] = (raw.versions ?? []).map((v: ComparisonVersionVO) => ({
    versionId: Number(v.versionId ?? 0),
    annotatorId: Number(v.annotatorId ?? 0),
    annotatorName: v.annotatorName ?? null,
    round: Number(v.round ?? raw.round ?? 1),
    submittedAt: v.submittedAt ?? null,
  }));

  const items: NormalizedComparisonItem[] = (raw.items ?? []).map((item: ComparisonItemVO) => ({
    itemKey: String(item.itemKey ?? ''),
    itemType: item.itemType ?? ComparisonItemVO.itemType.PROPOSITION,
    conflict: Boolean(item.conflict),
    forms: (item.forms ?? []).map((f: ComparisonFormVO) => ({
      versionId: Number(f.versionId ?? 0),
      present: Boolean(f.present),
      text: f.text ?? null,
      labelCode: f.labelCode ?? null,
      relationType: f.relationType ?? null,
      subjectKey: f.subjectKey ?? null,
      objectKey: f.objectKey ?? null,
      memberKeys: Array.isArray(f.memberKeys)
        ? f.memberKeys
            .map((key) => String(key ?? '').trim())
            .filter((key) => key.length > 0)
        : [],
    })),
  }));

  const rawSummary: ComparisonSummaryVO = raw.summary ?? {};
  const fallbackConflicts = items.filter((i) => i.conflict).length;

  const stage =
    typeof raw.stage === 'string' && VALID_SERVER_STAGES.has(raw.stage)
      ? (raw.stage as ComparisonVO.stage)
      : null;
  const adjudicable = typeof raw.adjudicable === 'boolean' ? raw.adjudicable : null;
  const remainingCount =
    typeof raw.remainingCount === 'number' && Number.isFinite(raw.remainingCount)
      ? raw.remainingCount
      : null;

  const freeze = normalizeFreezeSummary(raw.freeze);

  return {
    docId: Number(raw.docId ?? fallbackDocId),
    docNo: raw.docNo ?? null,
    round: Number(raw.round ?? 1),
    stage,
    adjudicable,
    remainingCount,
    intervalCheck: normalizeIntervalCheck(raw.intervalCheck),
    versions,
    items,
    summary: {
      totalItems: Number(rawSummary.totalItems ?? items.length),
      conflictItems: Number(rawSummary.conflictItems ?? fallbackConflicts),
      propositionConflicts: Number(rawSummary.propositionConflicts ?? 0),
      relationConflicts: Number(rawSummary.relationConflicts ?? 0),
    },
    computedAt: raw.computedAt ?? '',
    freeze,
  };
}

function normalizeRoundResult(
  raw: AdjudicationRoundVO,
  fallbackDocId: number,
  fallbackType: AdjudicationRequest.itemType,
): NormalizedAdjudicationRound {
  return {
    docId: Number(raw.docId ?? fallbackDocId),
    round: Number(raw.round ?? (fallbackType === AdjudicationRequest.itemType.RELATION ? 2 : 1)),
    itemType:
      raw.itemType ??
      (fallbackType === AdjudicationRequest.itemType.RELATION
        ? AdjudicationRoundVO.itemType.RELATION
        : AdjudicationRoundVO.itemType.PROPOSITION),
    decidedCount: Number(raw.decidedCount ?? 0),
    remainingCount: Number(raw.remainingCount ?? 0),
    allDecided: Boolean(raw.allDecided),
    updatedAt: raw.updatedAt ?? '',
  };
}

function normalizePropositionFreezeResult(
  raw: PropositionFreezeVO,
  fallbackDocId: number,
): NormalizedPropositionFreezeResult {
  return {
    docId: Number(raw.docId ?? fallbackDocId),
    propSetVersionId: Number(raw.propSetVersionId ?? 0),
    propositionCount: Number(raw.propositionCount ?? 0),
    frozenAt: raw.frozenAt ?? '',
  };
}

function normalizeFreezeResult(raw: FreezeVO, fallbackDocId: number): NormalizedFreezeResult {
  return {
    freezeId: Number(raw.freezeId ?? 0),
    docId: Number(raw.docId ?? fallbackDocId),
    round: Number(raw.round ?? 2),
    snapshotHash: String(raw.snapshotHash ?? ''),
    propositionCount: Number(raw.propositionCount ?? 0),
    relationCount: Number(raw.relationCount ?? 0),
    frozenAt: raw.frozenAt ?? '',
    taskStatus: raw.taskStatus ?? null,
  };
}

/** 把比对结果携带的冻结摘要（FreezeSummaryVO）映射为统一的 NormalizedFreezeResult。 */
function normalizeFreezeSummary(raw: FreezeSummaryVO | null | undefined): NormalizedFreezeResult | null {
  if (!raw) return null;
  const status = raw.taskStatus as FreezeVO.taskStatus | null | undefined;
  return {
    freezeId: Number(raw.freezeId ?? 0),
    docId: 0,
    round: 2,
    snapshotHash: String(raw.snapshotHash ?? ''),
    propositionCount: Number(raw.propositionCount ?? 0),
    relationCount: Number(raw.relationCount ?? 0),
    frozenAt: raw.frozenAt ?? '',
    taskStatus: status ?? null,
  };
}

/** adjudication.compare (UC-13)：多版本标注比对（含阶段、可裁状态、剩余分歧与区间检查） */
export async function compareDocument(
  docId: number,
  query: CompareQuery = {},
): Promise<NormalizedComparison> {
  const params = new URLSearchParams();
  if (typeof query.round === 'number' && Number.isInteger(query.round) && query.round >= 1) {
    params.set('round', String(query.round));
  }
  if (typeof query.includeUnchanged === 'boolean') {
    params.set('includeUnchanged', String(query.includeUnchanged));
  }
  const qs = params.toString();
  const raw = await request<ComparisonVO>(`/documents/${docId}/comparison${qs ? `?${qs}` : ''}`);
  return normalizeComparison(raw, docId);
}

/** adjudication.decide (UC-14 / UC-15)：提交命题轮或关系轮裁定 */
export async function submitAdjudication(
  docId: number,
  body: AdjudicationRequest,
): Promise<NormalizedAdjudicationRound> {
  const raw = await request<AdjudicationRoundVO>(`/documents/${docId}/adjudications`, {
    method: 'POST',
    body: JSON.stringify(body),
  });
  return normalizeRoundResult(raw, docId, body.itemType);
}

/** adjudication.freezeProposition (UC-16 第一阶段)：第一轮命题定稿并开启关系轮（无请求体） */
export async function freezePropositions(
  docId: number,
): Promise<NormalizedPropositionFreezeResult> {
  const raw = await request<PropositionFreezeVO>(`/documents/${docId}/proposition-freeze`, {
    method: 'POST',
  });
  return normalizePropositionFreezeResult(raw, docId);
}

/** adjudication.freeze (UC-16 第二阶段)：第二轮关系裁定完成后的最终冻结定稿 */
export async function freezeDocument(
  docId: number,
  body: FreezeRequest = {},
): Promise<NormalizedFreezeResult> {
  const raw = await request<FreezeVO>(`/documents/${docId}/freeze`, {
    method: 'POST',
    body: JSON.stringify(body),
  });
  return normalizeFreezeResult(raw, docId);
}
