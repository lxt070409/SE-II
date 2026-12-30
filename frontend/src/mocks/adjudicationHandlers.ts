import { frozenFixture } from './researchStats';
import { HttpResponse, delay, http } from 'msw';
import {
  AdjudicationDecisionItem,
  AdjudicationRequest,
  AdjudicationRoundVO,
  ComparisonFormVO,
  ComparisonItemVO,
  ComparisonVO,
  FreezeVO,
  IntervalIssueVO,
  type FreezeRequest,
  type NormalizedComparisonForm,
  type NormalizedComparisonItem,
  type NormalizedComparisonVersion,
  type NormalizedFreezeResult,
  type NormalizedIntervalCheck,
  type NormalizedIntervalIssue,
  type NormalizedPropositionFreezeResult,
} from '@/api/adjudication';
import { registerAdjudicationMockController } from './adjudicationMockBridge';

interface MockSegmentRange {
  charStart: number;
  charEnd: number;
}

interface MockRoundSnapshot {
  versions: NormalizedComparisonVersion[];
  items: NormalizedComparisonItem[];
  decisions: Map<string, AdjudicationDecisionItem>;
}

interface MockAdjudicationDoc {
  docId: number;
  docNo: string;
  publishedSegments: MockSegmentRange[];
  propRanges: Map<string, MockSegmentRange>;
  rounds: Partial<Record<1 | 2, MockRoundSnapshot>>;
  propositionFrozen: NormalizedPropositionFreezeResult | null;
  frozen: NormalizedFreezeResult | null;
}

const DEFAULT_SEGMENTS: MockSegmentRange[] = [
  { charStart: 0, charEnd: 24 },
  { charStart: 24, charEnd: 58 },
  { charStart: 58, charEnd: 82 },
  { charStart: 82, charEnd: 120 },
  { charStart: 120, charEnd: 152 },
];

function buildDefaultPropRanges(): Map<string, MockSegmentRange> {
  return new Map([
    ['P1', DEFAULT_SEGMENTS[0]],
    ['P1#2', DEFAULT_SEGMENTS[0]],
    ['P2', DEFAULT_SEGMENTS[1]],
    ['P3', DEFAULT_SEGMENTS[2]],
    ['P4', DEFAULT_SEGMENTS[3]],
    ['P5', DEFAULT_SEGMENTS[4]],
  ]);
}

function buildRound1ItemsWithConflict(): NormalizedComparisonItem[] {
  return [
    {
      itemKey: 'P1',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: true,
      forms: [
        {
          versionId: 701,
          present: true,
          text: '本案争议焦点在于被告逾期交货是否构成根本违约。',
          labelCode: 'IS',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: false,
          text: null,
          labelCode: null,
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P1#2',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: true,
      forms: [
        {
          versionId: 701,
          present: false,
          text: null,
          labelCode: null,
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: true,
          text: '本案争议焦点在于被告逾期交货是否构成根本违约。',
          labelCode: 'AS',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P2',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 701,
          present: true,
          text: '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效。',
          labelCode: 'SM-C',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: true,
          text: '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效。',
          labelCode: 'SM-C',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P3',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: true,
      forms: [
        {
          versionId: 701,
          present: true,
          text: '被告未在约定期间内交付设备，经催告后仍未履行。',
          labelCode: 'SF',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: true,
          text: '被告未在约定期间内交付设备，经催告后仍未履行。',
          labelCode: 'GF',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P4',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 701,
          present: true,
          text: '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
          labelCode: 'GM-L',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: true,
          text: '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
          labelCode: 'GM-L',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P5',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 701,
          present: true,
          text: '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
          labelCode: 'SM',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 702,
          present: true,
          text: '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
          labelCode: 'SM',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
  ];
}

function buildRound1ConsistentProps(): NormalizedComparisonItem[] {
  return [
    {
      itemKey: 'P1',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 711,
          present: true,
          text: '本案争议焦点在于被告逾期交货是否构成根本违约。',
          labelCode: 'IS',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 712,
          present: true,
          text: '本案争议焦点在于被告逾期交货是否构成根本违约。',
          labelCode: 'IS',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P2',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 711,
          present: true,
          text: '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效。',
          labelCode: 'SM-C',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 712,
          present: true,
          text: '原告与被告签订的《设备买卖合同》系双方真实意思表示，合法有效。',
          labelCode: 'SM-C',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P3',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 711,
          present: true,
          text: '被告未在约定期间内交付设备，经催告后仍未履行。',
          labelCode: 'SF',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 712,
          present: true,
          text: '被告未在约定期间内交付设备，经催告后仍未履行。',
          labelCode: 'SF',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P4',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 711,
          present: true,
          text: '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
          labelCode: 'GM-L',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 712,
          present: true,
          text: '依据《民法典》第五百七十七条，当事人一方不履行合同义务的，应当承担违约责任。',
          labelCode: 'GM-L',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
    {
      itemKey: 'P5',
      itemType: ComparisonItemVO.itemType.PROPOSITION,
      conflict: false,
      forms: [
        {
          versionId: 711,
          present: true,
          text: '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
          labelCode: 'SM',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
        {
          versionId: 712,
          present: true,
          text: '因此，被告行为已构成违约，依法应当承担赔偿损失的违约责任。',
          labelCode: 'SM',
          relationType: null,
          subjectKey: null,
          objectKey: null,
        },
      ],
    },
  ];
}

function buildRound2WithConflict(v1: number, v2: number): MockRoundSnapshot {
  return {
    versions: [
      {
        versionId: v1,
        annotatorId: 2,
        annotatorName: '标注员甲',
        round: 2,
        submittedAt: '2026-12-17T10:12:00+08:00',
      },
      {
        versionId: v2,
        annotatorId: 6,
        annotatorName: '标注员乙',
        round: 2,
        submittedAt: '2026-12-17T10:25:00+08:00',
      },
    ],
    items: [
      {
        itemKey: 'R1',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: false,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.J,
            subjectKey: 'P2',
            objectKey: 'P3',
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.J,
            subjectKey: 'P2',
            objectKey: 'P3',
          },
        ],
      },
      {
        itemKey: 'R2',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: true,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.M,
            subjectKey: 'P4',
            objectKey: 'R1',
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.S,
            subjectKey: 'P4',
            objectKey: 'P5',
          },
        ],
      },
      {
        itemKey: 'R3',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: false,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.S,
            subjectKey: 'R2',
            objectKey: 'P5',
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.S,
            subjectKey: 'R2',
            objectKey: 'P5',
          },
        ],
      },
    ],
    decisions: new Map(),
  };
}

function buildRound2ZeroConflict(v1: number, v2: number): MockRoundSnapshot {
  return {
    versions: [
      {
        versionId: v1,
        annotatorId: 2,
        annotatorName: '标注员甲',
        round: 2,
        submittedAt: '2026-12-17T11:05:00+08:00',
      },
      {
        versionId: v2,
        annotatorId: 6,
        annotatorName: '标注员乙',
        round: 2,
        submittedAt: '2026-12-17T11:09:00+08:00',
      },
    ],
    items: [
      {
        itemKey: 'R1',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: false,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.J,
            subjectKey: 'P2',
            objectKey: 'P3',
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.J,
            subjectKey: 'P2',
            objectKey: 'P3',
          },
        ],
      },
      {
        itemKey: 'R2',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: false,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.S,
            subjectKey: 'R1',
            objectKey: 'P5',
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.S,
            subjectKey: 'R1',
            objectKey: 'P5',
          },
        ],
      },
      {
        itemKey: 'R3',
        itemType: ComparisonItemVO.itemType.RELATION,
        conflict: false,
        forms: [
          {
            versionId: v1,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.I,
            subjectKey: null,
            objectKey: null,
            memberKeys: ['P1', 'P2'],
          },
          {
            versionId: v2,
            present: true,
            text: null,
            labelCode: null,
            relationType: ComparisonFormVO.relationType.I,
            subjectKey: null,
            objectKey: null,
            memberKeys: ['P1', 'P2'],
          },
        ],
      },
    ],
    decisions: new Map(),
  };
}

function buildInitialAdjudicationDoc(docId: number): MockAdjudicationDoc {
  if (frozenFixture(docId)) {
    const doc = buildInitialAdjudicationDoc(104);
    const freezeId = 5000 + docId;
    return {
      ...doc, docId, docNo: `(2026)苏01民初${docId}号`,
      propositionFrozen: { ...doc.propositionFrozen!, docId },
      frozen: {
        freezeId, docId, round: 2, snapshotHash: makeDeterministicHash(docId, freezeId),
        propositionCount: 5, relationCount: 0, frozenAt: '2026-12-21T09:00:00+08:00',
        taskStatus: docId === 4201 ? FreezeVO.taskStatus.FROZEN : FreezeVO.taskStatus.ACTIVE,
      },
    };
  }

  if (docId === 103) {
    return {
      docId,
      docNo: '(2026)苏01民初103号',
      publishedSegments: [],
      propRanges: new Map(),
      rounds: {},
      propositionFrozen: null,
      frozen: null,
    };
  }

  if (docId === 104) {
    return {
      docId,
      docNo: '(2026)苏01民初104号',
      publishedSegments: DEFAULT_SEGMENTS,
      propRanges: buildDefaultPropRanges(),
      rounds: {
        1: {
          versions: [
            { versionId: 711, annotatorId: 2, annotatorName: '标注员甲', round: 1, submittedAt: '2026-12-17T09:10:00+08:00' },
            { versionId: 712, annotatorId: 6, annotatorName: '标注员乙', round: 1, submittedAt: '2026-12-17T09:20:00+08:00' },
          ],
          items: buildRound1ConsistentProps(),
          decisions: new Map(),
        },
        2: buildRound2ZeroConflict(811, 812),
      },
      propositionFrozen: {
        docId,
        propSetVersionId: 6104,
        propositionCount: 5,
        frozenAt: '2026-12-17T09:30:00+08:00',
      },
      frozen: null,
    };
  }

  if (docId === 102) {
    return {
      docId,
      docNo: '(2026)苏01民初102号',
      publishedSegments: DEFAULT_SEGMENTS,
      propRanges: buildDefaultPropRanges(),
      rounds: {
        1: {
          versions: [
            { versionId: 711, annotatorId: 2, annotatorName: '标注员甲', round: 1, submittedAt: '2026-12-16T09:10:00+08:00' },
            { versionId: 712, annotatorId: 6, annotatorName: '标注员乙', round: 1, submittedAt: '2026-12-16T09:28:00+08:00' },
          ],
          items: buildRound1ConsistentProps(),
          decisions: new Map(),
        },
        2: buildRound2WithConflict(801, 802),
      },
      propositionFrozen: {
        docId,
        propSetVersionId: 6102,
        propositionCount: 5,
        frozenAt: '2026-12-16T10:00:00+08:00',
      },
      frozen: null,
    };
  }

  // Doc 105（2/2 完整命题轮含 P1/P1#2 分歧）及 Doc 101（默认）
  return {
    docId,
    docNo: `(2026)苏01民初${docId}号`,
    publishedSegments: DEFAULT_SEGMENTS,
    propRanges: buildDefaultPropRanges(),
    rounds: {
      1: {
        versions: [
          { versionId: 701, annotatorId: 2, annotatorName: '标注员甲', round: 1, submittedAt: '2026-12-17T09:10:00+08:00' },
          { versionId: 702, annotatorId: 6, annotatorName: '标注员乙', round: 1, submittedAt: '2026-12-17T09:28:00+08:00' },
        ],
        items: buildRound1ItemsWithConflict(),
        decisions: new Map(),
      },
    },
    propositionFrozen: null,
    frozen: null,
  };
}

/** 模拟 ComparisonService.intervalCheck（基于无分歧条目 + 已落库命题裁定结算）。 */
function computeMockIntervalCheck(doc: MockAdjudicationDoc): NormalizedIntervalCheck {
  const r1 = doc.rounds[1];
  const segments = doc.publishedSegments;
  if (!r1) {
    return {
      complete: false,
      segmentCount: segments.length,
      propositionCount: 0,
      issues: segments.map((s) => ({
        charStart: s.charStart,
        charEnd: s.charEnd,
        problem: IntervalIssueVO.problem.MISSING,
      })),
    };
  }

  const resolvedRanges: MockSegmentRange[] = [];
  for (const item of r1.items) {
    const range = doc.propRanges.get(item.itemKey);
    if (!range) continue;
    if (!item.conflict) {
      resolvedRanges.push(range);
      continue;
    }
    const dec = r1.decisions.get(item.itemKey);
    if (!dec || dec.decision === AdjudicationDecisionItem.decision.EXCLUDE) {
      continue;
    }
    resolvedRanges.push(range);
  }

  const issues: NormalizedIntervalIssue[] = [];
  for (const seg of segments) {
    const count = resolvedRanges.filter(
      (r) => r.charStart === seg.charStart && r.charEnd === seg.charEnd,
    ).length;
    if (count === 0) {
      issues.push({
        charStart: seg.charStart,
        charEnd: seg.charEnd,
        problem: IntervalIssueVO.problem.MISSING,
      });
    } else if (count > 1) {
      issues.push({
        charStart: seg.charStart,
        charEnd: seg.charEnd,
        problem: IntervalIssueVO.problem.DUPLICATE,
      });
    }
  }
  for (const cand of resolvedRanges) {
    const matched = segments.some(
      (s) => s.charStart === cand.charStart && s.charEnd === cand.charEnd,
    );
    if (!matched) {
      issues.push({
        charStart: cand.charStart,
        charEnd: cand.charEnd,
        problem: IntervalIssueVO.problem.UNMATCHED,
      });
    }
  }
  issues.sort((a, b) => a.charStart - b.charStart || a.charEnd - b.charEnd);
  const complete =
    segments.length > 0 && issues.length === 0 && resolvedRanges.length === segments.length;

  return {
    complete,
    segmentCount: segments.length,
    propositionCount: resolvedRanges.length,
    issues,
  };
}

function resolveDocStage(doc: MockAdjudicationDoc): ComparisonVO.stage {
  if (doc.frozen !== null) return ComparisonVO.stage.FROZEN;
  if (doc.propositionFrozen === null) return ComparisonVO.stage.PROPOSITION_ADJUDICATION;
  if (!doc.rounds[2]) return ComparisonVO.stage.AWAITING_RELATION_SUBMISSION;
  return ComparisonVO.stage.RELATION_ADJUDICATION;
}

/** 独立服务端模拟校验（不复用前端 adjudicationRules.ts）。 */
function validateMockServerRequest(
  itemType: AdjudicationRequest.itemType,
  decisions: readonly AdjudicationDecisionItem[],
  roundItems: readonly NormalizedComparisonItem[],
  existingDecisions: ReadonlyMap<string, AdjudicationDecisionItem>,
  propKeys: ReadonlySet<string>,
): { code: number; message: string; status: number } | null {
  if (decisions.length < 1 || decisions.length > 200) {
    return { code: 9002, message: 'decisions 数量必须在 1 到 200 之间', status: 400 };
  }

  for (const d of decisions) {
    if (!d.itemKey || !d.itemKey.trim() || d.itemKey.length > 64) {
      return { code: 9002, message: 'itemKey 必填且长度不能超过 64', status: 400 };
    }
    if (!d.decision) {
      return { code: 9002, message: 'decision 必填', status: 400 };
    }
    if (typeof d.mergedText === 'string' && d.mergedText.length > 500) {
      return { code: 9002, message: 'mergedText 长度不能超过 500', status: 400 };
    }
    if (typeof d.labelCode === 'string' && d.labelCode.length > 8) {
      return { code: 9002, message: 'labelCode 长度不能超过 8', status: 400 };
    }
    if (typeof d.subjectKey === 'string' && d.subjectKey.length > 32) {
      return { code: 9002, message: 'subjectKey 长度不能超过 32', status: 400 };
    }
    if (typeof d.objectKey === 'string' && d.objectKey.length > 32) {
      return { code: 9002, message: 'objectKey 长度不能超过 32', status: 400 };
    }
    if (Array.isArray(d.memberKeys)) {
      if (d.memberKeys.length > 100) {
        return { code: 9002, message: 'memberKeys 数量过多', status: 400 };
      }
      if (d.memberKeys.some((k) => typeof k !== 'string' || k.length > 32)) {
        return { code: 9002, message: 'memberKeys 长度不能超过 32', status: 400 };
      }
    }
    if (typeof d.comment === 'string' && d.comment.length > 500) {
      return { code: 9002, message: 'comment 长度不能超过 500', status: 400 };
    }
  }

  const isProp = itemType === AdjudicationRequest.itemType.PROPOSITION;
  const itemByKey = new Map(roundItems.map((i) => [i.itemKey, i]));
  const relKeys = new Set(
    roundItems.filter((i) => i.itemType === ComparisonItemVO.itemType.RELATION).map((i) => i.itemKey),
  );
  const seen = new Set<string>();
  type MockEdge = { type: string; from: string; to: string; members?: string[] };
  const planned = new Map<string, MockEdge | null>();

  for (const d of decisions) {
    if (seen.has(d.itemKey)) {
      return { code: 3004, message: `同一请求内裁定条目重复：${d.itemKey}`, status: 400 };
    }
    seen.add(d.itemKey);
    const item = itemByKey.get(d.itemKey);
    if (!item) {
      return { code: 3004, message: `裁定条目不存在于本轮比对：${d.itemKey}`, status: 400 };
    }

    let type: string | null = null;
    let from: string | null = null;
    let to: string | null = null;
    let members: string[] | null = null;

    if (d.decision === AdjudicationDecisionItem.decision.SELECT_VERSION) {
      if (d.sourceVersionId == null) {
        return { code: 3004, message: `选版本裁定需指定 sourceVersionId：${d.itemKey}`, status: 400 };
      }
      const matched = item.forms.find((f) => f.versionId === d.sourceVersionId && f.present);
      if (!matched) {
        return { code: 3004, message: `所选版本不包含该条目：${d.itemKey}`, status: 400 };
      }
      if (!isProp) {
        type = matched.relationType;
        if (type === 'I') {
          members = (matched.memberKeys ?? [])
            .map((k) => k.trim())
            .filter((k) => k.length > 0)
            .sort();
        } else {
          from = matched.subjectKey;
          to = matched.objectKey;
        }
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.MERGE) {
      if (!d.mergedText || !d.mergedText.trim()) {
        return { code: 3004, message: `合并裁定需填写 mergedText：${d.itemKey}`, status: 400 };
      }
      if (!isProp) {
        type = d.relationType ?? null;
        if (!type) {
          return { code: 9002, message: `关系裁定需填写 relationType：${d.itemKey}`, status: 400 };
        }
        if (type === 'I') {
          if (d.subjectKey?.trim() || d.objectKey?.trim()) {
            return { code: 9002, message: `I 关系不得填写 subjectKey/objectKey：${d.itemKey}`, status: 400 };
          }
          members = (d.memberKeys ?? [])
            .map((k) => k.trim())
            .filter((k) => k.length > 0)
            .sort();
        } else {
          if (Array.isArray(d.memberKeys) && d.memberKeys.some((k) => k.trim().length > 0)) {
            return { code: 9002, message: `非 I 关系不得填写成员：${d.itemKey}`, status: 400 };
          }
          from = d.subjectKey ?? null;
          to = d.objectKey ?? null;
          if (!from?.trim() || !to?.trim()) {
            return { code: 9002, message: `关系裁定需填写 relationType、subjectKey、objectKey：${d.itemKey}`, status: 400 };
          }
        }
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.CREATE_NEW) {
      if (isProp) {
        if (!d.labelCode || !d.labelCode.trim()) {
          return { code: 3004, message: `新建/重标命题需填写 labelCode：${d.itemKey}`, status: 400 };
        }
        if (d.labelCode.trim() === 'GM') {
          return { code: 3004, message: `GM 须选二级标签：${d.itemKey}`, status: 400 };
        }
      } else {
        type = d.relationType ?? null;
        if (!type) {
          return { code: 9002, message: `关系裁定需填写 relationType：${d.itemKey}`, status: 400 };
        }
        if (type === 'I') {
          if (d.subjectKey?.trim() || d.objectKey?.trim()) {
            return { code: 9002, message: `I 关系不得填写 subjectKey/objectKey：${d.itemKey}`, status: 400 };
          }
          members = (d.memberKeys ?? [])
            .map((k) => k.trim())
            .filter((k) => k.length > 0)
            .sort();
        } else {
          if (Array.isArray(d.memberKeys) && d.memberKeys.some((k) => k.trim().length > 0)) {
            return { code: 9002, message: `非 I 关系不得填写成员：${d.itemKey}`, status: 400 };
          }
          from = d.subjectKey ?? null;
          to = d.objectKey ?? null;
          if (!from?.trim() || !to?.trim()) {
            return { code: 9002, message: `关系裁定需填写 relationType、subjectKey、objectKey：${d.itemKey}`, status: 400 };
          }
        }
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.EXCLUDE) {
      if (!d.comment || !d.comment.trim()) {
        return { code: 3004, message: `剔除需填写原因（comment）：${d.itemKey}`, status: 400 };
      }
      if (!isProp) planned.set(d.itemKey, null);
    } else {
      return { code: 3004, message: `不支持的裁定结论：${String(d.decision)}`, status: 400 };
    }

    if (!isProp && type === 'I') {
      const rawMembers = members ?? [];
      if (rawMembers.length < 2) {
        return { code: 9002, message: `I 关系至少需要两个不同成员：${d.itemKey}`, status: 400 };
      }
      if (rawMembers.some((m) => !m.trim())) {
        return { code: 9002, message: `I 关系成员键不能为空：${d.itemKey}`, status: 400 };
      }
      const canonicalMembers = Array.from(new Set(rawMembers.map((m) => m.trim()))).sort();
      if (canonicalMembers.length !== rawMembers.length) {
        return { code: 9002, message: `I 关系成员不能重复：${d.itemKey}`, status: 400 };
      }
      for (const member of canonicalMembers) {
        if (propKeys.size > 0 && !propKeys.has(member) && !relKeys.has(member)) {
          return { code: 3004, message: `关系成员不存在：${member}`, status: 400 };
        }
      }
      planned.set(d.itemKey, { type: 'I', from: '', to: '', members: canonicalMembers });
    } else if (!isProp && type !== null) {
      if (!from?.trim() || !to?.trim()) {
        return { code: 9002, message: `关系裁定需填写 relationType、subjectKey、objectKey：${d.itemKey}`, status: 400 };
      }
      if (from === to) {
        return { code: 3002, message: `关系不能自环：${d.itemKey}`, status: 400 };
      }
      if (propKeys.size > 0 && !propKeys.has(from) && !relKeys.has(from)) {
        return { code: 3004, message: `关系起点不存在：${from}`, status: 400 };
      }
      if (propKeys.size > 0 && !propKeys.has(to) && !relKeys.has(to)) {
        return { code: 3004, message: `关系终点不存在：${to}`, status: 400 };
      }
      planned.set(d.itemKey, { type, from, to });
    }
  }

  if (!isProp) {
    const effective = new Map<string, MockEdge>();
    function remember(key: string, edge?: NormalizedComparisonForm | AdjudicationDecisionItem) {
      if (edge?.relationType === 'I') {
        effective.set(key, { type: 'I', from: '', to: '', members: edge.memberKeys ?? [] });
      } else if (edge?.relationType && edge.subjectKey && edge.objectKey) {
        effective.set(key, { type: edge.relationType, from: edge.subjectKey, to: edge.objectKey });
      }
    }
    for (const [k, prev] of existingDecisions.entries()) {
      if (!itemByKey.has(k) || prev.decision === AdjudicationDecisionItem.decision.EXCLUDE) continue;
      if (prev.decision === AdjudicationDecisionItem.decision.SELECT_VERSION && prev.sourceVersionId != null) {
        remember(k, itemByKey.get(k)?.forms.find((x) => x.versionId === prev.sourceVersionId && x.present));
      } else {
        remember(k, prev);
      }
    }
    for (const item of roundItems) {
      if (effective.has(item.itemKey) || item.conflict) continue;
      remember(item.itemKey, item.forms.find((x) => x.present));
    }
    for (const [k, edge] of planned.entries()) {
      if (edge === null) effective.delete(k);
      else effective.set(k, edge);
    }

    const directed = new Map<string, Set<string>>();
    const dependencies = new Map<string, Set<string>>();
    for (const [key, edge] of effective) {
      dependencies.set(key, new Set(edge.members ?? [edge.from, edge.to]));
      if (['I', 'M'].includes(edge.type.toUpperCase())) continue;
      if (!directed.has(edge.from)) directed.set(edge.from, new Set());
      directed.get(edge.from)!.add(edge.to);
    }
    if (hasMockCycle(dependencies) || hasMockCycle(directed)) {
      return { code: 3002, message: '裁定后的关系存在环，请先处理关系冲突', status: 400 };
    }
  }

  return null;
}

// 独立于页面校验器，从去重后的邻接表统计入度。
function hasMockCycle(adj: Map<string, Set<string>>): boolean {
  const deg = new Map<string, number>();
  for (const [node, targets] of adj) {
    if (!deg.has(node)) deg.set(node, 0);
    for (const target of targets) deg.set(target, (deg.get(target) ?? 0) + 1);
  }
  const queue = [...deg.keys()].filter((key) => deg.get(key) === 0);
  for (const key of queue) {
    for (const next of adj.get(key) ?? []) {
      const remaining = deg.get(next)! - 1;
      deg.set(next, remaining);
      if (remaining === 0) queue.push(next);
    }
  }
  return queue.length < deg.size;
}

const docStore = new Map<number, MockAdjudicationDoc>();
let nextPropSetVersionId = 6201;
let nextFreezeId = 8001;

function getOrCreateDoc(docId: number): MockAdjudicationDoc {
  const existing = docStore.get(docId);
  if (existing) return existing;
  const created = buildInitialAdjudicationDoc(docId);
  docStore.set(docId, created);
  return created;
}

function remainingConflictsForRound(doc: MockAdjudicationDoc, round: 1 | 2): number {
  const snap = doc.rounds[round];
  if (!snap) return -1;
  let remaining = 0;
  for (const item of snap.items) {
    if (item.conflict && !snap.decisions.has(item.itemKey)) {
      remaining += 1;
    }
  }
  return remaining;
}

/** 仅供 DEV+MSW 演示与 M3 回归使用：在第一轮命题定稿后模拟两位标注员提交第二轮关系标注。 */
export function simulateMockOpenRelationRound(docId: number): void {
  const doc = getOrCreateDoc(docId);
  if (doc.frozen) {
    throw new Error('文书已冻结定稿，不可再提交关系轮');
  }
  if (!doc.rounds[1]) {
    throw new Error('命题轮尚无有效提交快照，无法进入关系轮');
  }
  if (!doc.propositionFrozen) {
    if (remainingConflictsForRound(doc, 1) > 0) {
      throw new Error('命题轮尚有未裁定的分歧条目，请先完成第一轮裁定并定稿');
    }
    const ic = computeMockIntervalCheck(doc);
    if (!ic.complete) {
      throw new Error('命题区间与统一切分尚不一致，请先完成第一轮命题定稿');
    }
    doc.propositionFrozen = {
      docId,
      propSetVersionId: nextPropSetVersionId++,
      propositionCount: ic.propositionCount,
      frozenAt: new Date().toISOString(),
    };
  }
  if (doc.rounds[2]) {
    throw new Error('关系轮提交已存在，无需重复模拟');
  }
  doc.rounds[2] = buildRound2WithConflict(800 + docId * 2, 801 + docId * 2);
}

export function isMockDocFrozen(docId: number): boolean {
  return frozenFixture(docId) || docStore.get(docId)?.frozen != null;
}

export function resetAdjudicationMockState(): void {
  docStore.clear();
  nextPropSetVersionId = 6201;
  nextFreezeId = 8001;
}

registerAdjudicationMockController({
  simulateOpenRelationRound: simulateMockOpenRelationRound,
  reset: resetAdjudicationMockState,
});

function ok<T>(data: T) {
  return HttpResponse.json({ code: 0, message: '成功', data });
}

function fail(code: number, message: string, status: number) {
  return HttpResponse.json({ code, message, data: null }, { status });
}

function makeDeterministicHash(docId: number, freezeId: number): string {
  const seed = `xilitai-freeze-${docId}-${freezeId}`;
  let acc = '';
  for (let i = 0; acc.length < 64; i += 1) {
    const ch = seed.charCodeAt(i % seed.length);
    acc += ((ch * (i + 17) + docId * 31 + freezeId) & 0xff).toString(16).padStart(2, '0');
  }
  return acc.slice(0, 64);
}

export const adjudicationHandlers = [
  http.get('/api/v1/documents/:docId/comparison', async ({ params, request }) => {
    await delay(80);
    const docId = Number(params.docId);
    if (!Number.isInteger(docId) || docId < 1) {
      return fail(9002, 'docId 非法', 400);
    }

    const url = new URL(request.url);
    const includeUnchanged = url.searchParams.get('includeUnchanged') === 'true';
    const roundParam = url.searchParams.get('round');

    const doc = getOrCreateDoc(docId);
    let targetRound: 1 | 2;
    if (roundParam !== null) {
      const parsed = Number(roundParam);
      if (parsed !== 1 && parsed !== 2) {
        return fail(9002, 'round 只能为 1（命题轮）或 2（关系轮）', 400);
      }
      if (!doc.rounds[parsed]) {
        return fail(4002, parsed === 1 ? '命题轮尚无有效提交快照' : '关系轮尚无有效提交快照', 409);
      }
      targetRound = parsed;
    } else if (doc.rounds[2]) {
      targetRound = 2;
    } else if (doc.rounds[1]) {
      targetRound = 1;
    } else {
      return fail(4002, '该文书尚无有效提交快照，不可比对', 409);
    }

    const snap = doc.rounds[targetRound]!;
    const stage = resolveDocStage(doc);
    const adjudicable =
      (stage === ComparisonVO.stage.PROPOSITION_ADJUDICATION && targetRound === 1) ||
      (stage === ComparisonVO.stage.RELATION_ADJUDICATION && targetRound === 2);
    const remainingCount = adjudicable ? Math.max(0, remainingConflictsForRound(doc, targetRound)) : 0;
    const intervalCheck =
      targetRound === 1 && doc.propositionFrozen === null ? computeMockIntervalCheck(doc) : null;

    const conflictItems = snap.items.filter((i) => i.conflict).length;
    const propConflicts = targetRound === 1 ? conflictItems : 0;
    const relConflicts = targetRound === 2 ? conflictItems : 0;
    const returnedItems = includeUnchanged ? snap.items : snap.items.filter((i) => i.conflict);

    return ok({
      docId: doc.docId,
      docNo: doc.docNo,
      round: targetRound,
      stage,
      adjudicable,
      remainingCount,
      intervalCheck,
      versions: snap.versions,
      items: returnedItems,
      summary: {
        totalItems: snap.items.length,
        conflictItems,
        propositionConflicts: propConflicts,
        relationConflicts: relConflicts,
      },
      computedAt: new Date().toISOString(),
    });
  }),

  http.post('/api/v1/documents/:docId/adjudications', async ({ params, request }) => {
    await delay(100);
    const docId = Number(params.docId);
    if (!Number.isInteger(docId) || docId < 1) {
      return fail(9002, 'docId 非法', 400);
    }
    const doc = getOrCreateDoc(docId);
    if (doc.frozen) {
      return fail(4002, '文书已定稿冻结，不可再裁定', 409);
    }

    const body = (await request.json().catch(() => null)) as Partial<AdjudicationRequest> | null;
    if (
      !body ||
      (body.itemType !== AdjudicationRequest.itemType.PROPOSITION &&
        body.itemType !== AdjudicationRequest.itemType.RELATION) ||
      !Array.isArray(body.decisions)
    ) {
      return fail(9002, '缺少有效的 itemType 或 decisions', 400);
    }

    const round: 1 | 2 = body.itemType === AdjudicationRequest.itemType.PROPOSITION ? 1 : 2;
    if (round === 1 && doc.propositionFrozen !== null) {
      return fail(4002, '命题轮已定稿，不可再修改第一轮裁定', 409);
    }
    if (body.expectedRound !== undefined && body.expectedRound !== null && body.expectedRound !== round) {
      return fail(4002, '轮次已变化，请刷新后重试', 409);
    }

    const snap = doc.rounds[round];
    if (!snap || snap.items.length === 0) {
      return fail(4002, round === 1 ? '命题轮尚无有效提交快照' : '关系轮尚无有效提交快照', 409);
    }

    const propKeys = new Set<string>((doc.rounds[1]?.items ?? []).map((i) => i.itemKey));
    const validationErr = validateMockServerRequest(
      body.itemType,
      body.decisions,
      snap.items,
      snap.decisions,
      propKeys,
    );
    if (validationErr) {
      return fail(validationErr.code, validationErr.message, validationErr.status);
    }

    for (const decision of body.decisions) {
      snap.decisions.set(decision.itemKey, { ...decision });
    }

    const disputedKeys = snap.items.filter((i) => i.conflict).map((i) => i.itemKey);
    let decidedCount = 0;
    let remainingCount = 0;
    for (const key of disputedKeys) {
      if (snap.decisions.has(key)) decidedCount += 1;
      else remainingCount += 1;
    }

    const allDecided =
      remainingConflictsForRound(doc, 1) === 0 && remainingConflictsForRound(doc, 2) === 0;

    return ok({
      docId: doc.docId,
      round,
      itemType:
        round === 2
          ? AdjudicationRoundVO.itemType.RELATION
          : AdjudicationRoundVO.itemType.PROPOSITION,
      decidedCount,
      remainingCount,
      allDecided,
      updatedAt: new Date().toISOString(),
    });
  }),

  http.post('/api/v1/documents/:docId/proposition-freeze', async ({ params }) => {
    await delay(100);
    const docId = Number(params.docId);
    if (!Number.isInteger(docId) || docId < 1) {
      return fail(9002, 'docId 非法', 400);
    }
    const doc = getOrCreateDoc(docId);
    if (doc.frozen) {
      return fail(4002, '文书已定稿冻结，不可再裁定', 409);
    }
    if (doc.propositionFrozen !== null) {
      return fail(4002, '命题轮已定稿，请勿重复提交', 409);
    }
    const r1 = doc.rounds[1];
    if (!r1 || r1.items.length === 0) {
      return fail(4002, '命题轮尚无有效提交快照', 409);
    }
    const remaining = remainingConflictsForRound(doc, 1);
    if (remaining > 0) {
      return fail(4002, `命题轮尚有 ${remaining} 条分歧未裁定，不能定稿`, 409);
    }
    const intervalCheck = computeMockIntervalCheck(doc);
    if (!intervalCheck.complete) {
      return fail(4002, '命题区间与统一切分尚不一致，请先处理缺失或重复的区间', 409);
    }

    const result: NormalizedPropositionFreezeResult = {
      docId: doc.docId,
      propSetVersionId: nextPropSetVersionId++,
      propositionCount: intervalCheck.propositionCount,
      frozenAt: new Date().toISOString(),
    };
    doc.propositionFrozen = result;
    return ok(result);
  }),

  http.post('/api/v1/documents/:docId/freeze', async ({ params, request }) => {
    await delay(120);
    const docId = Number(params.docId);
    if (!Number.isInteger(docId) || docId < 1) {
      return fail(9002, 'docId 非法', 400);
    }
    const doc = getOrCreateDoc(docId);
    if (doc.frozen) {
      return fail(4002, '文书已冻结定稿，不可重复冻结', 409);
    }
    if (doc.propositionFrozen === null) {
      return fail(4002, '命题轮尚未定稿，不可冻结', 409);
    }
    const r2Rem = remainingConflictsForRound(doc, 2);
    if (r2Rem < 0) {
      return fail(4002, '关系轮尚无有效提交快照', 409);
    }
    if (r2Rem !== 0) {
      return fail(4002, `关系轮尚有 ${r2Rem} 条分歧未裁定，不能冻结`, 409);
    }

    await request.json().catch(() => ({}) as FreezeRequest);
    const freezeId = nextFreezeId++;
    const r1Snap = doc.rounds[1]!;
    const r2Snap = doc.rounds[2]!;
    const propositionCount = r1Snap.items.filter(
      (i) => r1Snap.decisions.get(i.itemKey)?.decision !== AdjudicationDecisionItem.decision.EXCLUDE,
    ).length;
    const relationCount = r2Snap.items.filter(
      (i) => r2Snap.decisions.get(i.itemKey)?.decision !== AdjudicationDecisionItem.decision.EXCLUDE,
    ).length;

    doc.frozen = {
      freezeId,
      docId: doc.docId,
      round: 2,
      snapshotHash: makeDeterministicHash(doc.docId, freezeId),
      propositionCount,
      relationCount,
      frozenAt: new Date().toISOString(),
      taskStatus: docId === 104 ? FreezeVO.taskStatus.ACTIVE : FreezeVO.taskStatus.FROZEN,
    };
    return ok(doc.frozen);
  }),
];
