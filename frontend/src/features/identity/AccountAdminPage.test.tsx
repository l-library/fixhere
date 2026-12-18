import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AccountAdminPage } from './AccountAdminPage';
import { identityApi, type AccountSummary } from './api';
import * as locations from '../locations/api';

vi.mock('../reporting/ReportHeader', () => ({ ReportHeader: () => null }));
vi.mock('./AuthContext', () => ({ useAuth: () => ({ me: { id: 'admin' } }) }));

const account: AccountSummary = {
  id: 'existing', username: 'existing', displayName: '张师傅', enabled: true,
  roles: ['TECHNICIAN', 'AREA_ADMIN'], scopes: [{ areaId: 'a', categoryId: 'c' }], managedAreas: ['a'],
};

beforeEach(() => {
  vi.spyOn(identityApi, 'listAccounts').mockResolvedValue([account]);
  vi.spyOn(identityApi, 'getPolicy').mockResolvedValue({ activeTicketLimit: 5 });
  vi.spyOn(locations, 'listAreas').mockResolvedValue([
    { id: 'a', name: '教学楼', enabled: true }, { id: 'b', name: '图书馆', enabled: true },
  ]);
  vi.spyOn(locations, 'listCategories').mockResolvedValue([{ id: 'c', name: '照明', enabled: true }]);
});

async function select(name: string, option: string) {
  fireEvent.mouseDown(await screen.findByRole('combobox', { name }));
  fireEvent.click(await screen.findByText(option, { selector: '.ant-select-item-option-content' }));
}

describe('账号管理', () => {
  it('hides password reset on the current admin but keeps it for other accounts', async () => {
    vi.spyOn(identityApi, 'listAccounts').mockResolvedValue([
      { ...account, id: 'admin', username: 'self' }, account,
    ]);
    render(<AccountAdminPage />);

    const ownRow = (await screen.findByText('self')).closest('tr')!;
    const otherRow = screen.getByText('existing').closest('tr')!;
    expect(within(ownRow).queryByRole('button', { name: '重置密码' })).not.toBeInTheDocument();
    expect(within(otherRow).getByRole('button', { name: '重置密码' })).toBeVisible();
  });

  it('resets another account and shows a success notice', async () => {
    const reset = vi.spyOn(identityApi, 'resetPassword').mockResolvedValue();
    render(<AccountAdminPage />);
    fireEvent.click(await screen.findByRole('button', { name: '重置密码' }));
    const form = screen.getByRole('form', { name: '重置账号密码' });
    fireEvent.change(within(form).getByLabelText('新密码'), { target: { value: 'new-password' } });
    fireEvent.submit(form);

    await waitFor(() => expect(reset).toHaveBeenCalledExactlyOnceWith('existing', 'new-password'));
    expect(await screen.findByText('账号 existing 的密码已重置，该账号所有登录已失效')).toBeVisible();
    expect(within(form).getByLabelText('新密码')).toHaveValue('');
  });

  it('shows scopes only for relevant duties and clears revoked duties before submission', async () => {
    const create = vi.spyOn(identityApi, 'createAccount').mockResolvedValue(account);
    render(<AccountAdminPage />);
    await screen.findByText('existing');
    expect(screen.queryByLabelText('管理区域')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('维修范围（区域 × 类别）')).not.toBeInTheDocument();
    await select('职责', '维修人员');
    await select('维修范围（区域 × 类别）', '图书馆 · 照明');
    fireEvent.keyDown(screen.getByRole('combobox', { name: '职责' }), { key: 'Backspace', code: 'Backspace' });
    await waitFor(() => expect(screen.queryByLabelText('维修范围（区域 × 类别）')).not.toBeInTheDocument());
    fireEvent.change(screen.getByLabelText('用户名'), { target: { value: 'basic' } });
    fireEvent.change(screen.getByLabelText('显示名称'), { target: { value: '普通账号' } });
    fireEvent.change(screen.getByLabelText('初始密码'), { target: { value: 'test-password' } });
    fireEvent.submit(screen.getByRole('form', { name: '创建账号' }));
    await waitFor(() => expect(create).toHaveBeenCalledWith(expect.objectContaining({ roles: [], scopes: [], managedAreas: [] })));
  });

  it('creates an account with exact area/category pairs rather than Select object values', async () => {
    const create = vi.spyOn(identityApi, 'createAccount').mockResolvedValue(account);
    render(<AccountAdminPage />);
    await screen.findByText('existing');
    fireEvent.change(screen.getByLabelText('用户名'), { target: { value: 'newuser' } });
    fireEvent.change(screen.getByLabelText('显示名称'), { target: { value: '新维修人员' } });
    fireEvent.change(screen.getByLabelText('初始密码'), { target: { value: 'test-password' } });
    await select('职责', '维修人员');
    await select('职责', '区域管理员');
    await select('维修范围（区域 × 类别）', '图书馆 · 照明');
    await select('管理区域', '教学楼');
    fireEvent.submit(screen.getByRole('form', { name: '创建账号' }));
    await waitFor(() => expect(create).toHaveBeenCalledExactlyOnceWith({
      username: 'newuser', displayName: '新维修人员', password: 'test-password',
      roles: ['TECHNICIAN', 'AREA_ADMIN'], scopes: [{ areaId: 'b', categoryId: 'c' }], managedAreas: ['a'],
    }));
    expect(await screen.findByText('账号已创建')).toBeVisible();
  });

  it('prefills existing duties, permits revocation and replaces the exact scope and management grants', async () => {
    const replace = vi.spyOn(identityApi, 'replaceDuties').mockResolvedValue(account);
    render(<AccountAdminPage />);
    fireEvent.click(await screen.findByRole('button', { name: '编辑 existing 的职责与范围' }));
    const form = screen.getByRole('form', { name: '编辑账号职责与范围' });
    expect(within(form).getByText('维修人员')).toBeVisible();
    expect(await within(form).findByText('教学楼 · 照明')).toBeVisible();
    expect(within(form).getByText('教学楼')).toBeVisible();
    expect(screen.queryByLabelText('初始密码')).not.toBeInTheDocument();
    await screen.findByRole('combobox', { name: '维修范围（区域 × 类别）' });
    for (const name of ['维修范围（区域 × 类别）', '管理区域', '职责', '职责']) {
      fireEvent.keyDown(screen.getByRole('combobox', { name }), { key: 'Backspace', code: 'Backspace' });
    }
    await select('职责', '区域管理员');
    expect(screen.queryByRole('combobox', { name: '维修范围（区域 × 类别）' })).not.toBeInTheDocument();
    await select('管理区域', '图书馆');
    fireEvent.submit(form);
    await waitFor(() => expect(replace).toHaveBeenCalledExactlyOnceWith('existing', {
      roles: ['AREA_ADMIN'], scopes: [], managedAreas: ['b'],
    }));
    expect(await screen.findByText('账号职责与范围已保存')).toBeVisible();
    const tableRow = screen.getByText('existing').closest('tr');
    expect(tableRow).not.toBeNull();
    expect(within(tableRow!).getByText('维修人员')).toBeVisible();
    expect(within(tableRow!).queryByText('维修职责')).not.toBeInTheDocument();
    expect(within(tableRow!).getByText('教学楼 · 照明')).toBeVisible();
    expect(within(tableRow!).getByText('教学楼')).toBeVisible();
    expect(screen.getByRole('form', { name: '创建账号' })).toBeVisible();
  });

  it('keeps failed edits for retry and can revoke all grants with empty arrays', async () => {
    const replace = vi.spyOn(identityApi, 'replaceDuties')
      .mockRejectedValueOnce(new Error('保存被拒绝')).mockResolvedValue(account);
    render(<AccountAdminPage />);
    fireEvent.click(await screen.findByRole('button', { name: '编辑 existing 的职责与范围' }));
    const form = screen.getByRole('form', { name: '编辑账号职责与范围' });
    await screen.findByRole('combobox', { name: '维修范围（区域 × 类别）' });
    for (const name of ['维修范围（区域 × 类别）', '管理区域', '职责', '职责']) {
      fireEvent.keyDown(screen.getByRole('combobox', { name }), { key: 'Backspace', code: 'Backspace' });
    }
    fireEvent.submit(form);
    expect(await screen.findByText('保存被拒绝')).toBeVisible();
    expect(screen.getByRole('form', { name: '编辑账号职责与范围' })).toBeVisible();
    fireEvent.submit(form);
    await waitFor(() => expect(replace).toHaveBeenCalledTimes(2));
    expect(replace).toHaveBeenLastCalledWith('existing', { roles: [], scopes: [], managedAreas: [] });
    expect(await screen.findByText('账号职责与范围已保存')).toBeVisible();
  });

  it('loads the policy, validates positive integers and retains a failed change for retry', async () => {
    const save = vi.spyOn(identityApi, 'setPolicy')
      .mockRejectedValueOnce(new Error('配置保存失败')).mockResolvedValue({ activeTicketLimit: 7 });
    render(<AccountAdminPage />);
    const limit = await screen.findByRole('spinbutton', { name: '同时处理工单上限' });
    await waitFor(() => expect(limit).toHaveValue('5'));
    const form = screen.getByRole('form', { name: '维修策略' });
    for (const value of ['0', '1.5', '']) {
      fireEvent.change(limit, { target: { value } });
      fireEvent.submit(form);
      await waitFor(() => expect(within(form).getByText(value ? '上限必须为正整数' : '请输入同时处理工单上限')).toBeVisible());
    }
    expect(save).not.toHaveBeenCalled();
    fireEvent.change(limit, { target: { value: '7' } });
    fireEvent.submit(form);
    expect(await screen.findByText('配置保存失败')).toBeVisible();
    expect(limit).toHaveValue('7');
    fireEvent.submit(form);
    expect(await screen.findByText('同时处理工单上限已保存')).toBeVisible();
    expect(save).toHaveBeenCalledTimes(2);
    expect(save).toHaveBeenLastCalledWith(7);
  });
});
