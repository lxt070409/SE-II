import assert from 'node:assert/strict';
import test from 'node:test';
import { createPinia, setActivePinia } from 'pinia';

(globalThis as unknown as { location: URL }).location = new URL('http://localhost/');
const storage = new Map<string, string>();
(globalThis as unknown as { localStorage: Storage }).localStorage = {
  get length() {
    return storage.size;
  },
  clear: () => storage.clear(),
  getItem: (k: string) => storage.get(k) ?? null,
  key: (i: number) => [...storage.keys()][i] ?? null,
  removeItem: (k: string) => {
    storage.delete(k);
  },
  setItem: (k: string, v: string) => {
    storage.set(k, v);
  },
};

import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import {
  createExport,
  createExportBatch,
  getExport,
  getExportScopeSummary,
  getQualityReport,
  getQualityStats,
  listDocuments,
  listQualityReports,
  listTasks,
  type ExportBatchPayload,
  type ExportCreatePayload,
  type ExportRecordVO,
} from '@/api/admin';
import { ApiError, downloadFile, resolveApiUrl } from '@/api/http';
import { exportHandlers, resetExportMockState } from '@/mocks/exportHandlers';
import { useAdminExportStore } from '@/stores/adminExports';
import {
  EXPORT_FORMATS,
  EXPORT_SCOPE_LABELS,
  STAT_EXPORT_FORMATS,
  ExportPollingCancelledError,
  ExportPollingTimeoutError,
  abortableSleep,
  canExportTaskBatch,
  buildExportBatchPayload,
  buildExportPayload,
  exportStatusTone,
  formatFileSize,
  isExportActive,
  isExportTerminal,
  isDocumentFrozen,
  mergeExportRecord,
  pollExportUntilTerminal,
  validateExportBatchForm,
  validateExportForm,
} from '@/utils/adminExports';
import { saveBlobAsFile } from '@/utils/browserDownload';
import {
  formatAdoptionRate,
  formatAgreementPercent,
  formatAnnotatorIds,
  formatCompletionRate,
  formatConflictDistribution,
  formatConsistency,
  formatProcessingMinutes,
  formatStatTime,
  qualityRowLabel,
  validateQualityRange,
} from '@/utils/qualityStats';

const server = setupServer(...exportHandlers);

function setSession(role: 'ADMIN' | 'ANNOTATOR' | 'ADJUDICATOR' | 'TEACHER' | 'STUDENT', loginName: string, userId: number, userType: string): void {
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.' + loginName + '.' + role + '.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: role,
      user: { userId, loginName, displayName: loginName, userType, roles: [role] },
    }),
  );
}

function setAdminSession(): void {
  setSession('ADMIN', 'admin', 1, 'A');
}

test.before(async () => {
  await server.listen({ onUnhandledRequest: 'error' });
});

test.after(() => {
  server.close();
});

test.beforeEach(() => {
  server.resetHandlers();
  resetExportMockState();
  storage.clear();
  setActivePinia(createPinia());
});

test('导出表单校验：未选文书、格式为空/重复/不支持、非法文件名与过长指南版本', () => {
  assert.equal(validateExportForm({ docId: null, formats: ['JSON'] }), '请先选择已冻结的文书');
  assert.equal(validateExportForm({ docId: 0, formats: ['JSON'] }), '请先选择已冻结的文书');
  assert.equal(validateExportForm({ docId: 9201, formats: [] }), '至少选择一种导出格式');
  assert.equal(validateExportForm({ docId: 9201, formats: ['JSON', 'JSON'] }), '导出格式不能重复');
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['PDF' as never] }),
    '包含不支持的导出格式',
  );
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['JSON'], fileName: 'a/b.json' }),
    '文件名不能包含路径分隔符或控制字符',
  );
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['JSON'], fileName: 'a\u0000b' }),
    '文件名不能包含路径分隔符或控制字符',
  );
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['JSON'], fileName: 'x'.repeat(201) }),
    '文件名不能超过 200 个字符',
  );
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['JSON'], guideVersion: 'v'.repeat(33) }),
    '指南版本不能超过 32 个字符',
  );
  assert.equal(
    validateExportForm({ docId: 9201, formats: ['JSON', 'XLSX'], fileName: '  判决书  ', guideVersion: ' GUIDE-2026.1 ' }),
    null,
  );
});

test('导出请求体：固定 DOCUMENT 范围、裁剪可选字段、缺省生成关系图示', () => {
  const full = buildExportPayload({
    docId: 9201,
    formats: ['JSON', 'XLSX'],
    fileName: '  买卖合同判决书  ',
    guideVersion: ' GUIDE-2026.1 ',
    includeRelationDiagram: false,
  });
  assert.deepEqual(full, {
    formats: ['JSON', 'XLSX'],
    scope: 'DOCUMENT',
    fileName: '买卖合同判决书',
    guideVersion: 'GUIDE-2026.1',
    includeRelationDiagram: false,
  });
  const minimal = buildExportPayload({ docId: 9201, formats: ['ZIP'], fileName: '   ', guideVersion: '' });
  assert.deepEqual(minimal, { formats: ['ZIP'], scope: 'DOCUMENT', includeRelationDiagram: true });
  assert.equal('fileName' in minimal, false);
  assert.equal('guideVersion' in minimal, false);
});

test('导出状态与展示辅助函数', () => {
  assert.deepEqual([...EXPORT_FORMATS], ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP']);
  assert.equal(exportStatusTone('DONE'), 'adm-badge--ok');
  assert.equal(exportStatusTone('FAILED'), 'adm-badge--danger');
  assert.equal(exportStatusTone('PENDING'), 'adm-badge--warn');
  assert.equal(exportStatusTone('RUNNING'), 'adm-badge--warn');
  assert.equal(isExportActive('PENDING'), true);
  assert.equal(isExportActive('DONE'), false);
  assert.equal(isExportTerminal('FAILED'), true);
  assert.equal(isExportTerminal('RUNNING'), false);
  assert.equal(formatFileSize(0), '0 B');
  assert.equal(formatFileSize(1536), '1.5 KB');
  assert.equal(formatFileSize(5 * 1024 * 1024), '5.0 MB');
  assert.equal(formatFileSize(null), '—');
  const merged = mergeExportRecord(
    { exportId: 7, status: 'PENDING', formats: ['JSON'] },
    9201,
  );
  assert.deepEqual(merged, {
    exportId: 7,
    docId: 9201,
    taskId: null,
    scope: undefined,
    status: 'PENDING',
    formats: ['JSON'],
    fileName: undefined,
    parts: [],
  });
  const batchMerged = mergeExportRecord(
    { exportId: 8, taskId: 9101, scope: 'TASK', status: 'DONE', formats: ['ZIP'] },
    null,
  );
  assert.equal(batchMerged.docId, null);
  assert.equal(batchMerged.taskId, 9101);
  assert.equal(batchMerged.scope, 'TASK');
  assert.deepEqual(EXPORT_SCOPE_LABELS, { DOCUMENT: '单文书', TASK: '任务批量', STAT: '统计报表' });
  assert.deepEqual([...STAT_EXPORT_FORMATS], ['XLSX', 'JSON', 'ZIP']);
});

test('导出轮询：PENDING → RUNNING → DONE，回调收到每次状态，无多余等待', async () => {
  const statuses = ['PENDING', 'RUNNING', 'RUNNING', 'DONE'];
  let calls = 0;
  let sleeps = 0;
  const seen: Array<string | undefined> = [];
  const finalRecord = await pollExportUntilTerminal({
    exportId: 9301,
    getRecord: async () => {
      const status = statuses[Math.min(calls, statuses.length - 1)] as ExportRecordVO['status'];
      calls += 1;
      return { exportId: 9301, status, fileUrl: status === 'DONE' ? '/api/v1/exports/9301/file' : null };
    },
    onUpdate: (record) => seen.push(record.status),
    intervalMs: 5,
    sleep: async () => {
      sleeps += 1;
    },
  });
  assert.equal(finalRecord.status, 'DONE');
  assert.equal(finalRecord.fileUrl, '/api/v1/exports/9301/file');
  assert.deepEqual(seen, ['PENDING', 'RUNNING', 'RUNNING', 'DONE']);
  assert.equal(sleeps, 3);
});

test('导出轮询：达到最大次数抛出超时，不返回伪造成功', async () => {
  let calls = 0;
  let sleeps = 0;
  await assert.rejects(
    pollExportUntilTerminal({
      exportId: 9301,
      getRecord: async () => {
        calls += 1;
        return { exportId: 9301, status: 'RUNNING' };
      },
      intervalMs: 1,
      maxAttempts: 3,
      sleep: async () => {
        sleeps += 1;
      },
    }),
    (err: unknown) => err instanceof ExportPollingTimeoutError && err.message === '导出任务仍在处理中，请稍后查询导出记录',
  );
  assert.equal(calls, 3);
  assert.equal(sleeps, 2);
});

test('导出轮询：中止信号立即取消并抛出取消错误', async () => {
  const controller = new AbortController();
  let updates = 0;
  const pending = pollExportUntilTerminal({
    exportId: 9301,
    getRecord: async () => ({ exportId: 9301, status: 'RUNNING' }),
    onUpdate: () => {
      updates += 1;
      controller.abort();
    },
    signal: controller.signal,
    intervalMs: 10,
    sleep: abortableSleep,
  });
  await assert.rejects(pending, (err: unknown) => err instanceof ExportPollingCancelledError);
  assert.equal(updates, 1);
});

test('导出 API：创建返回 PENDING，二次轮询进入 DONE 并带回下载地址与哈希', async () => {
  setAdminSession();
  const created = await createExport(9201, {
    formats: ['XLSX', 'JSON'],
    scope: 'DOCUMENT',
    fileName: '买卖合同判决书',
    includeRelationDiagram: true,
  });
  assert.equal(created.exportId, 9301);
  assert.equal(created.docId, 9201);
  assert.equal(created.status, 'PENDING');
  assert.deepEqual(created.formats, ['XLSX', 'JSON']);
  assert.equal(created.fileName, '买卖合同判决书.zip');

  const first = await getExport(9301);
  assert.equal(first.status, 'RUNNING');
  assert.equal(first.fileUrl, null);

  const second = await getExport(9301);
  assert.equal(second.status, 'DONE');
  assert.equal(second.fileUrl, '/api/v1/exports/9301/file');
  assert.equal(typeof second.fileSize, 'number');
  assert.match(second.sha256 ?? '', /^[0-9a-f]{64}$/);
  assert.equal(typeof second.exportedAt, 'string');
  assert.equal(typeof second.expiresAt, 'string');
  assert.equal(second.failureReason, null);
});

test('导出 API：未登录 401、非管理员 403、未定稿文书 4002、超长文件名 9002', async () => {
  await assert.rejects(
    createExport(9201, { formats: ['JSON'] }),
    (err: unknown) => err instanceof ApiError && err.status === 401 && err.code === 1001,
  );
  setSession('ANNOTATOR', 'annotator', 2, 'N');
  await assert.rejects(
    createExport(9201, { formats: ['JSON'] }),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
  setAdminSession();
  await assert.rejects(
    createExport(9203, { formats: ['JSON'] }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 4002 && err.message === '文书尚未定稿冻结，不能导出',
  );
  await assert.rejects(
    createExport(9201, { formats: [] }),
    (err: unknown) => err instanceof ApiError && err.code === 9002,
  );
});

test('导出文件下载：必须携带 Bearer，解析 UTF-8 文件名；未登录 401', async () => {
  setAdminSession();
  await createExport(9201, { formats: ['XLSX'], fileName: '判决书' });
  await getExport(9301);
  await getExport(9301);
  const file = await downloadFile('/api/v1/exports/9301/file', 'fallback.xlsx');
  assert.equal(file.fileName, '判决书.xlsx');
  assert.match(await file.blob.text(), /mock export content for export #9301/);
  assert.equal(resolveApiUrl('/exports/9301/file'), '/api/v1/exports/9301/file');
  assert.equal(resolveApiUrl('/api/v1/exports/9301/file'), '/api/v1/exports/9301/file');
  assert.equal(resolveApiUrl('https://example.com/a'), 'https://example.com/a');

  storage.clear();
  await assert.rejects(
    downloadFile('/api/v1/exports/9301/file'),
    (err: unknown) => err instanceof ApiError && err.status === 401 && err.code === 1001,
  );
  assert.throws(() => saveBlobAsFile(new Blob(['x']), 'x.txt'), /当前环境不支持文件下载/);
});

test('导出 store：提交流程自动轮询至 DONE，状态标志复位并可刷新记录', async () => {
  setAdminSession();
  const store = useAdminExportStore();
  const payload: ExportCreatePayload = { formats: ['JSON'], scope: 'DOCUMENT' };
  const record = await store.submit(9201, payload, { intervalMs: 1 });
  assert.equal(record?.status, 'DONE');
  assert.equal(store.current?.status, 'DONE');
  assert.equal(store.current?.fileUrl, '/api/v1/exports/9301/file');
  assert.equal(store.creating, false);
  assert.equal(store.polling, false);
  assert.equal(store.error, '');

  server.use(
    http.get('/api/v1/exports/:exportId', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9301,
          docId: 9201,
          status: 'FAILED',
          failureReason: '磁盘空间不足',
          formats: ['JSON'],
        },
      }),
    ),
  );
  await store.refresh();
  assert.equal(store.current?.status, 'FAILED');
  assert.equal(store.current?.failureReason, '磁盘空间不足');
  assert.equal(store.refreshing, false);

  server.use(
    http.get('/api/v1/exports/:exportId', () =>
      HttpResponse.json({ code: 9001, message: '服务器内部错误', data: null }, { status: 500 }),
    ),
  );
  await store.refresh();
  assert.equal(store.error, '服务器内部错误');
  assert.equal(store.current?.status, 'FAILED');
  assert.equal(store.refreshing, false);
});

test('导出 store：轮询期间 stop 取消并复位标志，不写入错误；reset 清空当前记录', async () => {
  setAdminSession();
  server.use(
    http.get('/api/v1/exports/:exportId', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9301, docId: 9201, status: 'RUNNING', formats: ['JSON'] },
      }),
    ),
  );
  const store = useAdminExportStore();
  const neverSleep = (_ms: number, signal?: AbortSignal) =>
    new Promise<void>((_resolve, reject) => {
      signal?.addEventListener('abort', () => reject(new ExportPollingCancelledError()));
    });
  const pending = store.submit(9201, { formats: ['JSON'] }, { sleep: neverSleep });
  for (let i = 0; i < 100 && !store.polling; i += 1) {
    await new Promise((resolve) => setTimeout(resolve, 5));
  }
  assert.equal(store.polling, true);
  assert.equal(store.current?.status, 'RUNNING');
  store.stop();
  const result = await pending;
  assert.equal(result, null);
  assert.equal(store.polling, false);
  assert.equal(store.creating, false);
  assert.equal(store.error, '');
  assert.equal(store.current?.status, 'RUNNING');
  store.reset();
  assert.equal(store.current, null);
  assert.equal(store.error, '');
});

test('质量统计辅助：日期校验、样本不足仍展示百分比、东八区统计时点与行标签', () => {
  assert.equal(validateQualityRange('2026-12-01', '2026-12-31'), null);
  assert.equal(validateQualityRange('', '2026-12-31'), null);
  assert.equal(validateQualityRange('2026-12-31', '2026-12-01'), '起始日期不能晚于截止日期');
  assert.equal(formatAgreementPercent(0.875), '87.50%');
  assert.equal(formatAgreementPercent(0.99), '99.00%');
  assert.equal(formatAgreementPercent(0.5), '50.00%');
  assert.equal(formatAgreementPercent(null), '—');
  assert.equal(formatAgreementPercent(Number.NaN), '—');
  assert.equal(formatCompletionRate(0.75), '75.00%');
  assert.equal(formatCompletionRate(null), '—');
  assert.equal(formatProcessingMinutes(12.5), '12.5 分钟');
  assert.equal(formatProcessingMinutes(null), '—');
  assert.equal(formatStatTime('2026-12-22T12:30:45Z'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime('2026-12-22T20:30:45+08:00'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime('2026-12-22T20:30:45'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime(''), '—');
  assert.equal(formatAnnotatorIds([2, 6]), '#2、#6');
  assert.equal(formatAnnotatorIds([]), '—');
  assert.equal(qualityRowLabel({ docId: 9201 }, { dimension: 'DOC' }), '文书 #9201');
  assert.equal(qualityRowLabel({ docId: null }, { dimension: 'TASK', taskId: 9101 }), '任务 #9101');
  assert.equal(qualityRowLabel({ annotatorIds: [2, 6] }, { dimension: 'ANNOTATOR' }), '标注员 #2、#6');
  assert.equal(qualityRowLabel({}, {}), '—');
  assert.equal(formatConsistency(true), '是');
  assert.equal(formatConsistency(false), '否');
  assert.equal(formatConsistency(undefined), '—');
  assert.equal(formatConflictDistribution({ SF: 2, GF: 1 }), 'SF 2、GF 1');
  assert.equal(formatConflictDistribution({}), '—');
  assert.equal(formatConflictDistribution(null), '—');
  assert.equal(formatAdoptionRate(0.75), '75.00%');
  assert.equal(formatAdoptionRate(null), '—');
});

test('质量统计 API：透传筛选条件，返回统计时点与可比性结果', async () => {
  setAdminSession();
  const stats = await getQualityStats({
    taskId: 9101,
    from: '2026-12-01',
    to: '2026-12-31',
    dimension: 'DOC',
  });
  assert.equal(stats.dimension, 'DOC');
  assert.equal(stats.taskId, 9101);
  assert.equal(stats.from, '2026-12-01');
  assert.equal(stats.to, '2026-12-31');
  assert.equal(stats.computedAt, '2026-12-22T12:30:45Z');
  assert.equal(stats.items?.length, 2);
  assert.equal(stats.items?.[0]?.comparable, true);
  assert.equal(stats.items?.[0]?.propositionAgreement, 0.875);
  assert.equal(stats.items?.[1]?.comparable, false);
  assert.equal(stats.items?.[1]?.propositionAgreement, 0.9);
  assert.equal(formatAgreementPercent(stats.items?.[1]?.propositionAgreement), '90.00%');
  assert.equal(stats.reportId, 501);
  assert.equal(stats.comparableThreshold, 5);
  assert.equal(stats.annotatorId, null);
  assert.equal(stats.items?.[0]?.adjudicationCompletionRate, 0.75);
  assert.equal(stats.items?.[0]?.averageProcessingMinutes, 12.5);
  assert.equal(formatStatTime(stats.computedAt), '2026-12-22 20:30:45');
  assert.equal(stats.frozenDocCount, 2);
  assert.equal(stats.completelyConsistentDocCount, 1);
  assert.equal(stats.items?.[0]?.submittedVersionCount, 4);
  assert.equal(stats.items?.[0]?.completelyConsistent, false);
  assert.equal(stats.items?.[0]?.adjudicationStatus, 'FROZEN');
  assert.deepEqual(stats.items?.[0]?.conflictByLabel, { SF: 2 });
  assert.deepEqual(stats.items?.[0]?.conflictByRelationType, { S: 1 });
  assert.equal(formatConflictDistribution(stats.items?.[0]?.conflictByLabel), 'SF 2');
  assert.equal(stats.items?.[1]?.completelyConsistent, true);

  const annotatorStats = await getQualityStats({ dimension: 'ANNOTATOR' });
  assert.equal(annotatorStats.dimension, 'ANNOTATOR');
  assert.equal(annotatorStats.taskId, null);
  assert.deepEqual(annotatorStats.items?.[0]?.annotatorIds, [2]);
  assert.equal(annotatorStats.items?.[0]?.annotationCount, 8);
  assert.equal(annotatorStats.items?.[0]?.adoptedCount, 6);
  assert.equal(annotatorStats.items?.[0]?.adoptionRate, 0.75);
  assert.equal(formatAdoptionRate(annotatorStats.items?.[0]?.adoptionRate), '75.00%');

  await assert.rejects(
    getQualityStats({ dimension: 'BAD' as never }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );
  setSession('TEACHER', 'teacher', 4, 'T');
  await assert.rejects(
    getQualityStats({}),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
});


test('导出批量表单校验：任务批量、统计报表范围与请求体构建', () => {
  assert.equal(validateExportBatchForm({ scope: 'TASK', taskId: null, formats: ['JSON'] }), '请先选择任务');
  assert.equal(validateExportBatchForm({ scope: 'TASK', taskId: 9101, formats: [] }), '至少选择一种导出格式');
  assert.equal(
    validateExportBatchForm({ scope: 'STAT', taskId: null, formats: ['SVG'] }),
    '统计报表仅支持 XLSX、JSON、ZIP 格式',
  );
  assert.equal(
    validateExportBatchForm({ scope: 'STAT', taskId: null, formats: ['XLSX'], from: '2026-12-31', to: '2026-12-01' }),
    '起始日期不能晚于截止日期',
  );
  assert.equal(
    validateExportBatchForm({ scope: 'TASK', taskId: 9101, formats: ['JSON'], fileName: 'a/b.json' }),
    '文件名不能包含路径分隔符或控制字符',
  );
  assert.equal(
    validateExportBatchForm({ scope: 'TASK', taskId: 9101, formats: ['JSON'], guideVersion: 'v'.repeat(33) }),
    '指南版本不能超过 32 个字符',
  );
  assert.equal(
    validateExportBatchForm({
      scope: 'STAT',
      taskId: null,
      formats: ['XLSX', 'JSON'],
      from: '2026-12-01',
      to: '2026-12-31',
      dimension: 'DOC',
      annotatorId: 6,
    }),
    null,
  );
  assert.deepEqual(
    buildExportBatchPayload({
      scope: 'TASK',
      taskId: 9101,
      formats: ['ZIP'],
      fileName: '  批量  ',
      guideVersion: ' GUIDE-2026.1 ',
      includeRelationDiagram: false,
    }),
    {
      formats: ['ZIP'],
      scope: 'TASK',
      taskId: 9101,
      includeRelationDiagram: false,
      fileName: '批量',
      guideVersion: 'GUIDE-2026.1',
    },
  );
  assert.deepEqual(
    buildExportBatchPayload({
      scope: 'STAT',
      taskId: 9101,
      formats: ['XLSX'],
      reportId: 501,
      from: '2026-12-01',
      dimension: 'DOC',
    }),
    { formats: ['XLSX'], scope: 'STAT', reportId: 501 },
  );
  assert.deepEqual(
    buildExportBatchPayload({
      scope: 'STAT',
      taskId: 9101,
      formats: ['XLSX', 'JSON'],
      from: '2026-12-01',
      to: '2026-12-31',
      dimension: 'ANNOTATOR',
      annotatorId: 6,
      fileName: '统计',
      includeRelationDiagram: true,
    }),
    {
      formats: ['XLSX', 'JSON'],
      scope: 'STAT',
      taskId: 9101,
      from: '2026-12-01',
      to: '2026-12-31',
      dimension: 'ANNOTATOR',
      annotatorId: 6,
      fileName: '统计',
    },
  );
});

test('导出范围统计 API：单文书、任务批量与参数校验', async () => {
  setAdminSession();
  const doc = await getExportScopeSummary({ docId: 9201 });
  assert.deepEqual(doc, {
    docId: 9201,
    taskId: 9101,
    docCount: 1,
    propositionCount: 2,
    relationCount: 1,
    totalCount: 3,
    guideVersion: 'GUIDE-2026.1',
  });
  const task = await getExportScopeSummary({ taskId: 9101 });
  assert.equal(task.docId, null);
  assert.equal(task.docCount, 2);
  assert.equal(task.propositionCount, 4);
  assert.equal(task.relationCount, 2);
  assert.equal(task.totalCount, 6);
  await assert.rejects(
    getExportScopeSummary({}),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );
  await assert.rejects(
    getExportScopeSummary({ docId: 9201, taskId: 9101 }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );
  await assert.rejects(
    getExportScopeSummary({ docId: 9999 }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 2004,
  );
  await assert.rejects(
    getExportScopeSummary({ taskId: 9999 }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 2001,
  );
});

test('导出批量与统计报表 API/store：范围字段、历史报表编号、分片记录与分片下载', async () => {
  setAdminSession();
  const batch = await createExportBatch({ scope: 'TASK', taskId: 9101, formats: ['ZIP'] });
  assert.equal(batch.exportId, 9301);
  assert.equal(batch.taskId, 9101);
  assert.equal(batch.scope, 'TASK');
  assert.equal(batch.status, 'PENDING');
  assert.equal(batch.docId, undefined);
  await getExport(9301);
  await getExport(9301);
  const done = await getExport(9301);
  assert.equal(done.status, 'DONE');
  assert.equal(done.scope, 'TASK');
  assert.equal(done.taskId, 9101);
  assert.equal(done.docId, null);
  assert.match(done.fileUrl ?? '', /\/api\/v1\/exports\/9301\/file$/);
  await assert.rejects(
    createExportBatch({ scope: 'TASK', taskId: 9102, formats: ['JSON'] }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 4002,
  );
  await assert.rejects(
    createExportBatch({ scope: 'STAT', formats: ['SVG'] }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 9002,
  );
  const stats = await getQualityStats({ dimension: 'DOC' });
  assert.equal(stats.reportId, 501);
  const statExport = await createExportBatch({ scope: 'STAT', reportId: 501, formats: ['XLSX'] });
  assert.equal(statExport.scope, 'STAT');
  assert.equal(statExport.status, 'PENDING');
  await getExport(9302);
  await getExport(9302);
  const statDone = await getExport(9302);
  assert.equal(statDone.status, 'DONE');
  assert.match(statDone.fileName ?? '', /\.xlsx$/);
  await assert.rejects(
    createExportBatch({ scope: 'STAT', reportId: 9999, formats: ['XLSX'] }),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );

  server.use(
    http.post('/api/v1/exports/batch', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9399,
          taskId: 9101,
          scope: 'TASK',
          status: 'DONE',
          formats: ['ZIP'],
          fileName: 'big.zip',
        },
      }),
    ),
    http.get('/api/v1/exports/9399', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9399,
          taskId: 9101,
          scope: 'TASK',
          status: 'DONE',
          formats: ['ZIP'],
          fileName: 'big.zip',
          fileUrl: null,
          parts: [
            { partNo: 1, fileName: 'big-01.zip', fileSize: 100, sha256: 'a'.repeat(64), fileUrl: '/api/v1/exports/9399/parts/1' },
            { partNo: 2, fileName: 'big-02.zip', fileSize: 80, sha256: 'b'.repeat(64), fileUrl: '/api/v1/exports/9399/parts/2' },
          ],
        },
      }),
    ),
  );
  const store = useAdminExportStore();
  const payload: ExportBatchPayload = { scope: 'TASK', taskId: 9101, formats: ['ZIP'] };
  const record = await store.submitBatch(payload);
  assert.equal(record?.status, 'DONE');
  assert.equal(store.current?.parts?.length, 2);
  assert.equal(store.current?.parts?.[1]?.fileUrl, '/api/v1/exports/9399/parts/2');
  assert.equal(store.creating, false);
  assert.equal(store.polling, false);
  assert.equal(store.error, '');

  storage.clear();
  await assert.rejects(
    downloadFile('/api/v1/exports/9399/parts/1'),
    (err: unknown) => err instanceof ApiError && err.status === 401 && err.code === 1001,
  );
  setAdminSession();
  await assert.rejects(
    downloadFile('/api/v1/exports/9302/parts/1'),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );
});

test('质量统计归档与历史报表：每次查询归档、标注员过滤、报表回读与权限', async () => {
  setAdminSession();
  const first = await getQualityStats({ dimension: 'ANNOTATOR', annotatorId: 6 });
  assert.equal(first.reportId, 501);
  assert.equal(first.annotatorId, 6);
  assert.equal(first.comparableThreshold, 5);
  assert.equal(first.items?.length, 1);
  assert.deepEqual(first.items?.[0]?.annotatorIds, [6]);
  assert.equal(first.items?.[0]?.adjudicationCompletionRate, 1);
  assert.equal(first.items?.[0]?.averageProcessingMinutes, 10);
  const second = await getQualityStats({ dimension: 'TASK', from: '2026-12-01', to: '2026-12-31' });
  assert.equal(second.reportId, 502);
  assert.equal(second.from, '2026-12-01');
  const list = await listQualityReports({ page: 1, size: 10 });
  assert.equal(list.total, 2);
  assert.equal(list.items[0]?.reportId, 502);
  assert.equal(list.items[1]?.reportId, 501);
  assert.equal(list.items[1]?.annotatorId, 6);
  const filtered = await listQualityReports({ dimension: 'ANNOTATOR', annotatorId: 6 });
  assert.equal(filtered.total, 1);
  assert.equal(filtered.items[0]?.reportId, 501);
  const reread = await getQualityReport(501);
  assert.equal(reread.reportId, 501);
  assert.equal(reread.dimension, 'ANNOTATOR');
  assert.equal(reread.annotatorId, 6);
  assert.equal(reread.items?.length, 1);
  await assert.rejects(
    getQualityReport(999),
    (err: unknown) => err instanceof ApiError && err.status === 404 && err.code === 9003,
  );
  setSession('TEACHER', 'teacher', 4, 'T');
  await assert.rejects(
    listQualityReports({}),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
});

test('单篇文书冻结即可导出：ACTIVE 任务下已冻结文书可导出，任务批量仅含已冻结文书', async () => {
  setAdminSession();
  const allTasks = await listTasks({ page: 1, size: 100 });
  assert.ok(allTasks.items.some((task) => task.taskId === 9103 && task.status === 'ACTIVE'));

  const frozenDocs = await listDocuments(9103, { page: 1, size: 10 });
  assert.equal(frozenDocs.items.length, 1);
  const frozenDoc = frozenDocs.items[0];
  assert.equal(frozenDoc.docId, 9204);
  assert.equal(frozenDoc.frozen, true);
  assert.equal(frozenDoc.frozenAt, '2026-12-21T10:00:00');
  assert.equal(isDocumentFrozen(frozenDoc), true);
  assert.equal(canExportTaskBatch(frozenDocs.items), true);

  const activeDocs = await listDocuments(9102, { page: 1, size: 10 });
  assert.equal(activeDocs.items[0]?.docId, 9203);
  assert.equal(activeDocs.items[0]?.frozen, false);
  assert.equal(activeDocs.items[0]?.frozenAt, null);
  assert.equal(isDocumentFrozen(activeDocs.items[0]), false);
  assert.equal(canExportTaskBatch(activeDocs.items), false);
  assert.equal(canExportTaskBatch([]), false);

  await assert.rejects(
    getExportScopeSummary({ docId: 9203 }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 4002,
  );

  const created = await createExport(9204, { formats: ['JSON'] });
  assert.equal(created.status, 'PENDING');
  await getExport(created.exportId);
  const done = await getExport(created.exportId);
  assert.equal(done.status, 'DONE');
  assert.equal(done.docId, 9204);
  assert.equal(done.taskId, 9103);

  const batch = await createExportBatch({ scope: 'TASK', taskId: 9103, formats: ['ZIP'] });
  assert.equal(batch.scope, 'TASK');
  assert.equal(batch.taskId, 9103);
  await getExport(batch.exportId);
  const batchDone = await getExport(batch.exportId);
  assert.equal(batchDone.status, 'DONE');

  await assert.rejects(
    createExportBatch({ scope: 'TASK', taskId: 9102, formats: ['JSON'] }),
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 4002,
  );
});
