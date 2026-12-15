import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ConfigProvider } from 'antd';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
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
  ...metadata, id: 'existing', status: 'IN_PROGRESS', following: false, safeSummary: '照明异常',
};
const ticket: TicketDetail = {
  ...metadata, id: 'mine', status: 'UNCLAIMED', title: '灯管闪烁', reporterId: 'user', version: 0,
  originalDescription: '阅览室灯闪', description: '阅览室灯闪', locationText: '东侧', canComment: true,
  pendingRepairResultId: null, pendingRepairResult: null, attachmentIds: [], assigneeId: null,
};
const emptyComments: Page<Comment> = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
const suggestion: Suggestion = {
  available: true, draft: { title: '阅览室照明异常', categoryId: 'light', locationText: '阅览室东侧' },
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
    const input = { areaId: 'lib', categoryId: 'floor', originalDescription: '地砖松动', description: '地砖松动', locationText: '一楼入口', title: '地砖维修' };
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

  it('opens and closes the repair guide without submitting or clearing the draft', async () => {
    const create = vi.spyOn(reports, 'create');
    const user = await fill();
    await user.type(screen.getByLabelText(/工单标题/), '东侧门窗松动');
    await user.click(screen.getByRole('button', { name: '报修指南' }));
    await waitFor(() => expect(screen.getByRole('dialog', { name: '报修指南' })).toBeVisible());
    expect(screen.getByText('哪些问题可以报修？')).toBeVisible();
    await user.click(screen.getByRole('button', { name: /关闭|close/i }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(screen.getByRole('combobox', { name: '所在区域' })).toHaveValue('lib');
    expect(screen.getByRole('radio', { name: '门窗' })).toBeChecked();
    expect(screen.getByLabelText('具体位置')).toHaveValue(ticket.locationText);
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('东侧门窗松动');
    expect(create).not.toHaveBeenCalled();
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
    await user.click(screen.getByText('生成草稿并查重'));
    expect(assist).toHaveBeenCalledWith({ areaId: 'lib', originalDescription: '阅览室灯闪', locationText: '东侧' }, expect.anything());
    expect(await screen.findByText(/请确认楼层/)).toBeVisible();
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
    await user.click(screen.getByText('关注这张工单'));
    expect(follow).toHaveBeenCalledWith('existing', true);
    expect(await screen.findByText(/已关注/)).toBeVisible();
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText('具体位置')).toHaveValue('阅览室东侧');
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('阅览室照明异常');
    expect(screen.getByRole('radio', { name: '照明' })).toBeChecked();
    expect(create).not.toHaveBeenCalled();
  });

  it('retries a failed request and keeps manual fields when draft values are missing or obsolete', async () => {
    vi.spyOn(reports, 'assist').mockRejectedValueOnce(new Error('timeout')).mockResolvedValueOnce({
      ...suggestion, draft: { title: '需要维修', locationText: '', categoryId: 'removed' },
    });
    const user = await fill();
    await user.click(screen.getByText('生成草稿并查重'));
    await user.click(await screen.findByText('重新检查'));
    await user.click(await screen.findByText('采用草稿'));
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('需要维修');
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
    expect(screen.getByRole('radio', { name: '门窗' })).toBeChecked();
    expect(screen.getByLabelText('具体位置')).toHaveFocus();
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
    await user.click(screen.getByText('生成草稿并查重'));
    await user.type(screen.getByLabelText('具体位置'), '窗边');
    await act(async () => first.resolve(suggestion));
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
    await user.click(screen.getByText('生成草稿并查重'));
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText(/报修已提交/)).toBeVisible();
    await act(async () => second.resolve(suggestion));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'door', title: ticket.title, description: '阅览室灯闪', originalDescription: '阅览室灯闪', locationText: '东侧窗边',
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
    await user.click(screen.getByText('生成草稿并查重'));
    expect(await screen.findByText('查重暂不可用，仍可采用草稿或手动提交。')).toBeVisible();
    expect(screen.queryByText(/暂无可显示的相似工单/)).not.toBeInTheDocument();
    await user.click(screen.getByText('采用草稿'));
    expect(screen.getByLabelText(/工单标题/)).toHaveValue('阅览室照明异常');
    await user.click(screen.getByText('生成草稿并查重'));
    expect(await screen.findByText(/暂无可显示的相似工单/)).toBeVisible();
    expect(screen.queryByText(/查重暂不可用/)).not.toBeInTheDocument();
  });

  it('preserves the manual form through unavailable assistance and failed submission', async () => {
    vi.spyOn(reports, 'assist').mockResolvedValue({ ...suggestion, available: false });
    vi.spyOn(reports, 'create').mockRejectedValue(new ReportError(400, 'VALIDATION_FAILED', '类别已失效'));
    const user = await fill();
    await user.type(screen.getByLabelText('工单标题'), ticket.title);
    await user.click(screen.getByText('生成草稿并查重'));
    expect(await screen.findByText(/AI 暂不可用/)).toBeVisible();
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText('类别已失效')).toBeVisible();
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
  });

  it('preserves the original input alongside a separately confirmed description and enforces text limits', async () => {
    const create = vi.spyOn(reports, 'create').mockRejectedValue(new Error('network error'));
    const user = await fill();
    const title = screen.getByLabelText('工单标题');
    expect(title).toHaveAttribute('maxlength', '100');
    expect(screen.getByLabelText('具体位置')).toHaveAttribute('maxlength', '300');
    expect(screen.getByLabelText('故障描述')).toHaveAttribute('maxlength', '5000');
    await user.type(title, ticket.title);
    await user.click(screen.getByText('单独编辑正式描述'));
    const final = screen.getByLabelText('正式描述');
    expect(final).toHaveValue(ticket.originalDescription);
    expect(final).toHaveAttribute('maxlength', '5000');
    fireEvent.change(final, { target: { value: '   ' } });
    await user.click(screen.getByText('提交报修'));
    expect(create).not.toHaveBeenCalled();
    fireEvent.change(final, { target: { value: '灯管有规律地闪烁' } });
    await user.click(screen.getByText('提交报修'));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'door', title: ticket.title, locationText: '东侧',
      originalDescription: ticket.originalDescription, description: '灯管有规律地闪烁',
    });
    expect(final).toHaveValue('灯管有规律地闪烁');
  });

  it('shows only safe fields on followed summaries and paginates within the followed scope', async () => {
    const first = { ...ticket, safeSummary: null, following: true };
    const following = vi.spyOn(reports, 'summaries')
      .mockResolvedValueOnce({ ...page(first), totalPages: 2, totalElements: 21 })
      .mockResolvedValueOnce({ ...page({ ...summary, following: true }), page: 1, totalPages: 2, totalElements: 21 });
    const user = open('/reports/following');
    expect(await screen.findByText('待领取')).toBeVisible();
    expect(screen.queryByText(ticket.title)).not.toBeInTheDocument();
    expect(screen.queryByText(ticket.originalDescription)).not.toBeInTheDocument();
    await user.click(screen.getByText('下一页'));
    expect(await screen.findByText('处理中')).toBeVisible();
    expect(following).toHaveBeenLastCalledWith(new URLSearchParams('page=1'), true, expect.anything());
  });

  it('browses a safe summary and toggles following without requesting private details', async () => {
    const detail = vi.spyOn(reports, 'detail');
    const follow = vi.spyOn(reports, 'follow').mockResolvedValue(undefined);
    vi.spyOn(reports, 'summaries').mockResolvedValue(page(summary));
    vi.spyOn(reports, 'summary').mockResolvedValue(summary);
    const user = open('/reports/summaries');
    await user.click(await screen.findByText('照明异常'));
    expect(await screen.findByText('故障摘要')).toBeVisible();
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
    const added = { id: '1', ticketId: ticket.id, authorId: 'user', content: '修好了', mine: true, createdAt: ticket.createdAt, attachmentIds: [] };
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
    expect(comment).toHaveBeenCalledWith(ticket.id, '修好了');
    expect(await screen.findByText('修好了')).toBeVisible();
    expect(comments).toHaveBeenLastCalledWith(ticket.id, 1, expect.anything());
    expect(screen.getByText('待领取')).toBeVisible();
  });

  it('finds a comment pushed onto a new page by a concurrent reply and only retries the read', async () => {
    vi.spyOn(reports, 'detail').mockResolvedValue(ticket);
    const added = { id: '21', ticketId: ticket.id, authorId: 'user', content: '在东侧窗边', mine: true, createdAt: ticket.createdAt, attachmentIds: [] };
    const items = Array.from({ length: 20 }, (_, i) => ({
      ...added, id: String(i + 1), authorId: 'other', mine: false, content: `留言 ${i + 1}`,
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
    const comment = { id: 'msg', ticketId: ticket.id, authorId: 'other', content: '第一条', mine: false, createdAt: ticket.createdAt, attachmentIds: [] };
    vi.spyOn(reports, 'comments').mockResolvedValueOnce({ ...page(comment), size: 1, totalPages: 2, totalElements: 2 })
      .mockResolvedValueOnce({ ...page({ ...comment, id: 'msg2', content: '第二条' }), page: 1, size: 1, totalPages: 2, totalElements: 2 });
    const user = open('/reports/mine/mine');
    expect(await screen.findByText('第一条')).toBeVisible();
    await user.click(screen.getByText('下一页'));
    expect(await screen.findByText('第二条')).toBeVisible();
    expect(screen.queryByLabelText('补充说明')).not.toBeInTheDocument();
  });
});
