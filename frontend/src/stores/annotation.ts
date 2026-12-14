import { computed, ref } from 'vue';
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
  type AnnotationSubmission,
  type AnnotationSubmissionIssue,
  type LabelConfigItem,
} from '@/api/annotation';
import {
  extractSubmissionIssues,
  extractVersionConflict,
  getErrorMessage,
  type VersionConflictData,
} from '@/api/errorMessages';
import { AnnotationRound, LabelConfigItem as LabelConfigNamespace } from '@/api/generated';
import { ApiError } from '@/api/http';

export type SaveStatus = 'idle' | 'saving' | 'saved' | 'conflict' | 'error';

const MAX_UNDO_STEPS = 20;

export const useAnnotationStore = defineStore('annotation', () => {
  // 工作台元数据
  const loading = ref(false);
  const taskId = ref(1);
  const docId = ref(101);
  const assignmentId = ref(0);
  const guideVersion = ref('v1.2');
  const docVersion = ref<string | null>(null);
  const uniformTextVersion = ref<string | null>(null);
  const textSnapshot = ref('');
  const round = ref<AnnotationRound>(AnnotationRound.PROPOSITION);
  const version = ref(0);
  const readOnly = ref(false);
  const relationsEditable = ref(false);
  const labels = ref<LabelConfigItem[]>([]);

  // 三大集合草稿
  const segments = ref<AnnotationSegment[]>([]);
  const propositions = ref<AnnotationProposition[]>([]);
  const relations = ref<AnnotationRelation[]>([]);

  // 20 步切分撤销/重做栈
  const segmentUndoStack = ref<AnnotationSegment[][]>([]);
  const segmentRedoStack = ref<AnnotationSegment[][]>([]);

  // 提交、冲突与校验状态
  const saveStatus = ref<SaveStatus>('idle');
  const lastError = ref('');
  const conflictInfo = ref<VersionConflictData | null>(null);
  const submissionIssues = ref<AnnotationSubmissionIssue[]>([]);
  const latestSubmission = ref<AnnotationSubmission | null>(null);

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

  const nonPropositionCodes = computed(
    () =>
      new Set(
        labels.value
          .filter((l) => l.category === LabelConfigNamespace.category.NON_PROPOSITION)
          .map((l) => l.code),
      ),
  );

  function cloneSegments(list: AnnotationSegment[]): AnnotationSegment[] {
    return list.map((s) => ({ ...s }));
  }

  function handleMutationError(error: unknown): string {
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

  async function loadWorkbench(nextTaskId: number, nextDocId: number): Promise<void> {
    loading.value = true;
    lastError.value = '';
    conflictInfo.value = null;
    submissionIssues.value = [];
    try {
      const data = await getWorkbench(nextTaskId, nextDocId);
      taskId.value = data.taskId;
      docId.value = data.docId;
      assignmentId.value = data.assignmentId;
      guideVersion.value = data.guideVersion;
      docVersion.value = data.docVersion;
      uniformTextVersion.value = data.uniformTextVersion;
      textSnapshot.value = data.textSnapshot;
      round.value = data.round;
      version.value = data.version;
      readOnly.value = data.readOnly;
      relationsEditable.value = data.relationsEditable;
      labels.value = data.labels;
      segments.value = data.segments;
      propositions.value = data.propositions;
      relations.value = data.relations;
      segmentUndoStack.value = [];
      segmentRedoStack.value = [];
      saveStatus.value = 'idle';
    } catch (error: unknown) {
      handleMutationError(error);
      throw error;
    } finally {
      loading.value = false;
    }
  }

  function pushSegmentUndoSnapshot(): void {
    const next = [...segmentUndoStack.value, cloneSegments(segments.value)];
    if (next.length > MAX_UNDO_STEPS) {
      next.shift();
    }
    segmentUndoStack.value = next;
    segmentRedoStack.value = [];
  }

  function undoSegmentsLocal(): boolean {
    if (segmentUndoStack.value.length === 0) return false;
    const prev = segmentUndoStack.value[segmentUndoStack.value.length - 1];
    segmentRedoStack.value = [...segmentRedoStack.value, cloneSegments(segments.value)];
    segmentUndoStack.value = segmentUndoStack.value.slice(0, -1);
    segments.value = prev;
    return true;
  }

  function redoSegmentsLocal(): boolean {
    if (segmentRedoStack.value.length === 0) return false;
    const next = segmentRedoStack.value[segmentRedoStack.value.length - 1];
    segmentUndoStack.value = [...segmentUndoStack.value, cloneSegments(segments.value)];
    segmentRedoStack.value = segmentRedoStack.value.slice(0, -1);
    segments.value = next;
    return true;
  }

  async function saveSegments(nextSegments = segments.value): Promise<boolean> {
    saveStatus.value = 'saving';
    conflictInfo.value = null;
    try {
      const res = await saveSegmentsApi(docId.value, {
        expectedVersion: version.value,
        segments: nextSegments,
      });
      version.value = res.version;
      segments.value = res.segments;
      saveStatus.value = 'saved';
      return true;
    } catch (error: unknown) {
      handleMutationError(error);
      return false;
    }
  }

  async function savePropositions(nextPropositions = propositions.value): Promise<boolean> {
    saveStatus.value = 'saving';
    conflictInfo.value = null;
    try {
      const res = await savePropositionsApi(docId.value, {
        expectedVersion: version.value,
        propositions: nextPropositions,
      });
      version.value = res.version;
      propositions.value = res.propositions;
      saveStatus.value = 'saved';
      return true;
    } catch (error: unknown) {
      handleMutationError(error);
      return false;
    }
  }

  async function saveRelations(nextRelations = relations.value): Promise<boolean> {
    saveStatus.value = 'saving';
    conflictInfo.value = null;
    try {
      const res = await saveRelationsApi(docId.value, {
        expectedVersion: version.value,
        relations: nextRelations,
      });
      version.value = res.version;
      relations.value = res.relations;
      saveStatus.value = 'saved';
      return true;
    } catch (error: unknown) {
      handleMutationError(error);
      return false;
    }
  }

  async function submitCurrentRound(): Promise<boolean> {
    saveStatus.value = 'saving';
    conflictInfo.value = null;
    submissionIssues.value = [];
    try {
      const res = await submitAnnotationApi(docId.value, {
        expectedVersion: version.value,
        round: round.value,
      });
      version.value = res.version;
      latestSubmission.value = res.submission;
      readOnly.value = true;
      saveStatus.value = 'saved';
      return true;
    } catch (error: unknown) {
      handleMutationError(error);
      return false;
    }
  }

  async function withdrawLatestSubmission(): Promise<boolean> {
    if (!latestSubmission.value) return false;
    saveStatus.value = 'saving';
    conflictInfo.value = null;
    try {
      const res = await withdrawAnnotationApi(docId.value, {
        submissionId: latestSubmission.value.submissionId,
        expectedVersion: version.value,
      });
      version.value = res.version;
      latestSubmission.value = res.submission;
      readOnly.value = false;
      saveStatus.value = 'saved';
      return true;
    } catch (error: unknown) {
      handleMutationError(error);
      return false;
    }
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
    taskId,
    docId,
    assignmentId,
    guideVersion,
    docVersion,
    uniformTextVersion,
    textSnapshot,
    round,
    version,
    readOnly,
    relationsEditable,
    labels,
    segments,
    propositions,
    relations,
    segmentUndoStack,
    segmentRedoStack,
    saveStatus,
    lastError,
    conflictInfo,
    submissionIssues,
    latestSubmission,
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
    pushSegmentUndoSnapshot,
    undoSegmentsLocal,
    redoSegmentsLocal,
    saveSegments,
    savePropositions,
    saveRelations,
    submitCurrentRound,
    withdrawLatestSubmission,
    fetchAdjudicationQueue,
    clearConflict,
    clearSubmissionIssues,
  };
});
