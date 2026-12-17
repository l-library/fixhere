import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { Me } from '../identity/api';
import { reports } from '../reporting/api';
import type { Page, TicketDetail } from '../reporting/types';
import { maintenance } from './api';
import MaintenancePage from './MaintenancePage';

const me: Me = { id: 'tech-id', username: 'tech', displayName: '维修人员', roles: ['TECHNICIAN'],
  repairScopes: [{ areaId: 'area-id', categoryId: 'category-id' }], managedAreaIds: [] };
const ticket: TicketDetail = {
  id: '11111111-1111-1111-1111-111111111111', reporterId: 'reporter-id', reporterName: '王同学',
  areaId: 'area-id', areaName: '教学楼', categoryId: 'category-id', categoryName: '照明',
  title: '灯光故障', originalDescription: '灯不亮', description: '走廊灯不亮', locationText: '三楼走廊',
  status: 'IN_PROGRESS', priority: 'NORMAL', assigneeId: 'tech-id', assigneeName: '李师傅', version: 1,
  createdAt: '2026-12-16T00:00:00Z', updatedAt: '2026-12-16T00:00:00Z', attachmentIds: [], firstReminderAt: '2026-12-16T04:00:00Z',
  pendingRepairResultId: null, pendingRepairResult: null, canComment: true,
};
const empty: Page<never> = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

const auth = vi.hoisted(() => ({ me: undefined as Me | undefined }));
vi.mock('../identity/AuthContext', async importOriginal => ({
  ...await importOriginal<typeof import('../identity/AuthContext')>(),
  useAuth: () => ({ me: auth.me, loading: false }),
  useOptionalAuth: () => ({ me: auth.me, loading: false, logout: vi.fn() }),
}));

afterEach(() => vi.restoreAllMocks());

describe('maintenance detail', () => {
  it('shows people by display name instead of internal ids', async () => {
    auth.me = me;
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(me)));
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'options').mockResolvedValue({
      areas: [{ id: 'area-id', name: '教学楼' }], categories: [{ id: 'category-id', name: '照明' }],
    });
    vi.spyOn(reports, 'comments').mockResolvedValue(empty);
    vi.spyOn(reports, 'reminders').mockResolvedValue(empty);
    vi.spyOn(maintenance, 'results').mockResolvedValue(empty);
    vi.spyOn(maintenance, 'events').mockResolvedValue(empty);

    render(<MemoryRouter initialEntries={[`/maintenance/tickets/${ticket.id}`]}>
      <Routes><Route path="/maintenance/*" element={<MaintenancePage />} /></Routes>
    </MemoryRouter>);

    expect(await screen.findByRole('heading', { name: '工单维修详情' })).toBeVisible();
    expect(await screen.findByText('王同学')).toBeVisible();
    expect(screen.getByText('李师傅')).toBeVisible();
    expect(screen.getByText('到期提醒')).toBeVisible();
    expect(document.querySelector('.reminder-hint')).toHaveTextContent('之后每 2 小时提醒当前处理人和区域管理员');
    expect(document.body.textContent).not.toContain('11111111-1111-1111-1111-111111111111');
    expect(document.body.textContent).not.toContain('reporter-id');
  });
});
