import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,deferred,flush,installDom,installFetch,json,lateIgnoringAbort,viteServer} from "./farm-login-support.mjs";
import {detail} from "./farm-app-history-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:Panel}=await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicationWithdrawalPanel.tsx");
const {useFarmApplicationWithdrawal}=await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmApplicationWithdrawal.ts");
const url="/api/farm/me/applications/1/withdrawal";
const request={applicationId:1,jobPostingId:10,workScheduleId:101,applicationRound:1};
const receipt={...request,status:"WITHDRAWN",withdrawnAt:"2026-12-03T01:02:03.123456Z"};
const preview={...request,title:"가상 지원 취소 공고",workDate:"2026-12-10",plannedStartAt:"2026-12-10T09:00:00",plannedEndAt:"2026-12-10T17:00:00",timeZone:"Asia/Seoul",canWithdraw:true,unavailableReason:null,asOf:"2026-12-03T01:00:00Z",receipt:null};
let fx,root,container,data,refreshing,changed,hook;
function Harness(){
 hook=useFarmApplicationWithdrawal(WORKER.id);
 const heading=React.useRef(null);
 return h("article",{className:"farm-application-detail"},h("h2",{ref:heading,tabIndex:-1},data.title),h(Panel,{memberId:WORKER.id,data,refreshing,actions:hook,focusReturn:heading,onChanged:()=>changed++}));
}
async function settle(){await act(async()=>{await flush(20);});}
async function render(){await act(async()=>root.render(h(Harness)));await settle();}
const button=text=>[...document.querySelectorAll("button")].find(x=>x.textContent===text);
async function click(text){const el=button(text);assert.ok(el,text);await act(async()=>el.click());await settle();}
const posts=()=>fx.calls.filter(c=>c.method==="POST");
beforeEach(async()=>{
 fx=installFetch();fx.always("GET","/api/farm/auth/me",()=>json(200,WORKER)).always("GET","/api/farm/auth/csrf",()=>json(200,CSRF)).always("GET",url,()=>json(200,preview));
 data=detail(1);refreshing=false;changed=0;container=document.createElement("div");document.body.append(container);root=createRoot(container);await render();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected,[]);});
test("사용자 확인 전 POST 없음, 모달 Tab·Shift Tab·Escape 및 호출 버튼 복원",async()=>{
 const trigger=button("이 날짜 지원 취소");trigger.focus();await click("이 날짜 지원 취소");
 const dialog=document.querySelector('[role="dialog"]');assert.ok(dialog);assert.equal(posts().length,0);assert.equal(container.inert,true);
 const [back,confirm]=dialog.querySelectorAll("button");confirm.focus();
 await act(async()=>confirm.dispatchEvent(new window.KeyboardEvent("keydown",{key:"Tab",bubbles:true,cancelable:true})));
 assert.equal(document.activeElement,back);
 await act(async()=>back.dispatchEvent(new window.KeyboardEvent("keydown",{key:"Tab",shiftKey:true,bubbles:true,cancelable:true})));
 assert.equal(document.activeElement,confirm);
 await act(async()=>confirm.dispatchEvent(new window.KeyboardEvent("keydown",{key:"Escape",bubbles:true,cancelable:true})));await settle();
 assert.equal(document.querySelector('[role="dialog"]'),null);assert.equal(document.activeElement,trigger);assert.equal(posts().length,0);assert.equal(container.inert,false);
});
test("재조회 시작은 확인창 준비를 폐기하지만 같은 지원의 이미 전송한 POST는 유지",async()=>{
 await click("이 날짜 지원 취소");
 const wait=deferred();fx.on("POST",url,()=>wait.promise);
 await click("이 날짜 지원 취소 확정");assert.equal(posts().length,1);
 const signal=posts()[0].init.signal;
 refreshing=true;await render();refreshing=false;data={...data};await render();
 assert.equal(signal.aborted,false);wait.resolve(json(200,receipt));await settle();
 assert.match(container.textContent,/지원 취소 완료/);assert.equal(changed,1);assert.equal(posts().length,1);
});
test("상세 세대가 바뀐 뒤 도착한 이전 준비 응답은 확인창을 열지 않음",async()=>{
 const wait=lateIgnoringAbort();fx.on("GET",url,()=>wait.promise);
 await click("이 날짜 지원 취소");
 data={...data,applicationStatus:"SELECTED",displayStatus:"CONFIRMED"};await render();
 wait.resolve(json(200,preview));await settle();
 assert.equal(document.querySelector('[role="dialog"]'),null);assert.equal(posts().length,0);
});
test("실패한 취소는 같은 지원으로 재확인하고 확인된 계정 변경 시 성공 결과 숨김",async()=>{
 fx.on("POST",url,json(503,{}));await click("이 날짜 지원 취소");await click("이 날짜 지원 취소 확정");
 assert.ok(button("같은 지원으로 취소 결과 확인"));
 fx.on("POST",url,json(200,receipt));await click("같은 지원으로 취소 결과 확인");
 assert.match(container.textContent,/지원 취소 완료/);assert.equal(changed,1);
 fx.on("POST",url,json(401,{}));await click("같은 지원으로 취소 결과 확인");
 assert.doesNotMatch(container.textContent,/지원 취소 완료/);assert.ok(button("로그인 상태 확인"));
 const count=posts().length;await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();
 assert.match(container.textContent,/지원 취소 완료/);assert.equal(posts().length,count);
});

// 아래는 검증자 보강(2026-12-03).
const T="이 날짜 지원 취소",C="이 날짜 지원 취소 확정",RETRY="같은 지원으로 취소 결과 확인",dlg=()=>document.querySelector('[role="dialog"]');
const prep=async()=>{await click(T);assert.ok(dlg());};
const confirmWith=async x=>{fx.on("POST",url,x);await click(C);};
const ev=async n=>{await act(async()=>{window.dispatchEvent(new window.Event(n));});await settle();};
test("확인창에 공고·날짜·시간대·회차 표시, 돌아가기는 POST 없음",async()=>{await prep();for(const x of[preview.title,"2026-12-10","09:00","17:00","Asia/Seoul","1회차"])assert.ok(dlg().textContent.includes(x),x);await click("돌아가기");assert.equal(dlg(),null);assert.equal(posts().length,0);});
test("준비 연속 클릭 → 조회 1회, 확정 연속 클릭 → POST 1회",async()=>{const b=button(T);await act(async()=>{b.click();b.click();});await settle();assert.equal(fx.calls.filter(c=>c.url===url).length,1);const d=deferred();fx.on("POST",url,d.promise);const c=button(C);await act(async()=>{c.click();c.click();});await settle();assert.equal(posts().length,1);d.resolve(json(200,receipt));await settle();assert.equal(changed,1);});
for(const [c,re]of[["APPLICATION_ALREADY_SELECTED",/이미 확정/],["SCHEDULE_STARTED",/시작 전까지만/],["SCHEDULE_REMOVED",/모집이 취소된/],["WORK_TERMS_UNAVAILABLE",/시작 시각을 확인할 수 없/]])test("준비 조회 "+c+" → 창 없이 이유와 재조회 버튼",async()=>{fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:c}));await click(T);assert.equal(dlg(),null);assert.match(container.textContent,re);assert.ok(button("최신 지원 상세 다시 조회"));assert.equal(posts().length,0);});
test("준비 조회 실패 → 창 없음, 다시 시도 가능",async()=>{fx.on("GET",url,json(500,{}));await click(T);assert.equal(dlg(),null);await prep();});
test("준비 조회에서 이미 취소됨 → 영수증 시각 표시·재조회, POST 없음",async()=>{fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"ALREADY_WITHDRAWN",receipt}));await click(T);assert.match(container.textContent,/지원 취소 완료/);assert.equal(changed,1);assert.equal(posts().length,0);});
test("새로고침 뒤 취소된 상세 → 기록 조회 GET으로만 결과 확인",async()=>{data=detail(1,{applicationStatus:"NOT_SELECTED",displayStatus:"NOT_SELECTED",notSelectedReasonCode:"WORKER_WITHDRAWN"});await render();assert.equal(button(T),undefined);fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"ALREADY_WITHDRAWN",receipt}));await click("지원 취소 기록 조회");assert.match(container.textContent,/지원 취소 완료/);assert.equal(posts().length,0);});
for(const [l,x]of[["선정됨",{applicationStatus:"SELECTED",displayStatus:"CONFIRMED"}],["과거 회차",{current:false}],["마감 미선정",{applicationStatus:"NOT_SELECTED",displayStatus:"NOT_SELECTED",notSelectedReasonCode:"RECRUITMENT_CLOSED"}],["약정 있음",{assignment:{assignmentId:1}}]])test(l+" → 취소 버튼 없음",async()=>{data=detail(1,x);await render();assert.equal(button(T),undefined);});
test("미확정 → 새 취소 버튼 없음, 재확인만 가능하고 전처리 404로 풀리지 않음",async()=>{await prep();await confirmWith(json(503,{}));assert.equal(button(T),undefined);fx.on("GET","/api/farm/auth/csrf",json(404,{}));await click(RETRY);assert.ok(button(RETRY));assert.equal(button(T),undefined);assert.equal(posts().length,1);});
test("다른 창이 이미 열려 있으면 준비하지 않음",async()=>{const o=document.createElement("div");o.setAttribute("role","dialog");o.setAttribute("aria-modal","true");document.body.append(o);const n=fx.calls.length;await click(T);assert.equal(fx.calls.length,n);o.remove();});
test("준비 중 다른 창이 열리면 겹쳐 열지 않음",async()=>{const d=deferred();fx.on("GET",url,d.promise);await click(T);const o=document.createElement("div");o.setAttribute("role","dialog");o.setAttribute("aria-modal","true");document.body.append(o);d.resolve(json(200,preview));await settle();assert.equal(document.querySelectorAll('[role="dialog"]').length,1);o.remove();});
for(const n of["blur","pagehide"]){test("준비 중 "+n+" → 늦은 응답이 창을 열지 않음",async()=>{const d=lateIgnoringAbort();fx.on("GET",url,d.promise);await click(T);await ev(n);d.resolve(json(200,preview));await settle();await ev("focus");assert.equal(dlg(),null);});
 test("확인창 열린 채 "+n+" → 창 닫힘, 복귀 뒤 자동 창·POST 없음",async()=>{await prep();await ev(n);assert.equal(dlg(),null);assert.equal(container.inert,false);await ev("focus");assert.equal(dlg(),null);assert.equal(posts().length,0);});}
test("확인창이 열린 채 재조회 → 창 닫힘",async()=>{await prep();refreshing=true;await render();assert.equal(dlg(),null);assert.equal(container.inert,false);});
test("전송 중 blur·focus → POST 유지, 성공 표시·재조회 1회",async()=>{await prep();const d=deferred();fx.on("POST",url,d.promise);await click(C);await ev("blur");await ev("focus");assert.equal(posts()[0].init.signal.aborted,false);d.resolve(json(200,receipt));await settle();assert.match(container.textContent,/지원 취소 완료/);assert.equal(changed,1);});
test("패널 해제 → 전송 중 POST 중단",async()=>{await prep();fx.on("POST",url,deferred().promise);await click(C);await act(async()=>root.render(null));assert.equal(posts()[0].init.signal.aborted,true);});
test("성공 뒤 초점이 패널 안에 남음",async()=>{button(T).focus();await prep();await confirmWith(json(200,receipt));assert.ok(container.querySelector(".farm-application-withdrawal").contains(document.activeElement));});
test("[회귀 W-4] 미확정이 된 뒤에도 초점이 패널 안에 남음",async()=>{button(T).focus();await prep();await confirmWith(json(503,{}));assert.ok(container.querySelector(".farm-application-withdrawal").contains(document.activeElement),"초점이 문서 바깥(body)으로 빠짐");});
test("화면·주소·저장소에 토큰이 남지 않음",async()=>{await prep();await confirmWith(json(200,receipt));assert.ok(!document.body.innerHTML.includes(CSRF.token));assert.equal(localStorage.length+sessionStorage.length,0);});
// 기능 안내: "정의된 409는 ... 최신 상세 재조회로 안내한다."
test("[회귀 W-3] 확정 뒤 409(선정됨) → 이유와 최신 상세 재조회 버튼",async()=>{await prep();await confirmWith(json(409,{code:"APPLICATION_ALREADY_SELECTED"}));assert.match(container.textContent,/이미 확정/);assert.equal(posts().length,1);assert.ok(button("최신 지원 상세 다시 조회"),"재조회 안내 버튼");});
test("[회귀 W-5] 준비 조회 오류는 상세 재조회 성공 뒤 남지 않음",async()=>{fx.on("GET",url,json(500,{}));await click(T);assert.ok(container.querySelector("[role=alert]"));refreshing=true;await render();refreshing=false;data={...data};await render();assert.ok(!container.querySelector("[role=alert]"),"이전 조회 오류가 남음");});

test("[회귀 W-4] 미확정 응답 대기 중 사용자가 옮긴 초점을 뺏지 않음", async () => {
  const outside=document.createElement("button");outside.textContent="별도 조작";document.body.append(outside);
  try {
    await prep();const pending=deferred();fx.on("POST",url,pending.promise);await click(C);
    outside.focus();pending.resolve(json(503,{}));await settle();
    assert.equal(document.activeElement,outside);
  } finally { outside.remove(); }
});

// W-1~W-5 재검증 보강(검증자 작성, 2026-12-03).
const REFETCH="최신 지원 상세 다시 조회",panelEl=()=>container.querySelector(".farm-application-withdrawal"),inPanel=()=>panelEl().contains(document.activeElement);
const refetch=async(next={})=>{refreshing=true;await render();refreshing=false;data={...data,...next};await render();};
const withOutside=async run=>{const o=document.createElement("button");document.body.append(o);try{await run(o);}finally{o.remove();}};
test("[W-2 보강] timeZone null 취소 불가 → 창 없이 이유와 재조회 버튼, POST 없음",async()=>{fx.on("GET",url,json(200,{...preview,timeZone:null,canWithdraw:false,unavailableReason:"WORK_TERMS_UNAVAILABLE"}));await click(T);assert.equal(dlg(),null);assert.match(container.textContent,/시작 시각을 확인할 수 없/);assert.ok(!container.querySelector("[role=alert]"));assert.ok(button(REFETCH));assert.equal(posts().length,0);});
test("[W-2 보강] timeZone null인데 취소 가능 → 창 없이 오류, POST 없음",async()=>{fx.on("GET",url,json(200,{...preview,timeZone:null}));await click(T);assert.equal(dlg(),null);assert.ok(container.querySelector("[role=alert]"));assert.equal(posts().length,0);});
for(const [st,c]of[[409,"APPLICATION_ALREADY_SELECTED"],[409,"SCHEDULE_STARTED"],[409,"SCHEDULE_REMOVED"],[409,"APPLICATION_NOT_PENDING"],[400,null],[404,null]])test("[W-3 보강] POST "+st+" "+c+" → 재조회 버튼이 상세만 다시 부르고 POST는 늘지 않음",async()=>{await prep();await confirmWith(json(st,c?{code:c}:{}));const b=button(REFETCH);assert.ok(b&&!b.disabled);assert.equal(button(RETRY),undefined,"확정 거절은 미확정이 아님");await click(REFETCH);assert.equal(changed,1);assert.equal(posts().length,1);assert.equal(dlg(),null);});
test("[W-3 보강] 거절 뒤 재조회에서 선정됨 → 취소 버튼 없음, 이유 유지",async()=>{await prep();await confirmWith(json(409,{code:"APPLICATION_ALREADY_SELECTED"}));await refetch({applicationStatus:"SELECTED",displayStatus:"CONFIRMED"});assert.equal(button(T),undefined);assert.match(container.textContent,/이미 확정/);assert.equal(posts().length,1);});
test("[W-3 보강] 거절 뒤 재조회에서도 대기 → 새 조회와 확인창을 거쳐야만 두 번째 POST",async()=>{await prep();await confirmWith(json(404,{}));await refetch();await prep();assert.equal(posts().length,1);await confirmWith(json(200,receipt));assert.equal(posts().length,2);assert.match(container.textContent,/지원 취소 완료/);});
for(const [l,reply]of[["409",()=>json(409,{code:"SCHEDULE_STARTED"})],["404",()=>json(404,{})],["500",()=>json(500,{})],["통신 오류",()=>new TypeError("x")]]){
 test("[W-4 보강] "+l+" 뒤 초점이 패널 안",async()=>{button(T).focus();await prep();await confirmWith(reply());assert.ok(inPanel());});
 test("[W-4 보강] "+l+" 대기 중 밖으로 옮긴 초점 유지",()=>withOutside(async o=>{await prep();const d=deferred();fx.on("POST",url,d.promise);await click(C);o.focus();const x=reply();if(x instanceof Error)d.reject(x);else d.resolve(x);await settle();assert.ok(document.activeElement===o);}));
}
test("[W-4 보강] 재확인 실패·성공 뒤에도 초점이 패널 안, 밖으로 옮기면 유지",()=>withOutside(async o=>{await prep();await confirmWith(json(503,{}));button(RETRY).focus();fx.on("POST",url,json(503,{}));await click(RETRY);assert.ok(inPanel());const d=deferred();fx.on("POST",url,d.promise);await click(RETRY);o.focus();d.resolve(json(200,receipt));await settle();assert.ok(document.activeElement===o);assert.match(container.textContent,/지원 취소 완료/);}));
test("[W-4 보강] 화면이 숨겨져 중단된 요청은 초점을 가져오지 않음",()=>withOutside(async o=>{await prep();const d=lateIgnoringAbort();fx.on("POST",url,d.promise);await click(C);o.focus();await ev("blur");d.resolve(json(200,receipt));await settle();assert.ok(document.activeElement===o);assert.doesNotMatch(container.textContent,/지원 취소 완료/);}));
test("[W-5 보강] 재조회 중(끝나기 전)에는 오류 유지, 성공하면 제거, 그 뒤 준비 가능",async()=>{fx.on("GET",url,json(500,{}));await click(T);refreshing=true;await render();assert.ok(container.querySelector("[role=alert]"));refreshing=false;data={...data};await render();assert.ok(!container.querySelector("[role=alert]"));await prep();assert.equal(posts().length,0);});
test("[W-5 보강] 재조회가 실패해 refreshing이 유지되면 오류도 유지",async()=>{fx.on("GET",url,json(500,{}));await click(T);refreshing=true;await render();await render();assert.ok(container.querySelector("[role=alert]"));assert.ok(button(REFETCH));});
test("[W-5 보강] 부모 재조회 성공은 준비 오류만 정리하고 미확정 POST 기록은 유지",async()=>{await prep();await confirmWith(json(503,{}));await refetch();assert.ok(button(RETRY));assert.ok(container.querySelector("[role=alert]"));assert.equal(posts().length,1);});
test("[W-5 보강] 부모 재조회 뒤 도착한 이전 준비 실패는 오류를 되살리지 않음",async()=>{const d=lateIgnoringAbort();fx.on("GET",url,()=>d.promise);await click(T);await refetch();d.resolve(json(500,{}));await settle();assert.ok(!container.querySelector("[role=alert]"));});
// 키보드로 재조회 버튼을 누른 뒤: 버튼이 사라져도 초점이 문서 처음으로 빠지면 안 된다.
test("[회귀 W-6] 준비 오류 → 재조회 버튼(초점) → 성공해 버튼이 사라짐: 초점이 패널 안에 남음",async()=>{fx.on("GET",url,json(500,{}));await click(T);button(REFETCH).focus();await click(REFETCH);await refetch();assert.ok(!button(REFETCH));assert.ok(inPanel(),"초점이 body로 빠짐");});
test("[회귀 W-6] 취소 불가 안내 → 재조회 버튼(초점) → 버튼이 사라짐: 초점이 패널 안에 남음",async()=>{fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"SCHEDULE_STARTED"}));await click(T);button(REFETCH).focus();await click(REFETCH);await refetch();assert.ok(!button(REFETCH));assert.ok(inPanel(),"초점이 body로 빠짐");});

test("[회귀 W-6] 재조회 중 다른 곳으로 이동한 초점은 유지",async()=>{
 fx.on("GET",url,json(500,{}));await click(T);button(REFETCH).focus();await click(REFETCH);
 const outside=document.createElement("button");outside.textContent="다른 조작";document.body.append(outside);
 try{outside.focus();await refetch();assert.equal(document.activeElement,outside);assert.equal(posts().length,0);}finally{outside.remove();}
});
test("[회귀 W-6] 재조회 버튼에 초점이 없었다면 초점을 옮기지 않음",async()=>{
 fx.on("GET",url,json(500,{}));await click(T);await click(REFETCH);await refetch();assert.equal(document.activeElement,document.body);assert.equal(posts().length,0);
});
// W-6 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const UNABLE=code=>json(200,{...preview,canWithdraw:false,unavailableReason:code});
const CASES=[["준비 오류",()=>json(500,{})],["취소 불가",()=>UNABLE("SCHEDULE_STARTED")]];
for(const [l,reply] of CASES){
 const ready=async()=>{fx.on("GET",url,reply());await click(T);button(REFETCH).focus();await click(REFETCH);};
 test("[W-6 보강] "+l+": 재조회 대기 중 버튼이 남아 있으면 초점도 그대로, 성공하면 패널로 한 번만 이동·POST 없음",async()=>{await ready();const b=button(REFETCH);refreshing=true;await render();await render();if(b.isConnected)assert.equal(document.activeElement,b);else assert.ok(inPanel());const n=changed;refreshing=false;data={...data};await render();assert.ok(!button(REFETCH));assert.ok(inPanel());assert.equal(changed,n);assert.equal(posts().length,0);});
 test("[W-6 보강] "+l+": 재조회 실패(버튼 유지) → 다시 눌러 성공해도 초점이 패널 안",async()=>{await ready();refreshing=true;await render();refreshing=false;await render();if(!button(REFETCH)){assert.ok(inPanel());return;}assert.equal(document.activeElement,button(REFETCH));await click(REFETCH);await refetch();assert.ok(inPanel());});
 test("[W-6 보강] "+l+": 복원 뒤 사용자가 옮긴 초점을 다음 재조회가 다시 가져가지 않음",()=>withOutside(async o=>{await ready();await refetch();assert.ok(inPanel());o.focus();await refetch();await render();assert.equal(document.activeElement,o);}));
 test("[W-6 보강] "+l+": 대기 중 패널 안 다른 버튼으로 옮긴 초점 유지",async()=>{await ready();button(T).focus();await refetch();assert.equal(document.activeElement,button(T));});
 test("[W-6 보강] "+l+": 대기 중 문서 숨김 → 늦은 성공이 초점을 가져오지 않고 복귀 뒤에도 예약이 남지 않음",async()=>{await ready();Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));await refetch();assert.equal(document.activeElement,document.body);}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}
  await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));await settle();await refetch();assert.equal(document.activeElement,document.body);assert.equal(posts().length,0);});
 test("[W-6 보강] "+l+": 대기 중 세션 차단 → 자료 숨김, 복구 뒤 초점 이동·POST 없음",async()=>{await ready();fx.on("GET","/api/farm/auth/me",json(401,{}));await ev("focus");assert.ok(button("로그인 상태 확인"));await refetch();assert.equal(document.activeElement,document.body);await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();await refetch();assert.equal(document.activeElement,document.body);assert.equal(posts().length,0);});
}
test("[W-6 보강] POST 거절 안내의 재조회 버튼은 성공 뒤에도 남고 초점 유지, POST 추가 없음",async()=>{await prep();await confirmWith(json(404,{}));button(REFETCH).focus();await click(REFETCH);await refetch();assert.equal(document.activeElement,button(REFETCH));assert.equal(posts().length,1);});
test("[회귀 W-7] 이미 선정됨 안내 → 재조회(초점)에서 선정 확정 → 패널 전체가 사라져도 초점이 body로 빠지지 않아야 함",async()=>{fx.on("GET",url,UNABLE("APPLICATION_ALREADY_SELECTED"));await click(T);button(REFETCH).focus();await click(REFETCH);await refetch({applicationStatus:"SELECTED",displayStatus:"CONFIRMED"});assert.equal(button(T),undefined);assert.equal(posts().length,0);assert.equal(document.activeElement,container.querySelector(".farm-application-detail h2"),"상세 제목으로 복원");});

test("[회귀 W-7] 패널 전체가 사라져도 사용자가 옮긴 초점 유지",async()=>{
 fx.on("GET",url,UNABLE("APPLICATION_ALREADY_SELECTED"));await click(T);button(REFETCH).focus();await click(REFETCH);
 await withOutside(async outside=>{outside.focus();await refetch({applicationStatus:"SELECTED",displayStatus:"CONFIRMED"});assert.equal(document.activeElement,outside);});
 assert.equal(posts().length,0);
});
test("[회귀 W-7] 상세 제목 복원 뒤 추가 재조회가 다시 초점을 가져가지 않음",async()=>{
 fx.on("GET",url,UNABLE("APPLICATION_ALREADY_SELECTED"));await click(T);button(REFETCH).focus();await click(REFETCH);
 await refetch({applicationStatus:"SELECTED",displayStatus:"CONFIRMED"});assert.equal(document.activeElement,container.querySelector(".farm-application-detail h2"));
 await withOutside(async outside=>{outside.focus();await refetch();assert.equal(document.activeElement,outside);});assert.equal(posts().length,0);
});

test("[회귀 W-7] 외부 요소로 옮겼다 초점을 풀어도 상세 제목으로 강제 복원하지 않음",async()=>{
 fx.on("GET",url,UNABLE("APPLICATION_ALREADY_SELECTED"));await click(T);button(REFETCH).focus();await click(REFETCH);
 await withOutside(async outside=>{outside.focus();outside.blur();await refetch({applicationStatus:"SELECTED",displayStatus:"CONFIRMED"});assert.equal(document.activeElement,document.body);});assert.equal(posts().length,0);
});

// W-7 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const SELECTED={applicationStatus:"SELECTED",displayStatus:"CONFIRMED"},title7=()=>container.querySelector(".farm-application-detail h2");
const focusLog=()=>{const seen=[],on=e=>seen.push(e.target);document.addEventListener("focusin",on);return{seen,stop:()=>document.removeEventListener("focusin",on)};};
const start7=async(reply=()=>UNABLE("APPLICATION_ALREADY_SELECTED"),focus=true)=>{fx.on("GET",url,reply());await click(T);if(focus)button(REFETCH).focus();await click(REFETCH);};
const finish7=async(next=SELECTED)=>{refreshing=false;data={...data,...next};await render();};
const loading7=async()=>{refreshing=true;await render();};
for(const [l,reply] of [["이미 선정됨",()=>UNABLE("APPLICATION_ALREADY_SELECTED")],["준비 오류",()=>json(500,{})]]){
 test("[W-7 보강] "+l+": 재조회 시작·추가 렌더 → 선정 응답 → 제목으로 정확히 한 번",async()=>{await start7(reply);const n=changed;await loading7();await render();assert.ok(inPanel());const log=focusLog();try{await finish7();await render();assert.equal(panelEl(),null);assert.equal(document.activeElement,title7());assert.deepEqual(log.seen,[title7()]);}finally{log.stop();}assert.equal(changed,n);assert.equal(posts().length,0);});
 test("[W-7 보강] "+l+": 재조회 실패 유지 뒤 성공으로 패널 제거 → 제목, POST·추가 재조회 없음",async()=>{await start7(reply);const n=changed;await loading7();data={...data};await render();assert.ok(inPanel());await finish7();assert.equal(document.activeElement,title7());assert.equal(changed,n);assert.equal(posts().length,0);});
 test("[W-7 보강] "+l+": 마우스 재조회로 패널 제거 → 초점 이동 없음",async()=>{await start7(reply,false);const log=focusLog();try{await loading7();await finish7();assert.deepEqual(log.seen,[]);assert.equal(document.activeElement,document.body);}finally{log.stop();}});
 test("[W-7 보강] "+l+": 재조회 시작 뒤 옮긴 초점 유지, 옮겼다 풀어도 복원 없음",()=>withOutside(async o=>{await start7(reply);await loading7();o.focus();o.blur();const log=focusLog();try{await finish7();assert.deepEqual(log.seen,[]);assert.equal(document.activeElement,document.body);}finally{log.stop();}}));
 for(const n of ["blur","pagehide"])test("[W-7 보강] "+l+": 대기 중 "+n+" → 예약 폐기",async()=>{await start7(reply);await loading7();document.activeElement.blur();await act(async()=>{window.dispatchEvent(new window.Event(n));});const log=focusLog();try{await finish7();assert.deepEqual(log.seen,[]);}finally{log.stop();}});
 test("[W-7 보강] "+l+": 대기 중 숨김 → 늦은 응답·복귀 뒤에도 이동 없음",async()=>{await start7(reply);await loading7();const log=focusLog();Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));await finish7();assert.deepEqual(log.seen,[]);}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}try{await act(async()=>document.dispatchEvent(new window.Event("visibilitychange")));await settle();await render();assert.deepEqual(log.seen,[]);}finally{log.stop();}});
 test("[W-7 보강] "+l+": 대기 중 다른 지원으로 바뀜 → 예약 폐기",async()=>{await start7(reply);await loading7();const log=focusLog();try{document.activeElement.blur();data=detail(2,SELECTED);await finish7();assert.equal(panelEl(),null);assert.deepEqual(log.seen,[]);}finally{log.stop();}});
 test("[W-7 보강] "+l+": 대기 중 세션 차단 → 복구 뒤 선정 응답에도 이동·POST 없음",async()=>{await start7(reply);await loading7();fx.on("GET","/api/farm/auth/me",json(401,{}));await ev("focus");assert.ok(button("로그인 상태 확인"));document.activeElement.blur();const log=focusLog();try{await act(async()=>hook.restoreVerifiedSession(WORKER));await settle();await finish7();assert.equal(panelEl(),null);assert.deepEqual(log.seen,[]);}finally{log.stop();}assert.equal(posts().length,0);});
 test("[W-7 보강] "+l+": 지원 취소 응답이면 패널이 남아 W-6대로 패널 유지",async()=>{await start7(reply);await loading7();await finish7({applicationStatus:"NOT_SELECTED",displayStatus:"NOT_SELECTED",notSelectedReasonCode:"WORKER_WITHDRAWN"});assert.ok(panelEl());assert.equal(document.activeElement,panelEl());});
 test("[W-7 보강] "+l+": 제목 복원 뒤 초점을 풀면 다음 재조회가 가져가지 않음",async()=>{await start7(reply);await loading7();await finish7();assert.equal(document.activeElement,title7());document.activeElement.blur();await refetch();await refetch({applicationStatus:"PENDING",displayStatus:"PENDING"});await refetch(SELECTED);assert.equal(document.activeElement,document.body);assert.equal(posts().length,0);});
}
test("[W-7 보강] POST 선정 거절(기록 있음) → 선정 응답에도 패널·이유·버튼 초점 유지, POST 1회",async()=>{await prep();await confirmWith(json(409,{code:"APPLICATION_ALREADY_SELECTED"}));button(REFETCH).focus();await click(REFETCH);await loading7();await finish7();assert.ok(panelEl());assert.equal(document.activeElement,button(REFETCH));assert.equal(posts().length,1);});
test("[W-7 보강] 패널 해제 뒤 다시 열어도 예약이 남지 않음",async()=>{await start7();await loading7();document.activeElement.blur();await act(async()=>root.render(null));refreshing=false;data={...data,...SELECTED};const log=focusLog();try{await render();assert.deepEqual(log.seen,[]);}finally{log.stop();}});
