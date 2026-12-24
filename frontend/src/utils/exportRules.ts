/**
 * UC-17 科研定稿单文书导出纯校验与展示辅助函数。
 */

import { getErrorMessage } from '@/api/errorMessages';
import type { ExportFormat, ExportStatus, ExportRecordVO } from '@/api/admin';
import { isExportActive, isExportTerminal } from './adminExports';
import { ApiError } from '@/api/http';

export const MAX_EXPORT_FORMATS = 6;
export const MAX_EXPORT_FILENAME_LENGTH = 200;
export const MAX_EXPORT_GUIDE_VERSION_LENGTH = 32;

export interface ExportFormatOption {
  value: ExportFormat;
  label: string;
  group: 'DATA' | 'DIAGRAM' | 'ARCHIVE';
  description: string;
}

export const EXPORT_FORMAT_OPTIONS: readonly ExportFormatOption[] = [
  { value: 'JSON', label: 'JSON', group: 'DATA', description: 'UTF-8 结构化命题与关系数据' },
  { value: 'XLSX', label: 'XLSX', group: 'DATA', description: '命题、标签、关系矩阵与关系列表四表' },
  { value: 'SVG', label: 'SVG', group: 'DIAGRAM', description: '论证结构矢量图（文字可选中）' },
  { value: 'PNG', label: 'PNG', group: 'DIAGRAM', description: '2x 高清位图论证结构图' },
  { value: 'JPG', label: 'JPG', group: 'DIAGRAM', description: '高质量压缩位图论证结构图' },
  { value: 'ZIP', label: 'ZIP', group: 'ARCHIVE', description: '打包全量导出产物（含清单）' },
] as const;

export type NormalizedExportRecord = Required<Omit<ExportRecordVO, 'parts' | 'taskId' | 'scope'>> & {
  docId: number;
  fileName: string;
  unknownStatus: string | null;
};

export function normalizeExportRecord(raw: ExportRecordVO, exportId: number, docId: number): NormalizedExportRecord {
  const known = isExportActive(raw.status) || isExportTerminal(raw.status);
  return {
    exportId,
    docId,
    status: known ? raw.status! : 'FAILED',
    unknownStatus: known ? null : String(raw.status ?? 'EMPTY'),
    formats: raw.formats ?? [],
    fileName: raw.fileName ?? '',
    fileUrl: raw.fileUrl?.trim() || null,
    fileSize: raw.fileSize ?? null,
    sha256: raw.sha256 ?? null,
    failureReason: raw.failureReason ?? null,
    exportedAt: raw.exportedAt ?? null,
    expiresAt: raw.expiresAt ?? null,
  };
}

export function isExportRecordExpired(
  record: Pick<NormalizedExportRecord, 'expiresAt'>,
  nowMs = Date.now(),
): boolean {
  if (!record.expiresAt) return false;
  const ts = Date.parse(record.expiresAt);
  if (!Number.isFinite(ts)) return true;
  return ts <= nowMs;
}

export function formatExportStatusLabel(
  status: ExportStatus,
  expired = false,
): string {
  if (status === 'PENDING') return '导出中（排队等待）';
  if (status === 'RUNNING') return '导出中（正在生成）';
  if (status === 'DONE') {
    return expired ? '已完成（文件已过期）' : '导出完成';
  }
  return '导出失败';
}

export function isExportEndpointUnavailable(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404 && error.code === 9003;
}

export function formatExportApiError(error: unknown, fallback: string): string {
  if (error instanceof ApiError) {
    if (error.status === 404 && error.code === 9003) {
      return '当前服务端尚未开放定稿导出服务，请待服务上线后重试';
    }
    if (error.status === 401) {
      return error.message.trim() || '未认证或登录已过期，请重新登录';
    }
    if (error.status === 403) {
      return error.message.trim() || '当前账号无权执行此导出操作';
    }
    if (error.message.trim()) return error.message.trim();
    return getErrorMessage(error.code, fallback);
  }
  if (error instanceof Error && error.message.trim()) {
    return `${fallback}（${error.message.trim()}）`;
  }
  return fallback;
}
