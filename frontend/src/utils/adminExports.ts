import type {
  DocumentVO,
  ExportBatchPayload,
  ExportCreatePayload,
  ExportFormat,
  ExportRecordVO,
  ExportTaskVO,
} from '@/api/admin';

/** 文书冻结以定稿快照为准：单篇文书冻结即可导出，不要求所属任务整体 FROZEN。 */
export function isDocumentFrozen(doc: Pick<DocumentVO, 'frozen'> | null | undefined): boolean {
  return doc?.frozen === true;
}

/** 任务批量导出只包含已冻结文书，因此范围内至少需要一篇已冻结文书。 */
export function canExportTaskBatch(docs: readonly Pick<DocumentVO, 'frozen'>[]): boolean {
  return docs.some((doc) => isDocumentFrozen(doc));
}

export const EXPORT_FORMATS: readonly ExportFormat[] = ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP'];

/** 统计报表仅支持数据类格式，不支持图示与纯打包。 */
export const STAT_EXPORT_FORMATS: readonly ExportFormat[] = ['XLSX', 'JSON', 'ZIP'];

export const EXPORT_SCOPE_LABELS: Record<string, string> = {
  DOCUMENT: '单文书',
  TASK: '任务批量',
  STAT: '统计报表',
};

export const EXPORT_FORMAT_LABELS: Record<ExportFormat, string> = {
  JSON: 'JSON 结构化数据',
  XLSX: 'XLSX Excel 工作簿',
  SVG: 'SVG 矢量图示',
  PNG: 'PNG 位图',
  JPG: 'JPG 位图',
  ZIP: 'ZIP 打包全量',
};

export const EXPORT_STATUS_LABELS: Record<string, string> = {
  PENDING: '排队中',
  RUNNING: '处理中',
  DONE: '已完成',
  FAILED: '失败',
};

export function exportStatusTone(status: string | undefined): string {
  if (status === 'DONE') return 'adm-badge--ok';
  if (status === 'FAILED') return 'adm-badge--danger';
  return 'adm-badge--warn';
}

export function isExportActive(status: string | undefined): boolean {
  return status === 'PENDING' || status === 'RUNNING';
}

export function isExportTerminal(status: string | undefined): boolean {
  return status === 'DONE' || status === 'FAILED';
}

export interface ExportFormInput {
  docId: number | null;
  formats: ExportFormat[];
  fileName?: string;
  guideVersion?: string;
  includeRelationDiagram?: boolean;
}

export function validateExportForm(input: ExportFormInput): string | null {
  if (input.docId === null || input.docId === undefined || !Number.isInteger(input.docId) || input.docId <= 0) {
    return '请先选择已冻结的文书';
  }
  if (!Array.isArray(input.formats) || input.formats.length === 0) {
    return '至少选择一种导出格式';
  }
  if (new Set(input.formats).size !== input.formats.length) {
    return '导出格式不能重复';
  }
  if (input.formats.some((format) => !EXPORT_FORMATS.includes(format))) {
    return '包含不支持的导出格式';
  }
  const fileName = (input.fileName ?? '').trim();
  if (fileName.length > 200) {
    return '文件名不能超过 200 个字符';
  }
  if (fileName.includes('..')) return '文件名不能包含 ..';
  if (/[\\/\u0000-\u001f\u007f]/.test(input.fileName ?? '')) {
    return '文件名不能包含路径分隔符或控制字符';
  }
  const guideVersion = (input.guideVersion ?? '').trim();
  if (guideVersion.length > 32) {
    return '指南版本不能超过 32 个字符';
  }
  return null;
}

export function buildExportPayload(input: ExportFormInput): ExportCreatePayload {
  const fileName = (input.fileName ?? '').trim();
  const guideVersion = (input.guideVersion ?? '').trim();
  const payload: ExportCreatePayload = {
    formats: [...input.formats],
    scope: 'DOCUMENT',
    includeRelationDiagram: input.includeRelationDiagram ?? true,
  };
  if (fileName) payload.fileName = fileName;
  if (guideVersion) payload.guideVersion = guideVersion;
  return payload;
}

export interface ExportBatchFormInput {
  scope: 'TASK' | 'STAT';
  taskId: number | null;
  formats: ExportFormat[];
  fileName?: string;
  guideVersion?: string;
  includeRelationDiagram?: boolean;
  dimension?: 'DOC' | 'TASK' | 'ANNOTATOR';
  annotatorId?: number | null;
  from?: string;
  to?: string;
  reportId?: number | null;
}

export function validateExportBatchForm(input: ExportBatchFormInput): string | null {
  if (input.scope === 'TASK' && (input.taskId === null || input.taskId === undefined || input.taskId <= 0)) {
    return '请先选择任务';
  }
  if (!Array.isArray(input.formats) || input.formats.length === 0) return '至少选择一种导出格式';
  if (new Set(input.formats).size !== input.formats.length) return '导出格式不能重复';
  if (input.formats.some((format) => !EXPORT_FORMATS.includes(format))) return '包含不支持的导出格式';
  if (input.scope === 'STAT' && input.formats.some((format) => !STAT_EXPORT_FORMATS.includes(format))) {
    return '统计报表仅支持 XLSX、JSON、ZIP 格式';
  }
  if (input.scope === 'STAT' && input.from && input.to && input.from > input.to) {
    return '起始日期不能晚于截止日期';
  }
  const fileName = (input.fileName ?? '').trim();
  if (fileName.length > 200) return '文件名不能超过 200 个字符';
  if (/[\\/\u0000-\u001f\u007f]/.test(fileName)) return '文件名不能包含路径分隔符或控制字符';
  const guideVersion = (input.guideVersion ?? '').trim();
  if (guideVersion.length > 32) return '指南版本不能超过 32 个字符';
  return null;
}

export function buildExportBatchPayload(input: ExportBatchFormInput): ExportBatchPayload {
  const fileName = (input.fileName ?? '').trim();
  const guideVersion = (input.guideVersion ?? '').trim();
  const payload: ExportBatchPayload = {
    formats: [...input.formats],
    scope: input.scope,
  };
  if (input.scope === 'TASK') {
    payload.taskId = input.taskId as number;
    payload.includeRelationDiagram = input.includeRelationDiagram ?? true;
  } else {
    if (input.reportId !== null && input.reportId !== undefined && input.reportId > 0) {
      payload.reportId = input.reportId;
    } else {
      if (input.taskId) payload.taskId = input.taskId;
      if (input.from) payload.from = input.from;
      if (input.to) payload.to = input.to;
      if (input.dimension) payload.dimension = input.dimension;
      if (input.annotatorId) payload.annotatorId = input.annotatorId;
    }
  }
  if (fileName) payload.fileName = fileName;
  if (guideVersion) payload.guideVersion = guideVersion;
  return payload;
}

/** 把导出创建响应与后续轮询到的导出记录合并为页面统一展示的记录。 */
export function mergeExportRecord(task: ExportTaskVO, fallbackDocId?: number | null): ExportRecordVO {
  return {
    exportId: task.exportId,
    docId: task.docId ?? fallbackDocId ?? null,
    taskId: task.taskId ?? null,
    scope: task.scope,
    status: task.status ?? 'PENDING',
    formats: task.formats,
    fileName: task.fileName,
    parts: [],
  };
}

export function formatFileSize(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
  if (bytes < 1024 * 1024 * 1024) return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
  return (bytes / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
}

export class ExportPollingCancelledError extends Error {
  constructor() {
    super('导出轮询已取消');
    this.name = 'ExportPollingCancelledError';
  }
}

export class ExportPollingTimeoutError extends Error {
  constructor() {
    super('导出任务仍在处理中，请稍后查询导出记录');
    this.name = 'ExportPollingTimeoutError';
  }
}

export type ExportSleep = (ms: number, signal?: AbortSignal) => Promise<void>;

export function abortableSleep(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new ExportPollingCancelledError());
      return;
    }
    const onAbort = (): void => {
      clearTimeout(timer);
      reject(new ExportPollingCancelledError());
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

export interface PollExportOptions {
  exportId: number;
  getRecord: (exportId: number) => Promise<ExportRecordVO>;
  onUpdate?: (record: ExportRecordVO) => void;
  signal?: AbortSignal;
  intervalMs?: number;
  maxAttempts?: number;
  sleep?: ExportSleep;
}

/** 导出任务异步入队后按固定间隔查询，直到 DONE/FAILED 或达到最大次数。 */
export async function pollExportUntilTerminal(options: PollExportOptions): Promise<ExportRecordVO> {
  const intervalMs = options.intervalMs ?? 1500;
  const maxAttempts = options.maxAttempts ?? 120;
  const sleep = options.sleep ?? abortableSleep;
  if (!Number.isInteger(maxAttempts) || maxAttempts < 1) {
    throw new Error('maxAttempts 必须为正整数');
  }
  for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
    if (options.signal?.aborted) throw new ExportPollingCancelledError();
    const record = await options.getRecord(options.exportId);
    if (options.signal?.aborted) throw new ExportPollingCancelledError();
    options.onUpdate?.(record);
    if (isExportTerminal(record.status)) return record;
    if (attempt < maxAttempts) {
      await sleep(intervalMs, options.signal);
      if (options.signal?.aborted) throw new ExportPollingCancelledError();
    }
  }
  throw new ExportPollingTimeoutError();
}
