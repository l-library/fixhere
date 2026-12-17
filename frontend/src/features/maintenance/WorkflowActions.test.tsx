import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ReportError } from '../reporting/api';
import type { Me } from '../identity/api';
import type { TicketDetail } from '../reporting/types';
import { WorkflowActions } from './WorkflowActions';
import { maintenance, type State } from './api';

vi.mock('./api', () => ({ maintenance: {
  claim: vi.fn(), assign: vi.fn(), repair: vi.fn(), upload: vi.fn(), accept: vi.fn(), priority: vi.fn(), candidates: vi.fn(),
} }));
const ticket: TicketDetail = {
  id: 'ticket', reporterId: 'reporter', reporterName: '报修同学', areaId: 'area', areaName: '测试区域', categoryId: 'category', categoryName: '照明',
  title: '灯光故障', originalDescription: '灯光闪烁', description: '灯光闪烁', locationText: '走廊',
  status: 'UNCLAIMED', priority: 'NORMAL', assigneeId: null, assigneeName: null, version: 7,
  createdAt: '2026-12-16T00:00:00Z', updatedAt: '2026-12-16T00:00:00Z', attachmentIds: [], firstReminderAt: '2026-12-16T04:00:00Z',
  pendingRepairResultId: null, pendingRepairResult: null, canComment: true,
};
const me: Me = { id: 'tech', username: 'tech', displayName: '维修人员', roles: ['TECHNICIAN'],
  repairScopes: [{ areaId: 'area', categoryId: 'category' }], managedAreaIds: [] };
const pending: TicketDetail = { ...ticket, status: 'PENDING_ACCEPTANCE', assigneeId: 'tech', assigneeName: '维修人员', pendingRepairResultId: 'current-result',
  pendingRepairResult: { id: 'current-result', ticketId: 'ticket', submittedById: 'tech', submittedByName: '维修人员', description: '本轮修复', createdAt: ticket.updatedAt, attachmentIds: [] } };

const savedState: State = { id: 'ticket', status: 'CLOSED', priority: 'NORMAL', assigneeId: 'tech',
  pendingRepairResultId: null, version: 8, updatedAt: ticket.updatedAt, repairResultId: null };

beforeEach(() => {
  vi.resetAllMocks();
  vi.mocked(maintenance.candidates).mockResolvedValue({ items: [{ id: 'target', displayName: '候选人员' }], page: 0, size: 20, totalElements: 1, totalPages: 1 });
});
describe('维修操作', () => {
  it('does not infer Cartesian scopes or ticket privileges from system administration', () => {
    const { rerender } = render(<MemoryRouter><WorkflowActions ticket={ticket} me={{ ...me, repairScopes: [
      { areaId: 'area', categoryId: 'other' }, { areaId: 'other', categoryId: 'category' },
    ] }} active onSaved={vi.fn()} /></MemoryRouter>);
    expect(screen.queryByRole('button', { name: '领取工单' })).not.toBeInTheDocument();
    rerender(<MemoryRouter><WorkflowActions ticket={ticket} me={{ ...me, roles: ['SYSTEM_ADMIN'] }} active onSaved={vi.fn()} /></MemoryRouter>);
    expect(screen.queryByRole('button', { name: '领取工单' })).not.toBeInTheDocument();
    expect(screen.queryByRole('form', { name: '指派或转派' })).not.toBeInTheDocument();
  });
  it('forbids self acceptance even with reporter and manager roles', () => {
    render(<MemoryRouter><WorkflowActions ticket={{ ...pending, reporterId: 'tech' }} me={{ ...me, roles: ['TECHNICIAN', 'AREA_ADMIN'], managedAreaIds: ['area'] }} active onSaved={vi.fn()} /></MemoryRouter>);
    expect(screen.getByText('自己的维修结果只能由他人验收。')).toBeVisible();
    expect(screen.queryByRole('form', { name: '验收维修结果' })).not.toBeInTheDocument();
  });
  it('preserves repair text and does not replay a stale write', async () => {
    vi.mocked(maintenance.repair).mockRejectedValue(new ReportError(409, 'STALE_TICKET_VERSION', '工单已变化，请先核对。'));
    const saved = vi.fn();
    render(<MemoryRouter><WorkflowActions ticket={{ ...ticket, assigneeId: me.id, status: 'IN_PROGRESS' }} me={me} active onSaved={saved} /></MemoryRouter>);
    fireEvent.change(screen.getByLabelText('维修说明'), { target: { value: '已检查电路，尚未发送成功' } });
    fireEvent.click(screen.getByRole('button', { name: '提交维修结果' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('工单已变化');
    expect(screen.getByLabelText('维修说明')).toHaveValue('已检查电路，尚未发送成功');
    expect(maintenance.repair).toHaveBeenCalledExactlyOnceWith('ticket', 7, '已检查电路，尚未发送成功');
    expect(saved).not.toHaveBeenCalled();
  });
  it('uploads repair images before submitting their ids and keeps text recoverable on upload failure', async () => {
    vi.mocked(maintenance.upload).mockResolvedValue([{ id: 'file-1', originalName: '现场.png', mediaType: 'image/png', sizeBytes: 4 }]);
    vi.mocked(maintenance.repair).mockResolvedValue(savedState);
    const saved = vi.fn();
    render(<MemoryRouter><WorkflowActions ticket={{ ...ticket, assigneeId: me.id, status: 'IN_PROGRESS' }} me={me} active onSaved={saved} /></MemoryRouter>);
    fireEvent.change(screen.getByLabelText('维修说明'), { target: { value: '带图修复说明' } });
    const file = new File(['png'], '现场.png', { type: 'image/png' });
    fireEvent.change(screen.getByLabelText('维修图片（可选，最多 5 张）'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: /提交维修结果/ }));
    await waitFor(() => expect(saved).toHaveBeenCalledOnce());
    expect(maintenance.upload).toHaveBeenCalledExactlyOnceWith([file]);
    expect(maintenance.repair).toHaveBeenCalledExactlyOnceWith('ticket', 7, '带图修复说明', ['file-1']);
    await waitFor(() => expect(screen.getByRole('button', { name: /提交维修结果/ })).toBeEnabled());

    vi.mocked(maintenance.upload).mockRejectedValueOnce(new ReportError(413, 'PAYLOAD_TOO_LARGE', '图片过大'));
    vi.mocked(maintenance.repair).mockClear();
    fireEvent.change(screen.getByLabelText('维修图片（可选，最多 5 张）'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: /提交维修结果/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('图片过大');
    expect(screen.getByLabelText('维修说明')).toHaveValue('带图修复说明');
    fireEvent.click(screen.getByRole('button', { name: '清除图片' }));
    fireEvent.click(screen.getByRole('button', { name: /提交维修结果/ }));
    await waitFor(() => expect(maintenance.repair).toHaveBeenCalledExactlyOnceWith('ticket', 7, '带图修复说明'));
  });
  it('requires administrator basis and sends the current pending result and version', async () => {
    vi.mocked(maintenance.accept).mockResolvedValue(savedState);
    const saved = vi.fn();
    render(<MemoryRouter><WorkflowActions ticket={pending} me={{ ...me, id: 'manager', roles: ['AREA_ADMIN'], managedAreaIds: ['area'] }} active onSaved={saved} /></MemoryRouter>);
    const submit = screen.getByRole('button', { name: '确认验收通过' });
    expect(submit).toBeDisabled();
    fireEvent.change(screen.getByLabelText('验收依据 / 退回原因（必填）'), { target: { value: '现场测试正常' } });
    fireEvent.click(submit);
    await waitFor(() => expect(saved).toHaveBeenCalledOnce());
    expect(maintenance.accept).toHaveBeenCalledExactlyOnceWith('ticket', 7, 'current-result', 'ACCEPT', '现场测试正常');
  });
  it('freezes workflow but not an authorized priority edit on inactive references', () => {
    render(<MemoryRouter><WorkflowActions ticket={ticket} me={{ ...me, roles: ['TECHNICIAN', 'AREA_ADMIN'], managedAreaIds: ['area'] }} active={false} onSaved={vi.fn()} /></MemoryRouter>);
    expect(screen.getByRole('alert')).toHaveTextContent('所属区域或类别已停用');
    expect(screen.queryByRole('button', { name: '领取工单' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '保存优先级' })).toBeEnabled();
  });
  it('uses the selected eligible candidate, required reason and current version for assignment', async () => {
    vi.mocked(maintenance.assign).mockResolvedValue({ ...savedState, status: 'IN_PROGRESS' });
    render(<MemoryRouter><WorkflowActions ticket={ticket} me={{ ...me, id: 'manager', roles: ['AREA_ADMIN'], managedAreaIds: ['area'] }} active onSaved={vi.fn()} /></MemoryRouter>);
    await screen.findByRole('option', { name: '候选人员' });
    fireEvent.change(screen.getByLabelText('目标维修人员'), { target: { value: 'target' } });
    fireEvent.change(screen.getByLabelText('指派/转派原因（必填）'), { target: { value: '现场协调' } });
    fireEvent.click(screen.getByRole('button', { name: '确认指派' }));
    await waitFor(() => expect(maintenance.assign).toHaveBeenCalledExactlyOnceWith('ticket', 7, 'target', '现场协调'));
  });
});
