import { act, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { ReportError, reports } from './api';
import { ReminderBell } from './ReminderBell';
import { Reminders } from '../maintenance/Reminders';
import type { Page, Reminder } from './types';

const reminder: Reminder = {
  ticketId: 'ticket-1', title: '走廊照明闪烁', areaName: '图书馆', categoryName: '照明',
  status: 'IN_PROGRESS', stageStartedAt: '2026-12-01T08:00:00Z',
  firstReminderAt: '2026-12-01T12:00:00Z', lastReminderAt: '2026-12-01T16:00:00Z',
  nextReminderAt: '2026-12-01T18:00:00Z', repeatMinutes: 120,
};

describe('到期提醒', () => {
  it('shows the current total in the shared header bell', async () => {
    vi.spyOn(reports, 'reminders').mockResolvedValue({
      items: [reminder], page: 0, size: 1, totalElements: 3, totalPages: 3,
    });
    render(<MemoryRouter><ReminderBell /></MemoryRouter>);
    expect(screen.getByRole('link', { name: '到期提醒' })).toHaveAttribute('href', '/maintenance/reminders');
    await waitFor(() => expect(screen.getByRole('link', { name: '到期提醒，3 条' })).toBeVisible());
    expect(reports.reminders).toHaveBeenCalledWith(0, 1, expect.any(AbortSignal));
  });

  it.each([401, 403, 503])('clears the old count on HTTP %i and retries only transient failures', async status => {
    vi.useFakeTimers();
    try {
      const page = { items: [reminder], page: 0, size: 1, totalElements: 3, totalPages: 3 };
      const load = vi.spyOn(reports, 'reminders').mockResolvedValueOnce(page)
        .mockRejectedValueOnce(new ReportError(status, 'REQUEST_FAILED', '无法读取提醒'))
        .mockResolvedValue(page);
      const view = render(<MemoryRouter><ReminderBell /></MemoryRouter>);
      await act(async () => { await vi.advanceTimersByTimeAsync(0); });
      expect(screen.getByRole('link', { name: '到期提醒，3 条' })).toBeVisible();
      await act(async () => { await vi.advanceTimersByTimeAsync(60_000); });
      expect(screen.getByRole('link', { name: '到期提醒' })).toBeVisible();
      await act(async () => { await vi.advanceTimersByTimeAsync(60_000); });
      expect(load).toHaveBeenCalledTimes(status === 503 ? 3 : 2);
      view.unmount();
    } finally {
      vi.useRealTimers();
    }
  });

  it('lists a due reminder with its repeat schedule and ticket link', async () => {
    vi.spyOn(reports, 'reminders').mockResolvedValue({
      items: [reminder], page: 0, size: 20, totalElements: 1, totalPages: 1,
    });
    render(<MemoryRouter><Reminders /></MemoryRouter>);
    expect(await screen.findByRole('heading', { name: '到期提醒' })).toBeVisible();
    expect(await screen.findByRole('link', { name: '走廊照明闪烁' }))
      .toHaveAttribute('href', '/maintenance/tickets/ticket-1');
    expect(screen.getByText(/每 2 小时持续提醒/)).toBeVisible();
    expect(screen.getByRole('link', { name: '查看并处理工单' }))
      .toHaveAttribute('href', '/maintenance/tickets/ticket-1');
  });

  it('shows an explicit empty state when no reminder is due', async () => {
    vi.spyOn(reports, 'reminders').mockResolvedValue({
      items: [], page: 0, size: 20, totalElements: 0, totalPages: 0,
    } satisfies Page<Reminder>);
    render(<MemoryRouter><Reminders /></MemoryRouter>);
    expect(await screen.findByRole('heading', { name: '目前没有到期提醒' })).toBeVisible();
  });
});
