import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_TRANSACTIONS } from './banking-api-support.mjs';
installDom();
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: History } = await vite.ssrLoadModule('/src/domains/banking/TransferHistory.tsx');
const { default: Provider } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionProvider.tsx');
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(15); }); };
async function mount() {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Provider, null, React.createElement(History, { onClose() {} }))); await flush(20); });
  return { host, async close() { await React.act(async () => root.unmount()); host.remove(); } };
}

test('백엔드 잔액과 입출금·1원 입금자명을 표시하고 가짜 거래별 잔액을 만들지 않는다', async () => {
  const { api } = installBankingFetch(); const view = await mount(); const { host } = view;
  try {
    assert.match(host.querySelector('.transaction-balance').textContent, /97,531원/);
    assert.match(host.querySelector('.transaction-account').textContent, /4321/);
    const rows = [...host.querySelectorAll('.transaction-list>button')];
    assert.equal(rows.length, 3); assert.match(rows[0].textContent, /원데이1234/);
    assert.match(rows[1].querySelector('b').textContent, /-25,000원/);
    assert.doesNotMatch(host.textContent, /351,899|이온농장/);
    assert.ok(rows.every(row => !row.querySelector('p').textContent.includes('잔액')));
    assert.equal(host.querySelector('[role="switch"]'), null);
    await press(host.querySelector('.transaction-totals'));
    assert.match(host.querySelector('.transaction-total-detail').textContent, /120,001원.*25,000원/);
    await press(rows[0]); assert.match(host.querySelector('dl').textContent, /원데이1234/);
    assert.ok(!host.querySelector('.salary-history-receipt').textContent.includes(BANK_TRANSACTIONS[0].transactionRef));
    assert.match(host.querySelector('.transfer-detail-account').textContent, /원뱅킹 입출금통장/);
    assert.doesNotMatch(host.querySelector('.salary-history-receipt').textContent, /거래 참조값|4321/);
    assert.equal(api.unexpected.length, 0);
  } finally { await view.close(); }
});

test('필터는 불러온 데이터에만 적용하고 더 보기로 서버 커서를 사용한다', async () => {
  const { api } = installBankingFetch();
  const path = `/api/wonbank/accounts/${BANK_ACCOUNT.accountRef}/transactions?size=20`;
  api.on('GET', path, json(200, { transactions: BANK_TRANSACTIONS.slice(0, 1), nextCursor: 30, hasNext: true }));
  api.on('GET', path + '&cursor=30', json(200, { transactions: BANK_TRANSACTIONS.slice(1), nextCursor: null, hasNext: false }));
  const view = await mount(); const { host } = view;
  try {
    assert.equal(host.querySelectorAll('.transaction-list>button').length, 1);
    assert.match(host.querySelector('.transaction-demo').textContent, /불러온 내역/);
    await press([...host.querySelectorAll('button')].find(button => button.textContent === '거래 내역 더 보기'));
    assert.equal(host.querySelectorAll('.transaction-list>button').length, 3);
    await press(host.querySelector('.transaction-toolbar button:last-child'));
    await press([...host.querySelectorAll('.condition-options button')].find(button => button.textContent === '출금'));
    await press([...host.querySelectorAll('.condition-sheet footer button')].find(button => button.textContent === '적용하기'));
    assert.equal(host.querySelectorAll('.transaction-list>button').length, 1);
    assert.match(host.querySelector('.transaction-list').textContent, /-25,000원/);
    assert.equal(api.unexpected.length, 0);
  } finally { await view.close(); }
});

test('거래 조회 실패는 빈 목록 성공으로 위장하지 않고 재시도할 수 있다', async () => {
  const { api } = installBankingFetch();
  api.on('GET', `/api/wonbank/accounts/${BANK_ACCOUNT.accountRef}/transactions?size=20`, json(503, {}));
  const view = await mount();
  try {
    assert.ok(view.host.querySelector('[role="alert"]'));
    assert.equal(view.host.querySelector('.transaction-empty'), null);
    await press([...view.host.querySelectorAll('button')].find(button => button.textContent === '다시 시도'));
    assert.equal(view.host.querySelectorAll('.transaction-list>button').length, 3);
  } finally { await view.close(); }
});
