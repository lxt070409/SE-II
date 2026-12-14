<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute } from 'vue-router';
import { GlassCard, GuideDrawer, Modal, useToast } from '@/components';

const route = useRoute();
const toast = useToast();

const docId = computed(() => (route.params.docId ? String(route.params.docId) : '待裁定队列'));
const guideOpen = ref(false);
const freezeModalOpen = ref(false);

function confirmFreeze(): void {
  freezeModalOpen.value = false;
  toast.success('已触发冻结确认演示（M3 将接入 C 域 adjudication.freeze）');
}
</script>

<template>
  <main class="adj-page">
    <header class="adj-topbar">
      <div>
        <p class="adj-eyebrow">P3 冲突裁定 · UC-12～16（页面：B / API：C）</p>
        <h1>冲突裁定工作区 <span class="adj-doc">{{ docId }}</span></h1>
      </div>
      <div class="adj-actions">
        <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        <button type="button" class="xl-btn xl-btn--danger xl-btn--sm" @click="freezeModalOpen = true">
          冻结定稿演练
        </button>
        <RouterLink to="/" class="xl-btn xl-btn--ghost xl-btn--sm">返回首页</RouterLink>
      </div>
    </header>

    <div class="adj-grid">
      <GlassCard
        title="待裁定清单（UC-12）"
        subtitle="消费 B 域 adjudicationQueue.list"
        variant="elevated"
      >
        <p class="adj-desc">
          列出当前裁定者负责文书的已提交版本数、已裁定条目数与待裁定差异数，支持按任务、案由与提交时间筛选。
        </p>
      </GlassCard>

      <GlassCard
        title="两轮裁定与冻结只读态（UC-13～16）"
        subtitle="消费 C 域 adjudication.compare / decide / freeze"
      >
        <p class="adj-desc">
          命题轮与关系轮分别逐项比对并记录裁定理由；全部差异裁定完成后经破坏性二次确认写入不可变冻结快照，
          冻结后界面自动切换只读态（写操作返回 <code>4002</code>）。
        </p>
      </GlassCard>
    </div>

    <GuideDrawer v-model="guideOpen" />

    <Modal
      v-model="freezeModalOpen"
      title="确认冻结并定稿？"
      description="冻结操作不可逆：系统将生成不可变快照用于科研导出与教学样例复制，后续所有写操作将被拒绝（4002）。"
      tone="danger"
      confirm-text="确认不可逆冻结"
      @confirm="confirmFreeze"
    />
  </main>
</template>

<style scoped>
.adj-page {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-5);
}

.adj-topbar {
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

.adj-eyebrow {
  margin: 0 0 4px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  color: var(--brand-600);
}

.adj-topbar h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-xl);
  color: var(--brand-900);
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.adj-doc {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--text-muted);
}

.adj-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.adj-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-5);
}

.adj-desc {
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

@media (max-width: 900px) {
  .adj-grid {
    grid-template-columns: 1fr;
  }
}
</style>
