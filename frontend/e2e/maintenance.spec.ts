import { randomUUID } from 'node:crypto';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

const adminName = process.env.FIXHERE_BOOTSTRAP_ADMIN_USERNAME;
const adminPassword = process.env.FIXHERE_BOOTSTRAP_ADMIN_PASSWORD;

test('real A/B/C repair with result images closes after rejection and reassignment without AI', async ({ page, browser }) => {
  test.skip(!adminName || !adminPassword, 'Requires explicitly supplied bootstrap credentials for an isolated Compose database.');
  test.setTimeout(120_000);
  const tag = randomUUID();
  const password = randomUUID();
  const title = `文字闭环 ${tag}`;
  async function write(request: APIRequestContext, path: string, data: unknown, method = 'POST') {
    const response = await request.get('/api/v1/auth/csrf');
    expect(response.status()).toBe(200);
    const token = await response.json();
    return request.fetch(`/api/v1${path}`, { method, headers: { [token.headerName]: token.token }, data });
  }
  async function login(target: Page, username: string, secret: string) {
    await target.goto('/login');
    await target.getByLabel('用户名', { exact: true }).fill(username);
    await target.getByLabel('密码', { exact: true }).fill(secret);
    await target.getByRole('button', { name: /登\s*录/ }).click();
    await expect(target).toHaveURL(/\/$/);
  }
  async function action(target: Page, name: string, suffix: string, status = 200) {
    const done = target.waitForResponse(response => new URL(response.url()).pathname.endsWith(suffix)
      && ['POST', 'PATCH'].includes(response.request().method()));
    await target.getByRole('button', { name, exact: true }).click();
    const response = await done;
    expect(response.status()).toBe(status);
    return response.json();
  }
  const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64');
  await login(page, adminName!, adminPassword!);
  const areaResponse = await write(page.request, '/areas', { name: `闭环区域 ${tag}` });
  const categoryResponse = await write(page.request, '/categories', { name: `闭环类别 ${tag}` });
  expect(areaResponse.status()).toBe(201); expect(categoryResponse.status()).toBe(201);
  const area = await areaResponse.json(), category = await categoryResponse.json();
  async function account(kind: string, roles: string[], scopes: unknown[] = [], managedAreas: string[] = []) {
    const username = `${kind}_${tag}`;
    const response = await write(page.request, '/accounts', { username, password, displayName: `闭环${kind}`, roles, scopes, managedAreas });
    expect(response.status()).toBe(201);
    return { ...await response.json(), username };
  }
  const reporter = await account('reporter', []);
  const technician = await account('tech', ['TECHNICIAN'], [{ areaId: area.id, categoryId: category.id }]);
  const replacement = await account('replacement', ['TECHNICIAN'], [{ areaId: area.id, categoryId: category.id }]);
  const administrator = await account('manager', ['AREA_ADMIN'], [], [area.id]);
  const contexts = await Promise.all(Array.from({ length: 4 }, () => browser.newContext({ baseURL: new URL(page.url()).origin })));
  try {
    const [reporterPage, techPage, replacementPage, managerPage] = await Promise.all(contexts.map(context => context.newPage()));
    await Promise.all([
      login(reporterPage, reporter.username, password), login(techPage, technician.username, password),
      login(replacementPage, replacement.username, password), login(managerPage, administrator.username, password),
    ]);
    await reporterPage.goto('/reports');
    await reporterPage.getByRole('combobox', { name: '所在区域' }).selectOption(area.id);
    await reporterPage.getByLabel('具体位置').fill('教学楼二层走廊');
    const select = reporterPage.getByRole('combobox', { name: '维修类别' });
    if (await select.count()) await select.selectOption(category.id);
    else await reporterPage.getByRole('radio', { name: category.name, exact: true }).check();
    await reporterPage.getByLabel('故障描述').fill('灯光持续闪烁，需要检查。');
    await reporterPage.getByLabel('工单标题').fill(title);
    const ticket = await action(reporterPage, '提交报修', '/tickets', 201);
    expect(ticket.status).toBe('UNCLAIMED');
    const detail = `/maintenance/tickets/${ticket.id}`;
    expect((await page.request.get(`/api/v1/tickets/${ticket.id}`)).status()).toBe(404);

    await techPage.goto('/maintenance/pool');
    await techPage.getByRole('link', { name: title, exact: true }).click();
    const claimed = await action(techPage, '领取工单', '/claim');
    expect(claimed.version).toBe(1);
    await techPage.getByLabel('维修说明', { exact: true }).fill('第一轮：更换灯管。');
    await techPage.getByLabel('维修图片（可选，最多 5 张）').setInputFiles({ name: 'first-round.png', mimeType: 'image/png', buffer: png });
    const first = await action(techPage, '提交维修结果', '/repair-results', 201);
    expect(first.status).toBe('PENDING_ACCEPTANCE');
    await reporterPage.goto(`/reports/mine/${ticket.id}`);
    await reporterPage.getByRole('link', { name: '维修进度与验收' }).click();
    const pendingAttachment = reporterPage.getByRole('article').getByRole('link', { name: '图片 1', exact: true });
    await expect(pendingAttachment).toBeVisible();
    const firstAttachmentHref = await pendingAttachment.getAttribute('href');
    expect(firstAttachmentHref).toMatch(new RegExp(`^/api/v1/tickets/${ticket.id}/attachments/`));
    const firstDownload = await reporterPage.request.get(firstAttachmentHref!);
    expect(firstDownload.status()).toBe(200);
    expect(firstDownload.headers()['content-type']).toContain('image/png');
    expect(await firstDownload.body()).toEqual(png);
    await reporterPage.screenshot({ path: '../docs/ai4se/evidence/c-repair-attachments-desktop.png', fullPage: true });
    await reporterPage.getByLabel('验收决定').selectOption('REJECT');
    await reporterPage.getByLabel(/验收依据 \/ 退回原因/).fill('仍有闪烁，请检查驱动器。');
    const rejected = await action(reporterPage, '确认退回维修', '/acceptance');
    expect(rejected.status).toBe('IN_PROGRESS');
    await expect(reporterPage.getByRole('region', { name: '维修结果历史' }).getByRole('link', { name: '图片 1', exact: true })).toBeVisible();

    await managerPage.goto('/maintenance/managed');
    await managerPage.getByRole('link', { name: title, exact: true }).click();
    await managerPage.getByLabel('调整优先级', { exact: true }).selectOption('HIGH');
    await action(managerPage, '保存优先级', '/priority');
    await managerPage.getByRole('option', { name: '闭环replacement', exact: true }).waitFor({ state: 'attached' });
    await managerPage.getByLabel('目标维修人员').selectOption(replacement.id);
    await managerPage.getByLabel('指派/转派原因（必填）').fill('交接电路复检。');
    await action(managerPage, '确认转派', '/assignments');
    expect((await write(page.request, `/accounts/${technician.id}/duties`, { roles: [], scopes: [], managedAreas: [] }, 'PUT')).status()).toBe(200);
    await techPage.goto(detail);
    await expect(techPage.getByRole('region', { name: '维修结果历史' }).getByText('第一轮：更换灯管。', { exact: true })).toBeVisible();
    await expect(techPage.getByLabel('维修说明', { exact: true })).toHaveCount(0);
    await expect(techPage.getByLabel('补充说明', { exact: true })).toHaveCount(0);

    await replacementPage.goto('/maintenance/assigned');
    await replacementPage.getByRole('link', { name: title, exact: true }).click();
    await replacementPage.getByLabel('维修说明', { exact: true }).fill('第二轮：更换驱动器，测试稳定。');
    await replacementPage.getByLabel('维修图片（可选，最多 5 张）').setInputFiles({ name: 'second-round.png', mimeType: 'image/png', buffer: png });
    const second = await action(replacementPage, '提交维修结果', '/repair-results', 201);
    expect(second.repairResultId).not.toBe(first.repairResultId);
    await reporterPage.goto(detail);
    await expect(reporterPage.getByRole('region', { name: '维修结果历史' }).getByText('第二轮：更换驱动器，测试稳定。', { exact: true })).toBeVisible();
    const closed = await action(reporterPage, '确认验收通过', '/acceptance');
    expect(closed.status).toBe('CLOSED'); expect(closed.version).toBe(7);
    await expect(reporterPage.getByRole('article').getByText('已关闭', { exact: true })).toBeVisible();
    await expect(reporterPage.getByRole('region', { name: '维修结果历史' }).locator('ol > li')).toHaveCount(2);
    const resultLinks = reporterPage.getByRole('region', { name: '维修结果历史' }).getByRole('link', { name: '图片 1', exact: true });
    await expect(resultLinks).toHaveCount(2);
    const resultHrefs = await resultLinks.evaluateAll(links => links.map(link => link.getAttribute('href')));
    expect(new Set(resultHrefs).size).toBe(2);
    for (const href of resultHrefs) expect((await reporterPage.request.get(href!)).status()).toBe(200);
    await expect(reporterPage.getByRole('region', { name: '操作历史' }).locator('li')).toHaveCount(8);
    const apiHistory = await reporterPage.request.get(`/api/v1/tickets/${ticket.id}/events`);
    expect(apiHistory.status()).toBe(200);
    expect((await apiHistory.json()).totalElements).toBe(8);
    await reporterPage.screenshot({ path: '../docs/ai4se/evidence/c-text-workflow-desktop.png', fullPage: true });
    await reporterPage.setViewportSize({ width: 390, height: 844 });
    expect(await reporterPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await reporterPage.screenshot({ path: '../docs/ai4se/evidence/c-text-workflow-mobile.png', fullPage: true });
    await reporterPage.screenshot({ path: '../docs/ai4se/evidence/c-repair-attachments-mobile.png', fullPage: true });
  } finally { await Promise.all(contexts.map(context => context.close())); }
});
