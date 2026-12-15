/**
 * 纯前端 SVG 论证图示分层拓扑布局计算纯函数（讲义 18：将纯计算从 Vue 组件解耦）。
 */

import {
  AnnotationRef,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';

export interface DiagramLayoutNode {
  key: string;
  kind: 'PROPOSITION' | 'RELATION';
  id: string;
  code: string;
  label: string;
  subText: string;
  relType?: string;
  tone: string;
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface DiagramLayoutEdge {
  id: string;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  relType: string;
  dashed: boolean;
  arrow: boolean;
}

export interface DiagramLayoutResult {
  width: number;
  height: number;
  nodes: DiagramLayoutNode[];
  edges: DiagramLayoutEdge[];
  excludedPropositions: AnnotationProposition[];
}

function refKey(ref: AnnotationRef): string {
  return `${ref.kind === AnnotationRef.kind.PROPOSITION ? 'P' : 'R'}:${ref.id}`;
}

function propTone(labelCode: string | null): string {
  if (!labelCode) return 'non';
  if (labelCode.startsWith('SF')) return 'sf';
  if (labelCode.startsWith('GF')) return 'gf';
  if (labelCode.startsWith('SM')) return 'sm';
  if (labelCode.startsWith('GM')) return 'gm';
  if (labelCode === 'IS') return 'is';
  return 'non';
}

export function computeArgumentDiagramLayout(
  propositions: AnnotationProposition[],
  relations: AnnotationRelation[],
  nonPropositionCodes: ReadonlySet<string>,
): DiagramLayoutResult {
  const argPropositions = propositions.filter(
    (p) => !p.labelCode || !nonPropositionCodes.has(p.labelCode),
  );
  const excludedPropositions = propositions.filter((p) =>
    Boolean(p.labelCode && nonPropositionCodes.has(p.labelCode)),
  );

  const depthMap = new Map<string, number>();
  for (const p of argPropositions) {
    depthMap.set(`P:${p.id}`, 0);
  }
  const relMap = new Map<string, AnnotationRelation>(relations.map((r) => [r.id, r]));

  const visiting = new Set<string>();
  const getDepth = (key: string): number => {
    if (depthMap.has(key)) return depthMap.get(key)!;
    if (visiting.has(key)) return 1;
    visiting.add(key);
    let depth = 1;
    if (key.startsWith('R:')) {
      const rel = relMap.get(key.slice(2));
      if (rel) {
        const refs =
          rel.type === IdentityAnnotationRelation.type.I
            ? rel.memberRefs
            : [rel.fromRef, rel.toRef];
        depth = refs.reduce((acc, r) => Math.max(acc, getDepth(refKey(r))), 0) + 1;
      }
    }
    visiting.delete(key);
    depthMap.set(key, depth);
    return depth;
  };
  for (const r of relations) getDepth(`R:${r.id}`);

  const layers = new Map<number, DiagramLayoutNode[]>();
  const pushLayer = (layer: number, node: DiagramLayoutNode) => {
    const list = layers.get(layer) ?? [];
    list.push(node);
    layers.set(layer, list);
  };

  for (const p of argPropositions) {
    pushLayer(0, {
      key: `P:${p.id}`,
      kind: 'PROPOSITION',
      id: p.id,
      code: p.code,
      label: p.subLabelCode || p.labelCode || '未标注',
      subText: p.text.length > 11 ? `${p.text.slice(0, 11)}…` : p.text,
      tone: propTone(p.labelCode),
      x: 0,
      y: 0,
      w: 156,
      h: 58,
    });
  }

  for (const r of relations) {
    const key = `R:${r.id}`;
    pushLayer(depthMap.get(key) ?? 1, {
      key,
      kind: 'RELATION',
      id: r.id,
      code: r.code,
      label: r.type,
      subText: r.type === IdentityAnnotationRelation.type.I ? '同一集合' : `关系 ${r.type}`,
      relType: r.type,
      tone: 'rel',
      x: 0,
      y: 0,
      w: 88,
      h: 40,
    });
  }

  const sortedLayers = [...layers.keys()].sort((a, b) => a - b);
  const rowGap = 96;
  const colGap = 24;
  const padX = 28;
  const padY = 26;

  let maxRowWidth = 460;
  for (const layerIdx of sortedLayers) {
    const row = layers.get(layerIdx) ?? [];
    const width =
      row.reduce((sum, item) => sum + item.w, 0) + Math.max(0, row.length - 1) * colGap + padX * 2;
    maxRowWidth = Math.max(maxRowWidth, width);
  }

  const nodeIndex = new Map<string, DiagramLayoutNode>();
  const nodes: DiagramLayoutNode[] = [];
  sortedLayers.forEach((layerIdx, rowIndex) => {
    const row = layers.get(layerIdx) ?? [];
    const totalW =
      row.reduce((sum, item) => sum + item.w, 0) + Math.max(0, row.length - 1) * colGap;
    let cursorX = (maxRowWidth - totalW) / 2;
    const centerY = padY + rowIndex * rowGap + 29;
    for (const node of row) {
      node.x = cursorX + node.w / 2;
      node.y = centerY;
      cursorX += node.w + colGap;
      nodes.push(node);
      nodeIndex.set(node.key, node);
    }
  });

  const edges: DiagramLayoutEdge[] = [];
  for (const r of relations) {
    const relNode = nodeIndex.get(`R:${r.id}`);
    if (!relNode) continue;
    if (r.type === IdentityAnnotationRelation.type.I) {
      r.memberRefs.forEach((m, idx) => {
        const target = nodeIndex.get(refKey(m));
        if (!target) return;
        edges.push({
          id: `${r.id}-m-${idx}`,
          x1: relNode.x,
          y1: relNode.y,
          x2: target.x,
          y2: target.y,
          relType: r.type,
          dashed: true,
          arrow: false,
        });
      });
    } else {
      const fromNode = nodeIndex.get(refKey(r.fromRef));
      const toNode = nodeIndex.get(refKey(r.toRef));
      if (fromNode) {
        edges.push({
          id: `${r.id}-from`,
          x1: fromNode.x,
          y1: fromNode.y,
          x2: relNode.x,
          y2: relNode.y,
          relType: r.type,
          dashed: r.type === 'A',
          arrow: false,
        });
      }
      if (toNode) {
        edges.push({
          id: `${r.id}-to`,
          x1: relNode.x,
          y1: relNode.y,
          x2: toNode.x,
          y2: toNode.y,
          relType: r.type,
          dashed: r.type === 'A',
          arrow: true,
        });
      }
    }
  }

  return {
    width: maxRowWidth,
    height: Math.max(220, padY * 2 + sortedLayers.length * rowGap),
    nodes,
    edges,
    excludedPropositions,
  };
}
