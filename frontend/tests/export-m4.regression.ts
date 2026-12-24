import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import path from 'node:path';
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
import { createExport, getExport, getExportScopeSummary } from '@/api/admin';
import { ApiError, downloadFile, resolveTrustedExportDownloadUrl } from '@/api/http';
import {
  adjudicationHandlers,
  resetAdjudicationMockState,
} from '@/mocks/adjudicationHandlers';
import {
  annotationHandlers,
  resetAnnotationMockState,
} from '@/mocks/annotationHandlers';
import {
  exportHandlers,
  resetExportMockState,
  setExportMockScenario,
} from '@/mocks/exportHandlers';
import { useAdjudicationStore } from '@/stores/adjudication';
import { useAuthStore } from '@/stores/auth';
import { useDocumentExportStore } from '@/stores/documentExport';
import { formatExportStatusLabel } from '@/utils/exportRules';

const server = setupServer(...annotationHandlers, ...adjudicationHandlers, ...exportHandlers);

function setAdjudicatorSession(): void {
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.adjudicator.ADJUDICATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ADJUDICATOR',
      user: {
        userId: 3,
        loginName: 'adjudicator',
        displayName: '裁定者',
        userType: 'J',
        roles: ['ADJUDICATOR'],
      },
    }),
  );
}

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

async function waitUntil(predicate: () => boolean, timeoutMs = 3000): Promise<void> {
  const start = Date.now();
  while (!predicate()) {
    if (Date.now() - start > timeoutMs) {
      throw new Error('等待条件超时');
    }
    await new Promise((r) => setTimeout(r, 15));
  }
}

async function freezeDoc104(): Promise<void> {
  const adjStore = useAdjudicationStore();
  await adjStore.loadWorkspace(104, { round: 2 });
  assert.equal(await adjStore.freezeCurrentDocument({ comment: '导出前冻结' }), true);
  assert.equal(adjStore.isFrozen, true);
}

test.before(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

test.after(() => {
  server.close();
});

test.beforeEach(() => {
  server.resetHandlers();
  storage.clear();
  setAdjudicatorSession();
  resetAnnotationMockState();
  resetAdjudicationMockState();
  resetExportMockState();
  setActivePinia(createPinia());
});

test('UC17-EX01/02/06/08：单文书创建（固定 DOCUMENT）、PENDING/RUNNING 显示导出中（兼容 exportedAt 为空）、轮询至 DONE 并携 Authorization 下载二进制产物', async () => {
  await freezeDoc104();

  const capturedCreateBodies: Array<Record<string, unknown>> = [];
  const observedStatuses: string[] = [];
  const observedDownloadAuths: Array<string | null> = [];
  const observedDownloadUrls: string[] = [];

  server.use(
    http.post('/api/v1/documents/104/exports', async ({ request }) => {
      capturedCreateBodies.push((await request.clone().json()) as Record<string, unknown>);
      return undefined;
    }),
    http.get('/api/v1/exports/:exportId/file', ({ request }) => {
      observedDownloadAuths.push(request.headers.get('Authorization'));
      observedDownloadUrls.push(new URL(request.url).pathname);
      return undefined;
    }),
  );

  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 15, maxPollAttempts: 10 });

  // 1) 六种格式全选（EX-02）+ 自定义文件名与指南版本
  const created = await exportStore.startExport({
    docId: 104,
    isFrozen: true,
    formats: ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP'],
    fileName: '2026_苏01民初104号_全量定稿',
    includeRelationDiagram: true,
    guideVersion: 'v1.2',
  });
  assert.ok(created);
  assert.equal(created.status, 'PENDING');
  assert.equal(created.exportedAt, null);
  assert.match(formatExportStatusLabel(created.status), /导出中/);
  assert.equal(capturedCreateBodies.length, 1);
  assert.equal(capturedCreateBodies[0].scope, 'DOCUMENT');
  assert.deepEqual(capturedCreateBodies[0].formats, ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP']);
  assert.equal(capturedCreateBodies[0].includeRelationDiagram, true);

  // 等待串行轮询推进 PENDING -> RUNNING -> DONE
  await waitUntil(() => {
    const cur = exportStore.records.find((r) => r.exportId === created.exportId);
    if (cur) observedStatuses.push(cur.status);
    return cur?.status === 'DONE';
  });

  const done = exportStore.records.find((r) => r.exportId === created.exportId)!;
  assert.equal(done.status, 'DONE');
  assert.equal(exportStore.hasActivePolling, false);
  assert.ok(done.fileUrl && done.fileUrl.startsWith('/api/v1/exports/'));
  assert.ok((done.fileSize ?? 0) > 0);
  assert.equal(done.sha256?.length, 64);
  assert.ok(done.exportedAt);
  assert.ok(done.expiresAt);
  assert.equal(exportStore.canDownloadRecord(done), true);

  // 下载二进制产物：携 Authorization，未重复拼接 /api/v1，返回有效二进制 Blob（不走 JSON envelope 解析）
  const artifact = await exportStore.downloadRecord(done.exportId);
  assert.ok(artifact);
  assert.ok(artifact.blob.size > 0);
  assert.equal(observedDownloadAuths.length, 1);
  assert.equal(observedDownloadAuths[0], 'Bearer mock.adjudicator.ADJUDICATOR.1');
  assert.equal(observedDownloadUrls[0], `/api/v1/exports/${done.exportId}/file`);
  assert.equal(observedDownloadUrls[0].includes('/api/v1/api/v1'), false);

  // 手动重查沿用已有 exportId，绝不重复创建新任务
  const createCountBeforeRefresh = capturedCreateBodies.length;
  const refreshed = await exportStore.pollExportOnce(done.exportId, { resumePolling: false });
  assert.equal(refreshed?.exportId, done.exportId);
  assert.equal(capturedCreateBodies.length, createCountBeforeRefresh);

  // 验证 RUNNING 文案亦显示「导出中」，且 exportedAt=null 时正常解析
  assert.match(formatExportStatusLabel('RUNNING'), /导出中/);
  exportStore.stopAllPolling();
});

test('UC17-EX03/04/防重复创建：未冻结拒绝导出、空格式/超长参数拦截、并发点击防重复创建、404/9003 友好降级', async () => {
  const exportStore = useDocumentExportStore();
  let createCalls = 0;

  server.use(
    http.post('/api/v1/documents/104/exports', () => {
      createCalls += 1;
      return undefined;
    }),
  );

  // 1) 未冻结文书：前端拦截不发请求；直调后端返回 409/4002
  assert.equal(
    await exportStore.startExport({ docId: 104, isFrozen: false, formats: ['JSON'] }),
    null,
  );
  assert.equal(exportStore.lastErrorCode, 4002);
  assert.equal(createCalls, 0);
  await assert.rejects(
    () => createExport(104, { formats: ['JSON'], scope: 'DOCUMENT' }),
    (err: unknown) => err instanceof ApiError && err.status === 409 && err.code === 4002,
  );

  // 2) 空格式 / 超长 fileName(>200) / 超长 guideVersion(>32) 本地 9002 拦截
  assert.equal(
    await exportStore.startExport({ docId: 104, isFrozen: true, formats: [] }),
    null,
  );
  assert.equal(exportStore.lastErrorCode, 9002);
  assert.equal(
    await exportStore.startExport({
      docId: 104,
      isFrozen: true,
      formats: ['JSON'],
      fileName: 'a'.repeat(201),
    }),
    null,
  );
  assert.equal(exportStore.lastErrorCode, 9002);
  assert.equal(
    await exportStore.startExport({
      docId: 104,
      isFrozen: true,
      formats: ['JSON'],
      guideVersion: 'v'.repeat(33),
    }),
    null,
  );
  assert.equal(exportStore.lastErrorCode, 9002);
  assert.equal(createCalls, 1);

  // 3) 服务端返回 404/9003（导出服务未开放）-> 友好提示
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({ code: 9003, message: '请求的资源不存在', data: null }, { status: 404 }),
    { once: true }),
  );
  assert.equal(
    await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] }),
    null,
  );
  assert.match(exportStore.serviceUnavailableNotice, /尚未开放/);

  // 4) 并发重复点击创建 -> 仅发出 1 次 POST
  await freezeDoc104();
  const slowCreateGate = deferred<void>();
  let concurrentPostCount = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', async () => {
      concurrentPostCount += 1;
      await slowCreateGate.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9888,
          docId: 104,
          status: 'DONE',
          formats: ['JSON'],
          fileName: 'doc104.json',
          requestedAt: '2026-12-22T12:00:00Z',
        },
      });
    }),
  );

  const p1 = exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  const p2 = exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.equal(await p2, null);
  slowCreateGate.resolve();
  const r1 = await p1;
  assert.equal(r1?.exportId, 9888);
  assert.equal(concurrentPostCount, 1);
  exportStore.stopAllPolling();
});

test('UC17-EX07/08/09：FAILED 展示原因停轮询、404 停轮询、过期与缺 URL 禁下载但保留哈希留痕、非可信源与 401/403/410 下载拦截', async () => {
  await freezeDoc104();
  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 15, maxPollAttempts: 10 });

  // 1) FAILED 场景：自动停止轮询并展示 failureReason
  setExportMockScenario('FAILED');
  const failedTask = await exportStore.startExport({
    docId: 104,
    isFrozen: true,
    formats: ['PNG'],
  });
  assert.ok(failedTask);
  await waitUntil(
    () => exportStore.records.find((r) => r.exportId === failedTask.exportId)?.status === 'FAILED',
  );
  const failedRec = exportStore.records.find((r) => r.exportId === failedTask.exportId)!;
  assert.equal(exportStore.hasActivePolling, false);
  assert.ok(failedRec.failureReason && failedRec.failureReason.length > 0);
  assert.equal(exportStore.canDownloadRecord(failedRec), false);

  // 2) EXPIRED 场景：保留只读留痕与 SHA-256，禁止发起下载（0 次 GET download）
  let expiredDownloadHits = 0;
  server.use(
    http.get('/api/v1/exports/:exportId/file', () => {
      expiredDownloadHits += 1;
      return HttpResponse.json({ code: 4002, message: '已过期', data: null }, { status: 410 });
    }),
  );
  setExportMockScenario('EXPIRED');
  const expiredTask = await exportStore.startExport({
    docId: 104,
    isFrozen: true,
    formats: ['JSON'],
  });
  assert.ok(expiredTask);
  await waitUntil(
    () => exportStore.records.find((r) => r.exportId === expiredTask.exportId)?.status === 'DONE',
  );
  const expiredRec = exportStore.records.find((r) => r.exportId === expiredTask.exportId)!;
  assert.equal(expiredRec.sha256?.length, 64);
  assert.equal(exportStore.isRecordExpired(expiredRec), true);
  assert.equal(exportStore.canDownloadRecord(expiredRec), false);
  assert.equal(await exportStore.downloadRecord(expiredRec.exportId), null);
  assert.equal(expiredDownloadHits, 0);

  // 3) DONE 但缺 fileUrl -> 禁下载
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9701, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'no-url.json', requestedAt: '2026-12-22T12:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/9701', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9701, docId: 104, status: 'DONE', formats: ['JSON'], fileName: 'no-url.json', fileUrl: null, fileSize: 120, sha256: 'd'.repeat(64), exportedAt: '2026-12-22T12:00:05Z', expiresAt: null },
      }),
    ),
  );
  const noUrlTask = await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.ok(noUrlTask);
  await waitUntil(
    () => exportStore.records.find((r) => r.exportId === 9701)?.status === 'DONE',
  );
  assert.equal(exportStore.canDownloadRecord(exportStore.records.find((r) => r.exportId === 9701)!), false);
  assert.equal(await exportStore.downloadRecord(9701), null);
  assert.match(exportStore.records.find((r) => r.exportId === 9701)?.downloadError ?? '', /缺少有效下载地址/);

  // 4) 不可信第三方源与非法协议下载地址 -> 拒绝携带 Authorization 发起请求
  assert.throws(
    () => resolveTrustedExportDownloadUrl('https://evil.example.com/api/v1/exports/1/download'),
    (err: unknown) => err instanceof ApiError && /可信 API 来源/.test(err.message),
  );
  assert.throws(
    () => resolveTrustedExportDownloadUrl('javascript:alert(1)'),
    (err: unknown) => err instanceof ApiError,
  );
  assert.throws(
    () => resolveTrustedExportDownloadUrl('//evil.example.com/file.zip'),
    (err: unknown) => err instanceof ApiError,
  );
  assert.equal(
    resolveTrustedExportDownloadUrl('/api/v1/exports/99/download?sig=abc'),
    'http://localhost/api/v1/exports/99/download?sig=abc',
  );

  // 5) 下载阶段 401 / 403 / 410 与网络失败
  server.use(
    http.get('/api/v1/exports/9702/download', () =>
      HttpResponse.json({ code: 1001, message: '登录已过期', data: null }, { status: 401 }),
    ),
    http.get('/api/v1/exports/9703/download', () =>
      HttpResponse.json({ code: 1002, message: '无权下载', data: null }, { status: 403 }),
    ),
    http.get('/api/v1/exports/9704/download', () =>
      HttpResponse.json({ code: 4002, message: '文件已被清理', data: null }, { status: 410 }),
    ),
    http.get('/api/v1/exports/9705/download', () => HttpResponse.error()),
  );
  await assert.rejects(
    () => downloadFile('/api/v1/exports/9702/download', 'a.json'),
    (err: unknown) => err instanceof ApiError && err.status === 401 && err.code === 1001,
  );
  await assert.rejects(
    () => downloadFile('/api/v1/exports/9703/download', 'a.json'),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
  await assert.rejects(
    () => downloadFile('/api/v1/exports/9704/download', 'a.json'),
    (err: unknown) => err instanceof ApiError && err.status === 410,
  );
  await assert.rejects(() => downloadFile('/api/v1/exports/9705/download', 'a.json'));

  // 6) 轮询遇 404（EX-09 exportId 不存在）立刻停止轮询，不再继续发请求
  let poll404Hits = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9999, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'ghost.json', requestedAt: '2026-12-22T12:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/9999', () => {
      poll404Hits += 1;
      return HttpResponse.json({ code: 9003, message: '导出记录不存在', data: null }, { status: 404 });
    }),
  );
  const ghost = await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.ok(ghost);
  await waitUntil(() => poll404Hits >= 1 && !exportStore.hasActivePolling);
  await new Promise((r) => setTimeout(r, 60));
  assert.equal(poll404Hits, 1);
  assert.match(exportStore.records.find((r) => r.exportId === 9999)?.pollNotice ?? '', /不存在/);
});

test('UC17-离页与切换文书停轮询：卸载/切文书立刻取消定时器并丢弃在途迟到响应，绝不继续轮询或污染新文书', async () => {
  await freezeDoc104();
  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 25, maxPollAttempts: 20 });

  const inFlightPoll = deferred<void>();
  let pollHits = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9601, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'leave-test.json', requestedAt: '2026-12-22T12:00:00Z' },
      }),
    ),
    http.get('/api/v1/exports/9601', async () => {
      pollHits += 1;
      if (pollHits === 1) {
        await inFlightPoll.promise;
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9601,
          docId: 104,
          status: 'RUNNING',
          formats: ['JSON'],
          fileName: 'leave-test.json',
          fileUrl: null,
          fileSize: null,
          sha256: null,
          failureReason: null,
          exportedAt: null,
          expiresAt: null,
        },
      });
    }),
  );

  // 1) 创建后等待第一次轮询发出并阻塞在途，然后模拟离开页面（stopAllPolling）
  const task = await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.ok(task);
  assert.equal(exportStore.hasActivePolling, true);
  await waitUntil(() => pollHits === 1);

  exportStore.stopAllPolling();
  assert.equal(exportStore.hasActivePolling, false);
  // 释放在途旧响应 -> 不得回写新状态，也不得再排程下一次轮询
  inFlightPoll.resolve();
  await new Promise((r) => setTimeout(r, 90));
  assert.equal(pollHits, 1);
  assert.equal(exportStore.hasActivePolling, false);
  assert.equal(exportStore.records.find((r) => r.exportId === 9601)?.status, 'PENDING');

  // 2) 切换文书（resetForDocument(205)）：彻底清理旧文书定时器和记录，迟到回包不得污染文书 205
  const inFlightSwitch = deferred<void>();
  let switchPollHits = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 9602, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'switch-test.json', requestedAt: '2026-12-22T12:00:00Z' },
      }),
    ),
    http.get('/api/v1/exports/9602', async () => {
      switchPollHits += 1;
      await inFlightSwitch.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 9602,
          docId: 104,
          status: 'DONE',
          formats: ['JSON'],
          fileName: 'switch-test.json',
          fileUrl: '/api/v1/exports/9602/download',
          fileSize: 512,
          sha256: 'e'.repeat(64),
          failureReason: null,
          exportedAt: '2026-12-22T12:01:00Z',
          expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
        },
      });
    }),
  );

  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => switchPollHits === 1);

  exportStore.resetForDocument(205);
  assert.equal(exportStore.activeDocId, 205);
  assert.deepEqual(exportStore.records, []);
  assert.equal(exportStore.hasActivePolling, false);

  inFlightSwitch.resolve();
  await new Promise((r) => setTimeout(r, 90));
  assert.equal(switchPollHits, 1);
  assert.equal(exportStore.activeDocId, 205);
  assert.deepEqual(exportStore.records, []);
  assert.equal(exportStore.hasActivePolling, false);
});

test('UC17-复审2：并发轮询防终态倒退（DONE/FAILED/404）、离页迟到组合、标识不匹配/未知状态停查与危险文件名拦截', async () => {
  await freezeDoc104();
  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 20, maxPollAttempts: 20 });

  // 1) 复审原例：任务 71 首次自动 GET 延迟返回 RUNNING，手动刷新 GET #2 先返回 DONE，释放 GET #1 不得倒退状态或触发 GET #3
  const autoPollGateDone = deferred<void>();
  let get71Count = 0;
  const doneSha = 'a'.repeat(64);
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 71, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task71.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/71', async () => {
      get71Count += 1;
      const callNo = get71Count;
      if (callNo === 1) {
        await autoPollGateDone.promise;
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            exportId: 71,
            docId: 104,
            status: 'RUNNING',
            formats: ['JSON'],
            fileName: 'task71.json',
            fileUrl: null,
            fileSize: null,
            sha256: null,
            failureReason: null,
            exportedAt: null,
            expiresAt: null,
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 71,
          docId: 104,
          status: 'DONE',
          formats: ['JSON'],
          fileName: 'task71.json',
          fileUrl: '/api/v1/exports/71/download',
          fileSize: 1024,
          sha256: doneSha,
          failureReason: null,
          exportedAt: '2026-12-22T18:00:05Z',
          expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
        },
      });
    }),
  );

  const t71 = await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.equal(t71?.exportId, 71);
  await waitUntil(() => get71Count === 1);

  const manualDone = await exportStore.pollExportOnce(71, { resumePolling: true });
  assert.equal(manualDone?.status, 'DONE');
  assert.equal(get71Count, 2);

  // 释放早发晚到的 RUNNING -> 严禁倒退回 RUNNING、严禁清空 SHA-256、严禁发出第 3 次 GET
  autoPollGateDone.resolve();
  await new Promise((r) => setTimeout(r, 80));
  const rec71 = exportStore.records.find((r) => r.exportId === 71)!;
  assert.equal(rec71.status, 'DONE');
  assert.equal(rec71.sha256, doneSha);
  assert.equal(exportStore.hasActivePolling, false);
  assert.equal(get71Count, 2);

  // 2) 同理保护 FAILED 与 404 停止条件不被早发 RUNNING 倒退覆盖
  const autoPollGateFail = deferred<void>();
  let get72Count = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 72, docId: 104, status: 'PENDING', formats: ['PNG'], fileName: 'task72.png', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/72', async () => {
      get72Count += 1;
      if (get72Count === 1) {
        await autoPollGateFail.promise;
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: { exportId: 72, docId: 104, status: 'RUNNING', formats: ['PNG'], fileName: 'task72.png', fileUrl: null, fileSize: null, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 72, docId: 104, status: 'FAILED', formats: ['PNG'], fileName: 'task72.png', fileUrl: null, fileSize: null, sha256: null, failureReason: '图示渲染失败', exportedAt: null, expiresAt: null },
      });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['PNG'] });
  await waitUntil(() => get72Count === 1);
  await exportStore.pollExportOnce(72, { resumePolling: true });
  autoPollGateFail.resolve();
  await new Promise((r) => setTimeout(r, 80));
  const rec72 = exportStore.records.find((r) => r.exportId === 72)!;
  assert.equal(rec72.status, 'FAILED');
  assert.equal(rec72.failureReason, '图示渲染失败');
  assert.equal(exportStore.hasActivePolling, false);
  assert.equal(get72Count, 2);

  const autoPollGate404 = deferred<void>();
  let get73Count = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 73, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task73.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/73', async () => {
      get73Count += 1;
      if (get73Count === 1) {
        await autoPollGate404.promise;
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: { exportId: 73, docId: 104, status: 'RUNNING', formats: ['JSON'], fileName: 'task73.json', fileUrl: null, fileSize: null, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
        });
      }
      return HttpResponse.json({ code: 9003, message: '导出记录不存在', data: null }, { status: 404 });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => get73Count === 1);
  await exportStore.pollExportOnce(73, { resumePolling: true });
  autoPollGate404.resolve();
  await new Promise((r) => setTimeout(r, 80));
  const rec73 = exportStore.records.find((r) => r.exportId === 73)!;
  assert.equal(rec73.pollStoppedFatal, true);
  assert.match(rec73.pollNotice ?? '', /不存在/);
  assert.equal(exportStore.hasActivePolling, false);
  assert.equal(get73Count, 2);

  // 3) 乱序 + 离页组合：自动轮询和手动刷新双在途时离开页面，两者迟到均被丢弃且零后续请求
  const leaveGate1 = deferred<void>();
  const leaveGate2 = deferred<void>();
  let get74Count = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 74, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task74.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/74', async () => {
      get74Count += 1;
      if (get74Count === 1) {
        await leaveGate1.promise;
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: { exportId: 74, docId: 104, status: 'RUNNING', formats: ['JSON'], fileName: 'task74.json', fileUrl: null, fileSize: null, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
        });
      }
      await leaveGate2.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 74, docId: 104, status: 'DONE', formats: ['JSON'], fileName: 'task74.json', fileUrl: '/api/v1/exports/74/download', fileSize: 100, sha256: 'b'.repeat(64), failureReason: null, exportedAt: '2026-12-22T18:00:09Z', expiresAt: null },
      });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => get74Count === 1);
  const manualPending = exportStore.pollExportOnce(74, { resumePolling: true });
  await waitUntil(() => get74Count === 2);
  exportStore.stopAllPolling();
  leaveGate2.resolve();
  leaveGate1.resolve();
  assert.equal(await manualPending, null);
  await new Promise((r) => setTimeout(r, 80));
  assert.equal(exportStore.records.find((r) => r.exportId === 74)?.status, 'PENDING');
  assert.equal(exportStore.hasActivePolling, false);
  assert.equal(get74Count, 2);

  // 4) 返回 exportId / docId 不匹配与未知状态（CANCELLED）：立即停查并报错，禁下载
  let get75Count = 0;
  let get76Count = 0;
  let get77Count = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 75, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task75.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/75', () => {
      get75Count += 1;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 999, docId: 104, status: 'RUNNING', formats: ['JSON'], fileName: 'wrong-id.json', fileUrl: null, fileSize: null, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
      });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => get75Count >= 1 && !exportStore.hasActivePolling);
  await new Promise((r) => setTimeout(r, 60));
  assert.equal(get75Count, 1);
  assert.equal(exportStore.records.find((r) => r.exportId === 75)?.pollStoppedFatal, true);
  assert.match(exportStore.records.find((r) => r.exportId === 75)?.pollNotice ?? '', /标识不匹配/);

  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 76, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task76.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/76', () => {
      get76Count += 1;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 76, docId: 888, status: 'RUNNING', formats: ['JSON'], fileName: 'wrong-doc.json', fileUrl: null, fileSize: null, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
      });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => get76Count >= 1 && !exportStore.hasActivePolling);
  await new Promise((r) => setTimeout(r, 60));
  assert.equal(get76Count, 1);
  assert.equal(exportStore.records.find((r) => r.exportId === 76)?.pollStoppedFatal, true);

  server.use(
    http.post('/api/v1/documents/104/exports', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 77, docId: 104, status: 'PENDING', formats: ['JSON'], fileName: 'task77.json', requestedAt: '2026-12-22T18:00:00Z' },
      }),
    { once: true }),
    http.get('/api/v1/exports/77', () => {
      get77Count += 1;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exportId: 77, docId: 104, status: 'CANCELLED', formats: ['JSON'], fileName: 'unknown-status.json', fileUrl: '/api/v1/exports/77/download', fileSize: 10, sha256: null, failureReason: null, exportedAt: null, expiresAt: null },
      });
    }),
  );
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  await waitUntil(() => get77Count >= 1 && !exportStore.hasActivePolling);
  await new Promise((r) => setTimeout(r, 60));
  assert.equal(get77Count, 1);
  const rec77 = exportStore.records.find((r) => r.exportId === 77)!;
  assert.equal(rec77.unknownStatus, 'CANCELLED');
  assert.equal(rec77.pollStoppedFatal, true);
  assert.equal(exportStore.canDownloadRecord(rec77), false);
  assert.match(rec77.pollNotice ?? '', /未定义的导出状态/);

  // 5) 危险文件名（路径分隔符、..、控制字符）在本地即以 9002 拦截
  for (const badName of ['../etc/passwd', 'a/b.json', 'a\\b.json', 'bad\u0007name', 'line\nbreak']) {
    assert.equal(
      await exportStore.startExport({
        docId: 104,
        isFrozen: true,
        formats: ['JSON'],
        fileName: badName,
      }),
      null,
    );
    assert.equal(exportStore.lastErrorCode, 9002);
  }
});

test('UC17-复审3：同账号同文书核验保留记录与恢复未完成轮询、重导保留原自定义文件名、切文书/撤权/换号即时清空', async () => {
  await freezeDoc104();
  const authStore = useAuthStore();
  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 15, maxPollAttempts: 20 });

  let createCalls = 0;
  let poll82Count = 0;
  server.use(
    http.post('/api/v1/documents/104/exports', async ({ request }) => {
      createCalls += 1;
      const body = (await request.json()) as { fileName?: string };
      if (createCalls === 1) {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            exportId: 81,
            docId: 104,
            status: 'PENDING',
            formats: ['JSON'],
            fileName: `${body.fileName ?? 'auto'}.json`,
            requestedAt: '2026-12-22T18:10:00Z',
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 82,
          docId: 104,
          status: 'PENDING',
          formats: ['XLSX'],
          fileName: 'server-auto-82.xlsx',
          requestedAt: '2026-12-22T18:10:01Z',
        },
      });
    }),
    http.get('/api/v1/exports/81', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 81,
          docId: 104,
          status: 'DONE',
          formats: ['JSON'],
          fileName: '首次自定义名_104.json',
          fileUrl: '/api/v1/exports/81/download',
          fileSize: 2048,
          sha256: 'c'.repeat(64),
          failureReason: null,
          exportedAt: '2026-12-22T18:10:02Z',
          expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
        },
      }),
    ),
    http.get('/api/v1/exports/82', () => {
      poll82Count += 1;
      const status = poll82Count >= 2 ? 'DONE' : 'RUNNING';
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exportId: 82,
          docId: 104,
          status,
          formats: ['XLSX'],
          fileName: 'server-auto-82.xlsx',
          fileUrl: status === 'DONE' ? '/api/v1/exports/82/download' : null,
          fileSize: status === 'DONE' ? 4096 : null,
          sha256: status === 'DONE' ? 'f'.repeat(64) : null,
          failureReason: null,
          exportedAt: status === 'DONE' ? '2026-12-22T18:10:05Z' : null,
          expiresAt: status === 'DONE' ? new Date(Date.now() + 3600 * 1000).toISOString() : null,
        },
      });
    }),
  );

  // 1) 创建带自定义文件名的任务 81 并完成，再创建无自定义文件名的任务 82（留空）
  const rec81Created = await exportStore.startExport({
    docId: 104,
    isFrozen: true,
    formats: ['JSON'],
    fileName: '首次自定义名_104',
  });
  assert.equal(rec81Created?.requestedFileName, '首次自定义名_104');
  await waitUntil(() => exportStore.records.find((r) => r.exportId === 81)?.status === 'DONE');

  const rec82Created = await exportStore.startExport({
    docId: 104,
    isFrozen: true,
    formats: ['XLSX'],
    fileName: null,
  });
  assert.equal(rec82Created?.requestedFileName, null);
  await waitUntil(() => poll82Count === 1);

  // 2) 模拟点击「刷新冻结状态」或同文书重绑：先停表再同账号同文书 bindDocument(104)
  //    期望：任务 81 保留 DONE/SHA-256/原自定义文件名，任务 82 恢复轮询直至 DONE，且绝不新建第 3 个导出任务
  exportStore.stopAllPolling();
  assert.equal(exportStore.hasActivePolling, false);

  exportStore.bindDocument(104);
  assert.equal(exportStore.records.length, 2);
  const kept81 = exportStore.records.find((r) => r.exportId === 81)!;
  assert.equal(kept81.status, 'DONE');
  assert.equal(kept81.sha256, 'c'.repeat(64));
  assert.equal(kept81.requestedFileName, '首次自定义名_104');
  assert.equal(exportStore.canDownloadRecord(kept81), true);

  await waitUntil(() => exportStore.records.find((r) => r.exportId === 82)?.status === 'DONE');
  assert.equal(createCalls, 2);
  assert.equal(exportStore.records.find((r) => r.exportId === 82)?.requestedFileName, null);

  // 3) 切换文书（bindDocument(205)）立刻清空记录
  exportStore.bindDocument(205);
  assert.equal(exportStore.activeDocId, 205);
  assert.deepEqual(exportStore.records, []);

  // 4) 退出登录（authStore.logout）同步清空记录并停轮询，后续不再发出任何轮询 GET
  const pollsBeforeLogoutCreate = poll82Count;
  await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'], fileName: 'before-logout' });
  assert.equal(exportStore.records.length, 1);
  authStore.logout();
  assert.deepEqual(exportStore.records, []);
  assert.equal(exportStore.activeDocId, 0);
  assert.equal(exportStore.hasActivePolling, false);
  await new Promise((r) => setTimeout(r, 60));
  assert.equal(poll82Count, pollsBeforeLogoutCreate);
});

test('UC17-角色与跨裁定者隔离：单文书定稿在任务 ACTIVE 时可导出；未分配裁定者与其他角色访问创建/查询/下载均 403；路由仅限 ADJUDICATOR', async () => {
  await freezeDoc104();
  const exportStore = useDocumentExportStore();
  exportStore.configurePolling({ pollIntervalMs: 15, maxPollAttempts: 10 });

  // 1) 任务 1 仍有未定稿文书（任务为 ACTIVE），单文书 #104 已定稿仍可正常导出与下载
  const created = await exportStore.startExport({ docId: 104, isFrozen: true, formats: ['JSON'] });
  assert.ok(created);
  await waitUntil(() => exportStore.records.find((r) => r.exportId === created.exportId)?.status === 'DONE');
  const doneRec = exportStore.records.find((r) => r.exportId === created.exportId)!;
  assert.ok(doneRec.fileUrl);

  // 2) 未被分配文书 #104 的另一名裁定者 adjudicator2：创建、查询记录、下载文件均被 403/1002 拒绝
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.adjudicator2.ADJUDICATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ADJUDICATOR',
      user: { userId: 302, loginName: 'adjudicator2', displayName: '裁定者乙', userType: 'J', roles: ['ADJUDICATOR'] },
    }),
  );
  await assert.rejects(
    () => createExport(104, { formats: ['JSON'], scope: 'DOCUMENT' }),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
  await assert.rejects(
    () => getExport(doneRec.exportId),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );
  await assert.rejects(
    () => downloadFile(doneRec.fileUrl!, doneRec.fileName),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );

  // 3) 非裁定/管理角色（如标注员）尝试创建导出 -> 403/1002
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.annotator.ANNOTATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ANNOTATOR',
      user: { userId: 2, loginName: 'annotator', displayName: '标注员甲', userType: 'N', roles: ['ANNOTATOR'] },
    }),
  );
  await assert.rejects(
    () => createExport(104, { formats: ['JSON'], scope: 'DOCUMENT' }),
    (err: unknown) => err instanceof ApiError && err.status === 403 && err.code === 1002,
  );

  // 4) 路由定义核查：B 裁定侧导出与统计入口仅授权 ADJUDICATOR，不含 ADMIN 与顶层 /quality/stats
  const routerSource = readFileSync(path.resolve(process.cwd(), 'src/router/index.ts'), 'utf8');
  assert.equal(routerSource.includes("path: '/quality/stats'"), false);
  assert.equal(routerSource.includes("path: '/adjudication/statistics'"), true);
  assert.match(routerSource, /path:\s*'\/adjudication\/:docId\/export'[\s\S]*?roles:\s*\['ADJUDICATOR'\]/);
  assert.match(routerSource, /path:\s*'\/adjudication\/statistics'[\s\S]*?roles:\s*\['ADJUDICATOR'\]/);
  exportStore.stopAllPolling();
});

test('UC17 同步导出：先核验单文书范围，立即完成时只读取一次详情，并保留文件或失败原因', async () => {
  const summary = await getExportScopeSummary({ docId: 4105 });
  assert.equal(summary.docCount, 1);
  assert.equal(summary.docId, 4105);
  await assert.rejects(
    createExport(4105, { formats: ['JSON'], guideVersion: 'wrong' }),
    (e: unknown) => e instanceof ApiError && e.code === 9002,
  );
  const store = useDocumentExportStore();
  for (const status of ['DONE', 'FAILED'] as const) {
    const task = { exportId: status === 'DONE' ? 90 : 91, status, docId: 4105, formats: ['JSON'] };
    const url = '/api/v1/exports/' + task.exportId;
    let gets = 0;
    server.use(
      http.post('/api/v1/documents/4105/exports', () => HttpResponse.json({ code: 0, data: task })),
      http.get(url, () => {
        gets++;
        const details = status === 'DONE'
          ? { fileUrl: url + '/file', sha256: 'a'.repeat(64) }
          : { failureReason: '生成失败' };
        return HttpResponse.json({ code: 0, data: { ...task, ...details } });
      }),
    );
    const record = await store.startExport({ docId: 4105, isFrozen: true, formats: ['JSON'] });
    assert.equal(record?.status, status);
    assert.equal(gets, 1);
    if (status === 'DONE') {
      assert.equal(record?.fileUrl, url + '/file');
      assert.equal(record?.sha256, 'a'.repeat(64));
    } else {
      assert.equal(record?.failureReason, '生成失败');
      assert.equal(record?.fileUrl, null);
    }
  }
});

test('UC17 拒绝不属于单文书的创建回包与详情，不能将批量结果绑定到本文书', async () => {
  const store = useDocumentExportStore();
  const options = { docId: 4105, isFrozen: true, formats: ['JSON' as const] };
  const task = { exportId: 97, status: 'DONE', docId: 4105 };
  let gets = 0;
  server.use(
    http.post('/api/v1/documents/4105/exports', () =>
      HttpResponse.json({ code: 0, data: { ...task, scope: 'TASK' } })),
    http.get('/api/v1/exports/97', () => {
      gets++;
      return HttpResponse.json({ code: 0, data: { ...task, scope: 'STAT', fileUrl: '/api/v1/exports/97/file' } });
    }),
  );
  assert.equal(await store.startExport(options), null);
  assert.equal(gets, 0);
  server.use(http.post('/api/v1/documents/4105/exports', () =>
    HttpResponse.json({ code: 0, data: { ...task, scope: 'DOCUMENT' } })));
  await store.startExport(options);
  assert.equal(gets, 1);
  assert.equal(store.records[0].pollStoppedFatal, true);
  assert.equal(store.records[0].fileUrl, null);
});
