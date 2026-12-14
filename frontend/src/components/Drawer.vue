<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue';

export interface DrawerProps {
  modelValue: boolean;
  title?: string;
  subtitle?: string;
  side?: 'left' | 'right';
  width?: string;
  closeOnBackdrop?: boolean;
}

const props = withDefaults(defineProps<DrawerProps>(), {
  title: '',
  subtitle: '',
  side: 'right',
  width: '420px',
  closeOnBackdrop: true,
});

const emit = defineEmits<{
  'update:modelValue': [value: boolean];
  close: [];
}>();

function closeDrawer(): void {
  emit('update:modelValue', false);
  emit('close');
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && props.modelValue) {
    closeDrawer();
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      window.addEventListener('keydown', onKeydown);
    } else {
      window.removeEventListener('keydown', onKeydown);
    }
  },
  { immediate: true },
);

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <Teleport to="body">
    <Transition name="drawer-fade">
      <div
        v-if="modelValue"
        class="drawer-backdrop"
        role="presentation"
        @click.self="closeOnBackdrop && closeDrawer()"
      >
        <aside
          class="drawer-panel"
          :class="`drawer-panel--${side}`"
          :style="{ width: `min(100vw, ${width})` }"
          role="dialog"
          aria-modal="true"
          :aria-label="title || '侧边抽屉'"
        >
          <header class="drawer-header">
            <div class="drawer-title-group">
              <h2 v-if="title" class="drawer-title">{{ title }}</h2>
              <p v-if="subtitle" class="drawer-subtitle">{{ subtitle }}</p>
            </div>
            <button
              type="button"
              class="drawer-close"
              aria-label="关闭抽屉"
              @click="closeDrawer"
            >
              ×
            </button>
          </header>

          <div class="drawer-body">
            <slot />
          </div>

          <footer v-if="$slots.footer" class="drawer-footer">
            <slot name="footer" />
          </footer>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.drawer-backdrop {
  position: fixed;
  inset: 0;
  z-index: var(--z-drawer);
  display: flex;
  background: var(--bg-backdrop);
  backdrop-filter: blur(4px);
  -webkit-backdrop-filter: blur(4px);
}

.drawer-panel {
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--surface-glass-strong);
  backdrop-filter: blur(var(--blur-lg));
  -webkit-backdrop-filter: blur(var(--blur-lg));
  box-shadow: var(--shadow-glass-lg);
}

.drawer-panel--right {
  margin-left: auto;
  border-left: 1px solid var(--border-glass-strong);
}

.drawer-panel--left {
  margin-right: auto;
  border-right: 1px solid var(--border-glass-strong);
}

.drawer-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-5) var(--space-4);
  border-bottom: 1px solid var(--border-subtle);
}

.drawer-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-lg);
  font-weight: 600;
  color: var(--brand-900);
}

.drawer-subtitle {
  margin: var(--space-1) 0 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.drawer-close {
  width: 32px;
  height: 32px;
  border: 1px solid var(--border-glass);
  border-radius: var(--radius-md);
  background: var(--surface-solid);
  color: var(--text-secondary);
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
  flex-shrink: 0;
}

.drawer-close:hover {
  border-color: var(--brand-500);
  color: var(--brand-700);
}

.drawer-body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-5);
}

.drawer-footer {
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border-subtle);
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}

.drawer-fade-enter-active,
.drawer-fade-leave-active {
  transition: opacity var(--duration-normal) var(--ease-standard);
}

.drawer-fade-enter-from,
.drawer-fade-leave-to {
  opacity: 0;
}
</style>
