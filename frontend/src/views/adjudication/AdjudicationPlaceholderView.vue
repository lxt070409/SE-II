<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import { GlassCard, GuideDrawer, Modal, useToast } from '@/components';
import {
  listSegmentationCandidates,
  publishSegmentation,
  type SegmentationCandidate,
} from '@/api/annotation';
import { ApiError } from '@/api/http';
import { getErrorMessage } from '@/api/errorMessages';

const route = useRoute();
const toast = useToast();

const docId = computed(() => Number(route.params.docId));
const guideOpen = ref(false);
const freezeModalOpen = ref(false);
const loading = ref(false);
const publishing = ref(false);
const error = ref('');
const candidates = ref<SegmentationCandidate[]>([]);
const consistency = ref<number | null>(null);
const selectedAnnotatorId = ref<number | null>(null);
const confirmOpen = ref(false);
const publishedVersionId = ref<number | null>(null);

const selected = computed(
  () => candidates.value.find((c) => c.annotatorId === selectedAnnotatorId.value) ?? null,
);

function errorText(e: unknown): string {
  if (e instanceof ApiError) {
    return getErrorMessage(e.code, e.message);
  }
  return '请求失败，请稍后重试';
}

async function loadCandidates(): Promise<void> {
  if (!Number.isFinite(docId.value) || docId.value <= 0) {
    error.value = '无效的文书编号';
    return;
  }
  loading.value = true;
  error.value = '';
  try {
    const data = await listSegmentationCandidates(docId.value);
    candidates.value = data.candidates;
    consistency.value = data.consistency;
    selectedAnnotatorId.value = data.candidates.length ? data.candidates[0].annotatorId : null;
    publishedVersionId.value = null;
  } catch (e: unknown) {
    candidates.value = [];
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}

function openPublishConfirm(): void {
  if (!selected.value) {
    toast.error('请先选择一份候选切分');
    return;
  }
  confirmOpen.value = true;
}

async function confirmPublish(): Promise<void> {
  const chosen = selected.value;
  if (!chosen) return;
  confirmOpen.value = false;
  publishing.value = true;
  error.value = '';
  try {
    const expectedVersions: Record<string, number> = {};
    for (const c of candidates.value) {
      expectedVersions[String(c.annotatorId)] = c.version;
    }
    const res = await publishSegmentation(docId.value, {
      expectedVersions,
      segments: chosen.segments,
    });
    publishedVersionId.value = res.segmentVersionId;
    toast.success(`统一切分已发布（version #${res.segmentVersionId}）`);
  } catch (e: unknown) {
    error.value = errorText(e);
    toast.error(error.value);
  } finally {
    publishing.value = false;
  }
}

function confirmFreeze(): void {
  freezeModalOpen.value = false;
  toast.success('已触发冻结确认演示（M3 将接入 C 域 adjudication.freeze）');
}

watch(docId, () => {
  void loadCandidates();
}, { immediate: true });
</script>

<template>
  <main class="adj-page">
    <header class="adj-topbar">
      <div>
        <p class="adj-eyebrow">P2 标注交接 · UC-07 统一切分确认（API：B 域）</p>
        <h1>统一切分发布 <span class="adj-doc">文书 #{{ docId }}</span></h1>
      </div>
      <div class="adj-actions">
        <button type="button" class="xl-btn xl-btn--sm" :disabled="loading" @click="loadCandidates">
          刷新候选
        </button>
        <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        <RouterLink to="/adjudication" class="xl-btn xl-btn--ghost xl-btn--sm">返回待裁定队列</RouterLink>
      </div>
    </header>

    <p v-if="error" class="adj-error" role="alert">{{ error }}</p>
    <p v-if="publishedVersionId !== null" class="adj-success" role="status">
      统一切分已发布（切分版本 #{{ publishedVersionId }}）。标注员可继续完成并提交命题轮；
      关系轮需在命题轮冻结后由裁定流程开启（M3）。
    </p>

    <GlassCard
      title="候选切分"
      :subtitle="consistency === null ? '仅两名标注员时显示切分一致率（仅供参考，不自动采用）' : `切分一致率 ${consistency}%（仅供参考，不自动采用）`"
      variant="elevated"
    >
      <p v-if="loading" class="adj-desc">正在加载候选切分…</p>
      <p v-else-if="candidates.length === 0 && !error" class="adj-desc">
        暂无可发布的候选切分；请确认标注员已保存命题轮草稿，且当前文书未发布或冻结。
      </p>
      <div v-else class="candidate-list">
        <label
          v-for="c in candidates"
          :key="c.annotatorId"
          class="candidate-item"
          :class="{ 'candidate-item--active': selectedAnnotatorId === c.annotatorId }"
        >
          <input
            v-model="selectedAnnotatorId"
            type="radio"
            name="segmentation-candidate"
            :value="c.annotatorId"
            :disabled="publishing || publishedVersionId !== null"
          />
          <div class="candidate-body">
            <strong>标注员 #{{ c.annotatorId }}</strong>
            <span class="candidate-meta">草稿版本 v{{ c.version }} · {{ c.segments.length }} 个片段</span>
            <div class="segment-chips">
              <span v-for="(seg, idx) in c.segments" :key="seg.id" class="segment-chip">
                #{{ idx + 1 }} [{{ seg.charStart }}, {{ seg.charEnd }})
              </span>
            </div>
          </div>
        </label>
      </div>
      <div class="publish-bar">
        <p class="adj-desc">
          发布后统一切分锁定，标注员命题草稿中范围未变化的命题标记将保留；范围变化的片段需重新标注。
          发布前请人工核对所选候选；如候选版本已变化将拒绝发布（4002）。
        </p>
        <button
          type="button"
          class="xl-btn xl-btn--primary"
          :disabled="loading || publishing || candidates.length === 0 || publishedVersionId !== null"
          @click="openPublishConfirm"
        >
          {{ publishing ? '发布中…' : '发布统一切分' }}
        </button>
      </div>
    </GlassCard>

    <GlassCard
      title="后续裁定流程（M3）"
      subtitle="消费 C 域 adjudication.compare / decide / freeze"
      variant="subtle"
    >
      <p class="adj-desc">
        命题轮比对与冻结完成后，由裁定流程开启关系轮；关系轮提交后再次进入比对并冻结定稿。
        本页仅负责 M2 的统一切分确认，不自动采用任何候选切分。
      </p>
    </GlassCard>

    <GuideDrawer v-model="guideOpen" />

    <Modal
      v-model="confirmOpen"
      title="确认发布统一切分？"
      :description="selected ? `将采用标注员 #${selected.annotatorId} 的 v${selected.version} 切分（${selected.segments.length} 个片段）。发布后不可修改，且会锁定全部标注员的切分。` : ''"
      tone="danger"
      confirm-text="确认发布"
      @confirm="confirmPublish"
    />
    <Modal
      v-model="freezeModalOpen"
      title="确认冻结并定稿？"
      description="冻结操作不可逆。"
      tone="danger"
      confirm-text="确认不可逆冻结"
      @confirm="confirmFreeze"
    />
  </main>
</template>

<style scoped>
.adj-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.adj-topbar {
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

.adj-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  color: var(--brand-600);
}

.adj-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.adj-doc {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--text-muted);
}

.adj-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.adj-desc {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: 1.75;
}

.adj-error,
.adj-success {
  margin: 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  font-size: var(--text-sm);
}

.adj-error {
  border: 1px solid var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.adj-success {
  border: 1px solid var(--semantic-success-border);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}

.candidate-list {
  display: grid;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.candidate-item {
  display: flex;
  gap: var(--space-3);
  align-items: flex-start;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  cursor: pointer;
}

.candidate-item--active {
  border-color: var(--brand-600);
  box-shadow: 0 0 0 1px var(--brand-600);
}

.candidate-body {
  display: grid;
  gap: 6px;
  min-width: 0;
}

.candidate-meta {
  font-size: var(--text-xs);
  color: var(--text-muted);
  font-family: var(--font-mono);
}

.segment-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.segment-chip {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-200);
  background: var(--brand-50);
  color: var(--brand-700);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.publish-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.publish-bar .adj-desc {
  flex: 1 1 360px;
}
</style>
