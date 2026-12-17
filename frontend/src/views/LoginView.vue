<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ApiError } from '@/api/http';
import { getErrorMessage } from '@/api/errorMessages';
import { GlassCard, useToast } from '@/components';
import { useAuthStore } from '@/stores/auth';

interface DemoAccount {
  label: string;
  loginName: string;
  password: string;
}

const auth = useAuthStore();
const route = useRoute();
const router = useRouter();
const toast = useToast();

const showDemo = import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false';
const loginName = ref(showDemo ? 'admin' : '');
const password = ref(showDemo ? 'admin123' : '');
const loading = ref(false);
const errorMessage = ref('');

const demoAccounts: DemoAccount[] = showDemo ? [
  { label: '管理员', loginName: 'admin', password: 'admin123' },
  { label: '标注员甲', loginName: 'annotator', password: 'annotator123' },
  { label: '标注员乙', loginName: 'annotator2', password: 'annotator2pass' },
  { label: '裁定者', loginName: 'adjudicator', password: 'adjudicator123' },
  { label: '教师', loginName: 'teacher', password: 'teacher123' },
  { label: '学生', loginName: 'student', password: 'student123' },
] : [];

const redirectTarget = computed(() => {
  const target = route.query.redirect;
  return typeof target === 'string' && target.startsWith('/') ? target : '/';
});

function fill(account: DemoAccount): void {
  loginName.value = account.loginName;
  password.value = account.password;
  errorMessage.value = '';
}

async function onSubmit(): Promise<void> {
  if (loading.value) {
    return;
  }
  errorMessage.value = '';
  loading.value = true;
  try {
    await auth.login(loginName.value.trim(), password.value);
    toast.success(`欢迎进入析理台，${auth.user?.displayName ?? ''}`);
    await router.replace(redirectTarget.value);
  } catch (error: unknown) {
    if (error instanceof ApiError) {
      errorMessage.value =
        (error.code === 1004 || error.code === 1005) && error.message
          ? error.message
          : getErrorMessage(error.code, error.message);
    } else {
      errorMessage.value = '网络异常，请稍后重试';
    }
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <main class="login-page">
    <section class="brand" aria-labelledby="brand-title">
      <div class="brand-badge">JUDICIAL ARGUMENTATION WORKBENCH</div>
      <p class="brand-kicker">法律论证标注与教学支持系统</p>
      <h1 id="brand-title" class="brand-title">析理台</h1>
      <p class="brand-lede">
        将裁判文书说理部分拆解为可验证的命题与论证关系，让多人标注、冲突裁定与课堂教学建立在同一套规范事实之上。
      </p>

      <ul class="brand-points">
        <li><span>01</span>统一切分与引号保护，完整保留每位标注员的版本历史</li>
        <li><span>02</span>命题与关系两轮并排裁定，不可变冻结快照驱动导出与统计</li>
        <li><span>03</span>定稿样例只读复用到教学练习，科研与教学数据严格隔离</li>
      </ul>

      <p class="brand-foot">SE-II · 2026 秋 · 法院·天青浅蓝玻璃视觉规范</p>
    </section>

    <section class="panel-wrap" aria-labelledby="login-title">
      <GlassCard variant="elevated" padding="lg" class="panel-card">
        <div class="panel-head">
          <p class="panel-kicker">账户登录</p>
          <h2 id="login-title">进入析理台</h2>
          <p>使用系统分配账号登录，多角色账号登录后可按任务范围切换激活角色。</p>
        </div>

        <form class="form" @submit.prevent="onSubmit">
          <label class="field">
            <span>登录名</span>
            <input
              v-model="loginName"
              name="loginName"
              autocomplete="username"
              placeholder="例如 annotator"
              required
            />
          </label>

          <label class="field">
            <span>口令</span>
            <input
              v-model="password"
              name="password"
              type="password"
              autocomplete="current-password"
              placeholder="请输入口令"
              minlength="8"
              required
            />
          </label>

          <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

          <button class="xl-btn xl-btn--primary submit" type="submit" :disabled="loading">
            {{ loading ? '正在验证登录…' : '登录系统' }}
          </button>
        </form>

        <div v-if="showDemo" class="demo">
          <p class="demo-title">本地演示账号（点击自动填充）</p>
          <div class="demo-list">
            <button
              v-for="account in demoAccounts"
              :key="account.loginName"
              type="button"
              class="demo-chip"
              :class="{ 'demo-chip--active': loginName === account.loginName }"
              @click="fill(account)"
            >
              {{ account.label }}
            </button>
          </div>
        </div>

        <p class="panel-foot">
          登录失败不区分“账号不存在”与“口令错误”；连续失败将触发账号锁定保护。
        </p>
      </GlassCard>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(420px, 0.92fr);
}

.brand {
  position: relative;
  overflow: hidden;
  padding: clamp(40px, 7vw, 88px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  background:
    radial-gradient(circle at 18% 16%, var(--brand-glow), transparent 42%),
    linear-gradient(150deg, var(--brand-950) 0%, var(--brand-900) 54%, var(--brand-800) 100%);
  color: var(--text-inverse);
}

.brand::after {
  content: "";
  position: absolute;
  right: -130px;
  bottom: -150px;
  width: 440px;
  height: 440px;
  border: 1px solid var(--brand-ring-line);
  border-radius: 50%;
  box-shadow:
    0 0 0 44px var(--brand-ring-halo-1),
    0 0 0 92px var(--brand-ring-halo-2);
  pointer-events: none;
}

.brand-badge {
  align-self: flex-start;
  margin-bottom: var(--space-4);
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--brand-badge-border);
  background: var(--brand-badge-bg);
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  color: var(--brand-200);
}

.brand-kicker {
  margin: 0 0 12px;
  font-size: var(--text-sm);
  letter-spacing: 0.14em;
  color: var(--text-inverse-muted);
}

.brand-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(54px, 7.5vw, 96px);
  font-weight: 600;
  letter-spacing: 0.08em;
  line-height: 1.05;
}

.brand-lede {
  max-width: 31em;
  margin: 24px 0 0;
  font-size: clamp(15px, 1.4vw, 18px);
  line-height: 1.85;
  color: var(--text-inverse-muted);
}

.brand-points {
  margin: 36px 0 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 14px;
  max-width: 35em;
}

.brand-points li {
  display: grid;
  grid-template-columns: 30px 1fr;
  gap: 10px;
  font-size: var(--text-sm);
  line-height: 1.7;
  color: var(--text-inverse-muted);
}

.brand-points span {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--brand-400);
  padding-top: 3px;
}

.brand-foot {
  margin: 42px 0 0;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.1em;
  color: var(--text-inverse-subtle);
}

.panel-wrap {
  padding: clamp(28px, 5vw, 64px);
  display: grid;
  place-items: center;
}

.panel-card {
  width: min(100%, 460px);
}

.panel-kicker {
  margin: 0 0 8px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.18em;
  color: var(--brand-600);
}

.panel-head h2 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 30px;
  font-weight: 600;
  color: var(--brand-900);
}

.panel-head > p:last-child {
  margin: 10px 0 0;
  color: var(--text-secondary);
  font-size: var(--text-sm);
}

.form {
  margin-top: var(--space-6);
  display: grid;
  gap: var(--space-4);
}

.field {
  display: grid;
  gap: 6px;
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--text-secondary);
}

.field input {
  width: 100%;
  padding: 11px 13px;
  border: 1px solid var(--border-glass-strong);
  border-radius: var(--radius-md);
  background: var(--surface-solid);
  color: var(--text-primary);
  font-size: var(--text-base);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.field input:focus {
  border-color: var(--brand-500);
  box-shadow: var(--shadow-focus);
  outline: none;
}

.error {
  margin: 0;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--semantic-danger-border);
  background: var(--semantic-danger-bg);
  color: var(--semantic-danger);
  font-size: var(--text-xs);
}

.submit {
  width: 100%;
  padding: 12px 16px;
  font-size: var(--text-base);
  font-weight: 600;
}

.demo {
  margin-top: var(--space-6);
  padding-top: var(--space-4);
  border-top: 1px dashed var(--border-glass);
}

.demo-title {
  margin: 0 0 10px;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.demo-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.demo-chip {
  border: 1px solid var(--border-glass-strong);
  border-radius: var(--radius-pill);
  padding: 5px 12px;
  background: var(--surface-glass-subtle);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  cursor: pointer;
  transition:
    background var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.demo-chip:hover,
.demo-chip--active {
  border-color: var(--brand-500);
  background: var(--brand-100);
  color: var(--brand-700);
  font-weight: 600;
}

.panel-foot {
  margin: var(--space-5) 0 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

@media (max-width: 900px) {
  .login-page {
    grid-template-columns: 1fr;
  }

  .brand {
    padding: 36px 24px 32px;
  }

  .brand-title {
    font-size: 56px;
  }

  .brand-points {
    display: none;
  }
}
</style>
