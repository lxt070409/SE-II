import { freezeDocument } from '@/api/adjudication';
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
import { adjudicationHandlers, resetAdjudicationMockState } from '@/mocks/adjudicationHandlers';
import { exportHandlers } from '@/mocks/exportHandlers';
import { useAuthStore } from '@/stores/auth';
import { useQualityStatsStore } from '@/stores/qualityStats';
import {
  formatAgreementCell,
  formatComparableBadge,
  isStatItemComparable,
  validateQualityStatsFilter,
} from '@/utils/qualityRules';

const server = setupServer(...adjudicationHandlers, ...exportHandlers);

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
  resetAdjudicationMockState();
  setActivePinia(createPinia());
});

test('UC18-QS01/02/03/06：TASK/DOC/ANNOTATOR 三维度查询、定稿日期与任务筛选，且始终排除教学数据', async () => {
  const store = useQualityStatsStore();

  // 104 只有在实际冻结后才应出现。
  assert.equal(await store.setDimension('DOC'), true);
  assert.equal(store.items.some((r) => r.docId === 104), false);
  await freezeDocument(104, {});
  await store.setDimension('TASK');
  // 1) 默认 TASK 维度
  assert.equal(await store.fetchStats(), true);
  assert.equal(store.stats?.dimension, 'TASK');
  assert.equal(store.stats?.taskId, null);
  assert.equal(store.items.length, 2);

  // 2) DOC 维度：确认排除教学样例 docId=999（QS-06）
  assert.equal(await store.setDimension('DOC'), true);
  assert.equal(store.stats?.dimension, 'DOC');
  const docIds = store.items.map((i) => i.docId);
  assert.deepEqual(docIds, [104, 4105, 4106, 4201]);
  assert.equal(docIds.includes(999), false);

  // 3) ANNOTATOR 维度 + taskId=1 筛选
  store.taskIdInput = '1';
  assert.equal(await store.setDimension('ANNOTATOR'), true);
  assert.equal(store.stats?.taskId, 1);
  assert.equal(store.stats?.dimension, 'ANNOTATOR');
  assert.deepEqual(
    store.items.map((i) => i.annotatorIds),
    [[2], [6], [7]],
  );

  // 4) 定稿日期区间过滤（仅命中 2026-12-20 的 doc 4105）
  store.from = '2026-12-20';
  store.to = '2026-12-20';
  assert.equal(await store.setDimension('DOC'), true);
  assert.deepEqual(
    store.items.map((i) => i.docId),
    [4105],
  );
  assert.equal(store.items[0].sampleSize, 5);
  assert.equal(store.items[0].comparable, true);
  assert.equal(store.items[0].propositionAgreement, 0);
  assert.equal(store.items[0].relationAgreement, 1);
  assert.equal(store.items[0].itemAgreement, 0.83);
});

test('UC18-QS04/05：使用服务端阈值，样本不足仍展示有效比率，区分零值与空值', async () => {
  assert.equal(isStatItemComparable({ sampleSize: 4, comparable: true }), false);
  assert.equal(isStatItemComparable({ sampleSize: 5, comparable: true }), true);
  assert.equal(isStatItemComparable({ sampleSize: 5, comparable: false }), false);
  assert.equal(isStatItemComparable({ sampleSize: 5, comparable: true, threshold: 10 }), false);

  const nullCell = formatAgreementCell(null);
  assert.equal(nullCell.kind, 'empty');
  assert.equal(nullCell.display.includes('%'), false, 'null 严禁展示为 0% 或含 %');
  assert.equal(nullCell.percentValue, null);

  const zeroCell = formatAgreementCell(0);
  assert.equal(zeroCell.kind, 'rate');
  assert.equal(zeroCell.display, '0.00%');
  assert.equal(zeroCell.rawDecimal, '0.00');

  const midCell = formatAgreementCell(0.83);
  assert.equal(midCell.kind, 'rate');
  assert.equal(midCell.display, '83.00%');
  assert.equal(midCell.rawDecimal, '0.83');

  const fullCell = formatAgreementCell(1);
  assert.equal(fullCell.kind, 'rate');
  assert.equal(fullCell.display, '100.00%');
  assert.equal(fullCell.rawDecimal, '1.00');

  // 2) 通过 Store + MSW 验证 doc 4106 (sampleSize=4)、doc 4105 (sampleSize=5 含 0/1/0.83)、doc 4201 (零关系 relationAgreement=null)
  const store = useQualityStatsStore();
  assert.equal(await store.setDimension('DOC'), true);

  const doc4106 = store.items.find((i) => i.docId === 4106)!;
  assert.equal(doc4106.sampleSize, 4);
  assert.equal(doc4106.comparable, false);
  assert.equal(formatAgreementCell(doc4106.propositionAgreement).display, '50.00%');
  assert.equal(formatComparableBadge(doc4106), '样本不足（< 5）');
  assert.equal(doc4106.propositionAgreement, 0.5);
  assert.equal(doc4106.relationAgreement, null);
  assert.equal(doc4106.itemAgreement, null);
  assert.equal(formatAgreementCell(doc4106.itemAgreement).display.includes('%'), false);

  const doc4105 = store.items.find((i) => i.docId === 4105)!;
  assert.equal(doc4105.sampleSize, 5);
  assert.equal(doc4105.comparable, true);
  assert.equal(formatAgreementCell(doc4105.propositionAgreement).display, '0.00%');
  assert.equal(formatAgreementCell(doc4105.relationAgreement).display, '100.00%');
  assert.equal(formatAgreementCell(doc4105.itemAgreement).display, '83.00%');

  const doc4201 = store.items.find((i) => i.docId === 4201)!;
  assert.equal(doc4201.sampleSize, 12);
  assert.equal(doc4201.comparable, true);
  assert.equal(doc4201.relationAgreement, null);
  assert.equal(formatAgreementCell(doc4201.relationAgreement).kind, 'empty');
  assert.equal(formatAgreementCell(doc4201.relationAgreement).display.includes('%'), false);
});

test('UC18-筛选校验、无数据/404/请求失败区分与竞态旧响应隔离', async () => {
  let apiHits = 0;
  server.use(
    http.get('/api/v1/quality/stats', () => {
      apiHits += 1;
      return undefined;
    }),
  );

  // 1) 参数校验：非法日期、起止倒置、非法 taskId 均在发请求前拦截（0 次请求）
  assert.equal(
    validateQualityStatsFilter({ taskIdInput: '0', from: '', to: '', dimension: 'TASK' }).error?.code,
    9002,
  );
  assert.equal(
    validateQualityStatsFilter({ taskIdInput: '1.5', from: '', to: '', dimension: 'TASK' }).error?.code,
    9002,
  );
  assert.equal(
    validateQualityStatsFilter({ taskIdInput: '', from: '2026-02-30', to: '', dimension: 'TASK' }).error?.code,
    9002,
  );
  assert.equal(
    validateQualityStatsFilter({ taskIdInput: '', from: '2026-12-25', to: '2026-12-20', dimension: 'TASK' }).error?.code,
    9002,
  );

  const store = useQualityStatsStore();
  store.from = '2026-12-25';
  store.to = '2026-12-20';
  assert.equal(await store.fetchStats(), false);
  assert.equal(store.lastErrorCode, 9002);
  assert.match(store.lastError, /不能晚于/);
  assert.equal(apiHits, 0);

  // 2) 无数据（合法日期区间无定稿记录）-> hasLoaded=true、lastError=''、items=[]
  store.from = '2025-01-01';
  store.to = '2025-01-31';
  assert.equal(await store.fetchStats(), true);
  assert.equal(store.lastError, '');
  assert.deepEqual(store.items, []);

  // 3) 404/9003（统计接口尚未上线）与 500 请求失败区分
  store.from = '';
  store.to = '';
  server.use(
    http.get('/api/v1/quality/stats', () =>
      HttpResponse.json({ code: 9003, message: '请求的资源不存在', data: null }, { status: 404 }),
    { once: true }),
  );
  assert.equal(await store.fetchStats(), false);
  assert.match(store.serviceUnavailableNotice, /尚未开放/);
  assert.equal(store.stats, null);

  server.use(
    http.get('/api/v1/quality/stats', () =>
      HttpResponse.json({ code: 9001, message: '统计查询异常', data: null }, { status: 500 }),
    { once: true }),
  );
  assert.equal(await store.fetchStats(), false);
  assert.equal(store.serviceUnavailableNotice, '');
  assert.equal(store.lastErrorCode, 9001);
  assert.match(store.lastError, /统计查询异常/);

  // 4) 快速切换筛选条件：先发起慢 TASK 请求，再切到快 DOC 请求，旧响应迟到不得覆盖新结果
  const slowTaskGate = deferred<void>();
  let slowTaskIntercepted = false;
  server.use(
    http.get('/api/v1/quality/stats', async ({ request }) => {
      const url = new URL(request.url);
      if (url.searchParams.get('dimension') === 'TASK' && !slowTaskIntercepted) {
        slowTaskIntercepted = true;
        await slowTaskGate.promise;
      }
      return undefined;
    }),
  );

  const slowPromise = store.setDimension('TASK');
  while (!slowTaskIntercepted) {
    await new Promise((r) => setTimeout(r, 10));
  }
  const fastResult = await store.setDimension('DOC');
  assert.equal(fastResult, true);
  assert.equal(store.$state.stats?.dimension, 'DOC');
  assert.equal(store.loading, false);

  slowTaskGate.resolve();
  assert.equal(await slowPromise, false);
  assert.equal(store.$state.stats?.dimension, 'DOC');
  assert.equal(
    (store.$state.stats?.items ?? []).every((i) => i.docId !== null),
    true,
  );
});

test('UC18-复审1：非法筛选清空旧表并隔离在途旧响应、退出/换号/切角色即时清零、不可比文案准确且无 0% 残留', async () => {
  const authTokensSeen: Array<string | null> = [];
  server.use(
    http.post('/api/v1/auth/login', async ({ request }) => {
      const body = (await request.json()) as { loginName?: string; roleCode?: string };
      if (body.loginName === 'accountA') {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            token: 'token.accountA.ADJUDICATOR',
            expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
            activeRole: body.roleCode ?? 'ADJUDICATOR',
            user: {
              userId: 301,
              loginName: 'accountA',
              displayName: '账号甲',
              userType: 'J',
              roles: ['ADJUDICATOR', 'ADMIN'],
            },
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          token: 'token.accountB.ADMIN',
          expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
          activeRole: body.roleCode ?? 'ADMIN',
          user: {
            userId: 302,
            loginName: 'accountB',
            displayName: '账号乙',
            userType: 'A',
            roles: ['ADMIN'],
          },
        },
      });
    }),
    http.get('/api/v1/quality/stats', ({ request }) => {
      const auth = request.headers.get('Authorization');
      authTokensSeen.push(auth);
      if (auth === 'Bearer token.accountA.ADJUDICATOR') {
        return HttpResponse.json({
          code: 0,
          message: '成功',
          data: {
            dimension: 'TASK',
            taskId: 33,
            from: null,
            to: null,
            computedAt: '2026-12-22T18:00:00Z',
            items: [
              {
                docId: null,
                annotatorIds: [666, 667],
                propositionAgreement: 0.91,
                relationAgreement: 0.85,
                itemAgreement: 0.88,
                sampleSize: 20,
                comparable: true,
              },
            ],
          },
        });
      }
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          dimension: 'TASK',
          taskId: 88,
          from: null,
          to: null,
          computedAt: '2026-12-22T18:05:00Z',
          items: [
            {
              docId: null,
              annotatorIds: [901, 902],
              propositionAgreement: 0.72,
              relationAgreement: 0.68,
              itemAgreement: 0.7,
              sampleSize: 15,
              comparable: true,
            },
          ],
        },
      });
    }),
  );

  const authStore = useAuthStore();
  const store = useQualityStatsStore();
  const currentStats = () => store.$state.stats;

  // 1) 账号甲登录查询成功 -> 输入非法 taskId=0 并切换文书维度 -> 必须清空旧表，不发新请求
  await authStore.login('accountA', 'secret', 'ADJUDICATOR');
  assert.equal(await store.fetchStats(), true);
  assert.equal(currentStats()?.taskId, 33);
  assert.deepEqual(store.items[0].annotatorIds, [666, 667]);
  const hitsAfterA = authTokensSeen.length;

  store.taskIdInput = '0';
  assert.equal(await store.setDimension('DOC'), false);
  assert.equal(store.lastErrorCode, 9002);
  assert.equal(currentStats(), null);
  assert.deepEqual(store.items, []);
  assert.equal(store.hasLoaded, false);
  assert.equal(authTokensSeen.length, hitsAfterA);

  // 2) 同账号切换角色（ADJUDICATOR -> ADMIN）：同步清空非法筛选与错误提示
  authStore.chooseRole('ADMIN');
  assert.equal(store.taskIdInput, '');
  assert.equal(currentStats(), null);
  assert.equal(store.lastError, '');
  assert.equal(store.dimension, 'TASK');

  // 3) 非法筛选中断在途合法查询 -> 迟到合法响应不得回写旧表
  authStore.chooseRole('ADJUDICATOR');
  const slowInvalidGate = deferred<void>();
  let slowInvalidHit = false;
  server.use(
    http.get('/api/v1/quality/stats', async () => {
      slowInvalidHit = true;
      await slowInvalidGate.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          dimension: 'TASK',
          taskId: 33,
          from: null,
          to: null,
          computedAt: '2026-12-22T18:01:00Z',
          items: [
            {
              docId: null,
              annotatorIds: [666, 667],
              propositionAgreement: 0.9,
              relationAgreement: 0.9,
              itemAgreement: 0.9,
              sampleSize: 12,
              comparable: true,
            },
          ],
        },
      });
    }, { once: true }),
  );

  const inFlightBeforeInvalid = store.fetchStats();
  while (!slowInvalidHit) {
    await new Promise((r) => setTimeout(r, 10));
  }
  store.from = '2026-12-25';
  store.to = '2026-12-20';
  assert.equal(await store.fetchStats(), false);
  assert.equal(store.lastErrorCode, 9002);
  assert.equal(currentStats(), null);

  slowInvalidGate.resolve();
  assert.equal(await inFlightBeforeInvalid, false);
  assert.equal(currentStats(), null);
  assert.deepEqual(store.items, []);

  // 4) 在途合法查询遇到退出登录，并同标签页换账号乙登录 -> 甲数据与筛选零残留，乙独立查询自身数据
  store.from = '';
  store.to = '';
  const slowLogoutGate = deferred<void>();
  let slowLogoutHit = false;
  server.use(
    http.get('/api/v1/quality/stats', async () => {
      slowLogoutHit = true;
      await slowLogoutGate.promise;
      return HttpResponse.json({
        code: 0,
        message: '成功',
        data: {
          dimension: 'TASK',
          taskId: 33,
          from: null,
          to: null,
          computedAt: '2026-12-22T18:02:00Z',
          items: [
            {
              docId: null,
              annotatorIds: [666, 667],
              propositionAgreement: 0.9,
              relationAgreement: 0.9,
              itemAgreement: 0.9,
              sampleSize: 12,
              comparable: true,
            },
          ],
        },
      });
    }, { once: true }),
  );

  const inFlightBeforeLogout = store.fetchStats();
  while (!slowLogoutHit) {
    await new Promise((r) => setTimeout(r, 10));
  }
  authStore.logout();
  assert.equal(currentStats(), null);
  assert.equal(store.loading, false);
  assert.equal(store.taskIdInput, '');

  slowLogoutGate.resolve();
  assert.equal(await inFlightBeforeLogout, false);
  assert.equal(currentStats(), null);

  await authStore.login('accountB', 'secret', 'ADMIN');
  assert.equal(currentStats(), null);
  assert.equal(store.taskIdInput, '');
  const hitsBeforeB = authTokensSeen.length;
  assert.equal(await store.fetchStats(), true);
  assert.equal(authTokensSeen.length, hitsBeforeB + 1);
  assert.equal(authTokensSeen[authTokensSeen.length - 1], 'Bearer token.accountB.ADMIN');
  assert.equal(currentStats()?.taskId, 88);
  assert.deepEqual(currentStats()?.items[0]?.annotatorIds, [901, 902]);

  // 阈值可配置，样本不足只影响标记，保留服务端的数值。
  assert.equal(formatComparableBadge({ sampleSize: 10, comparable: false }), '不可比');
  assert.equal(formatComparableBadge({ sampleSize: 9, comparable: false, threshold: 10 }), '样本不足（< 10）');
  assert.equal(formatComparableBadge({ sampleSize: 10, comparable: true, threshold: 10 }), '可比（≥ 10）');
  assert.equal(formatAgreementCell(0.5).display, '50.00%');

  const viewSource = readFileSync(
    path.resolve(process.cwd(), 'src/views/adjudication/AdjudicationStatsView.vue'),
    'utf8',
  );
  const templatePart = viewSource.slice(viewSource.indexOf('<template>'), viewSource.indexOf('</template>'));
  assert.equal(templatePart.includes('0%'), false, 'QualityStatsView 固定文案不应出现 0%');

  // 6) 默认 MSW 权限与裁定者范围隔离：裁定者乙仅见本人负责文书 4201，非授权角色（标注员）返回 403/1002
  server.resetHandlers();
  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.adjudicator2.ADJUDICATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ADJUDICATOR',
      user: { userId: 302, loginName: 'adjudicator2', displayName: '裁定者乙', userType: 'J', roles: ['ADJUDICATOR'] },
    }),
  );
  setActivePinia(createPinia());
  const adj2Store = useQualityStatsStore();
  assert.equal(await adj2Store.setDimension('DOC'), true);
  assert.deepEqual(
    adj2Store.items.map((i) => i.docId),
    [4201],
  );

  storage.set(
    'xilitai.session',
    JSON.stringify({
      token: 'mock.annotator.ANNOTATOR.1',
      expiresAt: new Date(Date.now() + 3600 * 1000).toISOString(),
      activeRole: 'ANNOTATOR',
      user: { userId: 2, loginName: 'annotator', displayName: '标注员甲', userType: 'N', roles: ['ANNOTATOR'] },
    }),
  );
  setActivePinia(createPinia());
  const annStore = useQualityStatsStore();
  assert.equal(await annStore.fetchStats(), false);
  assert.equal(annStore.lastErrorCode, 1002);
  assert.equal(annStore.$state.stats, null);
});

test('UC18 服务端阈值覆盖默认值，低样本保留已有一致率并区分空值', async () => {
  server.use(http.get('/api/v1/quality/stats', () => HttpResponse.json({
    code: 0,
    data: {
      dimension: 'TASK', comparableThreshold: 10,
      items: [{ sampleSize: 7, comparable: false, propositionAgreement: 0, relationAgreement: null }],
    },
  })));
  const store = useQualityStatsStore();
  assert.ok(await store.fetchStats());
  const row = store.items[0];
  assert.equal(formatComparableBadge(row), '样本不足（< 10）');
  assert.equal(formatAgreementCell(row.propositionAgreement).display, '0.00%');
  assert.equal(formatAgreementCell(row.relationAgreement).display, '暂无数据');
});
