import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_ACCOUNT } from '../banking-api-support.mjs';
const destination = '1002000123456';
const postResult = request => ({ transferRef: request.transferRef, transactionRef: '42000000-0000-4000-8000-000000000001', sourceAccountRef: request.sourceAccountRef,
  destinationBankCode: request.destinationBankCode, destinationLastFour: request.destinationAccountNumber.slice(-4), amount: request.amount, currency: 'KRW', completedAt: '2026-12-08T09:00:00+09:00' });
async function setup(page, mode = 'success') {
  await mockBankingBackend(page, { session: 'authenticated' });
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
  let balance = BANK_ACCOUNT.balance; let committed = null;
  const writes = [], events = [];
  const commit = request => { if (!committed) { committed = postResult(request); balance -= request.amount; } };
  await page.route('**/api/wonbank/accounts', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([{ ...BANK_ACCOUNT, balance }]) }));
  await page.route('**/api/wonbank/transfers', async route => {
    const body = route.request().postDataJSON(); writes.push(body); events.push('POST');
    expect(route.request().headers()['x-csrf-token']).toBe('browser-csrf-test');
    if (mode === 'success' || mode === 'querySuccess' || writes.length > 1) commit(body);
    await route.fulfill({ status: mode !== 'success' && writes.length === 1 ? 503 : 200, contentType: 'application/json', body: JSON.stringify(mode !== 'success' && writes.length === 1 ? {} : committed) });
  });
  await page.route('**/api/wonbank/transfers/*', async route => {
    events.push('GET');
    await route.fulfill({ status: committed ? 200 : 404, contentType: 'application/json', body: JSON.stringify(committed ? { ...committed, status: 'SUCCEEDED', failureCode: null, requestedAt: '2026-12-08T08:59:59+09:00' } : { code: 'TRANSFER_NOT_FOUND' }) });
  });
  await page.goto('/tests/browser/banking-harness.html');
  await page.getByRole('button', { name: '이체', exact: true }).click();
  return { writes, events, finish: () => commit(writes[0]) };
}
async function toConfirm(page, width = 390) {
  await expect(page.getByRole('heading', { name: '어디로 이체하시겠어요?', exact: true })).toBeVisible();
  await page.getByLabel('받는 계좌번호', { exact: true }).fill(destination);
  await expect(page.getByLabel('받는 계좌번호', { exact: true })).toHaveValue('1002-000-123456');
  await page.screenshot({ path: `/tmp/wonday-transfer-recipient-${width}.png` });
  await page.getByRole('button', { name: '다음', exact: true }).click();
  const amount = page.getByLabel('이체 금액', { exact: true });
  await expect(amount).toBeFocused(); await expect(amount).toBeInViewport();
  await page.getByRole('button', { name: '전액', exact: true }).click();
  await expect(amount).toHaveValue(BANK_ACCOUNT.balance.toLocaleString('ko-KR'));
  await page.getByRole('button', { name: '+1만', exact: true }).click();
  await expect(page.getByRole('button', { name: '확인', exact: true })).toBeDisabled();
  await amount.fill('25000');
  await expect(page.locator('.bank-transfer-keypad')).toBeInViewport();
  await page.screenshot({ path: `/tmp/wonday-transfer-amount-${width}.png` });
  await page.getByRole('button', { name: '확인', exact: true }).click();
  await expect(page.locator('.bank-transfer-chosen-amount')).toHaveText('25,000원');
  await page.screenshot({ path: `/tmp/wonday-transfer-details-${width}.png` });
  await page.getByRole('button', { name: '다음', exact: true }).click();
  await expect(page.getByRole('dialog', { name: '계좌 비밀번호', exact: true })).toBeVisible();
  await page.screenshot({ path: `/tmp/wonday-transfer-pin-${width}.png` });
  await page.keyboard.type('9876');
  await expect(page.getByRole('dialog', { name: '계좌 비밀번호', exact: true })).toHaveCount(0);
  await expect(page.locator('.transfer-confirm')).toBeVisible();
  await expect(page.getByRole('button', { name: '이체', exact: true })).toBeEnabled();
  await page.screenshot({ path: `/tmp/wonday-transfer-confirm-${width}.png` });
}
for (const width of [320, 390]) test(`사진 순서의 이체 화면·임의 비밀번호·API 완료 (${width}px)`, async ({ page }) => {
  await page.setViewportSize({ width, height: 844 });
  const fixture = await setup(page); await toConfirm(page, width);
  expect(fixture.writes).toHaveLength(0);
  await page.getByRole('button', { name: '이체', exact: true }).click();
  await expect(page.locator('.transfer-complete')).toBeVisible();
  expect(fixture.events).toEqual(['POST']);
  expect(fixture.writes).toHaveLength(1);
  expect(Object.keys(fixture.writes[0]).sort()).toEqual(['transferRef', 'sourceAccountRef', 'destinationBankCode', 'destinationAccountNumber', 'amount'].sort());
  await page.screenshot({ path: `/tmp/wonday-transfer-complete-${width}.png` });
  await page.getByRole('button', { name: '이체확인증 보기' }).click();
  await expect(page.getByRole('dialog', { name: '이체확인증', exact: true })).not.toContainText('42000000');
  await expect(page.getByRole('dialog', { name: '이체확인증', exact: true })).toContainText('25,000');
  await page.getByLabel('이체확인증 닫기', { exact: true }).click();
  await page.getByRole('button', { name: '확인', exact: true }).click();
  await expect(page.locator('.bank-balance-history strong')).toHaveText('72,531 원');
});
test('응답 불명·미발견은 같은 본문으로 재전송하며 조회를 먼저 한다', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const fixture = await setup(page, 'pendingRetry'); await toConfirm(page);
  await page.getByRole('button', { name: '이체', exact: true }).click();
  await expect(page.locator('.transfer-pending')).toBeVisible();
  expect(fixture.events).toEqual(['POST', 'GET']);
  await page.getByRole('button', { name: '같은 요청으로 다시 전송', exact: true }).click();
  await expect(page.locator('.transfer-complete')).toBeVisible();
  expect(fixture.events).toEqual(['POST', 'GET', 'GET', 'POST']);
  expect(fixture.writes[0]).toEqual(fixture.writes[1]);
});
test('새로고침 후에는 저장된 요청을 조회로 복구하고 새 POST는 보내지 않는다', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const fixture = await setup(page, 'pendingReload'); await toConfirm(page);
  await page.getByRole('button', { name: '이체', exact: true }).click();
  await expect(page.locator('.transfer-pending')).toBeVisible();
  fixture.finish(); await page.reload();
  await page.locator('.bank-transfer-pending-banner').click();
  await expect(page.locator('.transfer-complete')).toBeVisible();
  expect(fixture.writes).toHaveLength(1); expect(fixture.events).toEqual(['POST', 'GET', 'GET']);
});
