import { expect, test } from '@playwright/test';

test.use({ viewport: { width: 1280, height: 720 }, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' });

test('a reporter reviews AI suggestions, submits and tracks a repair request', async ({ page }, testInfo) => {
  const areas = [{ id: 'library', name: '图书馆' }, { id: 'hall', name: '第一教学楼' }, { id: 'canteen', name: '食堂' }];
  const categories = ['公共照明', '给排水', '门窗', '桌椅', '公共空调'].map((name, i) => ({ id: String(i), name }));
  const originalDescription = '昨天下午开始，二楼东区阅览室靠窗的第二盏灯一直闪烁，影响自习。';
  const draft = { title: '二楼东区阅览室灯管闪烁', categoryId: '0', locationText: '二楼东区阅览室', description: '二楼东区阅览室靠窗的第二盏灯持续闪烁，影响自习。' };
  const mine = {
    id: 'new', areaId: 'library', areaName: '图书馆', categoryName: '公共照明', title: draft.title,
    categoryId: draft.categoryId, status: 'UNCLAIMED', priority: 'NORMAL', assigneeId: null, version: 0,
    createdAt: '2026-12-14T06:20:00Z', updatedAt: '2026-12-14T06:20:00Z', firstReminderAt: '2026-12-14T07:20:00Z',
  };
  const ticket = {
    ...mine, reporterId: 'user', locationText: draft.locationText, originalDescription, description: draft.description,
    attachmentIds: [], pendingRepairResult: null, pendingRepairResultId: null, canComment: true,
  };
  const similar = {
    id: 'similar', areaId: 'library', areaName: '图书馆', categoryId: '0', categoryName: '公共照明', priority: 'NORMAL',
    status: 'IN_PROGRESS', createdAt: '2026-12-14T01:15:00Z', updatedAt: '2026-12-14T01:30:00Z',
    title: '照明闪烁', description: '二楼靠窗灯管持续闪烁', locationText: '二楼靠窗第二盏灯', following: false,
  };
  const items = [
    { id: 'tap', areaId: 'canteen', areaName: '食堂', categoryId: '1', categoryName: '给排水', title: '一楼洗手池水龙头漏水',
      status: 'IN_PROGRESS', priority: 'HIGH', assigneeId: 'tech', version: 2, createdAt: '2026-12-13T02:12:00Z', updatedAt: '2026-12-14T05:10:00Z' },
    { id: 'door', areaId: 'hall', areaName: '第一教学楼', categoryId: '2', categoryName: '门窗', title: '305 教室后门把手松动',
      status: 'PENDING_ACCEPTANCE', priority: 'NORMAL', assigneeId: 'tech', version: 2, createdAt: '2026-12-11T05:46:00Z', updatedAt: '2026-12-13T05:46:00Z' },
    mine,
    { id: 'chair', areaId: 'library', areaName: '图书馆', categoryId: '3', categoryName: '桌椅', title: '三楼自习区座椅靠背松动',
      status: 'CLOSED', priority: 'LOW', assigneeId: 'tech', version: 4, createdAt: '2026-12-09T08:05:00Z', updatedAt: '2026-12-10T08:05:00Z' },
  ];

  let checks = 0;
  // Intercept both the collection POST and all subpaths. No session or model service is required.
  await page.route(/\/api\/v1\//, route => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice('/api/v1'.length);
    switch (request.method() + path) {
      case 'GET/map': return route.fulfill({ status: 204 });
      case 'GET/markers': return route.fulfill({ json: [] });
      case 'GET/reminders': return route.fulfill({ json: { items: [], page: 0, size: 1, totalPages: 0, totalElements: 0 } });
      case 'GET/auth/me': return route.fulfill({ json: {
        id: 'user', username: 'demo', displayName: '演示账号', roles: [], repairScopes: [], managedAreaIds: [],
      } });
      case 'GET/reports/options': return route.fulfill({ json: { areas, categories } });
      case 'GET/reports/csrf': return route.fulfill({ json: { headerName: 'X-CSRF-TOKEN', token: 'fixture' } });
      case 'POST/reports/assistance':
        expect(request.postDataJSON()).toEqual({
          areaId: 'library', originalDescription, locationText: checks === 0 ? '' : draft.locationText,
        });
        checks++;
        return route.fulfill({ json: {
          available: true, matchingAvailable: true, draft, locationHint: null,
          matches: [{ ticket: similar, reason: '地点和故障现象相近，请核对是否为同一处故障。' }],
        } });
      case 'POST/tickets':
        expect(request.postDataJSON()).toEqual({ areaId: 'library', originalDescription, priority: 'NORMAL', ...draft });
        return route.fulfill({ status: 201, json: ticket });
      case 'GET/tickets/new': return route.fulfill({ json: ticket });
      case 'GET/tickets/new/comments': return route.fulfill({ json: { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } });
      case 'GET/tickets/mine': return route.fulfill({ json: { items, page: 0, size: 20, totalElements: items.length, totalPages: 1 } });
      default: return route.abort();
    }
  });
  const capture = async (name: string) => {
    await page.locator('img').evaluateAll(images => Promise.all(images.map(image => (image as HTMLImageElement).decode())));
    await page.screenshot({ path: testInfo.outputPath(`reporting-${name}.png`), fullPage: true, animations: 'disabled' });
  };

  await page.goto('/reports');
  await expect(page.getByText('必填项 0 / 5')).toBeVisible();
  await expect(page.getByRole('button', { name: '单独修改描述' })).toHaveCount(0);
  await expect(page.getByLabel('修改后的描述')).toHaveCount(0);
  await capture('form');

  await page.getByRole('button', { name: '开始描述' }).click();
  await page.getByLabel('故障所在区域', { exact: true }).selectOption('library');
  const problem = page.getByLabel('告诉 AI 你遇到的问题');
  await problem.fill('   ');
  await page.getByRole('button', { name: '整理并查找相似报修' }).click();
  await expect(problem).toBeFocused();
  await expect(page.getByRole('alert')).toContainText('空格');
  await problem.fill(originalDescription);
  await expect(page.getByRole('alert')).toHaveCount(0);
  await page.getByRole('button', { name: '整理并查找相似报修' }).click();
  await expect(page.getByRole('heading', { name: '可能是同一处故障' })).toBeVisible();
  await expect(page.getByText('照明闪烁', { exact: true })).toBeVisible();
  await expect(page.getByText('处理中', { exact: true })).toBeVisible();
  await expect(page.getByText(draft.description)).toBeVisible();
  await expect(page.getByLabel('工单标题')).toHaveValue('');
  await expect(page.getByLabel('故障描述', { exact: true })).toHaveValue('');
  await expect(page.getByRole('combobox', { name: /^所在区域/ })).toHaveValue('');
  await capture('ai');
  await page.getByRole('button', { name: '采用草稿' }).click();
  await expect(page.getByLabel('工单标题')).toHaveValue(draft.title);
  await expect(page.getByLabel('故障描述')).toHaveValue(draft.description);
  await expect(page.getByRole('combobox', { name: /^所在区域/ })).toHaveValue('library');
  await expect(page.getByLabel('具体位置')).toHaveValue(draft.locationText);
  await expect(page.getByRole('radio', { name: '公共照明' })).toBeChecked();
  await expect(page.getByText(/具体位置已更新/)).toBeVisible();
  await expect(page.getByRole('button', { name: '关注这张工单' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '采用草稿' })).toHaveCount(0);
  expect(checks).toBe(1);
  await page.getByRole('button', { name: '整理并查找相似报修' }).click();
  await page.getByRole('button', { name: '采用草稿' }).click();
  await expect(page.getByRole('button', { name: '关注这张工单' })).toBeVisible();
  await expect(page.getByRole('button', { name: '采用草稿' })).toHaveCount(0);
  await expect(page.getByText('草稿已填入，请核对后提交。')).toBeVisible();
  expect(checks).toBe(2);
  await capture('applied');
  await page.getByRole('button', { name: '提交报修' }).click();
  await expect(page.getByRole('article')).toContainText('待领取');
  await expect(page.getByLabel('补充说明')).toBeVisible();
  await capture('detail');
  await page.getByRole('link', { name: '我的工单', exact: true }).click();
  await expect(page.getByRole('link', { name: new RegExp(draft.title) })).toContainText('待领取');
  await expect(page.getByRole('listitem')).toHaveCount(items.length);
  await capture('mine');
});

test('a reporter previews, retries and downloads ticket and comment photos on mobile', async ({ page }, testInfo) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const photo = {
    name: 'light.png', mimeType: 'image/png',
    buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64'),
  };
  const ticket = {
    id: 'new', areaId: 'lib', areaName: '图书馆', categoryId: 'lamp', categoryName: '照明',
    title: '台灯故障', locationText: '二楼', originalDescription: '台灯不亮', description: '台灯不亮',
    status: 'UNCLAIMED', priority: 'NORMAL', createdAt: '2026-12-14T06:20:00Z', updatedAt: '2026-12-14T06:20:00Z',
    attachmentIds: ['report'], canComment: true,
  };
  const reply = { id: 'reply', ticketId: ticket.id, mine: true, createdAt: ticket.createdAt, content: '在窗边', attachmentIds: ['comment'] };
  let uploads = 0;
  let posted = false;
  await page.route(/\/api\/v1\//, route => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice('/api/v1'.length);
    switch (request.method() + path) {
      case 'GET/map': return route.fulfill({ status: 204 });
      case 'GET/markers': return route.fulfill({ json: [] });
      case 'GET/reminders': return route.fulfill({ json: { items: [], page: 0, size: 1, totalPages: 0, totalElements: 0 } });
      case 'GET/auth/me': return route.fulfill({ json: {
        id: 'user', username: 'demo', displayName: '演示账号', roles: [], repairScopes: [], managedAreaIds: [],
      } });
      case 'GET/reports/options': return route.fulfill({ json: {
        areas: [{ id: 'lib', name: '图书馆' }], categories: [{ id: 'lamp', name: '照明' }],
      } });
      case 'GET/auth/csrf':
      case 'GET/reports/csrf': return route.fulfill({ json: { headerName: 'X-CSRF-TOKEN', token: 'fixture' } });
      case 'POST/files':
        expect(request.headers()['x-csrf-token']).toBe('fixture');
        expect(request.headers()['content-type']).toContain('multipart/form-data');
        expect(request.postDataBuffer()?.includes('name="files"; filename="light.png"')).toBe(true);
        if (++uploads === 1) return route.fulfill({ status: 400, json: { code: 'VALIDATION_FAILED' } });
        return route.fulfill({ status: 201, json: [{ id: uploads === 2 ? 'report' : 'comment' }] });
      case 'POST/tickets':
        expect(request.postDataJSON().attachmentIds).toEqual(ticket.attachmentIds);
        return route.fulfill({ status: 201, json: ticket });
      case 'GET/tickets/new': return route.fulfill({ json: ticket });
      case 'POST/tickets/new/comments':
        expect(request.postDataJSON()).toEqual({ content: reply.content, attachmentIds: reply.attachmentIds });
        posted = true;
        return route.fulfill({ status: 201, json: reply });
      case 'GET/tickets/new/comments': return route.fulfill({ json: {
        items: posted ? [reply] : [], page: 0, size: 20, totalElements: posted ? 1 : 0, totalPages: posted ? 1 : 0,
      } });
      case 'GET/tickets/new/attachments/report':
      case 'GET/tickets/new/attachments/comment':
        return route.fulfill({ body: photo.buffer, contentType: photo.mimeType, headers: { 'Content-Disposition': 'attachment; filename="light.png"' } });
      default: return route.abort();
    }
  });

  await page.goto('/reports');
  await page.getByRole('combobox', { name: '所在区域' }).selectOption('lib');
  await page.getByLabel('具体位置').fill(ticket.locationText);
  await page.getByRole('radio', { name: '照明' }).check();
  await page.getByLabel('故障描述').fill(ticket.originalDescription);
  await page.getByLabel('工单标题').fill(ticket.title);
  const choose = page.getByLabel('选择现场图片');
  await choose.setInputFiles(photo);
  await page.getByAltText(photo.name).evaluate(image => (image as HTMLImageElement).decode());
  expect(uploads).toBe(0);
  const submit = page.getByRole('button', { name: '提交报修' });
  await submit.click();
  await expect(page.getByRole('alert')).toContainText('图片上传失败');
  await expect(page.getByLabel('故障描述')).toHaveValue(ticket.originalDescription);
  await submit.click();
  await page.getByLabel('补充说明').fill(reply.content);
  await choose.setInputFiles(photo);
  await page.getByRole('button', { name: '发送补充' }).click();
  await expect(page.getByText(reply.content)).toBeVisible();
  await expect(page.getByAltText(photo.name)).toHaveCount(0);
  for (const [label, id] of [['报修图片附件', 'report'], ['补充图片附件', 'comment']]) {
    const link = page.getByRole('list', { name: label }).getByRole('link');
    await expect(link).toHaveAttribute('href', `/api/v1/tickets/new/attachments/${id}`);
    const download = page.waitForEvent('download');
    await link.click();
    expect((await download).suggestedFilename()).toBe(photo.name);
  }
  await page.screenshot({ path: testInfo.outputPath('reporting-photos-mobile.png'), fullPage: true, animations: 'disabled' });
  expect(uploads).toBe(3);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
