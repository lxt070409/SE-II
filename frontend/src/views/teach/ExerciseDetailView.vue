<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/auth';
import {
  getExercise,
  saveAnswer,
  submitAnswer,
  getComparison,
  type ExerciseDetail,
  type AnswerItem,
  type ComparisonDetail,
  type CountEntry,
} from '@/api/teach';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const isTeacher = computed(() => auth.activeRole === 'TEACHER');

const exerciseId = Number(route.params.exerciseId);

const loading = ref(true);
const error = ref('');
const detail = ref<ExerciseDetail | null>(null);

/* ------------------------------ 作答态 ------------------------------ */

interface EditableAnswer {
  itemType: 'P' | 'R';
  seqNo: number;
  charStart: string;
  charEnd: string;
  labelL1: string;
  labelL2: string;
  relType: string;
  fromSeq: string;
  toSeq: string;
}

const answers = ref<EditableAnswer[]>([]);
const saving = ref(false);
const submitting = ref(false);
const notice = ref('');

function nextSeqFor(type: 'P' | 'R'): number {
  const sameType = answers.value.filter((it) => it.itemType === type);
  return sameType.reduce((max, it) => Math.max(max, it.seqNo), 0) + 1;
}

function addAnswer(type: 'P' | 'R'): void {
  answers.value.push({
    itemType: type,
    seqNo: nextSeqFor(type),
    charStart: '',
    charEnd: '',
    labelL1: '',
    labelL2: '',
    relType: '',
    fromSeq: '',
    toSeq: '',
  });
}

function removeAnswer(index: number): void {
  answers.value.splice(index, 1);
}

function toInt(value: string): number | undefined {
  const trimmed = value.trim();
  if (trimmed === '') return undefined;
  const n = Number(trimmed);
  return Number.isFinite(n) ? n : undefined;
}

function buildPayload(): AnswerItem[] {
  return answers.value.map((it) => {
    const base: AnswerItem = { itemType: it.itemType, seqNo: it.seqNo };
    if (it.itemType === 'P') {
      base.charStart = toInt(it.charStart);
      base.charEnd = toInt(it.charEnd);
      base.labelL1 = it.labelL1.trim() || undefined;
      base.labelL2 = it.labelL2.trim() || undefined;
    } else {
      base.relType = it.relType.trim() || undefined;
      base.fromSeq = it.fromSeq.trim() || undefined;
      base.toSeq = it.toSeq.trim() || undefined;
    }
    return base;
  });
}

async function doSave(): Promise<void> {
  notice.value = '';
  error.value = '';
  saving.value = true;
  try {
    await saveAnswer(exerciseId, { items: buildPayload() });
    notice.value = '草稿已保存';
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '保存失败';
  } finally {
    saving.value = false;
  }
}

async function doSubmit(): Promise<void> {
  notice.value = '';
  error.value = '';
  submitting.value = true;
  try {
    const result = await submitAnswer(exerciseId, { items: buildPayload() });
    notice.value = `已提交（第 ${result.attemptNo} 次作答）`;
    await loadComparison();
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '提交失败';
  } finally {
    submitting.value = false;
  }
}

/* ------------------------------ 比对态 ------------------------------ */

const comparison = ref<ComparisonDetail | null>(null);

const PROP_LABELS: Record<string, string> = {
  OK: '一致',
  MI: '漏标',
  MU: '多标',
  LD: '标签不一致',
  RD: '范围不一致',
};

const REL_LABELS: Record<string, string> = {
  RM: '关系缺失',
  RX: '关系多余',
  RT: '关系类型不同',
  RR: '关系方向相反',
};

function conclusionLabel(conclusion: string): string {
  return PROP_LABELS[conclusion] ?? REL_LABELS[conclusion] ?? conclusion;
}

function conclusionClass(conclusion: string): string {
  if (conclusion === 'OK') return 'ok';
  if (conclusion === 'RM' || conclusion === 'MI') return 'miss';
  return 'warn';
}

function countTotal(entries: CountEntry[]): number {
  return entries.reduce((sum, e) => sum + e.count, 0);
}

const propTotal = computed(() => countTotal(comparison.value?.propCounts ?? []));
const relTotal = computed(() => countTotal(comparison.value?.relCounts ?? []));

async function loadComparison(): Promise<void> {
  if (isTeacher.value) {
    comparison.value = null;
    return;
  }
  try {
    comparison.value = await getComparison(exerciseId);
  } catch (e: unknown) {
    // 未提交、N 策略或未到反馈时点时无比对反馈，静默忽略
    comparison.value = null;
  }
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    detail.value = await getExercise(exerciseId);
    await loadComparison();
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载失败';
  } finally {
    loading.value = false;
  }
}

onMounted(load);
</script>

<template>
  <section>
    <div class="head">
      <button class="back" @click="router.push('/teach/exercises')">← 返回列表</button>
    </div>

    <p v-if="loading" class="hint">正在加载…</p>
    <p v-else-if="error" class="hint danger">{{ error }}</p>

    <template v-else-if="detail">
      <h1>{{ detail.title }}</h1>
      <p class="sub">指南 {{ detail.guideVersion }} · 可重作 {{ detail.maxAttempts }} 次</p>
      <p v-if="isTeacher" class="teacher-hint">教师预览：仅查看练习内容，作答与比对反馈对学生开放。</p>

      <div class="card">
        <h2>练习材料</h2>
        <p class="snapshot">{{ detail.textSnapshot }}</p>
      </div>

      <!-- 作答区（仅学生可见） -->
      <div v-if="!isTeacher" class="card">
        <div class="card-head">
          <h2>我的作答（{{ answers.length }} 条）</h2>
          <div class="actions">
            <button class="ghost" @click="addAnswer('P')">+ 命题</button>
            <button class="ghost" @click="addAnswer('R')">+ 关系</button>
          </div>
        </div>

        <div v-if="answers.length === 0" class="empty">还没有作答，点击上方按钮添加命题或关系标注。</div>

        <div v-for="(it, idx) in answers" :key="idx" class="item">
          <div class="item-head">
            <span class="badge">{{ it.itemType === 'P' ? '命题' : '关系' }}</span>
            <span class="mono">#{{ it.seqNo }}</span>
            <button class="ghost danger-text" @click="removeAnswer(idx)">删除</button>
          </div>

          <template v-if="it.itemType === 'P'">
            <div class="row">
              <input v-model="it.charStart" class="input small" placeholder="起始" aria-label="起始下标" />
              <input v-model="it.charEnd" class="input small" placeholder="结束" aria-label="结束下标" />
              <input v-model="it.labelL1" class="input" placeholder="一级标签" aria-label="一级标签" />
              <input v-model="it.labelL2" class="input" placeholder="二级标签" aria-label="二级标签" />
            </div>
          </template>
          <template v-else>
            <div class="row">
              <input v-model="it.relType" class="input small" placeholder="关系类型" aria-label="关系类型" />
              <input v-model="it.fromSeq" class="input small" placeholder="起点" aria-label="起点序号" />
              <input v-model="it.toSeq" class="input small" placeholder="终点" aria-label="终点序号" />
            </div>
          </template>
        </div>

        <div class="submit-row">
          <button class="ghost" :disabled="saving" @click="doSave">
            {{ saving ? '保存中…' : '保存草稿' }}
          </button>
          <button class="primary" :disabled="submitting" @click="doSubmit">
            {{ submitting ? '提交中…' : '提交作答' }}
          </button>
        </div>

        <p v-if="notice" class="notice">{{ notice }}</p>
      </div>

      <!-- 比对反馈区（仅学生可见） -->
      <div v-if="!isTeacher && comparison" class="card">
        <h2>比对反馈</h2>

        <div class="summary">
          <div class="stat">
            <span class="stat-num">{{ propTotal }}</span>
            <span class="stat-label">命题结论</span>
          </div>
          <div class="stat">
            <span class="stat-num">{{ relTotal }}</span>
            <span class="stat-label">关系差异</span>
          </div>
        </div>

        <div v-if="comparison.propCounts.length" class="counts">
          <span v-for="c in comparison.propCounts" :key="c.code" class="chip">
            {{ PROP_LABELS[c.code] ?? c.code }} {{ c.count }}
          </span>
        </div>
        <div v-if="comparison.relCounts.length" class="counts">
          <span v-for="c in comparison.relCounts" :key="c.code" class="chip">
            {{ REL_LABELS[c.code] ?? c.code }} {{ c.count }}
          </span>
        </div>

        <p v-if="!comparison.items.length && comparison.propCounts.length" class="soft">
          仅展示统计汇总，不展示逐条比对。
        </p>
        <table v-if="comparison.items.length" class="table">
          <thead>
            <tr>
              <th>类型</th>
              <th>作答</th>
              <th>标准</th>
              <th>结论</th>
              <th>说明</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, i) in comparison.items" :key="i">
              <td><span class="badge">{{ item.itemType === 'P' ? '命题' : '关系' }}</span></td>
              <td class="mono">{{ item.answerRef ?? '—' }}</td>
              <td class="mono">{{ item.keyRef ?? '—' }}</td>
              <td>
                <span class="conclusion" :class="conclusionClass(item.conclusion)">
                  {{ conclusionLabel(item.conclusion) }}
                </span>
              </td>
              <td class="soft">{{ item.explanation || '该条无解释说明' }}</td>
            </tr>
          </tbody>
        </table>
        <p v-else class="soft">暂无逐条结论。</p>
      </div>
    </template>
  </section>
</template>

<style scoped>
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.back {
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  padding: 6px 12px;
  background: transparent;
  color: var(--ink-soft);
  cursor: pointer;
}

.back:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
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

.teacher-hint {
  margin: 10px 0 0;
  color: var(--ink-muted);
  font-size: 12.5px;
}

.hint {
  margin: 28px 0;
  color: var(--ink-muted);
  font-size: 14px;
}

.hint.danger {
  color: var(--danger);
}

.card {
  margin-top: 24px;
  padding: 22px;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
}

.card h2 {
  margin: 0 0 14px;
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 600;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.snapshot {
  margin: 0;
  color: var(--ink-soft);
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
}

.actions {
  display: flex;
  gap: 8px;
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

.ghost:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.danger-text {
  color: var(--danger);
}

.empty {
  padding: 24px 0;
  color: var(--ink-muted);
  font-size: 13.5px;
  text-align: center;
}

.item {
  padding: 14px;
  margin-top: 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
}

.item-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.item-head .ghost {
  margin-left: auto;
}

.row {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.row .input {
  flex: 1;
  min-width: 80px;
}

.input {
  padding: 8px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
  color: var(--ink);
  font: inherit;
}

.input.small {
  width: auto;
}

.submit-row {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
}

.primary {
  padding: 8px 16px;
  border: 1px solid var(--ink);
  border-radius: var(--radius-sm);
  background: var(--ink);
  color: var(--paper);
  cursor: pointer;
}

.primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.primary:not(:disabled):hover {
  background: var(--accent-ink);
  border-color: var(--accent-ink);
}

.notice {
  margin: 14px 0 0;
  color: var(--success);
  font-size: 13.5px;
}

.summary {
  display: flex;
  gap: 16px;
  margin-bottom: 16px;
}

.stat {
  flex: 1;
  padding: 16px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.stat-num {
  font-family: var(--font-serif);
  font-size: 30px;
  font-weight: 600;
}

.stat-label {
  font-size: 12px;
  color: var(--ink-muted);
}

.counts {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}

.chip {
  padding: 3px 10px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  font-size: 12px;
  color: var(--ink-soft);
}

.table {
  width: 100%;
  border-collapse: collapse;
  margin-top: 6px;
}

.table th,
.table td {
  padding: 10px 12px;
  text-align: left;
  border-bottom: 1px solid var(--rule);
  font-size: 13px;
}

.table th {
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.08em;
  color: var(--ink-muted);
}

.table tbody tr:last-child td {
  border-bottom: none;
}

.badge {
  padding: 2px 9px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  font-size: 11px;
  color: var(--accent-ink);
  background: var(--accent-soft);
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-soft);
}

.soft {
  color: var(--ink-muted);
}

.conclusion {
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}

.conclusion.ok {
  background: rgba(47, 107, 79, 0.14);
  color: var(--success);
}

.conclusion.miss {
  background: rgba(163, 58, 50, 0.12);
  color: var(--danger);
}

.conclusion.warn {
  background: rgba(139, 58, 47, 0.12);
  color: var(--accent-ink);
}
</style>
