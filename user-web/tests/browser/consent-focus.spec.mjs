import { test, expect } from '@playwright/test';

test('미완독 안내에서 Tab을 순환하고 읽던 위치와 포커스로 복귀한다', async ({ page }) => {
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.goto('/tests/browser/consent-harness.html');
  await page.getByRole('button', { name: '약관 열기' }).click();
  const scroll = page.getByLabel('약관 전체 문서');
  await scroll.evaluate(element => { element.scrollTop = 120; });
  await page.getByRole('button', { name: '동의서 닫기' }).click();
  const resume = page.getByRole('button', { name: '계속 읽기' });
  const leave = page.getByRole('button', { name: '동의하지 않고 돌아가기' });
  await expect(resume).toBeFocused();
  await page.keyboard.press('Shift+Tab'); await expect(leave).toBeFocused();
  await page.keyboard.press('Tab'); await expect(resume).toBeFocused();
  await page.keyboard.press('Tab'); await expect(leave).toBeFocused();
  await page.keyboard.press('Escape'); await expect(scroll).toBeFocused();
  await expect(page.getByRole('alertdialog')).toHaveCount(0);
  expect(await scroll.evaluate(element => element.scrollTop)).toBe(120);
  await page.keyboard.press('Tab');
  await expect(page.getByRole('button', { name: '동의하고 돌아가기' })).toBeFocused();
  await page.keyboard.press('Shift+Tab'); await expect(scroll).toBeFocused();
  await page.keyboard.press('Tab'); await page.keyboard.press('Tab');
  await expect(page.getByRole('button', { name: '동의서 닫기' })).toBeFocused();
  await page.getByRole('button', { name: '동의서 닫기' }).click();
  await resume.click(); await expect(scroll).toBeFocused();
});
