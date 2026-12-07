import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer, json, deferred } from './farm-login-support.mjs';
import { installBankingFetch, BANK_CREDENTIALS, BANK_CUSTOMER } from './banking-api-support.mjs';
installDom();
window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(15); }); };
async function mount() {
  const mock = installBankingFetch({ authenticated: false });
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global: false, initialHoney: false })); await flush(20); });
  const shadow = host.firstElementChild.shadowRoot;
  return { ...mock, shadow, async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
async function openId(view) {
  await press(view.shadow.querySelector('.login-link'));
  await press(view.shadow.querySelector('.bank-login-other'));
  await press([...view.shadow.querySelectorAll('.bank-login-method')].at(-1));
}
async function fill(view, password = BANK_CREDENTIALS.password) {
  await React.act(async () => {
    setInput(view.shadow.querySelector('[name=loginId]'), BANK_CREDENTIALS.loginId);
    setInput(view.shadow.querySelector('[name=password]'), password);
    await flush(10);
  });
}
async function submit(view) {
  await React.act(async () => {
    view.shadow.querySelector('.bank-login-form').dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true }));
    await flush(20);
  });
}

test('바로 로그인 → 인증서 안내 → 하단 선택 → 아이디 입력과 뒤로가기가 동작한다', async () => {
  const view = await mount();
  try {
    assert.equal(view.shadow.querySelector('.login-link').textContent, '바로 로그인');
    await press(view.shadow.querySelector('.login-link'));
    assert.equal(view.shadow.querySelector('.bank-login h1').textContent, '우리WON인증서');
    await press(view.shadow.querySelector('.bank-login-other'));
    assert.equal(view.shadow.querySelectorAll('.bank-login-method').length, 4);
    assert.equal(view.shadow.querySelector('.bank-login-page').hasAttribute('inert'), true);
    await press([...view.shadow.querySelectorAll('.bank-login-method')].at(-1));
    assert.equal(view.shadow.querySelector('.bank-login h1').textContent, '아이디 로그인');
    assert.equal(view.shadow.querySelector('[name=loginId]').maxLength, 100);
    assert.equal(view.shadow.querySelector('[name=password]').type, 'password');
    assert.equal(view.shadow.querySelector('.bank-login-submit'), null);
    await fill(view);
    assert.ok(view.shadow.querySelector('.bank-login-submit'));
    await press(view.shadow.querySelector('.bank-login-header button'));
    assert.ok(view.shadow.querySelector('.bank-login-certificate'));
    await press(view.shadow.querySelector('.bank-login-header button'));
    assert.ok(view.shadow.querySelector('.welcome-content'));
    assert.equal(view.api.calls.some(call => call.method === 'POST'), false);
  } finally { await view.close(); }
});

test('실제 로그인 요청 후 CSRF와 본인·계좌를 확인하고 홈을 표시한다', async () => {
  const view = await mount();
  try {
    await openId(view); await fill(view); const initial = view.api.calls.length;
    await submit(view);
    assert.deepEqual(view.api.calls.slice(initial).map(call => call.method + ' ' + call.url), [
      'GET /api/wonbank/auth/csrf', 'POST /api/wonbank/auth/login', 'GET /api/wonbank/auth/csrf',
      'GET /api/wonbank/auth/me', 'GET /api/wonbank/accounts',
      'GET /api/wonbank/notifications/unread-count',
    ]);
    assert.equal(view.shadow.querySelector('.bank-login'), null);
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '97,531 원');
    assert.equal(localStorage.getItem('password'), null);
    assert.equal(sessionStorage.getItem('password'), null);
    assert.equal(view.api.unexpected.length, 0);
  } finally { await view.close(); }
});

test('잘못된 비밀번호는 입력 화면에 오류를 표시하고 비밀번호를 비운 뒤 재시도한다', async () => {
  const view = await mount();
  try {
    await openId(view); await fill(view, 'WrongPass123!'); await submit(view);
    assert.match(view.shadow.querySelector('.bank-login-error').textContent, /아이디 또는 비밀번호/);
    assert.equal(view.shadow.querySelector('[name=password]').value, '');
    assert.equal(view.shadow.querySelector('[name=loginId]').value, BANK_CREDENTIALS.loginId);
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
    assert.equal(view.api.calls.some(call => call.url === '/api/wonbank/accounts'), false);
    await fill(view); await submit(view);
    assert.ok(view.shadow.querySelector('.won-reference-home'));
  } finally { await view.close(); }
});

test('로그인 처리 중 중복 제출을 차단하고 본인 확인 전에는 홈을 표시하지 않는다', async () => {
  const view = await mount(); const pendingMe = deferred();
  try {
    await openId(view); await fill(view);
    view.api.on('GET', '/api/wonbank/auth/me', pendingMe.promise);
    await submit(view);
    assert.equal(view.shadow.querySelector('[name=password]').value, '');
    assert.equal(view.shadow.querySelector('.bank-login-submit').disabled, true);
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
    await submit(view);
    assert.equal(view.api.calls.filter(call => call.method === 'POST' && call.url.endsWith('/auth/login')).length, 1);
    assert.equal(view.api.calls.some(call => call.url === '/api/wonbank/accounts'), false);
    await React.act(async () => { pendingMe.resolve(json(200, BANK_CUSTOMER)); await flush(20); });
    assert.ok(view.shadow.querySelector('.won-reference-home'));
  } finally { await view.close(); }
});

test('로그인 성공 뒤 계좌 조회 장애는 로그인 실패와 구분한다', async () => {
  const view = await mount();
  try {
    await openId(view); await fill(view);
    view.api.on('GET', '/api/wonbank/accounts', json(503, {}));
    await submit(view);
    assert.ok(view.shadow.querySelector('.won-reference-home'));
    assert.equal(view.shadow.querySelector('.bank-balance-history strong').textContent, '조회 불가');
  } finally { await view.close(); }
});

test('지원하지 않는 인증서 방식은 로그인 성공으로 처리하지 않는다', async () => {
  const view = await mount();
  try {
    await press(view.shadow.querySelector('.login-link'));
    await press(view.shadow.querySelector('.bank-login-other'));
    await press(view.shadow.querySelectorAll('.bank-login-method')[1]);
    assert.match(view.shadow.querySelector('.bank-login-notice').textContent, /아직 지원하지/);
    assert.equal(view.api.calls.some(call => call.method === 'POST'), false);
    assert.equal(view.shadow.querySelector('.won-reference-home'), null);
  } finally { await view.close(); }
});
