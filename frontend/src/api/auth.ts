import { request } from './http';
import type { Role, Session, UserType } from '@/auth/session';

export interface LoginRequest {
  loginName: string;
  password: string;
  roleCode?: Role;
}

export interface AuthUser {
  userId: number;
  loginName: string;
  displayName: string;
  userType: UserType;
  roles: Role[];
}

export interface LoginResult {
  token: string;
  expiresAt: string;
  activeRole: Role;
  user: AuthUser;
}

export function login(payload: LoginRequest): Promise<LoginResult> {
  return request<LoginResult>('/auth/login', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function me(): Promise<AuthUser> {
  return request<AuthUser>('/auth/me');
}

export function logout(): Promise<void> {
  return request<void>('/auth/logout', { method: 'POST' });
}

/** 以契约 LoginResult 结构写入前端会话，不做字段改名或层级搬移。 */
export function toSession(result: LoginResult): Session {
  return {
    token: result.token,
    expiresAt: result.expiresAt,
    activeRole: result.activeRole,
    user: {
      userId: result.user.userId,
      loginName: result.user.loginName,
      displayName: result.user.displayName,
      userType: result.user.userType,
      roles: result.user.roles,
    },
  };
}
