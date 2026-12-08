import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json, WORKER, EMPLOYER, lateIgnoringAbort } from './farm-login-support.mjs';
import { bankingFixture, bankLink, bankAccount, bankVerification } from './farm-banking-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/farm/api/farmBankingConnectionApi.ts');
const { default: Card } = await vite.ssrLoadModule('/src/domains/farm/components/FarmBankingConnectionCard.tsx');
const { FarmProfile } = await vite.ssrLoadModule('/src/domains/farm/components/FarmDiscovery.tsx');
const press = async button => { assert.ok(button); await React.act(async () => { click(button); await flush(20); }); };
async function mount(member = WORKER) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  const props = { memberId: member.id, role: member.role, onCheckSession() {} };
  await React.act(async () => { root.render(React.createElement(Card, props)); await flush(20); });
  return { host, async render(next) { await React.act(async () => { root.render(React.createElement(Card, { ...props, ...next })); await flush(20); }); },
    async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
for (const member of [WORKER, EMPLOYER]) test(`${member.role}: 본인·역할 확인 전후에 세 상태만 GET으로 조회한다`, async () => {
  const { fx } = bankingFixture(member); const result = await api.getFarmBankingConnection(member.id, member.role);
  assert.equal(result.memberLink.data.linked, false); assert.equal(result.verification.data.exists, false);
  assert.equal(result.salaryAccount.data.purpose, member.role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE');
  assert.equal(fx.calls.length, 5); assert.ok(fx.calls.every(call => call.method === 'GET'));
  assert.ok(fx.calls.filter(call => call.url.includes('/banking/')).every(call => call.init.credentials === 'same-origin' && call.init.cache === 'no-store' && call.init.redirect === 'error'));
  assert.deepEqual(fx.unexpected, []);
});
test('일부 503은 미연결로 바꾸지 않고 다른 성공 응답과 구분한다', async () => {
  const { fx, data } = bankingFixture(); data.link = bankLink(); fx.on('GET', '/api/farm/me/banking/salary-account', json(503, {}));
  const state = await api.getFarmBankingConnection(WORKER.id, WORKER.role);
  assert.equal(state.memberLink.data.linked, true); assert.equal(state.salaryAccount.data, null); assert.equal(state.salaryAccount.error.status, 503);
});
test('역할과 맞지 않는 계좌 용도·잘못된 null 조합을 성공으로 표시하지 않는다', async () => {
  const { data } = bankingFixture(); data.account = bankAccount('EMPLOYER'); data.verification = { ...bankVerification(), verificationRef: null };
  const state = await api.getFarmBankingConnection(WORKER.id, WORKER.role);
  assert.equal(state.salaryAccount.data, null); assert.ok(state.salaryAccount.error); assert.ok(state.verification.error);
});
test('조회 전 회원 불일치는 은행 상태 API를 호출하지 않는다', async () => {
  const { fx } = bankingFixture(EMPLOYER); await assert.rejects(api.getFarmBankingConnection(WORKER.id, 'WORKER'), error => error.status === 401);
  assert.equal(fx.calls.length, 1);
});
test('조회 뒤 같은 ID의 역할이 바뀌어도 이전 연결 정보를 반환하지 않는다', async () => {
  const { fx } = bankingFixture(); fx.on('GET', '/api/farm/auth/me', json(200, WORKER)); fx.on('GET', '/api/farm/auth/me', json(200, { ...WORKER, role: 'EMPLOYER' }));
  await assert.rejects(api.getFarmBankingConnection(WORKER.id, 'WORKER'), error => error.status === 401);
});
test('한 상태의 403도 전체 접근 거부로 처리한다', async () => {
  const { fx } = bankingFixture(); fx.on('GET', '/api/farm/me/banking/member-link', json(403, {}));
  await assert.rejects(api.getFarmBankingConnection(WORKER.id, 'WORKER'), error => error.status === 403);
});
test('회원 연결·인증 대기·만료된 수령 동의를 구분하고 내부 참조값을 숨긴다', async () => {
  const { data } = bankingFixture(); data.link = bankLink(); data.verification = bankVerification(); data.account = bankAccount('WORKER', { expired: true, expiresAt: '2020-01-01T00:00:00+09:00' });
  const v = await mount();
  try { assert.match(v.host.textContent, /급여 수령 계좌/); assert.match(v.host.textContent, /인증번호 입력 대기/); assert.match(v.host.textContent, /동의 만료/); assert.doesNotMatch(v.host.textContent, /71000000/); }
  finally { await v.close(); }
});
test('완료된 회원 연결에서 현재 인증 없음은 미인증으로 표시하지 않는다', async () => {
  const { data } = bankingFixture(); data.link = bankLink(); data.account = bankAccount(); const v = await mount();
  try { assert.match(v.host.textContent, /진행 중인 인증 없음/); assert.doesNotMatch(v.host.textContent, /미인증|연결 필요/); }
  finally { await v.close(); }
});
test('새로고침·포커스 복귀에 상태를 갱신하고 페이지를 떠나면 기존 상태를 숨긴다', async () => {
  const { data } = bankingFixture(); const v = await mount();
  try {
    assert.match(v.host.textContent, /연결 필요/); data.link = bankLink(); data.account = bankAccount();
    await press(v.host.querySelector('button')); assert.equal(v.host.querySelectorAll('.is-connected').length, 2);
    await React.act(async () => { window.dispatchEvent(new window.Event('blur')); await flush(5); }); assert.equal(v.host.querySelector('.farm-banking-status-list'), null);
    await React.act(async () => { window.dispatchEvent(new window.Event('focus')); await flush(20); }); assert.equal(v.host.querySelectorAll('.is-connected').length, 2);
  } finally { await v.close(); }
});
test('이전 회원의 늦은 응답이 새 고용주의 카드로 들어오지 않는다', async () => {
  const f = bankingFixture(); const delayed = lateIgnoringAbort(); f.fx.on('GET', '/api/farm/me/banking/member-link', () => delayed.promise);
  const v = await mount();
  try {
    f.member(EMPLOYER); f.data.account = bankAccount('EMPLOYER'); await v.render({ memberId: EMPLOYER.id, role: 'EMPLOYER' });
    await React.act(async () => { delayed.resolve(json(200, bankLink())); await flush(20); });
    assert.match(v.host.textContent, /급여 출금 계좌/); assert.equal(v.host.querySelectorAll('.is-connected').length, 1);
  } finally { await v.close(); }
});
test('마이페이지에는 연결 카드 대신 역할별 계좌 화면 진입 버튼만 있다', async () => {
  for (const employer of [false, true]) {
    const { renderToStaticMarkup } = await import('react-dom/server');
    const html = renderToStaticMarkup(React.createElement(FarmProfile, { employer, displayName: '회원', metrics: [], onManage() {}, onCreate() {}, onResumeManagement() {}, onInsurance() {}, onLogout() {}, onBankingOpen() {} }));
    assert.match(html, employer ? /급여 출금 계좌/ : /급여 수령 계좌/);
    assert.doesNotMatch(html, /farm-banking-connection|farm-profile-salary-panel/);
  }
});
