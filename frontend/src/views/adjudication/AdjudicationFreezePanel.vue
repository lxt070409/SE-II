<script setup lang="ts">
import { GlassCard } from '@/components';
import ArgumentDiagram from '@/components/diagram/ArgumentDiagram.vue';
import { useAdjudicationStore } from '@/stores/adjudication';
import { NON_PROPOSITION_CODES } from '@/utils/adjudicationRules';
import { formatServerStageLabel } from '@/utils/adjudicationState';
import DocumentExportPanel from './DocumentExportPanel.vue';

defineProps<{
  docId: number;
}>();

const emit = defineEmits<{
  'open-freeze-modal': [];
}>();

const store = useAdjudicationStore();
</script>

<template>
  <section class="freeze-stage">
    <GlassCard
      variant="elevated"
      title="最终冻结定稿"
      subtitle="仅在第二轮关系裁定全部收齐、全量核验通过且无未决分歧后开放，冻结后将生成不可变定稿快照且不可撤销"
    >
      <div class="checklist-row">
        <span
          class="check-pill"
          :class="
            store.isFrozen || store.round2Comparison?.stage === 'RELATION_ADJUDICATION'
              ? 'check-pill--ok'
              : 'check-pill--pending'
          "
        >
          {{ store.isFrozen || store.round2Comparison?.stage === 'RELATION_ADJUDICATION' ? '✓' : '○' }}
          服务端阶段：{{
            formatServerStageLabel(
              store.isFrozen
                ? store.serverStage
                : store.round2Comparison
                  ? store.round2Comparison.stage
                  : store.serverStage,
            )
          }}
        </span>

        <span
          class="check-pill"
          :class="
            store.round2Completeness.isComplete ? 'check-pill--ok' : 'check-pill--pending'
          "
        >
          {{ store.round2Completeness.isComplete ? '✓' : '○' }} 第二轮提交：{{ store.round2Completeness.label }}
        </span>

        <span
          class="check-pill"
          :class="store.round2FullItemsComplete ? 'check-pill--ok' : 'check-pill--pending'"
        >
          {{
            store.round2FullItemsComplete
              ? '✓ 全量关系已完整核验'
              : store.round2FullItemsState.status === 'loading'
                ? '○ 正在加载全量关系…'
                : '○ 全量关系加载失败或不完整'
          }}
        </span>

        <span
          class="check-pill"
          :class="
            store.isFrozen ||
            (store.round2Comparison !== null &&
              store.round2Comparison.stage === 'RELATION_ADJUDICATION' &&
              store.round2Comparison.adjudicable === true &&
              store.round2Comparison.remainingCount === 0)
              ? 'check-pill--ok'
              : 'check-pill--pending'
          "
        >
          <template v-if="store.round2Comparison === null">○ 第二轮关系尚未提交</template>
          <template v-else-if="store.isFrozen">✓ 文书已完成最终冻结</template>
          <template
            v-else-if="
              store.round2Comparison.stage === 'RELATION_ADJUDICATION' &&
              store.round2Comparison.adjudicable === true &&
              store.round2Comparison.remainingCount === 0
            "
          >
            {{ store.round2ZeroConflict ? '✓ 第二轮全员一致（零分歧）' : '✓ 服务端已确认第二轮未决清零' }}
          </template>
          <template v-else-if="store.round2Comparison.remainingCount !== null && store.round2Comparison.remainingCount > 0">
            ○ 第二轮剩余未决 {{ store.round2Comparison.remainingCount }} 项
          </template>
          <template v-else>
            ○ 第二轮权威阶段/未决字段待核验
          </template>
        </span>

        <span
          class="check-pill"
          :class="
            store.dirtyItemKeysByRound[2].length === 0 ? 'check-pill--ok' : 'check-pill--pending'
          "
        >
          {{
            store.dirtyItemKeysByRound[2].length === 0
              ? '✓ 无未保存修改'
              : `○ 存在 ${store.dirtyItemKeysByRound[2].length} 项未保存修改`
          }}
        </span>

        <span
          v-if="store.incompleteIdentityRelations.length > 0"
          class="check-pill check-pill--pending"
        >
          ○ {{ store.incompleteIdentityRelations.length }} 条同一关系成员数据缺失
        </span>

        <span
          v-if="store.unverifiedSubmitByRound[2]"
          class="check-pill check-pill--pending"
        >
          ○ 存在断网结果未知批次，请先刷新核实
        </span>
      </div>

      <ul
        v-if="!store.isFrozen && !store.canFinalFreeze && store.freezeReadiness.reasons.length > 0"
        class="block-reasons"
      >
        <li v-for="(reason, idx) in store.freezeReadiness.reasons" :key="idx">{{ reason }}</li>
      </ul>

      <p v-if="store.freezeUnavailableNotice" class="freeze-warn-note" role="status">
        {{ store.freezeUnavailableNotice }}
      </p>

      <div class="freeze-cta-row">
        <p class="freeze-desc">
          冻结完成后将展示服务端返回的定稿快照编号、统计数量与内容校验摘要，并自动切换为只读浏览视图。
        </p>
        <div class="freeze-cta-actions">
          <button
            v-if="!store.round2FullItemsComplete && (store.round2Comparison !== null || store.round2FullItemsState.status === 'failed')"
            type="button"
            class="xl-btn xl-btn--sm"
            :disabled="store.round2FullItemsState.status === 'loading'"
            @click="store.retryFullItemsLoad(2)"
          >
            重试全量比对
          </button>
          <button
            type="button"
            class="xl-btn xl-btn--danger"
            :disabled="!store.canFinalFreeze"
            :title="store.canFinalFreeze ? '发起最终冻结确认' : store.freezeDisabledReason"
            @click="emit('open-freeze-modal')"
          >
            {{ store.isFrozen ? '文书已冻结定稿' : '发起最终冻结确认' }}
          </button>
        </div>
      </div>
    </GlassCard>

    <!-- UC-17：单文书定稿导出（仅已最终冻结文书开放） -->
    <DocumentExportPanel
      v-if="store.isFrozen"
      :doc-id="docId"
      :doc-no="store.comparison?.docNo ?? null"
    />

    <GlassCard
      v-if="store.diagramState.canRenderDiagram"
      variant="subtle"
      title="定稿论证结构图示（只读预览）"
      subtitle="展示当前有效命题与论证关系结构"
    >
      <ArgumentDiagram
        :propositions="store.diagramState.propositions"
        :relations="store.diagramState.relations"
        :non-proposition-codes="NON_PROPOSITION_CODES"
        :doc-label="`frozen-doc-${docId}`"
      />
    </GlassCard>

    <GlassCard
      v-else-if="store.diagramState.notice"
      variant="subtle"
      class="notice-card"
      title="论证结构图示暂不可用"
    >
      <div class="notice-row">
        <p class="freeze-desc">{{ store.diagramState.notice }}</p>
        <button
          v-if="store.diagramState.status === 'full_items_incomplete'"
          type="button"
          class="xl-btn xl-btn--sm"
          @click="store.retryFullItemsLoad(2)"
        >
          重试全量比对
        </button>
      </div>
    </GlassCard>
  </section>
</template>

<style scoped>
.freeze-stage {
  display: grid;
  gap: var(--space-4);
}

.checklist-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.check-pill {
  padding: 3px 10px;
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  font-weight: 600;
}

.check-pill--ok {
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
  border: 1px solid var(--semantic-success-border);
}

.check-pill--pending {
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  border: 1px solid var(--semantic-warning-border);
}

.block-reasons {
  margin: 0 0 var(--space-3);
  padding: var(--space-3) var(--space-4) var(--space-3) var(--space-6);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  font-size: var(--text-xs);
  line-height: 1.65;
  display: grid;
  gap: 4px;
}

.freeze-warn-note {
  margin: 0 0 var(--space-3);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  font-size: var(--text-xs);
}

.freeze-cta-row,
.notice-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.freeze-cta-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.freeze-desc {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: 1.7;
  flex: 1 1 360px;
}

.notice-card {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
}
</style>
