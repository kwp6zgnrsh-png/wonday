import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';

test.beforeEach(async ({ page }) => {
  await mockBankingBackend(page);
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
});

for (const viewport of [{ width: 360, height: 740 }, { width: 390, height: 844 }]) {
  test(`꿀머니 마지막 콘텐츠와 하단 시트를 조작할 수 있다 (${viewport.width}px)`, async ({ page }) => {
    await page.setViewportSize(viewport);
    await page.goto('/tests/browser/banking-harness.html?honey');
    const host = page.locator('.won-banking-screen');
    const bounds = await host.boundingBox();
    const screen = page.locator('.honey-screen');
    await expect(screen).toBeVisible();
    const screenBounds = await screen.boundingBox();
    expect(Math.abs(screenBounds.height - bounds.height)).toBeLessThan(2);
    const last = page.getByRole('button', { name: '유니버설뱅킹 해지', exact: true });
    await last.scrollIntoViewIfNeeded();
    const lastBounds = await last.boundingBox();
    expect(lastBounds.y + lastBounds.height).toBeLessThanOrEqual(bounds.y + bounds.height + 1);
    await last.click();
    await expect(page.locator('.honey-overlay')).toBeVisible();
    await page.getByRole('button', { name: '확인', exact: true }).click();
    await page.getByRole('button', { name: /꿀머니, 이렇게도 쓸 수 있어요/ }).click();
    const sheet = page.locator('.honey-usage-sheet');
    await expect(sheet).toBeVisible();
    const sheetBounds = await sheet.boundingBox();
    expect(sheetBounds.y + sheetBounds.height).toBeLessThanOrEqual(bounds.y + bounds.height + 1);
    await page.getByRole('button', { name: '꿀머니 적금으로 넣기' }).click();
    await expect(page.locator('.honey-usage-page')).toBeVisible();
  });
}

test('활성 가입 화면만 목록에 표시하고 보류한 PIN의 hash 진입을 차단한다', async ({ page }) => {
  await page.goto('/tests/browser/banking-harness.html#pin');
  await expect(page.locator('.welcome-content')).toBeVisible();
  await expect(page.locator('.pin-page')).toHaveCount(0);
  await page.getByRole('button', { name: '화면 목록', exact: true }).click();
  await expect(page.locator('.screen-menu button')).toHaveCount(7);
  await expect(page.locator('.screen-menu')).not.toContainText('계좌인증');
  await expect(page.locator('.screen-menu')).not.toContainText('고객정보 등록');
  await page.locator('.screen-menu button').nth(5).click();
  await expect(page.locator('.bank-signup-form')).toBeVisible();
  await expect(page.getByRole('button', { name: '회원가입 완료', exact: true })).toBeDisabled();
});

test('로그인 정보 화면에서도 키보드로 앱 선택 화면에 복귀할 수 있다', async ({ page }) => {
  await page.goto('/tests/browser/banking-harness.html');
  await page.getByRole('button', { name: '화면 목록', exact: true }).click();
  await page.locator('.screen-menu button').nth(5).click();
  await expect(page.locator('.bank-signup-form')).toBeVisible();
  const exit = page.getByRole('button', { name: '앱 선택 화면으로 돌아가기', exact: true });
  await exit.focus(); await page.keyboard.press('Enter');
  await expect(page.getByRole('status')).toHaveText('앱 선택 화면이 열렸어요');
});

for(const mode of [''])test('앱선택 버튼 제거 '+(mode||'banking'),async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.goto('/tests/browser/banking-harness.html'+mode);
 await expect(page.locator('.won-banking-screen')).toBeVisible();
 await expect(page.locator('.won-app-picker')).toHaveCount(0);
 await expect(page.locator('.won-app-exit')).toBeVisible();
});

for (const width of [390, 800]) {
  test(`글로벌 권한 안내에서 실제 앱 선택 화면으로 복귀한다 (${width}px)`, async ({ page }) => {
    await page.setViewportSize({ width, height: 844 });
    await page.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/wonbank/') ? route.fallback() : new URL(route.request().url()).pathname.startsWith('/api/') ? route.fulfill({ status: 401, json: {} }) : route.continue());
    await page.route('https://api.open-meteo.com/**', route => route.abort());
    await page.goto('/');
    await expect(page.locator('.studio-side')).toBeHidden();
    await page.locator('.home-apps button').filter({ hasText: '우리WON글로벌' }).click();
    const returnButton = page.getByRole('button', { name: '앱 선택 화면으로 돌아가기', exact: true });
    await expect(returnButton).toBeVisible();
    await returnButton.click();
    await expect(page.locator('.phone.launcher')).toBeVisible();
    await expect(page.locator('.home-apps button').filter({ hasText: '우리WON글로벌' })).toBeVisible();
  });
}
