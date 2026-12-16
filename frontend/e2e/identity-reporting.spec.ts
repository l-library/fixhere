import { randomUUID } from 'node:crypto';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

const adminName = process.env.FIXHERE_BOOTSTRAP_ADMIN_USERNAME;
const adminPassword = process.env.FIXHERE_BOOTSTRAP_ADMIN_PASSWORD;

// CI supplies isolated bootstrap credentials; local runs must opt in against an isolated Compose database.
test('real login, reporting and disabled-session protection work across A and B', async ({ page, browser }) => {
  test.skip(!adminName || !adminPassword, 'Set isolated FIXHERE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD to run the real integration test.');
  test.setTimeout(60_000);
  const tag = randomUUID();
  const username = `e2e_${tag}`;
  const password = randomUUID();
  const title = `真实链路检查 ${tag}`;

  async function write(request: APIRequestContext, method: string, path: string, data?: unknown) {
    const tokenResponse = await request.get('/api/v1/auth/csrf');
    expect(tokenResponse.status()).toBe(200);
    const csrf = await tokenResponse.json();
    return request.fetch(`/api/v1${path}`, {
      method, headers: { [csrf.headerName]: csrf.token }, ...(data === undefined ? {} : { data }),
    });
  }

  async function login(target: Page, name: string, secret: string) {
    await target.goto('/login');
    await target.getByLabel('用户名', { exact: true }).fill(name);
    await target.getByLabel('密码', { exact: true }).fill(secret);
    await target.getByRole('button', { name: /登\s*录/ }).click();
    await expect(target).toHaveURL(/\/$/);
    expect((await target.request.get('/api/v1/auth/me')).status()).toBe(200);
  }

  await login(page, adminName!, adminPassword!);
  const areaResponse = await write(page.request, 'POST', '/areas', { name: `链路区域 ${tag}` });
  expect(areaResponse.status()).toBe(201);
  const area = await areaResponse.json();
  const categoryResponse = await write(page.request, 'POST', '/categories', { name: `链路类别 ${tag}` });
  expect(categoryResponse.status()).toBe(201);
  const category = await categoryResponse.json();
  const accountResponse = await write(page.request, 'POST', '/accounts', {
    username, password, displayName: '隔离测试普通账号', roles: [], scopes: [], managedAreas: [],
  });
  expect(accountResponse.status()).toBe(201);
  const account = await accountResponse.json();

  const context = await browser.newContext({ baseURL: new URL(page.url()).origin });
  try {
    const reporter = await context.newPage();
    await login(reporter, username, password);
    await reporter.goto('/reports');
    await reporter.getByRole('combobox', { name: '所在区域' }).selectOption(area.id);
    await reporter.getByLabel('具体位置').fill('二楼走廊');
    const dropdown = reporter.getByRole('combobox', { name: '维修类别' });
    if (await dropdown.count()) await dropdown.selectOption(category.id);
    else await reporter.getByRole('radio', { name: category.name, exact: true }).check();
    await reporter.getByLabel('故障描述').fill('照明持续闪烁，需要检查。');
    await reporter.getByLabel('工单标题').fill(title);
    const submitted = reporter.waitForResponse(response =>
      new URL(response.url()).pathname === '/api/v1/tickets' && response.request().method() === 'POST');
    await reporter.getByRole('button', { name: '提交报修' }).click();
    const response = await submitted;
    expect(response.status()).toBe(201);
    const ticket = await response.json();
    expect(ticket.reporterId).toBe(account.id);
    expect(ticket.status).toBe('UNCLAIMED');
    await reporter.goto(`/reports/mine/${ticket.id}`);
    await expect(reporter.getByText(title, { exact: true }).first()).toBeVisible();
    expect((await reporter.request.get(`/api/v1/tickets/${ticket.id}`)).status()).toBe(200);
    const comment = await write(reporter.request, 'POST', `/tickets/${ticket.id}/comments`, { content: '补充现场信息' });
    expect(comment.status()).toBe(201);
    expect((await write(reporter.request, 'PUT', `/tickets/${ticket.id}/follow`)).status()).toBe(204);
    expect((await page.request.get(`/api/v1/tickets/${ticket.id}`)).status()).toBe(404);
    expect((await write(page.request, 'PUT', `/accounts/${account.id}/enabled`, { enabled: false })).status()).toBe(200);
    for (const path of ['/auth/me', '/areas', `/tickets/${ticket.id}`]) {
      expect((await reporter.request.get(`/api/v1${path}`)).status()).toBe(401);
    }
  } finally {
    await context.close();
  }
});
