import { describe, expect, it, vi } from 'vitest';
import { currentMap } from './api';

describe('当前地图读取', () => {
  it('treats HTTP 204 as no map without attempting JSON parsing', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(null, { status: 204 }));
    await expect(currentMap()).resolves.toBeNull();
  });

  it('returns a configured map', async () => {
    const map = { version: 1, fileId: 'file', uploadedAt: '2026-12-16T08:00:00Z', uploadedBy: 'admin' };
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json(map));
    await expect(currentMap()).resolves.toEqual(map);
  });

  it('does not swallow malformed responses or failed requests', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(new Response('invalid'))
      .mockResolvedValueOnce(new Response('', { status: 403 }));
    await expect(currentMap()).rejects.toThrow();
    await expect(currentMap()).rejects.toThrow('没有权限执行此操作，请确认账号职责。');
  });
});
