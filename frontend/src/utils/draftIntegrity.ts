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

/** 拆分指定片段，并同步更新左侧命题文本、为右侧新片段创建新命题。 */
export function splitSegmentWithSync(
  triplet: DraftTriplet,
  segId: string,
  splitOffset: number,
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
): { next: DraftTriplet; createdSegmentId: string; createdPropId: string } | null {
  const idx = triplet.segments.findIndex((s) => s.id === segId);
  if (idx < 0) return null;
  const target = triplet.segments[idx];
  if (splitOffset <= target.charStart || splitOffset >= target.charEnd) return null;

  const cloned = cloneDraftTriplet(triplet);
  const existingSegIds = new Set(cloned.segments.map((s) => s.id));
  let segSeq = cloned.segments.length + 1;
  while (existingSegIds.has(`seg_${segSeq}`)) segSeq++;
  const createdSegmentId = `seg_${segSeq}`;

  const leftSeg: AnnotationSegment = { id: target.id, charStart: target.charStart, charEnd: splitOffset };
  const rightSeg: AnnotationSegment = { id: createdSegmentId, charStart: splitOffset, charEnd: target.charEnd };
  cloned.segments.splice(idx, 1, leftSeg, rightSeg);

  const leftText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, leftSeg.charStart, leftSeg.charEnd);
  const rightText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, rightSeg.charStart, rightSeg.charEnd);

  const existingPropIds = new Set(cloned.propositions.map((p) => p.id));
  let propSeq = cloned.propositions.length + 1;
  while (existingPropIds.has(`prop_${propSeq}`)) propSeq++;
  const createdPropId = `prop_${propSeq}`;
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
    cloned.propositions[propIdx] = { ...cloned.propositions[propIdx], text: leftText };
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
): { next: DraftTriplet; removedPropIds: string[]; removedRelationIds: string[] } | null {
  const idx = triplet.segments.findIndex((s) => s.id === segId);
  if (idx < 0 || idx >= triplet.segments.length - 1) return null;

  const cloned = cloneDraftTriplet(triplet);
  const left = cloned.segments[idx];
  const right = cloned.segments[idx + 1];
  const mergedSeg: AnnotationSegment = { id: left.id, charStart: left.charStart, charEnd: right.charEnd };
  cloned.segments.splice(idx, 2, mergedSeg);

  const mergedText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, mergedSeg.charStart, mergedSeg.charEnd);
  const removedPropIds = cloned.propositions
    .filter((p) => p.segmentId === right.id)
    .map((p) => p.id);

  cloned.propositions = cloned.propositions
    .filter((p) => p.segmentId !== right.id)
    .map((p) => (p.segmentId === left.id ? { ...p, text: mergedText } : p));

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
