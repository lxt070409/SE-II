<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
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
import { findRecommendedSplitOffset, sliceSegmentText } from '@/utils/segmentation';

const demoLinks = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false' ? [
  { to: '/workbench/documents/101?taskId=1', label: 'Doc #101 命题轮' },
  { to: '/workbench/documents/102?taskId=1', label: 'Doc #102 关系轮' },
] : [];
const DevMenu = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false'
  ? defineAsyncComponent(() => import('./WorkbenchDevMenu.vue'))
  : null;

const route = useRoute();
const store = useAnnotationStore();
const toast = useToast();

const guideOpen = ref(false);
const submitModalOpen = ref(false);
const withdrawModalOpen = ref(false);
const discardModalOpen = ref(false);

const newRelType = ref<'S' | 'A' | 'J' | 'M' | 'I'>('S');
const newFromKey = ref('');
const newToKey = ref('');
const newIdentityMembers = ref<string[]>([]);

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

const selectableEndpoints = computed(() => {
  const propItems = store.propositions
    .filter((p) => !p.labelCode || !store.nonPropositionCodes.has(p.labelCode))
    .map((p) => ({
      key: `PROPOSITION:${p.id}`,
      label: `${p.code} (${p.subLabelCode || p.labelCode || '未标'})`,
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

const canSplitSelected = computed(() => {
  if (!store.canEditSegmentsAndPropositions || selectedSegmentIndex.value < 0) return false;
  const seg = store.segments[selectedSegmentIndex.value];
  return (
    findRecommendedSplitOffset(
      store.textSnapshot,
      seg,
      true,
      store.charStart,
      store.charEnd,
    ) !== null
  );
});

const canMergeSelected = computed(
  () =>
    store.canEditSegmentsAndPropositions &&
    selectedSegmentIndex.value >= 0 &&
    selectedSegmentIndex.value < store.segments.length - 1,
);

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

function resetRelationForm(): void {
  newRelType.value = 'S';
  newIdentityMembers.value = [];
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

onMounted(() => {
  void loadData();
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

function formatRefLabel(refItem: AnnotationRef): string {
  if (refItem.kind === AnnotationRef.kind.PROPOSITION) {
    return store.propositions.find((p) => p.id === refItem.id)?.code ?? refItem.id;
  }
  return store.relations.find((r) => r.id === refItem.id)?.code ?? refItem.id;
}

function formatRelationExpr(rel: AnnotationRelation): string {
  if (rel.type === IdentityAnnotationRelation.type.I) {
    return `${rel.code}: I(${rel.memberRefs.map(formatRefLabel).join(', ')})`;
  }
  return `${rel.code}: ${rel.type}(${formatRefLabel(rel.fromRef)} → ${formatRefLabel(rel.toRef)})`;
}

function selectSegment(segId: string): void {
  store.selectedSegmentId = segId;
  const matched = store.propositions.find((p) => p.segmentId === segId);
  store.selectedPropositionId = matched?.id ?? null;
}

function selectProposition(propId: string): void {
  store.selectedPropositionId = propId;
  const prop = store.propositions.find((p) => p.id === propId);
  if (prop) store.selectedSegmentId = prop.segmentId;
}

function selectRelation(relId: string): void {
  store.selectedRelationId = relId;
}

function handleSplit(): void {
  if (!store.selectedSegmentId) return;
  if (store.splitSegmentLocal(store.selectedSegmentId, true)) {
    toast.info('已同步拆分片段与命题（未保存），点击「保存切分与命题」或提交时自动落盘');
  } else {
    toast.warning('当前片段无安全切点或受引号/代理对保护');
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
    toast.success(`切分与命题已串行保存（v${store.version}）`);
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
  const ok = store.dirty.segments ? await store.saveAllDirty() : await store.savePropositions();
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

async function addAndSaveRelation(): Promise<void> {
  if (!store.canEditRelations) return;
  const usedIds = new Set(store.relations.map((r) => r.id));
  let seq = store.relations.length + 1;
  while (usedIds.has(`rel_${seq}`)) seq++;
  const newId = `rel_${seq}`;
  const newCode = `R${seq}`;

  let nextRel: AnnotationRelation;
  if (newRelType.value === 'I') {
    if (newIdentityMembers.value.length < 2) {
      toast.warning('同一关系（I）至少选择两个成员');
      return;
    }
    nextRel = {
      id: newId,
      code: newCode,
      type: IdentityAnnotationRelation.type.I,
      memberRefs: newIdentityMembers.value.map(parseRefKey),
    };
  } else {
    if (!newFromKey.value || !newToKey.value) {
      toast.warning('请选择关系的起点与终点');
      return;
    }
    nextRel = {
      id: newId,
      code: newCode,
      type: newRelType.value as DirectedAnnotationRelation.type,
      fromRef: parseRefKey(newFromKey.value),
      toRef: parseRefKey(newToKey.value),
    };
  }

  // 先写入本地草稿再保存：若触发 409/3001，候选关系完整保留在草稿中可重放
  if (!store.addRelationLocal(nextRel)) {
    toast.warning(store.lastError);
    return;
  }
  const ok = await store.saveRelations();
  if (ok) {
    newIdentityMembers.value = [];
    toast.success(`已添加关系 ${newCode}（v${store.version}）`);
  } else if (store.conflictInfo) {
    toast.warning('版本冲突（3001），新增的候选关系已保留在本地草稿中');
  } else {
    toast.error(store.lastError);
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
          :disabled="!store.canEditSegmentsAndPropositions"
          :quote-protect="true" lock-quote-protect
          @split="handleSplit"
          @merge="handleMerge"
          @undo="handleUndo"
          @redo="handleRedo"
        />
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :disabled="!store.canEditSegmentsAndPropositions || !store.hasUnsavedChanges || store.saveStatus === 'saving'"
          @click="persistSegmentsAndPropositions"
        >
          保存切分与命题
        </button>
      </section>

      <section class="wb-columns">
        <!-- 左栏：原文切分 -->
        <GlassCard
          title="一、裁判理由与切分（UC-07）"
          :subtitle="
            store.canEditSegmentsAndPropositions
              ? `工作台范围 [${store.charStart}, ${store.charEnd}) · 切分自动同步命题`
              : '当前轮次命题集合已冻结或只读，切分不可修改'
          "
          variant="elevated"
        >
          <div class="seg-list">
            <button
              v-for="(seg, idx) in store.segments"
              :key="seg.id"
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
              store.canEditSegmentsAndPropositions
                ? '标签动态取自任务快照 · 非论证要素不参与关系端点'
                : '命题集合已冻结或只读，作为关系标注基准'
            "
          >
            <template #actions>
              <button
                type="button"
                class="xl-btn xl-btn--primary xl-btn--sm"
                :disabled="!store.canEditSegmentsAndPropositions || store.saveStatus === 'saving'"
                @click="persistPropositions"
              >
                保存命题
              </button>
            </template>

            <ul class="prop-list">
              <li
                v-for="prop in store.propositions"
                :key="prop.id"
                class="prop-row"
                :class="{ 'prop-row--selected': store.selectedPropositionId === prop.id }"
                @click="selectProposition(prop.id)"
              >
                <div class="prop-row__head">
                  <span class="prop-code">{{ prop.code }}</span>
                  <select
                    class="prop-select"
                    :disabled="!store.canEditSegmentsAndPropositions"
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
                <p class="prop-text">{{ prop.text }}</p>
              </li>
            </ul>
          </GlassCard>

          <GlassCard
            title="三、论证关系标注（UC-09）"
            :subtitle="
              store.canEditRelations
                ? '支持嵌套关系节点（RELATION）与集合关系 I · 双图拓扑判环'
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
                    <option value="S">S · 支持</option>
                    <option value="A">A · 反对</option>
                    <option value="J">J · 组合</option>
                    <option value="M">M · 匹配</option>
                    <option value="I">I · 同一（集合）</option>
                  </select>
                </label>

                <template v-if="newRelType !== 'I'">
                  <label class="rel-field">
                    <span>起点（fromRef）</span>
                    <select v-model="newFromKey">
                      <option v-for="ep in selectableEndpoints" :key="ep.key" :value="ep.key">
                        {{ ep.label }}
                      </option>
                    </select>
                  </label>
                  <label class="rel-field">
                    <span>终点（toRef）</span>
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

        <!-- 右栏：实时 SVG 图示 -->
        <GlassCard
          title="四、实时论证图示（UC-10）"
          subtitle="纯前端消费 propositions + relations 零延迟分层绘制"
          variant="elevated"
        >
          <ArgumentDiagram
            :propositions="store.propositions"
            :relations="store.relations"
            :non-proposition-codes="store.nonPropositionCodes"
            :selected-proposition-id="store.selectedPropositionId"
            :selected-relation-id="store.selectedRelationId"
            @select-proposition="selectProposition"
            @select-relation="selectRelation"
          />
        </GlassCard>
      </section>
    </template>

    <GuideDrawer v-model="guideOpen" />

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

.issue-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 6px;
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
