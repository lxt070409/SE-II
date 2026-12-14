<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { RouterLink } from 'vue-router';
import AdminShell from './AdminShell.vue';
import { listTasks, type TaskVO } from '@/api/admin';
import { describeError, formatDateTime, TASK_STATUS_LABELS, taskStatusTone } from './format';

const tasks = ref<TaskVO[]>([]);
const total = ref(0);
const page = ref(1);
const size = 10;
const status = ref('');
const cause = ref('');
const keyword = ref('');
const loading = ref(false);
const error = ref('');

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    const data = await listTasks({ status: status.value, cause: cause.value, keyword: keyword.value, page: page.value, size });
    tasks.value = data.items;
    total.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loading.value = false;
  }
}

function search(): void {
  page.value = 1;
  void load();
}

function goPage(next: number): void {
  page.value = next;
  void load();
}

onMounted(load);
</script>

<template>
  <AdminShell title="任务管理" subtitle="创建任务、导入文书、配置标签与分配人员（UC-01～04）">
    <template #actions>
      <RouterLink class="adm-btn adm-btn--primary" to="/admin/tasks/new">新建任务</RouterLink>
    </template>

    <section class="adm-card">
      <form class="adm-toolbar" @submit.prevent="search">
        <label class="adm-field">
          <span>状态</span>
          <select v-model="status">
            <option value="">全部</option>
            <option value="DRAFT">草稿</option>
            <option value="ACTIVE">进行中</option>
            <option value="FROZEN">已冻结</option>
            <option value="ARCHIVED">已归档</option>
          </select>
        </label>
        <label class="adm-field">
          <span>案由</span>
          <input v-model="cause" placeholder="例如 买卖合同纠纷" />
        </label>
        <label class="adm-field">
          <span>关键词</span>
          <input v-model="keyword" placeholder="任务标题或编号" />
        </label>
        <button type="submit" class="adm-btn adm-btn--primary" :disabled="loading">{{ loading ? '加载中…' : '查询' }}</button>
        <button type="button" class="adm-btn" :disabled="loading" @click="status = ''; cause = ''; keyword = ''; search()">重置</button>
      </form>

      <p v-if="error" class="adm-error" role="alert">{{ error }}</p>

      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr>
              <th>任务号</th>
              <th>标题</th>
              <th>案由</th>
              <th>状态</th>
              <th>指南版本</th>
              <th>文书（已确认/总数）</th>
              <th>标注员数</th>
              <th>创建时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="task in tasks" :key="task.taskId">
              <td><span class="mono">{{ task.taskNo ?? '草稿（未占号）' }}</span></td>
              <td>{{ task.title }}</td>
              <td>{{ task.cause }}</td>
              <td><span class="adm-badge" :class="taskStatusTone(task.status)">{{ TASK_STATUS_LABELS[task.status] }}</span></td>
              <td>{{ task.guideVersion }}</td>
              <td>{{ task.confirmedDocumentCount }} / {{ task.documentCount }}</td>
              <td>{{ task.annotatorCount }}</td>
              <td>{{ formatDateTime(task.createdAt) }}</td>
              <td>
                <RouterLink class="adm-btn" :to="`/admin/tasks/${task.taskId}`">
                  {{ task.status === 'DRAFT' ? '继续配置' : '查看' }}
                </RouterLink>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loading && tasks.length === 0" class="adm-empty">暂无任务，点击右上角「新建任务」开始。</div>
      </div>

      <div class="adm-pager">
        <span>共 {{ total }} 条 · 第 {{ page }} 页</span>
        <button type="button" class="adm-btn" :disabled="page <= 1 || loading" @click="goPage(page - 1)">上一页</button>
        <button type="button" class="adm-btn" :disabled="page * size >= total || loading" @click="goPage(page + 1)">下一页</button>
      </div>
      <p class="adm-muted">草稿任务不占用 TASK-YYYYMMDD-nn 任务号；发布时四类配置齐备后自动生成。</p>
    </section>
  </AdminShell>
</template>

<style scoped>
.mono { font-family: var(--font-mono); font-size: var(--text-xs); }
</style>
