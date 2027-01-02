import { computed, ref } from 'vue';
import { defineStore } from 'pinia';
import {
  AdjudicationDecisionItem,
  AdjudicationRequest,
  ComparisonItemVO,
  ComparisonVO,
  compareDocument,
  freezeDocument,
  freezePropositions,
  submitAdjudication,
  type FreezeRequest,
  type NormalizedAdjudicationRound,
  type NormalizedComparison,
  type NormalizedComparisonItem,
  type NormalizedFreezeResult,
  type NormalizedIntervalCheck,
  type NormalizedPropositionFreezeResult,
} from '@/api/adjudication';
import {
  listAdjudicationQueue,
  listReviewDocuments,
  listSegmentationCandidates,
  publishSegmentation,
  type AdjudicationQueueItem,
  type ReviewDocumentItem,
  type SegmentationCandidate,
} from '@/api/annotation';
import { AnnotationRound } from '@/api/generated';
import { ApiError } from '@/api/http';
import {
  MAX_DECISIONS_PER_BATCH,
  analyzePropositionCoverage,
  buildAdjudicationDiagramState,
  chunkDecisions,
  clearIrrelevantDraftFields,
  detectIncompleteIdentityRelations,
  sanitizeDecisionForRequest,
  validateAdjudicationDecisions,
  type AdjudicationDiagramState,
  type AuthoritativeFinalizedProposition,
  type IncompleteIdentityRelationIssue,
  type PropositionCoverageAnalysis,
} from '@/utils/adjudicationRules';
import {
  computeDirtyItemKeys,
  createEmptyFullItemsState,
  evaluateFreezeReadiness,
  evaluatePropositionFreezeReadiness,
  evaluateRoundSubmissionCompleteness,
  formatAdjudicationError,
  isFreezeEndpointUnavailable,
  isFullItemsSnapshotComplete,
  isUncertainSubmitError,
  type AdjudicationStage,
  type FreezeReadiness,
  type RoundFullItemsState,
  type RoundSubmissionCompleteness,
} from '@/utils/adjudicationState';

export type {
  AdjudicationStage,
  FreezeReadiness,
  RoundFullItemsState,
  RoundSubmissionCompleteness,
};

export interface BatchSubmitProgress {
  totalBatches: number;
  completedBatches: number;
  totalItems: number;
  succeededItems: number;
}

export const useAdjudicationStore = defineStore('adjudication', () => {
  const docId = ref(101);
  const activeStage = ref<AdjudicationStage>('PROPOSITION');
  const includeUnchanged = ref(false);

  // ── B 域收齐与发布元数据（在办文书 + 待裁定队列） ──
  const reviewDoc = ref<ReviewDocumentItem | null>(null);
  const queueByRound = ref<Record<1 | 2, AdjudicationQueueItem | null>>({
    1: null,
    2: null,
  });

  // ── 阶段 1：统一切分确认（UC-07） ──
  const segLoading = ref(false);
  const segPublishing = ref(false);
  const segError = ref('');
  const segStatusMessage = ref('');
  const segCandidates = ref<SegmentationCandidate[]>([]);
  const segConsistency = ref<number | null>(null);
  const selectedAnnotatorId = ref<number | null>(null);
  const segPublishedVersionId = ref<number | null>(null);
  const segAlreadyPublished = ref(false);

  // ── 阶段 2 & 3：两轮比对与裁定（UC-13/14/15 + PR #46 权威阶段/区间字段） ──
  const loading = ref(false);
  const submitting = ref(false);
  const ready = ref(false);
  const lastError = ref('');
  const lastErrorCode = ref<number | null>(null);
  const batchProgress = ref<BatchSubmitProgress | null>(null);

  const latestServerStage = ref<ComparisonVO.stage | null>(null);
  const comparisonByRound = ref<Record<1 | 2, NormalizedComparison | null>>({
    1: null,
    2: null,
  });
  const fullItemsStateByRound = ref<Record<1 | 2, RoundFullItemsState>>({
    1: createEmptyFullItemsState(),
    2: createEmptyFullItemsState(),
  });
  const authoritativePropositions = ref<AuthoritativeFinalizedProposition[] | null>(null);

  /**
   * 仅保存用户在当前会话中明确选择/编辑的草稿，绝不自动预填未确认的默认候选，
   * 杜绝页面重载后批量覆盖服务端已落库的历史裁定（如 EXCLUDE 被覆盖为 SELECT_VERSION）。
   */
  const draftDecisionsByRound = ref<Record<1 | 2, Record<string, AdjudicationDecisionItem>>>({
    1: {},
    2: {},
  });
  const submittedDecisionsByRound = ref<Record<1 | 2, Record<string, AdjudicationDecisionItem>>>({
    1: {},
    2: {},
  });
  const selectedItemKeysByRound = ref<Record<1 | 2, string[]>>({
    1: [],
    2: [],
  });
  const lastRoundResultByRound = ref<Record<1 | 2, NormalizedAdjudicationRound | null>>({
    1: null,
    2: null,
  });
  const unverifiedSubmitByRound = ref<Record<1 | 2, boolean>>({
    1: false,
    2: false,
  });

  // ── 阶段 2 收口（命题定稿）与 阶段 4（最终冻结定稿） ──
  const propositionFreezeInfo = ref<NormalizedPropositionFreezeResult | null>(null);
  const freezeInfo = ref<NormalizedFreezeResult | null>(null);
  const frozenLocked = ref(false);
  const freezeUnavailableNotice = ref('');
  const serverFreezePermitted = ref<boolean | null>(null);

  // ── 严格代次与在途写令牌（杜绝刷新卡死 submitting 及旧响应覆盖新文书） ──
  let loadEpoch = 0;
  let loadTokenSeq = 0;
  let activeLoadToken = 0;
  let fullLoadTokenSeq = 0;
  const activeFullLoadTokenByRound: Record<1 | 2, number> = { 1: 0, 2: 0 };
  let segLoadTokenSeq = 0;
  let activeSegLoadToken = 0;
  let writeTokenSeq = 0;
  let activeSubmitToken: number | null = null;
  let activeSegPublishToken: number | null = null;

  function isCurrent(epoch: number, expectedDocId: number): boolean {
    return epoch === loadEpoch && docId.value === expectedDocId;
  }

  const round1Comparison = computed(() => comparisonByRound.value[1]);
  const round2Comparison = computed(() => comparisonByRound.value[2]);

  /** 服务端权威阶段（优先取最新一次比对返回，不凭空猜测）。 */
  const serverStage = computed<ComparisonVO.stage | null>(
    () =>
      latestServerStage.value ??
      round2Comparison.value?.stage ??
      round1Comparison.value?.stage ??
      null,
  );

  /** 文书级只读冻结态：由本次成功冻结结果或服务端权威 stage=FROZEN 共同决定。 */
  const isFrozen = computed(
    () =>
      serverStage.value === ComparisonVO.stage.FROZEN ||
      frozenLocked.value ||
      freezeInfo.value !== null,
  );

  const isAwaitingRelationSubmission = computed(
    () => serverStage.value === ComparisonVO.stage.AWAITING_RELATION_SUBMISSION,
  );

  const isBusy = computed(
    () => loading.value || submitting.value || segLoading.value || segPublishing.value,
  );
  const activeRound = computed<1 | 2>(() => (activeStage.value === 'RELATION' ? 2 : 1));

  /** 第一轮已定稿或进入后续阶段时，第一轮视图严格只读（含 AWAITING_RELATION_SUBMISSION 与 FROZEN）。 */
  const isRound1Historical = computed(
    () =>
      serverStage.value === ComparisonVO.stage.AWAITING_RELATION_SUBMISSION ||
      serverStage.value === ComparisonVO.stage.RELATION_ADJUDICATION ||
      serverStage.value === ComparisonVO.stage.FROZEN ||
      round1Comparison.value?.adjudicable === false ||
      propositionFreezeInfo.value !== null ||
      round2Comparison.value !== null ||
      queueByRound.value[2] !== null,
  );

  const isActiveRoundReadOnly = computed(() => {
    if (isFrozen.value) return true;
    if (activeStage.value === 'PROPOSITION') {
      return isRound1Historical.value || round1Comparison.value?.adjudicable === false;
    }
    if (activeStage.value === 'RELATION') {
      return round2Comparison.value?.adjudicable === false;
    }
    return false;
  });

  const comparison = computed<NormalizedComparison | null>(() => {
    if (activeStage.value === 'RELATION') return round2Comparison.value;
    if (activeStage.value === 'PROPOSITION') return round1Comparison.value;
    return round2Comparison.value ?? round1Comparison.value;
  });

  const activeItemType = computed<AdjudicationRequest.itemType>(() =>
    activeStage.value === 'RELATION'
      ? AdjudicationRequest.itemType.RELATION
      : AdjudicationRequest.itemType.PROPOSITION,
  );

  const visibleItems = computed<NormalizedComparisonItem[]>(() => comparison.value?.items ?? []);

  const activeDraftDecisions = computed<Record<string, AdjudicationDecisionItem>>(
    () => draftDecisionsByRound.value[activeRound.value],
  );
  const activeSubmittedDecisions = computed<Record<string, AdjudicationDecisionItem>>(
    () => submittedDecisionsByRound.value[activeRound.value],
  );
  const activeSelectedKeys = computed<string[]>(
    () => selectedItemKeysByRound.value[activeRound.value],
  );
  const lastRoundResult = computed<NormalizedAdjudicationRound | null>(
    () => lastRoundResultByRound.value[activeRound.value],
  );

  const round1IntervalCheck = computed<NormalizedIntervalCheck | null>(
    () => round1Comparison.value?.intervalCheck ?? null,
  );

  const round1FullItemsState = computed(() => fullItemsStateByRound.value[1]);
  const round2FullItemsState = computed(() => fullItemsStateByRound.value[2]);

  const round1FullItemsComplete = computed(() =>
    isFullItemsSnapshotComplete(round1FullItemsState.value, round1Comparison.value),
  );
  const round2FullItemsComplete = computed(() =>
    isFullItemsSnapshotComplete(round2FullItemsState.value, round2Comparison.value),
  );

  const round1Completeness = computed<RoundSubmissionCompleteness>(() =>
    evaluateRoundSubmissionCompleteness({
      comparison: round1Comparison.value,
      queueItem: queueByRound.value[1],
      reviewDoc: reviewDoc.value,
      isHistoricalRound: isRound1Historical.value,
    }),
  );
  const round2Completeness = computed<RoundSubmissionCompleteness>(() =>
    evaluateRoundSubmissionCompleteness({
      comparison: round2Comparison.value,
      queueItem: queueByRound.value[2],
      reviewDoc: reviewDoc.value,
      isHistoricalRound: false,
    }),
  );
  const activeCompleteness = computed<RoundSubmissionCompleteness>(() =>
    activeStage.value === 'RELATION' ? round2Completeness.value : round1Completeness.value,
  );

  const round1ZeroConflict = computed(
    () =>
      round1Comparison.value !== null &&
      round1Completeness.value.isComplete &&
      round1Comparison.value.summary.conflictItems === 0,
  );
  const round2ZeroConflict = computed(
    () =>
      round2Comparison.value !== null &&
      round2Completeness.value.isComplete &&
      round2Comparison.value.summary.conflictItems === 0,
  );

  const round1RawConflicts = computed<number | null>(
    () => round1Comparison.value?.summary.conflictItems ?? null,
  );
  const round2RawConflicts = computed<number | null>(
    () => round2Comparison.value?.summary.conflictItems ?? null,
  );

  /** 本轮真实未决分歧数：优先消费服务端权威 remainingCount（仅 adjudicable=true 时有意义）。 */
  const round1RemainingConflicts = computed<number | null>(() => {
    if (isRound1Historical.value) return 0;
    const comp = round1Comparison.value;
    if (!comp) return null;
    if (comp.adjudicable === true && comp.remainingCount !== null) {
      return comp.remainingCount;
    }
    if (comp.summary.conflictItems === 0 && round1Completeness.value.isComplete) return 0;
    return lastRoundResultByRound.value[1]?.remainingCount ?? null;
  });

  const round2RemainingConflicts = computed<number | null>(() => {
    const comp = round2Comparison.value;
    if (!comp) return null;
    if (isFrozen.value) return 0;
    if (comp.adjudicable === false) return null;
    if (comp.adjudicable === true && comp.remainingCount !== null) {
      return comp.remainingCount;
    }
    if (comp.summary.conflictItems === 0 && round2Completeness.value.isComplete) return 0;
    return lastRoundResultByRound.value[2]?.remainingCount ?? null;
  });

  const effectiveRound1Items = computed<NormalizedComparisonItem[]>(() =>
    round1FullItemsComplete.value
      ? round1FullItemsState.value.items
      : (round1Comparison.value?.items ?? []),
  );
  const effectiveRound2Items = computed<NormalizedComparisonItem[]>(() =>
    round2FullItemsComplete.value
      ? round2FullItemsState.value.items
      : (round2Comparison.value?.items ?? []),
  );

  /** 当前草稿优先覆盖已保存结论，且绝不自动预填未确认默认值。 */
  const effectiveRound1Decisions = computed<Record<string, AdjudicationDecisionItem>>(() => ({
    ...submittedDecisionsByRound.value[1],
    ...draftDecisionsByRound.value[1],
  }));
  const effectiveRound2Decisions = computed<Record<string, AdjudicationDecisionItem>>(() => ({
    ...submittedDecisionsByRound.value[2],
    ...draftDecisionsByRound.value[2],
  }));

  /** 未保存修改集合：对比明确编辑的草稿与已提交结论（重载未编辑时为 []）。 */
  const dirtyItemKeysByRound = computed<Record<1 | 2, string[]>>(() => ({
    1: isRound1Historical.value
      ? []
      : computeDirtyItemKeys(
          AdjudicationRequest.itemType.PROPOSITION,
          draftDecisionsByRound.value[1],
          submittedDecisionsByRound.value[1],
        ),
    2: isFrozen.value || round2Comparison.value?.adjudicable === false
      ? []
      : computeDirtyItemKeys(
          AdjudicationRequest.itemType.RELATION,
          draftDecisionsByRound.value[2],
          submittedDecisionsByRound.value[2],
        ),
  }));

  const hasUnsavedChanges = computed(
    () => dirtyItemKeysByRound.value[1].length > 0 || dirtyItemKeysByRound.value[2].length > 0,
  );
  const activeDirtyKeys = computed<string[]>(() => dirtyItemKeysByRound.value[activeRound.value]);

  const round1Coverage = computed<PropositionCoverageAnalysis>(() => {
    const expectedSegCount = segAlreadyPublished.value
      ? null
      : (segCandidates.value.find((c) => c.annotatorId === selectedAnnotatorId.value)?.segments.length ?? null);
    return analyzePropositionCoverage(
      effectiveRound1Items.value,
      effectiveRound1Decisions.value,
      expectedSegCount,
    );
  });

  const availablePropositionKeys = computed<string[]>(() => {
    if (authoritativePropositions.value && authoritativePropositions.value.length > 0) {
      return authoritativePropositions.value.map((p) => p.itemKey);
    }
    const r1Comp = round1Comparison.value;
    const r1Items = effectiveRound1Items.value.filter(
      (i) => i.itemType === ComparisonItemVO.itemType.PROPOSITION,
    );
    if (
      r1Comp !== null &&
      r1Comp.summary.conflictItems === 0 &&
      r1Items.every((i) => !i.conflict && !/#\d+$/.test(i.itemKey))
    ) {
      return r1Items.map((i) => i.itemKey);
    }
    return [];
  });

  const availableRelationKeys = computed<string[]>(() =>
    effectiveRound2Items.value
      .filter((i) => i.itemType === ComparisonItemVO.itemType.RELATION)
      .map((i) => i.itemKey),
  );

  const incompleteIdentityRelations = computed<IncompleteIdentityRelationIssue[]>(() => {
    if (!round2FullItemsComplete.value) return [];
    return detectIncompleteIdentityRelations(
      round2FullItemsState.value.items,
      effectiveRound2Decisions.value,
    );
  });

  const diagramState = computed<AdjudicationDiagramState>(() =>
    buildAdjudicationDiagramState({
      round1Comparison: round1Comparison.value,
      round1Items: effectiveRound1Items.value,
      round2Items: round2FullItemsState.value.items,
      round2FullItemsStatus: round2FullItemsState.value.status,
      round2FullItemsComplete: round2FullItemsComplete.value,
      round2EffectiveDecisions: effectiveRound2Decisions.value,
      authoritativePropositions: authoritativePropositions.value,
    }),
  );

  const diagramModel = computed(() => ({
    propositions: diagramState.value.propositions,
    relations: diagramState.value.relations,
  }));

  /** 第一轮命题定稿并开启关系轮（POST /documents/{docId}/proposition-freeze）门禁。 */
  const propositionFreezeReadiness = computed<FreezeReadiness>(() =>
    evaluatePropositionFreezeReadiness({
      isFrozen: isFrozen.value,
      isBusy: isBusy.value,
      activeStage: activeStage.value,
      serverStage: serverStage.value,
      round1Comparison: round1Comparison.value,
      round1Completeness: round1Completeness.value,
      round1LastResult: lastRoundResultByRound.value[1],
      intervalCheck: round1IntervalCheck.value,
      hasUnsavedRound1Changes: dirtyItemKeysByRound.value[1].length > 0,
      unverifiedRound1Submit: unverifiedSubmitByRound.value[1],
      isRound1Historical: isRound1Historical.value,
    }),
  );

  const canFreezePropositions = computed<boolean>(() => propositionFreezeReadiness.value.allowed);
  const propositionFreezeDisabledReason = computed<string>(
    () => propositionFreezeReadiness.value.reasons[0] ?? '',
  );
  // 兼容别名
  const canConfirmRound1OpenRelations = canFreezePropositions;

  /** 第二轮最终冻结（POST /documents/{docId}/freeze）门禁（UI 与 Action 共用）。 */
  const freezeReadiness = computed<FreezeReadiness>(() =>
    evaluateFreezeReadiness({
      isFrozen: isFrozen.value,
      isBusy: isBusy.value,
      activeStage: activeStage.value,
      serverStage: serverStage.value,
      round2Comparison: round2Comparison.value,
      round2Completeness: round2Completeness.value,
      round2FullItemsComplete: round2FullItemsComplete.value,
      round2FullItemsError: round2FullItemsState.value.errorMessage,
      round2LastResult: lastRoundResultByRound.value[2],
      hasUnsavedRound2Changes: dirtyItemKeysByRound.value[2].length > 0,
      unverifiedRound2Submit: unverifiedSubmitByRound.value[2],
      incompleteIdentityKeys: incompleteIdentityRelations.value.map((i) => i.itemKey),
      serverFreezePermitted: serverFreezePermitted.value,
    }),
  );

  const canFinalFreeze = computed<boolean>(() => freezeReadiness.value.allowed);
  const freezeDisabledReason = computed<string>(() => freezeReadiness.value.reasons[0] ?? '');

  const selectedCandidate = computed(
    () => segCandidates.value.find((c) => c.annotatorId === selectedAnnotatorId.value) ?? null,
  );

  function resetState(nextDocId: number): void {
    docId.value = nextDocId;
    ready.value = false;
    loading.value = false;
    submitting.value = false;
    segLoading.value = false;
    segPublishing.value = false;
    activeSubmitToken = null;
    activeSegPublishToken = null;
    activeFullLoadTokenByRound[1] = ++fullLoadTokenSeq;
    activeFullLoadTokenByRound[2] = ++fullLoadTokenSeq;
    batchProgress.value = null;
    lastError.value = '';
    lastErrorCode.value = null;
    reviewDoc.value = null;
    queueByRound.value = { 1: null, 2: null };
    segError.value = '';
    segStatusMessage.value = '';
    segCandidates.value = [];
    segConsistency.value = null;
    selectedAnnotatorId.value = null;
    segPublishedVersionId.value = null;
    segAlreadyPublished.value = false;
    latestServerStage.value = null;
    comparisonByRound.value = { 1: null, 2: null };
    fullItemsStateByRound.value = {
      1: createEmptyFullItemsState(),
      2: createEmptyFullItemsState(),
    };
    authoritativePropositions.value = null;
    draftDecisionsByRound.value = { 1: {}, 2: {} };
    submittedDecisionsByRound.value = { 1: {}, 2: {} };
    selectedItemKeysByRound.value = { 1: [], 2: [] };
    lastRoundResultByRound.value = { 1: null, 2: null };
    unverifiedSubmitByRound.value = { 1: false, 2: false };
    propositionFreezeInfo.value = null;
    freezeInfo.value = null;
    frozenLocked.value = false;
    freezeUnavailableNotice.value = '';
    serverFreezePermitted.value = null;
  }

  function applyComparisonMetadata(r: 1 | 2, data: NormalizedComparison): void {
    comparisonByRound.value = { ...comparisonByRound.value, [r]: data };
    if (data.stage !== null) {
      latestServerStage.value = data.stage;
    }
    if (data.stage === ComparisonVO.stage.FROZEN) {
      frozenLocked.value = true;
      if (data.freeze) {
        freezeInfo.value = data.freeze;
      }
    }
  }

  function setFullItemsLoaded(r: 1 | 2, full: NormalizedComparison): void {
    fullItemsStateByRound.value = {
      ...fullItemsStateByRound.value,
      [r]: {
        status: 'loaded',
        items: full.items,
        expectedTotal: full.summary.totalItems,
        errorMessage: null,
      },
    };
    if (full.stage !== null) {
      latestServerStage.value = full.stage;
    }
    if (full.stage === ComparisonVO.stage.FROZEN) {
      frozenLocked.value = true;
      if (full.freeze) {
        freezeInfo.value = full.freeze;
      }
    }
  }

  function setFullItemsLoading(r: 1 | 2): void {
    fullItemsStateByRound.value = {
      ...fullItemsStateByRound.value,
      [r]: {
        status: 'loading',
        items: [],
        expectedTotal: comparisonByRound.value[r]?.summary.totalItems ?? null,
        errorMessage: null,
      },
    };
  }

  function setFullItemsFailed(r: 1 | 2, error: unknown): void {
    fullItemsStateByRound.value = {
      ...fullItemsStateByRound.value,
      [r]: {
        status: 'failed',
        items: [],
        expectedTotal: comparisonByRound.value[r]?.summary.totalItems ?? null,
        errorMessage: formatAdjudicationError(error, '加载全量条目失败'),
      },
    };
  }

  async function loadDocumentMeta(targetDocId: number, epoch: number): Promise<void> {
    const [reviewRes, queueRes] = await Promise.allSettled([
      listReviewDocuments(),
      listAdjudicationQueue({ page: 1, size: 100 }),
    ]);
    if (!isCurrent(epoch, targetDocId)) return;

    let foundReview: ReviewDocumentItem | null = null;
    if (reviewRes.status === 'fulfilled') {
      foundReview = reviewRes.value.items.find((d) => d.docId === targetDocId) ?? null;
      reviewDoc.value = foundReview;
      if (foundReview?.segmentVersionId != null) {
        segAlreadyPublished.value = true;
        segPublishedVersionId.value = foundReview.segmentVersionId;
      }
    }

    let queueItems: AdjudicationQueueItem[] =
      queueRes.status === 'fulfilled' ? queueRes.value.items : [];
    const hasInFirstPage = queueItems.some((q) => q.docId === targetDocId);
    if (
      !hasInFirstPage &&
      foundReview &&
      queueRes.status === 'fulfilled' &&
      queueRes.value.total > queueItems.length
    ) {
      try {
        const targeted = await listAdjudicationQueue({
          page: 1,
          size: 100,
          taskId: foundReview.taskId,
        });
        if (!isCurrent(epoch, targetDocId)) return;
        queueItems = targeted.items;
      } catch {
        // 保留既有元数据
      }
    }

    const propQueue =
      queueItems.find((q) => q.docId === targetDocId && q.round === AnnotationRound.PROPOSITION) ?? null;
    const relQueue =
      queueItems.find((q) => q.docId === targetDocId && q.round === AnnotationRound.RELATION) ?? null;
    queueByRound.value = { 1: propQueue, 2: relQueue };
  }

  async function loadSegmentationStage(targetDocId = docId.value, forcedEpoch?: number): Promise<void> {
    const epoch = forcedEpoch ?? loadEpoch;
    const segToken = ++segLoadTokenSeq;
    activeSegLoadToken = segToken;
    segLoading.value = true;
    segError.value = '';
    segStatusMessage.value = '';
    try {
      const data = await listSegmentationCandidates(targetDocId);
      if (!isCurrent(epoch, targetDocId)) return;
      segCandidates.value = data.candidates;
      segConsistency.value = data.consistency;
      selectedAnnotatorId.value = data.candidates.length > 0 ? data.candidates[0].annotatorId : null;
      segAlreadyPublished.value = false;
      segPublishedVersionId.value = null;
    } catch (error: unknown) {
      if (!isCurrent(epoch, targetDocId)) return;
      segCandidates.value = [];
      segConsistency.value = null;
      if (error instanceof ApiError && error.code === 4002) {
        if (reviewDoc.value?.segmentVersionId != null) {
          segAlreadyPublished.value = true;
          segPublishedVersionId.value = reviewDoc.value.segmentVersionId;
        }
        segStatusMessage.value =
          error.message.trim() || formatAdjudicationError(error, '当前阶段不可拉取切分候选');
        return;
      }
      segError.value = formatAdjudicationError(error, '加载统一切分候选失败');
    } finally {
      if (segToken === activeSegLoadToken) {
        segLoading.value = false;
      }
    }
  }

  async function publishSelectedSegmentation(): Promise<boolean> {
    const chosen = selectedCandidate.value;
    if (!chosen || segPublishing.value || segAlreadyPublished.value) return false;
    const capturedDocId = docId.value;
    const epoch = loadEpoch;
    const pubToken = ++writeTokenSeq;
    activeSegPublishToken = pubToken;
    segPublishing.value = true;
    segError.value = '';
    try {
      const expectedVersions: Record<string, number> = {};
      for (const c of segCandidates.value) {
        expectedVersions[String(c.annotatorId)] = c.version;
      }
      const res = await publishSegmentation(capturedDocId, {
        expectedVersions,
        segments: chosen.segments,
      });
      if (!isCurrent(epoch, capturedDocId)) return false;
      segPublishedVersionId.value = res.segmentVersionId;
      segAlreadyPublished.value = true;
      segStatusMessage.value = `统一切分已发布（切分版本 #${res.segmentVersionId}），全部标注员切分已锁定；待标注员提交命题轮后即可在此页开展多版本比对。`;
      await loadDocumentMeta(capturedDocId, epoch);
      return true;
    } catch (error: unknown) {
      if (!isCurrent(epoch, capturedDocId)) return false;
      segError.value = formatAdjudicationError(error, '发布统一切分失败');
      return false;
    } finally {
      if (pubToken === activeSegPublishToken) {
        segPublishing.value = false;
        activeSegPublishToken = null;
      }
    }
  }

  /**
   * 严格拉取全量比对（includeUnchanged=true）：
   * 绝不静默吞错！失败时仅当前文书且当前全量令牌可置 failed 并清空旧全量条目，从而立即暂停图示并禁止最终冻结。
   */
  async function fetchFullItemsStrict(
    targetDocId: number,
    round: 1 | 2,
    epoch: number,
  ): Promise<boolean> {
    const fullToken = ++fullLoadTokenSeq;
    activeFullLoadTokenByRound[round] = fullToken;
    setFullItemsLoading(round);
    try {
      const full = await compareDocument(targetDocId, { round, includeUnchanged: true });
      if (!isCurrent(epoch, targetDocId) || fullToken !== activeFullLoadTokenByRound[round]) {
        return false;
      }
      setFullItemsLoaded(round, full);
      const existingComp = comparisonByRound.value[round];
      if (!existingComp) {
        applyComparisonMetadata(round, full);
      } else {
        applyComparisonMetadata(round, {
          ...full,
          items: includeUnchanged.value
            ? full.items
            : full.items.filter((it) => it.conflict),
        });
      }
      return isFullItemsSnapshotComplete(
        fullItemsStateByRound.value[round],
        comparisonByRound.value[round] ?? full,
      );
    } catch (error: unknown) {
      if (!isCurrent(epoch, targetDocId) || fullToken !== activeFullLoadTokenByRound[round]) {
        return false;
      }
      setFullItemsFailed(round, error);
      return false;
    }
  }

  async function fetchAuxiliaryComparisons(
    targetDocId: number,
    round: 1 | 2,
    alreadyFull: boolean,
    epoch: number,
  ): Promise<boolean> {
    const tasks: Array<Promise<boolean>> = [];
    let primaryFullOk = alreadyFull
      ? isFullItemsSnapshotComplete(
          fullItemsStateByRound.value[round],
          comparisonByRound.value[round],
        )
      : false;

    if (!alreadyFull) {
      tasks.push(
        fetchFullItemsStrict(targetDocId, round, epoch).then((ok) => {
          primaryFullOk = ok;
          return ok;
        }),
      );
    }

    if (round === 2 && fullItemsStateByRound.value[1].status !== 'loaded') {
      tasks.push(fetchFullItemsStrict(targetDocId, 1, epoch));
    }

    if (tasks.length > 0) {
      await Promise.all(tasks);
    }
    return primaryFullOk;
  }

  /** 手动重试指定轮次的全量比对（全量加载失败后用于恢复图示、元数据与冻结门禁）。 */
  async function retryFullItemsLoad(round: 1 | 2 = activeRound.value): Promise<boolean> {
    const capturedDocId = docId.value;
    const epoch = loadEpoch;
    const ok = await fetchFullItemsStrict(capturedDocId, round, epoch);
    if (!isCurrent(epoch, capturedDocId)) return false;

    if (ok) {
      ready.value = true;
      lastError.value = '';
      lastErrorCode.value = null;
      unverifiedSubmitByRound.value = {
        ...unverifiedSubmitByRound.value,
        [round]: false,
      };
      const auxTasks: Array<Promise<unknown>> = [];
      if (round === 2 && fullItemsStateByRound.value[1].status !== 'loaded') {
        auxTasks.push(fetchFullItemsStrict(capturedDocId, 1, epoch));
      }
      if (!reviewDoc.value && !queueByRound.value[round]) {
        auxTasks.push(loadDocumentMeta(capturedDocId, epoch));
      }
      if (auxTasks.length > 0) {
        await Promise.all(auxTasks);
      }
    }
    return ok;
  }

  /**
   * 静默重查当前轮比对 + 全量条目 + 元数据（不覆盖既有 lastError / lastErrorCode）。
   * 返回 true 表示主比对与全量条目均完整核验通过；失败返回 false（并保持 fullItems 为 failed）。
   */
  async function refreshRoundComparisonSilent(
    targetDocId: number,
    round: 1 | 2,
    epoch: number,
  ): Promise<boolean> {
    try {
      const [fresh] = await Promise.all([
        compareDocument(targetDocId, {
          round,
          includeUnchanged: includeUnchanged.value,
        }),
        loadDocumentMeta(targetDocId, epoch),
      ]);
      if (!isCurrent(epoch, targetDocId)) return false;

      const r: 1 | 2 = fresh.round === 2 ? 2 : 1;
      applyComparisonMetadata(r, fresh);

      let fullOk: boolean;
      if (includeUnchanged.value) {
        setFullItemsLoaded(r, fresh);
        fullOk = isFullItemsSnapshotComplete(fullItemsStateByRound.value[r], fresh);
      } else {
        fullOk = await fetchFullItemsStrict(targetDocId, r, epoch);
      }
      if (!isCurrent(epoch, targetDocId)) return false;

      if (fullOk) {
        unverifiedSubmitByRound.value = {
          ...unverifiedSubmitByRound.value,
          [r]: false,
        };
      }
      return fullOk;
    } catch (error: unknown) {
      if (isCurrent(epoch, targetDocId)) {
        setFullItemsFailed(round, error);
      }
      return false;
    }
  }

  async function loadComparison(
    nextDocId: number,
    options?: { includeUnchanged?: boolean; round?: 1 | 2; preserveOtherRound?: boolean },
  ): Promise<NormalizedComparison> {
    const isSameDoc =
      nextDocId === docId.value &&
      (ready.value || segAlreadyPublished.value || segCandidates.value.length > 0);
    const epoch = isSameDoc && options?.preserveOtherRound ? loadEpoch : ++loadEpoch;
    const loadToken = ++loadTokenSeq;
    activeLoadToken = loadToken;

    const nextInclude = options?.includeUnchanged ?? includeUnchanged.value;
    const targetRound: 1 | 2 = options?.round ?? activeRound.value;
    if (!isSameDoc) {
      resetState(nextDocId);
    }
    includeUnchanged.value = nextInclude;
    loading.value = true;
    lastError.value = '';
    lastErrorCode.value = null;

    // 主请求拉取全量（includeUnchanged=true）时同步按目标轮置 loading 并清旧全量缓存，
    // 防止失败时沿用旧 loaded 快照绕过图示暂停与冻结门禁。
    let primaryFullToken: number | null = null;
    if (nextInclude) {
      primaryFullToken = ++fullLoadTokenSeq;
      activeFullLoadTokenByRound[targetRound] = primaryFullToken;
      setFullItemsLoading(targetRound);
    }

    try {
      const metaTask = loadDocumentMeta(nextDocId, epoch);
      const data = await compareDocument(nextDocId, {
        round: options?.round,
        includeUnchanged: nextInclude,
      });
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) {
        return data;
      }
      const r: 1 | 2 = data.round === 2 ? 2 : 1;
      applyComparisonMetadata(r, data);
      if (nextInclude) {
        if (r !== targetRound && activeFullLoadTokenByRound[targetRound] === primaryFullToken) {
          fullItemsStateByRound.value = {
            ...fullItemsStateByRound.value,
            [targetRound]: createEmptyFullItemsState(),
          };
        }
        activeFullLoadTokenByRound[r] = primaryFullToken ?? ++fullLoadTokenSeq;
        setFullItemsLoaded(r, data);
      }
      ready.value = true;

      const [fullOk] = await Promise.all([
        fetchAuxiliaryComparisons(nextDocId, r, nextInclude, epoch),
        metaTask,
      ]);
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) {
        return data;
      }
      if (fullOk) {
        unverifiedSubmitByRound.value = {
          ...unverifiedSubmitByRound.value,
          [r]: false,
        };
      }
      activeStage.value = r === 2 ? 'RELATION' : 'PROPOSITION';
      return data;
    } catch (error: unknown) {
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) {
        throw error;
      }
      // 仅当前文书且当前请求令牌可写 failed 并清除旧全量数据，禁止旧成功状态留存
      activeFullLoadTokenByRound[targetRound] = primaryFullToken ?? ++fullLoadTokenSeq;
      setFullItemsFailed(targetRound, error);
      lastErrorCode.value = error instanceof ApiError ? error.code : null;
      lastError.value = formatAdjudicationError(error, '加载多版本比对失败');
      throw error;
    } finally {
      if (loadToken === activeLoadToken) {
        loading.value = false;
      }
    }
  }

  async function loadWorkspace(
    nextDocId: number,
    hint?: { stage?: AdjudicationStage; round?: 1 | 2 },
  ): Promise<void> {
    const epoch = ++loadEpoch;
    const loadToken = ++loadTokenSeq;
    activeLoadToken = loadToken;
    resetState(nextDocId);
    loading.value = true;

    const hintedRound: 1 | 2 | null =
      hint?.round ??
      (hint?.stage === 'RELATION' || hint?.stage === 'FREEZE'
        ? 2
        : hint?.stage === 'PROPOSITION'
          ? 1
          : null);
    let primaryFullToken: number | null = null;
    if (includeUnchanged.value && hintedRound !== null) {
      primaryFullToken = ++fullLoadTokenSeq;
      activeFullLoadTokenByRound[hintedRound] = primaryFullToken;
      setFullItemsLoading(hintedRound);
    }

    const metaTask = loadDocumentMeta(nextDocId, epoch);
    const segTask = loadSegmentationStage(nextDocId, epoch);

    let compLoaded = false;
    try {
      const data = await compareDocument(nextDocId, {
        round: hint?.round,
        includeUnchanged: includeUnchanged.value,
      });
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) return;

      const r: 1 | 2 = data.round === 2 ? 2 : 1;
      applyComparisonMetadata(r, data);
      if (includeUnchanged.value) {
        if (
          hintedRound !== null &&
          r !== hintedRound &&
          activeFullLoadTokenByRound[hintedRound] === primaryFullToken
        ) {
          fullItemsStateByRound.value = {
            ...fullItemsStateByRound.value,
            [hintedRound]: createEmptyFullItemsState(),
          };
        }
        activeFullLoadTokenByRound[r] = primaryFullToken ?? ++fullLoadTokenSeq;
        setFullItemsLoaded(r, data);
      }
      ready.value = true;
      compLoaded = true;

      await Promise.all([
        fetchAuxiliaryComparisons(nextDocId, r, includeUnchanged.value, epoch),
        metaTask,
      ]);
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) return;

      if (hint?.stage === 'SEGMENTATION') {
        activeStage.value = 'SEGMENTATION';
      } else if (hint?.stage === 'FREEZE') {
        activeStage.value = 'FREEZE';
      } else {
        activeStage.value = r === 2 ? 'RELATION' : 'PROPOSITION';
      }
    } catch (error: unknown) {
      await Promise.all([metaTask, segTask]);
      if (!isCurrent(epoch, nextDocId) || loadToken !== activeLoadToken) return;

      if (error instanceof ApiError && error.code === 4002 && segCandidates.value.length > 0) {
        lastError.value = '';
        activeStage.value = 'SEGMENTATION';
      } else {
        if (hintedRound !== null) {
          activeFullLoadTokenByRound[hintedRound] = primaryFullToken ?? ++fullLoadTokenSeq;
          setFullItemsFailed(hintedRound, error);
        }
        lastErrorCode.value = error instanceof ApiError ? error.code : null;
        lastError.value = formatAdjudicationError(error, '加载多版本比对失败');
        activeStage.value =
          hint?.stage ??
          (hint?.round === 2
            ? 'RELATION'
            : hint?.round === 1
              ? 'PROPOSITION'
              : 'SEGMENTATION');
      }
    } finally {
      await Promise.all([metaTask, segTask]);
      if (isCurrent(epoch, nextDocId) && loadToken === activeLoadToken) {
        if (reviewDoc.value?.segmentVersionId != null) {
          segAlreadyPublished.value = true;
          segPublishedVersionId.value = reviewDoc.value.segmentVersionId;
        }
        if (!compLoaded && segAlreadyPublished.value && !lastError.value) {
          segStatusMessage.value =
            segStatusMessage.value ||
            '统一切分已发布；当前尚无已提交的标注版本，待标注员提交本轮后刷新即可进入比对裁定。';
        }
      }
      if (loadToken === activeLoadToken) {
        loading.value = false;
      }
    }
  }

  function updateDraftDecision(
    itemKey: string,
    patch: Partial<AdjudicationDecisionItem>,
    targetRound: 1 | 2 = activeRound.value,
  ): void {
    if (isFrozen.value) return;
    if (targetRound === 1 && isRound1Historical.value) return;
    if (comparisonByRound.value[targetRound]?.adjudicable === false) return;

    const itemType =
      targetRound === 2 ? AdjudicationRequest.itemType.RELATION : AdjudicationRequest.itemType.PROPOSITION;
    const map = draftDecisionsByRound.value[targetRound];
    const current: AdjudicationDecisionItem = map[itemKey] ?? {
      itemKey,
      decision: patch.decision ?? AdjudicationDecisionItem.decision.SELECT_VERSION,
      comment: '',
    };

    const nextDecision = patch.decision ?? current.decision;
    const base =
      patch.decision && patch.decision !== current.decision
        ? clearIrrelevantDraftFields(current, nextDecision, itemType)
        : current;
    const merged: AdjudicationDecisionItem = {
      ...base,
      ...patch,
      itemKey,
      decision: nextDecision,
    };
    const cleaned = clearIrrelevantDraftFields(merged, nextDecision, itemType);

    draftDecisionsByRound.value = {
      ...draftDecisionsByRound.value,
      [targetRound]: {
        ...map,
        [itemKey]: cleaned,
      },
    };

    if (!selectedItemKeysByRound.value[targetRound].includes(itemKey)) {
      selectedItemKeysByRound.value = {
        ...selectedItemKeysByRound.value,
        [targetRound]: [...selectedItemKeysByRound.value[targetRound], itemKey],
      };
    }
  }

  /** 撤销单条未提交草稿（若本会话曾提交过则恢复为上次提交值，否则恢复为未选择态）。 */
  function clearDraftDecision(itemKey: string, targetRound: 1 | 2 = activeRound.value): void {
    const nextMap = { ...draftDecisionsByRound.value[targetRound] };
    const submitted = submittedDecisionsByRound.value[targetRound][itemKey];
    if (submitted) {
      nextMap[itemKey] = { ...submitted };
    } else {
      delete nextMap[itemKey];
    }
    draftDecisionsByRound.value = {
      ...draftDecisionsByRound.value,
      [targetRound]: nextMap,
    };
    selectedItemKeysByRound.value = {
      ...selectedItemKeysByRound.value,
      [targetRound]: selectedItemKeysByRound.value[targetRound].filter((k) => k !== itemKey),
    };
  }

  function discardUnsavedChanges(targetRound?: 1 | 2): void {
    const rounds: Array<1 | 2> = targetRound ? [targetRound] : [1, 2];
    const nextDrafts = { ...draftDecisionsByRound.value };
    const nextSel = { ...selectedItemKeysByRound.value };
    for (const r of rounds) {
      const restored: Record<string, AdjudicationDecisionItem> = {};
      for (const [k, v] of Object.entries(submittedDecisionsByRound.value[r])) {
        restored[k] = { ...v };
      }
      nextDrafts[r] = restored;
      nextSel[r] = [];
    }
    draftDecisionsByRound.value = nextDrafts;
    selectedItemKeysByRound.value = nextSel;
  }

  function toggleItemSelection(itemKey: string, checked?: boolean, targetRound: 1 | 2 = activeRound.value): void {
    const set = new Set(selectedItemKeysByRound.value[targetRound]);
    const shouldAdd = checked ?? !set.has(itemKey);
    if (shouldAdd) set.add(itemKey);
    else set.delete(itemKey);
    selectedItemKeysByRound.value = {
      ...selectedItemKeysByRound.value,
      [targetRound]: [...set],
    };
  }

  function setRoundSelection(itemKeys: string[], targetRound: 1 | 2 = activeRound.value): void {
    selectedItemKeysByRound.value = {
      ...selectedItemKeysByRound.value,
      [targetRound]: [...new Set(itemKeys)],
    };
  }

  function adoptExclusiveInPropositionGroup(
    itemKey: string,
    sourceVersionId: number,
    options?: { allowHeuristicSiblingExclude?: boolean },
  ): void {
    if (isFrozen.value || isRound1Historical.value) return;
    updateDraftDecision(
      itemKey,
      {
        decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
        sourceVersionId,
      },
      1,
    );
    const group = round1Coverage.value.groupByItemKey.get(itemKey);
    if (!group || group.itemKeys.length <= 1) return;
    if (!group.isAuthoritative && !options?.allowHeuristicSiblingExclude) return;

    for (const siblingKey of group.itemKeys) {
      if (siblingKey === itemKey) continue;
      updateDraftDecision(
        siblingKey,
        {
          decision: AdjudicationDecisionItem.decision.EXCLUDE,
          comment: `已采纳同区间候选 ${itemKey}，剔除重复项`,
        },
        1,
      );
    }
  }

  /**
   * 提交本轮明确选择/修改的裁定结论：
   * - 默认仅提交 dirtyItemKeysByRound[r]（严禁把未确认默认候选批量写回覆盖已保存历史）；
   * - 超过 200 项自动按 200 上限分批提交；
   * - 任何错误（含断网/响应丢失）均保留已成功记录与未确认草稿并强制触发比对重查，结果未知且重查失败时禁冻。
   */
  async function submitActiveRoundDecisions(options?: { itemKeys?: string[] }): Promise<boolean> {
    const r = activeRound.value;
    const comp = comparisonByRound.value[r];
    if (!comp || isFrozen.value || isActiveRoundReadOnly.value || submitting.value || loading.value) {
      return false;
    }

    const epoch = loadEpoch;
    const capturedDocId = docId.value;
    const itemType =
      r === 2 ? AdjudicationRequest.itemType.RELATION : AdjudicationRequest.itemType.PROPOSITION;
    const roundItems = r === 1 ? effectiveRound1Items.value : effectiveRound2Items.value;
    const draftMap = draftDecisionsByRound.value[r];

    const targetKeys = options?.itemKeys
      ? [...new Set(options.itemKeys)].filter((k) => Boolean(draftMap[k]))
      : [...dirtyItemKeysByRound.value[r]];

    const rawList = targetKeys
      .map((k) => draftMap[k])
      .filter((d): d is AdjudicationDecisionItem => Boolean(d));

    if (rawList.length === 0) {
      const rem = r === 2 ? round2RemainingConflicts.value : round1RemainingConflicts.value;
      if (rem === 0) {
        lastError.value =
          comp.summary.conflictItems === 0
            ? '本轮全部标注员提交完全一致（零分歧），无需提交分歧裁定。'
            : '本轮全部分歧已在服务端裁定完成，无需重复提交；如需修订某条请先明确选择新方案。';
      } else {
        lastError.value =
          '请先明确选择至少一条需要提交或修订的裁定方案；系统不会将未确认的默认候选写回服务端。';
      }
      return false;
    }

    const sanitizedList = rawList.map((d) => sanitizeDecisionForRequest(itemType, d));
    const validationError = validateAdjudicationDecisions(
      itemType,
      sanitizedList,
      roundItems.length > 0 ? roundItems : comp.items,
      submittedDecisionsByRound.value[r],
      new Set(availablePropositionKeys.value),
      { enforceMaxBatch: false },
    );
    if (validationError) {
      lastErrorCode.value = validationError.code;
      lastError.value = validationError.message;
      return false;
    }

    const chunks = chunkDecisions(sanitizedList, MAX_DECISIONS_PER_BATCH);
    const submitToken = ++writeTokenSeq;
    activeSubmitToken = submitToken;
    submitting.value = true;
    lastError.value = '';
    lastErrorCode.value = null;
    batchProgress.value = {
      totalBatches: chunks.length,
      completedBatches: 0,
      totalItems: sanitizedList.length,
      succeededItems: 0,
    };

    let succeededSoFar = 0;
    let failedBatchIndex = 0;
    try {
      for (let i = 0; i < chunks.length; i += 1) {
        failedBatchIndex = i;
        const chunk = chunks[i];
        const res = await submitAdjudication(capturedDocId, {
          itemType,
          expectedRound: comp.round,
          decisions: chunk,
        });
        if (!isCurrent(epoch, capturedDocId)) return false;

        lastRoundResultByRound.value = {
          ...lastRoundResultByRound.value,
          [r]: res,
        };
        const mergedSubmitted = { ...submittedDecisionsByRound.value[r] };
        const syncedDrafts = { ...draftDecisionsByRound.value[r] };
        const succeededKeys = new Set<string>();
        for (const d of chunk) {
          mergedSubmitted[d.itemKey] = { ...d };
          syncedDrafts[d.itemKey] = { ...d };
          succeededKeys.add(d.itemKey);
        }
        submittedDecisionsByRound.value = {
          ...submittedDecisionsByRound.value,
          [r]: mergedSubmitted,
        };
        draftDecisionsByRound.value = {
          ...draftDecisionsByRound.value,
          [r]: syncedDrafts,
        };
        selectedItemKeysByRound.value = {
          ...selectedItemKeysByRound.value,
          [r]: selectedItemKeysByRound.value[r].filter((k) => !succeededKeys.has(k)),
        };
        succeededSoFar += chunk.length;
        batchProgress.value = {
          totalBatches: chunks.length,
          completedBatches: i + 1,
          totalItems: sanitizedList.length,
          succeededItems: succeededSoFar,
        };
      }

      await refreshRoundComparisonSilent(capturedDocId, r, epoch);
      return true;
    } catch (error: unknown) {
      if (!isCurrent(epoch, capturedDocId)) return false;
      const uncertain = isUncertainSubmitError(error);
      lastErrorCode.value = error instanceof ApiError ? error.code : null;
      const detail = formatAdjudicationError(error, '提交裁定失败');

      // 无论 ApiError 还是网络断开异常，均强制触发比对重查以核实服务端状态，同时保留未确认草稿
      const recheckedOk = await refreshRoundComparisonSilent(capturedDocId, r, epoch);
      if (!isCurrent(epoch, capturedDocId)) return false;

      if (uncertain) {
        const latestRem = r === 2 ? round2RemainingConflicts.value : round1RemainingConflicts.value;
        const batchLabel =
          chunks.length > 1
            ? `第 ${failedBatchIndex + 1}/${chunks.length} 批结果未知（前 ${succeededSoFar} / ${sanitizedList.length} 条已确认落库）`
            : '提交结果未知';
        if (recheckedOk) {
          unverifiedSubmitByRound.value = {
            ...unverifiedSubmitByRound.value,
            [r]: false,
          };
          const remTip = latestRem !== null ? `，当前服务端剩余未决 ${latestRem} 项` : '';
          lastError.value = `网络异常导致${batchLabel}；已自动核查服务端最新状态${remTip}，剩余草稿已保留，请核实后再决定是否重发。`;
        } else {
          unverifiedSubmitByRound.value = {
            ...unverifiedSubmitByRound.value,
            [r]: true,
          };
          lastError.value = `网络异常导致${batchLabel}，且自动核查最新状态失败；已暂停定稿/冻结操作并保留草稿，请先刷新核实服务端状态，避免盲目重发。`;
        }
      } else {
        lastError.value =
          chunks.length > 1
            ? `分批提交中断（前 ${succeededSoFar} / ${sanitizedList.length} 条已确认落库，剩余条目已保留在草稿中）：${detail}`
            : detail;
      }
      return false;
    } finally {
      if (submitToken === activeSubmitToken) {
        submitting.value = false;
        activeSubmitToken = null;
      }
    }
  }

  /** UC-16 第一阶段：正式调用 POST /documents/{docId}/proposition-freeze（无请求体，绝不误调最终 /freeze）。 */
  async function freezeCurrentPropositions(): Promise<boolean> {
    const readiness = propositionFreezeReadiness.value;
    if (!readiness.allowed) {
      lastErrorCode.value = 4002;
      lastError.value = readiness.reasons[0] || '当前条件尚不满足第一轮命题定稿要求';
      return false;
    }

    const epoch = loadEpoch;
    const capturedDocId = docId.value;
    const submitToken = ++writeTokenSeq;
    activeSubmitToken = submitToken;
    submitting.value = true;
    lastError.value = '';
    lastErrorCode.value = null;
    try {
      const res = await freezePropositions(capturedDocId);
      if (!isCurrent(epoch, capturedDocId)) return false;
      propositionFreezeInfo.value = res;
      latestServerStage.value = ComparisonVO.stage.AWAITING_RELATION_SUBMISSION;
      await refreshRoundComparisonSilent(capturedDocId, 1, epoch);
      return true;
    } catch (error: unknown) {
      if (!isCurrent(epoch, capturedDocId)) return false;
      lastErrorCode.value = error instanceof ApiError ? error.code : null;
      lastError.value = formatAdjudicationError(error, '第一轮命题定稿失败');
      await refreshRoundComparisonSilent(capturedDocId, 1, epoch);
      return false;
    } finally {
      if (submitToken === activeSubmitToken) {
        submitting.value = false;
        activeSubmitToken = null;
      }
    }
  }

  /** UC-16 第二阶段：最终冻结定稿（UI 与 Action 双重执行全部门禁，含全量完整性和 stage/adjudicable 校验）。 */
  async function freezeCurrentDocument(body: FreezeRequest = {}): Promise<boolean> {
    const readiness = freezeReadiness.value;
    if (!readiness.allowed) {
      lastErrorCode.value = 4002;
      lastError.value = readiness.reasons[0] || '当前条件不满足最终冻结要求';
      return false;
    }

    const epoch = loadEpoch;
    const capturedDocId = docId.value;
    const submitToken = ++writeTokenSeq;
    activeSubmitToken = submitToken;
    submitting.value = true;
    lastError.value = '';
    lastErrorCode.value = null;
    freezeUnavailableNotice.value = '';
    try {
      // #56 语义收敛：科研冻结仅生成不可变科研快照，绝不发送 createStandardAnswer=true；教学样例由教师另行派生
      const payload: FreezeRequest = {};
      if (typeof body.comment === 'string') {
        const trimmed = body.comment.trim();
        payload.comment = trimmed || null;
      } else if (body.comment === null) {
        payload.comment = null;
      }
      const res = await freezeDocument(capturedDocId, payload);
      if (!isCurrent(epoch, capturedDocId)) return false;
      freezeInfo.value = res;
      frozenLocked.value = true;
      latestServerStage.value = ComparisonVO.stage.FROZEN;
      activeStage.value = 'FREEZE';
      return true;
    } catch (error: unknown) {
      if (!isCurrent(epoch, capturedDocId)) return false;
      if (error instanceof ApiError) {
        lastErrorCode.value = error.code;
        if (isFreezeEndpointUnavailable(error)) {
          freezeUnavailableNotice.value =
            '当前服务端尚未开放最终冻结功能；您已提交的两轮裁定结论均已安全保留。';
          lastError.value = freezeUnavailableNotice.value;
          return false;
        }
      }
      lastError.value = formatAdjudicationError(error, '冻结定稿失败');
      // 4002 或断网后依权威比对刷新真实阶段（例如已在别处冻结则返回 stage=FROZEN），绝不按文案猜锁
      await refreshRoundComparisonSilent(capturedDocId, 2, epoch);
      return false;
    } finally {
      if (submitToken === activeSubmitToken) {
        submitting.value = false;
        activeSubmitToken = null;
      }
    }
  }

  return {
    docId,
    activeStage,
    activeRound,
    activeItemType,
    includeUnchanged,
    isBusy,
    // Authoritative server stage & completeness
    serverStage,
    isAwaitingRelationSubmission,
    reviewDoc,
    queueByRound,
    round1Completeness,
    round2Completeness,
    activeCompleteness,
    isRound1Historical,
    isActiveRoundReadOnly,
    // Full items integrity tracking
    round1FullItemsState,
    round2FullItemsState,
    round1FullItemsComplete,
    round2FullItemsComplete,
    // Stage 1
    segLoading,
    segPublishing,
    segError,
    segStatusMessage,
    segCandidates,
    segConsistency,
    selectedAnnotatorId,
    selectedCandidate,
    segPublishedVersionId,
    segAlreadyPublished,
    // Stage 2 & 3
    loading,
    submitting,
    ready,
    lastError,
    lastErrorCode,
    batchProgress,
    unverifiedSubmitByRound,
    comparison,
    comparisonByRound,
    round1Comparison,
    round2Comparison,
    round1IntervalCheck,
    visibleItems,
    effectiveRound1Items,
    effectiveRound2Items,
    authoritativePropositions,
    draftDecisionsByRound,
    submittedDecisionsByRound,
    activeDraftDecisions,
    activeSubmittedDecisions,
    selectedItemKeysByRound,
    activeSelectedKeys,
    dirtyItemKeysByRound,
    activeDirtyKeys,
    hasUnsavedChanges,
    lastRoundResult,
    lastRoundResultByRound,
    round1ZeroConflict,
    round2ZeroConflict,
    round1RawConflicts,
    round2RawConflicts,
    round1RemainingConflicts,
    round2RemainingConflicts,
    round1Coverage,
    availablePropositionKeys,
    availableRelationKeys,
    incompleteIdentityRelations,
    propositionFreezeInfo,
    propositionFreezeReadiness,
    canFreezePropositions,
    propositionFreezeDisabledReason,
    canConfirmRound1OpenRelations,
    diagramState,
    diagramModel,
    // Stage 4
    freezeInfo,
    isFrozen,
    freezeReadiness,
    canFinalFreeze,
    freezeDisabledReason,
    freezeUnavailableNotice,
    serverFreezePermitted,
    // Actions
    loadWorkspace,
    loadSegmentationStage,
    publishSelectedSegmentation,
    loadComparison,
    retryFullItemsLoad,
    updateDraftDecision,
    clearDraftDecision,
    discardUnsavedChanges,
    toggleItemSelection,
    setRoundSelection,
    adoptExclusiveInPropositionGroup,
    submitActiveRoundDecisions,
    freezeCurrentPropositions,
    freezeCurrentDocument,
  };
});
