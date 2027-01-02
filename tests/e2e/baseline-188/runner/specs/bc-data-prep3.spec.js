// @ts-check
// B 域数据准备脚本（第三批）：新建 task4 并构造「命题可编辑态」与「切分可编辑态」两条数据线
// 用途：为 b-workbench.spec.js 里依赖「切分阶段」与「命题阶段可编辑」的 skip 条目备好真实数据。
// 运行：npx playwright test specs/bc-data-prep3.spec.js --project=edge
// 说明：通过后端 API 按业务顺序构造，幂等靠「已存在/已推进则跳过」守卫。
//       账号口令从环境变量读取（不落盘明文）：
//         BC_PW_ADMIN / BC_PW_JIA / BC_PW_YI / BC_PW_DING
//
// 数据线设计：
//   - task4（新建，DRAFT→ACTIVE）：
//     - doc5：「命题可编辑态」—— 切分 → 统一切分 → 甲乙命题（不提交），停在命题轮 DRAFT，
//       复现命题标注/草稿隔离/提交/撤回/过期版本等可编辑交互。
//     - doc6：「切分可编辑态」—— 甲乙切分（不统一切分），停在切分轮 DRAFT，
//       复现切分版本/切分保存/引号落刀/同版本竞争等。
import { test, expect, request as pwRequest } from '@playwright/test';

const BASE = process.env.BASE_URL ?? 'http://localhost:5173';
const API = BASE + '/api/v1';

const ACCOUNTS = {
  admin: { loginName: 'admin', password: process.env.BC_PW_ADMIN ?? '' },
  jia: { loginName: 'annotator', password: process.env.BC_PW_JIA ?? '' },
  yi: { loginName: 'annotator2', password: process.env.BC_PW_YI ?? '' },
  ding: { loginName: 'adjudicator', password: process.env.BC_PW_DING ?? '' },
};

const UID = { jia: 2, yi: 6, ding: 3 };

// doc5 原文（56 字符，句号在 29、55）
const DOC5_TEXT = '本院认为，原告主张的利息计算方式符合合同约定，本院予以采纳。被告抗辩称已支付部分本金，但未能举证，本院不予支持。';
const DOC5_CASE_NO = '(2026)京0105民初3001号';
const DOC5_SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 30 },
  { id: 's2', charStart: 30, charEnd: 56 },
];

// doc6 原文（38 字符，含「合同解除」引号；句号在 24、37）
const DOC6_TEXT = '本院认为，「合同解除」的效力自通知到达对方时发生。被告未按约履行，构成违约。';
const DOC6_CASE_NO = '(2026)京0105民初3002号';
const DOC6_SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 25 },
  { id: 's2', charStart: 25, charEnd: 38 },
];

async function loginToken(api, account) {
  expect(account.password, account.loginName + ' 口令未设置（环境变量）').not.toBe('');
  const resp = await api.post(API + '/auth/login', {
    data: { loginName: account.loginName, password: account.password },
  });
  expect(resp.ok(), account.loginName + ' 登录失败').toBeTruthy();
  const body = await resp.json();
  expect(body.code).toBe(0);
  return body.data.token;
}

function authHeaders(token) {
  return { Authorization: 'Bearer ' + token };
}

test.describe('BC 数据准备（第三批：命题可编辑 + 切分可编辑线）', () => {
  test('新建 task4 并构造 doc5 命题可编辑态 + doc6 切分可编辑态', async () => {
    const api = await pwRequest.newContext({ baseURL: BASE });

    const adminToken = await loginToken(api, ACCOUNTS.admin);
    const jiaToken = await loginToken(api, ACCOUNTS.jia);
    const yiToken = await loginToken(api, ACCOUNTS.yi);
    const dingToken = await loginToken(api, ACCOUNTS.ding);

    // ─────────────────────────────────────────────────────────────
    // 阶段 1：创建 task4（DRAFT）—— 幂等：已存在同名任务则复用
    // ─────────────────────────────────────────────────────────────
    const TASK_TITLE = 'B 域可编辑态数据线任务（验收）';
    let TASK_ID = null;
    const taskListResp = await api.get(API + '/tasks?size=100', { headers: authHeaders(adminToken) });
    const taskList = (await taskListResp.json()).data;
    for (const t of (taskList.items ?? taskList.list ?? [])) {
      if (t.title === TASK_TITLE) { TASK_ID = t.taskId; break; }
    }
    if (TASK_ID == null) {
      const createResp = await api.post(API + '/tasks', {
        headers: authHeaders(adminToken),
        data: {
          title: TASK_TITLE,
          cause: '买卖合同纠纷',
          description: 'B 域 188 基线验收用可编辑态数据线',
          guideVersion: 'GUIDE-2026.1',
          startAt: '2026-12-01T09:00:00',
          endAt: '2026-12-31T23:59:59',
        },
      });
      expect(createResp.ok(), '创建 task4 应成功').toBeTruthy();
      TASK_ID = (await createResp.json()).data.taskId;
    }
    expect(TASK_ID, 'task4 应有 id').not.toBeNull();

    // ─────────────────────────────────────────────────────────────
    // 阶段 2：导入 doc5、doc6（幂等：已存在同案号则复用）
    // ─────────────────────────────────────────────────────────────
    const docListResp = await api.get(API + `/tasks/${TASK_ID}/documents`, {
      headers: authHeaders(adminToken),
    });
    const docList = (await docListResp.json()).data;
    const findDoc = (caseNo) => (docList.items ?? docList.list ?? []).find((d) => d.caseNo === caseNo);

    let DOC5_ID = findDoc(DOC5_CASE_NO)?.docId ?? null;
    if (DOC5_ID == null) {
      const impResp = await api.post(API + `/tasks/${TASK_ID}/documents`, {
        headers: authHeaders(adminToken),
        data: { text: DOC5_TEXT, caseNo: DOC5_CASE_NO, cause: '买卖合同纠纷', court: '北京市朝阳区人民法院', docVersion: 'V1' },
      });
      expect(impResp.ok(), '导入 doc5 应成功').toBeTruthy();
      DOC5_ID = (await impResp.json()).data.docId;
    }

    let DOC6_ID = findDoc(DOC6_CASE_NO)?.docId ?? null;
    if (DOC6_ID == null) {
      const impResp = await api.post(API + `/tasks/${TASK_ID}/documents`, {
        headers: authHeaders(adminToken),
        data: { text: DOC6_TEXT, caseNo: DOC6_CASE_NO, cause: '买卖合同纠纷', court: '北京市朝阳区人民法院', docVersion: 'V1' },
      });
      expect(impResp.ok(), '导入 doc6 应成功').toBeTruthy();
      DOC6_ID = (await impResp.json()).data.docId;
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 3：确认提取 doc5、doc6
    // ─────────────────────────────────────────────────────────────
    for (const [docId, text] of [[DOC5_ID, DOC5_TEXT], [DOC6_ID, DOC6_TEXT]]) {
      const extResp = await api.get(API + `/tasks/${TASK_ID}/documents/${docId}/extract`, {
        headers: authHeaders(adminToken),
      });
      const ext = (await extResp.json()).data;
      if (ext.extractStatus !== 'CONFIRMED') {
        const confirmResp = await api.put(API + `/tasks/${TASK_ID}/documents/${docId}/extract`, {
          headers: authHeaders(adminToken),
          data: { charStart: 0, charEnd: text.length, text },
        });
        expect(confirmResp.ok(), '确认 doc' + docId + ' 提取应成功').toBeTruthy();
        expect((await confirmResp.json()).code).toBe(0);
      }
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 4：分配 doc5、doc6（甲乙丁）—— 幂等
    // ─────────────────────────────────────────────────────────────
    const assignCheckResp = await api.get(API + `/tasks/${TASK_ID}/assignments`, {
      headers: authHeaders(adminToken),
    });
    const assignList = (await assignCheckResp.json()).data;
    const assignItems = assignList.items ?? assignList.assignments ?? assignList.list ?? [];
    const hasDoc5 = assignItems.some((a) => a.docId === DOC5_ID);
    const hasDoc6 = assignItems.some((a) => a.docId === DOC6_ID);
    if (!hasDoc5 || !hasDoc6) {
      const assignResp = await api.post(API + `/tasks/${TASK_ID}/assignments`, {
        headers: authHeaders(adminToken),
        data: {
          assignments: [
            { docId: DOC5_ID, annotatorIds: [UID.jia, UID.yi], adjudicatorId: UID.ding },
            { docId: DOC6_ID, annotatorIds: [UID.jia, UID.yi], adjudicatorId: UID.ding },
          ],
        },
      });
      expect(assignResp.ok(), '分配 doc5/doc6 应成功').toBeTruthy();
      expect((await assignResp.json()).code).toBe(0);
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 5：发布 task4 —— 幂等
    // ─────────────────────────────────────────────────────────────
    const taskResp = await api.get(API + `/tasks/${TASK_ID}`, { headers: authHeaders(adminToken) });
    const taskStatus = (await taskResp.json()).data.status;
    if (taskStatus !== 'ACTIVE') {
      const pubResp = await api.post(API + `/tasks/${TASK_ID}/publish`, {
        headers: authHeaders(adminToken),
      });
      expect(pubResp.ok(), '发布 task4 应成功').toBeTruthy();
      expect((await pubResp.json()).code).toBe(0);
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 6：doc5 走「切分 → 统一切分 → 命题（不提交）」，停在命题轮 DRAFT
    // ─────────────────────────────────────────────────────────────
    // 6.1 甲乙切分 doc5
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC5_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: DOC5_SEGMENTS },
      });
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc5 ' + name + ' 切分应成功').toBeTruthy();
    }
    // 6.2 丁统一切分 doc5
    await api.post(API + `/documents/${DOC5_ID}/segmentation`, {
      headers: authHeaders(dingToken),
      data: { expectedVersions: { [UID.jia]: 1, [UID.yi]: 1 }, segments: DOC5_SEGMENTS },
    });
    // 6.3 读统一切分后片段，甲乙命题（不提交，停在 DRAFT）
    const seg5Resp = await api.get(API + `/documents/${DOC5_ID}/segments`, {
      headers: authHeaders(jiaToken),
    });
    const seg5Body = await seg5Resp.json();
    const u5 = seg5Body.data.segments;
    if (u5.length === 2) {
      // 甲乙命题不同，用于验证「命题草稿隔离」：甲 P1=SF/P2=GF，乙 P1=GM/P2=SM
      const jiaProps = [
        { id: 'p1', code: 'P1', segmentId: u5[0].id, text: DOC5_TEXT.slice(u5[0].charStart, u5[0].charEnd), labelCode: 'SF', subLabelCode: null },
        { id: 'p2', code: 'P2', segmentId: u5[1].id, text: DOC5_TEXT.slice(u5[1].charStart, u5[1].charEnd), labelCode: 'GF', subLabelCode: null },
      ];
      const yiProps = [
        { id: 'p1', code: 'P1', segmentId: u5[0].id, text: DOC5_TEXT.slice(u5[0].charStart, u5[0].charEnd), labelCode: 'GM', subLabelCode: 'GM-L' },
        { id: 'p2', code: 'P2', segmentId: u5[1].id, text: DOC5_TEXT.slice(u5[1].charStart, u5[1].charEnd), labelCode: 'SM', subLabelCode: null },
      ];
      const jiaResp = await api.put(API + `/documents/${DOC5_ID}/propositions`, {
        headers: authHeaders(jiaToken),
        data: { expectedVersion: 2, propositions: jiaProps },
      });
      if (jiaResp.status() !== 400 && jiaResp.status() !== 409) {
        expect(jiaResp.ok(), 'doc5 甲命题应成功').toBeTruthy();
      }
      const yiResp = await api.put(API + `/documents/${DOC5_ID}/propositions`, {
        headers: authHeaders(yiToken),
        data: { expectedVersion: 2, propositions: yiProps },
      });
      if (yiResp.status() !== 400 && yiResp.status() !== 409) {
        expect(yiResp.ok(), 'doc5 乙命题应成功').toBeTruthy();
      }
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 7：doc6 走「切分（不统一切分）」，停在切分轮 DRAFT
    // ─────────────────────────────────────────────────────────────
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC6_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: DOC6_SEGMENTS },
      });
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc6 ' + name + ' 切分应成功').toBeTruthy();
    }

    await api.dispose();
    console.log(`[bc-data-prep3] task4(${TASK_ID}) 发布完成；doc5(${DOC5_ID}) 命题可编辑态、doc6(${DOC6_ID}) 切分可编辑态构造完成`);
  });
});
