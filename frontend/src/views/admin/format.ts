import type { TaskStatus } from '@/api/admin';

export const TASK_STATUS_LABELS: Record<TaskStatus, string> = {
  DRAFT: '草稿',
  ACTIVE: '进行中',
  FROZEN: '已冻结',
  ARCHIVED: '已归档',
};

export function taskStatusTone(status: TaskStatus): string {
  if (status === 'ACTIVE') return 'adm-badge--ok';
  if (status === 'DRAFT') return 'adm-badge--warn';
  return 'adm-badge--muted';
}

export const ROLE_CODE_LABELS: Record<string, string> = {
  ADMIN: '管理员',
  ANNOTATOR: '标注员',
  ADJUDICATOR: '裁定者',
  TEACHER: '教师',
  STUDENT: '学生',
};

export const USER_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '正常',
  DISABLED: '已停用',
  LOCKED: '已锁定',
};

export const USER_TYPE_LABELS: Record<string, string> = {
  A: '管理员',
  N: '标注员',
  J: '裁定者',
  T: '教师',
  S: '学生',
};

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '—';
  return value.replace('T', ' ').slice(0, 16);
}

export function describeError(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (error && typeof error === 'object' && 'message' in error) {
    const message = (error as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim()) return message;
  }
  return fallback;
}
