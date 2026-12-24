/**
 * 轻量 DEV 导出联调桥接（零 msw 依赖，确保生产构建完全不包含 mock 逻辑）。
 * 允许在 DEV + MSW 模式下切换单文书导出模拟结果（正常完成 / 失败 / 链接已过期）。
 */

export type ExportMockScenario = 'DONE' | 'FAILED' | 'EXPIRED';

export interface ExportMockController {
  getScenario: () => ExportMockScenario;
  setScenario: (scenario: ExportMockScenario) => void;
  reset: () => void;
}

let controller: ExportMockController | null = null;

export function registerExportMockController(next: ExportMockController): void {
  controller = next;
}

export function getExportMockController(): ExportMockController | null {
  return import.meta.env.DEV ? controller : null;
}
