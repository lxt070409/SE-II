/**
 * 关系图结构校验与双图判环（严格对齐后端 AnnotationDraftValidator.java §118–200）
 * 1) 依赖图 dependencies：检查全部五类关系的嵌套引用环（R -> 引用端点），成环返回 3002；
 * 2) 有向语义图 directed：仅检查 S/A/J 的 fromRef -> toRef 有向环，成环返回 3002；
 * 3) M/I 为无向对称关系：M 自环返回 3002；M/I 按无序端点集合判重返回 9002，S/A/J 按有序端点判重返回 9002；
 * 4) 命题端点必须为已标注的一级论证要素命题（排除未标注及非论证要素）。
 */

import {
  AnnotationRef,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';

export interface RelationValidationError {
  code: 3002 | 9002;
  message: string;
}

const ID_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;
const BINARY_TYPES = new Set<string>([
  DirectedAnnotationRelation.type.S,
  DirectedAnnotationRelation.type.A,
  DirectedAnnotationRelation.type.J,
  DirectedAnnotationRelation.type.M,
]);

function refKey(ref: AnnotationRef): string {
  return `${ref.kind}:${ref.id}`;
}

function isValidRef(raw: unknown): raw is AnnotationRef {
  if (!raw || typeof raw !== 'object') return false;
  const candidate = raw as Partial<AnnotationRef>;
  const validKind =
    candidate.kind === AnnotationRef.kind.PROPOSITION ||
    candidate.kind === AnnotationRef.kind.RELATION;
  return validKind && typeof candidate.id === 'string' && ID_PATTERN.test(candidate.id);
}

function extractEndpoints(raw: unknown): { refs: AnnotationRef[]; isIdentity: boolean } | RelationValidationError {
  if (!raw || typeof raw !== 'object') {
    return { code: 9002, message: '关系条目必须为对象' };
  }
  const rel = raw as Record<string, unknown>;
  if (typeof rel.id !== 'string' || !ID_PATTERN.test(rel.id)) {
    return { code: 9002, message: '关系 id 缺失或格式非法' };
  }
  if (typeof rel.code !== 'string' || rel.code.trim().length === 0 || rel.code.length > 32) {
    return { code: 9002, message: `关系 ${rel.id} 的 code 缺失或超长` };
  }

  if (rel.type === IdentityAnnotationRelation.type.I) {
    if (rel.fromRef !== undefined || rel.toRef !== undefined) {
      return { code: 9002, message: `同一关系 ${rel.code} 不允许包含 fromRef 或 toRef` };
    }
    if (!Array.isArray(rel.memberRefs) || rel.memberRefs.length < 2) {
      return { code: 9002, message: `同一关系 ${rel.code} 至少需要两个成员` };
    }
    const seen = new Set<string>();
    const refs: AnnotationRef[] = [];
    for (const item of rel.memberRefs) {
      if (!isValidRef(item)) {
        return { code: 9002, message: `同一关系 ${rel.code} 包含非法成员引用` };
      }
      const key = refKey(item);
      if (seen.has(key)) {
        return { code: 9002, message: `同一关系 ${rel.code} 存在重复成员` };
      }
      seen.add(key);
      refs.push(item);
    }
    return { refs, isIdentity: true };
  }

  if (typeof rel.type !== 'string' || !BINARY_TYPES.has(rel.type)) {
    return { code: 9002, message: `关系 ${rel.code} 的类型非法` };
  }
  if (rel.memberRefs !== undefined) {
    return { code: 9002, message: `二元关系 ${rel.code} 不允许包含 memberRefs` };
  }
  if (!isValidRef(rel.fromRef) || !isValidRef(rel.toRef)) {
    return { code: 9002, message: `二元关系 ${rel.code} 必须提供合法的 fromRef 与 toRef` };
  }
  return { refs: [rel.fromRef, rel.toRef], isIdentity: false };
}

export function hasCycleKahn(edges: Map<string, Set<string>>): boolean {
  const indegree = new Map<string, number>();
  for (const [source, targets] of edges.entries()) {
    if (!indegree.has(source)) indegree.set(source, 0);
    for (const target of targets) {
      indegree.set(target, (indegree.get(target) ?? 0) + 1);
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
    for (const target of edges.get(node) ?? []) {
      const nextDeg = (indegree.get(target) ?? 0) - 1;
      indegree.set(target, nextDeg);
      if (nextDeg === 0) queue.push(target);
    }
  }
  return visited < indegree.size;
}

export interface ValidateRelationsOptions {
  propositions?: AnnotationProposition[];
  nonPropositionCodes?: ReadonlySet<string>;
  propositionLevel1Codes?: ReadonlySet<string>;
}

export function validateRelationsGraph(
  relations: unknown,
  options: ValidateRelationsOptions = {},
): RelationValidationError | null {
  if (!Array.isArray(relations)) {
    return { code: 9002, message: 'relations 必须为数组' };
  }

  const seenEdges = new Map<string, string>();
  const dependencies = new Map<string, Set<string>>();
  const directed = new Map<string, Set<string>>();
  const propMap = new Map<string, AnnotationProposition>();
  for (const p of options.propositions ?? []) {
    propMap.set(p.id, p);
  }

  for (const raw of relations) {
    const extracted = extractEndpoints(raw);
    if ('code' in extracted) return extracted;

    const rel = raw as AnnotationRelation;
    const selfKey = `${AnnotationRef.kind.RELATION}:${rel.id}`;
    if (dependencies.has(selfKey)) {
      return { code: 9002, message: `关系 ID 重复：${rel.id}` };
    }
    const keys = extracted.refs.map(refKey);
    dependencies.set(selfKey, new Set(keys));

    const symmetric =
      rel.type === IdentityAnnotationRelation.type.I ||
      rel.type === DirectedAnnotationRelation.type.M;

    if (
      rel.type === DirectedAnnotationRelation.type.M &&
      keys[0] === keys[1]
    ) {
      return { code: 3002, message: `匹配关系 ${rel.code} 不能连接同一节点` };
    }

    const edgeSignature = symmetric
      ? `${rel.type}:${[...keys].sort().join('|')}`
      : `${rel.type}:${keys[0]}->${keys[1]}`;
    const prevId = seenEdges.get(edgeSignature);
    if (prevId) {
      return { code: 9002, message: `关系与 ${prevId} 重复` };
    }
    seenEdges.set(edgeSignature, rel.id);

    if (!symmetric) {
      const dirRel = rel as DirectedAnnotationRelation;
      const fromKey = refKey(dirRel.fromRef);
      const toKey = refKey(dirRel.toRef);
      const set = directed.get(fromKey) ?? new Set<string>();
      set.add(toKey);
      directed.set(fromKey, set);
    }
  }

  for (const [selfKey, targets] of dependencies.entries()) {
    for (const target of targets) {
      if (target.startsWith(`${AnnotationRef.kind.RELATION}:`)) {
        if (!dependencies.has(target)) {
          return { code: 9002, message: `关系 ${selfKey} 引用了不存在的关系 ${target}` };
        }
      } else if (options.propositions) {
        const propId = target.slice(`${AnnotationRef.kind.PROPOSITION}:`.length);
        const prop = propMap.get(propId);
        if (!prop) {
          return { code: 9002, message: `关系 ${selfKey} 引用了不存在的命题 ${propId}` };
        }
        if (!prop.labelCode) {
          return { code: 9002, message: `未标注的命题 ${prop.code} 不能作为关系端点` };
        }
        if (options.nonPropositionCodes?.has(prop.labelCode)) {
          return { code: 9002, message: `非论证要素命题 ${prop.code} (${prop.labelCode}) 不能作为关系端点` };
        }
        if (
          options.propositionLevel1Codes &&
          options.propositionLevel1Codes.size > 0 &&
          !options.propositionLevel1Codes.has(prop.labelCode)
        ) {
          return { code: 9002, message: `关系只能引用本草稿中的论证命题（${prop.code} 标签 ${prop.labelCode} 无效）` };
        }
      }
    }
  }

  if (hasCycleKahn(dependencies)) {
    return { code: 3002, message: '关系存在自环或嵌套引用依赖环' };
  }
  if (hasCycleKahn(directed)) {
    return { code: 3002, message: '有向论证关系（S/A/J）存在循环' };
  }
  return null;
}
