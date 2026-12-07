import { test, expect } from '@playwright/test';
import { BANK_CUSTOMER, BANK_ACCOUNT, BANK_TRANSACTIONS } from '../banking-api-support.mjs';

async function setup(page, authenticated = true) {
  await page.addInitScript(() => {
    window.bankStreams = [];
    window.EventSource = class extends EventTarget {
      constructor(url) { super(); this.url = url; this.closed = false; window.bankStreams.push(this); }
      close() { this.closed = true; }
      send(name, data) { this.dispatchEvent(new MessageEvent(name, { data: JSON.stringify(data) })); }
    };
  });
  let rows = [];
  await page.route('**/api/wonbank/**', route => {
    const path = new URL(route.request().url()).pathname;
    const send = (status, value) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(value) });
    if (path.endsWith('/auth/me')) return send(authenticated ? 200 : 401, authenticated ? BANK_CUSTOMER : {});
    if (path.endsWith('/notifications')) return send(200, { notifications: rows, hasNext: false, nextCursor: null });
    if (path.endsWith('/accounts')) return send(200, [BANK_ACCOUNT]);
    if (path.endsWith('/transactions')) return send(200, { transactions: BANK_TRANSACTIONS, hasNext: false, nextCursor: null });
    return send(404, {});
  });
  await page.goto('/tests/browser/banking-notifications-harness.html');
  if (authenticated) {
    await expect.poll(() => page.evaluate(() => window.bankStreams.length)).toBe(1);
    await page.evaluate(() => window.bankStreams[0].send('ready', { connected: true }));
  }
  return async (n = 1, amount = 1) => {
    rows.unshift({ notificationRef: `51000000-0000-4000-8000-${String(n).padStart(12, '0')}`, accountRef: BANK_ACCOUNT.accountRef,
      transactionRef: BANK_TRANSACTIONS[0].transactionRef, transactionType: 'ONE_WON_VERIFICATION', amountSigned: amount,
      currency: 'KRW', recordedAt: '2026-12-08T12:00:00+09:00', createdAt: '2026-12-08T12:00:00+09:00', readAt: null });
    await page.evaluate(ref => window.bankStreams[0].send('notification', { notificationRef: ref }), rows[0].notificationRef);
  };
}
for (const width of [320, 390]) test(`농업·보험·은행 어디서나 WON 입출금 배너와 슬라이드 애니메이션 (${width}px)`, async ({ page }) => {
  await page.setViewportSize({ width, height: 844 });
  const deposit = await setup(page);
  await deposit();
  const banner = page.getByRole('status', { name: '원뱅킹 입출금 알림' });
  await expect(banner).toHaveCount(0);
  await expect(banner).toBeVisible();
  await expect(banner).toContainText('[입금] 1원 · 원데이1234');
  await expect(banner).toContainText(BANK_ACCOUNT.maskedAccountNumber);
  await expect(banner.locator('img')).toHaveAttribute('src', /won-banking-icon/);
  await expect(banner).toHaveCSS('animation-name', 'bank-transaction-arrive');
  await expect(banner).toHaveCSS('background-color', 'rgba(218, 228, 232, 0.38)');
  await expect(banner).toHaveCSS('border-radius', '28px');
  await expect(banner).toBeInViewport();
  await page.getByRole('button', { name: '보험 화면' }).click();
  await expect(page.getByRole('heading', { name: '보험 서비스' })).toBeVisible();
  await expect(banner).toBeVisible();
  await page.waitForTimeout(450);
  await page.screenshot({ path: `/tmp/wonday-bank-deposit-notification-${width}.png` });
  await expect.poll(() => banner.getAttribute('class').catch(() => ''), {
    timeout: 4000, intervals: [50],
  }).toMatch(/is-leaving/);
  await expect(banner).toHaveCSS('animation-name', 'bank-transaction-leave');
  await expect(banner).toHaveCount(0);
  await page.getByRole('button', { name: '은행 화면' }).click();
  await expect(page.locator('.won-reference-home')).toBeVisible();
  await deposit(2, -25000);
  await expect(banner).toContainText('[출금] 25,000원');
  await page.getByRole('button', { name: '농업 화면' }).click();
  await expect(page.getByRole('heading', { name: '농업 서비스' })).toBeVisible();
  await expect(banner).toBeVisible();
  await page.getByRole('button', { name: '세션 종료' }).click();
  await expect(banner).toHaveCount(0);
  expect(await page.evaluate(() => window.bankStreams.every(stream => stream.closed))).toBe(true);
});
test('원뱅킹에 로그인하지 않은 상태에서는 다른 플랫폼에서도 SSE를 열지 않는다', async ({ page }) => {
  await setup(page, false);
  await expect(page.getByRole('heading', { name: '농업 서비스' })).toBeVisible();
  await page.getByRole('button', { name: '보험 화면' }).click();
  expect(await page.evaluate(() => window.bankStreams.length)).toBe(0);
  await expect(page.getByRole('status', { name: '원뱅킹 입출금 알림' })).toHaveCount(0);
});
