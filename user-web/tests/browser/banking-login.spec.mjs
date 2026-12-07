import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_CREDENTIALS } from '../banking-api-support.mjs';

test.beforeEach(async ({ page }) => {
  await mockBankingBackend(page, { session: 'anonymous' });
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
});

async function openId(page) {
  await page.goto('/tests/browser/banking-harness.html');
  await page.getByRole('button', { name: '바로 로그인', exact: true }).click();
  await page.getByRole('button', { name: '다른 방법으로 로그인', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: '아이디', exact: true }).click();
}

for (const width of [320, 390]) test(`참고 이미지의 로그인 흐름과 키보드 입력 (${width}px)`, async ({ page }) => {
  await page.setViewportSize({ width, height: 844 });
  await page.goto('/tests/browser/banking-harness.html');
  const direct = page.getByRole('button', { name: '바로 로그인', exact: true });
  await expect(direct).toHaveCSS('color', 'rgb(109, 116, 124)');
  await expect(direct).toHaveCSS('text-decoration-line', 'underline');
  await expect(direct).toHaveCSS('background-image', 'none');
  await expect(page.locator('.start-button')).toHaveCSS('background-color', 'rgb(255, 255, 255)');
  await direct.click();
  await expect(page.getByRole('heading', { name: '우리WON인증서', exact: true })).toBeVisible();
  await expect(page.locator('.bank-login-certificate-art')).toBeVisible();
  if (width === 390) await page.screenshot({ path: '/tmp/wonday-banking-login-certificate.png' });
  const other = page.getByRole('button', { name: '다른 방법으로 로그인', exact: true });
  await other.click();
  const sheet = page.getByRole('dialog', { name: '어떤 방법으로 로그인할까요?' });
  await expect(sheet).toBeVisible();
  const close = sheet.getByRole('button', { name: '로그인 방법 닫기' });
  await expect(close).toBeFocused();
  await page.keyboard.press('Shift+Tab');
  await expect(sheet.getByRole('button', { name: '아이디', exact: true })).toBeFocused();
  await page.keyboard.press('Tab'); await expect(close).toBeFocused();
  if (width === 390) await page.screenshot({ path: '/tmp/wonday-banking-login-methods.png' });
  await page.keyboard.press('Escape'); await expect(other).toBeFocused();
  await other.click();
  await sheet.getByRole('button', { name: '아이디', exact: true }).click();
  const loginId = page.getByRole('textbox', { name: '아이디', exact: true });
  await expect(loginId).toBeFocused();
  await expect(page.locator('.bank-login-submit')).toHaveCount(0);
  await page.keyboard.type(BANK_CREDENTIALS.loginId);
  await page.keyboard.press('Tab');
  await expect(page.getByLabel('비밀번호', { exact: true })).toBeFocused();
  await page.keyboard.type(BANK_CREDENTIALS.password);
  const submit = page.getByRole('button', { name: '로그인하기', exact: true });
  await expect(submit).toBeVisible();
  await expect(submit).toHaveCSS('background-image', /linear-gradient/);
  await expect(submit).toHaveCSS('border-radius', await other.evaluate(element => getComputedStyle(element).borderRadius));
  const formBox = await page.locator('.bank-login-form').boundingBox();
  const submitBox = await submit.boundingBox();
  expect(Math.abs(submitBox.x + submitBox.width / 2 - formBox.x - formBox.width / 2)).toBeLessThan(1);
  await submit.hover();
  await expect(submit).toHaveCSS('filter', 'brightness(0.9)');
  const bounds = await submit.boundingBox(); expect(bounds.width).toBeLessThan(150);
  const form = await page.locator('.bank-login-form').boundingBox(); expect(form.width).toBeLessThanOrEqual(width);
  if (width === 390) await page.screenshot({ path: '/tmp/wonday-banking-login-id.png' });
  const requested = page.waitForRequest(request => request.url().endsWith('/api/wonbank/auth/login'));
  await page.keyboard.press('Enter');
  const request = await requested;
  expect(request.method()).toBe('POST'); expect(request.postDataJSON()).toEqual(BANK_CREDENTIALS);
  expect(request.headers()['x-csrf-token']).toBe('browser-csrf-test');
  await expect(page.locator('.bank-balance-history strong')).toHaveText('97,531 원');
  await expect(page.locator('.bank-login')).toHaveCount(0);
});

test('잘못된 자격 증명은 입력 화면에 남고 비밀번호를 지운다', async ({ page }) => {
  await openId(page);
  await page.getByRole('textbox', { name: '아이디', exact: true }).fill(BANK_CREDENTIALS.loginId);
  await page.getByLabel('비밀번호', { exact: true }).fill('WrongPass123!');
  await page.getByRole('button', { name: '로그인하기', exact: true }).click();
  await expect(page.locator('.bank-login-error')).toContainText('아이디 또는 비밀번호');
  await expect(page.getByLabel('비밀번호', { exact: true })).toHaveValue('');
  await expect(page.locator('.won-reference-home')).toHaveCount(0);
  await page.getByLabel('비밀번호', { exact: true }).fill(BANK_CREDENTIALS.password);
  await page.getByRole('button', { name: '로그인하기', exact: true }).click();
  await expect(page.locator('.won-reference-home')).toBeVisible();
});

test('아이디 화면 뒤로가기는 인증서 안내와 시작 화면으로 돌아간다', async ({ page }) => {
  await openId(page);
  await page.getByRole('textbox', { name: '아이디', exact: true }).fill(BANK_CREDENTIALS.loginId);
  await page.getByLabel('비밀번호', { exact: true }).fill(BANK_CREDENTIALS.password);
  await page.locator('.bank-login-header button').click();
  await expect(page.locator('.bank-login-certificate')).toBeVisible();
  await page.getByRole('button', { name: '다른 방법으로 로그인', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: '아이디', exact: true }).click();
  await expect(page.getByLabel('비밀번호', { exact: true })).toHaveValue('');
  await page.locator('.bank-login-header button').click();
  await page.locator('.bank-login-header button').click();
  await expect(page.locator('.welcome-content')).toBeVisible();
});
