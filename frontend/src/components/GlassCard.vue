<script setup lang="ts">
export interface GlassCardProps {
  title?: string;
  subtitle?: string;
  variant?: 'default' | 'elevated' | 'subtle';
  padding?: 'none' | 'sm' | 'md' | 'lg';
  interactive?: boolean;
  as?: 'section' | 'article' | 'div';
}

withDefaults(defineProps<GlassCardProps>(), {
  title: '',
  subtitle: '',
  variant: 'default',
  padding: 'md',
  interactive: false,
  as: 'section',
});
</script>

<template>
  <component
    :is="as"
    class="glass-card"
    :class="[
      `glass-card--${variant}`,
      `glass-card--pad-${padding}`,
      { 'glass-card--interactive': interactive },
    ]"
  >
    <header v-if="title || subtitle || $slots.header || $slots.actions" class="glass-card__header">
      <div class="glass-card__heading">
        <slot name="header">
          <h3 v-if="title" class="glass-card__title">{{ title }}</h3>
          <p v-if="subtitle" class="glass-card__subtitle">{{ subtitle }}</p>
        </slot>
      </div>
      <div v-if="$slots.actions" class="glass-card__actions">
        <slot name="actions" />
      </div>
    </header>

    <div class="glass-card__body">
      <slot />
    </div>

    <footer v-if="$slots.footer" class="glass-card__footer">
      <slot name="footer" />
    </footer>
  </component>
</template>

<style scoped>
.glass-card {
  position: relative;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass);
  backdrop-filter: blur(var(--blur-sm));
  -webkit-backdrop-filter: blur(var(--blur-sm));
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard),
    transform var(--duration-fast) var(--ease-standard);
}

.glass-card--default {
  background: var(--surface-glass);
  box-shadow: var(--shadow-glass-sm);
}

.glass-card--elevated {
  background: var(--surface-glass-strong);
  box-shadow: var(--shadow-glass-md);
}

.glass-card--subtle {
  background: var(--surface-glass-subtle);
  box-shadow: none;
}

.glass-card--interactive:hover {
  border-color: var(--border-glass-strong);
  box-shadow: var(--shadow-glass-md);
  transform: translateY(-1px);
}

.glass-card--pad-none {
  padding: 0;
}

.glass-card--pad-sm {
  padding: var(--space-3) var(--space-4);
}

.glass-card--pad-md {
  padding: var(--space-5);
}

.glass-card--pad-lg {
  padding: var(--space-6);
}

.glass-card__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.glass-card__heading {
  min-width: 0;
}

.glass-card__title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-md);
  font-weight: 600;
  color: var(--brand-900);
  line-height: 1.4;
}

.glass-card__subtitle {
  margin: var(--space-1) 0 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.glass-card__actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-shrink: 0;
}

.glass-card__footer {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px solid var(--border-subtle);
}
</style>
