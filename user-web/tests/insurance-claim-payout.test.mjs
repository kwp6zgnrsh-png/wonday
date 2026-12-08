import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {installDom,installFetch,installTimers,json,empty,flush,click,viteServer} from './farm-login-support.mjs';
installDom();
const React=await import('react');const {createRoot}=await import('react-dom/client');
const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const api=await vite.ssrLoadModule('/src/domains/insurance/api/insuranceClaimApi.ts');
const {default:Panel}=await vite.ssrLoadModule('/src/domains/insurance/components/InsuranceClaimPayout.tsx');
const {default:Detail}=await vite.ssrLoadModule('/src/domains/insurance/components/InsuranceClaimDetail.tsx');
const {CLAIM_DETAIL}=await import('./insurance-claim-fixtures.mjs');
const path='/api/insurance/claims/501/payout';
const paid={payoutId:10,claimCaseId:501,amount:28460,currency:'KRW',status:'PAID',requestedAt:'2026-12-06T18:00:00+09:00',paidAt:'2026-12-06T18:01:00+09:00',transactionRef:'hidden-bank-ref'};
let fx,timers,root,container,checks;
beforeEach(()=>{
 fx=installFetch();const base=installTimers();const set=globalThis.setTimeout,clear=globalThis.clearTimeout;
 const polls=new Map();let id=0;
 globalThis.setTimeout=(fn,ms,...args)=>{if(ms!==10000)return set(fn,ms,...args);const key='poll-'+id++;polls.set(key,()=>fn(...args));return key;};
 globalThis.clearTimeout=key=>{if(!polls.delete(key))clear(key);};
 timers={timers:polls,fire:ms=>{if(ms!==10000)return base.fire(ms);for(const [key,fn] of [...polls]){polls.delete(key);fn();}},restore:()=>base.restore()};
 container=document.createElement('div');document.body.append(container);root=createRoot(container);checks=0;
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();timers.restore();});
const settle=()=>act(async()=>flush());
async function mount(Component=Panel,props={}){await act(async()=>root.render(h(Component,{claimId:501,onSessionCheck:()=>checks++,onRefreshList:()=>{},...props})));await settle();}
test('지급 조회는 본인 세션 GET이며 은행 거래참조값을 보관하지 않는다',async()=>{
 fx.on('GET',path,json(200,paid));const value=await api.getInsuranceClaimPayout(501);
 assert.equal(value.amount,28460);assert.equal(value.transactionRef,undefined);
 assert.equal(fx.calls[0].method,'GET');assert.equal(fx.calls[0].init.credentials,'same-origin');assert.equal(fx.calls[0].init.cache,'no-store');
});
test('404는 지급 정보 없음이고 다른 접수 및 잘못된 완료 응답은 거절한다',async()=>{
 fx.on('GET',path,empty(404));assert.equal(await api.getInsuranceClaimPayout(501),null);
 for(const change of [{claimCaseId:999},{status:'PAID',paidAt:null},{status:'CONFIRMING'},{currency:'USD'},{amount:0},{paidAt:'2026-12-06T17:00:00+09:00'},{status:'OTHER'}]){
  fx.on('GET',path,json(200,{...paid,...change}));await assert.rejects(api.getInsuranceClaimPayout(501));
 }
});
test('지급 완료 금액과 한국 시각을 표시하고 자동 조회를 종료한다',async()=>{
 fx.on('GET',path,json(200,paid));await mount();assert.match(container.textContent,/28,460원/);assert.match(container.textContent,/지급 완료 시각/);
 assert.ok(!container.textContent.includes('hidden-bank-ref'));assert.ok(!container.textContent.includes('위험지수'));
 assert.equal(timers.timers.size,0);
});
test('확인 중에는 완료 시각을 표시하지 않고 GET으로 지급 완료까지 확인한다',async()=>{
 fx.on('GET',path,json(200,{...paid,status:'CONFIRMING',paidAt:null}));await mount();assert.match(container.textContent,/지급 결과 확인 중/);assert.ok(!container.textContent.includes('지급 완료 시각'));
 fx.on('GET',path,json(200,paid));await act(async()=>timers.fire(10000));await settle();
 assert.match(container.textContent,/지급 완료 시각/);assert.equal(timers.timers.size,0);assert.ok(fx.calls.every(c=>c.method==='GET'));
});
test('없는 지급을 0원이나 완료로 표시하지 않으며 수동 재조회로 복구한다',async()=>{
 fx.on('GET',path,empty(404));await mount();assert.match(container.textContent,/등록된 지급 정보를 찾지 못했어요/);assert.ok(!container.textContent.includes('0원'));assert.equal(timers.timers.size,0);
 fx.on('GET',path,json(200,paid));await act(async()=>click(container.querySelector('button')));await settle();assert.match(container.textContent,/28,460원/);
});
test('세션 만료는 로그인 확인을 요청하고 자동 재시도하지 않는다',async()=>{
 fx.on('GET',path,empty(401));await mount();assert.equal(checks,1);assert.ok(container.querySelector('[role=alert]'));assert.equal(timers.timers.size,0);
});
test('심사 대기와 반려 사유 화면에서는 지급 API를 호출하지 않는다',async()=>{
 fx.on('GET','/api/insurance/claims/501',json(200,CLAIM_DETAIL));await mount(Detail);assert.ok(!fx.calls.some(c=>c.url===path));assert.ok(!container.textContent.includes('위험지수'));
});
test('승인 상세는 지급 내역을 연결한다',async()=>{
 fx.on('GET','/api/insurance/claims/501',json(200,{...CLAIM_DETAIL,claim:{...CLAIM_DETAIL.claim,status:'APPROVED'}}));fx.on('GET',path,json(200,paid));await mount(Detail);
 assert.match(container.textContent,/28,460원/);assert.ok(container.querySelector('[aria-label="보험금 지급 내역"]'));
});
test('다른 접수로 이동할 때 이전 응답과 예약 조회를 폐기한다',async()=>{
 fx.on('GET',path,json(200,{...paid,status:'READY',paidAt:null}));await mount();fx.on('GET','/api/insurance/claims/502/payout',empty(404));
 await mount(Panel,{claimId:502});assert.ok(!container.textContent.includes('28,460원'));assert.equal(timers.timers.size,0);
});
test('지급이 오래 확인 중이면 자동 조회를 멈추고 수동 재조회를 제공한다',async()=>{
 fx.always('GET',path,()=>json(200,{...paid,status:'CONFIRMING',paidAt:null}));await mount();
 for(let i=0;i<12;i++){await act(async()=>timers.fire(10000));await settle();}
 assert.match(container.textContent,/자동 확인을 잠시 멈췄어요/);assert.equal(timers.timers.size,0);assert.equal(fx.calls.length,13);
});
