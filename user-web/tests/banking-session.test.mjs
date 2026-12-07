import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json, html, lateIgnoringAbort } from './farm-login-support.mjs';
import { installBankingFetch, BANK_CUSTOMER, BANK_ACCOUNT } from './banking-api-support.mjs';
installDom();
window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const { default: Provider } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionProvider.tsx');
const { useBankingSession } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionContext.ts');
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(20); }); };
async function mount(element) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(element); await flush(20); });
  return { host, get shadow() { return host.firstElementChild.shadowRoot; }, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
const screen = (extra = {}) => React.createElement(Screen, { global: false, initialHoney: false, ...extra });

test('기존 세션을 복원해 실제 이름과 잔액을 표시한다', async () => {
  const { api } = installBankingFetch(); const view = await mount(screen());
  try {
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '97,531 원');
    await press(view.shadow.querySelector('[aria-label="전체메뉴"]'));
    assert.match(view.shadow.querySelector('.bank-menu-header').textContent, /은행테스트고객/);
    assert.equal(api.calls.some(call => call.method === 'POST'), false);
  } finally { await view.close(); }
});

test('꿀머니 직접 진입과 자동 로그인 버튼으로 서버 인증을 건너뛰지 못한다', async () => {
  const { api } = installBankingFetch({ authenticated: false }); const view = await mount(screen({ initialHoney: true }));
  try {
    assert.equal(view.shadow.querySelector('.honey-screen'), null);
    await press(view.shadow.querySelector('.welcome-content .login-link'));
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
    assert.ok(view.shadow.querySelector('.bank-login-certificate'));
    assert.equal(api.calls.some(call => call.url === '/api/wonbank/accounts'), false);
    assert.equal(api.calls.some(call => call.method === 'POST'), false);
  } finally { await view.close(); }
});

for (const [label, balance, expected] of [['계좌 없음', null, '계좌 없음'], ['정상 0원', 0, '0 원']]) test(`${label}을 백엔드 응답으로 구분한다`, async () => {
  const mock = installBankingFetch(); mock.setAccounts(balance === null ? [] : [{ ...BANK_ACCOUNT, balance }]);
  const view = await mount(screen());
  try {
    if (balance === null) {
      assert.equal(view.shadow.querySelector('.bank-balance-card'), null);
      assert.ok(view.shadow.querySelector('.bank-account-empty'));
      assert.equal(view.shadow.querySelector('.bank-open-account').textContent, '입출금통장 개설하기');
    } else {
      assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, expected);
      assert.equal(view.shadow.querySelector('.bank-account-empty'), null);
    }
  }
  finally { await view.close(); }
});

test('계좌 조회 장애를 0원이나 계좌 없음으로 표시하지 않는다', async () => {
  const { api } = installBankingFetch(); api.on('GET', '/api/wonbank/accounts', json(503, {}));
  const view = await mount(screen());
  try {
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '조회 불가');
    assert.ok(view.shadow.querySelector('[role="alert"]'));
    assert.equal(view.shadow.querySelector('.bank-balance-history').disabled, true);
    assert.equal(view.shadow.querySelector('.bank-account-empty'), null);
  } finally { await view.close(); }
});

test('HTML 200을 로그인 성공으로 취급하지 않는다', async () => {
  const { api } = installBankingFetch(); api.on('GET', '/api/wonbank/auth/me', html(200));
  const view = await mount(screen());
  try { assert.equal(view.shadow.querySelector('.won-reference-home'), null); assert.ok(view.shadow.querySelector('[role="alert"]')); }
  finally { await view.close(); }
});

test('서버 로그아웃과 함께 홈의 고객·잔액을 제거한다', async () => {
  const { api } = installBankingFetch(); const view = await mount(screen());
  try {
    await press(view.shadow.querySelector('[aria-label="전체메뉴"]'));
    await press(view.shadow.querySelector('.bank-menu-logout'));
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
    assert.equal(view.shadow.textContent.includes('97,531'), false);
    assert.equal(view.shadow.textContent.includes(BANK_CUSTOMER.name), false);
    const logout = api.calls.find(call => call.url === '/api/wonbank/auth/logout');
    assert.equal(logout.method, 'POST'); assert.equal(logout.init.headers['X-CSRF-TOKEN'], 'banking-csrf-test');
    await press(view.shadow.querySelector('.welcome-content .login-link'));
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
  } finally { await view.close(); }
});

test('기존 패널에서 다른 계좌를 선택하면 홈과 거래 조회 계좌가 함께 바뀐다', async () => {
  const mock = installBankingFetch();
  const second = { ...BANK_ACCOUNT, accountRef: '20000000-0000-4000-8000-000000000002', maskedAccountNumber: '****-***-**9876', balance: 87654 };
  mock.setAccounts([BANK_ACCOUNT, second]);
  mock.api.always('GET', `/api/wonbank/accounts/${second.accountRef}/transactions?size=20`, json(200, { transactions: [], nextCursor: null, hasNext: false }));
  const view = await mount(screen());
  try {
    await press(view.shadow.querySelector('.bank-all-accounts'));
    await press([...view.shadow.querySelectorAll('.bank-live-accounts button')].find(button => button.textContent.includes('9876')));
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '87,654 원');
    await press(view.shadow.querySelector('.bank-balance-history'));
    assert.match(view.shadow.querySelector('.transaction-account').textContent, /9876/);
    assert.ok(mock.api.calls.some(call => call.url.includes(second.accountRef + '/transactions')));
  } finally { await view.close(); }
});

test('계좌 조회 도중 세션이 만료되면 고객과 잔액을 표시하지 않는다', async () => {
  const { api } = installBankingFetch(); api.on('GET', '/api/wonbank/accounts', json(401, {}));
  const view = await mount(screen());
  try { assert.equal(view.shadow.querySelector('.won-reference-home'), null); }
  finally { await view.close(); }
});

test('이전 고객의 늦은 응답이 새로 확인한 고객을 덮지 않는다', async () => {
  const { api } = installBankingFetch(); const late = lateIgnoringAbort();
  api.on('GET', '/api/wonbank/accounts', late.promise);
  function Probe() {
    const bank = useBankingSession();
    return React.createElement('div', null, React.createElement('output', null, bank.customer?.name ?? ''),
      React.createElement('button', { onClick: bank.refresh }, 'refresh'));
  }
  const view = await mount(React.createElement(Provider, null, React.createElement(Probe)));
  try {
    api.on('GET', '/api/wonbank/auth/me', json(200, { ...BANK_CUSTOMER, customerRef: '10000000-0000-4000-8000-000000000002', name: '새고객' }));
    await press(view.host.querySelector('button'));
    assert.equal(view.host.querySelector('output').textContent, '새고객');
    await React.act(async () => { late.resolve(json(200, [BANK_ACCOUNT])); await flush(20); });
    assert.equal(view.host.querySelector('output').textContent, '새고객');
  } finally { await view.close(); }
});
