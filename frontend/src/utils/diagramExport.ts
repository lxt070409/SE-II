/**
 * 独立可浏览 SVG 导出构建器：
 * Vue scoped CSS 不会随 cloneNode 进入导出文件，导致独立打开时节点退化为黑底黑字。
 * 本模块将图示全部视觉样式内嵌到导出 SVG 的 <style> 中，补齐浅色画布背景，
 * 并将全部 CSS 变量（var(--...)）解析为真实色值，保证外部浏览器与矢量软件打开与工作台一致。
 */

const EMBEDDED_STYLE_TEMPLATE = `
.diagram-export-bg { fill: var(--surface-solid); }
.is-dimmed { opacity: 0.28; }
.prop-box { stroke-width: 1.5; }
.conclusion-halo { fill: none; stroke: var(--brand-500); stroke-width: 1.5; stroke-dasharray: 4 2; }
.intermediate-inner { fill: none; stroke: var(--border-glass-strong); stroke-width: 1; stroke-dasharray: 3 2; }
.prop-node--sf .prop-box { fill: var(--tag-sf-bg); stroke: var(--tag-sf-border); }
.prop-node--gf .prop-box { fill: var(--tag-gf-bg); stroke: var(--tag-gf-border); }
.prop-node--sm .prop-box { fill: var(--tag-sm-bg); stroke: var(--tag-sm-border); }
.prop-node--gm .prop-box { fill: var(--tag-gm-bg); stroke: var(--tag-gm-border); }
.prop-node--non .prop-box, .prop-node--is .prop-box { fill: var(--tag-non-bg); stroke: var(--tag-non-border); }
.prop-node--selected .prop-box { stroke: var(--brand-600); stroke-width: 2.6; }
.prop-code { font-family: var(--font-mono); font-size: 11px; font-weight: 600; fill: var(--brand-900); }
.prop-role-badge { font-family: var(--font-sans); font-size: 10px; font-weight: 600; fill: var(--brand-600); }
.prop-snippet { font-family: var(--font-sans); font-size: 11px; fill: var(--text-secondary); }
.rel-code { font-family: var(--font-mono); font-size: 11px; font-weight: 600; fill: var(--text-primary); }
`.trim();

/** 仅用于无 DOM 测试或变量缺失时的安全回退（与 tokens.css 同源）。 */
export const DEFAULT_EXPORT_TOKENS: Readonly<Record<string, string>> = {
  '--surface-solid': 'rgb(255, 255, 255)',
  '--border-glass-strong': 'rgba(74, 118, 174, 0.50)',
  '--brand-900': 'rgb(21, 43, 77)',
  '--brand-600': 'rgb(38, 84, 158)',
  '--brand-500': 'rgb(53, 110, 198)',
  '--text-primary': 'rgb(20, 35, 58)',
  '--text-secondary': 'rgb(56, 78, 108)',
  '--tag-sf-bg': 'rgb(230, 242, 254)',
  '--tag-sf-border': 'rgb(178, 211, 246)',
  '--tag-gf-bg': 'rgb(237, 237, 252)',
  '--tag-gf-border': 'rgb(197, 196, 242)',
  '--tag-sm-bg': 'rgb(230, 246, 238)',
  '--tag-sm-border': 'rgb(166, 221, 193)',
  '--tag-gm-bg': 'rgb(254, 244, 224)',
  '--tag-gm-border': 'rgb(236, 205, 144)',
  '--tag-non-bg': 'rgb(238, 242, 246)',
  '--tag-non-border': 'rgb(207, 216, 227)',
  '--rel-s': 'rgb(29, 95, 163)',
  '--rel-a': 'rgb(179, 38, 38)',
  '--rel-j': 'rgb(23, 115, 73)',
  '--rel-m': 'rgb(150, 89, 8)',
  '--rel-i': 'rgb(102, 56, 150)',
  '--font-mono': 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
  '--font-sans': '"Noto Sans SC", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif',
};

export function resolveCssVariables(
  input: string,
  lookup: (varName: string) => string,
): string {
  return input.replace(/var\((--[a-zA-Z0-9_-]+)\)/g, (_, name: string) => {
    const resolved = lookup(name).trim();
    if (resolved) return resolved;
    return DEFAULT_EXPORT_TOKENS[name] ?? 'currentColor';
  });
}

/**
 * 纯函数构建独立 SVG 文本：剥离 Vue scoped data-v-* 属性、注入内嵌样式与画布背景、解析全部 CSS 变量。
 */
export function buildStandaloneSvgMarkup(
  rawSvgMarkup: string,
  width: number,
  height: number,
  lookup: (varName: string) => string,
): string {
  // 去掉 Vue scoped 编译属性，避免选择器在外部解析器受干扰
  let markup = rawSvgMarkup.replace(/\sdata-v-[a-zA-Z0-9_-]+(?:="[^"]*")?/g, '');

  // 确保根 <svg> 携带完整 xmlns / width / height / viewBox
  markup = markup.replace(/<svg\b([^>]*)>/, (_, attrs: string) => {
    let next = attrs;
    if (!/\bxmlns=/.test(next)) next += ' xmlns="http://www.w3.org/2000/svg"';
    if (/\bwidth=/.test(next)) next = next.replace(/\bwidth="[^"]*"/, `width="${width}"`);
    else next += ` width="${width}"`;
    if (/\bheight=/.test(next)) next = next.replace(/\bheight="[^"]*"/, `height="${height}"`);
    else next += ` height="${height}"`;
    if (!/\bviewBox=/.test(next)) next += ` viewBox="0 0 ${width} ${height}"`;
    return `<svg${next}>`;
  });

  const injected =
    `<style type="text/css"><![CDATA[\n${EMBEDDED_STYLE_TEMPLATE}\n]]></style>` +
    `<rect class="diagram-export-bg" x="0" y="0" width="${width}" height="${height}" rx="8"/>`;

  if (/<\/defs>/.test(markup)) {
    markup = markup.replace('</defs>', `</defs>${injected}`);
  } else {
    markup = markup.replace(/<svg\b[^>]*>/, (openTag) => `${openTag}${injected}`);
  }

  return resolveCssVariables(markup, lookup);
}

/** 浏览器侧便捷入口：直接从页面 <svg> DOM 节点生成独立可下载的完整 SVG 字符串。 */
export function serializeDiagramSvgElement(
  svgEl: SVGSVGElement,
  width: number,
  height: number,
): string {
  const computedRoot = getComputedStyle(document.documentElement);
  const clone = svgEl.cloneNode(true) as SVGSVGElement;
  const serialized = new XMLSerializer().serializeToString(clone);
  return buildStandaloneSvgMarkup(serialized, width, height, (name) =>
    computedRoot.getPropertyValue(name),
  );
}
