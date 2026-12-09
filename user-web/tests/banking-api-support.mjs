import { installFetch, json, empty } from './farm-login-support.mjs';
export const BANK_CUSTOMER = { customerRef: '10000000-0000-4000-8000-000000000001', loginId: 'bank-user', name: '은행테스트고객', phone: '01012345678', customerType: 'INDIVIDUAL', nationalityType: 'DOMESTIC', identityType: 'RESIDENT_REGISTRATION_NUMBER' };
export const BANK_ACCOUNT = { accountRef: '20000000-0000-4000-8000-000000000001', bankCode: '020', maskedAccountNumber: '****-***-**4321', accountType: 'CUSTOMER', currency: 'KRW', balance: 97531, status: 'ACTIVE' };
export const BANK_CREDENTIALS = { loginId: BANK_CUSTOMER.loginId, password: 'BankTest123!' };
export const BANK_TRANSACTIONS = [
  { entryId: 30, transactionRef: '30000000-0000-4000-8000-000000000003', transactionType: 'ONE_WON_VERIFICATION', amountSigned: 1, currency: 'KRW', depositorName: '원데이1234', recordedAt: new Date().toISOString() },
  { entryId: 20, transactionRef: '30000000-0000-4000-8000-000000000002', transactionType: 'TRANSFER', amountSigned: -25000, currency: 'KRW', depositorName: null, recordedAt: new Date(Date.now() - 86400000).toISOString() },
  { entryId: 10, transactionRef: '30000000-0000-4000-8000-000000000001', transactionType: 'SALARY', amountSigned: 120000, currency: 'KRW', depositorName: '테스트농장', recordedAt: new Date(Date.now() - 172800000).toISOString() },
];
export function installBankingFetch({ authenticated = true } = {}) {
  const api = installFetch();
  let member = authenticated ? BANK_CUSTOMER : null;
  let accounts = [BANK_ACCOUNT];
  let honeyBalance = 0;
  api.always('GET', '/api/wonbank/auth/me', () => json(member ? 200 : 401, member ?? {}));
  api.always('GET', '/api/wonbank/honey/balance', () => json(member ? 200 : 401, member ? { customerRef: member.customerRef, balance: honeyBalance } : {}));
  api.always('GET', '/api/wonbank/exchange-rates', () => json(200, BANK_EXCHANGE_RATES));
  api.always('GET', '/api/wonbank/accounts', () => json(200, accounts));
  api.always('GET', '/api/wonbank/notifications/unread-count', () => json(200, { unreadCount: 0 }));
  api.always('GET', `/api/wonbank/accounts/${BANK_ACCOUNT.accountRef}/transactions?size=20`, () => json(200, { transactions: BANK_TRANSACTIONS, nextCursor: null, hasNext: false }));
  api.always('GET', '/api/wonbank/auth/csrf', () => json(200, { headerName: 'X-CSRF-TOKEN', token: 'banking-csrf-test' }));
  api.always('POST', '/api/wonbank/auth/login', call => {
    const credentials = JSON.parse(call.init.body);
    if (credentials.loginId !== BANK_CREDENTIALS.loginId || credentials.password !== BANK_CREDENTIALS.password) return json(401, {});
    member = BANK_CUSTOMER;
    return empty(204);
  });
  api.always('POST', '/api/wonbank/auth/logout', () => { member = null; return empty(204); });
  return { api, setHoneyBalance(value) { honeyBalance = value; }, setMember(value) { member = value; }, setAccounts(value) { accounts = value; } };
}

export const BANK_EXCHANGE_RATES = { baseCurrency: 'KRW', source: 'Frankfurter', rates: [ { currency: 'USD', krwPerUnit: 1320.5, asOf: '2026-12-09' }, { currency: 'IDR', krwPerUnit: 0.08, asOf: '2026-12-09' }, { currency: 'PHP', krwPerUnit: 23, asOf: '2026-12-09' } ] };
