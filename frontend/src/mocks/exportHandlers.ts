import { HttpResponse, delay, http } from 'msw';

/**
 * 管理端 M4 导出中心 / 质量统计 mock（仅浏览器开发与前端回归测试使用）。
 * 契约见 contracts/openapi.yaml 的 export.create / export.get / quality.stats。
 */

export interface MockExportRecord {
  exportId: number;
  docId: number;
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
  createdAt: string | null;
}

const ALLOWED_FORMATS = ['JSON', 'XLSX', 'SVG', 'PNG', 'JPG', 'ZIP'];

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
    createdAt: '2026-12-17T10:40:00',
  },
];

const exportsById = new Map<number, MockExportRecord>();
let nextExportId = 9301;

export function resetExportMockState(): void {
  exportsById.clear();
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

function publicRecord(record: MockExportRecord) {
  return {
    exportId: record.exportId,
    docId: record.docId,
    status: record.status,
    formats: record.formats,
    fileName: record.fileName,
    fileUrl: record.fileUrl,
    fileSize: record.fileSize,
    sha256: record.sha256,
    failureReason: record.failureReason,
    exportedAt: record.exportedAt,
    expiresAt: record.expiresAt,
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

function pageOf<T>(items: T[], request: Request) {
  const url = new URL(request.url);
  const page = Math.max(1, Number(url.searchParams.get('page') ?? '1') || 1);
  const size = Math.max(1, Number(url.searchParams.get('size') ?? '20') || 20);
  const start = (page - 1) * size;
  return { items: items.slice(start, start + size), total: items.length, page, size };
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

  http.post('/api/v1/documents/:docId/exports', async ({ request, params }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    await delay(10);
    const docId = Number(params.docId);
    const doc = MOCK_DOCUMENTS.find((item) => item.docId === docId);
    if (!doc) return fail(2004, '文书不存在', 404);
    const task = MOCK_TASKS.find((item) => item.taskId === doc.taskId);
    if (!task || task.status !== 'FROZEN') {
      return fail(4002, '该文书尚未定稿，不能导出', 400);
    }
    const body = (await request.json()) as {
      formats?: unknown;
      fileName?: unknown;
      scope?: unknown;
      guideVersion?: unknown;
    };
    if (!Array.isArray(body.formats) || body.formats.length === 0) {
      return fail(9002, '至少选择一种导出格式', 400);
    }
    if (body.formats.some((format) => typeof format !== 'string' || !ALLOWED_FORMATS.includes(format))) {
      return fail(9002, '包含不支持的导出格式', 400);
    }
    if (new Set(body.formats).size !== body.formats.length) {
      return fail(9002, '导出格式不能重复', 400);
    }
    if (typeof body.fileName === 'string' && body.fileName.trim().length > 200) {
      return fail(9002, '文件名不能超过 200 个字符', 400);
    }
    const exportId = nextExportId;
    nextExportId += 1;
    const fileName =
      typeof body.fileName === 'string' && body.fileName.trim()
        ? body.fileName.trim() + '.' + (body.formats.length === 1 ? String(body.formats[0]).toLowerCase() : 'zip')
        : 'export-' + docId + '.' + (body.formats.length === 1 ? String(body.formats[0]).toLowerCase() : 'zip');
    const record: MockExportRecord = {
      exportId,
      docId,
      status: 'PENDING',
      formats: body.formats as string[],
      fileName,
      scope: typeof body.scope === 'string' ? body.scope : 'DOCUMENT',
      guideVersion: typeof body.guideVersion === 'string' && body.guideVersion ? body.guideVersion : task.guideVersion,
      fileUrl: null,
      fileSize: null,
      sha256: null,
      failureReason: null,
      requestedAt: new Date().toISOString(),
      exportedAt: null,
      expiresAt: null,
      pollCount: 0,
      fileContent: 'mock export content for export #' + exportId + ' doc #' + docId,
    };
    exportsById.set(exportId, record);
    return HttpResponse.json(
      ok({
        exportId,
        docId,
        status: record.status,
        formats: record.formats,
        fileName,
        requestedAt: record.requestedAt,
      }),
    );
  }),

  http.get('/api/v1/exports/:exportId', ({ request, params }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const record = exportsById.get(Number(params.exportId));
    if (!record) return fail(9003, '请求的资源不存在', 404);
    if (record.status === 'PENDING' || record.status === 'RUNNING') {
      record.pollCount += 1;
      if (record.pollCount === 1) {
        record.status = 'RUNNING';
      } else if (record.pollCount >= 2) {
        record.status = 'DONE';
        const doneAt = new Date();
        record.exportedAt = doneAt.toISOString();
        record.expiresAt = new Date(doneAt.getTime() + 7 * 24 * 3600 * 1000).toISOString();
        record.fileUrl = '/api/v1/exports/' + record.exportId + '/file';
        record.fileSize = record.fileContent.length;
        record.sha256 = fakeSha256(String(record.exportId) + record.fileName);
      }
    }
    return HttpResponse.json(ok(publicRecord(record)));
  }),

  http.get('/api/v1/exports/:exportId/file', ({ request, params }) => {
    const info = parseToken(request);
    if (!info) return fail(1001, '未认证或会话已过期', 401);
    if (info.role !== 'ADMIN') return fail(1002, '无权限执行该操作', 403);
    const record = exportsById.get(Number(params.exportId));
    if (!record) return fail(9003, '请求的资源不存在', 404);
    if (record.status !== 'DONE') return fail(4002, '导出文件尚未生成', 400);
    const encoded = encodeURIComponent(record.fileName);
    return new HttpResponse(record.fileContent, {
      status: 200,
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Disposition': "attachment; filename*=UTF-8''" + encoded,
      },
    });
  }),

  http.get('/api/v1/quality/stats', ({ request }) => {
    const guard = requireAdmin(request);
    if (guard) return guard;
    const url = new URL(request.url);
    const dimension = url.searchParams.get('dimension') ?? 'TASK';
    if (!['DOC', 'TASK', 'ANNOTATOR'].includes(dimension)) {
      return fail(9002, '请求参数校验失败', 400);
    }
    const taskIdRaw = url.searchParams.get('taskId');
    const taskId = taskIdRaw && /^\d+$/.test(taskIdRaw) ? Number(taskIdRaw) : null;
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
        },
        {
          docId: 9202,
          annotatorIds: [2, 6],
          propositionAgreement: 0.9,
          relationAgreement: null,
          itemAgreement: null,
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
        },
      ];
    }
    return HttpResponse.json(
      ok({
        dimension,
        taskId,
        from: from || null,
        to: to || null,
        computedAt: '2026-12-22T12:30:45Z',
        items,
        frozenDocCount: 2,
        completelyConsistentDocCount: 1,
      }),
    );
  }),
];
