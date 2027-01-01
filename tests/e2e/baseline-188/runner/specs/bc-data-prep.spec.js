// @ts-check
// B/C 域数据准备脚本（无冲突线）：构造 doc 101 完整链路「切分→命题→提交→统一切分→命题定稿→关系→提交→关系裁定→最终冻结」
// 用途：为 b-workbench.spec.js / c-adjudication.spec.js 里依赖完整链路数据的 skip 条目备好真实数据。
// 运行：npx playwright test specs/bc-data-prep.spec.js --project=edge
// 说明：通过后端 API 按业务顺序构造数据，可重复执行（幂等靠「已冻结则跳过」守卫）。
//       账号口令从环境变量读取（不落盘明文）：
//         BC_PW_ADMIN / BC_PW_JIA / BC_PW_YI / BC_PW_DING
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

// doc 2 正文（seed 已 CONFIRMED，55 字符），两句对应 P1/P2
// 句1 [0,21) 句2 [21,55)
const DOC2_TEXT = '本院认为，双方签订的技术服务合同合法有效。原告已履行主要义务，被告以资金困难为由拒绝支付服务费，缺乏法律依据。';
// 切分边界（UTF-16 左闭右开）：按句号切 2 段
const SEGMENTS = [
  { id: 's1', charStart: 0, charEnd: 21 },
  { id: 's2', charStart: 21, charEnd: 55 },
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

test.describe('BC 数据准备（无冲突线）', () => {
  test('构造 doc 2 完整链路到最终冻结', async () => {
    const api = await pwRequest.newContext({ baseURL: BASE });

    const jiaToken = await loginToken(api, ACCOUNTS.jia);
    const yiToken = await loginToken(api, ACCOUNTS.yi);
    const dingToken = await loginToken(api, ACCOUNTS.ding);

    const DOC_ID = 2;
    const TASK_ID = 1;

    // 幂等守卫：doc 2 已冻结则直接返回（重跑时跳过整条链路）
    const freezeCheck = await api.get(API + `/documents/${DOC_ID}/comparison`, {
      headers: authHeaders(dingToken),
    });
    const freezeBody = await freezeCheck.json();
    if (freezeBody.code === 0 && freezeBody.data && freezeBody.data.stage === 'FROZEN') {
      await api.dispose();
      console.log('[bc-data-prep] doc 2 已冻结，跳过构造');
      return;
    }

    // 甲乙切分（expectedVersion=0 首次建草稿）
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC_ID}/segments`, {
        headers: authHeaders(token),
        data: { expectedVersion: 0, segments: SEGMENTS },
      });
      expect(resp.ok(), name + ' 切分应成功').toBeTruthy();
      expect((await resp.json()).code).toBe(0);
    }

    // 丁统一切分确认（甲乙切分一致 → 各自 version=1）
    const pubResp = await api.post(API + `/documents/${DOC_ID}/segmentation`, {
      headers: authHeaders(dingToken),
      data: { expectedVersions: { '2': 1, '6': 1 }, segments: SEGMENTS },
    });
    expect(pubResp.ok(), '统一切分发布应成功').toBeTruthy();
    expect((await pubResp.json()).code).toBe(0);

    // 甲乙命题（统一切分后，片段 id 变为 u_N，动态读取；草稿 version 已被 publish 递增为 2）
    // 先读统一切分后的实际片段（用甲的视角）
    const segListResp = await api.get(API + `/documents/${DOC_ID}/segments`, {
      headers: authHeaders(jiaToken),
    });
    expect(segListResp.ok(), '读取统一切分片段应成功').toBeTruthy();
    const segListBody = await segListResp.json();
    const unifiedSegments = segListBody.data.segments;
    expect(unifiedSegments.length).toBe(2);
    const u1 = unifiedSegments[0];
    const u2 = unifiedSegments[1];

    // 动态构造命题（segmentId 用统一切分后的 id；text 用原文精确片段）
    // 注意：关系只能引用 PROPOSITION 类标签的命题，故 P1/P2 用 SF/GF（论证要素），不用 AS（非命题类）
    const dynPropositions = [
      { id: 'p1', code: 'P1', segmentId: u1.id, text: DOC2_TEXT.slice(u1.charStart, u1.charEnd), labelCode: 'SF', subLabelCode: null },
      { id: 'p2', code: 'P2', segmentId: u2.id, text: DOC2_TEXT.slice(u2.charStart, u2.charEnd), labelCode: 'GF', subLabelCode: null },
    ];

    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.put(API + `/documents/${DOC_ID}/propositions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 2, propositions: dynPropositions },
      });
      if (!resp.ok()) {
        console.log('[debug] ' + name + ' 命题失败 status=' + resp.status() + ' body=' + JSON.stringify(await resp.json()));
      }
      expect(resp.ok(), name + ' 命题应成功').toBeTruthy();
      expect((await resp.json()).code).toBe(0);
    }

    // 甲乙提交命题轮（命题保存后 version=3）
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const resp = await api.post(API + `/documents/${DOC_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: 3, round: 'PROPOSITION' },
      });
      expect(resp.ok(), name + ' 命题提交应成功').toBeTruthy();
      expect((await resp.json()).code).toBe(0);
    }

    // 丁命题定稿（零分歧直接定稿）
    const propFreezeResp = await api.post(API + `/documents/${DOC_ID}/proposition-freeze`, {
      headers: authHeaders(dingToken),
    });
    expect(propFreezeResp.ok(), '命题定稿应成功').toBeTruthy();
    expect((await propFreezeResp.json()).code).toBe(0);

    // 甲乙关系（RELATION 轮，命题 id 已变为 fp_N，动态读取；version 从 workbench 读）
    const propListResp = await api.get(API + `/documents/${DOC_ID}/propositions`, {
      headers: authHeaders(jiaToken),
    });
    expect(propListResp.ok(), '读取关系轮命题应成功').toBeTruthy();
    const propListBody = await propListResp.json();
    const relProps = propListBody.data.propositions;
    expect(relProps.length).toBeGreaterThanOrEqual(2);
    const fp1 = relProps[0];
    const fp2 = relProps[1];

    const dynRelations = [
      { id: 'r1', code: 'R1', type: 'S', fromRef: { kind: 'PROPOSITION', id: fp1.id }, toRef: { kind: 'PROPOSITION', id: fp2.id }, memberRefs: null },
    ];

    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const wbResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC_ID}/workbench`, {
        headers: authHeaders(token),
      });
      const wb = (await wbResp.json()).data;
      const relResp = await api.put(API + `/documents/${DOC_ID}/relations`, {
        headers: authHeaders(token),
        data: { expectedVersion: wb.version, relations: dynRelations },
      });
      if (!relResp.ok()) {
        console.log('[debug] ' + name + ' 关系失败 status=' + relResp.status() + ' body=' + JSON.stringify(await relResp.json()));
      }
      expect(relResp.ok(), name + ' 关系应成功').toBeTruthy();
      expect((await relResp.json()).code).toBe(0);
    }

    // 甲乙提交关系轮
    for (const [name, token] of [['jia', jiaToken], ['yi', yiToken]]) {
      const wbResp = await api.get(API + `/tasks/${TASK_ID}/documents/${DOC_ID}/workbench`, {
        headers: authHeaders(token),
      });
      const wb = (await wbResp.json()).data;
      const resp = await api.post(API + `/documents/${DOC_ID}/submissions`, {
        headers: authHeaders(token),
        data: { expectedVersion: wb.version, round: 'RELATION' },
      });
      expect(resp.ok(), name + ' 关系提交应成功').toBeTruthy();
      expect((await resp.json()).code).toBe(0);
    }

    // 丁最终冻结（已冻结则 409 视为幂等成功）
    const freezeResp = await api.post(API + `/documents/${DOC_ID}/freeze`, {
      headers: authHeaders(dingToken),
      data: {},
    });
    if (freezeResp.status() !== 409) {
      expect(freezeResp.ok(), '最终冻结应成功').toBeTruthy();
      expect((await freezeResp.json()).code).toBe(0);
    }

    await api.dispose();
    console.log('[bc-data-prep] doc 2 无冲突线构造完成，已最终冻结');
  });
});
