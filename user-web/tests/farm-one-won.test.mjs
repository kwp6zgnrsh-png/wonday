import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, CSRF, WORKER, EMPLOYER, deferred } from './farm-login-support.mjs';
import { bankingFixture, bankLink, bankVerification, bankRef, bankTime } from './farm-banking-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/farm/api/farmOneWonApi.ts');
const { default: Card } = await vite.ssrLoadModule('/src/domains/farm/components/FarmBankingConnectionCard.tsx');
const recovery = await vite.ssrLoadModule('/src/domains/farm/model/farmOneWonRecovery.ts');
const base = '/api/farm/me/banking/one-won-verifications';
const startBody = { requestRef: bankRef(3), bankCode: '020', accountNumber: '1002000123456' };
const started = () => ({ verificationRef: bankRef(4), status: 'PENDING', createdAt: new Date().toISOString(), expiresAt: new Date(Date.now() + 60000).toISOString() });
const verified = () => ({ verificationRef: bankRef(4), status: 'VERIFIED', linkId: 1, accountRef: bankRef(1), verifiedAt: bankTime });
const press = async el => { assert.ok(el, '클릭 대상'); await React.act(async () => { click(el); await flush(25); }); };
const button = (v, label) => [...v.host.querySelectorAll('button')].find(b => b.textContent === label);
const input = async (v, name, value) => { await React.act(async () => { setInput(v.host.querySelector(`[name=${name}]`), value); await flush(5); }); };
function fixture(member = WORKER) { sessionStorage.clear(); const f = bankingFixture(member); f.fx.always('GET', '/api/farm/auth/csrf', () => json(200, CSRF)); return f; }
async function mount(f, member = WORKER) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Card, { memberId: member.id, role: member.role, onCheckSession() {} })); await flush(25); });
  return { ...f, host, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
function serverStart(f) { f.fx.always('POST', base, call => {
  const request = JSON.parse(call.init.body); const result = started();
  f.data.verification = bankVerification({ requestRef: request.requestRef, requestedAt: result.createdAt, expiresAt: result.expiresAt });
  return json(201, result);
}); }
async function start(v) { await press(button(v, '은행과 연동하기')); await input(v, 'oneWonAccountNumber', '1002000123456'); await press(button(v, '1원 인증 시작하기')); }
for (const member of [WORKER, EMPLOYER]) test(member.role + ': 시작·확인은 농업 본인 세션과 CSRF로 실제 DTO만 보낸다', async () => {
  const f = fixture(member); f.fx.on('POST', base, json(201, started()));
  await api.startFarmOneWon(member.id, member.role, { ...startBody, code: '999999', token: 'never' });
  const post = f.fx.calls.find(c => c.method === 'POST'); assert.deepEqual(JSON.parse(post.init.body), startBody); assert.equal(post.init.headers[CSRF.headerName], CSRF.token);
  f.fx.on('POST', base + '/' + startBody.requestRef + '/confirm', json(200, verified()));
  const result = await api.confirmFarmOneWon(member.id, member.role, startBody.requestRef, bankRef(4), bankRef(5), '012345');
  assert.equal(result.status, 'VERIFIED'); assert.deepEqual(JSON.parse(f.fx.calls.filter(c => c.method === 'POST')[1].init.body), { confirmationRef: bankRef(5), code: '012345' });
});
test('형식 오류와 다른 회원은 시작 POST를 보내지 않는다', async () => {
  const f = fixture(); await assert.rejects(api.startFarmOneWon(WORKER.id, 'WORKER', { ...startBody, accountNumber: '123' }));
  f.member(EMPLOYER); await assert.rejects(api.startFarmOneWon(WORKER.id, 'WORKER', startBody), e => e.status === 401);
  assert.equal(f.fx.calls.some(c => c.method === 'POST'), false);
});
test('인증 화면은 임의 코드 없이 서버의 실제 인증 완료 후 회원 연결을 갱신한다', async () => {
  const f = fixture(); serverStart(f);
  f.fx.always('POST', base + '/' + startBody.requestRef + '/confirm', () => { f.data.link = bankLink(); f.data.verification = { exists: false, requestRef: null, status: null, verificationRef: null, requestedAt: null, expiresAt: null }; return json(200, verified()); });
  const v = await mount(f);
  try {
    assert.equal(v.host.querySelector('form'), null); assert.equal(f.fx.calls.some(c => c.method === 'POST'), false);
    await start(v); const actual = recovery.readOneWonRecovery(WORKER.id, 'WORKER').requestRef;
    f.fx.always('POST', base + '/' + actual + '/confirm', () => { f.data.link = bankLink(); f.data.verification = { exists: false, requestRef: null, status: null, verificationRef: null, requestedAt: null, expiresAt: null }; return json(200, verified()); });
    assert.ok(v.host.querySelector('[name=oneWonCode]')); await input(v, 'oneWonCode', '012345'); await press(button(v, '인증 완료하기'));
    assert.match(v.host.textContent, /본인 계좌 인증과 은행 회원 연결을 완료/); assert.equal(v.host.querySelector('form'), null);
    assert.equal(recovery.readOneWonRecovery(WORKER.id, 'WORKER'), null);
    assert.equal(v.host.querySelectorAll('.is-connected').length, 1); // 급여 동의 계좌는 별도이며 아직 미연결이다.
  } finally { await v.close(); }
});
test('시작 응답 불명은 새 요청을 만들지 않고 같은 요청 번호와 계좌로 재확인한다', async () => {
  const f = fixture(); f.fx.on('POST', base, json(503, { code: 'SERVICE_UNAVAILABLE' })); serverStart(f); const v = await mount(f);
  try {
    await start(v); assert.ok(button(v, '같은 요청으로 확인')); await press(button(v, '같은 요청으로 확인'));
    const writes = f.fx.calls.filter(c => c.method === 'POST'); assert.equal(writes.length, 2); assert.deepEqual(JSON.parse(writes[0].init.body), JSON.parse(writes[1].init.body));
    const saved = JSON.stringify(recovery.readOneWonRecovery(WORKER.id, 'WORKER')); assert.doesNotMatch(saved, /1002000123456|accountNumber|code/);
    assert.equal(recovery.readOneWonRecovery(EMPLOYER.id, 'EMPLOYER'), null);
  } finally { await v.close(); }
});
test('확인 응답 불명은 같은 확인 번호·코드를 재사용하고 잘못된 코드가 확정되면 새 시도를 허용한다', async () => {
  const f = fixture(); f.data.verification = bankVerification(); const path = base + '/' + startBody.requestRef + '/confirm';
  f.fx.on('POST', path, json(504, { code: 'WONBANK_TIMEOUT' })); f.fx.on('POST', path, json(400, { code: 'ONE_WON_INVALID_CODE', remainingAttempts: 4 }));
  const v = await mount(f);
  try {
    await press(button(v, '1원 인증 이어하기')); await input(v, 'oneWonCode', '000000'); await press(button(v, '인증 완료하기')); await press(button(v, '같은 인증 요청 확인'));
    const writes = f.fx.calls.filter(c => c.method === 'POST'); assert.deepEqual(JSON.parse(writes[0].init.body), JSON.parse(writes[1].init.body));
    assert.match(v.host.textContent, /남은 입력 횟수: 4회/); assert.equal(v.host.querySelector('[name=oneWonCode]').value, ''); assert.equal(v.host.querySelector('[name=oneWonCode]').readOnly, false);
    assert.equal(recovery.readOneWonRecovery(WORKER.id, 'WORKER').confirmationRef, null);
  } finally { await v.close(); }
});
test('새로 열면 서버의 진행 중 인증으로 복귀하고 1원을 자동으로 다시 입금하지 않는다', async () => {
  const f = fixture(); serverStart(f); let v = await mount(f); await start(v); await v.close();
  const writes = f.fx.calls.filter(c => c.method === 'POST').length; v = await mount(f);
  try { await press(button(v, '1원 인증 이어하기')); assert.ok(v.host.querySelector('[name=oneWonCode]')); assert.equal(f.fx.calls.filter(c => c.method === 'POST').length, writes); }
  finally { await v.close(); }
});
test('만료된 인증을 서버가 정리했으면 새 요청 번호로 인증을 시작한다', async () => {
  const f = fixture();
  recovery.saveOneWonRecovery(WORKER.id, 'WORKER', { requestRef: bankRef(3), confirmationRef: null, expiresAt: new Date(Date.now() - 1000).toISOString() });
  serverStart(f); const v = await mount(f);
  try {
    await start(v);
    const write = f.fx.calls.find(c => c.method === 'POST');
    assert.notEqual(JSON.parse(write.init.body).requestRef, bankRef(3));
    assert.ok(v.host.querySelector('[name=oneWonCode]'));
  } finally { await v.close(); }
});
test('위조·다른 인증의 성공 응답은 완료로 표시하지 않는다', async () => {
  const f = fixture(); f.fx.on('POST', base + '/' + startBody.requestRef + '/confirm', json(200, { ...verified(), verificationRef: bankRef(9) }));
  await assert.rejects(api.confirmFarmOneWon(WORKER.id, 'WORKER', startBody.requestRef, bankRef(4), bankRef(5), '123456'), e => e.unknown === true);
});
test('시작 처리 중 이탈하면 클라이언트 요청을 중단하고 요청 번호만 남긴다', async () => {
  const f = fixture(); const wait = deferred(); f.fx.on('POST', base, () => wait.promise); const v = await mount(f);
  await start(v); const post = f.fx.calls.find(c => c.method === 'POST'); await v.close(); assert.equal(post.signal.aborted, true);
  assert.ok(recovery.readOneWonRecovery(WORKER.id, 'WORKER')); assert.doesNotMatch(sessionStorage.getItem('wonday.farm.one-won.' + WORKER.id + '.WORKER'), /accountNumber|code|1002000123456/);
});
