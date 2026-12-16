import { request, write } from '../reporting/api';
import type { Page, Priority, Status, TicketDetail, TicketListItem } from '../reporting/types';

export type WorkView = 'pool' | 'assigned' | 'managed';
export interface State {
  id: string; status: Status; priority: Priority; assigneeId: string | null;
  pendingRepairResultId: string | null; version: number; updatedAt: string; repairResultId: string | null;
}
export type Result = NonNullable<TicketDetail['pendingRepairResult']>;
export interface Event {
  id: string; type: string; actorId: string; occurredAt: string; fromStatus: Status | null; toStatus: Status;
  previousAssigneeId: string | null; assigneeId: string | null; repairResultId: string | null;
  previousPriority: Priority | null; priority: Priority | null; reason: string | null;
}
const path = (id: string, action: string) => `/tickets/${encodeURIComponent(id)}/${action}`;
export const maintenance = {
  list: (view: WorkView, query: URLSearchParams, signal?: AbortSignal) =>
    request<Page<TicketListItem>>(`/tickets/${view}?${query}`, { signal }),
  candidates: (areaId: string, categoryId: string, page: number, signal?: AbortSignal) =>
    request<Page<{ id: string; displayName: string }>>(`/tickets/assignee-options?${new URLSearchParams({ areaId, categoryId, page: String(page) })}`, { signal }),
  claim: (id: string, expectedVersion: number) => write<State>(path(id, 'claim'), { expectedVersion }),
  assign: (id: string, expectedVersion: number, assigneeId: string, reason: string) =>
    write<State>(path(id, 'assignments'), { expectedVersion, assigneeId, reason }),
  repair: (id: string, expectedVersion: number, description: string) =>
    write<State>(path(id, 'repair-results'), { expectedVersion, description }),
  accept: (id: string, expectedVersion: number, repairResultId: string, decision: 'ACCEPT' | 'REJECT', reason: string) =>
    write<State>(path(id, 'acceptance'), { expectedVersion, repairResultId, decision, reason }),
  priority: (id: string, expectedVersion: number, priority: Priority, reason: string) =>
    write<State>(path(id, 'priority'), { expectedVersion, priority, reason }, undefined, 'PATCH'),
  results: (id: string, page: number, signal?: AbortSignal) => request<Page<Result>>(path(id, 'repair-results') + `?page=${page}`, { signal }),
  events: (id: string, page: number, signal?: AbortSignal) => request<Page<Event>>(path(id, 'events') + `?page=${page}`, { signal }),
};
