import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json, lateIgnoringAbort } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_CUSTOMER, BANK_TRANSACTIONS } from './banking-api-support.mjs';
installDom();
window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const { default: Provider } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionProvider.tsx');
const { useBankingSession } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionContext.ts');
const events = await vite.ssrLoadModule('/src/domains/banking/bankSessionEvents.ts');
const settle = async () => React.act(async () => { await flush(30); });
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(30); }); };
const change = async () => React.act(async () => { events.signalBankTransactions(); await flush(30); });
async function mount(element = React.createElement(Screen, { global: false, initialHoney: false })) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(element); await flush(30); });
  return { host, get shadow() { return host.firstElementChild.shadowRoot; }, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
test('입출금 신호로 홈 잔액을 갱신하고 화면·선택 계좌와 SSE 연결을 유지한다', async () => {
  const mock = installBankingFetch(); mock.setAccounts([{ ...BANK_ACCOUNT, balance: 1 }]); const view = await mount();
  const home = view.shadow.querySelector('.won-reference-home');
  try {
    assert.match(home.textContent, /1 원/);
    let checks = 0; const check = () => checks++; window.addEventListener(events.bankSessionEvent, check);
    try {
      mock.setAccounts([{ ...BANK_ACCOUNT, balance: 10000001 }]); await change();
      assert.equal(view.shadow.querySelector('.won-reference-home'), home);
      assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '10,000,001 원');
      assert.equal(checks, 0); assert.equal(mock.api.calls.some(c => c.method === 'POST'), false);
    } finally { window.removeEventListener(events.bankSessionEvent, check); }
  } finally { await view.close(); }
});
test('알림을 놓쳤어도 거래 내역 진입 시 잔액을 다시 조회하고 입출금 신호는 내역도 갱신한다', async () => {
  const mock = installBankingFetch(); mock.setAccounts([{ ...BANK_ACCOUNT, balance: 1 }]); const view = await mount();
  try {
    mock.setAccounts([{ ...BANK_ACCOUNT, balance: 10000001 }]);
    await press(view.shadow.querySelector('.bank-balance-history'));
    assert.equal(view.shadow.querySelector('.transaction-balance strong').textContent, '10,000,001원');
    const section = view.shadow.querySelector('.transaction-account');
    mock.setAccounts([{ ...BANK_ACCOUNT, balance: 9880001 }]);
    const extra = { ...BANK_TRANSACTIONS[0], entryId: 99, transactionRef: '30000000-0000-4000-8000-000000000099', amountSigned: -120000, depositorName: '새 급여 출금', recordedAt: new Date().toISOString() };
    mock.api.always('GET', `/api/wonbank/accounts/${BANK_ACCOUNT.accountRef}/transactions?size=20`, () => json(200, { transactions: [extra, ...BANK_TRANSACTIONS], nextCursor: null, hasNext: false }));
    await change();
    assert.equal(view.shadow.querySelector('.transaction-account'), section);
    assert.equal(view.shadow.querySelector('.transaction-balance strong').textContent, '9,880,001원');
    assert.match(view.shadow.querySelector('.transaction-list').textContent, /새 급여 출금/);
  } finally { await view.close(); }
});
test('잔액 갱신 실패는 과거 잔액·0원으로 표시하지 않고 다음 신호에서 복구한다', async () => {
  const mock = installBankingFetch(); const view = await mount();
  try {
    mock.api.on('GET', '/api/wonbank/accounts', json(503, {})); await change();
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '조회 불가');
    assert.match(view.shadow.textContent, /계좌 잔액을 갱신하지 못/);
    mock.setAccounts([{ ...BANK_ACCOUNT, balance: 123456 }]); await change();
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '123,456 원');
  } finally { await view.close(); }
});
test('알림 읽음 이벤트는 불필요한 계좌 조회를 발생시키지 않는다', async () => {
  const mock = installBankingFetch(); const view = await mount();
  try {
    const before = mock.api.calls.filter(c => c.url === '/api/wonbank/accounts').length;
    await React.act(async () => { events.signalBankNotifications(); await flush(30); });
    assert.equal(mock.api.calls.filter(c => c.url === '/api/wonbank/accounts').length, before);
  } finally { await view.close(); }
});
test('연속 신호는 조회를 병렬 중복하지 않고 대기 중 도착한 변경을 한 번 더 조회한다', async () => {
  const mock = installBankingFetch(); const view = await mount();
  try {
    const delayed = lateIgnoringAbort(); mock.api.on('GET', '/api/wonbank/accounts', delayed.promise);
    const before = mock.api.calls.filter(c => c.url === '/api/wonbank/accounts').length;
    await change(); await change(); await change();
    assert.equal(mock.api.calls.filter(c => c.url === '/api/wonbank/accounts').length, before + 1);
    mock.setAccounts([{ ...BANK_ACCOUNT, balance: 222 }]);
    await React.act(async () => { delayed.resolve(json(200, [{ ...BANK_ACCOUNT, balance: 111 }])); await flush(40); });
    assert.equal(mock.api.calls.filter(c => c.url === '/api/wonbank/accounts').length, before + 2);
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '222 원');
  } finally { await view.close(); }
});
test('갱신 도중 고객이 바뀌면 이전 고객 계좌를 노출하지 않는다', async () => {
  const mock = installBankingFetch(); const view = await mount();
  try {
    mock.setMember({ ...BANK_CUSTOMER, customerRef: '10000000-0000-4000-8000-000000000002' });
    await change(); assert.equal(view.shadow.querySelector('.won-reference-home'), null);
  } finally { await view.close(); }
});
test('로그아웃 뒤 도착한 잔액 응답은 폐기한다', async () => {
  const mock = installBankingFetch(); let bank;
  function Probe() { bank = useBankingSession(); return React.createElement('output', null, bank.account?.balance ?? 'none'); }
  const view = await mount(React.createElement(Provider, null, React.createElement(Probe)));
  try {
    const delayed = lateIgnoringAbort(); mock.api.on('GET', '/api/wonbank/accounts', delayed.promise); await change();
    await React.act(async () => { await bank.logout(); await flush(20); });
    await React.act(async () => { delayed.resolve(json(200, [{ ...BANK_ACCOUNT, balance: 999999 }])); await flush(30); });
    assert.equal(view.host.querySelector('output').textContent, 'none');
  } finally { await view.close(); }
});
