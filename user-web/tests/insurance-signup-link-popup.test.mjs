import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, viteServer, flush, click } from './farm-login-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { InsuranceSignup } = await vite.ssrLoadModule('/src/domains/insurance/components/InsuranceAuth.tsx');
const mismatch = '인증정보가 다릅니다. 도농인력중개플랫폼에 등록된 본인정보를 확인해 주세요.';
const settle = async () => React.act(async () => { await flush(8); });
test('인증정보 불일치 팝업은 휴대폰의 직접 자식이며 닫기·Escape로 가입창만 유지한다', async () => {
  const phone = document.createElement('div'); phone.className = 'phone'; document.body.append(phone);
  const box = document.createElement('div'); phone.append(box); const root = createRoot(box);
  const auth = { status: 'anonymous', operation: null, error: mismatch };
  try {
    await React.act(async () => root.render(React.createElement(InsuranceSignup, { auth, onSuccess() {} }))); await settle();
    const shade = phone.querySelector(':scope > .insurance-identity-mismatch-shade'); assert.ok(shade); assert.ok(!box.querySelector('.insurance-identity-mismatch-shade'));
    const dialog = shade.querySelector('[role=alertdialog]'); assert.match(dialog.textContent, /인증정보가 다릅니다/); assert.equal(document.activeElement, dialog);
    await React.act(async () => dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))); await settle();
    assert.equal(phone.querySelector('[role=alertdialog]'), null); assert.ok(box.querySelector('form')); assert.equal(document.activeElement, box.querySelector('[name=name]'));
  } finally { await React.act(async () => root.unmount()); phone.remove(); }
});
test('서버 연결 실패는 본인정보 불일치 팝업으로 표시하지 않는다', async () => {
  const phone = document.createElement('div'); phone.className = 'phone'; document.body.append(phone); const root = createRoot(phone);
  try {
    await React.act(async () => root.render(React.createElement(InsuranceSignup, { auth: { status: 'anonymous', operation: null, error: '도농 서버에 연결하지 못했어요.' }, onSuccess() {} }))); await settle();
    assert.equal(phone.querySelector('[role=alertdialog]'), null); assert.match(phone.querySelector('[role=alert]').textContent, /도농 서버/);
  } finally { await React.act(async () => root.unmount()); phone.remove(); }
});
