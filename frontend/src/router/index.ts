import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router';
import { useAuthStore } from '@/stores/auth';
import type { Role } from '@/auth/session';

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { public: true, title: '登录 · 析理台' },
  },
  {
    path: '/',
    name: 'home',
    component: () => import('@/views/HomeView.vue'),
    meta: { title: '工作台首页 · 析理台' },
  },
  {
    path: '/admin/tasks',
    name: 'admin-tasks',
    component: () => import('@/views/admin/TaskListView.vue'),
    meta: { title: '任务管理', roles: ['ADMIN'] },
  },
  {
    path: '/admin/tasks/new',
    name: 'admin-task-new',
    component: () => import('@/views/admin/TaskWizardView.vue'),
    meta: { title: '新建任务', roles: ['ADMIN'] },
  },
  {
    path: '/admin/tasks/:taskId',
    name: 'admin-task-detail',
    component: () => import('@/views/admin/TaskDetailView.vue'),
    meta: { title: '任务详情', roles: ['ADMIN'] },
  },
  {
    path: '/admin/users',
    name: 'admin-users',
    component: () => import('@/views/admin/UserAdminView.vue'),
    meta: { title: '用户管理', roles: ['ADMIN'] },
  },
  {
    path: '/admin/classes',
    name: 'admin-classes',
    component: () => import('@/views/admin/ClassAdminView.vue'),
    meta: { title: '班级与成员', roles: ['ADMIN'] },
  },
  {
    path: '/admin/exports',
    name: 'admin-exports',
    component: () => import('@/views/admin/ExportCenterView.vue'),
    meta: { title: '导出中心', roles: ['ADMIN'] },
  },
  {
    path: '/admin/statistics',
    name: 'admin-statistics',
    component: () => import('@/views/admin/QualityStatsView.vue'),
    meta: { title: '质量统计', roles: ['ADMIN'] },
  },
  {
    path: '/my-tasks',
    name: 'my-tasks',
    component: () => import('@/views/MyTasksView.vue'),
    meta: { title: '我的任务', roles: ['ADMIN', 'ANNOTATOR'] },
  },
  {
    path: '/workbench',
    name: 'workbench',
    component: () => import('@/views/workbench/WorkbenchView.vue'),
    meta: { title: '标注工作台', roles: ['ANNOTATOR'] },
  },
  {
    path: '/workbench/documents/:docId',
    name: 'workbench-document',
    component: () => import('@/views/workbench/WorkbenchView.vue'),
    meta: { title: '文书标注工作台', roles: ['ANNOTATOR'] },
  },
  {
    path: '/adjudication',
    name: 'adjudication',
    component: () => import('@/views/adjudication/AdjudicationQueueView.vue'),
    meta: { title: '待裁定清单', roles: ['ADJUDICATOR'] },
  },
  {
    path: '/adjudication/:docId',
    name: 'adjudication-document',
    component: () => import('@/views/adjudication/AdjudicationView.vue'),
    meta: { title: '文书冲突裁定', roles: ['ADJUDICATOR'] },
  },
  {
    path: '/adjudication/:docId/export',
    name: 'adjudication-document-export',
    component: () => import('@/views/adjudication/DocumentExportView.vue'),
    meta: { title: '单文书定稿导出', roles: ['ADJUDICATOR'] },
  },
  {
    path: '/adjudication/statistics',
    name: 'adjudication-statistics',
    component: () => import('@/views/adjudication/AdjudicationStatsView.vue'),
    meta: { title: '本人裁定质量统计', roles: ['ADJUDICATOR'] },
  },
  {
    path: '/teach',
    component: () => import('@/views/teach/TeachLayout.vue'),
    redirect: '/teach/exercises',
    meta: { roles: ['TEACHER', 'STUDENT'] },
    children: [
      {
        path: 'samples',
        name: 'teach-samples',
        component: () => import('@/views/teach/SampleListView.vue'),
        meta: { title: '标准答案样例', roles: ['TEACHER'] },
      },
      {
        path: 'samples/new',
        name: 'teach-sample-new',
        component: () => import('@/views/teach/SampleNewView.vue'),
        meta: { title: '新建样例', roles: ['TEACHER'] },
      },
      {
        path: 'samples/:sampleId',
        name: 'teach-sample-detail',
        component: () => import('@/views/teach/SampleDetailView.vue'),
        meta: { title: '样例详情', roles: ['TEACHER'] },
      },
      {
        path: 'exercises',
        name: 'teach-exercises',
        component: () => import('@/views/teach/ExerciseListView.vue'),
        meta: { title: '练习', roles: ['TEACHER', 'STUDENT'] },
      },
      {
        path: 'exercises/:exerciseId',
        name: 'teach-exercise-detail',
        component: () => import('@/views/teach/ExerciseDetailView.vue'),
        meta: { title: '练习作答', roles: ['TEACHER', 'STUDENT'] },
      },
      {
        path: 'stats',
        name: 'teach-stats',
        component: () => import('@/views/teach/StatView.vue'),
        meta: { title: '班级学情', roles: ['TEACHER'] },
      },
      {
        path: 'followup',
        name: 'teach-followup',
        component: () => import('@/views/teach/FollowupView.vue'),
        meta: { title: '跟进练习', roles: ['TEACHER'] },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { public: true, title: '页面不存在 · 析理台' },
  },
];

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
});

router.beforeEach((to) => {
  const auth = useAuthStore();
  if (!to.meta.public && !auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } };
  }
  if (to.name === 'login' && auth.isAuthenticated) {
    return { name: 'home' };
  }
  const requiredRoles = to.meta.roles as Role[] | undefined;
  if (requiredRoles && (!auth.activeRole || !requiredRoles.includes(auth.activeRole))) {
    return { name: 'home', query: { denied: '1' } };
  }
  return true;
});

export default router;
