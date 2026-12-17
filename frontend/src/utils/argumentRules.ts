/**
 * 法律论证关系业务规则引擎（对齐正式指南 v1.2、设计说明书 V1.5 §6.4 与后端 AnnotationDraftValidator）：
 * - 递归生成完整嵌套形式化表达，如 S(M(P4, J(P2, P3)), P5)
 * - 拒绝完全同型的重复关系（S/A/J 有序判重，M/I 无序集合等价判重）
 * - 警告不阻断：端点类型不符合法学常见模式时给出建议提示，确认后仍可保存
 */

import {
  AnnotationRef,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';

export interface RelationRuleWarning {
  ruleCode: string;
  message: string;
}

function refKey(ref: AnnotationRef): string {
  return `${ref.kind}:${ref.id}`;
}

/** 递归展开多层嵌套关系的标准形式化表达式（带防环保护）。 */
export function formatNestedRelationExpression(
  relation: AnnotationRelation,
  propositions: AnnotationProposition[],
  relations: AnnotationRelation[],
  visited = new Set<string>(),
): string {
  if (visited.has(relation.id)) return relation.code;
  const nextVisited = new Set(visited);
  nextVisited.add(relation.id);

  const propMap = new Map(propositions.map((p) => [p.id, p]));
  const relMap = new Map(relations.map((r) => [r.id, r]));

  const formatEndpoint = (ref: AnnotationRef): string => {
    if (ref.kind === AnnotationRef.kind.PROPOSITION) {
      return propMap.get(ref.id)?.code ?? ref.id;
    }
    const targetRel = relMap.get(ref.id);
    return targetRel
      ? formatNestedRelationExpression(targetRel, propositions, relations, nextVisited)
      : ref.id;
  };

  if (relation.type === IdentityAnnotationRelation.type.I) {
    return `I(${relation.memberRefs.map(formatEndpoint).join(', ')})`;
  }
  return `${relation.type}(${formatEndpoint(relation.fromRef)}, ${formatEndpoint(relation.toRef)})`;
}

/**
 * 判断候选关系是否与既有关系完全同型重复（硬阻断）。
 * 对齐后端 AnnotationDraftValidator：I 与 M 为无向对称关系按无序端点判重，S/A/J 按有序端点判重。
 */
export function isDuplicateRelation(
  candidate: AnnotationRelation,
  existing: AnnotationRelation[],
): boolean {
  for (const rel of existing) {
    if (rel.id === candidate.id || rel.type !== candidate.type) continue;
    if (candidate.type === IdentityAnnotationRelation.type.I && rel.type === IdentityAnnotationRelation.type.I) {
      const a = candidate.memberRefs.map(refKey).sort().join('|');
      const b = rel.memberRefs.map(refKey).sort().join('|');
      if (a === b) return true;
    } else if (
      candidate.type === DirectedAnnotationRelation.type.M &&
      rel.type === DirectedAnnotationRelation.type.M
    ) {
      const a = [refKey(candidate.fromRef), refKey(candidate.toRef)].sort().join('|');
      const b = [refKey(rel.fromRef), refKey(rel.toRef)].sort().join('|');
      if (a === b) return true;
    } else if (
      candidate.type !== IdentityAnnotationRelation.type.I &&
      rel.type !== IdentityAnnotationRelation.type.I
    ) {
      if (refKey(candidate.fromRef) === refKey(rel.fromRef) && refKey(candidate.toRef) === refKey(rel.toRef)) {
        return true;
      }
    }
  }
  return false;
}

function getEffectiveLabel(
  ref: AnnotationRef,
  propMap: Map<string, AnnotationProposition>,
): string | null {
  if (ref.kind !== AnnotationRef.kind.PROPOSITION) return null;
  const prop = propMap.get(ref.id);
  if (!prop) return null;
  return prop.subLabelCode || prop.labelCode;
}

function isGeneralNorm(label: string | null): boolean {
  return Boolean(label && (label === 'GM' || label.startsWith('GM-')));
}

function isIndividualJudgment(label: string | null): boolean {
  return Boolean(label && (label === 'SF' || label === 'SM' || label === 'SM-C'));
}

/**
 * 评估候选关系的法学建议规则（警告不阻断）：
 * 返回空数组表示完全符合建议；非空时提示标注员确认后仍可保存。
 */
export function evaluateRelationWarnings(
  candidate: AnnotationRelation,
  propositions: AnnotationProposition[],
  relations: AnnotationRelation[],
): RelationRuleWarning[] {
  const warnings: RelationRuleWarning[] = [];
  const propMap = new Map(propositions.map((p) => [p.id, p]));
  const relMap = new Map(relations.map((r) => [r.id, r]));

  if (candidate.type === IdentityAnnotationRelation.type.I) {
    const labels = new Set(
      candidate.memberRefs
        .map((m) => getEffectiveLabel(m, propMap))
        .filter((v): v is string => Boolean(v)),
    );
    if (labels.size > 1) {
      warnings.push({
        ruleCode: 'RULE-I-TYPE',
        message: `同一关系（I）成员包含不同命题类别（${[...labels].join(' / ')}），请确认它们确实表达同一主张。`,
      });
    }
    return warnings;
  }

  const fromLabel = getEffectiveLabel(candidate.fromRef, propMap);
  const toLabel = getEffectiveLabel(candidate.toRef, propMap);

  if (candidate.type === DirectedAnnotationRelation.type.M) {
    if (
      !isGeneralNorm(fromLabel) &&
      !isGeneralNorm(toLabel) &&
      (isIndividualJudgment(fromLabel) || isIndividualJudgment(toLabel))
    ) {
      warnings.push({
        ruleCode: 'RULE-M-ENDPOINT',
        message: `匹配关系（M）通常连接一般规范（GM-L / GM-I / GM-U / GM-M / GM-O）与案件事实或组合节点，当前两端未包含一般规范（${fromLabel ?? '关系节点'} / ${toLabel ?? '关系节点'}），请核对是否应为支持（S）或组合（J）。`,
      });
    }
  }

  if (
    candidate.type === DirectedAnnotationRelation.type.S ||
    candidate.type === DirectedAnnotationRelation.type.A
  ) {
    if (toLabel === 'GM-L') {
      warnings.push({
        ruleCode: 'RULE-SA-TARGET',
        message: '支持/反对关系的终点为制定法条文（GM-L）；裁判理由中法条通常作为大前提而非被论证的结论，请核对方向是否颠倒。',
      });
    }
  }

  if (candidate.type === DirectedAnnotationRelation.type.J) {
    const fromRel = candidate.fromRef.kind === AnnotationRef.kind.RELATION ? relMap.get(candidate.fromRef.id) : null;
    const toRel = candidate.toRef.kind === AnnotationRef.kind.RELATION ? relMap.get(candidate.toRef.id) : null;
    if (fromRel?.type === DirectedAnnotationRelation.type.S || toRel?.type === DirectedAnnotationRelation.type.S) {
      warnings.push({
        ruleCode: 'RULE-J-NEST',
        message: '组合关系（J）一般先将多个前提合并，再整体支持结论（如 S(J(P1, P2), P3)），当前端点已包含支持关系，请核对层级。',
      });
    }
  }

  return warnings;
}
