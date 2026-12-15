import { describe, expect, it, vi } from 'vitest';
import { reports } from './api';

describe('报修 API', () => {
  it('uses a session CSRF token and sends only the form, without an operator or status', async () => {
    const form = { areaId: 'a', categoryId: 'c', originalDescription: '灯闪', description: '教室灯管闪烁', locationText: '305', title: '照明故障' };
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test' }))
      .mockResolvedValueOnce(Response.json({ ...form, id: 'one' }, { status: 201 }));
    await expect(reports.create(form)).resolves.toMatchObject({ id: 'one' });
    expect(fetch).toHaveBeenNthCalledWith(1, '/api/v1/reports/csrf', expect.objectContaining({ credentials: 'same-origin' }));
    expect(fetch).toHaveBeenNthCalledWith(2, '/api/v1/tickets', expect.objectContaining({
      credentials: 'same-origin', method: 'POST', body: JSON.stringify(form),
      headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'test' },
    }));
  });

  it('does not send data if the session expired or reflect server error details', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      Response.json({ code: 'AUTHENTICATION_REQUIRED', detail: 'private' }, { status: 401 }));
    await expect(reports.comment('one', '补充')).rejects.toMatchObject({
      status: 401, code: 'AUTHENTICATION_REQUIRED', message: expect.not.stringContaining('private'),
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it.each([true, false])('handles empty success for following=%s and encodes the path component', async following => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    await expect(reports.follow('a/b', following)).resolves.toBeUndefined();
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/tickets/a%2Fb/follow', expect.objectContaining({ method: following ? 'PUT' : 'DELETE' }));
  });

  it('keeps filters, repeated sorting and follow scope separate from arbitrary query fields', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => Response.json({ items: [] }));
    const filters = new URLSearchParams('page=2&priority=HIGH,LOW&sort=priority,desc&sort=createdAt,asc&reporterId=other&following=true');
    await reports.mine(filters);
    await reports.summaries(filters, false);
    await reports.summaries(filters, true);
    const suffix = '?page=2&priority=HIGH%2CLOW&sort=priority%2Cdesc&sort=createdAt%2Casc';
    expect(fetch.mock.calls.map(([url]) => url)).toEqual([
      '/api/v1/tickets/mine' + suffix, '/api/v1/ticket-summaries' + suffix,
      '/api/v1/ticket-summaries' + suffix + '&following=true',
    ]);
  });

  it('paginates comments and sends plain content without workflow state', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ items: [] }))
      .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture' }))
      .mockResolvedValueOnce(Response.json({ content: '门口' }, { status: 201 }));
    await reports.comments('one', 1);
    await reports.comment('one', '门口');
    expect(fetch).toHaveBeenNthCalledWith(1, '/api/v1/tickets/one/comments?page=1', expect.anything());
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/tickets/one/comments', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ content: '门口' }),
    }));
  });
});
