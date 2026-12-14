<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute } from 'vue-router';
import {
  Dropdown,
  GlassCard,
  GuideDrawer,
  Modal,
  SegTools,
  Tooltip,
  useToast,
  type DropdownItem,
} from '@/components';

const route = useRoute();
const toast = useToast();

const docId = computed(() => (route.params.docId ? String(route.params.docId) : '未选定文书'));
const guideOpen = ref(false);
const submitModalOpen = ref(false);
const quoteProtect = ref(true);
const undoCount = ref(2);
const redoCount = ref(0);

const menuItems: DropdownItem[] = [
  { key: 'draft', label: '保存本地草稿', description: '携带 expectedVersion 乐观锁校验' },
  { key: 'conflict', label: '模拟 3001 版本冲突', description: '验证冲突提示与草稿保留' },
  { key: 'sep', label: '', divider: true },
  { key: 'withdraw', label: '撤回未裁定提交', danger: true },
];

function onSplit(): void {
  undoCount.value = Math.min(20, undoCount.value + 1);
  redoCount.value = 0;
  toast.info('已记录一次切分操作（M0 组件联调示例）');
}

function onUndo(): void {
  if (undoCount.value <= 0) return;
  undoCount.value -= 1;
  redoCount.value += 1;
  toast.info(`已撤销，当前撤销栈剩余 ${undoCount.value}/20 步`);
}

function onRedo(): void {
  if (redoCount.value <= 0) return;
  redoCount.value -= 1;
  undoCount.value += 1;
  toast.info('已重做上一步切分');
}

function onDropdownSelect(key: string): void {
  if (key === 'draft') {
    toast.success('草稿已保存（version = 1）');
  } else if (key === 'conflict') {
    toast.warning('标注内容已在其他会话更新（3001），已保留本地草稿');
  } else if (key === 'withdraw') {
    submitModalOpen.value = true;
  }
}

function confirmSubmit(): void {
  submitModalOpen.value = false;
  toast.success('已确认操作（M2 将接入 annotation.submit / withdraw）');
}
</script>

<template>
  <main class="wb-page">
    <header class="wb-topbar">
      <div>
        <p class="wb-eyebrow">P2 正式标注 · UC-07～11</p>
        <h1>标注工作台骨架 <span class="wb-doc">文书：{{ docId }}</span></h1>
      </div>
      <div class="wb-actions">
        <Tooltip content="查看正式指南 v1.2 要素与关系图元">
          <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">
            指南速查
          </button>
        </Tooltip>
        <Dropdown :items="menuItems" align="right" label="工作台操作" @select="onDropdownSelect" />
        <button type="button" class="xl-btn xl-btn--primary xl-btn--sm" @click="submitModalOpen = true">
          提交轮次
        </button>
        <RouterLink to="/" class="xl-btn xl-btn--ghost xl-btn--sm">返回首页</RouterLink>
      </div>
    </header>

    <section class="wb-toolbar">
      <SegTools
        :can-split="true"
        :can-merge="true"
        :undo-count="undoCount"
        :redo-count="redoCount"
        v-model:quote-protect="quoteProtect"
        @split="onSplit"
        @merge="toast.info('合并相邻片段将在 UC-07 接入')"
        @undo="onUndo"
        @redo="onRedo"
      />
    </section>

    <section class="wb-grid">
      <GlassCard
        title="裁判理由文本与切分区"
        subtitle="UC-07 · 统一文本底本与引号/括号栈保护"
        variant="elevated"
      >
        <p class="wb-sample">
          本院认为，原告与被告签订的买卖合同系双方真实意思表示，不违反法律、行政法规的强制性规定，合法有效。
          被告未按约定期限交付标的物，已构成违约，依法应当承担继续履行或赔偿损失的违约责任。
        </p>
        <template #footer>
          <span class="wb-meta">M1 契约冻结后接入 <code>annotation.getWorkbench</code> 与 <code>saveSegments</code></span>
        </template>
      </GlassCard>

      <GlassCard
        title="命题与论证图示区"
        subtitle="UC-08 / UC-09 / UC-10 · 前端纯 SVG 拓扑渲染"
      >
        <div class="wb-tags">
          <span class="pill pill--sf">SF 个别事实</span>
          <span class="pill pill--sm">SM-C 合同及合同解释</span>
          <span class="pill pill--gm">GM-L 法条规范</span>
          <span class="pill pill--non">IS 争议焦点（置灰）</span>
        </div>
        <p class="wb-hint">
          图示引擎将直接消费 <code>propositions + relations</code>（含嵌套关系节点 <code>RELATION</code> 与集合关系 <code>I</code>），
          支持与左侧原文区间双向高亮定位。
        </p>
      </GlassCard>
    </section>

    <GuideDrawer v-model="guideOpen" />

    <Modal
      v-model="submitModalOpen"
      title="确认提交本轮标注？"
      description="提交后本轮版本将进入只读态并推送至待裁定清单（UC-12）。在裁定开始前可主动撤回。"
      confirm-text="确认提交"
      @confirm="confirmSubmit"
    />
  </main>
</template>

<style scoped>
.wb-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.wb-topbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
  box-shadow: var(--shadow-glass-sm);
}

.wb-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  color: var(--brand-600);
}

.wb-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.wb-doc {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--text-muted);
}

.wb-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.wb-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-5);
}

.wb-sample {
  margin: 0;
  padding: var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-solid);
  font-family: var(--font-serif);
  font-size: var(--text-md);
  line-height: 2;
  color: var(--text-primary);
}

.wb-meta {
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.wb-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.pill {
  padding: 3px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid transparent;
  font-size: var(--text-xs);
  font-weight: 500;
}

.pill--sf {
  background: var(--tag-sf-bg);
  color: var(--tag-sf-fg);
  border-color: var(--tag-sf-border);
}

.pill--sm {
  background: var(--tag-sm-bg);
  color: var(--tag-sm-fg);
  border-color: var(--tag-sm-border);
}

.pill--gm {
  background: var(--tag-gm-bg);
  color: var(--tag-gm-fg);
  border-color: var(--tag-gm-border);
}

.pill--non {
  background: var(--tag-non-bg);
  color: var(--tag-non-fg);
  border-color: var(--tag-non-border);
}

.wb-hint {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: 1.75;
}

code {
  font-family: var(--font-mono);
  font-size: 0.9em;
  padding: 1px 5px;
  border-radius: var(--radius-sm);
  background: var(--brand-50);
  color: var(--brand-700);
}

@media (max-width: 960px) {
  .wb-grid {
    grid-template-columns: 1fr;
  }
}
</style>
