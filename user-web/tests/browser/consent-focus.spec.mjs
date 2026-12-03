import { test, expect } from '@playwright/test';
test('필수 동의 누락 시 정확한 칸으로 이동하고 키보드로 완료한다', async ({ page }) => {
 await page.goto('/tests/browser/consent-harness.html');
 await page.getByRole('button',{name:'약관 열기'}).click();
 await page.getByRole('button',{name:'동의하기',exact:true}).click();
 const first=page.locator('[data-consent-choice="0-0"] input').first();
 await expect(first).toBeFocused();await page.keyboard.press('Space');
 await page.getByRole('button',{name:'동의하기',exact:true}).click();
 const second=page.locator('[data-consent-choice="1-0"] input').first();
 await expect(second).toBeFocused();await expect(second).toBeInViewport();await page.keyboard.press('Space');
 await page.getByRole('button',{name:'동의하기',exact:true}).click();
 await expect(page.getByRole('dialog')).toHaveCount(0);
 await expect(page.getByRole('button',{name:'약관 열기'})).toBeFocused();
});
