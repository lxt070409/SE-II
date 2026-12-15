<script setup lang="ts">
import { computed, ref } from 'vue';
import { Dropdown, useToast, type DropdownItem } from '@/components';
import { getAnnotationMockController } from '@/mocks/annotationMockBridge';
import { useAnnotationStore } from '@/stores/annotation';

const emit = defineEmits<{
  reload: [];
}>();

const store = useAnnotationStore();
const toast = useToast();
const ctrl = computed(() => getAnnotationMockController());
const unavailableSim = ref(ctrl.value?.isUnavailable() ?? false);

const items = computed<DropdownItem[]>(() => [
  {
    key: 'bump-version',
    label: '模拟并发修改（触发 409/3001）',
    description: '服务端 version +1，下次保存即冲突并保留本地草稿',
  },
  {
    key: 'trigger-3004',
    label: '模拟未标命题提交（触发 400/3004）',
    description: '清空首条命题标签后发起提交，验证 issues 逐项定位',
  },
  {
    key: 'toggle-501',
    label: unavailableSim.value ? '关闭 501/3005 后端空壳模拟' : '开启 501/3005 后端空壳模拟',
    description: '模拟 M1 真实后端未开放持久化的返回态',
  },
  { key: 'div', label: '', divider: true },
  { key: 'reset-mock', label: '重置本页 MSW 演示数据', danger: true },
]);

async function onSelect(key: string): Promise<void> {
  const active = ctrl.value;
  if (!active) return;

  if (key === 'bump-version') {
    const serverV = active.bumpVersion(store.docId, store.taskId);
    toast.warning(`已模拟他人保存：服务端升级至 v${serverV}，本页仍为 v${store.version}；点击保存或提交即可触发 409/3001`);
  } else if (key === 'trigger-3004') {
    if (!store.canEditSegmentsAndPropositions) {
      toast.warning('当前为关系轮或只读态，请切至命题轮（Doc #101）测试未标命题校验');
      return;
    }
    if (store.propositions.length > 0) {
      store.updatePropositionLabelLocal(store.propositions[0].id, null, null);
      const ok = await store.submitCurrentRound();
      if (!ok) toast.warning(store.lastError);
    }
  } else if (key === 'toggle-501') {
    unavailableSim.value = !unavailableSim.value;
    active.setUnavailable(unavailableSim.value);
    toast.info(unavailableSim.value ? '已开启 501/3005 空壳模拟' : '已恢复 MSW 正常联调响应');
  } else if (key === 'reset-mock') {
    active.reset();
    unavailableSim.value = false;
    emit('reload');
    toast.success('已重置 MSW 演示数据');
  }
}
</script>

<template>
  <Dropdown v-if="ctrl" :items="items" align="right" label="MSW 联调场景" @select="onSelect" />
</template>
