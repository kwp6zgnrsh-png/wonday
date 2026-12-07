import { test, expect } from '@playwright/test';
import { mockBankingBackend, loginToBanking } from './banking-api-fixture.mjs';

test.beforeEach(async ({ page }) => {
  await mockBankingBackend(page);
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
});

for (const width of [360, 390]) {
  test(`제휴사 로고와 보험 이미지가 별도 요청 없이 표시되고 탭이 정렬된다 (${width}px)`, async ({ page }) => {
    await page.setViewportSize({ width, height: 844 });
    await page.goto('/tests/browser/banking-harness.html?honey');
    const tabs = page.getByRole('navigation', { name: '우리금융그룹 서비스' });
    const imageRequests = [];
    page.on('request', request => { if (request.resourceType() === 'image') imageRequests.push(request.url()); });
    for (const name of ['꿀 Pick', '보험']) {
      await tabs.getByRole('button', { name, exact: true }).click();
      const centers = await tabs.locator('button').evaluateAll(buttons => buttons.map(button => {
        const range = document.createRange(); range.selectNodeContents(button);
        const bounds = range.getBoundingClientRect(); return bounds.y + bounds.height / 2;
      }));
      expect(Math.max(...centers) - Math.min(...centers)).toBeLessThan(1);
    }
    const family = page.locator('.honey-insurance-family img');
    await expect(family).toHaveAttribute('src', /^data:image\/webp;base64,/);
    await family.evaluate(image => image.decode());
    await tabs.getByRole('button', { name: '꿀 Pick', exact: true }).click();
    await page.getByRole('button', { name: '다른 포인트 전환', exact: true }).click();
    for (const [name, count] of [['제휴사 포인트로 전환', 14], ['꿀머니로 전환', 4]]) {
      await page.getByRole('button', { name, exact: true }).click();
      const logos = page.locator('.honey-point-mark img');
      await expect(logos).toHaveCount(count);
      await logos.evaluateAll(images => Promise.all(images.map(image => image.decode())));
      expect(await logos.evaluateAll(images => images.every(image => image.src.startsWith('data:image/webp;base64,') && image.naturalWidth > 0))).toBe(true);
    }
    expect(imageRequests.filter(url => /partner-logos|insurance-family|insurance-diagnosis/.test(url))).toEqual([]);
  });
}

test('잔액의 한글·숫자 서체와 간격 및 메뉴 헤더 정렬을 유지한다', async ({ page }) => {
  await page.goto('/tests/browser/banking-harness.html');
  await loginToBanking(page);
  const balance = page.locator('.bank-balance-history strong');
  await expect(balance).toBeVisible();
  await page.evaluate(() => document.fonts.load('700 22px "Pretendard Variable"', '4,350 원'));
  await expect(balance).toHaveCSS('font-size', '22px');
  await expect(balance).toHaveCSS('font-weight', '700');
  await expect(balance).toHaveCSS('font-family', /Pretendard Variable/);
  await expect(balance).toHaveText(/^[\d,]+ 원$/);
  await expect(page.locator('.won-app-picker')).toHaveCount(0);
  await page.getByRole('button', { name: '전체메뉴', exact: true }).click();
  const centers = await page.locator('.bank-menu-header > *').evaluateAll(controls => controls.map(control => {
    const bounds = control.getBoundingClientRect(); return bounds.y + bounds.height / 2;
  }));
  expect(centers).toHaveLength(4);
  expect(Math.max(...centers) - Math.min(...centers)).toBeLessThan(1);
});

test('겨울 홈은 잘라낸 배경과 기존 눈 애니메이션을 사용한다', async ({ page }) => {
  await page.goto('/tests/browser/banking-harness.html?global');
  await page.getByRole('button', { name: '확인', exact: true }).click();
  await page.getByRole('button', { name: '안녕하세요 한국어', exact: true }).click();
  await loginToBanking(page);
  const scene = page.locator('.global-original-characters img');
  await expect(scene).toHaveAttribute('src', /^data:image\/webp;base64,/);
  await scene.evaluate(image => image.decode());
  expect(await scene.evaluate(image => [image.naturalWidth, image.naturalHeight])).toEqual([1179, 251]);
  await expect(scene).toHaveCSS('top', '0px');
  await expect(page.locator('.global-window-snow i')).toHaveCount(12);
});

test.describe('실제 앱 선택 화면에서 국내 뱅킹 복귀', () => {
  test.use({ hasTouch: true });
  for (const width of [390, 800]) {
    for (const input of ['touch', 'keyboard']) {
      test(`${width}px에서 ${input}으로 앱 선택 화면에 복귀한다`, async ({ page }) => {
        await page.setViewportSize({ width, height: 844 });
        await page.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/wonbank/') ? route.fallback() : new URL(route.request().url()).pathname.startsWith('/api/') ? route.fulfill({ status: 401, json: {} }) : route.continue());
        await page.route('https://api.open-meteo.com/**', route => route.abort());
        await page.goto('/');
        await expect(page.locator('.studio-side')).toBeHidden();
        await page.locator('.home-apps button').filter({ hasText: '우리WON뱅킹' }).click();
        await loginToBanking(page);
        await page.getByRole('button', { name: '전체메뉴', exact: true }).click();
        const exit = page.getByRole('button', { name: '앱 선택 화면으로 돌아가기', exact: true });
        await expect(exit).toBeVisible();
        expect(await exit.textContent()).toBe('');
        await expect(page.locator('.won-app-picker')).toHaveCount(0);
        expect(await exit.evaluate(button => {
          const r = button.getBoundingClientRect();
          return button.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2));
        })).toBe(true);
        if (input === 'touch') await exit.tap();
        else {
          await page.locator('.bank-menu-back').focus();
          await page.keyboard.press('Shift+Tab');
          await expect(exit).toBeFocused();
          await page.keyboard.press('Enter');
        }
        await expect(page.locator('.phone.launcher')).toBeVisible();
        await expect(page.locator('.home-apps button').filter({ hasText: '우리WON뱅킹' })).toBeVisible();
      });
    }
  }
});
