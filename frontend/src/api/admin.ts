import { request } from './http';

export interface PageData<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export type TaskStatus = 'DRAFT' | 'ACTIVE' | 'FROZEN' | 'ARCHIVED';
export type AssignmentRole = 'ANNOTATOR' | 'ADJUDICATOR';
export type UserStatus = 'ACTIVE' | 'DISABLED' | 'LOCKED';
export type MemberStatus = 'ACTIVE' | 'LEFT';

export interface TaskVO {
  taskId: number;
  taskNo: string | null;
  title: string;
  cause: string;
  description: string | null;
  status: TaskStatus;
  guideVersion: string;
  documentCount: number;
  confirmedDocumentCount: number;
  annotatorCount: number;
  startAt: string | null;
  endAt: string | null;
  createdAt: string | null;
  publishedAt: string | null;
}

export interface DocumentVO {
  docId: number;
  taskId: number;
  caseNo: string;
  cause: string | null;
  court: string | null;
  docVersion: string;
  sourceFormat: string;
  rawFileName: string | null;
  extractStatus: 'PENDING' | 'PARSED' | 'CONFIRMED' | 'FAILED';
  charStart: number | null;
  charEnd: number | null;
  extractConfidence: number | null;
  extractMessage: string | null;
  frozen: boolean;
  frozenAt: string | null;
  createdAt: string | null;
}

export interface ExtractCandidate {
  charStart: number;
  charEnd: number;
  confidence: number;
  reason: string;
}

export interface ExtractVO {
  docId: number;
  charStart: number | null;
  charEnd: number | null;
  textPreview: string;
  confidence: number | null;
  extractStatus: DocumentVO['extractStatus'];
  text: string;
  textFingerprint: string;
  extractMessage: string | null;
  candidates: ExtractCandidate[];
}

export interface LabelItemVO {
  code: string;
  displayName: string;
  level: 1 | 2;
  parentCode: string | null;
  category: 'PROPOSITION' | 'NON_PROPOSITION';
  sortNo: number | null;
}

export interface LabelConfigVO {
  taskId: number;
  guideVersion: string;
  frozen: boolean;
  labels: LabelItemVO[];
}

export interface AssignmentVO {
  assignmentId: number;
  taskId: number;
  docId: number;
  assigneeId: number;
  assigneeName: string | null;
  assignmentRole: AssignmentRole;
  assignedAt: string | null;
}

export interface AssignmentBatchResult {
  createdCount: number;
  assignments: AssignmentVO[];
}

export interface UserVO {
  userId: number;
  loginName: string;
  displayName: string;
  userType: string;
  status: UserStatus;
  roles: string[];
  lastLoginAt: string | null;
  createdAt: string | null;
}

export interface ClassVO {
  classId: number;
  className: string;
  teacherId: number;
  teacherName: string | null;
  term: string | null;
  description: string | null;
  memberCount: number;
  createdAt: string | null;
}

export interface ClassMemberVO {
  memberId: number;
  classId: number;
  studentId: number;
  displayName: string;
  status: MemberStatus;
  joinedAt: string | null;
  leftAt: string | null;
}

type QueryValue = string | number | boolean | undefined | null;

function withQuery(path: string, params: Record<string, QueryValue>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value));
    }
  }
  const query = search.toString();
  return query ? path + '?' + query : path;
}

// ---------- 任务与文书（A 域 UC-01～04） ----------
export function listTasks(params: { status?: string; cause?: string; keyword?: string; page?: number; size?: number } = {}) {
  return request<PageData<TaskVO>>(withQuery('/tasks', params));
}

export function getTask(taskId: number) {
  return request<TaskVO>('/tasks/' + taskId);
}

export interface TaskCreatePayload {
  title: string;
  cause: string;
  description?: string;
  guideVersion: string;
  startAt?: string | null;
  endAt?: string | null;
}

export function createTask(payload: TaskCreatePayload) {
  return request<TaskVO>('/tasks', { method: 'POST', body: JSON.stringify(payload) });
}

export function updateTask(taskId: number, payload: Partial<TaskCreatePayload>) {
  return request<TaskVO>('/tasks/' + taskId, { method: 'PUT', body: JSON.stringify(payload) });
}

export interface DocumentMeta {
  caseNo?: string;
  cause?: string;
  court?: string;
  docVersion?: string;
}

export function importDocumentFile(taskId: number, file: File, meta: DocumentMeta = {}) {
  const body = new FormData();
  body.append('file', file);
  for (const key of ['caseNo', 'cause', 'court', 'docVersion'] as const) {
    const value = meta[key];
    if (value) {
      body.append(key, value);
    }
  }
  return request<DocumentVO>('/tasks/' + taskId + '/documents', { method: 'POST', body });
}

export function importDocumentText(taskId: number, payload: DocumentMeta & { text: string }) {
  return request<DocumentVO>('/tasks/' + taskId + '/documents', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function listDocuments(taskId: number, params: { extractStatus?: string; keyword?: string; page?: number; size?: number } = {}) {
  return request<PageData<DocumentVO>>(withQuery('/tasks/' + taskId + '/documents', params));
}

export function getExtract(taskId: number, docId: number) {
  return request<ExtractVO>('/tasks/' + taskId + '/documents/' + docId + '/extract');
}

export function confirmExtract(taskId: number, docId: number, payload: { charStart: number; charEnd: number; text?: string; note?: string }) {
  return request<ExtractVO>('/tasks/' + taskId + '/documents/' + docId + '/extract', {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function getLabels(taskId: number) {
  return request<LabelConfigVO>('/tasks/' + taskId + '/labels');
}

export interface LabelConfigPayload {
  guideVersion: string;
  labels: Array<{ code: string; displayName: string; level: number; parentCode?: string | null; category: string; sortNo?: number | null }>;
}

export function setLabels(taskId: number, payload: LabelConfigPayload) {
  return request<LabelConfigVO>('/tasks/' + taskId + '/labels', { method: 'PUT', body: JSON.stringify(payload) });
}

export interface AssignmentItemPayload {
  docId: number;
  annotatorIds: number[];
  adjudicatorId: number;
}

export function listAssignments(taskId: number, docId?: number) {
  return request<{ items: AssignmentVO[] }>(withQuery('/tasks/' + taskId + '/assignments', { docId }));
}

export function assignDocuments(taskId: number, assignments: AssignmentItemPayload[]) {
  return request<AssignmentBatchResult>('/tasks/' + taskId + '/assignments', {
    method: 'POST',
    body: JSON.stringify({ assignments }),
  });
}

export function updateAssignment(taskId: number, assignmentId: number, payload: { assigneeId: number; assignmentRole?: AssignmentRole }) {
  return request<AssignmentVO>('/tasks/' + taskId + '/assignments/' + assignmentId, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function publishTask(taskId: number) {
  return request<TaskVO>('/tasks/' + taskId + '/publish', { method: 'POST' });
}

// ---------- 我的任务与领取（UC-06） ----------
export function listMyTasks(params: { status?: string; page?: number; size?: number } = {}) {
  return request<PageData<TaskVO>>(withQuery('/tasks/mine', params));
}

export function listMyDocuments(params: { taskId?: number; page?: number; size?: number } = {}) {
  return request<PageData<DocumentVO>>(withQuery('/tasks/mine/documents', params));
}

export function claimDocument(taskId: number, docId: number) {
  return request<DocumentVO>('/tasks/' + taskId + '/documents/' + docId + '/claim', { method: 'POST' });
}

// ---------- 用户与班级（UC-05） ----------
export function listUsers(params: { roleCode?: string; status?: string; keyword?: string; page?: number; size?: number } = {}) {
  return request<PageData<UserVO>>(withQuery('/users', params));
}

export interface UserCreatePayload {
  loginName: string;
  displayName: string;
  userType: string;
  roleCodes: string[];
  initialPassword?: string;
}

export function createUser(payload: UserCreatePayload) {
  return request<UserVO>('/users', { method: 'POST', body: JSON.stringify(payload) });
}

export function updateUserStatus(userId: number, status: 'ACTIVE' | 'DISABLED') {
  return request<UserVO>('/users/' + userId + '/status', { method: 'PATCH', body: JSON.stringify({ status }) });
}

export function listClasses(params: { teacherId?: number; keyword?: string; page?: number; size?: number } = {}) {
  return request<PageData<ClassVO>>(withQuery('/classes', params));
}

export interface ClassCreatePayload {
  className: string;
  teacherId: number;
  term?: string;
  description?: string;
}

export function createClass(payload: ClassCreatePayload) {
  return request<ClassVO>('/classes', { method: 'POST', body: JSON.stringify(payload) });
}

export function listClassMembers(classId: number, params: { includeLeft?: boolean; page?: number; size?: number } = {}) {
  return request<PageData<ClassMemberVO>>(withQuery('/classes/' + classId + '/members', params));
}

export function addClassMembers(classId: number, studentIds: number[]) {
  return request<PageData<ClassMemberVO>>('/classes/' + classId + '/members', {
    method: 'POST',
    body: JSON.stringify({ studentIds }),
  });
}

export function updateClassMemberStatus(classId: number, studentId: number, status: MemberStatus) {
  return request<ClassMemberVO>('/classes/' + classId + '/members/' + studentId, {
    method: 'PATCH',
    body: JSON.stringify({ status }),
  });
}

// ---------- 导出中心（UC-17，C 域契约，A 管理端消费） ----------
export type ExportFormat = 'JSON' | 'XLSX' | 'SVG' | 'PNG' | 'JPG' | 'ZIP';
export type ExportStatus = 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
export type ExportScope = 'DOCUMENT' | 'TASK' | 'STAT';

export interface ExportCreatePayload {
  formats: ExportFormat[];
  scope?: ExportScope;
  fileName?: string;
  includeRelationDiagram?: boolean;
  guideVersion?: string;
}

export interface ExportTaskVO {
  exportId: number;
  docId?: number | null;
  taskId?: number | null;
  scope?: ExportScope;
  status?: ExportStatus;
  formats?: ExportFormat[];
  fileName?: string | null;
  requestedAt?: string | null;
}

export interface ExportRecordVO {
  exportId?: number;
  docId?: number | null;
  taskId?: number | null;
  scope?: ExportScope;
  status?: ExportStatus;
  formats?: ExportFormat[];
  fileName?: string | null;
  fileUrl?: string | null;
  fileSize?: number | null;
  sha256?: string | null;
  failureReason?: string | null;
  exportedAt?: string | null;
  expiresAt?: string | null;
  parts?: ExportPartVO[];
}

export interface ExportPartVO {
  partNo: number;
  fileName?: string;
  fileSize?: number | null;
  sha256?: string | null;
  fileUrl?: string | null;
}

export interface ExportBatchPayload {
  formats: ExportFormat[];
  scope: 'TASK' | 'STAT';
  taskId?: number;
  from?: string;
  to?: string;
  dimension?: QualityDimension;
  annotatorId?: number;
  reportId?: number;
  fileName?: string;
  includeRelationDiagram?: boolean;
  guideVersion?: string;
}

export interface ExportScopeSummaryVO {
  taskId?: number | null;
  docId?: number | null;
  docCount: number;
  propositionCount: number;
  relationCount: number;
  totalCount: number;
  guideVersion?: string | null;
}

export function createExport(docId: number, payload: ExportCreatePayload) {
  return request<ExportTaskVO>('/documents/' + docId + '/exports', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getExport(exportId: number, signal?: AbortSignal) {
  return request<ExportRecordVO>('/exports/' + exportId, { signal });
}

export function createExportBatch(payload: ExportBatchPayload) {
  return request<ExportTaskVO>('/exports/batch', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getExportScopeSummary(params: { docId?: number; taskId?: number; from?: string; to?: string } = {}) {
  return request<ExportScopeSummaryVO>(withQuery('/exports/scope-summary', params));
}

// ---------- 质量统计（UC-18，C 域契约，A 管理端消费） ----------
export type QualityDimension = 'DOC' | 'TASK' | 'ANNOTATOR';

export interface QualityStatItemVO {
  docId?: number | null;
  annotatorIds?: number[];
  propositionAgreement?: number | null;
  relationAgreement?: number | null;
  itemAgreement?: number | null;
  sampleSize?: number;
  comparable?: boolean;
  submittedVersionCount?: number;
  completelyConsistent?: boolean;
  adjudicationStatus?: string;
  conflictByLabel?: Record<string, number>;
  conflictByRelationType?: Record<string, number>;
  annotationCount?: number | null;
  adoptedCount?: number | null;
  adoptionRate?: number | null;
  adjudicationCompletionRate?: number | null;
  averageProcessingMinutes?: number | null;
}

export interface QualityStatsVO {
  dimension?: QualityDimension;
  taskId?: number | null;
  from?: string | null;
  to?: string | null;
  annotatorId?: number | null;
  computedAt?: string;
  items?: QualityStatItemVO[];
  frozenDocCount?: number;
  completelyConsistentDocCount?: number;
  reportId?: number | null;
  comparableThreshold?: number;
}

export function getQualityStats(params: { taskId?: number; from?: string; to?: string; dimension?: QualityDimension; annotatorId?: number } = {}) {
  return request<QualityStatsVO>(withQuery('/quality/stats', params));
}

export interface QualityReportVO {
  reportId: number;
  dimension?: QualityDimension;
  taskId?: number | null;
  from?: string | null;
  to?: string | null;
  annotatorId?: number | null;
  statTime?: string;
  frozenDocCount?: number;
  completelyConsistentDocCount?: number;
  generatedBy?: number | null;
}

export function listQualityReports(
  params: { taskId?: number; from?: string; to?: string; dimension?: QualityDimension; annotatorId?: number; page?: number; size?: number } = {},
) {
  return request<PageData<QualityReportVO>>(withQuery('/quality/reports', params));
}

export function getQualityReport(reportId: number) {
  return request<QualityStatsVO>('/quality/reports/' + reportId);
}
