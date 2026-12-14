# 析理台 · 视觉与组件规范（法院·天青浅蓝玻璃版）

- **Owner**：成员 B（前端负责人）
- **状态**：M0 正式定稿，M1 起作为全前端 PR 视觉与组件评审依据
- **适用范围**：`frontend/` 全部页面（管理端 / 标注工作台 / 裁定端 / 教学端）与公共组件库
- **规则约束**：所有组件与页面样式**必须引用 `src/styles/tokens.css` 变量，禁止硬编码颜色、圆角与阴影**；正文与交互标签文字对比度不低于 WCAG 2.1 AA（≥ 4.5:1）。

---

## 1. 设计语言与视觉调性

系统服务于裁判文书法律论证研究与教学，视觉气质确立为**「法院·天青浅蓝玻璃（Judicial Azure Glass）」**：

1. **清朗理性的法学桌面**：以极浅天青蓝渐变作底色，减少长文本精读时的视觉压迫，突出裁判理由文本与论证结构图元。
2. **克制的玻璃拟态层级**：浮层、卡片与工作台面板采用半透明白表面 + 细腻高光描边 + `backdrop-filter` 毛玻璃，建立清晰的层次感而非装饰性炫技。
3. **语义色克制且高辨识**：以深靛蓝承载法学权威与主操作，语义红/金/绿严格对应冲突阻断、警告提示、通过定稿；论证标签色板与正文高对比区分。

---

## 2. Design Tokens（权威来源：`src/styles/tokens.css`）

### 2.1 背景与玻璃表面

| Token | 数值 | 用途 |
| --- | --- | --- |
| `--bg-canvas` | `linear-gradient(145deg, #e7f2fc 0%, #f2f8fe 48%, #e2eefb 100%)` | 全局页面主背景 |
| `--bg-canvas-flat` | `#ecf4fc` | 不支持渐变或单色降级底色 |
| `--surface-glass` | `rgba(255, 255, 255, 0.74)` | 常规 `GlassCard` / 导航栏表面 |
| `--surface-glass-strong` | `rgba(255, 255, 255, 0.90)` | `Modal` / `Drawer` / 下拉菜单 / 表单容器 |
| `--surface-glass-subtle` | `rgba(241, 247, 254, 0.62)` | 次级区域、工具栏、只读信息块 |
| `--surface-solid` | `#ffffff` | 输入框、文本精读底板 |
| `--border-glass` | `rgba(130, 168, 212, 0.34)` | 常规玻璃边框 |
| `--border-glass-strong` | `rgba(74, 118, 174, 0.48)` | 悬浮/选中边框 |
| `--border-highlight` | `rgba(255, 255, 255, 0.85)` | 玻璃顶边内高光 |
| `--blur-sm` / `--blur-md` / `--blur-lg` | `10px` / `16px` / `24px` | 卡片 / 抽屉 / 模态遮罩模糊半径 |

### 2.2 品牌色与文字色（均满足 AA ≥ 4.5:1）

| Token | 数值 | 用途 |
| --- | --- | --- |
| `--brand-900` | `#152b4d` | 品牌权威深靛、主标题、深色头部 |
| `--brand-700` | `#1d427d` | 主按钮 Hover、强交互文字 |
| `--brand-600` | `#26549e` | 主品牌靛蓝（主按钮、激活态） |
| `--brand-500` | `#356ec6` | 焦点描边、次级强调 |
| `--brand-100` | `#e4effd` | 选中浅底、标签徽章底 |
| `--brand-50` | `#f2f7fe` | 悬浮极浅底 |
| `--text-primary` | `#14233a` | 正文与标题主文字（对比度 > 13:1） |
| `--text-secondary` | `#384e6c` | 次级说明与表单标签（对比度 > 7.5:1） |
| `--text-muted` | `#576d89` | 辅助信息与时间戳（对比度 > 4.9:1） |
| `--text-inverse` | `#f8fbff` | 深色按钮与深底反白文字 |

### 2.3 语义色

| 语义 | 前景色 | 浅背景 | 边框色 | 典型场景 |
| --- | --- | --- | --- | --- |
| 成功 / 通过 | `--semantic-success` (`#177349`) | `--semantic-success-bg` (`#e6f6ee`) | `--semantic-success-border` (`#a5dec0`) | 已保存、已通过、冻结定稿 |
| 警示 / 警告不阻断 | `--semantic-warning` (`#965908`) | `--semantic-warning-bg` (`#fef5e2`) | `--semantic-warning-border` (`#edd092`) | 端点类型建议警告、草稿冲突提示 |
| 危险 / 阻断 | `--semantic-danger` (`#b32626`) | `--semantic-danger-bg` (`#fdecec`) | `--semantic-danger-border` (`#f1b7b7`) | 成环阻断 (`3002`)、删除/冻结二次确认 |
| 信息 / 天青 | `--semantic-info` (`#1a5c9e`) | `--semantic-info-bg` (`#e6f2fe`) | `--semantic-info-border` (`#b0d3f7`) | 操作指引、系统状态 |

### 2.4 法律论证要素与关系色板（对齐正式指南 v1.2）

> 业务代码动态来自任务 `res_label_config`，前端通过 token 类名统一渲染，不写死业务标签列表。

- **论证要素（可作关系端点）**：
  - `SF`（个别事实判断）：`--tag-sf-fg` / `--tag-sf-bg` / `--tag-sf-border`（天青蓝）
  - `GF`（一般事实判断）：`--tag-gf-fg` / `--tag-gf-bg` / `--tag-gf-border`（靛紫）
  - `SM` / `SM-C`（实质理由 / 合同及合同解释）：`--tag-sm-fg` / `--tag-sm-bg` / `--tag-sm-border`（翡翠绿）
  - `GM`（形式理由，必选二级）及其 `GM-L` 法律条文 / `GM-I` 法律解释 / `GM-U` 习惯与行业惯例 / `GM-M` 道德与价值观念 / `GM-O` 其他：`--tag-gm-fg` / `--tag-gm-bg` / `--tag-gm-border`（琥珀金）
- **非论证要素（6 类：`IS` / `AS` / `SS` / `JG` / `JD` / `Non-O`）**：
  - 默认使用中性灰紫/雾灰 token（`--tag-is-*`、`--tag-non-*`），在关系选择与论证图示中按 `REQ-ANN-0404` 置灰并排除为关系端点。
- **五类论证关系与 SVG 固定图元（对齐 `REQ-ANN-0501` / `REQ-ANN-0508`）**：
  - `S`（支持）：`--rel-s`，**实心圆** + 有向箭头
  - `A`（反对）：`--rel-a`，**空心圆** + 虚线/警示色有向箭头
  - `J`（组合）：`--rel-j`，**加号圆**，合并前提节点
  - `M`（匹配）：`--rel-m`，**加号圆**（配合虚框/徽标与 `J` 区分），法条-事实匹配
  - `I`（同一）：`--rel-i`，**框内斜杠**，表示若干命题为同一主张的集合关系

---

## 3. 排印、圆角、阴影与层级

- **字体栈**：
  - 正文无衬线：`--font-sans`（`"Noto Sans SC", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif`）
  - 标题/文书精读衬线：`--font-serif`（`"Noto Serif SC", "Songti SC", "STSong", Georgia, serif`）
  - 等宽编号/偏移/代码：`--font-mono`（`"JetBrains Mono", "SFMono-Regular", Consolas, monospace`）
- **标准圆角**：小件 `--radius-sm: 6px`，标准控件与卡片 **`--radius-md: 8px`**（设计说明书 §9.3 基线），大型浮层 `--radius-lg: 14px`，胶囊徽章 `--radius-pill: 999px`。
- **阴影**：`--shadow-glass-sm`（轻卡片）、`--shadow-glass-md`（悬浮与弹出）、`--shadow-glass-lg`（模态与抽屉）。
- **Z-Index 层级**：`--z-sticky: 20` → `--z-dropdown: 40` → `--z-tooltip: 50` → `--z-drawer: 60` → `--z-modal: 70` → `--z-toast: 90`。

---

## 4. 公共组件库清单（`src/components/`）

所有页面通过 `import { ... } from '@/components'` 统一引用，禁止在各域 `views/` 中重复造轮子：

| 组件 | 职责 | 关键 Props / 能力 |
| --- | --- | --- |
| `GlassCard` | 毛玻璃面板容器 | `variant` (`default`/`elevated`/`subtle`)、`padding`、`interactive`、`title`、`subtitle`、header/actions/footer 插槽 |
| `Drawer` | 侧边抽屉 | `modelValue`、`side` (`left`/`right`)、`title`、`width`、Esc 关闭、毛玻璃遮罩 |
| `Modal` | 模态框 / 二次确认 | `modelValue`、`title`、`tone` (`default`/`danger`)、`confirmText`、`cancelText`、破坏性操作强确认 |
| `ToastHost` + `useToast` | 全局提示消息 | `success`/`info`/`warning`/`error`，成功默认 `2600ms` 自动消失（对齐 §9.2） |
| `SegTools` | 切分工具条 | 拆分、合并、撤销/重做（展示步数与 20 步撤销栈状态）、引号/括号保护开关 |
| `Tooltip` | 轻量悬浮提示 | `content`、`placement` (`top`/`bottom`/`left`/`right`)，支持 hover 与键盘 focus |
| `Dropdown` | 下拉菜单 | `items`（含 `disabled`/`danger`/`divider`）、点击外部与 Esc 关闭 |
| `GuideDrawer` | 全局 v1.2 指南速查抽屉 | 任意页面一键展开要素标签、非论证 6 类代码与 5 类关系图元规则 |

---

## 5. 响应式与无障碍基线（对齐 §9.4）

- **断点**：
  - `≥ 1280px`：桌面完整布局（三栏工作台 / 并排比对裁定视图）
  - `1024px – 1279px`：侧栏自动收起为抽屉入口，主区保留核心标注能力
  - `≤ 768px`：移动端降级（论证图示降级为关系列表+详情，工作台提示使用桌面端 ≥ 1280px 获得完整体验）
- **无障碍**：
  - 语义化 HTML 标签（`header` / `main` / `nav` / `section` / `dialog`）；
  - 全局 `:focus-visible` 清晰高对比焦点框；
  - 图标按钮必须提供 `aria-label`；
  - 响应 `@media (prefers-reduced-motion: reduce)` 关闭非必要过渡动效。

---

## 6. 统一错误码前端提示规范（`src/api/errorMessages.ts`）

前端禁止直接裸透传后端未知异常堆栈，统一经 `getErrorMessage(code, fallback)` 映射：

- `1001` 令牌失效：提示“登录已失效，请重新登录”并清理会话跳转 `/login`；
- `1002` / `1003`：提示无权限或当前角色不匹配；
- `3001` 乐观锁版本冲突：提示“内容已在其他会话更新，请刷新最新数据（已保留本地草稿）”；
- `3002` 关系成环：阻断提交并提示存在有向循环或自环；
- `3003` 片段越界/重叠：提示切分区间非法；
- `4002` 已冻结不可修改：提示文书已冻结定稿，自动切只读态。
