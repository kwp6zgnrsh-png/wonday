// App → 내 지원 상세 → 선정 전 지원 취소 → 동일 상세 재조회. HTTP는 전부 모의한다.
import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,byText,click,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
import {LIST_URL,detail as postingDetail,page as postingPage,posting} from "./farm-job-support.mjs";
import {DETAIL,LIST,SUMMARY_URL,detail,item,page} from "./farm-app-history-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/app/App.tsx");
const {agriworkName}=await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const url="/api/farm/me/applications/1/withdrawal";
const receipt={applicationId:1,jobPostingId:10,workScheduleId:101,applicationRound:1,status:"WITHDRAWN",withdrawnAt:"2026-12-03T01:02:03.123456Z"};
const preview={applicationId:1,jobPostingId:10,workScheduleId:101,applicationRound:1,title:"[가상] 사과 수확 1",workDate:"2026-12-10",plannedStartAt:"2026-12-10T09:00:00",plannedEndAt:"2026-12-10T17:00:00",timeZone:"Asia/Seoul",canWithdraw:true,unavailableReason:null,asOf:"2026-12-03T01:00:00Z",receipt:null};
let fx,root,container,withdrawn;
const background=[/^GET https:\/\/api\.open-meteo\.com\//,/^GET \/api\/insurance\/auth\/me$/];
async function settle(){await act(async()=>{await flush(24);});}
async function press(el){assert.ok(el,"누를 요소");await act(async()=>click(el));await settle();}
beforeEach(async()=>{
 localStorage.clear();sessionStorage.clear();withdrawn=false;fx=installFetch();
 fx.always("GET","/api/farm/auth/me",()=>json(200,WORKER)).always("GET","/api/farm/auth/csrf",()=>json(200,CSRF))
  .always("GET",LIST_URL(),()=>json(200,postingPage([posting(1)])))
  // PR #133 CI: main에 합쳐진 찜 조회를 명시적으로 모의한다. 예상 밖 요청 검사는 그대로 유지한다.
  .always("GET","/api/farm/me/favorites/summary",()=>json(200,{totalCount:0}))
  .always("GET","/api/farm/me/favorites/status?postingIds=1",()=>json(200,{items:[{jobPostingId:1,available:true,favorite:false,version:0,favoritedAt:null,updatedAt:null}]}))
  .always("GET",SUMMARY_URL,()=>json(200,{totalCount:1}))
  .always("GET","/api/farm/me/salary-account",()=>json(200,{registered:false,bankCode:null,maskedAccountNumber:null,accountHolderName:null,version:0}))
  .always("GET",LIST(),()=>json(200,page([item(1,withdrawn?{applicationStatus:"NOT_SELECTED",displayStatus:"NOT_SELECTED",notSelectedReasonCode:"WORKER_WITHDRAWN"}:{})])))
  .always("GET",DETAIL(1),()=>json(200,detail(1,withdrawn?{applicationStatus:"NOT_SELECTED",displayStatus:"NOT_SELECTED",notSelectedReasonCode:"WORKER_WITHDRAWN"}:{})))
  .always("GET",url,()=>json(200,withdrawn?{...preview,canWithdraw:false,unavailableReason:"ALREADY_WITHDRAWN",receipt}:preview))
  .always("POST",url,()=>{withdrawn=true;return json(200,receipt);})
  .always("GET","/api/farm/job-postings/10",()=>json(200,postingDetail(10)));
 container=document.createElement("div");document.body.append(container);root=createRoot(container);
 await act(async()=>root.render(h(App)));await settle();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected.filter(u=>!background.some(p=>p.test(u))),[]);});
test("실제 내 지원 위치 유지·취소 표시·목록 재조회, 재확인은 새 지원을 변경하지 않음",async()=>{
 await press(byText(container,".studio-links button",agriworkName));
 await press(byText(container,".bottom-nav button","내 근무"));
 await press(container.querySelector(".farm-work-summary"));
 const host=container.querySelector(".farm-application-detail");
 const past=byText(host,"button","과거 지원 회차 보기"),trigger=byText(host,"button","이 날짜 지원 취소");
 assert.ok(trigger);assert.ok(past);assert.ok(trigger.compareDocumentPosition(past)&Node.DOCUMENT_POSITION_FOLLOWING);
 await press(trigger);assert.equal(fx.calls.filter(c=>c.method==="POST").length,0);
 await press(byText(document,"button","이 날짜 지원 취소 확정"));
 assert.equal(container.querySelector(".farm-application-detail"),host,"정상 재조회 동안 같은 상세 DOM 유지");
 assert.match(host.textContent,/지원 취소 완료/);
 assert.ok(fx.calls.filter(c=>c.url===LIST()).length>=2,"현재 목록도 다시 조회");
 assert.match(host.querySelector(".badge").textContent,/지원 취소/);
 await press(byText(host,"button","같은 지원으로 취소 결과 확인"));
 assert.deepEqual(fx.calls.filter(c=>c.method==="POST").map(c=>c.url),[url,url]);
 assert.match(host.textContent,/지원 취소 완료/);
});

// 아래는 검증자 보강(2026-12-03).
const posts=()=>fx.calls.filter(c=>c.method==="POST"&&c.url===url),host=()=>container.querySelector(".farm-application-detail"),ev=async n=>{await act(async()=>{window.dispatchEvent(new window.Event(n));});await settle();};
async function open(){await press(byText(container,".studio-links button",agriworkName));await press(byText(container,".bottom-nav button","내 근무"));await press(container.querySelector(".farm-work-summary"));assert.ok(host());}
async function confirm(reply){if(reply)fx.on("POST",url,reply);await press(byText(host(),"button","이 날짜 지원 취소"));await press(byText(document,"button","이 날짜 지원 취소 확정"));}
test("취소 뒤 목록 카드도 '지원 취소'로 표시, 미선정으로 표시하지 않음",async()=>{await open();await confirm();const badge=container.querySelector(".farm-server-application-card .badge").textContent;assert.match(badge,/지원 취소/);assert.doesNotMatch(container.querySelector(".farm-server-application-card").textContent,/미선정/);});
test("전송 중 포커스 이동·상세 재조회 → POST 유지, 성공 반영",async()=>{await open();let done;const wait=new Promise(x=>done=x);await confirm(wait);await ev("blur");await ev("focus");assert.equal(posts()[0].init.signal.aborted,false);withdrawn=true;done(json(200,receipt));await settle();assert.match(host().textContent,/지원 취소 완료/);assert.equal(posts().length,1);});
test("전송 중 목록으로 이탈 → 중단, 돌아오면 미확정·자동 POST 없음",async()=>{await open();await confirm(new Promise(()=>{}));await press(byText(container,"button","지원 목록으로"));assert.equal(posts()[0].init.signal.aborted,true);await press(container.querySelector(".farm-work-summary"));assert.ok(byText(host(),"button","같은 지원으로 취소 결과 확인"));assert.equal(byText(host(),"button","이 날짜 지원 취소"),undefined);assert.equal(posts().length,1);});
test("상세 재조회 실패 → 취소 결과와 상세가 남고 다시 조회 가능",async()=>{await open();await confirm(()=>{withdrawn=true;fx.on("GET",DETAIL(1),json(500,{}));return json(200,receipt);});assert.ok(host());assert.match(host().textContent,/지원 취소 완료/);});
for(const [l,m]of[["다른 회원",{...WORKER,id:WORKER.id+1}],["로그아웃",null]])test("미확정 뒤 "+l+" 확인 → 상세·결과 숨김",async()=>{await open();await confirm(json(503,{}));fx.on("GET","/api/farm/auth/me",m?json(200,m):json(401,{}));await ev("focus");assert.doesNotMatch(container.textContent,/취소 결과 확인|지원 취소됐을/);assert.equal(posts().length,1);});
test("취소 401 → 로그인 확인 → 같은 회원 복구 뒤 결과·자동 POST 없음",async()=>{await open();await confirm();fx.on("POST",url,json(401,{}));await press(byText(host(),"button","같은 지원으로 취소 결과 확인"));assert.doesNotMatch(container.textContent,/지원 취소 완료/);await press(byText(container,"button","로그인 상태 확인"));if(!host()){if(!container.querySelector(".farm-work-summary"))await press(byText(container,".bottom-nav button","내 근무"));await press(container.querySelector(".farm-work-summary"));}assert.match(host().textContent,/지원 취소 완료/);assert.equal(posts().length,2);});
test("409 선정 → 근무 취소로 바뀌지 않고 POST는 취소 경로 1회뿐",async()=>{await open();await confirm(json(409,{code:"APPLICATION_ALREADY_SELECTED"}));assert.match(host().textContent,/이미 확정/);assert.deepEqual(fx.calls.filter(c=>c.method!=="GET").map(c=>c.url),[url]);});

// W-1~W-5 재검증 보강(검증자 작성, 2026-12-03).
const REFETCH="최신 지원 상세 다시 조회",detailGets=()=>fx.calls.filter(c=>c.url===DETAIL(1)).length;
test("[W-3 보강] 409 → 재조회 버튼 → 실제 상세·목록 GET, POST 추가 없음",async()=>{await open();await confirm(json(409,{code:"APPLICATION_ALREADY_SELECTED"}));const n=detailGets();await press(byText(host(),"button",REFETCH));assert.ok(detailGets()>n);assert.equal(posts().length,1);assert.ok(host());});
test("[W-5 보강] 준비 500 → 상세 재조회 성공 → 오류 제거, 다시 준비 가능",async()=>{await open();fx.on("GET",url,json(500,{}));await press(byText(host(),"button","이 날짜 지원 취소"));const p=()=>host().querySelector(".farm-application-withdrawal");assert.ok(p().querySelector("[role=alert]"));await press(byText(host(),"button",REFETCH));assert.ok(!p().querySelector("[role=alert]"));await press(byText(host(),"button","이 날짜 지원 취소"));assert.ok(document.querySelector('[role="dialog"]'));assert.equal(posts().length,0);});
test("[W-5 보강] 준비 500 → 상세 재조회도 500 → 준비 오류 유지, 다음 성공에서 제거",async()=>{await open();fx.on("GET",url,json(500,{}));await press(byText(host(),"button","이 날짜 지원 취소"));const p=()=>host().querySelector(".farm-application-withdrawal");fx.on("GET",DETAIL(1),json(500,{}));await press(byText(host(),"button",REFETCH));assert.ok(p().querySelector("[role=alert]"),"실패한 재조회가 오류를 지움");await press(byText(host(),"button",REFETCH));assert.ok(!p().querySelector("[role=alert]"));assert.equal(posts().length,0);});
test("[W-2 보강] 시간대 없는 기존 공고 → 취소 불가 이유 표시, POST 없음",async()=>{await open();fx.on("GET",url,json(200,{...preview,timeZone:null,canWithdraw:false,unavailableReason:"WORK_TERMS_UNAVAILABLE"}));await press(byText(host(),"button","이 날짜 지원 취소"));assert.match(host().textContent,/시작 시각을 확인할 수 없/);assert.equal(posts().length,0);});
test("[W-4 보강] 미확정 뒤 초점이 패널 안",async()=>{await open();byText(host(),"button","이 날짜 지원 취소").focus();await confirm(json(503,{}));assert.ok(host().querySelector(".farm-application-withdrawal").contains(document.activeElement));});

for(const moved of [false,true])test("[회귀 W-7 App] 재조회 시작 후 선정 응답으로 패널 제거: "+(moved?"사용자 초점 유지":"상세 제목 복원"),async()=>{
 await open();fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"APPLICATION_ALREADY_SELECTED"}));
 await press(byText(host(),"button","이 날짜 지원 취소"));
 const reload=byText(host(),"button",REFETCH);reload.focus();let done;
 fx.on("GET",DETAIL(1),()=>new Promise(r=>{done=r;}));await press(reload);
 const outside=document.createElement("button");outside.textContent="다른 조작";document.body.append(outside);
 try{
  if(moved)outside.focus();done(json(200,detail(1,{applicationStatus:"SELECTED",displayStatus:"CONFIRMED"})));await settle();
  assert.equal(host().querySelector(".farm-application-withdrawal"),null);
  assert.equal(document.activeElement,moved?outside:host().querySelector("h2"));assert.equal(posts().length,0);
 }finally{outside.remove();}
});
test("[회귀 W-7 App] 복원 대기 중 다른 회원 확인은 이전 상세·예약을 숨김",async()=>{
 await open();fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"APPLICATION_ALREADY_SELECTED"}));
 await press(byText(host(),"button","이 날짜 지원 취소"));let done;
 fx.on("GET",DETAIL(1),()=>new Promise(r=>{done=r;}));const reload=byText(host(),"button",REFETCH);reload.focus();await press(reload);
 const title=host().querySelector("h2");fx.on("GET","/api/farm/auth/me",json(200,{...WORKER,id:WORKER.id+1}));await ev("focus");
 done(json(200,detail(1,{applicationStatus:"SELECTED",displayStatus:"CONFIRMED"})));await settle();
 assert.notEqual(document.activeElement,title);assert.equal(host(),null);assert.equal(posts().length,0);
});

// W-7 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const SELECTED_DETAIL=()=>json(200,detail(1,{applicationStatus:"SELECTED",displayStatus:"CONFIRMED"})),panel7=()=>container.querySelector(".farm-application-withdrawal"),title7=()=>host()?.querySelector("h2");
const focusLog=()=>{const seen=[],on=e=>seen.push(e.target);document.addEventListener("focusin",on);return{seen,stop:()=>document.removeEventListener("focusin",on)};};
async function waiting7(focus=true){await open();fx.on("GET",url,json(200,{...preview,canWithdraw:false,unavailableReason:"APPLICATION_ALREADY_SELECTED"}));await press(byText(host(),"button","이 날짜 지원 취소"));const b=byText(host(),"button",REFETCH);if(focus)b.focus();let done;fx.on("GET",DETAIL(1),()=>new Promise(r=>{done=r;}));await press(b);assert.equal(b.isConnected,false,"재조회 시작에 버튼 제거");return async r=>{done(r);await settle();};}
test("[W-7 App 보강] 패널 → 같은 상세 제목으로 정확히 한 번, 이후 세션 확인·재조회가 다시 가져가지 않음, POST 없음",async()=>{
 const done=await waiting7(),h2=title7();assert.equal(document.activeElement,panel7());const log=focusLog();
 try{await done(SELECTED_DETAIL());assert.equal(panel7(),null);assert.equal(title7(),h2,"같은 제목 요소");assert.equal(document.activeElement,h2);assert.deepEqual(log.seen,[h2]);h2.blur();await ev("focus");await settle();assert.deepEqual(log.seen,[h2]);}finally{log.stop();}
 assert.equal(posts().length,0);
});
test("[W-7 App 보강] 재조회 뒤에도 대기 상태 → 패널 초점 유지(W-6), POST 없음",async()=>{const done=await waiting7();await done(json(200,detail(1)));assert.ok(panel7());assert.equal(document.activeElement,panel7());assert.equal(posts().length,0);});
test("[W-7 App 보강] 마우스 재조회 → 패널이 사라져도 초점 이동 없음",async()=>{const done=await waiting7(false),log=focusLog();try{await done(SELECTED_DETAIL());assert.equal(panel7(),null);assert.deepEqual(log.seen,[]);}finally{log.stop();}assert.equal(posts().length,0);});
test("[W-7 App 보강] 외부로 옮겼다 풀면 복원 없음",async()=>{const done=await waiting7(),o=document.createElement("button");document.body.append(o);try{o.focus();o.blur();await done(SELECTED_DETAIL());assert.equal(panel7(),null);assert.equal(document.activeElement,document.body);}finally{o.remove();}assert.equal(posts().length,0);});
test("[W-7 App 보강] 상세 재조회 500 → 초점 패널 유지, 다음 재조회 성공에서 제목",async()=>{const done=await waiting7();await done(json(500,{}));assert.equal(document.activeElement,panel7());const retry=[...host().querySelectorAll("button")].find(b=>/다시/.test(b.textContent));assert.ok(retry);fx.on("GET",DETAIL(1),SELECTED_DETAIL());await press(retry);assert.equal(panel7(),null);assert.equal(document.activeElement,title7());assert.equal(posts().length,0);});
for(const [l,r] of [["다른 회원",()=>json(200,{...WORKER,id:WORKER.id+1})],["로그아웃",()=>json(401,{})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})]])test("[W-7 App 보강] 대기 중 "+l+" 확정 → 상세 숨김, 늦은 선정 응답이 초점·자료를 되살리지 않음",async()=>{const done=await waiting7(),old=title7();fx.on("GET","/api/farm/auth/me",r());await ev("focus");const log=focusLog();try{await done(SELECTED_DETAIL());assert.equal(host(),null);assert.equal(old.isConnected,false);assert.deepEqual(log.seen.filter(e=>e.tagName==="H2"),[]);}finally{log.stop();}assert.equal(posts().length,0);});
test("[W-7 App 보강] 대기 중 목록으로 이탈 → 늦은 응답이 초점을 옮기지 않고 다시 열어도 예약 없음",async()=>{const done=await waiting7(),b=byText(container,"button","지원 목록으로");b.focus();await press(b);const log=focusLog();try{await done(SELECTED_DETAIL());assert.equal(host(),null);fx.on("GET",DETAIL(1),SELECTED_DETAIL());await press(container.querySelector(".farm-work-summary"));assert.equal(panel7(),null);assert.deepEqual(log.seen.filter(e=>e===title7()),[]);}finally{log.stop();}assert.equal(posts().length,0);});
test("[W-7 App 보강] 대기 중 문서 숨김·복귀 → 제목으로 옮기지 않음, POST 없음",async()=>{const done=await waiting7(),log=focusLog();try{Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await act(async()=>{document.dispatchEvent(new window.Event("visibilitychange"));});await done(SELECTED_DETAIL());}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}fx.on("GET",DETAIL(1),SELECTED_DETAIL());await act(async()=>{document.dispatchEvent(new window.Event("visibilitychange"));});await ev("focus");assert.deepEqual(log.seen.filter(e=>e.tagName==="H2"),[]);}finally{log.stop();}assert.equal(posts().length,0);});
