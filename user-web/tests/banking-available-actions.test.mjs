import assert from 'node:assert/strict';
import {after,test} from 'node:test';
import {installDom,viteServer} from './farm-login-support.mjs';
installDom();const vite=await viteServer();after(()=>vite.close());
const {installUnavailableBankingActions}=await vite.ssrLoadModule('/vendor/won-banking-web/src/unavailableBankingActions.ts');
test('active honey entry points never show unfinished tooltip and clear stale flags',()=>{
 const root=document.createElement('div');document.body.append(root);
 root.innerHTML='<div class="bank-group-carousel"><button data-banking-unavailable aria-disabled="true" title="준비 중인 기능입니다">꿀머니</button><button>증권</button></div><div class="bank-menu-featured"><button class="bank-menu-honey-link" data-banking-unavailable>꿀머니 혜택</button></div>';
 const stop=installUnavailableBankingActions(root);
 try{
  for(const honey of root.querySelectorAll('.bank-group-carousel button:first-child,.bank-menu-honey-link')){
   assert.equal(honey.hasAttribute('data-banking-unavailable'),false);
   assert.equal(honey.hasAttribute('aria-disabled'),false);
   honey.dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));
   assert.equal(root.querySelector('[role="tooltip"]')?.hidden??true,true);
  }
  root.querySelector('.bank-group-carousel button:last-child').dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));
  assert.equal(root.querySelector('[role="tooltip"]').hidden,false);
  root.querySelector('.bank-menu-honey-link').dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));
  assert.equal(root.querySelector('[role="tooltip"]').hidden,true);
 }finally{stop();root.remove();}
});

test('honey hover hints exclude live tabs and actions but include remaining buttons',()=>{
 const root=document.createElement('div');document.body.append(root);
 root.innerHTML='<section class="honey-screen"><nav class="honey-tabs"><button>꿀 Pick</button><button>보험</button><button disabled>카드</button></nav><main class="honey-scroll"><button class="honey-attention">다른 포인트 전환</button><button class="honey-tip">꿀머니, 이렇게도 쓸 수 있어요</button><button aria-label="WONDAY 보험 가입하기">Get 꿀</button><button aria-label="우리은행 급여 계좌 등록하기">Get 꿀</button><button id="deposit">내 계좌 입금</button><button id="game">Get 꿀</button><button id="guide">꿀머니 적립/사용안내</button></main></section>';
 const stop=installUnavailableBankingActions(root);
 try{
  for(const el of root.querySelectorAll('.honey-tabs button:not(:last-child),.honey-attention,.honey-tip,[aria-label]'))assert.equal(el.hasAttribute('data-banking-unavailable'),false);
  for(const el of root.querySelectorAll('.honey-tabs button:last-child,#deposit,#game,#guide')){
   assert.equal(el.hasAttribute('data-banking-unavailable'),true);
   el.dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));assert.equal(root.querySelector('[role="tooltip"]').hidden,false);
  }
  root.querySelector('.honey-attention').dispatchEvent(new window.MouseEvent('pointerover',{bubbles:true}));assert.equal(root.querySelector('[role="tooltip"]').hidden,true);
 }finally{stop();root.remove();}
});

test('account deposit click shows banner without opening its old modal',()=>{
 const root=document.createElement('div');document.body.append(root);root.innerHTML='<section class="honey-screen"><main class="honey-scroll"><button class="honey-deposit">내 계좌 입금</button></main></section>';
 let popupOpened=false;const button=root.querySelector('button');button.addEventListener('click',()=>{popupOpened=true});
 const stop=installUnavailableBankingActions(root);
 try{button.dispatchEvent(new window.MouseEvent('click',{bubbles:true,cancelable:true}));assert.equal(popupOpened,false);assert.equal(root.querySelector('[role="tooltip"]').hidden,false);assert.equal(root.querySelector('[role="tooltip"]').textContent,'준비 중인 기능입니다');}finally{stop();root.remove();}
});
