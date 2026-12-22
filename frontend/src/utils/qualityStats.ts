import type { QualityDimension, QualityStatItemVO, QualityStatsVO } from '@/api/admin';

export const QUALITY_DIMENSION_LABELS: Record<QualityDimension, string> = {
  DOC: '按文书',
  TASK: '按任务',
  ANNOTATOR: '按标注员',
};

export function validateQualityRange(from?: string | null, to?: string | null): string | null {
  const start = (from ?? '').trim();
  const end = (to ?? '').trim();
  if (start && end && start > end) {
    return '起始日期不能晚于截止日期';
  }
  return null;
}

/** 一致率展示：低于样本阈值（comparable=false）仍展示数值，由界面另行标注「样本不足」。 */
export function formatAgreementPercent(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '—';
  return (value * 100).toFixed(2) + '%';
}

function pad2(value: number): string {
  return String(value).padStart(2, '0');
}

/** 统一以东八区展示统计时点，界面必须显示“数据截至 hh:mm:ss”。 */
export function formatStatTime(value?: string | null): string {
  if (!value) return '—';
  const text = value.trim();
  const literal = /^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2}:\d{2})/.exec(text);
  if (literal && !/(Z|[+-]\d{2}:?\d{2})$/.test(text)) {
    return literal[1] + ' ' + literal[2];
  }
  const date = new Date(text);
  if (Number.isNaN(date.getTime())) {
    return literal ? literal[1] + ' ' + literal[2] : text;
  }
  const shifted = new Date(date.getTime() + 8 * 3600 * 1000);
  const day = shifted.getUTCFullYear() + '-' + pad2(shifted.getUTCMonth() + 1) + '-' + pad2(shifted.getUTCDate());
  const clock = pad2(shifted.getUTCHours()) + ':' + pad2(shifted.getUTCMinutes()) + ':' + pad2(shifted.getUTCSeconds());
  return day + ' ' + clock;
}

export function formatAnnotatorIds(ids: number[] | undefined): string {
  if (!ids || ids.length === 0) return '—';
  return ids.map((id) => '#' + id).join('、');
}

export function qualityRowLabel(item: QualityStatItemVO, stats: QualityStatsVO): string {
  if (stats.dimension === 'ANNOTATOR') {
    if (item.annotatorIds && item.annotatorIds.length > 0) return '标注员 ' + formatAnnotatorIds(item.annotatorIds);
    return '—';
  }
  if (item.docId !== null && item.docId !== undefined) return '文书 #' + item.docId;
  if (stats.taskId !== null && stats.taskId !== undefined) return '任务 #' + stats.taskId;
  return '—';
}

/** 完全一致 / 裁定状态等布尔字段的展示文本。 */
export function formatConsistency(value: boolean | null | undefined): string {
  if (value === true) return '是';
  if (value === false) return '否';
  return '—';
}

/** 分歧分布：按一级标签或关系类型分组的条目数，如「SF 2、GF 1」。 */
export function formatConflictDistribution(distribution: Record<string, number> | null | undefined): string {
  if (!distribution) return '—';
  const entries = Object.entries(distribution).filter(([, count]) => Number.isFinite(count) && count > 0);
  if (entries.length === 0) return '—';
  return entries.map(([key, count]) => key + ' ' + count).join('、');
}

/** 标注员采纳率：0~1 转百分比；无数据时显示「—」。 */
export function formatAdoptionRate(rate: number | null | undefined): string {
  if (rate === null || rate === undefined || !Number.isFinite(rate)) return '—';
  return (rate * 100).toFixed(2) + '%';
}

/** 裁定完成率：0~1 转百分比；无数据时显示「—」。 */
export function formatCompletionRate(rate: number | null | undefined): string {
  return formatAdoptionRate(rate);
}

/** 平均处理耗时（分钟）：保留一位小数，无数据时显示「—」。 */
export function formatProcessingMinutes(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined || !Number.isFinite(minutes)) return '—';
  return minutes.toFixed(1) + ' 分钟';
}