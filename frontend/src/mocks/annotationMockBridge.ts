/**
 * 轻量 DEV 联调桥接（零 msw 依赖，确保生产构建完全不包含 mock 逻辑）。
 */

export interface AnnotationMockController {
  bumpVersion: (docId: number, taskId?: number) => number;
  setUnavailable: (enabled: boolean) => void;
  isUnavailable: () => boolean;
  reset: () => void;
}

let controller: AnnotationMockController | null = null;

export function registerAnnotationMockController(next: AnnotationMockController): void {
  controller = next;
}

export function getAnnotationMockController(): AnnotationMockController | null {
  return import.meta.env.DEV ? controller : null;
}
