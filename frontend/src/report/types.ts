export interface Option { id: string; name: string }
export interface Options { areas: Option[]; categories: Option[] }
export interface AssistInput { areaId: string; originalDescription: string; locationText: string }
export interface ReportInput extends AssistInput { categoryId: string; title: string }
export type Status = 'UNCLAIMED' | 'IN_PROGRESS' | 'PENDING_ACCEPTANCE' | 'CLOSED';

export interface Summary {
  id: string;
  areaName: string;
  categoryName: string;
  status: Status;
  createdAt: string;
}
export interface Ticket extends Summary, ReportInput {}
export interface Comment { id: string; text: string; mine: boolean; createdAt: string }
export interface Detail { ticket: Ticket; comments: Comment[] }
export interface Draft { title: string; categoryId: string | null; locationText: string }
export interface Suggestion {
  available: boolean;
  matchingAvailable?: boolean;
  draft: Draft | null;
  locationHint: string | null;
  matches: { ticket: Summary; reason: string }[];
}
export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
