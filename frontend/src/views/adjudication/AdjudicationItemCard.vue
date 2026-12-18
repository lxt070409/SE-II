<script setup lang="ts">
import { computed } from 'vue';
import {
  AdjudicationDecisionItem,
  type AdjudicationDecisionAction,
  type AdjudicationRelationType,
  type NormalizedComparisonForm,
  type NormalizedComparisonItem,
} from '@/api/adjudication';
import { GlassCard } from '@/components';
import {
  MAX_COMMENT_LENGTH,
  MAX_MERGED_TEXT_LENGTH,
  V12_ADJUDICATION_LABELS,
  isIncompleteIdentityForm,
  isIdentityRelationType,
  rawMemberKeys,
} from '@/utils/adjudicationRules';

const props = defineProps<{
  item: NormalizedComparisonItem;
  annotatorNameMap: ReadonlyMap<number, string>;
  draft: AdjudicationDecisionItem | undefined;
  submitted: AdjudicationDecisionItem | undefined;
  selected: boolean;
  dirty: boolean;
  readOnly: boolean;
  submitting: boolean;
  siblingGroupKeys: readonly string[];
  isGroupAuthoritative: boolean;
  endpointOptions: ReadonlyArray<{ key: string; label: string }>;
  roundRemainingCount: number | null;
  roundRawConflicts: number | null;
}>();

const emit = defineEmits<{
  'toggle-select': [checked: boolean];
  'select-version': [versionId: number];
  'adopt-exclusive': [versionId: number];
  'update-draft': [patch: Partial<AdjudicationDecisionItem>];
  'clear-draft': [];
  'submit-single': [];
}>();

const decisionOptions: Array<{ value: AdjudicationDecisionAction; label: string }> = [
  { value: AdjudicationDecisionItem.decision.SELECT_VERSION, label: '采纳某标注版本' },
  { value: AdjudicationDecisionItem.decision.MERGE, label: '合并修订文本' },
  { value: AdjudicationDecisionItem.decision.CREATE_NEW, label: '新建 / 重标定稿' },
  { value: AdjudicationDecisionItem.decision.EXCLUDE, label: '剔除此条目' },
];

const relationTypes: AdjudicationRelationType[] = [
  AdjudicationDecisionItem.relationType.S,
  AdjudicationDecisionItem.relationType.A,
  AdjudicationDecisionItem.relationType.J,
  AdjudicationDecisionItem.relationType.M,
  AdjudicationDecisionItem.relationType.I,
];

const statusInfo = computed<{ label: string; cls: string }>(() => {
  if (props.dirty) {
    return { label: '已修改 · 待提交', cls: 'item-status--dirty' };
  }
  if (props.submitted) {
    return { label: `本会话已提交：${decisionSummaryLabel(props.submitted)}`, cls: 'item-status--decided' };
  }
  if (!props.item.conflict) {
    return { label: '版本一致', cls: 'item-status--ok' };
  }
  if (props.roundRemainingCount === 0) {
    return { label: '服务端已裁定（历史未回显）', cls: 'item-status--decided' };
  }
  if (
    props.roundRemainingCount !== null &&
    props.roundRawConflicts !== null &&
    props.roundRemainingCount < props.roundRawConflicts
  ) {
    return { label: '状态未知（可能已裁或待裁）', cls: 'item-status--conflict' };
  }
  return { label: '存在分歧 · 未选方案', cls: 'item-status--conflict' };
});

function formatRelationForm(form: NormalizedComparisonForm): string {
  if (!form.present) return '（该版本未标注）';
  if (isIdentityRelationType(form.relationType)) {
    if (isIncompleteIdentityForm(form)) {
      return 'I（多成员同一关系 · 成员数据不完整）';
    }
    return `I(${rawMemberKeys(form.memberKeys).join(', ')})`;
  }
  return `${form.relationType ?? '?'}(${form.subjectKey ?? '?'} → ${form.objectKey ?? '?'})`;
}

const identityMemberKeys = computed<string[]>(() => rawMemberKeys(props.draft?.memberKeys));

function toggleIdentityMember(key: string, checked: boolean): void {
  const current = identityMemberKeys.value;
  const next = checked
    ? Array.from(new Set([...current, key]))
    : current.filter((member) => member !== key);
  emit('update-draft', { memberKeys: next });
}

function handleRelationTypeChange(rawType: string): void {
  const relationType = rawType as AdjudicationRelationType;
  if (isIdentityRelationType(relationType)) {
    emit('update-draft', {
      relationType,
      memberKeys: props.draft?.memberKeys ?? [],
      subjectKey: null,
      objectKey: null,
    });
    return;
  }
  emit('update-draft', {
    relationType,
    memberKeys: undefined,
    subjectKey: props.draft?.subjectKey ?? null,
    objectKey: props.draft?.objectKey ?? null,
  });
}

function decisionSummaryLabel(d: AdjudicationDecisionItem): string {
  switch (d.decision) {
    case AdjudicationDecisionItem.decision.SELECT_VERSION:
      return `采纳版本 #${d.sourceVersionId ?? '?'}`;
    case AdjudicationDecisionItem.decision.MERGE:
      return '合并修订';
    case AdjudicationDecisionItem.decision.CREATE_NEW:
      return d.labelCode ? `新建/重标（${d.labelCode}）` : `新建关系（${d.relationType ?? '?'}）`;
    case AdjudicationDecisionItem.decision.EXCLUDE:
      return '已剔除';
    default:
      return String(d.decision);
  }
}

function handleDecisionSelectChange(rawVal: string): void {
  if (!rawVal) {
    emit('clear-draft');
    return;
  }
  const next = rawVal as AdjudicationDecisionAction;
  if (next === AdjudicationDecisionItem.decision.SELECT_VERSION) {
    const firstValid = props.item.forms.find((f) => f.present && !isIncompleteIdentityForm(f));
    emit('update-draft', {
      decision: next,
      sourceVersionId: firstValid?.versionId ?? null,
    });
    return;
  }
  emit('update-draft', { decision: next });
}
</script>

<template>
  <GlassCard
    variant="elevated"
    :class="{
      'conflict-card': item.conflict && !submitted && !dirty && roundRemainingCount !== 0,
      'decided-card': (Boolean(submitted) || (item.conflict && roundRemainingCount === 0)) && !dirty,
      'dirty-card': dirty,
    }"
  >
    <template #header>
      <div class="item-head">
        <label v-if="!readOnly && draft" class="select-check">
          <input
            type="checkbox"
            :checked="selected"
            :disabled="submitting"
            @change="(e) => emit('toggle-select', (e.target as HTMLInputElement).checked)"
          />
          <span class="item-key">{{ item.itemKey }}</span>
        </label>
        <span v-else class="item-key">{{ item.itemKey }}</span>

        <span class="item-status" :class="statusInfo.cls">
          {{ statusInfo.label }}
        </span>

        <span v-if="siblingGroupKeys.length > 1" class="group-pill">
          {{ isGroupAuthoritative ? '同区间分歧组' : '同编号前缀候选（请人工核对）' }}：{{ siblingGroupKeys.join(' / ') }}
        </span>
      </div>
    </template>

    <template v-if="!readOnly && dirty" #actions>
      <div class="card-head-actions">
        <button
          type="button"
          class="xl-btn xl-btn--ghost xl-btn--sm"
          :disabled="submitting"
          @click="emit('clear-draft')"
        >
          撤销修改
        </button>
        <button
          type="button"
          class="xl-btn xl-btn--sm"
          :disabled="submitting"
          @click="emit('submit-single')"
        >
          单独提交此项
        </button>
      </div>
    </template>

    <!-- 多版本并排展示 -->
    <div class="version-grid">
      <div
        v-for="form in item.forms"
        :key="form.versionId"
        class="version-box"
        :class="{
          'version-box--missing': !form.present,
          'version-box--incomplete': isIncompleteIdentityForm(form),
          'version-box--chosen':
            !readOnly &&
            draft?.decision === AdjudicationDecisionItem.decision.SELECT_VERSION &&
            draft?.sourceVersionId === form.versionId,
        }"
      >
        <div class="version-box__head">
          <strong>{{ annotatorNameMap.get(form.versionId) ?? `版本 #${form.versionId}` }}</strong>
          <span class="mono">版本 #{{ form.versionId }}</span>
        </div>

        <template v-if="form.present">
          <template v-if="item.itemType === 'PROPOSITION'">
            <span class="label-badge">{{ form.labelCode || '未标标签' }}</span>
            <p class="version-text">{{ form.text }}</p>
          </template>
          <template v-else>
            <p class="rel-preview mono">{{ formatRelationForm(form) }}</p>
            <p v-if="isIncompleteIdentityForm(form)" class="incomplete-note">
              该条为多成员同一关系，完整成员数据暂未由服务端返回，请勿按二元关系强行覆盖。
            </p>
          </template>

          <div v-if="!readOnly" class="version-actions">
            <button
              type="button"
              class="xl-btn xl-btn--sm"
              :disabled="submitting || isIncompleteIdentityForm(form)"
              @click="emit('select-version', form.versionId)"
            >
              采纳此版本
            </button>
            <button
              v-if="
                item.itemType === 'PROPOSITION' &&
                isGroupAuthoritative &&
                siblingGroupKeys.length > 1
              "
              type="button"
              class="xl-btn xl-btn--primary xl-btn--sm"
              :disabled="submitting"
              @click="emit('adopt-exclusive', form.versionId)"
            >
              采纳并剔除同区间其余项
            </button>
          </div>
        </template>
        <p v-else class="missing-text">该版本未包含此条目</p>
      </div>
    </div>

    <!-- 裁定操作面板（只读态隐藏；未选择方案时不自动预填，防止覆盖已保存结论） -->
    <div v-if="!readOnly" class="decision-panel">
      <div class="decision-row">
        <label class="dec-field">
          <span>裁定方式</span>
          <select
            :value="draft?.decision ?? ''"
            :disabled="submitting"
            @change="(e) => handleDecisionSelectChange((e.target as HTMLSelectElement).value)"
          >
            <option value="">暂不修改（未选择方案，不会提交覆盖）</option>
            <option v-for="opt in decisionOptions" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </option>
          </select>
        </label>

        <label
          v-if="
            draft &&
            item.itemType === 'PROPOSITION' &&
            (draft.decision === AdjudicationDecisionItem.decision.CREATE_NEW ||
              draft.decision === AdjudicationDecisionItem.decision.MERGE)
          "
          class="dec-field"
        >
          <span>要素标签（形式理由须选具体二级标签）</span>
          <select
            :value="draft.labelCode ?? ''"
            :disabled="submitting"
            @change="
              (e) =>
                emit('update-draft', {
                  labelCode: (e.target as HTMLSelectElement).value || null,
                })
            "
          >
            <option value="">请选择要素标签</option>
            <option v-for="lbl in V12_ADJUDICATION_LABELS" :key="lbl.code" :value="lbl.code">
              {{ lbl.code }} · {{ lbl.displayName }}
            </option>
          </select>
        </label>
      </div>

      <template v-if="draft">
        <label v-if="draft.decision === AdjudicationDecisionItem.decision.MERGE" class="dec-field">
          <span class="field-label-row">
            <span>合并后正文（必填，最多 {{ MAX_MERGED_TEXT_LENGTH }} 字）</span>
            <span class="mono">{{ (draft.mergedText ?? '').trim().length }} / {{ MAX_MERGED_TEXT_LENGTH }}</span>
          </span>
          <textarea
            rows="2"
            :maxlength="MAX_MERGED_TEXT_LENGTH"
            :disabled="submitting"
            placeholder="请输入合并修订后的完整文本"
            :value="draft.mergedText ?? ''"
            @input="
              (e) =>
                emit('update-draft', {
                  mergedText: (e.target as HTMLTextAreaElement).value,
                })
            "
          />
        </label>

        <div
          v-if="
            item.itemType === 'RELATION' &&
            (draft.decision === AdjudicationDecisionItem.decision.CREATE_NEW ||
              draft.decision === AdjudicationDecisionItem.decision.MERGE)
          "
          class="decision-row"
        >
          <label class="dec-field">
            <span>关系类型（必填）</span>
            <select
              :value="draft.relationType ?? 'S'"
              :disabled="submitting"
              @change="
                (e) => handleRelationTypeChange((e.target as HTMLSelectElement).value)
              "
            >
              <option v-for="rt in relationTypes" :key="rt" :value="rt">{{ rt }}</option>
            </select>
          </label>

          <template v-if="isIdentityRelationType(draft.relationType)">
            <div class="dec-field identity-members">
              <span>成员编号（多选，至少两个不同成员）</span>
              <div class="identity-member-list">
                <label v-for="ep in endpointOptions" :key="ep.key" class="identity-member-option">
                  <input
                    type="checkbox"
                    :disabled="submitting"
                    :value="ep.key"
                    :checked="identityMemberKeys.includes(ep.key)"
                    @change="
                      (e) => toggleIdentityMember(ep.key, (e.target as HTMLInputElement).checked)
                    "
                  />
                  <span>{{ ep.key }}</span>
                  <small>{{ ep.label }}</small>
                </label>
              </div>
              <p v-if="identityMemberKeys.length < 2" class="identity-member-hint">
                已选 {{ identityMemberKeys.length }} 个成员，请至少选择两个不同成员。
              </p>
            </div>
          </template>
          <template v-else>
            <label class="dec-field">
              <span>起点编号（必填）</span>
              <input
                type="text"
                :list="`endpoints-${item.itemKey}`"
                :disabled="submitting"
                placeholder="例如 P1 或 R1"
                :value="draft.subjectKey ?? ''"
                @input="
                  (e) =>
                    emit('update-draft', {
                      subjectKey: (e.target as HTMLInputElement).value,
                    })
                "
              />
            </label>

            <label class="dec-field">
              <span>终点编号（必填）</span>
              <input
                type="text"
                :list="`endpoints-${item.itemKey}`"
                :disabled="submitting"
                placeholder="例如 P2 或 R2"
                :value="draft.objectKey ?? ''"
                @input="
                  (e) =>
                    emit('update-draft', {
                      objectKey: (e.target as HTMLInputElement).value,
                    })
                "
              />
            </label>

            <datalist :id="`endpoints-${item.itemKey}`">
              <option v-for="ep in endpointOptions" :key="ep.key" :value="ep.key">
                {{ ep.label }}
              </option>
            </datalist>
          </template>
        </div>

        <label class="dec-field">
          <span class="field-label-row">
            <span>
              {{
                draft.decision === AdjudicationDecisionItem.decision.EXCLUDE
                  ? '剔除原因（必填）'
                  : '裁定说明（可选）'
              }}
            </span>
            <span class="mono">{{ (draft.comment ?? '').trim().length }} / {{ MAX_COMMENT_LENGTH }}</span>
          </span>
          <input
            type="text"
            :maxlength="MAX_COMMENT_LENGTH"
            :disabled="submitting"
            :placeholder="
              draft.decision === AdjudicationDecisionItem.decision.EXCLUDE
                ? '请说明剔除理由（例如：同区间重复候选或非论证成分）'
                : '可选填写裁定依据'
            "
            :value="draft.comment ?? ''"
            @input="
              (e) =>
                emit('update-draft', {
                  comment: (e.target as HTMLInputElement).value,
                })
            "
          />
        </label>
      </template>
    </div>
  </GlassCard>
</template>

<style scoped>
.conflict-card {
  border-color: var(--semantic-warning-border);
}

.decided-card {
  border-color: var(--semantic-success-border);
}

.dirty-card {
  border-color: var(--brand-500);
}

.item-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.card-head-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.select-check {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.select-check input {
  accent-color: var(--brand-600);
}

.item-key {
  font-family: var(--font-mono);
  font-size: var(--text-md);
  font-weight: 700;
  color: var(--brand-900);
}

.item-status {
  padding: 2px 9px;
  border-radius: var(--radius-pill);
  font-size: 11px;
  font-weight: 600;
}

.item-status--conflict {
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  border: 1px solid var(--semantic-warning-border);
}

.item-status--dirty {
  background: var(--brand-50);
  color: var(--brand-700);
  border: 1px solid var(--brand-300);
}

.item-status--decided {
  background: var(--brand-100);
  color: var(--brand-700);
  border: 1px solid var(--brand-200);
}

.item-status--ok {
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
  border: 1px solid var(--semantic-success-border);
}

.group-pill {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--semantic-warning-border);
  background: var(--surface-solid);
  color: var(--semantic-warning);
  font-family: var(--font-mono);
  font-size: 11px;
}

.version-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: var(--space-3);
}

.version-box {
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  display: grid;
  gap: var(--space-2);
}

.version-box--missing {
  background: var(--tag-non-bg);
  border-style: dashed;
}

.version-box--incomplete {
  border-color: var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
}

.version-box--chosen {
  border-color: var(--brand-600);
  background: var(--brand-50);
}

.version-box__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--text-xs);
  color: var(--brand-900);
}

.mono {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-muted);
}

.label-badge {
  justify-self: start;
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: var(--tag-sm-bg);
  border: 1px solid var(--tag-sm-border);
  color: var(--tag-sm-fg);
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
}

.version-text {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-sm);
  line-height: 1.75;
  color: var(--text-primary);
  word-break: break-word;
}

.missing-text {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.incomplete-note {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--semantic-warning);
  line-height: 1.6;
}

.rel-preview {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--brand-900);
}

.version-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: 4px;
}

.decision-panel {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px dashed var(--border-glass);
  display: grid;
  gap: var(--space-3);
}

.decision-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--space-2);
}

.dec-field {
  display: grid;
  gap: 4px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.field-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.dec-field input,
.dec-field select,
.dec-field textarea {
  padding: 7px 9px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  font-size: var(--text-xs);
  color: var(--text-primary);
}
</style>
