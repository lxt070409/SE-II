<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { RouterLink, useRoute } from 'vue-router';
import AdminShell from './AdminShell.vue';
import {
  assignDocuments,
  confirmExtract,
  getExtract,
  getLabels,
  getTask,
  importDocumentFile,
  importDocumentText,
  listAssignments,
  listDocuments,
  listUsers,
  publishTask,
  setLabels,
  updateAssignment,
  updateTask,
  type AssignmentVO,
  type DocumentVO,
  type ExtractVO,
  type LabelItemVO,
  type TaskVO,
  type UserVO,
} from '@/api/admin';
import { Modal, useToast } from '@/components';
import { describeError, formatDateTime, TASK_STATUS_LABELS, taskStatusTone } from './format';

type TabKey = 'docs' | 'labels' | 'assign' | 'publish';

const route = useRoute();
const toast = useToast();
const taskId = Number(route.params.taskId);

const task = ref<TaskVO | null>(null);
const docs = ref<DocumentVO[]>([]);
const docTotal = ref(0);
const labels = ref<{ guideVersion: string; frozen: boolean; labels: LabelItemVO[] } | null>(null);
const assignments = ref<AssignmentVO[]>([]);
const annotatorUsers = ref<UserVO[]>([]);
const adjudicatorUsers = ref<UserVO[]>([]);
const activeTab = ref<TabKey>('docs');
const loading = ref(true);
const error = ref('');
const saving = ref(false);

const isDraft = computed(() => task.value?.status === 'DRAFT');
const tabs = computed(() => [
  { key: 'docs' as TabKey, label: '文书与提取确认' },
  { key: 'labels' as TabKey, label: '标签配置' },
  { key: 'assign' as TabKey, label: '人员分配' },
  { key: 'publish' as TabKey, label: isDraft.value ? '发布' : '任务状态' },
]);

// 基本信息编辑
const basic = reactive({ title: '', cause: '', description: '', startAt: '', endAt: '' });

function applyTask(t: TaskVO): void {
  task.value = t;
  basic.title = t.title;
  basic.cause = t.cause;
  basic.description = t.description ?? '';
  basic.startAt = t.startAt ? t.startAt.slice(0, 16) : '';
  basic.endAt = t.endAt ? t.endAt.slice(0, 16) : '';
}

async function saveBasic(): Promise<void> {
  if (saving.value) return;
  saving.value = true;
  error.value = '';
  try {
    const updated = await updateTask(taskId, {
      title: basic.title.trim(),
      cause: basic.cause.trim(),
      description: basic.description.trim(),
      startAt: basic.startAt || null,
      endAt: basic.endAt || null,
    });
    applyTask(updated);
    toast.success('基本信息已保存');
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    saving.value = false;
  }
}

// 文书导入
const importFileInput = ref<File | null>(null);
const fileMeta = reactive({ caseNo: '', cause: '', court: '', docVersion: 'V1' });
const showTextImport = ref(false);
const textImport = reactive({ text: '', caseNo: '', cause: '', court: '', docVersion: 'V1' });
const uploading = ref(false);

function onFileChange(event: Event): void {
  const input = event.target as HTMLInputElement;
  importFileInput.value = input.files && input.files.length > 0 ? input.files[0] : null;
}

async function submitFile(): Promise<void> {
  if (!importFileInput.value) {
    error.value = '请先选择 .pdf / .docx / .txt 文件';
    return;
  }
  uploading.value = true;
  error.value = '';
  try {
    const doc = await importDocumentFile(taskId, importFileInput.value, { ...fileMeta });
    if (doc.extractStatus === 'FAILED') {
      toast.warning(`文书已保存，但解析失败：${doc.extractMessage ?? '请手动提取'}；可在列表中手动确认提取范围`);
    } else {
      toast.success('文书已导入并完成候选范围识别，请确认提取范围');
    }
    importFileInput.value = null;
    fileMeta.caseNo = '';
    fileMeta.cause = '';
    fileMeta.court = '';
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    uploading.value = false;
  }
}

async function submitText(): Promise<void> {
  if (!textImport.text.trim()) {
    error.value = '请粘贴文书正文';
    return;
  }
  uploading.value = true;
  error.value = '';
  try {
    await importDocumentText(taskId, { ...textImport });
    toast.success('纯文本文书已导入，请确认提取范围');
    textImport.text = '';
    textImport.caseNo = '';
    textImport.cause = '';
    textImport.court = '';
    showTextImport.value = false;
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    uploading.value = false;
  }
}

// 提取确认
const extract = ref<ExtractVO | null>(null);
const extractDocId = ref<number | null>(null);
const extractText = ref('');
const extractStart = ref(0);
const extractEnd = ref(0);
const extractNote = ref('');
const extractBusy = ref(false);

const selectedText = computed(() => {
  const text = extractText.value;
  const start = Math.max(0, extractStart.value || 0);
  const end = Math.min(text.length, extractEnd.value || 0);
  return start < end ? text.slice(start, end) : '';
});

async function openExtract(doc: DocumentVO): Promise<void> {
  extractBusy.value = true;
  error.value = '';
  try {
    const data = await getExtract(taskId, doc.docId);
    extract.value = data;
    extractDocId.value = doc.docId;
    extractText.value = data.text;
    extractStart.value = data.charStart ?? 0;
    extractEnd.value = data.charEnd ?? data.text.length;
    extractNote.value = '';
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    extractBusy.value = false;
  }
}

function closeExtract(): void {
  extract.value = null;
  extractDocId.value = null;
}

async function submitExtract(): Promise<void> {
  if (extractDocId.value === null) return;
  if (extractStart.value < 0 || extractEnd.value <= extractStart.value || extractEnd.value > extractText.value.length) {
    error.value = `提取范围须满足 0 ≤ 起始 < 结束 ≤ 正文长度（当前正文 ${extractText.value.length} 字符）`;
    return;
  }
  extractBusy.value = true;
  error.value = '';
  try {
    await confirmExtract(taskId, extractDocId.value, {
      charStart: extractStart.value,
      charEnd: extractEnd.value,
      text: extractText.value,
      note: extractNote.value.trim() || undefined,
    });
    toast.success('提取范围已确认，源文件保持不变');
    closeExtract();
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    extractBusy.value = false;
  }
}

// 标签配置
const labelGuideVersion = ref('');
const labelDraft = ref<LabelItemVO[]>([]);
const labelFrozen = computed(() => labels.value?.frozen || !isDraft.value);
const parentOptions = computed(() =>
  labelDraft.value.filter((l) => l.level === 1 && l.category === 'PROPOSITION' && l.code).map((l) => l.code),
);

function onLabelLevelChange(row: LabelItemVO): void {
  if (row.level === 1) {
    row.parentCode = null;
  } else {
    row.category = 'PROPOSITION';
    if (!row.parentCode) row.parentCode = parentOptions.value[0] ?? null;
  }
}

function addLabelRow(): void {
  labelDraft.value.push({
    code: '',
    displayName: '',
    level: 1,
    parentCode: null,
    category: 'PROPOSITION',
    sortNo: (labelDraft.value.length + 1) * 10,
  });
}

function removeLabelRow(index: number): void {
  labelDraft.value.splice(index, 1);
}

async function saveLabels(): Promise<void> {
  saving.value = true;
  error.value = '';
  try {
    const data = await setLabels(taskId, {
      guideVersion: labelGuideVersion.value.trim(),
      labels: labelDraft.value.map((l) => ({
        code: l.code.trim(),
        displayName: l.displayName.trim(),
        level: l.level,
        parentCode: l.level === 2 ? l.parentCode : null,
        category: l.category,
        sortNo: l.sortNo,
      })),
    });
    labels.value = { guideVersion: data.guideVersion, frozen: data.frozen, labels: data.labels };
    labelGuideVersion.value = data.guideVersion;
    labelDraft.value = data.labels.map((l) => ({ ...l }));
    toast.success('标签配置已保存');
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    saving.value = false;
  }
}

// 人员分配
const assignmentDraft = reactive<Record<number, { annotatorIds: number[]; adjudicatorId: number }>>({});
const reassignTarget = reactive<Record<number, number>>({});
const confirmedDocs = computed(() => docs.value.filter((d) => d.extractStatus === 'CONFIRMED'));

function initDraft(): void {
  for (const key of Object.keys(assignmentDraft)) {
    delete assignmentDraft[Number(key)];
  }
  for (const doc of docs.value) {
    if (doc.extractStatus !== 'CONFIRMED') continue;
    const active = assignments.value.filter((a) => a.docId === doc.docId);
    assignmentDraft[doc.docId] = {
      annotatorIds: active.filter((a) => a.assignmentRole === 'ANNOTATOR').map((a) => a.assigneeId),
      adjudicatorId: active.find((a) => a.assignmentRole === 'ADJUDICATOR')?.assigneeId ?? 0,
    };
  }
  for (const key of Object.keys(reassignTarget)) {
    delete reassignTarget[Number(key)];
  }
  for (const a of assignments.value) {
    reassignTarget[a.assignmentId] = a.assigneeId;
  }
}

function toggleAnnotator(docId: number, userId: number, event: Event): void {
  const checked = (event.target as HTMLInputElement).checked;
  const draft = assignmentDraft[docId];
  if (!draft) return;
  if (checked) {
    if (!draft.annotatorIds.includes(userId)) draft.annotatorIds.push(userId);
  } else {
    draft.annotatorIds = draft.annotatorIds.filter((id) => id !== userId);
  }
}

async function saveAssignment(doc: DocumentVO): Promise<void> {
  const draft = assignmentDraft[doc.docId];
  if (!draft) return;
  if (draft.annotatorIds.length < 2 || draft.annotatorIds.length > 5) {
    error.value = `文书 #${doc.docId} 须选择 2～5 名标注员`;
    return;
  }
  if (!draft.adjudicatorId) {
    error.value = `文书 #${doc.docId} 须指定一名裁定责任人`;
    return;
  }
  if (draft.annotatorIds.includes(draft.adjudicatorId)) {
    error.value = '裁定责任人不得同时担任同一文书的标注员';
    return;
  }
  saving.value = true;
  error.value = '';
  try {
    const result = await assignDocuments(taskId, [{
      docId: doc.docId,
      annotatorIds: [...draft.annotatorIds],
      adjudicatorId: draft.adjudicatorId,
    }]);
    toast.success(`文书 #${doc.docId} 分配已保存（新增 ${result.createdCount} 项）`);
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    saving.value = false;
  }
}

function candidatesFor(role: string): UserVO[] {
  return role === 'ANNOTATOR' ? annotatorUsers.value : adjudicatorUsers.value;
}

async function applyReassign(a: AssignmentVO): Promise<void> {
  const target = reassignTarget[a.assignmentId];
  if (!target || target === a.assigneeId) {
    toast.info('请选择另一位被分配人');
    return;
  }
  saving.value = true;
  error.value = '';
  try {
    await updateAssignment(taskId, a.assignmentId, { assigneeId: target, assignmentRole: a.assignmentRole });
    toast.success('分配已更新');
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    saving.value = false;
  }
}

// 发布
const publishModalOpen = ref(false);
const publishing = ref(false);
const publishIssues = computed<string[]>(() => {
  const issues: string[] = [];
  if (!task.value || task.value.status !== 'DRAFT') return issues;
  if (docs.value.length === 0) {
    issues.push('至少导入一份文书');
  }
  const pending = docs.value.filter((d) => d.extractStatus !== 'CONFIRMED');
  if (pending.length > 0) {
    issues.push(`还有 ${pending.length} 份文书未确认提取范围`);
  }
  if (!labels.value || labels.value.labels.length === 0) {
    issues.push('至少配置一条标签');
  }
  for (const doc of confirmedDocs.value) {
    const active = assignments.value.filter((a) => a.docId === doc.docId);
    const ann = new Set(active.filter((a) => a.assignmentRole === 'ANNOTATOR').map((a) => a.assigneeId));
    const adj = active.filter((a) => a.assignmentRole === 'ADJUDICATOR').map((a) => a.assigneeId);
    if (ann.size < 2 || ann.size > 5 || adj.length !== 1 || (adj[0] !== undefined && ann.has(adj[0]))) {
      issues.push(`文书 #${doc.docId}（${doc.caseNo}）须分配 2～5 名标注员和 1 名独立裁定责任人`);
    }
  }
  return issues;
});
const publishReady = computed(() => task.value?.status === 'DRAFT' && publishIssues.value.length === 0);

async function confirmPublish(): Promise<void> {
  if (publishing.value) return;
  publishing.value = true;
  error.value = '';
  try {
    const published = await publishTask(taskId);
    applyTask(published);
    toast.success(`任务已发布，任务号 ${published.taskNo ?? ''}，标签配置已冻结`);
    publishModalOpen.value = false;
    activeTab.value = 'publish';
    await reloadAll();
  } catch (err: unknown) {
    error.value = describeError(err);
    publishModalOpen.value = false;
  } finally {
    publishing.value = false;
  }
}

async function reloadAll(): Promise<void> {
  try {
    const [t, lc, docPage, assignmentData] = await Promise.all([
      getTask(taskId),
      getLabels(taskId),
      listDocuments(taskId, { page: 1, size: 100 }),
      listAssignments(taskId),
    ]);
    applyTask(t);
    labels.value = { guideVersion: lc.guideVersion, frozen: lc.frozen, labels: lc.labels };
    labelGuideVersion.value = lc.guideVersion;
    labelDraft.value = lc.labels.map((l) => ({ ...l }));
    docs.value = docPage.items;
    docTotal.value = docPage.total;
    assignments.value = assignmentData.items;
    initDraft();
  } catch (err: unknown) {
    error.value = describeError(err);
  }
}

onMounted(async () => {
  loading.value = true;
  try {
    await reloadAll();
    const [ann, adj] = await Promise.all([
      listUsers({ roleCode: 'ANNOTATOR', status: 'ACTIVE', page: 1, size: 100 }),
      listUsers({ roleCode: 'ADJUDICATOR', status: 'ACTIVE', page: 1, size: 100 }),
    ]);
    annotatorUsers.value = ann.items;
    adjudicatorUsers.value = adj.items;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loading.value = false;
  }
});
</script>

<template>
  <AdminShell :title="task ? task.title : '任务详情'" :subtitle="task ? `任务号：${task.taskNo ?? '草稿（未占号）'} · 案由：${task.cause}` : '加载中…'">
    <template #actions>
      <span v-if="task" class="adm-badge" :class="taskStatusTone(task.status)">{{ TASK_STATUS_LABELS[task.status] }}</span>
      <template v-if="task?.status === 'FROZEN'">
        <RouterLink class="adm-btn" :to="{ path: '/admin/exports', query: { taskId } }">导出成果</RouterLink>
        <RouterLink class="adm-btn" :to="{ path: '/admin/statistics', query: { taskId } }">查看统计</RouterLink>
      </template>
      <RouterLink class="adm-btn" to="/admin/tasks">返回列表</RouterLink>
    </template>

    <p v-if="error" class="adm-error" role="alert">{{ error }}</p>
    <div v-if="loading" class="adm-card adm-empty">正在加载任务配置…</div>

    <template v-else-if="task">
      <section class="adm-card">
        <div class="adm-card-head">
          <h2 class="adm-card-title">基本信息</h2>
          <span v-if="isDraft" class="adm-badge adm-badge--warn">草稿可编辑</span>
          <span v-else class="adm-badge adm-badge--muted">已发布 · 只读</span>
        </div>
        <form v-if="isDraft" class="adm-stack" @submit.prevent="saveBasic">
          <div class="adm-grid-2">
            <label class="adm-field"><span>任务标题 *</span><input v-model="basic.title" required maxlength="200" /></label>
            <label class="adm-field"><span>案由 *</span><input v-model="basic.cause" required maxlength="200" /></label>
            <label class="adm-field"><span>指南版本（发布前在标签页修改）</span><input :value="task.guideVersion" disabled /></label>
            <label class="adm-field"><span>计划开始时间</span><input v-model="basic.startAt" type="datetime-local" /></label>
            <label class="adm-field"><span>计划截止时间</span><input v-model="basic.endAt" type="datetime-local" /></label>
          </div>
          <label class="adm-field"><span>任务说明</span><textarea v-model="basic.description" maxlength="2000" /></label>
          <div class="adm-inline">
            <button type="submit" class="adm-btn adm-btn--primary" :disabled="saving">保存基本信息</button>
            <span class="adm-muted">创建时间：{{ formatDateTime(task.createdAt) }}</span>
          </div>
        </form>
        <dl v-else class="adm-kv">
          <dt>任务标题</dt><dd>{{ task.title }}</dd>
          <dt>任务号</dt><dd>{{ task.taskNo }}</dd>
          <dt>案由</dt><dd>{{ task.cause }}</dd>
          <dt>指南版本</dt><dd>{{ task.guideVersion }}</dd>
          <dt>发布时间</dt><dd>{{ formatDateTime(task.publishedAt) }}</dd>
          <dt>计划时间</dt><dd>{{ formatDateTime(task.startAt) }} ～ {{ formatDateTime(task.endAt) }}</dd>
          <dt>任务说明</dt><dd>{{ task.description || '—' }}</dd>
        </dl>
      </section>

      <nav class="adm-tabs" aria-label="任务配置步骤">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          type="button"
          class="adm-tab"
          :class="{ 'adm-tab--active': activeTab === tab.key }"
          @click="activeTab = tab.key"
        >
          {{ tab.label }}
        </button>
      </nav>

      <!-- 文书与提取确认 -->
      <div v-if="activeTab === 'docs'" class="adm-stack">
        <section v-if="isDraft" class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">导入文书（UC-02）</h2>
            <button type="button" class="adm-btn" @click="showTextImport = !showTextImport">
              {{ showTextImport ? '收起纯文本导入' : '纯文本粘贴导入' }}
            </button>
          </div>
          <form class="adm-stack" @submit.prevent="submitFile">
            <div class="adm-grid-2">
              <label class="adm-field"><span>文书文件（PDF / DOCX / TXT，≤20MB）</span><input type="file" accept=".pdf,.docx,.txt" @change="onFileChange" /></label>
              <label class="adm-field"><span>案号（默认取文件名）</span><input v-model="fileMeta.caseNo" maxlength="100" /></label>
              <label class="adm-field"><span>案由（默认同任务案由）</span><input v-model="fileMeta.cause" maxlength="200" /></label>
              <label class="adm-field"><span>法院</span><input v-model="fileMeta.court" maxlength="200" /></label>
              <label class="adm-field"><span>文书版本</span><input v-model="fileMeta.docVersion" maxlength="50" /></label>
            </div>
            <div class="adm-inline">
              <button type="submit" class="adm-btn adm-btn--primary" :disabled="uploading">{{ uploading ? '正在上传解析…' : '上传并解析' }}</button>
              <span class="adm-muted">导入不改源文件、不切句；解析后需人工确认标注文本范围。</span>
            </div>
          </form>
          <form v-if="showTextImport" class="adm-stack text-import" @submit.prevent="submitText">
            <label class="adm-field"><span>文书正文 *</span><textarea v-model="textImport.text" class="adm-textarea-full" placeholder="粘贴裁判文书全文，系统将定位「本院认为」后的候选范围" /></label>
            <div class="adm-grid-2">
              <label class="adm-field"><span>案号（默认自动生成）</span><input v-model="textImport.caseNo" maxlength="100" /></label>
              <label class="adm-field"><span>案由</span><input v-model="textImport.cause" maxlength="200" /></label>
              <label class="adm-field"><span>法院</span><input v-model="textImport.court" maxlength="200" /></label>
              <label class="adm-field"><span>文书版本</span><input v-model="textImport.docVersion" maxlength="50" /></label>
            </div>
            <div class="adm-inline">
              <button type="submit" class="adm-btn adm-btn--primary" :disabled="uploading">保存纯文本文书</button>
            </div>
          </form>
        </section>

        <section class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">文书列表（{{ docTotal }}）</h2>
            <span class="adm-muted">确认前不进入分配与标注</span>
          </div>
          <div class="adm-table-wrap">
            <table class="adm-table">
              <thead>
                <tr>
                  <th>ID</th><th>案号</th><th>案由</th><th>法院</th><th>版本</th><th>来源</th><th>提取状态</th><th>范围</th><th>说明</th><th>操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="doc in docs" :key="doc.docId">
                  <td>{{ doc.docId }}</td>
                  <td>{{ doc.caseNo }}</td>
                  <td>{{ doc.cause || '—' }}</td>
                  <td>{{ doc.court || '—' }}</td>
                  <td>{{ doc.docVersion }}</td>
                  <td>{{ doc.sourceFormat }}</td>
                  <td>
                    <span class="adm-badge" :class="doc.extractStatus === 'CONFIRMED' ? 'adm-badge--ok' : doc.extractStatus === 'FAILED' ? 'adm-badge--danger' : 'adm-badge--warn'">
                      {{ doc.extractStatus }}
                    </span>
                  </td>
                  <td class="mono">{{ doc.charStart ?? '—' }}..{{ doc.charEnd ?? '—' }}</td>
                  <td class="msg">{{ doc.extractMessage || '—' }}</td>
                  <td>
                    <button type="button" class="adm-btn" :disabled="extractBusy" @click="openExtract(doc)">
                      {{ doc.extractStatus === 'CONFIRMED' ? (isDraft ? '查看/调整' : '查看提取') : (isDraft ? '确认提取范围' : '查看') }}
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
            <div v-if="docs.length === 0" class="adm-empty">尚未导入文书。</div>
          </div>
        </section>

        <section v-if="extract && extractDocId !== null" class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">提取范围确认 · 文书 #{{ extractDocId }}</h2>
            <button type="button" class="adm-btn" @click="closeExtract">关闭</button>
          </div>
          <div v-if="extract.candidates.length > 0" class="candidate-list">
            <span class="adm-muted">候选范围（点击套用）：</span>
            <button
              v-for="(c, idx) in extract.candidates"
              :key="idx"
              type="button"
              class="adm-btn"
              @click="extractStart = c.charStart; extractEnd = c.charEnd"
            >
              {{ c.reason }} · [{{ c.charStart }}, {{ c.charEnd }}) · 置信度 {{ (c.confidence * 100).toFixed(0) }}%
            </button>
          </div>
          <label class="adm-field">
            <span>文书正文（可人工校正全文；只改副本，不改源文件）</span>
            <textarea v-model="extractText" class="adm-textarea-full" :disabled="!isDraft" />
          </label>
          <div class="adm-grid-2 range-row">
            <label class="adm-field"><span>起始偏移 charStart（0 基）</span><input v-model.number="extractStart" type="number" min="0" :disabled="!isDraft" /></label>
            <label class="adm-field"><span>结束偏移 charEnd（左闭右开）</span><input v-model.number="extractEnd" type="number" min="1" :disabled="!isDraft" /></label>
            <label class="adm-field"><span>备注</span><input v-model="extractNote" maxlength="500" :disabled="!isDraft" /></label>
          </div>
          <p class="adm-muted">正文共 {{ extractText.length }} 字符；当前范围将标注 {{ selectedText.length }} 字符。</p>
          <div class="range-preview">{{ selectedText || '（当前范围为空，请调整起止偏移）' }}</div>
          <p class="adm-muted fingerprint">文本指纹：{{ extract.textFingerprint }}</p>
          <div v-if="isDraft" class="adm-inline">
            <button type="button" class="adm-btn adm-btn--primary" :disabled="extractBusy" @click="submitExtract">
              {{ extractBusy ? '保存中…' : '确认提取范围' }}
            </button>
          </div>
        </section>
      </div>

      <!-- 标签配置 -->
      <div v-if="activeTab === 'labels'" class="adm-stack">
        <section class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">标签配置（UC-03）</h2>
            <span class="adm-badge" :class="labelFrozen ? 'adm-badge--muted' : 'adm-badge--warn'">{{ labelFrozen ? '已冻结（只读）' : '草稿可编辑' }}</span>
          </div>
          <div class="adm-grid-2">
            <label class="adm-field">
              <span>指南版本 *</span>
              <input v-model="labelGuideVersion" maxlength="32" :disabled="labelFrozen" />
            </label>
          </div>
          <p class="adm-muted">
            规则：一级论证要素仅 SF/GF/SM/GM；二级仅允许 GM 下 GM-L/GM-I/GM-U/GM-M/GM-O、SM 下 SM-C；存在 GM 时必须至少一个 GM 二级；非命题 6 类 IS/AS/SS/JG/JD/Non-O 仅作一级且不可作关系端点。
          </p>
          <div class="adm-table-wrap">
            <table class="adm-table">
              <thead>
                <tr><th>代码</th><th>显示名</th><th>级别</th><th>父级代码</th><th>类别</th><th>排序</th><th v-if="!labelFrozen">操作</th></tr>
              </thead>
              <tbody>
                <tr v-for="(row, idx) in labelDraft" :key="idx">
                  <td><input v-model="row.code" class="adm-input cell-input" :disabled="labelFrozen" maxlength="32" /></td>
                  <td><input v-model="row.displayName" class="adm-input cell-input" :disabled="labelFrozen" maxlength="64" /></td>
                  <td>
                    <select v-model.number="row.level" class="adm-input cell-input" :disabled="labelFrozen" @change="onLabelLevelChange(row)">
                      <option :value="1">一级</option><option :value="2">二级</option>
                    </select>
                  </td>
                  <td>
                    <select v-model="row.parentCode" class="adm-input cell-input" :disabled="labelFrozen || row.level !== 2">
                      <option :value="null">—</option>
                      <option v-for="code in parentOptions" :key="code" :value="code">{{ code }}</option>
                    </select>
                  </td>
                  <td>
                    <select v-model="row.category" class="adm-input cell-input" :disabled="labelFrozen || row.level === 2">
                      <option value="PROPOSITION">论证要素 PROPOSITION</option>
                      <option value="NON_PROPOSITION">非命题 NON_PROPOSITION</option>
                    </select>
                  </td>
                  <td><input v-model.number="row.sortNo" type="number" class="adm-input cell-input sort-input" :disabled="labelFrozen" /></td>
                  <td v-if="!labelFrozen"><button type="button" class="adm-btn adm-btn--danger" @click="removeLabelRow(idx)">删除</button></td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-if="!labelFrozen" class="adm-inline label-actions">
            <button type="button" class="adm-btn" @click="addLabelRow">新增标签</button>
            <button type="button" class="adm-btn adm-btn--primary" :disabled="saving" @click="saveLabels">{{ saving ? '保存中…' : '保存标签配置' }}</button>
            <RouterLink class="adm-btn" to="/admin/tasks">返回</RouterLink>
          </div>
        </section>
      </div>

      <!-- 人员分配 -->
      <div v-if="activeTab === 'assign'" class="adm-stack">
        <section class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">按文书分配（UC-04）</h2>
            <span class="adm-muted">每份文书 2～5 名标注员 + 1 名独立裁定责任人；仅草稿任务可调整</span>
          </div>
          <p v-if="confirmedDocs.length === 0" class="adm-empty">没有已确认提取范围的文书，请先在「文书与提取确认」中确认。</p>
          <div v-for="doc in confirmedDocs" :key="doc.docId" class="assign-doc">
            <div class="adm-card-head">
              <h3 class="adm-card-title">文书 #{{ doc.docId }} · {{ doc.caseNo }}（{{ doc.docVersion }}）</h3>
              <span class="adm-badge" :class="assignmentDraft[doc.docId]?.annotatorIds.length >= 2 && assignmentDraft[doc.docId]?.adjudicatorId ? 'adm-badge--ok' : 'adm-badge--warn'">
                {{ assignmentDraft[doc.docId]?.annotatorIds.length ?? 0 }} 标注员 / {{ assignmentDraft[doc.docId]?.adjudicatorId ? 1 : 0 }} 裁定人
              </span>
            </div>
            <div v-if="assignmentDraft[doc.docId]" class="assign-grid">
              <fieldset class="assign-fieldset">
                <legend>标注员（2～5 名）</legend>
                <label v-for="user in annotatorUsers" :key="user.userId" class="check-item">
                  <input
                    type="checkbox"
                    :checked="assignmentDraft[doc.docId].annotatorIds.includes(user.userId)"
                    :disabled="!isDraft"
                    @change="toggleAnnotator(doc.docId, user.userId, $event)"
                  />
                  <span>{{ user.displayName }}（{{ user.loginName }}）</span>
                </label>
                <p v-if="annotatorUsers.length === 0" class="adm-muted">暂无可用标注员，请先在用户管理中创建。</p>
              </fieldset>
              <fieldset class="assign-fieldset">
                <legend>裁定责任人（唯一）</legend>
                <label class="adm-field">
                  <span>选择裁定者</span>
                  <select v-model.number="assignmentDraft[doc.docId].adjudicatorId" :disabled="!isDraft">
                    <option :value="0">请选择</option>
                    <option v-for="user in adjudicatorUsers" :key="user.userId" :value="user.userId">{{ user.displayName }}（{{ user.loginName }}）</option>
                  </select>
                </label>
                <p class="adm-muted">裁定责任人不得同时是该文书的标注员。</p>
              </fieldset>
            </div>
            <div v-if="isDraft" class="adm-inline">
              <button type="button" class="adm-btn adm-btn--primary" :disabled="saving" @click="saveAssignment(doc)">保存该文书分配</button>
            </div>
          </div>
        </section>

        <section class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">当前生效分配（{{ assignments.length }}）</h2>
            <span class="adm-muted">单条调整被分配人</span>
          </div>
          <div class="adm-table-wrap">
            <table class="adm-table">
              <thead>
                <tr><th>文书 ID</th><th>被分配人</th><th>角色</th><th>分配时间</th><th v-if="isDraft">调整</th></tr>
              </thead>
              <tbody>
                <tr v-for="a in assignments" :key="a.assignmentId">
                  <td>#{{ a.docId }}</td>
                  <td>{{ a.assigneeName }}（ID {{ a.assigneeId }}）</td>
                  <td><span class="adm-badge">{{ a.assignmentRole === 'ANNOTATOR' ? '标注员' : '裁定责任人' }}</span></td>
                  <td>{{ formatDateTime(a.assignedAt) }}</td>
                  <td v-if="isDraft">
                    <div class="adm-inline">
                      <select v-model.number="reassignTarget[a.assignmentId]" class="adm-input">
                        <option v-for="user in candidatesFor(a.assignmentRole)" :key="user.userId" :value="user.userId">
                          {{ user.displayName }}
                        </option>
                      </select>
                      <button type="button" class="adm-btn" :disabled="saving" @click="applyReassign(a)">替换</button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
            <div v-if="assignments.length === 0" class="adm-empty">尚未分配任何人员。</div>
          </div>
        </section>
      </div>

      <!-- 发布 -->
      <div v-if="activeTab === 'publish'" class="adm-stack">
        <section class="adm-card">
          <div class="adm-card-head">
            <h2 class="adm-card-title">{{ isDraft ? '发布任务（UC-01 / UC-04）' : '任务已发布' }}</h2>
            <span v-if="task.status !== 'DRAFT'" class="adm-badge adm-badge--ok">{{ TASK_STATUS_LABELS[task.status] }} · {{ task.taskNo }}</span>
          </div>
          <dl class="adm-kv">
            <dt>文书</dt><dd>{{ task.confirmedDocumentCount }} / {{ task.documentCount }} 份已确认</dd>
            <dt>标签配置</dt><dd>{{ labels?.labels.length ?? 0 }} 条 · 指南版本 {{ labels?.guideVersion ?? task.guideVersion }}</dd>
            <dt>标注员数</dt><dd>{{ task.annotatorCount }}</dd>
            <dt>生效分配</dt><dd>{{ assignments.length }} 条</dd>
          </dl>
          <template v-if="isDraft">
            <div v-if="publishReady" class="ready-box">四类配置齐备，可以发布。发布后生成任务号 TASK-YYYYMMDD-nn，标签配置随任务冻结，文书与人员分配不可再改。</div>
            <div v-else class="issues-box">
              <p>发布前仍需完成：</p>
              <ul><li v-for="issue in publishIssues" :key="issue">{{ issue }}</li></ul>
            </div>
            <div class="adm-inline">
              <button type="button" class="adm-btn adm-btn--primary" :disabled="!publishReady" @click="publishModalOpen = true">发布任务</button>
            </div>
          </template>
          <div v-else class="ready-box">任务已发布，配置已冻结；标注工作台可开始切分与标注。</div>
        </section>
      </div>
    </template>

    <Modal
      v-model="publishModalOpen"
      title="确认发布任务？"
      description="发布后将生成正式任务号并冻结标签配置、文书与人员分配，冻结后不可回退。"
      confirm-text="确认发布"
      :loading="publishing"
      @confirm="confirmPublish"
    />
  </AdminShell>
</template>

<style scoped>
.text-import { margin-top: var(--space-4); padding-top: var(--space-4); border-top: 1px solid var(--border-subtle); }
.msg { max-width: 220px; color: var(--text-muted); font-size: var(--text-xs); }
.candidate-list { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; margin-bottom: var(--space-3); }
.range-row { margin-top: var(--space-3); }
.range-preview { margin-top: var(--space-2); padding: var(--space-3); max-height: 180px; overflow: auto; border: 1px solid var(--border-glass); border-radius: var(--radius-sm); background: var(--surface-glass-strong); font-family: var(--font-serif); line-height: 1.8; white-space: pre-wrap; }
.fingerprint { font-family: var(--font-mono); font-size: 11px; word-break: break-all; }
.cell-input { width: 100%; min-width: 90px; }
.sort-input { min-width: 60px; width: 70px; }
.label-actions { margin-top: var(--space-3); }
.assign-doc { padding: var(--space-4); border: 1px solid var(--border-glass); border-radius: var(--radius-md); background: var(--surface-glass-strong); margin-bottom: var(--space-4); }
.assign-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: var(--space-4); margin-bottom: var(--space-3); }
.assign-fieldset { border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); padding: var(--space-3); display: grid; gap: 6px; align-content: start; }
.assign-fieldset legend { padding: 0 6px; font-size: var(--text-xs); color: var(--text-secondary); }
.check-item { display: flex; align-items: center; gap: 6px; font-size: var(--text-sm); }
.ready-box { margin: var(--space-3) 0; padding: var(--space-3); border: 1px solid var(--semantic-success-border); border-radius: var(--radius-sm); background: var(--semantic-success-bg); color: var(--semantic-success); font-size: var(--text-sm); }
.issues-box { margin: var(--space-3) 0; padding: var(--space-3); border: 1px solid var(--semantic-warning-border); border-radius: var(--radius-sm); background: var(--semantic-warning-bg); color: var(--semantic-warning); font-size: var(--text-sm); }
.issues-box p { margin: 0 0 6px; font-weight: 600; }
.issues-box ul { margin: 0; padding-left: 18px; }
@media (max-width: 768px) { .adm-grid-2 { grid-template-columns: 1fr; } }
</style>
