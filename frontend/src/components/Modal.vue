<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue';

export interface ModalProps {
  modelValue: boolean;
  title: string;
  description?: string;
  tone?: 'default' | 'danger';
  confirmText?: string;
  cancelText?: string;
  loading?: boolean;
  closeOnBackdrop?: boolean;
}

const props = withDefaults(defineProps<ModalProps>(), {
  description: '',
  tone: 'default',
  confirmText: '确认',
  cancelText: '取消',
  loading: false,
  closeOnBackdrop: true,
});

const emit = defineEmits<{
  'update:modelValue': [value: boolean];
  confirm: [];
  cancel: [];
}>();

function closeModal(): void {
  if (props.loading) {
    return;
  }
  emit('update:modelValue', false);
  emit('cancel');
}

function onConfirm(): void {
  if (props.loading) {
    return;
  }
  emit('confirm');
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && props.modelValue) {
    closeModal();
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
    <Transition name="modal-fade">
      <div
        v-if="modelValue"
        class="modal-backdrop"
        role="presentation"
        @click.self="closeOnBackdrop && closeModal()"
      >
        <div
          class="modal-card"
          :class="{ 'modal-card--danger': tone === 'danger' }"
          role="dialog"
          aria-modal="true"
          :aria-label="title"
        >
          <header class="modal-header">
            <h2 class="modal-title">{{ title }}</h2>
            <button
              type="button"
              class="modal-close"
              aria-label="关闭弹窗"
              :disabled="loading"
              @click="closeModal"
            >
              ×
            </button>
          </header>

          <div class="modal-body">
            <p v-if="description" class="modal-desc">{{ description }}</p>
            <slot />
          </div>

          <footer class="modal-footer">
            <slot name="footer">
              <button
                type="button"
                class="xl-btn"
                :disabled="loading"
                @click="closeModal"
              >
                {{ cancelText }}
              </button>
              <button
                type="button"
                class="xl-btn"
                :class="tone === 'danger' ? 'xl-btn--danger' : 'xl-btn--primary'"
                :disabled="loading"
                @click="onConfirm"
              >
                {{ loading ? '处理中…' : confirmText }}
              </button>
            </slot>
          </footer>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  display: grid;
  place-items: center;
  padding: var(--space-4);
  background: var(--bg-backdrop);
  backdrop-filter: blur(6px);
  -webkit-backdrop-filter: blur(6px);
}

.modal-card {
  width: min(100%, 480px);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-strong);
  backdrop-filter: blur(var(--blur-lg));
  -webkit-backdrop-filter: blur(var(--blur-lg));
  box-shadow: var(--shadow-glass-lg);
  overflow: hidden;
}

.modal-card--danger {
  border-color: var(--semantic-danger-border);
}

.modal-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-5) var(--space-3);
}

.modal-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-lg);
  font-weight: 600;
  color: var(--brand-900);
}

.modal-card--danger .modal-title {
  color: var(--semantic-danger);
}

.modal-close {
  width: 30px;
  height: 30px;
  border: 1px solid var(--border-glass);
  border-radius: var(--radius-md);
  background: var(--surface-solid);
  color: var(--text-secondary);
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
}

.modal-close:hover:not(:disabled) {
  border-color: var(--brand-500);
  color: var(--brand-700);
}

.modal-body {
  padding: 0 var(--space-5) var(--space-5);
  color: var(--text-secondary);
  font-size: var(--text-sm);
}

.modal-desc {
  margin: 0 0 var(--space-3);
  line-height: 1.7;
}

.modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border-subtle);
  background: var(--surface-glass-subtle);
}

.modal-fade-enter-active,
.modal-fade-leave-active {
  transition: opacity var(--duration-normal) var(--ease-standard);
}

.modal-fade-enter-from,
.modal-fade-leave-to {
  opacity: 0;
}
</style>
