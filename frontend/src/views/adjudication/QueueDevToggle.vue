<script setup lang="ts">
import { computed, ref } from 'vue';
import { useToast } from '@/components';
import { getAnnotationMockController } from '@/mocks/annotationMockBridge';

const emit = defineEmits<{
  toggled: [];
}>();

const toast = useToast();
const ctrl = computed(() => getAnnotationMockController());
const unavailableSim = ref(ctrl.value?.isUnavailable() ?? false);

function toggle(): void {
  const active = ctrl.value;
  if (!active) return;
  unavailableSim.value = !unavailableSim.value;
  active.setUnavailable(unavailableSim.value);
  toast.info(unavailableSim.value ? '已开启 501/3005 模拟' : '已恢复 MSW 正常列表');
  emit('toggled');
}
</script>

<template>
  <button v-if="ctrl" type="button" class="xl-btn xl-btn--sm" @click="toggle">
    {{ unavailableSim ? '关闭 501 模拟' : '模拟 501/3005' }}
  </button>
</template>
