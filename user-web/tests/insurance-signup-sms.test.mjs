import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, viteServer, flush, setInput, click } from './farm-login-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { default: Sms } = await vite.ssrLoadModule('/src/shared/components/PhoneSmsVerification.tsx');
const settle = async () => React.act(async () => { await flush(5); });
const delay = ms => React.act(async () => { await new Promise(resolve => setTimeout(resolve, ms)); });
test('보험 인증은 1초 후 랜덤 코드 알림을 표시하고 오입력·재요청·전화번호 변경을 처리한다', async () => {
  const el = document.createElement('div'); document.body.append(el); const root = createRoot(el); const verified = [];
  await React.act(async () => root.render(React.createElement(Sms, { onVerified: v => verified.push(v) })));
  const press = async text => { const button = [...el.querySelectorAll('button')].find(b => b.textContent === text); assert.ok(button); await React.act(async () => click(button)); await settle(); };
  const type = async (selector, value) => { await React.act(async () => setInput(el.querySelector(selector), value)); await settle(); };
  try {
    await type('[name=memberPhone]', '01012345678'); await press('인증번호 요청');
    assert.equal(document.querySelector('.bank-signup-sms-notification'), null);
    assert.ok(!el.textContent.includes('123456'));
    await delay(1100);
    let notice = document.querySelector('.bank-signup-sms-notification'); assert.ok(notice); assert.match(notice.textContent, /WONDAY 보험 인증번호/);
    const code = notice.querySelector('.bank-signup-message-code').textContent; assert.match(code, /^\d{6}$/);
    await type('[autocomplete=one-time-code]', code === '000000' ? '111111' : '000000'); await press('인증 확인');
    assert.match(el.querySelector('[role=alert]').textContent, /일치하지/); assert.ok(!verified.includes(true));
    await press('인증번호 재요청'); await delay(1100);
    notice = document.querySelector('.bank-signup-sms-notification'); const second = notice.querySelector('.bank-signup-message-code').textContent; assert.notEqual(second, code);
    await type('[autocomplete=one-time-code]', code); await press('인증 확인'); assert.ok(!verified.includes(true));
    await type('[autocomplete=one-time-code]', second); await press('인증 확인'); assert.equal(el.querySelector('[name=smsVerified]').value, 'verified');
    await type('[name=memberPhone]', '01012345679'); assert.equal(el.querySelector('[name=smsVerified]').value, ''); assert.equal(verified.at(-1), false);
    assert.equal(document.querySelector('.bank-signup-sms-notification'), null);
  } finally { await React.act(async () => root.unmount()); el.remove(); }
});
