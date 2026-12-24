<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { RouterLink, useRoute } from 'vue-router';
import AdminShell from './AdminShell.vue';
import {
  getExportScopeSummary,
  listDocuments,
  listTasks,
  type DocumentVO,
  type ExportFormat,
  type ExportPartVO,
  type ExportScope,
  type ExportScopeSummaryVO,
  type QualityDimension,
  type TaskVO,
} from '@/api/admin';
import { downloadFile } from '@/api/http';
import { useAdminExportStore } from '@/stores/adminExports';
import {
  EXPORT_FORMATS,
  EXPORT_FORMAT_LABELS,
  EXPORT_SCOPE_LABELS,
  EXPORT_STATUS_LABELS,
  STAT_EXPORT_FORMATS,
  canExportTaskBatch,
  buildExportBatchPayload,
  buildExportPayload,
  exportStatusTone,
  formatFileSize,
  isDocumentFrozen,
  validateExportBatchForm,
  validateExportForm,
} from '@/utils/adminExports';
import { saveBlobAsFile } from '@/utils/browserDownload';
import { describeError, formatDateTime, TASK_STATUS_LABELS, taskStatusTone } from './format';

const route = useRoute();
const store = useAdminExportStore();

const SCOPE_OPTIONS: ExportScope[] = ['DOCUMENT', 'TASK', 'STAT'];

const tasks = ref<TaskVO[]>([]);
const tasksLoading = ref(false);
const tasksError = ref('');
const selectedTaskId = ref<number | null>(null);
const documents = ref<DocumentVO[]>([]);
const docsLoading = ref(false);
const docsError = ref('');
const selectedDocId = ref<number | null>(null);

const scope = ref<ExportScope>('DOCUMENT');
const reportId = ref<number | null>(null);
const statDimension = ref<QualityDimension>('TASK');
const statFrom = ref('');
const statTo = ref('');
const statAnnotatorId = ref<number | null>(null);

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

const summary = ref<ExportScopeSummaryVO | null>(null);
const summaryLoading = ref(false);
const summaryError = ref('');
const validationError = ref('');
const downloading = ref(false);
const downloadError = ref('');

const selectedTask = computed(() => tasks.value.find((task) => task.taskId === selectedTaskId.value) ?? null);
const selectedDocument = computed(() => documents.value.find((doc) => doc.docId === selectedDocId.value) ?? null);
const frozenDocuments = computed(() => documents.value.filter((doc) => isDocumentFrozen(doc)));
const selectedDocumentFrozen = computed(() => isDocumentFrozen(selectedDocument.value));
const hasFrozenDocument = computed(() => canExportTaskBatch(documents.value));
const availableFormats = computed<readonly ExportFormat[]>(() =>
  scope.value === 'STAT' ? STAT_EXPORT_FORMATS : EXPORT_FORMATS,
);
const canSubmit = computed(() => {
  if (store.creating || store.polling) return false;
  if (form.formats.length === 0) return false;
  if (scope.value === 'DOCUMENT') {
    return selectedDocId.value !== null && selectedDocumentFrozen.value;
  }
  if (scope.value === 'TASK') {
    return selectedTaskId.value !== null && hasFrozenDocument.value;
  }
  return !validationError.value || form.formats.length > 0;
});
const downloadableParts = computed<ExportPartVO[]>(() => store.current?.parts ?? []);

function queryNumber(value: unknown): number | null {
  const raw = Array.isArray(value) ? value[0] : value;
  const parsed = Number(raw);
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
}

function queryString(value: unknown): string {
  const raw = Array.isArray(value) ? value[0] : value;
  return typeof raw === 'string' ? raw : '';
}

function normalizeScope(raw: string): ExportScope | null {
  return raw === 'DOCUMENT' || raw === 'TASK' || raw === 'STAT' ? raw : null;
}

function syncFormatsForScope(): void {
  if (scope.value !== 'STAT') return;
  const kept = form.formats.filter((format) => STAT_EXPORT_FORMATS.includes(format));
  form.formats = kept.length > 0 ? kept : ['XLSX'];
}

async function loadSummary(): Promise<void> {
  summary.value = null;
  summaryError.value = '';
  if (scope.value === 'DOCUMENT' && selectedDocId.value !== null) {
    summaryLoading.value = true;
    try {
      summary.value = await getExportScopeSummary({ docId: selectedDocId.value });
    } catch (err: unknown) {
      summaryError.value = describeError(err, '加载导出范围统计失败');
    } finally {
      summaryLoading.value = false;
    }
  } else if (scope.value === 'TASK' && selectedTaskId.value !== null) {
    summaryLoading.value = true;
    try {
      summary.value = await getExportScopeSummary({ taskId: selectedTaskId.value });
    } catch (err: unknown) {
      summaryError.value = describeError(err, '加载导出范围统计失败');
    } finally {
      summaryLoading.value = false;
    }
  }
}

async function loadTasks(): Promise<void> {
  tasksLoading.value = true;
  tasksError.value = '';
  try {
    const data = await listTasks({ page: 1, size: 100 });
    tasks.value = data.items;
    const queryTaskId = queryNumber(route.query.taskId);
    if (queryTaskId !== null && !tasks.value.some((task) => task.taskId === queryTaskId)) {
      // 兼容从任务详情/统计页直接跳转：任务不在当前页时单独补取。
      const { getTask } = await import('@/api/admin');
      try {
        const task = await getTask(queryTaskId);
        tasks.value = [task, ...tasks.value];
      } catch {
        // 任务不存在或网络失败时保持冻结任务列表
      }
    }
    if (selectedTaskId.value === null) {
      const preferred = tasks.value.find((task) => task.status === 'FROZEN') ?? tasks.value[0] ?? null;
      selectedTaskId.value = queryTaskId ?? preferred?.taskId ?? null;
    }
  } catch (err: unknown) {
    tasksError.value = describeError(err, '加载任务列表失败');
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
        : (data.items.find((doc) => isDocumentFrozen(doc)) ?? data.items[0])?.docId ?? null;
  } catch (err: unknown) {
    docsError.value = describeError(err, '加载文书列表失败');
  } finally {
    docsLoading.value = false;
  }
  await loadSummary();
}

async function refreshTasks(): Promise<void> {
  await loadTasks();
  await onTaskChange();
}

function onScopeChange(next: ExportScope): void {
  scope.value = next;
  validationError.value = '';
  downloadError.value = '';
  syncFormatsForScope();
  if (next === 'STAT') summary.value = null;
  else void onTaskChange();
}

async function submit(): Promise<void> {
  downloadError.value = '';
  validationError.value = '';
  if (scope.value === 'DOCUMENT') {
    validationError.value =
      validateExportForm({
        docId: selectedDocId.value,
        formats: form.formats,
        fileName: form.fileName,
        guideVersion: form.guideVersion,
        includeRelationDiagram: form.includeRelationDiagram,
      }) ?? '';
    if (validationError.value) return;
    if (!selectedDocumentFrozen.value) {
      validationError.value = '该文书尚未定稿冻结，不能导出';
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
    return;
  }
  validationError.value =
    validateExportBatchForm({
      scope: scope.value,
      taskId: selectedTaskId.value,
      formats: form.formats,
      fileName: form.fileName,
      guideVersion: form.guideVersion,
      includeRelationDiagram: form.includeRelationDiagram,
      dimension: statDimension.value,
      annotatorId: statAnnotatorId.value,
      from: statFrom.value,
      to: statTo.value,
      reportId: reportId.value,
    }) ?? '';
  if (validationError.value) return;
  if (scope.value === 'TASK' && !hasFrozenDocument.value) {
    validationError.value = '该任务下暂无已冻结文书，不能批量导出';
    return;
  }
  await store.submitBatch(
    buildExportBatchPayload({
      scope: scope.value,
      taskId: selectedTaskId.value,
      formats: form.formats,
      fileName: form.fileName,
      guideVersion: form.guideVersion,
      includeRelationDiagram: form.includeRelationDiagram,
      dimension: statDimension.value,
      annotatorId: statAnnotatorId.value,
      from: statFrom.value,
      to: statTo.value,
      reportId: reportId.value,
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

async function handleDownloadPart(part: ExportPartVO): Promise<void> {
  const exportId = store.current?.exportId;
  if (!exportId) return;
  const url = part.fileUrl || '/api/v1/exports/' + exportId + '/parts/' + part.partNo;
  downloading.value = true;
  downloadError.value = '';
  try {
    const file = await downloadFile(url, part.fileName || 'export-' + exportId + '-part-' + part.partNo);
    saveBlobAsFile(file.blob, file.fileName);
  } catch (err: unknown) {
    downloadError.value = describeError(err, '导出分片下载失败，请稍后重试');
  } finally {
    downloading.value = false;
  }
}

onMounted(async () => {
  const queryScope = normalizeScope(queryString(route.query.scope));
  if (queryScope) scope.value = queryScope;
  reportId.value = queryNumber(route.query.reportId);
  const dim = queryString(route.query.dimension);
  if (dim === 'DOC' || dim === 'TASK' || dim === 'ANNOTATOR') statDimension.value = dim;
  statFrom.value = queryString(route.query.from);
  statTo.value = queryString(route.query.to);
  statAnnotatorId.value = queryNumber(route.query.annotatorId);
  syncFormatsForScope();
  await loadTasks();
  if (scope.value !== 'STAT') await onTaskChange();
});

onBeforeUnmount(() => {
  store.stop();
});
</script>

<template>
  <AdminShell title="导出中心" subtitle="导出已定稿文书成果与统计报表（UC-17 / UC-18）· 支持单文书、任务批量与统计报表">
    <template #actions>
      <RouterLink class="adm-btn" to="/admin/statistics">质量统计</RouterLink>
      <button type="button" class="adm-btn" :disabled="tasksLoading" @click="refreshTasks">
        {{ tasksLoading ? '刷新中…' : '刷新任务' }}
      </button>
    </template>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">1. 选择导出范围</h2>
        <span class="adm-badge adm-badge--muted">单文书 / 任务批量 / 统计报表</span>
      </div>
      <div class="scope-tabs" role="tablist" aria-label="导出范围">
        <button
          v-for="option in SCOPE_OPTIONS"
          :key="option"
          type="button"
          class="adm-btn"
          :class="{ 'adm-btn--primary': scope === option }"
          role="tab"
          :aria-selected="scope === option"
          :disabled="store.creating || store.polling"
          @click="onScopeChange(option)"
        >
          {{ EXPORT_SCOPE_LABELS[option] }}（{{ option }}）
        </button>
      </div>

      <template v-if="scope !== 'STAT'">
        <p v-if="tasksError" class="adm-error" role="alert">{{ tasksError }}</p>
        <div v-if="!tasksLoading && tasks.length === 0" class="adm-empty">
          暂无任务；请先在任务管理中创建任务。
          <RouterLink to="/admin/tasks">前往任务管理</RouterLink>
        </div>
        <div v-else class="adm-grid-2">
          <label class="adm-field">
            <span>任务</span>
            <select v-model.number="selectedTaskId" :disabled="tasksLoading || store.creating || store.polling" @change="onTaskChange">
              <option :value="null" disabled>请选择任务</option>
              <option v-for="task in tasks" :key="task.taskId" :value="task.taskId">
                {{ task.title }}（{{ task.taskNo ?? '未占号' }} · {{ TASK_STATUS_LABELS[task.status] }}）
              </option>
            </select>
          </label>
          <label v-if="scope === 'DOCUMENT'" class="adm-field">
            <span>文书</span>
            <select v-model.number="selectedDocId" :disabled="docsLoading || documents.length === 0 || store.creating || store.polling" @change="loadSummary">
              <option :value="null" disabled>{{ docsLoading ? '加载中…' : documents.length === 0 ? '该任务暂无文书' : '请选择文书' }}</option>
              <option v-for="doc in documents" :key="doc.docId" :value="doc.docId" :disabled="!isDocumentFrozen(doc)">
                #{{ doc.docId }} · {{ doc.caseNo }} · {{ doc.docVersion }} · {{ isDocumentFrozen(doc) ? '已冻结' : '未冻结' }}
              </option>
            </select>
          </label>
        </div>
        <p v-if="docsError" class="adm-error" role="alert">{{ docsError }}</p>
        <div v-if="selectedTask" class="adm-inline task-meta">
          <span class="adm-badge" :class="taskStatusTone(selectedTask.status)">{{ TASK_STATUS_LABELS[selectedTask.status] }}</span>
          <span class="adm-muted">指南版本：{{ selectedTask.guideVersion }}</span>
          <span class="adm-muted">已确认文书：{{ selectedTask.confirmedDocumentCount }} / {{ selectedTask.documentCount }}</span>
          <span v-if="!docsLoading" class="adm-muted">已冻结文书：{{ frozenDocuments.length }} / {{ documents.length }}</span>
        </div>
        <p
          v-if="scope === 'TASK' && selectedTask && !docsLoading && !hasFrozenDocument"
          class="adm-error"
          role="alert"
        >
          该任务下暂无已冻结文书，不能批量导出。
        </p>
        <p
          v-else-if="scope === 'TASK' && selectedTask && selectedTask.status !== 'FROZEN' && hasFrozenDocument"
          class="adm-muted"
        >
          任务尚未全部冻结；批量导出仅包含 {{ frozenDocuments.length }} 份已冻结文书。
        </p>
        <p
          v-if="scope === 'DOCUMENT' && selectedDocument && !selectedDocumentFrozen"
          class="adm-error"
          role="alert"
        >
          该文书尚未定稿冻结，不能导出。
        </p>
        <div v-if="scope === 'DOCUMENT' && selectedDocument" class="adm-kv doc-meta">
          <dt>文书</dt><dd>#{{ selectedDocument.docId }} · {{ selectedDocument.caseNo }}</dd>
          <dt>法院 / 案由</dt><dd>{{ selectedDocument.court || '—' }} / {{ selectedDocument.cause || '—' }}</dd>
          <dt>版本 / 格式</dt><dd>{{ selectedDocument.docVersion }} · {{ selectedDocument.sourceFormat }}</dd>
          <dt>提取状态</dt><dd>{{ selectedDocument.extractStatus }}</dd>
          <dt>冻结状态</dt>
          <dd>
            {{ selectedDocumentFrozen ? '已冻结' : '未冻结' }}
            <template v-if="selectedDocumentFrozen && selectedDocument.frozenAt"> · {{ formatDateTime(selectedDocument.frozenAt) }}</template>
          </dd>
        </div>
      </template>

      <template v-else>
        <div class="adm-grid-2 stat-options">
          <label class="adm-field">
            <span>历史报表编号（从质量统计跳转时自动带入，可选）</span>
            <input v-model.number="reportId" type="number" min="1" placeholder="例如 12；缺省按下方筛选条件生成" />
          </label>
          <label class="adm-field">
            <span>任务（可选）</span>
            <select v-model.number="selectedTaskId" :disabled="tasksLoading || store.creating || store.polling">
              <option :value="null">全部任务</option>
              <option v-for="task in tasks" :key="task.taskId" :value="task.taskId">
                {{ task.title }}（{{ task.taskNo ?? '未占号' }}）
              </option>
            </select>
          </label>
          <label class="adm-field">
            <span>统计维度</span>
            <select v-model="statDimension" :disabled="store.creating || store.polling">
              <option value="TASK">按任务</option>
              <option value="DOC">按文书</option>
              <option value="ANNOTATOR">按标注员</option>
            </select>
          </label>
          <label class="adm-field">
            <span>起始日期（按定稿时间，可选）</span>
            <input v-model="statFrom" type="date" :disabled="store.creating || store.polling" />
          </label>
          <label class="adm-field">
            <span>截止日期（可选）</span>
            <input v-model="statTo" type="date" :disabled="store.creating || store.polling" />
          </label>
          <label class="adm-field">
            <span>标注员 ID（可选）</span>
            <input v-model.number="statAnnotatorId" type="number" min="1" placeholder="可选" />
          </label>
        </div>
        <p class="adm-muted">
          统计报表只读且排除教学数据；按统计时点留痕。携带历史报表编号时导出已归档报表快照，否则按筛选条件重新统计并归档后导出。
        </p>
      </template>
    </section>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">2. 导出前范围确认与格式选项</h2>
        <span class="adm-muted">
          {{ scope === 'STAT' ? '统计报表仅支持 XLSX / JSON / ZIP' : '六格式可多选；ZIP 为打包全量，超阈值自动分片' }}
        </span>
      </div>
      <div v-if="scope !== 'STAT'" class="summary-box">
        <p v-if="summaryLoading" class="adm-muted">正在统计导出范围…</p>
        <p v-else-if="summaryError" class="adm-error" role="alert">{{ summaryError }}</p>
        <dl v-else-if="summary" class="adm-kv">
          <dt>范围</dt><dd>{{ EXPORT_SCOPE_LABELS[scope] }} · {{ scope === 'TASK' ? '任务 #' + (summary.taskId ?? selectedTaskId) : '文书 #' + (summary.docId ?? selectedDocId) }}</dd>
          <dt>文书数</dt><dd>{{ summary.docCount }} 份</dd>
          <dt>命题数</dt><dd>{{ summary.propositionCount }} 项</dd>
          <dt>关系数</dt><dd>{{ summary.relationCount }} 项</dd>
          <dt>合计条目</dt><dd>{{ summary.totalCount }} 项</dd>
          <dt>指南版本</dt><dd>{{ summary.guideVersion || '—' }}</dd>
        </dl>
        <p v-if="scope === 'TASK' && summary && summary.docCount > 50" class="adm-muted">
          该任务含 {{ summary.docCount }} 份文书（超过 50 份），将按阈值自动异步打包分片，完成后逐片下载。
        </p>
      </div>
      <div class="format-grid" role="group" aria-label="导出格式">
        <label v-for="format in availableFormats" :key="format" class="format-item">
          <input v-model="form.formats" type="checkbox" :value="format" :disabled="store.creating || store.polling" />
          <span class="format-code">{{ format }}</span>
          <span class="adm-muted">{{ EXPORT_FORMAT_LABELS[format] }}</span>
        </label>
      </div>
      <p class="adm-muted">
        XLSX 包含命题列表、标签明细、关系矩阵、关系列表；SVG/PNG/JPG 按固定图元（S/A/J/M/I）与嵌套关系节点绘制图示并支持布局坐标独立导出；导出只读、不加密不加水印，记录导出人、时间、范围、格式与指南版本，可重复导出。
      </p>
      <div class="adm-grid-2 options-grid">
        <label class="adm-field">
          <span>文件名（可选，缺省自动生成，重名自动加序号）</span>
          <input v-model="form.fileName" maxlength="200" :disabled="store.creating || store.polling" placeholder="例如 买卖合同纠纷一审判决书" />
        </label>
        <label class="adm-field" v-if="scope !== 'STAT'">
          <span>指南版本（可选，缺省取任务绑定版本）</span>
          <input v-model="form.guideVersion" maxlength="32" :disabled="store.creating || store.polling" placeholder="例如 GUIDE-2026.1" />
        </label>
      </div>
      <label v-if="scope !== 'STAT'" class="adm-inline check-line">
        <input v-model="form.includeRelationDiagram" type="checkbox" :disabled="store.creating || store.polling" />
        <span>生成关系图示（用于 SVG / PNG / JPG 与 ZIP 内图示）</span>
      </label>
      <p class="adm-muted">导出文件含案件信息，请按规范使用；系统全量留痕，下载必须登录并携带会话凭证，不提供匿名下载链接。</p>
      <p v-if="validationError || store.error" class="adm-error" role="alert">{{ validationError || store.error }}</p>
      <div class="adm-inline">
        <button type="button" class="adm-btn adm-btn--primary" :disabled="!canSubmit" @click="submit">
          {{ store.creating ? '提交中…' : store.polling ? '等待异步导出…' : '提交导出任务' }}
        </button>
        <button type="button" class="adm-btn" :disabled="store.creating || store.polling" @click="clearRecord">清除当前记录</button>
        <span class="adm-muted">导出范围：{{ EXPORT_SCOPE_LABELS[scope] }}（{{ scope }}）</span>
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
        {{ store.creating ? '正在提交导出任务…' : '提交后在此显示导出状态与下载入口（单文书通常即时 DONE；批量/统计报表可能异步分片）。' }}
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
          <dt>范围 / 对象</dt>
          <dd>
            {{ EXPORT_SCOPE_LABELS[store.current.scope ?? ''] ?? store.current.scope ?? scope }}
            <template v-if="store.current.taskId"> · 任务 #{{ store.current.taskId }}</template>
            <template v-if="store.current.docId"> · 文书 #{{ store.current.docId }}</template>
          </dd>
          <dt>文件名</dt><dd>{{ store.current.fileName || '由后端自动生成' }}</dd>
          <dt>格式</dt><dd>{{ store.current.formats && store.current.formats.length > 0 ? store.current.formats.join(' / ') : '—' }}</dd>
          <dt>导出时间</dt><dd>{{ formatDateTime(store.current.exportedAt) }}</dd>
          <dt>过期时间</dt><dd>{{ formatDateTime(store.current.expiresAt) }}</dd>
          <dt>文件大小</dt><dd>{{ formatFileSize(store.current.fileSize) }}</dd>
          <dt>SHA-256</dt><dd class="mono break">{{ store.current.sha256 || '—' }}</dd>
        </dl>
        <p v-if="store.current.status === 'FAILED'" class="adm-error" role="alert">
          导出失败：{{ store.current.failureReason || '未返回失败原因，请稍后重试或联系管理员' }}
        </p>
        <p v-if="store.polling" class="adm-muted">导出任务处理中，页面会自动轮询；可保留本页等待，或稍后用「刷新状态」查询。</p>
        <div v-if="store.current.status === 'DONE'" class="adm-inline download-row">
          <template v-if="downloadableParts.length > 1">
            <span class="adm-muted">导出文件较大，已拆分为 {{ downloadableParts.length }} 个分片，请逐片下载：</span>
            <ul class="parts-list">
              <li v-for="part in downloadableParts" :key="part.partNo" class="parts-item">
                <span class="mono">分片 #{{ part.partNo }}</span>
                <span>{{ part.fileName || '—' }}</span>
                <span class="adm-muted">{{ formatFileSize(part.fileSize) }}</span>
                <button type="button" class="adm-btn" :disabled="downloading" @click="handleDownloadPart(part)">
                  {{ downloading ? '下载中…' : '下载分片' }}
                </button>
              </li>
            </ul>
          </template>
          <button
            v-if="store.current.fileUrl"
            type="button"
            class="adm-btn adm-btn--primary"
            :disabled="downloading"
            @click="handleDownload"
          >
            {{ downloading ? '下载中…' : '下载导出文件' }}
          </button>
          <span v-else-if="downloadableParts.length > 0" class="adm-muted">请下载上方分片文件。</span>
          <span v-else class="adm-muted">导出已完成，但后端尚未返回下载地址（fileUrl）。</span>
        </div>
        <p v-if="downloadError" class="adm-error" role="alert">{{ downloadError }}</p>
      </template>
    </section>
  </AdminShell>
</template>

<style scoped>
.scope-tabs { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); }
.task-meta { margin-top: var(--space-3); }
.doc-meta { margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--border-subtle); }
.summary-box { padding: var(--space-3); margin-bottom: var(--space-3); border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); background: var(--surface-glass-strong); }
.stat-options { margin-bottom: var(--space-2); }
.format-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: var(--space-2); margin-bottom: var(--space-3); }
.format-item { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); background: var(--surface-glass-strong); font-size: var(--text-sm); cursor: pointer; }
.format-code { font-family: var(--font-mono); font-size: var(--text-xs); color: var(--brand-700); min-width: 42px; }
.options-grid { margin: var(--space-3) 0; }
.check-line { margin: var(--space-2) 0; font-size: var(--text-sm); }
.download-row { margin-top: var(--space-3); }
.parts-list { list-style: none; padding: 0; margin: 0; display: grid; gap: var(--space-2); width: 100%; }
.parts-item { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); padding: var(--space-2); border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); }
.mono { font-family: var(--font-mono); font-size: var(--text-xs); }
.break { word-break: break-all; }
</style>
