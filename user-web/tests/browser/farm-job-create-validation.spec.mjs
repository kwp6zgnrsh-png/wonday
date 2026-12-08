import { test, expect } from '@playwright/test';
import { EMPLOYER } from '../farm-login-support.mjs';
import { OPTIONS } from '../farm-job-create-support.mjs';
import { mineBody } from '../farm-employer-support.mjs';

test('공고 필수 입력 누락은 무반응 대신 등록 버튼 바로 위에 표시한다', async ({ page }) => {
  let posts = 0;
  await page.route('http://127.0.0.1:5178/api/**', route => {
    const path = new URL(route.request().url()).pathname;
    const send = value => route.fulfill({ json: value });
    if (route.request().method() === 'POST') posts++;
    if (path === '/api/farm/auth/me') return send(EMPLOYER);
    if (path.endsWith('/auth/me')) return route.fulfill({ status: 401, json: {} });
    if (path === '/api/farm/job-postings/options') return send(OPTIONS);
    if (path === '/api/farm/job-search/options') return send({ crops: OPTIONS.crops, districts: [{ provinceCode: '41', code: '41500', provinceName: '경기도', name: '이천시' }] });
    if (path.endsWith('/job-postings/mine')) return send(mineBody([]));
    if (path.endsWith('/summary')) return send({ totalCount: 0, unreadCount: 0 });
    return send({});
  });
  await page.setViewportSize({ width: 1400, height: 1000 });
  await page.goto('/'); await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
  await page.locator('.bottom-nav').getByRole('button', { name: '공고 등록', exact: true }).click();
  const submit = page.getByRole('button', { name: '공고 등록하기 ↗', exact: true });
  await expect(submit).toBeEnabled(); await submit.click();
  await expect(page.getByRole('alert')).toHaveText('공고 제목을 확인해 주세요.');
  await expect(page.locator('.farm-create-fields > [role=alert] + button')).toHaveText('공고 등록하기 ↗');
  await page.locator('[name=title]').fill('공고 검증'); await submit.click();
  await expect(page.getByRole('alert')).toHaveText('품목을 확인해 주세요.');
  expect(posts).toBe(0);
  await page.screenshot({ path: '/tmp/wonday-farm-create-validation.png' });
});
