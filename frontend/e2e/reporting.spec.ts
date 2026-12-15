import { expect, test } from '@playwright/test';

test.use({ viewport: { width: 1280, height: 720 }, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' });

test('a reporter reviews AI suggestions, submits and tracks a repair request', async ({ page }, testInfo) => {
  const areas = [{ id: 'library', name: '图书馆' }, { id: 'hall', name: '第一教学楼' }, { id: 'canteen', name: '食堂' }];
  const categories = ['公共照明', '给排水', '门窗', '桌椅', '公共空调'].map((name, i) => ({ id: String(i), name }));
  const originalDescription = '昨天下午开始，二楼东区靠窗的第二盏灯一直闪烁，影响自习。';
  const draft = { title: '二楼东区阅览室灯管闪烁', categoryId: '0', locationText: '二楼东区阅览室' };
  const mine = {
    id: 'new', areaId: 'library', areaName: '图书馆', categoryName: '公共照明', title: draft.title,
    categoryId: draft.categoryId, status: 'UNCLAIMED', priority: 'NORMAL', assigneeId: null, version: 0,
    createdAt: '2026-12-14T06:20:00Z', updatedAt: '2026-12-14T06:20:00Z',
  };
  const ticket = {
    ...mine, reporterId: 'user', locationText: draft.locationText, originalDescription, description: originalDescription,
    attachmentIds: [], pendingRepairResult: null, pendingRepairResultId: null, canComment: true,
  };
  const similar = {
    id: 'similar', areaId: 'library', areaName: '图书馆', categoryId: '0', categoryName: '公共照明', priority: 'NORMAL',
    status: 'IN_PROGRESS', createdAt: '2026-12-14T01:15:00Z', updatedAt: '2026-12-14T01:30:00Z',
    safeSummary: null, following: false,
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

  // Intercept both the collection POST and all subpaths. No session or model service is required.
  await page.route(/\/api\/v1\//, route => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice('/api/v1'.length);
    switch (request.method() + path) {
      case 'GET/reports/options': return route.fulfill({ json: { areas, categories } });
      case 'GET/reports/csrf': return route.fulfill({ json: { headerName: 'X-CSRF-TOKEN', token: 'fixture' } });
      case 'POST/reports/assistance': return route.fulfill({ json: {
        available: true, matchingAvailable: true, draft, locationHint: null,
        matches: [{ ticket: similar, reason: '地点和故障现象相近，请核对是否为同一处故障。' }],
      } });
      case 'POST/tickets':
        expect(request.postDataJSON()).toEqual({ areaId: 'library', originalDescription, description: originalDescription, ...draft });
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
  await page.getByRole('combobox', { name: '所在区域' }).selectOption({ label: '图书馆' });
  await page.getByLabel('具体位置').fill('二楼东区阅览室');
  await page.getByRole('radio', { name: '公共照明' }).check();
  await page.getByLabel('故障描述').fill(originalDescription);
  await expect(page.getByText('必填项 4 / 5')).toBeVisible();
  await capture('form');

  await page.getByRole('button', { name: '生成草稿并查重' }).click();
  await expect(page.getByRole('heading', { name: '可能是同一处故障' })).toBeVisible();
  await expect(page.getByText('处理中', { exact: true })).toBeVisible();
  await expect(page.getByLabel('工单标题')).toHaveValue('');
  await capture('ai');
  await page.getByRole('button', { name: '采用草稿' }).click();
  await expect(page.getByLabel('工单标题')).toHaveValue(draft.title);
  await expect(page.getByLabel('故障描述')).toHaveValue(originalDescription);
  await page.getByRole('button', { name: '提交报修' }).click();
  await expect(page.getByRole('article')).toContainText('待领取');
  await expect(page.getByLabel('补充说明')).toBeVisible();
  await capture('detail');
  await page.getByRole('link', { name: '我的工单', exact: true }).click();
  await expect(page.getByRole('link', { name: new RegExp(draft.title) })).toContainText('待领取');
  await expect(page.getByRole('listitem')).toHaveCount(items.length);
  await capture('mine');
});
