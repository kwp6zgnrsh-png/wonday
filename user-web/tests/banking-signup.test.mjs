import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, deferred } from './farm-login-support.mjs';
import { installBankingFetch } from './banking-api-support.mjs';
installDom();
window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const { signupCredentialErrors, validSignupIdentity } = await vite.ssrLoadModule('/src/domains/banking/signupValidation.ts');
const { default: Signup } = await vite.ssrLoadModule('/src/domains/banking/BankSignup.tsx');
const identity = { name: '가입테스트', phone: '01000000000', nationalityType: 'DOMESTIC', identityNumber: '9501011234567' };
const credentials = { loginId: 'bank.new_01', password: 'TestPass123!' };
const response = { customerRef: 'a1000000-0000-4000-8000-000000000001', loginId: credentials.loginId, name: identity.name, nationalityType: identity.nationalityType };
const request = { ...identity, ...credentials };
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(10); }); };

for (const loginId of ['abc', 'abcdefghijkl3', 'space id', '한글아이디', 'abcd@']) test(`가입 아이디 규칙을 검증한다: ${loginId}`, () => {
  assert.ok(signupCredentialErrors(loginId, credentials.password, credentials.password).loginId);
});
test('DTO의 비밀번호 길이와 UTF-8 바이트 한도, 재입력 일치를 검사한다', () => {
  for (const password of ['1234567', 'a'.repeat(73), '가'.repeat(25), ' '.repeat(8)]) assert.ok(signupCredentialErrors('bank', password, password).password);
  for (const password of ['12345678', 'a'.repeat(72), '가'.repeat(24)]) assert.equal(signupCredentialErrors('bank', password, password).password, '');
  assert.ok(signupCredentialErrors('bank', credentials.password, 'different').confirmation);
  assert.equal(signupCredentialErrors('bank', credentials.password, credentials.password).confirmation, '');
  assert.equal(validSignupIdentity(identity), true);
  assert.equal(validSignupIdentity({ ...identity, identityNumber: '950101' }), false);
  assert.equal(validSignupIdentity({ ...identity, phone: '010' }), false);
  assert.equal(validSignupIdentity({ ...identity, name: ' '.repeat(4) }), false);
});
test('CSRF 후 정확한 DTO만 POST하며 비밀번호 확인·문자번호·약관은 전송하지 않는다', async () => {
  const mock = installBankingFetch({ authenticated: false });
  mock.api.on('POST', '/api/wonbank/auth/signup', json(201, response));
  assert.deepEqual(await api.signupBankCustomer({ ...request, passwordConfirmation: credentials.password, code: '123456' }), response);
  const calls = mock.api.calls.filter(c => !c.url.endsWith('/me'));
  assert.deepEqual(calls.map(c => c.method + ' ' + c.url), ['GET /api/wonbank/auth/csrf', 'POST /api/wonbank/auth/signup']);
  assert.deepEqual(JSON.parse(calls[1].init.body), request);
  assert.equal(calls[1].init.headers['X-CSRF-TOKEN'], 'banking-csrf-test');
  assert.equal(mock.api.calls.some(c => c.url.endsWith('/login')), false);
});
for (const [code, message] of [['LOGIN_ID_ALREADY_EXISTS', /이미 사용 중인 아이디/], ['IDENTITY_ALREADY_REGISTERED', /이미 가입된 식별번호/]]) test(`서버의 중복 응답을 구분한다: ${code}`, async () => {
  const mock = installBankingFetch({ authenticated: false });
  mock.api.on('POST', '/api/wonbank/auth/signup', json(409, { code, message: 'do not display server body' }));
  await assert.rejects(api.signupBankCustomer(request), message);
  assert.equal(mock.api.calls.filter(c => c.url.endsWith('/signup')).length, 1);
});
test('잘못된 입력은 HTTP 호출 전 거절하고 잘못된 성공 응답은 가입 완료로 처리하지 않는다', async () => {
  const mock = installBankingFetch({ authenticated: false });
  await assert.rejects(api.signupBankCustomer({ ...request, password: 'short' }));
  assert.equal(mock.api.calls.length, 0);
  mock.api.on('POST', '/api/wonbank/auth/signup', json(200, response));
  await assert.rejects(api.signupBankCustomer(request), /응답/);
});

async function mount(extra = {}) {
  const mock = installBankingFetch({ authenticated: false });
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  const results = [];
  await React.act(async () => { root.render(React.createElement(Signup, { identity, consented: true, verified: true,
    onSuccess: result => results.push(result), onIdentity() {}, onTerms() {}, onLogin() {}, ...extra })); await flush(10); });
  return { ...mock, host, results, async close() { await React.act(async () => root.unmount()); host.remove(); } };
}
async function fill(v, confirm = credentials.password) {
  await React.act(async () => {
    setInput(v.host.querySelector('[name=signupLoginId]'), credentials.loginId);
    setInput(v.host.querySelector('[name=signupPassword]'), credentials.password);
    setInput(v.host.querySelector('[name=passwordConfirmation]'), confirm);
    await flush(10);
  });
}
async function submit(v) {
  await React.act(async () => { v.host.querySelector('form').dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true })); await flush(20); });
}
test('재입력이 다르면 막고 처리 중 중복 제출 없이 201 이후에만 완료한다', async () => {
  const v = await mount(); const pending = deferred();
  try {
    await fill(v, 'WrongPass123!'); assert.equal(v.host.querySelector('[type=submit]').disabled, true);
    await submit(v); assert.equal(v.api.calls.length, 0); assert.match(v.host.textContent, /일치하지/);
    await fill(v); v.api.on('POST', '/api/wonbank/auth/signup', pending.promise);
    await submit(v); await submit(v);
    assert.equal(v.api.calls.filter(c => c.url.endsWith('/signup')).length, 1);
    assert.equal(v.results.length, 0);
    await React.act(async () => { pending.resolve(json(201, response)); await flush(20); });
    assert.deepEqual(v.results, [response]);
    assert.equal(v.host.querySelector('[name=signupPassword]').value, '');
    assert.equal(v.host.querySelector('[name=passwordConfirmation]').value, '');
  } finally { await v.close(); }
});
for (const extra of [{ verified: false }, { consented: false }]) test(`화면 목록으로 넘어와도 본인확인·약관 미완료이면 가입하지 않는다: ${JSON.stringify(extra)}`, async () => {
  const v = await mount(extra);
  try { await fill(v); await submit(v); assert.equal(v.api.calls.length, 0); assert.equal(v.results.length, 0); }
  finally { await v.close(); }
});
test('중복 오류는 가입 화면에 표시하고 아이디를 유지하며 비밀번호만 비운다', async () => {
  const v = await mount();
  try {
    v.api.on('POST', '/api/wonbank/auth/signup', json(409, { code: 'LOGIN_ID_ALREADY_EXISTS' }));
    await fill(v); await submit(v);
    assert.match(v.host.querySelector('[role=alert]').textContent, /이미 사용 중인 아이디/);
    assert.equal(v.results.length, 0);
    assert.equal(v.host.querySelector('[name=signupLoginId]').value, credentials.loginId);
    assert.equal(v.host.querySelector('[name=signupPassword]').value, '');
  } finally { await v.close(); }
});
