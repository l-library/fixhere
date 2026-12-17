import { randomUUID } from 'node:crypto';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

const adminName = process.env.FIXHERE_BOOTSTRAP_ADMIN_USERNAME;
const adminPassword = process.env.FIXHERE_BOOTSTRAP_ADMIN_PASSWORD;

// CI supplies isolated bootstrap credentials; local runs must opt in against an isolated Compose database.
test('real login, reporting and disabled-session protection work across A and B', async ({ page, browser }, testInfo) => {
  test.skip(!adminName || !adminPassword, 'Set isolated FIXHERE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD to run the real integration test.');
  test.setTimeout(90_000);
  const tag = randomUUID();
  const username = `e2e_${tag}`;
  const password = randomUUID();
  const title = '走廊灯管持续闪烁';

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
  const areaResponse = await write(page.request, 'POST', '/areas', { name: `链路区域 ${tag.slice(0, 8)}` });
  expect(areaResponse.status()).toBe(201);
  const area = await areaResponse.json();
  const categoryResponse = await write(page.request, 'POST', '/categories', { name: `链路类别 ${tag.slice(0, 8)}` });
  expect(categoryResponse.status()).toBe(201);
  const category = await categoryResponse.json();
  // Use the real upload/map endpoints, not a mocked image or marker response.
  const mapPng = await page.evaluate(() => {
    const canvas = document.createElement('canvas'); canvas.width = 800; canvas.height = 450;
    const ctx = canvas.getContext('2d')!;
    ctx.fillStyle = '#eef4f0'; ctx.fillRect(0, 0, 800, 450);
    ctx.fillStyle = '#fff'; ctx.fillRect(0, 190, 800, 70);
    ctx.fillStyle = '#c6d8ed'; ctx.fillRect(110, 55, 230, 110); ctx.fillRect(470, 290, 200, 110);
    ctx.fillStyle = '#345277'; ctx.font = '24px sans-serif'; ctx.fillText('教学区', 180, 120); ctx.fillText('图书馆', 530, 355);
    ctx.fillStyle = '#607368'; ctx.fillText('校园示意图 · 虚构测试数据', 240, 235);
    return canvas.toDataURL('image/png').split(',')[1];
  });
  const csrf = await (await page.request.get('/api/v1/auth/csrf')).json();
  const uploaded = await page.request.post('/api/v1/files', {
    headers: { [csrf.headerName]: csrf.token },
    multipart: { files: { name: 'campus-test.png', mimeType: 'image/png', buffer: Buffer.from(mapPng, 'base64') } },
  });
  expect(uploaded.status()).toBe(201);
  const fileId = (await uploaded.json())[0].id;
  expect((await write(page.request, 'POST', '/map', { fileId })).status()).toBe(200);
  expect((await write(page.request, 'PUT', `/areas/${area.id}/marker`, { xRatio: 0.28, yRatio: 0.25 })).status()).toBe(200);
  const accountResponse = await write(page.request, 'POST', '/accounts', {
    username, password, displayName: '隔离测试普通账号', roles: [], scopes: [], managedAreas: [],
  });
  expect(accountResponse.status()).toBe(201);
  const account = await accountResponse.json();

  const context = await browser.newContext({ baseURL: new URL(page.url()).origin });
  try {
    const reporter = await context.newPage();
    await reporter.goto('/login');
    await reporter.getByLabel('用户名', { exact: true }).fill(username);
    await reporter.getByLabel('密码', { exact: true }).fill('wrong-password');
    await reporter.getByRole('button', { name: /登\s*录/ }).click();
    await expect(reporter.getByRole('alert')).toContainText('用户名或密码错误');
    await login(reporter, username, password);
    await reporter.goto('/reports');
    const mapMarker = reporter.getByRole('button', { name: `选择区域：${area.name}` });
    await mapMarker.focus();
    await reporter.keyboard.press('Enter');
    await expect(reporter.getByRole('combobox', { name: '所在区域' })).toHaveValue(area.id);
    await expect(reporter.getByAltText('校园平面图')).toBeVisible();
    await expect(reporter.getByAltText('校园平面图')).toHaveJSProperty('naturalWidth', 800);
    const checkZoom = async () => {
      const image = reporter.getByAltText('校园平面图');
      const originalWidth = (await image.boundingBox())!.width;
      const dotWidth = (await mapMarker.boundingBox())!.width;
      await reporter.getByRole('button', { name: '放大地图' }).click();
      await reporter.getByRole('button', { name: '放大地图' }).click();
      await expect(reporter.getByLabel('地图缩放比例')).toHaveText('200%');
      expect((await image.boundingBox())!.width).toBeCloseTo(originalWidth * 2, 0);
      expect((await mapMarker.boundingBox())!.width).toBe(dotWidth);
      const alignment = await mapMarker.evaluate(node => {
        const dot = node.getBoundingClientRect();
        const map = node.parentElement!.getBoundingClientRect();
        return { x: (dot.x + dot.width / 2 - map.x) / map.width, y: (dot.y + dot.height / 2 - map.y) / map.height };
      });
      expect(alignment.x).toBeCloseTo(0.28, 2);
      expect(alignment.y).toBeCloseTo(0.25, 2);
      const viewport = reporter.getByRole('region', { name: '可滚动校园地图' });
      expect(await viewport.evaluate(node => node.scrollWidth > node.clientWidth)).toBe(true);
      await viewport.focus();
      await reporter.keyboard.press('ArrowRight');
      await expect.poll(() => viewport.evaluate(node => node.scrollLeft)).toBeGreaterThan(0);
      await mapMarker.click();
      await expect(reporter.getByRole('combobox', { name: '所在区域' })).toHaveValue(area.id);
      expect(await reporter.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
      await reporter.getByRole('button', { name: '缩小地图' }).click();
      await expect(reporter.getByLabel('地图缩放比例')).toHaveText('150%');
      await reporter.getByRole('button', { name: '还原' }).click();
      await expect(reporter.getByLabel('地图缩放比例')).toHaveText('100%');
      await expect(reporter.getByRole('button', { name: '缩小地图' })).toBeDisabled();
    };
    await checkZoom();
    await reporter.screenshot({ path: testInfo.outputPath('reporting-map.png'), fullPage: true });
    await reporter.setViewportSize({ width: 390, height: 844 });
    await checkZoom();
    expect(await reporter.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await reporter.screenshot({ path: testInfo.outputPath('reporting-map-mobile.png'), fullPage: true });
    await reporter.setViewportSize({ width: 1280, height: 720 });
    await reporter.getByLabel('具体位置').fill('二楼走廊');
    const dropdown = reporter.getByRole('combobox', { name: '维修类别' });
    if (await dropdown.count()) await dropdown.selectOption(category.id);
    else await reporter.getByRole('radio', { name: category.name, exact: true }).check();
    await reporter.getByLabel('故障描述').fill('照明持续闪烁，需要检查。');
    await reporter.getByLabel('工单标题').fill(title);
    await reporter.getByLabel('优先级').selectOption('HIGH');
    const photo = {
      name: 'light.png', mimeType: 'image/png',
      buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64'),
    };
    const choose = reporter.getByLabel('选择现场图片');
    await choose.setInputFiles(photo);
    const submitted = reporter.waitForResponse(response =>
      new URL(response.url()).pathname === '/api/v1/tickets' && response.request().method() === 'POST');
    await reporter.getByRole('button', { name: '提交报修' }).click();
    const response = await submitted;
    expect(response.status()).toBe(201);
    const ticket = await response.json();
    expect(ticket.reporterId).toBe(account.id);
    expect(ticket.status).toBe('UNCLAIMED');
    expect(ticket.priority).toBe('HIGH');
    expect(ticket.attachmentIds).toHaveLength(1);
    await reporter.goto(`/reports/mine/${ticket.id}`);
    await expect(reporter.getByText(title, { exact: true }).first()).toBeVisible();
    expect((await reporter.request.get(`/api/v1/tickets/${ticket.id}`)).status()).toBe(200);
    await reporter.getByLabel('补充说明').fill('补充现场信息');
    await choose.setInputFiles(photo);
    await reporter.getByRole('button', { name: '发送补充' }).click();
    await expect(reporter.getByText('补充现场信息', { exact: true })).toBeVisible();
    for (const name of ['报修图片附件', '补充图片附件']) {
      const list = reporter.getByRole('list', { name });
      await list.getByRole('button', { name: '预览图片 1' }).click();
      const dialog = reporter.getByRole('dialog');
      const image = dialog.getByRole('img', { name: `${name} · 图片 1` });
      await expect(image).toBeVisible();
      expect(await image.evaluate(node => (node as HTMLImageElement).naturalWidth)).toBe(1);
      await reporter.keyboard.press('Escape');
      await expect(dialog).toHaveCount(0);
      const link = list.getByRole('link');
      const url = await link.getAttribute('href');
      expect(url).toContain(`/api/v1/tickets/${ticket.id}/attachments/`);
      const result = await reporter.request.get(url!);
      expect(result.status()).toBe(200);
      expect(await result.body()).toEqual(photo.buffer);
      expect((await page.request.get(url!)).status()).toBe(404);
      expect((await reporter.request.get(url!.replace(ticket.id, randomUUID()))).status()).toBe(404);
    }
    expect((await write(reporter.request, 'PUT', `/tickets/${ticket.id}/follow`)).status()).toBe(204);
    expect((await page.request.get(`/api/v1/tickets/${ticket.id}`)).status()).toBe(404);
    await page.goto(`/reports/summaries/${ticket.id}`);
    await expect(page.getByRole('heading', { name: title, exact: true })).toBeVisible();
    await expect(page.getByText('照明持续闪烁，需要检查。'.normalize('NFKC'), { exact: true })).toBeVisible();
    await expect(page.getByText(`${area.name} · 二楼走廊`, { exact: true })).toBeVisible();
    await expect(page.getByText('隔离测试普通账号', { exact: true })).toHaveCount(0);
    await expect(page.getByLabel('补充说明')).toHaveCount(0);
    await page.screenshot({ path: testInfo.outputPath('reporting-public-detail.png'), fullPage: true });
    await reporter.goto('/reminders');
    await expect(reporter.getByRole('heading', { name: '到期提醒', exact: true })).toBeVisible();
    await expect(reporter.getByRole('navigation', { name: '维修工作台' })).toHaveCount(0);
    await expect(reporter.getByRole('link', { name: '维修工作台', exact: true })).toHaveCount(0);
    expect((await write(page.request, 'PUT', `/accounts/${account.id}/enabled`, { enabled: false })).status()).toBe(200);
    for (const path of ['/auth/me', '/areas', `/tickets/${ticket.id}`]) {
      expect((await reporter.request.get(`/api/v1${path}`)).status()).toBe(401);
    }
  } finally {
    await context.close();
  }
});
