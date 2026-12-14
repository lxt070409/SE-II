<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue';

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

const props = withDefaults(defineProps<DropdownProps>(), {
  align: 'left',
  label: '更多操作',
});

const emit = defineEmits<{
  select: [key: string];
}>();

const open = ref(false);
const rootEl = ref<HTMLElement | null>(null);
const menuEl = ref<HTMLElement | null>(null);
const menuStyle = ref<Record<string, string>>({});

function updatePosition(): void {
  if (!rootEl.value) return;
  const rect = rootEl.value.getBoundingClientRect();
  const menuWidth = menuEl.value?.offsetWidth ?? 268;
  const gap = 6;
  const pad = 12;

  let left = props.align === 'right' ? rect.right - menuWidth : rect.left;
  left = Math.max(pad, Math.min(left, window.innerWidth - menuWidth - pad));

  const top = rect.bottom + gap;
  const maxHeight = Math.max(160, window.innerHeight - top - pad);

  menuStyle.value = {
    top: `${top}px`,
    left: `${left}px`,
    maxHeight: `${maxHeight}px`,
  };
}

function toggle(): void {
  open.value = !open.value;
  if (open.value) {
    void nextTick(updatePosition);
  }
}

function choose(item: DropdownItem): void {
  if (item.disabled || item.divider) {
    return;
  }
  open.value = false;
  emit('select', item.key);
}

function onDocumentClick(event: MouseEvent): void {
  if (!open.value) return;
  const target = event.target as Node;
  if (rootEl.value?.contains(target) || menuEl.value?.contains(target)) {
    return;
  }
  open.value = false;
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && open.value) {
    open.value = false;
  }
}

function onViewportChange(): void {
  if (open.value) {
    updatePosition();
  }
}

onMounted(() => {
  document.addEventListener('click', onDocumentClick);
  window.addEventListener('keydown', onKeydown);
  window.addEventListener('resize', onViewportChange);
  window.addEventListener('scroll', onViewportChange, true);
});

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick);
  window.removeEventListener('keydown', onKeydown);
  window.removeEventListener('resize', onViewportChange);
  window.removeEventListener('scroll', onViewportChange, true);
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

    <Teleport to="body">
      <div
        v-if="open"
        ref="menuEl"
        class="xl-dropdown__menu"
        :style="menuStyle"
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
    </Teleport>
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
  position: fixed;
  z-index: var(--z-dropdown);
  min-width: 268px;
  max-width: min(320px, calc(100vw - 24px));
  overflow-y: auto;
  padding: 6px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-strong);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-lg);
  display: grid;
  gap: 2px;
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
  line-height: 1.45;
}
</style>
