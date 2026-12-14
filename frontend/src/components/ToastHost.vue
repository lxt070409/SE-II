<script setup lang="ts">
import { useToast } from './useToast';

const { items, dismiss } = useToast();

const toneLabel: Record<string, string> = {
  success: '成功',
  info: '提示',
  warning: '注意',
  error: '错误',
};
</script>

<template>
  <Teleport to="body">
    <div class="toast-host" aria-live="polite" aria-atomic="false">
      <TransitionGroup name="toast-slide">
        <div
          v-for="item in items"
          :key="item.id"
          class="toast-item"
          :class="`toast-item--${item.tone}`"
          role="status"
        >
          <span class="toast-badge">{{ toneLabel[item.tone] }}</span>
          <span class="toast-message">{{ item.message }}</span>
          <button
            type="button"
            class="toast-close"
            aria-label="关闭提示"
            @click="dismiss(item.id)"
          >
            ×
          </button>
        </div>
      </TransitionGroup>
    </div>
  </Teleport>
</template>

<style scoped>
.toast-host {
  position: fixed;
  top: var(--space-5);
  right: var(--space-5);
  z-index: var(--z-toast);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  width: min(380px, calc(100vw - 32px));
  pointer-events: none;
}

.toast-item {
  pointer-events: auto;
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-strong);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-md);
  font-size: var(--text-sm);
  color: var(--text-primary);
}

.toast-badge {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  font-weight: 600;
}

.toast-item--success {
  border-color: var(--semantic-success-border);
}

.toast-item--success .toast-badge {
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}

.toast-item--info {
  border-color: var(--semantic-info-border);
}

.toast-item--info .toast-badge {
  background: var(--semantic-info-bg);
  color: var(--semantic-info);
}

.toast-item--warning {
  border-color: var(--semantic-warning-border);
}

.toast-item--warning .toast-badge {
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
}

.toast-item--error {
  border-color: var(--semantic-danger-border);
}

.toast-item--error .toast-badge {
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.toast-message {
  line-height: 1.5;
}

.toast-close {
  border: 0;
  background: transparent;
  color: var(--text-muted);
  font-size: 17px;
  line-height: 1;
  cursor: pointer;
  padding: 2px 4px;
}

.toast-close:hover {
  color: var(--text-primary);
}

.toast-slide-enter-active,
.toast-slide-leave-active {
  transition:
    opacity var(--duration-normal) var(--ease-standard),
    transform var(--duration-normal) var(--ease-standard);
}

.toast-slide-enter-from,
.toast-slide-leave-to {
  opacity: 0;
  transform: translateY(-8px);
}
</style>
