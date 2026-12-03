import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer } from './farm-login-support.mjs';
installDom();
const React=await import('react');
const {createRoot}=await import('react-dom/client');
const vite=await viteServer();after(()=>vite.close());
const {default:History}=await vite.ssrLoadModule('/vendor/won-banking-web/src/TransferHistory.tsx');
test('transaction balances, totals, detail and withdrawal filter work',async()=>{
 const host=document.createElement('div');document.body.append(host);const root=createRoot(host);
 const press=async(el)=>React.act(async()=>{click(el);await flush();});
 try{
 await React.act(async()=>{root.render(React.createElement(History,{onClose(){}}));await flush();});
 assert.equal(host.querySelector('h1').textContent,'거래내역조회');
 assert.equal(host.querySelectorAll('.transaction-list>button').length,3);
 await press(host.querySelector('[role="switch"]'));assert.equal(host.querySelector('.transaction-list p'),null);
 await press(host.querySelector('.transaction-totals'));assert.match(host.querySelector('.transaction-total-detail').textContent,/350,000원/);
 await press(host.querySelector('.transaction-list>button'));assert.equal(host.querySelector('h1').textContent,'이체 상세 내역');
 await press(host.querySelector('header>button'));
 await press(host.querySelector('.transaction-toolbar button:last-child'));
 const byText=(selector,text)=>[...host.querySelectorAll(selector)].find(e=>e.textContent===text);
 await press(byText('.condition-options button','출금'));
 assert.equal(host.querySelectorAll('.transaction-list>button').length,3);
 await press(byText('.condition-sheet footer button','적용하기'));
 assert.ok(host.querySelector('.transaction-empty'));
 await press(host.querySelector('.transaction-toolbar button:last-child'));
 await press(byText('.condition-sheet footer button','초기화'));
 await press(host.querySelector('.condition-expand'));
 assert.ok(host.querySelector('[aria-label="최소금액"]'));
 await press(byText('.condition-options button','과거순'));
 await press(byText('.condition-sheet footer button','적용하기'));
 assert.match(host.querySelector('.transaction-list>button small').textContent,/23/);
 await press(host.querySelector('.transaction-search'));
 assert.equal(host.querySelector('.search-page-heading h2').textContent,'거래내역 검색');
 const input=host.querySelector('.transaction-search-page input');
 await React.act(async()=>{Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set.call(input,'딸기');input.dispatchEvent(new window.Event('input',{bubbles:true}));await flush();});
 await React.act(async()=>{host.querySelector('.transaction-search-page form').dispatchEvent(new window.Event('submit',{bubbles:true,cancelable:true}));await flush();});
 assert.equal(host.querySelectorAll('.transaction-list>button').length,1);
 await press(host.querySelector('.transaction-search'));
 assert.match(host.querySelector('.transaction-recent').textContent,/딸기/);
 await press(host.querySelector('.transaction-recent button+button'));
 assert.equal(host.querySelector('.transaction-recent').textContent,'');
 }finally{await React.act(async()=>root.unmount());host.remove();}
});

test('ledger balances agree with current summary and remain tied to transaction ids',async()=>{
 const {entries,currentBalance}=await vite.ssrLoadModule('/vendor/won-banking-web/src/transferLedger.ts');
 assert.equal(currentBalance,351899);assert.equal(entries[0].balance,currentBalance);
 assert.deepEqual([...entries].reverse().map(e=>e.balance),[121899,231899,351899]);
 const host=document.createElement('div');document.body.append(host);const root=createRoot(host);
 try{await React.act(async()=>{root.render(React.createElement(History,{onClose(){}}));await flush();});
 assert.match(host.querySelector('.transaction-balance').textContent,/351,899/);
 const rows=[...host.querySelectorAll('.transaction-list>button')];assert.match(rows[0].querySelector('p').textContent,/351,899/);assert.match(rows[2].querySelector('p').textContent,/121,899/);
 }finally{await React.act(async()=>root.unmount());host.remove();}
});
