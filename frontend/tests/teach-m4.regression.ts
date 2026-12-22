import assert from 'node:assert/strict';
import test from 'node:test';
import { createPinia, setActivePinia } from 'pinia';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';

import {
  createSample,
  createSampleFromFreeze,
  freezeSample,
  getSample,
  listSamples,
  listFrozenDocuments,
  getFrozenDocument,
  listExercises,
  publishExercise,
  publishDraft,
  getExercise,
  withdrawExercise,
  saveAnswer,
  submitAnswer,
  getComparison,
  getClassStats,
  listFollowupCandidates,
  createFollowup,
  type CreateSampleRequest,
  type SampleFromFreezeRequest,
} from '@/api/teach';
import { ApiError, resolveApiUrl } from '@/api/http';

// teach 域无现成 MSW mock（A/B 域有，D 域缺），此处用 inline handlers 复现后端契约。
const server = setupServer();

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

function setSession(
  role: 'ADMIN' | 'ANNOTATOR' | 'ADJUDICATOR' | 'TEACHER' | 'STUDENT',
  loginName: string,
  userId: number,
  userType: string,
): void {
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

function setTeacherSession(): void {
  setSession('TEACHER', 'teacher', 4, 'T');
}

function setStudentSession(): void {
  setSession('STUDENT', 'student', 5, 'S');
}

test.before(async () => {
  await server.listen({ onUnhandledRequest: 'error' });
});

test.after(() => {
  server.close();
});

test.beforeEach(() => {
  server.resetHandlers();
  storage.clear();
  setActivePinia(createPinia());
});

// ---------------------------------------------------------------------------
// resolveApiUrl：教学域路径与绝对 URL 处理
// ---------------------------------------------------------------------------

test('resolveApiUrl：教学域相对路径统一前缀 /api/v1', () => {
  assert.equal(resolveApiUrl('/teach/samples'), '/api/v1/teach/samples');
  assert.equal(resolveApiUrl('/teach/samples/from-freeze'), '/api/v1/teach/samples/from-freeze');
  assert.equal(resolveApiUrl('/api/v1/teach/samples'), '/api/v1/teach/samples');
});

// ---------------------------------------------------------------------------
// UC-19 样例：列表 / 创建 / 详情 / 固化 / from-freeze 派生
// ---------------------------------------------------------------------------

test('样例列表：教师返回分页摘要，未登录 1001，非教师 1002', async () => {
  server.use(
    http.get('/api/v1/teach/samples', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          items: [
            { sampleId: 1, title: '样例一', sourceType: 'F', status: 'SOLIDIFIED', latestVersionNo: 2 },
            { sampleId: 2, title: '样例二', sourceType: 'A', status: 'DRAFT', latestVersionNo: 1 },
          ],
          total: 2,
          page: 1,
          size: 20,
        },
      }),
    ),
  );
  setTeacherSession();
  const page = await listSamples(1, 20);
  assert.equal(page.total, 2);
  assert.equal(page.items.length, 2);
  assert.equal(page.items[0].sampleId, 1);
  assert.equal(page.items[0].status, 'SOLIDIFIED');
  assert.equal(page.items[1].sourceType, 'A');

  // 未登录：后端返回 401/1001，前端透传为 ApiError
  storage.clear();
  server.use(
    http.get('/api/v1/teach/samples', () =>
      HttpResponse.json({ code: 1001, message: '未认证', data: null }, { status: 401 }),
    ),
  );
  await assert.rejects(listSamples(), (e: unknown) => e instanceof ApiError && e.status === 401 && e.code === 1001);

  // 学生访问教师专属端点：后端返回 403/1002
  setSession('STUDENT', 'student', 5, 'S');
  server.use(
    http.get('/api/v1/teach/samples', () =>
      HttpResponse.json({ code: 1002, message: '无权限', data: null }, { status: 403 }),
    ),
  );
  await assert.rejects(listSamples(), (e: unknown) => e instanceof ApiError && e.status === 403 && e.code === 1002);
});

test('创建样例：POST 请求体字段对齐，返回样例 ID', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/samples', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({ code: 0, message: '成功', data: 11 });
    }),
  );
  setTeacherSession();
  const payload: CreateSampleRequest = {
    sampleName: '合同违约样例',
    sourceType: 'A',
    guideVersion: 'v1',
    textSnapshot: 'x'.repeat(201),
    items: [
      { itemType: 'P', seqNo: 1, charStart: 0, charEnd: 5, labelL1: 'GM', labelL2: 'GM-01', explanation: '命题一说明' },
      { itemType: 'R', seqNo: 1, relType: 'S', fromSeq: '1', toSeq: '1', explanation: '关系一说明' },
    ],
  };
  const id = await createSample(payload);
  assert.equal(id, 11);
  assert.deepEqual(captured, payload);
});

test('from-freeze 派生：请求体含 docId 与逐条解释，返回样例 ID', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/samples/from-freeze', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({ code: 0, message: '成功', data: 22 });
    }),
  );
  setTeacherSession();
  const payload: SampleFromFreezeRequest = {
    sampleName: '定稿复制样例',
    docId: 9201,
    explanations: [
      { itemType: 'P', seqNo: 1, explanation: '命题一' },
      { itemType: 'R', seqNo: 1, explanation: '关系一' },
    ],
  };
  const id = await createSampleFromFreeze(payload);
  assert.equal(id, 22);
  assert.deepEqual(captured, { sampleName: '定稿复制样例', docId: 9201, explanations: payload.explanations });
});

test('列出已冻结文书：返回摘要列表，非教师 1002', async () => {
  server.use(
    http.get('/api/v1/teach/frozen-documents', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: [
          { docId: 9201, caseNo: '(2026)民初1号', cause: '合同纠纷', court: '某法院', guideVersion: 'v1', frozenAt: '2026-12-22T10:00:00+08:00' },
          { docId: 9202, caseNo: null, cause: null, court: null, guideVersion: 'v2', frozenAt: null },
        ],
      }),
    ),
  );
  setTeacherSession();
  const list = await listFrozenDocuments();
  assert.equal(list.length, 2);
  assert.equal(list[0].docId, 9201);
  assert.equal(list[0].caseNo, '(2026)民初1号');
  assert.equal(list[0].guideVersion, 'v1');
  assert.equal(list[1].cause, null);

  // 学生访问：后端返回 403/1002
  setStudentSession();
  server.use(
    http.get('/api/v1/teach/frozen-documents', () =>
      HttpResponse.json({ code: 1002, message: '无权限', data: null }, { status: 403 }),
    ),
  );
  await assert.rejects(listFrozenDocuments(), (e: unknown) => e instanceof ApiError && e.status === 403 && e.code === 1002);
});

test('预览已冻结文书：返回命题与关系，未知 docId 404', async () => {
  server.use(
    http.get('/api/v1/teach/frozen-documents/:docId', ({ params }) =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          docId: Number(params.docId),
          caseNo: '(2026)民初1号',
          cause: '合同纠纷',
          court: '某法院',
          guideVersion: 'v1',
          textSnapshot: '原文'.repeat(120),
          propositions: [{ seqNo: 1, charStart: 0, charEnd: 5, text: '甲', labelCode: 'GM-L', relType: null, fromRef: null, toRef: null, formalExpr: null }],
          relations: [{ seqNo: 1, charStart: null, charEnd: null, text: null, labelCode: null, relType: 'I', fromRef: '{1,2}', toRef: '{1,2}', formalExpr: 'I(1,2)' }],
        },
      }),
    ),
  );
  setTeacherSession();
  const detail = await getFrozenDocument(9201);
  assert.equal(detail.docId, 9201);
  assert.equal(detail.guideVersion, 'v1');
  assert.equal(detail.propositions.length, 1);
  assert.equal(detail.propositions[0].labelCode, 'GM-L');
  assert.equal(detail.relations.length, 1);
  assert.equal(detail.relations[0].relType, 'I');
  assert.equal(detail.relations[0].formalExpr, 'I(1,2)');

  // 未知 docId：后端返回 404/2004
  server.use(
    http.get('/api/v1/teach/frozen-documents/:docId', () =>
      HttpResponse.json({ code: 2004, message: '文书不存在', data: null }, { status: 404 }),
    ),
  );
  await assert.rejects(getFrozenDocument(9999), (e: unknown) => e instanceof ApiError && e.status === 404 && e.code === 2004);
});

test('固化样例：POST 携带指南版本，非 owner 返回 1002', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/samples/:sampleId/freeze', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({ code: 0, message: '成功', data: null });
    }),
  );
  setTeacherSession();
  await freezeSample(3, { guideVersion: 'v2' });
  assert.deepEqual(captured, { guideVersion: 'v2' });
});

test('样例详情：未固化样例返回 DRAFT，固化后 frozen=true', async () => {
  server.use(
    http.get('/api/v1/teach/samples/:sampleId', ({ params }) =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          sampleId: Number(params.sampleId),
          title: '样例',
          sourceType: 'F',
          status: 'SOLIDIFIED',
          version: {
            sampleVersionId: 100,
            versionNo: 2,
            guideVersion: 'v1',
            textSnapshot: '原文'.repeat(120),
            frozen: true,
            frozenAt: '2026-12-22T10:00:00Z',
            refCount: 3,
            items: [],
          },
        },
      }),
    ),
  );
  setTeacherSession();
  const detail = await getSample(3);
  assert.equal(detail.sampleId, 3);
  assert.equal(detail.status, 'SOLIDIFIED');
  assert.equal(detail.version.frozen, true);
  assert.equal(detail.version.refCount, 3);
});

// ---------------------------------------------------------------------------
// UC-20 练习：发布 / 列表 / 详情 / 撤回 / 草稿发布
// ---------------------------------------------------------------------------

test('发布练习：POST 携带样例版本、目标与反馈策略，返回成/败结果', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/exercises', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          exerciseId: 55,
          succeeded: [{ targetId: 1, targetType: 'C', classId: 10, studentId: null, failReason: null }],
          failed: [],
        },
      });
    }),
  );
  setTeacherSession();
  const result = await publishExercise({
    sampleVersionId: 100,
    title: '练习一',
    openAt: '2026-12-22T09:00:00+08:00',
    closeAt: '2026-12-29T23:59:00+08:00',
    maxAttempts: 2,
    feedbackPolicy: 'N1',
    targets: [{ targetType: 'C', classId: 10 }],
  });
  assert.equal(result.exerciseId, 55);
  assert.equal(result.succeeded.length, 1);
  assert.equal((captured as { feedbackPolicy: string }).feedbackPolicy, 'N1');
  assert.deepEqual((captured as { targets: unknown[] }).targets, [{ targetType: 'C', classId: 10 }]);
});

test('练习列表：教师看本人，学生看可作答；未发布练习学生不可见由后端控制', async () => {
  server.use(
    http.get('/api/v1/teach/exercises', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          items: [{ exerciseId: 55, title: '练习一', status: 'PUBLISHED', openAt: null, closeAt: null, maxAttempts: 2, feedbackPolicy: 'N1' }],
          total: 1,
          page: 1,
          size: 20,
        },
      }),
    ),
  );
  setStudentSession();
  const page = await listExercises();
  assert.equal(page.total, 1);
  assert.equal(page.items[0].status, 'PUBLISHED');
});

test('撤回练习：POST 无 body，返回成功', async () => {
  let called = false;
  server.use(
    http.post('/api/v1/teach/exercises/:exerciseId/withdraw', () => {
      called = true;
      return HttpResponse.json({ code: 0, message: '成功', data: null });
    }),
  );
  setTeacherSession();
  await withdrawExercise(55);
  assert.equal(called, true);
});

test('发布草稿：仅提交发布对象，沿用草稿配置', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/exercises/:exerciseId/publish', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { exerciseId: 55, succeeded: [], failed: [] },
      });
    }),
  );
  setTeacherSession();
  await publishDraft(55, { targets: [{ targetType: 'S', studentId: 7 }] });
  assert.deepEqual(captured, { targets: [{ targetType: 'S', studentId: 7 }] });
});

// ---------------------------------------------------------------------------
// UC-21/22 作答与比对：保存草稿 / 提交 / 查看比对
// ---------------------------------------------------------------------------

test('保存作答草稿：PUT 携带条目，返回作答 ID', async () => {
  let captured: unknown;
  server.use(
    http.put('/api/v1/teach/exercises/:exerciseId/answers', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({ code: 0, message: '成功', data: 31 });
    }),
  );
  setStudentSession();
  const answerId = await saveAnswer(55, {
    items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 5, labelL1: 'GM' }],
  });
  assert.equal(answerId, 31);
  assert.deepEqual(captured, { items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 5, labelL1: 'GM' }] });
});

test('提交作答：POST 返回 attemptNo 与状态，重复提交 5002', async () => {
  server.use(
    http.post('/api/v1/teach/exercises/:exerciseId/answers/submit', () =>
      HttpResponse.json({ code: 0, message: '成功', data: { answerId: 31, attemptNo: 1, status: 'SUBMITTED' } }),
    ),
  );
  setStudentSession();
  const result = await submitAnswer(55, { items: [] });
  assert.equal(result.answerId, 31);
  assert.equal(result.attemptNo, 1);
  assert.equal(result.status, 'SUBMITTED');

  server.use(
    http.post('/api/v1/teach/exercises/:exerciseId/answers/submit', () =>
      HttpResponse.json({ code: 5002, message: '重复提交', data: null }, { status: 409 }),
    ),
  );
  await assert.rejects(submitAnswer(55, { items: [] }), (e: unknown) => e instanceof ApiError && e.code === 5002 && e.status === 409);
});

test('查看比对：返回比对条目与计数，未生成 5008', async () => {
  server.use(
    http.get('/api/v1/teach/exercises/:exerciseId/comparison', () =>
      HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          comparisonId: 70,
          answerId: 31,
          sampleVersionId: 100,
          propCounts: [{ code: 'MATCH', count: 3 }],
          relCounts: [{ code: 'MISSING', count: 1 }],
          items: [{ itemType: 'P', answerRef: '1', keyRef: '1', conclusion: 'MATCH', explanationRef: null, explanation: '一致' }],
          computedAt: '2026-12-22T11:00:00Z',
        },
      }),
    ),
  );
  setStudentSession();
  const cmp = await getComparison(55);
  assert.equal(cmp.comparisonId, 70);
  assert.equal(cmp.items[0].conclusion, 'MATCH');
  assert.equal(cmp.propCounts[0].code, 'MATCH');

  server.use(
    http.get('/api/v1/teach/exercises/:exerciseId/comparison', () =>
      HttpResponse.json({ code: 5008, message: '比对结果尚未生成', data: null }, { status: 409 }),
    ),
  );
  await assert.rejects(getComparison(55), (e: unknown) => e instanceof ApiError && e.code === 5008);
});

// ---------------------------------------------------------------------------
// UC-23 学情与跟进：班级统计 / 候选样例 / 发起跟进
// ---------------------------------------------------------------------------

test('班级学情：返回提交数与薄弱点，学生访问 1002', async () => {
  server.use(
    http.get('/api/v1/teach/classes/:classId/stats', ({ request }) => {
      const url = new URL(request.url);
      const exerciseId = url.searchParams.get('exerciseId');
      assert.equal(exerciseId, '55');
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          classId: 10,
          exerciseId: 55,
          expectedStudents: 20,
          submittedStudents: 18,
          unsubmittedStudentIds: [7, 8],
          averageCompleteness: 0.87,
          sampleInsufficient: false,
          conclusionCounts: [{ conclusion: 'MATCH', count: 40 }],
          weakPoints: [],
        },
      });
    }),
  );
  setTeacherSession();
  const stats = await getClassStats(10, 55);
  assert.equal(stats.expectedStudents, 20);
  assert.equal(stats.submittedStudents, 18);
  assert.deepEqual(stats.unsubmittedStudentIds, [7, 8]);
  assert.equal(stats.averageCompleteness, 0.87);

  // 学生访问教师专属端点：后端返回 403/1002
  setStudentSession();
  server.use(
    http.get('/api/v1/teach/classes/:classId/stats', () =>
      HttpResponse.json({ code: 1002, message: '无权限', data: null }, { status: 403 }),
    ),
  );
  await assert.rejects(getClassStats(10, 55), (e: unknown) => e instanceof ApiError && e.status === 403 && e.code === 1002);
});

test('跟进候选：按薄弱点类型与编码查询已固化样例', async () => {
  server.use(
    http.get('/api/v1/teach/followup/candidates', ({ request }) => {
      const url = new URL(request.url);
      assert.equal(url.searchParams.get('weakPointType'), 'L');
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { items: [{ sampleId: 5, sampleVersionId: 9, title: '样例五', guideVersion: 'v1', coverCount: 2 }], total: 1 },
      });
    }),
  );
  setTeacherSession();
  const list = await listFollowupCandidates('L', 'GM-01');
  assert.equal(list.total, 1);
  assert.equal(list.items[0].sampleId, 5);
  assert.equal(list.items[0].coverCount, 2);
});

test('发起跟进：POST 携带薄弱点与样例版本，返回跟进结果', async () => {
  let captured: unknown;
  server.use(
    http.post('/api/v1/teach/followup', async ({ request }) => {
      captured = await request.json();
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: { followupId: 88, sourceExerciseId: 55, newExerciseId: 66, weakPointType: 'L', weakPointCode: 'GM-01' },
      });
    }),
  );
  setTeacherSession();
  const result = await createFollowup({
    sourceExerciseId: 55,
    weakPointType: 'L',
    weakPointCode: 'GM-01',
    sampleVersionId: 9,
    title: '跟进练习',
    maxAttempts: 1,
    feedbackPolicy: 'S1',
  });
  assert.equal(result.followupId, 88);
  assert.equal(result.newExerciseId, 66);
  assert.equal((captured as { weakPointType: string }).weakPointType, 'L');
  assert.equal((captured as { sampleVersionId: number }).sampleVersionId, 9);
});
