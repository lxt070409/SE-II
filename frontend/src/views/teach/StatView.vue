<script setup lang="ts">
import { ref } from 'vue';
import { useRouter } from 'vue-router';
import { getClassStats, type ClassStats, type WeakPoint } from '@/api/teach';

const router = useRouter();

const classId = ref<number | ''>('');
const exerciseId = ref<number | ''>('');

const loading = ref(false);
const error = ref('');
const stats = ref<ClassStats | null>(null);

const CONCLUSION_LABELS: Record<string, string> = {
  OK: '一致',
  MI: '漏标',
  MU: '多标',
  LD: '标签不一致',
  RD: '范围不一致',
  RM: '关系缺失',
  RX: '关系多余',
  RT: '关系类型不同',
  RR: '关系方向相反',
};

function conclusionLabel(code: string): string {
  return CONCLUSION_LABELS[code] ?? code;
}

const DIMENSION_LABELS: Record<string, string> = {
  L1: '一级标签',
  L2: '二级标签',
  REL_TYPE: '关系类型',
};

function weakLabel(w: { labelL1: string | null; labelL2: string | null; relType: string | null }): string {
  if (w.relType) return `关系 ${w.relType}`;
  return [w.labelL1, w.labelL2].filter(Boolean).join(' / ') || '未标注';
}

function errorRateText(rate: number): string {
  return `${(rate * 100).toFixed(1)}%`;
}

function typicalErrorText(w: { typicalErrors: { conclusion: string; count: number }[] }): string {
  if (!w.typicalErrors.length) return '—';
  return w.typicalErrors.map((t) => `${conclusionLabel(t.conclusion)}×${t.count}`).join('、');
}

async function load(): Promise<void> {
  error.value = '';
  if (classId.value === '' || exerciseId.value === '') {
    error.value = '请填写班级 ID 与练习 ID';
    return;
  }
  loading.value = true;
  try {
    stats.value = await getClassStats(Number(classId.value), Number(exerciseId.value));
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载失败';
    stats.value = null;
  } finally {
    loading.value = false;
  }
}

const submitRate = (): string => {
  if (!stats.value || stats.value.expectedStudents === 0) return '—';
  const rate = (stats.value.submittedStudents / stats.value.expectedStudents) * 100;
  return `${rate.toFixed(0)}%`;
};

function followupParams(w: WeakPoint): { weakPointType: 'L' | 'R'; weakPointCode: string } {
  if (w.dimension === 'REL_TYPE') {
    return { weakPointType: 'R', weakPointCode: w.relType ?? w.code };
  }
  const code = w.labelL2 ? `${w.labelL1}-${w.labelL2}` : w.labelL1 ?? w.code;
  return { weakPointType: 'L', weakPointCode: code };
}

function goFollowup(w: WeakPoint): void {
  if (exerciseId.value === '') return;
  const p = followupParams(w);
  void router.push({
    name: 'teach-followup',
    query: {
      sourceExerciseId: String(exerciseId.value),
      weakPointType: p.weakPointType,
      weakPointCode: p.weakPointCode,
    },
  });
}
</script>

<template>
  <section>
    <div class="head">
      <h1>班级学情</h1>
      <p class="sub">查看某次练习的班级提交进度与薄弱点分布。</p>
    </div>

    <div class="card">
      <div class="query-row">
        <div class="field">
          <label for="classId">班级 ID</label>
          <input id="classId" v-model.number="classId" type="number" class="input" placeholder="例如 1" />
        </div>
        <div class="field">
          <label for="exerciseId">练习 ID</label>
          <input id="exerciseId" v-model.number="exerciseId" type="number" class="input" placeholder="例如 1" />
        </div>
        <button class="primary" :disabled="loading" @click="load">
          {{ loading ? '查询中…' : '查询' }}
        </button>
      </div>
      <p v-if="error" class="hint danger">{{ error }}</p>
    </div>

    <template v-if="stats">
      <div class="summary">
        <div class="stat">
          <span class="stat-num">{{ stats.expectedStudents }}</span>
          <span class="stat-label">应提交</span>
        </div>
        <div class="stat">
          <span class="stat-num">{{ stats.submittedStudents }}</span>
          <span class="stat-label">已提交</span>
        </div>
        <div class="stat">
          <span class="stat-num">{{ submitRate() }}</span>
          <span class="stat-label">提交率</span>
        </div>
        <div class="stat">
          <span class="stat-num">{{ stats.averageCompleteness.toFixed(2) }}%</span>
          <span class="stat-label">平均完整度</span>
        </div>
      </div>

      <div class="card">
        <h2>结论分布</h2>
        <div v-if="stats.conclusionCounts.length" class="counts">
          <span v-for="c in stats.conclusionCounts" :key="c.conclusion" class="chip">
            {{ conclusionLabel(c.conclusion) }} {{ c.count }}
          </span>
        </div>
        <p v-else class="soft">暂无结论数据。</p>
      </div>

      <div class="card">
        <h2>薄弱点 Top3（按非 OK 占比）</h2>
        <p v-if="stats.sampleInsufficient" class="hint danger">
          样本不足（已提交 {{ stats.submittedStudents }}/{{ stats.expectedStudents }}），暂不生成薄弱点。
        </p>
        <table v-else-if="stats.weakPoints.length" class="table">
          <thead>
            <tr>
              <th>#</th>
              <th>维度</th>
              <th>薄弱点</th>
              <th>错误 / 总数</th>
              <th>错误占比</th>
              <th>典型错误</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(w, i) in stats.weakPoints" :key="w.dimension + w.code">
              <td class="mono">{{ i + 1 }}</td>
              <td>{{ DIMENSION_LABELS[w.dimension] ?? w.dimension }}</td>
              <td class="strong">{{ weakLabel(w) }}</td>
              <td class="mono">{{ w.errorCount }} / {{ w.totalCount }}</td>
              <td class="mono">{{ errorRateText(w.errorRate) }}</td>
              <td class="soft">{{ typicalErrorText(w) }}</td>
              <td>
                <button class="link" @click="goFollowup(w)">发起跟进</button>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-else class="soft">暂无薄弱点数据。</p>
      </div>

      <div class="card">
        <h2>未提交学生</h2>
        <p v-if="stats.expectedStudents === 0" class="soft">班级暂无在班学生。</p>
        <p v-else-if="stats.unsubmittedStudentIds.length" class="soft">
          共 {{ stats.unsubmittedStudentIds.length }} 人未提交：
          <span class="mono">{{ stats.unsubmittedStudentIds.join('、') }}</span>
        </p>
        <p v-else class="soft">全部学生已提交。</p>
      </div>
    </template>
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

.query-row {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  flex-wrap: wrap;
}

.field {
  flex: 0 0 180px;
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

.summary {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin-top: 20px;
}

.stat {
  padding: 18px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper-raised);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.stat-num {
  font-family: var(--font-serif);
  font-size: 32px;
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

.strong {
  font-weight: 600;
}

.soft {
  color: var(--ink-soft);
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-soft);
}

.link {
  border: none;
  background: none;
  padding: 0;
  color: var(--accent-ink);
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}

.link:hover {
  text-decoration: underline;
}
</style>
