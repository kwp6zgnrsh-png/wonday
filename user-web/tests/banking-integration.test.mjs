import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer } from './farm-login-support.mjs';

installDom();
window.matchMedia ??= () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer();
after(() => vite.close());
const { default: BankingScreen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');

test('banking mounts directly, preserves honey actions, and can reopen in global mode', async () => {
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const originalUrl = window.location.href;
  let paid = 0;
  let salary = 0;
  let insurance = 0;
  try {
    await React.act(async () => { root.render(React.createElement(BankingScreen, { global: false, initialHoney: true, onPayPremium: () => paid++, onRegisterSalaryAccount: () => salary++, onInsurance: () => insurance++ })); await flush(10); });
    const shadow = container.firstElementChild.shadowRoot;
    assert.ok(shadow.querySelector('.honey-screen'));
    assert.equal(container.querySelector('iframe'), null);
    await React.act(async () => {
      click(shadow.querySelector('[aria-label="WONDAY 보험 가입하기"]'));
      click(shadow.querySelector('[aria-label="우리은행 급여 계좌 등록하기"]'));
      await flush();
    });
    assert.equal(insurance, 1);
    assert.equal(salary, 1);
    const insuranceTab = [...shadow.querySelectorAll('button')].find(button => button.textContent === '보험');
    await React.act(async () => { click(insuranceTab); await flush(); });
    const pay = [...shadow.querySelectorAll('button')].find(button => button.textContent.includes('꿀머니로 납부하기'));
    assert.ok(pay);
    await React.act(async () => { click(pay); await flush(); });
    assert.equal(paid, 1);
    assert.equal(window.location.href, originalUrl);
    await React.act(async () => { root.render(React.createElement(BankingScreen, { global: true, initialHoney: false })); await flush(10); });
    assert.ok(shadow.querySelector('.global-registration'));
    assert.equal(shadow.querySelector('.honey-screen'), null);
    await React.act(async () => { root.render(React.createElement(BankingScreen, { global: false, initialHoney: false })); await flush(10); });
    assert.ok(shadow.querySelector('.device'));
    assert.equal(shadow.querySelector('.global-registration'), null);
    assert.equal(window.location.href, originalUrl);
  } finally {
    await React.act(async () => { root.unmount(); await flush(); });
    container.remove();
  }
});
