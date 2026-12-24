<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue';
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router';
import { AdjudicationDecisionItem, FreezeVO } from '@/api/adjudication';
import { GlassCard, GuideDrawer, Modal, useToast } from '@/components';
import ArgumentDiagram from '@/components/diagram/ArgumentDiagram.vue';
import { useAdjudicationStore, type AdjudicationStage } from '@/stores/adjudication';
import {
  MAX_COMMENT_LENGTH,
  MAX_DECISIONS_PER_BATCH,
  NON_PROPOSITION_CODES,
} from '@/utils/adjudicationRules';
import {
  formatIntervalIssueLabel,
  formatServerStageLabel,
} from '@/utils/adjudicationState';
import { createWorkbenchLeaveGuard } from '@/utils/workbenchLeaveGuard';
import AdjudicationFreezePanel from './AdjudicationFreezePanel.vue';
import AdjudicationItemCard from './AdjudicationItemCard.vue';
import UniformSegmentationPanel from './UniformSegmentationPanel.vue';

const DevBar =
  import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false'
    ? defineAsyncComponent(() => import('./AdjudicationDevBar.vue'))
    : null;

const route = useRoute();
const store = useAdjudicationStore();
const toast = useToast();

const guideOpen = ref(false);
const propFreezeModalOpen = ref(false);
const freezeModalOpen = ref(false);
const refreshConfirmOpen = ref(false);
const freezeComment = ref('');
const selectedDiagramPropId = ref<string | null>(null);
const selectedDiagramRelId = ref<string | null>(null);

const parsedDocId = computed(() => {
  const raw = Number(route.params.docId);
  return Number.isInteger(raw) && raw >= 1 ? raw : 0;
});

const leaveGuard = createWorkbenchLeaveGuard({
  isReady: () => store.ready && !store.isFrozen,
  hasUnsavedChanges: () => store.hasUnsavedChanges,
  isSaving: () => store.submitting,
  hasConflict: () => false,
  saveAllDirty: async () => {
    if (store.dirtyItemKeysByRound[2].length > 0 && !store.isFrozen) {
      store.activeStage = 'RELATION';
      return store.submitActiveRoundDecisions({ itemKeys: store.dirtyItemKeysByRound[2] });
    }
    if (store.dirtyItemKeysByRound[1].length > 0 && !store.isRound1Historical && !store.isFrozen) {
      store.activeStage = 'PROPOSITION';
      return store.submitActiveRoundDecisions({ itemKeys: store.dirtyItemKeysByRound[1] });
    }
    return true;
  },
});
const leaveModalOpen = leaveGuard.modalOpen;
const leaveSaving = leaveGuard.savingBeforeLeave;

function onWindowBeforeUnload(event: BeforeUnloadEvent): void {
  leaveGuard.handleBeforeUnload(event);
}

onMounted(() => {
  window.addEventListener('beforeunload', onWindowBeforeUnload);
});

onUnmounted(() => {
  window.removeEventListener('beforeunload', onWindowBeforeUnload);
});

onBeforeRouteLeave(() => leaveGuard.requestNavigation());

/** 保护所有会触发重建工作区的路由变更（包括跨文书切换与同文书 query 切换 stage/round）。 */
onBeforeRouteUpdate((to, from) => {
  const sameDoc = to.params.docId === from.params.docId;
  const sameStage = String(to.query.stage ?? '') === String(from.query.stage ?? '');
  const sameRound = String(to.query.round ?? '') === String(from.query.round ?? '');
  if (sameDoc && sameStage && sameRound) {
    return true;
  }
  return leaveGuard.requestNavigation();
});

async function handleLeaveSave(): Promise<void> {
  const ok = await leaveGuard.confirmSaveAndLeave();
  if (!ok) {
    toast.warning(store.lastError || '尚有未通过校验的裁定修改，已留在当前页面');
  }
}

function handleLeaveDiscard(): void {
  store.discardUnsavedChanges();
  leaveGuard.confirmDiscardAndLeave();
}

function handleLeaveCancel(): void {
  leaveGuard.cancelLeave();
}

const annotatorNameMap = computed(() => {
  const map = new Map<number, string>();
  for (const v of store.comparison?.versions ?? []) {
    map.set(v.versionId, v.annotatorName || `标注员 #${v.annotatorId}`);
  }
  return map;
});

const endpointOptions = computed(() => {
  const props = store.availablePropositionKeys.map((k) => ({ key: k, label: `${k}（命题）` }));
  const rels = store.availableRelationKeys.map((k) => ({ key: k, label: `${k}（关系节点）` }));
  return [...props, ...rels];
});

const isActiveZeroConflict = computed(() =>
  store.activeStage === 'RELATION' ? store.round2ZeroConflict : store.round1ZeroConflict,
);

const activeRawConflicts = computed(() =>
  store.activeStage === 'RELATION' ? store.round2RawConflicts : store.round1RawConflicts,
);

const activeRemainingConflicts = computed(() =>
  store.activeStage === 'RELATION'
    ? store.round2RemainingConflicts
    : store.round1RemainingConflicts,
);

const activeSelectedSet = computed(() => new Set(store.activeSelectedKeys));
const activeDirtySet = computed(() => new Set(store.activeDirtyKeys));

const selectedDirtyKeys = computed(() =>
  store.activeSelectedKeys.filter((k) => activeDirtySet.value.has(k)),
);

const showReloadHistoryHint = computed(
  () =>
    !store.isFrozen &&
    !store.isActiveRoundReadOnly &&
    store.comparison !== null &&
    store.comparison.summary.conflictItems > 0 &&
    Object.keys(store.activeSubmittedDecisions).length === 0,
);

function formatTaskStatusLabel(status: FreezeVO.taskStatus | null): string {
  switch (status) {
    case FreezeVO.taskStatus.ACTIVE:
      return '任务进行中（ACTIVE）';
    case FreezeVO.taskStatus.FROZEN:
      return '任务已全部冻结（FROZEN）';
    case FreezeVO.taskStatus.DRAFT:
      return '草稿（DRAFT）';
    case FreezeVO.taskStatus.ARCHIVED:
      return '已归档（ARCHIVED）';
    default:
      return '—';
  }
}

function parseRouteHint(): { stage?: AdjudicationStage; round?: 1 | 2 } {
  const stageParam = String(route.query.stage ?? '').toUpperCase();
  const roundParam = Number(route.query.round);
  const stage: AdjudicationStage | undefined =
    stageParam === 'SEGMENTATION' ||
    stageParam === 'PROPOSITION' ||
    stageParam === 'RELATION' ||
    stageParam === 'FREEZE'
      ? (stageParam as AdjudicationStage)
      : undefined;
  const round: 1 | 2 | undefined = roundParam === 1 ? 1 : roundParam === 2 ? 2 : undefined;
  return { stage, round };
}

async function initWorkspace(): Promise<void> {
  if (parsedDocId.value <= 0) {
    toast.error('无效的文书编号');
    return;
  }
  selectedDiagramPropId.value = null;
  selectedDiagramRelId.value = null;
  await store.loadWorkspace(parsedDocId.value, parseRouteHint());
}

function handleRefreshClick(): void {
  if (store.hasUnsavedChanges && !store.isFrozen) {
    refreshConfirmOpen.value = true;
    return;
  }
  void initWorkspace();
}

function confirmRefreshDiscard(): void {
  refreshConfirmOpen.value = false;
  void initWorkspace();
}

watch(
  [parsedDocId, () => route.query.stage, () => route.query.round],
  () => {
    void initWorkspace();
  },
  { immediate: true },
);

async function selectStage(stage: AdjudicationStage): Promise<void> {
  store.activeStage = stage;
  if (stage === 'SEGMENTATION') {
    await store.loadSegmentationStage(parsedDocId.value);
    return;
  }
  if (stage === 'PROPOSITION' && !store.round1Comparison) {
    try {
      await store.loadComparison(parsedDocId.value, {
        round: 1,
        includeUnchanged: store.includeUnchanged,
        preserveOtherRound: true,
      });
    } catch {
      toast.warning(store.lastError || '命题轮尚无可比对的提交记录');
    }
    return;
  }
  if (stage === 'RELATION' && !store.round2Comparison) {
    try {
      await store.loadComparison(parsedDocId.value, {
        round: 2,
        includeUnchanged: store.includeUnchanged,
        preserveOtherRound: true,
      });
    } catch {
      toast.warning(store.lastError || '关系轮尚未开启或尚无提交记录');
    }
  }
}

async function toggleIncludeUnchanged(checked: boolean): Promise<void> {
  const r = store.activeRound;
  try {
    await store.loadComparison(parsedDocId.value, {
      round: r,
      includeUnchanged: checked,
      preserveOtherRound: true,
    });
  } catch {
    toast.error(store.lastError);
  }
}

function getGroupInfo(itemKey: string): { keys: string[]; isAuthoritative: boolean } {
  if (store.activeStage !== 'PROPOSITION') return { keys: [], isAuthoritative: false };
  const g = store.round1Coverage.groupByItemKey.get(itemKey);
  return g && g.itemKeys.length > 1
    ? { keys: g.itemKeys, isAuthoritative: g.isAuthoritative }
    : { keys: [], isAuthoritative: false };
}

function selectSourceVersion(itemKey: string, versionId: number): void {
  store.updateDraftDecision(itemKey, {
    decision: AdjudicationDecisionItem.decision.SELECT_VERSION,
    sourceVersionId: versionId,
  });
}

async function handleSubmitDecisions(itemKeys?: string[]): Promise<void> {
  const ok = await store.submitActiveRoundDecisions(itemKeys ? { itemKeys } : undefined);
  if (ok) {
    const res = store.lastRoundResult;
    const progress = store.batchProgress;
    const batchTip =
      progress && progress.totalBatches > 1
        ? `已分 ${progress.totalBatches} 批保存共 ${progress.succeededItems} 项，`
        : '';
    toast.success(
      `${batchTip}本轮裁定已保存（已裁 ${res?.decidedCount ?? 0} 项，剩余未决 ${res?.remainingCount ?? 0} 项）`,
    );
  } else {
    toast.warning(store.lastError || '提交裁定未通过校验');
  }
}

function openPropFreezeModal(): void {
  if (!store.canFreezePropositions) {
    toast.warning(store.propositionFreezeDisabledReason || '当前条件尚不满足第一轮命题定稿要求');
    return;
  }
  propFreezeModalOpen.value = true;
}

async function confirmPropFreeze(): Promise<void> {
  propFreezeModalOpen.value = false;
  const ok = await store.freezeCurrentPropositions();
  if (ok) {
    const info = store.propositionFreezeInfo;
    toast.success(
      `第一轮命题已定稿（版本 #${info?.propSetVersionId ?? '—'}，共 ${info?.propositionCount ?? 0} 条命题），已开启第二轮关系标注`,
    );
  } else {
    toast.error(store.lastError || '第一轮命题定稿失败');
  }
}

async function handleRelationOpenedFromDev(): Promise<void> {
  try {
    await store.loadComparison(parsedDocId.value, {
      round: 2,
      includeUnchanged: store.includeUnchanged,
      preserveOtherRound: true,
    });
  } catch {
    toast.error(store.lastError);
  }
}

function openFreezeModal(): void {
  if (!store.canFinalFreeze) {
    toast.warning(store.freezeDisabledReason || '当前条件尚不满足最终冻结要求');
    return;
  }
  freezeModalOpen.value = true;
}

async function confirmFreeze(): Promise<void> {
  freezeModalOpen.value = false;
  const comment = freezeComment.value.trim();
  const ok = await store.freezeCurrentDocument(comment ? { comment } : {});
  if (ok) {
    freezeComment.value = '';
    toast.success('文书已最终冻结定稿，不可变快照已生成并切换为只读视图');
  } else {
    toast.error(store.lastError || '冻结定稿失败');
  }
}
</script>

<template>
  <main class="adj-page">
    <header class="adj-topbar">
      <div>
        <p class="adj-eyebrow">
          冲突裁定工作台 · 文书 {{ store.comparison?.docNo || `#${parsedDocId}` }}
        </p>
        <h1>
          多版本比对与冲突裁定
          <span v-if="store.activeStage === 'SEGMENTATION'" class="adj-pill">阶段 1 · 统一切分</span>
          <span v-else-if="store.activeStage === 'PROPOSITION'" class="adj-pill">
            第一轮 · 命题轮{{ store.isRound1Historical ? '（已定稿只读）' : '' }}
          </span>
          <span v-else-if="store.activeStage === 'RELATION'" class="adj-pill">
            第二轮 · 关系轮{{ store.isFrozen ? '（已冻结只读）' : '' }}
          </span>
          <span v-if="store.isFrozen" class="adj-pill adj-pill--frozen">文书已冻结定稿 · 只读</span>
          <span v-else-if="store.isAwaitingRelationSubmission" class="adj-pill">
            命题已定稿 · 等待关系提交
          </span>
          <span v-else-if="store.hasUnsavedChanges" class="adj-pill adj-pill--dirty">
            存在未保存修改
          </span>
        </h1>
      </div>

      <div class="adj-actions">
        <component
          :is="DevBar"
          v-if="DevBar"
          :doc-id="parsedDocId"
          :can-simulate-relation-submit="store.isAwaitingRelationSubmission"
          :is-frozen="store.isFrozen"
          @relation-submitted="handleRelationOpenedFromDev"
          @reset="initWorkspace"
        />
        <button type="button" class="xl-btn xl-btn--sm" :disabled="store.loading" @click="handleRefreshClick">
          刷新状态
        </button>
        <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        <button
          type="button"
          class="xl-btn xl-btn--danger xl-btn--sm"
          :disabled="!store.canFinalFreeze"
          :title="store.canFinalFreeze ? '第二轮关系裁定已满足全部条件，可发起最终冻结' : store.freezeDisabledReason"
          @click="openFreezeModal"
        >
          {{ store.isFrozen ? '已冻结定稿' : '最终冻结定稿' }}
        </button>
        <RouterLink to="/adjudication" class="xl-btn xl-btn--ghost xl-btn--sm">返回队列</RouterLink>
      </div>
    </header>

    <!-- 四阶段业务流程导航条 -->
    <nav class="stage-stepper" aria-label="裁定流程阶段">
      <button
        type="button"
        class="step-btn"
        :class="{
          'step-btn--active': store.activeStage === 'SEGMENTATION',
          'step-btn--done': store.segAlreadyPublished,
        }"
        @click="selectStage('SEGMENTATION')"
      >
        <span class="step-num">01</span>
        <span class="step-info">
          <strong>统一切分确认</strong>
          <small>{{ store.segAlreadyPublished ? '已发布锁定' : '候选切分比对' }}</small>
        </span>
      </button>

      <button
        type="button"
        class="step-btn"
        :class="{
          'step-btn--active': store.activeStage === 'PROPOSITION',
          'step-btn--done': store.isRound1Historical || store.round1RemainingConflicts === 0,
        }"
        @click="selectStage('PROPOSITION')"
      >
        <span class="step-num">02</span>
        <span class="step-info">
          <strong>第一轮 · 命题轮裁定</strong>
          <small>
            <template v-if="store.isAwaitingRelationSubmission">已定稿 · 待关系提交</template>
            <template v-else-if="store.isRound1Historical">已定稿（历史只读）</template>
            <template v-else-if="store.round1Comparison === null">等待命题提交</template>
            <template v-else-if="!store.round1Completeness.isComplete">{{ store.round1Completeness.label }}</template>
            <template v-else-if="store.round1ZeroConflict">全员一致 · 待显式定稿</template>
            <template v-else-if="store.round1RemainingConflicts === 0">分歧已清零 · 待定稿</template>
            <template v-else-if="store.round1RemainingConflicts !== null">剩余未决 {{ store.round1RemainingConflicts }} 项</template>
            <template v-else>原始分歧 {{ store.round1RawConflicts ?? 0 }} 项</template>
          </small>
        </span>
      </button>

      <button
        type="button"
        class="step-btn"
        :class="{
          'step-btn--active': store.activeStage === 'RELATION',
          'step-btn--done': store.isFrozen || (store.round2Comparison?.adjudicable === true && store.round2RemainingConflicts === 0),
        }"
        @click="selectStage('RELATION')"
      >
        <span class="step-num">03</span>
        <span class="step-info">
          <strong>第二轮 · 关系轮裁定</strong>
          <small>
            <template v-if="store.isFrozen">已最终冻结（只读）</template>
            <template v-else-if="store.isAwaitingRelationSubmission">等待标注员提交关系</template>
            <template v-else-if="store.round2Comparison === null">待第一轮定稿后开启</template>
            <template v-else-if="!store.round2Completeness.isComplete">{{ store.round2Completeness.label }}</template>
            <template v-else-if="store.round2ZeroConflict">全员一致 · 零分歧</template>
            <template v-else-if="store.round2RemainingConflicts === 0">分歧已清零</template>
            <template v-else-if="store.round2RemainingConflicts !== null">剩余未决 {{ store.round2RemainingConflicts }} 项</template>
            <template v-else>原始分歧 {{ store.round2RawConflicts ?? 0 }} 项</template>
          </small>
        </span>
      </button>

      <button
        type="button"
        class="step-btn"
        :class="{
          'step-btn--active': store.activeStage === 'FREEZE',
          'step-btn--done': store.isFrozen,
        }"
        @click="selectStage('FREEZE')"
      >
        <span class="step-num">04</span>
        <span class="step-info">
          <strong>最终冻结与只读视图</strong>
          <small>{{ store.isFrozen ? '不可变快照已锁定 · 可导出' : '第二轮完成后开放' }}</small>
        </span>
      </button>
    </nav>

    <!-- 冻结完成只读横幅（同时覆盖本次冻结与刷新重载后服务端返回 stage=FROZEN） -->
    <GlassCard
      v-if="store.isFrozen"
      variant="elevated"
      class="frozen-card"
      title="本文书已最终冻结定稿（不可变只读态）"
      subtitle="文书已完成最终定稿并永久锁定，不再允许任何标注、裁定或重复冻结写操作"
    >
      <div v-if="store.freezeInfo" class="freeze-meta-grid">
        <div class="meta-cell">
          <span>文书状态</span>
          <strong>已定稿冻结（只读）</strong>
        </div>
        <div class="meta-cell">
          <span>所属任务状态</span>
          <strong>{{ formatTaskStatusLabel(store.freezeInfo.taskStatus) }}</strong>
        </div>
        <div class="meta-cell">
          <span>定稿快照编号</span>
          <strong>#{{ store.freezeInfo.freezeId }}</strong>
        </div>
        <div class="meta-cell">
          <span>定稿命题 / 关系数</span>
          <strong>{{ store.freezeInfo.propositionCount }} 条命题 · {{ store.freezeInfo.relationCount }} 条关系</strong>
        </div>
        <div class="meta-cell">
          <span>冻结时间</span>
          <strong>{{ store.freezeInfo.frozenAt || '—' }}</strong>
        </div>
        <div class="meta-cell meta-cell--wide">
          <span>不可变快照校验摘要（SHA-256）</span>
          <strong class="hash-code">{{ store.freezeInfo.snapshotHash || '—' }}</strong>
        </div>
      </div>
      <p v-else class="adj-desc">
        服务端当前状态为「{{ formatServerStageLabel(store.serverStage) }}」，页面已自动锁定为只读查阅模式。
      </p>
      <div class="frozen-banner-actions">
        <button
          v-if="store.activeStage !== 'FREEZE'"
          type="button"
          class="xl-btn xl-btn--primary xl-btn--sm"
          @click="selectStage('FREEZE')"
        >
          导出定稿数据与图示
        </button>
        <RouterLink
          :to="`/adjudication/${parsedDocId}/export`"
          class="xl-btn xl-btn--sm"
        >
          打开单文书导出页
        </RouterLink>
      </div>
    </GlassCard>

    <!-- 通用异常告警横幅 -->
    <GlassCard
      v-if="store.lastError && (store.activeStage !== 'SEGMENTATION' || store.segAlreadyPublished)"
      variant="subtle"
      class="err-card"
    >
      <div class="err-row">
        <div>
          <strong>操作提示{{ store.lastErrorCode ? `（状态码 ${store.lastErrorCode}）` : '' }}</strong>
          <p class="err-desc">{{ store.lastError }}</p>
        </div>
        <button type="button" class="xl-btn xl-btn--sm" @click="handleRefreshClick">重新加载</button>
      </div>
    </GlassCard>

    <!-- 阶段 1：统一切分发布 -->
    <UniformSegmentationPanel v-if="store.activeStage === 'SEGMENTATION'" />

    <!-- 阶段 2 / 3：多版本比对与裁定工作区 -->
    <section
      v-else-if="store.activeStage === 'PROPOSITION' || store.activeStage === 'RELATION'"
      class="round-stage"
    >
      <div v-if="store.loading" class="empty-box">正在加载多版本比对结果…</div>

      <GlassCard
        v-else-if="!store.comparison"
        variant="subtle"
        :class="store.lastError ? 'warn-card' : undefined"
        :title="
          store.lastError
            ? store.activeStage === 'RELATION'
              ? '第二轮（关系轮）比对加载失败'
              : '第一轮（命题轮）比对加载失败'
            : store.activeStage === 'RELATION'
              ? store.isAwaitingRelationSubmission
                ? '命题已定稿，等待标注员提交关系轮'
                : '第二轮（关系轮）尚未开启或暂无提交'
              : '第一轮（命题轮）尚无有效提交'
        "
      >
        <div v-if="store.lastError" class="notice-row">
          <p class="adj-desc">
            {{ store.lastError }}；为避免依据不完整数据执行定稿或冻结，当前已暂停操作，请点击重试恢复。
          </p>
          <div class="handoff-cta-actions">
            <button
              type="button"
              class="xl-btn xl-btn--sm"
              :disabled="store.loading"
              @click="store.retryFullItemsLoad(store.activeRound)"
            >
              重试全量比对
            </button>
            <button
              type="button"
              class="xl-btn xl-btn--ghost xl-btn--sm"
              :disabled="store.loading"
              @click="handleRefreshClick"
            >
              重新加载页面
            </button>
          </div>
        </div>
        <p v-else class="adj-desc">
          <template v-if="store.activeStage === 'RELATION' && store.isAwaitingRelationSubmission">
            第一轮命题已完成定稿并已向标注员开放关系标注；待全部标注员提交关系轮后点击「刷新状态」即可开始第二轮比对与裁定。
          </template>
          <template v-else-if="store.activeStage === 'RELATION'">
            关系轮需在第一轮命题定稿并开启关系阶段、且标注员提交关系标注后方可开展比对。
          </template>
          <template v-else>
            请先在「01 统一切分确认」完成切分发布，待标注员提交命题后点击刷新即可开始比对。
          </template>
        </p>
      </GlassCard>

      <template v-else>
        <!-- 第一轮已定稿历史只读横幅（覆盖等待关系提交 & 已进入关系轮两种只读态） -->
        <GlassCard
          v-if="store.activeStage === 'PROPOSITION' && store.isRound1Historical && !store.isFrozen"
          variant="subtle"
          class="history-card"
          :title="
            store.isAwaitingRelationSubmission
              ? '第一轮命题已定稿，等待标注员提交关系轮（只读）'
              : '第一轮命题已定稿（历史只读查阅）'
          "
          :subtitle="
            store.isAwaitingRelationSubmission
              ? '命题轮已定稿并开启关系标注，不再允许修改或提交第一轮裁定；待标注员提交关系后刷新即可进入第二轮'
              : '文书已进入第二轮关系阶段，此处仅保留原始多版本比对供回溯查阅，不再允许修改或提交第一轮裁定'
          "
        >
          <div class="history-row">
            <p v-if="store.propositionFreezeInfo" class="adj-desc">
              定稿命题集版本 <strong>#{{ store.propositionFreezeInfo.propSetVersionId }}</strong>，
              共 <strong>{{ store.propositionFreezeInfo.propositionCount }}</strong> 条定稿命题
              （{{ store.propositionFreezeInfo.frozenAt || '刚刚' }}）。
            </p>
            <button
              v-if="!store.isAwaitingRelationSubmission"
              type="button"
              class="xl-btn xl-btn--primary xl-btn--sm"
              @click="selectStage('RELATION')"
            >
              前往第二轮 · 关系轮裁定
            </button>
          </div>
        </GlassCard>

        <!-- 未收齐提交等待横幅 -->
        <GlassCard
          v-if="!store.activeCompleteness.isComplete && !store.isActiveRoundReadOnly"
          variant="subtle"
          class="warn-card"
          :title="`标注提交尚未收齐：${store.activeCompleteness.label}`"
          :subtitle="store.activeCompleteness.detail ?? '请等待全部标注员完成提交后再执行定稿或冻结'"
        />

        <!-- 汇总指标条 -->
        <div class="summary-grid">
          <GlassCard padding="sm" variant="subtle">
            <span class="stat-label">标注提交进度</span>
            <strong
              class="stat-val"
              :class="store.activeCompleteness.isComplete ? 'stat-val--ok' : 'stat-val--warn'"
            >
              {{
                store.activeCompleteness.expectedCount !== null
                  ? `${store.activeCompleteness.submittedCount} / ${store.activeCompleteness.expectedCount} 份`
                  : `${store.activeCompleteness.submittedCount} 份`
              }}
            </strong>
          </GlassCard>
          <GlassCard padding="sm" variant="subtle">
            <span class="stat-label">本轮条目总数</span>
            <strong class="stat-val">{{ store.comparison.summary.totalItems }}</strong>
          </GlassCard>
          <GlassCard padding="sm" variant="subtle">
            <span class="stat-label">原始分歧条目</span>
            <strong class="stat-val" :class="{ 'stat-val--warn': (activeRawConflicts ?? 0) > 0 }">
              {{ activeRawConflicts ?? 0 }}
            </strong>
          </GlassCard>
          <GlassCard padding="sm" variant="subtle">
            <span class="stat-label">服务端未决分歧</span>
            <strong
              class="stat-val stat-val--text"
              :class="{
                'stat-val--ok': activeRemainingConflicts === 0 && !store.isActiveRoundReadOnly,
                'stat-val--warn': activeRemainingConflicts === null || activeRemainingConflicts > 0,
              }"
            >
              <template v-if="store.isFrozen">已最终冻结</template>
              <template v-else-if="store.activeStage === 'PROPOSITION' && store.isRound1Historical">
                第一轮已定稿
              </template>
              <template v-else-if="activeRemainingConflicts === 0">已清零 (0)</template>
              <template v-else-if="activeRemainingConflicts !== null">
                剩余 {{ activeRemainingConflicts }} 项
              </template>
              <template v-else>待核验</template>
            </strong>
          </GlassCard>
        </div>

        <!-- 仅在非只读、全员收齐且零分歧时展示一致卡片 -->
        <GlassCard
          v-if="isActiveZeroConflict && !store.isActiveRoundReadOnly"
          variant="elevated"
          class="zero-conflict-card"
          :title="`全部 ${store.activeCompleteness.submittedCount} 位标注员结果完全一致（零分歧）`"
          :subtitle="`本轮共 ${store.comparison.summary.totalItems} 条条目在所有已收齐版本间完全一致，无需逐条裁定分歧`"
        >
          <div class="zero-conflict-row">
            <p class="adj-desc">
              <template v-if="store.activeStage === 'PROPOSITION'">
                您可以展开抽检全部一致命题；即便零分歧，仍需点击下方「确认命题定稿并开启关系轮」以显式推进至第二轮。
              </template>
              <template v-else>
                第二轮关系全员一致，核对全量关系与图示后即可执行最终冻结定稿。
              </template>
            </p>
            <button
              v-if="!store.includeUnchanged && store.visibleItems.length < store.comparison.summary.totalItems"
              type="button"
              class="xl-btn xl-btn--sm"
              @click="toggleIncludeUnchanged(true)"
            >
              展开查看全部 {{ store.comparison.summary.totalItems }} 条一致条目
            </button>
          </div>
        </GlassCard>

        <!-- 页面重载/未回显历史裁定的安全提示 -->
        <p v-if="showReloadHistoryHint" class="info-note" role="status">
          当前展示服务端原始多版本比对（暂未逐条回显历史已保存裁定）。为防止默认候选覆盖您此前已保存的结论，下方条目均保持未选择态；仅当您明确选择或修改某条后才会提交该条。
        </p>

        <!-- 命题轮：服务端权威区间完整性检查（intervalCheck） -->
        <GlassCard
          v-if="store.activeStage === 'PROPOSITION' && !store.isRound1Historical && store.round1IntervalCheck"
          variant="subtle"
          :class="store.round1IntervalCheck.complete ? 'ok-card' : 'warn-card'"
          :title="
            store.round1IntervalCheck.complete
              ? '服务端区间完整性核验通过（1:1 对齐统一切分）'
              : '服务端区间完整性核验未通过（存在缺失、重复或未对齐区间）'
          "
          :subtitle="`已发布统一切分 ${store.round1IntervalCheck.segmentCount} 段 · 当前候选定稿命题 ${store.round1IntervalCheck.propositionCount} 条（仅反映已落库结果，不代表已定稿）`"
        >
          <ul v-if="store.round1IntervalCheck.issues.length > 0" class="warn-list">
            <li
              v-for="(issue, idx) in store.round1IntervalCheck.issues"
              :key="`ic-${idx}-${issue.charStart}-${issue.charEnd}`"
            >
              区间 [{{ issue.charStart }}, {{ issue.charEnd }})：{{ formatIntervalIssueLabel(issue.problem) }}
            </li>
          </ul>
          <p v-else class="adj-desc">
            每个统一切分区间均已恰好对应 1 条候选定稿命题；确认全部修改均已保存后可执行第一轮命题定稿。
          </p>
        </GlassCard>

        <!-- 命题轮：前端编号前缀参考提示（无权威区间或本地未保存改动时辅助核对） -->
        <GlassCard
          v-if="
            store.activeStage === 'PROPOSITION' &&
            !store.isRound1Historical &&
            !store.round1IntervalCheck &&
            (store.round1Coverage.duplicateWarnings.length > 0 ||
              store.round1Coverage.omissionWarnings.length > 0 ||
              store.round1Coverage.segmentMismatchWarning)
          "
          variant="subtle"
          class="warn-card"
          title="统一切分 1:1 命题覆盖核对提示"
          subtitle="最终定稿要求每个统一切分区间恰好保留 1 条命题；编号前缀分组仅作辅助提示，请人工核对原文后逐条决定"
        >
          <ul class="warn-list">
            <li v-for="(w, idx) in store.round1Coverage.duplicateWarnings" :key="`dup-${idx}`">{{ w }}</li>
            <li v-for="(w, idx) in store.round1Coverage.omissionWarnings" :key="`omit-${idx}`">{{ w }}</li>
            <li v-if="store.round1Coverage.segmentMismatchWarning">
              {{ store.round1Coverage.segmentMismatchWarning }}
            </li>
          </ul>
        </GlassCard>

        <!-- 关系轮：实时论证图示 / 诚实暂停提示与重试按钮 -->
        <GlassCard
          v-if="store.activeStage === 'RELATION' && store.diagramState.canRenderDiagram"
          variant="elevated"
          title="裁定后论证结构实时图示"
          subtitle="实时反映当前页面中的最新裁定草稿（未保存修改也会即时预览）"
        >
          <ArgumentDiagram
            :propositions="store.diagramState.propositions"
            :relations="store.diagramState.relations"
            :non-proposition-codes="NON_PROPOSITION_CODES"
            :selected-proposition-id="selectedDiagramPropId"
            :selected-relation-id="selectedDiagramRelId"
            :doc-label="`adjudication-doc-${parsedDocId}`"
            @select-proposition="
              (id) => {
                selectedDiagramPropId = id;
                selectedDiagramRelId = null;
              }
            "
            @select-relation="
              (id) => {
                selectedDiagramRelId = id;
                selectedDiagramPropId = null;
              }
            "
            @clear-selection="
              () => {
                selectedDiagramPropId = null;
                selectedDiagramRelId = null;
              }
            "
          />
        </GlassCard>

        <GlassCard
          v-else-if="store.activeStage === 'RELATION' && store.diagramState.notice"
          variant="subtle"
          class="warn-card"
          title="论证结构图示已暂停展示"
        >
          <div class="notice-row">
            <p class="adj-desc">{{ store.diagramState.notice }}</p>
            <button
              v-if="store.diagramState.status === 'full_items_incomplete'"
              type="button"
              class="xl-btn xl-btn--sm"
              :disabled="store.round2FullItemsState.status === 'loading'"
              @click="store.retryFullItemsLoad(2)"
            >
              重试全量比对
            </button>
          </div>
        </GlassCard>

        <!-- 工具操作条（仅提交明确修改项，防止覆盖历史） -->
        <div class="toolbar-row">
          <div class="toolbar-left">
            <label class="toggle-unchanged">
              <input
                type="checkbox"
                :checked="store.includeUnchanged"
                :disabled="store.loading"
                @change="(e) => toggleIncludeUnchanged((e.target as HTMLInputElement).checked)"
              />
              <span>显示一致条目</span>
            </label>

            <template v-if="!store.isActiveRoundReadOnly && store.activeDirtyKeys.length > 0">
              <button
                type="button"
                class="xl-btn xl-btn--ghost xl-btn--sm"
                :disabled="store.submitting"
                @click="store.setRoundSelection(store.activeDirtyKeys)"
              >
                全选已修改 ({{ store.activeDirtyKeys.length }})
              </button>
              <button
                v-if="store.activeSelectedKeys.length > 0"
                type="button"
                class="xl-btn xl-btn--ghost xl-btn--sm"
                :disabled="store.submitting"
                @click="store.setRoundSelection([])"
              >
                清空勾选
              </button>
            </template>
          </div>

          <div v-if="!store.isActiveRoundReadOnly && !isActiveZeroConflict" class="toolbar-right">
            <button
              v-if="store.activeDirtyKeys.length > 0"
              type="button"
              class="xl-btn xl-btn--sm"
              :disabled="store.submitting"
              @click="store.discardUnsavedChanges(store.activeRound)"
            >
              放弃未保存修改 ({{ store.activeDirtyKeys.length }})
            </button>
            <button
              v-if="selectedDirtyKeys.length > 0 && selectedDirtyKeys.length < store.activeDirtyKeys.length"
              type="button"
              class="xl-btn xl-btn--sm"
              :disabled="store.submitting || store.loading"
              @click="handleSubmitDecisions(selectedDirtyKeys)"
            >
              提交勾选修改 ({{ selectedDirtyKeys.length }})
            </button>
            <button
              type="button"
              class="xl-btn xl-btn--primary xl-btn--sm"
              :disabled="store.submitting || store.loading || store.activeDirtyKeys.length === 0"
              :title="
                store.activeDirtyKeys.length === 0
                  ? '请先明确选择或修改至少一条裁定方案；已裁定条目无需重复提交'
                  : '仅提交当前已明确修改的裁定条目'
              "
              @click="handleSubmitDecisions()"
            >
              <template v-if="store.submitting && store.batchProgress && store.batchProgress.totalBatches > 1">
                分批提交中 ({{ store.batchProgress.completedBatches }}/{{ store.batchProgress.totalBatches }})…
              </template>
              <template v-else-if="store.submitting">提交中…</template>
              <template v-else-if="store.activeDirtyKeys.length === 0">
                {{ activeRemainingConflicts === 0 ? '本轮分歧已清零（无需重交）' : '请先选择裁定方案' }}
              </template>
              <template v-else>
                {{
                  store.activeDirtyKeys.length > MAX_DECISIONS_PER_BATCH
                    ? `自动分批提交已修改项 (${store.activeDirtyKeys.length} 项)`
                    : `提交已修改项 (${store.activeDirtyKeys.length} 项)`
                }}
              </template>
            </button>
          </div>
        </div>

        <!-- 条目并排比对卡片列表 -->
        <div v-if="store.visibleItems.length === 0" class="empty-box">
          <template v-if="isActiveZeroConflict">
            当前仅展示分歧条目（共 0 条）。可勾选上方「显示一致条目」查看全部 {{ store.comparison.summary.totalItems }} 条一致条目。
          </template>
          <template v-else>当前筛选下暂无条目。</template>
        </div>

        <div v-else class="item-stack">
          <AdjudicationItemCard
            v-for="item in store.visibleItems"
            :key="`${store.activeRound}-${item.itemKey}`"
            :item="item"
            :annotator-name-map="annotatorNameMap"
            :draft="store.activeDraftDecisions[item.itemKey]"
            :submitted="store.activeSubmittedDecisions[item.itemKey]"
            :selected="activeSelectedSet.has(item.itemKey)"
            :dirty="activeDirtySet.has(item.itemKey)"
            :read-only="store.isActiveRoundReadOnly"
            :submitting="store.submitting"
            :sibling-group-keys="getGroupInfo(item.itemKey).keys"
            :is-group-authoritative="getGroupInfo(item.itemKey).isAuthoritative"
            :endpoint-options="endpointOptions"
            :round-remaining-count="activeRemainingConflicts"
            :round-raw-conflicts="activeRawConflicts"
            @toggle-select="(checked) => store.toggleItemSelection(item.itemKey, checked)"
            @select-version="(vid) => selectSourceVersion(item.itemKey, vid)"
            @adopt-exclusive="(vid) => store.adoptExclusiveInPropositionGroup(item.itemKey, vid)"
            @update-draft="(patch) => store.updateDraftDecision(item.itemKey, patch)"
            @clear-draft="store.clearDraftDecision(item.itemKey)"
            @submit-single="handleSubmitDecisions([item.itemKey])"
          />
        </div>

        <!-- 命题轮底部专属区块：正式第一轮命题定稿并开启关系轮（POST /proposition-freeze） -->
        <GlassCard
          v-if="store.activeStage === 'PROPOSITION' && !store.isFrozen && !store.isRound1Historical"
          variant="elevated"
          class="round-handoff-card"
          title="第一轮收口：确认命题定稿并开启关系轮"
          subtitle="第一轮定稿与第二轮最终冻结为独立流程；即使命题零分歧，仍须由裁定者显式确认后方可向标注员开放关系标注"
        >
          <div class="handoff-checklist">
            <span
              class="check-pill"
              :class="store.round1Completeness.isComplete ? 'check-pill--ok' : 'check-pill--pending'"
            >
              {{ store.round1Completeness.isComplete ? '✓' : '○' }} 命题提交：{{ store.round1Completeness.label }}
            </span>
            <span
              class="check-pill"
              :class="store.round1RemainingConflicts === 0 ? 'check-pill--ok' : 'check-pill--pending'"
            >
              {{
                store.round1RemainingConflicts === 0
                  ? '✓ 服务端确认未决分歧清零'
                  : store.round1RemainingConflicts !== null
                    ? `○ 剩余未决 ${store.round1RemainingConflicts} 项`
                    : `○ 原始分歧 ${store.round1RawConflicts ?? 0} 项`
              }}
            </span>
            <span
              class="check-pill"
              :class="
                store.round1IntervalCheck !== null && store.round1IntervalCheck.complete
                  ? 'check-pill--ok'
                  : 'check-pill--pending'
              "
            >
              {{
                store.round1IntervalCheck === null
                  ? '○ 区间完整性待核验'
                  : store.round1IntervalCheck.complete
                    ? `✓ 区间对齐完整（${store.round1IntervalCheck.propositionCount}/${store.round1IntervalCheck.segmentCount}）`
                    : `○ 区间未对齐（${store.round1IntervalCheck.issues.length} 处问题）`
              }}
            </span>
            <span
              class="check-pill"
              :class="store.dirtyItemKeysByRound[1].length === 0 ? 'check-pill--ok' : 'check-pill--pending'"
            >
              {{
                store.dirtyItemKeysByRound[1].length === 0
                  ? '✓ 无未保存修改'
                  : `○ 存在 ${store.dirtyItemKeysByRound[1].length} 项未保存修改`
              }}
            </span>
          </div>

          <ul
            v-if="!store.canFreezePropositions && store.propositionFreezeReadiness.reasons.length > 0"
            class="block-reasons"
          >
            <li v-for="(reason, idx) in store.propositionFreezeReadiness.reasons" :key="idx">{{ reason }}</li>
          </ul>

          <div class="handoff-cta-row">
            <p class="adj-desc">
              确认后系统将生成第一轮定稿命题集并开放标注员进入第二轮关系标注；第一轮裁定将转为历史只读。
            </p>
            <button
              type="button"
              class="xl-btn xl-btn--primary"
              :disabled="!store.canFreezePropositions"
              :title="
                store.canFreezePropositions
                  ? '确认第一轮命题定稿并开启第二轮关系标注'
                  : store.propositionFreezeDisabledReason
              "
              @click="openPropFreezeModal"
            >
              {{ store.submitting ? '正在定稿…' : '确认命题定稿并开启关系轮' }}
            </button>
          </div>
        </GlassCard>
      </template>
    </section>

    <!-- 阶段 4：最终冻结与定稿只读总览 -->
    <AdjudicationFreezePanel
      v-else-if="store.activeStage === 'FREEZE'"
      :doc-id="parsedDocId"
      @open-freeze-modal="openFreezeModal"
    />

    <GuideDrawer v-model="guideOpen" />

    <!-- 第一轮命题定稿确认弹窗 -->
    <Modal
      v-model="propFreezeModalOpen"
      title="确认第一轮命题定稿并开启关系轮？"
      description="确认后将把当前全部已通过区间核验的命题写入定稿命题集，并立即开放标注员开展第二轮关系标注；第一轮命题裁定将锁定为历史只读。"
      tone="danger"
      confirm-text="确认定稿并开启关系轮"
      @confirm="confirmPropFreeze"
    />

    <!-- 最终冻结二次确认弹窗 -->
    <Modal
      v-model="freezeModalOpen"
      title="确认最终冻结并定稿？"
      description="最终冻结操作不可逆：系统将生成不可变定稿快照用于科研导出，冻结后全部标注与裁定将转为只读不可修改。"
      tone="danger"
      confirm-text="确认不可逆最终冻结"
      @confirm="confirmFreeze"
    >
      <div class="freeze-form">
        <p class="freeze-teach-note" role="note">
          科研冻结仅保存不可变定稿快照，不会同步创建教学标准答案版本；如需用于教学练习，请由教师在教学模块从已冻结文书另行派生教学样例草稿。
        </p>
        <label class="dec-field">
          <span>定稿说明（可选，最多 {{ MAX_COMMENT_LENGTH }} 字）</span>
          <textarea
            v-model="freezeComment"
            rows="2"
            :maxlength="MAX_COMMENT_LENGTH"
            placeholder="例如：两轮分歧全部裁定完毕，确认定稿冻结"
          />
        </label>
      </div>
    </Modal>

    <!-- 刷新确认弹窗（存在未保存修改时防误丢） -->
    <Modal
      v-model="refreshConfirmOpen"
      title="当前存在未保存的裁定修改"
      description="重新加载状态会丢失尚未提交的本地裁定草稿，是否确认放弃未保存修改并刷新？"
      tone="danger"
      confirm-text="放弃修改并刷新"
      @confirm="confirmRefreshDiscard"
    />

    <!-- 离开/切换文书或路由参数未保存保护弹窗 -->
    <Modal
      v-model="leaveModalOpen"
      title="当前裁定页存在未保存修改"
      description="您修改了裁定结论但尚未提交。离开、切换文书或切换轮次前，可选择先提交保存或放弃修改。"
      @cancel="handleLeaveCancel"
    >
      <template #footer>
        <button type="button" class="xl-btn xl-btn--sm" :disabled="leaveSaving" @click="handleLeaveCancel">
          留在当前页
        </button>
        <button type="button" class="xl-btn xl-btn--danger xl-btn--sm" :disabled="leaveSaving" @click="handleLeaveDiscard">
          放弃修改并离开
        </button>
        <button type="button" class="xl-btn xl-btn--primary xl-btn--sm" :disabled="leaveSaving" @click="handleLeaveSave">
          {{ leaveSaving ? '提交中…' : '提交并离开' }}
        </button>
      </template>
    </Modal>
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
  letter-spacing: 0.12em;
  color: var(--brand-600);
}

.adj-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.adj-pill {
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-200);
  background: var(--brand-100);
  color: var(--brand-700);
  font-family: var(--font-sans);
  font-size: var(--text-xs);
  font-weight: 600;
}

.adj-pill--frozen {
  border-color: var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.adj-pill--dirty {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
}

.adj-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.stage-stepper {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
}

.step-btn {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass);
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, background 0.16s ease;
}

.step-btn:hover {
  border-color: var(--brand-400);
}

.step-btn--active {
  border-color: var(--brand-600);
  background: var(--brand-50);
  box-shadow: 0 0 0 1px var(--brand-600);
}

.step-btn--done .step-num {
  background: var(--semantic-success-bg);
  border-color: var(--semantic-success-border);
  color: var(--semantic-success);
}

.step-num {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-200);
  background: var(--surface-solid);
  color: var(--brand-700);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.step-info {
  display: grid;
  gap: 2px;
  min-width: 0;
}

.step-info strong {
  font-size: var(--text-sm);
  color: var(--brand-900);
}

.step-info small {
  font-size: 11px;
  color: var(--text-muted);
}

.round-stage {
  display: grid;
  gap: var(--space-4);
}

.frozen-card {
  border-color: var(--semantic-danger-border);
}

.history-card {
  border-color: var(--brand-300);
  background: var(--brand-50);
}

.history-row,
.notice-row,
.handoff-cta-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.freeze-meta-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}

.meta-cell {
  padding: var(--space-3);
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  display: grid;
  gap: 4px;
}

.meta-cell--wide {
  grid-column: 1 / -1;
}

.meta-cell span {
  font-size: 11px;
  color: var(--text-muted);
}

.meta-cell strong {
  font-size: var(--text-sm);
  color: var(--brand-900);
}

.hash-code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  word-break: break-all;
}

.err-card {
  border-color: var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
}

.err-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.err-desc {
  margin: 4px 0 0;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
}

.stat-label {
  display: block;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.stat-val {
  display: block;
  margin-top: 4px;
  font-family: var(--font-mono);
  font-size: 20px;
  color: var(--brand-900);
}

.stat-val--text {
  font-size: 16px;
  font-family: var(--font-sans);
}

.stat-val--warn {
  color: var(--semantic-warning);
}

.stat-val--ok {
  color: var(--semantic-success);
}

.zero-conflict-card,
.ok-card {
  border-color: var(--semantic-success-border);
  background: var(--semantic-success-bg);
}

.zero-conflict-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.info-note {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.warn-card {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
}

.warn-list,
.block-reasons {
  margin: 0 0 var(--space-3);
  padding-left: 18px;
  display: grid;
  gap: 6px;
  font-size: var(--text-xs);
  color: var(--semantic-warning);
  line-height: 1.65;
}

.toolbar-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.toolbar-left,
.toolbar-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.toggle-unchanged {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
  cursor: pointer;
}

.toggle-unchanged input {
  accent-color: var(--brand-600);
}

.empty-box {
  padding: var(--space-6);
  text-align: center;
  color: var(--text-muted);
  border-radius: var(--radius-md);
  border: 1px dashed var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  font-size: var(--text-sm);
}

.item-stack {
  display: grid;
  gap: var(--space-4);
}

.round-handoff-card {
  border-color: var(--brand-300);
}

.handoff-checklist {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.handoff-cta-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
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

.adj-desc {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: 1.7;
  flex: 1 1 320px;
}

.freeze-form {
  display: grid;
  gap: var(--space-3);
}

.freeze-teach-note {
  margin: 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  font-size: var(--text-xs);
  color: var(--text-secondary);
  line-height: 1.65;
}

.frozen-banner-actions {
  margin-top: var(--space-3);
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.dec-field {
  display: grid;
  gap: 4px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.dec-field textarea {
  padding: 7px 9px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  font-size: var(--text-xs);
  color: var(--text-primary);
}

@media (max-width: 960px) {
  .stage-stepper,
  .summary-grid,
  .freeze-meta-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .stage-stepper {
    grid-template-columns: 1fr;
  }
}
</style>
