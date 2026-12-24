/** 统计范围与比率由服务端确定。样本量只影响可比性标记。 */
import { getErrorMessage } from '@/api/errorMessages';
import { ApiError } from '@/api/http';
import type { getQualityStats, QualityDimension, QualityStatItemVO, QualityStatsVO } from '@/api/admin';
import { validateQualityRange, formatAgreementPercent } from './qualityStats';

type QualityStatsQuery = NonNullable<Parameters<typeof getQualityStats>[0]>;
export type NormalizedQualityStatItem = Required<Pick<QualityStatItemVO,
  'docId' | 'annotatorIds' | 'sampleSize' | 'comparable' | 'propositionAgreement' | 'relationAgreement' | 'itemAgreement'
>> & { threshold?: number };
export type NormalizedQualityStats = Required<Pick<QualityStatsVO,
  'dimension' | 'taskId' | 'from' | 'to' | 'comparableThreshold'
>> & { items: NormalizedQualityStatItem[]; computedAt: string | null };

const VALID_DIMENSIONS = new Set<string>([
  'TASK',
  'DOC',
  'ANNOTATOR',
]);

function normalizeDimension(
  raw: unknown,
  fallback: QualityDimension = 'TASK',
): QualityDimension {
  if (typeof raw === 'string' && VALID_DIMENSIONS.has(raw)) {
    return raw as QualityDimension;
  }
  return fallback;
}

function normalizeNullableInt(raw: unknown): number | null {
  if (typeof raw !== 'number' || !Number.isInteger(raw) || raw < 1) {
    return null;
  }
  return raw;
}

function normalizeNullableRate(raw: unknown): number | null {
  if (raw === null || raw === undefined) return null;
  if (typeof raw !== 'number' || !Number.isFinite(raw) || raw < 0 || raw > 1) return null;
  return raw;
}

function normalizeNullableString(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  return trimmed.length > 0 ? trimmed : null;
}

function normalizeStatItem(raw: QualityStatItemVO, threshold: number): NormalizedQualityStatItem {
  const annotatorIds = Array.isArray(raw.annotatorIds)
    ? raw.annotatorIds.filter((id): id is number => typeof id === 'number' && Number.isInteger(id) && id >= 1)
    : [];
  const sampleSize =
    typeof raw.sampleSize === 'number' && Number.isFinite(raw.sampleSize) && raw.sampleSize >= 0
      ? Math.trunc(raw.sampleSize)
      : 0;

  return {
    docId: normalizeNullableInt(raw.docId),
    annotatorIds,
    propositionAgreement: normalizeNullableRate(raw.propositionAgreement),
    relationAgreement: normalizeNullableRate(raw.relationAgreement),
    itemAgreement: normalizeNullableRate(raw.itemAgreement),
    sampleSize,
    threshold,
    comparable: raw.comparable === true,
  };
}

export function normalizeQualityStats(
  raw: QualityStatsVO,
  fallbackDimension: QualityDimension,
): NormalizedQualityStats {
  const threshold = raw.comparableThreshold && Number.isSafeInteger(raw.comparableThreshold) && raw.comparableThreshold > 0
    ? raw.comparableThreshold : DEFAULT_SAMPLE_THRESHOLD;
  return {
    comparableThreshold: threshold,
    dimension: normalizeDimension(raw.dimension, fallbackDimension),
    taskId: normalizeNullableInt(raw.taskId),
    from: normalizeNullableString(raw.from),
    to: normalizeNullableString(raw.to),
    computedAt: normalizeNullableString(raw.computedAt),
    items: Array.isArray(raw.items) ? raw.items.map((item) => normalizeStatItem(item, threshold)) : [],
  };
}

export const DEFAULT_SAMPLE_THRESHOLD = 5;

export interface QualityDimensionOption {
  value: QualityDimension;
  label: string;
  description: string;
}

export const QUALITY_DIMENSION_OPTIONS: readonly QualityDimensionOption[] = [
  { value: 'TASK', label: '任务维度', description: '按科研标注任务汇总（默认）' },
  { value: 'DOC', label: '文书维度', description: '按已定稿裁判文书逐篇统计' },
  { value: 'ANNOTATOR', label: '标注员维度', description: '按标注员或标注员组合统计' },
] as const;

export interface QualityFilterValidationResult {
  query: QualityStatsQuery | null;
  error: { code: number; message: string } | null;
}

export interface FormattedAgreementCell {
  kind: 'rate' | 'empty';
  display: string;
  percentValue: number | null;
  rawDecimal: string | null;
}

const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;

export function isValidIsoDateString(value: string): boolean {
  const m = value.match(ISO_DATE_RE);
  if (!m) return false;
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return false;
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day
  );
}

export function validateQualityStatsFilter(input: {
  taskIdInput: string | number;
  from: string;
  to: string;
  dimension: QualityDimension;
}): QualityFilterValidationResult {
  const rawTask = String(input.taskIdInput ?? '').trim();
  let taskId: number | undefined;
  if (rawTask.length > 0) {
    if (!/^[1-9]\d*$/.test(rawTask)) {
      return {
        query: null,
        error: { code: 9002, message: '任务编号须为正整数，请检查后重试' },
      };
    }
    const parsed = Number(rawTask);
    if (!Number.isSafeInteger(parsed) || parsed < 1) {
      return {
        query: null,
        error: { code: 9002, message: '任务编号超出有效整数范围' },
      };
    }
    taskId = parsed;
  }

  const from = String(input.from ?? '').trim();
  const to = String(input.to ?? '').trim();
  if (from && !isValidIsoDateString(from)) {
    return {
      query: null,
      error: { code: 9002, message: '开始日期格式须为有效的 YYYY-MM-DD' },
    };
  }
  if (to && !isValidIsoDateString(to)) {
    return {
      query: null,
      error: { code: 9002, message: '结束日期格式须为有效的 YYYY-MM-DD' },
    };
  }
  if (validateQualityRange(from, to)) {
    return {
      query: null,
      error: { code: 9002, message: '定稿开始日期不能晚于结束日期' },
    };
  }

  const query: QualityStatsQuery = {
    dimension: input.dimension,
  };
  if (taskId !== undefined) query.taskId = taskId;
  if (from) query.from = from;
  if (to) query.to = to;

  return { query, error: null };
}

type Sample = Pick<NormalizedQualityStatItem, 'sampleSize' | 'comparable' | 'threshold'>;

export function isStatItemComparable(item: Sample): boolean {
  return item.comparable && item.sampleSize >= (item.threshold ?? DEFAULT_SAMPLE_THRESHOLD);
}

export function formatComparableBadge(item: Sample): string {
  const threshold = item.threshold ?? DEFAULT_SAMPLE_THRESHOLD;
  if (item.sampleSize < threshold) return `样本不足（< ${threshold}）`;
  return item.comparable ? `可比（≥ ${threshold}）` : '不可比';
}

export function formatAgreementCell(rate: number | null): FormattedAgreementCell {
  if (rate === null || !Number.isFinite(rate)) {
    return {
      kind: 'empty',
      display: '暂无数据',
      percentValue: null,
      rawDecimal: null,
    };
  }
  const pct = Math.round(rate * 10000) / 100;
  const display = formatAgreementPercent(rate);
  return {
    kind: 'rate',
    display,
    percentValue: Math.max(0, Math.min(100, pct)),
    rawDecimal: rate.toFixed(2),
  };
}

export function formatQualityDimensionLabel(dimension: QualityDimension): string {
  switch (dimension) {
    case 'TASK':
      return '任务维度';
    case 'DOC':
      return '文书维度';
    case 'ANNOTATOR':
      return '标注员维度';
  }
}

export function isQualityEndpointUnavailable(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404 && error.code === 9003;
}

export function formatQualityApiError(error: unknown, fallback: string): string {
  if (error instanceof ApiError) {
    if (error.status === 404 && error.code === 9003) {
      return '当前服务端尚未开放标注质量统计服务，请待服务上线后重试';
    }
    if (error.status === 401) {
      return error.message.trim() || '未认证或登录已过期，请重新登录';
    }
    if (error.status === 403) {
      return error.message.trim() || '当前账号无权查看标注质量统计';
    }
    if (error.message.trim()) return error.message.trim();
    return getErrorMessage(error.code, fallback);
  }
  if (error instanceof Error && error.message.trim()) {
    return `${fallback}（${error.message.trim()}）`;
  }
  return fallback;
}
