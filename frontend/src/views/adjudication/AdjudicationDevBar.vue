<script setup lang="ts">
import { computed } from 'vue';
import { useToast } from '@/components';
import { getAdjudicationMockController } from '@/mocks/adjudicationMockBridge';

const props = defineProps<{
  docId: number;
  canSimulateRelationSubmit: boolean;
}>();

const emit = defineEmits<{
  'relation-submitted': [];
  reset: [];
}>();

const toast = useToast();
const controller = computed(() => getAdjudicationMockController());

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

function handleReset(): void {
  const ctrl = controller.value;
  if (!ctrl) return;
  ctrl.reset();
  toast.info('MSW 演示：已重置裁定演示数据');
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
</style>
