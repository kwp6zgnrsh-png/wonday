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
    assert.equal(shadow.querySelector('.honey-reference-pager>span').textContent,'1 / 2');
    assert.match(shadow.querySelector('.honey-reference-campaign-image').alt,/네이버페이/);
    await React.act(async()=>{click(shadow.querySelector('.honey-reference-controls [aria-label="다음 혜택"]'));await flush();});
    assert.equal(shadow.querySelector('.honey-reference-pager>span').textContent,'2 / 2');
    assert.match(shadow.querySelector('.honey-reference-campaign-image').alt,/국민연금/);

    assert.equal(shadow.querySelectorAll('.honey-earn-art').length,4);
    assert.equal(shadow.querySelectorAll('.honey-pick-product-image').length,2);
    assert.ok(shadow.querySelector('.honey-pick-travel-image'));
    assert.ok(shadow.querySelector('.honey-group-offer-image'));
    assert.ok(shadow.querySelector('.honey-pick-members-image'));
    const offerTabs=[...shadow.querySelectorAll('.honey-group-offer-tabs button')];
    await React.act(async()=>{click(offerTabs.find(b=>b.textContent==='카드'));await flush();});
    assert.match(shadow.querySelector('.honey-offer-copy').textContent,/공항라운지 & 여행카드 모음집/);
    await React.act(async()=>{click(offerTabs.find(b=>b.textContent==='우리포용금융'));await flush();});
    assert.equal(shadow.querySelector('.honey-offer-card>strong').textContent,'우리포용금융 36.5도');
    assert.match(shadow.querySelector('.honey-group-offer-image').src,/offer-inclusive/);

    assert.equal(shadow.querySelectorAll('.honey-quick-art').length,2);
    assert.ok([...shadow.querySelectorAll('.honey-earn-art')].every(img=>img.getAttribute('alt')===''));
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
    assert.equal(shadow.querySelector('.honey-reference-pager>span').textContent,'1 / 2');
    assert.match(shadow.querySelector('.honey-reference-campaign-image').alt,/한달만 유지해도 원금보장/);
    await React.act(async()=>{click(shadow.querySelector('.honey-reference-controls [aria-label="다음 혜택"]'));await flush();});
    assert.equal(shadow.querySelector('.honey-reference-pager>span').textContent,'2 / 2');
    assert.match(shadow.querySelector('.honey-reference-campaign-image').alt,/열심히 모은 국민연금/);
    const classification=shadow.querySelector('.honey-insurance-filters button');
    const favorite=shadow.querySelector('.honey-insurance-favorite');
    assert.equal(classification.hasAttribute('data-banking-unavailable'),false);
    assert.equal(favorite.hasAttribute('data-banking-unavailable'),false);
    await React.act(async()=>{favorite.dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));click(favorite);await flush();});
    assert.equal(favorite.getAttribute('aria-pressed'),'true');
    assert.equal(shadow.querySelector('[role="tooltip"]')?.hidden??true,true);
    assert.equal(shadow.querySelectorAll('.honey-insurance-product').length,2);
    assert.equal(shadow.querySelector('.honey-insurance-more').textContent,'더보기');
    await React.act(async()=>{click(shadow.querySelector('.honey-insurance-more'));await flush();});
    assert.equal(shadow.querySelectorAll('.honey-insurance-product').length,4);
    assert.equal(shadow.querySelector('.honey-insurance-more'),null);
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

test('automatic login shows WON splash then opens banking home', async () => {
  const originalObserver=globalThis.IntersectionObserver;
  globalThis.IntersectionObserver=class { observe(){} disconnect(){} };
  const host=document.createElement('div');document.body.append(host);const root=createRoot(host);
  try {
    await React.act(async()=>{root.render(React.createElement(BankingScreen,{global:false,initialHoney:false}));await flush(10);});
    const shadow=host.firstElementChild.shadowRoot;
    await React.act(async()=>{click(shadow.querySelector('.welcome-content .login-link'));await flush();});
    const splash=shadow.querySelector('.won-login-splash');
    assert.ok(splash);assert.ok(splash.querySelector('.won-splash-dot'));assert.ok(splash.querySelector('.won-splash-track'));
    assert.equal(shadow.querySelector('.global-face-scan'),null);
    await React.act(async()=>{await new Promise(resolve=>setTimeout(resolve,2500));await flush();});
    assert.equal(shadow.querySelector('.won-login-splash'),null);
    assert.ok(shadow.querySelector('.won-reference-home'));
    assert.equal(shadow.querySelectorAll('.bank-recommend-icon img').length,6);
    const unavailable=shadow.querySelector('.bank-salary');
    assert.equal(unavailable.hasAttribute('aria-disabled'),false);
    await React.act(async()=>{unavailable.dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));await flush();});
    assert.equal(shadow.querySelector('[role="tooltip"]').hidden,false);
    assert.equal(shadow.querySelector('[role="tooltip"]').textContent,'준비 중인 기능입니다');
    await React.act(async()=>{click(unavailable);await flush();});
    assert.ok(shadow.querySelector('.bank-panel-backdrop'));
    await React.act(async()=>{click(shadow.querySelector('.bank-panel-backdrop'));await flush();});
    await React.act(async()=>{click(shadow.querySelector('.bank-balance-history'));await flush();});
    assert.equal(shadow.querySelector('.transaction-history h1').textContent,'거래내역조회');
    assert.equal(shadow.querySelector('.transaction-manage').hasAttribute('aria-disabled'),false);
  } finally {await React.act(async()=>root.unmount());host.remove();globalThis.IntersectionObserver=originalObserver;}
});
