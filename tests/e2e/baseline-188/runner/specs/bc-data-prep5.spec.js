// @ts-check
// D 域数据准备脚本（第一批）：构造 D 域剩余 skip 所需的隔离数据线
// 用途：为 d-teach.spec.js 里依赖「他人练习 / 次数用尽 / 反馈未开放 / 未提交 / DRAFT 样例」的 skip 备好数据。
// 运行：npx playwright test specs/bc-data-prep5.spec.js --project=edge
// 说明：通过后端 API 按业务顺序构造，幂等靠「已存在则跳过」守卫。
//       账号口令从环境变量读取（不落盘明文）：
//         BC_PW_ADMIN / BC_PW_TEACHER / BC_PW_STUDENT
//
// 数据线设计（全部复用 seed 样例1 的 sample_version_id=1 作为练习材料）：
//   - student6（新建，无需登录）：作为「他人」，供 B-170 构造「未发布给本人」练习
//   - 练习2（maxAttempts=1，F1，发布给 student5）：B-172 次数用尽（提交1次后再次提交 5010）
//   - 练习3（N1 策略，发布给 student5）：B-175 反馈未开放（提交后看比对 5009）
//   - 练习4（F1，发布给 student6）：B-170 学生访问他人练习（403/1002）
//   - 练习5（F1，发布给 student5，student5 从不提交）：B-174 未提交看比对（5008）
//   - 样例2（教师名下 DRAFT）：B-156 固化 / B-157 未固化发布
import { test, expect, request as pwRequest } from '@playwright/test';

const BASE = process.env.BASE_URL ?? 'http://localhost:5173';
const API = BASE + '/api/v1';

const ACCOUNTS = {
  admin: { loginName: 'admin', password: process.env.BC_PW_ADMIN ?? '' },
  teacher: { loginName: 'teacher', password: process.env.BC_PW_TEACHER ?? '' },
  student: { loginName: 'student', password: process.env.BC_PW_STUDENT ?? '' },
};

// seed 样例1 已固化，sample_version_id = 1（含 4 命题 + 2 关系）
const SAMPLE_VERSION_ID = 1;
const STUDENT5_ID = 5;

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

/** 查用户列表，按 loginName 找 id。 */
async function findUser(api, adminToken, loginName) {
  const resp = await api.get(API + '/users?size=100', { headers: authHeaders(adminToken) });
  const data = (await resp.json()).data;
  const items = data.items ?? data.list ?? [];
  return items.find((u) => u.loginName === loginName) ?? null;
}

/** 查练习列表（教师视角），按 title 找 id。 */
async function findExercise(api, teacherToken, title) {
  const resp = await api.get(API + '/teach/exercises?page=1&size=100', { headers: authHeaders(teacherToken) });
  const data = (await resp.json()).data;
  const items = data.items ?? data.list ?? [];
  return items.find((e) => e.title === title) ?? null;
}

/** 发布练习（幂等：已存在同名则跳过）。返回 exerciseId。 */
async function ensureExercise(api, teacherToken, { title, maxAttempts, feedbackPolicy, targets }) {
  const existing = await findExercise(api, teacherToken, title);
  if (existing) return existing.exerciseId;
  const resp = await api.post(API + '/teach/exercises', {
    headers: authHeaders(teacherToken),
    data: {
      sampleVersionId: SAMPLE_VERSION_ID,
      title,
      openAt: '2026-12-01T08:00:00+08:00',
      closeAt: '2026-12-31T23:59:59+08:00',
      maxAttempts,
      feedbackPolicy,
      targets,
    },
  });
  expect(resp.ok(), '发布练习 ' + title + ' 应成功：' + (await resp.text())).toBeTruthy();
  const body = await resp.json();
  expect(body.code, '发布练习 code 应为 0：' + JSON.stringify(body)).toBe(0);
  return body.data.exerciseId;
}

test.describe('BC 数据准备（第五批：D 域教学数据线）', () => {
  test('构造 D 域剩余 skip 数据（student6 + 练习2/3/4/5 + DRAFT 样例2）', async () => {
    const api = await pwRequest.newContext({ baseURL: BASE });

    const adminToken = await loginToken(api, ACCOUNTS.admin);
    const teacherToken = await loginToken(api, ACCOUNTS.teacher);
    const studentToken = await loginToken(api, ACCOUNTS.student);

    // 1. 构造 student6（他人学生，无需登录，仅作「他人」）
    let STUDENT6_ID = null;
    const s6 = await findUser(api, adminToken, 'student6');
    if (s6) {
      STUDENT6_ID = s6.userId;
    } else {
      const createResp = await api.post(API + '/users', {
        headers: authHeaders(adminToken),
        data: {
          loginName: 'student6',
          displayName: '学生乙',
          userType: 'S',
          roleCodes: ['STUDENT'],
          initialPassword: 'student6pass',
        },
      });
      expect(createResp.ok(), '创建 student6 应成功').toBeTruthy();
      STUDENT6_ID = (await createResp.json()).data.userId;
    }
    expect(STUDENT6_ID, 'student6 应有 id').not.toBeNull();

    // 2. 练习2：maxAttempts=1，F1，发布给 student5 —— B-172 次数用尽
    const exhaustId = await ensureExercise(api, teacherToken, {
      title: 'D 域次数用尽练习（验收）',
      maxAttempts: 1,
      feedbackPolicy: 'F1',
      targets: [{ targetType: 'S', studentId: STUDENT5_ID }],
    });
    // 提交一次，消耗 maxAttempts=1 用尽（幂等：若已用尽则提交返回 5010，跳过）
    const exhaustResp = await api.post(API + `/teach/exercises/${exhaustId}/answers/submit`, {
      headers: authHeaders(studentToken),
      data: { items: [{ itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS' }] },
    });
    const exhaustBody = await exhaustResp.json();
    expect([0, 5010], '练习3 提交应成功或用尽').toContain(exhaustBody.code);

    // 3. 练习3：N1 策略，发布给 student5 —— B-175 反馈未开放
    await ensureExercise(api, teacherToken, {
      title: 'D 域反馈未开放练习（验收）',
      maxAttempts: 3,
      feedbackPolicy: 'N1',
      targets: [{ targetType: 'S', studentId: STUDENT5_ID }],
    });

    // 4. 练习4：F1，发布给 student6（不含 student5）—— B-170 他人练习
    await ensureExercise(api, teacherToken, {
      title: 'D 域他人练习（验收）',
      maxAttempts: 3,
      feedbackPolicy: 'F1',
      targets: [{ targetType: 'S', studentId: STUDENT6_ID }],
    });

    // 5. 练习5：F1，发布给 student5，但 student5 从不提交 —— B-174 未提交看比对
    await ensureExercise(api, teacherToken, {
      title: 'D 域未提交练习（验收）',
      maxAttempts: 3,
      feedbackPolicy: 'F1',
      targets: [{ targetType: 'S', studentId: STUDENT5_ID }],
    });

    // 6. 样例2：教师名下 DRAFT 样例 —— B-156 固化 / B-157 未固化发布
    //    自编样例：需 >200 字原文 + 至少 3 命题 + 1 关系 + 解释说明（固化前状态 DRAFT）
    const sampleListResp = await api.get(API + '/teach/samples?page=1&size=100', {
      headers: authHeaders(teacherToken),
    });
    const sampleList = (await sampleListResp.json()).data;
    const samples = sampleList.items ?? sampleList.list ?? [];
    const existingSample2 = samples.find((s) => s.title === 'D 域 DRAFT 样例（验收）');
    if (!existingSample2) {
      const longText = '原告主张被告迟延履行主要债务，经催告后在合理期限内仍未履行，故请求解除合同。被告辩称其已履行主要义务，迟延部分不影响合同目的实现。法院认为，被告迟延履行构成根本违约，支持原告解除合同的请求。此外，被告在庭审中未能提供充分证据证明其曾就迟延履行作出合理说明，亦未证明迟延履行系因不可归责于其自身的事由所致，故其抗辩意见不足以阻却合同解除权的行使。综合全案事实与法律规定，原告的诉讼请求具有事实和法律依据，依法应予支持。';
      const createSampleResp = await api.post(API + '/teach/samples', {
        headers: authHeaders(teacherToken),
        data: {
          sampleName: 'D 域 DRAFT 样例（验收）',
          sourceType: 'A',
          guideVersion: 'v1.2',
          textSnapshot: longText,
          items: [
            { itemType: 'P', seqNo: 1, charStart: 0, charEnd: 24, labelL1: 'AS', explanation: '原告主张解除合同' },
            { itemType: 'P', seqNo: 2, charStart: 25, charEnd: 49, labelL1: 'SF', explanation: '被告迟延履行事实' },
            { itemType: 'P', seqNo: 3, charStart: 50, charEnd: 74, labelL1: 'SM', labelL2: 'SM-C', explanation: '合同解除权实质理由' },
            { itemType: 'R', seqNo: 1, relType: 'S', fromSeq: '2', toSeq: '1', explanation: '事实支持主张' },
          ],
        },
      });
      expect(createSampleResp.ok(), '创建 DRAFT 样例2 应成功：' + (await createSampleResp.text())).toBeTruthy();
      expect((await createSampleResp.json()).code).toBe(0);
    }

    await api.dispose();
    console.log('[bc-data-prep5] D 域数据构造完成：student6(' + STUDENT6_ID + ') + 练习2/3/4/5 + DRAFT 样例2');
  });
});
