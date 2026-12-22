<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { RouterLink, useRoute } from 'vue-router';
import AdminShell from './AdminShell.vue';
import {
  listDocuments,
  listTasks,
  type DocumentVO,
  type ExportFormat,
  type TaskVO,
} from '@/api/admin';
import { downloadFile } from '@/api/http';
import { useAdminExportStore } from '@/stores/adminExports';
import {
  EXPORT_FORMATS,
  EXPORT_FORMAT_LABELS,
  EXPORT_STATUS_LABELS,
  buildExportPayload,
  exportStatusTone,
  formatFileSize,
  validateExportForm,
} from '@/utils/adminExports';
import { saveBlobAsFile } from '@/utils/browserDownload';
import { describeError, formatDateTime, TASK_STATUS_LABELS, taskStatusTone } from './format';

const route = useRoute();
const store = useAdminExportStore();

const tasks = ref<TaskVO[]>([]);
const tasksLoading = ref(false);
const tasksError = ref('');
const selectedTaskId = ref<number | null>(null);
const documents = ref<DocumentVO[]>([]);
const docsLoading = ref(false);
const docsError = ref('');
const selectedDocId = ref<number | null>(null);

const form = reactive<{
  formats: ExportFormat[];
  fileName: string;
  guideVersion: string;
  includeRelationDiagram: boolean;
}>({
  formats: ['JSON', 'XLSX'],
  fileName: '',
  guideVersion: '',
  includeRelationDiagram: true,
});

const validationError = ref('');
const downloading = ref(false);
const downloadError = ref('');

const selectedTask = computed(() => tasks.value.find((task) => task.taskId === selectedTaskId.value) ?? null);
const selectedDocument = computed(() => documents.value.find((doc) => doc.docId === selectedDocId.value) ?? null);
const canSubmit = computed(
  () =>
    !store.creating &&
    !store.polling &&
    selectedTask.value?.status === 'FROZEN' &&
    selectedDocId.value !== null &&
    form.formats.length > 0,
);

function queryNumber(value: unknown): number | null {
  const raw = Array.isArray(value) ? value[0] : value;
  const parsed = Number(raw);
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
}

async function loadTasks(): Promise<void> {
  tasksLoading.value = true;
  tasksError.value = '';
  try {
    const data = await listTasks({ status: 'FROZEN', page: 1, size: 100 });
    tasks.value = data.items;
    const queryTaskId = queryNumber(route.query.taskId);
    if (queryTaskId !== null && !tasks.value.some((task) => task.taskId === queryTaskId)) {
      // 兼容从任务详情直接跳转：即便任务尚未进入冻结队列也先展示，但提交仍受状态校验约束。
      const { getTask } = await import('@/api/admin');
      try {
        const task = await getTask(queryTaskId);
        tasks.value = [task, ...tasks.value];
      } catch {
        // 任务不存在或网络失败时保持冻结任务列表
      }
    }
    if (selectedTaskId.value === null) {
      selectedTaskId.value = queryTaskId ?? tasks.value[0]?.taskId ?? null;
    }
  } catch (err: unknown) {
    tasksError.value = describeError(err, '加载已冻结任务失败');
  } finally {
    tasksLoading.value = false;
  }
}

async function onTaskChange(): Promise<void> {
  selectedDocId.value = null;
  documents.value = [];
  docsError.value = '';
  validationError.value = '';
  downloadError.value = '';
  const taskId = selectedTaskId.value;
  if (taskId === null) return;
  docsLoading.value = true;
  try {
    const data = await listDocuments(taskId, { page: 1, size: 200 });
    if (selectedTaskId.value !== taskId) return;
    documents.value = data.items;
    const queryDocId = queryNumber(route.query.docId);
    selectedDocId.value =
      queryDocId !== null && data.items.some((doc) => doc.docId === queryDocId)
        ? queryDocId
        : data.items[0]?.docId ?? null;
  } catch (err: unknown) {
    docsError.value = describeError(err, '加载文书列表失败');
  } finally {
    docsLoading.value = false;
  }
}

async function refreshTasks(): Promise<void> {
  await loadTasks();
  await onTaskChange();
}

async function submit(): Promise<void> {
  downloadError.value = '';
  validationError.value =
    validateExportForm({
      docId: selectedDocId.value,
      formats: form.formats,
      fileName: form.fileName,
      guideVersion: form.guideVersion,
      includeRelationDiagram: form.includeRelationDiagram,
    }) ?? '';
  if (validationError.value) return;
  if (selectedTask.value?.status !== 'FROZEN') {
    validationError.value = '仅已冻结任务下的文书可导出';
    return;
  }
  await store.submit(
    selectedDocId.value as number,
    buildExportPayload({
      docId: selectedDocId.value,
      formats: form.formats,
      fileName: form.fileName,
      guideVersion: form.guideVersion,
      includeRelationDiagram: form.includeRelationDiagram,
    }),
  );
}

function clearRecord(): void {
  store.reset();
  validationError.value = '';
  downloadError.value = '';
}

async function handleDownload(): Promise<void> {
  const record = store.current;
  if (!record?.fileUrl) return;
  downloading.value = true;
  downloadError.value = '';
  try {
    const fallback = record.fileName?.trim() || 'export-' + (record.exportId ?? 'file');
    const file = await downloadFile(record.fileUrl, fallback);
    saveBlobAsFile(file.blob, file.fileName);
  } catch (err: unknown) {
    downloadError.value = describeError(err, '导出文件下载失败，请稍后重试');
  } finally {
    downloading.value = false;
  }
}

onMounted(async () => {
  await loadTasks();
  await onTaskChange();
});

onBeforeUnmount(() => {
  store.stop();
});
</script>

<template>
  <AdminShell title="导出中心" subtitle="导出已定稿文书成果（UC-17）· 异步任务先入队，再轮询导出记录">
    <template #actions>
      <RouterLink class="adm-btn" to="/admin/statistics">质量统计</RouterLink>
      <button type="button" class="adm-btn" :disabled="tasksLoading" @click="refreshTasks">
        {{ tasksLoading ? '刷新中…' : '刷新任务' }}
      </button>
    </template>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">1. 选择已冻结任务与文书</h2>
        <span class="adm-badge adm-badge--muted">仅已定稿文书可导出（UC-16 → UC-17）</span>
      </div>
      <p v-if="tasksError" class="adm-error" role="alert">{{ tasksError }}</p>
      <div v-if="!tasksLoading && tasks.length === 0" class="adm-empty">
        暂无已冻结任务；待任务下全部文书冻结后自动进入本列表。
        <RouterLink to="/admin/tasks">前往任务管理</RouterLink>
      </div>
      <div v-else class="adm-grid-2">
        <label class="adm-field">
          <span>已冻结任务</span>
          <select v-model.number="selectedTaskId" :disabled="tasksLoading || store.creating || store.polling" @change="onTaskChange">
            <option :value="null" disabled>请选择已冻结任务</option>
            <option v-for="task in tasks" :key="task.taskId" :value="task.taskId">
              {{ task.title }}（{{ task.taskNo ?? '未占号' }} · {{ TASK_STATUS_LABELS[task.status] }}）
            </option>
          </select>
        </label>
        <label class="adm-field">
          <span>文书</span>
          <select v-model.number="selectedDocId" :disabled="docsLoading || documents.length === 0 || store.creating || store.polling">
            <option :value="null" disabled>{{ docsLoading ? '加载中…' : documents.length === 0 ? '该任务暂无文书' : '请选择文书' }}</option>
            <option v-for="doc in documents" :key="doc.docId" :value="doc.docId">
              #{{ doc.docId }} · {{ doc.caseNo }} · {{ doc.docVersion }}
            </option>
          </select>
        </label>
      </div>
      <p v-if="docsError" class="adm-error" role="alert">{{ docsError }}</p>
      <div v-if="selectedTask" class="adm-inline task-meta">
        <span class="adm-badge" :class="taskStatusTone(selectedTask.status)">{{ TASK_STATUS_LABELS[selectedTask.status] }}</span>
        <span class="adm-muted">指南版本：{{ selectedTask.guideVersion }}</span>
        <span class="adm-muted">已确认文书：{{ selectedTask.confirmedDocumentCount }} / {{ selectedTask.documentCount }}</span>
      </div>
      <p v-if="selectedTask && selectedTask.status !== 'FROZEN'" class="adm-error" role="alert">
        该任务当前为「{{ TASK_STATUS_LABELS[selectedTask.status] }}」，全部文书冻结前不可导出。
      </p>
      <div v-if="selectedDocument" class="adm-kv doc-meta">
        <dt>文书</dt><dd>#{{ selectedDocument.docId }} · {{ selectedDocument.caseNo }}</dd>
        <dt>法院 / 案由</dt><dd>{{ selectedDocument.court || '—' }} / {{ selectedDocument.cause || '—' }}</dd>
        <dt>版本 / 格式</dt><dd>{{ selectedDocument.docVersion }} · {{ selectedDocument.sourceFormat }}</dd>
        <dt>提取状态</dt><dd>{{ selectedDocument.extractStatus }}</dd>
      </div>
    </section>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">2. 选择导出格式与选项</h2>
        <span class="adm-muted">六格式可多选；ZIP 为打包全量</span>
      </div>
      <div class="format-grid" role="group" aria-label="导出格式">
        <label v-for="format in EXPORT_FORMATS" :key="format" class="format-item">
          <input v-model="form.formats" type="checkbox" :value="format" :disabled="store.creating || store.polling" />
          <span class="format-code">{{ format }}</span>
          <span class="adm-muted">{{ EXPORT_FORMAT_LABELS[format] }}</span>
        </label>
      </div>
      <p class="adm-muted">
        XLSX 至少包含命题、标签、关系矩阵三张表；SVG/PNG/JPG 仅在包含关系图示时可用；导出只读、不加密不加水印，记录导出人、时间、范围、格式与指南版本，可重复导出。
      </p>
      <div class="adm-grid-2 options-grid">
        <label class="adm-field">
          <span>文件名（可选，缺省取原文书名，重名自动加序号）</span>
          <input v-model="form.fileName" maxlength="200" :disabled="store.creating || store.polling" placeholder="例如 买卖合同纠纷一审判决书" />
        </label>
        <label class="adm-field">
          <span>指南版本（可选，缺省取任务绑定版本）</span>
          <input v-model="form.guideVersion" maxlength="32" :disabled="store.creating || store.polling" placeholder="例如 GUIDE-2026.1" />
        </label>
      </div>
      <label class="adm-inline check-line">
        <input v-model="form.includeRelationDiagram" type="checkbox" :disabled="store.creating || store.polling" />
        <span>生成关系图示（用于 SVG / PNG / JPG）</span>
      </label>
      <p class="adm-muted">导出文件含案件信息，请按规范使用；系统全量留痕，下载必须登录并携带会话凭证，不提供匿名下载链接。</p>
      <p v-if="validationError || store.error" class="adm-error" role="alert">{{ validationError || store.error }}</p>
      <div class="adm-inline">
        <button type="button" class="adm-btn adm-btn--primary" :disabled="!canSubmit" @click="submit">
          {{ store.creating ? '提交中…' : store.polling ? '等待异步导出…' : '提交导出任务' }}
        </button>
        <button type="button" class="adm-btn" :disabled="store.creating || store.polling" @click="clearRecord">清除当前记录</button>
        <span class="adm-muted">导出范围：单文书（DOCUMENT）</span>
      </div>
    </section>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">3. 导出任务状态</h2>
        <button
          v-if="store.current?.exportId"
          type="button"
          class="adm-btn"
          :disabled="store.creating || store.polling || store.refreshing"
          @click="store.refresh()"
        >
          {{ store.refreshing ? '查询中…' : '刷新状态' }}
        </button>
      </div>
      <div v-if="!store.current" class="adm-empty">
        {{ store.creating ? '正在提交导出任务…' : '提交后在此显示异步导出状态与下载入口（PENDING → RUNNING → DONE / FAILED）。' }}
      </div>
      <template v-else>
        <div class="adm-card-head">
          <span class="adm-badge" :class="exportStatusTone(store.current.status)">
            {{ EXPORT_STATUS_LABELS[store.current.status ?? ''] ?? store.current.status ?? '未知' }}
            <template v-if="store.current.status">（{{ store.current.status }}）</template>
          </span>
          <span v-if="store.polling" class="adm-muted">正在轮询导出结果…</span>
        </div>
        <dl class="adm-kv">
          <dt>导出编号</dt><dd class="mono">#{{ store.current.exportId ?? '—' }}</dd>
          <dt>文书</dt><dd>#{{ store.current.docId ?? selectedDocId ?? '—' }}</dd>
          <dt>文件名</dt><dd>{{ store.current.fileName || '由后端按书名生成' }}</dd>
          <dt>格式</dt><dd>{{ store.current.formats && store.current.formats.length > 0 ? store.current.formats.join(' / ') : '—' }}</dd>
          <dt>导出时间</dt><dd>{{ formatDateTime(store.current.exportedAt) }}</dd>
          <dt>过期时间</dt><dd>{{ formatDateTime(store.current.expiresAt) }}</dd>
          <dt>文件大小</dt><dd>{{ formatFileSize(store.current.fileSize) }}</dd>
          <dt>SHA-256</dt><dd class="mono break">{{ store.current.sha256 || '—' }}</dd>
        </dl>
        <p v-if="store.current.status === 'FAILED'" class="adm-error" role="alert">
          导出失败：{{ store.current.failureReason || '未返回失败原因，请稍后重试或联系管理员' }}
        </p>
        <p v-if="store.polling" class="adm-muted">任务已异步入队，页面会自动轮询；可保留本页等待，或稍后用「刷新状态」查询。</p>
        <div v-if="store.current.status === 'DONE'" class="adm-inline download-row">
          <button
            v-if="store.current.fileUrl"
            type="button"
            class="adm-btn adm-btn--primary"
            :disabled="downloading"
            @click="handleDownload"
          >
            {{ downloading ? '下载中…' : '下载导出文件' }}
          </button>
          <span v-else class="adm-muted">导出已完成，但后端尚未返回下载地址（fileUrl）。</span>
        </div>
        <p v-if="downloadError" class="adm-error" role="alert">{{ downloadError }}</p>
      </template>
    </section>
  </AdminShell>
</template>

<style scoped>
.task-meta { margin-top: var(--space-3); }
.doc-meta { margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--border-subtle); }
.format-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: var(--space-2); margin-bottom: var(--space-3); }
.format-item { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); background: var(--surface-glass-strong); font-size: var(--text-sm); cursor: pointer; }
.format-code { font-family: var(--font-mono); font-size: var(--text-xs); color: var(--brand-700); min-width: 42px; }
.options-grid { margin: var(--space-3) 0; }
.check-line { margin: var(--space-2) 0; font-size: var(--text-sm); }
.download-row { margin-top: var(--space-3); }
.mono { font-family: var(--font-mono); font-size: var(--text-xs); }
.break { word-break: break-all; }
</style>
