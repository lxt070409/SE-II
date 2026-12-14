/**
 * 统一错误码前端提示映射（严格对齐后端 common/web/ErrorCode.java）
 * 所有业务模块优先经 getErrorMessage 转换文案，不直接裸透传后端异常。
 */

import {
  AnnotationSubmissionIssue,
  type AnnotationVersionConflict,
} from '@/api/generated';
import { ApiError } from './http';

export type VersionConflictData = AnnotationVersionConflict['data'];

const VALID_ISSUE_KINDS = new Set<string>([
  AnnotationSubmissionIssue.kind.SEGMENT,
  AnnotationSubmissionIssue.kind.PROPOSITION,
  AnnotationSubmissionIssue.kind.RELATION,
  AnnotationSubmissionIssue.kind.DOCUMENT,
]);

export const ERROR_CODE_MESSAGES: Record<number, string> = {
  // 10xx 认证与授权
  1001: '未认证或会话已过期，请重新登录。',
  1002: '你没有权限执行该操作或访问当前范围。',
  1003: '登录已过期，请重新登录。',
  1004: '登录名或口令错误。',
  1005: '账号已锁定，请稍后再试。',

  // 20xx 任务与资源（对齐 ErrorCode.java）
  2001: '目标任务不存在。',
  2002: '当前任务或轮次状态不允许该操作。',
  2003: '任务配置不完整，请检查任务设置。',
  2004: '目标文书或提交记录不存在。',
  2005: '文书提取尚未确认，请先完成提取确认。',
  2006: '提取范围无效。',
  2007: '标签配置无效。',
  2008: '任务分配参数无效。',
  2009: '目标用户不存在。',
  2010: '目标班级不存在。',
  2011: '登录名已存在。',
  2012: '文书解析失败。',
  2013: '任务号生成失败，请重试。',

  // 30xx 标注域
  3001: '标注内容已在其他会话更新，请刷新最新数据（已保留本地草稿）。',
  3002: '关系存在自环、依赖环或有向成环，已阻断保存。',
  3003: '切分范围无效（越界、倒置、重叠、间隙或截断引号/代理对）。',
  3004: '提交校验未通过，请按下方问题清单逐项修正后再提交。',
  3005: '标注域业务服务尚未开放（M1 空壳 501），请启用 MSW 模拟模式进行前端联调。',

  // 40xx 裁定与冻结
  4001: '裁定记录不存在或当前轮次尚未完成。',
  4002: '当前裁定/冻结状态不允许该操作。',

  // 50xx 教学域
  5001: '教学资源不存在或练习尚未发布。',
  5002: '当前教学资源状态不允许该操作（如重复提交）。',

  // 90xx 通用
  9001: '服务器内部错误，请稍后重试。',
  9002: '请求参数、标识或引用校验失败，请检查输入。',
  9003: '请求的资源不存在。',
  9004: '请求方法不支持。',
  9005: '不支持的 Content-Type。',
  9006: '数据库操作失败，请稍后重试。',
};

export function getErrorMessage(code: number | undefined, fallback = '操作失败，请稍后重试'): string {
  if (typeof code === 'number' && code in ERROR_CODE_MESSAGES) {
    return ERROR_CODE_MESSAGES[code];
  }
  return fallback;
}

export function isVersionConflict(error: unknown): error is ApiError {
  return error instanceof ApiError && error.status === 409 && error.code === 3001;
}

export function extractVersionConflict(error: unknown): VersionConflictData | null {
  if (!isVersionConflict(error) || !error.data || typeof error.data !== 'object') {
    return null;
  }
  const raw = error.data as Partial<VersionConflictData>;
  const validVersion =
    typeof raw.currentVersion === 'number' &&
    Number.isInteger(raw.currentVersion) &&
    raw.currentVersion >= 0;
  const validUpdater =
    typeof raw.updatedBy === 'number' &&
    Number.isInteger(raw.updatedBy) &&
    raw.updatedBy >= 1;
  const validTime = typeof raw.updatedAt === 'string' && raw.updatedAt.trim().length > 0;
  if (!validVersion || !validUpdater || !validTime) {
    return null;
  }
  return {
    currentVersion: raw.currentVersion!,
    updatedBy: raw.updatedBy!,
    updatedAt: raw.updatedAt!,
  };
}

export function extractSubmissionIssues(error: unknown): AnnotationSubmissionIssue[] {
  if (!(error instanceof ApiError) || error.status !== 400 || error.code !== 3004) {
    return [];
  }
  if (!error.data || typeof error.data !== 'object') {
    return [];
  }
  const raw = error.data as { issues?: unknown };
  if (!Array.isArray(raw.issues)) {
    return [];
  }
  return raw.issues.filter((item): item is AnnotationSubmissionIssue => {
    if (!item || typeof item !== 'object') return false;
    const candidate = item as Partial<AnnotationSubmissionIssue>;
    const validKind = typeof candidate.kind === 'string' && VALID_ISSUE_KINDS.has(candidate.kind);
    const validId = candidate.id === null || (typeof candidate.id === 'string' && candidate.id.length > 0);
    const validMsg = typeof candidate.message === 'string' && candidate.message.trim().length > 0;
    return validKind && validId && validMsg;
  });
}
