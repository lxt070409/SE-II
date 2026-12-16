<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/auth';
import {
  listExercises,
  getExercise,
  publishExercise,
  publishDraft,
  withdrawExercise,
  type ExerciseSummary,
  type FeedbackPolicy,
  type PublishExerciseRequest,
  type PublishResult,
  type PublishTarget,
} from '@/api/teach';

const auth = useAuthStore();
const router = useRouter();
const route = useRoute();

const isTeacher = computed(() => auth.activeRole === 'TEACHER');

const loading = ref(true);
const error = ref('');
const notice = ref('');
const exercises = ref<ExerciseSummary[]>([]);
const total = ref(0);
const page = ref(1);
const size = 20;

const STATUS_LABELS: Record<string, string> = {
  DRAFT: '未发布',
  PUBLISHED: '已发布',
  WITHDRAWN: '已撤回',
  CLOSED: '已结束',
};

function statusLabel(status: string): string {
  return STATUS_LABELS[status] ?? '未知';
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    const data = await listExercises(page.value, size);
    exercises.value = data.items;
    total.value = data.total;
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载失败';
  } finally {
    loading.value = false;
  }
}

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size)));

function goto(pageNo: number): void {
  if (pageNo < 1 || pageNo > totalPages.value || pageNo === page.value) return;
  page.value = pageNo;
  void load();
}

/* ------------------------- 教师端：发布练习 ------------------------- */

const showPublish = ref(false);
const publishing = ref(false);
const publishMode = ref<'create' | 'draft'>('create');
const draftExercise = ref<ExerciseSummary | null>(null);

const pubTitle = ref('');
const pubSampleVersionId = ref<number | ''>('');
const pubOpenAt = ref('');
const pubCloseAt = ref('');
const pubMaxAttempts = ref(1);
const pubFeedback = ref<FeedbackPolicy>('N1');
const pubTargetType = ref<'C' | 'S'>('C');
const pubClassId = ref<number | ''>('');
const pubStudentId = ref<number | ''>('');
const publishResult = ref<PublishResult | null>(null);

const FEEDBACK_OPTIONS: { value: FeedbackPolicy; label: string }[] = [
  { value: 'N1', label: 'N1 不开放 · 提交后' },
  { value: 'N2', label: 'N2 不开放 · 截止后' },
  { value: 'S1', label: 'S1 仅统计 · 提交后' },
  { value: 'S2', label: 'S2 仅统计 · 截止后' },
  { value: 'F1', label: 'F1 完整反馈 · 提交后' },
  { value: 'F2', label: 'F2 完整反馈 · 截止后' },
];

function openPublish(): void {
  publishMode.value = 'create';
  draftExercise.value = null;
  pubTitle.value = '';
  pubSampleVersionId.value = '';
  pubOpenAt.value = new Date().toISOString().slice(0, 16);
  pubCloseAt.value = new Date(Date.now() + 7 * 24 * 3600 * 1000).toISOString().slice(0, 16);
  pubMaxAttempts.value = 1;
  pubFeedback.value = 'N1';
  pubTargetType.value = 'C';
  pubClassId.value = '';
  pubStudentId.value = '';
  publishResult.value = null;
  showPublish.value = true;
}

function openDraftPublish(e: ExerciseSummary): void {
  if (e.status !== 'DRAFT') return;
  publishMode.value = 'draft';
  draftExercise.value = e;
  pubTargetType.value = 'C';
  pubClassId.value = '';
  pubStudentId.value = '';
  publishResult.value = null;
  showPublish.value = true;
}

function feedbackLabel(value: FeedbackPolicy | null): string {
  return FEEDBACK_OPTIONS.find((opt) => opt.value === value)?.label ?? '—';
}

function buildTarget(): PublishTarget | null {
  const target: PublishTarget =
    pubTargetType.value === 'C'
      ? { targetType: 'C', classId: Number(pubClassId.value) || undefined }
      : { targetType: 'S', studentId: Number(pubStudentId.value) || undefined };

  if (pubTargetType.value === 'C' && !target.classId) {
    error.value = '请填写班级 ID';
    return null;
  }
  if (pubTargetType.value === 'S' && !target.studentId) {
    error.value = '请填写学生 ID';
    return null;
  }
  return target;
}

function toOffsetDateTime(local: string): string {
  // <input type="datetime-local"> 给出 "YYYY-MM-DDTHH:mm"，补全为 ISO 偏移时间
  return new Date(local).toISOString();
}

async function doPublish(): Promise<void> {
  error.value = '';
  if (publishMode.value === 'draft') {
    if (!draftExercise.value) {
      error.value = '待发布的草稿不存在';
      return;
    }
    const target = buildTarget();
    if (!target) return;

    publishing.value = true;
    try {
      publishResult.value = await publishDraft(draftExercise.value.exerciseId, { targets: [target] });
      if (publishResult.value.failed.length === 0) {
        showPublish.value = false;
      }
      await load();
    } catch (e: unknown) {
      error.value = e instanceof Error ? e.message : '发布失败';
    } finally {
      publishing.value = false;
    }
    return;
  }

  if (!pubTitle.value.trim()) {
    error.value = '练习标题不能为空';
    return;
  }
  if (pubTitle.value.trim().length > 128) {
    error.value = '练习标题不能超过 128 个字';
    return;
  }
  if (pubSampleVersionId.value === '') {
    error.value = '请填写样例版本 ID';
    return;
  }

  const target = buildTarget();
  if (!target) return;

  const payload: PublishExerciseRequest = {
    sampleVersionId: Number(pubSampleVersionId.value),
    title: pubTitle.value.trim(),
    openAt: toOffsetDateTime(pubOpenAt.value),
    closeAt: toOffsetDateTime(pubCloseAt.value),
    maxAttempts: pubMaxAttempts.value,
    feedbackPolicy: pubFeedback.value,
    targets: [target],
  };

  publishing.value = true;
  try {
    publishResult.value = await publishExercise(payload);
    if (publishResult.value.failed.length === 0) {
      showPublish.value = false;
    }
    await load();
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '发布失败';
  } finally {
    publishing.value = false;
  }
}

async function doWithdraw(exerciseId: number): Promise<void> {
  error.value = '';
  try {
    await withdrawExercise(exerciseId);
    await load();
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '撤回失败';
  }
}

function openExercise(exerciseId: number): void {
  void router.push({ name: 'teach-exercise-detail', params: { exerciseId } });
}

async function openDraftFromQuery(): Promise<void> {
  const raw = route.query.exerciseId;
  const value = Array.isArray(raw) ? raw[0] : raw;
  if (!isTeacher.value || typeof value !== 'string' || !/^\d+$/.test(value)) return;
  const exerciseId = Number(value);
  notice.value = '';
  const existing = exercises.value.find((e) => e.exerciseId === exerciseId);
  if (existing) {
    if (existing.status === 'DRAFT') openDraftPublish(existing);
    else notice.value = `练习 #${exerciseId} 当前状态为「${statusLabel(existing.status)}」，仅草稿可发布。`;
    return;
  }
  try {
    const detail = await getExercise(exerciseId);
    if (detail.status === 'DRAFT') {
      openDraftPublish({
        exerciseId: detail.exerciseId,
        title: detail.title,
        openAt: detail.openAt,
        closeAt: detail.closeAt,
        maxAttempts: detail.maxAttempts,
        feedbackPolicy: detail.feedbackPolicy,
        status: detail.status,
      });
    } else {
      notice.value = `练习 #${exerciseId} 当前状态为「${statusLabel(detail.status)}」，仅草稿可发布。`;
    }
  } catch (e: unknown) {
    notice.value = e instanceof Error ? e.message : '未找到待发布的练习草稿';
  }
}

onMounted(async () => {
  await load();
  await openDraftFromQuery();
});
</script>

<template>
  <section>
    <div class="head">
      <div>
        <h1>{{ isTeacher ? '练习管理' : '我的练习' }}</h1>
        <p class="sub">{{ isTeacher ? '发布练习给班级与学生，支持撤回。' : '查看已发布的练习并作答。' }}</p>
      </div>
      <button v-if="isTeacher" class="primary" @click="openPublish">发布练习</button>
    </div>

    <p v-if="notice" class="hint">{{ notice }}</p>
    <p v-if="loading" class="hint">正在加载…</p>
    <p v-else-if="error" class="hint danger">{{ error }}</p>
    <p v-else-if="exercises.length === 0" class="hint">
      {{ isTeacher ? '还没有练习，点击「发布练习」开始。' : '当前没有可作答的练习。' }}
    </p>

    <table v-else class="table">
      <thead>
        <tr>
          <th>标题</th>
          <th>开放时间</th>
          <th>截止时间</th>
          <th>可重作</th>
          <th>状态</th>
          <th v-if="isTeacher">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="e in exercises" :key="e.exerciseId">
          <td class="strong link" @click="openExercise(e.exerciseId)">{{ e.title }}</td>
          <td class="mono">{{ e.openAt ? new Date(e.openAt).toLocaleString() : '—' }}</td>
          <td class="mono">{{ e.closeAt ? new Date(e.closeAt).toLocaleString() : '—' }}</td>
          <td class="mono">{{ e.maxAttempts }} 次</td>
          <td>
            <span class="badge" :class="{ live: e.status === 'PUBLISHED' }">{{ statusLabel(e.status) }}</span>
          </td>
          <td v-if="isTeacher">
            <button
              v-if="e.status === 'PUBLISHED'"
              class="ghost danger-text"
              @click="doWithdraw(e.exerciseId)"
            >
              撤回
            </button>
            <button v-else-if="e.status === 'DRAFT'" class="ghost" @click="openDraftPublish(e)">
              发布
            </button>
            <span v-else class="soft">—</span>
          </td>
        </tr>
      </tbody>
    </table>

    <div v-if="totalPages > 1" class="pager">
      <button :disabled="page <= 1" @click="goto(page - 1)">上一页</button>
      <span class="mono">{{ page }} / {{ totalPages }}</span>
      <button :disabled="page >= totalPages" @click="goto(page + 1)">下一页</button>
    </div>

    <!-- 发布练习 / 发布草稿弹层 -->
    <div v-if="showPublish" class="overlay" @click.self="showPublish = false">
      <div class="dialog">
        <h2>{{ publishMode === 'create' ? '发布练习' : '发布练习草稿' }}</h2>
        <p v-if="error" class="hint danger">{{ error }}</p>

        <template v-if="publishMode === 'create'">
        <div class="field">
          <label for="pubTitle">练习标题</label>
          <input id="pubTitle" v-model="pubTitle" class="input" maxlength="128" />
          <p class="field-hint">不超过 128 个字</p>
        </div>
        <div class="field">
          <label for="pubSampleVersionId">样例版本 ID</label>
          <input id="pubSampleVersionId" v-model.number="pubSampleVersionId" type="number" class="input" />
        </div>
        <div class="row">
          <div class="field">
            <label for="pubOpenAt">开放时间</label>
            <input id="pubOpenAt" v-model="pubOpenAt" type="datetime-local" class="input" />
          </div>
          <div class="field">
            <label for="pubCloseAt">截止时间</label>
            <input id="pubCloseAt" v-model="pubCloseAt" type="datetime-local" class="input" />
          </div>
        </div>
        <div class="row">
          <div class="field">
            <label for="pubMaxAttempts">可重作次数</label>
            <input id="pubMaxAttempts" v-model.number="pubMaxAttempts" type="number" min="1" class="input" />
          </div>
          <div class="field">
            <label for="pubFeedback">反馈策略</label>
            <select id="pubFeedback" v-model="pubFeedback" class="input">
              <option v-for="opt in FEEDBACK_OPTIONS" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </option>
            </select>
          </div>
        </div>
        </template>
        <template v-else-if="draftExercise">
          <div class="draft-summary">
            <p><span>练习标题</span><strong>{{ draftExercise.title }}</strong></p>
            <p><span>开放时间</span><span class="mono">{{ draftExercise.openAt ? new Date(draftExercise.openAt).toLocaleString() : '—' }}</span></p>
            <p><span>截止时间</span><span class="mono">{{ draftExercise.closeAt ? new Date(draftExercise.closeAt).toLocaleString() : '—' }}</span></p>
            <p><span>可重作</span><span class="mono">{{ draftExercise.maxAttempts }} 次</span></p>
            <p><span>反馈策略</span><span>{{ feedbackLabel(draftExercise.feedbackPolicy) }}</span></p>
          </div>
          <p class="field-hint">沿用草稿的样例版本、标题、时间窗、可重作次数与反馈策略，仅需选择本次发布对象。</p>
        </template>
        <div class="field">
          <label for="pubTargetType">发布对象</label>
          <select id="pubTargetType" v-model="pubTargetType" class="input">
            <option value="C">班级</option>
            <option value="S">单个学生</option>
          </select>
        </div>
        <div class="field">
          <label v-if="pubTargetType === 'C'" for="pubClassId">班级 ID</label>
          <label v-else for="pubStudentId">学生 ID</label>
          <input
            v-if="pubTargetType === 'C'"
            id="pubClassId"
            v-model.number="pubClassId"
            type="number"
            class="input"
          />
          <input
            v-else
            id="pubStudentId"
            v-model.number="pubStudentId"
            type="number"
            class="input"
          />
        </div>

        <div v-if="publishResult" class="publish-result">
          <p v-if="publishResult.succeeded.length" class="notice">
            已发布成功 {{ publishResult.succeeded.length }} 个对象。
          </p>
          <div v-if="publishResult.failed.length" class="failed-list">
            <p class="hint danger">部分对象发布失败（{{ publishResult.failed.length }}）：</p>
            <ul>
              <li v-for="item in publishResult.failed" :key="item.targetId">
                {{ item.targetType === 'C' ? `班级 #${item.classId ?? '—'}` : `学生 #${item.studentId ?? '—'}` }}：
                {{ item.failReason || '发布失败' }}
              </li>
            </ul>
          </div>
        </div>

        <div class="dialog-actions">
          <button class="ghost" @click="showPublish = false">取消</button>
          <button class="primary" :disabled="publishing" @click="doPublish">
            {{ publishing ? '发布中…' : publishMode === 'draft' ? '发布草稿' : '发布' }}
          </button>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
}

h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 28px;
  font-weight: 600;
}

.sub {
  margin: 6px 0 0;
  color: var(--ink-soft);
  font-size: 13.5px;
}

.primary {
  padding: 9px 16px;
  border: 1px solid var(--ink);
  border-radius: var(--radius-sm);
  background: var(--ink);
  color: var(--paper);
  font-size: 13px;
  cursor: pointer;
}

.primary:hover {
  background: var(--accent-ink);
  border-color: var(--accent-ink);
}

.primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.hint {
  margin: 28px 0;
  color: var(--ink-muted);
  font-size: 14px;
}

.hint.danger {
  color: var(--danger);
}

.table {
  width: 100%;
  border-collapse: collapse;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
}

.table th,
.table td {
  padding: 13px 16px;
  text-align: left;
  border-bottom: 1px solid var(--rule);
  font-size: 13.5px;
}

.table th {
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.1em;
  color: var(--ink-muted);
  background: rgba(216, 209, 194, 0.25);
}

.table tbody tr:last-child td {
  border-bottom: none;
}

.strong {
  font-weight: 600;
}

.link {
  color: var(--accent-ink);
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-soft);
}

.soft {
  color: var(--ink-muted);
}

.badge {
  padding: 2px 9px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  font-size: 11px;
  color: var(--ink-soft);
}

.badge.live {
  border-color: var(--success);
  color: var(--success);
}

.ghost {
  padding: 6px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-soft);
  font-size: 12.5px;
  cursor: pointer;
}

.ghost:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}

.field-hint {
  margin: 5px 0 0;
  font-size: 11.5px;
  color: var(--ink-muted);
}

.draft-summary {
  margin: 0 0 8px;
  padding: 12px 14px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
  font-size: 13px;
}

.draft-summary p {
  display: flex;
  gap: 10px;
  margin: 4px 0;
}

.draft-summary p > span:first-child {
  flex: 0 0 72px;
  color: var(--ink-muted);
}

.publish-result {
  margin-top: 12px;
  padding: 10px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
}

.failed-list ul {
  margin: 6px 0 0;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--danger);
}

.notice {
  margin: 0;
  color: var(--success);
  font-size: 13px;
}

.danger-text {
  color: var(--danger);
}

.pager {
  margin-top: 20px;
  display: flex;
  align-items: center;
  gap: 14px;
  justify-content: flex-end;
}

.pager button {
  padding: 6px 13px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-soft);
  cursor: pointer;
}

.pager button:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.overlay {
  position: fixed;
  inset: 0;
  background: rgba(31, 42, 46, 0.4);
  display: grid;
  place-items: center;
  z-index: 40;
}

.dialog {
  width: min(560px, calc(100vw - 40px));
  max-height: calc(100vh - 60px);
  overflow: auto;
  padding: 26px;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
}

.dialog h2 {
  margin: 0 0 18px;
  font-family: var(--font-serif);
  font-size: 20px;
  font-weight: 600;
}

.field {
  margin-bottom: 14px;
}

.field label {
  display: block;
  margin-bottom: 5px;
  font-size: 12.5px;
  color: var(--ink-soft);
}

.input {
  width: 100%;
  padding: 8px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
  color: var(--ink);
  font: inherit;
}

.row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 8px;
}
</style>
