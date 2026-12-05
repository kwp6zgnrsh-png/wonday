import { test, expect } from '@playwright/test';

test.beforeEach(async ({ page }) => {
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

async function openPin(page) {
  await page.goto('/tests/browser/banking-harness.html');
  await page.getByRole('button', { name: '화면 목록', exact: true }).click();
  await page.locator('.screen-menu button').nth(11).click();
  await expect(page.locator('.pin-page')).toBeVisible();
}

test('PIN 내부에서 숫자·Backspace·Enter가 동작한다', async ({ page }) => {
  await openPin(page);
  await page.locator('.keypad button').first().focus();
  await page.keyboard.type('123456');
  await expect(page.locator('.pin-dots')).toHaveAttribute('aria-label', '6자리 입력됨');
  await page.keyboard.press('Backspace');
  await expect(page.locator('.pin-dots')).toHaveAttribute('aria-label', '5자리 입력됨');
  await page.keyboard.type('6');
  await expect(page.locator('.pin-dots')).toHaveAttribute('aria-label', '6자리 입력됨');
  await page.keyboard.press('Enter');
  await expect(page.locator('.pin-dots')).toHaveAttribute('aria-label', '0자리 입력됨');
  await expect(page.locator('.pin-page')).toContainText('한 번 더 입력해 주세요');
  await page.keyboard.type('123456');
  await expect(page.locator('.pin-dots')).toHaveAttribute('aria-label', '6자리 입력됨');
  await page.keyboard.press('Enter');
  await expect(page.locator('.pattern-page')).toBeVisible();
});

test('PIN 입력 중 Tab으로 외부 툴바로 이동해 Enter로 앱 선택 화면을 연다', async ({ page }) => {
  await openPin(page);
  await page.locator('.keypad button').first().focus();
  const toolbar = page.getByRole('button', { name: /앱 선택 화면/ });
  for (let index = 0; index < 30; index++) {
    await page.keyboard.press('Tab');
    if (await toolbar.evaluate(element => document.activeElement === element)) break;
  }
  await expect(toolbar).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('status')).toHaveText('앱 선택 화면이 열렸어요');
});

for(const mode of ['', '?global'])test('앱 선택 복귀 '+(mode||'banking'),async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.goto('/tests/browser/banking-harness.html'+mode);
 await page.getByRole('button',{name:'앱 선택 화면으로 돌아가기',exact:true}).click();
 await expect(page.getByRole('status')).toHaveText('앱 선택 화면이 열렸어요');
});

for (const width of [390, 800]) {
  test(`글로벌 권한 안내에서 실제 앱 선택 화면으로 복귀한다 (${width}px)`, async ({ page }) => {
    await page.setViewportSize({ width, height: 844 });
    await page.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? route.fulfill({ status: 401, json: {} }) : route.continue());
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