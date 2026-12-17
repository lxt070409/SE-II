<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue';
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router';
import {
  ArgumentDiagram,
  GlassCard,
  GuideDrawer,
  Modal,
  SegTools,
  Tooltip,
  useToast,
} from '@/components';
import {
  AnnotationRef,
  AnnotationRound,
  AnnotationSubmissionIssue,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
  LabelConfigItem,
  type AnnotationProposition,
  type AnnotationRelation,
} from '@/api/generated';
import { useAnnotationStore } from '@/stores/annotation';
import {
  evaluateRelationWarnings,
  formatNestedRelationExpression,
  isDuplicateRelation,
  type RelationRuleWarning,
} from '@/utils/argumentRules';
import { findRecommendedSplitOffset, sliceSegmentText } from '@/utils/segmentation';
import { createWorkbenchLeaveGuard } from '@/utils/workbenchLeaveGuard';
import SegmentKnifeEditor from './SegmentKnifeEditor.vue';

const demoLinks = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false' ? [
  { to: '/workbench/documents/103?taskId=1', label: 'Doc #103 自由切分' },
  { to: '/workbench/documents/101?taskId=1', label: 'Doc #101 命题轮' },
  { to: '/workbench/documents/102?taskId=1', label: 'Doc #102 关系轮' },
] : [];
const DevMenu = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false'
  ? defineAsyncComponent(() => import('./WorkbenchDevMenu.vue'))
  : null;

const AUTOSAVE_INTERVAL_MS = 60_000;

const route = useRoute();
const store = useAnnotationStore();
const toast = useToast();

const guideOpen = ref(false);
const knifeOpen = ref(true);
const submitModalOpen = ref(false);
const withdrawModalOpen = ref(false);
const discardModalOpen = ref(false);

// 规则警告不阻断弹窗状态（SRS 3.2.2.5）
const ruleWarningModalOpen = ref(false);
const pendingRelation = ref<AnnotationRelation | null>(null);
const pendingRuleWarnings = ref<RelationRuleWarning[]>([]);

const newRelType = ref<'S' | 'A' | 'J' | 'M' | 'I'>('S');
const newFromKey = ref('');
const newToKey = ref('');
const newIdentityMembers = ref<string[]>([]);

let autoSaveTimer: ReturnType<typeof setInterval> | null = null;

const leaveGuard = createWorkbenchLeaveGuard({
  isReady: () => store.ready,
  hasUnsavedChanges: () => store.hasUnsavedChanges,
  isSaving: () => store.saveStatus === 'saving',
  hasConflict: () => Boolean(store.conflictInfo),
  saveAllDirty: () => store.saveAllDirty(),
});
const leaveModalOpen = leaveGuard.modalOpen;
const leaveSaving = leaveGuard.savingBeforeLeave;

function onWindowBeforeUnload(event: BeforeUnloadEvent): void {
  leaveGuard.handleBeforeUnload(event);
}

onBeforeRouteLeave(() => leaveGuard.requestNavigation());

onBeforeRouteUpdate((to, from) => {
  if (to.params.docId === from.params.docId && to.query.taskId === from.query.taskId) {
    return true;
  }
  return leaveGuard.requestNavigation();
});

async function handleLeaveSave(): Promise<void> {
  const ok = await leaveGuard.confirmSaveAndLeave();
  if (!ok) {
    toast.warning(store.lastError || '保存未完成或存在冲突，已留在当前工作台以保护草稿');
  }
}

function handleLeaveDiscard(): void {
  leaveGuard.confirmDiscardAndLeave();
}

function handleLeaveCancel(): void {
  leaveGuard.cancelLeave();
}

const parsedTaskId = computed(() => {
  const raw = Number(route.query.taskId ?? 1);
  return Number.isInteger(raw) && raw >= 1 ? raw : 1;
});

const parsedDocId = computed(() => {
  const raw = Number(route.params.docId ?? 101);
  return Number.isInteger(raw) && raw >= 1 ? raw : 101;
});

const propositionLabels = computed(() =>
  store.labels.filter((l) => l.category === LabelConfigItem.category.PROPOSITION),
);
const nonPropositionLabels = computed(() =>
  store.labels.filter((l) => l.category === LabelConfigItem.category.NON_PROPOSITION),
);

/** 对齐设计说明书 V1.5 §6.3（REQ-ANN-0409）：仅统计已完成一级且 GM 补齐二级的命题数。 */
const completedPropCount = computed(
  () =>
    store.propositions.filter(
      (p) => Boolean(p.labelCode) && (p.labelCode !== 'GM' || Boolean(p.subLabelCode)),
    ).length,
);

const selectableEndpoints = computed(() => {
  const propItems = store.propositions
    .filter((p) => Boolean(p.labelCode) && !store.nonPropositionCodes.has(p.labelCode!))
    .map((p) => ({
      key: `PROPOSITION:${p.id}`,
      label: `${p.code} (${p.subLabelCode || p.labelCode})`,
    }));
  const relItems = store.relations.map((r) => ({
    key: `RELATION:${r.id}`,
    label: `${r.code} [${r.type} 关系节点]`,
  }));
  return [...propItems, ...relItems];
});

const selectedSegmentIndex = computed(() =>
  store.segments.findIndex((s) => s.id === store.selectedSegmentId),
);

const selectedSegment = computed(() =>
  selectedSegmentIndex.value >= 0 ? store.segments[selectedSegmentIndex.value] : null,
);

const canSplitSelected = computed(() => {
  if (!store.canEditSegments || !selectedSegment.value) return false;
  return (
    findRecommendedSplitOffset(
      store.textSnapshot,
      selectedSegment.value,
      true,
      store.charStart,
      store.charEnd,
    ) !== null
  );
});

const canMergeSelected = computed(
  () =>
    store.canEditSegments &&
    selectedSegmentIndex.value >= 0 &&
    selectedSegmentIndex.value < store.segments.length - 1,
);

/** 计算草稿切分中存在的未覆盖文本间隙，便于左栏虚线提示（对齐设计说明书 V1.5 表 6-1）。 */
const uncoveredGapCount = computed(() => {
  if (!store.ready || store.segments.length === 0) return 0;
  let gaps = 0;
  let cursor = store.charStart;
  for (const seg of store.segments) {
    if (seg.charStart > cursor) gaps += 1;
    cursor = seg.charEnd;
  }
  if (cursor < store.charEnd) gaps += 1;
  return gaps;
});

const saveStatusLabel = computed(() => {
  if (!store.ready && !store.loading) return '加载失败';
  if (store.saveStatus === 'saving') return '保存中…';
  if (store.saveStatus === 'conflict') return '版本冲突 (3001)';
  if (store.saveStatus === 'error') return '存在待修正项';
  if (store.hasUnsavedChanges) return `有未保存修改 (v${store.version})`;
  return store.saveStatus === 'saved' ? `已同步 v${store.version}` : `当前版本 v${store.version}`;
});

const saveStatusBadgeClass = computed(() => {
  if (!store.ready && !store.loading) return 'wb-badge--error';
  if (store.saveStatus === 'saving') return 'wb-badge--saving';
  if (store.saveStatus === 'conflict') return 'wb-badge--conflict';
  if (store.saveStatus === 'error') return 'wb-badge--error';
  if (store.hasUnsavedChanges) return 'wb-badge--idle';
  return `wb-badge--${store.saveStatus}`;
});

const segmentCardSubtitle = computed(() => {
  if (store.canEditSegments) {
    return `工作台范围 [${store.charStart}, ${store.charEnd}) · 点击片段在上方精准落刀（草稿允许留白，提交需统一切分）`;
  }
  if (store.canEditPropositions && store.uniformTextVersion) {
    return `统一切分 ${store.uniformTextVersion} 已发布并锁定，切分不可再修改；请在右侧完成命题标注`;
  }
  return '当前轮次命题集合已冻结或只读，切分不可修改';
});

function isMissingGmSubLabel(prop: AnnotationProposition): boolean {
  return prop.labelCode === 'GM' && !prop.subLabelCode;
}

function resetRelationForm(): void {
  newRelType.value = 'S';
  newIdentityMembers.value = [];
  pendingRelation.value = null;
  pendingRuleWarnings.value = [];
  ruleWarningModalOpen.value = false;
  const opts = selectableEndpoints.value;
  newFromKey.value = opts[0]?.key ?? '';
  newToKey.value = opts[1]?.key ?? '';
}

async function loadData(): Promise<void> {
  resetRelationForm();
  try {
    await store.loadWorkbench(parsedTaskId.value, parsedDocId.value);
    if (store.segments.length > 0) {
      store.selectedSegmentId = store.segments[0].id;
    }
    resetRelationForm();
  } catch {
    toast.error(store.lastError || '加载工作台失败');
  }
}

function requestReload(): void {
  if (store.hasUnsavedChanges) {
    discardModalOpen.value = true;
    return;
  }
  void loadData();
}

onMounted(() => {
  void loadData();
  window.addEventListener('beforeunload', onWindowBeforeUnload);
  autoSaveTimer = setInterval(() => {
    const anyModalOpen =
      submitModalOpen.value ||
      withdrawModalOpen.value ||
      discardModalOpen.value ||
      ruleWarningModalOpen.value ||
      leaveModalOpen.value;
    if (
      anyModalOpen ||
      !store.ready ||
      store.readOnly ||
      !store.hasUnsavedChanges ||
      store.conflictInfo ||
      store.saveStatus === 'saving' ||
      store.saveStatus === 'error' ||
      store.submitting ||
      store.withdrawing
    ) {
      return;
    }
    void store.saveAllDirty();
  }, AUTOSAVE_INTERVAL_MS);
});

onUnmounted(() => {
  window.removeEventListener('beforeunload', onWindowBeforeUnload);
  leaveGuard.cancelLeave();
  if (autoSaveTimer !== null) {
    clearInterval(autoSaveTimer);
    autoSaveTimer = null;
  }
});

watch([parsedTaskId, parsedDocId], () => {
  void loadData();
});

function parseRefKey(key: string): AnnotationRef {
  const [kind, id] = key.split(':');
  return {
    kind: kind === 'RELATION' ? AnnotationRef.kind.RELATION : AnnotationRef.kind.PROPOSITION,
    id,
  };
}

function formatRelationExpr(rel: AnnotationRelation): string {
  return `${rel.code}: ${formatNestedRelationExpression(rel, store.propositions, store.relations)}`;
}

function scrollSegmentIntoView(segId: string): void {
  const el = document.querySelector(`[data-seg-id="${segId}"]`);
  if (el && typeof el.scrollIntoView === 'function') {
    el.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }
}

function selectSegment(segId: string): void {
  store.selectedSegmentId = segId;
  store.selectedRelationId = null;
  const matched = store.propositions.find((p) => p.segmentId === segId);
  store.selectedPropositionId = matched?.id ?? null;
}

function selectProposition(propId: string): void {
  store.selectedPropositionId = propId;
  store.selectedRelationId = null;
  const prop = store.propositions.find((p) => p.id === propId);
  if (prop) {
    store.selectedSegmentId = prop.segmentId;
    scrollSegmentIntoView(prop.segmentId);
  }
}

function selectRelation(relId: string): void {
  store.selectedRelationId = relId;
  store.selectedPropositionId = null;
}

function clearSelection(): void {
  store.selectedPropositionId = null;
  store.selectedRelationId = null;
}

function handleSplit(): void {
  if (!store.selectedSegmentId) return;
  if (store.splitSegmentLocal(store.selectedSegmentId, true)) {
    toast.info('已同步拆分片段与命题（未保存）');
  } else {
    toast.warning('当前片段无安全切点或受引号/代理对保护');
  }
}

function handleSplitAtOffset(offset: number): void {
  if (!store.selectedSegmentId) return;
  if (store.splitSegmentAtOffsetLocal(store.selectedSegmentId, offset, true)) {
    toast.info(`已在偏移 ${offset} 处精准落刀并同步命题（未保存）`);
  } else {
    toast.warning('该位置受代理对或引号/括号保护，禁止截断');
  }
}

function handleAutoSplitSentences(): void {
  if (store.autoSplitBySentencesLocal(true)) {
    toast.info(`已按句号/分号完成首次切分（共 ${store.segments.length} 段，可随时撤销）`);
  }
}

function handleMerge(): void {
  if (!store.selectedSegmentId) return;
  if (store.mergeSegmentLocal(store.selectedSegmentId)) {
    toast.info('已同步合并片段、更新命题并清理悬空引用（未保存）');
  }
}

function handleUndo(): void {
  if (store.undoDraftLocal()) {
    toast.info(`已同步撤销切分/命题/关系，剩余 ${store.undoStack.length}/20 步`);
  }
}

function handleRedo(): void {
  if (store.redoDraftLocal()) {
    toast.info('已重做上一步修改');
  }
}

async function persistSegmentsAndPropositions(): Promise<void> {
  const ok = await store.saveAllDirty();
  if (ok) {
    toast.success(`草稿已串行保存（v${store.version}）`);
  } else {
    toast.warning(store.lastError);
  }
}

function onLabelChange(prop: AnnotationProposition, code: string): void {
  const target = store.labels.find((l) => l.code === code);
  if (!target) {
    store.updatePropositionLabelLocal(prop.id, null, null);
    return;
  }
  if (target.level === LabelConfigItem.level._2 && target.parentCode) {
    store.updatePropositionLabelLocal(prop.id, target.parentCode, target.code);
  } else {
    store.updatePropositionLabelLocal(prop.id, target.code, null);
  }
}

function currentLabelSelectValue(prop: AnnotationProposition): string {
  return prop.subLabelCode || prop.labelCode || '';
}

async function persistPropositions(): Promise<void> {
  const ok =
    store.dirty.segments && store.canEditSegments
      ? await store.saveAllDirty()
      : await store.savePropositions();
  if (ok) {
    toast.success(`命题标注已保存（v${store.version}）`);
  } else {
    toast.warning(store.lastError);
  }
}

async function persistRelations(): Promise<void> {
  const ok = await store.saveRelations();
  if (ok) {
    toast.success(`论证关系已保存（v${store.version}）`);
  } else {
    toast.warning(store.lastError);
  }
}

function buildCandidateRelation(): AnnotationRelation | null {
  const usedIds = new Set(store.relations.map((r) => r.id));
  let seq = store.relations.length + 1;
  while (usedIds.has(`rel_${seq}`)) seq++;
  const newId = `rel_${seq}`;
  const newCode = `R${seq}`;

  if (newRelType.value === 'I') {
    if (newIdentityMembers.value.length < 2) {
      toast.warning('同一关系（I）至少选择两个成员');
      return null;
    }
    return {
      id: newId,
      code: newCode,
      type: IdentityAnnotationRelation.type.I,
      memberRefs: newIdentityMembers.value.map(parseRefKey),
    };
  }
  if (!newFromKey.value || !newToKey.value) {
    toast.warning('请选择关系的端点');
    return null;
  }
  return {
    id: newId,
    code: newCode,
    type: newRelType.value as DirectedAnnotationRelation.type,
    fromRef: parseRefKey(newFromKey.value),
    toRef: parseRefKey(newToKey.value),
  };
}

async function commitCandidateRelation(candidate: AnnotationRelation): Promise<void> {
  // 先前置校验再写入本地草稿；非法环或非法端点直接拒写，不破坏已有有效草稿与脏标记
  if (!store.addRelationLocal(candidate)) {
    toast.warning(store.lastError);
    return;
  }
  const ok = await store.saveRelations();
  if (ok) {
    newIdentityMembers.value = [];
    toast.success(`已添加关系 ${candidate.code}（v${store.version}）`);
  } else if (store.conflictInfo) {
    toast.warning('版本冲突（3001），新增的候选关系已保留在本地草稿中');
  } else {
    toast.error(store.lastError);
  }
}

async function addAndSaveRelation(): Promise<void> {
  if (!store.canEditRelations) return;
  const candidate = buildCandidateRelation();
  if (!candidate) return;

  if (isDuplicateRelation(candidate, store.relations)) {
    toast.error('已存在完全同型的重复关系（含 M/I 无序等价），已阻断添加。');
    return;
  }

  const warnings = evaluateRelationWarnings(candidate, store.propositions, store.relations);
  if (warnings.length > 0) {
    pendingRelation.value = candidate;
    pendingRuleWarnings.value = warnings;
    ruleWarningModalOpen.value = true;
    return;
  }
  await commitCandidateRelation(candidate);
}

async function confirmRuleWarningSave(): Promise<void> {
  ruleWarningModalOpen.value = false;
  const candidate = pendingRelation.value;
  pendingRelation.value = null;
  pendingRuleWarnings.value = [];
  if (candidate) {
    await commitCandidateRelation(candidate);
  }
}

async function removeRelation(relId: string): Promise<void> {
  if (!store.canEditRelations) return;
  const removed = store.removeRelationLocal(relId);
  if (!removed) {
    toast.warning(store.lastError || '无法删除关系，请先处理依赖它的关系');
    return;
  }
  const ok = await store.saveRelations();
  if (ok) {
    toast.success(`已移除关系并保存（v${store.version}）`);
  } else if (store.conflictInfo) {
    toast.warning('版本冲突（3001），删除意向已保留在本地草稿中，可选择重放或放弃');
  } else {
    toast.error(store.lastError);
  }
}

async function confirmSubmit(): Promise<void> {
  submitModalOpen.value = false;
  const ok = await store.submitCurrentRound();
  if (ok) {
    toast.success(`提交成功！快照已进入待裁定清单（v${store.version}）`);
  } else {
    toast.warning(store.lastError);
  }
}

async function confirmWithdraw(): Promise<void> {
  withdrawModalOpen.value = false;
  const ok = await store.withdrawLatestSubmission();
  if (ok) {
    toast.success(`已撤回提交并恢复编辑（v${store.version}）`);
  } else {
    toast.warning(store.lastError);
  }
}

async function handleReplayDraft(): Promise<void> {
  const hasChanges = store.hasUnsavedChanges;
  const ok = await store.replayDraftOnLatestVersion();
  if (ok) {
    if (hasChanges) toast.success(`已基于最新版本重放并保存本地草稿（v${store.version}）`);
    else toast.info(`已重新载入 v${store.version}，请核对后再操作`);
  } else {
    toast.warning(store.lastError);
  }
}

async function confirmDiscardAndReload(): Promise<void> {
  discardModalOpen.value = false;
  try {
    await store.discardDraftAndReload();
    toast.info(`已拉取服务端最新版本 v${store.version}`);
  } catch {
    toast.error(store.lastError || '刷新失败');
  }
}

function locateIssue(issue: AnnotationSubmissionIssue): void {
  if (issue.kind === AnnotationSubmissionIssue.kind.PROPOSITION && issue.id) {
    selectProposition(issue.id);
    toast.info(`已定位到命题：${issue.message}`);
  } else if (issue.kind === AnnotationSubmissionIssue.kind.SEGMENT && issue.id) {
    selectSegment(issue.id);
    scrollSegmentIntoView(issue.id);
    toast.info(`已定位到片段：${issue.message}`);
  } else if (issue.kind === AnnotationSubmissionIssue.kind.RELATION && issue.id) {
    selectRelation(issue.id);
    toast.info(`已定位到关系：${issue.message}`);
  } else {
    toast.info(issue.message);
  }
}
</script>

<template>
  <main class="wb-page">
    <header class="wb-topbar">
      <div class="wb-title-block">
        <p class="wb-eyebrow">
          P2 正式标注 · Task #{{ parsedTaskId }} / Doc #{{ parsedDocId }} · 指南 {{ store.guideVersion }}
        </p>
        <h1>
          标注工作台
          <span v-if="store.ready" class="wb-badge wb-badge--round">
            {{ store.round === AnnotationRound.RELATION ? '关系轮（命题已冻结）' : '命题轮（关系未开放）' }}
          </span>
          <span
            v-if="store.ready && store.round === AnnotationRound.PROPOSITION"
            class="wb-badge"
            :class="store.uniformTextVersion ? 'wb-badge--readonly' : 'wb-badge--conflict'"
          >
            {{ store.uniformTextVersion ? `统一切分锁定 · ${store.uniformTextVersion}` : '切分草稿阶段（未发布统一切分）' }}
          </span>
          <span class="wb-badge" :class="saveStatusBadgeClass">{{ saveStatusLabel }}</span>
          <span v-if="store.ready && store.readOnly" class="wb-badge wb-badge--readonly">已提交 · 只读</span>
        </h1>
      </div>

      <div class="wb-actions">
        <RouterLink
          v-for="link in demoLinks"
          :key="link.to"
          :to="link.to"
          class="xl-btn xl-btn--ghost xl-btn--sm"
        >
          {{ link.label }}
        </RouterLink>
        <Tooltip content="随时查阅正式指南 v1.2 要素与关系图元">
          <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        </Tooltip>
        <component :is="DevMenu" v-if="DevMenu" @reload="loadData" />
        <button
          type="button"
          class="xl-btn xl-btn--ghost xl-btn--sm"
          :disabled="store.loading || store.submitting || store.withdrawing || store.saveStatus === 'saving'"
          @click="requestReload"
        >
          刷新工作台
        </button>
        <button
          v-if="store.ready && !store.readOnly"
          type="button"
          class="xl-btn xl-btn--primary xl-btn--sm"
          :disabled="store.submitting || store.withdrawing || store.loading || store.saveStatus === 'saving'"
          @click="submitModalOpen = true"
        >
          提交本轮
        </button>
        <button
          v-else-if="store.ready && store.readOnly"
          type="button"
          class="xl-btn xl-btn--danger xl-btn--sm"
          :disabled="!store.activeSubmissionId || store.withdrawing || store.submitting || store.saveStatus === 'saving'"
          @click="withdrawModalOpen = true"
        >
          撤回提交
        </button>
        <RouterLink to="/my-tasks" class="xl-btn xl-btn--ghost xl-btn--sm">我的任务</RouterLink>
        <RouterLink to="/" class="xl-btn xl-btn--ghost xl-btn--sm">返回首页</RouterLink>
      </div>
    </header>

    <!-- 409 / 3001 版本冲突提示横幅 -->
    <GlassCard v-if="store.conflictInfo" variant="elevated" padding="sm" class="alert-card alert-card--warn">
      <div class="alert-row">
        <div>
          <strong>版本冲突（3001）· 已完整保留你的本地草稿</strong>
          <p class="alert-desc">
            服务端最新版本为 <code>v{{ store.conflictInfo.currentVersion }}</code>（由用户 #{{ store.conflictInfo.updatedBy }}
            于 {{ store.conflictInfo.updatedAt }} 更新），当前页面草稿基于 <code>v{{ store.version }}</code>。
          </p>
        </div>
        <div class="alert-actions">
          <button
            type="button"
            class="xl-btn xl-btn--primary xl-btn--sm"
            :disabled="store.loading || store.submitting || store.withdrawing || store.saveStatus === 'saving'"
            @click="handleReplayDraft"
          >
            {{ store.hasUnsavedChanges ? '以本地草稿覆盖' : '刷新最新版本并核对' }}
          </button>
          <button
            v-if="store.hasUnsavedChanges"
            type="button"
            class="xl-btn xl-btn--danger xl-btn--sm"
            :disabled="store.loading || store.submitting || store.withdrawing"
            @click="discardModalOpen = true"
          >
            放弃本地并刷新
          </button>
          <button type="button" class="xl-btn xl-btn--sm" @click="store.clearConflict">
            暂留本地查看
          </button>
        </div>
      </div>
    </GlassCard>

    <!-- 统一切分发布 / 轮次切换 / 裁定状态变更（2002 / 4002）建议重载提示 -->
    <GlassCard
      v-if="store.reloadSuggested && !store.conflictInfo"
      variant="elevated"
      padding="sm"
      class="alert-card alert-card--warn"
      role="status"
    >
      <div class="alert-row">
        <div>
          <strong>文书状态已变化，建议重新载入工作台</strong>
          <p class="alert-desc">
            {{ store.lastError || '统一切分可能已发布、轮次已切换或裁定已开始，刷新即可同步最新状态。' }}
          </p>
        </div>
        <button type="button" class="xl-btn xl-btn--primary xl-btn--sm" @click="requestReload">
          重新载入工作台
        </button>
      </div>
    </GlassCard>

    <GlassCard
      v-if="store.recoveredDraft"
      variant="elevated"
      padding="sm"
      class="alert-card alert-card--warn"
      role="status"
    >
      <strong>已按最新切分恢复本地命题草稿</strong>
      <p class="alert-desc">
        上次保存的切分与命题不一致。已按当前片段在本地恢复命题，请核对文本并补齐缺失的标签后再保存。
      </p>
    </GlassCard>

    <!-- 400 / 3004 提交校验逐项问题定位 -->
    <GlassCard
      v-if="store.submissionIssues.length > 0"
      variant="elevated"
      padding="sm"
      class="alert-card alert-card--danger"
    >
      <div class="alert-head">
        <strong>提交校验未通过（3004）：共 {{ store.submissionIssues.length }} 项待修正</strong>
        <button type="button" class="xl-btn xl-btn--ghost xl-btn--sm" @click="store.clearSubmissionIssues">
          收起
        </button>
      </div>
      <ul class="issue-list">
        <li v-for="(issue, idx) in store.submissionIssues" :key="idx">
          <button type="button" class="issue-btn" @click="locateIssue(issue)">
            <span class="issue-kind">{{ issue.kind }}</span>
            <span>{{ issue.message }}</span>
          </button>
        </li>
      </ul>
    </GlassCard>

    <div v-if="store.loading" class="wb-loading">正在按契约载入标注工作台…</div>

    <!-- 加载失败阻断态：绝不保留旧文书或允许写入 -->
    <GlassCard v-else-if="!store.ready" variant="elevated" padding="lg" class="alert-card alert-card--danger">
      <div class="alert-row">
        <div>
          <strong>工作台载入失败（已禁止写入操作）</strong>
          <p class="alert-desc">{{ store.lastError || '无法获取文书草稿，请稍后重试。' }}</p>
        </div>
        <button type="button" class="xl-btn xl-btn--primary xl-btn--sm" @click="loadData">
          重新载入
        </button>
      </div>
    </GlassCard>

    <template v-else>
      <section class="wb-toolbar">
        <SegTools
          :can-split="canSplitSelected"
          :can-merge="canMergeSelected"
          :undo-count="store.undoStack.length"
          :redo-count="store.redoStack.length"
          :disabled="!store.canEditSegments"
          :quote-protect="true"
          lock-quote-protect
          @split="handleSplit"
          @merge="handleMerge"
          @undo="handleUndo"
          @redo="handleRedo"
        />
        <div class="wb-toolbar-right">
          <button
            v-if="store.canEditSegments"
            type="button"
            class="xl-btn xl-btn--ghost xl-btn--sm"
            @click="knifeOpen = !knifeOpen"
          >
            {{ knifeOpen ? '收起落刀面板' : '展开精准落刀' }}
          </button>
          <button
            type="button"
            class="xl-btn xl-btn--sm"
            :disabled="!store.canEditPropositions || !store.hasUnsavedChanges || store.saveStatus === 'saving'"
            @click="persistSegmentsAndPropositions"
          >
            {{ store.canEditSegments ? '保存切分与命题' : '保存命题草稿' }}
          </button>
        </div>
      </section>

      <SegmentKnifeEditor
        v-if="store.canEditSegments && knifeOpen"
        :text-snapshot="store.textSnapshot"
        :segment="selectedSegment"
        :quote-protect="true"
        :range-start="store.charStart"
        :range-end="store.charEnd"
        :disabled="!store.canEditSegments"
        @split-at="handleSplitAtOffset"
        @auto-split="handleAutoSplitSentences"
      />

      <section class="wb-columns">
        <!-- 左栏：原文切分 -->
        <GlassCard
          title="一、裁判理由与切分（UC-07）"
          :subtitle="segmentCardSubtitle"
          variant="elevated"
        >
          <p v-if="uncoveredGapCount > 0" class="seg-gap-hint">
            当前草稿存在 {{ uncoveredGapCount }} 处未覆盖区间（草稿允许保存，提交前须完整覆盖）。
          </p>
          <div class="seg-list">
            <button
              v-for="(seg, idx) in store.segments"
              :key="seg.id"
              :data-seg-id="seg.id"
              type="button"
              class="seg-item"
              :class="{ 'seg-item--selected': store.selectedSegmentId === seg.id }"
              @click="selectSegment(seg.id)"
            >
              <span class="seg-meta">S{{ idx + 1 }} · [{{ seg.charStart }}, {{ seg.charEnd }})</span>
              <span class="seg-text">
                {{ sliceSegmentText(store.textSnapshot, store.charStart, store.charEnd, seg.charStart, seg.charEnd) }}
              </span>
            </button>
          </div>
        </GlassCard>

        <!-- 中栏：命题要素 + 论证关系 -->
        <div class="wb-middle">
          <GlassCard
            title="二、命题要素标注（UC-08）"
            :subtitle="
              store.canEditPropositions
                ? '标签动态取自任务快照 · GM 提交前须选择二级标签 · 非论证要素不参与关系端点'
                : '命题集合已冻结或只读，作为关系标注基准'
            "
          >
            <template #actions>
              <div class="prop-actions">
                <span class="prop-progress">已标 {{ completedPropCount }}/{{ store.propositions.length }}</span>
                <button
                  type="button"
                  class="xl-btn xl-btn--primary xl-btn--sm"
                  :disabled="!store.canEditPropositions || store.saveStatus === 'saving'"
                  @click="persistPropositions"
                >
                  保存命题
                </button>
              </div>
            </template>

            <ul class="prop-list">
              <li
                v-for="prop in store.propositions"
                :key="prop.id"
                class="prop-row"
                :class="{
                  'prop-row--selected': store.selectedPropositionId === prop.id,
                  'prop-row--warn': isMissingGmSubLabel(prop),
                }"
                @click="selectProposition(prop.id)"
              >
                <div class="prop-row__head">
                  <span class="prop-code">{{ prop.code }}</span>
                  <select
                    class="prop-select"
                    :class="{ 'prop-select--warn': isMissingGmSubLabel(prop) }"
                    :disabled="!store.canEditPropositions"
                    :value="currentLabelSelectValue(prop)"
                    :aria-label="`${prop.code} 要素标签`"
                    @change="onLabelChange(prop, ($event.target as HTMLSelectElement).value)"
                  >
                    <option value="">-- 未标注 --</option>
                    <optgroup label="论证要素">
                      <option v-for="lbl in propositionLabels" :key="lbl.code" :value="lbl.code">
                        {{ lbl.code }} · {{ lbl.displayName }}
                      </option>
                    </optgroup>
                    <optgroup label="非论证要素（v1.2）">
                      <option v-for="lbl in nonPropositionLabels" :key="lbl.code" :value="lbl.code">
                        {{ lbl.code }} · {{ lbl.displayName }}
                      </option>
                    </optgroup>
                  </select>
                </div>
                <p v-if="isMissingGmSubLabel(prop)" class="prop-sublabel-warn">
                  GM（形式理由）提交前须选择二级标签（GM-L / GM-I / GM-U / GM-M / GM-O）
                </p>
                <p class="prop-text">{{ prop.text }}</p>
              </li>
            </ul>
          </GlassCard>

          <GlassCard
            title="三、论证关系标注（UC-09）"
            :subtitle="
              store.canEditRelations
                ? '自动生成嵌套形式化表达 · 规则建议警告不阻断，成环/重复（含 M/I 无序）硬阻断'
                : '关系入口以命题集合冻结为前提，当前轮次不可编辑关系'
            "
          >
            <template v-if="store.canEditRelations" #actions>
              <button
                type="button"
                class="xl-btn xl-btn--sm"
                :disabled="!store.dirty.relations || store.saveStatus === 'saving'"
                @click="persistRelations"
              >
                保存关系
              </button>
            </template>
            <p v-if="store.relations.length === 0" class="rel-empty">
              {{ store.canEditRelations ? '暂未建立论证关系，可在下方新增。' : '命题轮定稿冻结后进入关系轮方可建立论证关系。' }}
            </p>

            <ul v-else class="rel-list">
              <li
                v-for="rel in store.relations"
                :key="rel.id"
                class="rel-item"
                :class="{ 'rel-item--selected': store.selectedRelationId === rel.id }"
                @click="selectRelation(rel.id)"
              >
                <span class="rel-expr">{{ formatRelationExpr(rel) }}</span>
                <button
                  type="button"
                  class="xl-btn xl-btn--ghost xl-btn--sm"
                  :disabled="!store.canEditRelations || store.saveStatus === 'saving'"
                  @click.stop="removeRelation(rel.id)"
                >
                  移除
                </button>
              </li>
            </ul>

            <div v-if="store.canEditRelations" class="rel-form">
              <div class="rel-form__row">
                <label class="rel-field">
                  <span>关系类型</span>
                  <select v-model="newRelType">
                    <option value="S">S · 支持（有向）</option>
                    <option value="A">A · 反对（有向）</option>
                    <option value="J">J · 组合（有向）</option>
                    <option value="M">M · 匹配（无向）</option>
                    <option value="I">I · 同一（无向集合）</option>
                  </select>
                </label>

                <template v-if="newRelType !== 'I'">
                  <label class="rel-field">
                    <span>{{ newRelType === 'M' ? '端点 A（fromRef）' : '起点（fromRef）' }}</span>
                    <select v-model="newFromKey">
                      <option v-for="ep in selectableEndpoints" :key="ep.key" :value="ep.key">
                        {{ ep.label }}
                      </option>
                    </select>
                  </label>
                  <label class="rel-field">
                    <span>{{ newRelType === 'M' ? '端点 B（toRef）' : '终点（toRef）' }}</span>
                    <select v-model="newToKey">
                      <option v-for="ep in selectableEndpoints" :key="ep.key" :value="ep.key">
                        {{ ep.label }}
                      </option>
                    </select>
                  </label>
                </template>
              </div>

              <div v-if="newRelType === 'I'" class="identity-picker">
                <span class="identity-title">选择同一关系成员（至少 2 项）：</span>
                <div class="identity-checks">
                  <label v-for="ep in selectableEndpoints" :key="ep.key" class="identity-check">
                    <input v-model="newIdentityMembers" type="checkbox" :value="ep.key" />
                    <span>{{ ep.label }}</span>
                  </label>
                </div>
              </div>

              <button
                type="button"
                class="xl-btn xl-btn--primary xl-btn--sm"
                :disabled="store.saveStatus === 'saving'"
                @click="addAndSaveRelation"
              >
                新增并保存关系
              </button>
            </div>
          </GlassCard>
        </div>

        <!-- 右栏：专业级 SVG 图示 -->
        <GlassCard
          title="四、实时论证图示（UC-10）"
          subtitle="区分主结论与前提形状 · 支持缩放拖拽、论证链高亮、列表降级与导出 SVG"
          variant="elevated"
        >
          <ArgumentDiagram
            :propositions="store.propositions"
            :relations="store.relations"
            :non-proposition-codes="store.nonPropositionCodes"
            :selected-proposition-id="store.selectedPropositionId"
            :selected-relation-id="store.selectedRelationId"
            :doc-label="`doc-${store.docId}-argument`"
            @select-proposition="selectProposition"
            @select-relation="selectRelation"
            @clear-selection="clearSelection"
          />
        </GlassCard>
      </section>
    </template>

    <GuideDrawer v-model="guideOpen" />

    <!-- 法学规则建议（警告不阻断）确认弹窗 -->
    <Modal
      v-model="ruleWarningModalOpen"
      title="法学论证规则建议（警告不阻断）"
      description="以下端点组合与指南常见模式存在差异；如本案确属合理例外，可确认后继续保存。"
      confirm-text="确认为合理例外并保存"
      cancel-text="返回调整"
      @confirm="confirmRuleWarningSave"
    >
      <ul class="rule-warn-list">
        <li v-for="w in pendingRuleWarnings" :key="w.ruleCode">
          <span class="rule-warn-code">{{ w.ruleCode }}</span>
          <span>{{ w.message }}</span>
        </li>
      </ul>
    </Modal>

    <Modal
      v-model="submitModalOpen"
      title="确认提交本轮标注？"
      description="系统会先自动保存所有未落盘改动，再以最新共享版本号进行原子校验并生成不可变快照，提交后草稿转为只读态。"
      confirm-text="保存并提交"
      @confirm="confirmSubmit"
    />

    <Modal
      v-model="withdrawModalOpen"
      title="确认撤回本人提交？"
      description="仅当裁定尚未开始时允许撤回；撤回后恢复可编辑状态、从待裁定队列移除并保留提交历史。"
      tone="danger"
      confirm-text="确认撤回"
      @confirm="confirmWithdraw"
    />

    <Modal
      v-model="discardModalOpen"
      title="放弃本地草稿并刷新？"
      description="此操作将丢弃当前尚未落盘的本地修改，并重新载入服务端最新数据，不可恢复。"
      tone="danger"
      confirm-text="确认放弃并刷新"
      @confirm="confirmDiscardAndReload"
    />

    <!-- 离开工作台 / 切换文书未保存草稿保护弹窗 -->
    <Modal
      :model-value="leaveModalOpen"
      title="离开当前工作台？"
      :description="
        store.conflictInfo
          ? '当前工作台存在尚未解决的版本冲突（3001），建议先留在当前页处理冲突，或显式放弃本地修改后离开。'
          : '当前工作台存在尚未落盘的本地修改（或保存尚在进行中）。直接离开将丢失未保存草稿，请选择处理方式：'
      "
      :tone="store.conflictInfo ? 'danger' : 'default'"
      :loading="leaveSaving"
      @update:model-value="(open) => { if (!open) handleLeaveCancel(); }"
      @cancel="handleLeaveCancel"
    >
      <template #footer>
        <button type="button" class="xl-btn" :disabled="leaveSaving" @click="handleLeaveCancel">
          留在当前页
        </button>
        <button
          type="button"
          class="xl-btn xl-btn--danger"
          :disabled="leaveSaving"
          @click="handleLeaveDiscard"
        >
          放弃修改并离开
        </button>
        <button
          v-if="!store.conflictInfo"
          type="button"
          class="xl-btn xl-btn--primary"
          :disabled="leaveSaving"
          @click="handleLeaveSave"
        >
          {{ leaveSaving ? '正在保存…' : '保存并离开' }}
        </button>
      </template>
    </Modal>
  </main>
</template>

<style scoped>
.wb-page {
  max-width: 1440px;
  margin: 0 auto;
  padding: var(--space-5) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-4);
}

.wb-topbar {
  position: relative;
  z-index: var(--z-sticky);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-sm);
}

.wb-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: var(--brand-600);
}

.wb-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.wb-badge {
  padding: 2px 9px;
  border-radius: var(--radius-pill);
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  color: var(--text-secondary);
}

.wb-badge--round {
  border-color: var(--brand-200);
  background: var(--brand-100);
  color: var(--brand-700);
}

.wb-badge--saved {
  border-color: var(--semantic-success-border);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}

.wb-badge--conflict {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
}

.wb-badge--error {
  border-color: var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.wb-badge--readonly {
  border-color: var(--semantic-info-border);
  background: var(--semantic-info-bg);
  color: var(--semantic-info);
}

.wb-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.alert-card--warn {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
}

.alert-card--danger {
  border-color: var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
}

.alert-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.alert-desc {
  margin: 4px 0 0;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.alert-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.alert-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-2);
  color: var(--semantic-danger);
  font-size: var(--text-sm);
}

.issue-list,
.rule-warn-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 6px;
}

.rule-warn-list li {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--text-primary);
  font-size: var(--text-xs);
  line-height: 1.55;
}

.rule-warn-code {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: var(--radius-sm);
  background: var(--surface-solid);
  border: 1px solid var(--semantic-warning-border);
  color: var(--semantic-warning);
  font-family: var(--font-mono);
  font-size: 10px;
  font-weight: 600;
}

.issue-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--semantic-danger-border);
  background: var(--surface-solid);
  color: var(--text-primary);
  font-size: var(--text-xs);
  text-align: left;
  cursor: pointer;
}

.issue-btn:hover {
  border-color: var(--semantic-danger);
}

.issue-kind {
  font-family: var(--font-mono);
  font-size: 10px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: var(--radius-sm);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
}

.wb-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.wb-toolbar-right {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.wb-loading {
  padding: var(--space-8);
  text-align: center;
  color: var(--text-muted);
}

.wb-columns {
  display: grid;
  grid-template-columns: minmax(280px, 1fr) minmax(360px, 1.2fr) minmax(360px, 1.15fr);
  gap: var(--space-4);
  align-items: start;
}

.wb-middle {
  display: grid;
  gap: var(--space-4);
}

.seg-gap-hint {
  margin: 0 0 var(--space-2);
  padding: 6px 10px;
  border-radius: var(--radius-sm);
  border: 1px dashed var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.seg-list {
  display: grid;
  gap: var(--space-2);
}

.seg-item {
  width: 100%;
  text-align: left;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  cursor: pointer;
  display: grid;
  gap: 4px;
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.seg-item:hover {
  border-color: var(--brand-400);
}

.seg-item--selected {
  border-color: var(--brand-600);
  background: var(--brand-50);
}

.seg-meta {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-muted);
}

.seg-text {
  font-family: var(--font-serif);
  font-size: var(--text-base);
  line-height: 1.85;
  color: var(--text-primary);
}

.prop-actions {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.prop-progress {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass-subtle);
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-secondary);
}

.prop-list,
.rel-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: var(--space-2);
}

.rel-empty {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.prop-row {
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  cursor: pointer;
}

.prop-row--selected {
  border-color: var(--brand-600);
  background: var(--brand-50);
}

.prop-row--warn {
  border-color: var(--semantic-warning-border);
}

.prop-row__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.prop-code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  color: var(--brand-900);
}

.prop-select {
  max-width: 220px;
  padding: 4px 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  font-size: var(--text-xs);
}

.prop-select--warn {
  border-color: var(--semantic-warning);
  background: var(--semantic-warning-bg);
}

.prop-sublabel-warn {
  margin: 6px 0 0;
  padding: 3px 8px;
  border-radius: var(--radius-sm);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  font-size: 11px;
}

.prop-text {
  margin: 6px 0 0;
  font-size: var(--text-xs);
  color: var(--text-secondary);
  line-height: 1.65;
}

.rel-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: 8px 10px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  cursor: pointer;
}

.rel-item--selected {
  border-color: var(--brand-600);
  background: var(--brand-50);
}

.rel-expr {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--brand-900);
  word-break: break-all;
}

.rel-form {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px dashed var(--border-glass);
  display: grid;
  gap: var(--space-3);
}

.rel-form__row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: var(--space-2);
}

.rel-field {
  display: grid;
  gap: 4px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.rel-field select {
  padding: 6px 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  font-size: var(--text-xs);
}

.identity-picker {
  display: grid;
  gap: 6px;
}

.identity-title {
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.identity-checks {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.identity-check {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-glass);
  background: var(--surface-solid);
  font-size: var(--text-xs);
}

code {
  font-family: var(--font-mono);
  font-size: 0.9em;
  padding: 1px 5px;
  border-radius: var(--radius-sm);
  background: var(--brand-50);
  color: var(--brand-700);
}

@media (max-width: 1279px) {
  .wb-columns {
    grid-template-columns: 1fr;
  }
}
</style>
