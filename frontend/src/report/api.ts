import type { AssistInput, Comment, Detail, Options, Page, ReportInput, Suggestion, Summary, Ticket } from './types';

const base = '/api/v1/reports';

export class ReportError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); }
}

const messages: Record<number, string> = {
  400: '请检查填写内容，确认区域和类别仍然有效。',
  401: '请先使用校内账号登录，再继续操作。',
  403: '当前账号或会话无法完成此操作，请重新登录后再试。',
  404: '工单不存在或当前账号无法查看。',
  409: '工单状态已变化，请刷新后再试。',
  503: '报修服务暂未接入校园配置，请稍后再试。',
};

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(base + path, { ...init, credentials: 'same-origin', cache: 'no-store' });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new ReportError(response.status, problem?.code ?? 'REQUEST_FAILED',
      messages[response.status] ?? '请求未完成，请稍后重试。');
  }
  return response.status === 204 ? undefined as T : response.json();
}

async function write<T>(path: string, body?: unknown, signal?: AbortSignal, method = 'POST') {
  const csrf = await request<{ headerName: string; token: string }>('/csrf', { signal });
  return request<T>(path, {
    method, signal,
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify(body),
  });
}

export const reports = {
  options: (signal?: AbortSignal) => request<Options>('/options', { signal }),
  create: (input: ReportInput) => write<Ticket>('', input),
  assist: (input: AssistInput, signal?: AbortSignal) => write<Suggestion>('/assistance', input, signal),
  mine: (page: number, signal?: AbortSignal) => request<Page<Ticket>>(`/mine?page=${page}`, { signal }),
  detail: (id: string, signal?: AbortSignal) => request<Detail>(`/mine/${encodeURIComponent(id)}`, { signal }),
  comment: (id: string, text: string) => write<Comment>(`/mine/${encodeURIComponent(id)}/comments`, { text }),
  follow: (id: string) => write<void>(`/following/${encodeURIComponent(id)}`, undefined, undefined, 'PUT'),
  following: (page: number, signal?: AbortSignal) => request<Page<Summary>>(`/following?page=${page}`, { signal }),
};
