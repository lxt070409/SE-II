import { HttpResponse, delay, http } from 'msw';
import { adjudicationHandlers } from './adjudicationHandlers';
import { annotationHandlers } from './annotationHandlers';
import { exportHandlers } from './exportHandlers';
import type { Role, UserType } from '@/auth/session';
import type { AuthUser, LoginResult } from '@/api/auth';

interface Account {
  id: number;
  loginName: string;
  displayName: string;
  password: string;
  userType: UserType;
  roles: Role[];
  activeRole: Role;
}

const accounts: Account[] = [
  {
    id: 1,
    loginName: 'admin',
    displayName: '系统管理员',
    password: 'admin123',
    userType: 'A',
    // 与 seed 的 sys_user_role 第 7 行同数：admin 兼任 ANNOTATOR，登录时可选本次进入角色（设计 8.1）
    roles: ['ADMIN', 'ANNOTATOR'],
    activeRole: 'ADMIN',
  },
  {
    id: 2,
    loginName: 'annotator',
    displayName: '标注员甲',
    password: 'annotator123',
    userType: 'N',
    roles: ['ANNOTATOR'],
    activeRole: 'ANNOTATOR',
  },
  {
    id: 3,
    loginName: 'adjudicator',
    displayName: '裁定者',
    password: 'adjudicator123',
    userType: 'J',
    roles: ['ADJUDICATOR'],
    activeRole: 'ADJUDICATOR',
  },
  {
    id: 4,
    loginName: 'teacher',
    displayName: '教师',
    password: 'teacher123',
    userType: 'T',
    roles: ['TEACHER'],
    activeRole: 'TEACHER',
  },
  {
    id: 5,
    loginName: 'student',
    displayName: '学生甲',
    password: 'student123',
    userType: 'S',
    roles: ['STUDENT'],
    activeRole: 'STUDENT',
  },
  // 与 seed.sql 的 sys_user id=6 对应，供双标注员场景（同 doc 两名 ANNOTATOR）在 mock 下复现
  {
    id: 6,
    loginName: 'annotator2',
    displayName: '标注员乙',
    password: 'annotator2pass',
    userType: 'N',
    roles: ['ANNOTATOR'],
    activeRole: 'ANNOTATOR',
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
    const body = (await request.json()) as { loginName?: string; password?: string; roleCode?: Role };
    const account = accounts.find(
      (item) => item.loginName === body.loginName && item.password === body.password,
    );

    if (!account) {
      return fail(1004, '账号或口令错误，或账号已锁定', 401);
    }
    if (body.roleCode && !account.roles.includes(body.roleCode)) {
      return fail(1002, '指定的角色不在本人授权范围内', 403);
    }

    const activeRole = body.roleCode ?? account.activeRole;
    const result: LoginResult = {
      token: 'mock.' + account.loginName + '.' + activeRole + '.' + Date.now(),
      expiresAt: new Date(Date.now() + 8 * 3600 * 1000).toISOString(),
      activeRole,
      user: {
        userId: account.id,
        loginName: account.loginName,
        displayName: account.displayName,
        userType: account.userType,
        roles: account.roles,
      },
    };
    return HttpResponse.json(ok(result));
  }),

  http.get('/api/v1/auth/me', ({ request }) => {
    const authorization = request.headers.get('Authorization') ?? '';
    const token = authorization.startsWith('Bearer ') ? authorization.slice(7) : '';
    const parts = token.split('.');
    const account = parts.length >= 2 && parts[0] === 'mock'
      ? accounts.find((item) => item.loginName === parts[1])
      : undefined;
    if (!account) {
      return fail(1001, '未认证或会话已过期', 401);
    }
    const user: AuthUser = {
      userId: account.id,
      loginName: account.loginName,
      displayName: account.displayName,
      userType: account.userType,
      roles: account.roles,
    };
    return HttpResponse.json(ok(user));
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
  ...adjudicationHandlers,
  ...exportHandlers,
];
