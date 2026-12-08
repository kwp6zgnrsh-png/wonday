import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, installFetch, json, flush, click, deferred, viteServer } from './farm-login-support.mjs';
import { BANK_CUSTOMER } from './banking-api-support.mjs';
installDom();
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { BankingSessionContext } = await vite.ssrLoadModule('/src/domains/banking/BankingSessionContext.ts');
const { useBankHoneyBalance } = await vite.ssrLoadModule('/src/domains/banking/useBankHoneyBalance.ts');
const { bankHoneyEvent } = await vite.ssrLoadModule('/src/domains/banking/bankSessionEvents.ts');
const path = '/api/wonbank/honey/balance';
function View() {
  const value = useBankHoneyBalance();
  return React.createElement('div', {}, React.createElement('output', {}, value.balance === null ? '조회 필요' : String(value.balance)),
    React.createElement('p', {}, value.error), React.createElement('button', { onClick: value.refresh }, '새로고침'));
}
const settle = () => React.act(async () => { await flush(12); });
async function mount(customer = BANK_CUSTOMER) {
  const el = document.createElement('div'); document.body.append(el); const root = createRoot(el); let expired = 0;
  const expire = () => expired++;
  const render = async owner => {
    await React.act(async () => root.render(React.createElement(BankingSessionContext.Provider, { value: { customer: owner, expire } }, React.createElement(View))));
    await settle();
  };
  await render(customer);
  return { el, render, get expired() { return expired; }, async close() { await React.act(async () => root.unmount()); el.remove(); } };
}
test('실제 0과 조회 실패를 구분하며 보험료 사용 이벤트 뒤 최신 잔액을 읽는다', async () => {
  const f = installFetch(); f.on('GET', path, json(200, { customerRef: BANK_CUSTOMER.customerRef, balance: 20000 }));
  const v = await mount();
  try {
    assert.equal(v.el.querySelector('output').textContent, '20000');
    f.on('GET', path, json(200, { customerRef: BANK_CUSTOMER.customerRef, balance: 17000 }));
    window.dispatchEvent(new Event(bankHoneyEvent)); await settle();
    assert.equal(v.el.querySelector('output').textContent, '17000');
    f.on('GET', path, json(503, {}));
    await React.act(async () => click(v.el.querySelector('button'))); await settle();
    assert.equal(v.el.querySelector('output').textContent, '조회 필요'); assert.ok(v.el.querySelector('p').textContent);
    f.on('GET', path, json(200, { customerRef: BANK_CUSTOMER.customerRef, balance: 0 }));
    await React.act(async () => click(v.el.querySelector('button'))); await settle();
    assert.equal(v.el.querySelector('output').textContent, '0');
  } finally { await v.close(); }
});
test('계정 전환 후 도착한 이전 응답은 새 계정의 잔액을 덮어쓰지 않는다', async () => {
  const f = installFetch(); const old = deferred(); old.promise.ignoreAbort = true;
  f.on('GET', path, old.promise);
  const v = await mount();
  const other = { ...BANK_CUSTOMER, customerRef: '10000000-0000-4000-8000-000000000002' };
  try {
    f.on('GET', path, json(200, { customerRef: other.customerRef, balance: 500 }));
    await v.render(other); assert.equal(v.el.querySelector('output').textContent, '500');
    old.resolve(json(200, { customerRef: BANK_CUSTOMER.customerRef, balance: 99000 })); await settle();
    assert.equal(v.el.querySelector('output').textContent, '500');
    await v.render(null); assert.equal(v.el.querySelector('output').textContent, '조회 필요');
  } finally { await v.close(); }
});
test('세션 만료나 다른 계정의 응답은 인증 상태를 다시 확인하게 한다', async () => {
  for (const response of [json(401, {}), json(200, { customerRef: '10000000-0000-4000-8000-000000000002', balance: 400 })]) {
    const f = installFetch(); f.on('GET', path, response); const v = await mount();
    try { assert.equal(v.expired, 1); assert.equal(v.el.querySelector('output').textContent, '조회 필요'); }
    finally { await v.close(); }
  }
});
