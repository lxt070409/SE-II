import { request } from './http';

/**
 * 教学域（D 域）API 封装，UC-19 ~ UC-23。
 *
 * 字段与后端 com.xilitai.teach 下 VO / Request 严格对齐：
 * - SampleVO / SampleRequest（样例）
 * - ExerciseVO / ExerciseRequest（练习）
 * - AnswerVO / AnswerRequest（作答与比对）
 * - StatVO（学情）
 */

/* ------------------------------ 通用分页 ------------------------------ */

export interface PageVO<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

/* ------------------------------ UC-19 样例 ------------------------------ */

export type SampleStatus = 'DRAFT' | 'PENDING_SOLIDIFY' | 'SOLIDIFIED' | 'ARCHIVED';

export interface SampleItem {
  itemId: number;
  itemType: 'P' | 'R';
  seqNo: number;
  charStart: number | null;
  charEnd: number | null;
  labelL1: string | null;
  labelL2: string | null;
  relType: string | null;
  fromSeq: string | null;
  toSeq: string | null;
  explanation: string | null;
}

export interface SampleSummary {
  sampleId: number;
  title: string;
  sourceType: string;
  status: SampleStatus;
  latestVersionNo: number;
}

export interface SampleVersionDetail {
  sampleVersionId: number;
  versionNo: number;
  guideVersion: string;
  textSnapshot: string;
  frozen: boolean;
  frozenAt: string | null;
  refCount: number;
  items: SampleItem[];
}

export interface SampleDetail {
  sampleId: number;
  title: string;
  sourceType: string;
  status: SampleStatus;
  version: SampleVersionDetail;
}

export interface CreateSampleItem {
  itemType: 'P' | 'R';
  seqNo: number;
  charStart?: number;
  charEnd?: number;
  labelL1?: string;
  labelL2?: string;
  relType?: string;
  fromSeq?: string;
  toSeq?: string;
  explanation?: string;
}

export interface CreateSampleRequest {
  sampleName: string;
  sourceType: string;
  sourceDocId?: number;
  guideVersion: string;
  textSnapshot: string;
  items: CreateSampleItem[];
}

export interface SampleExplanationInput {
  itemType: 'P' | 'R';
  seqNo: number;
  explanation: string;
}

export interface SampleFromFreezeRequest {
  sampleName: string;
  docId: number;
  explanations: SampleExplanationInput[];
}

export interface FreezeRequest {
  guideVersion: string;
}

export function listSamples(page = 1, size = 20): Promise<PageVO<SampleSummary>> {
  return request<PageVO<SampleSummary>>(`/teach/samples?page=${page}&size=${size}`);
}

export function createSample(payload: CreateSampleRequest): Promise<number> {
  return request<number>('/teach/samples', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

/** 从已冻结科研文书派生标准答案草稿（FZ-10），返回新建样例 ID。 */
export function createSampleFromFreeze(payload: SampleFromFreezeRequest): Promise<number> {
  return request<number>('/teach/samples/from-freeze', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getSample(sampleId: number): Promise<SampleDetail> {
  return request<SampleDetail>(`/teach/samples/${sampleId}`);
}

export function freezeSample(sampleId: number, payload: FreezeRequest): Promise<void> {
  return request<void>(`/teach/samples/${sampleId}/freeze`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

/** 已冻结科研文书摘要（定稿复制来源选择）。 */
export interface FrozenDocumentSummary {
  docId: number;
  caseNo: string | null;
  cause: string | null;
  court: string | null;
  guideVersion: string;
  frozenAt: string | null;
}

/** 已冻结科研文书的命题/关系条目（预览用）。 */
export interface FrozenDocumentItem {
  seqNo: number;
  charStart: number | null;
  charEnd: number | null;
  text: string | null;
  labelCode: string | null;
  relType: string | null;
  fromRef: string | null;
  toRef: string | null;
  formalExpr: string | null;
}

/** 已冻结科研文书详情（预览命题与关系，供教师逐条填解释）。 */
export interface FrozenDocumentDetail {
  docId: number;
  caseNo: string | null;
  cause: string | null;
  court: string | null;
  guideVersion: string;
  textSnapshot: string;
  propositions: FrozenDocumentItem[];
  relations: FrozenDocumentItem[];
}

/** 列出可派生标准答案的已冻结科研文书。 */
export function listFrozenDocuments(): Promise<FrozenDocumentSummary[]> {
  return request<FrozenDocumentSummary[]>('/teach/frozen-documents');
}

/** 预览已冻结科研文书的命题与关系。 */
export function getFrozenDocument(docId: number): Promise<FrozenDocumentDetail> {
  return request<FrozenDocumentDetail>(`/teach/frozen-documents/${docId}`);
}

/* ------------------------------ UC-20 练习 ------------------------------ */

export type ExerciseStatus = 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN' | 'CLOSED';

export type FeedbackPolicy = 'N1' | 'N2' | 'S1' | 'S2' | 'F1' | 'F2';

export interface ExerciseSummary {
  exerciseId: number;
  title: string;
  openAt: string | null;
  closeAt: string | null;
  maxAttempts: number;
  feedbackPolicy: FeedbackPolicy | null;
  status: ExerciseStatus;
}

export interface ExerciseDetail {
  exerciseId: number;
  title: string;
  textSnapshot: string;
  guideVersion: string;
  openAt: string | null;
  closeAt: string | null;
  maxAttempts: number;
  feedbackPolicy: FeedbackPolicy | null;
  status: ExerciseStatus;
  answerItems: SampleItem[];
}

export interface PublishTarget {
  targetType: 'C' | 'S';
  classId?: number;
  studentId?: number;
}

export interface PublishExerciseRequest {
  sampleVersionId: number;
  title: string;
  openAt: string;
  closeAt: string;
  maxAttempts: number;
  feedbackPolicy?: FeedbackPolicy;
  targets: PublishTarget[];
}

export interface PublishDraftRequest {
  targets: PublishTarget[];
}

export interface TargetResult {
  targetId: number;
  targetType: 'C' | 'S';
  classId: number | null;
  studentId: number | null;
  failReason: string | null;
}

export interface PublishResult {
  exerciseId: number;
  succeeded: TargetResult[];
  failed: TargetResult[];
}

export function listExercises(page = 1, size = 20): Promise<PageVO<ExerciseSummary>> {
  return request<PageVO<ExerciseSummary>>(`/teach/exercises?page=${page}&size=${size}`);
}

export function publishExercise(payload: PublishExerciseRequest): Promise<PublishResult> {
  return request<PublishResult>('/teach/exercises', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

/** 发布已有练习草稿：仅提交发布对象，其余配置沿用草稿。 */
export function publishDraft(exerciseId: number, payload: PublishDraftRequest): Promise<PublishResult> {
  return request<PublishResult>(`/teach/exercises/${exerciseId}/publish`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getExercise(exerciseId: number): Promise<ExerciseDetail> {
  return request<ExerciseDetail>(`/teach/exercises/${exerciseId}`);
}

export function withdrawExercise(exerciseId: number): Promise<void> {
  return request<void>(`/teach/exercises/${exerciseId}/withdraw`, { method: 'POST' });
}

/* ------------------------------ UC-21/22 作答与比对 ------------------------------ */

export interface AnswerItem {
  itemType: 'P' | 'R';
  seqNo: number;
  charStart?: number;
  charEnd?: number;
  labelL1?: string;
  labelL2?: string;
  relType?: string;
  fromSeq?: string;
  toSeq?: string;
}

export interface SubmitAnswerRequest {
  items: AnswerItem[];
}

export interface SubmitResult {
  answerId: number;
  attemptNo: number;
  status: string;
}

export interface CountEntry {
  code: string;
  count: number;
}

export interface ComparisonItem {
  itemType: 'P' | 'R';
  answerRef: string | null;
  keyRef: string | null;
  conclusion: string;
  explanationRef: string | null;
  explanation: string | null;
}

export interface ComparisonDetail {
  comparisonId: number;
  answerId: number;
  sampleVersionId: number;
  propCounts: CountEntry[];
  relCounts: CountEntry[];
  items: ComparisonItem[];
  computedAt: string | null;
}

export function saveAnswer(exerciseId: number, payload: SubmitAnswerRequest): Promise<number> {
  return request<number>(`/teach/exercises/${exerciseId}/answers`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function submitAnswer(exerciseId: number, payload: SubmitAnswerRequest): Promise<SubmitResult> {
  return request<SubmitResult>(`/teach/exercises/${exerciseId}/answers/submit`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getComparison(exerciseId: number): Promise<ComparisonDetail> {
  return request<ComparisonDetail>(`/teach/exercises/${exerciseId}/comparison`);
}

/* ------------------------------ UC-23 学情 ------------------------------ */

export interface ConclusionCount {
  conclusion: string;
  count: number;
}

export type WeakPointDimension = 'L1' | 'L2' | 'REL_TYPE';

export interface TypicalError {
  conclusion: string;
  count: number;
}

export interface WeakPoint {
  dimension: WeakPointDimension;
  code: string;
  labelL1: string | null;
  labelL2: string | null;
  relType: string | null;
  totalCount: number;
  errorCount: number;
  errorRate: number;
  typicalErrors: TypicalError[];
}

export interface ClassStats {
  classId: number;
  exerciseId: number;
  expectedStudents: number;
  submittedStudents: number;
  unsubmittedStudentIds: number[];
  averageCompleteness: number;
  sampleInsufficient: boolean;
  conclusionCounts: ConclusionCount[];
  weakPoints: WeakPoint[];
}

export function getClassStats(classId: number, exerciseId: number): Promise<ClassStats> {
  return request<ClassStats>(`/teach/classes/${classId}/stats?exerciseId=${exerciseId}`);
}

/* ------------------------------ UC-23 跟进练习 ------------------------------ */

export type WeakPointType = 'L' | 'R';

export interface FollowupCandidateSample {
  sampleId: number;
  sampleVersionId: number;
  title: string;
  guideVersion: string;
  coverCount: number;
}

export interface FollowupCandidateList {
  items: FollowupCandidateSample[];
  total: number;
}

export interface FollowupCreateRequest {
  sourceExerciseId: number;
  weakPointType: WeakPointType;
  weakPointCode: string;
  sampleVersionId: number;
  title: string;
  targetScope?: string;
  openAt?: string;
  closeAt?: string;
  maxAttempts?: number;
  feedbackPolicy?: FeedbackPolicy;
}

export interface FollowupResult {
  followupId: number;
  sourceExerciseId: number;
  newExerciseId: number;
  weakPointType: WeakPointType;
  weakPointCode: string;
}

export function listFollowupCandidates(
  weakPointType: WeakPointType,
  weakPointCode: string,
): Promise<FollowupCandidateList> {
  return request<FollowupCandidateList>(
    `/teach/followup/candidates?weakPointType=${weakPointType}&weakPointCode=${encodeURIComponent(weakPointCode)}`,
  );
}

export function createFollowup(payload: FollowupCreateRequest): Promise<FollowupResult> {
  return request<FollowupResult>('/teach/followup', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}
