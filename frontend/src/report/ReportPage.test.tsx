import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ConfigProvider } from 'antd';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { ReportError, reports } from './api';
import ReportPage from './ReportPage';
import type { Page, Suggestion, Summary, Ticket } from './types';

const options = {
  areas: [{ id: 'lib', name: '图书馆' }],
  categories: [{ id: 'light', name: '照明' }, { id: 'door', name: '门窗' }],
};
const summary: Summary = {
  id: 'existing', areaName: '图书馆', categoryName: '照明', status: 'IN_PROGRESS', createdAt: '2026-12-01T09:30:00Z',
};
const ticket: Ticket = {
  ...summary, id: 'mine', status: 'UNCLAIMED', areaId: 'lib', categoryId: 'light', title: '灯管闪烁',
  originalDescription: '阅览室灯闪', locationText: '东侧',
};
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
    const input = { areaId: 'lib', categoryId: 'floor', originalDescription: '地砖松动', locationText: '一楼入口', title: '' };
    const created = { ...ticket, ...input, categoryName: '地面' };
    vi.spyOn(reports, 'options').mockResolvedValue({ ...options, categories });
    const create = vi.spyOn(reports, 'create').mockResolvedValue(created);
    vi.spyOn(reports, 'detail').mockResolvedValue({ ticket: created, comments: [] });
    const user = open();
    await user.selectOptions(await screen.findByRole('combobox', { name: '所在区域' }), input.areaId);
    expect(screen.queryByRole('radio')).not.toBeInTheDocument();
    await user.selectOptions(screen.getByRole('combobox', { name: '维修类别' }), screen.getByRole('option', { name: '地面' }));
    await user.type(screen.getByLabelText('具体位置'), input.locationText);
    await user.type(screen.getByLabelText('故障描述'), input.originalDescription);
    expect(screen.getByText('必填项 4 / 4')).toBeVisible();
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
    expect(follow).toHaveBeenCalledWith('existing');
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
    vi.spyOn(reports, 'detail').mockResolvedValue({ ticket, comments: [] });
    const user = await fill();
    await user.click(screen.getByText('生成草稿并查重'));
    await user.type(screen.getByLabelText('具体位置'), '窗边');
    await act(async () => first.resolve(suggestion));
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
    await user.click(screen.getByText('生成草稿并查重'));
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText(/报修已提交/)).toBeVisible();
    await act(async () => second.resolve(suggestion));
    expect(create).toHaveBeenCalledExactlyOnceWith({
      areaId: 'lib', categoryId: 'door', title: '', originalDescription: '阅览室灯闪', locationText: '东侧窗边',
    });
    expect(screen.queryByText('采用草稿')).not.toBeInTheDocument();
  });

  it('does not redirect a new form when an earlier submission finishes', async () => {
    const pending = deferred<Ticket>();
    const create = vi.spyOn(reports, 'create').mockReturnValue(pending.promise);
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    const detail = vi.spyOn(reports, 'detail').mockResolvedValue({ ticket, comments: [] });
    const user = await fill();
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
    await user.click(screen.getByText('生成草稿并查重'));
    expect(await screen.findByText(/AI 暂不可用/)).toBeVisible();
    await user.click(screen.getByText('提交报修'));
    expect(await screen.findByText('类别已失效')).toBeVisible();
    expect(screen.getByLabelText('故障描述')).toHaveValue(ticket.originalDescription);
    expect(screen.getByLabelText('具体位置')).toHaveValue('东侧');
  });

  it('shows only follow summaries, including on a different page', async () => {
    const following = vi.spyOn(reports, 'following')
      .mockResolvedValueOnce({ ...page(ticket), totalPages: 2, totalElements: 21 })
      .mockResolvedValueOnce({ ...page(summary), page: 1, totalPages: 2, totalElements: 21 });
    const user = open('/reports/following');
    expect(await screen.findByText('待领取')).toBeVisible();
    expect(screen.queryByText(ticket.title)).not.toBeInTheDocument();
    expect(screen.queryByText(ticket.originalDescription)).not.toBeInTheDocument();
    await user.click(screen.getByText('下一页'));
    expect(await screen.findByText('处理中')).toBeVisible();
    expect(following).toHaveBeenLastCalledWith(1, expect.anything());
  });

  it('opens own details and appends a comment without changing the ticket status', async () => {
    vi.spyOn(reports, 'mine').mockResolvedValue(page(ticket));
    vi.spyOn(reports, 'detail').mockResolvedValue({ ticket, comments: [] });
    const comment = vi.spyOn(reports, 'comment').mockResolvedValue({ id: '1', text: '修好了', mine: true, createdAt: ticket.createdAt });
    const user = open('/reports/mine');
    await user.click(await screen.findByText(ticket.title));
    await user.type(await screen.findByLabelText('补充说明'), '修好了');
    await user.click(screen.getByText('发送补充'));
    expect(comment).toHaveBeenCalledWith(ticket.id, '修好了');
    expect(await screen.findByText('修好了')).toBeVisible();
    expect(screen.getByText('待领取')).toBeVisible();
  });
});
