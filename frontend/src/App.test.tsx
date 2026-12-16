import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { identityApi, type Me } from './features/identity/api';
import { ReportError, reports } from './features/reporting/api';
import * as locations from './features/locations/api';

function renderApp(path = '/') { return render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>); }
const healthy = { name: 'FixHere', apiVersion: 'v1', stage: 'SKELETON' };
const student: Me = { id: 'a', username: 'student', displayName: '测试同学', roles: [], repairScopes: [], managedAreaIds: [] };

afterEach(() => vi.unstubAllGlobals());

function mockFetch(systemStatus: Response) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url;
    if (url.includes('/auth/me')) return new Response('', { status: 401 });
    if (url.includes('/system/status')) return systemStatus.clone();
    return new Response('', { status: 404 });
  });
}

describe('foundation page', () => {
  it('shows service status and a login entry for school accounts', async () => {
    mockFetch(new Response(JSON.stringify(healthy)));
    const reminders = vi.spyOn(reports, 'reminders');
    renderApp();
    expect(await screen.findByText('前后端连接正常')).toBeInTheDocument();
    expect(screen.getByText(/管理员分配的校内账号/)).toBeVisible();
    expect(await screen.findByRole('link', { name: '登录' })).toHaveAttribute('href', '/login');
    expect(screen.queryByRole('link', { name: /到期提醒/ })).not.toBeInTheDocument();
    expect(reminders).not.toHaveBeenCalled();
    expect(screen.queryByRole('navigation', { name: '系统管理' })).not.toBeInTheDocument();
  });

  it('keeps a useful error and allows retry', async () => {
    let statusCalls = 0;
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url;
      if (url.includes('/auth/me')) return new Response('', { status: 401 });
      if (url.includes('/system/status')) {
        statusCalls += 1;
        return statusCalls === 1
          ? new Response('', { status: 503 })
          : new Response(JSON.stringify(healthy));
      }
      return new Response('', { status: 404 });
    });
    renderApp();
    expect(await screen.findByText('暂时无法连接后端')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '重新检查' }));
    expect(await screen.findByText('前后端连接正常')).toBeInTheDocument();
    expect(fetch).toHaveBeenCalled();
  });

  it('rejects an invalid response rather than pretending to be healthy', async () => {
    mockFetch(new Response(JSON.stringify({ name: 'other' })));
    renderApp();
    expect(await screen.findByText('后端响应格式不符合当前接口约定')).toBeInTheDocument();
  });

  it('shows HTTP failures', async () => {
    mockFetch(new Response('', { status: 503 }));
    renderApp();
    expect(await screen.findByText('暂时无法连接后端')).toBeInTheDocument();
    expect(await screen.findByText(/HTTP 503/)).toBeInTheDocument();
  });
});

describe('management navigation and access', () => {
  it.each(['/', '/reports'])('shows usable management links to system admins on %s', async path => {
    mockFetch(Response.json(healthy));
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
    mockFetch(Response.json(healthy));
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
    expect(await screen.findByText('需要系统管理职责。')).toBeVisible();
    expect(list).not.toHaveBeenCalled();
    expect(areas).not.toHaveBeenCalled();
  });
});

describe('reporting sessions', () => {
  it('links to a fresh login when a session expires during reporting', async () => {
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    vi.spyOn(reports, 'options').mockRejectedValue(new ReportError(401, 'AUTHENTICATION_REQUIRED', '请登录'));
    renderApp('/reports');
    expect(await screen.findByRole('link', { name: '前往登录' })).toHaveAttribute('href', '/login');
    expect(screen.getByRole('button', { name: '重新加载' })).toBeVisible();
  });

  it('keeps the account on logout failure and returns to login after a successful retry', async () => {
    mockFetch(Response.json(healthy));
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
    expect(await screen.findByRole('link', { name: '到期提醒，123 条' })).toHaveAttribute('href', '/maintenance/reminders');
    await act(async () => notify());
    expect(await screen.findByText('另一账号')).toBeVisible();
    expect(await screen.findByRole('link', { name: '到期提醒' })).toBeVisible();
    expect(screen.queryByText('99+')).not.toBeInTheDocument();
    expect(await screen.findByLabelText('故障描述')).toHaveValue('');
    expect(postMessage).not.toHaveBeenCalled();
  });
});
