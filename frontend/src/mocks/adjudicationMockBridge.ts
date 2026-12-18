/**
 * 轻量 DEV 裁定联调桥接（零 msw 依赖，确保生产构建完全不包含 mock 逻辑）。
 * 用于在 MSW 本地演示环境下模拟“第一轮命题定稿并开启关系轮”与重置演示数据。
 */

export interface AdjudicationMockController {
  simulateOpenRelationRound: (docId: number) => void;
  reset: () => void;
}

let controller: AdjudicationMockController | null = null;

export function registerAdjudicationMockController(next: AdjudicationMockController): void {
  controller = next;
}

export function getAdjudicationMockController(): AdjudicationMockController | null {
  return import.meta.env.DEV ? controller : null;
}
