<script setup lang="ts">
import { ref } from 'vue';

export interface TooltipProps {
  content: string;
  placement?: 'top' | 'bottom' | 'left' | 'right';
}

withDefaults(defineProps<TooltipProps>(), {
  placement: 'top',
});

const visible = ref(false);
</script>

<template>
  <span
    class="xl-tooltip"
    @mouseenter="visible = true"
    @mouseleave="visible = false"
    @focusin="visible = true"
    @focusout="visible = false"
  >
    <slot />
    <span
      v-if="visible && content"
      class="xl-tooltip__bubble"
      :class="`xl-tooltip__bubble--${placement}`"
      role="tooltip"
    >
      {{ content }}
    </span>
  </span>
</template>

<style scoped>
.xl-tooltip {
  position: relative;
  display: inline-flex;
  align-items: center;
}

.xl-tooltip__bubble {
  position: absolute;
  z-index: var(--z-tooltip);
  max-width: 240px;
  padding: 5px 9px;
  border-radius: var(--radius-sm);
  background: var(--brand-900);
  color: var(--text-inverse);
  font-size: var(--text-xs);
  line-height: 1.45;
  white-space: nowrap;
  box-shadow: var(--shadow-glass-md);
  pointer-events: none;
}

.xl-tooltip__bubble--top {
  bottom: calc(100% + 6px);
  left: 50%;
  transform: translateX(-50%);
}

.xl-tooltip__bubble--bottom {
  top: calc(100% + 6px);
  left: 50%;
  transform: translateX(-50%);
}

.xl-tooltip__bubble--left {
  right: calc(100% + 6px);
  top: 50%;
  transform: translateY(-50%);
}

.xl-tooltip__bubble--right {
  left: calc(100% + 6px);
  top: 50%;
  transform: translateY(-50%);
}
</style>
