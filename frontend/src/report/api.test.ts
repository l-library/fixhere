import { describe, expect, it, vi } from 'vitest';
import { reports } from './api';

describe('报修 API', () => {
  it('uses a session CSRF token and sends only the form, without an operator or status', async () => {
    const form = { areaId: 'a', categoryId: 'c', originalDescription: '灯闪', locationText: '305', title: '' };
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test' }))
      .mockResolvedValueOnce(Response.json({ ...form, id: 'one' }, { status: 201 }));
    await expect(reports.create(form)).resolves.toMatchObject({ id: 'one' });
    expect(fetch).toHaveBeenNthCalledWith(1, '/api/v1/reports/csrf', expect.objectContaining({ credentials: 'same-origin' }));
    expect(fetch).toHaveBeenNthCalledWith(2, '/api/v1/reports', expect.objectContaining({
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

  it('handles empty success on follow and encodes the path component', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    await expect(reports.follow('a/b')).resolves.toBeUndefined();
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/reports/following/a%2Fb', expect.objectContaining({ method: 'PUT' }));
  });
});
