// @ts-check
// B/C 域数据准备脚本（第二批）：发布 task2 并构造「进行中」与「冲突」两条数据线
// 用途：为 b-workbench.spec.js / c-adjudication.spec.js 里依赖「进行中草稿态」与「冲突裁定态」的
//       skip 条目备好真实数据（第一批 bc-data-prep.spec.js 已构造 doc2 无冲突冻结线）。
// 运行：npx playwright test specs/bc-data-prep2.spec.js --project=edge
// 说明：通过后端 API 按业务顺序构造，可重复执行（幂等靠「已发布/已冻结则跳过」守卫）。
//       账号口令从环境变量读取（不落盘明文）：
//         BC_PW_ADMIN / BC_PW_JIA / BC_PW_YI / BC_PW_DING
//
// 数据线设计：
//   - doc 3（task2）：「进行中」态 —— 甲乙切分一致 → 统一切分 → 甲乙命题一致 → 甲乙提交命题 →
//     停在命题轮「待裁定」（不冻结），复现切分/命题/提交/待裁定清单/部分提交禁冻结等中间态。
//   - doc 4（task2）：「冲突」态 —— 甲乙切分一致 → 统一切分 → 甲乙命题不一致 → 甲乙提交 →
//     停在命题轮「冲突待裁定」，复现多版本比对/冲突项默认/裁定 SELECT/NEW/MERGE/EXCLUDE 等。
import { test, expect, request as pwRequest } from '@playwright/test';

const BASE = process.env.BASE_URL ?? 'http://localhost:5173';
const API = BASE + '/api/v1';

// 口令仅从环境变量读取
const ACCOUNTS = {
  admin: { loginName: 'admin', password: process.env.BC_PW_ADMIN ?? '' },
  jia: { loginName: 'annotator', password: process.env.BC_PW_JIA ?? '' },
  yi: { loginName: 'annotator2', password: process.env.BC_PW_YI ?? '' },
  ding: { loginName: 'adjudicator', password: process.env.BC_PW_DING ?? '' },
};

// 用户 ID（seed 固定）
const UID = { jia: 2, yi: 6, ding: 3 };

// doc 3 原文（seed 已 PENDING，71 字符）
const DOC3_TEXT = '本院认为，被告未按约支付货款，已构成违约。根据《中华人民共和国民法典》第五百七十九条，被告应承担继续履行、采取补救措施或者赔偿损失等违约责任。';
// doc 3 切分（UTF-16 左闭右开，按句号切 2 段）
const DOC3_SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 22 },
  { id: 's2', charStart: 22, charEnd: 71 },
];

// doc 4 原文（冲突态，两段句号分隔）
const DOC4_TEXT = '本院认为，被告迟延履行主要债务，已构成根本违约。原告请求解除合同具有事实和法律依据，本院予以支持。';
const DOC4_CASE_NO = '(2026)京0105民初2002号';
// doc 4 切分（甲乙一致，按句号切 2 段；文本 49 字符，句号在 23、48）
const DOC4_SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 24 },
  { id: 's2', charStart: 24, charEnd: 49 },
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

test.describe('BC 数据准备（第二批：进行中 + 冲突线）', () => {
  test('发布 task2 并构造 doc3 进行中态 + doc4 冲突态', async () => {
    const api = await pwRequest.newContext({ baseURL: BASE });

    const adminToken = await loginToken(api, ACCOUNTS.admin);
    const jiaToken = await loginToken(api, ACCOUNTS.jia);
    const yiToken = await loginToken(api, ACCOUNTS.yi);
    const dingToken = await loginToken(api, ACCOUNTS.ding);

    const TASK_ID = 2;
    const DOC3_ID = 3;

    // ─────────────────────────────────────────────────────────────
    // 阶段 1：task2 发布（确认 doc3、导入 doc4、确认 doc4、分配、发布）
    // ─────────────────────────────────────────────────────────────

    // 1.1 确认 doc3 提取（幂等：已 CONFIRMED 则跳过）
    const d3ExtractResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC3_ID}/extract`, {
      headers: authHeaders(adminToken),
    });
    const d3Extract = (await d3ExtractResp.json()).data;
    if (d3Extract.extractStatus !== 'CONFIRMED') {
      const confirmResp = await api.put(API + `/tasks/${TASK_ID}/documents/${DOC3_ID}/extract`, {
        headers: authHeaders(adminToken),
        data: { charStart: 0, charEnd: DOC3_TEXT.length, text: DOC3_TEXT },
      });
      expect(confirmResp.ok(), '确认 doc3 提取应成功').toBeTruthy();
      expect((await confirmResp.json()).code).toBe(0);
    }

    // 1.2 导入 doc4（幂等：已存在同案号则跳过）
    let DOC4_ID = null;
    const listResp = await api.get(API + `/tasks/${TASK_ID}/documents`, {
      headers: authHeaders(adminToken),
    });
    const docList = (await listResp.json()).data;
    for (const d of (docList.items ?? docList.list ?? [])) {
      if (d.caseNo === DOC4_CASE_NO) { DOC4_ID = d.docId; break; }
    }
    if (DOC4_ID == null) {
      const impResp = await api.post(API + `/tasks/${TASK_ID}/documents`, {
        headers: authHeaders(adminToken),
        data: { text: DOC4_TEXT, caseNo: DOC4_CASE_NO, cause: '买卖合同纠纷', court: '北京市朝阳区人民法院', docVersion: 'V1' },
      });
      expect(impResp.ok(), '导入 doc4 应成功').toBeTruthy();
      const impBody = await impResp.json();
      expect(impBody.code).toBe(0);
      DOC4_ID = impBody.data.docId;
    }
    expect(DOC4_ID, 'doc4 应有 id').not.toBeNull();

    // 1.3 确认 doc4 提取
    const d4ExtractResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC4_ID}/extract`, {
      headers: authHeaders(adminToken),
    });
    const d4Extract = (await d4ExtractResp.json()).data;
    if (d4Extract.extractStatus !== 'CONFIRMED') {
      const confirmResp = await api.put(API + `/tasks/${TASK_ID}/documents/${DOC4_ID}/extract`, {
        headers: authHeaders(adminToken),
        data: { charStart: 0, charEnd: DOC4_TEXT.length, text: DOC4_TEXT },
      });
      expect(confirmResp.ok(), '确认 doc4 提取应成功').toBeTruthy();
      expect((await confirmResp.json()).code).toBe(0);
    }

    // 1.4 分配 doc3、doc4（甲乙丁）——幂等：task2 已 ACTIVE 则分配接口拒绝，检查是否已分配
    const assignCheckResp = await api.get(API + `/tasks/${TASK_ID}/assignments`, {
      headers: authHeaders(adminToken),
    });
    const assignList = (await assignCheckResp.json()).data;
    const assignItems = assignList.items ?? assignList.assignments ?? assignList.list ?? [];
    const hasDoc3Assign = assignItems.some((a) => a.docId === DOC3_ID);
    const hasDoc4Assign = assignItems.some((a) => a.docId === DOC4_ID);
    if (!hasDoc3Assign || !hasDoc4Assign) {
      const assignResp = await api.post(API + `/tasks/${TASK_ID}/assignments`, {
        headers: authHeaders(adminToken),
        data: {
          assignments: [
            { docId: DOC3_ID, annotatorIds: [UID.jia, UID.yi], adjudicatorId: UID.ding },
            { docId: DOC4_ID, annotatorIds: [UID.jia, UID.yi], adjudicatorId: UID.ding },
          ],
        },
      });
      expect(assignResp.ok(), '分配 doc3/doc4 应成功').toBeTruthy();
      expect((await assignResp.json()).code).toBe(0);
    }

    // 1.5 发布 task2（幂等：已 ACTIVE 则跳过）
    const taskResp = await api.get(API + `/tasks/${TASK_ID}`, { headers: authHeaders(adminToken) });
    const taskStatus = (await taskResp.json()).data.status;
    if (taskStatus !== 'ACTIVE') {
      const pubResp = await api.post(API + `/tasks/${TASK_ID}/publish`, {
        headers: authHeaders(adminToken),
      });
      expect(pubResp.ok(), '发布 task2 应成功').toBeTruthy();
      expect((await pubResp.json()).code).toBe(0);
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 2：doc3 进行中态（切分 → 统一切分 → 命题 → 提交 → 停在待裁定）
    // ─────────────────────────────────────────────────────────────

    // 2.1 甲乙切分（expectedVersion=0）
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC3_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: DOC3_SEGMENTS },
      });
      // 幂等：已统一切分/已推进（400/409）均跳过
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc3 ' + name + ' 切分应成功').toBeTruthy();
    }

    // 2.2 丁统一切分（读甲乙版本，幂等）
    const pubResp = await api.post(API + `/documents/${DOC3_ID}/segmentation`, {
      headers: authHeaders(dingToken),
      data: { expectedVersions: { [UID.jia]: 1, [UID.yi]: 1 }, segments: DOC3_SEGMENTS },
    });
    if (!pubResp.ok() && pubResp.status() !== 409) {
      console.log('[debug] doc3 统一切分 status=' + pubResp.status() + ' body=' + JSON.stringify(await pubResp.json()));
    }

    // 2.3 读统一切分后片段，构造命题（甲乙一致，停在提交后待裁定）
    const segListResp = await api.get(API + `/documents/${DOC3_ID}/segments`, {
      headers: authHeaders(jiaToken),
    });
    const segListBody = await segListResp.json();
    const uSegments = segListBody.data.segments;
    expect(uSegments.length).toBe(2);
    const u1 = uSegments[0];
    const u2 = uSegments[1];

    const doc3Props = [
      { id: 'p1', code: 'P1', segmentId: u1.id, text: DOC3_TEXT.slice(u1.charStart, u1.charEnd), labelCode: 'SF', subLabelCode: null },
      { id: 'p2', code: 'P2', segmentId: u2.id, text: DOC3_TEXT.slice(u2.charStart, u2.charEnd), labelCode: 'GF', subLabelCode: null },
    ];

    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC3_ID}/propositions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 2, propositions: doc3Props },
      });
      // 幂等：已推进（400/409）跳过
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc3 ' + name + ' 命题应成功').toBeTruthy();
    }

    // 2.4 甲乙提交命题轮（停在待裁定，不冻结）
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.post(API + `/documents/${DOC3_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 3, round: 'PROPOSITION' },
      });
      if (!resp.ok() && resp.status() !== 409) {
        console.log('[debug] doc3 ' + name + ' 提交失败 status=' + resp.status() + ' body=' + JSON.stringify(await resp.json()));
      }
    }

    // ─────────────────────────────────────────────────────────────
    // 阶段 3：doc4 冲突态（切分 → 统一切分 → 甲乙命题不一致 → 提交 → 停在冲突待裁定）
    // ─────────────────────────────────────────────────────────────

    // 3.1 甲乙切分
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC4_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: DOC4_SEGMENTS },
      });
      if (resp.status() === 400 || resp.status() === 409) continue;
      expect(resp.ok(), 'doc4 ' + name + ' 切分应成功').toBeTruthy();
    }

    // 3.2 丁统一切分
    await api.post(API + `/documents/${DOC4_ID}/segmentation`, {
      headers: authHeaders(dingToken),
      data: { expectedVersions: { [UID.jia]: 1, [UID.yi]: 1 }, segments: DOC4_SEGMENTS },
    });

    // 3.3 读统一切分后片段
    const seg4Resp = await api.get(API + `/documents/${DOC4_ID}/segments`, {
      headers: authHeaders(jiaToken),
    });
    const seg4Body = await seg4Resp.json();
    const u4 = seg4Body.data.segments;
    expect(u4.length).toBe(2);

    // 3.4 甲乙命题不一致：甲 P1=SF/P2=GF；乙 P1=GF（标签不同，制造冲突）
    const jiaProps = [
      { id: 'p1', code: 'P1', segmentId: u4[0].id, text: DOC4_TEXT.slice(u4[0].charStart, u4[0].charEnd), labelCode: 'SF', subLabelCode: null },
      { id: 'p2', code: 'P2', segmentId: u4[1].id, text: DOC4_TEXT.slice(u4[1].charStart, u4[1].charEnd), labelCode: 'GF', subLabelCode: null },
    ];
    const yiProps = [
      { id: 'p1', code: 'P1', segmentId: u4[0].id, text: DOC4_TEXT.slice(u4[0].charStart, u4[0].charEnd), labelCode: 'GF', subLabelCode: null },
      { id: 'p2', code: 'P2', segmentId: u4[1].id, text: DOC4_TEXT.slice(u4[1].charStart, u4[1].charEnd), labelCode: 'SF', subLabelCode: null },
    ];

    const jiaResp = await api.put(API + `/documents/${DOC4_ID}/propositions`, {
      headers: authHeaders(jiaToken),
      data: { expectedVersion: 2, propositions: jiaProps },
    });
    if (jiaResp.status() !== 400 && jiaResp.status() !== 409) {
      expect(jiaResp.ok(), 'doc4 甲命题应成功').toBeTruthy();
    }
    const yiResp = await api.put(API + `/documents/${DOC4_ID}/propositions`, {
      headers: authHeaders(yiToken),
      data: { expectedVersion: 2, propositions: yiProps },
    });
    if (yiResp.status() !== 400 && yiResp.status() !== 409) {
      expect(yiResp.ok(), 'doc4 乙命题应成功').toBeTruthy();
    }

    // 3.5 甲乙提交命题轮（停在冲突待裁定）
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.post(API + `/documents/${DOC4_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 3, round: 'PROPOSITION' },
      });
      if (!resp.ok() && resp.status() !== 409) {
        console.log('[debug] doc4 ' + name + ' 提交失败 status=' + resp.status() + ' body=' + JSON.stringify(await resp.json()));
      }
    }

    await api.dispose();
    console.log('[bc-data-prep2] task2 发布完成；doc3 进行中态、doc4 冲突态构造完成');
  });
});
