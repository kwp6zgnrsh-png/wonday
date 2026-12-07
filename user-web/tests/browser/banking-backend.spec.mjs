import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';

test('복원된 서버 세션으로 홈과 1원 인증 입금 내역을 조회한다', async ({ page }) => {
  await mockBankingBackend(page, { session: 'authenticated' });
  await page.goto('/tests/browser/banking-harness.html');
  await expect(page.locator('.bank-balance-history strong')).toHaveText('97,531 원');
  await expect(page.locator('.bank-account-top')).toContainText('4321');
  await page.locator('.bank-balance-history').click();
  await expect(page.locator('.transaction-list')).toContainText('원데이1234');
  await expect(page.locator('.transaction-list')).toContainText('-25,000원');
  await page.locator('.transaction-list>button').first().click();
  await expect(page.locator('.salary-history-receipt')).toContainText('원데이1234');
});

test('직접 꿀머니 진입과 자동 로그인 버튼도 401을 우회하지 못한다', async ({ page }) => {
  await mockBankingBackend(page, { session: 'anonymous' });
  await page.goto('/tests/browser/banking-harness.html?honey');
  await expect(page.locator('.welcome-content')).toBeVisible();
  await expect(page.locator('.honey-screen')).toHaveCount(0);
  await page.getByRole('button', { name: '바로 로그인', exact: true }).click();
  await expect(page.locator('.bank-login-certificate')).toBeVisible();
  await expect(page.locator('.won-reference-home')).toHaveCount(0);
});

test('계좌 조회 장애는 0원으로 위장하지 않는다', async ({ page }) => {
  await mockBankingBackend(page, { session: 'authenticated' });
  await page.route('**/api/wonbank/accounts', route => route.fulfill({ status: 503, json: {} }));
  await page.goto('/tests/browser/banking-harness.html');
  await expect(page.locator('.bank-balance-history strong')).toHaveText('조회 불가');
  await expect(page.locator('.bank-balance-history')).toBeDisabled();
  await expect(page.locator('.banking-session-error')).toBeVisible();
});

test('기존 로그아웃 버튼은 CSRF를 사용해 서버 세션을 종료한다', async ({ page }) => {
  await mockBankingBackend(page, { session: 'authenticated' });
  await page.goto('/tests/browser/banking-harness.html');
  await page.getByRole('button', { name: '전체메뉴', exact: true }).click();
  const requested = page.waitForRequest(request => request.url().endsWith('/api/wonbank/auth/logout'));
  await page.locator('.bank-menu-logout').click();
  const request = await requested;
  expect(request.method()).toBe('POST');
  expect(request.headers()['x-csrf-token']).toBe('browser-csrf-test');
  await expect(page.locator('.welcome-content')).toBeVisible();
  await expect(page.locator('.bank-balance-history')).toHaveCount(0);
  await page.getByRole('button', { name: '바로 로그인', exact: true }).click();
  await expect(page.locator('.bank-login-certificate')).toBeVisible();
});
