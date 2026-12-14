<script setup lang="ts">
export interface SegToolsProps {
  canSplit?: boolean;
  canMerge?: boolean;
  undoCount?: number;
  redoCount?: number;
  maxUndo?: number;
  quoteProtect?: boolean;
  lockQuoteProtect?: boolean;
  disabled?: boolean;
}

withDefaults(defineProps<SegToolsProps>(), {
  canSplit: false,
  canMerge: false,
  undoCount: 0,
  redoCount: 0,
  maxUndo: 20,
  quoteProtect: true,
  lockQuoteProtect: false,
  disabled: false,
});

const emit = defineEmits<{
  split: [];
  merge: [];
  undo: [];
  redo: [];
  'update:quoteProtect': [value: boolean];
}>();
</script>

<template>
  <div class="seg-tools" role="toolbar" aria-label="文本切分工具栏">
    <div class="seg-tools__group">
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="disabled || !canSplit"
        @click="emit('split')"
      >
        拆分片段
      </button>
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="disabled || !canMerge"
        @click="emit('merge')"
      >
        合并相邻
      </button>
    </div>

    <span class="seg-tools__divider" aria-hidden="true" />

    <div class="seg-tools__group">
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="disabled || undoCount <= 0"
        @click="emit('undo')"
      >
        撤销 <span class="seg-tools__count">{{ undoCount }}/{{ maxUndo }}</span>
      </button>
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="disabled || redoCount <= 0"
        @click="emit('redo')"
      >
        重做 <span v-if="redoCount > 0" class="seg-tools__count">{{ redoCount }}</span>
      </button>
    </div>

    <span class="seg-tools__divider" aria-hidden="true" />

    <label
      class="seg-tools__toggle"
      :class="{ 'seg-tools__toggle--locked': disabled || lockQuoteProtect }"
      :title="lockQuoteProtect ? '契约强制保护引号与括号边界，不可关闭' : undefined"
    >
      <input
        type="checkbox"
        :checked="quoteProtect"
        :disabled="disabled || lockQuoteProtect"
        @change="emit('update:quoteProtect', ($event.target as HTMLInputElement).checked)"
      />
      <span>{{ lockQuoteProtect ? '引号/括号边界保护（强制）' : '引号/括号边界保护' }}</span>
    </label>
  </div>
</template>

<style scoped>
.seg-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass-subtle);
  backdrop-filter: blur(var(--blur-sm));
  -webkit-backdrop-filter: blur(var(--blur-sm));
}

.seg-tools__group {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.seg-tools__divider {
  width: 1px;
  height: 18px;
  background: var(--border-glass);
}

.seg-tools__count {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-muted);
}

.seg-tools__toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
  cursor: pointer;
  user-select: none;
}

.seg-tools__toggle--locked {
  cursor: default;
  color: var(--text-muted);
}

.seg-tools__toggle input {
  accent-color: var(--brand-600);
}
</style>
