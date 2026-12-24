<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { request } from '@/api/http';
import { GlassCard, GuideDrawer, Tooltip, useToast } from '@/components';
import { useAuthStore } from '@/stores/auth';
import { ROLE_LABELS, type Role } from '@/auth/session';

interface HealthData {
  status: string;
  service: string;
  version: string;
  time: string;
}

const auth = useAuthStore();
const route = useRoute();
const router = useRouter();
const toast = useToast();

const health = ref<HealthData | null>(null);
const healthError = ref('');
const healthLoading = ref(true);
const guideOpen = ref(false);

const roleLabel = computed(() => (auth.activeRole ? ROLE_LABELS[auth.activeRole] : ''));

const roleShortcuts = computed(() => {
  const map: Record<Role, Array<{ to: string; label: string; tag: string }>> = {
    ADMIN: [
      { to: '/admin/tasks', label: '任务管理', tag: 'UC-01～04' },
      { to: '/admin/users', label: '用户管理', tag: 'UC-05' },
      { to: '/admin/classes', label: '班级与成员', tag: 'UC-05' },
    ],
    ANNOTATOR: [
      { to: '/my-tasks', label: '我的任务与领取', tag: 'UC-06' },
      ...(import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false' ? [
        { to: '/workbench/documents/103?taskId=1', label: '自由切分工作台 (Doc #103)', tag: 'UC-07' },
        { to: '/workbench/documents/101?taskId=1', label: '命题轮工作台 (Doc #101)', tag: 'UC-08' },
        { to: '/workbench/documents/102?taskId=1', label: '关系轮工作台 (Doc #102)', tag: 'UC-09/10' },
      ] : []),
    ],
    ADJUDICATOR: [
      { to: '/adjudication', label: '待裁定清单与统一切分', tag: 'UC-07 / UC-12' },
      { to: '/adjudication/statistics', label: '本人裁定质量统计', tag: 'UC-18' },
      ...(import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false' ? [
        { to: '/adjudication/103?stage=segmentation', label: '统一切分确认 (Doc #103)', tag: 'UC-07' },
        { to: '/adjudication/105?round=1', label: '命题轮裁定 (Doc #105 · 2/2)', tag: 'UC-13/14' },
        { to: '/adjudication/102?round=2', label: '关系轮裁定 (Doc #102 · 2/3等待)', tag: 'UC-15' },
        { to: '/adjudication/104?round=2', label: '零分歧样例 (Doc #104 · 2/2)', tag: 'UC-16' },
      ] : []),
    ],
    TEACHER: [
      { to: '/teach/samples', label: '标准答案样例', tag: 'UC-19' },
      { to: '/teach/exercises', label: '练习管理', tag: 'UC-20' },
      { to: '/teach/stats', label: '班级学情', tag: 'UC-23' },
    ],
    STUDENT: [
      { to: '/teach/exercises', label: '我的练习', tag: 'UC-20～22' },
    ],
  };
  return auth.activeRole ? map[auth.activeRole] : [];
});

const deliverables = [
  {
    index: '01',
    title: '视觉与组件体系',
    detail: '法院·天青浅蓝玻璃规范（DESIGN.md）、完整 CSS Token 与 7 项公共组件落地。',
    state: 'B 已落地',
  },
  {
    index: '02',
    title: '接口契约基线',
    detail: '51 个 operation、37 个 path；A 域 25 个已写全，M1 契约冻结 v1，B/C/D 同步补齐。',
    state: 'A 已落地',
  },
  {
    index: '03',
    title: '后端运行骨架',
    detail: 'Spring Boot 3.5 / Java 17 + MyBatis；A 域任务、文书解析、标签、分配、用户与班级接口就位。',
    state: 'A 已落地',
  },
  {
    index: '04',
    title: '路由与角色守卫',
    detail: '登录后按当前角色显示管理、标注或裁定入口。',
    state: 'M0 就绪',
  },
];

onMounted(async () => {
  if (route.query.denied === '1') {
    toast.warning('当前角色无权访问目标页面，已返回工作台首页。');
    void router.replace({ name: 'home' });
  }
  try {
    health.value = await request<HealthData>('/health');
  } catch (error: unknown) {
    healthError.value = error instanceof Error ? error.message : '暂时无法连接后端服务';
  } finally {
    healthLoading.value = false;
  }
});

function switchRole(role: Role): void {
  auth.chooseRole(role);
  toast.info(`已切换激活角色为：${ROLE_LABELS[role]}`);
}

function logout(): void {
  auth.logout();
  toast.info('已安全退出登录');
  void router.replace({ name: 'login' });
}
</script>

<template>
  <div class="home">
    <header class="topbar">
      <div class="topbar-inner">
        <div class="brandline">
          <span class="mark" aria-hidden="true">析</span>
          <div>
            <p class="system">法律论证标注与教学支持系统</p>
            <p class="product">析理台</p>
          </div>
        </div>

        <div class="account">
          <Tooltip content="随时查阅正式指南 v1.2 标签与关系图元">
            <button type="button" class="xl-btn xl-btn--sm" @click="guideOpen = true">
              指南速查
            </button>
          </Tooltip>
          <div v-if="auth.roles.length > 1" class="role-switcher" role="group" aria-label="切换角色">
            <button
              v-for="role in auth.roles"
              :key="role"
              type="button"
              class="role-chip"
              :class="{ 'role-chip--active': role === auth.activeRole }"
              @click="switchRole(role)"
            >
              {{ ROLE_LABELS[role] }}
            </button>
          </div>
          <span v-else class="role-badge">{{ roleLabel }}</span>
          <span class="name">{{ auth.user?.displayName }}</span>
          <button type="button" class="xl-btn xl-btn--ghost xl-btn--sm" @click="logout">退出</button>
        </div>
      </div>
    </header>

    <main class="content">
      <GlassCard variant="elevated" padding="lg" class="hero-card">
        <p class="eyebrow">M0 · 法院·天青浅蓝玻璃版骨架</p>
        <h1>先把规范与地基对齐，<br />再让论证结构清晰呈现。</h1>
        <p class="lede">
          前后端骨架、视觉 Token 与公共组件库已准备就绪。按当前激活角色进入对应工作区，或打开右上角「指南速查」核对正式 v1.2 标注规则。
        </p>

        <div class="hero-status">
          <div class="health" :class="{ ok: health?.status === 'UP', bad: Boolean(healthError) }">
            <span class="dot" aria-hidden="true" />
            <span v-if="healthLoading">正在检查后端健康状态…</span>
            <span v-else-if="health">后端 {{ health.status }} · {{ health.service }} · v{{ health.version }}</span>
            <span v-else>{{ healthError }}</span>
          </div>

          <nav v-if="roleShortcuts.length > 0" class="quick-nav" aria-label="当前角色功能入口">
            <RouterLink
              v-for="link in roleShortcuts"
              :key="link.to"
              :to="link.to"
              class="xl-btn xl-btn--primary xl-btn--sm"
            >
              {{ link.label }}
              <span class="quick-tag">{{ link.tag }}</span>
            </RouterLink>
          </nav>
        </div>
      </GlassCard>

      <section class="grid" aria-label="M0 核心交付物">
        <GlassCard
          v-for="item in deliverables"
          :key="item.index"
          as="article"
          interactive
          padding="md"
        >
          <div class="card-head">
            <span class="index">{{ item.index }}</span>
            <span class="state">{{ item.state }}</span>
          </div>
          <h2 class="card-title">{{ item.title }}</h2>
          <p class="card-desc">{{ item.detail }}</p>
        </GlassCard>
      </section>

      <GlassCard
        title="M1 · 本周下一里程碑（12.14–12.20）"
        subtitle="契约冻结与核心骨架贯通"
        variant="subtle"
        padding="lg"
      >
        <ol class="next-list">
          <li><span>01</span>B 补齐 OpenAPI 10 个标注端点并提交 A 评审，完成契约冻结 v1</li>
          <li><span>02</span>C 汇总四域 DDL（含 B 标注 4 表），D 落地真实 JWT 认证（UC-24）</li>
          <li><span>03</span>标注员从「我的任务」进入工作台，裁定者从「待裁定清单」查看提交</li>
          <li><span>04</span>下周进入 M2/M3：切分、命题、嵌套关系、SVG 图示与两轮裁定闭环</li>
        </ol>
      </GlassCard>
    </main>

    <GuideDrawer v-model="guideOpen" />
  </div>
</template>

<style scoped>
.home {
  min-height: 100vh;
}

.topbar {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  border-bottom: 1px solid var(--border-glass);
  background: var(--surface-glass);
  backdrop-filter: blur(var(--blur-md));
  -webkit-backdrop-filter: blur(var(--blur-md));
}

.topbar-inner {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: 14px var(--space-5);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.brandline {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.mark {
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  border-radius: var(--radius-md);
  background: linear-gradient(145deg, var(--brand-800), var(--brand-600));
  color: var(--text-inverse);
  font-family: var(--font-serif);
  font-size: 20px;
  font-weight: 600;
  box-shadow: var(--shadow-glass-sm);
}

.system {
  margin: 0;
  font-family: var(--font-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--text-muted);
}

.product {
  margin: 2px 0 0;
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--brand-900);
}

.account {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.role-badge {
  padding: 3px 10px;
  border: 1px solid var(--brand-200);
  border-radius: var(--radius-pill);
  background: var(--brand-100);
  color: var(--brand-700);
  font-size: var(--text-xs);
  font-weight: 600;
}

.role-switcher {
  display: inline-flex;
  gap: 4px;
  padding: 3px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass-subtle);
}

.role-chip {
  border: 0;
  border-radius: var(--radius-pill);
  padding: 3px 9px;
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-xs);
  cursor: pointer;
}

.role-chip--active {
  background: var(--brand-600);
  color: var(--text-inverse);
  font-weight: 600;
}

.name {
  color: var(--text-secondary);
  font-weight: 500;
  padding: 0 4px;
}

.content {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: var(--space-6) var(--space-5) var(--space-8);
  display: grid;
  gap: var(--space-6);
}

.eyebrow {
  margin: 0 0 var(--space-3);
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.16em;
  color: var(--brand-600);
}

.hero-card h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(30px, 4.4vw, 48px);
  font-weight: 600;
  line-height: 1.24;
  color: var(--brand-900);
}

.lede {
  max-width: 44em;
  margin: var(--space-4) 0 0;
  color: var(--text-secondary);
  font-size: var(--text-base);
  line-height: 1.8;
}

.hero-status {
  margin-top: var(--space-5);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.health {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-glass);
  background: var(--surface-glass-subtle);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.health .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--border-glass-strong);
}

.health.ok {
  border-color: var(--semantic-success-border);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
}

.health.ok .dot {
  background: var(--semantic-success);
}

.health.bad .dot {
  background: var(--semantic-warning);
}

.quick-nav {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.quick-tag {
  font-family: var(--font-mono);
  font-size: 10px;
  opacity: 0.85;
}

.teach-note {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-4);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.index {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.state {
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: var(--semantic-success-bg);
  color: var(--semantic-success);
  font-size: 11px;
  font-weight: 600;
}

.card-title {
  margin: var(--space-4) 0 0;
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 600;
  color: var(--brand-900);
}

.card-desc {
  margin: var(--space-2) 0 0;
  color: var(--text-secondary);
  font-size: var(--text-xs);
  line-height: 1.75;
}

.next-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: var(--space-3);
}

.next-list li {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: var(--space-3);
  padding-bottom: var(--space-3);
  border-bottom: 1px dashed var(--border-glass);
  color: var(--text-secondary);
  font-size: var(--text-sm);
}

.next-list li:last-child {
  padding-bottom: 0;
  border-bottom: 0;
}

.next-list span {
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
  color: var(--brand-600);
}

@media (max-width: 1024px) {
  .grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .system {
    display: none;
  }

  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
