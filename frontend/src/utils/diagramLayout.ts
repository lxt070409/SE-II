/**
 * 纯前端 SVG 论证图示分层拓扑布局与论证链高亮纯函数（讲义 18：从 Vue 组件解耦）
 * 对齐《项目设计说明书 V1.5》§6.5：节点按类型着色，形状区分主结论 / 中间结论 / 基础前提。
 */

import {
  AnnotationRef,
  IdentityAnnotationRelation,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';

export type PropositionNodeRole = 'conclusion' | 'intermediate' | 'premise' | 'isolated';

export interface DiagramLayoutNode {
  key: string;
  kind: 'PROPOSITION' | 'RELATION';
  id: string;
  code: string;
  label: string;
  subText: string;
  relType?: string;
  role?: PropositionNodeRole;
  tone: string;
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface DiagramLayoutEdge {
  id: string;
  fromKey: string;
  toKey: string;
  relId: string;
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

export interface HighlightChainResult {
  active: boolean;
  nodeKeys: Set<string>;
  edgeIds: Set<string>;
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

function computePropositionRoles(
  argPropositions: AnnotationProposition[],
  relations: AnnotationRelation[],
): Map<string, PropositionNodeRole> {
  const incoming = new Set<string>();
  const outgoing = new Set<string>();

  const markNestedSources = (
    ref: AnnotationRef,
    relMap: Map<string, AnnotationRelation>,
    seen = new Set<string>(),
  ) => {
    if (ref.kind === AnnotationRef.kind.PROPOSITION) {
      outgoing.add(ref.id);
      return;
    }
    if (seen.has(ref.id)) return;
    seen.add(ref.id);
    const r = relMap.get(ref.id);
    if (!r) return;
    if (r.type === IdentityAnnotationRelation.type.I) {
      r.memberRefs.forEach((m) => markNestedSources(m, relMap, seen));
    } else {
      markNestedSources(r.fromRef, relMap, seen);
      markNestedSources(r.toRef, relMap, seen);
    }
  };

  const relMap = new Map(relations.map((r) => [r.id, r]));
  for (const r of relations) {
    if (r.type === IdentityAnnotationRelation.type.I) {
      for (const m of r.memberRefs) {
        if (m.kind === AnnotationRef.kind.PROPOSITION) {
          incoming.add(m.id);
          outgoing.add(m.id);
        }
      }
    } else if (r.type === 'J' || r.type === 'M') {
      // 组合(J)与匹配(M)两端共同汇入关系节点，均为前提构成而非结论
      markNestedSources(r.fromRef, relMap);
      markNestedSources(r.toRef, relMap);
    } else {
      markNestedSources(r.fromRef, relMap);
      if (r.toRef.kind === AnnotationRef.kind.PROPOSITION) {
        incoming.add(r.toRef.id);
      }
    }
  }

  const roles = new Map<string, PropositionNodeRole>();
  for (const p of argPropositions) {
    const hasIn = incoming.has(p.id);
    const hasOut = outgoing.has(p.id);
    if (hasIn && !hasOut) roles.set(p.id, 'conclusion');
    else if (hasIn && hasOut) roles.set(p.id, 'intermediate');
    else if (!hasIn && hasOut) roles.set(p.id, 'premise');
    else roles.set(p.id, 'isolated');
  }
  return roles;
}

/** 连线先于节点绘制。把 S/A 的箭头放在目标轮廓外，为描边和 marker 尖端留出间距。 */
function arrowEnd(source: DiagramLayoutNode, target: DiagramLayoutNode) {
  const dx = source.x - target.x;
  const dy = source.y - target.y;
  const gap = 4;
  let scale: number;
  if (target.kind === 'RELATION' && target.relType !== 'I') {
    // 嵌套关系的布局宽度还包括文字，实际圆形半径见 ArgumentDiagram.vue。
    const radius = target.relType === 'J' || target.relType === 'M' ? 15 : 14;
    scale = (radius + gap) / Math.hypot(dx, dy);
  } else {
    // 从目标中心沿来线反向求矩形交点，主结论外框比命题框宽出 4。
    const pad = gap + (target.role === 'conclusion' ? 4 : 0);
    const halfW = target.kind === 'RELATION' ? 16 : target.w / 2;
    const halfH = target.kind === 'RELATION' ? 13 : target.h / 2;
    scale = 1 / Math.max(Math.abs(dx) / (halfW + pad), Math.abs(dy) / (halfH + pad));
  }
  const t = Math.min(1, scale);
  return { x: target.x + dx * t, y: target.y + dy * t };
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
  const propRoles = computePropositionRoles(argPropositions, relations);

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
    const role = propRoles.get(p.id) ?? 'isolated';
    pushLayer(0, {
      key: `P:${p.id}`,
      kind: 'PROPOSITION',
      id: p.id,
      code: p.code,
      label: p.subLabelCode || p.labelCode || '未标注',
      subText: p.text.length > 11 ? `${p.text.slice(0, 11)}…` : p.text,
      role,
      tone: propTone(p.labelCode),
      x: 0,
      y: 0,
      w: role === 'conclusion' ? 168 : 156,
      h: role === 'conclusion' ? 66 : 58,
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
  const rowGap = 100;
  const colGap = 24;
  const padX = 28;
  const padY = 28;

  let maxRowWidth = 480;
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
    const centerY = padY + rowIndex * rowGap + 33;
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
    const relKey = `R:${r.id}`;
    const relNode = nodeIndex.get(relKey);
    if (!relNode) continue;
    if (r.type === IdentityAnnotationRelation.type.I) {
      r.memberRefs.forEach((m, idx) => {
        const targetKey = refKey(m);
        const target = nodeIndex.get(targetKey);
        if (!target) return;
        edges.push({
          id: `${r.id}-m-${idx}`,
          fromKey: relKey,
          toKey: targetKey,
          relId: r.id,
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
      const fromKey = refKey(r.fromRef);
      const toKey = refKey(r.toRef);
      const fromNode = nodeIndex.get(fromKey);
      const toNode = nodeIndex.get(toKey);
      if (fromNode) {
        edges.push({
          id: `${r.id}-from`,
          fromKey,
          toKey: relKey,
          relId: r.id,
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
        const isJointConstituent = r.type === 'J' || r.type === 'M';
        const end = isJointConstituent ? relNode : arrowEnd(relNode, toNode);
        edges.push({
          id: `${r.id}-to`,
          fromKey: isJointConstituent ? toKey : relKey,
          toKey: isJointConstituent ? relKey : toKey,
          relId: r.id,
          x1: isJointConstituent ? toNode.x : relNode.x,
          y1: isJointConstituent ? toNode.y : relNode.y,
          x2: end.x,
          y2: end.y,
          relType: r.type,
          dashed: r.type === 'A',
          arrow: !isJointConstituent,
        });
      }
    }
  }

  return {
    width: maxRowWidth,
    height: Math.max(240, padY * 2 + sortedLayers.length * rowGap),
    nodes,
    edges,
    excludedPropositions,
  };
}

/**
 * 给定选中节点 key（如 "P:prop_5" 或 "R:rel_2"），双向遍历计算其完整上下游论证支撑链。
 */
export function computeHighlightChain(
  selectedKey: string | null,
  edges: DiagramLayoutEdge[],
): HighlightChainResult {
  if (!selectedKey) {
    return { active: false, nodeKeys: new Set(), edgeIds: new Set() };
  }

  const forward = new Map<string, DiagramLayoutEdge[]>();
  const backward = new Map<string, DiagramLayoutEdge[]>();
  for (const e of edges) {
    const f = forward.get(e.fromKey) ?? [];
    f.push(e);
    forward.set(e.fromKey, f);

    const b = backward.get(e.toKey) ?? [];
    b.push(e);
    backward.set(e.toKey, b);
  }

  const nodeKeys = new Set<string>([selectedKey]);
  const edgeIds = new Set<string>();

  const walk = (start: string, adj: Map<string, DiagramLayoutEdge[]>, nextOf: (e: DiagramLayoutEdge) => string) => {
    const stack = [start];
    const visited = new Set<string>([start]);
    while (stack.length > 0) {
      const cur = stack.pop()!;
      for (const edge of adj.get(cur) ?? []) {
        edgeIds.add(edge.id);
        const nxt = nextOf(edge);
        nodeKeys.add(nxt);
        if (!visited.has(nxt)) {
          visited.add(nxt);
          stack.push(nxt);
        }
      }
    }
  };

  walk(selectedKey, backward, (e) => e.fromKey);
  walk(selectedKey, forward, (e) => e.toKey);

  return { active: true, nodeKeys, edgeIds };
}
