import { request } from './http';
import type { Session } from '@/auth/session';

export interface LoginRequest {
  loginName: string;
  password: string;
}

export function login(payload: LoginRequest): Promise<Session> {
  return request<Session>('/auth/login', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}
