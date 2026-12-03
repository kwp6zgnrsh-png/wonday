import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { byText, click, empty, flush, installDom, installFetch, json, viteServer, WORKER } from './farm-login-support.mjs';

installDom();
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { ConsentDocument } = await vite.ssrLoadModule('/src/domains/insurance/components/PlatformPrivacyConsent.tsx');
const { default: App } = await vite.ssrLoadModule('/src/app/App.tsx');

test('약관의 미동의 항목으로 포커스가 이동하고 동의 후 완료한다', async () => {
 const host=document.createElement('main'); document.body.append(host);const root=createRoot(host);let agreed=false;
 try{
  await React.act(async()=>root.render(React.createElement(ConsentDocument,{host,onClose(){},onAgree(){agreed=true;},document:{title:'확정 테스트',version:'v1',text:'확정 본문'}})));
  const field=host.querySelector('.consent-choice-box');field.scrollIntoView=()=>{};
  await React.act(async()=>click(host.querySelector('footer button')));
  assert.equal(document.activeElement,field.querySelector('input'));assert.equal(agreed,false);
  await React.act(async()=>click(field.querySelector('input')));
  await React.act(async()=>click(host.querySelector('footer button')));assert.equal(agreed,true);
 }finally{await React.act(async()=>root.unmount());host.remove();}
});

test('MY에서 가입 당시 저장한 이전 버전과 선택값을 조회한다', async () => {
 localStorage.clear();sessionStorage.clear();const fx=installFetch();
 fx.always('GET','/api/farm/auth/me',empty(401)).always('GET','/api/insurance/auth/me',json(200,WORKER));
 for(const url of ['/api/insurance/products','/api/insurance/contracts','/api/insurance/claims'])fx.always('GET',url,json(200,[]));
 fx.on('GET','/api/insurance/member/consent-draft',json(200,{version:'farm-platform-v3-draft',enabled:true,items:{'1-0':true,'5-0':false,'5-1':true}}));
 const container=document.createElement('div');document.body.append(container);const root=createRoot(container);
 const press=async(selector,text)=>{await React.act(async()=>{click(byText(container,selector,text));await flush(15);});};
 try{
  await React.act(async()=>{root.render(React.createElement(App));await flush(15);});
  await press('.studio-links button','WON데이 보험');await press('.bottom-nav button','MY');
  await press('button','가입 때 확인한 동의서 초안 선택');
  assert.match(container.textContent,/farm-platform-v3-draft/);
  assert.match(container.textContent,/E-1\. 급여계좌 혜택 확인 \(선택\): 체크하지 않음/);
  assert.match(container.textContent,/E-2\. 급여계좌 정보 제공 \(선택\): 체크함/);
  assert.ok(!container.textContent.includes('farm-platform-v4-draft'));
 }finally{await React.act(async()=>root.unmount());container.remove();}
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
    await press('.insurance-my-menu button', '보험료 납입');
    await press('.bottom-nav button', '상품');
    await press('.insurance-header-back', '뒤로');
    assert.ok(byText(container, 'h2', '보험료 납입'));
    await press('.insurance-header-back', '뒤로');
    assert.ok(container.querySelector('.insurance-settings'));
  } finally { await React.act(async () => root.unmount()); container.remove(); }
});
