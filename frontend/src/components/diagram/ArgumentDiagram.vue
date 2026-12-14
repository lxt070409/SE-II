<script setup lang="ts">
import { computed } from 'vue';
import {
  AnnotationRefNamespace,
  IdentityRelationNamespace,
  type AnnotationProposition,
  type AnnotationRef,
  type AnnotationRelation,
} from './types';

export interface ArgumentDiagramProps {
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
  nonPropositionCodes?: ReadonlySet<string>;
  selectedPropositionId?: string | null;
  selectedRelationId?: string | null;
}

const props = withDefaults(defineProps<ArgumentDiagramProps>(), {
  nonPropositionCodes: () => new Set<string>(),
  selectedPropositionId: null,
  selectedRelationId: null,
});

const emit = defineEmits<{
  'select-proposition': [id: string];
  'select-relation': [id: string];
}>();

interface LayoutNode {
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

interface LayoutEdge {
  id: string;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  relType: string;
  dashed: boolean;
  arrow: boolean;
}

function refKey(ref: AnnotationRef): string {
  return `${ref.kind === AnnotationRefNamespace.kind.PROPOSITION ? 'P' : 'R'}:${ref.id}`;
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

const argPropositions = computed(() =>
  props.propositions.filter((p) => !p.labelCode || !props.nonPropositionCodes.has(p.labelCode)),
);

const excludedPropositions = computed(() =>
  props.propositions.filter((p) => Boolean(p.labelCode && props.nonPropositionCodes.has(p.labelCode))),
);

const layout = computed(() => {
  const depthMap = new Map<string, number>();
  for (const p of argPropositions.value) {
    depthMap.set(`P:${p.id}`, 0);
  }

  const relMap = new Map<string, AnnotationRelation>();
  for (const r of props.relations) {
    relMap.set(r.id, r);
  }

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
          rel.type === IdentityRelationNamespace.type.I
            ? rel.memberRefs
            : [rel.fromRef, rel.toRef];
        const maxChild = refs.reduce((acc, r) => Math.max(acc, getDepth(refKey(r))), 0);
        depth = maxChild + 1;
      }
    }
    visiting.delete(key);
    depthMap.set(key, depth);
    return depth;
  };

  for (const r of props.relations) {
    getDepth(`R:${r.id}`);
  }

  const layers = new Map<number, LayoutNode[]>();
  const addToLayer = (layer: number, node: LayoutNode) => {
    const arr = layers.get(layer) ?? [];
    arr.push(node);
    layers.set(layer, arr);
  };

  for (const p of argPropositions.value) {
    const label = p.subLabelCode || p.labelCode || '未标注';
    addToLayer(0, {
      key: `P:${p.id}`,
      kind: 'PROPOSITION',
      id: p.id,
      code: p.code,
      label,
      subText: p.text.length > 11 ? `${p.text.slice(0, 11)}…` : p.text,
      tone: propTone(p.labelCode),
      x: 0,
      y: 0,
      w: 156,
      h: 58,
    });
  }

  for (const r of props.relations) {
    const key = `R:${r.id}`;
    const layer = depthMap.get(key) ?? 1;
    addToLayer(layer, {
      key,
      kind: 'RELATION',
      id: r.id,
      code: r.code,
      label: r.type,
      subText: r.type === IdentityRelationNamespace.type.I ? '同一集合' : `关系 ${r.type}`,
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

  const nodeIndex = new Map<string, LayoutNode>();
  const nodes: LayoutNode[] = [];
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

  const edges: LayoutEdge[] = [];
  for (const r of props.relations) {
    const relNode = nodeIndex.get(`R:${r.id}`);
    if (!relNode) continue;
    if (r.type === IdentityRelationNamespace.type.I) {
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

  const height = Math.max(220, padY * 2 + sortedLayers.length * rowGap);
  return { width: maxRowWidth, height, nodes, edges };
});

function relColorVar(type?: string): string {
  switch (type) {
    case 'S':
      return 'var(--rel-s)';
    case 'A':
      return 'var(--rel-a)';
    case 'J':
      return 'var(--rel-j)';
    case 'M':
      return 'var(--rel-m)';
    case 'I':
      return 'var(--rel-i)';
    default:
      return 'var(--brand-600)';
  }
}
</script>

<template>
  <div class="diagram-shell">
    <div v-if="layout.nodes.length === 0" class="diagram-empty">
      暂无可绘制的论证要素与关系，请在左侧添加命题或关系。
    </div>

    <div v-else class="diagram-canvas-wrap">
      <svg
        class="diagram-svg"
        :viewBox="`0 0 ${layout.width} ${layout.height}`"
        role="img"
        aria-label="法律论证结构图示"
      >
        <defs>
          <marker
            id="xl-arrow"
            viewBox="0 0 10 10"
            refX="9"
            refY="5"
            markerWidth="6"
            markerHeight="6"
            orient="auto-start-reverse"
          >
            <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--brand-600)" />
          </marker>
        </defs>

        <g class="diagram-edges">
          <line
            v-for="edge in layout.edges"
            :key="edge.id"
            :x1="edge.x1"
            :y1="edge.y1"
            :x2="edge.x2"
            :y2="edge.y2"
            :stroke="relColorVar(edge.relType)"
            :stroke-dasharray="edge.dashed ? '5 4' : undefined"
            stroke-width="2"
            :marker-end="edge.arrow ? 'url(#xl-arrow)' : undefined"
          />
        </g>

        <g class="diagram-nodes">
          <template v-for="node in layout.nodes" :key="node.key">
            <g
              v-if="node.kind === 'PROPOSITION'"
              class="prop-node"
              :class="[
                `prop-node--${node.tone}`,
                { 'prop-node--selected': selectedPropositionId === node.id },
              ]"
              tabindex="0"
              role="button"
              :aria-label="`命题 ${node.code} ${node.label}`"
              @click="emit('select-proposition', node.id)"
              @keydown.enter.prevent="emit('select-proposition', node.id)"
            >
              <rect
                :x="node.x - node.w / 2"
                :y="node.y - node.h / 2"
                :width="node.w"
                :height="node.h"
                rx="8"
              />
              <text :x="node.x - node.w / 2 + 10" :y="node.y - 8" class="prop-code">
                {{ node.code }} · {{ node.label }}
              </text>
              <text :x="node.x - node.w / 2 + 10" :y="node.y + 13" class="prop-snippet">
                {{ node.subText }}
              </text>
            </g>

            <g
              v-else
              class="rel-node"
              :class="{ 'rel-node--selected': selectedRelationId === node.id }"
              tabindex="0"
              role="button"
              :aria-label="`关系 ${node.code} 类型 ${node.relType}`"
              @click="emit('select-relation', node.id)"
              @keydown.enter.prevent="emit('select-relation', node.id)"
            >
              <circle
                v-if="node.relType === 'S'"
                :cx="node.x"
                :cy="node.y"
                r="14"
                :fill="relColorVar('S')"
              />
              <circle
                v-else-if="node.relType === 'A'"
                :cx="node.x"
                :cy="node.y"
                r="14"
                fill="var(--surface-solid)"
                :stroke="relColorVar('A')"
                stroke-width="2.5"
              />
              <g v-else-if="node.relType === 'J' || node.relType === 'M'">
                <circle
                  :cx="node.x"
                  :cy="node.y"
                  r="15"
                  fill="var(--surface-solid)"
                  :stroke="relColorVar(node.relType)"
                  stroke-width="2"
                  :stroke-dasharray="node.relType === 'M' ? '4 2' : undefined"
                />
                <path
                  :d="`M${node.x} ${node.y - 6}v12M${node.x - 6} ${node.y}h12`"
                  :stroke="relColorVar(node.relType)"
                  stroke-width="2"
                  stroke-linecap="round"
                />
              </g>
              <g v-else>
                <rect
                  :x="node.x - 16"
                  :y="node.y - 13"
                  width="32"
                  height="26"
                  rx="4"
                  fill="var(--surface-solid)"
                  :stroke="relColorVar('I')"
                  stroke-width="2"
                />
                <path
                  :d="`M${node.x - 9} ${node.y + 8}L${node.x + 9} ${node.y - 8}`"
                  :stroke="relColorVar('I')"
                  stroke-width="2"
                  stroke-linecap="round"
                />
              </g>
              <text :x="node.x + 21" :y="node.y + 4" class="rel-code">
                {{ node.code }}({{ node.relType }})
              </text>
            </g>
          </template>
        </g>
      </svg>
    </div>

    <div v-if="excludedPropositions.length > 0" class="diagram-excluded">
      <span class="excluded-label">已置灰排除的非论证要素：</span>
      <button
        v-for="item in excludedPropositions"
        :key="item.id"
        type="button"
        class="excluded-chip"
        :class="{ 'excluded-chip--selected': selectedPropositionId === item.id }"
        @click="emit('select-proposition', item.id)"
      >
        {{ item.code }} · {{ item.labelCode }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.diagram-shell {
  display: grid;
  gap: var(--space-3);
}

.diagram-empty {
  padding: var(--space-6);
  border-radius: var(--radius-md);
  border: 1px dashed var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  text-align: center;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.diagram-canvas-wrap {
  overflow-x: auto;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
}

.diagram-svg {
  display: block;
  width: 100%;
  min-width: 460px;
  height: auto;
}

.prop-node {
  cursor: pointer;
}

.prop-node rect {
  stroke-width: 1.5;
  transition: stroke-width var(--duration-fast) var(--ease-standard);
}

.prop-node--sf rect {
  fill: var(--tag-sf-bg);
  stroke: var(--tag-sf-border);
}

.prop-node--gf rect {
  fill: var(--tag-gf-bg);
  stroke: var(--tag-gf-border);
}

.prop-node--sm rect {
  fill: var(--tag-sm-bg);
  stroke: var(--tag-sm-border);
}

.prop-node--gm rect {
  fill: var(--tag-gm-bg);
  stroke: var(--tag-gm-border);
}

.prop-node--non rect,
.prop-node--is rect {
  fill: var(--tag-non-bg);
  stroke: var(--tag-non-border);
}

.prop-node--selected rect {
  stroke: var(--brand-600);
  stroke-width: 2.6;
}

.prop-code {
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
  fill: var(--brand-900);
}

.prop-snippet {
  font-size: 11px;
  fill: var(--text-secondary);
}

.rel-node {
  cursor: pointer;
}

.rel-node--selected circle,
.rel-node--selected rect {
  filter: drop-shadow(0 0 4px var(--brand-400));
}

.rel-code {
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
  fill: var(--text-primary);
}

.diagram-excluded {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tag-non-bg);
  border: 1px solid var(--tag-non-border);
}

.excluded-label {
  font-size: var(--text-xs);
  color: var(--tag-non-fg);
}

.excluded-chip {
  border: 1px solid var(--tag-non-border);
  border-radius: var(--radius-pill);
  padding: 2px 9px;
  background: var(--surface-solid);
  color: var(--tag-non-fg);
  font-family: var(--font-mono);
  font-size: 11px;
  cursor: pointer;
}

.excluded-chip--selected {
  border-color: var(--brand-600);
  color: var(--brand-700);
  font-weight: 600;
}
</style>
