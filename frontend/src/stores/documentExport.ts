import { computed, ref, watch } from 'vue';
import { defineStore } from 'pinia';
import { loadSession } from '@/auth/session';
import { createExport, getExport, type ExportFormat } from '@/api/admin';
import { ApiError, downloadFile, type DownloadedFile } from '@/api/http';
import {
  abortableSleep, buildExportPayload, isExportActive as isExportInProgress,
  pollExportUntilTerminal, ExportPollingTimeoutError, validateExportForm,
} from '@/utils/adminExports';
import { useAuthStore } from '@/stores/auth';
import {
  formatExportApiError,
  isExportEndpointUnavailable,
  isExportRecordExpired,
  normalizeExportRecord,
  type NormalizedExportRecord,
} from '@/utils/exportRules';

export interface ExportRecordEntry extends NormalizedExportRecord {
  requestedAt: string | null;
  /** 创建该导出任务时用户实际提交的自定义文件名（留空则为 null），供「按相同参数重新导出」复用。 */
  requestedFileName: string | null;
  includeRelationDiagram: boolean;
  guideVersion: string | null;
  /** 轮询次数计数（用于安全上限保护）。 */
  pollAttempts: number;
  /** 连续轮询异常次数（避免离线时死循环）。 */
  consecutivePollErrors: number;
  /** 本地轮询提示（如网络中断暂停、记录不存在、标识不匹配、未知状态或超时）。 */
  pollNotice: string | null;
  /** 因终态、404、标识不匹配或未知状态已彻底终止自动轮询（不因刷新冻结状态自动重启）。 */
  pollStoppedFatal: boolean;
  /** 是否在本次会话点击下载时被服务端 404/410 判定失效。 */
  serverExpired: boolean;
  /** 本条记录正在执行下载。 */
  downloading: boolean;
  /** 本条记录的最近一次下载错误。 */
  downloadError: string | null;
}

export interface CreateExportOptions {
  docId: number;
  isFrozen: boolean;
  formats: ExportFormat[];
  fileName?: string | null;
  includeRelationDiagram?: boolean;
  guideVersion?: string | null;
}

export interface ExportPollingConfig {
  pollIntervalMs?: number;
  maxPollAttempts?: number;
  maxConsecutivePollErrors?: number;
}

const DEFAULT_POLL_INTERVAL_MS = 1200;
const DEFAULT_MAX_POLL_ATTEMPTS = 120;
const DEFAULT_MAX_CONSECUTIVE_POLL_ERRORS = 2;

function resolveSessionScopeKey(authStore: ReturnType<typeof useAuthStore>): string {
  const s = authStore.session ?? loadSession();
  if (!s) return 'anonymous';
  return `${s.user.userId}:${s.activeRole}:${s.token}`;
}

function isTerminalEntry(entry: ExportRecordEntry): boolean {
  return (
    entry.status === 'DONE' ||
    entry.status === 'FAILED' ||
    entry.unknownStatus !== null ||
    entry.pollStoppedFatal
  );
}

export const useDocumentExportStore = defineStore('documentExport', () => {
  const authStore = useAuthStore();

  const activeDocId = ref<number>(0);
  const creating = ref(false);
  const lastError = ref('');
  const lastErrorCode = ref<number | null>(null);
  const serviceUnavailableNotice = ref('');
  const records = ref<ExportRecordEntry[]>([]);
  const activePollingIds = ref<number[]>([]);

  let pollIntervalMs = DEFAULT_POLL_INTERVAL_MS;
  let maxPollAttempts = DEFAULT_MAX_POLL_ATTEMPTS;
  let maxConsecutivePollErrors = DEFAULT_MAX_CONSECUTIVE_POLL_ERRORS;

  /** 单调递增会话代次：离页、切换文书、退出或换角色时递增，彻底隔离在途迟到响应。 */
  let sessionEpoch = 0;
  let boundSessionScope = resolveSessionScopeKey(authStore);
  let activeCreateToken = 0;
  let createTokenSeq = 0;

  // 单文书可能有多份不同格式的导出。每个任务共用一个可取消的轮询循环。
  const polls = new Map<number, AbortController>();
  const manual = new Map<number, Promise<NormalizedExportRecord | null>>();
  const hasActivePolling = computed(() => activePollingIds.value.length > 0);
  const latestRecord = computed<ExportRecordEntry | null>(() => records.value[0] ?? null);

  function configurePolling(config: ExportPollingConfig): void {
    if (typeof config.pollIntervalMs === 'number' && config.pollIntervalMs >= 0) {
      pollIntervalMs = config.pollIntervalMs;
    }
    if (typeof config.maxPollAttempts === 'number' && config.maxPollAttempts >= 1) {
      maxPollAttempts = config.maxPollAttempts;
    }
    if (typeof config.maxConsecutivePollErrors === 'number' && config.maxConsecutivePollErrors >= 1) {
      maxConsecutivePollErrors = config.maxConsecutivePollErrors;
    }
  }

  function resetPollingConfig(): void {
    pollIntervalMs = DEFAULT_POLL_INTERVAL_MS;
    maxPollAttempts = DEFAULT_MAX_POLL_ATTEMPTS;
    maxConsecutivePollErrors = DEFAULT_MAX_CONSECUTIVE_POLL_ERRORS;
  }

  function stopAllPolling(): void {
    sessionEpoch += 1;
    for (const controller of polls.values()) controller.abort();
    polls.clear();
    manual.clear();
    activePollingIds.value = [];
    activeCreateToken = 0;
    creating.value = false;
    records.value = records.value.map((r) => r.downloading ? { ...r, downloading: false } : r);
  }

  /** 切换文书、撤权或显式清理时重置全部状态与记录，避免跨文书/跨账号串写。 */
  function resetForDocument(nextDocId: number, explicitScope?: string): void {
    stopAllPolling();
    boundSessionScope = explicitScope ?? resolveSessionScopeKey(authStore);
    activeDocId.value = nextDocId;
    creating.value = false;
    activeCreateToken = 0;
    lastError.value = '';
    lastErrorCode.value = null;
    serviceUnavailableNotice.value = '';
    records.value = [];
  }

  /** 检测退出登录、换账号或切角色：会话变化时立刻停止轮询并清空全部记录。 */
  function syncSessionScope(): boolean {
    const currentScope = resolveSessionScopeKey(authStore);
    if (currentScope !== boundSessionScope) {
      resetForDocument(0, currentScope);
      return true;
    }
    return false;
  }

  watch(
    () =>
      authStore.session
        ? `${authStore.session.user.userId}:${authStore.session.activeRole}:${authStore.session.token}`
        : 'anonymous',
    (nextScope) => {
      if (nextScope !== boundSessionScope) {
        resetForDocument(0, nextScope);
      }
    },
    { flush: 'sync' },
  );

  function updateEntry(
    exportId: number,
    updater: (prev: ExportRecordEntry) => ExportRecordEntry,
  ): void {
    records.value = records.value.map((item) => (item.exportId === exportId ? updater(item) : item));
  }

  function isCurrentSession(epoch: number, expectedDocId: number, expectedScope: string): boolean {
    return (
      epoch === sessionEpoch &&
      activeDocId.value === expectedDocId &&
      resolveSessionScopeKey(authStore) === expectedScope
    );
  }

  function launchPoll(exportId: number, immediate = false, resume = true): Promise<NormalizedExportRecord | null> {
    const entry = records.value.find((r) => r.exportId === exportId);
    if (!entry) return Promise.resolve(null);
    if (isTerminalEntry(entry)) return Promise.resolve(entry);
    const pending = manual.get(exportId);
    if (pending) return pending;

    polls.get(exportId)?.abort();
    const controller = new AbortController();
    const { signal } = controller;
    polls.set(exportId, controller);
    activePollingIds.value = [...polls.keys()];
    const epoch = sessionEpoch;
    const docId = activeDocId.value;
    const scope = boundSessionScope;
    const current = () => !signal.aborted && isCurrentSession(epoch, docId, scope);

    async function readStatus(): Promise<NormalizedExportRecord> {
      updateEntry(exportId, (r) => ({ ...r, pollAttempts: r.pollAttempts + 1, pollNotice: null }));
      const raw = await getExport(exportId, signal);
      if (
        (raw.exportId != null && raw.exportId !== exportId) ||
        (raw.docId != null && raw.docId !== docId) ||
        (raw.scope != null && raw.scope !== 'DOCUMENT')
      ) {
        throw new ApiError(9001, '导出记录标识不匹配，已停止轮询', 502);
      }
      const fresh = normalizeExportRecord(raw, exportId, docId);
      if (fresh.unknownStatus !== null) {
        const msg = `未定义的导出状态（${fresh.unknownStatus}），已停止轮询`;
        if (current()) updateEntry(exportId, (r) => ({
          ...r, status: 'FAILED', unknownStatus: fresh.unknownStatus, failureReason: msg,
        }));
        throw new ApiError(9001, msg, 502);
      }
      if (current()) updateEntry(exportId, (r) => ({
        ...r, ...fresh, fileName: fresh.fileName || r.fileName,
        formats: fresh.formats.length ? fresh.formats : r.formats,
        consecutivePollErrors: 0, pollStoppedFatal: !isExportInProgress(fresh.status),
      }));
      return fresh;
    }

    async function nextRecord(): Promise<NormalizedExportRecord> {
      for (let errors = 1; ; errors++) {
        try {
          return await readStatus();
        } catch (error) {
          if (!current() || error instanceof ApiError || errors >= maxConsecutivePollErrors) throw error;
          updateEntry(exportId, (r) => ({ ...r, consecutivePollErrors: errors }));
          await abortableSleep(pollIntervalMs, signal);
        }
      }
    }

    function handleError(error: unknown): null {
      if (!current()) return null;
      const fatal = error instanceof ApiError;
      const message = fatal && error.status === 404
        ? '导出记录不存在或已被清理，已停止轮询'
        : error instanceof ExportPollingTimeoutError
          ? error.message
          : formatExportApiError(error, '网络异常，已暂停轮询，请刷新状态');
      updateEntry(exportId, (r) => ({ ...r, pollStoppedFatal: fatal, pollNotice: message }));
      lastError.value = message;
      lastErrorCode.value = fatal ? error.code : null;
      return null;
    }

    function finish(): void {
      if (polls.get(exportId) !== controller) return;
      polls.delete(exportId);
      activePollingIds.value = [...polls.keys()];
    }

    async function run(): Promise<void> {
      try {
        await abortableSleep(pollIntervalMs, signal);
        await pollExportUntilTerminal({
          exportId, signal, getRecord: nextRecord, intervalMs: pollIntervalMs, maxAttempts: maxPollAttempts,
        });
      } catch (error) {
        handleError(error);
      } finally {
        finish();
      }
    }

    if (!immediate) {
      void run();
      return Promise.resolve(null);
    }
    // 手动刷新替换上一轮，连续点击共享首个回包，只有非终态才接续自动轮询。
    const first = nextRecord().then((record) => {
      if (!current()) return null;
      if (resume && isExportInProgress(record.status)) void run();
      else finish();
      return record;
    }).catch((error) => {
      finish();
      return handleError(error);
    }).finally(() => {
      if (manual.get(exportId) === first) manual.delete(exportId);
    });
    manual.set(exportId, first);
    return first;
  }

  function bindDocument(nextDocId: number): void {
    syncSessionScope();
    if (nextDocId <= 0) {
      resetForDocument(0);
      return;
    }
    if (activeDocId.value !== nextDocId) {
      resetForDocument(nextDocId);
      return;
    }
    resumePendingPolling();
  }

  /** 为当前账号当前文书尚未进入终态的记录恢复串行轮询（不重建新任务，不重复并发）。 */
  function resumePendingPolling(): void {
    if (syncSessionScope() || activeDocId.value <= 0) return;
    for (const rec of records.value) {
      if (!isTerminalEntry(rec) && !polls.has(rec.exportId)) void launchPoll(rec.exportId);
    }
  }

  /** 创建单文书导出任务（scope 固定 DOCUMENT），成功后自动串行轮询直至终态或离页停止。 */
  async function startExport(options: CreateExportOptions): Promise<ExportRecordEntry | null> {
    syncSessionScope();
    if (creating.value) return null;

    if (activeDocId.value !== options.docId) {
      resetForDocument(options.docId);
    }

    const input = {
      ...options, fileName: options.fileName ?? undefined, guideVersion: options.guideVersion ?? undefined,
    };
    const validation = !options.isFrozen ? '请先完成文书冻结定稿' : validateExportForm(input);
    if (validation) {
      lastErrorCode.value = options.isFrozen ? 9002 : 4002;
      lastError.value = validation;
      return null;
    }

    const epoch = sessionEpoch;
    const capturedScope = boundSessionScope;
    const token = ++createTokenSeq;
    activeCreateToken = token;
    creating.value = true;
    lastError.value = '';
    lastErrorCode.value = null;
    serviceUnavailableNotice.value = '';

    const payload = buildExportPayload(input);
    const requestedFileName = payload.fileName ?? null;
    const includeRelationDiagram = payload.includeRelationDiagram ?? true;
    const guideVersion = payload.guideVersion ?? null;
    try {
      const raw = await createExport(options.docId, payload);
      const task = { ...normalizeExportRecord(raw, raw.exportId, raw.docId ?? options.docId),
        requestedAt: raw.requestedAt ?? null };
      if (!isCurrentSession(epoch, options.docId, capturedScope) || token !== activeCreateToken) {
        return null;
      }
      if (!Number.isInteger(task.exportId) || task.exportId < 1) {
        lastErrorCode.value = 9001;
        lastError.value = '服务端未返回有效的导出任务编号（exportId）';
        return null;
      }
      if (raw.scope != null && raw.scope !== 'DOCUMENT') {
        lastErrorCode.value = 9001;
        lastError.value = '服务端返回的导出范围不是单文书，已停止查询';
        return null;
      }
      if (task.docId !== options.docId) {
        lastErrorCode.value = 9001;
        lastError.value = `服务端返回的导出任务文书编号不匹配（期望 #${options.docId}，实际 #${task.docId}）`;
        return null;
      }
      if (task.unknownStatus !== null) {
        lastErrorCode.value = 9001;
        lastError.value = `服务端返回了未定义的导出状态（${task.unknownStatus}），请稍后重试`;
        return null;
      }

      // 同步导出的创建回包只有任务信息，文件地址、摘要和失败原因必须从记录接口读取。
      const needsDetails = !isExportInProgress(task.status);
      const entry: ExportRecordEntry = {
        exportId: task.exportId,
        docId: task.docId || options.docId,
        status: needsDetails ? 'PENDING' : task.status,
        unknownStatus: null,
        formats: task.formats.length > 0 ? task.formats : payload.formats,
        fileName: task.fileName || requestedFileName || `doc-${options.docId}-export`,
        fileUrl: null,
        fileSize: null,
        sha256: null,
        failureReason: null,
        exportedAt: null,
        expiresAt: null,
        requestedAt: task.requestedAt,
        requestedFileName,
        includeRelationDiagram,
        guideVersion,
        pollAttempts: 0,
        consecutivePollErrors: 0,
        pollNotice: null,
        pollStoppedFatal: false,
        serverExpired: false,
        downloading: false,
        downloadError: null,
      };

      records.value = [entry, ...records.value.filter((r) => r.exportId !== entry.exportId)];

      if (needsDetails) {
        await launchPoll(entry.exportId, true);
        if (!isCurrentSession(epoch, options.docId, capturedScope)) return null;
        return records.value.find((r) => r.exportId === task.exportId) ?? null;
      }
      void launchPoll(entry.exportId);
      return entry;
    } catch (error: unknown) {
      if (!isCurrentSession(epoch, options.docId, capturedScope) || token !== activeCreateToken) {
        return null;
      }
      if (error instanceof ApiError) {
        lastErrorCode.value = error.code;
        if (isExportEndpointUnavailable(error)) {
          serviceUnavailableNotice.value =
            '当前服务端尚未开放定稿导出功能，请待导出服务上线后重试。';
          lastError.value = serviceUnavailableNotice.value;
          return null;
        }
      } else {
        lastErrorCode.value = null;
      }
      lastError.value = formatExportApiError(error, '创建导出任务失败');
      return null;
    } finally {
      if (token === activeCreateToken) {
        creating.value = false;
      }
    }
  }

  function pollExportOnce(
    exportId: number,
    options?: { resumePolling?: boolean },
  ): Promise<NormalizedExportRecord | null> {
    if (syncSessionScope()) return Promise.resolve(null);
    return launchPoll(exportId, true, options?.resumePolling ?? true);
  }

  function isRecordExpired(record: ExportRecordEntry, nowMs = Date.now()): boolean {
    return record.serverExpired || isExportRecordExpired(record, nowMs);
  }

  function canDownloadRecord(record: ExportRecordEntry, nowMs = Date.now()): boolean {
    return (
      record.status === 'DONE' &&
      record.unknownStatus === null &&
      Boolean(record.fileUrl && record.fileUrl.trim()) &&
      !isRecordExpired(record, nowMs) &&
      !record.downloading
    );
  }

  /**
   * 校验终态、有效期与下载地址后，以携带 Authorization 的二进制 GET 下载产物。
   * 返回 DownloadedFile 供组件触发浏览器保存，亦便于单测断言二进制内容。
   */
  async function downloadRecord(
    exportId: number,
    nowMs = Date.now(),
  ): Promise<DownloadedFile | null> {
    if (syncSessionScope()) return null;
    const entry = records.value.find((r) => r.exportId === exportId);
    if (!entry) return null;

    if (entry.status !== 'DONE' || entry.unknownStatus !== null) {
      updateEntry(exportId, (prev) => ({
        ...prev,
        downloadError: '导出尚未完成或状态异常，暂不可下载',
      }));
      return null;
    }

    if (isRecordExpired(entry, nowMs)) {
      updateEntry(exportId, (prev) => ({
        ...prev,
        serverExpired: true,
        downloadError: '导出文件已超过有效期，请按相同参数重新发起导出',
      }));
      return null;
    }

    if (!entry.fileUrl || !entry.fileUrl.trim()) {
      updateEntry(exportId, (prev) => ({
        ...prev,
        downloadError: '导出记录缺少有效下载地址，请刷新状态或重新发起导出',
      }));
      return null;
    }

    if (entry.downloading) return null;

    const epoch = sessionEpoch;
    const expectedDocId = activeDocId.value;
    const capturedScope = boundSessionScope;
    updateEntry(exportId, (prev) => ({
      ...prev,
      downloading: true,
      downloadError: null,
    }));

    try {
      const artifact = await downloadFile(entry.fileUrl, entry.fileName);
      if (!isCurrentSession(epoch, expectedDocId, capturedScope)) return null;
      return artifact;
    } catch (error: unknown) {
      if (!isCurrentSession(epoch, expectedDocId, capturedScope)) return null;
      const isGone = error instanceof ApiError && (error.status === 410 || error.status === 404);
      const errMsg = formatExportApiError(error, '下载导出文件失败');
      updateEntry(exportId, (prev) => ({
        ...prev,
        serverExpired: isGone ? true : prev.serverExpired,
        downloadError: errMsg,
      }));
      lastErrorCode.value = error instanceof ApiError ? error.code : null;
      lastError.value = errMsg;
      return null;
    } finally {
      if (isCurrentSession(epoch, expectedDocId, capturedScope)) {
        updateEntry(exportId, (prev) => ({
          ...prev,
          downloading: false,
        }));
      }
    }
  }

  return {
    activeDocId,
    creating,
    lastError,
    lastErrorCode,
    serviceUnavailableNotice,
    records,
    activePollingIds,
    hasActivePolling,
    latestRecord,
    configurePolling,
    resetPollingConfig,
    stopAllPolling,
    resetForDocument,
    syncSessionScope,
    bindDocument,
    resumePendingPolling,
    startExport,
    pollExportOnce,
    isRecordExpired,
    canDownloadRecord,
    downloadRecord,
  };
});
