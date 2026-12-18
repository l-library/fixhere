import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ConfigProvider } from 'antd';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as files from '../locations/api';
import { ReportError, reports } from './api';
import ReportPage from './ReportPage';
import type { Comment, Page, Suggestion, TicketSummary, TicketDetail } from './types';

const options = {
  areas: [{ id: 'lib', name: '图书馆' }],
  categories: [{ id: 'light', name: '照明' }, { id: 'door', name: '门窗' }],
};
const metadata = {
  areaId: 'lib', categoryId: 'light', areaName: '图书馆', categoryName: '照明', priority: 'NORMAL',
  createdAt: '2026-12-01T09:30:00Z', updatedAt: '2026-12-01T10:00:00Z',
} as const;
const summary: TicketSummary = {
  ...metadata, id: 'existing', status: 'IN_PROGRESS', following: false, title: '照明异常', description: '阅览室灯一直闪', locationText: '二楼东侧',
};
const ticket: TicketDetail = {
  ...metadata, id: 'mine', status: 'UNCLAIMED', title: '灯管闪烁', reporterId: 'user', reporterName: '报修同学', version: 0,
  firstReminderAt: '2026-12-01T10:30:00Z',
  originalDescription: '阅览室灯闪', description: '阅览室灯闪', locationText: '东侧', canComment: true,
  pendingRepairResultId: null, pendingRepairResult: null, attachmentIds: [], assigneeId: null, assigneeName: null,
};
const emptyComments: Page<Comment> = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
const suggestion: Suggestion = {
  available: true, matchingAvailable: true, draft: { title: '阅览室照明异常', categoryId: 'light', locationText: '阅览室东侧', description: '阅览室东侧照明持续异常，请尽快检查。' },
  locationHint: '请确认楼层', matches: [{ ticket: summary, reason: '同一区域的照明故障' }],
};
const page = <T,>(item: T): Page<T> => ({ items: [item], page: 0, size: 20, totalPages: 1, totalElements: 1 });

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => { resolve = done; });
  return { promise, resolve };
}

function open(path = '/reports') {
  render(<ConfigProvider theme={{ token: { motion: false } }}><MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/reports/*" element={<ReportPage />} />
  </Routes></MemoryRouter></ConfigProvider>);
  return userEvent.setup();
}

beforeEach(() => {
  vi.spyOn(files, 'currentMap').mockResolvedValue(null);
  vi.spyOn(files, 'listMarkers').mockResolvedValue([]);
});

async function prepareAssist(user: ReturnType<typeof userEvent.setup>) {
  const trigger = screen.queryByRole('button', { name: '开始描述' });
  if (trigger) await user.click(trigger);
  await user.selectOptions(screen.getByLabelText('故障所在区域'), 'lib');
  fireEvent.change(screen.getByLabelText('告诉 AI 你遇到的问题'), { target: { value: ticket.originalDescription } });
}

async function startAssist(user: ReturnType<typeof userEvent.setup>) {
  await prepareAssist(user);
  await user.click(screen.getByRole('button', { name: '整理并查找相似报修' }));
}

async function fill() {
  vi.spyOn(reports, 'options').mockResolvedValue(options);
  const user = open();
  await user.selectOptions(await screen.findByRole('combobox', { name: '所在区域' }), 'lib');
  await user.click(screen.getByRole('radio', { name: '门窗' }));
  await user.type(screen.getByLabelText('故障描述'), ticket.originalDescription);
  await user.type(screen.getByLabelText('具体位置'), ticket.locationText);
  return user;
}

describe('校园设施报修', () => {
  it('switches to a dropdown for seven categories and submits the selected directory ID', async () => {
    const categories = [
      ...options.categories, { id: 'water', name: '给排水' }, { id: 'chair', name: '桌椅' },
      { id: 'air', name: '空调' }, { id: 'socket', name: '插座' }, { id: 'floor', name: '地面' },
    ];
    const input = { areaId: 'lib', categoryId: 'floor', originalDescription: '地砖松动', description: '地砖松动', locationText: '一楼入口', title: '地砖维修', priority: 'NORMAL' as const };
    const created = { ...ticket, ...input, categoryName: '地面' };
    vi.spyOn(reports, 'options').mockResolvedValue({ ...options, categories });
    const create = vi.spyOn(reports, 'create').mockResolvedValue(created);
    vi.spyOn(reports, 'detail').mockResolvedValue(created);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = open();
    await user.selectOptions(await screen.findByRole('combobox', { name: '所在区域' }), input.areaId);
    expect(screen.queryByRole('radio')).not.toBeInTheDocument();
    await user.selectOptions(screen.getByRole('combobox', { name: '维修类别' }), screen.getByRole('option', { name: '地面' }));
    await user.type(screen.getByLabelText('具体位置'), input.locationText);
    await user.type(screen.getByLabelText('故障描述'), input.originalDescription);
    expect(screen.getByText('必填项 4 / 5')).toBeVisible();
    await user.click(screen.getByRole('button', { name: '提交报修' }));
    expect(create).not.toHaveBeenCalled();
    await user.type(screen.getByLabelText('工单标题'), input.title);
    expect(screen.getByText('必填项 5 / 5')).toBeVisible();
    await user.click(screen.getByRole('button', { name: '提交报修' }));
    expect(await screen.findByText(/报修已提交/)).toBeVisible();
    expect(create).toHaveBeenCalledExactlyOnceWith(input);
  });

  it('can ask AI before touching the manual form and adopts its independent input only on confirmation', async () => {
    vi.spyOn(reports, 'options').mockResolvedValue(options);
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    const user = open();
    await screen.findByLabelText('故障描述');
    await user.click(screen.getByRole('button', { name: '开始描述' }));
    expect(assist).not.toHaveBeenCalled();
    await user.selectOptions(screen.getByLabelText('故障所在区域'), 'lib');
    await user.type(screen.getByLabelText('告诉 AI 你遇到的问题'), '二楼灯管持续闪烁');
    await user.click(screen.getByRole('button', { name: '整理并查找相似报修' }));
    expect(assist).toHaveBeenCalledWith({ areaId: 'lib', originalDescription: '二楼灯管持续闪烁', locationText: '' }, expect.anything());
    expect(await screen.findByText(suggestion.draft!.description)).toBeVisible();
    await screen.findByText('采用草稿');
    expect(screen.getByLabelText('故障描述')).toHaveValue('');
    expect(screen.getByLabelText('所在区域')).toHaveValue('');
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByLabelText('故障描述')).toHaveValue(suggestion.draft!.description);
    expect(screen.getByLabelText('所在区域')).toHaveValue('lib');
  });

  it('defaults to normal priority and sends the reporter’s chosen priority', async () => {
    const create = vi.spyOn(reports, 'create').mockRejectedValue(new Error('offline'));
    const user = await fill();
    expect(screen.getByLabelText('优先级')).toHaveValue('NORMAL');
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await user.selectOptions(screen.getByLabelText('优先级'), 'HIGH');
    await user.click(screen.getByRole('button', { name: '提交报修' }));
    expect(create).toHaveBeenCalledWith(expect.objectContaining({ priority: 'HIGH' }));
  });

  it('requires a session and offers guidance instead of inventing missing areas', async () => {
    vi.spyOn(reports, 'options').mockRejectedValueOnce(new ReportError(401, 'AUTHENTICATION_REQUIRED', '请登录'))
      .mockResolvedValueOnce({ ...options, areas: [] });
    const user = open();
    expect(await screen.findByText('请登录')).toBeVisible();
    await user.click(screen.getByText('重新加载'));
    expect(await screen.findByText(/暂未配置可用的服务区域/)).toBeVisible();
    expect(screen.queryByText('提交报修')).not.toBeInTheDocument();
  });

  it('keeps the original description, requires explicit adoption and allows following a possible match', async () => {
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    const follow = vi.spyOn(reports, 'follow').mockResolvedValue(undefined);
    const create = vi.spyOn(reports, 'create');
    const user = await fill();
    await startAssist(user);
    expect(assist).toHaveBeenCalledWith({ areaId: 'lib', originalDescription: '阅览室灯闪', locationText: '' }, expect.anything());
    expect(await screen.findByText(/请确认楼层/)).toBeVisible();
    expect(screen.getByText('照明异常')).toBeVisible();
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
    await user.click(screen.getByText('关注这张工单'));
    expect(follow).toHaveBeenCalledWith('existing', true);
    expect(await screen.findByText(/已关注/)).toBeVisible();
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByLabelText('故障描述')).toHaveValue(suggestion.draft!.description);
    expect(screen.getByLabelText('具体位置')).toHaveValue('阅览室东侧');
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('阅览室照明异常');
    expect(screen.getByRole('radio', { name: '照明' })).toBeChecked();
    expect(create).not.toHaveBeenCalled();
  });

  it('keeps the match, follow state and location warning when a draft only changes title or category', async () => {
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue({
      ...suggestion, draft: { description: ticket.description, title: '照明闪烁', categoryId: 'light', locationText: '' },
    });
    vi.spyOn(reports, 'follow').mockResolvedValue(undefined);
    const user = await fill();
    await user.clear(screen.getByLabelText('具体位置'));
    await startAssist(user);
    await user.click(await screen.findByText('关注这张工单'));
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByText('已关注，查看进度')).toBeVisible();
    expect(screen.getByText(/请确认楼层/)).toBeVisible();
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
    expect(screen.getByLabelText('工单标题')).toHaveValue('照明闪烁');
    await user.type(screen.getByLabelText('工单标题'), '（东侧）');
    expect(screen.getByText('已关注，查看进度')).toBeVisible();
    await user.type(screen.getByLabelText('具体位置'), '走廊');
    expect(screen.queryByText('已关注，查看进度')).not.toBeInTheDocument();
    expect(screen.queryByText(/请确认楼层/)).not.toBeInTheDocument();
    expect(assist).toHaveBeenCalledOnce();
  });

  it('rechecks with the adopted location only after confirmation, never on its own', async () => {
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    const user = await fill();
    await startAssist(user);
    await user.click(await screen.findByText('采用草稿'));
    expect(assist).toHaveBeenCalledOnce();
    expect(screen.queryByText(/请确认楼层|关注这张工单/)).not.toBeInTheDocument();
    await user.click(screen.getByText('整理并查找相似报修'));
    expect(assist).toHaveBeenLastCalledWith({
      areaId: 'lib', originalDescription: ticket.originalDescription, locationText: suggestion.draft!.locationText,
    }, expect.anything());
    await user.click(await screen.findByText('采用草稿'));
    expect(screen.getByText('关注这张工单')).toBeVisible();
    await user.type(screen.getByLabelText('告诉 AI 你遇到的问题'), '另一处');
    expect(screen.queryByText('关注这张工单')).not.toBeInTheDocument();
    await user.click(screen.getByText('整理并查找相似报修'));
    expect(assist.mock.calls[2][0].locationText).toBe('');
  });

  it('focuses the missing field and rejects whitespace before asking for advice', async () => {
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    vi.spyOn(reports, 'options').mockResolvedValue(options);
    const user = open();
    await user.click(await screen.findByText('开始描述'));
    const run = screen.getByText('整理并查找相似报修');
    await user.click(run);
    expect(screen.getByLabelText('故障所在区域')).toHaveFocus();
    await user.selectOptions(screen.getByLabelText('故障所在区域'), 'lib');
    const description = screen.getByLabelText('告诉 AI 你遇到的问题');
    await user.type(description, '   ');
    await user.click(run);
    expect(description).toHaveFocus();
    expect(screen.getByRole('alert')).toHaveTextContent('空格');
    expect(assist).not.toHaveBeenCalled();
    await user.type(description, '灯闪');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('retries a failed request and keeps manual fields when draft values are missing or obsolete', async () => {
    vi.spyOn(reports, 'assist').mockRejectedValueOnce(new Error('timeout')).mockResolvedValueOnce({
      ...suggestion, draft: { title: '需要维修', locationText: '', categoryId: 'removed', description: ticket.originalDescription },
    });
    const user = await fill();
    await startAssist(user);
    await user.click(await screen.findByText('再试一次'));
    await user.click(await screen.findByText('采用草稿'));
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('需要维修');
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
    expect(screen.getByRole('radio', { name: '门窗' })).toBeChecked();
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText('具体位置')).toHaveFocus();
  });

  it('lets the reporter stop a slow check and ignores late results and timers', async () => {
    const pending = deferred<Suggestion>();
    const assist = vi.spyOn(reports, 'assist').mockReturnValueOnce(pending.promise);
    const create = vi.spyOn(reports, 'create');
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await prepareAssist(user);
    vi.useFakeTimers();
    try {
      fireEvent.click(screen.getByText('整理并查找相似报修'));
      act(() => vi.advanceTimersByTime(8_000));
      expect(screen.getByText(/AI 响应较慢/)).toBeVisible();
      expect(screen.getByRole('button', { name: '提交报修' })).toBeEnabled();
      fireEvent.click(screen.getByRole('button', { name: '停止等待' }));
      expect(assist.mock.calls[0][1]?.aborted).toBe(true);
      expect(create).not.toHaveBeenCalled();
      await act(async () => pending.resolve(suggestion));
      act(() => vi.advanceTimersByTime(65_000));
      expect(screen.queryByText(/等待超时|采用草稿|AI 暂未推荐相似工单/)).not.toBeInTheDocument();
      expect(screen.getByText('整理并查找相似报修')).toBeVisible();
      expect(screen.getByLabelText('工单标题')).toHaveValue(ticket.title);
      expect(assist).toHaveBeenCalledOnce();
    } finally {
      vi.useRealTimers();
    }
  });

  it('coalesces repeated clicks and accepts a fresh check immediately after stopping', async () => {
    const stale = deferred<Suggestion>();
    const fresh = deferred<Suggestion>();
    const assist = vi.spyOn(reports, 'assist').mockReturnValueOnce(stale.promise).mockReturnValueOnce(fresh.promise);
    const user = await fill();
    await prepareAssist(user);
    vi.useFakeTimers();
    try {
      const trigger = screen.getByText('整理并查找相似报修');
      act(() => {
        fireEvent.click(trigger);
        fireEvent.click(trigger);
      });
      expect(assist).toHaveBeenCalledOnce();
      act(() => vi.advanceTimersByTime(8_000));
      fireEvent.click(screen.getByText('停止等待'));
      fireEvent.click(screen.getByText('整理并查找相似报修'));
      expect(assist).toHaveBeenCalledTimes(2);
      expect(assist.mock.calls[0][1]?.aborted).toBe(true);
      await act(async () => stale.resolve(suggestion));
      expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
      await act(async () => fresh.resolve({ ...suggestion, draft: null, matches: [] }));
      expect(screen.getByText(/AI 暂未推荐相似工单/)).toBeVisible();
      expect(assist.mock.calls[1][1]?.aborted).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('ends a hung check, preserves input and only retries on request', async () => {
    const stale = deferred<Suggestion>();
    const fresh = deferred<Suggestion>();
    const assist = vi.spyOn(reports, 'assist').mockReturnValueOnce(stale.promise).mockReturnValueOnce(fresh.promise);
    const user = await fill();
    await prepareAssist(user);
    vi.useFakeTimers();
    try {
      fireEvent.click(screen.getByText('整理并查找相似报修'));
      act(() => vi.advanceTimersByTime(65_000));
      expect(screen.getByText(/等待超时/)).toBeVisible();
      expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
      expect(screen.getByLabelText('具体位置')).toHaveValue(ticket.locationText);
      expect(assist.mock.calls[0][1]?.aborted).toBe(true);
      expect(assist).toHaveBeenCalledOnce();
      fireEvent.click(screen.getByText('再试一次'));
      await act(async () => stale.resolve(suggestion));
      expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
      act(() => vi.advanceTimersByTime(8_000));
      expect(screen.getByText(/AI 响应较慢/)).toBeVisible();
      await act(async () => fresh.resolve({ ...suggestion, matchingAvailable: false, matches: [] }));
      act(() => vi.advanceTimersByTime(65_000));
      expect(screen.getByText('采用草稿')).toBeVisible();
      expect(screen.getByText(/暂时查询不到相似报修/)).toBeVisible();
      expect(screen.queryByText(/停止等待|等待超时|AI 暂未推荐相似工单/)).not.toBeInTheDocument();
      expect(assist).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('ignores advice after edits and allows manual submission while a second request is still pending', async () => {
    const first = deferred<Suggestion>();
    const second = deferred<Suggestion>();
    vi.spyOn(reports, 'assist').mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const create = vi.spyOn(reports, 'create').mockResolvedValue(ticket);
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await startAssist(user);
    await user.type(screen.getByLabelText('具体位置'), '窗边');
    await act(async () => first.resolve(suggestion));
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
    await startAssist(user);
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText(/报修已提交/)).toBeVisible();
    await act(async () => second.resolve(suggestion));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'door', title: ticket.title, description: '阅览室灯闪', originalDescription: '阅览室灯闪', locationText: '东侧窗边', priority: 'NORMAL',
    });
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
  });

  it('does not redirect a new form when an earlier submission finishes', async () => {
    const pending = deferred<TicketDetail>();
    const create = vi.spyOn(reports, 'create').mockReturnValue(pending.promise);
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    const detail = vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await user.click(screen.getByText('提交报修'));
    expect(create).toHaveBeenCalledOnce();
    await user.click(screen.getByRole('link', { name: '我的工单' }));
    await user.click(screen.getByRole('link', { name: '新建报修' }));
    await user.type(await screen.findByLabelText('故障描述'), '窗户松动');
    await act(async () => pending.resolve(ticket));
    expect(screen.getByLabelText('故障描述')).toHaveValue('窗户松动');
    expect(detail).not.toHaveBeenCalled();
  });

  it('distinguishes a failed duplicate check from an empty result while keeping a usable draft', async () => {
    vi.spyOn(reports, 'assist')
      .mockResolvedValueOnce({ ...suggestion, matchingAvailable: false, matches: [] })
      .mockResolvedValueOnce({ ...suggestion, matchingAvailable: true, matches: [] });
    const user = await fill();
    await startAssist(user);
    expect(await screen.findByText('暂时查询不到相似报修，仍可采用草稿或手动提交。')).toBeVisible();
    expect(screen.queryByText(/AI 暂未推荐相似工单/)).not.toBeInTheDocument();
    const browse = screen.getByRole('link', { name: /查看本区域未关闭工单/ });
    expect(browse).toHaveAttribute('href', '/reports/summaries?areaId=lib&status=UNCLAIMED,IN_PROGRESS,PENDING_ACCEPTANCE');
    expect(browse).toHaveAttribute('target', '_blank');
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('阅览室照明异常');
    await startAssist(user);
    expect(await screen.findByText(/AI 暂未推荐相似工单/)).toBeVisible();
    expect(screen.getByRole('link', { name: /查看本区域未关闭工单/ })).toBeVisible();
    expect(screen.queryByText(/暂时查询不到相似报修/)).not.toBeInTheDocument();
  });

  it.each([
    { matchingAvailable: undefined, matches: [] },
    { matchingAvailable: null, matches: suggestion.matches },
    { matchingAvailable: 'true', matches: [] },
    { matchingAvailable: true, matches: null },
    { matches: [...suggestion.matches, null] },
    { matches: [{ ticket: null, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, id: ' ' }, reason: '同一设施' }] },
    { matches: [...suggestion.matches, { ticket: { ...summary }, reason: '另一条理由' }] },
    { matches: [{ ticket: { ...summary, areaId: 'other' }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, status: 'CLOSED' }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, description: {} }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, title: null }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, locationText: ' ' }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, priority: 'UNKNOWN' }, reason: '同一设施' }] },
    { matches: [{ ticket: { ...summary, updatedAt: 'n/a' }, reason: '同一设施' }] },
    { matches: Array.from({ length: 21 }, (_, i) => ({ ticket: { ...summary, id: String(i) }, reason: '同一设施' })) },
    { matches: [{ ticket: summary, reason: {} }] },
  ])('requires a confirmed duplicate check and a list of matches (%#)', async invalid => {
    vi.spyOn(reports, 'assist').mockResolvedValue({ ...suggestion, ...invalid } as Suggestion);
    const user = await fill();
    await startAssist(user);
    expect(await screen.findByText(/暂时查询不到相似报修/)).toBeVisible();
    expect(screen.queryByText(/AI 暂未推荐相似工单|可能是同一处故障|仅比对同区域|关注这张工单/)).not.toBeInTheDocument();
    expect(screen.getByText('采用草稿')).toBeEnabled();
    expect(screen.getByRole('button', { name: '提交报修' })).toBeEnabled();
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
  });

  it('keeps distinct ticket IDs in order even when two matches have identical summaries', async () => {
    vi.spyOn(reports, 'assist').mockResolvedValue({
      ...suggestion, matches: [...suggestion.matches, { ticket: { ...summary, id: 'second' }, reason: '同一设施' }],
    });
    const follow = vi.spyOn(reports, 'follow').mockResolvedValue(undefined);
    const user = await fill();
    await startAssist(user);
    const buttons = await screen.findAllByRole('button', { name: '关注这张工单' });
    expect(buttons).toHaveLength(2);
    await user.click(buttons[1]);
    expect(follow).toHaveBeenCalledExactlyOnceWith('second', true);
  });

  it.each([undefined, {}, '', '   ', '长'.repeat(5001)])(
    'keeps valid matches and rejects an invalid draft description (%#)', async description => {
      vi.spyOn(reports, 'assist').mockResolvedValue({
        ...suggestion, draft: { ...suggestion.draft, description }, locationHint: {},
      } as unknown as Suggestion);
      const user = await fill();
      await startAssist(user);
      expect(await screen.findByText('关注这张工单')).toBeEnabled();
      expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
      expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    });

  it('allows adopting draft text without contact-word or placeholder filtering', async () => {
    const title = '电话线路断了[已隐去]';
    const description = '手机充电插座松动，联系人张三，１３８００００１２３４，[已隐去]';
    vi.spyOn(reports, 'assist').mockResolvedValue({
      ...suggestion, draft: { ...suggestion.draft!, title, description },
    });
    const user = await fill();
    await startAssist(user);
    await user.click(await screen.findByText('采用草稿'));
    expect(screen.getByLabelText('工单标题')).toHaveValue(title);
    expect(screen.getByLabelText('故障描述')).toHaveValue(description);
  });

  it('preserves the manual form through unavailable assistance and failed submission', async () => {
    vi.spyOn(reports, 'assist').mockResolvedValue({ ...suggestion, available: false });
    vi.spyOn(reports, 'create').mockRejectedValue(new ReportError(400, 'VALIDATION_FAILED', '类别已失效'));
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await startAssist(user);
    expect(await screen.findByText(/AI 暂不可用/)).toBeVisible();
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText('类别已失效')).toBeVisible();
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
  });

  it('uses one editable description, enforces text limits and preserves input on failure', async () => {
    const create = vi.spyOn(reports, 'create').mockRejectedValue(new Error('network error'));
    const user = await fill();
    const title = screen.getByLabelText('工单标题');
    expect(title).toHaveAttribute('maxlength', '100');
    expect(screen.getByLabelText('具体位置')).toHaveAttribute('maxlength', '300');
    expect(screen.getByLabelText('故障描述')).toHaveAttribute('maxlength', '5000');
    await user.type(title, ticket.title);
    expect(screen.queryByRole('button', { name: '单独修改描述' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('修改后的描述')).not.toBeInTheDocument();
    const final = screen.getByLabelText('故障描述');
    expect(final).toHaveValue(ticket.originalDescription);
    expect(final).toHaveAttribute('maxlength', '5000');
    fireEvent.change(final, { target: { value: '   ' } });
    await user.click(screen.getByText('提交报修'));
    expect(create).not.toHaveBeenCalled();
    fireEvent.change(final, { target: { value: '灯管有规律地闪烁' } });
    await user.click(screen.getByText('提交报修'));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'door', title: ticket.title, locationText: '东侧',
      originalDescription: '灯管有规律地闪烁', description: '灯管有规律地闪烁', priority: 'NORMAL',
    });
    expect(final).toHaveValue('灯管有规律地闪烁');
  });

  it('keeps adopted AI input internally while allowing edits in the single description field', async () => {
    vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    const create = vi.spyOn(reports, 'create').mockRejectedValue(new Error('offline'));
    const user = await fill();
    await startAssist(user);
    await user.click(await screen.findByText('采用草稿'));
    const description = screen.getByLabelText('故障描述');
    expect(description).toHaveValue(suggestion.draft!.description);
    fireEvent.change(description, { target: { value: '靠窗的第二盏灯持续闪烁' } });
    await user.click(screen.getByRole('button', { name: '提交报修' }));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'light', title: suggestion.draft!.title, locationText: suggestion.draft!.locationText,
      originalDescription: ticket.originalDescription, description: '靠窗的第二盏灯持续闪烁', priority: 'NORMAL',
    });
    expect(description).toHaveValue('靠窗的第二盏灯持续闪烁');
    expect(screen.queryByLabelText('修改后的描述')).not.toBeInTheDocument();
  });

  it('shows public fault information but no identities or attachments on followed summaries and paginates within the followed scope', async () => {
    const first = { ...ticket, following: true, attachmentIds: ['private'] };
    const following = vi.spyOn(reports, 'summaries')
      .mockResolvedValueOnce({ ...page(first), totalPages: 2, totalElements: 21 })
      .mockResolvedValueOnce({ ...page({ ...summary, following: true }), page: 1, totalPages: 2, totalElements: 21 });
    const user = open('/reports/following');
    expect(await screen.findByText('待领取')).toBeVisible();
    expect(screen.getByRole('heading', { name: ticket.title })).toBeVisible();
    expect(screen.getByText(ticket.locationText)).toBeVisible();
    expect(screen.getByText(ticket.description)).toBeVisible();
    expect(screen.queryByText(ticket.reporterName)).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /图片/ })).not.toBeInTheDocument();
    await user.click(screen.getByText('下一页'));
    expect(await screen.findByText('处理中')).toBeVisible();
    expect(following).toHaveBeenLastCalledWith(new URLSearchParams('page=1'), true, expect.anything());
  });

  it('shows the public title, description and exact location without exposing private ticket fields', async () => {
    const response = { ...ticket, following: true, attachmentIds: ['photo'] };
    vi.spyOn(reports, 'summary').mockResolvedValue(response);
    open('/reports/summaries/mine');
    expect(await screen.findByText('图书馆 · 东侧')).toBeVisible();
    expect(screen.queryByText('故障摘要')).not.toBeInTheDocument();
    expect(screen.getByText(ticket.title)).toBeVisible();
    expect(screen.getByText(ticket.description)).toBeVisible();
    expect(screen.queryByText(ticket.reporterName)).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /图片|验收/ })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('补充说明')).not.toBeInTheDocument();
  });

  it.each(['list', 'detail'])('returns to a valid filtered page after unfollowing the final row from %s', async source => {
    const last = { ...summary, following: true };
    let removed = false;
    vi.spyOn(reports, 'summary').mockResolvedValue(last);
    vi.spyOn(reports, 'follow').mockImplementation(async () => { removed = true; });
    const summaries = vi.spyOn(reports, 'summaries').mockImplementation(async params => {
      if (params.get('page') === '0') return { ...page({ ...last, id: 'first', title: '部件松脱' }), size: 1 };
      return { items: removed ? [] : [last], page: 1, size: 1, totalPages: removed ? 1 : 2, totalElements: removed ? 1 : 2 };
    });
    const user = open('/reports/following?status=IN_PROGRESS&sort=createdAt,desc&size=1&page=1');
    await screen.findByText('照明异常');
    if (source === 'detail') {
      await user.click(screen.getByText('照明异常'));
      await screen.findByText('故障详情');
    }
    await user.click(screen.getByText('取消关注'));
    if (source === 'detail') {
      await screen.findByText('关注工单');
      await user.click(screen.getByText(/返回列表/));
    }
    expect(await screen.findByText('部件松脱')).toBeVisible();
    expect(summaries).toHaveBeenLastCalledWith(
      new URLSearchParams('status=IN_PROGRESS&sort=createdAt,desc&size=1&page=0'), true, expect.anything());
    expect(screen.queryByText('还没有关注工单')).not.toBeInTheDocument();
  });

  it('corrects an empty out-of-range page once, even when all follows are gone', async () => {
    const summaries = vi.spyOn(reports, 'summaries').mockImplementation(async params => ({
      items: [], page: Number(params.get('page')), size: 20, totalPages: 0, totalElements: 0,
    }));
    open('/reports/following?page=5');
    expect(await screen.findByText('还没有关注工单')).toBeVisible();
    expect(summaries.mock.calls.map(([params]) => params.get('page'))).toEqual(['5', '0']);
    expect(screen.queryByText('上一页')).not.toBeInTheDocument();
  });

  it('browses a safe summary and toggles following without requesting private details', async () => {
    const detail = vi.spyOn(reports, 'detail');
    const follow = vi.spyOn(reports, 'follow').mockResolvedValue(undefined);
    vi.spyOn(reports, 'summaries').mockResolvedValue(page(summary));
    vi.spyOn(reports, 'summary').mockResolvedValue(summary);
    const user = open('/reports/summaries');
    await user.click(await screen.findByText('照明异常'));
    expect(await screen.findByText('故障描述')).toBeVisible();
    await user.click(screen.getByText('关注工单'));
    expect(follow).toHaveBeenLastCalledWith(summary.id, true);
    await user.click(await screen.findByText('取消关注'));
    expect(follow).toHaveBeenLastCalledWith(summary.id, false);
    expect(detail).not.toHaveBeenCalled();
    expect(screen.queryByLabelText('补充说明')).not.toBeInTheDocument();
  });

  it('intersects multi-select filters with local times converted to UTC and retains them during sorting', async () => {
    const mine = vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    vi.spyOn(reports, 'options').mockResolvedValue(options);
    const user = open('/reports/mine?page=1');
    await user.click(screen.getByText('筛选'));
    await user.click(await screen.findByRole('checkbox', { name: '处理中' }));
    await user.click(screen.getByRole('checkbox', { name: '待验收' }));
    await user.click(screen.getByRole('checkbox', { name: '高' }));
    await user.click(screen.getByRole('checkbox', { name: '图书馆' }));
    await user.click(screen.getByRole('checkbox', { name: '照明' }));
    fireEvent.change(screen.getByLabelText('提交时间从'), { target: { value: '2026-12-14T10:00' } });
    fireEvent.change(screen.getByLabelText('截至（不含）'), { target: { value: '2026-12-14T09:00' } });
    await user.click(screen.getByText('应用筛选'));
    expect(screen.getByRole('alert')).toHaveTextContent('结束时间必须晚于开始时间');
    fireEvent.change(screen.getByLabelText('截至（不含）'), { target: { value: '2026-12-14T11:00' } });
    await user.click(screen.getByText('应用筛选'));
    await user.selectOptions(screen.getByLabelText('工单排序'), 'updatedAt,desc');
    const [query] = mine.mock.calls.at(-1)!;
    expect(Object.fromEntries(query)).toEqual({
      status: 'IN_PROGRESS,PENDING_ACCEPTANCE', priority: 'HIGH', areaId: 'lib', categoryId: 'light',
      createdFrom: new Date('2026-12-14T10:00').toISOString(), createdTo: new Date('2026-12-14T11:00').toISOString(),
      sort: 'updatedAt,desc', page: '0',
    });
  });

  it('opens own details and reloads the last comment page without changing ticket status', async () => {
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    const added = { id: '1', ticketId: ticket.id, authorId: 'user', authorName: '报修同学', content: '修好了', mine: true, createdAt: ticket.createdAt, attachmentIds: [] };
    const comments = vi.spyOn(reports, 'comments')
      .mockResolvedValueOnce({ ...page({ ...added, id: 'old', content: '请补充位置', mine: false }), size: 1 })
      .mockResolvedValueOnce({ ...page(added), size: 1, page: 1, totalPages: 2, totalElements: 2 });
    const comment = vi.spyOn(reports, 'comment').mockResolvedValue(added);
    const user = open('/reports/mine');
    await user.click(await screen.findByText(ticket.title));
    const field = await screen.findByLabelText('补充说明');
    expect(field).toHaveAttribute('maxlength', '5000');
    await user.type(field, '修好了');
    await user.click(screen.getByText('发送补充'));
    expect(comment).toHaveBeenCalledWith(ticket.id, '修好了', undefined);
    expect(await screen.findByText('修好了')).toBeVisible();
    expect(comments).toHaveBeenLastCalledWith(ticket.id, 1, expect.anything());
    expect(screen.getByText('待领取')).toBeVisible();
  });

  it('finds a comment pushed onto a new page by a concurrent reply and only retries the read', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    const added = { id: '21', ticketId: ticket.id, authorId: 'user', authorName: '报修同学', content: '在东侧窗边', mine: true, createdAt: ticket.createdAt, attachmentIds: [] };
    const items = Array.from({ length: 20 }, (_, i) => ({
      ...added, id: String(i + 1), authorId: 'other', authorName: '维修人员', mine: false, content: `留言 ${i + 1}`,
    }));
    const first = { ...emptyComments, items, totalElements: 21, totalPages: 2 };
    const comment = vi.spyOn(reports, 'comment').mockResolvedValue(added);
    const comments = vi.spyOn(reports, 'comments')
      .mockResolvedValueOnce({ ...first, items: items.slice(0, 19), totalElements: 19, totalPages: 1 })
      .mockResolvedValueOnce(first)
      .mockRejectedValueOnce(new Error('offline'))
      .mockImplementation(async (_, page) => page === 0 ? first : { ...first, page, items: [added] });
    const user = open('/reports/mine/mine');
    await user.type(await screen.findByLabelText('补充说明'), added.content);
    await user.click(screen.getByText('发送补充'));
    await user.click(await screen.findByText('重新加载'));
    expect(await screen.findByText(added.content)).toBeVisible();
    expect(screen.getByText('2 / 2')).toBeVisible();
    expect(screen.getByLabelText('补充说明')).toHaveValue('');
    expect(comment).toHaveBeenCalledOnce();
    expect(comments).toHaveBeenLastCalledWith(ticket.id, 1, expect.anything());
    await user.click(screen.getByText('上一页'));
    expect(await screen.findByText('留言 20')).toBeVisible();
    expect(screen.getByText('1 / 2')).toBeVisible();
  });

  it('allows a former assignee to read paged history without granting comment rights', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue({ ...ticket, canComment: false });
    const comment = { id: 'msg', ticketId: ticket.id, authorId: 'other', authorName: '维修人员', content: '第一条', mine: false, createdAt: ticket.createdAt, attachmentIds: [] };
    vi.spyOn(reports, 'comments').mockResolvedValueOnce({ ...page(comment), size: 1, totalPages: 2, totalElements: 2 })
      .mockResolvedValueOnce({ ...page({ ...comment, id: 'msg2', content: '第二条' }), page: 1, size: 1, totalPages: 2, totalElements: 2 });
    const user = open('/reports/mine/mine');
    expect(await screen.findByText('第一条')).toBeVisible();
    await user.click(screen.getByText('下一页'));
    expect(await screen.findByText('第二条')).toBeVisible();
    expect(screen.queryByLabelText('补充说明')).not.toBeInTheDocument();
  });
});

describe('报修和沟通图片', () => {
  const MiB = 1024 * 1024;
  const photo = (name: string, size = 1, type = 'image/png') =>
    Object.defineProperty(new File(['x'], name, { type }), 'size', { value: size });
  const upload = (file: File, id: string) => ({ id, originalName: file.name, mediaType: file.type, sizeBytes: file.size });
  const choose = (...files: File[]) => fireEvent.change(screen.getByLabelText('选择现场图片'), { target: { files } });
  const submit = () => screen.getByRole('button', { name: '提交报修' });
  beforeEach(() => {
    vi.stubGlobal('URL', class extends URL {
      static createObjectURL = vi.fn(() => 'blob:local');
      static revokeObjectURL = vi.fn();
    });
  });
  afterEach(() => vi.unstubAllGlobals());

  it('does not contact file storage when sending text alone', async () => {
    const uploadFiles = vi.spyOn(files, 'uploadFiles');
    vi.spyOn(reports, 'create').mockResolvedValue(ticket);
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await user.click(submit());
    expect(await screen.findByLabelText('补充说明')).toBeVisible();
    expect(uploadFiles).not.toHaveBeenCalled();
  });

  it('checks the combined selection and permits the exact per-image, total and count limits', async () => {
    const uploadFiles = vi.spyOn(files, 'uploadFiles').mockResolvedValue([]);
    await fill();
    choose(photo('x.svg', 1, 'image/svg+xml'));
    expect(screen.getByRole('alert')).toHaveTextContent('仅支持 JPEG、PNG 和 WebP');
    choose(photo('empty.png', 0));
    expect(screen.getByRole('alert')).toHaveTextContent('图片内容为空');
    choose(photo('large.png', 50 * MiB + 1));
    expect(screen.getByRole('alert')).toHaveTextContent('单张图片不能超过 50 MiB');
    choose(photo('one.webp', 50 * MiB, 'image/webp'));
    choose(photo('two.jpg', 50 * MiB, 'image/jpeg'));
    choose(photo('three.png'));
    expect(screen.getByRole('alert')).toHaveTextContent('图片合计不能超过 100 MiB');
    expect(screen.getByAltText('one.webp')).toBeVisible();
    expect(screen.getByAltText('two.jpg')).toBeVisible();
    expect(screen.queryByAltText('three.png')).not.toBeInTheDocument();
    const extras = ['a.png', 'b.png', 'c.png', 'd.png'].map(name => photo(name));
    choose(...extras);
    expect(screen.getByRole('alert')).toHaveTextContent('最多添加 5 张图片');
    fireEvent.click(screen.getByRole('button', { name: '移除 one.webp' }));
    expect(URL.revokeObjectURL).toHaveBeenCalledOnce();
    choose(...extras);
    expect(screen.getByRole('button', { name: /添加图片（5\/5）/ })).toBeDisabled();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(uploadFiles).not.toHaveBeenCalled();
  });

  it('keeps text and previews after a failed upload and allows an explicit text-only retry', async () => {
    const uploadFiles = vi.spyOn(files, 'uploadFiles').mockRejectedValue(new Error('private server details'));
    const create = vi.spyOn(reports, 'create').mockResolvedValue(ticket);
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    choose(photo('bad.png'));
    await user.click(submit());
    expect(await screen.findByRole('alert')).toHaveTextContent('图片上传失败');
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByAltText('bad.png')).toBeVisible();
    expect(create).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: '移除 bad.png' }));
    await user.click(submit());
    expect(await screen.findByText(/报修已提交/)).toBeVisible();
    expect(uploadFiles).toHaveBeenCalledOnce();
    expect(create.mock.calls[0][0]).not.toHaveProperty('attachmentIds');
  });

  it('keeps images local during AI checks and reuses only the retained uploaded IDs on retry', async () => {
    const a = photo('a.png'), b = photo('b.png'), c = photo('c.png');
    const uploadFiles = vi.spyOn(files, 'uploadFiles')
      .mockResolvedValueOnce([upload(a, 'a'), upload(b, 'b')]).mockResolvedValueOnce([upload(c, 'c')]);
    const assist = vi.spyOn(reports, 'assist').mockResolvedValue(suggestion);
    const created = { ...ticket, attachmentIds: ['b', 'c'] };
    const create = vi.spyOn(reports, 'create').mockRejectedValueOnce(new Error()).mockResolvedValueOnce(created);
    vi.spyOn(reports, 'detail').mockResolvedValue(created);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    choose(a, b);
    await startAssist(user);
    expect(assist).toHaveBeenCalledWith({ areaId: 'lib', originalDescription: ticket.originalDescription, locationText: '' }, expect.anything());
    expect(uploadFiles).not.toHaveBeenCalled();
    await user.click(submit());
    expect(await screen.findByRole('alert')).toBeVisible();
    expect(create.mock.calls[0][0].attachmentIds).toEqual(['a', 'b']);
    await user.click(screen.getByRole('button', { name: '移除 a.png' }));
    choose(c);
    await user.click(submit());
    expect(uploadFiles.mock.calls).toEqual([[[a, b]], [[c]]]);
    expect(create.mock.calls[1][0].attachmentIds).toEqual(['b', 'c']);
    expect(await screen.findByRole('link', { name: '下载图片 1' })).toHaveAttribute('href', '/api/v1/tickets/mine/attachments/b');
  });

  it('does not create a ticket if the reporter leaves the form while images are uploading', async () => {
    const pending = deferred<files.UploadedFile[]>();
    vi.spyOn(files, 'uploadFiles').mockReturnValue(pending.promise);
    const create = vi.spyOn(reports, 'create');
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    const user = await fill();
    const file = photo('light.png');
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    choose(file);
    await user.click(submit());
    expect(screen.getByRole('button', { name: '移除 light.png' })).toBeDisabled();
    await user.click(screen.getByRole('link', { name: '我的工单' }));
    await act(async () => pending.resolve([upload(file, 'image')]));
    expect(create).not.toHaveBeenCalled();
    expect(URL.revokeObjectURL).toHaveBeenCalledOnce();
  });

  it('separates submitted photos from the current repair photos on the reporter detail', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue({
      ...ticket, status: 'PENDING_ACCEPTANCE', attachmentIds: ['initial'], pendingRepairResultId: 'result',
      pendingRepairResult: { id: 'result', ticketId: ticket.id, submittedById: 'tech', submittedByName: '维修人员', description: '已更换',
        createdAt: ticket.updatedAt, attachmentIds: ['after'] },
    });
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    open('/reports/mine/mine');
    for (const [name, id] of [['报修图片附件', 'initial'], ['维修结果图片附件', 'after']]) {
      const links = await screen.findByRole('list', { name });
      expect(within(links).getByRole('link', { name: '下载图片 1' }))
        .toHaveAttribute('href', `/api/v1/tickets/mine/attachments/${id}`);
    }
  });

  it('shows the first deadline reminder on my ticket list', async () => {
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    open('/reports/mine');
    expect(await screen.findByText(/之后每 1 小时提醒区域管理员/)).toBeVisible();
  });

  it('explains the first deadline reminder on my ticket detail', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    open('/reports/mine/mine');
    expect(await screen.findByText('到期提醒')).toBeVisible();
    expect(document.querySelector('.reminder-hint')).toHaveTextContent('之后每 1 小时提醒区域管理员');
  });

  it('only requests a ticket photo on preview and lets the user retry a failed load', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue({ ...ticket, attachmentIds: ['photo'] });
    vi.spyOn(reports, 'comments').mockResolvedValue(emptyComments);
    const user = open('/reports/mine/mine');
    const preview = await screen.findByRole('button', { name: '预览图片 1' });
    const title = '报修图片附件 · 图片 1';
    expect(screen.queryByAltText(title)).not.toBeInTheDocument();
    await user.click(preview);
    const photo = await screen.findByAltText(title);
    expect(photo).toHaveAttribute('src', '/api/v1/tickets/mine/attachments/photo');
    fireEvent.error(photo);
    expect(await screen.findByRole('alert')).toHaveTextContent('无法查看这张图片');
    await user.keyboard('{Escape}');
    await user.click(preview);
    const retry = await screen.findByAltText(title);
    fireEvent.load(retry);
    await waitFor(() => expect(retry).toBeVisible());
  });

  it('keeps failed comments, clears sent previews and links only the files returned with a comment', async () => {
    const file = photo('detail.png');
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    const added = { id: '1', ticketId: ticket.id, authorId: 'user', authorName: '报修同学', content: '窗边', mine: true, createdAt: ticket.createdAt, attachmentIds: ['detail'] };
    vi.spyOn(reports, 'comments').mockResolvedValueOnce(emptyComments).mockResolvedValueOnce(page(added));
    const send = vi.spyOn(reports, 'comment').mockResolvedValue(added);
    vi.spyOn(files, 'uploadFiles').mockRejectedValueOnce(new Error()).mockResolvedValueOnce([upload(file, 'detail')]);
    const user = open('/reports/mine/mine');
    await user.type(await screen.findByLabelText('补充说明'), added.content);
    choose(file);
    await user.click(screen.getByText('发送补充'));
    expect(await screen.findByRole('alert')).toHaveTextContent('图片上传失败');
    expect(screen.getByLabelText('补充说明')).toHaveValue(added.content);
    expect(send).not.toHaveBeenCalled();
    await user.click(screen.getByText('发送补充'));
    expect(await screen.findByRole('link', { name: '下载图片 1' })).toHaveAttribute('href', '/api/v1/tickets/mine/attachments/detail');
    expect(send).toHaveBeenCalledExactlyOnceWith(ticket.id, added.content, ['detail']);
    expect(screen.queryByAltText(file.name)).not.toBeInTheDocument();
    expect(screen.getByLabelText('补充说明')).toHaveValue('');
  });

  it('shows plain form copy without disclaimers or developer explanations', async () => {
    await fill();
    for (const text of [/报修须知/, /报修指南/, /遇到危险/, /外部 AI/, /仅比对/, /正式描述/]) {
      expect(screen.queryByText(text)).not.toBeInTheDocument();
    }
  });

  it('guides an empty following list back to browsing tickets', async () => {
    vi.spyOn(reports, 'summaries').mockResolvedValue({
      items: [], page: 0, size: 20, totalElements: 0, totalPages: 0,
    } satisfies Page<TicketSummary>);
    open('/reports/following');
    expect(await screen.findByRole('heading', { name: '还没有关注工单' })).toBeVisible();
    expect(screen.getByRole('link', { name: /去浏览工单/ })).toHaveAttribute('href', '/reports/summaries');
  });
});
