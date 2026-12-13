<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ApiError } from '@/api/http';
import { useAuthStore } from '@/stores/auth';

interface DemoAccount {
  label: string;
  loginName: string;
  password: string;
}

const auth = useAuthStore();
const route = useRoute();
const router = useRouter();

const loginName = ref('admin');
const password = ref('admin123');
const loading = ref(false);
const errorMessage = ref('');

const demoAccounts: DemoAccount[] = [
  { label: '管理员', loginName: 'admin', password: 'admin123' },
  { label: '标注员', loginName: 'annotator', password: 'anno123' },
  { label: '裁定者', loginName: 'adjudicator', password: 'adj123' },
  { label: '教师', loginName: 'teacher', password: 'teacher123' },
  { label: '学生', loginName: 'student', password: 'student123' },
];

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
    await router.replace(redirectTarget.value);
  } catch (error: unknown) {
    if (error instanceof ApiError) {
      errorMessage.value = error.message;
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
      <p class="brand-kicker">法律论证标注与教学支持系统</p>
      <h1 id="brand-title" class="brand-title">析理台</h1>
      <p class="brand-lede">
        把一份裁判文书拆成可论证的命题与关系，让标注、裁定与教学在同一套事实之上发生。
      </p>

      <ul class="brand-points">
        <li><span>01</span>统一切分与命题标注，保留每一次个人版本</li>
        <li><span>02</span>并排比对、人工裁定、冻结定稿，形成可追溯成果</li>
        <li><span>03</span>定稿样例只读复制到课堂，练习数据与科研数据隔离</li>
      </ul>

      <p class="brand-foot">SE-II · 2026 秋 · M0 开发骨架</p>
    </section>

    <section class="panel" aria-labelledby="login-title">
      <div class="panel-head">
        <p class="panel-kicker">账户登录</p>
        <h2 id="login-title">进入工作台</h2>
        <p>使用分配给你的账号登录。多角色账号登录后按本次任务选择角色。</p>
      </div>

      <form class="form" @submit.prevent="onSubmit">
        <label class="field">
          <span>登录名</span>
          <input
            v-model="loginName"
            name="loginName"
            autocomplete="username"
            placeholder="例如 admin"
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
            required
          />
        </label>

        <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

        <button class="submit" type="submit" :disabled="loading">
          {{ loading ? '正在登录…' : '登录' }}
        </button>
      </form>

      <div class="demo">
        <p class="demo-title">M0 演示账号（MSW 模拟）</p>
        <div class="demo-list">
          <button
            v-for="account in demoAccounts"
            :key="account.loginName"
            type="button"
            class="demo-chip"
            @click="fill(account)"
          >
            {{ account.label }}
          </button>
        </div>
      </div>

      <p class="panel-foot">
        登录失败不区分“账号不存在”与“口令错误”；连续失败将锁定账号。
      </p>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.05fr) minmax(420px, 0.95fr);
  background: var(--paper);
}

.brand {
  position: relative;
  overflow: hidden;
  padding: clamp(40px, 7vw, 88px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  background:
    radial-gradient(circle at 18% 18%, rgba(139, 58, 47, 0.28), transparent 34%),
    linear-gradient(145deg, #1c292d 0%, #24363a 58%, #1b2629 100%);
  color: #f4efe3;
}

.brand::after {
  content: "";
  position: absolute;
  right: -120px;
  bottom: -160px;
  width: 460px;
  height: 460px;
  border: 1px solid rgba(244, 239, 227, 0.18);
  border-radius: 50%;
  box-shadow: 0 0 0 46px rgba(244, 239, 227, 0.035), 0 0 0 92px rgba(244, 239, 227, 0.025);
}

.brand-kicker {
  margin: 0 0 26px;
  font-family: var(--font-mono);
  font-size: 12px;
  letter-spacing: 0.22em;
  color: #c9bda8;
}

.brand-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(58px, 8vw, 104px);
  font-weight: 600;
  letter-spacing: 0.08em;
  line-height: 1;
}

.brand-lede {
  max-width: 30em;
  margin: 28px 0 0;
  font-family: var(--font-serif);
  font-size: clamp(17px, 1.6vw, 21px);
  line-height: 1.8;
  color: #e4dccd;
}

.brand-points {
  margin: 40px 0 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 14px;
  max-width: 34em;
}

.brand-points li {
  display: grid;
  grid-template-columns: 30px 1fr;
  gap: 12px;
  font-size: 13.5px;
  line-height: 1.7;
  color: #cfc6b6;
}

.brand-points span {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #a9796c;
}

.brand-foot {
  margin: 44px 0 0;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: #8d9a98;
}

.panel {
  padding: clamp(36px, 5vw, 72px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  background: var(--paper-raised);
  border-left: 1px solid var(--rule);
}

.panel-head {
  max-width: 420px;
}

.panel-kicker {
  margin: 0 0 10px;
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.2em;
  color: var(--accent);
}

.panel h2 {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 32px;
  font-weight: 600;
}

.panel-head > p:last-child {
  margin: 12px 0 0;
  color: var(--ink-soft);
  font-size: 14px;
}

.form {
  max-width: 420px;
  margin-top: 34px;
  display: grid;
  gap: 18px;
}

.field {
  display: grid;
  gap: 7px;
  font-size: 13px;
  color: var(--ink-soft);
}

.field input {
  width: 100%;
  padding: 12px 14px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius-sm);
  background: #fff;
  color: var(--ink);
  transition: border-color 150ms ease, box-shadow 150ms ease;
}

.field input:focus {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
  outline: none;
}

.error {
  margin: 0;
  padding: 10px 12px;
  border-left: 3px solid var(--danger);
  background: #f8e9e6;
  color: #7f2a23;
  font-size: 13px;
}

.submit {
  appearance: none;
  border: 0;
  border-radius: var(--radius-sm);
  padding: 13px 16px;
  background: var(--accent);
  color: #fff8ef;
  font-weight: 600;
  letter-spacing: 0.04em;
  cursor: pointer;
  transition: background 150ms ease, transform 150ms ease;
}

.submit:hover:not(:disabled) {
  background: var(--accent-ink);
}

.submit:disabled {
  cursor: wait;
  opacity: 0.7;
}

.demo {
  max-width: 420px;
  margin-top: 34px;
  padding-top: 22px;
  border-top: 1px dashed var(--rule);
}

.demo-title {
  margin: 0 0 10px;
  font-size: 12px;
  color: var(--ink-muted);
}

.demo-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.demo-chip {
  border: 1px solid var(--rule);
  border-radius: 999px;
  padding: 5px 12px;
  background: transparent;
  color: var(--ink-soft);
  font-size: 12px;
  cursor: pointer;
}

.demo-chip:hover {
  border-color: var(--accent);
  color: var(--accent-ink);
  background: var(--accent-soft);
}

.panel-foot {
  max-width: 420px;
  margin: 26px 0 0;
  font-size: 12px;
  color: var(--ink-muted);
}

@media (max-width: 900px) {
  .login-page {
    grid-template-columns: 1fr;
  }

  .brand {
    padding: 44px 28px 36px;
  }

  .brand-title {
    font-size: 64px;
  }

  .brand-points {
    display: none;
  }

  .panel {
    border-left: 0;
    border-top: 1px solid var(--rule);
    padding: 36px 28px 48px;
  }
}
</style>
