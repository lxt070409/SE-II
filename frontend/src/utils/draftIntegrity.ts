/**
 * 切分、命题、关系三集合引用完整性同步纯函数。
 * 保证拆分、合并与撤销重做时三集合同步演化，不产生悬空 segmentId 或悬空关系端点。
 */

import {
  AnnotationRef,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
  type AnnotationSegment,
} from '@/api/generated';
import { sliceSegmentText } from './segmentation';

export interface DraftTriplet {
  segments: AnnotationSegment[];
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
}

/**
 * 服务端最近一次切分与命题持久化状态锚点：
 * - rangeToSegmentId: 已对齐的 [charStart:charEnd -> segmentId] 映射，相同区间优先恢复原 ID；
 * - segmentIdToText: 服务端当前持久化命题对应的 segmentId -> text，防止异位同文误复用；
 * - reservedSegmentIds: 服务端切分或命题仍在引用的全部 segmentId，新建片段严格避让；
 * - reservedPropositionIds: 服务端命题仍在使用的全部 propositionId，新建命题严格避让。
 */
export interface PersistedSegmentAnchor {
  rangeToSegmentId: ReadonlyMap<string, string>;
  segmentIdToText: ReadonlyMap<string, string>;
  reservedSegmentIds: ReadonlySet<string>;
  reservedPropositionIds: ReadonlySet<string>;
}

function rangeKey(charStart: number, charEnd: number): string {
  return `${charStart}:${charEnd}`;
}

export function createEmptyPersistedAnchor(): PersistedSegmentAnchor {
  return {
    rangeToSegmentId: new Map(),
    segmentIdToText: new Map(),
    reservedSegmentIds: new Set(),
    reservedPropositionIds: new Set(),
  };
}

/** 基于服务端已落盘的切分与命题构建锚点；切分与命题文本一致的区间建立稳定 ID 绑定。 */
export function buildPersistedSegmentAnchor(
  segments: readonly AnnotationSegment[],
  propositions: readonly AnnotationProposition[],
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
): PersistedSegmentAnchor {
  const rangeToSegmentId = new Map<string, string>();
  const segmentIdToText = new Map<string, string>();
  const reservedSegmentIds = new Set<string>();
  const reservedPropositionIds = new Set<string>();

  for (const p of propositions) {
    reservedSegmentIds.add(p.segmentId);
    reservedPropositionIds.add(p.id);
    if (!segmentIdToText.has(p.segmentId)) {
      segmentIdToText.set(p.segmentId, p.text);
    }
  }

  for (const s of segments) {
    reservedSegmentIds.add(s.id);
    const key = rangeKey(s.charStart, s.charEnd);
    const expectedText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, s.charStart, s.charEnd);
    const persistedPropText = segmentIdToText.get(s.id);
    // 仅当该片段尚无命题记录，或已落盘命题文本与当前区间文本精确一致时建立区间绑定
    if (persistedPropText === undefined || persistedPropText === expectedText) {
      if (!rangeToSegmentId.has(key)) {
        rangeToSegmentId.set(key, s.id);
      }
    }
  }

  return {
    rangeToSegmentId,
    segmentIdToText,
    reservedSegmentIds,
    reservedPropositionIds,
  };
}

/** 切分 PUT 成功但命题尚未落盘时，仅补充新落盘片段 ID 至保留集，绝不丢弃旧命题依赖的区间映射。 */
export function extendPersistedSegmentAnchor(
  anchor: PersistedSegmentAnchor,
  persistedSegments: readonly AnnotationSegment[],
): PersistedSegmentAnchor {
  const nextReserved = new Set(anchor.reservedSegmentIds);
  for (const s of persistedSegments) {
    nextReserved.add(s.id);
  }
  return {
    rangeToSegmentId: new Map(anchor.rangeToSegmentId),
    segmentIdToText: new Map(anchor.segmentIdToText),
    reservedSegmentIds: nextReserved,
    reservedPropositionIds: new Set(anchor.reservedPropositionIds),
  };
}

function isSafeToKeepSegmentId(
  segId: string,
  charStart: number,
  charEnd: number,
  text: string,
  anchor?: PersistedSegmentAnchor,
): boolean {
  if (!anchor || !anchor.reservedSegmentIds.has(segId)) return true;
  if (anchor.rangeToSegmentId.get(rangeKey(charStart, charEnd)) === segId) return true;
  const persistedText = anchor.segmentIdToText.get(segId);
  return persistedText === undefined || persistedText !== text;
}

function allocateFreshId(prefix: string, blockedIds: Set<string>, startSeq = 1): string {
  let seq = startSeq;
  while (blockedIds.has(`${prefix}${seq}`)) seq += 1;
  const id = `${prefix}${seq}`;
  blockedIds.add(id);
  return id;
}

export function cloneDraftTriplet(triplet: DraftTriplet): DraftTriplet {
  return {
    segments: triplet.segments.map((s) => ({ ...s })),
    propositions: triplet.propositions.map((p) => ({ ...p })),
    relations: triplet.relations.map((r) =>
      r.type === IdentityAnnotationRelation.type.I
        ? { ...r, memberRefs: r.memberRefs.map((m) => ({ ...m })) }
        : { ...r, fromRef: { ...r.fromRef }, toRef: { ...r.toRef } },
    ),
  };
}

function nextCodeNumber(items: Array<{ code: string }>, prefix: string): number {
  let max = 0;
  for (const item of items) {
    if (item.code.startsWith(prefix)) {
      const n = Number(item.code.slice(prefix.length));
      if (Number.isInteger(n) && n > max) max = n;
    }
  }
  return max + 1;
}

/** 级联清理所有直接或间接引用了缺失命题/关系的悬空关系。 */
export function pruneDanglingRelations(
  propositions: AnnotationProposition[],
  relations: AnnotationRelation[],
): AnnotationRelation[] {
  const validPropIds = new Set(propositions.map((p) => p.id));
  let current = relations.slice();

  while (true) {
    const validRelIds = new Set(current.map((r) => r.id));
    const refExists = (ref: AnnotationRef): boolean =>
      ref.kind === AnnotationRef.kind.PROPOSITION
        ? validPropIds.has(ref.id)
        : validRelIds.has(ref.id);

    const next = current.filter((rel) => {
      if (rel.type === IdentityAnnotationRelation.type.I) {
        return rel.memberRefs.every(refExists) && rel.memberRefs.length >= 2;
      }
      return refExists(rel.fromRef) && refExists(rel.toRef);
    });
    if (next.length === current.length) {
      return next;
    }
    current = next;
  }
}

/** 拆分指定片段，并同步更新左侧命题文本、为右侧新片段创建新命题（共用持久化锚点避免复用旧 ID）。 */
export function splitSegmentWithSync(
  triplet: DraftTriplet,
  segId: string,
  splitOffset: number,
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
  anchor?: PersistedSegmentAnchor,
): { next: DraftTriplet; createdSegmentId: string; createdPropId: string } | null {
  const idx = triplet.segments.findIndex((s) => s.id === segId);
  if (idx < 0) return null;
  const target = triplet.segments[idx];
  if (splitOffset <= target.charStart || splitOffset >= target.charEnd) return null;

  const cloned = cloneDraftTriplet(triplet);
  const leftText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, target.charStart, splitOffset);
  const rightText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, splitOffset, target.charEnd);

  const otherSegIds = new Set(cloned.segments.filter((_, i) => i !== idx).map((s) => s.id));
  const blockedFreshSegIds = new Set<string>([
    ...otherSegIds,
    target.id,
    ...(anchor?.reservedSegmentIds ?? []),
  ]);

  let leftId: string | null = null;
  let rightId: string | null = null;

  const leftAnchored = anchor?.rangeToSegmentId.get(rangeKey(target.charStart, splitOffset));
  if (leftAnchored && !otherSegIds.has(leftAnchored)) {
    leftId = leftAnchored;
  }
  const rightAnchored = anchor?.rangeToSegmentId.get(rangeKey(splitOffset, target.charEnd));
  if (rightAnchored && !otherSegIds.has(rightAnchored) && rightAnchored !== leftId) {
    rightId = rightAnchored;
  }

  if (!leftId) {
    if (
      target.id !== rightId &&
      !otherSegIds.has(target.id) &&
      isSafeToKeepSegmentId(target.id, target.charStart, splitOffset, leftText, anchor)
    ) {
      leftId = target.id;
    } else {
      leftId = allocateFreshId('seg_', blockedFreshSegIds, cloned.segments.length + 1);
    }
  }
  blockedFreshSegIds.add(leftId);

  if (!rightId) {
    rightId = allocateFreshId('seg_', blockedFreshSegIds, cloned.segments.length + 1);
  }
  const createdSegmentId = rightId;

  const leftSeg: AnnotationSegment = { id: leftId, charStart: target.charStart, charEnd: splitOffset };
  const rightSeg: AnnotationSegment = { id: createdSegmentId, charStart: splitOffset, charEnd: target.charEnd };
  cloned.segments.splice(idx, 1, leftSeg, rightSeg);

  const blockedPropIds = new Set<string>([
    ...cloned.propositions.map((p) => p.id),
    ...(anchor?.reservedPropositionIds ?? []),
  ]);
  const createdPropId = allocateFreshId('prop_', blockedPropIds, cloned.propositions.length + 1);
  const createdCode = `P${nextCodeNumber(cloned.propositions, 'P')}`;

  const propIdx = cloned.propositions.findIndex((p) => p.segmentId === target.id);
  const newProp: AnnotationProposition = {
    id: createdPropId,
    code: createdCode,
    segmentId: createdSegmentId,
    text: rightText,
    labelCode: null,
    subLabelCode: null,
  };

  if (propIdx >= 0) {
    cloned.propositions[propIdx] = {
      ...cloned.propositions[propIdx],
      segmentId: leftId,
      text: leftText,
    };
    cloned.propositions.splice(propIdx + 1, 0, newProp);
  } else {
    cloned.propositions.push(newProp);
  }

  return { next: cloned, createdSegmentId, createdPropId };
}

/** 合并指定片段与其后继片段，同步更新左侧命题文本、移除右侧命题并级联清理悬空关系。 */
export function mergeSegmentsWithSync(
  triplet: DraftTriplet,
  segId: string,
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
  anchor?: PersistedSegmentAnchor,
): { next: DraftTriplet; removedPropIds: string[]; removedRelationIds: string[] } | null {
  const idx = triplet.segments.findIndex((s) => s.id === segId);
  if (idx < 0 || idx >= triplet.segments.length - 1) return null;

  const cloned = cloneDraftTriplet(triplet);
  const left = cloned.segments[idx];
  const right = cloned.segments[idx + 1];
  const mergedText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, left.charStart, right.charEnd);

  const otherSegIds = new Set(cloned.segments.filter((_, i) => i !== idx && i !== idx + 1).map((s) => s.id));
  const anchoredMergedId = anchor?.rangeToSegmentId.get(rangeKey(left.charStart, right.charEnd));
  let mergedId: string;
  if (anchoredMergedId && !otherSegIds.has(anchoredMergedId)) {
    mergedId = anchoredMergedId;
  } else if (isSafeToKeepSegmentId(left.id, left.charStart, right.charEnd, mergedText, anchor)) {
    mergedId = left.id;
  } else {
    const blockedFreshSegIds = new Set<string>([
      ...otherSegIds,
      left.id,
      right.id,
      ...(anchor?.reservedSegmentIds ?? []),
    ]);
    mergedId = allocateFreshId('seg_', blockedFreshSegIds, cloned.segments.length);
  }

  const mergedSeg: AnnotationSegment = { id: mergedId, charStart: left.charStart, charEnd: right.charEnd };
  cloned.segments.splice(idx, 2, mergedSeg);

  const removedPropIds = cloned.propositions
    .filter((p) => p.segmentId === right.id)
    .map((p) => p.id);

  cloned.propositions = cloned.propositions
    .filter((p) => p.segmentId !== right.id)
    .map((p) => (p.segmentId === left.id ? { ...p, segmentId: mergedId, text: mergedText } : p));

  const prevRelIds = new Set(cloned.relations.map((r) => r.id));
  cloned.relations = pruneDanglingRelations(cloned.propositions, cloned.relations);
  const nextRelIds = new Set(cloned.relations.map((r) => r.id));
  const removedRelationIds = [...prevRelIds].filter((id) => !nextRelIds.has(id));

  return { next: cloned, removedPropIds, removedRelationIds };
}

/** 切分已落盘但命题 PUT 中断时，沿用有效 ID，变更过的文本必须重新标注。 */
export function recoverPropositions(
  segments: AnnotationSegment[],
  propositions: AnnotationProposition[],
  text: string,
  start: number,
  end: number,
): AnnotationProposition[] | null {
  const bySegment = new Map(propositions.map((p) => [p.segmentId, p]));
  const used = new Set(propositions.map((p) => p.id));
  let seq = nextCodeNumber(propositions, 'P');
  let changed = segments.length !== propositions.length;
  const next = segments.map((seg) => {
    const original = bySegment.get(seg.id);
    const value = sliceSegmentText(text, start, end, seg.charStart, seg.charEnd);
    if (original?.text === value) return original;
    changed = true;
    while (used.has(`prop_${seq}`)) seq++;
    const identity = original ?? { id: `prop_${seq}`, code: `P${seq++}`, segmentId: seg.id };
    return { ...identity, text: value, labelCode: null, subLabelCode: null };
  });
  return changed ? next : null;
}

/**
 * 用一整套新切分（例如按句号/分号一键首次切分）替换当前切分：
 * 1) 片段 ID：相同区间 [charStart, charEnd) 严格复用原 segmentId，新增区间避开全部旧 segmentId，
 *    避免切分 PUT 成功而命题 PUT 中断后重载时，重复文本按旧 segmentId 错位导致标签静默互换；
 * 2) 命题 ID 与标签：按旧精确区间与文本一对一认领并保留既有命题 ID 与标签，新增区间避开全部旧命题 ID；
 * 3) 关系清理：仅保留端点均属于存活命题集合的关系，防止旧关系误指新建命题。
 */
export function replaceAllSegmentsWithSync(
  triplet: DraftTriplet,
  nextSegments: AnnotationSegment[],
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
  anchor?: PersistedSegmentAnchor,
): DraftTriplet {
  const cloned = cloneDraftTriplet(triplet);
  const oldSegById = new Map<string, AnnotationSegment>(
    cloned.segments.map((s) => [s.id, s]),
  );
  const oldSegIdByRange = new Map<string, string>();
  const allOldSegIds = new Set<string>();
  for (const s of cloned.segments) {
    allOldSegIds.add(s.id);
    const rKey = rangeKey(s.charStart, s.charEnd);
    if (!oldSegIdByRange.has(rKey)) {
      oldSegIdByRange.set(rKey, s.id);
    }
  }

  // 第一步：规范化新切分片段 ID——优先按服务端持久化锚点恢复原 segmentId，其次复用当前内存同区间安全 ID，
  // 新增区间严格避开当前内存与服务端持久化仍在引用的全部 segmentId。
  const assignedSegIds = new Set<string>();
  const blockedFreshSegIds = new Set<string>([
    ...allOldSegIds,
    ...(anchor?.reservedSegmentIds ?? []),
  ]);

  const resolvedSegments: AnnotationSegment[] = nextSegments.map((seg) => {
    const rKey = rangeKey(seg.charStart, seg.charEnd);
    const anchored = anchor?.rangeToSegmentId.get(rKey);
    if (anchored && !assignedSegIds.has(anchored)) {
      assignedSegIds.add(anchored);
      blockedFreshSegIds.add(anchored);
      return { id: anchored, charStart: seg.charStart, charEnd: seg.charEnd };
    }
    const reused = oldSegIdByRange.get(rKey);
    if (reused && !assignedSegIds.has(reused)) {
      const segText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, seg.charStart, seg.charEnd);
      if (isSafeToKeepSegmentId(reused, seg.charStart, seg.charEnd, segText, anchor)) {
        oldSegIdByRange.delete(rKey);
        assignedSegIds.add(reused);
        blockedFreshSegIds.add(reused);
        return { id: reused, charStart: seg.charStart, charEnd: seg.charEnd };
      }
    }
    const freshId = allocateFreshId('seg_', blockedFreshSegIds, 1);
    assignedSegIds.add(freshId);
    return { id: freshId, charStart: seg.charStart, charEnd: seg.charEnd };
  });

  // 第二步：按旧精确区间 + 文本一对一认领既有命题，预留其稳定 ID
  const byRangeAndText = new Map<string, AnnotationProposition>();
  const allOldPropIds = new Set<string>();
  for (const p of cloned.propositions) {
    allOldPropIds.add(p.id);
    const oldSeg = oldSegById.get(p.segmentId);
    if (!oldSeg) continue;
    const key = `${oldSeg.charStart}:${oldSeg.charEnd}:${p.text}`;
    if (!byRangeAndText.has(key)) {
      byRangeAndText.set(key, p);
    }
  }

  const matchedPerSegment: Array<{
    seg: AnnotationSegment;
    text: string;
    matched: AnnotationProposition | null;
  }> = [];
  const reservedPropIds = new Set<string>();

  for (const seg of resolvedSegments) {
    const text = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, seg.charStart, seg.charEnd);
    const key = `${seg.charStart}:${seg.charEnd}:${text}`;
    const matched = byRangeAndText.get(key) ?? null;
    if (matched) {
      byRangeAndText.delete(key);
      reservedPropIds.add(matched.id);
    }
    matchedPerSegment.push({ seg, text, matched });
  }

  // 第三步：新建命题 ID 同时避开预留集合、全部历史旧 ID 与服务端已持久化命题 ID
  const usedPropIds = new Set<string>([
    ...reservedPropIds,
    ...allOldPropIds,
    ...(anchor?.reservedPropositionIds ?? []),
  ]);

  const survivedProps: AnnotationProposition[] = [];
  const nextProps: AnnotationProposition[] = matchedPerSegment.map(({ seg, text, matched }, idx) => {
    const built: AnnotationProposition = {
      id: matched ? matched.id : allocateFreshId('prop_', usedPropIds, 1),
      code: `P${idx + 1}`,
      segmentId: seg.id,
      text,
      labelCode: matched ? matched.labelCode : null,
      subLabelCode: matched ? matched.subLabelCode : null,
    };
    if (matched) survivedProps.push(built);
    return built;
  });

  const nextRelations = pruneDanglingRelations(survivedProps, cloned.relations);
  return {
    segments: resolvedSegments,
    propositions: nextProps,
    relations: nextRelations,
  };
}
