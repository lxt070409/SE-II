import { HttpResponse } from 'msw';
import type { QualityStatsVO, QualityStatItemVO } from '@/api/admin';
import { isValidIsoDateString } from '@/utils/qualityRules';

interface MockFinalizedResearchStatSource {
  taskId: number;
  docId: number;
  /** 负责该文书的裁定者登录名列表（用于模拟裁定者仅看本人负责文书范围）。 */
  adjudicatorLogins: string[];
  frozenDate: string;
  annotatorIds: number[];
  propositionAgreement: number | null;
  relationAgreement: number | null;
  itemAgreement: number | null;
  sampleSize: number;
  /** 仅科研侧已定稿数据可进入统计；教学样例/学生作答标记为 true 并始终排除（QS-06）。 */
  isTeachingData?: boolean;
}

/**
 * 覆盖 UC-18 全部边界场景的科研定稿模拟数据集：
 * - doc 104（task 1）：sampleSize=18，comparable=true，包含 0.83 / 1.00 / 0.89 正常一致率；
 * - doc 4105（task 1）：sampleSize=5，comparable=true，含 0（0%）、1（100%）、0.83；
 * - doc 4106（task 1）：sampleSize=4，comparable=false，保留已有比率；
 * - doc 4201（task 2）：sampleSize=12，零关系定稿（relationAgreement=null，与 0% 严格区分）；
 * - doc 999（teaching）：教学侧样例，无论任何查询条件均严格排除，绝不出现在统计结果中。
 */
const MOCK_RESEARCH_RECORDS: readonly MockFinalizedResearchStatSource[] = [
  {
    taskId: 1,
    docId: 104,
    adjudicatorLogins: ['adjudicator'],
    frozenDate: '2026-12-18',
    annotatorIds: [2, 6],
    propositionAgreement: 0.83,
    relationAgreement: 1,
    itemAgreement: 0.89,
    sampleSize: 18,
  },
  {
    taskId: 1,
    docId: 4105,
    adjudicatorLogins: ['adjudicator'],
    frozenDate: '2026-12-20',
    annotatorIds: [2, 6],
    propositionAgreement: 0,
    relationAgreement: 1,
    itemAgreement: 0.83,
    sampleSize: 5,
  },
  {
    taskId: 1,
    docId: 4106,
    adjudicatorLogins: ['adjudicator'],
    frozenDate: '2026-12-21',
    annotatorIds: [2, 7],
    propositionAgreement: 0.5,
    relationAgreement: null,
    itemAgreement: null,
    sampleSize: 4,
  },
  {
    taskId: 2,
    docId: 4201,
    adjudicatorLogins: ['adjudicator', 'adjudicator2'],
    frozenDate: '2026-12-22',
    annotatorIds: [6, 7],
    propositionAgreement: 1,
    relationAgreement: null,
    itemAgreement: 1,
    sampleSize: 12,
  },
  {
    taskId: 1,
    docId: 999,
    adjudicatorLogins: ['adjudicator', 'adjudicator2'],
    frozenDate: '2026-12-22',
    annotatorIds: [4, 5],
    propositionAgreement: 0.5,
    relationAgreement: 0.5,
    itemAgreement: 0.5,
    sampleSize: 50,
    isTeachingData: true,
  },
];

function ok<T>(data: T) {
  return HttpResponse.json({ code: 0, message: '成功', data });
}

function fail(code: number, message: string, status: number) {
  return HttpResponse.json({ code, message, data: null }, { status });
}

export function assignedTo(login: string, docId: number): boolean {
  const row = MOCK_RESEARCH_RECORDS.find((r) => r.docId === docId);
  if (row) return !row.isTeachingData && row.adjudicatorLogins.includes(login);
  return login === 'adjudicator' && [101, 102, 103].includes(docId);
}

export function frozenFixture(docId: number): boolean {
  return MOCK_RESEARCH_RECORDS.some((r) => r.docId === docId && !r.isTeachingData && r.docId !== 104);
}

function roundTwo(val: number): number {
  return Math.round(val * 100) / 100;
}

function aggregateGroup(
  rows: readonly MockFinalizedResearchStatSource[],
  docId: number | null,
  annotatorIds: number[],
): QualityStatItemVO {
  const sampleSize = rows.reduce((sum, r) => sum + r.sampleSize, 0);
  if (rows.length === 1) {
    const r = rows[0];
    return {
      docId,
      annotatorIds,
      propositionAgreement: r.propositionAgreement,
      relationAgreement: r.relationAgreement,
      itemAgreement: r.itemAgreement,
      sampleSize,
      comparable: sampleSize >= 5,
    };
  }

  const avgField = (getter: (r: MockFinalizedResearchStatSource) => number | null): number | null => {
    const valid = rows.filter((r) => getter(r) !== null);
    if (valid.length === 0) return null;
    const totalWeight = valid.reduce((s, r) => s + r.sampleSize, 0);
    if (totalWeight <= 0) return null;
    const weighted = valid.reduce((s, r) => s + (getter(r) ?? 0) * r.sampleSize, 0);
    return roundTwo(weighted / totalWeight);
  };

  return {
    docId,
    annotatorIds,
    propositionAgreement: avgField((r) => r.propositionAgreement),
    relationAgreement: avgField((r) => r.relationAgreement),
    itemAgreement: avgField((r) => r.itemAgreement),
    sampleSize,
    comparable: sampleSize >= 5,
  };
}

export function adjudicatorStats(request: Request, login: string, frozen104: boolean) {
  const url = new URL(request.url);
  const dimParam = url.searchParams.get('dimension') ?? 'TASK';
  if (
    dimParam !== 'TASK' &&
    dimParam !== 'DOC' &&
    dimParam !== 'ANNOTATOR'
  ) {
    return fail(9002, 'dimension 只能为 TASK / DOC / ANNOTATOR', 400);
  }

  const taskIdParam = url.searchParams.get('taskId');
  let taskId: number | null = null;
  if (taskIdParam !== null && taskIdParam.trim() !== '') {
    if (!/^[1-9]\d*$/.test(taskIdParam.trim())) {
      return fail(9002, 'taskId 必须为正整数', 400);
    }
    taskId = Number(taskIdParam.trim());
  }

  const from = url.searchParams.get('from')?.trim() || null;
  const to = url.searchParams.get('to')?.trim() || null;
  if (from && !isValidIsoDateString(from)) {
    return fail(9002, 'from 日期格式无效', 400);
  }
  if (to && !isValidIsoDateString(to)) {
    return fail(9002, 'to 日期格式无效', 400);
  }
  if (from && to && from > to) {
    return fail(9002, '开始日期不能晚于结束日期', 400);
  }

  // 先按角色权限限权（裁定者仅限本人负责文书），再严格排除教学侧数据（QS-06）并按 taskId + 定稿日期过滤
  const filtered = MOCK_RESEARCH_RECORDS.filter((row) => {
    if (!assignedTo(login, row.docId) || (row.docId === 104 && !frozen104)) return false;
    if (taskId !== null && row.taskId !== taskId) return false;
    if (from && row.frozenDate < from) return false;
    if (to && row.frozenDate > to) return false;
    return true;
  });

  let items: QualityStatItemVO[] = [];
  if (dimParam === 'DOC') {
    items = filtered.map((row) => aggregateGroup([row], row.docId, [...row.annotatorIds]));
  } else if (dimParam === 'TASK') {
    const byTask = new Map<number, MockFinalizedResearchStatSource[]>();
    for (const row of filtered) {
      const list = byTask.get(row.taskId) ?? [];
      list.push(row);
      byTask.set(row.taskId, list);
    }
    for (const rows of byTask.values()) {
      const uniqueAnnotators = [...new Set(rows.flatMap((r) => r.annotatorIds))].sort((a, b) => a - b);
      items.push(aggregateGroup(rows, null, uniqueAnnotators));
    }
  } else {
    const byAnnotator = new Map<number, MockFinalizedResearchStatSource[]>();
    for (const row of filtered) {
      for (const aid of row.annotatorIds) {
        const list = byAnnotator.get(aid) ?? [];
        list.push(row);
        byAnnotator.set(aid, list);
      }
    }
    for (const [aid, rows] of [...byAnnotator.entries()].sort((a, b) => a[0] - b[0])) {
      items.push(aggregateGroup(rows, null, [aid]));
    }
  }

  const vo: QualityStatsVO = {
    dimension: dimParam,
    comparableThreshold: 5,
    taskId,
    from,
    to,
    computedAt: new Date().toISOString(),
    items,
  };
  return ok(vo);
}
