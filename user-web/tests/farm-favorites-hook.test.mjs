import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,deferred,flush,installDom,installFetch,json,lateIgnoringAbort,viteServer} from "./farm-login-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {useFarmFavorites}=await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmFavorites.ts");
const base="/api/farm/me/favorites",at="2026-12-03T01:00:00Z";
let fx,root,container,hook,current,member,location,session;
const state=(favorite=current.favorite,version=current.version)=>({jobPostingId:101,available:true,favorite,version,favoritedAt:version?at:null,updatedAt:version?at:null});
function Harness(){hook=useFarmFavorites(member,[101],false,location);return null;}
async function settle(){await act(async()=>{await flush(24);});}
async function render(){await act(async()=>root.render(h(Harness)));await settle();}
async function send(retry=false,desired=true){let promise;await act(async()=>{promise=retry?hook.retry(101):hook.toggle(101,desired);});await settle();return promise;}
const writes=()=>fx.calls.filter(c=>["PUT","DELETE"].includes(c.method));

test("[회귀 F-1] 코드 없는 404 뒤에도 최초 키·본문 유지 후 같은 요청으로 성공",async()=>{
 fx.on("PUT",base+"/101",json(503,{}));await send();
 const original={...hook.entries[101].request};
 fx.on("PUT",base+"/101",json(404,{}));await send(true);
 assert.equal(hook.entries[101].unresolved,true);assert.deepEqual(hook.entries[101].request,original);
 await send(false,false);assert.equal(writes().length,2,"미확정 중 새 토글 금지");
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send(true);
 assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.entries[101].lastSuccess.favorite,true);
 for(const call of writes()){
  assert.equal(call.init.headers["Idempotency-Key"],original.requestKey);
  assert.equal(call.init.body,JSON.stringify({expectedVersion:original.expectedVersion}));
 }
});
beforeEach(async()=>{
 current={favorite:false,version:0};member=WORKER.id;session=WORKER;location="home";fx=installFetch();
 fx.always("GET","/api/farm/auth/me",()=>session?json(200,session):json(401,{})).always("GET","/api/farm/auth/csrf",()=>json(200,CSRF))
  .always("GET",base+"/summary",()=>json(200,{totalCount:current.favorite?1:0})).always("GET",base+"/status?postingIds=101",()=>json(200,{items:[state()]}));
 container=document.createElement("div");document.body.append(container);root=createRoot(container);await render();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected,[]);});
test("미확정 → 재확인 전처리 404에도 최초 키·본문과 미확정 유지 → 성공",async()=>{
 fx.on("PUT",base+"/101",json(503,{}));await send();const request={...hook.entries[101].request};assert.equal(hook.entries[101].unresolved,true);
 fx.on("GET","/api/farm/auth/csrf",json(404,{}));await send(true);
 assert.equal(hook.entries[101].unresolved,true);assert.deepEqual(hook.entries[101].request,request);assert.equal(writes().length,1);
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send(true);
 assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.states[101].favorite,true);assert.equal(hook.count,1);
 assert.equal(writes()[0].init.body,writes()[1].init.body);assert.equal(writes()[0].init.headers["Idempotency-Key"],writes()[1].init.headers["Idempotency-Key"]);
});
test("이전 성공 뒤 새 해제의 미확정은 각각 보존",async()=>{
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send();
 fx.on("DELETE",base+"/101",json(503,{}));await send(false,false);
 assert.equal(hook.entries[101].lastSuccess.favorite,true);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].request.favorite,false);
});
test("성공한 같은 요청 재확인 실패는 이미 확인한 성공을 미확정으로 바꾸지 않음",async()=>{
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send();
 fx.on("PUT",base+"/101",json(503,{}));await send(true);
 assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.entries[101].lastSuccess.favorite,true);
});
test("단순 포커스 이동은 PUT 유지, 실제 화면 이탈은 중단·미확정 보존",async()=>{
 const wait=deferred();fx.on("PUT",base+"/101",()=>wait.promise);
 let promise;await act(async()=>{promise=hook.toggle(101,true);});await settle();const signal=writes()[0].init.signal;
 await act(async()=>{window.dispatchEvent(new window.Event("blur"));window.dispatchEvent(new window.Event("focus"));});await settle();
 assert.equal(signal.aborted,false);
 location="my";await render();assert.equal(signal.aborted,true);assert.equal(hook.entries[101].unresolved,true);
 wait.resolve(json(200,state(true,1)));await promise;await settle();assert.equal(hook.entries[101].lastSuccess,null);
});
test("확인된 다른 회원은 찜 상태·건수·이전 성공을 모두 가림",async()=>{
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send();
 fx.on("GET","/api/farm/auth/me",json(200,{...WORKER,id:9}));
 await act(async()=>window.dispatchEvent(new window.Event("focus")));await settle();
 assert.equal(hook.ready,false);assert.deepEqual(hook.states,{});assert.deepEqual(hook.entries,{});assert.equal(hook.count,null);
 await act(async()=>hook.recheckSession());await settle();
 assert.equal(hook.ready,true);assert.equal(hook.entries[101].lastSuccess.favorite,true);assert.equal(writes().length,1);
});

test("이전 성공과 별개인 새 해제 인증 거절은 재인증 뒤 새 선택으로만 제출",async()=>{
 current={favorite:true,version:1};fx.on("PUT",base+"/101",json(200,state()));await send();
 fx.on("DELETE",base+"/101",json(403,{}));await send(false,false);assert.equal(hook.ready,false);
 await act(async()=>hook.recheckSession());await settle();assert.equal(hook.entries[101].lastSuccess.favorite,true);
 const count=writes().length;await send(true);assert.equal(writes().length,count,"거절된 새 요청은 이전 성공을 근거로 재전송하지 않음");
 current={favorite:false,version:2};fx.on("DELETE",base+"/101",json(200,state()));await send(false,false);
 assert.notEqual(writes()[1].init.headers["Idempotency-Key"],writes()[2].init.headers["Idempotency-Key"]);
});

test("A의 늦은 조회 거절은 B의 찜 상태와 세션을 차단하지 않음",async()=>{
 const late=lateIgnoringAbort();fx.on("GET",base+"/summary",()=>late.promise);
 await act(async()=>hook.refresh());await settle();session={...WORKER,id:WORKER.id+1};member=session.id;await render();
 late.resolve(json(403,{}));await settle();assert.equal(hook.ready,true);assert.equal(hook.sessionError,null);assert.equal(hook.count,0);assert.equal(writes().length,0);
});

// ── 2026-12-03 단위 검증 보완(검증자). 위 기존 검사와 기대값은 바꾸지 않았다. ──
const meUrl="/api/farm/auth/me",csrfUrl="/api/farm/auth/csrf",putUrl=base+"/101",statusUrl=base+"/status?postingIds=101",summaryUrl=base+"/summary";
const reads=url=>fx.calls.filter(c=>c.method==="GET"&&c.url===url).length;
const fire=async(target,name)=>{await act(async()=>{target.dispatchEvent(new window.Event(name));});await settle();};
async function visibility(value){Object.defineProperty(document,"visibilityState",{value,configurable:true});await fire(document,"visibilitychange");}
async function begin(desired=true,retry=false){let promise;await act(async()=>{promise=retry?hook.retry(101):hook.toggle(101,desired);});await settle();return {promise};}
const uncertain=async()=>{fx.on("PUT",putUrl,json(503,{}));await send();assert.equal(hook.entries[101].unresolved,true);};
afterEach(()=>{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});});

test("조회 전·조회 실패 상태로는 쓰기를 시작하지 않고 건수는 0이 아닌 null",async()=>{
 await act(async()=>root.unmount());container.remove();fx.on("GET",statusUrl,json(500,{})).on("GET",summaryUrl,json(500,{}));
 container=document.createElement("div");document.body.append(container);root=createRoot(container);await render();
 assert.equal(hook.count,null);assert.ok(hook.countError);assert.ok(hook.statusError);assert.deepEqual(hook.states,{});await send();assert.equal(writes().length,0);
 await act(async()=>hook.refresh());await settle();assert.equal(hook.count,0);assert.equal(hook.countError,null);assert.equal(hook.states[101].favorite,false);
});
test("건수만 실패해도 상태는 유지되고 다시 조회로 복구",async()=>{fx.on("GET",summaryUrl,json(503,{}));await act(async()=>hook.refresh());await settle();assert.equal(hook.count,null);assert.ok(hook.countError);assert.equal(hook.statusError,null);await act(async()=>hook.refresh());await settle();assert.equal(hook.count,0);});
test("쓰기 성공은 상태·건수를 다시 조회하고 추가 쓰기는 없음",async()=>{const s=reads(summaryUrl),t=reads(statusUrl);current={favorite:true,version:1};fx.on("PUT",putUrl,json(200,state()));await send();assert.equal(hook.entries[101].phase,"success");assert.equal(reads(summaryUrl),s+1);assert.equal(reads(statusUrl),t+1);assert.equal(writes().length,1);});
test("진행 중에는 두 번째 토글·재확인이 전송되지 않음",async()=>{const w=deferred();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();assert.equal(hook.busy,true);await send();await send(true);assert.equal(writes().length,1);current={favorite:true,version:1};w.resolve(json(200,state()));await a.promise;await settle();assert.equal(hook.busy,false);});
test("미확정 중 새 토글은 전송되지 않음(등록·해제 모두)",async()=>{await uncertain();await send(false,true);await send(false,false);assert.equal(writes().length,1);assert.equal(hook.entries[101].unresolved,true);});
test("미확정 뒤 일반 다시 조회로는 자동 재전송·미확정 해제 없음",async()=>{await uncertain();current={favorite:true,version:1};await act(async()=>hook.refresh());await settle();assert.equal(writes().length,1);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.states[101].favorite,true);});
for(const [name,setup] of [["CSRF 500",()=>fx.on("GET",csrfUrl,json(500,{}))],["CSRF 통신 오류",()=>fx.on("GET",csrfUrl,new TypeError("x"))],["/me 500",()=>fx.on("GET",meUrl,json(500,{}))],["잘못된 CSRF 헤더",()=>fx.on("GET",csrfUrl,json(200,{...CSRF,headerName:"X-BAD"}))]])
 test("재확인 전처리 "+name+"만으로 최초 미확정을 해제하지 않음",async()=>{await uncertain();const r={...hook.entries[101].request};setup();await send(true);assert.equal(writes().length,1);assert.equal(hook.entries[101].unresolved,true);assert.deepEqual({...hook.entries[101].request},r);});
for(const status of [401,403])test("재확인 쓰기 "+status+" 뒤에도 최초 미확정 유지, 재인증만으로 자동 재전송 없음 → 사용자가 같은 요청 재확인",async()=>{
 await uncertain();fx.on("PUT",putUrl,json(status,{}));await send(true);assert.equal(hook.ready,false);assert.equal(hook.sessionError.sessionChanged,true);
 await act(async()=>hook.recheckSession());await settle();assert.equal(hook.ready,true);assert.equal(writes().length,2);assert.equal(hook.entries[101].unresolved,true);
 current={favorite:true,version:1};fx.on("PUT",putUrl,json(200,state()));await send(true);assert.equal(hook.entries[101].unresolved,false);assert.equal(new Set(writes().map(c=>c.init.headers["Idempotency-Key"])).size,1);assert.equal(new Set(writes().map(c=>c.init.body)).size,1);
});
for(const status of [401,403])test("첫 쓰기 "+status+"는 미확정이 아니며 재인증만으로 자동 재전송 없음",async()=>{fx.on("PUT",putUrl,json(status,{}));await send();await act(async()=>hook.recheckSession());await settle();assert.equal(hook.entries[101].unresolved,false);assert.equal(writes().length,1);await send(true);assert.equal(writes().length,1);});
test("버전 충돌은 최신 조회 뒤 사용자의 새 선택(새 키·새 버전)으로만 복구",async()=>{
 const n=reads(statusUrl);fx.on("PUT",putUrl,json(409,{code:"FAVORITE_VERSION_CONFLICT"}));current={favorite:false,version:2};await send();
 assert.equal(hook.entries[101].unresolved,false);assert.equal(reads(statusUrl),n+1);assert.equal(hook.states[101].version,2);assert.equal(writes().length,1);
 current={favorite:true,version:3};fx.on("PUT",putUrl,json(200,state()));await send();const [a,b]=writes();assert.notEqual(a.init.headers["Idempotency-Key"],b.init.headers["Idempotency-Key"]);assert.equal(b.init.body,'{"expectedVersion":2}');
});
test("미확정 재확인의 버전 충돌은 확정 거절로 해제하고 최신 조회",async()=>{await uncertain();const n=reads(statusUrl);current={favorite:false,version:2};fx.on("PUT",putUrl,json(409,{code:"FAVORITE_VERSION_CONFLICT"}));await send(true);assert.equal(hook.entries[101].unresolved,false);assert.equal(reads(statusUrl),n+1);assert.equal(hook.states[101].version,2);});
test("미확정 재확인의 JOB_POSTING_NOT_FOUND 404는 확정 거절로 해제",async()=>{await uncertain();fx.on("PUT",putUrl,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await send(true);assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.entries[101].phase,"rejected");});
for(const [name,reply] of [["HTML 404",()=>new Response("<html>",{status:404,headers:{"Content-Type":"text/html"}})],["코드 없는 JSON 404",()=>json(404,{})]])
 test("[회귀 F-1] 미확정 재확인이 경로 오류 "+name+"이면 최초 미확정을 유지해야 함",async()=>{await uncertain();fx.on("PUT",putUrl,reply());await send(true);assert.equal(hook.entries[101].unresolved,true,"서버의 찜 거절 코드가 아니므로 최초 요청 결과를 알 수 없음");});
test("재확인 409 IDEMPOTENCY_KEY_CONFLICT는 미확정 유지",async()=>{await uncertain();fx.on("PUT",putUrl,json(409,{code:"IDEMPOTENCY_KEY_CONFLICT"}));await send(true);assert.equal(hook.entries[101].unresolved,true);});
test("오래된 등록 영수증은 더 높은 버전의 현재 해제 상태를 덮어쓰지 않고 최신 조회만 함",async()=>{
 await uncertain();current={favorite:false,version:2};await act(async()=>hook.refresh());await settle();assert.equal(hook.states[101].version,2);
 const n=reads(statusUrl);fx.on("PUT",putUrl,json(200,state(true,1)));await send(true);
 assert.equal(hook.states[101].favorite,false);assert.equal(hook.states[101].version,2);assert.equal(hook.entries[101].lastSuccess.version,1);assert.equal(reads(statusUrl),n+1);assert.equal(writes().length,2);
});
test("반대 순서: 오래된 해제 영수증은 이후 재등록 상태를 덮어쓰지 않음",async()=>{
 current={favorite:true,version:1};await act(async()=>hook.refresh());await settle();fx.on("DELETE",putUrl,json(503,{}));await send(false,false);
 current={favorite:true,version:3};await act(async()=>hook.refresh());await settle();fx.on("DELETE",putUrl,json(200,state(false,2)));await send(true);
 assert.equal(hook.states[101].favorite,true);assert.equal(hook.states[101].version,3);assert.deepEqual(writes().map(c=>c.method),["DELETE","DELETE"]);
});
test("늦게 온 낮은 버전 조회는 쓰기 성공 상태를 되돌리지 않음",async()=>{fx.on("PUT",putUrl,json(200,state(true,1)));await send();assert.equal(hook.states[101].version,1,"뒤이은 조회는 v0을 반환");assert.equal(hook.states[101].favorite,true);});
test("별개 새 요청의 미확정 재확인 성공 뒤 새 성공으로 갱신",async()=>{current={favorite:true,version:1};fx.on("PUT",putUrl,json(200,state()));await send();fx.on("DELETE",putUrl,json(503,{}));await send(false,false);current={favorite:false,version:2};fx.on("DELETE",putUrl,json(200,state()));await send(true);assert.equal(hook.entries[101].lastSuccess.favorite,false);assert.equal(hook.entries[101].unresolved,false);});
for(const [name,go] of [["문서 숨김",()=>visibility("hidden")],["pagehide",()=>fire(window,"pagehide")],["화면 이탈",async()=>{location="my";await render();}]]){
 test(name+": 전송 전이면 중단하고 쓰기·미확정 없음",async()=>{const w=deferred();fx.on("GET",csrfUrl,()=>w.promise);const a=await begin();await go();w.resolve(json(200,CSRF));await a.promise;await settle();assert.equal(writes().length,0);await visibility("visible");await fire(window,"pageshow");assert.equal(hook.entries[101].unresolved,false);assert.equal(writes().length,0);});
 test(name+": 전송 뒤면 중단하고 미확정 보존, 복귀해도 자동 재전송 없음, 늦은 성공 미반영",async()=>{const w=lateIgnoringAbort();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();const key=writes()[0].init.headers["Idempotency-Key"];await go();assert.equal(writes()[0].init.signal.aborted,true);w.resolve(json(200,state(true,1)));await a.promise;await settle();
  await visibility("visible");await fire(window,"pageshow");assert.equal(hook.ready,true);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].lastSuccess,null);assert.equal(writes().length,1);assert.equal(hook.entries[101].request.requestKey,key);});
 test(name+": 재확인 전처리 중이면 최초 미확정 보존",async()=>{await uncertain();const w=deferred();fx.on("GET",csrfUrl,()=>w.promise);const a=await begin(true,true);await go();w.resolve(json(200,CSRF));await a.promise;await settle();await visibility("visible");await fire(window,"pageshow");assert.equal(writes().length,1);assert.equal(hook.entries[101].unresolved,true);});
}
test("문서 복귀는 회원 확인 뒤 상태·건수를 새로 읽음, 숨김 중에는 토글 불가",async()=>{await visibility("hidden");assert.equal(hook.ready,false);await send();assert.equal(writes().length,0);const n=reads(statusUrl);await visibility("visible");assert.equal(hook.ready,true);assert.equal(reads(statusUrl),n+1);});
test("포커스 이동 중 도착한 성공은 정상 반영",async()=>{const w=deferred();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();await fire(window,"blur");assert.equal(hook.ready,false);assert.equal(writes()[0].init.signal.aborted,false);current={favorite:true,version:1};w.resolve(json(200,state()));await a.promise;await settle();await fire(window,"focus");assert.equal(hook.ready,true);assert.equal(hook.entries[101].phase,"success");assert.equal(hook.states[101].favorite,true);assert.equal(writes().length,1);});
for(const [name,reply] of [["500",()=>json(500,{})],["통신 오류",()=>new TypeError("x")]])test("복귀 세션 확인 "+name+": 진행 중 쓰기는 유지, 자료는 잠그고 다시 확인으로 복구",async()=>{const w=deferred();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();await fire(window,"blur");fx.on("GET",meUrl,reply());await fire(window,"focus");assert.equal(hook.ready,false);assert.deepEqual(hook.states,{});assert.equal(hook.sessionError.sessionChanged,false);assert.equal(writes()[0].init.signal.aborted,false);current={favorite:true,version:1};w.resolve(json(200,state()));await a.promise;await settle();await act(async()=>hook.recheckSession());await settle();assert.equal(hook.ready,true);assert.equal(hook.states[101].favorite,true);});
for(const [name,next] of [["로그아웃",null],["다른 회원",{...WORKER,id:9}],["역할 변경",{...WORKER,role:"EMPLOYER",nationalityType:null}]])test("복귀 확인에서 "+name+" 확정: 목록·건수·결과 숨김, 진행 중 쓰기 미확정 보존",async()=>{const w=lateIgnoringAbort();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();session=next;await fire(window,"focus");assert.equal(hook.ready,false);assert.deepEqual([hook.states,hook.entries,hook.count,hook.items],[{},{},null,[]]);assert.equal(writes()[0].init.signal.aborted,true);w.resolve(json(200,state(true,1)));await a.promise;await settle();assert.equal(hook.ready,false);session=WORKER;await act(async()=>hook.recheckSession());await settle();assert.equal(hook.ready,true);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].lastSuccess,null);assert.equal(writes().length,1);});
test("세션 변경 확정 뒤 일시 오류 재확인은 숨김을 풀지 않음",async()=>{session=null;await fire(window,"focus");assert.equal(hook.sessionError.sessionChanged,true);fx.on("GET",meUrl,json(500,{}));await act(async()=>hook.recheckSession());await settle();assert.equal(hook.ready,false);assert.equal(hook.sessionError.sessionChanged,true);});
test("A의 늦은 쓰기 성공은 B에 반영되지 않고, A로 돌아오면 A의 미확정만 복구",async()=>{
 const w=lateIgnoringAbort();fx.on("PUT",putUrl,()=>w.promise);const a=await begin();session={...WORKER,id:1002};member=1002;await render();assert.deepEqual(hook.entries,{});w.resolve(json(200,state(true,1)));await a.promise;await settle();
 assert.deepEqual(hook.entries,{});assert.equal(hook.states[101].favorite,false);assert.equal(hook.ready,true);assert.equal(writes().length,1);
 session=WORKER;member=WORKER.id;await render();assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].lastSuccess,null);assert.equal(writes().length,1);
});
test("로그아웃(회원 없음)은 모든 자료를 숨기고 요청하지 않음",async()=>{current={favorite:true,version:1};await act(async()=>hook.refresh());await settle();member=null;await render();const n=fx.calls.length;assert.deepEqual([hook.ready,hook.states,hook.entries,hook.count],[false,{},{},null]);await send();await act(async()=>hook.recheckSession());await settle();assert.equal(fx.calls.length,n);});
test("저장소에 상태·키·영수증·CSRF를 남기지 않고 예전 찜 자료도 그대로",async()=>{localStorage.setItem("wonday-server-farm-favorites-v1",'{"1001":[101]}');await uncertain();fx.on("PUT",putUrl,json(200,state(true,1)));await send(true);assert.equal(localStorage.length,1);assert.equal(localStorage.getItem("wonday-server-farm-favorites-v1"),'{"1001":[101]}');assert.equal(sessionStorage.length,0);localStorage.clear();});

test("화면 ID가 100개를 넘으면 나누어 조회하고 잘못된 ID·중복은 제외",async()=>{
 const ids=Array.from({length:150},(_,i)=>i+1);let many;function Many(){many=useFarmFavorites(WORKER.id,[...ids,5,0,-1,1.5],false,"x");return null;}
 const row=id=>({jobPostingId:id,available:true,favorite:false,version:0,favoritedAt:null,updatedAt:null});
 for(const part of [ids.slice(0,100),ids.slice(100)])fx.always("GET",base+"/status?postingIds="+part.join(","),()=>json(200,{items:part.map(row)}));
 await act(async()=>root.render(h(Many)));await settle();assert.equal(Object.keys(many.states).length,150);assert.equal(many.statusLoading,false);
});
const item=id=>({state:{jobPostingId:id,available:true,favorite:true,version:1,favoritedAt:at,updatedAt:at},posting:{jobPostingId:id,title:"공고 "+id,workLocation:"이천",cropCode:"C",cropName:null,workTypeCode:null,workTypeName:null,workGroupId:null,headcount:1,dailyWage:1,latitude:null,longitude:null,recruitmentStatus:"ENDED",workDates:[],recruitingWorkDates:[]}});
let list;function ListHarness(){list=useFarmFavorites(member,[],true,location);return null;}
const listUrl=base+"?limit=20",nextUrl=listUrl+"&cursor=n1";
const listRender=async()=>{await act(async()=>root.render(h(ListHarness)));await settle();};
const more=async()=>{await act(async()=>{void list.loadMore();});await settle();};
test("목록: 다음 페이지를 중복 없이 잇고 화면 ID가 없어도 독립 조회",async()=>{fx.on("GET",listUrl,json(200,{items:[item(1),item(2)],nextCursor:"n1",hasMore:true})).on("GET",nextUrl,json(200,{items:[item(2),item(3)],nextCursor:null,hasMore:false}));await listRender();assert.equal(list.items.length,2);await more();assert.deepEqual(list.items.map(i=>i.state.jobPostingId),[1,2,3]);assert.equal(list.hasMore,false);await more();assert.equal(reads(nextUrl),1);});
test("다음 페이지 실패는 기존 목록을 유지하고 다시 시도 가능",async()=>{fx.on("GET",listUrl,json(200,{items:[item(1)],nextCursor:"n1",hasMore:true})).on("GET",nextUrl,json(500,{})).on("GET",nextUrl,json(200,{items:[item(3)],nextCursor:null,hasMore:false}));await listRender();await more();assert.equal(list.items.length,1);assert.ok(list.pageError);assert.equal(list.hasMore,true);await more();assert.equal(list.items.length,2);assert.equal(list.pageError,null);});
test("목록 첫 조회 실패는 빈 목록 성공과 구분",async()=>{fx.on("GET",listUrl,json(500,{})).on("GET",listUrl,json(200,{items:[],nextCursor:null,hasMore:false}));await listRender();assert.ok(list.pageError);assert.equal(list.pageLoading,false);await act(async()=>list.refresh());await settle();assert.equal(list.pageError,null);assert.deepEqual(list.items,[]);});
test("다음 페이지 조회 중 새로 조회하면 늦은 옛 페이지를 섞지 않음",async()=>{const w=lateIgnoringAbort();fx.on("GET",listUrl,json(200,{items:[item(1)],nextCursor:"n1",hasMore:true})).on("GET",nextUrl,()=>w.promise).on("GET",listUrl,json(200,{items:[item(9)],nextCursor:null,hasMore:false}));await listRender();await more();assert.equal(list.loadingMore,true);await act(async()=>list.refresh());await settle();w.resolve(json(200,{items:[item(3)],nextCursor:null,hasMore:false}));await settle();assert.deepEqual(list.items.map(i=>i.state.jobPostingId),[9]);assert.equal(list.loadingMore,false);});
for(const status of [401,403])test("목록 "+status+"는 목록·건수를 숨기고 세션 확인 경로 제공",async()=>{fx.on("GET",listUrl,json(status,{}));await listRender();assert.equal(list.ready,false);assert.equal(list.sessionError.sessionChanged,true);fx.on("GET",listUrl,json(200,{items:[item(1)],nextCursor:null,hasMore:false}));await act(async()=>list.recheckSession());await settle();assert.equal(list.items.length,1);});
test("A의 늦은 목록은 B 목록에 섞이지 않음",async()=>{const w=lateIgnoringAbort();fx.on("GET",listUrl,()=>w.promise);await listRender();session={...WORKER,id:1002};member=1002;fx.on("GET",listUrl,json(200,{items:[item(7)],nextCursor:null,hasMore:false}));await listRender();w.resolve(json(200,{items:[item(1)],nextCursor:null,hasMore:false}));await settle();assert.deepEqual(list.items.map(i=>i.state.jobPostingId),[7]);assert.deepEqual(Object.keys(list.states),["7"]);});

// F-1 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const unclear=[["HTML 404",()=>new Response("<html>",{status:404,headers:{"Content-Type":"text/html"}})],["코드 없는 404",()=>json(404,{})],["다른 코드 404",()=>json(404,{code:"NOT_FOUND"})]];
for(const [name,reply] of unclear)for(const add of [true,false]){
 const method=add?"PUT":"DELETE",prepare=async()=>{if(!add){current={favorite:true,version:1};await act(async()=>hook.refresh());await settle();}};
 test("[F-1 보강] "+method+" 503 → "+name+" 두 번 → 새 토글 차단·같은 요청으로만 복구",async()=>{await prepare();fx.on(method,putUrl,json(503,{}));await send(false,add);const key=hook.entries[101].request.requestKey;
  for(let i=0;i<2;i++){fx.on(method,putUrl,reply());await send(true);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].phase,"uncertain");await send(false,true);await send(false,false);assert.equal(writes().length,2+i);}
  current={favorite:add,version:add?1:2};fx.on(method,putUrl,json(200,state()));await send(true);assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.states[101].favorite,add);
  assert.equal(new Set(writes().map(c=>[c.method,c.url,c.init.body,c.init.headers["Idempotency-Key"]].join())).size,1);assert.equal(writes()[0].init.headers["Idempotency-Key"],key);});
 test("[F-1 보강] 첫 "+method+" 요청이 "+name+" → 미확정, 조회·재인증만으로 자동 재전송 없음",async()=>{await prepare();fx.on(method,putUrl,reply());await send(false,add);assert.equal(hook.entries[101].unresolved,true);await act(async()=>hook.refresh());await settle();await fire(window,"focus");assert.equal(writes().length,1);assert.equal(hook.entries[101].unresolved,true);});
}
for(const [name,reply] of unclear)test("[F-1 보강] 이전 성공 뒤 새 해제 "+name+" → 이전 성공과 새 미확정을 따로 보존",async()=>{current={favorite:true,version:1};fx.on("PUT",putUrl,json(200,state()));await send();fx.on("DELETE",putUrl,reply());await send(false,false);assert.equal(hook.entries[101].lastSuccess.favorite,true);assert.equal(hook.entries[101].unresolved,true);assert.equal(hook.entries[101].request.favorite,false);});
for(const [name,reply] of unclear)test("[F-1 보강] 이미 성공한 같은 요청의 재확인 "+name+" → 성공 유지",async()=>{current={favorite:true,version:1};fx.on("PUT",putUrl,json(200,state()));await send();fx.on("PUT",putUrl,reply());await send(true);assert.equal(hook.entries[101].unresolved,false);assert.equal(hook.entries[101].phase,"success");assert.equal(hook.entries[101].lastSuccess.favorite,true);});
test("[F-1 보강] 첫 요청의 JOB_POSTING_NOT_FOUND는 확정 거절·최신 조회, 재확인 전송 없음",async()=>{const n=reads(statusUrl);fx.on("PUT",putUrl,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await send();assert.equal(hook.entries[101].unresolved,false);assert.equal(reads(statusUrl),n+1);await send(true);assert.equal(writes().length,1);});
test("[F-1 보강] 재확인 전처리 404(코드 포함)는 최초 미확정을 해제하지 않음",async()=>{await uncertain();fx.on("GET",csrfUrl,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await send(true);assert.equal(hook.entries[101].unresolved,true);assert.equal(writes().length,1);});

// PR #134: 상태 조회와 목록 조회의 도착 순서가 달라도 최신 버전을 표시한다.
const {default:FavoritesView}=await vite.ssrLoadModule("/src/domains/farm/components/FarmServerFavorites.tsx");
function ConcurrentListHarness(){
 list=useFarmFavorites(member,[101],true,location);
 return h(FavoritesView,{actions:list,onOpen:()=>{},onBrowse:()=>{}});
}
for(const order of ["목록 먼저","상태 먼저"])test("[PR134 회귀] 최신 해제는 MY 행에서 제외하고 커서 유지: "+order,async()=>{
 const pageReply=deferred(),statusReply=deferred();
 fx.on("GET",listUrl,()=>pageReply.promise)
   .on("GET",statusUrl,()=>statusReply.promise)
   .on("GET",nextUrl,json(200,{items:[item(102)],nextCursor:null,hasMore:false}));
 await act(async()=>root.render(h(ConcurrentListHarness)));await settle();
 const oldPage=()=>json(200,{items:[item(101)],nextCursor:"n1",hasMore:true});
 const removed=()=>json(200,{items:[state(false,2)]});
 if(order==="목록 먼저"){
  pageReply.resolve(oldPage());await settle();
  assert.match(container.textContent,/공고 101/);
  statusReply.resolve(removed());await settle();
 }else{
  statusReply.resolve(removed());await settle();
  pageReply.resolve(oldPage());await settle();
 }
 assert.equal(list.states[101].version,2);
 assert.equal(list.states[101].favorite,false);
 assert.deepEqual(list.items,[]);
 assert.doesNotMatch(container.textContent,/공고 101/);
 assert.match(container.textContent,/찜한 일자리가 없어요/);
 assert.equal(list.count,0);
 assert.equal(list.hasMore,true,"보이는 행이 없어도 서버 다음 커서는 유지");
 assert.equal(writes().length,0);
 await more();
 assert.equal(reads(nextUrl),1);
 assert.deepEqual(list.items.map(i=>i.state.jobPostingId),[102]);
 assert.match(container.textContent,/공고 102/);
 assert.doesNotMatch(container.textContent,/공고 101/);
 assert.equal(list.hasMore,false);
 assert.equal(writes().length,0);
});
for(const order of ["목록 먼저","상태 먼저"])test("[PR134 회귀] 낮은 버전 해제는 최신 찜 행을 숨기지 않음: "+order,async()=>{
 const pageReply=deferred(),statusReply=deferred();
 fx.on("GET",listUrl,()=>pageReply.promise).on("GET",statusUrl,()=>statusReply.promise);
 await act(async()=>root.render(h(ConcurrentListHarness)));await settle();
 const active=item(101);active.state.version=3;
 const oldRemoved=()=>json(200,{items:[state(false,2)]});
 const activePage=()=>json(200,{items:[active],nextCursor:null,hasMore:false});
 if(order==="목록 먼저"){
  pageReply.resolve(activePage());await settle();statusReply.resolve(oldRemoved());
 }else{
  statusReply.resolve(oldRemoved());await settle();pageReply.resolve(activePage());
 }
 await settle();
 assert.deepEqual(list.items.map(i=>i.state.jobPostingId),[101]);
 assert.equal(list.states[101].version,3);
 assert.equal(list.states[101].favorite,true);
 assert.match(container.textContent,/공고 101/);
 assert.equal(writes().length,0);
});

test("세션 확인 중 blur는 확인만 무효화, 늦은 응답으로 잠금 해제하지 않고 focus 재확인",async()=>{
 const gate=lateIgnoringAbort();fx.on("GET","/api/farm/auth/me",gate.promise);
 await act(async()=>window.dispatchEvent(new window.Event("focus")));await settle();
 await act(async()=>window.dispatchEvent(new window.Event("blur")));await settle();
 assert.equal(hook.sessionAway,true);assert.equal(hook.sessionChecking,false);assert.equal(hook.ready,false);
 gate.resolve(json(200,WORKER));await settle();assert.equal(hook.ready,false);assert.equal(hook.sessionAway,true);
 await act(async()=>window.dispatchEvent(new window.Event("focus")));await settle();
 assert.equal(hook.ready,true);assert.equal(hook.sessionAway,false);assert.equal(hook.sessionChecking,false);
});
