<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';

export interface DropdownItem {
  key: string;
  label: string;
  description?: string;
  disabled?: boolean;
  danger?: boolean;
  divider?: boolean;
}

export interface DropdownProps {
  items: DropdownItem[];
  align?: 'left' | 'right';
  label?: string;
}

withDefaults(defineProps<DropdownProps>(), {
  align: 'left',
  label: '更多操作',
});

const emit = defineEmits<{
  select: [key: string];
}>();

const open = ref(false);
const rootEl = ref<HTMLElement | null>(null);

function toggle(): void {
  open.value = !open.value;
}

function choose(item: DropdownItem): void {
  if (item.disabled || item.divider) {
    return;
  }
  open.value = false;
  emit('select', item.key);
}

function onDocumentClick(event: MouseEvent): void {
  if (!open.value || !rootEl.value) {
    return;
  }
  if (!rootEl.value.contains(event.target as Node)) {
    open.value = false;
  }
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && open.value) {
    open.value = false;
  }
}

onMounted(() => {
  document.addEventListener('click', onDocumentClick);
  window.addEventListener('keydown', onKeydown);
});

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick);
  window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <div ref="rootEl" class="xl-dropdown">
    <div @click="toggle">
      <slot name="trigger" :open="open">
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :aria-expanded="open"
          aria-haspopup="menu"
        >
          {{ label }}
          <span class="xl-dropdown__caret" aria-hidden="true">▾</span>
        </button>
      </slot>
    </div>

    <div
      v-if="open"
      class="xl-dropdown__menu"
      :class="`xl-dropdown__menu--${align}`"
      role="menu"
    >
      <template v-for="item in items" :key="item.key">
        <div v-if="item.divider" class="xl-dropdown__divider" role="separator" />
        <button
          v-else
          type="button"
          class="xl-dropdown__item"
          :class="{ 'xl-dropdown__item--danger': item.danger }"
          :disabled="item.disabled"
          role="menuitem"
          @click="choose(item)"
        >
          <span class="xl-dropdown__item-label">{{ item.label }}</span>
          <span v-if="item.description" class="xl-dropdown__item-desc">{{ item.description }}</span>
        </button>
      </template>
    </div>
  </div>
</template>

<style scoped>
.xl-dropdown {
  position: relative;
  display: inline-flex;
}

.xl-dropdown__caret {
  font-size: 11px;
  color: var(--text-muted);
}

.xl-dropdown__menu {
  position: absolute;
  top: calc(100% + 6px);
  z-index: var(--z-dropdown);
  min-width: 196px;
  padding: 6px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-strong);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-md);
  display: grid;
  gap: 2px;
}

.xl-dropdown__menu--left {
  left: 0;
}

.xl-dropdown__menu--right {
  right: 0;
}

.xl-dropdown__divider {
  height: 1px;
  margin: 4px 2px;
  background: var(--border-subtle);
}

.xl-dropdown__item {
  width: 100%;
  border: 0;
  border-radius: var(--radius-sm);
  padding: 8px 10px;
  background: transparent;
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
  display: grid;
  gap: 2px;
}

.xl-dropdown__item:hover:not(:disabled) {
  background: var(--brand-50);
  color: var(--brand-700);
}

.xl-dropdown__item--danger {
  color: var(--semantic-danger);
}

.xl-dropdown__item--danger:hover:not(:disabled) {
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.xl-dropdown__item:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.xl-dropdown__item-label {
  font-size: var(--text-sm);
  font-weight: 500;
}

.xl-dropdown__item-desc {
  font-size: var(--text-xs);
  color: var(--text-muted);
}
</style>
