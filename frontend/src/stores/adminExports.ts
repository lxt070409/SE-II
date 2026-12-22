import { ref } from 'vue';
import { defineStore } from 'pinia';
import {
  createExportBatch as createExportBatchApi,
  createExport as createExportApi,
  getExport as getExportApi,
  type ExportBatchPayload,
  type ExportCreatePayload,
  type ExportRecordVO,
} from '@/api/admin';
import {
  ExportPollingCancelledError,
  isExportTerminal,
  mergeExportRecord,
  pollExportUntilTerminal,
  type ExportSleep,
} from '@/utils/adminExports';

function errorMessage(error: unknown, fallback: string): string {
  if (error && typeof error === 'object' && 'message' in error) {
    const message = (error as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim()) return message;
  }
  return fallback;
}

export interface SubmitExportOptions {
  intervalMs?: number;
  maxAttempts?: number;
  sleep?: ExportSleep;
}

export const useAdminExportStore = defineStore('admin-exports', () => {
  const current = ref<ExportRecordVO | null>(null);
  const creating = ref(false);
  const polling = ref(false);
  const refreshing = ref(false);
  const error = ref('');
  let controller: AbortController | null = null;

  function stop(): void {
    if (controller) {
      controller.abort();
      controller = null;
    }
    creating.value = false;
    polling.value = false;
    refreshing.value = false;
  }

  function reset(): void {
    stop();
    current.value = null;
    error.value = '';
  }

  async function submit(
    docId: number,
    payload: ExportCreatePayload,
    options: SubmitExportOptions = {},
  ): Promise<ExportRecordVO | null> {
    stop();
    const localController = new AbortController();
    controller = localController;
    const signal = localController.signal;
    creating.value = true;
    polling.value = false;
    error.value = '';
    current.value = null;
    try {
      const task = await createExportApi(docId, payload);
      if (signal.aborted) return null;
      if (!task.exportId) throw new Error('导出任务未返回导出编号');
      current.value = mergeExportRecord({ ...task, formats: task.formats ?? payload.formats }, docId);
      if (isExportTerminal(task.status)) {
        // 创建响应若已处于终态，仍查询一次以拿到下载地址与导出时间。
        const finalRecord = await getExportApi(task.exportId);
        if (!signal.aborted) current.value = finalRecord;
        return signal.aborted ? null : finalRecord;
      }
      polling.value = true;
      const finalRecord = await pollExportUntilTerminal({
        exportId: task.exportId,
        getRecord: getExportApi,
        signal,
        intervalMs: options.intervalMs,
        maxAttempts: options.maxAttempts,
        sleep: options.sleep,
        onUpdate: (record) => {
          if (!signal.aborted) current.value = record;
        },
      });
      if (!signal.aborted) current.value = finalRecord;
      return signal.aborted ? null : finalRecord;
    } catch (err: unknown) {
      if (err instanceof ExportPollingCancelledError || signal.aborted) return null;
      error.value = errorMessage(err, '导出任务提交失败，请稍后重试');
      return null;
    } finally {
      if (controller === localController) {
        creating.value = false;
        polling.value = false;
        controller = null;
      }
    }
  }

  async function submitBatch(
    payload: ExportBatchPayload,
    options: SubmitExportOptions = {},
  ): Promise<ExportRecordVO | null> {
    stop();
    const localController = new AbortController();
    controller = localController;
    const signal = localController.signal;
    creating.value = true;
    polling.value = false;
    error.value = '';
    current.value = null;
    try {
      const task = await createExportBatchApi(payload);
      if (signal.aborted) return null;
      if (!task.exportId) throw new Error('导出任务未返回导出编号');
      current.value = mergeExportRecord({ ...task, formats: task.formats ?? payload.formats }, null);
      if (isExportTerminal(task.status)) {
        const finalRecord = await getExportApi(task.exportId);
        if (!signal.aborted) current.value = finalRecord;
        return signal.aborted ? null : finalRecord;
      }
      polling.value = true;
      const finalRecord = await pollExportUntilTerminal({
        exportId: task.exportId,
        getRecord: getExportApi,
        signal,
        intervalMs: options.intervalMs,
        maxAttempts: options.maxAttempts,
        sleep: options.sleep,
        onUpdate: (record) => {
          if (!signal.aborted) current.value = record;
        },
      });
      if (!signal.aborted) current.value = finalRecord;
      return signal.aborted ? null : finalRecord;
    } catch (err: unknown) {
      if (err instanceof ExportPollingCancelledError || signal.aborted) return null;
      error.value = errorMessage(err, '导出任务提交失败，请稍后重试');
      return null;
    } finally {
      if (controller === localController) {
        creating.value = false;
        polling.value = false;
        controller = null;
      }
    }
  }

  async function refresh(): Promise<void> {
    const exportId = current.value?.exportId;
    if (!exportId || creating.value || polling.value || refreshing.value) return;
    refreshing.value = true;
    error.value = '';
    try {
      const record = await getExportApi(exportId);
      if (current.value?.exportId === exportId) current.value = record;
    } catch (err: unknown) {
      error.value = errorMessage(err, '刷新导出记录失败，请稍后重试');
    } finally {
      refreshing.value = false;
    }
  }

  return { current, creating, polling, refreshing, error, submit, submitBatch, refresh, stop, reset };
});
