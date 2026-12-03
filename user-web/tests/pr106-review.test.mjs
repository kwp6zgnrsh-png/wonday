import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { byText, click, empty, flush, installDom, installFetch, json, viteServer, WORKER } from './farm-login-support.mjs';

installDom();
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { ConsentDocument } = await vite.ssrLoadModule('/src/domains/insurance/components/PlatformPrivacyConsent.tsx');
const { default: App } = await vite.ssrLoadModule('/src/app/App.tsx');

test('미완독 안내는 양방향 Tab을 가두고 Escape와 계속 읽기로 본문 포커스를 복원한다', async () => {
  const host = document.createElement('main'); host.className = 'phone'; document.body.append(host);
  const mount = document.createElement('div'); host.append(mount); const root = createRoot(mount);
  const press = async element => { await React.act(async () => { click(element); await flush(); }); };
  try {
    await React.act(async () => root.render(React.createElement(ConsentDocument, { host, onClose() {}, onAgree() {}, document: { title: '확정 테스트', version: 'v1', text: '확정 본문' } })));
    await press(host.querySelector('[aria-label="동의서 닫기"]'));
    const warning = host.querySelector('[role="alertdialog"]'); const buttons = warning.querySelectorAll('button');
    assert.equal(document.activeElement, buttons[0]);
    buttons[1].focus();
    const forward = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }); buttons[1].dispatchEvent(forward);
    assert.equal(forward.defaultPrevented, true); assert.equal(document.activeElement, buttons[0]);
    buttons[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, bubbles: true, cancelable: true }));
    assert.equal(document.activeElement, buttons[1]);
    await React.act(async () => { buttons[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })); await flush(); });
    assert.equal(host.querySelector('[role="alertdialog"]'), null);
    assert.equal(document.activeElement, host.querySelector('.consent-document-scroll'));
    await press(host.querySelector('[aria-label="동의서 닫기"]'));
    await press(byText(host, 'button', '계속 읽기'));
    assert.equal(document.activeElement, host.querySelector('.consent-document-scroll'));
  } finally { await React.act(async () => root.unmount()); host.remove(); }
});

test('MY에서 납입 후 하단 상품으로 이동하면 뒤로가기는 납입, MY 순서로 복귀한다', async () => {
  localStorage.clear(); sessionStorage.clear();
  const fx = installFetch();
  fx.always('GET', '/api/farm/auth/me', empty(401)).always('GET', '/api/insurance/auth/me', json(200, WORKER));
  for (const url of ['/api/insurance/products', '/api/insurance/contracts', '/api/insurance/claims']) fx.always('GET', url, json(200, []));
  const container = document.createElement('div'); document.body.append(container); const root = createRoot(container);
  const press = async (selector, text) => { const button = byText(container, selector, text); assert.ok(button, text); await React.act(async () => { click(button); await flush(15); }); };
  try {
    await React.act(async () => { root.render(React.createElement(App)); await flush(15); });
    await press('.studio-links button', 'WON데이 보험'); await press('.bottom-nav button', 'MY');
    await press('.insurance-my-action-card button', '보험료 납입하기');
    await press('.bottom-nav button', '상품');
    await press('.insurance-header-back', '뒤로');
    assert.ok(byText(container, 'h2', '보험료 납입'));
    await press('.insurance-header-back', '뒤로');
    assert.ok(container.querySelector('.insurance-settings'));
  } finally { await React.act(async () => root.unmount()); container.remove(); }
});
