import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,deferred,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {useFarmApplicationWithdrawal,withdrawalKey}=await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmApplicationWithdrawal.ts");
const r={applicationId:301,jobPostingId:101,workScheduleId:201,applicationRound:1};
const receipt={...r,status:"WITHDRAWN",withdrawnAt:"2026-12-03T01:02:03.123456Z"};
const url="/api/farm/me/applications/301/withdrawal",csrf="/api/farm/auth/csrf";
let fx,root,container,hook;
function Harness({memberId=WORKER.id}){hook=useFarmApplicationWithdrawal(memberId);return null;}
async function settle(){await act(async()=>{await flush(20);});}
async function render(memberId=WORKER.id){await act(async()=>{root.render(h(Harness,{memberId}));});await settle();}
async function send(kind="submit"){let promise;await act(async()=>{promise=kind==="submit"?hook.submit(r):hook.retry(r.applicationId);});await settle();return promise;}
const entry=()=>hook.states[withdrawalKey(WORKER.id,r.applicationId)];
beforeEach(async()=>{
 fx=installFetch();fx.always("GET","/api/farm/auth/me",()=>json(200,WORKER)).always("GET",csrf,()=>json(200,CSRF));
 container=document.createElement("div");document.body.append(container);root=createRoot(container);await render();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected,[]);});
test("미확정 뒤 재확인 CSRF 실패에도 같은 지원·미확정 유지 후 200 복구",async()=>{
 fx.on("POST",url,json(503,{}));await send();
 assert.equal(entry().unresolved,true);
 fx.on("GET",csrf,json(500,{}));await send("retry");
 assert.equal(entry().unresolved,true);assert.equal(entry().request.applicationId,301);
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);
 fx.on("POST",url,json(200,receipt));await send("retry");
 assert.equal(entry().unresolved,false);assert.equal(entry().result.withdrawnAt,receipt.withdrawnAt);
 assert.deepEqual(fx.calls.filter(c=>c.method==="POST").map(c=>c.url),[url,url]);
});
test("성공 후 인증 거절은 숨기고 동일 회원 명시적 인증 복구만으로 성공 재표시",async()=>{
 fx.on("POST",url,json(200,receipt));await send();
 fx.on("POST",url,json(401,{}));await send("retry");
 assert.equal(Object.values(hook.states).some(e=>e.result),false);
 const postCount=fx.calls.filter(c=>c.method==="POST").length;
 await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();
 assert.equal(entry().result.withdrawnAt,receipt.withdrawnAt);
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,postCount);
 await render(WORKER.id+1);assert.deepEqual(hook.states,{});
});
test("단순 창 포커스 이동은 진행 중 POST 유지, 실제 pagehide는 미확정 보존",async()=>{
 const wait=deferred();fx.on("POST",url,()=>wait.promise);
 let promise;await act(async()=>{promise=hook.submit(r);});await settle();
 const post=fx.calls.find(c=>c.method==="POST");assert.ok(post);
 await act(async()=>{window.dispatchEvent(new window.Event("blur"));window.dispatchEvent(new window.Event("focus"));});await settle();
 assert.equal(post.init.signal.aborted,false);
 wait.resolve(json(200,receipt));await act(async()=>{await promise;});await settle();
 assert.equal(entry().phase,"success");
 // 별개 지원 회차로 전송한 요청의 실제 이탈만 중단한다.
 const newer={...r,applicationId:302,applicationRound:2},otherUrl=url.replace("/301/","/302/"),late=deferred();
 fx.on("POST",otherUrl,()=>late.promise);
 await act(async()=>{void hook.submit(newer);});await settle();
 await act(async()=>window.dispatchEvent(new window.Event("pagehide")));await settle();
 assert.equal(fx.calls.find(c=>c.url===otherUrl).init.signal.aborted,true);
 late.resolve(json(200,{...receipt,...newer}));await settle();
 await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();
 assert.equal(hook.states[withdrawalKey(WORKER.id,302)].unresolved,true);
});

test("첫 POST 뒤 계정 변경이 확인돼도 같은 회원 복구 후 최초 요청의 미확정 유지",async()=>{
 fx.on("GET","/api/farm/auth/me",json(200,WORKER)).on("GET","/api/farm/auth/me",json(200,WORKER))
   .on("GET","/api/farm/auth/me",json(200,{...WORKER,id:WORKER.id+1}));
 fx.on("POST",url,json(200,receipt));await send();
 assert.deepEqual(hook.states,{});
 await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();
 assert.equal(entry().unresolved,true);assert.equal(entry().request.applicationId,r.applicationId);
 fx.on("POST",url,json(200,receipt));await send("retry");
 assert.equal(entry().result.withdrawnAt,receipt.withdrawnAt);
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,2);
});

// 아래는 검증자 보강(2026-12-03).
const me="/api/farm/auth/me",posts=()=>fx.calls.filter(c=>c.method==="POST");
const ev=async n=>{await act(async()=>{window.dispatchEvent(new window.Event(n));});await settle();};
const unknown=async()=>{fx.on("POST",url,json(503,{}));await send();assert.equal(entry().unresolved,true);};
const success=async()=>{fx.on("POST",url,json(200,receipt));await send();assert.ok(entry().result);};
const start=async(k="submit")=>{await act(async()=>{void(k==="submit"?hook.submit(r):hook.retry(r.applicationId));});await settle();};
for(const [l,u]of[["로그인 확인",me],["보안 토큰",csrf]])for(const st of[400,404,409,429,500])test(`미확정 재확인 전송 전 ${l} ${st} → POST 없음·미확정·최초 요청 유지·새 제출 차단`,async()=>{await unknown();const o={...entry().request};fx.on("GET",u,json(st,{code:"APPLICATION_NOT_PENDING"}));await send("retry");assert.equal(posts().length,1);assert.equal(entry().unresolved,true);assert.deepEqual({...entry().request},o);await send();assert.equal(posts().length,1);});
for(const l of["로그인 확인","보안 토큰"])for(const st of[401,403])test(`미확정 재확인 전송 전 ${l} ${st} → 숨김, 같은 회원 복구 뒤 미확정`,async()=>{await unknown();fx.on("GET",l==="로그인 확인"?me:csrf,json(st,{}));await send("retry");assert.deepEqual(hook.states,{});await act(async()=>hook.restoreVerifiedSession(WORKER));assert.equal(entry().unresolved,true);assert.equal(posts().length,1);});
for(const c of["APPLICATION_ALREADY_SELECTED","APPLICATION_NOT_CURRENT","APPLICATION_NOT_PENDING","SCHEDULE_REMOVED","SCHEDULE_STARTED","WORK_TERMS_UNAVAILABLE"])test("미확정 재확인 실제 POST 409 "+c+" → 거절로 해제",async()=>{await unknown();fx.on("POST",url,json(409,{code:c}));await send("retry");assert.equal(entry().unresolved,false);assert.equal(entry().phase,"rejected");assert.equal(entry().result,null);});
for(const [l,x]of[["404",[404,{}]]])test("미확정 재확인 실제 POST "+l+" → 해제",async()=>{await unknown();fx.on("POST",url,json(...x));await send("retry");assert.equal(entry().unresolved,false);});
for(const [l,x]of[["400",[400,{}]],["415",[415,{}]],["409 미정의",[409,{code:"APPLICATION_CONFLICT"}],],["500",[500,{}]]])test("미확정 재확인 실제 POST "+l+" → 미확정 유지",async()=>{await unknown();fx.on("POST",url,json(...x));await send("retry");assert.equal(entry().unresolved,true);});
test("미확정 → 시간·포커스 이동으로 자동 POST 없음",async()=>{await unknown();for(const n of["blur","focus","pageshow"])await ev(n);await settle();assert.equal(posts().length,1);assert.equal(entry().unresolved,true);});
test("재확인은 다른 값을 넘겨도 최초 요청 그대로, 본문 없음",async()=>{await unknown();await act(async()=>{await hook.submit({...r,applicationRound:9});});assert.equal(posts().length,1);fx.on("POST",url,json(200,receipt));await send("retry");assert.equal(posts()[1].url,url);assert.equal(posts()[1].init.body,undefined);assert.equal(entry().request.applicationRound,1);});
test("중복 제출 → POST 1회",async()=>{const d=deferred();fx.on("POST",url,d.promise);await act(async()=>{void hook.submit(r);void hook.submit(r);void hook.retry(r.applicationId);});await settle();assert.equal(posts().length,1);d.resolve(json(200,receipt));await settle();assert.ok(entry().result);});
test("성공 뒤 새 제출은 보내지 않음",async()=>{await success();await send();assert.equal(posts().length,1);});
for(const [l,x]of[["503",()=>json(503,{})],["통신 실패",()=>new TypeError("x")],["409",()=>json(409,{code:"APPLICATION_NOT_CURRENT"})],["다른 취소 시각",()=>json(200,{...receipt,withdrawnAt:"2026-12-04T00:00:00Z"})]])test("이전 성공 뒤 재확인 "+l+" → 최초 성공 보존",async()=>{await success();fx.on("POST",url,x());await send("retry");assert.equal(entry().result.withdrawnAt,receipt.withdrawnAt);assert.equal(entry().phase,"success");assert.ok(entry().error);});
test("재지원한 새 회차는 이전 취소 기록과 섞이지 않음",async()=>{await success();const n={...r,applicationId:302,applicationRound:2},u2=url.replace("301","302");fx.on("POST",u2,json(409,{code:"APPLICATION_ALREADY_SELECTED"}));await act(async()=>{await hook.submit(n);});fx.on("POST",url,json(200,receipt));await send("retry");assert.equal(hook.states[withdrawalKey(WORKER.id,302)].result,null);assert.deepEqual(posts().map(c=>c.url),[url,u2,url]);assert.equal(entry().result.applicationRound,1);});
for(const [l,m]of[["다른 회원",{...WORKER,id:WORKER.id+1}],["같은 ID 고용주",{...WORKER,role:"EMPLOYER"}],["로그아웃",null]])test("전송 중 "+l+" 확인 → 중단·숨김·늦은 성공 무시, 같은 회원 복구 뒤 미확정",async()=>{const d=deferred();d.promise.ignoreAbort=true;fx.on("POST",url,d.promise);await start();fx.on("GET",me,m?json(200,m):json(401,{}));await ev("focus");assert.deepEqual(hook.states,{});assert.ok(posts()[0].init.signal.aborted);d.resolve(json(200,receipt));await settle();await act(async()=>hook.restoreVerifiedSession(m));assert.deepEqual(hook.states,{});await act(async()=>hook.restoreVerifiedSession(WORKER));assert.equal(entry().unresolved,true);assert.equal(entry().result,null);assert.equal(posts().length,1);});
test("회원 변경·복귀 → 남의 기록 미노출, 원래 회원 기록 보존",async()=>{await unknown();await render(WORKER.id+1);assert.deepEqual(hook.states,{});await render(null);assert.deepEqual(hook.states,{});await render();assert.equal(entry().unresolved,true);});
test("전송 중 세션 확인 일시 실패 → POST 유지, 이후 확인 성공하면 결과 표시",async()=>{const d=deferred();fx.on("POST",url,d.promise);await start();fx.on("GET",me,json(503,{}));await ev("focus");assert.equal(hook.ready,false);assert.ok(!posts()[0].init.signal.aborted);d.resolve(json(200,receipt));await settle();await act(async()=>hook.recheckSession());await settle();assert.ok(entry().result);});
test("인증 거절 뒤 일시 확인 실패로 거절이 풀리지 않음",async()=>{await success();fx.on("POST",url,json(401,{}));await send("retry");fx.on("GET",me,json(500,{}));await act(async()=>hook.recheckSession());await settle();assert.deepEqual(hook.states,{});assert.equal(hook.sessionError.sessionChanged,true);});
test("문서 숨김 → 중단·미확정, 보이면 자동 POST 없이 복원",async()=>{fx.on("POST",url,deferred().promise);await start();let v="hidden";Object.defineProperty(document,"visibilityState",{configurable:true,get:()=>v});await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));assert.ok(posts()[0].init.signal.aborted);v="visible";await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));await settle();delete document.visibilityState;assert.equal(entry().unresolved,true);assert.equal(posts().length,1);});
test("전송 전 이탈 → 미확정이 아님",async()=>{fx.on("GET",csrf,deferred().promise);await start();await ev("pagehide");await act(async()=>hook.restoreVerifiedSession(WORKER));assert.equal(entry().unresolved,false);assert.equal(posts().length,0);});
test("미확정 재확인의 전송 전 이탈 → 선행 미확정 유지",async()=>{await unknown();fx.on("GET",csrf,deferred().promise);await start("retry");await ev("pagehide");await act(async()=>hook.restoreVerifiedSession(WORKER));assert.equal(entry().unresolved,true);});
test("이전 성공 재확인 중 이탈 → 성공 보존",async()=>{await success();fx.on("POST",url,deferred().promise);await start("retry");await ev("pagehide");await act(async()=>hook.restoreVerifiedSession(WORKER));assert.ok(entry().result);assert.equal(entry().phase,"success");});
test("보관 영수증 확인은 미확정을 성공으로 바꾸되 다른 시각의 성공을 덮지 않음",async()=>{await unknown();await act(async()=>hook.acceptReceipt(r,receipt));assert.ok(entry().result);assert.equal(entry().unresolved,false);await act(async()=>hook.acceptReceipt(r,{...receipt,withdrawnAt:"2027-01-01T00:00:00Z"}));assert.equal(entry().result.withdrawnAt,receipt.withdrawnAt);assert.equal(posts().length,1);});
