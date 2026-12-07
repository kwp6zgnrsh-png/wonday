import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_ACCOUNT } from '../banking-api-support.mjs';
const other = { ...BANK_ACCOUNT, accountRef: '20000000-0000-4000-8000-000000000002', maskedAccountNumber: '****-***-**9876', balance: 12345 };
async function setup(page) {
  await mockBankingBackend(page, { session: 'authenticated' });
  await page.route('**/api/wonbank/accounts', route => route.fulfill({ json: [BANK_ACCOUNT, other] }));
  await page.route(`**/api/wonbank/accounts/${other.accountRef}/transactions*`, route => route.fulfill({ json: { transactions: [], hasNext: false, nextCursor: null } }));
  await page.goto('/tests/browser/banking-harness.html');
}
for (const width of [320, 390]) test(`일반 원뱅킹 세 진입점에서 실제 계좌 선택·조회·이체 (${width}px)`, async ({ page }) => {
  await page.setViewportSize({ width, height: 844 }); await setup(page);
  const writes = [];
  await page.route('**/api/wonbank/transfers', route => {
    const body = route.request().postDataJSON(); writes.push(body);
    return route.fulfill({ json: { transferRef: body.transferRef, transactionRef: '42000000-0000-4000-8000-000000000001', sourceAccountRef: body.sourceAccountRef,
      destinationBankCode: body.destinationBankCode, destinationLastFour: body.destinationAccountNumber.slice(-4), amount: body.amount, currency: 'KRW', completedAt: '2026-12-08T12:00:00+09:00' } });
  });
  await page.getByLabel('전체메뉴', { exact: true }).click();
  const entry = page.locator('.bank-menu-section button').filter({ hasText: /^전체계좌조회$/ });
  await entry.click();
  const accounts = page.getByRole('dialog', { name: '전체계좌조회', exact: true });
  await expect(accounts).toContainText('97,531'); await expect(accounts).toContainText('12,345');
  await expect(accounts).not.toContainText('로그인된 체험 화면');
  await page.screenshot({ path: `/tmp/wonday-menu-accounts-${width}.png` });
  await accounts.locator('.bank-live-accounts > button').filter({ hasText: '9876' }).click();
  await page.getByLabel('홈으로 돌아가기', { exact: true }).click();
  await expect(page.locator('.bank-balance-history')).toContainText('12,345');
  await page.locator('.bank-balance-history').click();
  await page.getByRole('button', { name: '관리', exact: true }).click();
  const management = page.getByRole('dialog', { name: '계좌 관리', exact: true });
  await expect(management).toBeVisible(); await expect(management).not.toContainText('아직 연결되지');
  await expect(management.locator('[aria-pressed=true]')).toContainText('9876');
  await page.screenshot({ path: `/tmp/wonday-history-account-management-${width}.png` });
  await page.keyboard.press('Escape'); await expect(management).toHaveCount(0);
  await expect(page.getByRole('button', { name: '관리', exact: true })).toBeFocused();
  await page.locator('.transaction-actions').getByRole('button', { name: '이체', exact: true }).click();
  await expect(page.getByRole('heading', { name: '어디로 이체하시겠어요?', exact: true })).toBeVisible();
  await page.getByLabel('받는 계좌번호', { exact: true }).fill('1002000123456');
  await page.getByRole('button', { name: '다음', exact: true }).click();
  await expect(page.locator('.bank-transfer-party').first()).toContainText('9876');
  await page.getByLabel('이체 금액', { exact: true }).fill('100');
  await page.getByRole('button', { name: '확인', exact: true }).click();
  await page.getByRole('button', { name: '다음', exact: true }).click(); await page.keyboard.type('9876');
  expect(writes).toHaveLength(0);
  await page.getByRole('button', { name: '이체', exact: true }).click();
  await expect(page.locator('.transfer-complete')).toBeVisible();
  expect(writes).toHaveLength(1); expect(writes[0].sourceAccountRef).toBe(other.accountRef); expect(writes[0].amount).toBe(100);
});
