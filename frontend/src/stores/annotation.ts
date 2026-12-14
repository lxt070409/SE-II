import { computed, reactive, ref } from 'vue';
import { defineStore } from 'pinia';
import {
  getWorkbench,
  listAdjudicationQueue,
  savePropositions as savePropositionsApi,
  saveRelations as saveRelationsApi,
  saveSegments as saveSegmentsApi,
  submitAnnotation as submitAnnotationApi,
  withdrawAnnotation as withdrawAnnotationApi,
  type AdjudicationQueueItem,
  type AdjudicationQueueQuery,
  type AnnotationProposition,
  type AnnotationRelation,
  type AnnotationSegment,
  type AnnotationSubmissionIssue,
  type LabelConfigItem,
} from '@/api/annotation';
import {
  extractSubmissionIssues,
  extractVersionConflict,
  getErrorMessage,
  type VersionConflictData,
} from '@/api/errorMessages';
import { AnnotationRound, LabelConfigItem as LabelConfigNamespace, SubmissionStatus } from '@/api/generated';
import { validateRelationsGraph } from '@/utils/relationGraph';
import { ApiError } from '@/api/http';
import {
  cloneDraftTriplet,
  mergeSegmentsWithSync,
  recoverPropositions,
  splitSegmentWithSync,
  type DraftTriplet,
} from '@/utils/draftIntegrity';
import { findRecommendedSplitOffset } from '@/utils/segmentation';

export type SaveStatus = 'idle' | 'saving' | 'saved' | 'conflict' | 'error';
type CollectionKey = 'segments' | 'propositions' | 'relations';

const MAX_UNDO_STEPS = 20;

export const useAnnotationStore = defineStore('annotation', () => {
  // 工作台加载态与元数据
  const loading = ref(false);
  const ready = ref(false);
  const taskId = ref(1);
  const docId = ref(101);
  const assignmentId = ref(0);
  const guideVersion = ref('v1.2');
  const docVersion = ref<string | null>(null);
  const uniformTextVersion = ref<string | null>(null);
  const textSnapshot = ref('');
  const charStart = ref(0);
  const charEnd = ref(0);
  const round = ref<AnnotationRound>(AnnotationRound.PROPOSITION);
  const version = ref(0);
  const readOnly = ref(false);
  const relationsEditable = ref(false);
  const labels = ref<LabelConfigItem[]>([]);

  // 三大集合草稿
  const segments = ref<AnnotationSegment[]>([]);
  const propositions = ref<AnnotationProposition[]>([]);
  const relations = ref<AnnotationRelation[]>([]);

  // 20 步三元组撤销/重做栈（同步恢复切分/命题/关系）
  const undoStack = ref<DraftTriplet[]>([]);
  const redoStack = ref<DraftTriplet[]>([]);

  // 脏标记与编辑序号（防迟到响应覆盖本地新编辑）
  const dirty = reactive<Record<CollectionKey, boolean>>({
    segments: false,
    propositions: false,
    relations: false,
  });
  const editSeq: Record<CollectionKey, number> = {
    segments: 0,
    propositions: 0,
    relations: 0,
  };

  // 提交、冲突与校验状态
  const saveStatus = ref<SaveStatus>('idle');
  const lastError = ref('');
  const conflictInfo = ref<VersionConflictData | null>(null);
  const submissionIssues = ref<AnnotationSubmissionIssue[]>([]);
  const activeSubmissionId = ref<number | null>(null);
  const submitting = ref(false);
  const withdrawing = ref(false);
  const recoveredDraft = ref(false);

  // 原文与 SVG 图示双向选中态
  const selectedSegmentId = ref<string | null>(null);
  const selectedPropositionId = ref<string | null>(null);
  const selectedRelationId = ref<string | null>(null);

  // 待裁定清单（UC-12）
  const queueLoading = ref(false);
  const queueItems = ref<AdjudicationQueueItem[]>([]);
  const queueTotal = ref(0);
  const queuePage = ref(1);
  const queueSize = ref(20);
  const queueError = ref('');

  // 加载批次隔离与真正串行写入链
  let loadEpoch = 0;
  let writeChain: Promise<unknown> = Promise.resolve();

  const nonPropositionCodes = computed(
    () =>
      new Set(
        labels.value
          .filter((l) => l.category === LabelConfigNamespace.category.NON_PROPOSITION)
          .map((l) => l.code),
      ),
  );

  const hasUnsavedChanges = computed(
    () => dirty.segments || dirty.propositions || dirty.relations,
  );

  const canEditSegmentsAndPropositions = computed(
    () => ready.value && !submitting.value && !readOnly.value && round.value === AnnotationRound.PROPOSITION,
  );

  const canEditRelations = computed(
    () =>
      ready.value &&
      !readOnly.value &&
      !submitting.value &&
      relationsEditable.value &&
      round.value === AnnotationRound.RELATION,
  );

  function markDirty(key: CollectionKey): void {
    editSeq[key] += 1;
    dirty[key] = true;
  }

  function resetDocumentState(nextTaskId: number, nextDocId: number): void {
    ready.value = false;
    taskId.value = nextTaskId;
    docId.value = nextDocId;
    assignmentId.value = 0;
    docVersion.value = null;
    uniformTextVersion.value = null;
    textSnapshot.value = '';
    charStart.value = 0;
    charEnd.value = 0;
    version.value = 0;
    readOnly.value = true;
    relationsEditable.value = false;
    labels.value = [];
    segments.value = [];
    propositions.value = [];
    relations.value = [];
    undoStack.value = [];
    redoStack.value = [];
    dirty.segments = false;
    dirty.propositions = false;
    dirty.relations = false;
    editSeq.segments = 0;
    editSeq.propositions = 0;
    editSeq.relations = 0;
    conflictInfo.value = null;
    submissionIssues.value = [];
    activeSubmissionId.value = null;
    submitting.value = false;
    withdrawing.value = false;
    recoveredDraft.value = false;
    selectedSegmentId.value = null;
    selectedPropositionId.value = null;
    selectedRelationId.value = null;
    lastError.value = '';
    saveStatus.value = 'idle';
  }

  function handleMutationError(error: unknown, epoch: number): string {
    if (epoch !== loadEpoch) return '';
    const conflict = extractVersionConflict(error);
    if (conflict) {
      saveStatus.value = 'conflict';
      conflictInfo.value = conflict;
      const msg = getErrorMessage(3001);
      lastError.value = msg;
      return msg;
    }

    const issues = extractSubmissionIssues(error);
    if (issues.length > 0) {
      saveStatus.value = 'error';
      submissionIssues.value = issues;
      const msg = getErrorMessage(3004);
      lastError.value = msg;
      return msg;
    }

    saveStatus.value = 'error';
    const msg =
      error instanceof ApiError
        ? getErrorMessage(error.code, error.message)
        : '网络异常，请稍后重试';
    lastError.value = msg;
    return msg;
  }

  /** 将所有写操作排入按 loadEpoch 隔离的严格串行队列。 */
  function enqueueWrite<T>(task: (epoch: number) => Promise<T>, fallback: T): Promise<T> {
    const epoch = loadEpoch;
    const next = writeChain.then(async () => {
      if (epoch !== loadEpoch || !ready.value) {
        return fallback;
      }
      const prevStatus = saveStatus.value;
      saveStatus.value = 'saving';
      try {
        const result = await task(epoch);
        if (epoch === loadEpoch && saveStatus.value === 'saving') {
          saveStatus.value = result ? 'saved' : prevStatus;
        }
        return result;
      } catch (error: unknown) {
        handleMutationError(error, epoch);
        return fallback;
      }
    });
    writeChain = next;
    return next;
  }

  async function loadWorkbench(nextTaskId: number, nextDocId: number): Promise<void> {
    const epoch = ++loadEpoch;
    loading.value = true;
    resetDocumentState(nextTaskId, nextDocId);
    writeChain = Promise.resolve();

    try {
      const data = await getWorkbench(nextTaskId, nextDocId);
      if (epoch !== loadEpoch) return;
      taskId.value = data.taskId;
      docId.value = data.docId;
      assignmentId.value = data.assignmentId;
      guideVersion.value = data.guideVersion;
      docVersion.value = data.docVersion;
      uniformTextVersion.value = data.uniformTextVersion;
      textSnapshot.value = data.textSnapshot;
      charStart.value = data.charStart;
      charEnd.value = data.charEnd;
      round.value = data.round;
      version.value = data.version;
      readOnly.value = data.readOnly;
      activeSubmissionId.value = data.activeSubmissionId;
      relationsEditable.value = data.relationsEditable;
      labels.value = data.labels;
      segments.value = data.segments;
      propositions.value = data.propositions;
      relations.value = data.relations;
      if (!data.readOnly && data.round === AnnotationRound.PROPOSITION && data.segments.length) {
        const repaired = recoverPropositions(
          data.segments, data.propositions, data.textSnapshot, data.charStart, data.charEnd,
        );
        if (repaired) {
          propositions.value = repaired;
          recoveredDraft.value = true;
          markDirty('propositions');
        }
      }
      ready.value = true;
      saveStatus.value = 'idle';
    } catch (error: unknown) {
      if (epoch !== loadEpoch) return;
      ready.value = false;
      handleMutationError(error, epoch);
      throw error;
    } finally {
      if (epoch === loadEpoch) {
        loading.value = false;
      }
    }
  }

  function pushUndoTriplet(): void {
    const snap = cloneDraftTriplet({
      segments: segments.value,
      propositions: propositions.value,
      relations: relations.value,
    });
    const next = [...undoStack.value, snap];
    if (next.length > MAX_UNDO_STEPS) next.shift();
    undoStack.value = next;
    redoStack.value = [];
  }

  function splitSegmentLocal(segId: string, quoteProtect: boolean): boolean {
    if (!canEditSegmentsAndPropositions.value) return false;
    const seg = segments.value.find((s) => s.id === segId);
    if (!seg) return false;
    const offset = findRecommendedSplitOffset(
      textSnapshot.value,
      seg,
      quoteProtect,
      charStart.value,
      charEnd.value,
    );
    if (offset === null) return false;

    pushUndoTriplet();
    const result = splitSegmentWithSync(
      { segments: segments.value, propositions: propositions.value, relations: relations.value },
      segId,
      offset,
      textSnapshot.value,
      charStart.value,
      charEnd.value,
    );
    if (!result) {
      undoStack.value = undoStack.value.slice(0, -1);
      return false;
    }

    segments.value = result.next.segments;
    propositions.value = result.next.propositions;
    relations.value = result.next.relations;
    markDirty('segments');
    markDirty('propositions');
    return true;
  }

  function mergeSegmentLocal(segId: string): boolean {
    if (!canEditSegmentsAndPropositions.value) return false;
    const prevRelCount = relations.value.length;
    pushUndoTriplet();
    const result = mergeSegmentsWithSync(
      { segments: segments.value, propositions: propositions.value, relations: relations.value },
      segId,
      textSnapshot.value,
      charStart.value,
      charEnd.value,
    );
    if (!result) {
      undoStack.value = undoStack.value.slice(0, -1);
      return false;
    }

    segments.value = result.next.segments;
    propositions.value = result.next.propositions;
    relations.value = result.next.relations;
    markDirty('segments');
    markDirty('propositions');
    if (relations.value.length !== prevRelCount && round.value === AnnotationRound.RELATION) {
      markDirty('relations');
    }
    return true;
  }

  function undoDraftLocal(): boolean {
    if (!canEditSegmentsAndPropositions.value || undoStack.value.length === 0) return false;
    const prev = undoStack.value[undoStack.value.length - 1];
    redoStack.value = [
      ...redoStack.value,
      cloneDraftTriplet({
        segments: segments.value,
        propositions: propositions.value,
        relations: relations.value,
      }),
    ];
    undoStack.value = undoStack.value.slice(0, -1);
    segments.value = prev.segments;
    propositions.value = prev.propositions;
    relations.value = prev.relations;
    markDirty('segments');
    markDirty('propositions');
    return true;
  }

  function redoDraftLocal(): boolean {
    if (!canEditSegmentsAndPropositions.value || redoStack.value.length === 0) return false;
    const next = redoStack.value[redoStack.value.length - 1];
    undoStack.value = [
      ...undoStack.value,
      cloneDraftTriplet({
        segments: segments.value,
        propositions: propositions.value,
        relations: relations.value,
      }),
    ];
    redoStack.value = redoStack.value.slice(0, -1);
    segments.value = next.segments;
    propositions.value = next.propositions;
    relations.value = next.relations;
    markDirty('segments');
    markDirty('propositions');
    return true;
  }

  function updatePropositionLabelLocal(propId: string, labelCode: string | null, subLabelCode: string | null): boolean {
    if (!canEditSegmentsAndPropositions.value) return false;
    const target = propositions.value.find((p) => p.id === propId);
    if (!target) return false;
    target.labelCode = labelCode;
    target.subLabelCode = subLabelCode;
    markDirty('propositions');
    return true;
  }

  function applyRelationEdit(next: AnnotationRelation[]): boolean {
    const error = validateRelationsGraph(next, {
      propositions: propositions.value,
      nonPropositionCodes: nonPropositionCodes.value,
    });
    if (error) {
      lastError.value = error.message;
      return false;
    }
    relations.value = next;
    markDirty('relations');
    return true;
  }

  function addRelationLocal(rel: AnnotationRelation): boolean {
    return canEditRelations.value && applyRelationEdit([...relations.value, rel]);
  }

  function removeRelationLocal(relId: string): boolean {
    if (!canEditRelations.value) return false;
    const next = relations.value.filter((r) => r.id !== relId);
    if (next.length === relations.value.length) return false;
    return applyRelationEdit(next);
  }

  async function persistCollectionNow(
    key: CollectionKey,
    epoch: number,
    expectedVersionOverride?: number,
  ): Promise<boolean> {
    if (epoch !== loadEpoch || !ready.value) return false;
    const capturedDocId = docId.value;
    const capturedSeq = editSeq[key];
    const expectedVersion = expectedVersionOverride ?? version.value;

    try {
      if (key === 'segments') {
        const payload = segments.value.map((s) => ({ ...s }));
        const res = await saveSegmentsApi(capturedDocId, {
          expectedVersion,
          segments: payload,
        });
        if (epoch !== loadEpoch) return false;
        version.value = res.version;
        conflictInfo.value = null;
        if (editSeq.segments === capturedSeq) {
          segments.value = res.segments;
          dirty.segments = false;
        }
      } else if (key === 'propositions') {
        const payload = propositions.value.map((p) => ({ ...p }));
        const res = await savePropositionsApi(capturedDocId, {
          expectedVersion,
          propositions: payload,
        });
        if (epoch !== loadEpoch) return false;
        version.value = res.version;
        conflictInfo.value = null;
        if (editSeq.propositions === capturedSeq) {
          propositions.value = res.propositions;
          dirty.propositions = false;
          recoveredDraft.value = false;
        }
      } else {
        const payload = relations.value.slice();
        const res = await saveRelationsApi(capturedDocId, {
          expectedVersion,
          relations: payload,
        });
        if (epoch !== loadEpoch) return false;
        version.value = res.version;
        conflictInfo.value = null;
        if (editSeq.relations === capturedSeq) {
          relations.value = res.relations;
          dirty.relations = false;
        }
      }
      return true;
    } catch (error: unknown) {
      handleMutationError(error, epoch);
      return false;
    }
  }

  function saveSegments(nextSegments?: AnnotationSegment[]): Promise<boolean> {
    if (!canEditSegmentsAndPropositions.value) {
      lastError.value = getErrorMessage(2002);
      return Promise.resolve(false);
    }
    if (nextSegments) {
      segments.value = nextSegments.map((s) => ({ ...s }));
      markDirty('segments');
    }
    return enqueueWrite((epoch) => persistCollectionNow('segments', epoch), false);
  }

  function savePropositions(nextPropositions?: AnnotationProposition[]): Promise<boolean> {
    if (!canEditSegmentsAndPropositions.value) {
      lastError.value = getErrorMessage(2002);
      return Promise.resolve(false);
    }
    if (nextPropositions) {
      propositions.value = nextPropositions.map((p) => ({ ...p }));
      markDirty('propositions');
    }
    return enqueueWrite((epoch) => persistCollectionNow('propositions', epoch), false);
  }

  function saveRelations(nextRelations?: AnnotationRelation[]): Promise<boolean> {
    if (!canEditRelations.value) {
      lastError.value = getErrorMessage(2002);
      return Promise.resolve(false);
    }
    if (nextRelations) {
      relations.value = nextRelations.slice();
      markDirty('relations');
    }
    return enqueueWrite((epoch) => persistCollectionNow('relations', epoch), false);
  }

  /** 按当前轮次落盘所有未保存集合（严格串行，任一失败即中止；可选覆盖首条请求的版本号）。 */
  async function flushDirtyCollectionsNow(
    epoch: number,
    firstExpectedVersion?: number,
  ): Promise<boolean> {
    let nextOverride = firstExpectedVersion;
    const flushOne = async (key: CollectionKey): Promise<boolean> => {
      if (!dirty[key]) return true;
      const ok = await persistCollectionNow(key, epoch, nextOverride);
      if (ok) nextOverride = undefined;
      return ok;
    };
    if (round.value === AnnotationRound.PROPOSITION) {
      if (!(await flushOne('segments'))) return false;
      if (!(await flushOne('propositions'))) return false;
    } else if (round.value === AnnotationRound.RELATION) {
      if (!(await flushOne('relations'))) return false;
    }
    return true;
  }

  function saveAllDirty(): Promise<boolean> {
    if (!ready.value || readOnly.value || submitting.value || withdrawing.value) return Promise.resolve(false);
    return enqueueWrite((epoch) => flushDirtyCollectionsNow(epoch), false);
  }

  function submitCurrentRound(): Promise<boolean> {
    if (!ready.value || readOnly.value || submitting.value || withdrawing.value) return Promise.resolve(false);
    // 入队时就锁定快照，覆盖等待前序保存、落盘及提交请求的整个时间段。
    const submitEpoch = loadEpoch;
    submitting.value = true;
    return enqueueWrite(async (epoch) => {
      submissionIssues.value = [];

      // 提交前强制先保存所有未落盘修改，任一失败即中止提交
      const flushed = await flushDirtyCollectionsNow(epoch);
      if (!flushed || epoch !== loadEpoch) return false;

      try {
        const res = await submitAnnotationApi(docId.value, {
          expectedVersion: version.value,
          round: round.value,
        });
        if (epoch !== loadEpoch) return false;
        version.value = res.version;
        conflictInfo.value = null;
        activeSubmissionId.value = res.submission.status === SubmissionStatus.SUBMITTED
          ? res.submission.submissionId
          : null;
        readOnly.value = true;
        saveStatus.value = 'saved';
        return true;
      } catch (error: unknown) {
        handleMutationError(error, epoch);
        return false;
      }
    }, false).finally(() => {
      if (submitEpoch === loadEpoch) submitting.value = false;
    });
  }

  function withdrawLatestSubmission(): Promise<boolean> {
    if (!ready.value || !readOnly.value || !activeSubmissionId.value || submitting.value || withdrawing.value) {
      return Promise.resolve(false);
    }
    const withdrawEpoch = loadEpoch;
    const targetSubmissionId = activeSubmissionId.value;
    withdrawing.value = true;
    return enqueueWrite(async (epoch) => {
      if (activeSubmissionId.value !== targetSubmissionId || !readOnly.value) return false;
      try {
        const res = await withdrawAnnotationApi(docId.value, {
          submissionId: targetSubmissionId,
          expectedVersion: version.value,
        });
        if (epoch !== loadEpoch) return false;
        version.value = res.version;
        conflictInfo.value = null;
        activeSubmissionId.value = null;
        readOnly.value = false;
        saveStatus.value = 'saved';
        return true;
      } catch (error: unknown) {
        handleMutationError(error, epoch);
        return false;
      }
    }, false).finally(() => {
      if (withdrawEpoch === loadEpoch) withdrawing.value = false;
    });
  }

  /** 冲突恢复方式 1：用户明确选择基于服务端最新版本重放当前保留的本地草稿。 */
  function replayDraftOnLatestVersion(): Promise<boolean> {
    if (!conflictInfo.value || !ready.value || submitting.value || withdrawing.value) {
      return Promise.resolve(false);
    }
    // 没有本地改动时无法重放。重新读取整份快照，交由用户核对后再次提交。
    if (!hasUnsavedChanges.value) {
      return discardDraftAndReload().then(() => true, () => false);
    }
    const targetVersion = conflictInfo.value.currentVersion;
    return enqueueWrite(async (epoch) => {
      if (!conflictInfo.value || !hasUnsavedChanges.value) return false;
      // 写入成功前绝不提前改写本地 version 或清空 conflictInfo，避免失败后下次普通保存静默覆盖远端。
      return flushDirtyCollectionsNow(epoch, targetVersion);
    }, false);
  }

  /** 冲突恢复方式 2：用户明确放弃本地草稿并重新拉取服务端最新快照。 */
  function discardDraftAndReload(): Promise<void> {
    return loadWorkbench(taskId.value, docId.value);
  }

  async function fetchAdjudicationQueue(query: AdjudicationQueueQuery = {}): Promise<void> {
    queueLoading.value = true;
    queueError.value = '';
    try {
      const pageData = await listAdjudicationQueue({
        page: query.page ?? queuePage.value,
        size: query.size ?? queueSize.value,
        taskId: query.taskId,
        cause: query.cause,
      });
      queueItems.value = pageData.items;
      queueTotal.value = pageData.total;
      queuePage.value = pageData.page;
      queueSize.value = pageData.size;
    } catch (error: unknown) {
      queueError.value =
        error instanceof ApiError
          ? getErrorMessage(error.code, error.message)
          : '加载待裁定清单失败';
    } finally {
      queueLoading.value = false;
    }
  }

  function clearConflict(): void {
    conflictInfo.value = null;
    if (saveStatus.value === 'conflict') {
      saveStatus.value = 'idle';
    }
  }

  function clearSubmissionIssues(): void {
    submissionIssues.value = [];
  }

  return {
    loading,
    ready,
    taskId,
    docId,
    assignmentId,
    guideVersion,
    docVersion,
    uniformTextVersion,
    textSnapshot,
    charStart,
    charEnd,
    round,
    version,
    readOnly,
    relationsEditable,
    labels,
    segments,
    propositions,
    relations,
    undoStack,
    redoStack,
    dirty,
    hasUnsavedChanges,
    canEditSegmentsAndPropositions,
    canEditRelations,
    saveStatus,
    lastError,
    conflictInfo,
    submissionIssues,
    activeSubmissionId,
    submitting,
    withdrawing,
    recoveredDraft,
    selectedSegmentId,
    selectedPropositionId,
    selectedRelationId,
    queueLoading,
    queueItems,
    queueTotal,
    queuePage,
    queueSize,
    queueError,
    nonPropositionCodes,
    loadWorkbench,
    splitSegmentLocal,
    mergeSegmentLocal,
    undoDraftLocal,
    redoDraftLocal,
    updatePropositionLabelLocal,
    addRelationLocal,
    removeRelationLocal,
    saveSegments,
    savePropositions,
    saveRelations,
    saveAllDirty,
    submitCurrentRound,
    withdrawLatestSubmission,
    replayDraftOnLatestVersion,
    discardDraftAndReload,
    fetchAdjudicationQueue,
    clearConflict,
    clearSubmissionIssues,
  };
});
