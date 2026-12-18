/**
 * 裁定工作台状态推导纯函数模块：
 * - 校核各轮提交收齐状态（结合在办文书应交人数、待裁定队列实交数与比对版本数）；
 * - 严格验证全量比对（includeUnchanged=true）加载结果与条目完整性；
 * - 结合服务端权威字段（stage / adjudicable / remainingCount / intervalCheck）计算第一轮命题定稿与第二轮最终冻结门禁；
 * - 精确计算未保存修改（脏条目集合），区分明确业务拒绝与断网/结果未知异常；
 * - 区分 404 文书不存在（2004）与冻结接口未上线（404/9003、501、3005），4002 优先透传服务端原文。
 */

import {
  AdjudicationRequest,
  ComparisonVO,
  IntervalIssueVO,
  type AdjudicationDecisionItem,
  type NormalizedAdjudicationRound,
  type NormalizedComparison,
  type NormalizedComparisonItem,
  type NormalizedIntervalCheck,
} from '@/api/adjudication';
import type { AdjudicationQueueItem, ReviewDocumentItem } from '@/api/annotation';
import { getErrorMessage } from '@/api/errorMessages';
import { ApiError } from '@/api/http';
import { areDecisionsEquivalent } from './adjudicationRules';

export type AdjudicationStage = 'SEGMENTATION' | 'PROPOSITION' | 'RELATION' | 'FREEZE';

export type FullItemsLoadStatus = 'idle' | 'loading' | 'loaded' | 'failed';

export interface RoundFullItemsState {
  status: FullItemsLoadStatus;
  items: NormalizedComparisonItem[];
  expectedTotal: number | null;
  errorMessage: string | null;
}

export interface RoundSubmissionCompleteness {
  status: 'complete' | 'waiting' | 'unknown';
  submittedCount: number;
  expectedCount: number | null;
  isComplete: boolean;
  label: string;
  detail: string | null;
}

export interface FreezeReadiness {
  allowed: boolean;
  reasons: string[];
}

const DETAIL_ERROR_CODES = new Set([2002, 3002, 3003, 3004, 4001, 4002, 9002]);

export function createEmptyFullItemsState(): RoundFullItemsState {
  return {
    status: 'idle',
    items: [],
    expectedTotal: null,
    errorMessage: null,
  };
}

/** 校验全量比对快照是否已完整成功载入：状态必须为 loaded、条目数对齐 summary.totalItems 且键非空不重复。 */
export function isFullItemsSnapshotComplete(
  state: RoundFullItemsState,
  comparison: NormalizedComparison | null,
): boolean {
  if (!comparison || state.status !== 'loaded') return false;
  const expected = comparison.summary.totalItems;
  if (state.items.length !== expected) return false;
  const seen = new Set<string>();
  for (const item of state.items) {
    const key = (item.itemKey ?? '').trim();
    if (!key || seen.has(key)) return false;
    seen.add(key);
  }
  return true;
}

/** 判断异常是否属于网络断开、响应丢失或服务端 5xx 等“结果未知”情形。 */
export function isUncertainSubmitError(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  return error.status === 0 || error.status >= 500;
}

/** 区分服务端未上线冻结接口（501 / 3005 / 404+9003）与真正的文书不存在（404+2004）。 */
export function isFreezeEndpointUnavailable(error: unknown): boolean {
  if (!(error instanceof ApiError)) return false;
  if (error.status === 501 || error.code === 3005) return true;
  if (error.status === 404 && error.code === 9003) return true;
  return false;
}

export function formatAdjudicationError(error: unknown, fallback: string): string {
  if (error instanceof ApiError) {
    const serverMsg = error.message?.trim() ?? '';
    if (error.code === 4002 && serverMsg) {
      return serverMsg;
    }
    if (error.code === 2004) {
      return serverMsg || getErrorMessage(2004, '文书不存在');
    }
    const base = getErrorMessage(error.code, serverMsg || fallback);
    if (serverMsg && serverMsg !== base && DETAIL_ERROR_CODES.has(error.code)) {
      return `${base}：${serverMsg}`;
    }
    return base;
  }
  if (error instanceof Error && error.message.trim()) {
    return `${fallback}（${error.message.trim()}）`;
  }
  return fallback;
}

export function formatIntervalIssueLabel(problem: IntervalIssueVO.problem): string {
  switch (problem) {
    case IntervalIssueVO.problem.MISSING:
      return '缺失命题';
    case IntervalIssueVO.problem.DUPLICATE:
      return '重复命题';
    case IntervalIssueVO.problem.UNMATCHED:
      return '区间未对齐';
    default:
      return String(problem);
  }
}

export function formatServerStageLabel(stage: ComparisonVO.stage | null): string {
  switch (stage) {
    case ComparisonVO.stage.PROPOSITION_ADJUDICATION:
      return '第一轮命题裁定中';
    case ComparisonVO.stage.AWAITING_RELATION_SUBMISSION:
      return '命题已定稿，等待关系提交';
    case ComparisonVO.stage.RELATION_ADJUDICATION:
      return '第二轮关系裁定中';
    case ComparisonVO.stage.FROZEN:
      return '文书已最终冻结';
    default:
      return '状态同步中';
  }
}

export function evaluateRoundSubmissionCompleteness(params: {
  comparison: NormalizedComparison | null;
  queueItem: AdjudicationQueueItem | null;
  reviewDoc: ReviewDocumentItem | null;
  isHistoricalRound?: boolean;
}): RoundSubmissionCompleteness {
  const { comparison, queueItem, reviewDoc, isHistoricalRound = false } = params;
  const versionCount = comparison?.versions.length ?? 0;
  const expectedCount =
    typeof queueItem?.assignedCount === 'number' && queueItem.assignedCount > 0
      ? queueItem.assignedCount
      : typeof reviewDoc?.annotatorCount === 'number' && reviewDoc.annotatorCount > 0
        ? reviewDoc.annotatorCount
        : null;

  const effectiveSubmitted =
    queueItem && !isHistoricalRound
      ? Math.min(versionCount, queueItem.submittedCount)
      : versionCount;

  if (expectedCount === null) {
    return {
      status: 'unknown',
      submittedCount: effectiveSubmitted,
      expectedCount: null,
      isComplete: false,
      label: `已收到 ${effectiveSubmitted} 份（应交人数待核验）`,
      detail: '未能获取该文书的应交标注员人数，无法确认是否已收齐提交，已暂停不可逆操作；请刷新重试。',
    };
  }

  if (expectedCount < 2) {
    return {
      status: 'waiting',
      submittedCount: effectiveSubmitted,
      expectedCount,
      isComplete: false,
      label: `版本不足（${effectiveSubmitted} / ${expectedCount}）`,
      detail: '多版本比对与定稿至少需要 2 名标注员完成提交，当前分配人数不足。',
    };
  }

  if (effectiveSubmitted < expectedCount) {
    return {
      status: 'waiting',
      submittedCount: effectiveSubmitted,
      expectedCount,
      isComplete: false,
      label: `等待提交（${effectiveSubmitted} / ${expectedCount}）`,
      detail: `当前仅收到 ${effectiveSubmitted} / ${expectedCount} 位标注员提交，须全部收齐后方可确认一致或执行定稿。`,
    };
  }

  return {
    status: 'complete',
    submittedCount: effectiveSubmitted,
    expectedCount,
    isComplete: true,
    label: `已收齐（${effectiveSubmitted} / ${expectedCount}）`,
    detail: null,
  };
}

/** 计算指定轮次中存在未保存本地修改的条目键集合。 */
export function computeDirtyItemKeys(
  itemType: AdjudicationRequest.itemType,
  draftMap: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
  baselineMap: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
): string[] {
  const keys = new Set<string>([...Object.keys(draftMap), ...Object.keys(baselineMap)]);
  const dirty: string[] = [];
  for (const key of keys) {
    if (!areDecisionsEquivalent(itemType, draftMap[key], baselineMap[key])) {
      dirty.push(key);
    }
  }
  return dirty;
}

/**
 * 第一轮命题定稿并开启关系轮（POST /documents/{docId}/proposition-freeze）门禁双重校验：
 * - 零分歧也须显式确认；
 * - 严格校核服务端 stage=PROPOSITION_ADJUDICATION、adjudicable=true、remainingCount=0、intervalCheck.complete=true、全员收齐且无未保存草稿。
 */
export function evaluatePropositionFreezeReadiness(params: {
  isFrozen: boolean;
  isBusy: boolean;
  activeStage: AdjudicationStage;
  serverStage: ComparisonVO.stage | null;
  round1Comparison: NormalizedComparison | null;
  round1Completeness: RoundSubmissionCompleteness;
  round1LastResult: NormalizedAdjudicationRound | null;
  intervalCheck: NormalizedIntervalCheck | null;
  hasUnsavedRound1Changes: boolean;
  unverifiedRound1Submit: boolean;
  isRound1Historical: boolean;
}): FreezeReadiness {
  const reasons: string[] = [];

  if (params.isFrozen) {
    reasons.push('文书已最终冻结定稿');
  }
  if (params.isRound1Historical) {
    reasons.push('第一轮命题已完成定稿，请勿重复操作');
  }
  if (params.isBusy) {
    reasons.push('当前有请求正在处理中，请稍候');
  }
  if (params.activeStage !== 'PROPOSITION') {
    reasons.push('请在「第一轮 · 命题轮裁定」阶段执行命题定稿');
  }
  if (params.round1Comparison === null) {
    reasons.push('第一轮命题比对尚未加载');
  } else {
    if (params.round1Comparison.stage === null) {
      reasons.push('服务端比对响应缺少权威阶段字段（stage），无法确认当前处于命题裁定阶段，已暂停命题定稿；请刷新重查');
    } else if (params.round1Comparison.stage !== ComparisonVO.stage.PROPOSITION_ADJUDICATION) {
      reasons.push(
        `当前文书处于「${formatServerStageLabel(params.round1Comparison.stage)}」，不可执行第一轮命题定稿`,
      );
    }
    if (
      params.serverStage !== null &&
      params.serverStage !== ComparisonVO.stage.PROPOSITION_ADJUDICATION &&
      params.serverStage !== params.round1Comparison.stage
    ) {
      reasons.push(`当前文书处于「${formatServerStageLabel(params.serverStage)}」，不可重复执行第一轮命题定稿`);
    }
    if (params.round1Comparison.adjudicable === false) {
      reasons.push('服务端已锁定第一轮命题裁定，不可执行定稿');
    } else if (params.round1Comparison.adjudicable !== true) {
      reasons.push('服务端比对响应缺少可裁定状态字段（adjudicable），已暂停命题定稿；请刷新重查');
    }
    if (params.round1Comparison.remainingCount === null) {
      reasons.push('服务端比对响应缺少剩余未决分歧数（remainingCount），无法确认分歧已清零，已暂停命题定稿；请刷新重查');
    } else if (params.round1Comparison.remainingCount > 0) {
      reasons.push(`命题轮尚有 ${params.round1Comparison.remainingCount} 项未决分歧，请先裁定提交`);
    }
  }
  if (!params.round1Completeness.isComplete) {
    reasons.push(params.round1Completeness.detail ?? params.round1Completeness.label);
  }
  if (params.unverifiedRound1Submit) {
    reasons.push('存在结果未知的断网提交批次，请先刷新核实服务端状态后再定稿');
  }
  if (params.hasUnsavedRound1Changes) {
    reasons.push('存在尚未提交的命题裁定修改，请先提交或放弃修改后再定稿');
  }

  if (params.intervalCheck === null) {
    reasons.push('服务端比对响应缺少区间完整性核验结果（intervalCheck），无法确认命题与统一切分 1:1 对齐，已暂停命题定稿；请刷新重查');
  } else if (!params.intervalCheck.complete) {
    const count = params.intervalCheck.issues.length;
    reasons.push(
      count > 0
        ? `命题区间与统一切分尚未完全对齐（发现 ${count} 处缺失、重复或未匹配区间），请先调整命题裁定`
        : `当前候选命题数（${params.intervalCheck.propositionCount}）与统一切分数（${params.intervalCheck.segmentCount}）不一致，暂不可定稿`,
    );
  }

  return {
    allowed: reasons.length === 0,
    reasons,
  };
}

/**
 * 最终冻结定稿（UC-16，POST /documents/{docId}/freeze）门禁双重校验（UI 与 Action 共用）：
 * - 显式要求服务端返回 stage=RELATION_ADJUDICATION、adjudicable===true、remainingCount===0，缺失任何权威字段均禁冻；
 * - 全量关系查询失败、加载中或条目不完整时严格禁冻；
 * - 存在断网结果未知且核查未恢复时严格禁冻。
 */
export function evaluateFreezeReadiness(params: {
  isFrozen: boolean;
  isBusy: boolean;
  activeStage: AdjudicationStage;
  serverStage: ComparisonVO.stage | null;
  round2Comparison: NormalizedComparison | null;
  round2Completeness: RoundSubmissionCompleteness;
  round2FullItemsComplete: boolean;
  round2FullItemsError: string | null;
  round2LastResult: NormalizedAdjudicationRound | null;
  hasUnsavedRound2Changes: boolean;
  unverifiedRound2Submit: boolean;
  incompleteIdentityKeys: readonly string[];
  serverFreezePermitted?: boolean | null;
}): FreezeReadiness {
  const reasons: string[] = [];

  if (params.isFrozen) {
    reasons.push('当前文书已完成最终冻结定稿');
  }
  if (params.isBusy) {
    reasons.push('当前仍有加载或提交请求正在执行，请等待完成后操作');
  }
  if (params.activeStage !== 'RELATION' && params.activeStage !== 'FREEZE') {
    reasons.push('仅在第二轮关系裁定或终审阶段允许发起最终冻结，第一轮命题阶段禁止执行最终冻结');
  }
  if (params.round2Comparison === null) {
    reasons.push('第二轮关系比对尚未就绪');
  } else {
    if (params.round2Comparison.stage === null) {
      reasons.push('服务端比对响应缺少权威阶段字段（stage），无法确认当前处于关系裁定阶段，已暂停最终冻结；请刷新重查');
    } else if (params.round2Comparison.stage !== ComparisonVO.stage.RELATION_ADJUDICATION) {
      reasons.push(
        `当前文书处于「${formatServerStageLabel(params.round2Comparison.stage)}」，不可发起最终冻结`,
      );
    }
    if (
      params.serverStage !== null &&
      params.serverStage !== ComparisonVO.stage.RELATION_ADJUDICATION &&
      params.serverStage !== params.round2Comparison.stage
    ) {
      reasons.push(`当前文书处于「${formatServerStageLabel(params.serverStage)}」，不可发起最终冻结`);
    }
    if (params.round2Comparison.adjudicable === false) {
      reasons.push('当前轮次处于只读不可裁定状态，不可发起最终冻结');
    } else if (params.round2Comparison.adjudicable !== true) {
      reasons.push('服务端比对响应缺少可裁定状态字段（adjudicable），已暂停最终冻结；请刷新重查');
    }
    if (params.round2Comparison.remainingCount === null) {
      reasons.push('服务端比对响应缺少剩余未决分歧数（remainingCount），无法确认第二轮分歧已清零，已暂停最终冻结；请刷新重查');
    } else if (params.round2Comparison.remainingCount > 0) {
      reasons.push(`第二轮仍有 ${params.round2Comparison.remainingCount} 项未决分歧，请先完成并提交裁定`);
    }
  }
  if (!params.round2Completeness.isComplete) {
    reasons.push(params.round2Completeness.detail ?? params.round2Completeness.label);
  }
  if (!params.round2FullItemsComplete) {
    reasons.push(
      params.round2FullItemsError
        ? `第二轮全量关系比对未就绪（${params.round2FullItemsError}），已禁止最终冻结，请先重试全量加载`
        : '第二轮全量关系条目尚未完整加载，无法确认多成员关系完整性，暂禁止最终冻结',
    );
  }
  if (params.unverifiedRound2Submit) {
    reasons.push('存在断网后结果未知的裁定提交批次且尚未核实最新状态，已暂停最终冻结，请先刷新核实');
  }
  if (params.hasUnsavedRound2Changes) {
    reasons.push('当前存在尚未提交的裁定修改，请先提交保存或放弃修改后再冻结');
  }
  if (params.incompleteIdentityKeys.length > 0) {
    reasons.push(
      `关系 ${params.incompleteIdentityKeys.join('、')} 缺少完整成员数据，暂不可执行最终冻结`,
    );
  }
  if (params.serverFreezePermitted === false) {
    reasons.push('服务端当前状态暂不允许执行最终冻结');
  }

  return {
    allowed: reasons.length === 0,
    reasons,
  };
}
