import { HttpResponse, delay, http } from 'msw';
import type { Role, Session } from '@/auth/session';
import { annotationHandlers } from './annotationHandlers';

interface Account {
  id: number;
  loginName: string;
  displayName: string;
  password: string;
  roles: Role[];
  activeRole: Role;
}

const accounts: Account[] = [
  {
    id: 1,
    loginName: 'admin',
    displayName: '系统管理员',
    password: 'admin123',
    roles: ['ADMIN'],
    activeRole: 'ADMIN',
  },
  {
    id: 2,
    loginName: 'annotator',
    displayName: '标注员甲',
    password: 'anno123',
    roles: ['ANNOTATOR'],
    activeRole: 'ANNOTATOR',
  },
  {
    id: 3,
    loginName: 'adjudicator',
    displayName: '裁定者',
    password: 'adj123',
    roles: ['ADJUDICATOR'],
    activeRole: 'ADJUDICATOR',
  },
  {
    id: 4,
    loginName: 'teacher',
    displayName: '教师',
    password: 'teacher123',
    roles: ['TEACHER'],
    activeRole: 'TEACHER',
  },
  {
    id: 5,
    loginName: 'student',
    displayName: '学生甲',
    password: 'student123',
    roles: ['STUDENT'],
    activeRole: 'STUDENT',
  },
];

function ok<T>(data: T): { code: number; message: string; data: T } {
  return { code: 0, message: '成功', data };
}

function fail(code: number, message: string, status: number) {
  return HttpResponse.json({ code, message, data: null }, { status });
}

export const handlers = [
  http.post('/api/v1/auth/login', async ({ request }) => {
    await delay(220);
    const body = (await request.json()) as { loginName?: string; password?: string };
    const account = accounts.find(
      (item) => item.loginName === body.loginName && item.password === body.password,
    );

    if (!account) {
      return fail(1004, '登录名或口令错误', 401);
    }

    const session: Session = {
      token: 'mock.' + account.loginName + '.' + Date.now(),
      user: {
        id: account.id,
        loginName: account.loginName,
        displayName: account.displayName,
      },
      roles: account.roles,
      activeRole: account.activeRole,
    };
    return HttpResponse.json(ok(session));
  }),

  http.get('/api/v1/health', () => {
    return HttpResponse.json(
      ok({
        status: 'UP',
        service: 'xilitai-backend (mock)',
        version: '0.1.0',
        time: new Date().toISOString(),
      }),
    );
  }),

  ...annotationHandlers,
];
