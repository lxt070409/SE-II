<script setup lang="ts">
import { computed, ref } from 'vue';
import { useToast } from '@/components';
import { getAdjudicationMockController } from '@/mocks/adjudicationMockBridge';
import {
  getExportMockController,
  type ExportMockScenario,
} from '@/mocks/exportMockBridge';

const props = defineProps<{
  docId: number;
  canSimulateRelationSubmit: boolean;
  isFrozen?: boolean;
}>();

const emit = defineEmits<{
  'relation-submitted': [];
  reset: [];
}>();

const toast = useToast();
const controller = computed(() => getAdjudicationMockController());
const exportController = computed(() => getExportMockController());
const exportScenario = ref<ExportMockScenario>(exportController.value?.getScenario() ?? 'DONE');

function handleSimulateRelationSubmit(): void {
  const ctrl = controller.value;
  if (!ctrl) return;
  try {
    ctrl.simulateOpenRelationRound(props.docId);
    toast.success('MSW 演示：已模拟双人提交第二轮关系标注');
    emit('relation-submitted');
  } catch (err: unknown) {
    toast.error(err instanceof Error ? err.message : '模拟提交关系轮失败');
  }
}

function handleExportScenarioChange(event: Event): void {
  const next = (event.target as HTMLSelectElement).value as ExportMockScenario;
  exportScenario.value = next;
  exportController.value?.setScenario(next);
  const label = next === 'DONE' ? '正常完成' : next === 'FAILED' ? '模拟失败' : '模拟文件过期';
  toast.info(`MSW 演示：后续导出任务将进入「${label}」场景`);
}

function handleReset(): void {
  const ctrl = controller.value;
  if (!ctrl) return;
  ctrl.reset();
  exportController.value?.reset();
  exportScenario.value = 'DONE';
  toast.info('MSW 演示：已重置裁定与导出演示数据');
  emit('reset');
}
</script>

<template>
  <div v-if="controller" class="adj-dev-bar">
    <button
      v-if="canSimulateRelationSubmit"
      type="button"
      class="xl-btn xl-btn--primary xl-btn--sm"
      @click="handleSimulateRelationSubmit"
    >
      MSW 模拟：双人提交关系轮
    </button>
    <select
      v-if="isFrozen && exportController"
      class="dev-select"
      aria-label="MSW 导出结果场景"
      :value="exportScenario"
      @change="handleExportScenarioChange"
    >
      <option value="DONE">MSW 导出：正常完成</option>
      <option value="FAILED">MSW 导出：模拟失败</option>
      <option value="EXPIRED">MSW 导出：模拟过期</option>
    </select>
    <button type="button" class="xl-btn xl-btn--ghost xl-btn--sm" @click="handleReset">
      重置 MSW 裁定数据
    </button>
  </div>
</template>

<style scoped>
.adj-dev-bar {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.dev-select {
  padding: 5px 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  color: var(--text-primary);
  font-size: var(--text-xs);
}
</style>
