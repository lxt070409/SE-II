<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import AdminShell from './AdminShell.vue';
import {
  addClassMembers,
  createClass,
  listClassMembers,
  listClasses,
  listUsers,
  updateClassMemberStatus,
  type ClassMemberVO,
  type ClassVO,
  type UserVO,
} from '@/api/admin';
import { Modal, useToast } from '@/components';
import { describeError, formatDateTime } from './format';

const toast = useToast();
const keyword = ref('');
const teacherFilter = ref<number | ''>('');
const classes = ref<ClassVO[]>([]);
const total = ref(0);
const page = ref(1);
const size = 10;
const loading = ref(false);
const error = ref('');

const teachers = ref<UserVO[]>([]);
const students = ref<UserVO[]>([]);

const createOpen = ref(false);
const creating = ref(false);
const createError = ref('');
const form = reactive({ className: '', teacherId: 0, term: '', description: '' });

const selectedClass = ref<ClassVO | null>(null);
const members = ref<ClassMemberVO[]>([]);
const memberTotal = ref(0);
const memberPage = ref(1);
const memberSize = 10;
const includeLeft = ref(false);
const membersLoading = ref(false);

const addOpen = ref(false);
const adding = ref(false);
const addError = ref('');
const addSelection = ref<number[]>([]);
const busyStudentId = ref<number | null>(null);

function totalPages(): number {
  return Math.max(1, Math.ceil(total.value / size));
}

function memberTotalPages(): number {
  return Math.max(1, Math.ceil(memberTotal.value / memberSize));
}

async function loadClasses(): Promise<void> {
  loading.value = true;
  error.value = '';
  try {
    const data = await listClasses({
      keyword: keyword.value.trim() || undefined,
      teacherId: teacherFilter.value === '' ? undefined : teacherFilter.value,
      page: page.value,
      size,
    });
    classes.value = data.items;
    total.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    loading.value = false;
  }
}

function search(): void {
  page.value = 1;
  void loadClasses();
}

function goPage(next: number): void {
  if (next < 1 || next > totalPages()) return;
  page.value = next;
  void loadClasses();
}

async function loadMembers(): Promise<void> {
  const cls = selectedClass.value;
  if (!cls) return;
  membersLoading.value = true;
  try {
    const data = await listClassMembers(cls.classId, {
      includeLeft: includeLeft.value,
      page: memberPage.value,
      size: memberSize,
    });
    members.value = data.items;
    memberTotal.value = data.total;
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    membersLoading.value = false;
  }
}

async function selectClass(cls: ClassVO): Promise<void> {
  selectedClass.value = cls;
  memberPage.value = 1;
  includeLeft.value = false;
  await loadMembers();
}

function goMemberPage(next: number): void {
  if (next < 1 || next > memberTotalPages()) return;
  memberPage.value = next;
  void loadMembers();
}

function openCreate(): void {
  form.className = '';
  form.teacherId = teachers.value.length > 0 ? teachers.value[0].userId : 0;
  form.term = '';
  form.description = '';
  createError.value = '';
  createOpen.value = true;
}

async function submitCreate(): Promise<void> {
  if (creating.value) return;
  createError.value = '';
  if (!form.className.trim()) {
    createError.value = '班级名称必填';
    return;
  }
  if (!form.teacherId) {
    createError.value = '请选择负责教师（须具有 TEACHER 角色且处于启用状态）';
    return;
  }
  creating.value = true;
  try {
    const created = await createClass({
      className: form.className.trim(),
      teacherId: form.teacherId,
      term: form.term.trim() || undefined,
      description: form.description.trim() || undefined,
    });
    toast.success(`班级「${created.className}」已创建`);
    createOpen.value = false;
    await loadClasses();
  } catch (err: unknown) {
    createError.value = describeError(err);
  } finally {
    creating.value = false;
  }
}

function openAdd(): void {
  addSelection.value = [];
  addError.value = '';
  addOpen.value = true;
}

function toggleStudent(userId: number, event: Event): void {
  const checked = (event.target as HTMLInputElement).checked;
  if (checked) {
    if (!addSelection.value.includes(userId)) addSelection.value.push(userId);
  } else {
    addSelection.value = addSelection.value.filter((id) => id !== userId);
  }
}

async function submitAdd(): Promise<void> {
  const cls = selectedClass.value;
  if (!cls || adding.value) return;
  if (addSelection.value.length === 0) {
    addError.value = '至少选择一名学生';
    return;
  }
  adding.value = true;
  addError.value = '';
  try {
    await addClassMembers(cls.classId, [...addSelection.value]);
    toast.success('学生已加入班级（此前退出的成员将恢复在班状态）');
    addOpen.value = false;
    memberPage.value = 1;
    await Promise.all([loadMembers(), loadClasses()]);
  } catch (err: unknown) {
    addError.value = describeError(err);
  } finally {
    adding.value = false;
  }
}

async function toggleMemberStatus(member: ClassMemberVO): Promise<void> {
  const cls = selectedClass.value;
  if (!cls || busyStudentId.value !== null) return;
  busyStudentId.value = member.studentId;
  error.value = '';
  try {
    const next = member.status === 'ACTIVE' ? 'LEFT' : 'ACTIVE';
    await updateClassMemberStatus(cls.classId, member.studentId, next);
    toast.success(next === 'LEFT' ? '已标记为退出班级（保留成员记录与历史作答）' : '已恢复在班状态');
    await Promise.all([loadMembers(), loadClasses()]);
  } catch (err: unknown) {
    error.value = describeError(err);
  } finally {
    busyStudentId.value = null;
  }
}

onMounted(async () => {
  try {
    const [t, s] = await Promise.all([
      listUsers({ roleCode: 'TEACHER', status: 'ACTIVE', page: 1, size: 100 }),
      listUsers({ roleCode: 'STUDENT', status: 'ACTIVE', page: 1, size: 100 }),
    ]);
    teachers.value = t.items;
    students.value = s.items;
  } catch (err: unknown) {
    error.value = describeError(err);
  }
  await loadClasses();
});
</script>

<template>
  <AdminShell title="班级与成员" subtitle="UC-05 · 班级归属只用于教学组织，不构成正式任务指派">
    <template #actions>
      <button type="button" class="adm-btn adm-btn--primary" @click="openCreate">新建班级</button>
    </template>

    <p v-if="error" class="adm-error" role="alert">{{ error }}</p>

    <section class="adm-card">
      <form class="adm-toolbar" @submit.prevent="search">
        <label class="adm-field"><span>关键字</span><input v-model="keyword" placeholder="班级名称 / 学期" /></label>
        <label class="adm-field">
          <span>负责教师</span>
          <select v-model="teacherFilter">
            <option value="">全部教师</option>
            <option v-for="t in teachers" :key="t.userId" :value="t.userId">{{ t.displayName }}（{{ t.loginName }}）</option>
          </select>
        </label>
        <button type="submit" class="adm-btn adm-btn--primary">查询</button>
      </form>

      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr><th>ID</th><th>班级名称</th><th>负责教师</th><th>学期</th><th>说明</th><th>在班人数</th><th>创建时间</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="c in classes" :key="c.classId" :class="{ 'row-active': selectedClass?.classId === c.classId }">
              <td>{{ c.classId }}</td>
              <td>{{ c.className }}</td>
              <td>{{ c.teacherName ?? '—' }}</td>
              <td>{{ c.term || '—' }}</td>
              <td>{{ c.description || '—' }}</td>
              <td>{{ c.memberCount }}</td>
              <td>{{ formatDateTime(c.createdAt) }}</td>
              <td><button type="button" class="adm-btn" @click="selectClass(c)">管理成员</button></td>
            </tr>
          </tbody>
        </table>
        <div v-if="!loading && classes.length === 0" class="adm-empty">还没有班级。</div>
        <div v-if="loading" class="adm-empty">加载中…</div>
      </div>
      <div class="adm-pager">
        <button type="button" class="adm-btn" :disabled="page <= 1" @click="goPage(page - 1)">上一页</button>
        <span class="adm-muted">第 {{ page }} / {{ totalPages() }} 页，共 {{ total }} 个班级</span>
        <button type="button" class="adm-btn" :disabled="page >= totalPages()" @click="goPage(page + 1)">下一页</button>
      </div>
    </section>

    <section v-if="selectedClass" class="adm-card">
      <div class="adm-card-head">
        <h2 class="adm-card-title">成员管理 · {{ selectedClass.className }}</h2>
        <div class="adm-inline">
          <label class="check-item">
            <input v-model="includeLeft" type="checkbox" @change="memberPage = 1; loadMembers()" />
            <span>显示已退出成员</span>
          </label>
          <button type="button" class="adm-btn adm-btn--primary" @click="openAdd">添加学生</button>
        </div>
      </div>
      <div class="adm-table-wrap">
        <table class="adm-table">
          <thead>
            <tr><th>学生 ID</th><th>姓名</th><th>状态</th><th>加入时间</th><th>退出时间</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="m in members" :key="m.memberId">
              <td>{{ m.studentId }}</td>
              <td>{{ m.displayName }}</td>
              <td>
                <span class="adm-badge" :class="m.status === 'ACTIVE' ? 'adm-badge--ok' : 'adm-badge--muted'">
                  {{ m.status === 'ACTIVE' ? '在班' : '已退出' }}
                </span>
              </td>
              <td>{{ formatDateTime(m.joinedAt) }}</td>
              <td>{{ formatDateTime(m.leftAt) }}</td>
              <td>
                <button
                  type="button"
                  class="adm-btn"
                  :disabled="busyStudentId === m.studentId"
                  @click="toggleMemberStatus(m)"
                >
                  {{ m.status === 'ACTIVE' ? '标记退出' : '恢复在班' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!membersLoading && members.length === 0" class="adm-empty">该班级暂无成员。</div>
        <div v-if="membersLoading" class="adm-empty">加载成员…</div>
      </div>
      <div class="adm-pager">
        <button type="button" class="adm-btn" :disabled="memberPage <= 1" @click="goMemberPage(memberPage - 1)">上一页</button>
        <span class="adm-muted">第 {{ memberPage }} / {{ memberTotalPages() }} 页，共 {{ memberTotal }} 人</span>
        <button type="button" class="adm-btn" :disabled="memberPage >= memberTotalPages()" @click="goMemberPage(memberPage + 1)">下一页</button>
      </div>
    </section>

    <Modal
      v-model="createOpen"
      title="新建班级"
      description="负责教师必须具有 TEACHER 角色且处于启用状态。"
      confirm-text="创建班级"
      :loading="creating"
      @confirm="submitCreate"
    >
      <form class="adm-stack" @submit.prevent="submitCreate">
        <p v-if="createError" class="adm-error" role="alert">{{ createError }}</p>
        <div class="adm-grid-2">
          <label class="adm-field"><span>班级名称 *</span><input v-model="form.className" maxlength="100" /></label>
          <label class="adm-field">
            <span>负责教师 *</span>
            <select v-model.number="form.teacherId">
              <option :value="0">请选择教师</option>
              <option v-for="t in teachers" :key="t.userId" :value="t.userId">{{ t.displayName }}（{{ t.loginName }}）</option>
            </select>
          </label>
          <label class="adm-field"><span>学期</span><input v-model="form.term" maxlength="32" placeholder="如 2026-2027-1" /></label>
        </div>
        <label class="adm-field"><span>说明</span><textarea v-model="form.description" maxlength="500" /></label>
      </form>
    </Modal>

    <Modal
      v-model="addOpen"
      :title="`添加学生${selectedClass ? ' · ' + selectedClass.className : ''}`"
      description="仅可选择启用中的 STUDENT 角色用户；重复添加将恢复在班状态。"
      confirm-text="加入班级"
      :loading="adding"
      @confirm="submitAdd"
    >
      <p v-if="addError" class="adm-error" role="alert">{{ addError }}</p>
      <div class="student-list">
        <label v-for="s in students" :key="s.userId" class="student-item">
          <input type="checkbox" :checked="addSelection.includes(s.userId)" @change="toggleStudent(s.userId, $event)" />
          <span>{{ s.displayName }}（{{ s.loginName }}）</span>
        </label>
        <p v-if="students.length === 0" class="adm-muted">没有启用中的学生账号，请先在用户管理中创建。</p>
      </div>
    </Modal>
  </AdminShell>
</template>

<style scoped>
.row-active { background: var(--brand-50); }
.check-item { display: inline-flex; align-items: center; gap: 6px; font-size: var(--text-sm); }
.student-list { display: grid; gap: 6px; max-height: 320px; overflow: auto; }
.student-item { display: flex; align-items: center; gap: 8px; font-size: var(--text-sm); }
</style>
