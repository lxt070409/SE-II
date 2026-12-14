import { request } from './http';
import type { Role, Session } from '@/auth/session';

export interface LoginRequest {
  loginName: string;
  password: string;
  roleCode?: Role;
}

export interface AuthUser {
  userId: number;
  loginName: string;
  displayName: string;
  userType: string;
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

/** 把后端 LoginResult 规整为前端 Session。 */
export function toSession(result: LoginResult): Session {
  return {
    token: result.token,
    expiresAt: result.expiresAt,
    user: {
      id: result.user.userId,
      loginName: result.user.loginName,
      displayName: result.user.displayName,
    },
    roles: result.user.roles,
    activeRole: result.activeRole,
  };
}
