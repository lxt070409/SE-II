<script setup lang="ts">
import { computed, onMounted, onUnmounted } from 'vue';
import type { QualityDimension } from '@/api/admin';
import { formatAnnotatorIds, formatStatTime } from '@/utils/qualityStats';
import type { NormalizedQualityStatItem } from '@/utils/qualityRules';
import { GlassCard, useToast } from '@/components';
import { useAuthStore } from '@/stores/auth';
import { useQualityStatsStore } from '@/stores/qualityStats';
import {
  DEFAULT_SAMPLE_THRESHOLD,
  QUALITY_DIMENSION_OPTIONS,
  formatAgreementCell,
  formatComparableBadge,
  formatQualityDimensionLabel,
  isStatItemComparable,
} from '@/utils/qualityRules';

const auth = useAuthStore();
const store = useQualityStatsStore();
const toast = useToast();

const activeDimensionLabel = computed(() =>
  formatQualityDimensionLabel(store.stats?.dimension ?? store.dimension),
);

const activeScopeSummary = computed(() => {
  const s = store.stats;
  if (!s) return '待查询';
  const taskPart = s.taskId !== null ? `任务 #${s.taskId}` : '本人负责的全部任务';
  if (s.from && s.to) return `${taskPart} · ${s.from} 至 ${s.to}`;
  if (s.from) return `${taskPart} · ${s.from} 起`;
  if (s.to) return `${taskPart} · 截至 ${s.to}`;
  return `${taskPart} · 全部定稿日期`;
});

const isAdjudicator = computed(() => auth.activeRole === 'ADJUDICATOR');

onMounted(() => {
  store.resetState();
  void store.fetchStats();
});

onUnmounted(() => {
  store.resetState();
});

async function handleQuery(): Promise<void> {
  const ok = await store.fetchStats();
  if (!ok && store.lastError && !store.serviceUnavailableNotice) {
    toast.warning(store.lastError);
  }
}

async function handleDimensionSwitch(dim: QualityDimension): Promise<void> {
  const ok = await store.setDimension(dim);
  if (!ok && store.lastError && !store.serviceUnavailableNotice) {
    toast.warning(store.lastError);
  }
}

async function handleReset(): Promise<void> {
  await store.resetFilters();
}

function formatRowTarget(item: NormalizedQualityStatItem, index: number): string {
  const dim = store.stats?.dimension ?? store.dimension;
  if (dim === 'DOC') {
    return item.docId !== null ? `文书 #${item.docId}` : `文书记录 #${index + 1}`;
  }
  if (dim === 'ANNOTATOR') {
    return item.annotatorIds.length > 0
      ? `标注员 ${formatAnnotatorIds(item.annotatorIds)}`
      : `标注员组 #${index + 1}`;
  }
  // TASK 维度：仅当顶层显式筛选 taskId 时展示任务编号，绝不杜撰逐项任务编号
  if (store.stats?.taskId !== null && store.stats?.taskId !== undefined) {
    return item.docId !== null
      ? `任务 #${store.stats.taskId} · 文书 #${item.docId}`
      : `任务 #${store.stats.taskId} 汇总`;
  }
  return item.docId !== null ? `聚合组 #${index + 1}（文书 #${item.docId}）` : `聚合组 #${index + 1}`;
}

</script>

<template>
  <main class="quality-page">
    <header class="quality-topbar">
      <div>
        <p class="quality-eyebrow">UC-18 · 科研标注一致性监测</p>
        <h1>
          标注质量统计
          <span class="dim-pill">{{ activeDimensionLabel }}</span>
        </h1>
      </div>

      <div class="quality-actions">
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :disabled="store.loading"
          @click="handleQuery"
        >
          {{ store.loading ? '查询中…' : '刷新统计' }}
        </button>
        <RouterLink v-if="isAdjudicator" to="/adjudication" class="xl-btn xl-btn--sm">
          待裁定清单
        </RouterLink>
        <RouterLink to="/" class="xl-btn xl-btn--ghost xl-btn--sm">返回首页</RouterLink>
      </div>
    </header>

    <p class="scope-banner" role="note">
      仅统计<strong>本人负责且已定稿的科研文书</strong>。同一任务中的其他文书可以继续标注。
      样本量低于 {{ store.stats?.comparableThreshold ?? DEFAULT_SAMPLE_THRESHOLD }} 时会标注“样本不足”，已有一致率仅供参考。
    </p>

    <!-- 筛选条件区 -->
    <GlassCard
      variant="subtle"
      padding="md"
      title="统计维度与筛选条件"
      subtitle="支持按任务、文书、标注员三个维度查看后端聚合结果，并按定稿日期与任务编号筛选"
    >
      <div class="dimension-tabs" role="tablist" aria-label="统计维度切换">
        <button
          v-for="opt in QUALITY_DIMENSION_OPTIONS"
          :key="opt.value"
          type="button"
          role="tab"
          :aria-selected="store.dimension === opt.value"
          class="dim-tab"
          :class="{ 'dim-tab--active': store.dimension === opt.value }"
          :disabled="store.loading"
          @click="handleDimensionSwitch(opt.value)"
        >
          <strong>{{ opt.label }}</strong>
          <small>{{ opt.description }}</small>
        </button>
      </div>

      <form class="filter-form" @submit.prevent="handleQuery">
        <label class="filter-field">
          <span>任务编号（可选，正整数）</span>
          <input
            v-model="store.taskIdInput"
            type="text"
            inputmode="numeric"
            placeholder="留空查本人负责的全部任务"
            :disabled="store.loading"
          />
        </label>

        <label class="filter-field">
          <span>定稿开始日期（from）</span>
          <input
            v-model="store.from"
            type="date"
            :disabled="store.loading"
          />
        </label>

        <label class="filter-field">
          <span>定稿结束日期（to）</span>
          <input
            v-model="store.to"
            type="date"
            :disabled="store.loading"
          />
        </label>

        <div class="filter-actions">
          <button type="submit" class="xl-btn xl-btn--primary xl-btn--sm" :disabled="store.loading">
            {{ store.loading ? '查询中…' : '查询统计' }}
          </button>
          <button
            type="button"
            class="xl-btn xl-btn--ghost xl-btn--sm"
            :disabled="store.loading"
            @click="handleReset"
          >
            重置筛选
          </button>
        </div>
      </form>
    </GlassCard>

    <!-- 服务未开放 / 参数或请求告警 -->
    <GlassCard
      v-if="store.serviceUnavailableNotice"
      variant="subtle"
      class="warn-card"
      title="质量统计服务暂未开放"
    >
      <p class="notice-text">{{ store.serviceUnavailableNotice }}</p>
    </GlassCard>

    <GlassCard
      v-else-if="store.lastError"
      variant="subtle"
      class="err-card"
      :title="`查询提示${store.lastErrorCode ? `（状态码 ${store.lastErrorCode}）` : ''}`"
    >
      <div class="err-row">
        <p class="notice-text">{{ store.lastError }}</p>
        <button type="button" class="xl-btn xl-btn--sm" :disabled="store.loading" @click="handleQuery">
          重试查询
        </button>
      </div>
    </GlassCard>

    <!-- 汇总元信息卡片（严格基于接口返回字段，不自行重算平均一致率） -->
    <section v-if="store.stats" class="summary-grid" aria-label="统计元信息">
      <GlassCard padding="sm" variant="subtle">
        <span class="stat-label">统计维度</span>
        <strong class="stat-val">{{ activeDimensionLabel }}</strong>
      </GlassCard>
      <GlassCard padding="sm" variant="subtle">
        <span class="stat-label">当前筛选范围</span>
        <strong class="stat-val stat-val--sm">{{ activeScopeSummary }}</strong>
      </GlassCard>
      <GlassCard padding="sm" variant="subtle">
        <span class="stat-label">返回分组（可比 / 不可比）</span>
        <strong class="stat-val">
          {{ store.items.length }} 组
          <small class="stat-sub">（{{ store.comparableCount }} 可比 / {{ store.uncomparableCount }} 不可比）</small>
        </strong>
      </GlassCard>
      <GlassCard padding="sm" variant="subtle">
        <span class="stat-label">数据截至</span>
        <strong class="stat-val stat-val--mono">{{ formatStatTime(store.stats.computedAt) }}</strong>
      </GlassCard>
    </section>

    <!-- 数据表区 -->
    <GlassCard
      variant="elevated"
      title="一致性统计明细"
      subtitle="一致率取值 0～1（展示为百分比并附原始两位小数）；暂无数据表示服务端未返回该项比率"
    >
      <div v-if="store.loading" class="empty-box">正在查询科研定稿质量统计…</div>

      <div v-else-if="!store.stats" class="empty-box">
        暂无统计结果，请调整筛选条件后点击「查询统计」。
      </div>

      <div v-else-if="store.items.length === 0" class="empty-box">
        当前筛选条件下暂无已定稿的科研标注统计数据（统计仅包含科研侧已最终冻结定稿文书，不含教学练习数据）。
      </div>

      <div v-else class="table-wrap">
        <table class="quality-table">
          <thead>
            <tr>
              <th>统计对象</th>
              <th v-if="store.stats.dimension !== 'DOC'">关联文书</th>
              <th>参与标注员</th>
              <th>样本量</th>
              <th>可比状态</th>
              <th>命题一致率</th>
              <th>关系一致率</th>
              <th>综合一致率</th>
              <th v-if="store.stats.dimension === 'DOC'">定稿导出</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, idx) in store.items" :key="`${store.stats.dimension}-${item.docId ?? 'agg'}-${item.annotatorIds.join('-')}-${idx}`">
              <td class="cell-primary">{{ formatRowTarget(item, idx) }}</td>
              <td v-if="store.stats.dimension !== 'DOC'" class="cell-mono">
                {{ item.docId !== null ? `文书 #${item.docId}` : '—' }}
              </td>
              <td class="cell-mono">{{ formatAnnotatorIds(item.annotatorIds) }}</td>
              <td class="cell-mono">{{ item.sampleSize }}</td>
              <td>
                <span
                  class="comp-pill"
                  :class="isStatItemComparable(item) ? 'comp-pill--ok' : 'comp-pill--low'"
                >
                  {{ formatComparableBadge(item) }}
                </span>
              </td>

              <td v-for="(fieldRate, fIdx) in [item.propositionAgreement, item.relationAgreement, item.itemAgreement]" :key="fIdx">
                <template v-for="cell in [formatAgreementCell(fieldRate)]" :key="cell.display">
                  <div v-if="cell.kind === 'rate'" class="rate-cell">
                    <div class="rate-head">
                      <strong class="rate-pct">{{ cell.display }}</strong>
                      <span class="rate-dec">({{ cell.rawDecimal }})</span>
                    </div>
                    <div class="rate-track" aria-hidden="true">
                      <span class="rate-fill" :style="{ width: `${cell.percentValue ?? 0}%` }" />
                    </div>
                  </div>
                  <span v-else class="rate-empty">
                    {{ cell.display }}
                  </span>
                </template>
              </td>
              <td v-if="store.stats.dimension === 'DOC'">
                <RouterLink
                  v-if="item.docId !== null"
                  :to="`/adjudication/${item.docId}/export`"
                  class="xl-btn xl-btn--ghost xl-btn--sm"
                >
                  导出定稿
                </RouterLink>
                <span v-else class="rate-empty">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </GlassCard>
  </main>
</template>

<style scoped>
.quality-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.quality-topbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-sm);
}

.quality-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: var(--brand-600);
}

.quality-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.dim-pill {
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-200);
  background: var(--brand-100);
  color: var(--brand-700);
  font-family: var(--font-sans);
  font-size: var(--text-xs);
  font-weight: 600;
}

.quality-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.scope-banner {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--brand-200);
  background: var(--brand-50);
  color: var(--brand-800);
  font-size: var(--text-xs);
  line-height: 1.65;
}

.dimension-tabs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.dim-tab {
  text-align: left;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  color: var(--text-primary);
  cursor: pointer;
  display: grid;
  gap: 2px;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.dim-tab strong {
  font-size: var(--text-sm);
  color: var(--brand-900);
}

.dim-tab small {
  font-size: 11px;
  color: var(--text-muted);
}

.dim-tab--active {
  border-color: var(--brand-600);
  background: var(--brand-50);
  box-shadow: var(--shadow-glass-sm);
}

.filter-form {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr)) auto;
  gap: var(--space-3);
  align-items: end;
}

.filter-field {
  display: grid;
  gap: 6px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.filter-field input {
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  color: var(--text-primary);
  font-size: var(--text-xs);
}

.filter-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.warn-card {
  border-color: var(--semantic-warning-border);
}

.err-card {
  border-color: var(--semantic-danger-border);
}

.err-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.notice-text {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
}

.stat-label {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
  margin-bottom: 4px;
}

.stat-val {
  font-size: var(--text-base);
  color: var(--brand-900);
}

.stat-val--sm {
  font-size: var(--text-xs);
}

.stat-val--mono {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.stat-sub {
  font-size: 11px;
  font-weight: 500;
  color: var(--text-secondary);
}

.empty-box {
  padding: var(--space-6);
  text-align: center;
  border-radius: var(--radius-md);
  border: 1px dashed var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.table-wrap {
  overflow-x: auto;
}

.quality-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-xs);
}

.quality-table th,
.quality-table td {
  padding: 10px 12px;
  border-bottom: 1px solid var(--border-glass);
  text-align: left;
  vertical-align: middle;
}

.quality-table th {
  font-weight: 600;
  color: var(--text-secondary);
  background: var(--surface-glass-subtle);
  white-space: nowrap;
}

.cell-primary {
  font-weight: 600;
  color: var(--brand-900);
  white-space: nowrap;
}

.cell-mono {
  font-family: var(--font-mono);
  color: var(--text-primary);
  white-space: nowrap;
}

.comp-pill {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--radius-pill);
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.comp-pill--ok {
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
  border: 1px solid var(--semantic-success-border);
}

.comp-pill--low {
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  border: 1px solid var(--semantic-warning-border);
}

.rate-cell {
  min-width: 112px;
  display: grid;
  gap: 4px;
}

.rate-head {
  display: flex;
  align-items: baseline;
  gap: 6px;
}

.rate-pct {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--brand-900);
}

.rate-dec {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-muted);
}

.rate-track {
  height: 5px;
  border-radius: var(--radius-pill);
  background: var(--brand-100);
  overflow: hidden;
}

.rate-fill {
  display: block;
  height: 100%;
  border-radius: var(--radius-pill);
  background: var(--brand-600);
}

.rate-muted {
  color: var(--semantic-warning);
  font-size: 11px;
  white-space: nowrap;
}

.rate-empty {
  color: var(--text-muted);
  font-size: 11px;
  white-space: nowrap;
}

@media (max-width: 960px) {
  .dimension-tabs,
  .filter-form,
  .summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .dimension-tabs,
  .filter-form,
  .summary-grid {
    grid-template-columns: 1fr;
  }
}
</style>
