import { test, expect } from '@playwright/test';
import { WORKER, EMPLOYER, CSRF } from '../farm-login-support.mjs';
import { bankLink, noVerification, noBankAccount, bankAccount, bankRef } from '../farm-banking-support.mjs';
import { mineBody } from '../farm-employer-support.mjs';

for (const member of [WORKER, EMPLOYER]) for (const width of [320, 390]) test(`${member.role} 인증 완료 → 급여계좌 동의 연결 (${width}px)`, async ({ page }) => {
  let configured = false; let grants = []; const writes = [];
  const customer = { customerRef: bankRef(8), loginId: 'bank-user', name: member.name, phone: '01000000000', customerType: 'INDIVIDUAL', nationalityType: 'DOMESTIC', identityType: 'RRN' };
  const scope = member.role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE';
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    const send = (value, status = 200) => route.fulfill({ status, json: value });
    if (path === '/api/farm/auth/me') return send(member);
    if (path === '/api/wonbank/auth/me') return send(customer);
    if (path.endsWith('/auth/me')) return send({}, 401);
    if (path.endsWith('/auth/csrf')) return send(CSRF);
    if (path.endsWith('/member-link')) return send(bankLink());
    if (path.endsWith('/one-won-verifications/current')) return send(noVerification());
    if (path === '/api/farm/me/banking/salary-account') return send(configured ? bankAccount(member.role) : noBankAccount(member.role));
    if (path === '/api/wonbank/accounts') return send([{ accountRef: bankRef(1), bankCode: '020', maskedAccountNumber: '*********3456', accountType: 'CUSTOMER', currency: 'KRW', balance: 0, status: 'ACTIVE' }]);
    if (path === '/api/wonbank/account-grants') {
      if (route.request().method() === 'POST') {
        const body = route.request().postDataJSON(); writes.push({ path, body });
        expect(body).toEqual({ linkId: 1, accountRef: bankRef(1), scope, consentVersion: 'v1', expiresAt: null });
        expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
        grants = [{ ...body, grantRef: bankRef(2), serviceCode: 'FARM', grantedAt: new Date().toISOString(), revokedAt: null }];
        return send(grants[0], 201);
      }
      return send(grants);
    }
    if (path === '/api/farm/me/salary-account' && route.request().method() === 'PUT') {
      const body = route.request().postDataJSON(); writes.push({ path, body }); configured = true;
      expect(body).toEqual({ bankCode: '020', accountNumber: '1002000123456', accountHolderName: member.name, version: 0, accountRef: bankRef(1), grantRef: bankRef(2) });
      expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
      return send({});
    }
    if (path.endsWith('/job-postings/mine')) return send(mineBody([]));
    if (path.endsWith('/unread-count')) return send({ unreadCount: 0 });
    if (path === '/api/wonbank/notifications') return send({ notifications: [], hasNext: false, nextCursor: null });
    if (path.endsWith('/summary')) return send({ totalCount: 0, unreadCount: 0 });
    return send({ items: [], nextCursor: null, hasNext: false });
  });
  await page.setViewportSize({ width: 1400, height: 1000 });
  await page.goto('/'); await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
  await page.locator('.bottom-nav button').last().click();
  await page.getByRole('button', { name: member.role === 'WORKER' ? /급여 수령 계좌/ : /급여 출금 계좌/ }).click();
  await expect(page.getByRole('button', { name: '은행과 연동하기', exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: '급여계좌 연동하기', exact: true }).click();
  await page.setViewportSize({ width, height: 844 });
  const form = page.getByRole('form', { name: '급여계좌 동의 연결' });
  await form.getByRole('textbox', { name: '1원 인증한 계좌번호' }).fill('1002000123456');
  await expect(form.getByRole('button', { name: '동의하고 연결하기' })).toBeDisabled(); expect(writes).toHaveLength(0);
  await form.getByRole('checkbox').check();
  await form.getByRole('button', { name: '동의하고 연결하기' }).scrollIntoViewIfNeeded();
  const sizes = await form.evaluate(el => ({ overflow: el.scrollWidth > el.clientWidth, buttons: [...el.querySelectorAll('.farm-one-won-actions button')].map(button => button.getBoundingClientRect().height) }));
  expect(sizes.overflow).toBe(false); expect(sizes.buttons.every(height => height <= 45)).toBe(true);
  await page.screenshot({ path: `/tmp/wonday-farm-grant-${member.role.toLowerCase()}-${width}.png` });
  await form.getByRole('button', { name: '동의하고 연결하기' }).click();
  await expect(page.locator('.farm-banking-card')).toContainText('급여계좌 연동을 완료했어요.');
  await expect(page.getByRole('button', { name: '급여계좌 연동하기', exact: true })).toHaveCount(0);
  expect(writes).toHaveLength(2);
  const storage = await page.evaluate(() => JSON.stringify({ local: localStorage, session: sessionStorage }));
  expect(storage).not.toContain('1002000123456');
});
