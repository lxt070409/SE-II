<script setup lang="ts">
import { computed, ref } from 'vue';
import {
  computeArgumentDiagramLayout,
  computeHighlightChain,
  type DiagramLayoutNode,
} from '@/utils/diagramLayout';
import { serializeDiagramSvgElement } from '@/utils/diagramExport';
import type { AnnotationProposition, AnnotationRelation } from './types';

export interface ArgumentDiagramProps {
  propositions: AnnotationProposition[];
  relations: AnnotationRelation[];
  nonPropositionCodes?: ReadonlySet<string>;
  selectedPropositionId?: string | null;
  selectedRelationId?: string | null;
  docLabel?: string;
}

const props = withDefaults(defineProps<ArgumentDiagramProps>(), {
  nonPropositionCodes: () => new Set<string>(),
  selectedPropositionId: null,
  selectedRelationId: null,
  docLabel: 'argument-diagram',
});

const emit = defineEmits<{
  'select-proposition': [id: string];
  'select-relation': [id: string];
  'clear-selection': [];
}>();

const svgEl = ref<SVGSVGElement | null>(null);
const zoom = ref(1);
const panX = ref(0);
const panY = ref(0);
const dragging = ref(false);
const listMode = ref(false);
let dragStartX = 0;
let dragStartY = 0;

const layout = computed(() =>
  computeArgumentDiagramLayout(props.propositions, props.relations, props.nonPropositionCodes),
);

/** 对齐设计说明书 V1.5 §6.5：节点超过 200 个自动切换等价列表视图。 */
const effectiveListMode = computed(() => listMode.value || layout.value.nodes.length > 200);

const activeSelectedKey = computed<string | null>(() => {
  if (props.selectedRelationId) return `R:${props.selectedRelationId}`;
  if (props.selectedPropositionId) return `P:${props.selectedPropositionId}`;
  return null;
});

const highlight = computed(() =>
  computeHighlightChain(activeSelectedKey.value, layout.value.edges),
);

function isNodeDimmed(key: string): boolean {
  return highlight.value.active && !highlight.value.nodeKeys.has(key);
}

function isEdgeDimmed(edgeId: string): boolean {
  return highlight.value.active && !highlight.value.edgeIds.has(edgeId);
}

function isEdgeHighlighted(edgeId: string): boolean {
  return highlight.value.active && highlight.value.edgeIds.has(edgeId);
}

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

function zoomIn(): void {
  zoom.value = Math.min(2, Number((zoom.value + 0.15).toFixed(2)));
}

function zoomOut(): void {
  zoom.value = Math.max(0.5, Number((zoom.value - 0.15).toFixed(2)));
}

function resetView(): void {
  zoom.value = 1;
  panX.value = 0;
  panY.value = 0;
}

function onPointerDown(event: PointerEvent): void {
  if ((event.target as Element)?.closest('.prop-node, .rel-node')) return;
  dragging.value = true;
  dragStartX = event.clientX - panX.value;
  dragStartY = event.clientY - panY.value;
}

function onPointerMove(event: PointerEvent): void {
  if (!dragging.value) return;
  panX.value = event.clientX - dragStartX;
  panY.value = event.clientY - dragStartY;
}

function onPointerUp(): void {
  dragging.value = false;
}

function roleTag(node: DiagramLayoutNode): string {
  if (node.role === 'conclusion') return '主结论';
  if (node.role === 'intermediate') return '中间结论';
  return '';
}

/** 导出独立可浏览的 SVG 矢量文件（内嵌完整样式、背景并解析全部 CSS 变量，独立打开不发黑）。 */
function exportSvgFile(): void {
  if (!svgEl.value) return;
  const markup = serializeDiagramSvgElement(
    svgEl.value,
    layout.value.width,
    layout.value.height,
  );
  const blob = new Blob([markup], { type: 'image/svg+xml;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `${props.docLabel}.svg`;
  a.click();
  URL.revokeObjectURL(url);
}
</script>

<template>
  <div class="diagram-shell">
    <div class="diagram-toolbar">
      <div class="diagram-controls">
        <button type="button" class="xl-btn xl-btn--sm" aria-label="缩小图示" @click="zoomOut">−</button>
        <span class="zoom-readout">{{ Math.round(zoom * 100) }}%</span>
        <button type="button" class="xl-btn xl-btn--sm" aria-label="放大图示" @click="zoomIn">+</button>
        <button type="button" class="xl-btn xl-btn--ghost xl-btn--sm" @click="resetView">复位</button>
        <button
          v-if="highlight.active"
          type="button"
          class="xl-btn xl-btn--ghost xl-btn--sm"
          @click="emit('clear-selection')"
        >
          取消链高亮
        </button>
      </div>
      <div class="diagram-controls">
        <button
          type="button"
          class="xl-btn xl-btn--ghost xl-btn--sm"
          :disabled="layout.nodes.length > 200"
          @click="listMode = !listMode"
        >
          {{ effectiveListMode ? '切换图示' : '列表视图' }}
        </button>
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :disabled="layout.nodes.length === 0 || effectiveListMode"
          @click="exportSvgFile"
        >
          导出 SVG
        </button>
      </div>
    </div>

    <div v-if="layout.nodes.length === 0" class="diagram-empty">
      暂无可绘制的论证要素与关系，请在左侧添加命题或关系。
    </div>

    <!-- 响应式降级 / 列表结构模式（对齐设计说明书 V1.5 §6.5） -->
    <ul v-else-if="effectiveListMode" class="diagram-fallback-list">
      <li
        v-for="node in layout.nodes"
        :key="node.key"
        class="fallback-item"
        :class="{ 'fallback-item--dim': isNodeDimmed(node.key) }"
      >
        <button
          type="button"
          class="fallback-btn"
          @click="
            node.kind === 'PROPOSITION'
              ? emit('select-proposition', node.id)
              : emit('select-relation', node.id)
          "
        >
          <span class="fallback-code">{{ node.code }} · {{ node.label }}</span>
          <span v-if="roleTag(node)" class="fallback-role">{{ roleTag(node) }}</span>
          <span class="fallback-sub">{{ node.subText }}</span>
        </button>
      </li>
    </ul>

    <div
      v-else
      class="diagram-canvas-wrap"
      :class="{ 'diagram-canvas-wrap--dragging': dragging }"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerUp"
      @pointerleave="onPointerUp"
    >
      <div
        class="diagram-stage"
        :style="{ transform: `translate(${panX}px, ${panY}px) scale(${zoom})` }"
      >
        <svg
          ref="svgEl"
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
              :stroke-width="isEdgeHighlighted(edge.id) ? 3 : 2"
              :class="{ 'is-dimmed': isEdgeDimmed(edge.id) }"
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
                  `prop-node--role-${node.role}`,
                  {
                    'prop-node--selected': selectedPropositionId === node.id,
                    'is-dimmed': isNodeDimmed(node.key),
                  },
                ]"
                tabindex="0"
                role="button"
                :aria-label="`命题 ${node.code} ${node.label}`"
                @click.stop="emit('select-proposition', node.id)"
                @keydown.enter.prevent="emit('select-proposition', node.id)"
              >
                <title>{{ node.code }} ({{ node.label }})：{{ node.subText }}</title>
                <!-- 主结论外层双框强调（对齐设计说明书 §6.5） -->
                <rect
                  v-if="node.role === 'conclusion'"
                  class="conclusion-halo"
                  :x="node.x - node.w / 2 - 4"
                  :y="node.y - node.h / 2 - 4"
                  :width="node.w + 8"
                  :height="node.h + 8"
                  rx="13"
                />
                <rect
                  class="prop-box"
                  :x="node.x - node.w / 2"
                  :y="node.y - node.h / 2"
                  :width="node.w"
                  :height="node.h"
                  :rx="node.role === 'conclusion' ? 10 : 8"
                />
                <rect
                  v-if="node.role === 'intermediate'"
                  class="intermediate-inner"
                  :x="node.x - node.w / 2 + 4"
                  :y="node.y - node.h / 2 + 4"
                  :width="node.w - 8"
                  :height="node.h - 8"
                  rx="5"
                />
                <text :x="node.x - node.w / 2 + 10" :y="node.y - 8" class="prop-code">
                  {{ node.code }} · {{ node.label }}
                </text>
                <text
                  v-if="roleTag(node)"
                  :x="node.x + node.w / 2 - 10"
                  :y="node.y - 8"
                  text-anchor="end"
                  class="prop-role-badge"
                >
                  {{ roleTag(node) }}
                </text>
                <text :x="node.x - node.w / 2 + 10" :y="node.y + 14" class="prop-snippet">
                  {{ node.subText }}
                </text>
              </g>

              <g
                v-else
                class="rel-node"
                :class="{
                  'rel-node--selected': selectedRelationId === node.id,
                  'is-dimmed': isNodeDimmed(node.key),
                }"
                tabindex="0"
                role="button"
                :aria-label="`关系 ${node.code} 类型 ${node.relType}`"
                @click.stop="emit('select-relation', node.id)"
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
    </div>

    <div class="diagram-legend">
      <span>双框 = 主结论</span>
      <span>虚内框 = 中间结论</span>
      <span>点击节点 = 高亮完整上下游论证链</span>
      <span>拖拽空白 = 平移画布</span>
    </div>

    <div v-if="layout.excludedPropositions.length > 0" class="diagram-excluded">
      <span class="excluded-label">已置灰排除的非论证要素：</span>
      <button
        v-for="item in layout.excludedPropositions"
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

.diagram-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.diagram-controls {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.zoom-readout {
  min-width: 44px;
  text-align: center;
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-secondary);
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
  overflow: hidden;
  min-height: 260px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  cursor: grab;
  user-select: none;
}

.diagram-canvas-wrap--dragging {
  cursor: grabbing;
}

.diagram-stage {
  transform-origin: top center;
  transition: transform 80ms linear;
}

.diagram-svg {
  display: block;
  width: 100%;
  height: auto;
}

.is-dimmed {
  opacity: 0.28;
}

.prop-node {
  cursor: pointer;
  transition: opacity var(--duration-fast) var(--ease-standard);
}

.prop-box {
  stroke-width: 1.5;
  transition: stroke-width var(--duration-fast) var(--ease-standard);
}

.conclusion-halo {
  fill: none;
  stroke: var(--brand-500);
  stroke-width: 1.5;
  stroke-dasharray: 4 2;
}

.intermediate-inner {
  fill: none;
  stroke: var(--border-glass-strong);
  stroke-width: 1;
  stroke-dasharray: 3 2;
}

.prop-node--sf .prop-box {
  fill: var(--tag-sf-bg);
  stroke: var(--tag-sf-border);
}

.prop-node--gf .prop-box {
  fill: var(--tag-gf-bg);
  stroke: var(--tag-gf-border);
}

.prop-node--sm .prop-box {
  fill: var(--tag-sm-bg);
  stroke: var(--tag-sm-border);
}

.prop-node--gm .prop-box {
  fill: var(--tag-gm-bg);
  stroke: var(--tag-gm-border);
}

.prop-node--non .prop-box,
.prop-node--is .prop-box {
  fill: var(--tag-non-bg);
  stroke: var(--tag-non-border);
}

.prop-node--selected .prop-box {
  stroke: var(--brand-600);
  stroke-width: 2.6;
}

.prop-code {
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
  fill: var(--brand-900);
}

.prop-role-badge {
  font-size: 10px;
  font-weight: 600;
  fill: var(--brand-600);
}

.prop-snippet {
  font-size: 11px;
  fill: var(--text-secondary);
}

.rel-node {
  cursor: pointer;
  transition: opacity var(--duration-fast) var(--ease-standard);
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

.diagram-legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  font-size: 11px;
  color: var(--text-muted);
}

.diagram-fallback-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 6px;
}

.fallback-item--dim {
  opacity: 0.45;
}

.fallback-btn {
  width: 100%;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: 8px 10px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  text-align: left;
  cursor: pointer;
}

.fallback-code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 600;
  color: var(--brand-900);
}

.fallback-role {
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  background: var(--brand-100);
  color: var(--brand-700);
  font-size: 10px;
  font-weight: 600;
}

.fallback-sub {
  font-size: var(--text-xs);
  color: var(--text-secondary);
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
