<script setup lang="ts">
import { ref, onMounted } from 'vue';
import { useRoute } from 'vue-router';
import {
  listFollowupCandidates,
  createFollowup,
  type FollowupCandidateSample,
  type FollowupResult,
  type WeakPointType,
} from '@/api/teach';

const route = useRoute();

const sourceExerciseId = ref<number | ''>('');
const weakPointType = ref<WeakPointType>('L');
const weakPointCode = ref('');

const loading = ref(false);
const error = ref('');
const candidates = ref<FollowupCandidateSample[]>([]);
const selectedVersionId = ref<number | null>(null);
const title = ref('');

const creating = ref(false);
const result = ref<FollowupResult | null>(null);

onMounted(() => {
  // 支持从班级学情页跳转带入参数
  const q = route.query;
  if (q.sourceExerciseId) sourceExerciseId.value = Number(q.sourceExerciseId);
  if (q.weakPointType === 'L' || q.weakPointType === 'R') weakPointType.value = q.weakPointType;
  if (typeof q.weakPointCode === 'string') weakPointCode.value = q.weakPointCode;
});

async function queryCandidates(): Promise<void> {
  error.value = '';
  result.value = null;
  candidates.value = [];
  selectedVersionId.value = null;
  if (sourceExerciseId.value === '' || !weakPointCode.value.trim()) {
    error.value = '请填写原练习 ID 与薄弱点代码';
    return;
  }
  loading.value = true;
  try {
    const list = await listFollowupCandidates(weakPointType.value, weakPointCode.value.trim());
    candidates.value = list.items;
    if (!list.items.length) {
      error.value = '没有覆盖该薄弱点的已固化样例';
    }
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '查询失败';
  } finally {
    loading.value = false;
  }
}

async function create(): Promise<void> {
  error.value = '';
  result.value = null;
  if (sourceExerciseId.value === '') {
    error.value = '请填写原练习 ID';
    return;
  }
  if (selectedVersionId.value === null) {
    error.value = '请选择一个候选样例';
    return;
  }
  if (!title.value.trim()) {
    error.value = '请填写派生练习标题';
    return;
  }
  creating.value = true;
  try {
    result.value = await createFollowup({
      sourceExerciseId: Number(sourceExerciseId.value),
      weakPointType: weakPointType.value,
      weakPointCode: weakPointCode.value.trim(),
      sampleVersionId: selectedVersionId.value,
      title: title.value.trim(),
    });
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '发起失败';
  } finally {
    creating.value = false;
  }
}
</script>

<template>
  <section>
    <div class="head">
      <h1>跟进练习</h1>
      <p class="sub">依据学情薄弱点，从已固化样例中筛选并生成派生练习草稿（生成后由你手动发布）。</p>
    </div>

    <div class="card">
      <div class="query-row">
        <div class="field">
          <label for="sourceExerciseId">原练习 ID</label>
          <input id="sourceExerciseId" v-model.number="sourceExerciseId" type="number" class="input" placeholder="例如 1" />
        </div>
        <div class="field">
          <label for="weakPointType">薄弱点类型</label>
          <select id="weakPointType" v-model="weakPointType" class="input">
            <option value="L">标签 (L)</option>
            <option value="R">关系类型 (R)</option>
          </select>
        </div>
        <div class="field">
          <label for="weakPointCode">薄弱点代码</label>
          <input id="weakPointCode" v-model="weakPointCode" type="text" class="input" placeholder="如 SM-C 或 M" />
        </div>
        <button class="primary" :disabled="loading" @click="queryCandidates">
          {{ loading ? '查询中…' : '查询候选样例' }}
        </button>
      </div>
      <p v-if="error" class="hint danger">{{ error }}</p>
    </div>

    <div v-if="candidates.length" class="card">
      <h2>候选样例（{{ candidates.length }}）</h2>
      <table class="table">
        <thead>
          <tr>
            <th></th>
            <th>样例</th>
            <th>指南版本</th>
            <th>覆盖条目数</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="c in candidates"
            :key="c.sampleVersionId"
            :class="{ selected: selectedVersionId === c.sampleVersionId }"
            @click="selectedVersionId = c.sampleVersionId"
          >
            <td class="mono"><input type="radio" :value="c.sampleVersionId" v-model="selectedVersionId" /></td>
            <td class="strong">{{ c.title }}</td>
            <td class="mono">{{ c.guideVersion }}</td>
            <td class="mono">{{ c.coverCount }}</td>
          </tr>
        </tbody>
      </table>

      <div class="create-row">
        <div class="field grow">
          <label for="title">派生练习标题</label>
          <input id="title" v-model="title" type="text" class="input" placeholder="例如：薄弱点 SM-C 巩固练习" />
        </div>
        <button class="primary" :disabled="creating || selectedVersionId === null" @click="create">
          {{ creating ? '生成中…' : '生成跟进练习草稿' }}
        </button>
      </div>
      <p class="soft">生成后为 DRAFT 草稿，可在下方结果卡片直接前往「练习管理」发布。</p>
    </div>

    <div v-if="result" class="card result">
      <h2>跟进练习已生成</h2>
      <p>新练习 ID：<span class="mono strong">{{ result.newExerciseId }}</span></p>
      <p>跟进记录 ID：<span class="mono">{{ result.followupId }}</span></p>
      <p class="soft">
        <RouterLink :to="{ path: '/teach/exercises', query: { exerciseId: result.newExerciseId } }">
          前往练习管理发布该草稿
        </RouterLink>
      </p>
    </div>
  </section>
</template>

<style scoped>
.head {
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

.card {
  margin-top: 20px;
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

.query-row,
.create-row {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  flex-wrap: wrap;
}

.field {
  flex: 0 0 180px;
}

.field.grow {
  flex: 1 1 260px;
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

.primary {
  padding: 8px 18px;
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

.hint {
  margin: 14px 0 0;
  color: var(--ink-muted);
  font-size: 13.5px;
}

.hint.danger {
  color: var(--danger);
}

.table {
  width: 100%;
  border-collapse: collapse;
  margin-bottom: 18px;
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

.table tbody tr {
  cursor: pointer;
}

.table tbody tr:hover,
.table tbody tr.selected {
  background: var(--accent-soft);
}

.table tbody tr:last-child td {
  border-bottom: none;
}

.strong {
  font-weight: 600;
}

.soft {
  color: var(--ink-soft);
  font-size: 13px;
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-soft);
}

.result p {
  margin: 6px 0;
}

.result a {
  color: var(--accent-ink);
}
</style>
