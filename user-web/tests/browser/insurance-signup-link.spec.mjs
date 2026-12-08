import { test, expect } from '@playwright/test';
import { WORKER, CSRF } from '../farm-login-support.mjs';
for (const [width, nationality] of [[320, 'DOMESTIC'], [390, 'FOREIGN'], [1400, 'DOMESTIC']]) test(`가입 동의 실제 연동·인증 불일치 팝업 ${nationality} (${width}px)`, async ({ page }) => {
  let logged = false; const bodies = [];
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/insurance/auth/me') return route.fulfill({ status: logged ? 200 : 401, json: logged ? { ...WORKER, nationalityType: nationality } : {} });
    if (path.endsWith('/auth/me')) return route.fulfill({ status: 401, json: {} });
    if (path.endsWith('/auth/csrf')) return route.fulfill({ json: CSRF });
    if (path === '/api/insurance/auth/signup') {
      bodies.push(route.request().postDataJSON()); expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
      if (bodies.length === 1) return route.fulfill({ status: 404, json: { code: 'WORKER_IDENTITY_NOT_MATCHED', message: 'private-identity' } });
      return route.fulfill({ status: 201, json: { ...WORKER, nationalityType: nationality } });
    }
    if (path === '/api/insurance/auth/login') { logged = true; return route.fulfill({ status: 204 }); }
    return route.fulfill({ json: [] });
  });
  await page.setViewportSize({ width: 1400, height: 1000 }); await page.goto('/');
  await page.locator('.studio-links button').filter({ hasText: 'WON데이 보험' }).click();
  await page.locator('.bottom-nav button').filter({ hasText: 'MY' }).click();
  await page.getByRole('button', { name: '처음이신가요? 회원가입' }).click();
  await page.setViewportSize({ width, height: 844 });
  const form = page.locator('.insurance-server-signup');
  await expect(form.getByRole('button', { name: '체험 정보 자동 입력' })).toHaveCount(0);
  await form.locator('[name=name]').fill('가상 근로자');
  await form.locator('[name=nationalityType]').selectOption(nationality);
  const label = nationality === 'FOREIGN' ? '외국인등록번호' : '주민등록번호';
  await form.getByRole('textbox', { name: `${label} 앞 6자리`, exact: true }).fill('900101');
  await form.locator('[name=identityBack]').fill(nationality === 'FOREIGN' ? '5234567' : '1234567');
  await expect(form.locator('[name=identityBack]')).toHaveAttribute('type', 'password');
  await form.locator('[name=memberPhone]').fill('01012345678');
  await form.getByRole('button', { name: '인증번호 요청', exact: true }).click();
  await expect(page.getByLabel('문자메시지 알림', { exact: true })).toBeVisible();
  const code = await page.locator('.bank-signup-message-code').textContent(); expect(code).toMatch(/^\d{6}$/);
  await expect(form).not.toContainText('체험 인증번호');
  await page.screenshot({ path: `/tmp/wonday-signup-link-form-${width}.png` });
  await form.getByRole('textbox', { name: '인증번호 6자리', exact: true }).fill(code === '000000' ? '111111' : '000000');
  await form.getByRole('button', { name: '인증 확인', exact: true }).click();
  await expect(form.getByRole('alert')).toContainText('일치하지'); expect(bodies).toHaveLength(0);
  await form.getByRole('textbox', { name: '인증번호 6자리', exact: true }).fill(code);
  await form.getByRole('button', { name: '인증 확인', exact: true }).click();
  await form.locator('[name=loginId]').fill('new-insurance');
  await form.locator('[name=password]').fill('Sample1234!');
  await form.locator('[name=confirmPassword]').fill('Sample1234!');
  await form.locator('.platform-privacy-consent > .check-row input').click();
  const consentDialog = page.getByRole('dialog', { name: '도농인력중개플랫폼 연계 동의 약관' });
  await expect(consentDialog).toContainText('도농 계정 연동 및 근무정보 조회 동의');
  await expect(consentDialog).toContainText('farm-platform-v1');
  for (const radio of await consentDialog.locator('.consent-choice-box input').all()) {
    if ((await radio.getAttribute('aria-label')).endsWith(' 동의함')) await radio.check();
  }
  await consentDialog.getByRole('button', { name: '동의하기', exact: true }).click();
  await form.getByRole('button', { name: '회원가입', exact: true }).click();
  await expect.poll(() => bodies.length).toBe(1);
  expect(bodies[0]).toMatchObject({ loginId: 'new-insurance', nationalityType: nationality, phone: '01012345678', identityNumber: nationality === 'FOREIGN' ? '9001015234567' : '9001011234567' });
  expect(bodies[0].platformConsentAccepted).toBe(true); expect(bodies[0].consentVersion).toBe('farm-platform-v1');
  const popup = page.getByRole('alertdialog'); await expect(popup).toContainText('인증정보가 다릅니다.');
  const shade = page.locator('.phone > .insurance-identity-mismatch-shade'); await expect(shade).toHaveCSS('position', 'absolute');
  const phoneBox = await page.locator('.phone').boundingBox(), shadeBox = await shade.boundingBox();
  expect(shadeBox.x).toBeGreaterThanOrEqual(phoneBox.x); expect(shadeBox.x + shadeBox.width).toBeLessThanOrEqual(phoneBox.x + phoneBox.width);
  await page.screenshot({ path: `/tmp/wonday-signup-identity-mismatch-${width}.png` });
  await popup.getByRole('button', { name: '정보 다시 확인' }).click(); await expect(popup).toHaveCount(0);
  await expect(form).toBeVisible();
  await form.locator('[name=password]').fill('Sample1234!');
  await form.getByRole('button', { name: '회원가입', exact: true }).click();
  await expect.poll(() => bodies.length).toBe(2);
  await expect(page.locator('.insurance-server-signup')).toHaveCount(0);
  const storage = await page.evaluate(() => JSON.stringify({ local: localStorage, session: sessionStorage }));
  expect(storage).not.toContain(bodies[0].identityNumber); expect(storage).not.toContain('Sample1234!');
});
