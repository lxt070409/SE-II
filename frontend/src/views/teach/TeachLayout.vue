<script setup lang="ts">
import { computed } from 'vue';
import { RouterView, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/auth';
import { ROLE_LABELS } from '@/auth/session';

const auth = useAuthStore();
const router = useRouter();

const roleLabel = computed(() => (auth.activeRole ? ROLE_LABELS[auth.activeRole] : ''));

const isTeacher = computed(() => auth.activeRole === 'TEACHER');

function logout(): void {
  auth.logout();
  void router.replace({ name: 'login' });
}
</script>

<template>
  <div class="teach-layout">
    <header class="topbar">
      <RouterLink to="/" class="brandline">
        <span class="mark">析</span>
        <div>
          <p class="system">法律论证标注与教学支持系统</p>
          <p class="product">析理台 · 教学</p>
        </div>
      </RouterLink>
      <div class="account">
        <span class="role">{{ roleLabel }}</span>
        <span class="name">{{ auth.user?.displayName }}</span>
        <button type="button" class="logout" @click="logout">退出</button>
      </div>
    </header>

    <div class="body">
      <nav class="sidenav" aria-label="教学导航">
        <template v-if="isTeacher">
          <RouterLink to="/teach/samples">标准答案样例</RouterLink>
          <RouterLink to="/teach/exercises">练习管理</RouterLink>
          <RouterLink to="/teach/stats">班级学情</RouterLink>
          <RouterLink to="/teach/followup">跟进练习</RouterLink>
        </template>
        <template v-else>
          <RouterLink to="/teach/exercises">我的练习</RouterLink>
        </template>
      </nav>

      <main class="content">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.teach-layout {
  min-height: 100vh;
  background:
    linear-gradient(180deg, rgba(246, 242, 233, 0) 0%, rgba(246, 242, 233, 0.9) 100%),
    repeating-linear-gradient(90deg, transparent 0, transparent 79px, rgba(185, 174, 153, 0.12) 80px);
}

.topbar {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: 20px 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  border-bottom: 1px solid var(--rule);
}

.brandline {
  display: flex;
  align-items: center;
  gap: 12px;
  text-decoration: none;
  color: inherit;
}

.mark {
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border: 1px solid var(--ink);
  font-family: var(--font-serif);
  font-size: 20px;
  background: var(--ink);
  color: var(--paper);
}

.system {
  margin: 0;
  font-family: var(--font-mono);
  font-size: 10px;
  letter-spacing: 0.13em;
  color: var(--ink-muted);
}

.product {
  margin: 1px 0 0;
  font-family: var(--font-serif);
  font-size: 16px;
  letter-spacing: 0.1em;
}

.account {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 13px;
}

.role {
  padding: 3px 9px;
  border: 1px solid var(--rule-strong);
  border-radius: 999px;
  color: var(--accent-ink);
  background: var(--accent-soft);
  font-size: 11px;
}

.name {
  color: var(--ink-soft);
}

.logout {
  border: 1px solid var(--rule);
  border-radius: var(--radius-sm);
  padding: 6px 11px;
  background: transparent;
  color: var(--ink-soft);
  cursor: pointer;
}

.logout:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}

.body {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: 0 28px 60px;
  display: grid;
  grid-template-columns: 200px minmax(0, 1fr);
  gap: 32px;
}

.sidenav {
  padding-top: 34px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.sidenav a {
  padding: 10px 14px;
  border-radius: var(--radius-sm);
  color: var(--ink-soft);
  font-size: 13.5px;
  text-decoration: none;
  transition: background 150ms ease, color 150ms ease;
}

.sidenav a:hover {
  background: rgba(255, 253, 247, 0.7);
  color: var(--ink);
}

.sidenav a.router-link-active {
  background: var(--accent-soft);
  color: var(--accent-ink);
  font-weight: 600;
}

.content {
  padding-top: 34px;
  min-width: 0;
}

@media (max-width: 760px) {
  .body {
    grid-template-columns: 1fr;
  }

  .sidenav {
    flex-direction: row;
    flex-wrap: wrap;
    padding-top: 20px;
  }
}
</style>
