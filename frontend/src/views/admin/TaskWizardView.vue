<script setup lang="ts">
import { ref } from 'vue';
import { useRouter } from 'vue-router';
import AdminShell from './AdminShell.vue';
import { createTask } from '@/api/admin';
import { useToast } from '@/components';
import { describeError } from './format';

const router = useRouter();
const toast = useToast();

const title = ref('');
const cause = ref('');
const description = ref('');
const guideVersion = ref('GUIDE-2026.1');
const startAt = ref('');
const endAt = ref('');
const loading = ref(false);
const error = ref('');

async function submit(): Promise<void> {
  if (loading.value) return;
  error.value = '';
  loading.value = true;
  try {
    const task = await createTask({
      title: title.value.trim(),
      cause: cause.value.trim(),
      description: description.value.trim() || undefined,
      guideVersion: guideVersion.value.trim(),
      startAt: startAt.value || null,
      endAt: endAt.value || null,
    });
    toast.success('草稿已保存，继续配置文书、标签与人员');
    await router.replace(`/admin/tasks/${task.taskId}`);
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <AdminShell title="新建任务" subtitle="第一步：填写基本信息并保存草稿（UC-01）">
    <template #actions>
      <RouterLink class="adm-btn" to="/admin/tasks">返回任务列表</RouterLink>
    </template>

    <ol class="wizard-steps">
      <li class="wizard-step wizard-step--active"><span>1</span>基本信息</li>
      <li class="wizard-step"><span>2</span>导入文书与提取确认</li>
      <li class="wizard-step"><span>3</span>标签配置（快照）</li>
      <li class="wizard-step"><span>4</span>人员分配（2～5 标注员 + 1 裁定人）</li>
      <li class="wizard-step"><span>5</span>发布任务并生成任务号</li>
    </ol>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">基本信息</h2>
        <span class="adm-badge adm-badge--warn">草稿不占任务号</span>
      </div>
      <form class="adm-stack" @submit.prevent="submit">
        <div class="adm-grid-2">
          <label class="adm-field">
            <span>任务标题 *</span>
            <input v-model="title" required maxlength="200" placeholder="例如 2026 年买卖合同纠纷论证标注" />
          </label>
          <label class="adm-field">
            <span>案由 *</span>
            <input v-model="cause" required maxlength="200" placeholder="例如 买卖合同纠纷" />
          </label>
          <label class="adm-field">
            <span>指南版本 *</span>
            <input v-model="guideVersion" required maxlength="32" />
          </label>
          <label class="adm-field">
            <span>计划开始时间</span>
            <input v-model="startAt" type="datetime-local" />
          </label>
          <label class="adm-field">
            <span>计划截止时间</span>
            <input v-model="endAt" type="datetime-local" />
          </label>
        </div>
        <label class="adm-field">
          <span>任务说明</span>
          <textarea v-model="description" maxlength="2000" placeholder="可选：标注要求、注意事项" />
        </label>
        <p v-if="error" class="adm-error" role="alert">{{ error }}</p>
        <div class="adm-inline">
          <button type="submit" class="xl-btn xl-btn--primary" :disabled="loading">
            {{ loading ? '正在保存…' : '保存草稿并进入配置' }}
          </button>
          <RouterLink class="xl-btn" to="/admin/tasks">取消</RouterLink>
        </div>
        <p class="adm-muted">
          创建后自动写入 16 条标准标签配置（SF/GF/SM/SM-C/GM/GM-L/I/U/M/O 及 6 类非命题要素），进入任务详情后可继续导入文书、调整标签、分配人员并发布。
        </p>
      </form>
    </section>
  </AdminShell>
</template>

<style scoped>
.wizard-steps { display: flex; gap: var(--space-2); flex-wrap: wrap; list-style: none; padding: 0; margin: 0 0 var(--space-4); }
.wizard-step { display: inline-flex; align-items: center; gap: 6px; padding: 6px 10px; border: 1px solid var(--border-glass); border-radius: var(--radius-pill); background: var(--surface-glass); color: var(--text-muted); font-size: var(--text-xs); }
.wizard-step span { display: inline-grid; place-items: center; width: 18px; height: 18px; border-radius: 50%; background: var(--surface-glass-subtle); font-family: var(--font-mono); font-size: 10px; }
.wizard-step--active { border-color: var(--brand-500); color: var(--brand-700); background: var(--brand-50); }
.wizard-step--active span { background: var(--brand-600); color: var(--text-inverse); }
</style>
