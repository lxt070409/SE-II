<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import {
  getSample,
  freezeSample,
  type SampleDetail,
  type SampleItem,
} from '@/api/teach';

const route = useRoute();
const router = useRouter();

const sampleId = Number(route.params.sampleId);

const loading = ref(true);
const error = ref('');
const detail = ref<SampleDetail | null>(null);
const freezing = ref(false);
const freezeGuide = ref('');

const ITEM_TYPE_LABELS: Record<string, string> = { P: '命题', R: '关系' };

function formatRange(item: SampleItem): string {
  if (item.charStart != null && item.charEnd != null) {
    return `[${item.charStart}, ${item.charEnd})`;
  }
  return '—';
}

function itemLabel(item: SampleItem): string {
  if (item.itemType === 'P') {
    return [item.labelL1, item.labelL2].filter(Boolean).join(' / ') || '未标注';
  }
  return item.relType || '未标注';
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    detail.value = await getSample(sampleId);
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载失败';
  } finally {
    loading.value = false;
  }
}

async function doFreeze(): Promise<void> {
  if (!detail.value) return;
  const guide = freezeGuide.value.trim() || detail.value.version.guideVersion;
  freezing.value = true;
  try {
    await freezeSample(sampleId, { guideVersion: guide });
    await load();
    freezeGuide.value = '';
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '固化失败';
  } finally {
    freezing.value = false;
  }
}

onMounted(load);
</script>

<template>
  <section>
    <div class="head">
      <button class="back" @click="router.push('/teach/samples')">← 返回列表</button>
      <div v-if="detail" class="meta">
        <span class="badge" :class="{ frozen: detail.version.frozen }">
          {{ detail.version.frozen ? '已固化' : '草稿' }}
        </span>
        <span class="mono">v{{ detail.version.versionNo }}</span>
      </div>
    </div>

    <p v-if="loading" class="hint">正在加载…</p>
    <p v-else-if="error" class="hint danger">{{ error }}</p>

    <template v-else-if="detail">
      <h1>{{ detail.sampleName }}</h1>
      <p class="sub">来源 {{ detail.sourceType }} · 指南 {{ detail.version.guideVersion }}</p>

      <div class="card">
        <h2>原文快照</h2>
        <p class="snapshot">{{ detail.version.textSnapshot }}</p>
      </div>

      <div class="card">
        <div class="card-head">
          <h2>标注条目（{{ detail.version.items.length }}）</h2>
        </div>
        <table class="table">
          <thead>
            <tr>
              <th>#</th>
              <th>类型</th>
              <th>标签 / 关系</th>
              <th>范围</th>
              <th>说明</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in detail.version.items" :key="item.itemId">
              <td class="mono">{{ item.seqNo }}</td>
              <td>
                <span class="badge">{{ ITEM_TYPE_LABELS[item.itemType] ?? item.itemType }}</span>
              </td>
              <td class="strong">{{ itemLabel(item) }}</td>
              <td class="mono">{{ formatRange(item) }}</td>
              <td class="soft">{{ item.explanation || '—' }}</td>
            </tr>
            <tr v-if="detail.version.items.length === 0">
              <td colspan="5" class="soft">暂无标注条目</td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="!detail.version.frozen" class="card">
        <h2>固化版本</h2>
        <p class="soft">固化后样例置为只读，可作为练习发布。固化不可撤销。</p>
        <div class="freeze-row">
          <input
            v-model="freezeGuide"
            class="input"
            :placeholder="detail.version.guideVersion"
            aria-label="指南版本"
          />
          <button class="primary" :disabled="freezing" @click="doFreeze">
            {{ freezing ? '固化中…' : '固化' }}
          </button>
        </div>
      </div>
    </template>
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

.meta {
  display: flex;
  align-items: center;
  gap: 10px;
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
  margin: 28px 0;
  color: var(--ink-muted);
  font-size: 14px;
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
  margin: 0 0 12px;
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 600;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.snapshot {
  margin: 0;
  color: var(--ink-soft);
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
}

.table {
  width: 100%;
  border-collapse: collapse;
}

.table th,
.table td {
  padding: 10px 12px;
  text-align: left;
  border-bottom: 1px solid var(--rule);
  font-size: 13px;
}

.table th {
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.08em;
  color: var(--ink-muted);
}

.table tbody tr:last-child td {
  border-bottom: none;
}

.strong {
  font-weight: 600;
}

.soft {
  color: var(--ink-soft);
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-soft);
}

.badge {
  padding: 2px 9px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  font-size: 11px;
  color: var(--ink-soft);
}

.badge.frozen {
  border-color: var(--success);
  color: var(--success);
}

.freeze-row {
  display: flex;
  gap: 12px;
  margin-top: 14px;
}

.input {
  flex: 1;
  max-width: 320px;
  padding: 8px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: var(--paper);
  color: var(--ink);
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
