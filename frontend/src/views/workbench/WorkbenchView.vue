<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import {
  ArgumentDiagram,
  Dropdown,
  GlassCard,
  GuideDrawer,
  Modal,
  SegTools,
  Tooltip,
  useToast,
  type DropdownItem,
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
import { getAnnotationMockController } from '@/mocks/annotationMockBridge';
import { useAnnotationStore } from '@/stores/annotation';
import { findRecommendedSplitOffset } from '@/utils/segmentation';

const route = useRoute();
const store = useAnnotationStore();
const toast = useToast();

const guideOpen = ref(false);
const submitModalOpen = ref(false);
const withdrawModalOpen = ref(false);
const quoteProtect = ref(true);
const mockCtrl = computed(() => getAnnotationMockController());
const unavailableSim = ref(mockCtrl.value?.isUnavailable() ?? false);

// 新增关系表单状态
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
  const propsItems = store.propositions
    .filter((p) => !p.labelCode || !store.nonPropositionCodes.has(p.labelCode))
    .map((p) => ({
      key: `PROPOSITION:${p.id}`,
      label: `${p.code} (${p.subLabelCode || p.labelCode || '未标'})`,
    }));
  const relItems = store.relations.map((r) => ({
    key: `RELATION:${r.id}`,
    label: `${r.code} [${r.type} 关系节点]`,
  }));
  return [...propsItems, ...relItems];
});

const selectedSegmentIndex = computed(() =>
  store.segments.findIndex((s) => s.id === store.selectedSegmentId),
);
const canSplitSelected = computed(() => {
  if (store.readOnly || selectedSegmentIndex.value < 0) return false;
  const seg = store.segments[selectedSegmentIndex.value];
  return findRecommendedSplitOffset(store.textSnapshot, seg, quoteProtect.value) !== null;
});
const canMergeSelected = computed(
  () => !store.readOnly && selectedSegmentIndex.value >= 0 && selectedSegmentIndex.value < store.segments.length - 1,
);

const saveStatusLabel = computed(() => {
  switch (store.saveStatus) {
    case 'saving':
      return '保存中…';
    case 'saved':
      return `已同步 v${store.version}`;
    case 'conflict':
      return '版本冲突 (3001)';
    case 'error':
      return '存在待修正项';
    default:
      return `当前版本 v${store.version}`;
  }
});

const debugMenuItems = computed<DropdownItem[]>(() => [
  {
    key: 'bump-version',
    label: '模拟并发修改（触发 409/3001）',
    description: '服务端 version +1，下次保存即冲突并保留本地草稿',
  },
  {
    key: 'trigger-3004',
    label: '模拟未标命题提交（触发 400/3004）',
    description: '清空首条命题标签后发起提交，验证 issues 逐项定位',
  },
  {
    key: 'toggle-501',
    label: unavailableSim.value ? '关闭 501/3005 后端空壳模拟' : '开启 501/3005 后端空壳模拟',
    description: '模拟 M1 真实后端未开放持久化的返回态',
  },
  { key: 'div', label: '', divider: true },
  { key: 'reset-mock', label: '重置本页 MSW 演示数据', danger: true },
]);

async function loadData(): Promise<void> {
  try {
    await store.loadWorkbench(parsedTaskId.value, parsedDocId.value);
    if (store.segments.length > 0 && !store.selectedSegmentId) {
      store.selectedSegmentId = store.segments[0].id;
    }
    syncDefaultEndpoints();
  } catch {
    toast.error(store.lastError || '加载工作台失败');
  }
}

function syncDefaultEndpoints(): void {
  const opts = selectableEndpoints.value;
  if (opts.length >= 2) {
    newFromKey.value = opts[0].key;
    newToKey.value = opts[1].key;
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
  if (prop) {
    store.selectedSegmentId = prop.segmentId;
  }
}

function selectRelation(relId: string): void {
  store.selectedRelationId = relId;
}

function handleSplit(): void {
  const idx = selectedSegmentIndex.value;
  if (idx < 0) return;
  const target = store.segments[idx];
  const offset = findRecommendedSplitOffset(store.textSnapshot, target, quoteProtect.value);
  if (offset === null) {
    toast.warning('当前片段无合适切点或受引号/括号保护');
    return;
  }
  store.pushSegmentUndoSnapshot();
  const nextId = `seg_${Date.now().toString(36).slice(-4)}`;
  const nextSegments = store.segments.slice();
  nextSegments.splice(
    idx,
    1,
    { id: target.id, charStart: target.charStart, charEnd: offset },
    { id: nextId, charStart: offset, charEnd: target.charEnd },
  );
  store.segments = nextSegments;
  toast.info('已在本地拆分片段，请点击「保存切分」写入草稿');
}

function handleMerge(): void {
  const idx = selectedSegmentIndex.value;
  if (idx < 0 || idx >= store.segments.length - 1) return;
  store.pushSegmentUndoSnapshot();
  const cur = store.segments[idx];
  const next = store.segments[idx + 1];
  const updated = store.segments.slice();
  updated.splice(idx, 2, { id: cur.id, charStart: cur.charStart, charEnd: next.charEnd });
  store.segments = updated;
  toast.info('已在本地合并相邻片段，请点击「保存切分」写入草稿');
}

function handleUndo(): void {
  if (store.undoSegmentsLocal()) {
    toast.info(`已撤销，剩余 ${store.segmentUndoStack.length}/20 步`);
  }
}

function handleRedo(): void {
  if (store.redoSegmentsLocal()) {
    toast.info('已重做切分操作');
  }
}

async function persistSegments(): Promise<void> {
  const ok = await store.saveSegments();
  if (ok) {
    toast.success(`切分已保存，当前共享版本 v${store.version}`);
  } else {
    toast.warning(store.lastError);
  }
}

function onLabelChange(prop: AnnotationProposition, code: string): void {
  const target = store.labels.find((l) => l.code === code);
  if (!target) {
    prop.labelCode = null;
    prop.subLabelCode = null;
    return;
  }
  if (target.level === LabelConfigItem.level._2 && target.parentCode) {
    prop.labelCode = target.parentCode;
    prop.subLabelCode = target.code;
  } else {
    prop.labelCode = target.code;
    prop.subLabelCode = null;
  }
}

function currentLabelSelectValue(prop: AnnotationProposition): string {
  return prop.subLabelCode || prop.labelCode || '';
}

async function persistPropositions(): Promise<void> {
  const ok = await store.savePropositions();
  if (ok) {
    toast.success(`命题标注已保存，当前共享版本 v${store.version}`);
  } else {
    toast.warning(store.lastError);
  }
}

async function addAndSaveRelation(): Promise<void> {
  const nextIndex = store.relations.length + 1;
  const newId = `rel_${Date.now().toString(36).slice(-5)}`;
  const newCode = `R${nextIndex}`;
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

  const nextList = [...store.relations, nextRel];
  const ok = await store.saveRelations(nextList);
  if (ok) {
    newIdentityMembers.value = [];
    toast.success(`已添加关系 ${newCode}，当前共享版本 v${store.version}`);
  } else {
    toast.error(store.lastError);
  }
}

async function removeRelation(relId: string): Promise<void> {
  const nextList = store.relations.filter((r) => r.id !== relId);
  const ok = await store.saveRelations(nextList);
  if (ok) {
    toast.success(`已移除关系并保存（v${store.version}）`);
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

async function handleDebugAction(key: string): Promise<void> {
  const ctrl = mockCtrl.value;
  if (!ctrl) {
    toast.info('当前未启用 DEV MSW 模式');
    return;
  }
  if (key === 'bump-version') {
    const serverV = ctrl.bumpVersion(store.docId);
    toast.warning(`已模拟他人保存：服务端已升级到 v${serverV}，本页仍停在 v${store.version}；现在点击任意保存或提交将触发 409/3001`);
  } else if (key === 'trigger-3004') {
    if (store.readOnly) {
      toast.warning('当前处于只读态，请先撤回提交再测试 3004 校验');
      return;
    }
    if (store.propositions.length > 0) {
      store.propositions[0].labelCode = null;
      store.propositions[0].subLabelCode = null;
      const saved = await store.savePropositions();
      if (saved) {
        const submitted = await store.submitCurrentRound();
        if (!submitted) {
          toast.warning(store.lastError);
        }
      }
    }
  } else if (key === 'toggle-501') {
    unavailableSim.value = !unavailableSim.value;
    ctrl.setUnavailable(unavailableSim.value);
    toast.info(
      unavailableSim.value
        ? '已开启 501/3005 模拟：后续 B 域请求将返回 M1 后端未开放状态'
        : '已关闭 501/3005 模拟，恢复 MSW 正常联调响应',
    );
  } else if (key === 'reset-mock') {
    ctrl.reset();
    unavailableSim.value = false;
    await loadData();
    toast.success('已重置 MSW 演示数据并重新载入工作台');
  }
}
</script>

<template>
  <main class="wb-page">
    <header class="wb-topbar">
      <div class="wb-title-block">
        <p class="wb-eyebrow">
          P2 正式标注 · Task #{{ store.taskId }} / Doc #{{ store.docId }} · 指南 {{ store.guideVersion }}
        </p>
        <h1>
          标注工作台
          <span class="wb-badge wb-badge--round">
            {{ store.round === AnnotationRound.RELATION ? '关系轮' : '命题轮' }}
          </span>
          <span class="wb-badge" :class="`wb-badge--${store.saveStatus}`">{{ saveStatusLabel }}</span>
          <span v-if="store.readOnly" class="wb-badge wb-badge--readonly">已提交 · 只读</span>
        </h1>
      </div>

      <div class="wb-actions">
        <Tooltip content="随时查阅正式指南 v1.2 要素与关系图元">
          <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        </Tooltip>
        <Dropdown
          v-if="mockCtrl"
          :items="debugMenuItems"
          align="right"
          label="MSW 联调场景"
          @select="handleDebugAction"
        />
        <button
          v-if="!store.readOnly"
          type="button"
          class="xl-btn xl-btn--primary xl-btn--sm"
          :disabled="store.loading || store.saveStatus === 'saving'"
          @click="submitModalOpen = true"
        >
          提交本轮
        </button>
        <button
          v-else
          type="button"
          class="xl-btn xl-btn--danger xl-btn--sm"
          :disabled="!store.latestSubmission || store.saveStatus === 'saving'"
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
          <strong>版本冲突（3001）· 已保留你的本地草稿</strong>
          <p class="alert-desc">
            服务端最新版本为 <code>v{{ store.conflictInfo.currentVersion }}</code>（由用户 #{{ store.conflictInfo.updatedBy }}
            于 {{ store.conflictInfo.updatedAt }} 更新），当前页面草稿基于 <code>v{{ store.version }}</code>。
          </p>
        </div>
        <div class="alert-actions">
          <button type="button" class="xl-btn xl-btn--primary xl-btn--sm" @click="loadData">
            刷新最新服务端数据
          </button>
          <button type="button" class="xl-btn xl-btn--sm" @click="store.clearConflict">
            暂留本地草稿
          </button>
        </div>
      </div>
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

    <!-- 工具条 -->
    <section class="wb-toolbar">
      <SegTools
        :can-split="canSplitSelected"
        :can-merge="canMergeSelected"
        :undo-count="store.segmentUndoStack.length"
        :redo-count="store.segmentRedoStack.length"
        :disabled="store.readOnly"
        v-model:quote-protect="quoteProtect"
        @split="handleSplit"
        @merge="handleMerge"
        @undo="handleUndo"
        @redo="handleRedo"
      />
      <button
        type="button"
        class="xl-btn xl-btn--sm"
        :disabled="store.readOnly || store.saveStatus === 'saving'"
        @click="persistSegments"
      >
        保存切分
      </button>
    </section>

    <div v-if="store.loading" class="wb-loading">正在按契约载入标注工作台…</div>

    <section v-else class="wb-columns">
      <!-- 左栏：原文切分 -->
      <GlassCard
        title="一、裁判理由与切分（UC-07）"
        subtitle="UTF-16 零基左闭右开区间 · 点击片段联动命题"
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
            <span class="seg-text">{{ store.textSnapshot.slice(seg.charStart, seg.charEnd) }}</span>
          </button>
        </div>
      </GlassCard>

      <!-- 中栏：命题要素 + 论证关系 -->
      <div class="wb-middle">
        <GlassCard
          title="二、命题要素标注（UC-08）"
          subtitle="标签动态取自任务快照 · 非论证要素不参与关系端点"
        >
          <template #actions>
            <button
              type="button"
              class="xl-btn xl-btn--primary xl-btn--sm"
              :disabled="store.readOnly || store.saveStatus === 'saving'"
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
                  :disabled="store.readOnly"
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
          subtitle="支持嵌套关系节点（RELATION）与集合关系 I"
        >
          <ul class="rel-list">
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
                :disabled="store.readOnly"
                @click.stop="removeRelation(rel.id)"
              >
                移除
              </button>
            </li>
          </ul>

          <div v-if="!store.readOnly && store.relationsEditable" class="rel-form">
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

    <GuideDrawer v-model="guideOpen" />

    <Modal
      v-model="submitModalOpen"
      title="确认提交本轮标注？"
      description="提交将携带当前共享版本号进行原子校验并生成不可变快照，草稿转为只读态并进入待裁定清单。"
      confirm-text="确认提交"
      @confirm="confirmSubmit"
    />

    <Modal
      v-model="withdrawModalOpen"
      title="确认撤回本人提交？"
      description="仅当裁定尚未开始时允许撤回；撤回后恢复可编辑状态，原提交记录仍保留在历史中。"
      tone="danger"
      confirm-text="确认撤回"
      @confirm="confirmWithdraw"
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
