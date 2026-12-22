<script setup lang="ts">
import { ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import {
  createSample,
  createSampleFromFreeze,
  listFrozenDocuments,
  getFrozenDocument,
  type CreateSampleItem,
  type FrozenDocumentSummary,
  type FrozenDocumentDetail,
} from '@/api/teach';

const router = useRouter();

const sampleName = ref('');
const sourceType = ref('A');
const guideVersion = ref('v1');
const textSnapshot = ref('');

interface EditableItem {
  itemType: 'P' | 'R';
  seqNo: number;
  charStart: string;
  charEnd: string;
  labelL1: string;
  labelL2: string;
  relType: string;
  fromSeq: string;
  toSeq: string;
  explanation: string;
}

const items = ref<EditableItem[]>([]);

const saving = ref(false);
const error = ref('');

// —— 定稿复制：冻结文书选择与预览 ——
const frozenDocuments = ref<FrozenDocumentSummary[]>([]);
const selectedDocId = ref<number | null>(null);
const frozenDetail = ref<FrozenDocumentDetail | null>(null);
const loadingFrozen = ref(false);

function nextSeqFor(type: 'P' | 'R'): number {
  const sameType = items.value.filter((it) => it.itemType === type);
  return sameType.reduce((max, it) => Math.max(max, it.seqNo), 0) + 1;
}

function addItem(type: 'P' | 'R'): void {
  items.value.push({
    itemType: type,
    seqNo: nextSeqFor(type),
    charStart: '',
    charEnd: '',
    labelL1: '',
    labelL2: '',
    relType: '',
    fromSeq: '',
    toSeq: '',
    explanation: '',
  });
}

function removeItem(index: number): void {
  items.value.splice(index, 1);
}

function toInt(value: string): number | undefined {
  const trimmed = value.trim();
  if (trimmed === '') return undefined;
  const n = Number(trimmed);
  return Number.isFinite(n) ? n : undefined;
}

async function loadFrozenDocuments(): Promise<void> {
  loadingFrozen.value = true;
  error.value = '';
  try {
    frozenDocuments.value = await listFrozenDocuments();
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载已冻结文书失败';
  } finally {
    loadingFrozen.value = false;
  }
}

async function onSelectFrozenDocument(): Promise<void> {
  if (selectedDocId.value == null) {
    frozenDetail.value = null;
    return;
  }
  loadingFrozen.value = true;
  error.value = '';
  try {
    frozenDetail.value = await getFrozenDocument(selectedDocId.value);
    // 用冻结快照回填原文与指南版本，供教师核对
    textSnapshot.value = frozenDetail.value.textSnapshot;
    guideVersion.value = frozenDetail.value.guideVersion;
    // 生成逐条解释的草稿条目（只读内容 + 空解释）
    const next: EditableItem[] = [];
    for (const p of frozenDetail.value.propositions) {
      next.push({
        itemType: 'P',
        seqNo: p.seqNo,
        charStart: p.charStart != null ? String(p.charStart) : '',
        charEnd: p.charEnd != null ? String(p.charEnd) : '',
        labelL1: '',
        labelL2: '',
        relType: '',
        fromSeq: '',
        toSeq: '',
        explanation: '',
      });
    }
    for (const r of frozenDetail.value.relations) {
      next.push({
        itemType: 'R',
        seqNo: r.seqNo,
        charStart: '',
        charEnd: '',
        labelL1: '',
        labelL2: '',
        relType: r.relType ?? '',
        fromSeq: r.fromRef ?? '',
        toSeq: r.toRef ?? '',
        explanation: '',
      });
    }
    items.value = next;
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载冻结文书详情失败';
  } finally {
    loadingFrozen.value = false;
  }
}

// 切到「定稿复制」时加载冻结文书列表；切回「自编」清空
watch(sourceType, (value) => {
  if (value === 'F') {
    if (frozenDocuments.value.length === 0) {
      void loadFrozenDocuments();
    }
  } else {
    selectedDocId.value = null;
    frozenDetail.value = null;
    items.value = [];
    textSnapshot.value = '';
  }
});

async function submit(): Promise<void> {
  error.value = '';
  if (!sampleName.value.trim()) {
    error.value = '样例名称不能为空';
    return;
  }

  // 定稿复制：走 from-freeze 派生
  if (sourceType.value === 'F') {
    if (selectedDocId.value == null) {
      error.value = '请选择一份已冻结文书作为来源';
      return;
    }
    const explanations = items.value
      .filter((it) => it.explanation.trim() !== '')
      .map((it) => ({
        itemType: it.itemType,
        seqNo: it.seqNo,
        explanation: it.explanation.trim(),
      }));
    saving.value = true;
    try {
      const sampleId = await createSampleFromFreeze({
        sampleName: sampleName.value.trim(),
        docId: selectedDocId.value,
        explanations,
      });
      void router.push({ name: 'teach-sample-detail', params: { sampleId } });
    } catch (e: unknown) {
      error.value = e instanceof Error ? e.message : '派生标准答案失败';
    } finally {
      saving.value = false;
    }
    return;
  }

  // 自编案例：走原有 createSample
  if (!textSnapshot.value.trim()) {
    error.value = '原文快照不能为空';
    return;
  }
  if (textSnapshot.value.trim().length <= 200) {
    error.value = '原文快照须超过 200 字（固化前校验五项完成度）';
    return;
  }

  const payloadItems: CreateSampleItem[] = items.value.map((it) => {
    const base: CreateSampleItem = {
      itemType: it.itemType,
      seqNo: it.seqNo,
      explanation: it.explanation.trim() || undefined,
    };
    if (it.itemType === 'P') {
      base.charStart = toInt(it.charStart);
      base.charEnd = toInt(it.charEnd);
      base.labelL1 = it.labelL1.trim() || undefined;
      base.labelL2 = it.labelL2.trim() || undefined;
    } else {
      base.relType = it.relType.trim() || undefined;
      base.fromSeq = it.fromSeq.trim() || undefined;
      base.toSeq = it.toSeq.trim() || undefined;
    }
    return base;
  });

  saving.value = true;
  try {
    const sampleId = await createSample({
      sampleName: sampleName.value.trim(),
      sourceType: sourceType.value,
      guideVersion: guideVersion.value.trim(),
      textSnapshot: textSnapshot.value,
      items: payloadItems,
    });
    void router.push({ name: 'teach-sample-detail', params: { sampleId } });
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '创建失败';
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section>
    <div class="head">
      <button class="back" @click="router.push('/teach/samples')">← 返回列表</button>
      <button class="primary" :disabled="saving" @click="submit">
        {{ saving ? '保存中…' : '保存样例' }}
      </button>
    </div>

    <h1>新建标准答案样例</h1>
    <p class="sub">
      填写样例基本信息；自编案例需粘贴原文快照并逐条标注，定稿复制则从已冻结科研文书派生并逐条填写解释说明。
    </p>

    <p v-if="error" class="hint danger">{{ error }}</p>

    <div class="card">
      <h2>基本信息</h2>
      <div class="field">
        <label for="sampleName">样例名称</label>
        <input id="sampleName" v-model="sampleName" class="input" placeholder="例如：合同违约论证样例一" />
      </div>
      <div class="field">
        <label for="guideVersion">指南版本</label>
        <input id="guideVersion" v-model="guideVersion" class="input" placeholder="v1" />
      </div>
      <div class="field">
        <label for="sourceType">来源类型</label>
        <select id="sourceType" v-model="sourceType" class="input">
          <option value="A">自编案例</option>
          <option value="F">定稿复制</option>
        </select>
      </div>
    </div>

    <div v-if="sourceType === 'F'" class="card">
      <h2>选择已冻结科研文书</h2>
      <div class="field">
        <label for="frozenDoc">来源文书</label>
        <select id="frozenDoc" v-model="selectedDocId" class="input" @change="onSelectFrozenDocument">
          <option :value="null" disabled>请选择…</option>
          <option v-for="d in frozenDocuments" :key="d.docId" :value="d.docId">
            {{ d.caseNo ?? `文书 #${d.docId}` }}<template v-if="d.cause"> · {{ d.cause }}</template>（{{ d.guideVersion }}）
          </option>
        </select>
        <p class="hint">{{ loadingFrozen ? '加载中…' : `共 ${frozenDocuments.length} 份已冻结文书` }}</p>
      </div>

      <div v-if="frozenDetail" class="preview">
        <p class="mono">
          案号 {{ frozenDetail.caseNo ?? '—' }}｜案由 {{ frozenDetail.cause ?? '—' }}｜法院 {{ frozenDetail.court ?? '—' }}｜指南 {{ frozenDetail.guideVersion }}
        </p>
      </div>
    </div>

    <div v-if="sourceType === 'A'" class="card">
      <h2>原文快照</h2>
      <textarea
        v-model="textSnapshot"
        class="textarea"
        rows="8"
        placeholder="粘贴或录入作为标准答案依据的原文文本（固化需超过 200 字）…"
      ></textarea>
    </div>

    <div class="card">
      <div class="card-head">
        <h2>
          <template v-if="sourceType === 'F'">解释说明（{{ items.length }}）</template>
          <template v-else>标注条目（{{ items.length }}）</template>
        </h2>
        <div v-if="sourceType === 'A'" class="actions">
          <button class="ghost" @click="addItem('P')">+ 命题</button>
          <button class="ghost" @click="addItem('R')">+ 关系</button>
        </div>
      </div>

      <div v-if="items.length === 0" class="empty">
        <template v-if="sourceType === 'F'">请先在上方选择一份已冻结文书，其命题与关系将在此列出供逐条填写解释。</template>
        <template v-else>还没有条目，点击上方按钮添加命题或关系标注。</template>
      </div>

      <div v-for="(it, idx) in items" :key="idx" class="item">
        <div class="item-head">
          <span class="badge">{{ it.itemType === 'P' ? '命题' : '关系' }}</span>
          <span class="mono">#{{ it.seqNo }}</span>
          <button v-if="sourceType === 'A'" class="ghost danger-text" @click="removeItem(idx)">删除</button>
        </div>

        <template v-if="it.itemType === 'P'">
          <div class="row">
            <input v-model="it.charStart" class="input small" placeholder="起始下标" aria-label="起始下标" />
            <input v-model="it.charEnd" class="input small" placeholder="结束下标" aria-label="结束下标" />
            <input v-model="it.labelL1" class="input" placeholder="一级标签" aria-label="一级标签" />
            <input v-model="it.labelL2" class="input" placeholder="二级标签" aria-label="二级标签" />
          </div>
        </template>
        <template v-else>
          <div class="row">
            <input v-model="it.relType" class="input small" placeholder="关系类型" aria-label="关系类型" />
            <input v-model="it.fromSeq" class="input small" placeholder="起点（引用命题序号）" aria-label="起点序号" />
            <input v-model="it.toSeq" class="input small" placeholder="终点（引用命题序号）" aria-label="终点序号" />
          </div>
        </template>

        <input v-model="it.explanation" class="input" placeholder="说明（固化必填）" aria-label="说明" />
      </div>
    </div>
  </section>
</template>

<style scoped>
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.back {
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  padding: 6px 12px;
  background: transparent;
  color: var(--ink-soft);
  cursor: pointer;
}

.back:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}

h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 28px;
  font-weight: 600;
}

.sub {
  margin: 6px 0 0;
  color: var(--ink-soft);
  font-size: 13.5px;
}

.hint {
  margin: 8px 0 0;
  color: var(--ink-muted);
  font-size: 13px;
}

.hint.danger {
  color: var(--danger);
}

.card {
  margin-top: 24px;
  padding: 22px;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
}

.card h2 {
  margin: 0 0 16px;
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 600;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.field {
  margin-bottom: 14px;
}

.field:last-child {
  margin-bottom: 0;
}

.field label {
  display: block;
  margin-bottom: 5px;
  font-size: 12.5px;
  color: var(--ink-soft);
}

.input,
.textarea,
select.input {
  width: 100%;
  padding: 8px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
  color: var(--ink);
  font: inherit;
}

.input.small {
  width: auto;
}

.textarea {
  resize: vertical;
  line-height: 1.8;
}

.actions {
  display: flex;
  gap: 8px;
}

.ghost {
  padding: 6px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-soft);
  font-size: 12.5px;
  cursor: pointer;
}

.ghost:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}

.danger-text {
  color: var(--danger);
}

.empty {
  padding: 24px 0;
  color: var(--ink-muted);
  font-size: 13.5px;
  text-align: center;
}

.preview {
  margin-top: 8px;
  padding: 12px;
  border: 1px dashed var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
}

.item {
  padding: 14px;
  margin-top: 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
}

.item-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.item-head .ghost {
  margin-left: auto;
}

.row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.row .input {
  flex: 1;
  min-width: 80px;
}

.badge {
  padding: 2px 9px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  font-size: 11px;
  color: var(--accent-ink);
  background: var(--accent-soft);
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-muted);
}

.primary {
  padding: 8px 16px;
  border: 1px solid var(--ink);
  border-radius: var(--radius-sm);
  background: var(--ink);
  color: var(--paper);
  cursor: pointer;
}

.primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.primary:not(:disabled):hover {
  background: var(--accent-ink);
  border-color: var(--accent-ink);
}
</style>
