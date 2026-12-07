import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer } from './farm-login-support.mjs';
import { installBankingFetch } from './banking-api-support.mjs';
installDom();
window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const { generateFrontendSmsCode, verifyFrontendSms } = await vite.ssrLoadModule('/src/domains/banking/frontendSms.ts');
const press = async element => { assert.ok(element); await React.act(async () => { click(element); await flush(10); }); };
async function mount() {
  const mock = installBankingFetch({ authenticated: false });
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global: false })); await flush(20); });
  const shadow = host.firstElementChild.shadowRoot;
  await press(shadow.querySelector('.start-button')); await press(shadow.querySelector('.all-check'));
  await press([...shadow.querySelectorAll('button')].find(b => b.textContent === '동의하고 진행하기'));
  return { ...mock, shadow, async close() { await React.act(async () => root.unmount()); host.remove(); } };
}
async function input(view, selector, value) {
  await React.act(async () => { setInput(view.shadow.querySelector(selector), value); await flush(5); });
}
const button = (v, text) => [...v.shadow.querySelectorAll('button')].find(b => b.textContent === text);
async function fillIdentity(v) {
  await input(v, '[name=name]', '김우리');
  await input(v, '[name=identityNumber]', '9501011234567');
  await input(v, '[aria-label="휴대폰 번호"]', '01000000000');
  await React.act(async () => {
    const carrier = v.shadow.querySelector('[aria-label=통신사]');
    carrier.value = 'SKT'; carrier.dispatchEvent(new window.Event('change', { bubbles: true }));
    await flush(5);
  });
}

async function prepare(view) {
  await fillIdentity(view);
  await press(button(view, '인증번호 받기'));
  assert.equal(view.shadow.querySelector('.bank-signup-sms-notification'), null);
  await React.act(async () => { await new Promise(resolve => setTimeout(resolve, 2100)); });
  return view.shadow.querySelector('.bank-signup-message-code').textContent;
}

test('무작위 번호는 0을 포함한 6자리이며 편향 구간과 이전 번호를 건너뛴다', () => {
  const values = [4294967295, 0, 42];
  assert.equal(generateFrontendSmsCode('000000', () => values.shift()), '000042');
  for (let i = 0; i < 30; i++) assert.match(generateFrontendSmsCode(), /^\d{6}$/);
});
test('발급 번호·전화번호·만료 시각을 검증한다', () => {
  const challenge = { phone: '01000000000', code: '000042', expiresAt: 1000 };
  assert.equal(verifyFrontendSms(challenge, '000042', challenge.phone, 999), 'MATCH');
  assert.equal(verifyFrontendSms(challenge, '000042', challenge.phone, 1000), 'EXPIRED');
  assert.equal(verifyFrontendSms(challenge, '000043', challenge.phone, 999), 'MISMATCH');
  assert.equal(verifyFrontendSms(challenge, '000042', '01011111111', 999), 'MISSING');
  assert.equal(verifyFrontendSms(null, '000042', challenge.phone, 999), 'MISSING');
});
test('내외국인에 맞는 13자리 식별번호를 요구하고 선택 변경 시 번호를 비운다', async () => {
  const v = await mount();
  try {
    await fillIdentity(v);
    assert.equal(v.shadow.querySelector('[name=identityNumber]').value, '950101-1******');
    assert.equal(v.shadow.querySelector('[aria-label="휴대폰 번호"]').value, '010-0000-0000');
    assert.equal(button(v, '가상 정보로 채우기'), undefined);
    assert.equal(button(v, '자동으로 넘어가기'), undefined);
    await input(v, '[name=identityNumber]', '950101');
    assert.equal(button(v, '인증번호 받기').disabled, true);
    await press(v.shadow.querySelectorAll('[name=nationality]')[1]);
    assert.equal(v.shadow.querySelector('[name=identityNumber]').value, '');
    assert.match(v.shadow.textContent, /외국인등록번호/);
    await input(v, '[name=identityNumber]', '95010151234567');
    assert.equal(v.shadow.querySelector('[name=identityNumber]').value, '950101-5******');
    assert.equal(button(v, '인증번호 받기').disabled, false);
  } finally { await v.close(); }
});
test('문자 알림의 번호만 통과하며 재요청하면 이전 번호는 무효이고 HTTP 가입 요청은 없다', async () => {
  const v = await mount();
  try {
    const oldCode = await prepare(v);
    assert.match(oldCode, /^\d{6}$/);
    assert.equal(v.shadow.querySelector('.demo-note'), null);
    await press(button(v, '재요청하기'));
    assert.equal(v.shadow.querySelector('.bank-signup-sms-notification'), null);
    await React.act(async () => { await new Promise(resolve => setTimeout(resolve, 2100)); });
    const newCode = v.shadow.querySelector('.bank-signup-message-code').textContent;
    assert.notEqual(newCode, oldCode);
    await input(v, '[aria-label=인증번호]', oldCode); await press(button(v, '인증하기'));
    assert.match(v.shadow.textContent, /인증번호가 일치하지/);
    await input(v, '[aria-label=인증번호]', newCode); await press(button(v, '인증하기'));
    assert.match(v.shadow.textContent, /서비스 이용을 위한/);
    assert.equal(v.shadow.querySelector('.bank-signup-sms-notification'), null);
    assert.equal(v.api.calls.some(c => c.method === 'POST'), false);
    assert.equal(v.api.unexpected.length, 0);
  } finally { await v.close(); }
});
