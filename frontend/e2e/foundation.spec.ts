import { expect, test } from '@playwright/test';

test('the composed frontend reaches the real backend', async ({ page, request }) => {
  await page.goto('/');
  await expect(page).toHaveTitle(/FixHere/);
  await expect(page.getByText('前后端连接正常')).toBeVisible();
  await expect(page.getByText('服务状态', { exact: true })).toBeVisible();
  await expect(page.getByText(/管理员分配的校内账号/)).toBeVisible();
  const api = await request.get('/api/v1/openapi');
  expect(api.ok()).toBeTruthy();
  expect((await api.json()).paths['/api/v1/system/status']).toBeDefined();
});

test('small screens have no horizontal overflow', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.getByText('前后端连接正常')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
});
