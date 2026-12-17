<script setup lang="ts">
import { computed, ref } from 'vue';
import { Dropdown, useToast, type DropdownItem } from '@/components';
import { getAnnotationMockController } from '@/mocks/annotationMockBridge';
import { useAnnotationStore } from '@/stores/annotation';
import { useAuthStore } from '@/stores/auth';

const emit = defineEmits<{
  reload: [];
}>();

const store = useAnnotationStore();
const auth = useAuthStore();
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
    key: 'publish-uniform',
    label: '模拟发布统一切分并重载',
    description: '发布当前切分为统一切分版本，锁定切分入口',
  },
  {
    key: 'switch-relation',
    label: '模拟进入关系轮并重载',
    description: '冻结命题集合，开放 UC-09 论证关系编辑',
  },
  {
    key: 'trigger-3004',
    label: '模拟未标命题提交（触发 400/3004）',
    description: '清空首条命题标签后发起提交，验证 issues 逐项定位',
  },
  {
    key: 'simulate-in-review',
    label: '模拟裁定已开始（撤回触发 409/4002）',
    description: '将当前已提交记录置为 IN_REVIEW，点击撤回即拦截',
  },
  {
    key: 'toggle-501',
    label: unavailableSim.value ? '关闭 501/3005 后端空壳模拟' : '开启 501/3005 后端空壳模拟',
    description: '模拟后端未开放持久化的返回态',
  },
  { key: 'div', label: '', divider: true },
  { key: 'reset-mock', label: '重置本页 MSW 演示数据', danger: true },
]);

async function onSelect(key: string): Promise<void> {
  const active = ctrl.value;
  if (!active) return;
  const userId = auth.user?.userId ?? 2;

  if (key === 'bump-version') {
    const serverV = active.bumpVersion(store.docId, store.taskId, userId);
    toast.warning(`已模拟他人保存：服务端升级至 v${serverV}，本页仍为 v${store.version}；点击保存或提交即可触发 409/3001`);
  } else if (key === 'publish-uniform') {
    try {
      const ver = active.publishUniformSegmentation(store.docId, store.taskId, userId);
      emit('reload');
      toast.success(`已模拟发布统一切分（${ver}），切分入口已锁定`);
    } catch (err: unknown) {
      toast.error(err instanceof Error ? err.message : '发布统一切分失败');
    }
  } else if (key === 'switch-relation') {
    try {
      active.switchToRelationRound(store.docId, store.taskId, userId);
      emit('reload');
      toast.success('已切换至关系轮并重新载入工作台');
    } catch (err: unknown) {
      toast.error(err instanceof Error ? err.message : '切换关系轮失败');
    }
  } else if (key === 'trigger-3004') {
    if (!store.canEditPropositions) {
      toast.warning('当前为关系轮或只读态，请切至命题轮（Doc #101）测试未标命题校验');
      return;
    }
    if (store.propositions.length > 0) {
      store.updatePropositionLabelLocal(store.propositions[0].id, null, null);
      const ok = await store.submitCurrentRound();
      if (!ok) toast.warning(store.lastError);
    }
  } else if (key === 'simulate-in-review') {
    const updated = active.setSubmissionInReview(store.docId, store.taskId, userId);
    if (updated) {
      toast.warning('已将当前提交标记为裁定中（IN_REVIEW）；点击「撤回提交」即可触发 409/4002');
    } else {
      toast.info('当前暂无处于 SUBMITTED 状态的提交记录，请先提交本轮');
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
