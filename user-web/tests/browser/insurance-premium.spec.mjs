import { test, expect } from '@playwright/test';
import { WORKER, CSRF } from '../farm-login-support.mjs';
for (const width of [320, 390]) test(`실제 계약·청구 납부 및 자동출금 (${width}px)`, async ({ page }) => {
  await page.clock.install({ time: new Date('2026-12-08T00:00:00Z') });
  const writes = []; let enabled = false; let status = 'READY'; let selectedHoney = 0; let paymentErrorCode = null;
  const contract = id => ({ id, productVersionId: id + 1, productName: id === 31 ? '농업 소득 안심보험' : '농작업 기상 보장보험', versionNo: 1, acceptedAt: '2026-12-01T00:00:00Z', coverageFrom: '2026-12-01T00:00:00Z', coverageTo: '2027-12-01T00:00:00Z', status: 'ACTIVE', termsText: '' });
  const bill = (id, i) => ({ billId: id * 100 + i, contractId: id, installmentNumber: i, amount: id === 31 ? 11600 : 8700, currency: 'KRW', paymentErrorCode: id === 31 && i === 1 ? paymentErrorCode : null, honeyAmount: id === 31 && i === 1 ? selectedHoney : 0, cashAmount: (id === 31 ? 11600 : 8700) - (id === 31 && i === 1 ? selectedHoney : 0), dueAt: i === 1 && id === 31 ? '2026-12-01T00:00:00Z' : '2027-01-01T00:00:00Z', status: i === 1 && id === 31 ? status : 'READY', transactionRef: null, completedAt: i === 1 && id === 31 && status === 'PAID' ? '2026-12-08T00:00:01Z' : null });
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname, method = route.request().method();
    const send = (body, code = 200) => code === 204 ? route.fulfill({ status: code }) : route.fulfill({ status: code, json: body });
    if (path === '/api/insurance/auth/me') return send(WORKER);
    if (path.endsWith('/auth/me')) return send({}, 401);
    if (path.endsWith('/auth/csrf')) return send(CSRF);
    if (path === '/api/insurance/banking/honey/balance') return send({ balance: 20000 });
    if (path === '/api/insurance/contracts') return send([contract(31), contract(32)]);
    if (method !== 'GET') { writes.push({ path, method, body: route.request().postDataJSON() }); expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token); }
    const match = path.match(/\/contracts\/(31|32)\/(.*)/);
    if (match) {
      const id = Number(match[1]), resource = match[2];
      if (resource === 'premium-bills') return send(Array.from({ length: 12 }, (_, i) => bill(id, i + 1)));
      if (resource === 'auto-payment') {
        if (method === 'PUT') enabled = true;
        if (method === 'DELETE') { enabled = false; return send(null, 204); }
        return send({ contractId: id, enabled: id === 31 && enabled, enabledAt: enabled ? '2026-12-08T00:00:00Z' : null, disabledAt: null });
      }
      if (resource === 'premium-payments/1' && method === 'POST') { selectedHoney = route.request().postDataJSON().honeyAmount; paymentErrorCode = width === 320 && writes.filter(w => w.path.endsWith('/premium-payments/1')).length === 1 ? 'WONBANK_PREMIUM_INSUFFICIENT_CASH' : null; status = 'CONFIRMING'; return send(bill(id, 1), 202); }
    }
    if (path === '/api/insurance/banking/member-link') return send({ memberId: WORKER.id, linked: false, linkId: null, customerRef: null });
    if (path === '/api/insurance/banking/accounts') return send([]);
    if (path.endsWith('/platform/link')) return send({ linked: false, consentRequired: true, requiredConsentVersion: 'farm-platform-v1', consentVersion: null, consentedAt: null });
    return send([]);
  });
  await page.setViewportSize({ width: 1400, height: 1000 }); await page.goto('/');
  await page.locator('.studio-links button').filter({ hasText: 'WON데이 보험' }).click();
  await page.locator('.bottom-nav button').filter({ hasText: '보험료 납입' }).click();
  await page.setViewportSize({ width, height: 844 });
  const card = page.getByRole('article', { name: '보험료 계약 31', exact: true });
  await expect(card.getByRole('heading', { name: '농업 소득 안심보험' })).toBeVisible();
  await expect(page.getByRole('heading', { name: '농작업 기상 보장보험' })).toHaveCount(1);
  await expect(card.locator('.insurance-premium-metrics')).toContainText('11,600원');
  expect(writes).toHaveLength(0); await expect(page.getByText('든든한 하루')).toHaveCount(0);
  const autoTitle = card.locator('.insurance-premium-auto strong');
  expect((await autoTitle.boundingBox()).height).toBeLessThan(42);
  await page.screenshot({ path: `/tmp/wonday-insurance-premium-${width}.png` });
  await card.getByRole('button', { name: '자동출금 설정', exact: true }).click();
  let confirm = card.getByRole('group', { name: '보험료 처리 확인' });
  await expect(confirm.getByRole('button', { name: '변경하기' })).toBeDisabled();
  await confirm.getByRole('checkbox').check(); await confirm.getByRole('button', { name: '변경하기' }).click();
  await expect(card.getByRole('button', { name: '자동출금 해제', exact: true })).toBeVisible();
  await card.getByRole('button', { name: '자동출금 해제', exact: true }).click();
  confirm = card.getByRole('group', { name: '보험료 처리 확인' }); await confirm.getByRole('checkbox').check(); await confirm.getByRole('button', { name: '변경하기' }).click();
  await expect(card.getByRole('button', { name: '자동출금 설정', exact: true })).toBeVisible();
  await card.getByRole('button', { name: '보험료 납부하기', exact: true }).click();
  confirm = card.getByRole('group', { name: '보험료 처리 확인' });
  await expect(confirm.getByText('20,000P 보유')).toBeVisible();
  const honey = width === 320 ? 3000 : 11600;
  if (width === 320) await confirm.getByLabel('사용할 꿀머니').fill(String(honey));
  else await confirm.getByRole('button', { name: '전액 사용', exact: true }).click();
  await expect(confirm.locator('.insurance-premium-split')).toContainText((11600 - honey).toLocaleString('ko-KR') + '원');
  await expect(confirm.getByRole('button', { name: '납부하기', exact: true })).toBeDisabled();
  expect((await confirm.getByLabel('사용할 꿀머니').boundingBox()).width).toBeGreaterThanOrEqual(80);
  expect(await confirm.locator('.insurance-premium-honey').evaluate(el => el.scrollWidth > el.clientWidth)).toBe(false);
  await confirm.locator('.insurance-premium-honey').screenshot({ path: `/tmp/wonday-honey-premium-${width}.png` });
  expect(await card.evaluate(el => el.scrollWidth > el.clientWidth)).toBe(false);
  await confirm.getByRole('checkbox').check(); await confirm.getByRole('button', { name: '납부하기', exact: true }).click();
  if (width === 320) {
    await expect(card).toContainText('출금 계좌의 잔액이 부족');
    await card.getByRole('button', { name: '충전 후 다시 확인', exact: true }).click();
    confirm = card.getByRole('group', { name: '보험료 처리 확인' });
    await expect(confirm.getByLabel('사용할 꿀머니')).toBeDisabled();
    await expect(confirm.getByLabel('사용할 꿀머니')).toHaveValue('3000');
    await confirm.getByRole('checkbox').check();
    await confirm.getByRole('button', { name: '납부하기', exact: true }).click();
  }
  await expect(card).toContainText('출금 결과를 확인 중'); await expect(card.getByRole('progressbar')).toHaveAttribute('value', '0');
  status = 'PAID'; await page.clock.runFor(10010);
  await expect(card.getByRole('progressbar')).toHaveAttribute('value', '1');
  expect(writes.filter(w => w.path.endsWith('/premium-payments/1'))).toHaveLength(width === 320 ? 2 : 1);
  expect(writes.find(w => w.path.endsWith('/premium-payments/1')).body).toEqual({ honeyAmount: honey });
  await expect(card.locator('.insurance-premium-status.is-paid')).toHaveCount(1);
  expect(await card.evaluate(el => el.scrollWidth > el.clientWidth)).toBe(false);
  await card.getByRole('button', { name: '보험료 출금 계좌 관리' }).click();
  await expect(page.locator('#insurance-bank-page h2')).toHaveText('원뱅킹 계좌 연결');
});
