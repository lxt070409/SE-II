/**
 * 统一错误码前端提示映射（对齐 backend/src/main/java/com/xilitai/common/web/ErrorCode.java）
 * 所有业务模块应优先经 getErrorMessage 转换提示文案，不直接裸透传后端异常。
 * tests/contract/check_error_codes.py 强制校验本表与后端 ErrorCode 的码集合与文案完全一致。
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
  // 10xx 认证与权限
  1001: '未认证或会话已过期',
  1002: '无权限执行该操作',
  1003: '登录已过期，请重新登录',
  1004: '登录失败',
  1005: '账号已锁定，请稍后再试',

  // 20xx 任务与资源
  2001: '任务不存在',
  2002: '任务状态不允许该操作',
  2003: '任务配置不完整',
  2004: '文书不存在',
  2005: '文书提取尚未确认',
  2006: '提取范围无效',
  2007: '标签配置无效',
  2008: '分配无效',
  2009: '用户不存在',
  2010: '班级不存在',
  2011: '登录名已存在',
  2012: '文书解析失败',
  2013: '任务号生成失败',
  2014: '不支持的文书文件类型',
  2015: '文件超过大小限制',
  2016: '同一任务已存在相同案号与版本的文书',
  2017: '用户角色不合法',
  2018: '被分配人不具备对应角色',
  2019: '班级成员不存在',
  2020: '任务已发布，标签配置不可修改',
  2021: '文书正文不能为空',
  2022: '班级负责教师不存在或不具备教师角色',
  2023: '被添加用户不具备学生角色',
  2024: '分配不存在',

  // 30xx 标注域
  3001: '版本已更新，请刷新',
  3002: '关系存在循环',
  3003: '切分范围无效',
  3004: '提交校验未通过',
  3005: '标注域业务服务尚未开放',

  // 40xx 裁定
  4001: '裁定不存在',
  4002: '裁定状态不允许该操作',

  // 50xx 教学
  5001: '练习未发布',
  5002: '重复提交',
  5003: '教学样例不存在',
  5004: '样例未固化，不可发布',
  5005: '练习不存在',
  5006: '练习时间窗无效',
  5007: '作答不存在',
  5008: '比对结果尚未生成',
  5009: '反馈尚未开放',
  5010: '可重作次数已用尽',

  // 90xx 通用
  9001: '服务器内部错误',
  9002: '请求参数校验失败',
  9003: '请求的资源不存在',
  9004: '请求方法不支持',
  9005: '不支持的 Content-Type',
  9006: '数据库操作失败',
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
