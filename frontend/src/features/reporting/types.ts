export interface Option { id: string; name: string }
export interface Options { areas: Option[]; categories: Option[] }
export interface AssistInput { areaId: string; originalDescription: string; locationText: string }
export interface ReportInput extends AssistInput { categoryId: string; title: string; description: string; attachmentIds?: string[]; priority?: Priority }
export type Status = 'UNCLAIMED' | 'IN_PROGRESS' | 'PENDING_ACCEPTANCE' | 'CLOSED';
export type Priority = 'HIGH' | 'NORMAL' | 'LOW';

interface TicketInfo {
  id: string;
  areaId: string;
  areaName: string;
  categoryId: string;
  categoryName: string;
  priority: Priority;
  status: Status;
  createdAt: string;
  updatedAt: string;
}
export interface TicketSummary extends TicketInfo { title: string; description: string; locationText: string; following: boolean }
export interface TicketListItem extends TicketInfo { title: string; assigneeId: string | null; version: number; firstReminderAt: string | null }
export interface Reminder {
  ticketId: string; title: string; areaName: string; categoryName: string; status: Status;
  stageStartedAt: string; firstReminderAt: string; lastReminderAt: string;
  nextReminderAt: string; repeatMinutes: number;
}
export interface TicketDetail extends TicketListItem, Omit<ReportInput, 'priority'> {
  reporterId: string;
  reporterName: string;
  assigneeName: string | null;
  attachmentIds: string[];
  pendingRepairResultId: string | null;
  pendingRepairResult: {
    id: string; ticketId: string; description: string; submittedById: string; submittedByName: string;
    createdAt: string; attachmentIds: string[];
  } | null;
  canComment: boolean;
}
export interface Comment {
  id: string;
  ticketId: string;
  authorId: string;
  authorName: string;
  content: string;
  mine: boolean;
  createdAt: string;
  attachmentIds: string[];
}
export interface Draft { title: string; categoryId: string | null; locationText: string; description: string }
export interface Suggestion {
  available: boolean;
  matchingAvailable?: boolean;
  draft: Draft | null;
  locationHint: string | null;
  matches: { ticket: TicketSummary; reason: string }[];
}
export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
