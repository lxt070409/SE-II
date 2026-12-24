<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';
import DocumentExportPanel from './DocumentExportPanel.vue';

const route = useRoute();
const docId = computed(() => Number(route.params.docId));
</script>

<template>
  <main class="export-page">
    <header class="export-topbar">
      <div>
        <p class="export-eyebrow">科研定稿 · 本人负责的文书</p>
        <h1>单文书导出</h1>
      </div>
      <div class="export-actions">
        <RouterLink to="/adjudication/statistics" class="xl-btn xl-btn--sm">质量统计</RouterLink>
        <RouterLink to="/adjudication" class="xl-btn xl-btn--ghost xl-btn--sm">返回待裁定清单</RouterLink>
      </div>
    </header>
    <DocumentExportPanel :key="docId" :doc-id="docId" />
  </main>
</template>

<style scoped>
.export-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.export-topbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-sm);
}

.export-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: var(--brand-600);
}

.export-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.export-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

</style>
