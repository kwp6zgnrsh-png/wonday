import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_ACCOUNT, BANK_TRANSACTIONS } from '../banking-api-support.mjs';
const ref = n => `61000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const second = { ...BANK_ACCOUNT, accountRef: '20000000-0000-4000-8000-000000000002', maskedAccountNumber: '****-***-**9876' };
const make = (n, extra = {}) => ({ notificationRef: ref(n), accountRef: BANK_ACCOUNT.accountRef,
  transactionRef: BANK_TRANSACTIONS[0].transactionRef, transactionType: 'ONE_WON_VERIFICATION', amountSigned: 1,
  currency: 'KRW', recordedAt: BANK_TRANSACTIONS[0].recordedAt, createdAt: BANK_TRANSACTIONS[0].recordedAt, readAt: null, ...extra });
async function setup(page, { global = false, failRead = false } = {}) {
  await mockBankingBackend(page, { session: 'authenticated' });
  const notes = [make(3), make(2, { accountRef: second.accountRef, recordedAt: '2025-01-01T09:00:00+09:00' }), make(1, { readAt: '2026-12-08T12:00:00+09:00' })];
  const reads = [], transactionQueries = [];
  await page.route('**/api/wonbank/accounts', route => route.fulfill({ json: [BANK_ACCOUNT, second] }));
  await page.route('**/api/wonbank/notifications**', async route => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith('/unread-count')) return route.fulfill({ json: { unreadCount: notes.filter(row => !row.readAt).length } });
    if (url.pathname.endsWith('/read')) {
      expect(route.request().headers()['x-csrf-token']).toBe('browser-csrf-test');
      reads.push(url.pathname);
      if (failRead) return route.fulfill({ status: 503, json: {} });
      const note = notes.find(row => url.pathname.includes(row.notificationRef)); note.readAt = '2026-12-08T13:00:00+09:00';
      return route.fulfill({ json: { notificationRef: note.notificationRef, readAt: note.readAt } });
    }
    const unreadOnly = url.searchParams.get('unreadOnly') === 'true';
    const more = url.searchParams.has('cursor');
    const rows = unreadOnly ? notes.filter(row => !row.readAt) : more ? [notes[1], notes[2]] : notes.slice(0, 2);
    return route.fulfill({ json: { notifications: rows, nextCursor: !unreadOnly && !more ? 2 : null, hasNext: !unreadOnly && !more } });
  });
  await page.route(`**/api/wonbank/accounts/${second.accountRef}/transactions*`, route => {
    const url = new URL(route.request().url()); transactionQueries.push(url.search);
    const more = url.searchParams.has('cursor');
    return route.fulfill({ json: { transactions: more ? [{ ...BANK_TRANSACTIONS[0], recordedAt: '2025-01-01T09:00:00+09:00' }] : [BANK_TRANSACTIONS[1]], nextCursor: more ? null : 20, hasNext: !more } });
  });
  await page.goto('/tests/browser/banking-harness.html' + (global ? '?global' : ''));
  return { reads, transactionQueries, add() { notes.unshift(make(4)); } };
}
for (const width of [320, 390]) test(`종 개수·더보기·읽음 처리·다른 계좌의 오래된 거래 이동 (${width}px)`, async ({ page }) => {
  await page.setViewportSize({ width, height: 844 }); const f = await setup(page);
  const bell = page.locator('.bank-notification-bell'); await expect(bell).toHaveAccessibleName('알림, 안 읽은 알림 2개');
  await expect(bell).not.toHaveAttribute('data-banking-unavailable'); await bell.click();
  await expect(page.getByRole('region', { name: '알림함' })).toBeVisible();
  await expect(page.locator('.bank-notification-list > button.is-unread')).toHaveCount(2);
  await page.getByRole('button', { name: '알림 더보기', exact: true }).click();
  await expect(page.locator('.bank-notification-list > button.is-read,.bank-notification-list > button.is-unread')).toHaveCount(3);
  await page.screenshot({ path: `/tmp/wonday-bank-inbox-${width}.png` });
  await page.locator('.bank-notification-list > button.is-unread').nth(1).click();
  await expect(page.locator('.transfer-detail-account')).toContainText('원뱅킹 입출금통장');
  await expect(page.locator('.salary-history-receipt')).not.toContainText('9876');
  await expect(page.locator('.salary-history-receipt')).not.toContainText('거래 참조값');
  await expect(page.locator('.salary-history-receipt')).not.toContainText('30000000-0000-4000-8000-000000000003');
  await expect(page.locator('.salary-history-receipt')).toContainText('2025');
  await expect(page.locator('.salary-history-receipt')).toContainText('원데이1234');
  expect(f.reads).toHaveLength(1); expect(f.transactionQueries).toEqual(['?size=20', '?size=20&cursor=20']);
  await page.screenshot({ path: `/tmp/wonday-bank-notification-transaction-${width}.png` });
  await page.getByRole('button', { name: '뒤로', exact: true }).click();
  await page.getByRole('button', { name: '뒤로', exact: true }).click();
  await expect(page.locator('.bank-notification-summary')).toContainText('안 읽은 알림 1개');
  await page.getByRole('button', { name: '안 읽음', exact: true }).click();
  await expect(page.locator('.bank-notification-list > button.is-unread')).toHaveCount(1);
  await page.getByLabel('알림함 닫기', { exact: true }).click();
  await expect(bell).toHaveAccessibleName('알림, 안 읽은 알림 1개');
  f.add(); await page.evaluate(() => window.dispatchEvent(new Event('wonday:bank-notifications-changed')));
  await expect(bell).toHaveAccessibleName('알림, 안 읽은 알림 2개');
});
test('읽음 실패는 목록에 남기며 거래내역으로 이동하지 않는다', async ({ page }) => {
  await setup(page, { failRead: true }); await page.locator('.bank-notification-bell').click();
  await page.locator('.bank-notification-list > button.is-unread').first().click();
  await expect(page.getByRole('alert')).toContainText('읽음 처리를 완료하지 못했어요');
  await expect(page.locator('.bank-notification-list > button.is-unread')).toHaveCount(2);
  await expect(page.locator('.salary-history-receipt')).toHaveCount(0);
});
test('글로벌 홈에서도 같은 알림함을 사용한다', async ({ page }) => {
  await setup(page, { global: true }); await page.locator('.bank-notification-bell').click();
  await expect(page.getByRole('region', { name: 'Notification inbox' })).toBeVisible();
  await expect(page.locator('.bank-notification-summary')).toContainText('2 unread notifications');
});
