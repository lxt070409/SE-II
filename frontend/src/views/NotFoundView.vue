<script setup lang="ts">
import { useRouter } from 'vue-router';

const router = useRouter();

function goHome(): void {
  void router.replace('/');
}
</script>

<template>
  <main class="not-found">
    <p class="code">404</p>
    <h1>这一页不在卷宗里</h1>
    <p>地址可能已失效，或你没有权限访问。</p>
    <button type="button" @click="goHome">返回首页</button>
  </main>
</template>

<style scoped>
.not-found {
  min-height: 100vh;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  padding: 40px;
  text-align: center;
}

.code {
  margin: 0;
  font-family: var(--font-mono);
  font-size: 12px;
  letter-spacing: 0.3em;
  color: var(--accent);
}

h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(30px, 5vw, 46px);
  font-weight: 600;
}

p {
  margin: 0;
  color: var(--ink-soft);
}

button {
  margin-top: 18px;
  border: 1px solid var(--ink);
  background: var(--ink);
  color: var(--paper);
  padding: 10px 20px;
  cursor: pointer;
}
</style>
