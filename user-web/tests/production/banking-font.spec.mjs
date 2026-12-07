import { test, expect } from '@playwright/test';
import { mockBankingBackend, loginToBanking } from '../browser/banking-api-fixture.mjs';

test('초기 CSS에 폰트를 인라인하지 않고 잔액의 한글·숫자가 공용 폰트를 공유한다', async ({ page }) => {
  await mockBankingBackend(page);
  await page.route('https://fonts.googleapis.com/**', route => route.abort());
  await page.route('https://fonts.gstatic.com/**', route => route.abort());
  await page.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/wonbank/') ? route.fallback() : new URL(route.request().url()).pathname.startsWith('/api/') ? route.fulfill({ status: 401, json: {} }) : route.continue());
  await page.route('https://api.open-meteo.com/**', route => route.abort());
  const fontRequests = [];
  page.on('request', request => { if (request.resourceType() === 'font') fontRequests.push(request.url()); });
  await page.goto('/');
  const stylesheets = await page.locator('link[rel="stylesheet"]').evaluateAll(links => links.map(link => link.href));
  expect(stylesheets.length).toBeGreaterThan(0);
  const css = (await Promise.all(stylesheets.map(async url => (await page.request.get(url)).text()))).join('\n');
  expect(css).not.toMatch(/data:[^,;]*(?:woff|font)[^,]*;base64,/i);
  expect(css).not.toContain('WON Banking');
  const commonFonts = [...css.matchAll(/url\(["']?([^\s)"']*PretendardVariable[^\s)"']*\.woff2)["']?\)/g)].map(match => new URL(match[1], stylesheets[0]).href);
  expect(new Set(commonFonts).size).toBe(1);
  const commonFont = commonFonts[0];

  await page.locator('.home-apps button').filter({ hasText: '우리WON뱅킹' }).click();
  await loginToBanking(page);
  const balance = page.locator('.bank-balance-history strong');
  await expect(balance).toBeVisible();
  await expect(balance).toHaveText(/^[\d,]+ 원$/);
  await page.evaluate(() => document.fonts.load('700 22px "Pretendard Variable"', '4,350 원'));
  await expect(balance).toHaveCSS('font-family', /Pretendard Variable/);

  // Inspect rendered glyphs, rather than accepting a CSS stack that falls back to system fonts.
  const client = await page.context().newCDPSession(page);
  await client.send('DOM.enable');
  await client.send('CSS.enable');
  await client.send('DOM.getDocument', { depth: -1, pierce: true });
  const { result } = await client.send('Runtime.evaluate', {
    expression: "document.querySelector('.won-banking-screen').shadowRoot.querySelector('.bank-balance-history strong')",
  });
  const { nodeId } = await client.send('DOM.requestNode', { objectId: result.objectId });
  const { fonts } = await client.send('CSS.getPlatformFontsForNode', { nodeId });
  expect(fonts).toHaveLength(1);
  expect(fonts[0].familyName).toBe('Pretendard Variable');
  expect(fonts[0].isCustomFont).toBe(true);
  expect(fonts[0].glyphCount).toBeGreaterThan(1);
  await client.detach();
  expect(fontRequests.filter(url => url === commonFont)).toHaveLength(1);
  expect(fontRequests.filter(url => /Pretendard/i.test(url))).toEqual([commonFont]);
});
