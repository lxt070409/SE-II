<script setup lang="ts">
import { ref } from 'vue';
import { GlassCard, Modal, useToast } from '@/components';
import { useAdjudicationStore } from '@/stores/adjudication';

const store = useAdjudicationStore();
const toast = useToast();
const confirmOpen = ref(false);

function openPublishConfirm(): void {
  if (!store.selectedCandidate) {
    toast.error('请先选择一份候选切分');
    return;
  }
  confirmOpen.value = true;
}

async function confirmPublish(): Promise<void> {
  confirmOpen.value = false;
  const ok = await store.publishSelectedSegmentation();
  if (ok) {
    toast.success(`统一切分已发布（version #${store.segPublishedVersionId}）`);
  } else if (store.segError) {
    toast.error(store.segError);
  }
}
</script>

<template>
  <section class="seg-stage">
    <p v-if="store.segError" class="seg-banner seg-banner--error" role="alert">
      {{ store.segError }}
    </p>
    <p v-if="store.segStatusMessage" class="seg-banner seg-banner--success" role="status">
      {{ store.segStatusMessage }}
    </p>

    <GlassCard
      title="一、统一切分候选比对与发布"
      :subtitle="
        store.segConsistency === null
          ? '仅两名标注员时显示切分一致率（仅供参考，不自动采用）'
          : `切分一致率 ${store.segConsistency}%（仅供参考，不自动采用）`
      "
      variant="elevated"
    >
      <template #actions>
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :disabled="store.segLoading"
          @click="store.loadSegmentationStage()"
        >
          {{ store.segLoading ? '刷新中…' : '刷新候选' }}
        </button>
      </template>

      <p v-if="store.segLoading" class="seg-desc">正在加载各标注员的候选切分…</p>
      <div v-else-if="store.segAlreadyPublished" class="seg-done-box">
        <p class="seg-desc">
          当前文书的统一切分已锁定{{ store.segPublishedVersionId ? `（切分版本 #${store.segPublishedVersionId}）` : '' }}。
          标注员完成命题轮提交后，请切换至上方「② 第一轮 · 命题轮裁定」开展多版本比对。
        </p>
      </div>
      <p v-else-if="store.segCandidates.length === 0 && !store.segError" class="seg-desc">
        暂无可发布的候选切分；请确认全部标注员已保存命题轮切分草稿，且当前文书尚未发布或冻结。
      </p>
      <template v-else-if="store.segCandidates.length > 0">
        <div class="candidate-list">
          <label
            v-for="c in store.segCandidates"
            :key="c.annotatorId"
            class="candidate-item"
            :class="{ 'candidate-item--active': store.selectedAnnotatorId === c.annotatorId }"
          >
            <input
              v-model="store.selectedAnnotatorId"
              type="radio"
              name="segmentation-candidate"
              :value="c.annotatorId"
              :disabled="store.segPublishing || store.segAlreadyPublished"
            />
            <div class="candidate-body">
              <div class="candidate-head">
                <strong>标注员 #{{ c.annotatorId }}</strong>
                <span class="candidate-meta">草稿版本 v{{ c.version }} · {{ c.segments.length }} 个片段</span>
              </div>
              <div class="segment-chips">
                <span v-for="(seg, idx) in c.segments" :key="seg.id" class="segment-chip">
                  #{{ idx + 1 }} [{{ seg.charStart }}, {{ seg.charEnd }})
                </span>
              </div>
            </div>
          </label>
        </div>

        <div class="publish-bar">
          <p class="seg-desc">
            发布后统一切分立即锁定，标注员草稿中范围未变化的命题标注将保留；范围变化的片段需重新标注。
            发布前请人工核对所选候选；若期间候选版本发生变化将拒绝发布。
          </p>
          <button
            type="button"
            class="xl-btn xl-btn--primary"
            :disabled="
              store.segLoading ||
              store.segPublishing ||
              store.segCandidates.length === 0 ||
              store.segAlreadyPublished
            "
            @click="openPublishConfirm"
          >
            {{ store.segPublishing ? '发布中…' : '发布统一切分' }}
          </button>
        </div>
      </template>
    </GlassCard>

    <Modal
      v-model="confirmOpen"
      title="确认发布统一切分？"
      :description="
        store.selectedCandidate
          ? `将采用标注员 #${store.selectedCandidate.annotatorId} 的 v${store.selectedCandidate.version} 切分（${store.selectedCandidate.segments.length} 个片段）。发布后不可修改，且会锁定全部标注员的切分。`
          : ''
      "
      tone="danger"
      confirm-text="确认发布"
      @confirm="confirmPublish"
    />
  </section>
</template>

<style scoped>
.seg-stage {
  display: grid;
  gap: var(--space-4);
}

.seg-banner {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.seg-banner--error {
  border: 1px solid var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.seg-banner--success {
  border: 1px solid var(--semantic-success-border);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}

.seg-desc {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: 1.7;
}

.seg-done-box {
  padding: var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-success-border);
  background: var(--semantic-success-bg);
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
  background: var(--brand-50);
  box-shadow: 0 0 0 1px var(--brand-600);
}

.candidate-body {
  display: grid;
  gap: 6px;
  min-width: 0;
  flex: 1;
}

.candidate-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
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

.publish-bar .seg-desc {
  flex: 1 1 360px;
}
</style>
