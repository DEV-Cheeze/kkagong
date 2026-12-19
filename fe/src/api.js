import { apiOrigin } from './api-origin.js';

export class ApiError extends Error {
  constructor(response, payload) {
    super(payload?.message || '서버에 연결하지 못했어요. 다시 시도해 주세요.');
    this.status = response.status;
    this.code = payload?.code;
    this.data = payload?.data;
  }
}

export function isApiMissing(error) {
  return (error.status === 404 || error.status === 405) && error.code === undefined;
}

export async function api(path, { query, body, headers, binary, signal, timeoutMs = 10_000, ...options } = {}) {
  const url = new URL('/api/v1' + path, apiOrigin ?? location.origin);
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') url.searchParams.set(key, value);
  }
  headers = new Headers(headers);
  if (body !== undefined && !(body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
    body = JSON.stringify(body);
  }
  const timeout = AbortSignal.timeout(timeoutMs);
  const response = await fetch(url, {
    ...options, headers, body, credentials: 'include', cache: 'no-store',
    signal: signal ? AbortSignal.any([signal, timeout]) : timeout
  });
  if (response.ok && (options.method === 'HEAD' || response.status === 204)) return;
  if (binary && response.ok) return response.blob();

  const payload = response.headers.get('Content-Type')?.includes('json') ? await response.json() : null;
  if (!response.ok) {
    const error = new ApiError(response, payload);
    if ((response.status === 401 || (response.status === 403 && payload?.data?.reasonCode))
      && !path.startsWith('/admin/') && !path.startsWith('/inquiries')) {
      globalThis.dispatchEvent?.(new CustomEvent('guest-access-changed', { detail: error }));
    }
    throw error;
  }
  if (!payload || !Object.hasOwn(payload, 'data')) throw new Error('서버 응답 형식을 확인해 주세요.');
  return payload.data;
}
