<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue';
import { getExportScopeSummary, type ExportFormat, type ExportScopeSummaryVO } from '@/api/admin';
import { ApiError } from '@/api/http';
import { useAuthStore } from '@/stores/auth';
import { saveBlobAsFile } from '@/utils/browserDownload';
import { formatFileSize, isExportActive as isExportInProgress } from '@/utils/adminExports';
import { GlassCard, useToast } from '@/components';
import { useDocumentExportStore, type ExportRecordEntry } from '@/stores/documentExport';
import {
  EXPORT_FORMAT_OPTIONS,
  MAX_EXPORT_FILENAME_LENGTH,
  MAX_EXPORT_GUIDE_VERSION_LENGTH,
  formatExportStatusLabel,
} from '@/utils/exportRules';

const props = defineProps<{
  docId: number;
  docNo?: string | null;
}>();

const exportStore = useDocumentExportStore();
const toast = useToast();

const selectedFormats = ref<ExportFormat[]>(['JSON']);
const fileName = ref('');
const includeRelationDiagram = ref(true);
const guideVersion = ref('');
const clockTick = ref(Date.now());

let expiryClockTimer: ReturnType<typeof setInterval> | null = null;

const auth = useAuthStore();
const summary = ref<ExportScopeSummaryVO | null>(null);
const rechecking = ref(false);
const scopeError = ref('');
let verification = 0;

async function verifyScope(): Promise<void> {
  const id = props.docId;
  const seq = ++verification;
  scopeError.value = '';
  if (!Number.isSafeInteger(id) || id < 1 || auth.activeRole !== 'ADJUDICATOR') {
    scopeError.value = '文书编号无效或当前角色无权导出';
    summary.value = null;
    exportStore.resetForDocument(0);
    rechecking.value = false;
    return;
  }
  rechecking.value = true;
  try {
    const result = await getExportScopeSummary({ docId: id });
    if (seq !== verification) return;
    if (result.docId !== id || result.docCount !== 1) {
      throw new ApiError(4002, '未确认该文书已定稿，请重新核验', 409);
    }
    summary.value = result;
    exportStore.bindDocument(id);
  } catch (err) {
    if (seq !== verification) return;
    scopeError.value = err instanceof Error ? err.message : '无法核验文书定稿状态，请重试';
    if (err instanceof ApiError && (err.code === 4002 || [401, 403, 404].includes(err.status))) {
      summary.value = null;
      exportStore.resetForDocument(0);
    }
  } finally {
    if (seq === verification) rechecking.value = false;
  }
}

watch([() => props.docId, () => auth.session], () => {
  summary.value = null;
  guideVersion.value = '';
  fileName.value = '';
  selectedFormats.value = ['JSON'];
  includeRelationDiagram.value = true;
  if (exportStore.activeDocId !== props.docId) exportStore.resetForDocument(props.docId);
  void verifyScope();
}, { immediate: true, flush: 'sync' });

// 轻量刷新本地时钟（每 30 秒），确保接近有效期的已完成记录能及时切换为已过期态
expiryClockTimer = setInterval(() => {
  clockTick.value = Date.now();
}, 30_000);

onUnmounted(() => {
  verification += 1;
  if (expiryClockTimer !== null) {
    clearInterval(expiryClockTimer);
    expiryClockTimer = null;
  }
  exportStore.stopAllPolling();
});

const selectedFormatSet = computed(() => new Set<ExportFormat>(selectedFormats.value));
const isLocked = computed(() => rechecking.value || !summary.value || !!scopeError.value || exportStore.creating);
const canCreate = computed(
  () => Boolean(summary.value) && !isLocked.value && selectedFormats.value.length > 0,
);

function toggleFormat(fmt: ExportFormat): void {
  const next = new Set(selectedFormats.value);
  if (next.has(fmt)) next.delete(fmt);
  else next.add(fmt);
  selectedFormats.value = EXPORT_FORMAT_OPTIONS.map((o) => o.value).filter((v) => next.has(v));
}

function selectAllFormats(): void {
  selectedFormats.value = EXPORT_FORMAT_OPTIONS.map((o) => o.value);
}

function selectDataFormats(): void {
  selectedFormats.value = ['JSON', 'XLSX'];
}

function clearFormats(): void {
  selectedFormats.value = [];
}

function isExpiredNow(record: ExportRecordEntry): boolean {
  return exportStore.isRecordExpired(record, clockTick.value);
}

function statusPillClass(record: ExportRecordEntry): string {
  if (isExportInProgress(record.status)) return 'exp-pill exp-pill--running';
  if (record.status === 'FAILED') return 'exp-pill exp-pill--failed';
  if (isExpiredNow(record)) return 'exp-pill exp-pill--expired';
  return 'exp-pill exp-pill--done';
}

async function handleCreateExport(): Promise<void> {
  if (!canCreate.value) return;
  const entry = await exportStore.startExport({
    docId: props.docId,
    isFrozen: Boolean(summary.value),
    formats: [...selectedFormats.value],
    fileName: fileName.value.trim() || null,
    includeRelationDiagram: includeRelationDiagram.value,
    guideVersion: guideVersion.value.trim() || null,
  });
  if (entry) {
    toast.info(`导出任务 #${entry.exportId} · ${formatExportStatusLabel(entry.status)}`);
  } else if (exportStore.lastError) {
    toast.warning(exportStore.lastError);
  }
}

async function handleRecreateFromRecord(record: ExportRecordEntry): Promise<void> {
  if (isLocked.value) return;
  selectedFormats.value = [...record.formats];
  fileName.value = record.requestedFileName ?? '';
  includeRelationDiagram.value = record.includeRelationDiagram;
  guideVersion.value = record.guideVersion ?? '';
  const entry = await exportStore.startExport({
    docId: props.docId,
    isFrozen: Boolean(summary.value),
    formats: [...record.formats],
    fileName: record.requestedFileName,
    includeRelationDiagram: record.includeRelationDiagram,
    guideVersion: record.guideVersion,
  });
  if (entry) {
    toast.info(`已按相同参数重新发起导出任务 #${entry.exportId}`);
  } else if (exportStore.lastError) {
    toast.warning(exportStore.lastError);
  }
}

async function handleManualRefresh(exportId: number): Promise<void> {
  if (isLocked.value) return;
  const fresh = await exportStore.pollExportOnce(exportId, { resumePolling: true });
  if (fresh) {
    toast.info(`导出任务 #${exportId} 当前状态：${formatExportStatusLabel(fresh.status)}`);
  } else if (exportStore.lastError) {
    toast.warning(exportStore.lastError);
  }
}

async function handleDownload(record: ExportRecordEntry): Promise<void> {
  if (isLocked.value) return;
  clockTick.value = Date.now();
  const artifact = await exportStore.downloadRecord(record.exportId, clockTick.value);
  if (!artifact) {
    const latest = exportStore.records.find((r) => r.exportId === record.exportId);
    toast.warning(latest?.downloadError || exportStore.lastError || '无法下载该导出文件');
    return;
  }

  saveBlobAsFile(artifact.blob, artifact.fileName);
  toast.success(`已开始下载 ${artifact.fileName}（${formatFileSize(artifact.blob.size)}）`);
}
</script>

<template>
  <GlassCard
    variant="elevated"
    class="export-card"
    title="导出定稿数据与图示"
    :subtitle="`文书 ${docNo || '#' + docId} · 仅导出本篇定稿，其他文书可继续标注`"
  >
    <div class="exp-head-row">
      <span v-if="summary && !scopeError">
        已冻结定稿 · {{ summary.propositionCount }} 条命题 · {{ summary.relationCount }} 条关系
        <template v-if="summary.guideVersion"> · 指南 {{ summary.guideVersion }}</template>
      </span>
      <button class="xl-btn xl-btn--sm" :disabled="rechecking || exportStore.creating" @click="verifyScope">
        {{ rechecking ? '核验中…' : '刷新冻结状态' }}
      </button>
    </div>
    <p v-if="scopeError" class="exp-warn" role="alert">{{ scopeError }}</p>
    <p v-if="!summary" role="status">{{ rechecking ? '正在核验文书定稿状态…' : '当前无法导出' }}</p>
    <template v-else>
      <div class="exp-section">
        <div class="exp-head-row">
          <strong class="exp-label">选择导出格式（可多选 1～6 种）</strong>
          <div class="exp-quick-actions">
            <button
              type="button"
              class="xl-btn xl-btn--ghost xl-btn--sm"
              :disabled="isLocked"
              @click="selectAllFormats"
            >
              全选 6 种
            </button>
            <button
              type="button"
              class="xl-btn xl-btn--ghost xl-btn--sm"
              :disabled="isLocked"
              @click="selectDataFormats"
            >
              仅结构化数据
            </button>
            <button
              type="button"
              class="xl-btn xl-btn--ghost xl-btn--sm"
              :disabled="isLocked"
              @click="clearFormats"
            >
              清空
            </button>
          </div>
        </div>

        <div class="format-grid" role="group" aria-label="导出格式选择">
          <label
            v-for="opt in EXPORT_FORMAT_OPTIONS"
            :key="opt.value"
            class="format-item"
            :class="{ 'format-item--selected': selectedFormatSet.has(opt.value) }"
          >
            <input
              type="checkbox"
              :checked="selectedFormatSet.has(opt.value)"
              :disabled="isLocked"
              @change="toggleFormat(opt.value)"
            />
            <span class="format-meta">
              <strong class="format-code">{{ opt.label }}</strong>
              <small class="format-desc">{{ opt.description }}</small>
            </span>
          </label>
        </div>
      </div>

      <div class="exp-options-grid">
        <label class="exp-field">
          <span>自定义文件名（可选，最多 {{ MAX_EXPORT_FILENAME_LENGTH }} 字；留空由系统自动命名）</span>
          <input
            v-model="fileName"
            type="text"
            :maxlength="MAX_EXPORT_FILENAME_LENGTH"
            :disabled="isLocked"
            placeholder="例如：2026_苏01民初104号_定稿导出"
          />
        </label>

        <label class="exp-field">
          <span>指南版本（选填，须与定稿一致，留空自动使用定稿版本）</span>
          <input
            v-model="guideVersion"
            type="text"
            :maxlength="MAX_EXPORT_GUIDE_VERSION_LENGTH"
            :disabled="isLocked"
            :placeholder="summary.guideVersion || '使用定稿版本'"
          />
        </label>
      </div>

      <div class="exp-submit-row">
        <label class="exp-check">
          <input v-model="includeRelationDiagram" type="checkbox" :disabled="isLocked" />
          <span>导出包中包含论证结构关系图示</span>
        </label>

        <div class="exp-submit-actions">
          <span v-if="exportStore.hasActivePolling" class="exp-polling-hint" role="status">
            正在轮询 {{ exportStore.activePollingIds.length }} 项导出任务…
          </span>
          <button
            type="button"
            class="xl-btn xl-btn--primary"
            :disabled="!canCreate"
            :title="
              selectedFormats.length === 0
                ? '请至少选择一种导出格式'
                : '导出本篇定稿，若仍在生成则自动查询进度'
            "
            @click="handleCreateExport"
          >
            {{
              exportStore.creating
                ? '正在提交导出任务…'
                : `发起单文书导出（已选 ${selectedFormats.length} 种格式）`
            }}
          </button>
        </div>
      </div>

      <p v-if="exportStore.serviceUnavailableNotice" class="exp-warn" role="status">
        {{ exportStore.serviceUnavailableNotice }}
      </p>
      <p v-else-if="exportStore.lastError" class="exp-err" role="alert">
        {{ exportStore.lastError }}
      </p>

      <!-- 本会话导出留痕列表（只读，不可删改；过期仍保留 SHA-256 校验记录） -->
      <div v-if="exportStore.records.length > 0" class="exp-records">
        <div class="exp-head-row">
          <strong class="exp-label">本次会话导出记录（共 {{ exportStore.records.length }} 条，只读留痕）</strong>
        </div>

        <article
          v-for="record in exportStore.records"
          :key="record.exportId"
          class="exp-record-card"
        >
          <div class="exp-record-top">
            <div class="exp-record-title">
              <span class="exp-id">任务 #{{ record.exportId }}</span>
              <span :class="statusPillClass(record)">
                {{ formatExportStatusLabel(record.status, isExpiredNow(record)) }}
              </span>
              <span class="exp-formats">{{ record.formats.join(' / ') }}</span>
            </div>

            <div class="exp-record-actions">
              <button
                v-if="!record.pollStoppedFatal && (isExportInProgress(record.status) || record.pollNotice)"
                type="button"
                class="xl-btn xl-btn--ghost xl-btn--sm"
                :disabled="isLocked"
                @click="handleManualRefresh(record.exportId)"
              >
                刷新状态
              </button>

              <template v-if="record.status === 'DONE'">
                <button
                  v-if="isExpiredNow(record)"
                  type="button"
                  class="xl-btn xl-btn--sm"
                  disabled
                  title="文件下载链接已超过有效期"
                >
                  链接已过期
                </button>
                <button
                  v-else-if="!record.fileUrl"
                  type="button"
                  class="xl-btn xl-btn--sm"
                  disabled
                  title="服务端未返回有效下载地址"
                >
                  暂无下载地址
                </button>
                <button
                  v-else
                  type="button"
                  class="xl-btn xl-btn--primary xl-btn--sm"
                  :disabled="record.downloading || isLocked"
                  @click="handleDownload(record)"
                >
                  {{ record.downloading ? '正在下载…' : '下载导出文件' }}
                </button>

                <button
                  v-if="isExpiredNow(record) || !record.fileUrl"
                  type="button"
                  class="xl-btn xl-btn--primary xl-btn--sm"
                  :disabled="isLocked"
                  @click="handleRecreateFromRecord(record)"
                >
                  按相同参数重新导出
                </button>
              </template>

              <button
                v-if="
                  record.status === 'FAILED' ||
                  (record.pollStoppedFatal && record.status !== 'DONE')
                "
                type="button"
                class="xl-btn xl-btn--primary xl-btn--sm"
                :disabled="isLocked"
                @click="handleRecreateFromRecord(record)"
              >
                重新发起导出
              </button>
            </div>
          </div>

          <div class="exp-meta-grid">
            <div class="exp-meta-cell">
              <span>文件名</span>
              <strong>{{ record.fileName || '—' }}</strong>
            </div>
            <div class="exp-meta-cell">
              <span>文件大小</span>
              <strong>{{ formatFileSize(record.fileSize) }}</strong>
            </div>
            <div class="exp-meta-cell">
              <span>导出完成时间</span>
              <strong>{{ record.exportedAt ?? (isExportInProgress(record.status) ? '导出中…' : '—') }}</strong>
            </div>
            <div class="exp-meta-cell">
              <span>下载有效期至</span>
              <strong>{{ record.expiresAt ?? '—' }}</strong>
            </div>
            <div v-if="record.sha256" class="exp-meta-cell exp-meta-cell--wide">
              <span>文件校验摘要（SHA-256，过期后仍保留留痕）</span>
              <strong class="exp-hash">{{ record.sha256 }}</strong>
            </div>
          </div>

          <p v-if="record.status === 'FAILED'" class="exp-err-inline" role="alert">
            失败原因：{{ record.failureReason || '导出任务执行失败，请稍后重试' }}
          </p>
          <p v-else-if="isExpiredNow(record)" class="exp-warn-inline" role="status">
            该导出文件的临时下载链接已过期或已被清理，当前仅保留只读留痕与校验哈希；如需文件请点击「按相同参数重新导出」。
          </p>
          <p v-if="record.pollNotice" class="exp-warn-inline" role="status">
            {{ record.pollNotice }}
          </p>
          <p v-if="record.downloadError" class="exp-err-inline" role="alert">
            {{ record.downloadError }}
          </p>
        </article>
      </div>
    </template>
  </GlassCard>
</template>

<style scoped>
.export-card {
  border-color: var(--brand-300);
}

.exp-section {
  display: grid;
  gap: var(--space-3);
}

.exp-head-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.exp-label {
  font-size: var(--text-sm);
  color: var(--brand-900);
}

.exp-quick-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.format-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}

.format-item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.format-item--selected {
  border-color: var(--brand-500);
  background: var(--brand-50);
}

.format-item input {
  margin-top: 2px;
  accent-color: var(--brand-600);
}

.format-meta {
  display: grid;
  gap: 2px;
}

.format-code {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--brand-900);
}

.format-desc {
  font-size: 11px;
  color: var(--text-secondary);
  line-height: 1.45;
}

.exp-options-grid {
  margin-top: var(--space-4);
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}

.exp-field {
  display: grid;
  gap: 6px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.exp-field input {
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-solid);
  color: var(--text-primary);
  font-size: var(--text-xs);
}

.exp-submit-row {
  margin-top: var(--space-4);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.exp-check {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-xs);
  color: var(--text-primary);
  cursor: pointer;
}

.exp-check input {
  accent-color: var(--brand-600);
}

.exp-submit-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
}

.exp-polling-hint {
  font-size: var(--text-xs);
  color: var(--brand-700);
  font-weight: 500;
}

.exp-warn,
.exp-warn-inline {
  margin: var(--space-3) 0 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-warning-border);
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  font-size: var(--text-xs);
  line-height: 1.6;
}

.exp-err,
.exp-err-inline {
  margin: var(--space-3) 0 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
  font-size: var(--text-xs);
  line-height: 1.6;
}

.exp-records {
  margin-top: var(--space-5);
  display: grid;
  gap: var(--space-3);
  padding-top: var(--space-4);
  border-top: 1px dashed var(--border-glass-strong);
}

.exp-record-card {
  padding: var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass-strong);
  background: var(--surface-glass-subtle);
  display: grid;
  gap: var(--space-3);
}

.exp-record-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.exp-record-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.exp-id {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  color: var(--brand-900);
}

.exp-formats {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--text-secondary);
}

.exp-pill {
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  font-size: 11px;
  font-weight: 600;
}

.exp-pill--running {
  background: var(--brand-100);
  color: var(--brand-700);
  border: 1px solid var(--brand-200);
}

.exp-pill--done {
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
  border: 1px solid var(--semantic-success-border);
}

.exp-pill--expired {
  background: var(--semantic-warning-bg);
  color: var(--semantic-warning);
  border: 1px solid var(--semantic-warning-border);
}

.exp-pill--failed {
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
  border: 1px solid var(--semantic-danger-border);
}

.exp-record-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.exp-meta-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
}

.exp-meta-cell {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-glass);
  background: var(--surface-solid);
  display: grid;
  gap: 2px;
}

.exp-meta-cell--wide {
  grid-column: 1 / -1;
}

.exp-meta-cell span {
  font-size: 11px;
  color: var(--text-muted);
}

.exp-meta-cell strong {
  font-size: var(--text-xs);
  color: var(--text-primary);
  word-break: break-all;
}

.exp-hash {
  font-family: var(--font-mono);
  font-size: 11px;
}

@media (max-width: 900px) {
  .format-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .exp-options-grid,
  .exp-meta-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .format-grid {
    grid-template-columns: 1fr;
  }
}
</style>
