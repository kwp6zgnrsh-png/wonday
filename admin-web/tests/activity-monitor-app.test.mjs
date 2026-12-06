import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {installDom,installFetch,json,empty,flush,click,byText,setInput,viteServer,deferred} from './support.mjs';
import {ADMIN} from './fixtures.mjs';
installDom();const {act,createElement:h}=await import('react'),{createRoot}=await import('react-dom/client');
const vite=await viteServer();after(()=>vite.close());const {default:App}=await vite.ssrLoadModule('/src/App.tsx');
const api=await vite.ssrLoadModule('/src/api/activityMonitorApi.ts');
const date=api.koreaDate(),filters={date,level:'ALL',service:'ALL',q:'',hour:null};
const url=f=>'/api/insurance/admin/activity-logs/monitor?'+api.monitorQuery({...filters,...f},null);
const row={id:'5:12',occurredAt:date+'T18:04:53+09:00',level:'ERROR',service:'insurance-api',action:'WORK_COLLECTION_FAILURE',message:'도농 취소 기록 수집 실패',description:'도농 연결 오류로 수집하지 못했습니다.',nextAction:'현재 연결 상태를 확인해 주세요.',targetType:'LINK',targetId:12,state:'FAILED',currentState:null,actor:'시스템',code:null,requestId:null,httpStatus:null,durationMs:null,path:null,privateReason:null};
const page=(items=[row])=>({date,asOf:date+'T23:59:00+09:00',privateDetails:false,counts:{total:99,info:90,warn:3,error:6},buckets:Array.from({length:24},(_,hour)=>({hour,total:hour===18?99:0,warn:hour===18?3:0,error:hour===18?6:0})),items,hasMore:false,nextCursor:null});
let fx,root,container,timers,originalSet,originalClear;
beforeEach(()=>{fx=installFetch();fx.always('GET','/api/insurance/auth/me',()=>json(200,ADMIN)).always('GET',url(),()=>json(200,page()));
 timers=new Map();let seq=0;originalSet=globalThis.setTimeout;originalClear=globalThis.clearTimeout;
 globalThis.setTimeout=(f,d,...args)=>{if(d!==5000)return originalSet(f,d,...args);const id='monitor-'+(++seq);timers.set(id,f);return id;};
 globalThis.clearTimeout=id=>{if(!timers.delete(id))originalClear(id);};});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}globalThis.setTimeout=originalSet;globalThis.clearTimeout=originalClear;});
async function mount(){history.replaceState(null,'','/#activity');container=document.createElement('div');document.body.append(container);root=createRoot(container);await act(async()=>{root.render(h(App));await flush();});}
async function press(text){await act(async()=>{const button=byText(container,'button',text)??[...container.querySelectorAll('button[aria-label]')].find(b=>b.getAttribute('aria-label').includes(text));assert.ok(button,text);click(button);await flush();});}
async function tick(){await act(async()=>{const batch=[...timers.values()];timers.clear();batch.forEach(f=>f());await flush();});}
test('actual activity route uses full-period server counts, dense rows and redacted public detail',async()=>{
 await mount();assert.equal(container.querySelector('[aria-current=page]').textContent,'활동 로그');assert.equal(container.querySelector('.trend-info strong').textContent,'99건');
 assert.equal(container.querySelectorAll('.monitor-row').length,1);assert.match(container.textContent,/선택일 전체/);
 await press('도농 취소 기록 수집 실패');assert.ok(container.querySelector('.monitor-expanded'));assert.match(container.textContent,/공개 관리자 화면/);assert.equal(container.querySelector('.expanded-tech dl'),null);
 const before=fx.calls.length;await tick();assert.equal(fx.calls.length,before);await press('상세 닫기');await tick();assert.ok(fx.calls.length>before);
 assert.ok(fx.calls.every(c=>c.method==='GET'));
});
test('private technical details and related claim navigation',async()=>{
 fx.on('GET',url(),json(200,{...page([{...row,targetType:'CLAIM',targetId:108,code:'HTTP_FAILURE',requestId:'server-request',httpStatus:503,path:'/api/contracts',durationMs:120}]),privateDetails:true}));
 await mount();await press('도농 취소 기록 수집 실패');assert.match(container.querySelector('.expanded-tech').textContent,/503/);assert.match(container.querySelector('.expanded-tech').textContent,/server-request/);assert.ok(byText(container,'button','접수 #108 상세 보기'));
});
test('severity and graph hour filter request server data, retaining full counts',async()=>{
 fx.always('GET',url({level:'ERROR'}),()=>json(200,page())).always('GET',url({level:'ERROR',hour:18}),()=>json(200,page()));
 await mount();await press('오류');await act(async()=>{click(container.querySelector('[aria-label="18시 전체 99건, 오류 6건"]'));await flush();});
 assert.equal(fx.calls.at(-1).url,url({level:'ERROR',hour:18}));assert.equal(container.querySelector('.trend-info strong').textContent,'99건');
});
test('polling pauses while reading older rows; no overlapping requests and filters abort delayed response',async()=>{
 await mount();const pending=deferred();fx.on('GET',url(),pending.promise);await tick();const active=fx.calls.at(-1);await tick();assert.equal(fx.calls.at(-1),active);
 fx.always('GET',url({level:'INFO'}),()=>json(200,page([])));
 await press('정상');assert.equal(active.signal.aborted,true);pending.resolve(json(200,page()));await act(flush);assert.equal(container.querySelectorAll('.monitor-row').length,0);
 const pane=container.querySelector('.monitor-table-scroll');Object.defineProperty(pane,'scrollTop',{value:40,writable:true});await act(async()=>{pane.dispatchEvent(new Event('scroll',{bubbles:true}));await flush();});const before=fx.calls.length;await tick();assert.equal(fx.calls.length,before);
});
test('poll error retains last data with explicit stale warning and later 403 clears it',async()=>{
 await mount();fx.on('GET',url(),empty(503));await tick();assert.equal(container.querySelectorAll('.monitor-row').length,1);assert.match(container.querySelector('[role=alert]').textContent,/마지막 조회 결과/);
 fx.on('GET',url(),empty(403));await tick();assert.ok(container.querySelector('.admin-access-error'));assert.equal(container.querySelector('.monitor-row'),null);
});
test('search uses submitted query and unknown date displays empty server result',async()=>{
 fx.always('GET',url({q:'배치'}),()=>json(200,page([])));await mount();await act(async()=>{setInput(container.querySelector('[aria-label="로그 검색"]'),'배치');container.querySelector('.monitor-queries form').requestSubmit();await flush();});assert.equal(fx.calls.at(-1).url,url({q:'배치'}));assert.match(container.textContent,/조회 조건에 맞는 로그가 없어요/);
});
test('non-admin identity does not query operator records',async()=>{fx.on('GET','/api/insurance/auth/me',json(200,{...ADMIN,role:'WORKER'}));await mount();assert.ok(container.querySelector('.admin-access-error'));assert.ok(!fx.calls.some(c=>c.url.includes('/monitor?')));});
test('rejects inconsistent aggregates and unredacted public payload',async()=>{
 for(const value of [{...page(),counts:{total:1,info:0,warn:0,error:1}},page([{...row,requestId:'private-token'}])]){
  fx.on('GET',url(),json(200,value));await assert.rejects(api.getActivityMonitor(filters,null,new AbortController().signal));
 }
});

const privatePage=()=>({...page([{...row,privateReason:'PRIVATE-REASON',requestId:'PRIVATE-REQUEST-ID',code:'PRIVATE-CODE'}]),privateDetails:true});
for(const stage of ['csrf','session'])test(`initial 401 hides private details before ${stage} preparation 503`,async()=>{
 fx.on('GET',url(),json(200,privatePage()));await mount();
 const identity=deferred(),preparation=deferred();fx.on('GET','/api/insurance/auth/me',identity.promise);
 fx.on('GET','/api/insurance/auth/admin-demo-session',json(200,{enabled:false,publicAdmin:true,publicPreview:true}));
 if(stage==='csrf')fx.on('GET','/api/insurance/auth/csrf',preparation.promise);
 else{fx.on('GET','/api/insurance/auth/csrf',json(200,{headerName:'X-CSRF-TOKEN',token:'test-only-token'}));fx.on('POST','/api/insurance/auth/admin-demo-session',preparation.promise);}
 await tick();await press('도농 취소 기록 수집 실패');assert.match(container.textContent,/PRIVATE-REASON/);
 await act(async()=>{identity.resolve(empty(401));await flush();});
 assert.doesNotMatch(container.textContent,/PRIVATE-REASON|PRIVATE-REQUEST-ID|PRIVATE-CODE/);
 preparation.resolve(empty(503));await act(flush);
 assert.doesNotMatch(container.textContent,/PRIVATE-REASON|PRIVATE-REQUEST-ID|PRIVATE-CODE/);assert.ok(container.querySelector('.admin-access-error'));
});
test('a redacted response replaces private details even if reading paused an in-flight poll',async()=>{
 fx.on('GET',url(),json(200,privatePage()));await mount();const waiting=deferred();fx.on('GET',url(),waiting.promise);await tick();
 await press('도농 취소 기록 수집 실패');assert.match(container.textContent,/PRIVATE-REQUEST-ID/);
 await act(async()=>{waiting.resolve(json(200,page()));await flush();});
 assert.doesNotMatch(container.textContent,/PRIVATE-REASON|PRIVATE-REQUEST-ID|PRIVATE-CODE/);assert.match(container.textContent,/공개 관리자 화면/);
});
test('401 recovery shows only the newly confirmed public result, never the previous private detail',async()=>{
 fx.on('GET',url(),json(200,privatePage()));await mount();const identity=deferred(),logs=deferred();
 fx.on('GET','/api/insurance/auth/me',identity.promise).on('GET','/api/insurance/auth/me',json(200,{...ADMIN,id:ADMIN.id+1}));
 fx.on('GET','/api/insurance/auth/admin-demo-session',json(200,{enabled:false,publicAdmin:true,publicPreview:true}));
 fx.on('GET','/api/insurance/auth/csrf',json(200,{headerName:'X-CSRF-TOKEN',token:'test-only-token'}));
 fx.on('POST','/api/insurance/auth/admin-demo-session',json(200,{...ADMIN,id:ADMIN.id+1}));fx.on('GET',url(),logs.promise);
 await tick();await press('도농 취소 기록 수집 실패');
 await act(async()=>{identity.resolve(empty(401));await flush();});assert.doesNotMatch(container.textContent,/PRIVATE-REASON|PRIVATE-REQUEST-ID/);
 await act(async()=>{logs.resolve(json(200,page()));await flush();});assert.equal(container.querySelector('.admin-access-error'),null);
 assert.doesNotMatch(container.textContent,/PRIVATE-REASON|PRIVATE-REQUEST-ID|PRIVATE-CODE/);assert.match(container.textContent,/공개 관리자 화면/);
});
