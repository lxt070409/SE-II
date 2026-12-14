/**
 * 统一错误码前端提示映射（对齐 OpenAPI M1 契约与项目设计说明书 §4.2 / §9.5）
 * 所有业务模块应优先经 getErrorMessage 转换提示文案，不直接裸透传后端异常。
 */

import type {
  AnnotationSubmissionIssue,
  AnnotationVersionConflict,
} from '@/api/generated';
import { ApiError } from './http';

export type VersionConflictData = AnnotationVersionConflict['data'];

export const ERROR_CODE_MESSAGES: Record<number, string> = {
  // 10xx 认证与授权
  1001: '登录状态已失效，请重新登录。',
  1002: '你没有权限执行该操作或访问当前范围。',
  1003: '当前激活角色不匹配或令牌无效，请切换角色后重试。',
  1004: '登录名或口令错误。',

  // 20xx 任务与资源
  2001: '目标任务不存在。',
  2002: '当前任务或轮次状态不允许该操作。',
  2003: '文书格式不受支持或同一任务下文件名重复。',
  2004: '目标文书或提交记录不存在。',
  2005: '当前提交已进入裁定流程，无法执行该操作。',

  // 30xx 标注域
  3001: '标注内容已在其他会话更新，请刷新最新数据（已保留本地草稿）。',
  3002: '关系存在自环、依赖环或有向成环，已阻断保存。',
  3003: '切分片段越界、倒置、重叠或存在间隙，请检查起止区间。',
  3004: '提交校验未通过，请按下方问题清单逐项修正后再提交。',
  3005: '后端标注接口当前为 M1 空壳（501），请启用 MSW 模拟模式进行前端联调。',

  // 40xx 裁定与冻结
  4001: '当前轮次尚未完成全部差异项裁定，暂不可冻结。',
  4002: '文书已冻结定稿，处于只读状态不可修改。',

  // 50xx 教学域
  5001: '该练习尚未发布，暂不可访问或作答。',
  5002: '你已提交过该练习，不能重复提交。',

  // 90xx 通用
  9001: '系统内部繁忙，请稍后重试。',
  9002: '提交的参数、标识或引用不符合校验要求，请检查输入。',
  9003: '目标资源不存在或 PDF 提取已切为人工修正兜底模式。',
  9006: '数据库服务异常，请稍后重试。',
};

export function getErrorMessage(code: number | undefined, fallback = '操作失败，请稍后重试'): string {
  if (typeof code === 'number' && code in ERROR_CODE_MESSAGES) {
    return ERROR_CODE_MESSAGES[code];
  }
  return fallback;
}

export function isVersionConflict(error: unknown): error is ApiError {
  return error instanceof ApiError && error.code === 3001;
}

export function extractVersionConflict(error: unknown): VersionConflictData | null {
  if (!isVersionConflict(error) || !error.data || typeof error.data !== 'object') {
    return null;
  }
  const raw = error.data as Partial<VersionConflictData>;
  if (typeof raw.currentVersion !== 'number' || typeof raw.updatedAt !== 'string') {
    return null;
  }
  return {
    currentVersion: raw.currentVersion,
    updatedBy: typeof raw.updatedBy === 'number' ? raw.updatedBy : 0,
    updatedAt: raw.updatedAt,
  };
}

export function extractSubmissionIssues(error: unknown): AnnotationSubmissionIssue[] {
  if (!(error instanceof ApiError) || error.code !== 3004) {
    return [];
  }
  if (!error.data || typeof error.data !== 'object') {
    return [];
  }
  const raw = error.data as { issues?: unknown };
  if (!Array.isArray(raw.issues)) {
    return [];
  }
  return raw.issues.filter(
    (item): item is AnnotationSubmissionIssue =>
      typeof item === 'object' &&
      item !== null &&
      typeof (item as AnnotationSubmissionIssue).kind === 'string' &&
      typeof (item as AnnotationSubmissionIssue).message === 'string',
  );
}
