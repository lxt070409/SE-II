<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import {
  listSamples,
  type SampleSummary,
} from '@/api/teach';

const router = useRouter();

const loading = ref(true);
const error = ref('');
const samples = ref<SampleSummary[]>([]);
const total = ref(0);
const page = ref(1);
const size = 20;

const STATUS_LABELS: Record<number, string> = {
  0: '草稿',
  1: '已固化',
};

function statusLabel(status: number): string {
  return STATUS_LABELS[status] ?? '未知';
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    const data = await listSamples(page.value, size);
    samples.value = data.items;
    total.value = data.total;
  } catch (e: unknown) {
    error.value = e instanceof Error ? e.message : '加载失败';
  } finally {
    loading.value = false;
  }
}

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size)));

function goto(pageNo: number): void {
  if (pageNo < 1 || pageNo > totalPages.value || pageNo === page.value) return;
  page.value = pageNo;
  void load();
}

function openSample(sampleId: number): void {
  void router.push({ name: 'teach-sample-detail', params: { sampleId } });
}

onMounted(load);
</script>

<template>
  <section>
    <div class="head">
      <div>
        <h1>标准答案样例</h1>
        <p class="sub">教师制作教学样例，固化后可作为练习发布给班级与学生。</p>
      </div>
      <RouterLink to="/teach/samples/new" class="primary">新建样例</RouterLink>
    </div>

    <p v-if="loading" class="hint">正在加载…</p>
    <p v-else-if="error" class="hint danger">{{ error }}</p>
    <p v-else-if="samples.length === 0" class="hint">还没有样例，点击「新建样例」开始制作。</p>

    <table v-else class="table">
      <thead>
        <tr>
          <th>名称</th>
          <th>来源</th>
          <th>版本</th>
          <th>状态</th>
          <th>来源时间</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="s in samples" :key="s.sampleId" @click="openSample(s.sampleId)">
          <td class="strong">{{ s.sampleName }}</td>
          <td>{{ s.sourceType }}</td>
          <td class="mono">v{{ s.latestVersionNo }}</td>
          <td>
            <span class="badge" :class="{ frozen: s.status === 1 }">{{ statusLabel(s.status) }}</span>
          </td>
          <td class="mono">{{ s.sourceCopiedAt ? new Date(s.sourceCopiedAt).toLocaleString() : '—' }}</td>
        </tr>
      </tbody>
    </table>

    <div v-if="totalPages > 1" class="pager">
      <button :disabled="page <= 1" @click="goto(page - 1)">上一页</button>
      <span class="mono">{{ page }} / {{ totalPages }}</span>
      <button :disabled="page >= totalPages" @click="goto(page + 1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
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

.primary {
  padding: 9px 16px;
  border: 1px solid var(--ink);
  border-radius: var(--radius-sm);
  background: var(--ink);
  color: var(--paper);
  font-size: 13px;
  text-decoration: none;
  cursor: pointer;
}

.primary:hover {
  background: var(--accent-ink);
  border-color: var(--accent-ink);
}

.hint {
  margin: 28px 0;
  color: var(--ink-muted);
  font-size: 14px;
}

.hint.danger {
  color: var(--danger);
}

.table {
  width: 100%;
  border-collapse: collapse;
  background: var(--paper-raised);
  border: 1px solid var(--rule);
}

.table th,
.table td {
  padding: 13px 16px;
  text-align: left;
  border-bottom: 1px solid var(--rule);
  font-size: 13.5px;
}

.table th {
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.1em;
  color: var(--ink-muted);
  background: rgba(216, 209, 194, 0.25);
}

.table tbody tr {
  cursor: pointer;
}

.table tbody tr:hover {
  background: var(--accent-soft);
}

.table tbody tr:last-child td {
  border-bottom: none;
}

.strong {
  font-weight: 600;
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

.pager {
  margin-top: 20px;
  display: flex;
  align-items: center;
  gap: 14px;
  justify-content: flex-end;
}

.pager button {
  padding: 6px 13px;
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-soft);
  cursor: pointer;
}

.pager button:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.pager button:not(:disabled):hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}
</style>
