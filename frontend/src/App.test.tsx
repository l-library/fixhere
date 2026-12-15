import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';

function renderApp() { return render(<MemoryRouter><App /></MemoryRouter>); }
const healthy = { name: 'FixHere', apiVersion: 'v1', stage: 'SKELETON' };

function mockFetch(systemStatus: Response) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url;
    if (url.includes('/auth/me')) return new Response('', { status: 401 });
    if (url.includes('/system/status')) return systemStatus.clone();
    return new Response('', { status: 404 });
  });
}

describe('foundation page', () => {
  it('shows the real backend response and clearly labels the skeleton', async () => {
    mockFetch(new Response(JSON.stringify(healthy)));
    renderApp();
    expect(await screen.findByText('前后端连接正常')).toBeInTheDocument();
    expect(await screen.findByText(/尚未开放实际报修|报修流程由各模块逐步接入/)).toBeInTheDocument();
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
