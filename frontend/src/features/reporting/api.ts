import type { AssistInput, Comment, Options, Page, Reminder, ReportInput, Suggestion, TicketDetail, TicketListItem, TicketSummary } from './types';

const base = '/api/v1';

export class ReportError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); }
}

const workflowMessages: Record<string, string> = {
  TICKET_ALREADY_CLAIMED: '工单已被领取，请刷新查看当前处理人。',
  STALE_TICKET_VERSION: '工单已变化，当前输入尚未提交。请刷新后核对，不要重复发送旧操作。',
  INVALID_TICKET_STATE: '当前状态不允许此操作，或区域/类别已停用。请刷新后核对。',
  ACTIVE_TICKET_LIMIT_REACHED: '目标维修人员的在办数量已达上限（含待验收），请另选人员或稍后处理。',
  TICKET_LOCK_CONFLICT: '其他操作正在处理相关工单或账号，请刷新核对后重试。',
};

const messages: Record<number, string> = {
  400: '请检查输入内容和筛选条件，确认区域和类别仍然有效。',
  401: '请先使用校内账号登录，再继续操作。',
  403: '当前账号或会话无法完成此操作，请重新登录后再试。',
  404: '工单不存在或当前账号无法查看。',
  409: '工单状态已变化，请刷新后再试。',
  503: '报修服务暂未接入校园配置，请稍后再试。',
};

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(base + path, { ...init, credentials: 'same-origin', cache: 'no-store' });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new ReportError(response.status, problem?.code ?? 'REQUEST_FAILED',
      workflowMessages[problem?.code] ?? messages[response.status] ?? '请求未完成，请稍后重试。');
  }
  return response.status === 204 ? undefined as T : response.json();
}

export async function write<T>(path: string, body?: unknown, signal?: AbortSignal, method = 'POST') {
  const csrf = await request<{ headerName: string; token: string }>('/reports/csrf', { signal });
  return request<T>(path, {
    method, signal,
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify(body),
  });
}

function listQuery(params: URLSearchParams, following = false) {
  const query = new URLSearchParams();
  for (const key of ['page', 'size', 'priority', 'status', 'areaId', 'categoryId', 'createdFrom', 'createdTo', 'sort']) {
    for (const value of params.getAll(key)) query.append(key, value);
  }
  if (following) query.set('following', 'true');
  return query.toString();
}

const ticket = (id: string) => '/tickets/' + encodeURIComponent(id);

export const reports = {
  options: (signal?: AbortSignal) => request<Options>('/reports/options', { signal }),
  assist: (input: AssistInput, signal?: AbortSignal) => write<Suggestion>('/reports/assistance', input, signal),
  create: (input: ReportInput) => write<TicketDetail>('/tickets', input),
  mine: (params: URLSearchParams, signal?: AbortSignal) =>
    request<Page<TicketListItem>>(`/tickets/mine?${listQuery(params)}`, { signal }),
  detail: (id: string, signal?: AbortSignal) => request<TicketDetail>(ticket(id), { signal }),
  comments: (id: string, page: number, signal?: AbortSignal) =>
    request<Page<Comment>>(`${ticket(id)}/comments?page=${page}`, { signal }),
  comment: (id: string, content: string, attachmentIds?: string[]) =>
    write<Comment>(`${ticket(id)}/comments`, { content, attachmentIds }),
  follow: (id: string, following: boolean) =>
    write<void>(`${ticket(id)}/follow`, undefined, undefined, following ? 'PUT' : 'DELETE'),
  summaries: (params: URLSearchParams, following: boolean, signal?: AbortSignal) =>
    request<Page<TicketSummary>>(`/ticket-summaries?${listQuery(params, following)}`, { signal }),
  summary: (id: string, signal?: AbortSignal) =>
    request<TicketSummary>(`/ticket-summaries/${encodeURIComponent(id)}`, { signal }),
  reminders: (page: number, size: number, signal?: AbortSignal) =>
    request<Page<Reminder>>(`/reminders?page=${page}&size=${size}`, { signal }),
};
