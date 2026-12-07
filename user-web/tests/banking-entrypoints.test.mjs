import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT } from './banking-api-support.mjs';
installDom(); window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const other = { ...BANK_ACCOUNT, accountRef: '20000000-0000-4000-8000-000000000002', maskedAccountNumber: '****-***-**9876', balance: 12345 };
const press = async el => { assert.ok(el, '클릭 대상'); await React.act(async () => { click(el); await flush(20); }); };
const button = (v, name) => [...v.shadow.querySelectorAll('button')].find(b => b.textContent.trim() === name || b.getAttribute('aria-label') === name);
async function mount({ accounts = [BANK_ACCOUNT, other], global = false } = {}) {
  const mock = installBankingFetch(); mock.setAccounts(accounts);
  mock.api.always('GET', `/api/wonbank/accounts/${other.accountRef}/transactions?size=20`, () => json(200, { transactions: [], nextCursor: null, hasNext: false }));
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global, initialHoney: false })); await flush(25); });
  return { ...mock, get shadow() { return host.firstElementChild.shadowRoot; }, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
test('거래내역 관리에서 서버 계좌를 선택하면 해당 계좌 거래내역을 다시 조회한다', async () => {
  const v = await mount();
  try {
    await press(v.shadow.querySelector('.bank-balance-history')); await press(button(v, '관리'));
    const dialog = v.shadow.querySelector('[role=dialog][aria-label="계좌 관리"]'); assert.ok(dialog);
    assert.doesNotMatch(dialog.textContent, /아직 연결되지/);
    await press([...dialog.querySelectorAll('.bank-live-accounts > button')].find(b => b.textContent.includes('9876')));
    assert.equal(v.shadow.querySelector('[aria-label="계좌 관리"]'), null);
    assert.match(v.shadow.querySelector('.transaction-account').textContent, /9876/);
    assert.ok(v.api.calls.some(c => c.url.includes(other.accountRef + '/transactions')));
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false); assert.deepEqual(v.api.unexpected, []);
  } finally { await v.close(); }
});
test('거래내역 이체는 선택한 실제 계좌를 출금 계좌로 넘기고 취소하면 거래내역으로 돌아온다', async () => {
  const v = await mount();
  try {
    await press(v.shadow.querySelector('.bank-balance-history')); await press(button(v, '관리'));
    await press([...v.shadow.querySelectorAll('.bank-live-accounts > button')].find(b => b.textContent.includes('9876')));
    await press([...v.shadow.querySelectorAll('.transaction-actions button')].find(b => b.textContent === '이체'));
    assert.ok(v.shadow.querySelector('.bank-transfer-flow')); assert.doesNotMatch(v.shadow.textContent, /이 기능의 입력 화면은 아직/);
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
    await press(v.shadow.querySelector('.bank-transfer-header > button:last-child'));
    assert.match(v.shadow.querySelector('.transaction-account').textContent, /9876/);
  } finally { await v.close(); }
});
test('전체메뉴 전체계좌조회는 체험 안내 대신 실제 계좌 목록과 잔액을 표시한다', async () => {
  const v = await mount();
  try {
    await press(button(v, '전체메뉴'));
    const entry = [...v.shadow.querySelectorAll('.bank-menu-section button')].find(b => b.textContent.replace(/[\s›]/g, '') === '전체계좌조회');
    await press(entry);
    const dialog = v.shadow.querySelector('[role=dialog][aria-label="전체계좌조회"]'); assert.ok(dialog);
    assert.match(dialog.textContent, /97,531/); assert.match(dialog.textContent, /12,345/); assert.doesNotMatch(dialog.textContent, /체험 화면|실제 금융 거래는 연결/);
    await press([...dialog.querySelectorAll('.bank-live-accounts > button')].find(b => b.textContent.includes('9876')));
    await press(button(v, '홈으로 돌아가기'));
    assert.match(v.shadow.querySelector('.bank-balance-history').textContent, /12,345/); assert.deepEqual(v.api.unexpected, []);
  } finally { await v.close(); }
});

test('알림에서 연 거래내역도 관리에서 계좌를 바꾸면 이전 계좌의 거래를 다시 찾지 않는다', async () => {
  const v = await mount(); const transactionRef = '30000000-0000-4000-8000-000000000003';
  v.api.always('GET', '/api/wonbank/notifications?size=20', () => json(200, { notifications: [{ notificationRef: '61000000-0000-4000-8000-000000000001', accountRef: BANK_ACCOUNT.accountRef,
    transactionRef, transactionType: 'ONE_WON_VERIFICATION', amountSigned: 1, currency: 'KRW', recordedAt: new Date().toISOString(), createdAt: new Date().toISOString(), readAt: new Date().toISOString() }], nextCursor: null, hasNext: false }));
  try {
    await press(v.shadow.querySelector('.bank-notification-bell')); await press(v.shadow.querySelector('.bank-notification-list > button'));
    await press(button(v, '뒤로')); await press(button(v, '관리'));
    await press([...v.shadow.querySelectorAll('.bank-live-accounts > button')].find(b => b.textContent.includes('9876')));
    assert.match(v.shadow.querySelector('.transaction-account').textContent, /9876/);
    assert.equal(v.shadow.querySelector('.salary-history-receipt'), null);
    assert.doesNotMatch(v.shadow.textContent, /알림에 연결된 거래를 찾지/);
    assert.deepEqual(v.api.unexpected, []);
  } finally { await v.close(); }
});
