<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { request } from '@/api/http';
import { useAuthStore } from '@/stores/auth';
import { ROLE_LABELS } from '@/auth/session';

interface HealthData {
  status: string;
  service: string;
  version: string;
  time: string;
}

const auth = useAuthStore();
const router = useRouter();

const health = ref<HealthData | null>(null);
const healthError = ref('');
const healthLoading = ref(true);

const roleLabel = computed(() => (auth.activeRole ? ROLE_LABELS[auth.activeRole] : ''));

const deliverables = [
  {
    index: '01',
    title: '接口契约',
    detail: '46 个 operation、34 个 path；A 域 20 个端点已写全，B/C/D 先占位。',
    state: '已落地',
  },
  {
    index: '02',
    title: '数据模型',
    detail: 'A 域 8 张表：用户、角色、班级、成员、任务、文书、标签配置、分配。',
    state: '已落地',
  },
  {
    index: '03',
    title: '后端骨架',
    detail: 'Spring Boot 3.5 / Java 17；统一响应、错误码、全局异常与健康检查。',
    state: '已落地',
  },
  {
    index: '04',
    title: '前端骨架',
    detail: 'Vue 3 + Vite + Pinia + Router；MSW 模拟登录，按角色进入工作台。',
    state: '已落地',
  },
];

onMounted(async () => {
  try {
    health.value = await request<HealthData>('/health');
  } catch (error: unknown) {
    healthError.value = error instanceof Error ? error.message : '健康检查失败';
  } finally {
    healthLoading.value = false;
  }
});

function logout(): void {
  auth.logout();
  void router.replace({ name: 'login' });
}
</script>

<template>
  <div class="home">
    <header class="topbar">
      <div class="brandline">
        <span class="mark">析</span>
        <div>
          <p class="system">法律论证标注与教学支持系统</p>
          <p class="product">析理台</p>
        </div>
      </div>
      <div class="account">
        <span class="role">{{ roleLabel }}</span>
        <span class="name">{{ auth.user?.displayName }}</span>
        <button type="button" class="logout" @click="logout">退出</button>
      </div>
    </header>

    <main class="content">
      <section class="hero">
        <p class="eyebrow">M0 · 可运行骨架</p>
        <h1>先把地基对齐，<br />再让论证流动。</h1>
        <p class="lede">
          当前仓库已具备契约、数据模型、前后端骨架与模拟登录。下一步在 M1 接入真实认证与任务域闭环。
        </p>
        <div class="health" :class="{ ok: health?.status === 'UP', bad: healthError }">
          <span class="dot" aria-hidden="true"></span>
          <span v-if="healthLoading">正在检查后端健康状态…</span>
          <span v-else-if="health">后端 {{ health.status }} · {{ health.service }} · v{{ health.version }}</span>
          <span v-else>健康检查未通过：{{ healthError }}</span>
        </div>
        <nav v-if="auth.activeRole === 'ADMIN'" class="admin-nav" aria-label="管理端入口">
          <RouterLink to="/admin/tasks">任务管理</RouterLink>
          <RouterLink to="/admin/users">用户管理</RouterLink>
          <RouterLink to="/admin/classes">班级与成员</RouterLink>
        </nav>
      </section>

      <section class="grid" aria-label="M0 交付物">
        <article v-for="item in deliverables" :key="item.index" class="card">
          <div class="card-head">
            <span class="index">{{ item.index }}</span>
            <span class="state">{{ item.state }}</span>
          </div>
          <h2>{{ item.title }}</h2>
          <p>{{ item.detail }}</p>
        </article>
      </section>

      <section class="next">
        <div class="next-head">
          <p class="eyebrow">M1 · 下一里程碑</p>
          <h2>契约冻结与任务域闭环</h2>
        </div>
        <ol class="next-list">
          <li><span>01</span>D 交付真实登录，A 冻结 openapi v1 与错误码表</li>
          <li><span>02</span>UC-01～06：创建任务、导入文书、标签配置、分配、领取</li>
          <li><span>03</span>CI 接入契约校验、后端单测与前端构建</li>
          <li><span>04</span>C 汇总 24 张全量 schema，替换 A 域草稿</li>
        </ol>
      </section>
    </main>
  </div>
</template>

<style scoped>
.home {
  min-height: 100vh;
  background:
    linear-gradient(180deg, rgba(246, 242, 233, 0) 0%, rgba(246, 242, 233, 0.9) 100%),
    repeating-linear-gradient(90deg, transparent 0, transparent 79px, rgba(185, 174, 153, 0.12) 80px);
}

.topbar {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: 26px 28px;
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
}

.mark {
  width: 42px;
  height: 42px;
  display: grid;
  place-items: center;
  border: 1px solid var(--ink);
  font-family: var(--font-serif);
  font-size: 22px;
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
  margin: 2px 0 0;
  font-family: var(--font-serif);
  font-size: 18px;
  letter-spacing: 0.12em;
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

.content {
  max-width: var(--page-max);
  margin: 0 auto;
  padding: clamp(46px, 7vw, 86px) 28px 80px;
}

.hero {
  max-width: 780px;
}

.eyebrow {
  margin: 0 0 14px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.18em;
  color: var(--accent);
}

.hero h1 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(38px, 5.6vw, 68px);
  font-weight: 600;
  line-height: 1.22;
  letter-spacing: 0.02em;
}

.lede {
  max-width: 36em;
  margin: 24px 0 0;
  color: var(--ink-soft);
  font-size: 16px;
  line-height: 1.85;
}

.health {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  margin-top: 28px;
  padding: 8px 13px;
  border: 1px solid var(--rule);
  background: rgba(255, 253, 247, 0.7);
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--ink-muted);
}

.health .dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--rule-strong);
}

.health.ok .dot {
  background: var(--success);
}

.health.bad .dot {
  background: var(--danger);
}

.grid {
  margin-top: 54px;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 1px;
  background: var(--rule);
  border: 1px solid var(--rule);
}

.card {
  padding: 22px 20px 24px;
  background: var(--paper-raised);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.index {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--ink-muted);
}

.state {
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--success);
}

.card h2 {
  margin: 20px 0 0;
  font-family: var(--font-serif);
  font-size: 20px;
  font-weight: 600;
}

.card p {
  margin: 9px 0 0;
  color: var(--ink-soft);
  font-size: 12.5px;
  line-height: 1.75;
}

.next {
  margin-top: 62px;
  display: grid;
  grid-template-columns: minmax(220px, 0.7fr) minmax(0, 1.3fr);
  gap: 38px;
  padding-top: 34px;
  border-top: 1px solid var(--rule);
}

.next-head h2 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 26px;
  font-weight: 600;
}

.next-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 12px;
}

.next-list li {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px dashed var(--rule);
  color: var(--ink-soft);
  font-size: 13.5px;
}

.next-list span {
  font-family: var(--font-mono);
  font-size: 10px;
  color: var(--accent);
}

.admin-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 20px;
}

.admin-nav a {
  padding: 7px 12px;
  border: 1px solid var(--rule);
  background: rgba(255, 253, 247, 0.6);
  color: var(--ink-soft);
  font-size: 12px;
  text-decoration: none;
}

.admin-nav a:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
}

@media (max-width: 960px) {
  .grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .next {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 620px) {
  .topbar {
    align-items: flex-start;
  }

  .system {
    display: none;
  }

  .account {
    flex-wrap: wrap;
    justify-content: flex-end;
  }

  .grid {
    grid-template-columns: 1fr;
  }
}
</style>
