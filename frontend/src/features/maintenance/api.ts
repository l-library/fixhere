import { ReportError, request, write } from '../reporting/api';
import type { Page, Priority, Status, TicketDetail, TicketListItem } from '../reporting/types';

export type WorkView = 'pool' | 'assigned' | 'managed';
export interface State {
  id: string; status: Status; priority: Priority; assigneeId: string | null;
  pendingRepairResultId: string | null; version: number; updatedAt: string; repairResultId: string | null;
}
export type Result = NonNullable<TicketDetail['pendingRepairResult']>;
export interface UploadedFile { id: string; originalName: string; mediaType: string; sizeBytes: number }

const uploadMessages: Record<number, string> = {
  400: '图片不符合要求（仅支持 JPEG、PNG、WebP，每张不超过 50 MiB，合计不超过 100 MiB）。',
  401: '请先使用校内账号登录，再继续操作。',
  403: '无法上传图片，请重新登录后再试。',
  413: '图片过大，请压缩后重试。',
};

export async function uploadAttachments(files: File[]): Promise<UploadedFile[]> {
  const csrf = await request<{ headerName: string; token: string }>('/reports/csrf');
  const body = new FormData();
  files.forEach(file => body.append('files', file));
  const response = await fetch('/api/v1/files', {
    method: 'POST', body, credentials: 'same-origin',
    headers: { [csrf.headerName]: csrf.token },
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null) as { code?: string } | null;
    throw new ReportError(response.status, problem?.code ?? 'UPLOAD_FAILED',
      uploadMessages[response.status] ?? '图片上传失败，请稍后重试。');
  }
  return await response.json() as UploadedFile[];
}
export interface Event {
  id: string; type: string; actorId: string; actorName: string; occurredAt: string; fromStatus: Status | null; toStatus: Status;
  previousAssigneeId: string | null; previousAssigneeName: string | null;
  assigneeId: string | null; assigneeName: string | null; repairResultId: string | null;
  previousPriority: Priority | null; priority: Priority | null; reason: string | null;
}
const path = (id: string, action: string) => `/tickets/${encodeURIComponent(id)}/${action}`;
export const maintenance = {
  upload: uploadAttachments,
  list: (view: WorkView, query: URLSearchParams, signal?: AbortSignal) =>
    request<Page<TicketListItem>>(`/tickets/${view}?${query}`, { signal }),
  candidates: (areaId: string, categoryId: string, page: number, signal?: AbortSignal) =>
    request<Page<{ id: string; displayName: string }>>(`/tickets/assignee-options?${new URLSearchParams({ areaId, categoryId, page: String(page) })}`, { signal }),
  claim: (id: string, expectedVersion: number) => write<State>(path(id, 'claim'), { expectedVersion }),
  assign: (id: string, expectedVersion: number, assigneeId: string, reason: string) =>
    write<State>(path(id, 'assignments'), { expectedVersion, assigneeId, reason }),
  repair: (id: string, expectedVersion: number, description: string, attachmentIds: string[] = []) =>
    write<State>(path(id, 'repair-results'), { expectedVersion, description, attachmentIds }),
  accept: (id: string, expectedVersion: number, repairResultId: string, decision: 'ACCEPT' | 'REJECT', reason: string) =>
    write<State>(path(id, 'acceptance'), { expectedVersion, repairResultId, decision, reason }),
  priority: (id: string, expectedVersion: number, priority: Priority, reason: string) =>
    write<State>(path(id, 'priority'), { expectedVersion, priority, reason }, undefined, 'PATCH'),
  results: (id: string, page: number, signal?: AbortSignal) => request<Page<Result>>(path(id, 'repair-results') + `?page=${page}`, { signal }),
  events: (id: string, page: number, signal?: AbortSignal) => request<Page<Event>>(path(id, 'events') + `?page=${page}`, { signal }),
};
