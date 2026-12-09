import { BANK_CUSTOMER, BANK_ACCOUNT, BANK_TRANSACTIONS, BANK_CREDENTIALS, BANK_EXCHANGE_RATES } from '../banking-api-support.mjs';

// 실제 서버 없이 화면만 검증한다. 프로덕션 코드에는 테스트용 로그인 우회가 없다.
export async function mockBankingBackend(page, { session = 'resume' } = {}) {
  let loggedOut = false;
  let signedIn = false;
  await page.route('**/api/wonbank/**', async route => {
    const path = new URL(route.request().url()).pathname;
    const reply = (status, body) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (path === '/api/wonbank/auth/me') {
      const authenticated = !loggedOut && (signedIn || session === 'authenticated' ||
        (session === 'resume' && new URL(page.url()).searchParams.has('honey')));
      return reply(authenticated ? 200 : 401, authenticated ? BANK_CUSTOMER : {});
    }
    if (path === '/api/wonbank/honey/balance') return reply(200, { customerRef: BANK_CUSTOMER.customerRef, balance: 20000 });
    if (path === '/api/wonbank/exchange-rates') return reply(200, BANK_EXCHANGE_RATES);
    if (path === '/api/wonbank/accounts') return reply(200, [BANK_ACCOUNT]);
    if (path === '/api/wonbank/notifications/unread-count') return reply(200, { unreadCount: 0 });
    if (path.endsWith('/transactions')) return reply(200, { transactions: BANK_TRANSACTIONS, nextCursor: null, hasNext: false });
    if (path === '/api/wonbank/auth/csrf') return reply(200, { headerName: 'X-CSRF-TOKEN', token: 'browser-csrf-test' });
    if (path === '/api/wonbank/auth/login' && route.request().method() === 'POST') {
      const credentials = route.request().postDataJSON();
      if (credentials.loginId !== BANK_CREDENTIALS.loginId || credentials.password !== BANK_CREDENTIALS.password) return reply(401, {});
      signedIn = true; loggedOut = false;
      return route.fulfill({ status: 204 });
    }
    if (path === '/api/wonbank/auth/logout') { loggedOut = true; return route.fulfill({ status: 204 }); }
    return reply(404, {});
  });
}

export async function loginToBanking(page) {
  await page.locator('.login-link,.global-login button').click();
  await page.locator('.bank-login-other').click();
  await page.locator('.bank-login-method').last().click();
  await page.locator('input[name="loginId"]').fill(BANK_CREDENTIALS.loginId);
  await page.locator('input[name="password"]').fill(BANK_CREDENTIALS.password);
  await page.locator('.bank-login-submit').click();
  await page.locator('.won-reference-home,.global-home').waitFor();
}
