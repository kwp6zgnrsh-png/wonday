import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installFetch, json, html, empty, viteServer } from './farm-login-support.mjs';
import { BANK_CUSTOMER, BANK_ACCOUNT, BANK_TRANSACTIONS } from './banking-api-support.mjs';
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const dates = await vite.ssrLoadModule('/src/domains/banking/transactionConditions.ts');

test('동일 출처의 원뱅킹 경로와 쿠키를 사용하고 HTML 성공 응답을 거절한다', async () => {
  const mock = installFetch(); mock.on('GET', '/api/wonbank/auth/me', json(200, BANK_CUSTOMER));
  assert.equal((await api.getBankCustomer()).name, BANK_CUSTOMER.name);
  const init = mock.calls[0].init;
  assert.equal(init.credentials, 'same-origin'); assert.equal(init.cache, 'no-store'); assert.equal(init.redirect, 'error');
  mock.on('GET', '/api/wonbank/auth/me', html(200));
  await assert.rejects(api.getBankCustomer(), /응답/);
});

test('법인 고객의 nullable 신원 정보도 백엔드 계약대로 읽는다', async () => {
  const mock = installFetch(); mock.on('GET', '/api/wonbank/auth/me', json(200, { ...BANK_CUSTOMER, customerType: 'CORPORATE', nationalityType: null, identityType: null }));
  assert.equal((await api.getBankCustomer()).customerType, 'CORPORATE');
});

for (const balance of [-1, 0.5, Number.MAX_SAFE_INTEGER + 1, '10000']) test(`잘못되거나 정밀도를 잃는 잔액을 표시하지 않는다: ${balance}`, async () => {
  const mock = installFetch(); mock.on('GET', '/api/wonbank/accounts', json(200, [{ ...BANK_ACCOUNT, balance }]));
  await assert.rejects(api.getBankAccounts(), /응답/);
});

test('동일 계좌 중복과 진행하지 않는 페이지 커서를 거절한다', async () => {
  const mock = installFetch(); mock.on('GET', '/api/wonbank/accounts', json(200, [BANK_ACCOUNT, BANK_ACCOUNT]));
  await assert.rejects(api.getBankAccounts(), /응답/);
  mock.on('GET', `/api/wonbank/accounts/${BANK_ACCOUNT.accountRef}/transactions?size=20&cursor=30`, json(200, { transactions: BANK_TRANSACTIONS, hasNext: true, nextCursor: 30 }));
  await assert.rejects(api.getBankTransactions(BANK_ACCOUNT.accountRef, 30), /응답/);
});

test('로그아웃 전에 CSRF를 받아 서버가 지정한 헤더로 POST한다', async () => {
  const mock = installFetch();
  mock.on('GET', '/api/wonbank/auth/csrf', json(200, { headerName: 'X-CSRF-TOKEN', token: 'token-for-test' }));
  mock.on('POST', '/api/wonbank/auth/logout', empty(204));
  await api.logoutBankCustomer();
  assert.deepEqual(mock.calls.map(call => call.method + ' ' + call.url), ['GET /api/wonbank/auth/csrf', 'POST /api/wonbank/auth/logout']);
  assert.equal(mock.calls[1].init.headers['X-CSRF-TOKEN'], 'token-for-test');
});

test('CSRF 조회 실패 시 로그아웃을 호출하지 않는다', async () => {
  const mock = installFetch(); mock.on('GET', '/api/wonbank/auth/csrf', json(503, {}));
  await assert.rejects(api.logoutBankCustomer()); assert.equal(mock.calls.length, 1);
});

test('조회 기간은 한국 날짜와 월말 기준으로 계산한다', () => {
  assert.equal(dates.koreanDate(new Date('2026-12-06T15:00:00Z')), '2026-12-07');
  assert.deepEqual(dates.conditionDates({ period: 'month' }, '2026-12-07'), ['2026-12-01', '2026-12-07']);
  assert.deepEqual(dates.conditionDates({ period: '3' }, '2026-05-31'), ['2026-02-28', '2026-05-31']);
  assert.deepEqual(dates.conditionDates({ period: 'custom', start: '2026-01-01', end: '2026-01-02' }), ['2026-01-01', '2026-01-02']);
});

test('로그인은 CSRF·204 로그인·새 CSRF 순서로 실행하고 비밀번호 원문을 바꾸지 않는다', async () => {
  const mock = installFetch();
  mock.on('GET', '/api/wonbank/auth/csrf', json(200, { headerName: 'X-CSRF-TOKEN', token: 'before-login' }));
  mock.on('POST', '/api/wonbank/auth/login', empty(204));
  mock.on('GET', '/api/wonbank/auth/csrf', json(200, { headerName: 'X-CSRF-TOKEN', token: 'after-login' }));
  await api.loginBankCustomer({ loginId: 'bank.user', password: ' TestPass123! ' });
  assert.deepEqual(mock.calls.map(call => call.method + ' ' + call.url), ['GET /api/wonbank/auth/csrf', 'POST /api/wonbank/auth/login', 'GET /api/wonbank/auth/csrf']);
  assert.equal(mock.calls[1].init.headers['X-CSRF-TOKEN'], 'before-login');
  assert.equal(mock.calls[1].init.headers['Content-Type'], 'application/json');
  assert.deepEqual(JSON.parse(mock.calls[1].init.body), { loginId: 'bank.user', password: ' TestPass123! ' });
});

test('비밀번호가 UTF-8 72바이트를 넘으면 요청을 보내지 않는다', async () => {
  const mock = installFetch();
  await assert.rejects(api.loginBankCustomer({ loginId: 'bank-user', password: '가'.repeat(25) }), /입력 길이/);
  assert.equal(mock.calls.length, 0);
});

test('로그인 거절은 재시도하지 않고 자격 증명 오류로 반환한다', async () => {
  const mock = installFetch();
  mock.on('GET', '/api/wonbank/auth/csrf', json(200, { headerName: 'X-CSRF-TOKEN', token: 'before-login' }));
  mock.on('POST', '/api/wonbank/auth/login', json(401, { code: 'INVALID_CREDENTIALS' }));
  await assert.rejects(api.loginBankCustomer({ loginId: 'bank-user', password: 'WrongPass123!' }), /아이디 또는 비밀번호/);
  assert.equal(mock.calls.length, 2);
});

test('로그인 200 HTML은 성공으로 처리하지 않는다', async () => {
  const mock = installFetch();
  mock.on('GET', '/api/wonbank/auth/csrf', json(200, { headerName: 'X-CSRF-TOKEN', token: 'before-login' }));
  mock.on('POST', '/api/wonbank/auth/login', html(200));
  await assert.rejects(api.loginBankCustomer({ loginId: 'bank-user', password: 'TestPass123!' }), /응답/);
  assert.equal(mock.calls.length, 2);
});

test('꿀머니는 로그인 고객의 안전한 정수 잔액만 반환한다', async () => {
  for (const balance of [0, 20000, -1, 0.5, '20000', null, Number.MAX_SAFE_INTEGER + 1]) {
    const f = installFetch(); f.on('GET', '/api/wonbank/honey/balance', json(200, { customerRef: BANK_CUSTOMER.customerRef, balance }));
    if (balance === 0 || balance === 20000) assert.equal(await api.getBankHoneyBalance(BANK_CUSTOMER.customerRef), balance);
    else await assert.rejects(api.getBankHoneyBalance(BANK_CUSTOMER.customerRef));
  }
  const f = installFetch(); f.on('GET', '/api/wonbank/honey/balance', json(200, { customerRef: '10000000-0000-4000-8000-000000000099', balance: 8000 }));
  await assert.rejects(api.getBankHoneyBalance(BANK_CUSTOMER.customerRef), error => error.code === 'BANK_CUSTOMER_CHANGED');
});

test('참고 환율은 원뱅킹 API에서 읽고 누락·중복·0·음수·잘못된 기준 통화를 거절한다', async () => {
  const { BANK_EXCHANGE_RATES } = await import('./banking-api-support.mjs');
  const mock = installFetch();
  mock.on('GET', '/api/wonbank/exchange-rates', json(200, BANK_EXCHANGE_RATES));
  assert.deepEqual(await api.getBankExchangeRates(), BANK_EXCHANGE_RATES);
  for (const data of [
    { ...BANK_EXCHANGE_RATES, baseCurrency: 'USD' },
    { ...BANK_EXCHANGE_RATES, rates: BANK_EXCHANGE_RATES.rates.slice(0, 2) },
    { ...BANK_EXCHANGE_RATES, rates: [BANK_EXCHANGE_RATES.rates[0], BANK_EXCHANGE_RATES.rates[0], BANK_EXCHANGE_RATES.rates[2]] },
    ...[0, -1, '1320'].map(krwPerUnit => ({ ...BANK_EXCHANGE_RATES, rates: [{ ...BANK_EXCHANGE_RATES.rates[0], krwPerUnit }, ...BANK_EXCHANGE_RATES.rates.slice(1)] })),
  ]) {
    mock.on('GET', '/api/wonbank/exchange-rates', json(200, data));
    await assert.rejects(api.getBankExchangeRates(), /응답/);
  }
});
