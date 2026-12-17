import { act, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { identityApi, type Me } from './features/identity/api';
import { ReportError, reports } from './features/reporting/api';
import * as locations from './features/locations/api';

function renderApp(path = '/') { return render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>); }
const student: Me = { id: 'a', username: 'student', displayName: '测试同学', roles: [], repairScopes: [], managedAreaIds: [] };

afterEach(() => vi.unstubAllGlobals());

function mockUnauthenticated() {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url;
    if (url.includes('/auth/me')) return new Response('', { status: 401 });
    return new Response('', { status: 404 });
  });
}

describe('home page', () => {
  it('offers a clear login entry without engineering status or disclaimers', async () => {
    mockUnauthenticated();
    const reminders = vi.spyOn(reports, 'reminders');
    renderApp();
    expect(await screen.findByRole('heading', { name: '校园设施报修' })).toBeVisible();
    expect(await screen.findByRole('link', { name: /登录后提交报修或查看工单/ })).toHaveAttribute('href', '/login');
    expect(screen.queryByText('服务状态')).not.toBeInTheDocument();
    expect(screen.queryByText('API 文档')).not.toBeInTheDocument();
    expect(screen.queryByText(/遇到危险/)).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /到期提醒/ })).not.toBeInTheDocument();
    expect(reminders).not.toHaveBeenCalled();
  });

  it('offers direct task entries after login', async () => {
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    renderApp();
    expect(await screen.findByRole('link', { name: /我要报修.*填写故障位置和情况/ })).toHaveAttribute('href', '/reports');
    expect(screen.getByRole('link', { name: /我的工单.*查看进度/ })).toHaveAttribute('href', '/reports/mine');
  });
});

describe('management navigation and access', () => {
  it.each(['/', '/reports'])('shows usable management links to system admins on %s', async path => {
    mockUnauthenticated();
    vi.spyOn(identityApi, 'me').mockResolvedValue({ ...student, roles: ['SYSTEM_ADMIN'] });
    vi.spyOn(identityApi, 'listAccounts').mockResolvedValue([]);
    vi.spyOn(identityApi, 'getPolicy').mockResolvedValue({ activeTicketLimit: 5 });
    vi.spyOn(locations, 'listAreas').mockResolvedValue([]);
    vi.spyOn(locations, 'listCategories').mockResolvedValue([]);
    vi.spyOn(locations, 'currentMap').mockResolvedValue(null);
    vi.spyOn(locations, 'listMarkers').mockResolvedValue([]);
    vi.spyOn(reports, 'options').mockResolvedValue({ areas: [], categories: [] });
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    renderApp(path);
    const accounts = await screen.findByRole('link', { name: '账号与职责' });
    expect(accounts).toHaveAttribute('href', '/admin/accounts');
    expect(screen.getByRole('link', { name: '区域与地图' })).toHaveAttribute('href', '/admin/locations');
    await userEvent.click(accounts);
    expect(await screen.findByRole('heading', { name: '账号与职责配置' })).toBeVisible();
    await userEvent.click(screen.getByRole('link', { name: '区域与地图' }));
    expect(await screen.findByRole('heading', { name: '区域、类别与地图配置' })).toBeVisible();
  });

  it('hides management links from ordinary accounts', async () => {
    mockUnauthenticated();
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    renderApp();
    await screen.findByText(student.displayName);
    expect(screen.queryByRole('navigation', { name: '系统管理' })).not.toBeInTheDocument();
  });

  it.each(['/admin/accounts', '/admin/locations'])('still rejects direct non-system-admin access to %s', async path => {
    vi.spyOn(identityApi, 'me').mockResolvedValue({ ...student, roles: ['AREA_ADMIN'] });
    const list = vi.spyOn(identityApi, 'listAccounts');
    const areas = vi.spyOn(locations, 'listAreas');
    renderApp(path);
    expect(await screen.findByText('无权访问')).toBeVisible();
    expect(screen.getByText('这个页面仅对系统管理员开放。')).toBeVisible();
    expect(screen.getByRole('link', { name: '返回首页' })).toHaveAttribute('href', '/');
    expect(list).not.toHaveBeenCalled();
    expect(areas).not.toHaveBeenCalled();
  });
});

describe('role-aware work entry and independent reminders', () => {
  it.each<{ roles: Me['roles'] }>([{ roles: [] }, { roles: ['TECHNICIAN'] }, { roles: ['AREA_ADMIN'] }, { roles: ['SYSTEM_ADMIN'] }])('groups duties without granting work tabs on reminders ($roles)', async ({ roles }) => {
    vi.spyOn(identityApi, 'me').mockResolvedValue({ ...student, roles });
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    renderApp('/reminders');
    expect(await screen.findByRole('heading', { name: '到期提醒' })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: '维修工作台' })).not.toBeInTheDocument();
    const basic = screen.getByRole('group', { name: '报修服务' });
    expect(within(basic).getByRole('link', { name: '新建报修' })).toBeVisible();
    if (roles.includes('TECHNICIAN') || roles.includes('AREA_ADMIN')) {
      const work = screen.getByRole('group', { name: '维修工作' });
      expect(within(work).getByRole('link', { name: '维修工作台' })).toHaveAttribute('href', roles.includes('TECHNICIAN') ? '/maintenance/pool' : '/maintenance/managed');
    } else expect(screen.queryByRole('group', { name: '维修工作' })).not.toBeInTheDocument();
  });

  it('does not load a work list when the current duty cannot use that view', async () => {
    vi.spyOn(identityApi, 'me').mockResolvedValue({ ...student, roles: ['TECHNICIAN'] });
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    renderApp('/maintenance/managed');
    expect(await screen.findByRole('heading', { name: '无权访问' })).toBeVisible();
    const nav = screen.getByRole('navigation', { name: '维修工作台' });
    expect(within(nav).getByRole('link', { name: '待领取工单' })).toBeVisible();
    expect(within(nav).getByRole('link', { name: '我处理的工单' })).toBeVisible();
    expect(within(nav).queryByRole('link', { name: '区域管理' })).not.toBeInTheDocument();
  });
});

describe('reporting sessions', () => {
  it('returns to reporting after a fresh login when a session expires', async () => {
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    const login = vi.spyOn(identityApi, 'login').mockResolvedValue();
    vi.spyOn(reports, 'options').mockRejectedValueOnce(new ReportError(401, 'AUTHENTICATION_REQUIRED', '请登录'))
      .mockResolvedValue({ areas: [{ id: 'hall', name: '教学楼' }], categories: [{ id: 'light', name: '照明' }] });
    vi.spyOn(reports, 'reminders').mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    renderApp('/reports');
    expect(await screen.findByRole('link', { name: '前往登录' })).toHaveAttribute('href', '/login');
    expect(screen.getByRole('button', { name: '重新加载' })).toBeVisible();
    await userEvent.click(screen.getByRole('link', { name: '前往登录' }));
    expect(await screen.findByRole('form', { name: '登录表单' })).toBeVisible();
    await userEvent.type(screen.getByLabelText('用户名'), 'student');
    await userEvent.type(screen.getByLabelText('密码'), 'secret');
    await userEvent.click(screen.getByRole('button', { name: /登\s*录/ }));
    expect(await screen.findByLabelText('故障描述')).toBeVisible();
    expect(login).toHaveBeenCalledWith('student', 'secret');
  });

  it('keeps the account on logout failure and returns to login after a successful retry', async () => {
    mockUnauthenticated();
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    const logout = vi.spyOn(identityApi, 'logout').mockRejectedValueOnce(new Error()).mockResolvedValueOnce();
    renderApp();
    await userEvent.click(await screen.findByRole('button', { name: '退出登录' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('退出失败');
    expect(screen.getByText(student.displayName)).toBeVisible();
    await userEvent.click(screen.getByRole('button', { name: '退出登录' }));
    expect(await screen.findByRole('form', { name: '登录表单' })).toBeVisible();
    expect(logout).toHaveBeenCalledTimes(2);
  });

  it('discards private form state when a different tab changes the session without rebroadcasting', async () => {
    const postMessage = vi.fn();
    let notify!: () => void;
    vi.stubGlobal('BroadcastChannel', class {
      onmessage!: (event: { data: string }) => void;
      postMessage = postMessage;
      constructor() { notify = () => this.onmessage({ data: 'changed' }); }
      close() {}
    });
    vi.spyOn(identityApi, 'me').mockResolvedValueOnce(student).mockResolvedValue({ ...student, id: 'b', displayName: '另一账号' });
    vi.spyOn(reports, 'reminders')
      .mockResolvedValueOnce({ items: [], page: 0, size: 1, totalElements: 123, totalPages: 123 })
      .mockResolvedValue({ items: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    vi.spyOn(reports, 'options').mockResolvedValue({
      areas: [{ id: 'hall', name: '教学楼' }], categories: [{ id: 'light', name: '照明' }],
    });
    renderApp('/reports');
    await userEvent.type(await screen.findByLabelText('故障描述'), '前一账号的私有内容');
    expect(await screen.findByRole('link', { name: '到期提醒，123 条' })).toHaveAttribute('href', '/reminders');
    await act(async () => notify());
    expect(await screen.findByText('另一账号')).toBeVisible();
    expect(await screen.findByRole('link', { name: '到期提醒' })).toBeVisible();
    expect(screen.queryByText('99+')).not.toBeInTheDocument();
    expect(await screen.findByLabelText('故障描述')).toHaveValue('');
    expect(postMessage).not.toHaveBeenCalled();
  });
});
