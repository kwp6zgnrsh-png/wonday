import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {byText,click,deferred,flush,installDom,installFetch,json,empty,viteServer} from './support.mjs';
import {ADMIN,CLAIM,DETAIL,HISTORY,page} from './fixtures.mjs';
import {batch,BATCH_DATE as DATE} from './weather-batch-fixtures.mjs';
import {cancellationResult} from './cancellation-batch-fixtures.mjs';
import {dashboardFixture} from './dashboard-fixtures.mjs';
installDom();const React=await import('react'),{createRoot}=await import('react-dom/client');
const {act,createElement:h}=React,vite=await viteServer();after(()=>vite.close());const {default:App}=await vite.ssrLoadModule('/src/App.tsx');
const W='/api/insurance/admin/weather/batches',I='/api/insurance/admin/claims/intake-batches';
const fresh={...CLAIM,id:202,assignmentId:8002,memberName:'신규 근로자'};
const detail={...DETAIL,claim:fresh,work:{...DETAIL.work,assignmentId:8002,agreedWorkDate:DATE,agreedStartAt:DATE+'T08:00:00+09:00',agreedEndAt:DATE+'T17:00:00+09:00'},weatherStation:{...DETAIL.weatherStation,claimCaseId:202}};
let fx,root,container,polls,originalSet,originalClear;
const $=s=>document.querySelector(s),settle=()=>act(async()=>{await flush();});
async function press(selector,text){const b=text?byText(document,selector,text):$(selector);assert.ok(b,text??selector);await act(async()=>click(b));await settle();}
async function nav(label){await press('.sidebar nav button',label);}
async function mount(){container=document.createElement('div');document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
const result=(ids=[202])=>({...cancellationResult(DATE,ids.length),newClaimIds:ids});
beforeEach(()=>{history.replaceState(null,'','/#dashboard');fx=installFetch();polls=new Map();let n=0;originalSet=globalThis.setTimeout;originalClear=globalThis.clearTimeout;globalThis.setTimeout=(f,ms,...a)=>{if(ms!==1500)return originalSet(f,ms,...a);const id='poll-'+ ++n;polls.set(id,f);return id;};globalThis.clearTimeout=id=>{if(!polls.delete(id))originalClear(id);};
 fx.always('GET','/api/insurance/auth/me',()=>json(200,ADMIN)).always('GET','/api/insurance/auth/csrf',()=>json(200,{headerName:'X-CSRF-TOKEN',token:'csrf'}))
 .always('GET',W+'?date='+DATE,()=>json(200,batch())).always('GET','/api/insurance/admin/dashboard?days=7',()=>json(200,dashboardFixture()))
 .always('GET','/api/insurance/admin/claims?limit=20',()=>json(200,page([CLAIM]))).always('GET','/api/insurance/admin/claims/101',()=>json(200,DETAIL)).always('GET','/api/insurance/admin/claims/101/history?limit=20',()=>json(200,page([HISTORY])))
 .always('GET','/api/insurance/admin/claims/202',()=>json(200,detail)).always('GET','/api/insurance/admin/claims/202/history?limit=20',()=>json(200,page([HISTORY])));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}globalThis.setTimeout=originalSet;globalThis.clearTimeout=originalClear;});
test('통합 버튼은 두 요청을 보내고 실제 생성 ID의 접수만 NEW로 표시',async()=>{fx.on('POST',W,json(202,batch(DATE,0,0,true))).on('POST',I,json(200,result()));await mount();assert.equal(fx.calls.filter(c=>c.method==='POST').length,0);await press('#collect-selected-day');assert.equal(fx.calls.filter(c=>c.method==='POST'&&[W,I].includes(c.url)).length,2);assert.match($('.live-recent-claims').textContent,/신규 근로자/);assert.equal($('.new-claim-badge').textContent,'NEW');assert.ok(!$('.live-recent-claims').textContent.includes('테스트 근로자'));assert.match($('.combined-task-status').textContent,/새 접수 1건/);});
test('기상 등록503이어도 취소 수집과 새 접수 표시가 진행됨',async()=>{fx.on('POST',W,empty(503)).on('POST',I,json(200,result()));await mount();await press('#collect-selected-day');assert.match($('.live-recent-claims').textContent,/신규 근로자/);assert.ok($('.weather-batch-error'));assert.match($('[data-task="intake"]').textContent,/새 접수 1건/);});
test('기상 상태GET 실패에서도 취소 수집을 실행하고 모르는 수집률을0으로 바꾸지 않음',async()=>{fx.on('GET',W+'?date='+DATE,empty(503)).on('POST',I,json(200,result()));await mount();await press('#collect-selected-day');assert.equal($('.overview-number b').textContent,'—');assert.match($('.live-recent-claims').textContent,/신규 근로자/);assert.equal(fx.calls.filter(c=>c.url===W&&c.method==='POST').length,0);});
test('진행 중 새로고침과 메뉴 이동에도 같은POST·응답을 유지하고 날짜를 잠금',async()=>{const late=deferred();fx.on('POST',W,json(202,batch(DATE,0,0,true))).on('POST',I,late.promise);await mount();await press('#collect-selected-day');assert.equal($('#collect-selected-day').disabled,true);await press('#collect-selected-day');await press('button','대시보드 새로고침');await nav('보상 심사');assert.equal(fx.calls.find(c=>c.url===I&&c.method==='POST').signal.aborted,false);assert.match($('.claims-intake-feedback').textContent,/확인/);late.resolve(json(200,result()));await settle();assert.match($('.review-selection-list').textContent,/신규 근로자/);await nav('대시보드');assert.match($('.live-recent-claims').textContent,/신규 근로자/);assert.equal(fx.calls.filter(c=>c.url===I&&c.method==='POST').length,1);});
test('신규0이면 기존 고객을 새 접수로 표시하지 않고 전체 목록으로 복귀',async()=>{fx.on('POST',W,json(202,batch(DATE,46,0,true))).on('POST',I,json(200,result([])));await mount();await press('#collect-selected-day');assert.equal(document.querySelectorAll('.dashboard-customer').length,0);assert.match($('.combined-intake-result').textContent,/새로 생성된 보상 접수가 없어요/);await press('button','전체 접수 보기');assert.match($('.live-recent-claims').textContent,/테스트 근로자/);});
test('수집 중복 클릭을 막고 완료 상태를 실제GET으로 갱신',async()=>{fx.on('POST',W,json(202,batch(DATE,0,0,true))).on('POST',I,json(200,result()));await mount();await press('#collect-selected-day');for(const count of [23,46]){fx.on('GET',W+'?date='+DATE,json(200,batch(DATE,count,0,true)));const [id,fn]=polls.entries().next().value;polls.delete(id);await act(async()=>fn());await settle();assert.equal($('.overview-number b').textContent,String(Math.round(count/46*100)));}assert.equal($('#collect-selected-day').disabled,false);assert.equal(polls.size,0);});
test('신규 접수 상세를 열고 보상 심사로 이동해도 같은 접수를 표시',async()=>{fx.on('POST',W,json(202,batch(DATE,46,0,true))).on('POST',I,json(200,result()));await mount();await press('#collect-selected-day');await press('.dashboard-customer','신규 근로자');await press('.dashboard-detail button','접수 #202');assert.equal(location.hash,'#claims/202');assert.match($('.review-selected-content').textContent,/신규 근로자/);});
test('접수 응답 유실을 신규0으로 표시하지 않고 결과 미확인으로 안내',async()=>{fx.on('POST',W,json(202,batch(DATE,46,0,true))).on('POST',I,new Error('lost'));await mount();await press('#collect-selected-day');assert.match($('.live-recent-claims [role=alert]').textContent,/이미 접수됐을 수/);assert.ok(!$('.combined-task-status').textContent.includes('새 접수 0건'));});

test('다른 화면에서 권한 확인이 거부되면 공유 신규 접수 결과와 실행 컨트롤을 지움',async()=>{
 fx.on('POST',W,json(202,batch(DATE,46,0,true))).on('POST',I,json(200,result()));await mount();await press('#collect-selected-day');assert.match($('.live-recent-claims').textContent,/신규 근로자/);
 fx.on('GET','/api/insurance/auth/me',empty(403));await nav('보상 심사');assert.ok($('.admin-access-error'));assert.equal($('.claims-intake-feedback'),null);assert.equal($('.claims-intake-controls'),null);assert.ok(!container.textContent.includes('신규 근로자'));
});
test('전체 재수집 응답 유실 뒤 상태 확인 전에는 재등록하지 않고 확인 후 동일 키로 복구',async()=>{
 fx.on('GET',W+'?date='+DATE,json(200,batch(DATE,46,0,true)));await mount();await nav('기상자료 관리');
 fx.on('POST',W,new Error('response lost'));await press('button','전체 자료 다시 수집');const first=fx.calls.find(c=>c.method==='POST'&&c.url===W);const original=JSON.parse(first.init.body);assert.equal(original.forceRefresh,true);assert.ok(original.refreshKey);
 const reload=deferred();fx.on('GET',W+'?date='+DATE,reload.promise);await press('button','수집 상태 새로고침');assert.equal(byText(document,'button','전체 자료 다시 수집').disabled,true);
 fx.on('POST',W,json(202,batch(DATE,46,0,true)));await press('button','전체 자료 다시 수집');assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===W).length,1);
 reload.resolve(json(200,batch(DATE,46,0,true)));await settle();await press('button','전체 자료 다시 수집');const calls=fx.calls.filter(c=>c.method==='POST'&&c.url===W);assert.equal(calls.length,2);assert.equal(JSON.parse(calls[1].init.body).refreshKey,original.refreshKey);
});

test('기상자료 화면으로 이동해도 진행 중 날짜 입력과 URL 변경을 차단',async()=>{
 const late=deferred();fx.on('POST',W,json(202,batch(DATE,0,0,true))).on('POST',I,late.promise);await mount();await press('#collect-selected-day');await nav('기상자료 관리');assert.equal($('[aria-label="수집 기준일"]').disabled,true);assert.ok(!location.search.includes('2025-08-13'));late.resolve(json(200,result()));await settle();
});

for(const status of [200,503])test(`날짜 선택 직후 GET 지연 중 통합 실행: 기상 ${status}에도 취소는 즉시 처리`,async()=>{
 const chosen='2025-07-18',waiting=deferred();await mount();
 fx.on('GET',W+'?date='+chosen,waiting.promise).on('POST',I,json(200,{...result([]),date:chosen,asOf:chosen+'T18:00:00+09:00'})).on('POST',W,json(202,batch(chosen,46,0,true)));
 await press('[aria-label="수집 기준 날짜 선택"]');await press('[data-day="'+chosen+'"]');await press('#collect-selected-day');
 assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===I).length,1);assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===W).length,0);assert.equal($('#collect-selected-day').disabled,true);
 await press('#collect-selected-day');await nav('기상자료 관리');waiting.resolve(status===200?json(200,batch(chosen)):empty(503));await settle();
 const weather=fx.calls.filter(c=>c.method==='POST'&&c.url===W),intake=fx.calls.filter(c=>c.method==='POST'&&c.url===I);
 assert.equal(intake.length,1);assert.equal(JSON.parse(intake[0].init.body).date,chosen);assert.equal(weather.length,status===200?1:0);
 if(status===200)assert.deepEqual(JSON.parse(weather[0].init.body),{date:chosen,retryFailed:false});else assert.ok($('.weather-query-error'));
});
test('성공 회차도 기상 화면에서 일반 다시 확인을 실행하고 전체 재수집·취소 POST를 보내지 않음',async()=>{
 fx.always('GET',W+'?date='+DATE,()=>json(200,batch(DATE,46,0,true))).on('POST',W,json(202,batch(DATE,45,0,true)));
 await mount();await nav('기상자료 관리');const recheck=byText(document,'button','기상자료 다시 확인');assert.ok(recheck);assert.equal(recheck.disabled,false);await press('button','기상자료 다시 확인');
 const posts=fx.calls.filter(c=>c.method==='POST');assert.equal(posts.length,1);assert.equal(posts[0].url,W);assert.deepEqual(JSON.parse(posts[0].init.body),{date:DATE,retryFailed:false});assert.equal($('.preview-collect').disabled,true);
});
