import { afterEach, expect, it, vi } from 'vitest';
import { identityApi } from './api';

afterEach(() => vi.unstubAllGlobals());

it('consumes the empty 204 password-reset response without trying to parse JSON', async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce(new Response(JSON.stringify({ token: 'csrf', headerName: 'X-CSRF-TOKEN' })))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetch);

  await expect(identityApi.resetPassword('target', 'new-password')).resolves.toBeUndefined();
  expect(fetch).toHaveBeenLastCalledWith('/api/v1/accounts/target/reset-password', expect.objectContaining({
    method: 'POST', credentials: 'same-origin', body: JSON.stringify({ newPassword: 'new-password' }),
    headers: expect.any(Headers),
  }));
  expect(fetch.mock.lastCall?.[1].headers.get('X-CSRF-TOKEN')).toBe('csrf');
});
