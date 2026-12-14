<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import AdminShell from './admin/AdminShell.vue';
import { claimDocument, listMyDocuments, listMyTasks, type DocumentVO, type TaskVO } from '@/api/admin';
import { useToast } from '@/components';
import { describeError, formatDateTime, TASK_STATUS_LABELS, taskStatusTone } from './admin/format';

const router = useRouter();
const toast = useToast();

const tasks = ref<TaskVO[]>([]);
const taskTotal = ref(0);
const taskPage = ref(1);
const taskSize = 10;
const statusFilter = ref('');
const selectedTaskId = ref<number | undefined>(undefined);

const docs = ref<DocumentVO[]>([]);
const docTotal = ref(0);
const docPage = ref(1);
const docSize = 10;

const loadingTasks = ref(false);
const loadingDocs = ref(false);
const claimingDocId = ref<number | null>(null);
const error = ref('');

const taskPages = computed(() => Math.max(1, Math.ceil(taskTotal.value / taskSize)));
const docPages = computed(() => Math.max(1, Math.ceil(docTotal.value / docSize)));

async function loadTasks(): Promise<void> {
  loadingTasks.value = true;
  error.value = '';
  try {
    const data = await listMyTasks({ status: statusFilter.value || undefined, page: taskPage.value, size: taskSize });
    tasks.value = data.items;
    taskTotal.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loadingTasks.value = false;
  }
}

async function loadDocs(): Promise<void> {
  loadingDocs.value = true;
  error.value = '';
  try {
    const data = await listMyDocuments({ taskId: selectedTaskId.value, page: docPage.value, size: docSize });
    docs.value = data.items;
    docTotal.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loadingDocs.value = false;
  }
}

function searchTasks(): void {
  taskPage.value = 1;
  void loadTasks();
}

function goTaskPage(next: number): void {
  if (next < 1 || next > taskPages.value) return;
  taskPage.value = next;
  void loadTasks();
}

function filterByTask(taskId: number | undefined): void {
  selectedTaskId.value = taskId;
  docPage.value = 1;
  void loadDocs();
}

function goDocPage(next: number): void {
  if (next < 1 || next > docPages.value) return;
  docPage.value = next;
  void loadDocs();
}

async function claim(doc: DocumentVO): Promise<void> {
  if (claimingDocId.value !== null) return;
  claimingDocId.value = doc.docId;
  error.value = '';
  try {
    await claimDocument(doc.taskId, doc.docId);
    toast.success(`已领取文书 ${doc.caseNo}，正在打开标注工作台（不加载他人未裁定结果）`);
    await router.push({ name: 'workbench-document', params: { docId: String(doc.docId) }, query: { taskId: String(doc.taskId) } });
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    claimingDocId.value = null;
  }
}

onMounted(async () => {
  await Promise.all([loadTasks(), loadDocs()]);
});
</script>

<template>
  <AdminShell title="我的任务" subtitle="UC-06 · 领取 = 打开本人既有分配，不是抢占；只展示当前登录用户被分配的文书">
    <p v-if="error" class="adm-error" role="alert">{{ error }}</p>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">我参与的任务（{{ taskTotal }}）</h2>
      </div>
      <form class="adm-toolbar" @submit.prevent="searchTasks">
        <label class="adm-field">
          <span>任务状态</span>
          <select v-model="statusFilter">
            <option value="">全部进行中/已冻结/已归档</option>
            <option value="ACTIVE">进行中</option>
            <option value="FROZEN">已冻结</option>
            <option value="ARCHIVED">已归档</option>
          </select>
        </label>
        <button type="submit" class="adm-btn adm-btn--primary">查询</button>
      </form>
      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr><th>任务号</th><th>标题</th><th>案由</th><th>状态</th><th>指南版本</th><th>计划时间</th><th>文书数</th><th>我的文书</th></tr>
          </thead>
          <tbody>
            <tr v-for="t in tasks" :key="t.taskId">
              <td>{{ t.taskNo ?? '—' }}</td>
              <td>{{ t.title }}</td>
              <td>{{ t.cause }}</td>
              <td><span class="adm-badge" :class="taskStatusTone(t.status)">{{ TASK_STATUS_LABELS[t.status] }}</span></td>
              <td>{{ t.guideVersion }}</td>
              <td>{{ formatDateTime(t.startAt) }} ～ {{ formatDateTime(t.endAt) }}</td>
              <td>{{ t.documentCount }}</td>
              <td><button type="button" class="adm-btn" @click="filterByTask(t.taskId)">查看我的文书</button></td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loadingTasks && tasks.length === 0" class="adm-empty">暂无分配给当前用户的任务。</div>
        <div v-if="loadingTasks" class="adm-empty">加载中…</div>
      </div>
      <div class="adm-pager">
        <button type="button" class="adm-btn" :disabled="taskPage <= 1" @click="goTaskPage(taskPage - 1)">上一页</button>
        <span class="adm-muted">第 {{ taskPage }} / {{ taskPages }} 页，共 {{ taskTotal }} 条</span>
        <button type="button" class="adm-btn" :disabled="taskPage >= taskPages" @click="goTaskPage(taskPage + 1)">下一页</button>
      </div>
    </section>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">我的文书（{{ docTotal }}）</h2>
        <div class="adm-inline">
          <span v-if="selectedTaskId !== undefined" class="adm-badge">任务 #{{ selectedTaskId }}</span>
          <button v-if="selectedTaskId !== undefined" type="button" class="adm-btn" @click="filterByTask(undefined)">查看全部任务文书</button>
        </div>
      </div>
      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr><th>文书 ID</th><th>案号</th><th>案由</th><th>法院</th><th>文书版本</th><th>来源</th><th>提取状态</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="doc in docs" :key="doc.docId">
              <td>{{ doc.docId }}</td>
              <td>{{ doc.caseNo }}</td>
              <td>{{ doc.cause || '—' }}</td>
              <td>{{ doc.court || '—' }}</td>
              <td>{{ doc.docVersion }}</td>
              <td>{{ doc.sourceFormat }}</td>
              <td><span class="adm-badge" :class="doc.extractStatus === 'CONFIRMED' ? 'adm-badge--ok' : 'adm-badge--warn'">{{ doc.extractStatus }}</span></td>
              <td>
                <button type="button" class="adm-btn adm-btn--primary" :disabled="claimingDocId === doc.docId" @click="claim(doc)">
                  {{ claimingDocId === doc.docId ? '打开中…' : '领取并进入工作台' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loadingDocs && docs.length === 0" class="adm-empty">暂无分配给我的已确认文书。</div>
        <div v-if="loadingDocs" class="adm-empty">加载中…</div>
      </div>
      <div class="adm-pager">
        <button type="button" class="adm-btn" :disabled="docPage <= 1" @click="goDocPage(docPage - 1)">上一页</button>
        <span class="adm-muted">第 {{ docPage }} / {{ docPages }} 页，共 {{ docTotal }} 条</span>
        <button type="button" class="adm-btn" :disabled="docPage >= docPages" @click="goDocPage(docPage + 1)">下一页</button>
      </div>
    </section>
  </AdminShell>
</template>

<style scoped>
.adm-table td, .adm-table th { white-space: nowrap; }
</style>
