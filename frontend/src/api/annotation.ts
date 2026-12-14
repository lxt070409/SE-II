import { request } from './http';
import type {
  AdjudicationQueueItem,
  AdjudicationQueueResponse,
  AnnotationProposition,
  AnnotationRef,
  AnnotationRelation,
  AnnotationRound,
  AnnotationSegment,
  AnnotationSubmission,
  AnnotationSubmissionIssue,
  AnnotationSubmissionResponse,
  AnnotationWorkbenchResponse,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  LabelConfigItem,
  PropositionsResponse,
  RelationsResponse,
  SavePropositionsRequest,
  SaveRelationsRequest,
  SaveSegmentsRequest,
  SegmentsResponse,
  SubmitAnnotationRequest,
  WithdrawAnnotationRequest,
} from './generated';

export type WorkbenchData = AnnotationWorkbenchResponse['data'];
export type SegmentsData = SegmentsResponse['data'];
export type PropositionsData = PropositionsResponse['data'];
export type RelationsData = RelationsResponse['data'];
export type SubmissionData = AnnotationSubmissionResponse['data'];
export type AdjudicationQueuePage = AdjudicationQueueResponse['data'];

export type {
  AdjudicationQueueItem,
  AnnotationProposition,
  AnnotationRef,
  AnnotationRelation,
  AnnotationRound,
  AnnotationSegment,
  AnnotationSubmission,
  AnnotationSubmissionIssue,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  LabelConfigItem,
  SavePropositionsRequest,
  SaveRelationsRequest,
  SaveSegmentsRequest,
  SubmitAnnotationRequest,
  WithdrawAnnotationRequest,
};

export interface AdjudicationQueueQuery {
  page?: number;
  size?: number;
  taskId?: number;
  cause?: string;
}

/** 兼容 Vue `<input type="number">` 自动转为 number 或空字符串的场景。 */
export function parseOptionalTaskId(raw: string | number | null | undefined): number | undefined {
  const text = String(raw ?? '').trim();
  if (!text) return undefined;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : undefined;
}

/** 1. annotation.getWorkbench */
export function getWorkbench(taskId: number, docId: number): Promise<WorkbenchData> {
  return request<WorkbenchData>(`/tasks/${taskId}/documents/${docId}/workbench`);
}

/** 2. annotation.listSegments */
export function listSegments(docId: number): Promise<SegmentsData> {
  return request<SegmentsData>(`/documents/${docId}/segments`);
}

/** 3. annotation.saveSegments */
export function saveSegments(docId: number, body: SaveSegmentsRequest): Promise<SegmentsData> {
  return request<SegmentsData>(`/documents/${docId}/segments`, {
    method: 'PUT',
    body: JSON.stringify(body),
  });
}

/** 4. annotation.listPropositions */
export function listPropositions(docId: number): Promise<PropositionsData> {
  return request<PropositionsData>(`/documents/${docId}/propositions`);
}

/** 5. annotation.savePropositions */
export function savePropositions(
  docId: number,
  body: SavePropositionsRequest,
): Promise<PropositionsData> {
  return request<PropositionsData>(`/documents/${docId}/propositions`, {
    method: 'PUT',
    body: JSON.stringify(body),
  });
}

/** 6. annotation.listRelations */
export function listRelations(docId: number): Promise<RelationsData> {
  return request<RelationsData>(`/documents/${docId}/relations`);
}

/** 7. annotation.saveRelations */
export function saveRelations(docId: number, body: SaveRelationsRequest): Promise<RelationsData> {
  return request<RelationsData>(`/documents/${docId}/relations`, {
    method: 'PUT',
    body: JSON.stringify(body),
  });
}

/** 8. annotation.submit */
export function submitAnnotation(
  docId: number,
  body: SubmitAnnotationRequest,
): Promise<SubmissionData> {
  return request<SubmissionData>(`/documents/${docId}/submissions`, {
    method: 'POST',
    body: JSON.stringify(body),
  });
}

/** 9. annotation.withdraw */
export function withdrawAnnotation(
  docId: number,
  body: WithdrawAnnotationRequest,
): Promise<SubmissionData> {
  return request<SubmissionData>(`/documents/${docId}/submissions/withdraw`, {
    method: 'POST',
    body: JSON.stringify(body),
  });
}

/** 10. adjudicationQueue.list */
export function listAdjudicationQueue(
  query: AdjudicationQueueQuery = {},
): Promise<AdjudicationQueuePage> {
  const params = new URLSearchParams();
  params.set('page', String(query.page ?? 1));
  params.set('size', String(query.size ?? 20));
  if (typeof query.taskId === 'number' && Number.isFinite(query.taskId)) {
    params.set('taskId', String(query.taskId));
  }
  if (query.cause && query.cause.trim()) {
    params.set('cause', query.cause.trim());
  }
  return request<AdjudicationQueuePage>(`/adjudication/queue?${params.toString()}`);
}
