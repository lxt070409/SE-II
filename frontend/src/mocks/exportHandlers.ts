import { isMockDocFrozen } from './adjudicationHandlers';
import { assignedTo, adjudicatorStats } from './researchStats';
import { registerExportMockController, type ExportMockScenario } from './exportMockBridge';
import { HttpResponse, delay, http } from 'msw';

/**
 * 管理端 M4 导出中心 / 质量统计 mock（仅浏览器开发与前端回归测试使用）。
 * 契约见 contracts/openapi.yaml 的 export.* 与 quality.* 端点。
 */

export interface MockExportPart {
  partNo: number;
  fileName: string;
  fileSize: number;
  sha256: string;
  fileUrl: string;
}

export interface MockExportRecord {
  scenario?: ExportMockScenario;
  exportId: number;
  docId: number | null;
  taskId: number | null;
  status: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  formats: string[];
  fileName: string;
  scope: string;
  guideVersion: string;
  fileUrl: string | null;
  fileSize: number | null;
  sha256: string | null;
  failureReason: string | null;
  requestedAt: string;
  exportedAt: string | null;
  expiresAt: string | null;
  parts: MockExportPart[];
  pollCount: number;
  fileContent: string;
}

interface MockTask {
  taskId: number;
  taskNo: string | null;
  title: string;
  cause: string;
  description: string | null;
  status: 'DRAFT' | 'ACTIVE' | 'FROZEN' | 'ARCHIVED';
  guideVersion: string;
  documentCount: number;
  confirmedDocumentCount: number;
  annotatorCount: number;
  startAt: string | null;
  endAt: string | null;
  createdAt: string | null;
  publishedAt: string | null;
}

interface MockDocument {
  docId: number;
  taskId: number;
  caseNo: string;
  cause: string | null;
  court: string | null;
  docVersion: string;
  sourceFormat: string;
  rawFileName: string | null;
  extractStatus: 'PENDING' | 'PARSED' | 'CONFIRMED' | 'FAILED';
  charStart: number | null;
  charEnd: number | null;
  extractConfidence: number | null;
  extractMessage: string | null;
  frozen: boolean;
  frozenAt: string | null;
  createdAt: string | null;
}

interface MockQualityReport {
  reportId: number;
  dimension: string;
  taskId: number | null;
  from: string | null;
  to: string | null;
  annotatorId: number | null;
  statTime: string;
  frozenDocCount: number;
  completelyConsistentDocCount: number;
  generatedBy: number | null;
  snapshot: Record<string, unknown>;
}

const ALLOWED_FORMATS = ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP'];
const STAT_FORMATS = ['XLSX', 'JSON', 'ZIP'];

const MOCK_TASKS: MockTask[] = [
  {
    taskId: 9101,
    taskNo: 'TASK-20261220-01',
    title: '买卖合同纠纷标注任务（已冻结示例）',
    cause: '买卖合同纠纷',
    description: '用于演示导出中心与质量统计的已冻结任务',
    status: 'FROZEN',
    guideVersion: 'GUIDE-2026.1',
    documentCount: 2,
    confirmedDocumentCount: 2,
    annotatorCount: 2,
    startAt: '2026-12-01T09:00:00',
    endAt: '2026-12-31T18:00:00',
    createdAt: '2026-12-15T10:00:00',
    publishedAt: '2026-12-16T09:00:00',
  },
  {
    taskId: 9102,
    taskNo: 'TASK-20261220-02',
    title: '借款合同纠纷标注任务（进行中示例）',
    cause: '借款合同纠纷',
    description: '尚未完全冻结，不可导出',
    status: 'ACTIVE',
    guideVersion: 'GUIDE-2026.1',
    documentCount: 1,
    confirmedDocumentCount: 1,
    annotatorCount: 2,
    startAt: '2026-12-18T09:00:00',
    endAt: '2027-01-10T18:00:00',
    createdAt: '2026-12-17T10:00:00',
    publishedAt: '2026-12-18T09:00:00',
  },
  {
    taskId: 9103,
    taskNo: 'TASK-20261220-03',
    title: '买卖合同纠纷标注任务（单篇已冻结示例）',
    cause: '买卖合同纠纷',
    description: '任务尚未全部冻结，但其中一篇文书已定稿冻结，可单篇导出或批量导出已冻结文书',
    status: 'ACTIVE',
    guideVersion: 'GUIDE-2026.1',
    documentCount: 1,
    confirmedDocumentCount: 1,
    annotatorCount: 2,
    startAt: '2026-12-19T09:00:00',
    endAt: '2027-01-15T18:00:00',
    createdAt: '2026-12-18T10:00:00',
    publishedAt: '2026-12-19T09:00:00',
  },
];

const MOCK_DOCUMENTS: MockDocument[] = [
  {
    docId: 9201,
    taskId: 9101,
    caseNo: '(2026)苏01民终1001号',
    cause: '买卖合同纠纷',
    court: '江苏省南京市中级人民法院',
    docVersion: 'V1',
    sourceFormat: 'DOCX',
    rawFileName: '买卖合同纠纷判决书.docx',
    extractStatus: 'CONFIRMED',
    charStart: 0,
    charEnd: 120,
    extractConfidence: 0.95,
    extractMessage: null,
    frozen: true,
    frozenAt: '2026-12-21T09:00:00',
    createdAt: '2026-12-15T10:30:00',
  },
  {
    docId: 9202,
    taskId: 9101,
    caseNo: '(2026)苏01民终1002号',
    cause: '买卖合同纠纷',
    court: '江苏省南京市中级人民法院',
    docVersion: 'V1',
    sourceFormat: 'TXT',
    rawFileName: '买卖合同纠纷判决书2.txt',
    extractStatus: 'CONFIRMED',
    charStart: 0,
    charEnd: 100,
    extractConfidence: 0.92,
    extractMessage: null,
    frozen: true,
    frozenAt: '2026-12-21T09:05:00',
    createdAt: '2026-12-15T10:40:00',
  },
  {
    docId: 9203,
    taskId: 9102,
    caseNo: '(2026)苏01民终2001号',
    cause: '借款合同纠纷',
    court: '江苏省南京市中级人民法院',
    docVersion: 'V1',
    sourceFormat: 'TXT',
    rawFileName: '借款合同纠纷判决书.txt',
    extractStatus: 'CONFIRMED',
    charStart: 0,
    charEnd: 90,
    extractConfidence: 0.9,
    extractMessage: null,
    frozen: false,
    frozenAt: null,
    createdAt: '2026-12-17T10:40:00',
  },
  {
    docId: 9204,
    taskId: 9103,
    caseNo: '(2026)苏01民终3001号',
    cause: '买卖合同纠纷',
    court: '江苏省南京市中级人民法院',
    docVersion: 'V1',
    sourceFormat: 'TXT',
    rawFileName: '买卖合同纠纷判决书3.txt',
    extractStatus: 'CONFIRMED',
    charStart: 0,
    charEnd: 110,
    extractConfidence: 0.93,
    extractMessage: null,
    frozen: true,
    frozenAt: '2026-12-21T10:00:00',
    createdAt: '2026-12-19T09:30:00',
  },
];

const exportsById = new Map<number, MockExportRecord>();
const reportsById = new Map<number, MockQualityReport>();
let nextExportId = 9301;
let nextReportId = 501;
let scenario: ExportMockScenario = 'DONE';

export function setExportMockScenario(value: ExportMockScenario): void {
  scenario = value;
}

registerExportMockController({
  getScenario: () => scenario,
  setScenario: setExportMockScenario,
  reset: resetExportMockState,
});

export function resetExportMockState(): void {
  scenario = 'DONE';
  exportsById.clear();
  reportsById.clear();
  nextReportId = 501;
  nextExportId = 9301;
}

function ok<T>(data: T): { code: number; message: string; data: T } {
  return { code: 0, message: '成功', data };
}

function fail(code: number, message: string, status: number) {
  return HttpResponse.json({ code, message, data: null }, { status });
}

interface TokenInfo {
  loginName: string;
  role: string;
}

function parseToken(request: Request): TokenInfo | null {
  const authorization = request.headers.get('Authorization') ?? '';
  const token = authorization.startsWith('Bearer ') ? authorization.slice(7) : '';
  const parts = token.split('.');
  if (parts.length < 3 || parts[0] !== 'mock') return null;
  return { loginName: parts[1], role: parts[2] };
}

function requireAdmin(request: Request) {
  const info = parseToken(request);
  if (!info) return fail(1001, '未认证或会话已过期', 401);
  if (info.role !== 'ADMIN') return fail(1002, '无权限执行该操作', 403);
  return null;
}

function requireAccess(request: Request, docId?: number | null) {
  const user = parseToken(request);
  if (user?.role === 'ADJUDICATOR' && (docId === undefined || (docId !== null && assignedTo(user.loginName, docId)))) {
    return null;
  }
  return requireAdmin(request);
}

function publicRecord(record: MockExportRecord) {
  return {
    exportId: record.exportId,
    docId: record.docId,
    taskId: record.taskId,
    scope: record.scope,
    status: record.status,
    formats: record.formats,
    fileName: record.fileName,
    fileUrl: record.fileUrl,
    fileSize: record.fileSize,
    sha256: record.sha256,
    failureReason: record.failureReason,
    exportedAt: record.exportedAt,
    expiresAt: record.expiresAt,
    parts: record.parts,
  };
}

function fakeSha256(seed: string): string {
  let value = seed;
  let out = '';
  for (let i = 0; i < 64; i += 1) {
    value = (value.charCodeAt(i % seed.length) + i * 31 + out.length * 7).toString(36);
    out += '0123456789abcdef'[(value.charCodeAt(value.length - 1) + i) % 16];
  }
  return out;
}

function extOf(formats: string[]): string {
  return formats.length === 1 ? formats[0].toLowerCase() : 'zip';
}

function validateFormats(formats: unknown, statOnly: boolean): string | null {
  if (!Array.isArray(formats) || formats.length === 0) return '至少选择一种导出格式';
  if (formats.some((format) => typeof format !== 'string' || !ALLOWED_FORMATS.includes(format))) {
    return '包含不支持的导出格式';
  }
  if (new Set(formats).size !== formats.length) return '导出格式不能重复';
  if (statOnly && (formats as string[]).some((format) => !STAT_FORMATS.includes(format))) {
    return '统计报表仅支持 XLSX、JSON、ZIP 格式';
  }
  return null;
}

function markRecordDone(record: MockExportRecord): void {
  const doneAt = new Date();
  record.status = 'DONE';
  record.exportedAt = doneAt.toISOString();
  record.expiresAt = new Date(doneAt.getTime() + 7 * 24 * 3600 * 1000).toISOString();
  record.fileUrl = '/api/v1/exports/' + record.exportId + '/file';
  record.fileSize = record.fileContent.length;
  record.sha256 = fakeSha256(String(record.exportId) + record.fileName);
}

function pageOf<T>(items: T[], request: Request) {
  const url = new URL(request.url);
  const page = Math.max(1, Number(url.searchParams.get('page') ?? '1') || 1);
  const size = Math.max(1, Number(url.searchParams.get('size') ?? '20') || 20);
  const start = (page - 1) * size;
  return { items: items.slice(start, start + size), total: items.length, page, size };
}

function createRecord(input: {
  docId: number | null;
  taskId: number | null;
  scope: string;
  formats: string[];
  fileName?: string;
  guideVersion: string;
  fileContent: string;
}): MockExportRecord {
  const exportId = nextExportId;
  nextExportId += 1;
  const fileName =
    input.fileName && input.fileName.trim()
      ? input.fileName.trim() + '.' + extOf(input.formats)
      : 'export-' + exportId + '.' + extOf(input.formats);
  const record: MockExportRecord = {
    exportId,
    docId: input.docId,
    taskId: input.taskId,
    status: 'PENDING',
    formats: input.formats,
    fileName,
    scope: input.scope,
    guideVersion: input.guideVersion,
    fileUrl: null,
    fileSize: null,
    sha256: null,
    failureReason: null,
    requestedAt: new Date().toISOString(),
    exportedAt: null,
    expiresAt: null,
    parts: [],
    pollCount: 0,
    fileContent: input.fileContent,
  };
  exportsById.set(exportId, record);
  return record;
}

export const exportHandlers = [
  // 开发模式管理端筛选所需的只读任务/文书 mock（与 M4 页面联游使用）
  http.get('/api/v1/tasks', ({ request }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const url = new URL(request.url);
    const status = url.searchParams.get('status');
    const keyword = (url.searchParams.get('keyword') ?? '').trim();
    let items = MOCK_TASKS;
    if (status) items = items.filter((task) => task.status === status);
    if (keyword) items = items.filter((task) => task.title.includes(keyword) || task.cause.includes(keyword));
    return HttpResponse.json(ok(pageOf(items, request)));
  }),

  http.get('/api/v1/tasks/:taskId', ({ request, params }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const task = MOCK_TASKS.find((item) => item.taskId === Number(params.taskId));
    if (!task) return fail(2001, '任务不存在', 404);
    return HttpResponse.json(ok(task));
  }),

  http.get('/api/v1/tasks/:taskId/documents', ({ request, params }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const taskId = Number(params.taskId);
    const items = MOCK_DOCUMENTS.filter((doc) => doc.taskId === taskId);
    return HttpResponse.json(ok(pageOf(items, request)));
  }),

  // 导出范围统计（需在 /exports/:exportId 之前注册）
  http.get('/api/v1/exports/scope-summary', ({ request }) => {
    const url = new URL(request.url);
    const docIdRaw = url.searchParams.get('docId');
    const taskIdRaw = url.searchParams.get('taskId');
    const docId = docIdRaw && /^\d+$/.test(docIdRaw) ? Number(docIdRaw) : null;
    const taskId = taskIdRaw && /^\d+$/.test(taskIdRaw) ? Number(taskIdRaw) : null;
    const guard = requireAccess(request, docId);
    if (guard) return guard;
    if ((docId === null && taskId === null) || (docId !== null && taskId !== null)) {
      return fail(9002, 'docId 与 taskId 必须且只能提供一个', 400);
    }
    if (docId !== null && assignedTo('adjudicator', docId)) {
      if (!isMockDocFrozen(docId)) return fail(4002, '该文书尚未定稿，不能导出', 409);
      return HttpResponse.json(ok({
        docId, docCount: 1, taskId: docId === 4201 ? 2 : 1,
        propositionCount: 5, relationCount: 0, totalCount: 5, guideVersion: 'v1.2',
      }));
    }
    if (docId !== null) {
      const doc = MOCK_DOCUMENTS.find((item) => item.docId === docId);
      if (!doc) return fail(2004, '文书不存在', 404);
      if (!doc.frozen) return fail(4002, '文书尚未定稿冻结，不能导出', 400);
      const task = MOCK_TASKS.find((item) => item.taskId === doc.taskId);
      return HttpResponse.json(
        ok({
          docId,
          taskId: doc.taskId,
          docCount: 1,
          propositionCount: 2,
          relationCount: 1,
          totalCount: 3,
          guideVersion: task?.guideVersion ?? 'GUIDE-2026.1',
        }),
      );
    }
    const task = MOCK_TASKS.find((item) => item.taskId === taskId);
    if (!task) return fail(2001, '任务不存在', 404);
    const docs = MOCK_DOCUMENTS.filter((doc) => doc.taskId === taskId && doc.frozen);
    const propositionCount = docs.length * 2;
    const relationCount = docs.length * 1;
    return HttpResponse.json(
      ok({
        docId: null,
        taskId,
        docCount: docs.length,
        propositionCount,
        relationCount,
        totalCount: propositionCount + relationCount,
        guideVersion: task.guideVersion,
      }),
    );
  }),

  http.post('/api/v1/documents/:docId/exports', async ({ request, params }) => {
    const docId = Number(params.docId);
    const guard = requireAccess(request, docId);
    if (guard) return guard;
    await delay(10);
    const doc = MOCK_DOCUMENTS.find((item) => item.docId === docId);
    const task = MOCK_TASKS.find((item) => item.taskId === doc?.taskId);
    if (!doc && !assignedTo('adjudicator', docId)) return fail(2004, '文书不存在', 404);
    const docFrozen = doc ? doc.frozen : isMockDocFrozen(docId);
    if (!docFrozen) {
      return fail(4002, '文书尚未定稿冻结，不能导出', doc ? 400 : 409);
    }
    const body = (await request.json()) as {
      formats?: unknown;
      fileName?: unknown;
      scope?: unknown;
      guideVersion?: unknown;
    };
    const formatError = validateFormats(body.formats, false);
    if (formatError) return fail(9002, formatError, 400);
    if (typeof body.fileName === 'string' && body.fileName.trim().length > 200) {
      return fail(9002, '文件名不能超过 200 个字符', 400);
    }
    if (body.scope != null && body.scope !== 'DOCUMENT') return fail(9002, '仅支持单文书导出', 400);
    if (typeof body.guideVersion === 'string' && body.guideVersion.length > 32) return fail(9002, '指南版本过长', 400);
    const guide = task?.guideVersion ?? 'v1.2';
    if (typeof body.guideVersion === 'string' && body.guideVersion.trim() && body.guideVersion.trim() !== guide) {
      return fail(9002, '指南版本与冻结版本不一致', 400);
    }
    const record = createRecord({
      docId,
      taskId: doc?.taskId ?? (docId === 4201 ? 2 : 1),
      scope: typeof body.scope === 'string' ? body.scope : 'DOCUMENT',
      formats: body.formats as string[],
      fileName: typeof body.fileName === 'string' ? body.fileName : undefined,
      guideVersion: guide,
      fileContent: '',
    });
    record.scenario = doc ? 'DONE' : scenario;
    record.fileContent = 'mock export content for export #' + record.exportId + ' doc #' + docId;
    return HttpResponse.json(
      ok({
        exportId: record.exportId,
        docId,
        taskId: record.taskId,
        scope: record.scope,
        status: record.status,
        formats: record.formats,
        fileName: record.fileName,
        requestedAt: record.requestedAt,
      }),
    );
  }),

  http.post('/api/v1/exports/batch', async ({ request }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    await delay(10);
    const body = (await request.json()) as {
      scope?: unknown;
      formats?: unknown;
      taskId?: unknown;
      from?: unknown;
      to?: unknown;
      dimension?: unknown;
      annotatorId?: unknown;
      reportId?: unknown;
      fileName?: unknown;
      guideVersion?: unknown;
    };
    if (body.scope !== 'TASK' && body.scope !== 'STAT') {
      return fail(9002, '批量导出范围仅支持 TASK 或 STAT', 400);
    }
    const isStat = body.scope === 'STAT';
    const formatError = validateFormats(body.formats, isStat);
    if (formatError) return fail(9002, formatError, 400);
    if (typeof body.fileName === 'string' && body.fileName.trim().length > 200) {
      return fail(9002, '文件名不能超过 200 个字符', 400);
    }
    if (isStat) {
      if (typeof body.from === 'string' && typeof body.to === 'string' && body.from && body.to && body.from > body.to) {
        return fail(9002, '起始日期不能晚于截止日期', 400);
      }
      let report: MockQualityReport | undefined;
      if (typeof body.reportId === 'number' && body.reportId > 0) {
        report = reportsById.get(body.reportId);
        if (!report) return fail(9003, '请求的资源不存在', 404);
      } else {
        const dimension = typeof body.dimension === 'string' ? body.dimension : 'TASK';
        if (!['DOC', 'TASK', 'ANNOTATOR'].includes(dimension)) {
          return fail(9002, '请求参数校验失败', 400);
        }
        const statTime = '2026-12-22T12:30:45Z';
        const reportId = nextReportId;
        nextReportId += 1;
        report = {
          reportId,
          dimension,
          taskId: typeof body.taskId === 'number' ? body.taskId : null,
          from: typeof body.from === 'string' && body.from ? body.from : null,
          to: typeof body.to === 'string' && body.to ? body.to : null,
          annotatorId: typeof body.annotatorId === 'number' ? body.annotatorId : null,
          statTime,
          frozenDocCount: 2,
          completelyConsistentDocCount: 1,
          generatedBy: 1,
          snapshot: {
            dimension,
            taskId: typeof body.taskId === 'number' ? body.taskId : null,
            from: typeof body.from === 'string' && body.from ? body.from : null,
            to: typeof body.to === 'string' && body.to ? body.to : null,
            annotatorId: typeof body.annotatorId === 'number' ? body.annotatorId : null,
            computedAt: statTime,
            items: [],
            frozenDocCount: 2,
            completelyConsistentDocCount: 1,
            reportId,
            comparableThreshold: 5,
          },
        };
        reportsById.set(reportId, report);
      }
      const record = createRecord({
        docId: null,
        taskId: report.taskId,
        scope: 'STAT',
        formats: body.formats as string[],
        fileName: typeof body.fileName === 'string' ? body.fileName : undefined,
        guideVersion: report.snapshot.dimension === 'DOC' ? 'GUIDE-2026.1' : '',
        fileContent: '',
      });
      record.fileContent = 'mock quality stat export report #' + report.reportId + ' export #' + record.exportId;
      return HttpResponse.json(
        ok({
          exportId: record.exportId,
          taskId: record.taskId,
          scope: record.scope,
          status: record.status,
          formats: record.formats,
          fileName: record.fileName,
          requestedAt: record.requestedAt,
        }),
      );
    }
    const taskId = typeof body.taskId === 'number' ? body.taskId : null;
    const task = MOCK_TASKS.find((item) => item.taskId === taskId);
    if (!task) return fail(2001, '任务不存在', 404);
    const docs = MOCK_DOCUMENTS.filter((doc) => doc.taskId === taskId && doc.frozen);
    if (docs.length === 0) {
      return fail(4002, '该范围内没有已定稿冻结的文书，不能导出', 400);
    }
    const record = createRecord({
      docId: null,
      taskId,
      scope: 'TASK',
      formats: body.formats as string[],
      fileName: typeof body.fileName === 'string' ? body.fileName : undefined,
      guideVersion: task.guideVersion,
      fileContent: '',
    });
    record.fileContent = 'mock task batch export task #' + taskId + ' export #' + record.exportId;
    return HttpResponse.json(
      ok({
        exportId: record.exportId,
        taskId,
        scope: record.scope,
        status: record.status,
        formats: record.formats,
        fileName: record.fileName,
        requestedAt: record.requestedAt,
      }),
    );
  }),

  http.get('/api/v1/exports/:exportId', ({ request, params }) => {
    const record = exportsById.get(Number(params.exportId));
    const guard = requireAccess(request, record?.docId);
    if (guard) return guard;
    if (!record) return fail(9003, '请求的资源不存在', 404);
    if (record.status === 'PENDING' || record.status === 'RUNNING') {
      record.pollCount += 1;
      if (record.pollCount === 1) {
        record.status = 'RUNNING';
      } else if (record.scenario === 'FAILED') {
        record.status = 'FAILED';
        record.failureReason = '导出文件生成失败';
      } else {
        markRecordDone(record);
        if (record.scenario === 'EXPIRED') record.expiresAt = new Date(Date.now() - 1000).toISOString();
      }
    }
    return HttpResponse.json(ok(publicRecord(record)));
  }),

  http.get('/api/v1/exports/:exportId/file', ({ request, params }) => {
    const record = exportsById.get(Number(params.exportId));
    const guard = requireAccess(request, record?.docId);
    if (guard) return guard;
    if (record?.expiresAt && Date.parse(record.expiresAt) <= Date.now()) return fail(4002, '导出已过期', 410);
    if (!record) return fail(9003, '请求的资源不存在', 404);
    if (record.status !== 'DONE') return fail(4002, '导出文件尚未生成', 400);
    if (record.parts.length > 1) return fail(4002, '多分片导出请下载具体分片', 400);
    const encoded = encodeURIComponent(record.fileName);
    return new HttpResponse(record.fileContent, {
      status: 200,
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Disposition': "attachment; filename*=UTF-8''" + encoded,
      },
    });
  }),

  http.get('/api/v1/exports/:exportId/parts/:partNo', ({ request, params }) => {
    const info = parseToken(request);
    if (!info) return fail(1001, '未认证或会话已过期', 401);
    if (info.role !== 'ADMIN') return fail(1002, '无权限执行该操作', 403);
    const record = exportsById.get(Number(params.exportId));
    if (!record) return fail(9003, '请求的资源不存在', 404);
    if (record.status !== 'DONE') return fail(4002, '导出文件尚未生成', 400);
    const part = record.parts.find((item) => item.partNo === Number(params.partNo));
    if (!part) return fail(9003, '请求的资源不存在', 404);
    const encoded = encodeURIComponent(part.fileName);
    return new HttpResponse('mock export part content for export #' + record.exportId + ' part #' + part.partNo, {
      status: 200,
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Disposition': "attachment; filename*=UTF-8''" + encoded,
      },
    });
  }),

  http.get('/api/v1/quality/stats', ({ request }) => {
    const user = parseToken(request);
    if (user?.role === 'ADJUDICATOR') return adjudicatorStats(request, user.loginName, isMockDocFrozen(104));
    const guard = requireAdmin(request);
    if (guard) return guard;
    const url = new URL(request.url);
    const dimension = url.searchParams.get('dimension') ?? 'TASK';
    if (!['DOC', 'TASK', 'ANNOTATOR'].includes(dimension)) {
      return fail(9002, '请求参数校验失败', 400);
    }
    const taskIdRaw = url.searchParams.get('taskId');
    const taskId = taskIdRaw && /^\d+$/.test(taskIdRaw) ? Number(taskIdRaw) : null;
    const annotatorIdRaw = url.searchParams.get('annotatorId');
    const annotatorId = annotatorIdRaw && /^\d+$/.test(annotatorIdRaw) ? Number(annotatorIdRaw) : null;
    const from = url.searchParams.get('from');
    const to = url.searchParams.get('to');
    let items: Array<Record<string, unknown>>;
    if (dimension === 'DOC') {
      items = [
        {
          docId: 9201,
          annotatorIds: [2, 6],
          propositionAgreement: 0.875,
          relationAgreement: 0.5,
          itemAgreement: 0.85,
          sampleSize: 16,
          comparable: true,
          submittedVersionCount: 4,
          completelyConsistent: false,
          adjudicationStatus: 'FROZEN',
          conflictByLabel: { SF: 2 },
          conflictByRelationType: { S: 1 },
          annotationCount: null,
          adoptedCount: null,
          adoptionRate: null,
          adjudicationCompletionRate: 0.75,
          averageProcessingMinutes: 12.5,
        },
        {
          docId: 9202,
          annotatorIds: [2, 6],
          propositionAgreement: 0.9,
          relationAgreement: 0.8,
          itemAgreement: 0.88,
          sampleSize: 6,
          comparable: false,
          submittedVersionCount: 4,
          completelyConsistent: true,
          adjudicationStatus: 'FROZEN',
          conflictByLabel: {},
          conflictByRelationType: {},
          annotationCount: null,
          adoptedCount: null,
          adoptionRate: null,
          adjudicationCompletionRate: 1.0,
          averageProcessingMinutes: 6.0,
        },
      ];
    } else if (dimension === 'ANNOTATOR') {
      items = [
        {
          docId: 9201,
          annotatorIds: [2],
          propositionAgreement: 0.75,
          relationAgreement: 0.5,
          itemAgreement: 0.7,
          sampleSize: 8,
          comparable: false,
          submittedVersionCount: 4,
          completelyConsistent: false,
          adjudicationStatus: 'FROZEN',
          conflictByLabel: null,
          conflictByRelationType: null,
          annotationCount: 8,
          adoptedCount: 6,
          adoptionRate: 0.75,
          adjudicationCompletionRate: 0.5,
          averageProcessingMinutes: 15.0,
        },
        {
          docId: 9201,
          annotatorIds: [6],
          propositionAgreement: 0.875,
          relationAgreement: 1.0,
          itemAgreement: 0.9,
          sampleSize: 12,
          comparable: true,
          submittedVersionCount: 4,
          completelyConsistent: false,
          adjudicationStatus: 'FROZEN',
          conflictByLabel: null,
          conflictByRelationType: null,
          annotationCount: 12,
          adoptedCount: 11,
          adoptionRate: 0.92,
          adjudicationCompletionRate: 1.0,
          averageProcessingMinutes: 10.0,
        },
      ];
    } else {
      items = [
        {
          docId: null,
          annotatorIds: [2, 6],
          propositionAgreement: 0.875,
          relationAgreement: 0.5,
          itemAgreement: 0.85,
          sampleSize: 16,
          comparable: true,
          submittedVersionCount: 8,
          completelyConsistent: false,
          adjudicationStatus: 'FROZEN',
          conflictByLabel: { SF: 2 },
          conflictByRelationType: { S: 1 },
          annotationCount: null,
          adoptedCount: null,
          adoptionRate: null,
          adjudicationCompletionRate: 0.75,
          averageProcessingMinutes: 12.5,
        },
      ];
    }
    if (annotatorId !== null) {
      items = items.filter((item) => Array.isArray(item.annotatorIds) && (item.annotatorIds as number[]).includes(annotatorId));
    }
    const reportId = nextReportId;
    nextReportId += 1;
    const computedAt = '2026-12-22T12:30:45Z';
    const payload = {
      dimension,
      taskId,
      from: from || null,
      to: to || null,
      annotatorId,
      computedAt,
      items,
      frozenDocCount: 2,
      completelyConsistentDocCount: 1,
      reportId,
      comparableThreshold: 5,
    };
    reportsById.set(reportId, {
      reportId,
      dimension,
      taskId,
      from: from || null,
      to: to || null,
      annotatorId,
      statTime: computedAt,
      frozenDocCount: 2,
      completelyConsistentDocCount: 1,
      generatedBy: 1,
      snapshot: payload,
    });
    return HttpResponse.json(ok(payload));
  }),

  http.get('/api/v1/quality/reports', ({ request }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const url = new URL(request.url);
    const dimension = url.searchParams.get('dimension');
    const taskIdRaw = url.searchParams.get('taskId');
    const taskId = taskIdRaw && /^\d+$/.test(taskIdRaw) ? Number(taskIdRaw) : null;
    const annotatorIdRaw = url.searchParams.get('annotatorId');
    const annotatorId = annotatorIdRaw && /^\d+$/.test(annotatorIdRaw) ? Number(annotatorIdRaw) : null;
    let items = [...reportsById.values()].sort((a, b) => b.reportId - a.reportId);
    if (dimension) items = items.filter((item) => item.dimension === dimension);
    if (taskId !== null) items = items.filter((item) => item.taskId === taskId);
    if (annotatorId !== null) items = items.filter((item) => item.annotatorId === annotatorId);
    const page = pageOf(items, request);
    return HttpResponse.json(
      ok({
        items: page.items.map((item) => ({
          reportId: item.reportId,
          dimension: item.dimension,
          taskId: item.taskId,
          from: item.from,
          to: item.to,
          annotatorId: item.annotatorId,
          statTime: item.statTime,
          frozenDocCount: item.frozenDocCount,
          completelyConsistentDocCount: item.completelyConsistentDocCount,
          generatedBy: item.generatedBy,
        })),
        total: page.total,
        page: page.page,
        size: page.size,
      }),
    );
  }),

  http.get('/api/v1/quality/reports/:reportId', ({ request, params }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const report = reportsById.get(Number(params.reportId));
    if (!report) return fail(9003, '请求的资源不存在', 404);
    return HttpResponse.json(ok(report.snapshot));
  }),
];
