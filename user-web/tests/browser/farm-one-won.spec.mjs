import { test, expect } from '@playwright/test';
import { WORKER, EMPLOYER, CSRF } from '../farm-login-support.mjs';
import { noBankLink, noVerification, noBankAccount, bankLink, bankVerification, bankRef } from '../farm-banking-support.mjs';
import { mineBody } from '../farm-employer-support.mjs';
const base = '/api/farm/me/banking/one-won-verifications';
async function setup(page, member) {
  let link = noBankLink(), verification = noVerification(); const writes = [];
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    const send = (value, status = 200) => route.fulfill({ status, json: value });
    if (path === '/api/farm/auth/me') return send(member);
    if (path.endsWith('/auth/me')) return send({}, 401);
    if (path === '/api/farm/auth/csrf') return send(CSRF);
    if (path === base && route.request().method() === 'POST') {
      const body = route.request().postDataJSON(); writes.push({ path, body });
      expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
      verification = bankVerification({ requestRef: body.requestRef, requestedAt: new Date().toISOString() });
      return send({ verificationRef: verification.verificationRef, status: 'PENDING', createdAt: verification.requestedAt, expiresAt: verification.expiresAt }, 201);
    }
    if (path.startsWith(base + '/') && path.endsWith('/confirm')) {
      const body = route.request().postDataJSON(); writes.push({ path, body });
      if (body.code !== '012345') return send({ code: 'ONE_WON_INVALID_CODE', remainingAttempts: 4 }, 400);
      link = bankLink(); verification = noVerification();
      return send({ verificationRef: bankRef(4), status: 'VERIFIED', linkId: 1, accountRef: bankRef(1), verifiedAt: new Date().toISOString() });
    }
    if (path.endsWith('/member-link')) return send(link);
    if (path.endsWith('/one-won-verifications/current')) return send(verification);
    if (path === '/api/farm/me/banking/salary-account') return send(noBankAccount(member.role));
    if (path.endsWith('/job-postings/mine')) return send(mineBody([]));
    if (path.endsWith('/summary')) return send({ totalCount: 0, unreadCount: 0 });
    return send({ items: [], nextCursor: null, hasNext: false });
  });
  await page.setViewportSize({ width: 1400, height: 1000 });
  await page.goto('/'); await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
  await page.locator('.bottom-nav button').last().click();
  return { writes };
}
for (const member of [WORKER, EMPLOYER]) for (const width of [320, 390]) test(`${member.role} 계좌 메뉴 독립 화면 → 실제 1원 인증 API (${width}px)`, async ({ page }) => {
  const f = await setup(page, member);
  await expect(page.locator('.farm-banking-connection')).toHaveCount(0);
  await page.getByRole('button', { name: member.role === 'WORKER' ? /급여 수령 계좌/ : /급여 출금 계좌/ }).click();
  await expect(page.locator('.farm-profile')).toHaveCount(0); await expect(page.locator('.farm-salary-section')).toHaveCount(0);
  await expect(page.locator('#farm-profile-title')).toHaveText('원뱅킹 연결');
  await page.setViewportSize({ width, height: 844 });
  const connect = page.getByRole('button', { name: '은행과 연동하기', exact: true }); await expect(connect).toBeVisible(); await connect.click();
  await page.getByRole('textbox', { name: '계좌번호', exact: true }).fill('1002000123456');
  await expect(page.getByRole('textbox', { name: '계좌번호', exact: true })).toHaveValue('1002-000-123456');
  expect(f.writes).toHaveLength(0);
  await page.screenshot({ path: `/tmp/wonday-farm-one-won-account-${member.role.toLowerCase()}-${width}.png` });
  await page.getByRole('button', { name: '1원 인증 시작하기', exact: true }).click();
  const code = page.getByRole('textbox', { name: '인증번호', exact: true }); await expect(code).toBeVisible();
  expect(f.writes).toHaveLength(1); expect(f.writes[0].body.accountNumber).toBe('1002000123456');
  expect(Object.keys(f.writes[0].body).sort()).toEqual(['requestRef', 'bankCode', 'accountNumber'].sort());
  await code.fill('000000'); await page.getByRole('button', { name: '인증 완료하기', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('남은 입력 횟수: 4회');
  await code.fill('012345'); await page.screenshot({ path: `/tmp/wonday-farm-one-won-code-${member.role.toLowerCase()}-${width}.png` });
  await page.getByRole('button', { name: '인증 완료하기', exact: true }).click();
  await expect(page.locator('.farm-banking-card')).toContainText('은행 회원 연결을 완료했어요');
  await expect(page.locator('.farm-banking-status-list > div').first()).toContainText('연결됨');
  await expect(page.locator('.farm-banking-status-list > div').last()).toContainText('연결 필요');
  expect(f.writes).toHaveLength(3);
  expect(f.writes[1].body.confirmationRef).not.toBe(f.writes[2].body.confirmationRef);
  expect(f.writes[2].body.code).toBe('012345');
  const storage = await page.evaluate(() => JSON.stringify(sessionStorage)); expect(storage).not.toContain('012345'); expect(storage).not.toContain('1002000123456');
  await page.getByRole('button', { name: /뒤로/, exact: false }).first().click();
  await expect(page.locator('.farm-profile')).toBeVisible(); await expect(page.locator('.farm-banking-connection')).toHaveCount(0);
});
