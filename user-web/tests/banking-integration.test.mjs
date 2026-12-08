import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, setInput, viteServer } from './farm-login-support.mjs';

import { installBankingFetch, BANK_CUSTOMER, BANK_ACCOUNT, BANK_CREDENTIALS } from './banking-api-support.mjs';

installDom();
window.matchMedia ??= () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer();
after(() => vite.close());
const { default: BankingScreen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');

test('banking mounts directly, preserves honey actions, and can reopen in global mode', async () => {
  const bank = installBankingFetch(); bank.setHoneyBalance(20000);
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
    assert.equal(shadow.querySelector('.honey-wallet-balance').textContent, '20,000 P');
    bank.setHoneyBalance(17000);
    await React.act(async () => { click(shadow.querySelector('.honey-wallet-refresh')); await flush(10); });
    assert.equal(shadow.querySelector('.honey-wallet-balance').textContent, '17,000 P');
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
    bank.setMember(null);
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

test('server session opens the banking home with backend data', async () => {
  installBankingFetch();
  const originalObserver=globalThis.IntersectionObserver;
  globalThis.IntersectionObserver=class { observe(){} disconnect(){} };
  const host=document.createElement('div');document.body.append(host);const root=createRoot(host);
  try {
    await React.act(async()=>{root.render(React.createElement(BankingScreen,{global:false,initialHoney:false}));await flush(10);});
    const shadow=host.firstElementChild.shadowRoot;
    assert.equal(shadow.querySelector('.bank-balance-history strong').textContent, BANK_ACCOUNT.balance.toLocaleString() + ' 원');
    assert.equal(shadow.querySelector('.global-face-scan'),null);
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

for (const language of ['English', '한국어']) {
  test(`global registration keeps SMS verification and loading separate in ${language}`, async () => {
    const bank = installBankingFetch({ authenticated: false });
    const host = document.createElement('div');
    document.body.append(host);
    const root = createRoot(host);
    const settle = () => React.act(async () => { await flush(10); });
    const press = async button => {
      assert.ok(button);
      await React.act(async () => { click(button); await flush(10); });
    };
    try {
      await React.act(async () => {
        root.render(React.createElement(BankingScreen, { global: true, initialHoney: false }));
        await flush(10);
      });
      const shadow = host.firstElementChild.shadowRoot;
      await press(shadow.querySelector('.global-footer .global-primary'));
      await press([...shadow.querySelectorAll('.global-languages button')].find(button => button.textContent.endsWith(language)));
      if (language === 'English') {
        assert.equal(shadow.querySelector('.global-welcome-subtitle br')?.previousSibling.textContent, 'Start a convenient financial');
        assert.equal(shadow.querySelector('.global-login span br')?.previousSibling.textContent, 'You are already a member');
      }
      await press(shadow.querySelector('.global-auto-preview button'));
      for (let step = 0; step < 5 && !shadow.querySelector('.global-demo-sms'); step++) {
        await React.act(async () => { await new Promise(resolve => setTimeout(resolve, 1100)); await flush(10); });
      }
      const sms = shadow.querySelector('.global-demo-sms');
      assert.ok(sms, 'auto-fill must stop at SMS verification in both languages');
      assert.equal(shadow.querySelector('.global-home'), null);
      const [request, verify] = sms.querySelectorAll('button');
      let scrolled = false;
      sms.scrollIntoView = options => { scrolled = options.block === 'end'; };
      await press(request);
      const input = sms.querySelector('input');
      assert.equal(input.hidden, false);
      assert.equal(verify.hidden, false);
      assert.equal(shadow.activeElement, input);
      assert.equal(scrolled, true);
      input.value = '000000';
      await press(verify);
      assert.equal(shadow.querySelector('.global-verification-loading'), null);
      bank.setMember(BANK_CUSTOMER);
      input.value = '123456';
      await press(verify);
      assert.ok(shadow.querySelector('.global-verification-loading .won-splash-symbol'));
      assert.equal(shadow.querySelector('.global-verification-spinner'), null);
      assert.equal(shadow.querySelector('.global-demo-sms'), null);
      assert.equal(shadow.querySelector('.global-checks'), null);
      assert.equal(shadow.querySelector('.global-footer'), null);
      await React.act(async () => { await new Promise(resolve => setTimeout(resolve, 2500)); await flush(10); });
      assert.ok(shadow.querySelector('.global-home'));
      assert.equal(shadow.querySelector('.global-verification-loading'), null);
      await press(shadow.querySelector('.global-bottom-menu-invite'));
      await press(shadow.querySelector('.global-job-info-link'));
      assert.equal(shadow.querySelector('.won-job-example-note'), null);
      assert.match(shadow.querySelector('.won-job-listing').getAttribute('aria-label'), language === 'English' ? /Open platform/ : /플랫폼으로 이동/);
      await press(shadow.querySelector('.won-job-header button'));
      await press(shadow.querySelector('.global-menu-header button[aria-label="' + (language === 'English' ? 'Home' : '홈') + '"]'));
      await press(shadow.querySelector('.global-inquiry-link'));
      assert.equal(shadow.querySelector('.transaction-history h1').textContent, language === 'English' ? 'Transactions' : '거래내역조회');
      await settle();
    } finally {
      await React.act(async () => root.unmount());
      host.remove();
    }
  });
}

test('global ID login opens the home and preserves regional job filters', async () => {
  installBankingFetch({ authenticated: false });
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  let farmOpened = 0;
  const press = async button => React.act(async () => { click(button); await flush(10); });
  try {
    await React.act(async () => {
      root.render(React.createElement(BankingScreen, { global: true, initialHoney: false, onOpenFarm: () => farmOpened++ }));
      await flush(10);
    });
    const shadow = host.firstElementChild.shadowRoot;
    await press(shadow.querySelector('.global-footer .global-primary'));
    await press([...shadow.querySelectorAll('.global-languages button')].find(button => button.textContent.endsWith('English')));
    await press(shadow.querySelector('.global-login button'));
    await press(shadow.querySelector('.bank-login-other'));
    await press([...shadow.querySelectorAll('.bank-login-method')].at(-1));
    await React.act(async () => {
      setInput(shadow.querySelector('[name=loginId]'), BANK_CREDENTIALS.loginId);
      setInput(shadow.querySelector('[name=password]'), BANK_CREDENTIALS.password);
      await flush();
    });
    await React.act(async () => {
      shadow.querySelector('.bank-login-form').dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true }));
      await flush(15);
    });
    assert.ok(shadow.querySelector('.global-home'));
    assert.equal(shadow.querySelector('.global-registration'), null);
    assert.equal(shadow.querySelector('.global-face-scan'), null);
    assert.equal(shadow.querySelector('.won-login-splash'), null);
    assert.ok(shadow.querySelector('.global-home'));
    assert.equal(shadow.querySelector('.global-home').style.display, '');
    await press(shadow.querySelector('.global-bottom-menu-invite'));
    await press(shadow.querySelector('.global-job-info-link'));
    const chooseRegion = async (label, value) => {
      const select = shadow.querySelector(`[aria-label="${label}"]`);
      await React.act(async () => {
        select.value = value;
        select.dispatchEvent(new window.Event('change', { bubbles: true }));
        await flush(10);
      });
    };
    const provinceLabel = 'Select province / city';
    const districtLabel = 'Select city / district';
    const results = () => [...shadow.querySelectorAll('.won-job-listing h2')].map(node => node.textContent);
    await press(shadow.querySelector('.won-job-region summary'));
    const provinceNames = [...shadow.querySelector(`[aria-label="${provinceLabel}"]`).options].map(option => option.textContent);
    for (const name of ['서울특별시', '부산광역시', '세종특별자치시', '제주특별자치도', '전남광주통합특별시']) {
      assert.ok(provinceNames.includes(name), `project region catalog includes ${name}`);
    }
    assert.equal(shadow.querySelector(`[aria-label="${districtLabel}"]`).disabled, true);
    await chooseRegion(provinceLabel, '11');
    assert.equal(shadow.querySelector(`[aria-label="${districtLabel}"]`).disabled, false);
    assert.ok(shadow.querySelector(`[aria-label="${districtLabel}"]`).options.length > 25);
    await chooseRegion(districtLabel, '11560');
    assert.equal(results().length, 2);
    assert.equal(shadow.querySelector('.won-job-region').open, false);
    assert.equal(shadow.activeElement, shadow.querySelector('.won-job-region summary'));
    await press(shadow.querySelector('[data-provider="wanted"]'));
    assert.equal(shadow.querySelector(`[aria-label="${districtLabel}"]`).value, '11560');
    await press(shadow.querySelector('.won-job-region summary'));
    await chooseRegion(provinceLabel, '41');
    assert.equal(shadow.querySelector(`[aria-label="${districtLabel}"]`).value, '');
    assert.equal(results().length, 0);
    await press(shadow.querySelector('[data-provider="all"]'));
    await chooseRegion(districtLabel, '41210');
    assert.deepEqual(results(), ['Cook (entry-level or experienced)']);
    await press(shadow.querySelector('.won-job-region summary'));
    await chooseRegion(provinceLabel, '44');
    await chooseRegion(districtLabel, '44130');
    assert.equal(results().length, 1, 'city selection includes its constituent districts');
    await press(shadow.querySelector('.won-job-region summary'));
    await chooseRegion(provinceLabel, '43');
    await chooseRegion(districtLabel, '43150');
    assert.equal(results().length, 1, 'multi-region listings match each listed province');
    await press(shadow.querySelector('.won-job-region summary'));
    await chooseRegion(provinceLabel, '');
    assert.equal(results().length, 8);
    await press(shadow.querySelector('.won-job-region summary'));
    await press(shadow.querySelector('[data-provider="incruit"]'));
    assert.equal(shadow.querySelector('.won-job-filters').dataset.filterCount, '4');
    const education = shadow.querySelector('.won-job-filter summary[aria-label="Education"]');
    await press(education);
    const educationPicker = education.closest('details');
    assert.equal(educationPicker.open, true);
    assert.ok(educationPicker.querySelectorAll('.won-job-filter-options button').length >= 8);
    await press([...educationPicker.querySelectorAll('button')].find(button => button.textContent === 'No requirement'));
    assert.equal(educationPicker.open, false);
    assert.equal(results().length, 1);
    assert.match(shadow.querySelector('.won-job-listing').href, /incruit/);
    await press(shadow.querySelector('.won-job-region summary'));
    await press(shadow.querySelector('[data-provider="saramin"]'));
    assert.equal(shadow.querySelector('.won-job-region').open, false);
    const rolePicker = shadow.querySelector('.won-job-filter summary[aria-label="Role"]').closest('details');
    await press(rolePicker.querySelector('summary'));
    assert.ok(rolePicker.querySelectorAll('button').length >= 16);
    await press(shadow.querySelector('[data-provider="agriwork"]'));
    assert.equal(shadow.querySelectorAll('.won-job-filters details[open]').length, 0);
    const farmButton = shadow.querySelector('.won-job-source-links button');
    assert.ok(farmButton);
    assert.equal(shadow.querySelector('.won-job-source-links a[href*="agriwork.kr"]'), null);
    await press(farmButton);
    assert.equal(farmOpened, 1, 'Agriwork opens the internal farm app');
  } finally {
    await React.act(async () => root.unmount());
    host.remove();
  }
});
