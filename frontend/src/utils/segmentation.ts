import type { AnnotationSegment } from '@/api/annotation';

const OPEN_TO_CLOSE: Record<string, string> = {
  '“': '”',
  '「': '」',
  '『': '』',
  '（': '）',
  '(': ')',
  '《': '》',
};

const CLOSE_SET = new Set(Object.values(OPEN_TO_CLOSE));
const ID_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;
const RECOMMENDED_PUNCTS = new Set(['。', '；', '，', '、', '\n']);
const FIRST_PASS_PUNCTS = new Set(['。', '；', '\n']);

/** 将全局坐标映射为 textSnapshot 内部下标，同时兼容 0 起始与非零 [rangeStart, rangeEnd) 切片。 */
function toLocalIndex(textLength: number, rangeStart: number, rangeEnd: number, offset: number): number {
  const expectedSpan = rangeEnd - rangeStart;
  if (rangeStart > 0 && textLength === expectedSpan) {
    return offset - rangeStart;
  }
  return offset;
}

/** 从工作台 textSnapshot 安全切片，支持 0 起始与非零起始区间。 */
export function sliceSegmentText(
  textSnapshot: string,
  rangeStart: number,
  rangeEnd: number,
  charStart: number,
  charEnd: number,
): string {
  const localStart = toLocalIndex(textSnapshot.length, rangeStart, rangeEnd, charStart);
  const localEnd = toLocalIndex(textSnapshot.length, rangeStart, rangeEnd, charEnd);
  return textSnapshot.slice(localStart, localEnd);
}

/** 强制保护 UTF-16 高低代理对，任何情况下都禁止截断。 */
export function isSplittingSurrogatePair(text: string, localOffset: number): boolean {
  if (localOffset <= 0 || localOffset >= text.length) {
    return false;
  }
  const prevCode = text.charCodeAt(localOffset - 1);
  const nextCode = text.charCodeAt(localOffset);
  return prevCode >= 0xd800 && prevCode <= 0xdbff && nextCode >= 0xdc00 && nextCode <= 0xdfff;
}

/** 检查本地偏移是否落在未闭合的成对引号/括号内部（仅扫描工作台提取范围内文本）。 */
export function isInsidePairedDelimiter(text: string, localOffset: number, localStart = 0): boolean {
  const stack: string[] = [];
  const start = Math.max(0, localStart);
  for (let i = start; i < localOffset; i++) {
    const ch = text[i];
    if (ch in OPEN_TO_CLOSE) {
      stack.push(OPEN_TO_CLOSE[ch]);
    } else if (CLOSE_SET.has(ch) && stack.length > 0 && stack[stack.length - 1] === ch) {
      stack.pop();
    }
  }
  return stack.length > 0;
}

/** 判断切分点是否被禁止：代理对始终保护，引号/括号按 quoteProtect 开关保护。 */
export function isProtectedSplitOffset(
  text: string,
  offset: number,
  quoteProtect = true,
  rangeStart = 0,
  rangeEnd = text.length,
): boolean {
  if (!Number.isInteger(offset) || offset <= rangeStart || offset >= rangeEnd) {
    return true;
  }
  const localStart = toLocalIndex(text.length, rangeStart, rangeEnd, rangeStart);
  const localOffset = toLocalIndex(text.length, rangeStart, rangeEnd, offset);
  if (localOffset <= localStart || localOffset >= text.length) {
    return true;
  }
  if (isSplittingSurrogatePair(text, localOffset)) {
    return true;
  }
  return quoteProtect ? isInsidePairedDelimiter(text, localOffset, localStart) : false;
}

/**
 * 推荐切点必须能通过保存校验。保留旧调用的开关参数以兼容工作台，
 * 但关闭提示也不能绕过契约规定的引号、括号和代理对保护。
 */
export function findRecommendedSplitOffset(
  text: string,
  segment: AnnotationSegment,
  _quoteProtect: boolean,
  rangeStart = 0,
  rangeEnd = text.length,
): number | null {
  const mid = Math.floor((segment.charStart + segment.charEnd) / 2);
  const candidates: number[] = [];

  for (let offset = segment.charStart + 1; offset < segment.charEnd; offset++) {
    if (isProtectedSplitOffset(text, offset, true, rangeStart, rangeEnd)) {
      continue;
    }
    const localPrev = toLocalIndex(text.length, rangeStart, rangeEnd, offset) - 1;
    if (localPrev >= 0 && RECOMMENDED_PUNCTS.has(text[localPrev])) {
      candidates.push(offset);
    }
  }
  if (candidates.length > 0) {
    candidates.sort((a, b) => Math.abs(a - mid) - Math.abs(b - mid));
    return candidates[0];
  }

  for (let delta = 0; delta < segment.charEnd - segment.charStart; delta++) {
    const right = mid + delta;
    if (right > segment.charStart && right < segment.charEnd) {
      if (!isProtectedSplitOffset(text, right, true, rangeStart, rangeEnd)) {
        return right;
      }
    }
    const left = mid - delta;
    if (delta > 0 && left > segment.charStart && left < segment.charEnd) {
      if (!isProtectedSplitOffset(text, left, true, rangeStart, rangeEnd)) {
        return left;
      }
    }
  }
  return null;
}

export interface SegmentValidationOptions {
  rangeStart?: number;
  rangeEnd?: number;
  checkQuoteProtect?: boolean;
  /** 对齐后端 validateDraftSegments：草稿保存允许留白（true），统一切分发布与提交要求全覆盖（false）。 */
  allowGaps?: boolean;
}

/**
 * 校验片段序列：唯一 ID、整数边界、有序不重叠、禁止截断 UTF-16 代理对，
 * 可选校验引号/括号保护；allowGaps=false 时强制完整覆盖 [rangeStart, rangeEnd)。
 */
export function validateSegmentsCoverage(
  segments: AnnotationSegment[],
  textSnapshot: string,
  options: SegmentValidationOptions = {},
): string | null {
  const rangeStart = options.rangeStart ?? 0;
  const rangeEnd = options.rangeEnd ?? textSnapshot.length;
  const checkQuote = options.checkQuoteProtect ?? true;
  const allowGaps = options.allowGaps ?? false;

  if (!Array.isArray(segments) || segments.length === 0) {
    return '切分片段不能为空';
  }
  if (!Number.isInteger(rangeStart) || !Number.isInteger(rangeEnd) || rangeStart < 0 || rangeEnd <= rangeStart) {
    return '工作台文本范围非法';
  }
  const isSliced = rangeStart > 0 && textSnapshot.length === rangeEnd - rangeStart;
  if (!isSliced && rangeEnd > textSnapshot.length) {
    return '工作台文本范围超出快照长度';
  }
  const localRangeStart = toLocalIndex(textSnapshot.length, rangeStart, rangeEnd, rangeStart);
  const localRangeEnd = toLocalIndex(textSnapshot.length, rangeStart, rangeEnd, rangeEnd);
  if (isSplittingSurrogatePair(textSnapshot, localRangeStart) || isSplittingSurrogatePair(textSnapshot, localRangeEnd)) {
    return '工作台文本范围截断了代理对';
  }

  const seenIds = new Set<string>();
  let cursor = rangeStart;
  for (let i = 0; i < segments.length; i++) {
    const seg = segments[i];
    if (!seg || typeof seg.id !== 'string' || !ID_PATTERN.test(seg.id)) {
      return `片段 #${i + 1} 标识非法`;
    }
    if (seenIds.has(seg.id)) {
      return `片段 ID 重复：${seg.id}`;
    }
    seenIds.add(seg.id);

    if (!Number.isInteger(seg.charStart) || !Number.isInteger(seg.charEnd)) {
      return `片段 ${seg.id} 起止偏移必须为整数`;
    }
    if (seg.charStart < rangeStart || seg.charEnd > rangeEnd || seg.charStart >= seg.charEnd) {
      return `片段 ${seg.id} 区间 [${seg.charStart}, ${seg.charEnd}) 越界或倒置`;
    }
    if (allowGaps) {
      if (seg.charStart < cursor) {
        return `片段 ${seg.id} 与前序片段存在重叠或乱序`;
      }
    } else if (seg.charStart !== cursor) {
      return `片段 ${seg.id} 与前序片段存在间隙或重叠`;
    }
    if (
      seg.charStart > rangeStart &&
      isProtectedSplitOffset(textSnapshot, seg.charStart, checkQuote, rangeStart, rangeEnd)
    ) {
      return `片段 ${seg.id} 的起点 ${seg.charStart} 截断了代理对或未闭合引号/括号`;
    }
    if (
      seg.charEnd < rangeEnd &&
      isProtectedSplitOffset(textSnapshot, seg.charEnd, checkQuote, rangeStart, rangeEnd)
    ) {
      return `片段 ${seg.id} 的切点 ${seg.charEnd} 截断了代理对或未闭合引号/括号`;
    }
    cursor = seg.charEnd;
  }
  if (!allowGaps && cursor !== rangeEnd) {
    return `切分未完整覆盖工作台文本范围 [${rangeStart}, ${rangeEnd})`;
  }
  return null;
}

export type SplitGapState = 'safe-punct' | 'safe' | 'protected';

export interface SplitGlyphToken {
  glyph: string;
  startOffset: number;
  endOffset: number;
  /** 本字元之后的落刀间隙状态；最后一个字元为 null */
  afterGapState: SplitGapState | null;
}

/**
 * 将单个片段按 Unicode 完整码点（绝不拆裂 UTF-16 代理对）分解，
 * 并标注每个字间间隙是“标点推荐切点 / 普通可切点 / 引号括号保护禁区”。
 */
export function analyzeSplitPoints(
  textSnapshot: string,
  segment: AnnotationSegment,
  quoteProtect = true,
  rangeStart = 0,
  rangeEnd = textSnapshot.length,
): SplitGlyphToken[] {
  const segText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, segment.charStart, segment.charEnd);
  const glyphs = Array.from(segText);
  const tokens: SplitGlyphToken[] = [];
  let cursor = segment.charStart;

  for (let i = 0; i < glyphs.length; i++) {
    const glyph = glyphs[i];
    const startOffset = cursor;
    const endOffset = cursor + glyph.length;
    cursor = endOffset;

    let afterGapState: SplitGapState | null = null;
    if (i < glyphs.length - 1) {
      const blocked = isProtectedSplitOffset(textSnapshot, endOffset, quoteProtect, rangeStart, rangeEnd);
      if (blocked) {
        afterGapState = 'protected';
      } else if (RECOMMENDED_PUNCTS.has(glyph)) {
        afterGapState = 'safe-punct';
      } else {
        afterGapState = 'safe';
      }
    }
    tokens.push({ glyph, startOffset, endOffset, afterGapState });
  }
  return tokens;
}

/**
 * 正式指南 v1.2 首次文本切分：以句号、分号与换行为基本切分边界，
 * 严格遵循引号/括号与代理对保护（引号内部句号不截断）。
 */
export function computeSentenceBoundarySegments(
  textSnapshot: string,
  rangeStart = 0,
  rangeEnd = textSnapshot.length,
  quoteProtect = true,
): AnnotationSegment[] {
  const fullText = sliceSegmentText(textSnapshot, rangeStart, rangeEnd, rangeStart, rangeEnd);
  const glyphs = Array.from(fullText);
  const segments: AnnotationSegment[] = [];
  let segStart = rangeStart;
  let cursor = rangeStart;
  let index = 1;

  for (let i = 0; i < glyphs.length; i++) {
    const glyph = glyphs[i];
    cursor += glyph.length;
    const isLast = i === glyphs.length - 1;
    const isPunctBreak =
      !isLast &&
      FIRST_PASS_PUNCTS.has(glyph) &&
      !isProtectedSplitOffset(textSnapshot, cursor, quoteProtect, rangeStart, rangeEnd);

    if (isPunctBreak || isLast) {
      segments.push({ id: `seg_${index++}`, charStart: segStart, charEnd: cursor });
      segStart = cursor;
    }
  }
  return segments;
}
