import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';

const adminName = process.env.FIXHERE_BOOTSTRAP_ADMIN_USERNAME;
const adminPassword = process.env.FIXHERE_BOOTSTRAP_ADMIN_PASSWORD;

// Only run against an isolated database with explicit bootstrap credentials.
test('system admins can navigate, maintain backgrounds, replace duties and configure the active limit', async ({ page }) => {
  test.skip(!adminName || !adminPassword, 'Set isolated FIXHERE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD.');
  test.setTimeout(90_000);
  const tag = randomUUID();
  const areaName = `管理测试区域 ${tag}`;
  const categoryName = `管理测试类别 ${tag}`;
  const username = `admin_ui_${tag}`;

  await page.goto('/login');
  await page.getByLabel('用户名', { exact: true }).fill(adminName!);
  await page.getByLabel('密码', { exact: true }).fill(adminPassword!);
  await page.getByRole('button', { name: /登\s*录/ }).click();
  await expect(page).toHaveURL(/\/$/);
  await page.getByRole('link', { name: '区域与地图' }).click();
  await page.getByLabel('区域名称', { exact: true }).fill(areaName);
  await page.getByLabel('区域背景说明').fill('原背景：教学区西侧入口');
  await page.getByRole('button', { name: /添加区域/ }).click();
  const areaRow = page.getByRole('row').filter({ hasText: areaName });
  await expect(areaRow).toContainText('原背景：教学区西侧入口');
  await page.getByRole('button', { name: `编辑区域 ${areaName}`, exact: true }).click();
  await expect(page.getByLabel('区域背景说明')).toHaveValue('原背景：教学区西侧入口');
  await page.getByLabel('区域背景说明').fill('新背景：东侧入口无障碍通道');
  await page.getByRole('button', { name: /保存区域/ }).click();
  await expect(areaRow).toContainText('新背景：东侧入口无障碍通道');
  await page.getByLabel('新类别名称').fill(categoryName);
  await page.getByRole('button', { name: /添加类别/ }).click();
  await expect(page.getByRole('row').filter({ hasText: categoryName })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('row').filter({ hasText: areaName })).toContainText('新背景：东侧入口无障碍通道');

  await page.getByRole('link', { name: '账号与职责' }).click();
  const limit = page.getByRole('spinbutton', { name: '同时处理工单上限' });
  await expect(limit).toHaveValue(/^[1-9]\d*$/);
  const oldLimit = Number(await limit.inputValue());
  await page.getByLabel('用户名', { exact: true }).fill(username);
  await page.getByLabel('显示名称').fill('管理界面测试账号');
  await page.getByLabel('初始密码').fill(randomUUID());
  async function select(name: string, label: string) {
    await page.getByRole('combobox', { name, exact: true }).fill(label);
    await page.locator('.ant-select-dropdown:visible').getByText(label, { exact: true }).click();
    await page.keyboard.press('Escape');
  }
  await select('职责', '维修人员');
  await select('职责', '区域管理员');
  await select('维修范围（区域 × 类别）', `${areaName} · ${categoryName}`);
  await select('管理区域', areaName);
  await page.getByRole('button', { name: /创建账号/ }).click();
  await expect(page.getByText('账号已创建', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: `编辑 ${username} 的职责与范围`, exact: true }).click();
  const editForm = page.getByRole('form', { name: '编辑账号职责与范围' });
  await expect(editForm.getByText(`${areaName} · ${categoryName}`, { exact: true })).toBeVisible();
  await expect(editForm.getByText(areaName, { exact: true })).toBeVisible();
  // Clearing the multi-select values must reach the backend as empty arrays.
  for (const name of ['维修范围（区域 × 类别）', '管理区域', '职责', '职责']) {
    const input = editForm.getByRole('combobox', { name, exact: true });
    await input.focus();
    await input.press('Backspace');
  }
  await page.getByRole('button', { name: /保存职责与范围/ }).click();
  await expect(page.getByText('账号职责与范围已保存', { exact: true })).toBeVisible();
  const accounts = await (await page.request.get('/api/v1/accounts')).json();
  expect(accounts.find((account: { username: string }) => account.username === username)).toMatchObject({
    roles: [], scopes: [], managedAreas: [],
  });

  try {
    await limit.fill(String(oldLimit + 1));
    await page.getByRole('button', { name: /保存上限/ }).click();
    await expect(page.getByText('同时处理工单上限已保存', { exact: true })).toBeVisible();
    await page.reload();
    await expect(limit).toHaveValue(String(oldLimit + 1));
    expect(await (await page.request.get('/api/v1/system/repair-policy')).json())
      .toEqual({ activeTicketLimit: oldLimit + 1 });
  } finally {
    await limit.fill(String(oldLimit));
    await page.getByRole('button', { name: /保存上限/ }).click();
    await expect(page.getByText('同时处理工单上限已保存', { exact: true })).toBeVisible();
  }
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.getByRole('link', { name: '区域与地图' }).click();
  await expect(page.getByRole('button', { name: `编辑区域 ${areaName}`, exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.getByRole('link', { name: '新建报修' }).click();
  await expect(page.getByRole('link', { name: '账号与职责' })).toBeVisible();
  await expect(page.getByRole('link', { name: '区域与地图' })).toBeVisible();
});
