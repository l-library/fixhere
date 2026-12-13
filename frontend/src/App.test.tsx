import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';

function renderApp() { return render(<MemoryRouter><App /></MemoryRouter>); }
const healthy = { name: 'FixHere', apiVersion: 'v1', stage: 'SKELETON' };

describe('foundation page', () => {
  it('shows the real backend response and clearly labels the skeleton', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify(healthy)));
    renderApp();
    expect(await screen.findByText('前后端连接正常')).toBeInTheDocument();
    expect(screen.getByText('工程骨架 · 0.1')).toBeInTheDocument();
    expect(screen.getByText(/尚未开放实际报修/)).toBeInTheDocument();
  });

  it('keeps a useful error and allows retry', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new Error('network unavailable'))
      .mockResolvedValue(new Response(JSON.stringify(healthy)));
    renderApp();
    expect(await screen.findByText('暂时无法连接后端')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '重新检查' }));
    expect(await screen.findByText('前后端连接正常')).toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('rejects an invalid response rather than pretending to be healthy', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ name: 'other' })));
    renderApp();
    expect(await screen.findByText('后端响应格式不符合当前接口约定')).toBeInTheDocument();
  });

  it('shows HTTP failures', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('', { status: 503 }));
    renderApp();
    expect(await screen.findByText('后端请求失败（HTTP 503）')).toBeInTheDocument();
  });
});
