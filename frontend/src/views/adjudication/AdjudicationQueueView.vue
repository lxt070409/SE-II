<script setup lang="ts">
import { defineAsyncComponent, onMounted, ref } from 'vue';
import { GlassCard, GuideDrawer } from '@/components';
import { listReviewDocuments, parseOptionalTaskId, type ReviewDocumentItem } from '@/api/annotation';
import { ApiError } from '@/api/http';
import { getErrorMessage } from '@/api/errorMessages';
import { AnnotationRound } from '@/api/generated';
import { useAnnotationStore } from '@/stores/annotation';

const DevToggle = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false'
  ? defineAsyncComponent(() => import('./QueueDevToggle.vue'))
  : null;

const store = useAnnotationStore();

const taskIdInput = ref<string | number>('');
const causeInput = ref('');
const guideOpen = ref(false);

const reviewLoading = ref(false);
const reviewError = ref('');
const reviewItems = ref<ReviewDocumentItem[]>([]);

async function loadReviewDocuments(): Promise<void> {
  reviewLoading.value = true;
  reviewError.value = '';
  try {
    const data = await listReviewDocuments({
      taskId: parseOptionalTaskId(taskIdInput.value),
      cause: causeInput.value.trim() || undefined,
    });
    reviewItems.value = data.items;
  } catch (error: unknown) {
    reviewItems.value = [];
    reviewError.value =
      error instanceof ApiError
        ? getErrorMessage(error.code, error.message)
        : '加载负责的在办文书失败';
  } finally {
    reviewLoading.value = false;
  }
}

async function queryQueue(page = 1): Promise<void> {
  const parsedTask = parseOptionalTaskId(taskIdInput.value);
  await Promise.all([
    store.fetchAdjudicationQueue({
      page,
      size: store.queueSize,
      taskId: parsedTask,
      cause: causeInput.value.trim() || undefined,
    }),
    loadReviewDocuments(),
  ]);
}

function resetFilters(): void {
  taskIdInput.value = '';
  causeInput.value = '';
  void queryQueue(1);
}

onMounted(() => {
  void queryQueue(1);
});
</script>

<template>
  <main class="queue-page">
    <header class="queue-topbar">
      <div>
        <p class="queue-eyebrow">冲突裁定与统一切分工作区</p>
        <h1>待裁定文书队列</h1>
      </div>
      <div class="queue-actions">
        <RouterLink to="/adjudication/statistics" class="xl-btn xl-btn--sm">本人裁定质量统计</RouterLink>
        <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        <component :is="DevToggle" v-if="DevToggle" @toggled="queryQueue(1)" />
        <RouterLink to="/" class="xl-btn xl-btn--ghost xl-btn--sm">返回首页</RouterLink>
      </div>
    </header>

    <GlassCard title="筛选条件" subtitle="仅列出当前裁定者分配范围内的待裁定轮次" variant="subtle" padding="sm">
      <form class="filter-bar" @submit.prevent="queryQueue(1)">
        <label class="filter-field">
          <span>任务 ID</span>
          <input v-model="taskIdInput" type="number" min="1" placeholder="全部任务" />
        </label>
        <label class="filter-field filter-field--wide">
          <span>案由 / 案号关键词</span>
          <input v-model="causeInput" type="text" placeholder="如：买卖合同、苏01民初" />
        </label>
        <div class="filter-btns">
          <button type="submit" class="xl-btn xl-btn--primary xl-btn--sm">查询</button>
          <button type="button" class="xl-btn xl-btn--sm" @click="resetFilters">重置</button>
        </div>
      </form>
    </GlassCard>

    <GlassCard
      :title="`我负责的在办文书（共 ${reviewItems.length} 份）`"
      subtitle="按分配范围列出当前裁定责任人的文书；提交命题轮前先在此进入并确认统一切分"
      variant="elevated"
    >
      <p v-if="reviewError" class="queue-error" role="alert">{{ reviewError }}</p>
      <p v-else-if="reviewLoading" class="queue-empty">正在加载负责的在办文书…</p>
      <p v-else-if="reviewItems.length === 0" class="queue-empty">当前筛选条件下暂无负责的在办文书。</p>

      <div v-else class="table-wrap">
        <table class="queue-table">
          <thead>
            <tr>
              <th>任务 / 文书</th>
              <th>案号</th>
              <th>案由</th>
              <th>标注员数</th>
              <th>统一切分</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="doc in reviewItems" :key="`review-${doc.taskId}-${doc.docId}`">
              <td class="mono">#{{ doc.taskId }} / #{{ doc.docId }}</td>
              <td class="mono">{{ doc.caseNo || '—' }}</td>
              <td>{{ doc.cause }}</td>
              <td>{{ doc.annotatorCount }}</td>
              <td>
                <span v-if="doc.segmentVersionId !== null" class="progress-pill progress-pill--ready">
                  已发布 #{{ doc.segmentVersionId }}
                </span>
                <span v-else class="progress-pill">待确认</span>
              </td>
              <td>
                <RouterLink
                  :to="
                    doc.segmentVersionId === null
                      ? `/adjudication/${doc.docId}?stage=segmentation`
                      : `/adjudication/${doc.docId}`
                  "
                  class="xl-btn xl-btn--primary xl-btn--sm"
                >
                  {{ doc.segmentVersionId === null ? '确认统一切分' : '进入裁定工作台' }}
                </RouterLink>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </GlassCard>

    <GlassCard
      :title="`待裁定清单（共 ${store.queueTotal} 条）`"
      subtitle="点击右侧按钮进入该文书的冲突裁定工作区"
      variant="elevated"
    >
      <p v-if="store.queueError" class="queue-error" role="alert">{{ store.queueError }}</p>
      <p v-else-if="store.queueLoading" class="queue-empty">正在加载待裁定清单…</p>
      <p v-else-if="store.queueItems.length === 0" class="queue-empty">当前筛选条件下暂无待裁定文书。</p>

      <div v-else class="table-wrap">
        <table class="queue-table">
          <thead>
            <tr>
              <th>任务 / 文书</th>
              <th>案号</th>
              <th>案由</th>
              <th>当前轮次</th>
              <th>统一文本版本</th>
              <th>提交进度</th>
              <th>最近提交时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in store.queueItems" :key="`${item.taskId}-${item.docId}-${item.round}`">
              <td class="mono">#{{ item.taskId }} / #{{ item.docId }}</td>
              <td class="mono">{{ item.caseNo || '—' }}</td>
              <td>{{ item.cause }}</td>
              <td>
                <span class="round-pill">
                  {{ item.round === AnnotationRound.RELATION ? '关系轮' : '命题轮' }}
                </span>
              </td>
              <td class="mono">{{ item.uniformTextVersion || '待对齐' }}</td>
              <td>
                <span
                  class="progress-pill"
                  :class="{ 'progress-pill--ready': item.submittedCount >= item.assignedCount }"
                >
                  {{ item.submittedCount }} / {{ item.assignedCount }}
                </span>
              </td>
              <td class="mono">{{ item.latestSubmittedAt }}</td>
              <td>
                <RouterLink
                  :to="`/adjudication/${item.docId}?round=${item.round === AnnotationRound.RELATION ? 2 : 1}`"
                  class="xl-btn xl-btn--primary xl-btn--sm"
                >
                  进入裁定
                </RouterLink>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </GlassCard>

    <GuideDrawer v-model="guideOpen" />
  </main>
</template>

<style scoped>
.queue-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.queue-topbar {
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

.queue-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: var(--brand-600);
}

.queue-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
}

.queue-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-3);
}

.filter-field {
  display: grid;
  gap: 4px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.filter-field input {
  width: 140px;
  padding: 6px 10px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  font-size: var(--text-sm);
}

.filter-field--wide input {
  width: 240px;
}

.filter-btns {
  display: flex;
  gap: var(--space-2);
}

.queue-error {
  margin: 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
  font-size: var(--text-sm);
}

.queue-empty {
  margin: 0;
  padding: var(--space-6);
  text-align: center;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.table-wrap {
  overflow-x: auto;
}

.queue-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-sm);
}

.queue-table th {
  text-align: left;
  padding: 10px 12px;
  border-bottom: 1px solid var(--border-glass-strong);
  color: var(--brand-900);
  font-size: var(--text-xs);
  font-weight: 600;
  white-space: nowrap;
}

.queue-table td {
  padding: 11px 12px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-primary);
  vertical-align: middle;
}

.mono {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.round-pill {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-200);
  background: var(--brand-100);
  color: var(--brand-700);
  font-size: var(--text-xs);
  font-weight: 600;
}

.progress-pill {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.progress-pill--ready {
  border-color: var(--semantic-success-border);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}
</style>
