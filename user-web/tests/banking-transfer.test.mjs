import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, html, deferred } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_CUSTOMER } from './banking-api-support.mjs';
installDom(); window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const recovery = await vite.ssrLoadModule('/src/domains/banking/transferRecovery.ts');
const store = await vite.ssrLoadModule('/src/domains/banking/pendingTransfer.ts');
const model = await vite.ssrLoadModule('/src/domains/banking/transferModel.ts');
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const request = { transferRef: '41000000-0000-4000-8000-000000000001', sourceAccountRef: BANK_ACCOUNT.accountRef, destinationBankCode: '020', destinationAccountNumber: '1002000123456', amount: 25000 };
const postResult = input => ({ transferRef: input.transferRef, transactionRef: '42000000-0000-4000-8000-000000000001', sourceAccountRef: input.sourceAccountRef, destinationBankCode: input.destinationBankCode, destinationLastFour: input.destinationAccountNumber.slice(-4), amount: input.amount, currency: 'KRW', completedAt: '2026-12-08T09:00:00+09:00' });
const queryResult = (input, extra = {}) => ({ ...postResult(input), status: 'SUCCEEDED', requestedAt: '2026-12-08T08:59:59+09:00', failureCode: null, ...extra });
const url = input => `/api/wonbank/transfers/${input.transferRef}`;
const signal = () => new AbortController().signal;
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(15); }); };
const button = (v, text) => [...v.shadow.querySelectorAll('button')].find(b => b.textContent === text);

for (const value of ['1.5', '1e4', '-1', '0', '', '9007199254740992']) test(`소수·지수·음수·0·정밀도 초과 금액을 차단한다: ${value}`, () => {
  assert.equal(model.parseTransferAmount(value), null);
});
test('이체 DTO만 CSRF와 전송하고 계좌 비밀번호·메모는 보내지 않는다', async () => {
  const mock = installBankingFetch(); mock.api.on('POST', '/api/wonbank/transfers', json(200, postResult(request)));
  const result = await api.sendBankTransfer({ ...request, password: '9876', memo: 'not sent' });
  assert.equal(result.status, 'SUCCEEDED');
  assert.deepEqual(mock.api.calls.map(c => c.method + ' ' + c.url), ['GET /api/wonbank/auth/csrf', 'POST /api/wonbank/transfers']);
  const write = mock.api.calls[1]; assert.deepEqual(JSON.parse(write.init.body), request);
  assert.equal(write.init.headers['X-CSRF-TOKEN'], 'banking-csrf-test');
});
test('POST 응답 불명 뒤 결과 조회 성공이면 추가 출금 요청 없이 완료한다', async () => {
  const mock = installBankingFetch();
  mock.api.on('POST', '/api/wonbank/transfers', json(503, {})); mock.api.on('GET', url(request), json(200, queryResult(request)));
  const outcome = await recovery.submitTransfer(request, signal(), true);
  assert.equal(outcome.kind, 'success'); assert.equal(mock.api.calls.filter(c => c.method === 'POST').length, 1);
});
test('미발견 후 재전송은 조회를 먼저 하고 참조값과 본문을 그대로 유지한다', async () => {
  const mock = installBankingFetch();
  mock.api.on('POST', '/api/wonbank/transfers', json(500, {})); mock.api.on('POST', '/api/wonbank/transfers', json(200, postResult(request)));
  mock.api.always('GET', url(request), () => json(404, { code: 'TRANSFER_NOT_FOUND' }));
  const first = await recovery.submitTransfer(request, signal(), true); assert.equal(first.kind, 'pending'); assert.equal(first.canRetry, true);
  assert.equal((await recovery.retryTransfer(request, signal())).kind, 'success');
  const writes = mock.api.calls.filter(c => c.method === 'POST'); assert.equal(writes.length, 2);
  assert.deepEqual(JSON.parse(writes[0].init.body), JSON.parse(writes[1].init.body));
});
test('재시도 직전 기존 성공이 조회되면 POST를 보내지 않는다', async () => {
  const mock = installBankingFetch(); mock.api.on('GET', url(request), json(200, queryResult(request)));
  assert.equal((await recovery.retryTransfer(request, signal())).kind, 'success');
  assert.equal(mock.api.calls.some(c => c.method === 'POST'), false);
});
test('이전 응답이 불명확했다면 재전송의 409 뒤에도 조회하여 늦은 성공을 반영한다', async () => {
  const mock = installBankingFetch();
  mock.api.on('GET', url(request), json(404, { code: 'TRANSFER_NOT_FOUND' }));
  mock.api.on('POST', '/api/wonbank/transfers', json(409, { code: 'TRANSFER_REJECTED' }));
  mock.api.on('GET', url(request), json(200, queryResult(request)));
  assert.equal((await recovery.retryTransfer(request, signal())).kind, 'success');
});
test('첫 요청의 명확한 거절만 실패로 확정하고 HTML 404는 재전송 근거로 쓰지 않는다', async () => {
  const mock = installBankingFetch(); mock.api.on('POST', '/api/wonbank/transfers', json(409, { code: 'TRANSFER_REJECTED' }));
  assert.equal((await recovery.submitTransfer(request, signal(), true)).kind, 'failed');
  assert.equal(mock.api.calls.some(c => c.url === url(request)), false);
  mock.api.on('GET', url(request), html(404));
  const outcome = await recovery.retryTransfer(request, signal()); assert.equal(outcome.kind, 'pending'); assert.equal(outcome.canRetry, false);
  assert.equal(mock.api.calls.filter(c => c.method === 'POST').length, 1);
});
test('요청 금액이 다른 결과나 잘못된 성공 JSON은 성공으로 처리하지 않는다', async () => {
  const mock = installBankingFetch(); mock.api.on('GET', url(request), json(200, queryResult(request, { amount: request.amount + 1 })));
  const outcome = await recovery.lookupTransfer(request, signal()); assert.equal(outcome.kind, 'pending'); assert.equal(outcome.canRetry, false);
  mock.api.on('POST', '/api/wonbank/transfers', json(200, { ok: true }));
  mock.api.on('GET', url(request), json(404, { code: 'TRANSFER_NOT_FOUND' }));
  assert.equal((await recovery.submitTransfer(request, signal(), true)).kind, 'pending');
});
for (const status of ['REQUESTED', 'PROCESSING']) test(`처리 중 상태는 완료나 재출금으로 처리하지 않는다: ${status}`, async () => {
  const mock = installBankingFetch(); mock.api.on('GET', url(request), json(200, queryResult(request, { status, completedAt: null })));
  const outcome = await recovery.retryTransfer(request, signal()); assert.equal(outcome.kind, 'pending'); assert.equal(outcome.canRetry, false);
  assert.equal(mock.api.calls.some(c => c.method === 'POST'), false);
});
test('미확정 요청은 고객별로 분리하고 비밀번호를 제외하며 다른 본문으로 덮어쓰지 않는다', () => {
  sessionStorage.clear(); store.savePendingTransfer(BANK_CUSTOMER.customerRef, { ...request, password: 'pin-do-not-store' });
  assert.deepEqual(store.readPendingTransfer(BANK_CUSTOMER.customerRef), request);
  assert.equal(store.readPendingTransfer('43000000-0000-4000-8000-000000000001'), null);
  assert.equal(sessionStorage.getItem(store.pendingTransferKey(BANK_CUSTOMER.customerRef)).includes('pin-do-not-store'), false);
  assert.throws(() => store.savePendingTransfer(BANK_CUSTOMER.customerRef, { ...request, amount: 1 }));
  store.clearPendingTransfer(BANK_CUSTOMER.customerRef, 'different'); assert.ok(store.readPendingTransfer(BANK_CUSTOMER.customerRef));
  store.clearPendingTransfer(BANK_CUSTOMER.customerRef, request.transferRef); assert.equal(store.readPendingTransfer(BANK_CUSTOMER.customerRef), null);
});

async function mount({ restored = null, balance = BANK_ACCOUNT.balance } = {}) {
  sessionStorage.clear(); if (restored) store.savePendingTransfer(BANK_CUSTOMER.customerRef, restored);
  const mock = installBankingFetch(); mock.setAccounts([{ ...BANK_ACCOUNT, balance }]);
  if (restored) mock.api.always('GET', url(restored), () => json(200, queryResult(restored)));
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global: false, initialHoney: false })); await flush(25); });
  const shadow = host.firstElementChild.shadowRoot;
  await press([...shadow.querySelectorAll('button')].find(b => b.textContent === '이체'));
  return { ...mock, shadow, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
async function input(v, label, value) {
  await React.act(async () => { setInput(v.shadow.querySelector(`[aria-label="${label}"]`), value); await flush(10); });
}
async function recipient(v) {
  await input(v, '받는 계좌번호', request.destinationAccountNumber);
  await press(button(v, '다음'));
}
async function toConfirm(v) {
  await recipient(v); await input(v, '이체 금액', String(request.amount)); await press(button(v, '확인'));
  await press(button(v, '다음')); assert.ok(v.shadow.querySelector('[aria-label="계좌 비밀번호"]'));
  await input(v, '계좌 비밀번호 입력', '9876');
  assert.ok(v.shadow.querySelector('.transfer-confirm')); assert.equal(v.shadow.querySelector('.bank-transfer-pin-input'), null);
}
test('계좌·금액·임의 비밀번호·최종 확인 뒤에만 요청하고 중복 클릭 없이 완료와 잔액을 반영한다', async () => {
  const v = await mount(); const response = deferred();
  try {
    await toConfirm(v); assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
    v.api.on('POST', '/api/wonbank/transfers', response.promise);
    const send = button(v, '이체');
    await React.act(async () => { click(send); click(send); await flush(20); });
    const writes = v.api.calls.filter(c => c.method === 'POST'); assert.equal(writes.length, 1);
    const sent = JSON.parse(writes[0].init.body); assert.equal(sent.amount, request.amount); assert.equal(sent.password, undefined);
    assert.deepEqual(store.readPendingTransfer(BANK_CUSTOMER.customerRef), sent);
    assert.equal(v.shadow.querySelector('.transfer-complete'), null);
    v.setAccounts([{ ...BANK_ACCOUNT, balance: BANK_ACCOUNT.balance - request.amount }]);
    await React.act(async () => { response.resolve(json(200, postResult(sent))); await flush(30); });
    assert.ok(v.shadow.querySelector('.transfer-complete')); assert.equal(store.readPendingTransfer(BANK_CUSTOMER.customerRef), null);
    await press(button(v, '이체확인증 보기 ›'));
    assert.doesNotMatch(v.shadow.querySelector('[aria-label=이체확인증]').textContent, /42000000|거래 참조값/);
    assert.match(v.shadow.querySelector('[aria-label=이체확인증]').textContent, /25,000/);
    await press(v.shadow.querySelector('[aria-label="이체확인증 닫기"]'));
    await press(button(v, '확인'));
    assert.match(v.shadow.querySelector('.bank-balance-history').textContent, /72,531/);
    assert.equal(v.api.unexpected.length, 0);
  } finally { await v.close(); }
});
test('잔액 0원과 소수 입력은 확인 버튼을 비활성화하고 이체를 요청하지 않는다', async () => {
  const v = await mount({ balance: 0 });
  try {
    await recipient(v); await input(v, '이체 금액', '1');
    assert.equal(button(v, '확인').disabled, true); assert.match(v.shadow.textContent, /출금 가능 금액을 초과/);
    await input(v, '이체 금액', '1.5'); assert.equal(button(v, '확인').disabled, true);
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
  } finally { await v.close(); }
});
test('저장된 요청은 변경된 잔액과 무관하게 GET부터 복구하고 재출금하지 않는다', async () => {
  const v = await mount({ restored: request, balance: 0 });
  try {
    assert.ok(v.shadow.querySelector('.transfer-complete'));
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
    assert.equal(store.readPendingTransfer(BANK_CUSTOMER.customerRef), null);
  } finally { await v.close(); }
});
test('불명확한 요청의 401은 로그인 상태를 비우되 같은 고객의 복구 요청을 보존한다', async () => {
  const v = await mount();
  try {
    await toConfirm(v); v.api.on('POST', '/api/wonbank/transfers', json(401, { code: 'UNAUTHORIZED' }));
    await press(button(v, '이체'));
    assert.ok(v.shadow.querySelector('.welcome-content'));
    assert.ok(store.readPendingTransfer(BANK_CUSTOMER.customerRef));
  } finally { await v.close(); sessionStorage.clear(); }
});

test('전송 중 화면을 나가도 요청을 보존하고 다시 열면 GET만으로 복구한다', async () => {
  const v = await mount(); const delayed = deferred();
  await toConfirm(v); v.api.on('POST', '/api/wonbank/transfers', delayed.promise);
  await press(button(v, '이체'));
  const saved = store.readPendingTransfer(BANK_CUSTOMER.customerRef);
  assert.ok(saved);
  const write = v.api.calls.find(c => c.method === 'POST');
  await v.close(); assert.equal(write.init.signal.aborted, true);
  await React.act(async () => { delayed.resolve(json(200, postResult(saved))); await flush(20); });
  assert.deepEqual(store.readPendingTransfer(BANK_CUSTOMER.customerRef), saved);
  const resumed = await mount({ restored: saved, balance: 0 });
  try { assert.ok(resumed.shadow.querySelector('.transfer-complete')); assert.equal(resumed.api.calls.some(c => c.method === 'POST'), false); }
  finally { await resumed.close(); }
});
