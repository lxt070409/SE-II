<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { RouterLink, useRoute } from 'vue-router';
import AdminShell from './AdminShell.vue';
import {
  getQualityStats,
  listTasks,
  type QualityDimension,
  type QualityStatItemVO,
  type QualityStatsVO,
  type TaskVO,
} from '@/api/admin';
import {
  QUALITY_DIMENSION_LABELS,
  formatAdoptionRate,
  formatAgreementPercent,
  formatAnnotatorIds,
  formatConflictDistribution,
  formatConsistency,
  formatStatTime,
  qualityRowLabel,
  validateQualityRange,
} from '@/utils/qualityStats';
import { describeError, formatDateTime } from './format';

const route = useRoute();
const tasks = ref<TaskVO[]>([]);
const tasksError = ref('');
const stats = ref<QualityStatsVO | null>(null);
const loading = ref(false);
const error = ref('');
const validationError = ref('');

const filters = reactive<{
  taskId: number | null;
  from: string;
  to: string;
  dimension: QualityDimension;
}>({
  taskId: null,
  from: '',
  to: '',
  dimension: 'TASK',
});

const items = computed<QualityStatItemVO[]>(() => stats.value?.items ?? []);
const statTimeText = computed(() => formatStatTime(stats.value?.computedAt));
const conflictRows = computed(() => {
  const current = stats.value;
  if (!current) return [];
  return (current.items ?? [])
    .filter((item) => {
      const labelCount = Object.keys(item.conflictByLabel ?? {}).length;
      const relationCount = Object.keys(item.conflictByRelationType ?? {}).length;
      return labelCount > 0 || relationCount > 0;
    })
    .map((item, index) => ({
      key: (item.docId ?? 'task') + '-' + (item.annotatorIds?.join('_') ?? 'all') + '-' + index,
      label:
        qualityRowLabel(item, current) +
        (item.annotatorIds && item.annotatorIds.length > 0 ? ' · ' + formatAnnotatorIds(item.annotatorIds) : ''),
      labels: formatConflictDistribution(item.conflictByLabel),
      relations: formatConflictDistribution(item.conflictByRelationType),
    }));
});

function queryNumber(value: unknown): number | null {
  const raw = Array.isArray(value) ? value[0] : value;
  const parsed = Number(raw);
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
}

async function loadTasks(): Promise<void> {
  tasksError.value = '';
  try {
    const data = await listTasks({ page: 1, size: 100 });
    tasks.value = data.items;
  } catch (err: unknown) {
    tasksError.value = describeError(err, '加载任务筛选列表失败');
  }
}

async function loadStats(): Promise<void> {
  validationError.value = validateQualityRange(filters.from, filters.to) ?? '';
  if (validationError.value) return;
  loading.value = true;
  error.value = '';
  try {
    stats.value = await getQualityStats({
      taskId: filters.taskId ?? undefined,
      from: filters.from || undefined,
      to: filters.to || undefined,
      dimension: filters.dimension,
    });
  } catch (err: unknown) {
    error.value = describeError(err, '加载质量统计失败');
    stats.value = null;
  } finally {
    loading.value = false;
  }
}

function resetFilters(): void {
  filters.taskId = null;
  filters.from = '';
  filters.to = '';
  filters.dimension = 'TASK';
  void loadStats();
}

onMounted(async () => {
  const queryTaskId = queryNumber(route.query.taskId);
  if (queryTaskId !== null) filters.taskId = queryTaskId;
  await Promise.all([loadTasks(), loadStats()]);
});
</script>

<template>
  <AdminShell title="质量统计" subtitle="科研侧标注一致率统计（UC-18）· 只读报表，历史报表不被覆盖">
    <template #actions>
      <RouterLink class="adm-btn" to="/admin/exports">导出中心</RouterLink>
      <button type="button" class="adm-btn" :disabled="loading" @click="loadStats">{{ loading ? '统计中…' : '刷新统计' }}</button>
    </template>

    <section class="adm-card">
      <form class="adm-toolbar" @submit.prevent="loadStats">
        <label class="adm-field">
          <span>任务</span>
          <select v-model.number="filters.taskId">
            <option :value="null">全部任务</option>
            <option v-for="task in tasks" :key="task.taskId" :value="task.taskId">
              {{ task.title }}（{{ task.taskNo ?? '草稿' }}）
            </option>
          </select>
        </label>
        <label class="adm-field">
          <span>起始日期</span>
          <input v-model="filters.from" type="date" />
        </label>
        <label class="adm-field">
          <span>截止日期</span>
          <input v-model="filters.to" type="date" />
        </label>
        <label class="adm-field">
          <span>统计维度</span>
          <select v-model="filters.dimension">
            <option value="TASK">按任务</option>
            <option value="DOC">按文书</option>
            <option value="ANNOTATOR">按标注员</option>
          </select>
        </label>
        <button type="submit" class="adm-btn adm-btn--primary" :disabled="loading">{{ loading ? '统计中…' : '查询' }}</button>
        <button type="button" class="adm-btn" :disabled="loading" @click="resetFilters">重置</button>
      </form>
      <p v-if="tasksError" class="adm-error" role="alert">{{ tasksError }}</p>
      <p v-if="validationError" class="adm-error" role="alert">{{ validationError }}</p>
      <p v-if="error" class="adm-error" role="alert">{{ error }}</p>
      <p class="adm-muted">
        统计口径：完全一致 = 同一文书全部标注版本在命题与关系上均无分歧；一致率 = 匹配项数 / 统一文本总项数，保留两位小数；样本量 &lt; 10 标「样本不足」且不展示百分比。
      </p>
    </section>

    <section class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">统计结果</h2>
        <span class="adm-badge" :class="loading ? 'adm-badge--warn' : 'adm-badge--ok'">
          {{ loading ? '计算中…' : '数据截至 ' + statTimeText }}
        </span>
      </div>
      <p v-if="loading" class="adm-empty">正在加载质量统计…</p>
      <div v-else-if="!stats" class="adm-empty">暂无统计结果，请调整筛选条件后重新查询。</div>
      <template v-else>
        <dl class="adm-kv stat-meta">
          <dt>统计维度</dt><dd>{{ stats.dimension ? QUALITY_DIMENSION_LABELS[stats.dimension] : QUALITY_DIMENSION_LABELS[filters.dimension] }}</dd>
          <dt>任务范围</dt><dd>{{ stats.taskId ? '任务 #' + stats.taskId : '全部任务' }}</dd>
          <dt>时间范围</dt><dd>{{ stats.from || '不限' }} ～ {{ stats.to || '不限' }}</dd>
          <dt>统计时点</dt><dd>数据截至 {{ statTimeText }}</dd>
          <dt>冻结文书</dt><dd>{{ stats.frozenDocCount ?? '—' }} 份</dd>
          <dt>完全一致文书</dt><dd>{{ stats.completelyConsistentDocCount ?? '—' }} 份</dd>
        </dl>
        <p class="adm-muted stat-note">
          仅统计科研侧已定稿标注数据，排除教学数据；统计只读，不用于绩效或排名；历史报表按统计时点保留、不被覆盖。
        </p>
        <div class="adm-table-wrap">
          <table class="adm-table">
            <thead>
              <tr>
                <th>对象</th>
                <th>标注员</th>
                <th>已提交版本</th>
                <th>完全一致</th>
                <th>命题一致率</th>
                <th>关系一致率</th>
                <th>综合一致率</th>
                <th>样本量</th>
                <th>可比性</th>
                <th>标注量</th>
                <th>采纳率</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(item, index) in items" :key="item.docId ?? index">
                <td>{{ qualityRowLabel(item, stats) }}</td>
                <td>{{ formatAnnotatorIds(item.annotatorIds) }}</td>
                <td>{{ item.submittedVersionCount ?? '—' }}</td>
                <td>{{ formatConsistency(item.completelyConsistent) }}</td>
                <td>{{ formatAgreementPercent(item.propositionAgreement, item.comparable) }}</td>
                <td>{{ formatAgreementPercent(item.relationAgreement, item.comparable) }}</td>
                <td>{{ formatAgreementPercent(item.itemAgreement, item.comparable) }}</td>
                <td>{{ item.sampleSize ?? '—' }}</td>
                <td>
                  <span class="adm-badge" :class="item.comparable === true ? 'adm-badge--ok' : 'adm-badge--muted'">
                    {{ item.comparable === true ? '可比' : '样本不足' }}
                  </span>
                </td>
                <td>{{ item.annotationCount ?? '—' }}</td>
                <td>{{ formatAdoptionRate(item.adoptionRate) }}</td>
              </tr>
            </tbody>
          </table>
          <div v-if="items.length === 0" class="adm-empty">当前筛选范围内没有可统计的条目。</div>
        </div>
        <div v-if="conflictRows.length" class="stat-conflicts">
          <h3 class="stat-conflicts-title">分歧分布</h3>
          <ul class="stat-conflicts-list">
            <li v-for="row in conflictRows" :key="row.key">
              <span class="stat-conflicts-row">{{ row.label }}</span>
              <span>命题（按一级标签）：{{ row.labels }}</span>
              <span>关系（按关系类型）：{{ row.relations }}</span>
            </li>
          </ul>
        </div>
        <p class="adm-muted">
          本页为只读查询；统计报表归档导出（scope=STAT）待 C 端契约补齐后接入，届时按统计时点留痕且不覆盖历史报表。
          <template v-if="stats.computedAt">最近计算时间：{{ formatDateTime(stats.computedAt) }}。</template>
        </p>
      </template>
    </section>
  </AdminShell>
</template>

<style scoped>
.stat-meta { margin-bottom: var(--space-3); }
.stat-note { margin: var(--space-2) 0 var(--space-3); }
.stat-conflicts { margin-top: var(--space-4); }
.stat-conflicts-title { margin: 0 0 var(--space-2); font-size: 14px; }
.stat-conflicts-list { margin: 0; padding-left: 18px; display: grid; gap: 6px; font-size: 13px; }
.stat-conflicts-list li { display: flex; flex-wrap: wrap; gap: 12px; }
.stat-conflicts-row { font-weight: 600; }
</style>
