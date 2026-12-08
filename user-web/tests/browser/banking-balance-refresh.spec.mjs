import { test, expect } from '@playwright/test';
import { BANK_CUSTOMER, BANK_ACCOUNT, BANK_TRANSACTIONS } from '../banking-api-support.mjs';

for (const width of [320, 390]) test(`거래 내역 진입·실제 SSE 알림에서 잔액과 내역을 함께 갱신 (${width}px)`, async ({ page }) => {
  await page.addInitScript(() => {
    window.bankStreams = [];
    window.EventSource = class extends EventTarget {
      constructor(url) { super(); this.url = url; this.closed = false; window.bankStreams.push(this); }
      close() { this.closed = true; }
      send(name, data) { this.dispatchEvent(new MessageEvent(name, { data: JSON.stringify(data) })); }
    };
  });
  let balance = 1; let transactions = BANK_TRANSACTIONS; let notifications = []; let writes = 0;
  await page.route('http://127.0.0.1:5178/api/wonbank/**', route => {
    const path = new URL(route.request().url()).pathname;
    if (route.request().method() !== 'GET') writes++;
    const send = value => route.fulfill({ json: value });
    if (path.endsWith('/auth/me')) return send(BANK_CUSTOMER);
    if (path.endsWith('/accounts')) return send([{ ...BANK_ACCOUNT, balance }]);
    if (path.endsWith('/transactions')) return send({ transactions, hasNext: false, nextCursor: null });
    if (path.endsWith('/notifications/unread-count')) return send({ unreadCount: notifications.length });
    if (path.endsWith('/notifications')) return send({ notifications, hasNext: false, nextCursor: null });
    return route.fulfill({ status: 404, json: {} });
  });
  await page.setViewportSize({ width, height: 844 });
  await page.goto('/tests/browser/banking-notifications-harness.html');
  await expect.poll(() => page.evaluate(() => window.bankStreams.filter(s => !s.closed).length)).toBe(1);
  await page.evaluate(() => window.bankStreams.find(s => !s.closed).send('ready', { connected: true }));
  await page.getByRole('button', { name: '은행 화면', exact: true }).click();
  await expect(page.locator('.bank-balance-history strong')).toHaveText('1 원');
  balance = 10000001;
  await page.locator('.bank-balance-history').click();
  await expect(page.locator('.transaction-balance strong')).toHaveText('10,000,001원');
  // 은행 서버의 잔액·거래·알림 응답이 함께 바뀐 상황을 재현한다.
  const transaction = { ...BANK_TRANSACTIONS[0], entryId: 99, transactionRef: '30000000-0000-4000-8000-000000000099', transactionType: 'SALARY',
    amountSigned: -120000, depositorName: '급여 지급 확인', recordedAt: new Date().toISOString() };
  balance = 9880001; transactions = [transaction, ...BANK_TRANSACTIONS];
  notifications = [{ notificationRef: '51000000-0000-4000-8000-000000000099', accountRef: BANK_ACCOUNT.accountRef,
    transactionRef: transaction.transactionRef, transactionType: 'SALARY', amountSigned: -120000, currency: 'KRW',
    recordedAt: transaction.recordedAt, createdAt: transaction.recordedAt, readAt: null }];
  await page.evaluate(ref => window.bankStreams.find(s => !s.closed).send('notification', { notificationRef: ref }), notifications[0].notificationRef);
  await expect(page.locator('.transaction-balance strong')).toHaveText('9,880,001원');
  await expect(page.locator('.transaction-list')).toContainText('급여 지급 확인');
  await expect(page.locator('.transaction-list')).toContainText('-120,000원');
  await page.screenshot({ path: `/tmp/wonday-banking-balance-refresh-${width}.png` });
  await page.locator('.transaction-history > header').getByRole('button', { name: '뒤로', exact: true }).click();
  await expect(page.locator('.bank-balance-history strong')).toHaveText('9,880,001 원');
  expect(writes).toBe(0);
});
