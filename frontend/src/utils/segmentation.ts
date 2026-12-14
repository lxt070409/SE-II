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

/**
 * 判断在 UTF-16 位置 offset 处切分是否会截断未闭合的引号/括号或代理对。
 */
export function isProtectedSplitOffset(text: string, offset: number): boolean {
  if (offset <= 0 || offset >= text.length) {
    return true;
  }
  const prevCode = text.charCodeAt(offset - 1);
  const nextCode = text.charCodeAt(offset);
  if (prevCode >= 0xd800 && prevCode <= 0xdbff && nextCode >= 0xdc00 && nextCode <= 0xdfff) {
    return true;
  }

  const stack: string[] = [];
  for (let i = 0; i < offset; i++) {
    const ch = text[i];
    if (ch in OPEN_TO_CLOSE) {
      stack.push(OPEN_TO_CLOSE[ch]);
    } else if (CLOSE_SET.has(ch) && stack.length > 0 && stack[stack.length - 1] === ch) {
      stack.pop();
    }
  }
  return stack.length > 0;
}

/**
 * 在一个片段内部查找推荐切点（优先逗号/分号/句号后且不破坏引号栈）。
 */
export function findRecommendedSplitOffset(
  text: string,
  segment: AnnotationSegment,
  quoteProtect: boolean,
): number | null {
  const puncts = new Set(['。', '；', '，', '、', '\n']);
  const mid = Math.floor((segment.charStart + segment.charEnd) / 2);
  const candidates: number[] = [];

  for (let i = segment.charStart + 1; i < segment.charEnd - 1; i++) {
    if (puncts.has(text[i - 1])) {
      if (!quoteProtect || !isProtectedSplitOffset(text, i)) {
        candidates.push(i);
      }
    }
  }
  if (candidates.length > 0) {
    candidates.sort((a, b) => Math.abs(a - mid) - Math.abs(b - mid));
    return candidates[0];
  }
  if (segment.charEnd - segment.charStart >= 4 && (!quoteProtect || !isProtectedSplitOffset(text, mid))) {
    return mid;
  }
  return null;
}

/**
 * 校验片段序列是否为覆盖 [0, textLength) 的有序无重叠连续区间。
 */
export function validateSegmentsCoverage(
  segments: AnnotationSegment[],
  textLength: number,
): string | null {
  if (segments.length === 0) {
    return '切分片段不能为空';
  }
  let cursor = 0;
  for (const seg of segments) {
    if (seg.charStart >= seg.charEnd || seg.charStart < 0 || seg.charEnd > textLength) {
      return `片段 ${seg.id} 区间 [${seg.charStart}, ${seg.charEnd}) 越界或倒置`;
    }
    if (seg.charStart !== cursor) {
      return `片段 ${seg.id} 与前序片段存在间隙或重叠`;
    }
    cursor = seg.charEnd;
  }
  if (cursor !== textLength) {
    return `切分未完整覆盖原文（结束于 ${cursor}，原文长度 ${textLength}）`;
  }
  return null;
}
