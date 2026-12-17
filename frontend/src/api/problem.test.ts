import { expect, it, vi } from 'vitest';
import { identityApi } from '../features/identity/api';
import { problemMessage } from './problem';

it('shows Chinese login feedback even if the backend returns an English problem', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture' }))
    .mockResolvedValueOnce(Response.json({ detail: 'Invalid username or password.' }, { status: 401 }));
  await expect(identityApi.login('wrong', 'wrong')).rejects.toThrow('用户名或密码错误。');
});

it('does not expose English server details from identity, location or upload errors', async () => {
  await expect(problemMessage(Response.json({ detail: 'Unexpected internal failure' }, { status: 500 })))
    .resolves.toBe('服务暂时出现问题，请稍后重试。');
  await expect(problemMessage(Response.json({ detail: '用户名已存在' }, { status: 400 })))
    .resolves.toBe('用户名已存在');
});
