/**
 * 轻量 DEV 联调桥接（零 msw 依赖，确保生产构建完全不包含 mock 逻辑）。
 */

export interface AnnotationMockController {
  bumpVersion: (docId: number, taskId?: number, userId?: number) => number;
  publishUniformSegmentation: (docId: number, taskId?: number, sourceUserId?: number) => string;
  switchToRelationRound: (docId: number, taskId?: number, sourceUserId?: number) => void;
  setSubmissionInReview: (docId: number, taskId?: number, userId?: number) => boolean;
  setUnavailable: (enabled: boolean) => void;
  isUnavailable: () => boolean;
  reset: () => void;
}

let controller: AnnotationMockController | null = null;
let readyBarrier: (() => Promise<void>) | null = null;

export function registerAnnotationMockController(next: AnnotationMockController): void {
  controller = next;
}

export function getAnnotationMockController(): AnnotationMockController | null {
  return import.meta.env.DEV ? controller : null;
}

export function registerMockWorkerReadyBarrier(barrier: (() => Promise<void>) | null): void {
  readyBarrier = barrier;
}

/** 仅供 DEV+MSW 使用：当浏览器取消 beforeunload 刷新后，等待 Service Worker 重新激活再发出 API 请求。 */
export function waitForMockWorkerReady(): Promise<void> {
  if (!import.meta.env.DEV || !readyBarrier) return Promise.resolve();
  return readyBarrier();
}
