<script setup lang="ts">
import { computed } from 'vue';
import type { AnnotationSegment } from '@/api/annotation';
import { analyzeSplitPoints, type SplitGlyphToken } from '@/utils/segmentation';

const props = defineProps<{
  textSnapshot: string;
  segment: AnnotationSegment | null;
  quoteProtect: boolean;
  rangeStart: number;
  rangeEnd: number;
  disabled?: boolean;
}>();

const emit = defineEmits<{
  'split-at': [offset: number];
  'auto-split': [];
}>();

const tokens = computed<SplitGlyphToken[]>(() => {
  if (!props.segment) return [];
  return analyzeSplitPoints(
    props.textSnapshot,
    props.segment,
    props.quoteProtect,
    props.rangeStart,
    props.rangeEnd,
  );
});

function onGapClick(token: SplitGlyphToken): void {
  if (props.disabled || !token.afterGapState || token.afterGapState === 'protected') {
    return;
  }
  emit('split-at', token.endOffset);
}
</script>

<template>
  <div class="knife-box">
    <div class="knife-head">
      <div>
        <strong>精准落刀切分</strong>
        <span class="knife-hint">点击字间竖线即可在任意合法位置拆分（自动避开代理对与受保护引号内）</span>
      </div>
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="disabled"
        @click="emit('auto-split')"
      >
        句号/分号首次切分
      </button>
    </div>

    <div v-if="!segment" class="knife-empty">请先在下方选中一个文本片段</div>

    <div v-else class="knife-stream" role="group" aria-label="片段精准切分流">
      <template v-for="tok in tokens" :key="tok.startOffset">
        <span class="knife-glyph">{{ tok.glyph }}</span>
        <button
          v-if="tok.afterGapState !== null"
          type="button"
          class="knife-gap"
          :class="`knife-gap--${tok.afterGapState}`"
          :disabled="disabled || tok.afterGapState === 'protected'"
          :title="
            tok.afterGapState === 'protected'
              ? '引号/括号保护禁区：禁止在此截断'
              : tok.afterGapState === 'safe-punct'
                ? `推荐标点切点（偏移 ${tok.endOffset}），点击拆分`
                : `安全切点（偏移 ${tok.endOffset}），点击拆分`
          "
          :aria-label="
            tok.afterGapState === 'protected'
              ? `偏移 ${tok.endOffset} 处于引号保护区不可切分`
              : `在偏移 ${tok.endOffset} 处切分`
          "
          @click="onGapClick(tok)"
        />
      </template>
    </div>

    <div class="knife-legend">
      <span class="legend-item"><i class="dot dot--punct" />标点推荐切点</span>
      <span class="legend-item"><i class="dot dot--safe" />悬停可落刀</span>
      <span class="legend-item"><i class="dot dot--protected" />引号/括号保护禁区</span>
    </div>
  </div>
</template>

<style scoped>
.knife-box {
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass-subtle);
  display: grid;
  gap: var(--space-2);
}

.knife-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--text-xs);
  color: var(--brand-900);
}

.knife-hint {
  display: block;
  margin-top: 2px;
  color: var(--text-muted);
  font-weight: 400;
}

.knife-empty {
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.knife-stream {
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  font-family: var(--font-serif);
  font-size: var(--text-md);
  line-height: 2.1;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
}

.knife-glyph {
  color: var(--text-primary);
  user-select: none;
}

.knife-gap {
  position: relative;
  width: 8px;
  height: 22px;
  padding: 0;
  margin: 0 -1px;
  border: 0;
  background: transparent;
  cursor: col-resize;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.knife-gap::after {
  content: "";
  width: 2px;
  height: 16px;
  border-radius: 2px;
  background: transparent;
  transition: background var(--duration-fast) var(--ease-standard), transform var(--duration-fast) var(--ease-standard);
}

.knife-gap--safe-punct::after {
  background: var(--brand-400);
  opacity: 0.65;
}

.knife-gap--safe:hover:not(:disabled)::after,
.knife-gap--safe-punct:hover:not(:disabled)::after {
  background: var(--brand-600);
  opacity: 1;
  transform: scaleY(1.2);
}

.knife-gap--protected {
  cursor: not-allowed;
}

.knife-gap--protected::after {
  height: 4px;
  width: 4px;
  border-radius: 50%;
  background: var(--semantic-danger-border);
}

.knife-gap--protected:hover::after {
  background: var(--semantic-danger);
}

.knife-legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  font-size: 11px;
  color: var(--text-muted);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

.dot--punct {
  background: var(--brand-500);
}

.dot--safe {
  background: var(--border-glass-strong);
}

.dot--protected {
  background: var(--semantic-danger);
}
</style>
