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
  getExport,
  getQualityStats,
  type ExportCreatePayload,
  type ExportRecordVO,
} from '@/api/admin';
import { ApiError, downloadFile, resolveApiUrl } from '@/api/http';
import { exportHandlers, resetExportMockState } from '@/mocks/exportHandlers';
import { useAdminExportStore } from '@/stores/adminExports';
import {
  EXPORT_FORMATS,
  ExportPollingCancelledError,
  ExportPollingTimeoutError,
  abortableSleep,
  buildExportPayload,
  exportStatusTone,
  formatFileSize,
  isExportActive,
  isExportTerminal,
  mergeExportRecord,
  pollExportUntilTerminal,
  validateExportForm,
} from '@/utils/adminExports';
import { saveBlobAsFile } from '@/utils/browserDownload';
import {
  formatAdoptionRate,
  formatAgreementPercent,
  formatAnnotatorIds,
  formatConflictDistribution,
  formatConsistency,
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
  assert.equal(validateExportForm({ docId: null, formats: ['JSON'] }), '请先选择已冻结任务下的文书');
  assert.equal(validateExportForm({ docId: 0, formats: ['JSON'] }), '请先选择已冻结任务下的文书');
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
    status: 'PENDING',
    formats: ['JSON'],
    fileName: undefined,
  });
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
    (err: unknown) => err instanceof ApiError && err.status === 400 && err.code === 4002 && err.message === '该文书尚未定稿，不能导出',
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

test('质量统计辅助：日期校验、样本不足不展示百分比、东八区统计时点与行标签', () => {
  assert.equal(validateQualityRange('2026-12-01', '2026-12-31'), null);
  assert.equal(validateQualityRange('', '2026-12-31'), null);
  assert.equal(validateQualityRange('2026-12-31', '2026-12-01'), '起始日期不能晚于截止日期');
  assert.equal(formatAgreementPercent(0.875, true), '87.50%');
  assert.equal(formatAgreementPercent(0.99, false), '样本不足');
  assert.equal(formatAgreementPercent(0.5, undefined), '样本不足');
  assert.equal(formatAgreementPercent(null, true), '—');
  assert.equal(formatAgreementPercent(Number.NaN, true), '—');
  assert.equal(formatStatTime('2026-12-22T12:30:45Z'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime('2026-12-22T20:30:45+08:00'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime('2026-12-22T20:30:45'), '2026-12-22 20:30:45');
  assert.equal(formatStatTime(''), '—');
  assert.equal(formatAnnotatorIds([2, 6]), '#2、#6');
  assert.equal(formatAnnotatorIds([]), '—');
  assert.equal(qualityRowLabel({ docId: 9201 }, { dimension: 'DOC' }), '文书 #9201');
  assert.equal(qualityRowLabel({ docId: null }, { dimension: 'TASK', taskId: 9101 }), '任务 #9101');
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
  assert.equal(formatAgreementPercent(stats.items?.[1]?.propositionAgreement, stats.items?.[1]?.comparable), '样本不足');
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
