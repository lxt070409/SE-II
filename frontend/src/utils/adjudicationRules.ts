/**
 * 冲突裁定（UC-13～16）纯业务规则、最小 DTO 构造、分批与图模型转换。
 * - 按裁定动作构造最小请求 DTO（杜绝无关字段导致 501 字原文触发 9002）；
 * - 校验对齐后端业务约束并保留正确的有向环检测（允许同向平行边，拦截自环与有向环 3002）；
 * - 检测多成员同一关系（I）成员缺失，绝不静默漏画或伪造二元关系；
 * - 严格要求全量关系加载完整且禁止用首个候选冒充未知的历史分歧裁定，缺权威映射时暂停图示。
 */

import {
  AdjudicationDecisionItem,
  AdjudicationRequest,
  ComparisonItemVO,
  type NormalizedComparison,
  type NormalizedComparisonForm,
  type NormalizedComparisonItem,
} from '@/api/adjudication';
import {
  AnnotationRef,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';

export const MAX_DECISIONS_PER_BATCH = 200;
export const MAX_MERGED_TEXT_LENGTH = 500;
export const MAX_COMMENT_LENGTH = 500;
export const MAX_LABEL_CODE_LENGTH = 8;
export const MAX_ENDPOINT_KEY_LENGTH = 32;

export interface AdjudicationLabelOption {
  code: string;
  displayName: string;
  category: 'PROPOSITION' | 'NON_PROPOSITION';
  selectable: boolean;
}

/** 正式 v1.2 标签表（与 seed.sql / GuideDrawer / annotationHandlers 逐码同显示名）。 */
export const V12_ADJUDICATION_LABELS: readonly AdjudicationLabelOption[] = [
  { code: 'SF', displayName: '个别事实判断', category: 'PROPOSITION', selectable: true },
  { code: 'GF', displayName: '一般事实判断', category: 'PROPOSITION', selectable: true },
  { code: 'SM', displayName: '实质理由', category: 'PROPOSITION', selectable: true },
  { code: 'SM-C', displayName: '合同及合同解释', category: 'PROPOSITION', selectable: true },
  { code: 'GM-L', displayName: '形式理由 · 法律条文', category: 'PROPOSITION', selectable: true },
  { code: 'GM-I', displayName: '形式理由 · 法律解释', category: 'PROPOSITION', selectable: true },
  { code: 'GM-U', displayName: '形式理由 · 习惯与行业惯例', category: 'PROPOSITION', selectable: true },
  { code: 'GM-M', displayName: '形式理由 · 道德与价值观念', category: 'PROPOSITION', selectable: true },
  { code: 'GM-O', displayName: '形式理由 · 其他', category: 'PROPOSITION', selectable: true },
  { code: 'IS', displayName: '争议焦点', category: 'NON_PROPOSITION', selectable: true },
  { code: 'AS', displayName: '主张', category: 'NON_PROPOSITION', selectable: true },
  { code: 'SS', displayName: '支持性陈述', category: 'NON_PROPOSITION', selectable: true },
  { code: 'JG', displayName: '裁判结论', category: 'NON_PROPOSITION', selectable: true },
  { code: 'JD', displayName: '裁判理由说明', category: 'NON_PROPOSITION', selectable: true },
  { code: 'Non-O', displayName: '其他非论证单元', category: 'NON_PROPOSITION', selectable: true },
];

export const NON_PROPOSITION_CODES: ReadonlySet<string> = new Set(
  V12_ADJUDICATION_LABELS.filter((l) => l.category === 'NON_PROPOSITION').map((l) => l.code),
);

/** 未来服务端补充定稿命题列表时可直接传入的权威节点结构。 */
export interface AuthoritativeFinalizedProposition {
  itemKey: string;
  stableId?: string;
  text: string;
  labelCode: string | null;
}

export interface PropositionConflictGroup {
  groupId: string;
  label: string;
  itemKeys: string[];
  keptKeys: string[];
  excludedKeys: string[];
  isAuthoritative: boolean;
}

export interface PropositionCoverageAnalysis {
  groups: PropositionConflictGroup[];
  groupByItemKey: Map<string, PropositionConflictGroup>;
  duplicateWarnings: string[];
  omissionWarnings: string[];
  keptCount: number;
  segmentMismatchWarning: string | null;
  hasAuthoritativeInterval: boolean;
}

export interface AdjudicationValidationError {
  code: 3002 | 3004 | 9002;
  itemKey?: string;
  message: string;
}

export interface IncompleteIdentityRelationIssue {
  itemKey: string;
  reason: string;
}

export type AdjudicationDiagramStatus =
  | 'ready'
  | 'full_items_loading'
  | 'full_items_incomplete'
  | 'incomplete_identity_relations'
  | 'unresolved_conflict_history'
  | 'missing_authoritative_propositions'
  | 'empty';

export interface AdjudicationDiagramState {
  status: AdjudicationDiagramStatus;
  canRenderDiagram: boolean;
  notice: string | null;
  incompleteIdentityKeys: string[];
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
}

export function basePropositionKey(itemKey: string): string {
  return itemKey.replace(/#\d+$/, '');
}

const ADJUDICATION_LABEL_CODES: ReadonlySet<string> = new Set(
  V12_ADJUDICATION_LABELS.map((label) => label.code),
);

export function isIdentityRelationType(type: string | null | undefined): boolean {
  return (type ?? '').toUpperCase() === 'I';
}

export function rawMemberKeys(keys: readonly (string | null | undefined)[] | null | undefined): string[] {
  return (keys ?? []).map((key) => String(key ?? '').trim()).filter((key) => key.length > 0);
}

/** 按与后端 RelationMembers.canonical 一致的字典序整理成员键（去空白、排序、保留原始重复以便校验）。 */
export function canonicalMemberKeys(keys: readonly (string | null | undefined)[] | null | undefined): string[] {
  return rawMemberKeys(keys).sort();
}

/** 判断某条关系表单是否为缺少成员信息的同一关系（I，成员键应至少两个且互不相同）。 */
export function isIncompleteIdentityForm(
  form: Pick<NormalizedComparisonForm, 'present' | 'relationType' | 'subjectKey' | 'objectKey' | 'memberKeys'>,
): boolean {
  if (!form.present) return false;
  if (!isIdentityRelationType(form.relationType)) return false;
  const keys = rawMemberKeys(form.memberKeys);
  return keys.length < 2 || new Set(keys).size !== keys.length;
}

/** 切换裁定动作时立即清除与目标动作无关的草稿字段，避免残余长文本或旧端点污染。 */
export function clearIrrelevantDraftFields(
  current: AdjudicationDecisionItem,
  nextDecision: AdjudicationDecisionItem.decision,
  itemType: AdjudicationRequest.itemType,
): AdjudicationDecisionItem {
  const itemKey = current.itemKey;
  const comment = current.comment ?? '';
  const isProp = itemType === AdjudicationRequest.itemType.PROPOSITION;

  switch (nextDecision) {
    case AdjudicationDecisionItem.decision.SELECT_VERSION:
      return {
        itemKey,
        decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
        sourceVersionId: current.sourceVersionId ?? null,
        comment,
      };
    case AdjudicationDecisionItem.decision.MERGE:
      return isProp
        ? {
            itemKey,
            decision: AdjudicationDecisionItem.decision.MERGE,
            mergedText: current.mergedText ?? '',
            labelCode: current.labelCode ?? null,
            comment,
          }
        : {
            itemKey,
            decision: AdjudicationDecisionItem.decision.MERGE,
            mergedText: current.mergedText ?? '',
            relationType: current.relationType ?? null,
            memberKeys: isIdentityRelationType(current.relationType)
              ? [...(current.memberKeys ?? [])]
              : undefined,
            subjectKey: isIdentityRelationType(current.relationType)
              ? null
              : current.subjectKey ?? null,
            objectKey: isIdentityRelationType(current.relationType)
              ? null
              : current.objectKey ?? null,
            comment,
          };
    case AdjudicationDecisionItem.decision.CREATE_NEW:
      return isProp
        ? {
            itemKey,
            decision: AdjudicationDecisionItem.decision.CREATE_NEW,
            labelCode: current.labelCode ?? null,
            comment,
          }
        : {
            itemKey,
            decision: AdjudicationDecisionItem.decision.CREATE_NEW,
            relationType: current.relationType ?? null,
            memberKeys: isIdentityRelationType(current.relationType)
              ? [...(current.memberKeys ?? [])]
              : undefined,
            subjectKey: isIdentityRelationType(current.relationType)
              ? null
              : current.subjectKey ?? null,
            objectKey: isIdentityRelationType(current.relationType)
              ? null
              : current.objectKey ?? null,
            comment,
          };
    case AdjudicationDecisionItem.decision.EXCLUDE:
      return {
        itemKey,
        decision: AdjudicationDecisionItem.decision.EXCLUDE,
        comment,
      };
    default:
      return { itemKey, decision: nextDecision, comment };
  }
}

/** 按裁定动作构造严格最小请求 DTO。 */
export function sanitizeDecisionForRequest(
  itemType: AdjudicationRequest.itemType,
  draft: AdjudicationDecisionItem,
): AdjudicationDecisionItem {
  const itemKey = (draft.itemKey ?? '').trim();
  const comment = draft.comment?.trim() ?? '';
  const isProp = itemType === AdjudicationRequest.itemType.PROPOSITION;

  switch (draft.decision) {
    case AdjudicationDecisionItem.decision.SELECT_VERSION: {
      const dto: AdjudicationDecisionItem = {
        itemKey,
        decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
        sourceVersionId: draft.sourceVersionId ?? null,
      };
      if (comment) dto.comment = comment;
      return dto;
    }
    case AdjudicationDecisionItem.decision.MERGE: {
      const dto: AdjudicationDecisionItem = {
        itemKey,
        decision: AdjudicationDecisionItem.decision.MERGE,
        mergedText: draft.mergedText?.trim() ?? '',
      };
      if (isProp) {
        const lbl = draft.labelCode?.trim();
        if (lbl) dto.labelCode = lbl;
      } else {
        if (draft.relationType) dto.relationType = draft.relationType;
        if (isIdentityRelationType(draft.relationType)) {
          const members = canonicalMemberKeys(draft.memberKeys);
          if (members.length > 0) dto.memberKeys = members;
        } else {
          const subj = draft.subjectKey?.trim();
          const obj = draft.objectKey?.trim();
          if (subj) dto.subjectKey = subj;
          if (obj) dto.objectKey = obj;
        }
      }
      if (comment) dto.comment = comment;
      return dto;
    }
    case AdjudicationDecisionItem.decision.CREATE_NEW: {
      const dto: AdjudicationDecisionItem = {
        itemKey,
        decision: AdjudicationDecisionItem.decision.CREATE_NEW,
      };
      if (isProp) {
        const lbl = draft.labelCode?.trim();
        if (lbl) dto.labelCode = lbl;
      } else {
        if (draft.relationType) dto.relationType = draft.relationType;
        if (isIdentityRelationType(draft.relationType)) {
          const members = canonicalMemberKeys(draft.memberKeys);
          if (members.length > 0) dto.memberKeys = members;
        } else {
          const subj = draft.subjectKey?.trim();
          const obj = draft.objectKey?.trim();
          if (subj) dto.subjectKey = subj;
          if (obj) dto.objectKey = obj;
        }
      }
      if (comment) dto.comment = comment;
      return dto;
    }
    case AdjudicationDecisionItem.decision.EXCLUDE:
      return {
        itemKey,
        decision: AdjudicationDecisionItem.decision.EXCLUDE,
        comment,
      };
    default:
      return { itemKey, decision: draft.decision };
  }
}

export function areDecisionsEquivalent(
  itemType: AdjudicationRequest.itemType,
  a: AdjudicationDecisionItem | undefined,
  b: AdjudicationDecisionItem | undefined,
): boolean {
  if (!a && !b) return true;
  if (!a || !b) return false;
  const sa = sanitizeDecisionForRequest(itemType, a);
  const sb = sanitizeDecisionForRequest(itemType, b);
  return (
    sa.itemKey === sb.itemKey &&
    sa.decision === sb.decision &&
    (sa.sourceVersionId ?? null) === (sb.sourceVersionId ?? null) &&
    (sa.mergedText ?? null) === (sb.mergedText ?? null) &&
    (sa.labelCode ?? null) === (sb.labelCode ?? null) &&
    (sa.relationType ?? null) === (sb.relationType ?? null) &&
    (sa.subjectKey ?? null) === (sb.subjectKey ?? null) &&
    (sa.objectKey ?? null) === (sb.objectKey ?? null) &&
    canonicalMemberKeys(sa.memberKeys).join('|') === canonicalMemberKeys(sb.memberKeys).join('|') &&
    (sa.comment ?? null) === (sb.comment ?? null)
  );
}

export function chunkDecisions(
  decisions: readonly AdjudicationDecisionItem[],
  maxBatchSize = MAX_DECISIONS_PER_BATCH,
): AdjudicationDecisionItem[][] {
  const size = Math.max(1, Math.floor(maxBatchSize));
  const chunks: AdjudicationDecisionItem[][] = [];
  for (let i = 0; i < decisions.length; i += size) {
    chunks.push(decisions.slice(i, i + size));
  }
  return chunks;
}

export function analyzePropositionCoverage(
  items: readonly NormalizedComparisonItem[],
  decisions: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
  expectedSegmentCount?: number | null,
  authoritativeIntervalGroups?: ReadonlyMap<string, string> | null,
): PropositionCoverageAnalysis {
  const propItems = items.filter((i) => i.itemType === ComparisonItemVO.itemType.PROPOSITION);
  const hasAuthoritativeInterval = Boolean(authoritativeIntervalGroups && authoritativeIntervalGroups.size > 0);
  const groupBuckets = new Map<string, { label: string; items: NormalizedComparisonItem[]; isAuthoritative: boolean }>();

  for (const item of propItems) {
    const authGroupId = authoritativeIntervalGroups?.get(item.itemKey) ?? null;
    const baseKey = basePropositionKey(item.itemKey);
    const bucketId = authGroupId ?? (baseKey || item.itemKey);
    const existing = groupBuckets.get(bucketId);
    if (existing) {
      existing.items.push(item);
      existing.isAuthoritative = existing.isAuthoritative && authGroupId !== null;
    } else {
      groupBuckets.set(bucketId, {
        label: authGroupId ?? (baseKey || item.itemKey),
        items: [item],
        isAuthoritative: authGroupId !== null,
      });
    }
  }

  const groups: PropositionConflictGroup[] = [];
  const groupByItemKey = new Map<string, PropositionConflictGroup>();
  const duplicateWarnings: string[] = [];
  const omissionWarnings: string[] = [];
  let keptCount = 0;

  for (const [groupId, bucket] of groupBuckets.entries()) {
    const itemKeys = bucket.items.map((i) => i.itemKey);
    const keptKeys: string[] = [];
    const excludedKeys: string[] = [];

    for (const item of bucket.items) {
      const dec = decisions[item.itemKey];
      if (dec?.decision === AdjudicationDecisionItem.decision.EXCLUDE) {
        excludedKeys.push(item.itemKey);
      } else {
        keptKeys.push(item.itemKey);
      }
    }

    keptCount += keptKeys.length;
    const group: PropositionConflictGroup = {
      groupId,
      label: bucket.label,
      itemKeys,
      keptKeys,
      excludedKeys,
      isAuthoritative: bucket.isAuthoritative,
    };
    groups.push(group);
    for (const key of itemKeys) {
      groupByItemKey.set(key, group);
    }

    if (keptKeys.length >= 2) {
      duplicateWarnings.push(
        bucket.isAuthoritative
          ? `同一区间 ${itemKeys.join(' / ')} 当前保留了 ${keptKeys.length} 条命题（${keptKeys.join('、')}）；统一切分每段仅能保留 1 条命题，请剔除多余项或合并修订。`
          : `编号前缀相同的候选条目 ${itemKeys.join(' / ')} 当前预计保留 ${keptKeys.length} 条（${keptKeys.join('、')}）；若对应同一切分区间，请人工核对原文后剔除多余项（提示基于编号前缀，不作自动剔除）。`,
      );
    }
    if (keptKeys.length === 0 && itemKeys.length > 0) {
      omissionWarnings.push(
        `候选组 ${itemKeys.join(' / ')} 的全部条目均已设为剔除，可能导致对应切分区间遗漏定稿命题。`,
      );
    }
  }

  let segmentMismatchWarning: string | null = null;
  if (
    typeof expectedSegmentCount === 'number' &&
    expectedSegmentCount > 0 &&
    propItems.length > 0 &&
    keptCount !== expectedSegmentCount
  ) {
    segmentMismatchWarning = `当前预计保留 ${keptCount} 条定稿命题，与统一切分片段数（${expectedSegmentCount}）不一致，请检查是否存在重复保留或遗漏剔除。`;
  }

  return {
    groups,
    groupByItemKey,
    duplicateWarnings,
    omissionWarnings,
    keptCount,
    segmentMismatchWarning,
    hasAuthoritativeInterval,
  };
}

/**
 * 检测当前第二轮有效关系中是否存在成员信息缺失的多成员同一关系（I）。
 * 对于当前会话未知历史裁定的分歧条目，只要任一版本存在缺成员的 I 表单即视为存在风险。
 */
export function detectIncompleteIdentityRelations(
  round2Items: readonly NormalizedComparisonItem[],
  round2EffectiveDecisions: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
): IncompleteIdentityRelationIssue[] {
  const issues: IncompleteIdentityRelationIssue[] = [];

  for (const item of round2Items) {
    if (item.itemType !== ComparisonItemVO.itemType.RELATION) continue;
    const dec = round2EffectiveDecisions[item.itemKey];
    if (dec?.decision === AdjudicationDecisionItem.decision.EXCLUDE) continue;

    if (!dec && item.conflict) {
      if (item.forms.some((f) => isIncompleteIdentityForm(f))) {
        issues.push({
          itemKey: item.itemKey,
          reason: `关系 ${item.itemKey} 存在多成员同一关系（I）且服务端未返回完整成员列表`,
        });
      }
      continue;
    }

    let type: string | null = null;
    let subj: string | null = null;
    let obj: string | null = null;
    let members: string[] = [];

    if (dec?.decision === AdjudicationDecisionItem.decision.SELECT_VERSION && dec.sourceVersionId) {
      const chosen = item.forms.find((f) => f.versionId === dec.sourceVersionId && f.present);
      type = chosen?.relationType ?? null;
      subj = chosen?.subjectKey ?? null;
      obj = chosen?.objectKey ?? null;
      members = rawMemberKeys(chosen?.memberKeys);
    } else if (
      dec?.decision === AdjudicationDecisionItem.decision.CREATE_NEW ||
      dec?.decision === AdjudicationDecisionItem.decision.MERGE
    ) {
      type = dec.relationType ?? null;
      subj = dec.subjectKey?.trim() || null;
      obj = dec.objectKey?.trim() || null;
      members = rawMemberKeys(dec.memberKeys);
    } else {
      const firstPresent = item.forms.find((f) => f.present);
      type = firstPresent?.relationType ?? null;
      subj = firstPresent?.subjectKey ?? null;
      obj = firstPresent?.objectKey ?? null;
      members = rawMemberKeys(firstPresent?.memberKeys);
    }

    if (isIdentityRelationType(type)) {
      const invalidMembers = members.length < 2 || new Set(members).size !== members.length;
      const invalidEndpoints = Boolean(subj?.trim() || obj?.trim());
      if (invalidMembers || invalidEndpoints) {
        issues.push({
          itemKey: item.itemKey,
          reason: `关系 ${item.itemKey} 为多成员同一关系（I），当前服务端未返回完整成员列表`,
        });
      }
    } else if ((type ?? '').toUpperCase() !== '' && (!subj?.trim() || !obj?.trim())) {
      issues.push({
        itemKey: item.itemKey,
        reason: `关系 ${item.itemKey} 缺少关系端点，无法生成图示`,
      });
    }
  }

  return issues;
}

export function validateAdjudicationLabel(
  labelCode: string,
  itemKey: string,
): AdjudicationValidationError | null {
  if (labelCode.length > MAX_LABEL_CODE_LENGTH) {
    return { code: 9002, itemKey, message: `标签编码过长：${itemKey}` };
  }
  if (!ADJUDICATION_LABEL_CODES.has(labelCode)) {
    return { code: 9002, itemKey, message: `命题标签不在任务标签快照中：${labelCode}` };
  }
  if (labelCode === 'GM') {
    return { code: 9002, itemKey, message: `GM 必须选择二级标签：${itemKey}` };
  }
  return null;
}

export function validateAdjudicationDecisions(
  itemType: AdjudicationRequest.itemType,
  rawDecisions: readonly AdjudicationDecisionItem[],
  roundItems: readonly NormalizedComparisonItem[],
  existingDecisions: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
  validPropositionKeys: ReadonlySet<string>,
  options?: { enforceMaxBatch?: boolean },
): AdjudicationValidationError | null {
  if (rawDecisions.length === 0) {
    return { code: 3004, message: '请至少选择一条明确确认的裁定结论' };
  }
  if (options?.enforceMaxBatch && rawDecisions.length > MAX_DECISIONS_PER_BATCH) {
    return { code: 3004, message: `单次请求最多提交 ${MAX_DECISIONS_PER_BATCH} 条裁定结论` };
  }

  const isProp = itemType === AdjudicationRequest.itemType.PROPOSITION;
  const itemByKey = new Map<string, NormalizedComparisonItem>(
    roundItems.map((i) => [i.itemKey, i]),
  );
  const relationKeys = new Set<string>(
    roundItems
      .filter((i) => i.itemType === ComparisonItemVO.itemType.RELATION)
      .map((i) => i.itemKey),
  );
  const seen = new Set<string>();

  interface ResolvedEdge {
    relationType: string | null;
    subjectKey: string | null;
    objectKey: string | null;
  }
  const plannedEdges = new Map<string, ResolvedEdge | null>();

  for (const raw of rawDecisions) {
    const d = sanitizeDecisionForRequest(itemType, raw);
    const key = d.itemKey;
    const rawMemberList = Array.isArray(raw.memberKeys)
      ? raw.memberKeys.map((member) => String(member ?? '').trim())
      : [];
    const declaredMemberList = rawMemberList.filter((member) => member.length > 0);
    const hasBlankMember = rawMemberList.some((member) => member.length === 0);
    if (!key) {
      return { code: 3004, message: '裁定条目标识不能为空' };
    }
    if (seen.has(key)) {
      return { code: 3004, itemKey: key, message: `同一提交内包含重复条目：${key}` };
    }
    seen.add(key);

    const item = itemByKey.get(key);
    if (!item) {
      return { code: 3004, itemKey: key, message: `裁定条目不存在于当前轮次比对：${key}` };
    }

    if (d.comment && d.comment.length > MAX_COMMENT_LENGTH) {
      return {
        code: 9002,
        itemKey: key,
        message: `裁定备注不能超过 ${MAX_COMMENT_LENGTH} 字：${key}`,
      };
    }

    let relType: string | null = null;
    let subj: string | null = null;
    let obj: string | null = null;
    let memberKeys: string[] | null = null;

    if (d.decision === AdjudicationDecisionItem.decision.SELECT_VERSION) {
      if (!d.sourceVersionId) {
        return { code: 3004, itemKey: key, message: `选版本裁定需指定采纳版本：${key}` };
      }
      const matched = item.forms.find((f) => f.versionId === d.sourceVersionId && f.present);
      if (!matched) {
        return { code: 3004, itemKey: key, message: `所选版本不包含该条目：${key}` };
      }
      if (!isProp) {
        relType = matched.relationType;
        subj = matched.subjectKey;
        obj = matched.objectKey;
        if (isIdentityRelationType(relType)) {
          memberKeys = Array.isArray(matched.memberKeys)
            ? matched.memberKeys.map((member) => String(member ?? '').trim())
            : [];
        }
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.MERGE) {
      if (!d.mergedText) {
        return { code: 3004, itemKey: key, message: `合并裁定需填写合并后的文本：${key}` };
      }
      if (d.mergedText.length > MAX_MERGED_TEXT_LENGTH) {
        return {
          code: 9002,
          itemKey: key,
          message: `合并文本不能超过 ${MAX_MERGED_TEXT_LENGTH} 字：${key}`,
        };
      }
      if (isProp && d.labelCode) {
        const labelError = validateAdjudicationLabel(d.labelCode, key);
        if (labelError) return labelError;
      }
      if (!isProp) {
        relType = d.relationType ?? null;
        subj = raw.subjectKey?.trim() || null;
        obj = raw.objectKey?.trim() || null;
        memberKeys = isIdentityRelationType(relType) ? declaredMemberList : null;
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.CREATE_NEW) {
      if (isProp) {
        const lbl = d.labelCode ?? '';
        if (!lbl) {
          return { code: 3004, itemKey: key, message: `新建/重标命题需选择要素标签：${key}` };
        }
        const labelError = validateAdjudicationLabel(lbl, key);
        if (labelError) return labelError;
      } else {
        relType = d.relationType ?? null;
        subj = raw.subjectKey?.trim() || null;
        obj = raw.objectKey?.trim() || null;
        memberKeys = isIdentityRelationType(relType) ? declaredMemberList : null;
      }
    } else if (d.decision === AdjudicationDecisionItem.decision.EXCLUDE) {
      if (!d.comment) {
        return { code: 3004, itemKey: key, message: `剔除条目必须填写剔除原因：${key}` };
      }
      if (!isProp) {
        plannedEdges.set(key, null);
      }
    } else {
      return { code: 3004, itemKey: key, message: `不支持的裁定类型：${key}` };
    }

    if (!isProp && d.decision !== AdjudicationDecisionItem.decision.EXCLUDE) {
      if (!relType) {
        return { code: 9002, itemKey: key, message: `关系裁定需填写 relationType：${key}` };
      }
      if (isIdentityRelationType(relType)) {
        if (subj?.trim() || obj?.trim()) {
          return { code: 9002, itemKey: key, message: `I 关系不得填写 subjectKey/objectKey：${key}` };
        }
        const members = memberKeys ?? [];
        if (members.some((member) => member.length === 0)) {
          return { code: 9002, itemKey: key, message: `I 关系成员键不能为空：${key}` };
        }
        if (members.length < 2) {
          return { code: 9002, itemKey: key, message: `I 关系至少需要两个不同成员：${key}` };
        }
        if (new Set(members).size !== members.length) {
          return { code: 9002, itemKey: key, message: `I 关系成员不能重复：${key}` };
        }
        if (validPropositionKeys.size > 0) {
          for (const member of members) {
            if (!validPropositionKeys.has(member) && !relationKeys.has(member)) {
              return { code: 3004, itemKey: key, message: `关系成员不存在：${member}` };
            }
          }
        }
        plannedEdges.set(key, { relationType: relType, subjectKey: null, objectKey: null });
        continue;
      }
      if (
        d.decision !== AdjudicationDecisionItem.decision.SELECT_VERSION &&
        (declaredMemberList.length > 0 || hasBlankMember)
      ) {
        return { code: 9002, itemKey: key, message: `非 I 关系不得填写成员：${key}` };
      }
      if (!subj || !obj) {
        return {
          code: 9002,
          itemKey: key,
          message: `关系裁定需填写 relationType、subjectKey、objectKey：${key}`,
        };
      }
      if (subj.length > MAX_ENDPOINT_KEY_LENGTH || obj.length > MAX_ENDPOINT_KEY_LENGTH) {
        return { code: 9002, itemKey: key, message: `关系端点编号过长：${key}` };
      }
      if (subj === obj) {
        return { code: 3002, itemKey: key, message: `关系不能自环：${key}` };
      }
      if (validPropositionKeys.size > 0) {
        if (!validPropositionKeys.has(subj) && !relationKeys.has(subj)) {
          return { code: 3004, itemKey: key, message: `关系起点不存在：${subj}` };
        }
        if (!validPropositionKeys.has(obj) && !relationKeys.has(obj)) {
          return { code: 3004, itemKey: key, message: `关系终点不存在：${obj}` };
        }
      }
      plannedEdges.set(key, { relationType: relType, subjectKey: subj, objectKey: obj });
    }
  }

  // 关系轮有向环检测（Kahn 拓扑排序；对同向平行边去重后再累加入度，允许同向 S/A 平行边）
  if (!isProp) {
    const effective = new Map<string, ResolvedEdge>();

    for (const [key, prev] of Object.entries(existingDecisions)) {
      if (!prev || !itemByKey.has(key)) continue;
      if (prev.decision === AdjudicationDecisionItem.decision.EXCLUDE) continue;
      if (prev.decision === AdjudicationDecisionItem.decision.SELECT_VERSION && prev.sourceVersionId) {
        const form = itemByKey.get(key)?.forms.find((f) => f.versionId === prev.sourceVersionId && f.present);
        if (form) {
          effective.set(key, {
            relationType: form.relationType,
            subjectKey: form.subjectKey,
            objectKey: form.objectKey,
          });
        }
      } else if (prev.relationType && prev.subjectKey && prev.objectKey) {
        effective.set(key, {
          relationType: prev.relationType,
          subjectKey: prev.subjectKey,
          objectKey: prev.objectKey,
        });
      }
    }

    for (const item of roundItems) {
      if (effective.has(item.itemKey) || item.conflict) continue;
      const form = item.forms.find((f) => f.present);
      if (form) {
        effective.set(item.itemKey, {
          relationType: form.relationType,
          subjectKey: form.subjectKey,
          objectKey: form.objectKey,
        });
      }
    }

    for (const [key, edge] of plannedEdges.entries()) {
      if (edge === null) {
        effective.delete(key);
      } else {
        effective.set(key, edge);
      }
    }

    const adj = new Map<string, Set<string>>();
    const indegree = new Map<string, number>();
    for (const edge of effective.values()) {
      if (!edge.relationType || !edge.subjectKey || !edge.objectKey) continue;
      if (edge.relationType.toUpperCase() === 'I') continue;
      if (!adj.has(edge.subjectKey)) adj.set(edge.subjectKey, new Set());
      const targets = adj.get(edge.subjectKey)!;
      if (!indegree.has(edge.subjectKey)) indegree.set(edge.subjectKey, 0);
      if (!targets.has(edge.objectKey)) {
        targets.add(edge.objectKey);
        indegree.set(edge.objectKey, (indegree.get(edge.objectKey) ?? 0) + 1);
      }
    }

    const queue: string[] = [];
    for (const [node, deg] of indegree.entries()) {
      if (deg === 0) queue.push(node);
    }
    let visited = 0;
    while (queue.length > 0) {
      const node = queue.shift()!;
      visited += 1;
      for (const next of adj.get(node) ?? []) {
        const rem = (indegree.get(next) ?? 0) - 1;
        indegree.set(next, rem);
        if (rem === 0) queue.push(next);
      }
    }
    if (visited < indegree.size) {
      return { code: 3002, message: '裁定后的关系存在环，请先处理关系冲突' };
    }
  }

  return null;
}

export function validateAdjudicationBatch(
  itemType: AdjudicationRequest.itemType,
  decisions: readonly AdjudicationDecisionItem[],
  roundItems: readonly NormalizedComparisonItem[],
  existingDecisions: Readonly<Record<string, AdjudicationDecisionItem | undefined>>,
  validPropositionKeys: ReadonlySet<string>,
): AdjudicationValidationError | null {
  return validateAdjudicationDecisions(
    itemType,
    decisions,
    roundItems,
    existingDecisions,
    validPropositionKeys,
    { enforceMaxBatch: true },
  );
}

function splitLabelCode(raw: string | null | undefined): {
  labelCode: string | null;
  subLabelCode: string | null;
} {
  const code = (raw ?? '').trim();
  if (!code) return { labelCode: null, subLabelCode: null };
  if (code.startsWith('GM-')) return { labelCode: 'GM', subLabelCode: code };
  if (code === 'SM-C') return { labelCode: 'SM', subLabelCode: 'SM-C' };
  return { labelCode: code, subLabelCode: null };
}

/**
 * 构建第二轮 / 定稿只读视图的论证结构图模型：
 * 1. 必须确认全量关系加载成功且完整（失败或加载中绝不以空集/缓存冒充正常）；
 * 2. 若存在成员缺失的多成员同一关系（I），暂停图示并明确告警；
 * 3. 若存在未在本会话确认/回显结论的分歧关系，禁止用首个候选冒充已保存结论，暂停图示；
 * 4. 优先消费当前草稿覆盖已保存结论；缺少权威定稿命题且第一轮曾有分歧时暂停图示、绝不伪造 SM 节点。
 */
export function buildAdjudicationDiagramState(params: {
  round1Comparison: NormalizedComparison | null;
  round1Items: readonly NormalizedComparisonItem[];
  round2Items: readonly NormalizedComparisonItem[];
  round2FullItemsStatus: 'idle' | 'loading' | 'loaded' | 'failed';
  round2FullItemsComplete: boolean;
  round2EffectiveDecisions: Readonly<Record<string, AdjudicationDecisionItem | undefined>>;
  authoritativePropositions?: readonly AuthoritativeFinalizedProposition[] | null;
}): AdjudicationDiagramState {
  const {
    round1Comparison,
    round1Items,
    round2Items,
    round2FullItemsStatus,
    round2FullItemsComplete,
    round2EffectiveDecisions,
    authoritativePropositions,
  } = params;

  if (round2FullItemsStatus === 'loading') {
    return {
      status: 'full_items_loading',
      canRenderDiagram: false,
      notice: '正在加载第二轮全量关系条目以核验完整性…',
      incompleteIdentityKeys: [],
      propositions: [],
      relations: [],
    };
  }

  if (!round2FullItemsComplete) {
    return {
      status: 'full_items_incomplete',
      canRenderDiagram: false,
      notice:
        '第二轮全量关系比对加载失败或条目不完整，已暂停论证图示预览并禁止最终冻结；请点击「重试全量比对」后重试。',
      incompleteIdentityKeys: [],
      propositions: [],
      relations: [],
    };
  }

  const relItems = round2Items.filter((i) => i.itemType === ComparisonItemVO.itemType.RELATION);
  if (relItems.length === 0) {
    return {
      status: 'empty',
      canRenderDiagram: false,
      notice: null,
      incompleteIdentityKeys: [],
      propositions: [],
      relations: [],
    };
  }

  // 1) 检查多成员同一关系（I）成员完整性
  const incompleteIdentity = detectIncompleteIdentityRelations(relItems, round2EffectiveDecisions);
  if (incompleteIdentity.length > 0) {
    const keys = incompleteIdentity.map((i) => i.itemKey);
    return {
      status: 'incomplete_identity_relations',
      canRenderDiagram: false,
      notice: `关系 ${keys.join('、')} 为多成员同一关系（I），当前服务端未返回完整成员列表，已暂停图示预览并限制冻结，避免静默漏画或伪造二元关系。`,
      incompleteIdentityKeys: keys,
      propositions: [],
      relations: [],
    };
  }

  // 2) 解析当前有效关系边（禁止用首个候选冒充未知的历史分歧结论）
  const relationKeys = new Set<string>(relItems.map((i) => i.itemKey));
  const rawRelations: Array<{
    key: string;
    type: string;
    from: string | null;
    to: string | null;
    members: string[];
  }> = [];
  const unknownConflictKeys: string[] = [];

  for (const item of relItems) {
    const dec = round2EffectiveDecisions[item.itemKey];
    if (dec?.decision === AdjudicationDecisionItem.decision.EXCLUDE) continue;

    if (!dec && item.conflict) {
      unknownConflictKeys.push(item.itemKey);
      continue;
    }

    let type: string | null = null;
    let from: string | null = null;
    let to: string | null = null;
    let members: string[] = [];

    if (dec?.decision === AdjudicationDecisionItem.decision.SELECT_VERSION && dec.sourceVersionId) {
      const chosen = item.forms.find((f) => f.versionId === dec.sourceVersionId && f.present);
      type = chosen?.relationType ?? null;
      from = chosen?.subjectKey ?? null;
      to = chosen?.objectKey ?? null;
      members = rawMemberKeys(chosen?.memberKeys);
    } else if (
      dec?.decision === AdjudicationDecisionItem.decision.CREATE_NEW ||
      dec?.decision === AdjudicationDecisionItem.decision.MERGE
    ) {
      type = dec.relationType ?? null;
      from = dec.subjectKey?.trim() || null;
      to = dec.objectKey?.trim() || null;
      members = rawMemberKeys(dec.memberKeys);
    } else {
      const firstPresent = item.forms.find((f) => f.present);
      type = firstPresent?.relationType ?? null;
      from = firstPresent?.subjectKey ?? null;
      to = firstPresent?.objectKey ?? null;
      members = rawMemberKeys(firstPresent?.memberKeys);
    }

    if (type && isIdentityRelationType(type)) {
      rawRelations.push({ key: item.itemKey, type, from: null, to: null, members });
    } else if (type && from && to) {
      rawRelations.push({ key: item.itemKey, type, from, to, members: [] });
    }
  }

  if (unknownConflictKeys.length > 0) {
    const sample = unknownConflictKeys.slice(0, 5).join('、');
    const suffix = unknownConflictKeys.length > 5 ? ` 等 ${unknownConflictKeys.length} 项` : '';
    return {
      status: 'unresolved_conflict_history',
      canRenderDiagram: false,
      notice: `分歧关系 ${sample}${suffix} 尚未在当前会话明确选择结论或缺少历史裁定回显，为避免以默认候选冒充已保存结论，已暂停图示预览。`,
      incompleteIdentityKeys: [],
      propositions: [],
      relations: [],
    };
  }

  // 3) 获取可靠的定稿命题节点列表（绝不伪造 SM 节点）
  const propositions: AnnotationProposition[] = [];
  const propKeys = new Set<string>();

  if (authoritativePropositions && authoritativePropositions.length > 0) {
    for (const node of authoritativePropositions) {
      const { labelCode, subLabelCode } = splitLabelCode(node.labelCode);
      propositions.push({
        id: node.itemKey,
        code: node.itemKey,
        segmentId: node.stableId ?? `adj_${node.itemKey}`,
        text: node.text,
        labelCode,
        subLabelCode,
      });
      propKeys.add(node.itemKey);
    }
  } else {
    const r1Props = round1Items.filter((i) => i.itemType === ComparisonItemVO.itemType.PROPOSITION);
    const hasRound1Conflicts =
      round1Comparison === null ||
      round1Comparison.summary.conflictItems > 0 ||
      r1Props.some((i) => i.conflict || /#\d+$/.test(i.itemKey));

    if (hasRound1Conflicts || r1Props.length === 0) {
      return {
        status: 'missing_authoritative_propositions',
        canRenderDiagram: false,
        notice:
          '第一轮命题存在历史分歧或缺少服务端定稿命题映射，暂无法可靠关联关系端点，已暂停论证图示预览以避免错连已剔除命题；您仍可继续核对关系条目并提交裁定。',
        incompleteIdentityKeys: [],
        propositions: [],
        relations: [],
      };
    }

    for (const item of r1Props) {
      const firstPresent = item.forms.find((f) => f.present);
      if (!firstPresent) continue;
      const { labelCode, subLabelCode } = splitLabelCode(firstPresent.labelCode);
      propositions.push({
        id: item.itemKey,
        code: item.itemKey,
        segmentId: `adj_${item.itemKey}`,
        text: firstPresent.text ?? item.itemKey,
        labelCode,
        subLabelCode,
      });
      propKeys.add(item.itemKey);
    }
  }

  for (const r of rawRelations) {
    const endpoints = isIdentityRelationType(r.type)
      ? r.members
      : [r.from, r.to].filter((endpoint): endpoint is string => Boolean(endpoint));
    for (const endpoint of endpoints) {
      const isRel = relationKeys.has(endpoint);
      if (!isRel && !propKeys.has(endpoint)) {
        return {
          status: 'missing_authoritative_propositions',
          canRenderDiagram: false,
          notice: `关系 ${r.key} 引用了命题节点 ${endpoint}，但当前缺少该节点的定稿映射数据，已暂停图示预览以避免展示错误节点。`,
          incompleteIdentityKeys: [],
          propositions: [],
          relations: [],
        };
      }
    }
  }

  const makeRef = (key: string): AnnotationRef => ({
    kind: relationKeys.has(key) ? AnnotationRef.kind.RELATION : AnnotationRef.kind.PROPOSITION,
    id: key,
  });

  const relations: AnnotationRelation[] = rawRelations.map((r) => {
    if (isIdentityRelationType(r.type)) {
      return {
        id: r.key,
        code: r.key,
        type: IdentityAnnotationRelation.type.I,
        memberRefs: r.members.map(makeRef),
      };
    }
    const dirType =
      r.type === 'A'
        ? DirectedAnnotationRelation.type.A
        : r.type === 'J'
          ? DirectedAnnotationRelation.type.J
          : r.type === 'M'
            ? DirectedAnnotationRelation.type.M
            : DirectedAnnotationRelation.type.S;
    return {
      id: r.key,
      code: r.key,
      type: dirType,
      fromRef: makeRef(r.from as string),
      toRef: makeRef(r.to as string),
    };
  });

  return {
    status: 'ready',
    canRenderDiagram: true,
    notice: null,
    incompleteIdentityKeys: [],
    propositions,
    relations,
  };
}
