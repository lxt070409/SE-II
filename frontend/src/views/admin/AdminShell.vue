<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRouter } from 'vue-router';
import { GuideDrawer, useToast } from '@/components';
import { ROLE_LABELS } from '@/auth/session';
import { useAuthStore } from '@/stores/auth';

defineProps<{ title: string; subtitle?: string }>();

const auth = useAuthStore();
const router = useRouter();
const toast = useToast();
const guideOpen = ref(false);

const isAdmin = computed(() => auth.activeRole === 'ADMIN');
const navLinks = computed(() => {
  const links: Array<{ to: string; label: string }> = [];
  if (isAdmin.value) {
    links.push(
      { to: '/admin/tasks', label: '任务管理' },
      { to: '/admin/users', label: '用户管理' },
      { to: '/admin/classes', label: '班级与成员' },
      { to: '/admin/exports', label: '导出中心' },
      { to: '/admin/statistics', label: '质量统计' },
    );
  }
  if (auth.activeRole === 'ADMIN' || auth.activeRole === 'ANNOTATOR') {
    links.push({ to: '/my-tasks', label: '我的任务' });
  }
  return links;
});

function logout(): void {
  auth.logout();
  toast.info('已安全退出登录');
  void router.replace({ name: 'login' });
}
</script>

<template>
  <div class="adm-shell">
    <header class="adm-topbar">
      <RouterLink to="/" class="adm-brand">
        <span class="adm-mark" aria-hidden="true">析</span>
        <span>析理台 · {{ isAdmin ? '管理端' : '任务与标注' }}</span>
      </RouterLink>
      <nav class="adm-nav" aria-label="页面导航">
        <RouterLink v-for="link in navLinks" :key="link.to" :to="link.to" class="adm-nav-link">
          {{ link.label }}
        </RouterLink>
        <RouterLink to="/" class="adm-nav-link">工作台首页</RouterLink>
      </nav>
      <div class="adm-account">
        <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">指南速查</button>
        <span class="adm-role">{{ auth.activeRole ? ROLE_LABELS[auth.activeRole] : '' }}</span>
        <span class="adm-muted">{{ auth.user?.displayName }}</span>
        <button type="button" class="xl-btn xl-btn--ghost xl-btn--sm" @click="logout">退出</button>
      </div>
    </header>

    <main class="adm-main">
      <header class="adm-pagehead">
        <div>
          <p class="adm-eyebrow">SE-II · A 域任务与资源</p>
          <h1 class="adm-title">{{ title }}</h1>
          <p v-if="subtitle" class="adm-subtitle">{{ subtitle }}</p>
        </div>
        <div class="adm-actions"><slot name="actions" /></div>
      </header>
      <slot />
    </main>
    <GuideDrawer v-model="guideOpen" />
  </div>
</template>

<style scoped>
.adm-shell { min-height: 100vh; }
.adm-topbar {
  position: sticky; top: 0; z-index: var(--z-sticky);
  display: flex; align-items: center; gap: var(--space-4); flex-wrap: wrap;
  padding: var(--space-3) var(--space-6);
  border-bottom: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
}
.adm-brand { display: inline-flex; align-items: center; gap: var(--space-2); font-family: var(--font-serif); font-size: var(--text-md); font-weight: 600; color: var(--brand-900); text-decoration: none; }
.adm-mark { display: inline-grid; place-items: center; width: 30px; height: 30px; border-radius: var(--radius-md); background: var(--brand-700); color: var(--text-inverse); font-size: var(--text-sm); }
.adm-nav { display: flex; gap: var(--space-1); flex-wrap: wrap; }
.adm-nav-link { padding: 6px 10px; border-radius: var(--radius-sm); color: var(--text-secondary); font-size: var(--text-sm); text-decoration: none; }
.adm-nav-link:hover { background: var(--surface-hover); color: var(--brand-700); }
.adm-nav-link.router-link-active { background: var(--brand-100); color: var(--brand-700); font-weight: 600; }
.adm-account { margin-left: auto; display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.adm-role { padding: 2px 8px; border-radius: var(--radius-pill); background: var(--brand-100); color: var(--brand-700); font-size: var(--text-xs); }
.adm-main { max-width: var(--page-max); margin: 0 auto; padding: var(--space-6) var(--space-6) var(--space-8); }
.adm-pagehead { display: flex; align-items: flex-end; justify-content: space-between; gap: var(--space-4); flex-wrap: wrap; margin-bottom: var(--space-5); }
.adm-eyebrow { margin: 0 0 var(--space-1); font-family: var(--font-mono); font-size: 11px; letter-spacing: 0.16em; color: var(--accent); }
.adm-title { margin: 0; font-family: var(--font-serif); font-size: var(--text-xl); font-weight: 600; color: var(--brand-900); }
.adm-subtitle { margin: var(--space-1) 0 0; color: var(--text-muted); font-size: var(--text-sm); }
.adm-actions { display: flex; gap: var(--space-2); flex-wrap: wrap; }
</style>

<style>
/* A 域管理端共享样式（仅引用 tokens.css 变量） */
.adm-muted { color: var(--text-muted); font-size: var(--text-sm); }
.adm-card { padding: var(--space-5); border: 1px solid var(--border-glass); border-radius: var(--radius-md); background: var(--surface-glass); box-shadow: var(--shadow-glass-sm); margin-bottom: var(--space-4); }
.adm-card-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); flex-wrap: wrap; margin-bottom: var(--space-3); }
.adm-card-title { margin: 0; font-family: var(--font-serif); font-size: var(--text-md); font-weight: 600; color: var(--brand-900); }
.adm-toolbar { display: flex; align-items: flex-end; gap: var(--space-3); flex-wrap: wrap; margin-bottom: var(--space-4); }
.adm-field { display: grid; gap: 4px; font-size: var(--text-xs); color: var(--text-secondary); }
.adm-field input, .adm-field select, .adm-field textarea, .adm-input {
  padding: 7px 10px; border: 1px solid var(--border-glass); border-radius: var(--radius-sm);
  background: var(--surface-solid); color: var(--text-primary); font-size: var(--text-sm); min-width: 0;
}
.adm-field input:focus-visible, .adm-field select:focus-visible, .adm-field textarea:focus-visible { outline: 2px solid var(--brand-500); outline-offset: 1px; }
.adm-field textarea { resize: vertical; min-height: 70px; line-height: 1.6; }
.adm-grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-3); }
.adm-table-wrap { overflow-x: auto; border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); background: var(--surface-glass-strong); }
.adm-table { width: 100%; border-collapse: collapse; font-size: var(--text-sm); }
.adm-table th { text-align: left; padding: 9px 10px; font-weight: 600; color: var(--text-secondary); background: var(--surface-glass-subtle); border-bottom: 1px solid var(--border-glass); white-space: nowrap; }
.adm-table td { padding: 9px 10px; border-bottom: 1px solid var(--border-subtle); vertical-align: top; }
.adm-table tr:last-child td { border-bottom: none; }
.adm-badge { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: var(--radius-pill); border: 1px solid var(--border-glass); background: var(--brand-50); color: var(--brand-700); font-size: var(--text-xs); white-space: nowrap; }
.adm-badge--ok { background: var(--semantic-success-bg); border-color: var(--semantic-success-border); color: var(--semantic-success); }
.adm-badge--warn { background: var(--semantic-warning-bg); border-color: var(--semantic-warning-border); color: var(--semantic-warning); }
.adm-badge--danger { background: var(--semantic-danger-bg); border-color: var(--semantic-danger-border); color: var(--semantic-danger); }
.adm-badge--muted { background: var(--surface-glass-subtle); border-color: var(--border-subtle); color: var(--text-muted); }
.adm-error { margin: var(--space-2) 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-sm); border: 1px solid var(--semantic-danger-border); background: var(--semantic-danger-bg); color: var(--semantic-danger); font-size: var(--text-sm); }
.adm-empty { padding: var(--space-6); text-align: center; color: var(--text-muted); font-size: var(--text-sm); }
.adm-pager { display: flex; align-items: center; justify-content: flex-end; gap: var(--space-2); margin-top: var(--space-3); font-size: var(--text-sm); color: var(--text-muted); }
.adm-tabs { display: flex; gap: var(--space-1); flex-wrap: wrap; margin-bottom: var(--space-4); border-bottom: 1px solid var(--border-glass); }
.adm-tab { padding: 8px 14px; border: none; border-bottom: 2px solid transparent; background: transparent; color: var(--text-secondary); font-size: var(--text-sm); cursor: pointer; }
.adm-tab:hover { color: var(--brand-700); }
.adm-tab--active { color: var(--brand-700); border-bottom-color: var(--brand-600); font-weight: 600; }
.adm-btn { display: inline-flex; align-items: center; justify-content: center; gap: 4px; padding: 6px 11px; border: 1px solid var(--border-glass-strong); border-radius: var(--radius-sm); background: var(--surface-solid); color: var(--text-primary); font-size: var(--text-xs); cursor: pointer; }
.adm-btn:hover:not(:disabled) { border-color: var(--brand-500); color: var(--brand-700); }
.adm-btn:disabled { opacity: 0.48; cursor: not-allowed; }
.adm-btn--primary { background: var(--brand-600); border-color: var(--brand-600); color: var(--text-inverse); }
.adm-btn--primary:hover:not(:disabled) { background: var(--brand-700); color: var(--text-inverse); }
.adm-btn--danger { background: var(--semantic-danger); border-color: var(--semantic-danger); color: var(--text-inverse); }
.adm-btn--danger:hover:not(:disabled) { color: var(--text-inverse); filter: brightness(0.92); }
.adm-stack { display: grid; gap: var(--space-3); }
.adm-inline { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.adm-textarea-full { width: 100%; min-height: 220px; padding: var(--space-3); border: 1px solid var(--border-glass); border-radius: var(--radius-sm); background: var(--surface-solid); font-family: var(--font-serif); line-height: 1.8; }
.adm-kv { display: grid; grid-template-columns: max-content 1fr; gap: 6px var(--space-4); font-size: var(--text-sm); }
.adm-kv dt { color: var(--text-muted); }
.adm-kv dd { margin: 0; color: var(--text-primary); }
@media (max-width: 768px) {
  .adm-topbar { padding: var(--space-3) var(--space-4); }
  .adm-main { padding: var(--space-4); }
}
</style>
