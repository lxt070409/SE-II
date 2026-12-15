<script setup lang="ts">
import { computed } from 'vue';
import { computeArgumentDiagramLayout } from '@/utils/diagramLayout';
import type { AnnotationProposition, AnnotationRelation } from './types';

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

const layout = computed(() =>
  computeArgumentDiagramLayout(props.propositions, props.relations, props.nonPropositionCodes),
);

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
