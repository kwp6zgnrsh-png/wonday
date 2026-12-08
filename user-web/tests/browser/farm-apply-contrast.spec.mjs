import { test, expect } from '@playwright/test';
import { detail, page as postingPage, posting } from '../farm-job-support.mjs';
import { WORKER, CSRF } from '../farm-login-support.mjs';

function contrast(a, b) {
  const luminance = color => {
    const [r,g,b] = color.match(/[\d.]+/g).slice(0,3).map(Number).map(v => {
      const channel = v / 255;
      return channel <= .04045 ? channel / 12.92 : ((channel + .055) / 1.055) ** 2.4;
    });
    return .2126*r + .7152*g + .0722*b;
  };
  const values = [luminance(a), luminance(b)].sort((x,y) => y-x);
  return (values[0]+.05)/(values[1]+.05);
}

for (const width of [390, 320]) test(`근무일 일반·선택 테두리가 초점 없이도 패널과 3:1 이상 대비 (${width}px)`, async ({page}) => {
  await page.setViewportSize({width:1400,height:1000});
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
  await page.route(/^http:\/\/127\.0\.0\.1:5178\/api\//, async route => {
    const path = new URL(route.request().url()).pathname;
    const value = path.endsWith('/auth/me') ? WORKER : path.endsWith('/auth/csrf') ? CSRF :
      path.endsWith('/job-postings/1') ? detail(1) : path.endsWith('/job-postings') ? postingPage([posting(1)]) :
      path.endsWith('/favorites/status') ? {items:[{jobPostingId:1,available:true,favorite:false,version:0,favoritedAt:null,updatedAt:null}]} :
      path.endsWith('/summary') ? {totalCount:0} : {};
    await route.fulfill({json:value});
  });
  await page.goto('/');
  await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
  await page.locator('.farm-home-job-row').first().click();
  await page.setViewportSize({width,height:844});
  const dates = page.locator('.farm-posting-apply-panel .farm-server-date');
  await expect(dates).toHaveCount(2);
  await dates.first().click();
  await page.locator('.farm-server-apply .primary').focus();
  await page.mouse.move(0,0);
  await expect(dates.first()).toHaveAttribute('aria-pressed','true');
  await expect(dates.nth(1)).toHaveAttribute('aria-pressed','false');
  for (const row of await dates.all()) {
    const colors = await row.evaluate(el => {
      const style=getComputedStyle(el), panel=getComputedStyle(el.closest('.farm-posting-apply-panel'));
      return {border:style.borderTopColor,panel:panel.backgroundColor,width:parseFloat(style.borderTopWidth),hover:el.matches(':hover'),focus:el.matches(':focus')};
    });
    expect(colors.hover).toBe(false);
    expect(colors.focus).toBe(false);
    expect(colors.width).toBeGreaterThanOrEqual(1);
    expect(contrast(colors.border,colors.panel)).toBeGreaterThanOrEqual(3);
  }
});
