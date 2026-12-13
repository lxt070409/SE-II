<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';

const route = useRoute();
const title = computed(() => String(route.meta.title ?? '管理端'));
</script>

<template>
  <main class="placeholder">
    <p class="eyebrow">M0 · 管理端占位</p>
    <h1>{{ title }}</h1>
    <p class="lede">
      页面骨架与角色守卫已经就位。M1 接入真实登录后，再按 UC-01～06 补齐任务创建、文书导入、标签配置、分配与领取流程。
    </p>
    <RouterLink class="back" to="/">返回首页</RouterLink>
  </main>
</template>

<style scoped>
.placeholder {
  min-height: 100vh;
  display: grid;
  place-content: center;
  justify-items: start;
  gap: 14px;
  max-width: 760px;
  margin: 0 auto;
  padding: 40px 28px;
}

.eyebrow {
  margin: 0;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.18em;
  color: var(--accent);
}

h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(34px, 5vw, 52px);
  font-weight: 600;
}

.lede {
  max-width: 34em;
  margin: 0;
  color: var(--ink-soft);
  line-height: 1.85;
}

.back {
  margin-top: 10px;
  padding: 9px 16px;
  border: 1px solid var(--ink);
  background: var(--ink);
  color: var(--paper);
  font-size: 13px;
  text-decoration: none;
}
</style>
