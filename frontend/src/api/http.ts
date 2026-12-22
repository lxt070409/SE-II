import { loadSession } from '@/auth/session';
import { waitForMockWorkerReady } from '@/mocks/annotationMockBridge';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

export function resolveApiUrl(pathOrUrl: string): string {
  if (/^(https?:)?\/\//i.test(pathOrUrl)) return pathOrUrl;
  if (pathOrUrl.startsWith('/api/')) return pathOrUrl;
  const suffix = pathOrUrl.startsWith('/') ? pathOrUrl : '/' + pathOrUrl;
  return (API_BASE_URL.endsWith('/') ? API_BASE_URL.slice(0, -1) : API_BASE_URL) + suffix;
}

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

function fileNameFromDisposition(disposition: string | null): string | null {
  if (!disposition) return null;
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  if (encoded && encoded[1]) {
    try {
      return decodeURIComponent(encoded[1].replace(/^"|"$/g, ''));
    } catch {
      return encoded[1];
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(disposition);
  return plain && plain[1] ? plain[1] : null;
}

export interface DownloadedFile {
  blob: Blob;
  fileName: string;
}

/** 导出文件下载必须携带 Bearer token，不使用匿名直链（设计 8.1 / 16.2）。 */
export async function downloadFile(fileUrl: string, fallbackFileName = 'download'): Promise<DownloadedFile> {
  const headers = new Headers();
  const token = loadSession()?.token;
  if (token) {
    headers.set('Authorization', 'Bearer ' + token);
  }
  if (import.meta.env.DEV) {
    await waitForMockWorkerReady();
  }
  const response = await fetch(resolveApiUrl(fileUrl), { headers });
  if (!response.ok) {
    let payload: Partial<ApiEnvelope<unknown>> | null = null;
    try {
      payload = (await response.json()) as Partial<ApiEnvelope<unknown>>;
    } catch {
      payload = null;
    }
    throw new ApiError(
      typeof payload?.code === 'number' ? payload.code : response.status,
      typeof payload?.message === 'string' && payload.message ? payload.message : '下载失败（HTTP ' + response.status + '）',
      response.status,
      payload?.data,
    );
  }
  const fileName = fileNameFromDisposition(response.headers.get('Content-Disposition')) ?? fallbackFileName;
  return { blob: await response.blob(), fileName };
}
