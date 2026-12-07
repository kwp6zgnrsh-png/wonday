import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, deferred } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_CUSTOMER } from './banking-api-support.mjs';
installDom(); window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const { openBankAccount } = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const opened = { accountRef: BANK_ACCOUNT.accountRef, bankCode: '020', accountNumber: '1002-111-123456', accountType: 'CUSTOMER', currency: 'KRW', balance: 0, status: 'ACTIVE' };
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(12); }); };
const button = (v, text) => [...v.shadow.querySelectorAll('button')].find(b => b.textContent === text);
async function mount() {
  const mock = installBankingFetch(); mock.setAccounts([]);
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global: false, initialHoney: false })); await flush(25); });
  const shadow = host.firstElementChild.shadowRoot;
  await press([...shadow.querySelectorAll('button')].find(b => b.textContent === '입출금통장 개설하기'));
  return { ...mock, shadow, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
async function submit(v) {
  await React.act(async () => { v.shadow.querySelector('.bank-opening-form').dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true })); await flush(20); });
}
async function input(v, label, value) {
  await React.act(async () => {
    const element = v.shadow.querySelector(`[aria-label="${label}"]`);
    setInput(element, value); if (element.tagName === 'SELECT') element.dispatchEvent(new window.Event('change', { bubbles: true }));
    await flush(8);
  });
}
async function toReview(v) {
  await submit(v); await press(v.shadow.querySelector('.bank-opening-all')); await submit(v);
  await input(v, '통신사', 'SKT'); await submit(v);
  await React.act(async () => { await new Promise(resolve => setTimeout(resolve, 1100)); });
  const code = v.shadow.querySelector('.bank-signup-message-code').textContent;
  await input(v, '인증번호', code); await submit(v);
  await input(v, '주소', '서울시 계좌 개설 확인 주소'); await input(v, '직업', '농업 종사자'); await input(v, '거래목적', '급여 수령'); await submit(v);
  assert.ok(v.shadow.querySelector('.bank-identity-preview'));
  assert.doesNotMatch(v.shadow.querySelector('.bank-opening-content').textContent.replace(BANK_CUSTOMER.name, ''), /테스트|예시|체험|가상|견본/);
  await press(v.shadow.querySelector('.bank-opening-check input')); await submit(v);
  await input(v, '계좌 비밀번호', '1234'); await input(v, '계좌 비밀번호 확인', '9999'); await submit(v);
  assert.ok(v.shadow.querySelector('.bank-account-opening.screen-password'));
  await input(v, '계좌 비밀번호 확인', '1234'); await submit(v);
  assert.ok(v.shadow.querySelector('.bank-account-opening.screen-review'));
  assert.equal(v.shadow.querySelector('input[type=password]'), null);
}

test('계좌 개설은 CSRF를 발급받아 본문 없이 POST하고 서버의 계좌번호를 반환한다', async () => {
  const mock = installBankingFetch(); mock.api.on('POST', '/api/wonbank/accounts', json(201, opened));
  assert.deepEqual(await openBankAccount(), opened);
  assert.deepEqual(mock.api.calls.map(c => c.method + ' ' + c.url), ['GET /api/wonbank/auth/csrf', 'POST /api/wonbank/accounts']);
  assert.equal(mock.api.calls[1].init.body, undefined);
  assert.equal(mock.api.calls[1].init.headers['X-CSRF-TOKEN'], 'banking-csrf-test');
});
for (const invalid of [{ ...opened, balance: 1 }, { ...opened, accountRef: 'invalid' }, { ...opened, accountNumber: 'invalid' }]) test(`잘못된 개설 응답은 완료로 처리하지 않는다: ${JSON.stringify(invalid)}`, async () => {
  const mock = installBankingFetch(); mock.api.on('POST', '/api/wonbank/accounts', json(201, invalid));
  await assert.rejects(openBankAccount(), /응답/);
  assert.equal(mock.api.calls.filter(c => c.method === 'POST').length, 1);
});
test('약관 열람은 동의 체크를 바꾸지 않고 필수 동의 전에는 진행할 수 없다', async () => {
  const v = await mount();
  try {
    await submit(v); await submit(v);
    assert.ok(v.shadow.querySelector('.bank-account-opening.screen-terms'));
    await press(v.shadow.querySelector('.bank-opening-agreement button'));
    assert.ok(v.shadow.querySelector('.bank-opening-terms-dialog'));
    assert.match(v.shadow.querySelector('.bank-opening-terms-dialog').textContent, /계좌의 명의/);
    await press(v.shadow.querySelector('[aria-label="약관 닫기"]'));
    assert.equal(v.shadow.querySelectorAll('.bank-opening-agreement input:checked').length, 0);
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
  } finally { await v.close(); }
});
test('전체 개설 흐름에서만 1회 요청하고 프런트 입력은 전송하지 않으며 홈을 갱신한다', async () => {
  const v = await mount(); const pending = deferred();
  try {
    await toReview(v);
    const initial = v.api.calls.length;
    v.api.on('POST', '/api/wonbank/accounts', pending.promise);
    await submit(v); await submit(v);
    const writes = v.api.calls.slice(initial).filter(c => c.method === 'POST');
    assert.equal(writes.length, 1); assert.equal(writes[0].init.body, undefined);
    assert.equal(v.shadow.querySelector('.bank-opening-result'), null);
    v.setAccounts([{ ...BANK_ACCOUNT, balance: 0 }]);
    await React.act(async () => { pending.resolve(json(201, opened)); await flush(25); });
    assert.match(v.shadow.querySelector('.bank-opening-result').textContent, /1002-111-123456/);
    assert.equal(v.shadow.querySelector('[aria-label=주소]'), null);
    assert.equal(JSON.stringify({ ...localStorage, ...sessionStorage }).includes('서울시 계좌 개설 확인 주소'), false);
    await press(button(v, '내 계좌 보기'));
    assert.match(v.shadow.querySelector('.bank-balance-history').textContent, /0 원/);
    assert.equal(v.api.unexpected.length, 0);
  } finally { await v.close(); }
});
test('불명확한 응답은 자동 재요청하거나 완료 처리하지 않고 계좌 목록 확인을 제공한다', async () => {
  const v = await mount();
  try {
    await toReview(v); v.api.on('POST', '/api/wonbank/accounts', json(500, {}));
    await submit(v); await submit(v);
    assert.match(v.shadow.querySelector('[role=alert]').textContent, /개설 결과를 확인하지 못했어요/);
    assert.equal(v.api.calls.filter(c => c.method === 'POST').length, 1);
    assert.equal(v.shadow.querySelector('.bank-opening-result'), null);
    await press(button(v, '계좌 목록 확인하기'));
    assert.ok(v.shadow.querySelector('.won-reference-home'));
    assert.equal(v.api.calls.filter(c => c.method === 'POST').length, 1);
  } finally { await v.close(); }
});
