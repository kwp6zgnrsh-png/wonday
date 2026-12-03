import { readFileSync } from 'node:fs';
import { test, expect } from '@playwright/test';
import { PRODUCT, DETAIL } from '../insurance-product-fixtures.mjs';
import { LINKED } from '../insurance-platform-fixtures.mjs';

const initialSections = JSON.parse(readFileSync(new URL('../../src/domains/insurance/model/weatherTermsInitialSections.json', import.meta.url), 'utf8'));
const financial = JSON.parse(readFileSync(new URL('../../../insurance-api/docs/annual-project-product.json', import.meta.url), 'utf8'));
const termsText = initialSections.map(section => section.title + '\n' + section.html
  .replace(/<\/(?:p|li|tr|h[1-6])>/gi, '\n').replace(/<[^>]+>/g, ' ')
  .replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')).join('\n\n');
const product = { ...PRODUCT, productCode: 'WONDAY-FARM-WEATHER-ANNUAL', name: 'WON데이 농작업 기상안심보험', premiumTerms: financial.premium };
const detail = { ...DETAIL, product, termsText, payoutRules: financial.payouts };

async function nextTermsPage(terms) {
  await terms.locator('.weather-terms-item input').check();
  await terms.getByRole('button', { name: '다음 →', exact: true }).click();
}

async function assertReadableTable(terms, testInfo, name) {
  await nextTermsPage(terms); await nextTermsPage(terms);
  await expect(terms.locator('h4')).toHaveText('제2장 보험금의 지급');
  const wrap = terms.getByRole('region', { name: '보험금 지급 기준표, 좌우로 스크롤' });
  await expect(wrap.locator('table tbody tr')).toHaveCount(4);
  await expect(wrap.locator('table')).toContainText('61.1 이상~66.4 미만');
  await expect(wrap.locator('table')).toContainText('98.7 이상~100');
  await expect(wrap.locator('table')).toContainText('99,610원');
  await wrap.scrollIntoViewIfNeeded();
  const dimensions = await wrap.evaluate(el => ({ width: el.clientWidth, scroll: el.scrollWidth, overflow: getComputedStyle(el).overflowX }));
  expect(dimensions.overflow).toBe('auto');
  expect(dimensions.scroll).toBeGreaterThan(dimensions.width);
  await wrap.screenshot({ path: testInfo.outputPath(`${name}-left.png`) });
  await wrap.evaluate(el => { el.scrollLeft = el.scrollWidth; });
  await expect.poll(() => wrap.evaluate(el => el.scrollLeft)).toBeGreaterThan(0);
  await wrap.screenshot({ path: testInfo.outputPath(`${name}-right.png`) });
  expect(await terms.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
}

for (const width of [390, 1280]) {
  test(`폭 ${width}px에서 상품 상세·가입 지급표를 본문 변경 없이 표시한다`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 1000 });
    const writes = [];
    await page.route('**/api/**', async route => {
      const request = route.request(); const path = new URL(request.url()).pathname;
      if (!path.startsWith('/api/')) { await route.continue(); return; }
      if (request.method() !== 'GET') { writes.push(path); await route.abort(); return; }
      let body = []; let status = 200;
      if (path === '/api/farm/auth/me') status = 401;
      else if (path === '/api/insurance/auth/me') body = { id: 701, name: '가상 근로자', role: 'WORKER', nationalityType: 'DOMESTIC' };
      else if (path === '/api/insurance/platform/link') body = LINKED;
      else if (path === '/api/insurance/products') body = [product];
      else if (path === `/api/insurance/products/${product.id}`) body = detail;
      await route.fulfill({ status, json: body });
    });
    await page.route('https://api.open-meteo.com/**', route => route.fulfill({ json: { daily: { weather_code: [61], temperature_2m_max: [12], precipitation_probability_max: [80], wind_gusts_10m_max: [10] }, current: { temperature_2m: 8 } } }));
    await page.goto('/');
    await page.locator('.home-apps button').filter({ hasText: 'WONDAY 보험' }).click();
    await page.locator('.bottom-nav button').filter({ hasText: '상품' }).click();
    await page.locator('.screen').evaluate(el => { el.scrollTop = el.scrollHeight; });
    await page.getByRole('button', { name: /상품 자세히 보기/ }).click();
    const viewer = page.locator('.insurance-product-detail .weather-terms-consent');
    await assertReadableTable(viewer, testInfo, 'detail');
    for (let index = 2; index < 6; index++) await nextTermsPage(viewer);
    await viewer.locator('.weather-terms-item input').check();
    await page.getByRole('button', { name: /상품 가입하기/ }).click();
    await page.locator('.insurance-platform-link').getByRole('button', { name: '확인하고 다음으로' }).click();
    await page.locator('.enrollment-footer').getByRole('button', { name: '확인하고 다음으로' }).click();
    const enrollment = page.locator('.insurance-enrollment-form .weather-terms-consent');
    await assertReadableTable(enrollment, testInfo, 'enrollment');
    expect(writes).toEqual([]);
  });
}
