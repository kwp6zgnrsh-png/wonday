import { test, expect } from '@playwright/test';
import { WORKER, CSRF } from '../farm-login-support.mjs';
const ref = n => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
for (const width of [320, 390]) test(`보험 MY 계좌 두 목적 연결·해제 (${width}px)`, async ({ page }) => {
  let linked = false; let accounts = []; let grants = []; const writes = [];
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname, method = route.request().method();
    const send = (value, status = 200) => status === 204 ? route.fulfill({ status }) : route.fulfill({ status, json: value });
    if (path === '/api/insurance/auth/me') return send(WORKER);
    if (path === '/api/wonbank/auth/me') return send({ customerRef: ref(1), loginId: 'bank-user', name: WORKER.name, phone: '01000000000', customerType: 'INDIVIDUAL', nationalityType: 'DOMESTIC', identityType: 'RRN' });
    if (path.endsWith('/auth/me')) return send({}, 401);
    if (path.endsWith('/auth/csrf')) return send(CSRF);
    if (method !== 'GET') { writes.push({ path, body: route.request().postDataJSON() }); expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token); }
    if (path === '/api/insurance/banking/member-link') {
      if (method === 'POST') linked = true;
      return send({ memberId: WORKER.id, linked, linkId: linked ? 1 : null, customerRef: linked ? ref(1) : null });
    }
    if (path === '/api/insurance/banking/accounts') return send(accounts);
    if (path === '/api/wonbank/accounts') return send([{ accountRef: ref(2), bankCode: '020', maskedAccountNumber: '****4297', accountType: 'CUSTOMER', currency: 'KRW', balance: 100000, status: 'ACTIVE' }]);
    if (path === '/api/wonbank/account-grants') {
      if (method === 'POST') { const g = { ...route.request().postDataJSON(), grantRef: ref(grants.length + 10), serviceCode: 'INSURANCE', grantedAt: new Date().toISOString(), revokedAt: null }; grants.push(g); return send(g, 201); }
      return send(grants);
    }
    if (path.startsWith('/api/insurance/banking/accounts/')) {
      const purpose = path.split('/').at(-1);
      accounts = accounts.filter(a => a.purpose !== purpose);
      if (method === 'DELETE') return send(null, 204);
      const a = { purpose, ...route.request().postDataJSON(), consentVersion: 'v1', expiresAt: null, linkedAt: new Date().toISOString(), verifiedAt: new Date().toISOString() }; accounts.push(a); return send(a);
    }
    if (path.endsWith('/platform/link')) return send({ linked: false, consentRequired: true, requiredConsentVersion: 'farm-platform-v1', consentVersion: null, consentedAt: null });
    if (path.endsWith('/unread-count')) return send({ unreadCount: 0 });
    if (path.endsWith('/notifications')) return send({ notifications: [], hasNext: false, nextCursor: null });
    return send([]);
  });
  await page.setViewportSize({ width: 1400, height: 1000 }); await page.goto('/');
  await page.locator('.studio-links button').filter({ hasText: 'WON데이 보험' }).click();
  await page.locator('.bottom-nav button').filter({ hasText: 'MY' }).click();
  await page.getByRole('button', { name: /MY 계좌/ }).click();
  await page.setViewportSize({ width, height: 844 });
  await expect(page.locator('.insurance-my-menu')).toHaveCount(0);
  await expect(page.locator('#insurance-bank-page h2')).toHaveText('원뱅킹 계좌 연결');
  const card = page.getByRole('region', { name: '원뱅킹 계좌 연결', exact: true });
  await card.getByRole('button', { name: '은행 회원 연결하기' }).click();
  for (const title of ['보험료 출금 계좌', '보험금 수령 계좌']) {
    const section = card.getByRole('region', { name: title, exact: true });
    const select = section.getByRole('combobox');
    await select.scrollIntoViewIfNeeded();
    await expect(select).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    const arrow = section.locator('.insurance-bank-select-arrow');
    const before = await arrow.boundingBox();
    await select.focus(); await select.selectOption(ref(2));
    const after = await arrow.boundingBox(); expect(after.x).toBe(before.x); expect(after.width).toBe(before.width);
    await expect(arrow).toHaveCSS('pointer-events', 'none');
    await expect(section.getByRole('button', { name: '동의하고 연결', exact: true })).toBeDisabled();
    await section.getByRole('checkbox').check();
    await section.getByRole('button', { name: '동의하고 연결', exact: true }).click();
    await expect(card).toContainText(`${title}를 연결했어요.`);
  }
  expect(grants.map(g => g.scope)).toEqual(['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE']);
  expect(writes).toHaveLength(5);
  const overflow = await card.evaluate(el => el.scrollWidth > el.clientWidth); expect(overflow).toBe(false);
  await page.locator('#insurance-bank-page h2').scrollIntoViewIfNeeded();
  await page.screenshot({ path: `/tmp/wonday-insurance-banking-design-${width}.png` });
  await card.getByRole('region', { name: '보험료 출금 계좌', exact: true }).getByRole('button', { name: '보험 계좌 연결 해제' }).click();
  await card.getByRole('group', { name: '계좌 이용 변경 확인' }).getByRole('button', { name: '확인', exact: true }).click();
  await expect(card).toContainText('보험 계좌 연결을 해제했어요.'); expect(accounts.map(a => a.purpose)).toEqual(['PAYOUT_RECEIVE']);
  await page.getByRole('button', { name: '뒤로 가기', exact: true }).click();
  await expect(page.locator('.insurance-my-menu')).toBeVisible();
  await expect(page.locator('#insurance-bank-page')).toHaveCount(0);
});
