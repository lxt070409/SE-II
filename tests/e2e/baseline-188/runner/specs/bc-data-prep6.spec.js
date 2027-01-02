// @ts-check
// C 域数据准备脚本（第六批）：新建 task6 并构造 doc 8「关系轮冲突」数据线
// 用途：为 c-adjudication.spec.js 里依赖「关系轮冲突」的 skip 条目备好真实数据。
// 运行：npx playwright test specs/bc-data-prep6.spec.js --project=edge
// 说明：通过后端 API 按业务顺序构造，可重复执行（幂等靠「已存在/已推进则跳过」守卫）。
//       账号口令从环境变量读取（不落盘明文）：
//         BC_PW_ADMIN / BC_PW_JIA / BC_PW_YI / BC_PW_DING
//
// 数据线设计：
//   - doc 8（task6）：「关系轮冲突待裁定」态 —— 切分 → 统一切分 → 甲乙命题一致 → 甲乙提交
//     → 丁命题定稿 → 甲提交关系 R1=S(fp→fp)、乙提交关系 R1=A(fp→fp)（类型+方向冲突）
//     → 甲乙提交关系轮 → 停在关系轮「冲突待裁定」，复现关系裁定 SELECT/NEW、成环/自环/悬空/I类成员校验等。
//   - doc 7（task5）：已由本脚本推进到「关系轮已裁定清零（可冻结）」，供 B-128 冻结用。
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

// doc 8 原文（34 字符，句号在 18、33）
const DOC8_TEXT = '本院认为，双方签订的借款合同依法成立。被告未按约归还本金，构成违约。';
const DOC8_CASE_NO = '(2026)京0105民初5001号';
const DOC8_SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 19 },
  { id: 's2', charStart: 19, charEnd: 34 },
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

test.describe('C 域数据准备（第六批：关系轮冲突线）', () => {
  test('新建 task6 并构造 doc 8 关系轮冲突态', async () => {
    const api = await pwRequest.newContext({ baseURL: BASE });

    const adminToken = await loginToken(api, ACCOUNTS.admin);
    const jiaToken = await loginToken(api, ACCOUNTS.jia);
    const yiToken = await loginToken(api, ACCOUNTS.yi);
    const dingToken = await loginToken(api, ACCOUNTS.ding);

    // ── 阶段 1：创建 task6（DRAFT）—— 幂等 ──
    const TASK_TITLE = 'C 域关系轮冲突数据线任务（验收）';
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
          cause: '借款合同纠纷',
          description: 'C 域 188 基线验收用关系轮冲突数据线',
          guideVersion: 'GUIDE-2026.1',
          startAt: '2026-12-01T09:00:00',
          endAt: '2026-12-31T23:59:59',
        },
      });
      expect(createResp.ok(), '创建 task6 应成功').toBeTruthy();
      TASK_ID = (await createResp.json()).data.taskId;
    }
    expect(TASK_ID, 'task6 应有 id').not.toBeNull();

    // ── 阶段 2：导入 doc8（幂等）──
    const docListResp = await api.get(API + `/tasks/${TASK_ID}/documents`, {
      headers: authHeaders(adminToken),
    });
    const docList = (await docListResp.json()).data;
    let DOC8_ID = (docList.items ?? docList.list ?? []).find((d) => d.caseNo === DOC8_CASE_NO)?.docId ?? null;
    if (DOC8_ID == null) {
      const impResp = await api.post(API + `/tasks/${TASK_ID}/documents`, {
        headers: authHeaders(adminToken),
        data: { text: DOC8_TEXT, caseNo: DOC8_CASE_NO, cause: '借款合同纠纷', court: '北京市朝阳区人民法院', docVersion: 'V1' },
      });
      expect(impResp.ok(), '导入 doc8 应成功').toBeTruthy();
      DOC8_ID = (await impResp.json()).data.docId;
    }

    // ── 阶段 3：确认提取 doc8 ──
    const extResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC8_ID}/extract`, {
      headers: authHeaders(adminToken),
    });
    const ext = (await extResp.json()).data;
    if (ext.extractStatus !== 'CONFIRMED') {
      const confirmResp = await api.put(API + `/tasks/${TASK_ID}/documents/${DOC8_ID}/extract`, {
        headers: authHeaders(adminToken),
        data: { charStart: 0, charEnd: DOC8_TEXT.length, text: DOC8_TEXT },
      });
      expect(confirmResp.ok(), '确认 doc8 提取应成功').toBeTruthy();
      expect((await confirmResp.json()).code).toBe(0);
    }

    // ── 阶段 4：分配 doc8（甲乙丁）—— 幂等 ──
    const assignCheckResp = await api.get(API + `/tasks/${TASK_ID}/assignments`, {
      headers: authHeaders(adminToken),
    });
    const assignList = (await assignCheckResp.json()).data;
    const assignItems = assignList.items ?? assignList.assignments ?? assignList.list ?? [];
    const hasDoc8 = assignItems.some((a) => a.docId === DOC8_ID);
    if (!hasDoc8) {
      const assignResp = await api.post(API + `/tasks/${TASK_ID}/assignments`, {
        headers: authHeaders(adminToken),
        data: { assignments: [{ docId: DOC8_ID, annotatorIds: [UID.jia, UID.yi], adjudicatorId: UID.ding }] },
      });
      expect(assignResp.ok(), '分配 doc8 应成功').toBeTruthy();
      expect((await assignResp.json()).code).toBe(0);
    }

    // ── 阶段 5：发布 task6 —— 幂等 ──
    const taskResp = await api.get(API + `/tasks/${TASK_ID}`, { headers: authHeaders(adminToken) });
    const taskStatus = (await taskResp.json()).data.status;
    if (taskStatus !== 'ACTIVE') {
      const pubResp = await api.post(API + `/tasks/${TASK_ID}/publish`, {
        headers: authHeaders(adminToken),
      });
      expect(pubResp.ok(), '发布 task6 应成功').toBeTruthy();
      expect((await pubResp.json()).code).toBe(0);
    }

    // ── 幂等守卫：doc8 已进关系轮（round=2）则跳过后续 ──
    const compResp = await api.get(API + `/documents/${DOC8_ID}/comparison`, {
      headers: authHeaders(dingToken),
    });
    const compBody = await compResp.json();
    if (compBody.data?.round === 2 || compBody.data?.stage === 'FROZEN') {
      await api.dispose();
      console.log('[bc-data-prep6] doc8 已在关系轮/已冻结，跳过构造');
      return;
    }

    // ── 阶段 6：doc8 走「切分 → 统一切分 → 命题一致 → 提交 → 丁定稿」──
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC8_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: DOC8_SEGMENTS },
      });
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc8 ' + name + ' 切分应成功').toBeTruthy();
    }
    await api.post(API + `/documents/${DOC8_ID}/segmentation`, {
      headers: authHeaders(dingToken),
      data: { expectedVersions: { [UID.jia]: 1, [UID.yi]: 1 }, segments: DOC8_SEGMENTS },
    });
    const segResp = await api.get(API + `/documents/${DOC8_ID}/segments`, {
      headers: authHeaders(jiaToken),
    });
    const segBody = await segResp.json();
    const u = segBody.data.segments;
    if (u.length === 2) {
      const props = [
        { id: 'p1', code: 'P1', segmentId: u[0].id, text: DOC8_TEXT.slice(u[0].charStart, u[0].charEnd), labelCode: 'SF', subLabelCode: null },
        { id: 'p2', code: 'P2', segmentId: u[1].id, text: DOC8_TEXT.slice(u[1].charStart, u[1].charEnd), labelCode: 'GF', subLabelCode: null },
      ];
      for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
        const resp = await api.put(API + `/documents/${DOC8_ID}/propositions`, {
          headers: authHeaders(token),
          data: { expectedVersion: 2, propositions: props },
        });
        if (resp.status() === 400 || resp.status() === 409) continue;
        expect(resp.ok(), 'doc8 ' + name + ' 命题应成功').toBeTruthy();
      }
    }
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.post(API + `/documents/${DOC8_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 3, round: 'PROPOSITION' },
      });
      if (!resp.ok() && resp.status() !== 409) {
        console.log('[debug] doc8 ' + name + ' 命题提交失败 status=' + resp.status());
      }
    }
    await api.post(API + `/documents/${DOC8_ID}/proposition-freeze`, {
      headers: authHeaders(dingToken),
    });

    // ── 阶段 7：甲乙提交关系（甲 S、乙 A，制造类型+方向冲突）──
    const relWbResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC8_ID}/workbench`, {
      headers: authHeaders(jiaToken),
    });
    const relWb = (await relWbResp.json()).data;
    const fpProps = relWb.propositions;
    expect(fpProps.length).toBeGreaterThanOrEqual(2);

    // 甲：R1 = S(fp1 → fp2)
    const jiaRelResp = await api.put(API + `/documents/${DOC8_ID}/relations`, {
      headers: authHeaders(jiaToken),
      data: {
        expectedVersion: relWb.version,
        relations: [{ id: 'r1', code: 'R1', type: 'S', fromRef: { kind: 'PROPOSITION', id: fpProps[0].id }, toRef: { kind: 'PROPOSITION', id: fpProps[1].id } }],
      },
    });
    if (jiaRelResp.status() !== 400 && jiaRelResp.status() !== 409) {
      expect(jiaRelResp.ok(), 'doc8 甲关系应成功').toBeTruthy();
    }
    // 乙：R1 = A(fp2 → fp1)（类型+方向冲突）
    const yiWbResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC8_ID}/workbench`, {
      headers: authHeaders(yiToken),
    });
    const yiWb = (await yiWbResp.json()).data;
    const yiRelResp = await api.put(API + `/documents/${DOC8_ID}/relations`, {
      headers: authHeaders(yiToken),
      data: {
        expectedVersion: yiWb.version,
        relations: [{ id: 'r1', code: 'R1', type: 'A', fromRef: { kind: 'PROPOSITION', id: fpProps[1].id }, toRef: { kind: 'PROPOSITION', id: fpProps[0].id } }],
      },
    });
    if (yiRelResp.status() !== 400 && yiRelResp.status() !== 409) {
      expect(yiRelResp.ok(), 'doc8 乙关系应成功').toBeTruthy();
    }

    // ── 阶段 8：甲乙提交关系轮 ──
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const wbResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC8_ID}/workbench`, {
        headers: authHeaders(token),
      });
      const wb = (await wbResp.json()).data;
      const resp = await api.post(API + `/documents/${DOC8_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: wb.version, round: 'RELATION' },
      });
      if (resp.status() !== 409 && !resp.ok()) {
        console.log('[debug] doc8 ' + name + ' 关系提交失败 status=' + resp.status());
      }
    }

    await api.dispose();
    console.log(`[bc-data-prep6] task6(${TASK_ID}) 发布完成；doc8(${DOC8_ID}) 关系轮冲突态构造完成`);
  });
});
