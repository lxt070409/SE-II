<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import AdminShell from './AdminShell.vue';
import { createUser, listUsers, updateUserStatus, type UserVO } from '@/api/admin';
import { Modal, useToast } from '@/components';
import { describeError, formatDateTime, ROLE_CODE_LABELS, USER_STATUS_LABELS, USER_TYPE_LABELS } from './format';

const toast = useToast();
const filters = reactive({ keyword: '', roleCode: '', status: '' });
const users = ref<UserVO[]>([]);
const total = ref(0);
const page = ref(1);
const size = 10;
const loading = ref(false);
const error = ref('');

const createOpen = ref(false);
const creating = ref(false);
const form = reactive({ loginName: '', displayName: '', userType: 'A', roleCodes: [] as string[], initialPassword: '' });
const formError = ref('');

const statusOpen = ref(false);
const statusTarget = ref<UserVO | null>(null);
const statusBusy = ref(false);

const roleOptions: Array<{ code: string; label: string }> = [
  { code: 'ADMIN', label: '管理员' },
  { code: 'ANNOTATOR', label: '标注员' },
  { code: 'ADJUDICATOR', label: '裁定者' },
  { code: 'TEACHER', label: '教师' },
  { code: 'STUDENT', label: '学生' },
];
const userTypeOptions: Array<{ code: string; label: string }> = [
  { code: 'A', label: '管理员' },
  { code: 'N', label: '标注员' },
  { code: 'J', label: '裁定者' },
  { code: 'T', label: '教师' },
  { code: 'S', label: '学生' },
];
const totalPages = () => Math.max(1, Math.ceil(total.value / size));

async function load(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    const data = await listUsers({ ...filters, page: page.value, size });
    users.value = data.items;
    total.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loading.value = false;
  }
}

function search(): void {
  page.value = 1;
  void load();
}

function goPage(next: number): void {
  if (next < 1 || next > totalPages()) return;
  page.value = next;
  void load();
}

function openCreate(): void {
  form.loginName = '';
  form.displayName = '';
  form.userType = 'A';
  form.roleCodes = [];
  form.initialPassword = '';
  formError.value = '';
  createOpen.value = true;
}

function toggleRole(code: string, event: Event): void {
  const checked = (event.target as HTMLInputElement).checked;
  if (checked) {
    if (!form.roleCodes.includes(code)) form.roleCodes.push(code);
  } else {
    form.roleCodes = form.roleCodes.filter((c) => c !== code);
  }
}

async function submitCreate(): Promise<void> {
  if (creating.value) return;
  formError.value = '';
  if (!form.loginName.trim() || !form.displayName.trim()) {
    formError.value = '登录名与显示名必填';
    return;
  }
  if (form.roleCodes.length === 0) {
    formError.value = '至少选择一个角色（可兼多角色）';
    return;
  }
  if (form.initialPassword && (form.initialPassword.length < 8 || form.initialPassword.length > 64)) {
    formError.value = '初始口令可选，填写时长度须为 8～64 位';
    return;
  }
  creating.value = true;
  try {
    const created = await createUser({
      loginName: form.loginName.trim(),
      displayName: form.displayName.trim(),
      userType: form.userType,
      roleCodes: [...form.roleCodes],
      initialPassword: form.initialPassword || undefined,
    });
    toast.success(`用户 ${created.displayName} 已创建；停用请使用列表操作（账号不删除）`);
    createOpen.value = false;
    await load();
  } catch (err: unknown) {
    formError.value = describeError(err);
  } finally {
    creating.value = false;
  }
}

function askToggle(user: UserVO): void {
  statusTarget.value = user;
  statusOpen.value = true;
}

async function confirmToggle(): Promise<void> {
  const target = statusTarget.value;
  if (!target || statusBusy.value) return;
  statusBusy.value = true;
  try {
    const nextStatus = target.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE';
    await updateUserStatus(target.userId, nextStatus);
    toast.success(nextStatus === 'DISABLED' ? '账号已停用（历史数据保留，不删除）' : '账号已恢复启用');
    statusOpen.value = false;
    await load();
  } catch (err: unknown) {
    error.value = describeError(err);
    statusOpen.value = false;
  } finally {
    statusBusy.value = false;
  }
}

onMounted(load);
</script>

<template>
  <AdminShell title="用户管理" subtitle="UC-05 · 五类角色可兼任、不泛化；账号停用不删除；班级归属不等于任务指派">
    <template #actions>
      <button type="button" class="adm-btn adm-btn--primary" @click="openCreate">新建用户</button>
    </template>

    <p v-if="error" class="adm-error" role="alert">{{ error }}</p>

    <section class="adm-card">
      <form class="adm-toolbar" @submit.prevent="search">
        <label class="adm-field"><span>关键字</span><input v-model="filters.keyword" placeholder="登录名 / 显示名" /></label>
        <label class="adm-field">
          <span>角色</span>
          <select v-model="filters.roleCode">
            <option value="">全部角色</option>
            <option v-for="r in roleOptions" :key="r.code" :value="r.code">{{ r.label }}（{{ r.code }}）</option>
          </select>
        </label>
        <label class="adm-field">
          <span>状态</span>
          <select v-model="filters.status">
            <option value="">全部状态</option>
            <option value="ACTIVE">启用</option>
            <option value="DISABLED">停用</option>
            <option value="LOCKED">锁定</option>
          </select>
        </label>
        <button type="submit" class="adm-btn adm-btn--primary">查询</button>
      </form>

      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr><th>ID</th><th>登录名</th><th>显示名</th><th>类型</th><th>角色</th><th>状态</th><th>最近登录</th><th>创建时间</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="u in users" :key="u.userId">
              <td>{{ u.userId }}</td>
              <td>{{ u.loginName }}</td>
              <td>{{ u.displayName }}</td>
              <td>{{ USER_TYPE_LABELS[u.userType] ?? u.userType }}</td>
              <td>
                <span v-for="code in u.roles" :key="code" class="adm-badge role-badge">{{ ROLE_CODE_LABELS[code] ?? code }}</span>
              </td>
              <td>
                <span class="adm-badge" :class="u.status === 'ACTIVE' ? 'adm-badge--ok' : u.status === 'DISABLED' ? 'adm-badge--muted' : 'adm-badge--danger'">
                  {{ USER_STATUS_LABELS[u.status] ?? u.status }}
                </span>
              </td>
              <td>{{ formatDateTime(u.lastLoginAt) }}</td>
              <td>{{ formatDateTime(u.createdAt) }}</td>
              <td>
                <button
                  v-if="u.status === 'ACTIVE'"
                  type="button"
                  class="adm-btn adm-btn--danger"
                  @click="askToggle(u)"
                >停用</button>
                <button v-else-if="u.status === 'DISABLED'" type="button" class="adm-btn" @click="askToggle(u)">恢复启用</button>
                <span v-else class="adm-muted">锁定（由认证域处理）</span>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loading && users.length === 0" class="adm-empty">没有符合条件的用户。</div>
        <div v-if="loading" class="adm-empty">加载中…</div>
      </div>
      <div class="adm-pager">
        <button type="button" class="adm-btn" :disabled="page <= 1" @click="goPage(page - 1)">上一页</button>
        <span class="adm-muted">第 {{ page }} / {{ totalPages() }} 页，共 {{ total }} 条</span>
        <button type="button" class="adm-btn" :disabled="page >= totalPages()" @click="goPage(page + 1)">下一页</button>
      </div>
    </section>

    <Modal
      v-model="createOpen"
      title="新建用户"
      description="五类角色可多选兼任；账号只停用不删除。"
      confirm-text="创建用户"
      :loading="creating"
      @confirm="submitCreate"
    >
      <form class="adm-stack" @submit.prevent="submitCreate">
        <p v-if="formError" class="adm-error" role="alert">{{ formError }}</p>
        <div class="adm-grid-2">
          <label class="adm-field"><span>登录名 *（3～64 位）</span><input v-model="form.loginName" maxlength="64" autocomplete="off" /></label>
          <label class="adm-field"><span>显示名 *</span><input v-model="form.displayName" maxlength="64" /></label>
          <label class="adm-field">
            <span>用户类型</span>
            <select v-model="form.userType">
              <option v-for="t in userTypeOptions" :key="t.code" :value="t.code">{{ t.label }}（{{ t.code }}）</option>
            </select>
          </label>
          <label class="adm-field"><span>初始口令（可选，8～64 位；凭证落库由认证域接入）</span><input v-model="form.initialPassword" type="password" maxlength="64" autocomplete="new-password" /></label>
        </div>
        <fieldset class="role-fieldset">
          <legend>角色 *（可兼多角色）</legend>
          <label v-for="r in roleOptions" :key="r.code" class="check-item">
            <input
              type="checkbox"
              :checked="form.roleCodes.includes(r.code)"
              @change="toggleRole(r.code, $event)"
            />
            <span>{{ r.label }}（{{ r.code }}）</span>
          </label>
        </fieldset>
      </form>
    </Modal>

    <Modal
      v-model="statusOpen"
      :title="statusTarget && statusTarget.status === 'ACTIVE' ? '确认停用该账号？' : '确认恢复启用该账号？'"
      :description="statusTarget ? `账号：${statusTarget.displayName}（${statusTarget.loginName}）。停用不会删除账号与历史数据，仅使其无法登录/被新分配。` : ''"
      :tone="statusTarget && statusTarget.status === 'ACTIVE' ? 'danger' : 'default'"
      :confirm-text="statusTarget && statusTarget.status === 'ACTIVE' ? '停用' : '恢复启用'"
      :loading="statusBusy"
      @confirm="confirmToggle"
    />
  </AdminShell>
</template>

<style scoped>
.role-badge { margin: 2px 4px 2px 0; }
.role-fieldset { border: 1px solid var(--border-subtle); border-radius: var(--radius-sm); padding: var(--space-3); display: flex; flex-wrap: wrap; gap: var(--space-3); }
.role-fieldset legend { padding: 0 6px; font-size: var(--text-xs); color: var(--text-secondary); }
.check-item { display: inline-flex; align-items: center; gap: 6px; font-size: var(--text-sm); }
</style>
