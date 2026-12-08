import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, CSRF, WORKER, EMPLOYER } from './farm-login-support.mjs';
import { bankingFixture, bankLink, bankAccount, bankRef, bankTime } from './farm-banking-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/farm/api/farmSalaryGrantApi.ts');
const { default: Card } = await vite.ssrLoadModule('/src/domains/farm/components/FarmBankingConnectionCard.tsx');
const number = '1002000123456';
export const salaryGrant = role => ({ grantRef: bankRef(2), linkId: 1, accountRef: bankRef(1), serviceCode: 'FARM', scope: role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE', consentVersion: 'v1', grantedAt: bankTime, expiresAt: null, revokedAt: null });
function fixture(member = WORKER) {
  const f = bankingFixture(member); f.data.link = bankLink(); let grants = [];
  const customer = { customerRef: bankRef(8), loginId: 'bank-user', name: member.name, phone: '01000000000', customerType: 'INDIVIDUAL', nationalityType: 'DOMESTIC', identityType: 'RRN' };
  f.fx.always('GET', '/api/farm/auth/csrf', () => json(200, CSRF));
  f.fx.always('GET', '/api/wonbank/auth/me', () => json(200, customer));
  f.fx.always('GET', '/api/wonbank/auth/csrf', () => json(200, CSRF));
  f.fx.always('GET', '/api/wonbank/accounts', () => json(200, [{ accountRef: bankRef(1), bankCode: '020', maskedAccountNumber: '*********3456', accountType: 'CUSTOMER', currency: 'KRW', balance: 0, status: 'ACTIVE' }]));
  f.fx.always('GET', '/api/wonbank/account-grants', () => json(200, grants));
  f.fx.always('POST', '/api/wonbank/account-grants', () => { grants = [salaryGrant(member.role)]; return json(201, grants[0]); });
  f.fx.always('PUT', '/api/farm/me/salary-account', () => { f.data.account = bankAccount(member.role); return json(200, {}); });
  return { ...f, customer, grants(value) { grants = value; }, target: { memberId: member.id, role: member.role, link: f.data.link, version: 0 } };
}
const writes = f => f.fx.calls.filter(c => ['POST', 'PUT'].includes(c.method));
for (const member of [WORKER, EMPLOYER]) test(member.role + ': 목적에 맞는 원뱅킹 동의 생성 후 농업 급여계좌를 연결한다', async () => {
  const f = fixture(member); await api.connectSalaryGrant(f.target, f.customer.customerRef, number);
  const calls = writes(f); assert.deepEqual(calls.map(c => c.method), ['POST', 'PUT']);
  assert.deepEqual(JSON.parse(calls[0].init.body), { linkId: 1, accountRef: bankRef(1), scope: salaryGrant(member.role).scope, consentVersion: 'v1', expiresAt: null });
  assert.deepEqual(JSON.parse(calls[1].init.body), { bankCode: '020', accountNumber: number, accountHolderName: member.name, version: 0, accountRef: bankRef(1), grantRef: bankRef(2) });
  for (const call of calls) assert.equal(call.init.headers[CSRF.headerName], CSRF.token);
});
test('기존 유효 동의는 재사용하고 다른 서비스·목적 동의는 사용하지 않는다', async () => {
  const f = fixture(); f.grants([{ ...salaryGrant('WORKER'), scope: 'SALARY_PAYMENT', grantRef: bankRef(9) }, salaryGrant('WORKER')]);
  await api.connectSalaryGrant(f.target, f.customer.customerRef, number); assert.deepEqual(writes(f).map(c => c.method), ['PUT']);
});
test('동의 생성 응답이 유실되어도 다음 명시적 시도에서 조회해 중복 생성하지 않는다', async () => {
  const f = fixture(); f.fx.on('POST', '/api/wonbank/account-grants', () => { f.grants([salaryGrant('WORKER')]); return json(503, {}); });
  await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number));
  await api.connectSalaryGrant(f.target, f.customer.customerRef, number);
  assert.deepEqual(writes(f).map(c => c.method), ['POST', 'PUT']);
});
test('은행 비로그인·다른 계좌·만료 동의·버전 변경은 쓰기 없이 거절한다', async () => {
  for (const kind of ['login', 'account', 'expiry', 'version']) {
    const f = fixture();
    if (kind === 'login') f.fx.always('GET', '/api/wonbank/auth/me', () => json(401, {}));
    if (kind === 'account') f.fx.always('GET', '/api/wonbank/accounts', () => json(200, []));
    if (kind === 'expiry') f.grants([{ ...salaryGrant('WORKER'), expiresAt: new Date(Date.now() - 1).toISOString() }]);
    if (kind === 'version') f.data.account.version = 1;
    await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number)); assert.equal(writes(f).length, 0, kind);
  }
});
test('은행 회원이나 농업 역할이 바뀌면 동의를 만들지 않는다', async () => {
  const f = fixture(); await assert.rejects(api.connectSalaryGrant(f.target, bankRef(9), number)); assert.equal(writes(f).length, 0);
  f.member(EMPLOYER); await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number)); assert.equal(writes(f).length, 0);
});
test('농업 저장 응답 유실 뒤 이미 연결된 버전에는 재저장하지 않는다', async () => {
  const f = fixture();
  f.fx.on('PUT', '/api/farm/me/salary-account', () => { f.data.account = bankAccount('WORKER'); return json(503, {}); });
  await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number));
  await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number));
  assert.deepEqual(writes(f).map(c => c.method), ['POST', 'PUT']);
});
test('은행이 다른 동의 목적을 성공으로 돌려줘도 농업에는 저장하지 않는다', async () => {
  const f = fixture(); f.fx.on('POST', '/api/wonbank/account-grants', json(201, salaryGrant('EMPLOYER')));
  await assert.rejects(api.connectSalaryGrant(f.target, f.customer.customerRef, number));
  assert.deepEqual(writes(f).map(c => c.method), ['POST']);
});
const press = async el => { assert.ok(el); await React.act(async () => { click(el); await flush(25); }); };
const button = (host, text) => [...host.querySelectorAll('button')].find(b => b.textContent === text);
async function mount(f, member = WORKER) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Card, { memberId: member.id, role: member.role, onCheckSession() {} })); await flush(25); });
  return { host, async close() { await React.act(async () => root.unmount()); host.remove(); } };
}
test('인증 후 버튼 전환 → 동의 체크 전 저장 차단 → 완료 후 연동 버튼 숨김', async () => {
  const f = fixture(); const v = await mount(f);
  try {
    assert.equal(button(v.host, '은행과 연동하기'), undefined);
    await press(button(v.host, '급여계좌 연동하기'));
    await React.act(async () => { setInput(v.host.querySelector('[name=salaryGrantAccountNumber]'), number); await flush(); });
    assert.equal(button(v.host, '동의하고 연결하기').disabled, true); assert.equal(writes(f).length, 0);
    await press(v.host.querySelector('[type=checkbox]')); await press(button(v.host, '동의하고 연결하기'));
    assert.match(v.host.textContent, /급여계좌 연동을 완료/); assert.equal(v.host.querySelector('form'), null);
    assert.equal(button(v.host, '급여계좌 연동하기'), undefined); assert.equal(v.host.querySelectorAll('.is-connected').length, 2);
  } finally { await v.close(); }
});
test('은행 로그인이 없으면 같은 연결 화면에서 로그인하고 계좌 동의로 돌아온다', async () => {
  const f = fixture(); let loggedIn = false;
  f.fx.always('GET', '/api/wonbank/auth/me', () => json(loggedIn ? 200 : 401, loggedIn ? f.customer : {}));
  f.fx.always('POST', '/api/wonbank/auth/login', () => { loggedIn = true; return new Response(null, { status: 204 }); });
  const v = await mount(f);
  try {
    await press(button(v.host, '급여계좌 연동하기'));
    await React.act(async () => {
      setInput(v.host.querySelector('[autocomplete=username]'), 'bank-user'); setInput(v.host.querySelector('[type=password]'), 'bank-password'); await flush();
    });
    await press(button(v.host, '원뱅킹 로그인'));
    assert.ok(v.host.querySelector('[name=salaryGrantAccountNumber]')); assert.equal(v.host.querySelector('[type=password]'), null);
    assert.equal(writes(f).filter(c => c.url.includes('account-grants')).length, 0);
  } finally { await v.close(); }
});
