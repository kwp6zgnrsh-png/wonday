import { test, expect } from '@playwright/test';
import { WORKER, CSRF } from '../farm-login-support.mjs';
for (const [width, nationality] of [[320, 'DOMESTIC'], [390, 'FOREIGN']]) test(`보험 회원가입 식별번호·문자 알림 ${nationality} (${width}px)`, async ({ page }) => {
  let logged = false; const bodies = [];
  await page.route('http://127.0.0.1:5178/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/insurance/auth/me') return route.fulfill({ status: logged ? 200 : 401, json: logged ? { ...WORKER, nationalityType: nationality } : {} });
    if (path.endsWith('/auth/me')) return route.fulfill({ status: 401, json: {} });
    if (path.endsWith('/auth/csrf')) return route.fulfill({ json: CSRF });
    if (path === '/api/insurance/auth/signup') {
      bodies.push(route.request().postDataJSON()); expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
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
  await page.screenshot({ path: `/tmp/wonday-insurance-signup-${width}.png` });
  await form.getByRole('textbox', { name: '인증번호 6자리', exact: true }).fill(code === '000000' ? '111111' : '000000');
  await form.getByRole('button', { name: '인증 확인', exact: true }).click();
  await expect(form.getByRole('alert')).toContainText('일치하지'); expect(bodies).toHaveLength(0);
  await form.getByRole('textbox', { name: '인증번호 6자리', exact: true }).fill(code);
  await form.getByRole('button', { name: '인증 확인', exact: true }).click();
  await form.locator('[name=loginId]').fill('new-insurance');
  await form.locator('[name=password]').fill('Sample1234!');
  await form.locator('[name=confirmPassword]').fill('Sample1234!');
  await form.getByRole('button', { name: '회원가입', exact: true }).click();
  await expect.poll(() => bodies.length).toBe(1);
  expect(bodies[0]).toMatchObject({ loginId: 'new-insurance', nationalityType: nationality, phone: '01012345678', identityNumber: nationality === 'FOREIGN' ? '9001015234567' : '9001011234567' });
  await expect(page.locator('.insurance-server-signup')).toHaveCount(0);
  const storage = await page.evaluate(() => JSON.stringify({ local: localStorage, session: sessionStorage }));
  expect(storage).not.toContain(bodies[0].identityNumber); expect(storage).not.toContain('Sample1234!');
});
