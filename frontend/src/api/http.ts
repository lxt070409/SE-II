import { loadSession } from '@/auth/session';
import { waitForMockWorkerReady } from '@/mocks/annotationMockBridge';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

export interface ApiEnvelope<T> {
  code: number;
  message: string;
  data: T;
}

export class ApiError extends Error {
  readonly code: number;
  readonly status: number;
  readonly data?: unknown;

  constructor(code: number, message: string, status: number, data?: unknown) {
    super(message);
    this.name = 'ApiError';
    this.code = code;
    this.status = status;
    this.data = data;
  }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const token = loadSession()?.token;
  if (token) {
    headers.set('Authorization', 'Bearer ' + token);
  }

  if (import.meta.env.DEV) {
    await waitForMockWorkerReady();
  }
  const response = await fetch(API_BASE_URL + path, { ...init, headers });
  let payload: ApiEnvelope<T> | null = null;
  try {
    payload = (await response.json()) as ApiEnvelope<T>;
  } catch {
    payload = null;
  }

  if (!response.ok || payload === null || payload.code !== 0) {
    throw new ApiError(
      payload?.code ?? response.status,
      payload?.message ?? '请求失败（HTTP ' + response.status + '）',
      response.status,
      payload?.data,
    );
  }
  return payload.data;
}
