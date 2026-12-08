import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installFetch, installDom, json, empty, CSRF, WORKER, viteServer, flush, click, deferred } from './farm-login-support.mjs';
installDom();
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/insurance/api/insuranceBankingApi.ts');
const { default: Card } = await vite.ssrLoadModule('/src/domains/insurance/components/InsuranceBankingConnection.tsx');
const ref = n => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const time = '2026-12-08T00:00:00Z';
const bank = { customerRef: ref(1), loginId: 'bank-user', name: WORKER.name, phone: '01000000000', customerType: 'INDIVIDUAL', nationalityType: 'DOMESTIC', identityType: 'RRN' };
const account = { accountRef: ref(2), bankCode: '020', maskedAccountNumber: '****4297', accountType: 'CUSTOMER', currency: 'KRW', balance: 100000, status: 'ACTIVE' };
function fixture() {
  const fx = installFetch(); const data = { linked: true, accounts: [], grants: [], owner: WORKER };
  const link = () => ({ memberId: WORKER.id, linked: data.linked, linkId: data.linked ? 1 : null, customerRef: data.linked ? bank.customerRef : null });
  fx.always('GET', '/api/insurance/auth/me', () => json(200, data.owner));
  for (const service of ['insurance', 'wonbank']) fx.always('GET', `/api/${service}/auth/csrf`, () => json(200, CSRF));
  fx.always('GET', '/api/insurance/banking/member-link', () => json(200, link()));
  fx.always('POST', '/api/insurance/banking/member-link', () => { data.linked = true; return json(200, link()); });
  fx.always('GET', '/api/insurance/banking/accounts', () => json(200, data.accounts));
  fx.always('GET', '/api/wonbank/auth/me', () => json(200, bank));
  fx.always('GET', '/api/wonbank/accounts', () => json(200, [account]));
  fx.always('GET', '/api/wonbank/account-grants', () => json(200, data.grants));
  fx.always('POST', '/api/wonbank/account-grants', call => {
    const input = JSON.parse(call.init.body); const grant = { ...input, grantRef: ref(data.grants.length + 10), serviceCode: 'INSURANCE', grantedAt: time, revokedAt: null };
    data.grants.push(grant); return json(201, grant);
  });
  for (const purpose of ['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE']) {
    fx.always('PUT', '/api/insurance/banking/accounts/' + purpose, call => {
      const row = { purpose, ...JSON.parse(call.init.body), consentVersion: 'v1', expiresAt: null, linkedAt: time, verifiedAt: time };
      data.accounts = [...data.accounts.filter(a => a.purpose !== purpose), row]; return json(200, row);
    });
    fx.always('DELETE', '/api/insurance/banking/accounts/' + purpose, () => { data.accounts = data.accounts.filter(a => a.purpose !== purpose); return empty(204); });
  }
  return { fx, data, link };
}
const writes = f => f.fx.calls.filter(c => c.method !== 'GET');
for (const purpose of ['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE']) test(purpose + ': 정확한 목적과 CSRF로 동의 생성 후 연결한다', async () => {
  const f = fixture(); const state = await api.connectInsuranceAccount(WORKER.id, f.link(), purpose, account.accountRef);
  assert.equal(state.accounts[0].purpose, purpose); assert.deepEqual(writes(f).map(c => c.method), ['POST', 'PUT']);
  assert.deepEqual(JSON.parse(writes(f)[0].init.body), { linkId: 1, accountRef: ref(2), scope: purpose, consentVersion: 'v1', expiresAt: null });
  assert.deepEqual(JSON.parse(writes(f)[1].init.body), { accountRef: ref(2), grantRef: ref(10) });
  for (const c of writes(f)) assert.equal(c.init.headers[CSRF.headerName], CSRF.token);
});
test('은행 회원 연결은 식별번호를 프론트에서 전송하지 않는다', async () => {
  const f = fixture(); f.data.linked = false; await api.linkInsuranceBankMember(WORKER.id);
  assert.equal(writes(f)[0].init.body, undefined);
});
test('동의 생성 응답 유실 후 조회해 중복 생성 없이 재사용한다', async () => {
  const f = fixture();
  f.fx.on('POST', '/api/wonbank/account-grants', () => { f.data.grants.push({ grantRef: ref(10), linkId: 1, accountRef: ref(2), serviceCode: 'INSURANCE', scope: 'PREMIUM_PAYMENT', consentVersion: 'v1', grantedAt: time, expiresAt: null, revokedAt: null }); return json(503, {}); });
  await assert.rejects(api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2)));
  await api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2));
  assert.deepEqual(writes(f).map(c => c.method), ['POST', 'PUT']);
});
test('타인 은행·보험 계정과 닫힌 계좌는 쓰기 전에 거절한다', async () => {
  for (const kind of ['bank', 'insurance', 'account']) {
    const f = fixture();
    if (kind === 'bank') f.fx.always('GET', '/api/wonbank/auth/me', () => json(200, { ...bank, customerRef: ref(99) }));
    if (kind === 'insurance') f.data.owner = { ...WORKER, id: WORKER.id + 1 };
    if (kind === 'account') f.fx.always('GET', '/api/wonbank/accounts', () => json(200, [{ ...account, status: 'CLOSED' }]));
    await assert.rejects(api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2)));
    assert.equal(writes(f).length, 0, kind);
  }
});
test('용도별 동의를 분리하며 만료 동의는 자동으로 재생성하지 않는다', async () => {
  const f = fixture(); await api.connectInsuranceAccount(WORKER.id, f.link(), 'PAYOUT_RECEIVE', ref(2));
  await api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2));
  assert.equal(writes(f).filter(c => c.method === 'POST').length, 2);
  f.data.grants[1].expiresAt = '2020-01-01T00:00:00Z'; const count = writes(f).length;
  await assert.rejects(api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2))); assert.equal(writes(f).length, count);
});
test('보험 연결 해제는 다른 목적과 은행 동의를 유지한다', async () => {
  const f = fixture(); for (const p of ['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE']) await api.connectInsuranceAccount(WORKER.id, f.link(), p, ref(2));
  const result = await api.unlinkInsuranceAccount(WORKER.id, 'PREMIUM_PAYMENT');
  assert.deepEqual(result.accounts.map(a => a.purpose), ['PAYOUT_RECEIVE']); assert.ok(f.data.grants.every(g => g.revokedAt === null));
});
test('은행 동의 철회는 소유를 확인하고 실제 철회 결과를 재조회한다', async () => {
  const f = fixture(); await api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2));
  f.fx.always('DELETE', '/api/wonbank/account-grants/' + ref(10), () => { f.data.grants[0].revokedAt = time; return empty(204); });
  await api.revokeInsuranceGrant(WORKER.id, f.link(), f.data.grants[0]); assert.equal(f.data.grants[0].revokedAt, time);
});
test('중복 용도 응답을 정상 상태로 표시하지 않는다', async () => {
  const f = fixture(); await api.connectInsuranceAccount(WORKER.id, f.link(), 'PREMIUM_PAYMENT', ref(2));
  f.data.accounts.push(f.data.accounts[0]); await assert.rejects(api.getInsuranceBanking(WORKER.id));
});
const settle = async () => React.act(async () => { await flush(15); });
async function mount() {
  const el = document.createElement('div'); document.body.append(el); const root = createRoot(el);
  await React.act(async () => root.render(React.createElement(Card, { memberId: WORKER.id, onSessionCheck() {} }))); await settle();
  return { el, async close() { await React.act(async () => root.unmount()); el.remove(); } };
}
test('화면은 조회만으로 쓰지 않고 계좌 선택·동의 후 중복 클릭에도 한 번 연결한다', async () => {
  const f = fixture(); const m = await mount();
  try {
    assert.equal(writes(f).length, 0); const form = m.el.querySelector('[aria-label="보험료 출금 계좌"] form');
    await React.act(async () => { const select = form.querySelector('select'); select.value = ref(2); select.dispatchEvent(new window.Event('change', { bubbles: true })); });
    assert.equal(form.querySelector('button').disabled, true); await React.act(async () => click(form.querySelector('input[type=checkbox]')));
    await React.act(async () => { form.requestSubmit(); form.requestSubmit(); }); await settle();
    assert.deepEqual(writes(f).map(c => c.method), ['POST', 'PUT']); assert.match(m.el.textContent, /보험료 출금 계좌를 연결했어요/);
    assert.ok(!m.el.textContent.includes(ref(2)));
  } finally { await m.close(); }
});
test('은행 비로그인 시 보험 연결과 별도의 은행 로그인 입력 화면을 표시한다', async () => {
  const f = fixture(); f.fx.always('GET', '/api/wonbank/auth/me', () => empty(401)); const m = await mount();
  try { assert.ok(m.el.querySelector('input[type=password]')); assert.match(m.el.textContent, /연결 완료/); assert.equal(writes(f).length, 0); }
  finally { await m.close(); }
});
test('이탈 후 지연 조회 결과는 반영하지 않는다', async () => {
  const f = fixture(); const d = deferred(); f.fx.on('GET', '/api/insurance/banking/member-link', d.promise); const m = await mount();
  await m.close(); d.resolve(json(200, f.link())); await settle(); assert.equal(writes(f).length, 0);
});
