import { expect, test } from '@playwright/test';

test('home page offers a clear starting point and the backend contract is reachable', async ({ page, request }) => {
  await page.goto('/');
  await expect(page).toHaveTitle(/FixHere/);
  await expect(page.getByRole('heading', { name: '校园设施报修' })).toBeVisible();
  await expect(page.getByRole('link', { name: /登录后提交报修或查看工单/ })).toHaveAttribute('href', '/login');
  await expect(page.getByText('API 文档')).toHaveCount(0);
  await expect(page.getByText('服务状态')).toHaveCount(0);
  const api = await request.get('/api/v1/openapi');
  expect(api.ok()).toBeTruthy();
  expect((await api.json()).paths['/api/v1/system/status']).toBeDefined();
});

test('small screens have no horizontal overflow', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.getByRole('heading', { name: '校园设施报修' })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
});
