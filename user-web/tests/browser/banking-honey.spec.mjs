import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_CUSTOMER } from '../banking-api-support.mjs';
for (const width of [320, 390]) test(`실제 꿀머니 잔액과 조회 실패를 구분한다 (${width}px)`, async ({ page }) => {
  await mockBankingBackend(page, { session: 'authenticated' });
  let balance = 20000, failed = false;
  await page.route('**/api/wonbank/honey/balance', route => route.fulfill({ status: failed ? 503 : 200,
    json: failed ? {} : { customerRef: BANK_CUSTOMER.customerRef, balance } }));
  await page.setViewportSize({ width, height: 844 });
  await page.goto('/tests/browser/banking-harness.html?honey');
  await expect(page.locator('.honey-wallet-balance')).toHaveText('20,000 P');
  balance = 17000;
  await page.getByRole('button', { name: '잔액 새로고침', exact: true }).click();
  await expect(page.locator('.honey-wallet-balance')).toHaveText('17,000 P');
  await expect(page.locator('.honey-wallet-refresh')).not.toHaveAttribute('data-banking-unavailable');
  await page.locator('.honey-hero').screenshot({ path: `/tmp/wonday-bank-honey-${width}.png` });
  expect(await page.locator('.honey-hero').evaluate(el => el.scrollWidth > el.clientWidth)).toBe(false);
  failed = true;
  await page.getByRole('button', { name: '잔액 새로고침', exact: true }).click();
  await expect(page.locator('.honey-wallet-balance')).toHaveText('조회 필요');
  await expect(page.locator('.honey-wallet-status [role=alert]')).toBeVisible();
  failed = false; balance = 0;
  await page.getByRole('button', { name: '잔액 새로고침', exact: true }).click();
  await expect(page.locator('.honey-wallet-balance')).toHaveText('0 P');
});
