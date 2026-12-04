import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,byText,click,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
import {installApplyTimers} from "./farm-apply-support.mjs";
import {LIST_URL,page as jobsPage,posting} from "./farm-job-support.mjs";
import {options as searchOptions} from "./farm-job-server-search-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/app/App.tsx");
const {agriworkName}=await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const base="/api/farm/me/favorites",at="2026-12-03T01:00:00Z";
let fx,clock,root,container,active,version,sessionReply;
const background=[/^GET https:\/\/api\.open-meteo\.com\//,/^GET \/api\/insurance\/auth\/me$/];
async function settle(){await act(async()=>{await flush(28);});}
async function press(el){assert.ok(el,"누를 요소");await act(async()=>click(el));await settle();}
const state=id=>({jobPostingId:id,available:true,favorite:id===2&&active,version:id===2?version:0,favoritedAt:id===2?at:null,updatedAt:id===2?at:null});
const savedPosting={jobPostingId:2,title:"목록 밖 찜 공고",workLocation:"경기도 이천시",cropCode:"FC0101",cropName:"사과",workTypeCode:null,workTypeName:null,workGroupId:"OPEN_FIELD_HARVEST",recruitmentStatus:"ENDED",headcount:3,dailyWage:120000,latitude:null,longitude:null,workDates:["2026-12-01"],recruitingWorkDates:[]};
beforeEach(async()=>{
 localStorage.clear();sessionStorage.clear();localStorage.setItem("wonday-server-farm-favorites-v1",JSON.stringify({[WORKER.id]:[1]}));
 active=true;version=1;sessionReply=()=>json(200,WORKER);fx=installFetch();clock=installApplyTimers([20000,15000,8000]);
 // PR #133: 복귀 시 지원 취소·찜 훅 모두 같은 서버 세션 상태를 조회한다.
 fx.always("GET","/api/farm/auth/me",()=>sessionReply()).always("GET","/api/farm/auth/csrf",()=>json(200,CSRF))
  .always("GET",LIST_URL(),()=>json(200,jobsPage([posting(1)])))
  .always("GET","/api/farm/job-search/options",()=>json(200,searchOptions()))
  .always("GET","/api/farm/me/applications/summary",()=>json(200,{totalCount:0}))
  .always("GET","/api/farm/me/salary-account",()=>json(200,{registered:false,bankCode:null,maskedAccountNumber:null,accountHolderName:null,version:0}))
  // main 통합: MY의 서버 이력서 조회도 모의한다. 찜·포커스·정보 보호 기대는 유지한다.
  .always("GET","/api/farm/me/resume",()=>json(200,{registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null}))
  .always("GET",base+"/summary",()=>json(200,{totalCount:active?1:0}))
  .always("GET",base+"?limit=20",()=>json(200,{items:active?[{state:state(2),posting:savedPosting}]:[],nextCursor:null,hasMore:false}))
  .always("DELETE",base+"/2",()=>{active=false;version=2;return json(200,state(2));});
 const delegate=globalThis.fetch;
 globalThis.fetch=(input,init={})=>{
  const url=String(input);
  if(url.startsWith(base+"/status?"))fx.always("GET",url,()=>json(200,{items:new URL("http://local"+url).searchParams.get("postingIds").split(",").map(Number).map(state)}));
  return delegate(input,init);
 };
 container=document.createElement("div");document.body.append(container);root=createRoot(container);
 await act(async()=>root.render(h(App)));await settle();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();clock.restore();assert.deepEqual(fx.unexpected.filter(u=>!background.some(p=>p.test(u))),[]);});
test("MY의 찜 목록·건수는 현재 공고 페이지 밖 자료도 조회, 해제 뒤 갱신, 기존 로컬 찜 자동 전송 없음",async()=>{
 await press(byText(container,".studio-links button",agriworkName));
 assert.equal(fx.calls.filter(c=>["PUT","DELETE"].includes(c.method)).length,0);
 await press(byText(container,".bottom-nav button","MY"));
 await press(byText(container,".farm-profile-metrics button","찜한 일자리"));
 const list=container.querySelector('[aria-label="서버 찜한 일자리"]');assert.ok(list);
 assert.match(list.textContent,/목록 밖 찜 공고/);assert.match(list.textContent,/모집 마감/);
 await press(list.querySelector(".farm-list-favorite"));await settle();
 assert.match(list.textContent,/찜한 일자리가 없어요/);
 const writes=fx.calls.filter(c=>["PUT","DELETE"].includes(c.method));
 assert.equal(writes.length,1);assert.equal(writes[0].method,"DELETE");assert.equal(writes[0].url,base+"/2");
 assert.equal(JSON.parse(localStorage.getItem("wonday-server-farm-favorites-v1"))[WORKER.id][0],1,"기존 브라우저 자료를 가져오거나 덮어쓰지 않음");
 assert.match(byText(container,".farm-profile-metrics button","찜한 일자리").textContent,/0/);
});

// ── 2026-12-03 단위 검증 보완(검증자). 위 기존 검사와 기대값은 바꾸지 않았다. ──
const writes=()=>fx.calls.filter(c=>["PUT","DELETE","POST"].includes(c.method));
const openFarm=()=>press(byText(container,".studio-links button",agriworkName));
const nav=t=>press(byText(container,".bottom-nav button",t));
const favList=()=>container.querySelector('[aria-label="서버 찜한 일자리"]');
async function openFavorites(){await openFarm();await nav("MY");await press(byText(container,".farm-profile-metrics button","찜한 일자리"));assert.ok(favList());}
const myCount=()=>byText(container,".farm-profile-metrics button","찜한 일자리").textContent;
const fire=async(target,name)=>{await act(async()=>{target.dispatchEvent(new window.Event(name));});await settle();};
const homeFav=()=>container.querySelector(".farm-home-job-item .farm-list-favorite");

test("[회귀 F-2] 해제 재확인 중 사용자가 옮긴 초점은 빼앗지 않음",async()=>{
 await openFavorites();fx.on("DELETE",base+"/2",json(503,{}));await press(favList().querySelector(".farm-list-favorite"));
 let complete;fx.on("DELETE",base+"/2",()=>new Promise(resolve=>{complete=resolve;}));
 const button=byText(container,'[aria-label="찜 처리 안내"] button',"같은 요청으로 찜 결과 확인");button.focus();await press(button);
 const outside=document.createElement("button");outside.textContent="별도 조작";document.body.append(outside);
 try{
  outside.focus();active=false;version=2;
  await act(async()=>{complete(json(200,state(2)));await flush(28);});await settle();
  assert.ok((favList().querySelector(".farm-job-item")) === (null), "DOM 참조 일치 여부: favList().querySelector(\".farm-job-item\") === null");
  assert.ok((document.activeElement) === (outside), "DOM 참조 일치 여부: document.activeElement === outside");assert.equal(writes().length,2);
 }finally{outside.remove();}
});

test("[회귀 F-2] 재확인 실패로 안내가 남으면 목록 제목으로 초점을 옮기지 않음",async()=>{
 await openFavorites();fx.on("DELETE",base+"/2",json(503,{}));await press(favList().querySelector(".farm-list-favorite"));
 fx.on("DELETE",base+"/2",json(503,{}));
 const button=byText(container,'[aria-label="찜 처리 안내"] button',"같은 요청으로 찜 결과 확인");button.focus();await press(button);
 assert.ok((document.activeElement) === (button), "DOM 참조 일치 여부: document.activeElement === button");assert.ok(favList().querySelector(".farm-job-item"));assert.equal(writes().length,2);
});
test("홈·MY 건수는 같은 서버 전체 건수이며 실패는 0건이 아님, 다시 조회로 복구",async()=>{
 fx.on("GET",base+"/summary",json(500,{}));await openFarm();
 assert.match(byText(container,".farm-home-stat-card","찜")?.textContent??"",/—/);
 await press(byText(container,'[aria-label="찜 처리 안내"] button',"찜 상태 다시 조회"));assert.match(byText(container,".farm-home-stat-card","찜").textContent,/1/);
 await nav("MY");assert.match(myCount(),/1/);
});
test("MY 목록 실패는 0건 안내 없이 오류, 다시 조회로 복구",async()=>{fx.on("GET",base+"?limit=20",json(500,{}));await openFavorites();assert.ok(favList().querySelector("[role=alert]"));assert.doesNotMatch(favList().textContent,/찜한 일자리가 없어요/);await press(byText(favList(),"button","찜 목록 다시 조회"));assert.match(favList().textContent,/목록 밖 찜 공고/);});
test("MY에서 키보드로 해제해 카드가 사라지면 목록 제목에 포커스",async()=>{await openFavorites();const b=favList().querySelector(".farm-list-favorite");b.focus();await press(b);await settle();assert.ok((favList().querySelector(".farm-job-item")) === (null), "DOM 참조 일치 여부: favList().querySelector(\".farm-job-item\") === null");assert.ok((document.activeElement) === (favList().querySelector("h3")), "DOM 참조 일치 여부: document.activeElement === favList().querySelector(\"h3\")");});
test("미확정 해제: 새 토글 잠금, 같은 키 재확인 뒤 카드 제거, 화면 이동 뒤에도 안내 유지·자동 재전송 없음",async()=>{
 await openFavorites();fx.on("DELETE",base+"/2",json(503,{}));await press(favList().querySelector(".farm-list-favorite"));
 assert.equal(favList().querySelector(".farm-list-favorite").disabled,true);await nav("홈");assert.match(container.querySelector('[aria-label="찜 처리 안내"]').textContent,/찜 해제/);assert.equal(writes().length,1);
 await press(byText(container,'[aria-label="찜 처리 안내"] button',"같은 요청으로 찜 결과 확인"));await settle();
 const [a,b]=writes();assert.equal(a.init.headers["Idempotency-Key"],b.init.headers["Idempotency-Key"]);assert.equal(a.init.body,b.init.body);assert.ok((container.querySelector('[aria-label="찜 처리 안내"]')) === (null), "DOM 참조 일치 여부: container.querySelector('[aria-label=\"찜 처리 안내\"]') === null");
});
test("[회귀 F-2] MY에서 미확정 해제를 재확인해 카드·안내가 사라지면 키보드 위치가 body로 빠지지 않아야 함",async()=>{
 await openFavorites();fx.on("DELETE",base+"/2",json(503,{}));await press(favList().querySelector(".farm-list-favorite"));
 const b=byText(container,'[aria-label="찜 처리 안내"] button',"같은 요청으로 찜 결과 확인");b.focus();await press(b);await settle();
 assert.ok((favList().querySelector(".farm-job-item")) === (null), "재확인 성공으로 카드 제거");assert.equal(b.isConnected,false);
 assert.ok((document.activeElement) === (favList().querySelector("h3")), "목록 제목으로 포커스를 연결");
});
test("홈에서 등록하면 건수·버튼 갱신, 브라우저 저장소 변경 없음",async()=>{
 let on=false;const one=()=>({jobPostingId:1,available:true,favorite:on,version:on?1:0,favoritedAt:on?at:null,updatedAt:on?at:null});
 fx.always("PUT",base+"/1",()=>{on=true;return json(200,one());}).always("GET",base+"/summary",()=>json(200,{totalCount:on?2:1}));
 const delegate=globalThis.fetch;globalThis.fetch=(input,init={})=>String(input).startsWith(base+"/status?")?(fx.calls.push({url:String(input),method:"GET",init}),Promise.resolve(json(200,{items:new URL("http://l"+input).searchParams.get("postingIds").split(",").map(Number).map(id=>id===1?one():state(id))}))):delegate(input,init);
 await openFarm();assert.equal(homeFav().getAttribute("aria-pressed"),"false");const dump=JSON.stringify([Object.entries(localStorage),Object.entries(sessionStorage)]);
 await press(homeFav());await settle();assert.equal(homeFav().getAttribute("aria-pressed"),"true");assert.match(byText(container,".farm-home-stat-card","찜").textContent,/2/);
 assert.equal(JSON.stringify([Object.entries(localStorage),Object.entries(sessionStorage)]),dump);assert.ok(!location.href.includes(writes()[0].init.headers["Idempotency-Key"]));
});
for(const [name,next] of [["로그아웃",()=>json(401,{})],["다른 회원",()=>json(200,{...WORKER,id:9,name:"다른 회원"})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})]])
 test("복귀 확인에서 "+name+" 확정 → 찜 목록·건수와 농업 본문 숨김, 쓰기 없음",async()=>{await openFavorites();const before=fx.calls.filter(c=>c.url==="/api/farm/auth/me").length;sessionReply=next;await fire(window,"focus");assert.ok(fx.calls.filter(c=>c.url==="/api/farm/auth/me").length-before>=2,"지원 취소·찜 훅의 복귀 확인이 같은 세션 상태를 읽음");assert.ok((favList()) === (null), "DOM 참조 일치 여부: favList() === null");assert.ok((container.querySelector(".farm-profile-account")) === (null), "DOM 참조 일치 여부: container.querySelector(\".farm-profile-account\") === null");assert.doesNotMatch(container.textContent,/목록 밖 찜 공고/);assert.ok(byText(container,"button","로그인 상태 확인"));assert.equal(writes().length,0);});
test("일시 세션 확인 실패·대기는 농업 본문을 비우지 않음",async()=>{await openFarm();sessionReply=()=>json(500,{});await fire(window,"focus");assert.ok(homeFav(),"홈 본문 유지");assert.equal(homeFav().disabled,true);sessionReply=()=>json(200,WORKER);await press(byText(container,"button","찜 로그인 상태 확인"));assert.equal(homeFav().disabled,false);});
test("화면 이동은 진행 중 찜 쓰기를 중단하고 미확정으로 보존, 포커스 이동은 유지",async()=>{
 await openFavorites();fx.on("DELETE",base+"/2",()=>new Promise(()=>{}));await press(favList().querySelector(".farm-list-favorite"));const signal=writes()[0].init.signal;
 await fire(window,"blur");await fire(window,"focus");assert.equal(signal.aborted,false);await nav("홈");assert.equal(signal.aborted,true);assert.match(container.querySelector('[aria-label="찜 처리 안내"]').textContent,/결과가 미확정/);assert.equal(writes().length,1);
});
test("홈 새로고침·MY 재진입은 건수를 다시 조회",async()=>{const n=()=>fx.calls.filter(c=>c.url===base+"/summary").length;await openFarm();const a=n();await press(container.querySelector('button[aria-label="목록 새로고침"]'));assert.ok(n()>a);const b=n();await nav("MY");assert.ok(n()>b);});
test("다른 기능: 찜의 포커스 세션 확인은 진행 중인 공고 상세 조회를 중단하지 않음",async()=>{
 await openFarm();fx.on("GET","/api/farm/job-postings/1",()=>new Promise(()=>{}));await press(container.querySelector(".farm-home-job-item button"));
 const c=fx.calls.find(x=>x.url==="/api/farm/job-postings/1");assert.ok(c,"상세 조회 시작");const before=c.init.signal.aborted;sessionReply=()=>json(500,{});await act(async()=>{window.dispatchEvent(new window.Event("focus"));});await settle();assert.equal(before,false);assert.equal(c.init.signal.aborted,false);
});

// F-1·F-2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const RETRY_LABEL="같은 요청으로 찜 결과 확인",retryButton=()=>byText(container,'[aria-label="찜 처리 안내"] button',RETRY_LABEL);
async function uncertainDelete(){await openFavorites();fx.on("DELETE",base+"/2",json(503,{}));await press(favList().querySelector(".farm-list-favorite"));assert.ok(retryButton());}
test("[F-2 보강] 초점 없이(마우스) 재확인 성공 → 초점을 옮기지 않음",async()=>{await uncertainDelete();document.activeElement.blur?.();await press(retryButton());await settle();assert.ok((favList().querySelector(".farm-job-item")) === (null), "DOM 참조 일치 여부: favList().querySelector(\".farm-job-item\") === null");assert.ok((document.activeElement) === (document.body), "DOM 참조 일치 여부: document.activeElement === document.body");assert.equal(writes().length,2);});
test("[F-2 보강] 성공 뒤 이어지는 목록·건수 재조회가 초점을 다시 옮기지 않음",async()=>{await uncertainDelete();const b=retryButton();b.focus();await press(b);await settle();assert.ok((document.activeElement) === (favList().querySelector("h3")), "DOM 참조 일치 여부: document.activeElement === favList().querySelector(\"h3\")");const nav=byText(container,".bottom-nav button","MY");nav.focus();await press(byText(favList(),"button","찜 목록 새로 조회"));assert.ok((document.activeElement) === (nav), "DOM 참조 일치 여부: document.activeElement === nav");assert.equal(writes().length,2);});
for(const [name,reply] of [["503",()=>json(503,{})],["HTML 404",()=>new Response("<html>",{status:404,headers:{"Content-Type":"text/html"}})],["코드 없는 404",()=>json(404,{})]])test("[F-1·F-2 보강] 재확인 "+name+" → 안내·카드 잠금·초점 유지, 다음 재확인 성공에서 목록 제목으로",async()=>{await uncertainDelete();const b=retryButton();b.focus();fx.on("DELETE",base+"/2",reply());await press(b);assert.ok((document.activeElement) === (retryButton()), "DOM 참조 일치 여부: document.activeElement === retryButton()");assert.equal(favList().querySelector(".farm-list-favorite").disabled,true);await press(retryButton());await settle();assert.ok((document.activeElement) === (favList().querySelector("h3")), "DOM 참조 일치 여부: document.activeElement === favList().querySelector(\"h3\")");assert.equal(new Set(writes().map(c=>c.init.headers["Idempotency-Key"]+c.init.body)).size,1);assert.equal(writes().length,3);});
test("[F-2 보강] 재확인 중 문서 숨김 → 늦은 성공이 초점을 옮기지 않음, 자동 재전송 없음",async()=>{await uncertainDelete();let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));const b=retryButton();b.focus();await press(b);Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await fire(document,"visibilitychange");done(json(200,{...state(2),favorite:false,version:2}));await settle();assert.notEqual(document.activeElement?.tagName,"H3");}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}await fire(document,"visibilitychange");assert.equal(writes().length,2);assert.ok(retryButton(),"미확정 유지");});
test("[F-2 보강] 재확인 중 홈으로 이동 → 사라진 목록으로 초점을 옮기지 않음",async()=>{await uncertainDelete();fx.on("DELETE",base+"/2",()=>new Promise(()=>{}));retryButton().focus();await press(retryButton());const home=byText(container,".bottom-nav button","홈");home.focus();await press(home);assert.ok((favList()) === (null), "DOM 참조 일치 여부: favList() === null");assert.notEqual(document.activeElement?.tagName,"H3");assert.ok(retryButton());assert.equal(writes().length,2);});
for(const [name,reply] of [["버전 충돌",()=>json(409,{code:"FAVORITE_VERSION_CONFLICT"})],["JOB_POSTING_NOT_FOUND",()=>json(404,{code:"JOB_POSTING_NOT_FOUND"})]])test("[회귀 F-3] MY 재확인이 "+name+"로 확정 거절 → 재확인 버튼이 사라져도 초점이 body로 빠지지 않아야 함",async()=>{await uncertainDelete();const b=retryButton();b.focus();fx.on("DELETE",base+"/2",reply());await press(b);await settle();assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.equal(b.isConnected,false);assert.equal(writes().length,2);assert.ok((document.activeElement) === (byText(container,'[aria-label="찜 처리 안내"] button',"최신 찜 상태 확인")), "거절 뒤 최신 상태 확인 버튼으로 연결");});
test("[회귀 F-3] 홈에서 재확인 성공 → 안내가 사라져도 초점이 body로 빠지지 않아야 함",async()=>{await uncertainDelete();await nav("홈");const b=retryButton();b.focus();await press(b);await settle();assert.equal(b.isConnected,false);assert.equal(writes().length,2);assert.ok((document.activeElement) === (container.querySelector("#farm-home-heading")), "홈 제목으로 연결");});

for(const status of [409,404])test("[회귀 F-3] 확정 거절 대기 중 옮긴 초점 유지 "+status,async()=>{
 await uncertainDelete();let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));
 const button=retryButton();button.focus();await press(button);
 const other=byText(container,".bottom-nav button","MY");other.focus();
 done(json(status,{code:status===409?"FAVORITE_VERSION_CONFLICT":"JOB_POSTING_NOT_FOUND"}));await settle();
 assert.ok((document.activeElement) === (other), "DOM 참조 일치 여부: document.activeElement === other");assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.equal(writes().length,2);
});
test("[회귀 F-3] 거절 복원 뒤 다음 조회가 초점을 다시 가져가지 않음",async()=>{
 await uncertainDelete();const button=retryButton();button.focus();fx.on("DELETE",base+"/2",json(409,{code:"FAVORITE_VERSION_CONFLICT"}));await press(button);
 const recovery=byText(container,'[aria-label="찜 처리 안내"] button',"최신 찜 상태 확인");assert.ok((document.activeElement) === (recovery), "DOM 참조 일치 여부: document.activeElement === recovery");
 const other=byText(container,".bottom-nav button","MY");other.focus();await press(recovery);await settle();
 assert.ok((document.activeElement) === (other), "DOM 참조 일치 여부: document.activeElement === other");assert.equal(writes().length,2);
});
test("[회귀 F-3] 홈 재확인 중 계정 변경이면 이전 제목으로 초점 복원하지 않음",async()=>{
 await uncertainDelete();await nav("홈");let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));
 const button=retryButton();button.focus();await press(button);
 sessionReply=()=>json(200,{...WORKER,id:WORKER.id+1});await fire(window,"focus");
 done(json(200,{...state(2),favorite:false,version:2}));await settle();
 assert.ok((container.querySelector("#farm-home-heading")) === (null), "DOM 참조 일치 여부: container.querySelector(\"#farm-home-heading\") === null");assert.doesNotMatch(container.textContent,/이전에 확인한 결과/);assert.equal(writes().length,2);
});

test("[회귀 F-3] 사용자가 다른 곳으로 이동 후 초점을 풀면 예약 복원도 취소",async()=>{
 await uncertainDelete();await nav("홈");let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));
 const button=retryButton();button.focus();await press(button);
 const other=document.createElement("button");document.body.append(other);
 try{other.focus();other.blur();active=false;version=2;done(json(200,state(2)));await settle();assert.ok((document.activeElement) === (document.body), "DOM 참조 일치 여부: document.activeElement === document.body");assert.equal(writes().length,2);}finally{other.remove();}
});

// F-3 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const recoveryButton=()=>byText(container,'[aria-label="찜 처리 안내"] button',"최신 찜 상태 확인"),homeHeading=()=>container.querySelector("#farm-home-heading"),sameWrites=n=>{assert.equal(writes().length,n);assert.equal(new Set(writes().map(c=>c.method+c.url+c.init.headers["Idempotency-Key"]+c.init.body)).size,1,"최초 키·본문 유지");};
const rejection=status=>json(status,{code:status===409?"FAVORITE_VERSION_CONFLICT":"JOB_POSTING_NOT_FOUND"}),deferDelete=()=>{let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));return async r=>{done(r);await settle();};};
const focusLog=()=>{const seen=[],on=e=>seen.push(e.target);document.addEventListener("focusin",on);return{seen,stop:()=>document.removeEventListener("focusin",on)};};
async function waiting(onHome){await uncertainDelete();if(onHome)await nav("홈");const done=deferDelete(),b=retryButton();b.focus();await press(b);return{b,done};}
const success=()=>{active=false;version=2;return json(200,state(2));};
for(const status of [409,404])for(const onHome of [false,true])test(`[F-3 보강] ${onHome?"홈":"MY"} 거절 ${status}: 최신 상태 확인 버튼으로 정확히 한 번만 이동, 처음 요청 유지`,async()=>{
 const {b,done}=await waiting(onHome),log=focusLog();try{await done(rejection(status));await settle();}finally{log.stop();}
 assert.equal(b.isConnected,false);assert.ok(recoveryButton());assert.ok((document.activeElement) === (recoveryButton()), "DOM 참조 일치 여부: document.activeElement === recoveryButton()");assert.equal(recoveryButton().disabled,false);assert.deepEqual(log.seen.map(e=>e.textContent),["최신 찜 상태 확인"]);sameWrites(2);
});
for(const onHome of [false,true])test(`[F-3 보강] ${onHome?"홈":"MY"} 성공: 제목으로 정확히 한 번만 이동, 뒤이은 조회가 다시 옮기지 않음`,async()=>{
 const {done}=await waiting(onHome),log=focusLog(),target=onHome?homeHeading():favList().querySelector("h3");
 try{await done(success());await settle();assert.ok((document.activeElement) === (target), "DOM 참조 일치 여부: document.activeElement === target");assert.deepEqual(log.seen,[target]);}finally{log.stop();}
 const other=byText(container,".bottom-nav button","MY");other.focus();await press(onHome?container.querySelector('button[aria-label="목록 새로고침"]'):byText(favList(),"button","찜 목록 새로 조회"));
 assert.ok((document.activeElement) === (other), "DOM 참조 일치 여부: document.activeElement === other");other.blur();await fire(window,"focus");await settle();assert.ok((document.activeElement) === (document.body), "세션 확인·재조회도 다시 옮기지 않음");sameWrites(2);
});
for(const [name,reply] of [["409",()=>rejection(409)],["404",()=>rejection(404)],["성공",()=>success()]])for(const onHome of [false,true])test(`[F-3 보강] 마우스 호출 ${onHome?"홈":"MY"} ${name}: 초점 이동 없음`,async()=>{
 await uncertainDelete();if(onHome)await nav("홈");document.activeElement.blur?.();const done=deferDelete(),log=focusLog();try{await press(retryButton());await done(reply());await settle();assert.deepEqual(log.seen,[]);}finally{log.stop();}
 assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.ok((document.activeElement) === (document.body), "DOM 참조 일치 여부: document.activeElement === document.body");sameWrites(2);
});
for(const [name,reply] of [["409",()=>rejection(409)],["404",()=>rejection(404)],["성공",()=>success()]])for(const onHome of [false,true]){
 test(`[F-3 보강] ${onHome?"홈":"MY"} ${name} 대기 중 외부로 옮겼다 해제: 예약 복원 없음`,async()=>{const {done}=await waiting(onHome),o=document.createElement("button");document.body.append(o);try{o.focus();o.blur();await done(reply());await settle();assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.ok((document.activeElement) === (document.body), "DOM 참조 일치 여부: document.activeElement === document.body");sameWrites(2);}finally{o.remove();}});
 test(`[F-3 보강] ${onHome?"홈":"MY"} ${name} 대기 중 옮긴 초점 유지`,async()=>{const {done}=await waiting(onHome),o=document.createElement("button");document.body.append(o);try{o.focus();await done(reply());await settle();assert.ok((document.activeElement) === (o), "DOM 참조 일치 여부: document.activeElement === o");sameWrites(2);}finally{o.remove();}});
 test(`[F-3 보강] ${onHome?"홈":"MY"} ${name} 대기 중 창 이탈·복귀: 예약 복원 없음`,async()=>{const {done}=await waiting(onHome);await fire(window,"blur");await fire(window,"focus");const log=focusLog();try{await done(reply());await settle();assert.deepEqual(log.seen,[]);}finally{log.stop();}sameWrites(2);});
}
for(const onHome of [false,true])for(const event of ["pagehide","숨김"])test(`[F-3 보강] ${onHome?"홈":"MY"} 대기 중 ${event}: 늦은 성공이 이동·확정을 만들지 않고 복귀 뒤 미확정 유지`,async()=>{
 const {done}=await waiting(onHome),log=focusLog();
 try{
  if(event==="숨김"){Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await fire(document,"visibilitychange");await done(json(200,{...state(2),favorite:false,version:2}));}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}await fire(document,"visibilitychange");}
  else{await fire(window,"pagehide");await done(json(200,{...state(2),favorite:false,version:2}));await fire(window,"pageshow");}
  await settle();assert.ok(retryButton(),"미확정 유지");assert.deepEqual(log.seen,[]);sameWrites(2);
 }finally{log.stop();}
});
for(const [name,next] of [["로그아웃",()=>json(401,{})],["다른 회원",()=>json(200,{...WORKER,id:9})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})]])for(const onHome of [false,true])test(`[F-3 보강] ${onHome?"홈":"MY"} 대기 중 ${name} 확정: 정보 숨김, 늦은 거절·이동 차단`,async()=>{
 const {done}=await waiting(onHome),log=focusLog();try{sessionReply=next;await fire(window,"focus");await done(rejection(409));await settle();assert.deepEqual(log.seen.filter(e=>e.tagName==="H2"||e.tagName==="H3"||e.textContent==="최신 찜 상태 확인"),[]);}finally{log.stop();}
 assert.ok((favList()) === (null), "DOM 참조 일치 여부: favList() === null");assert.equal(homeHeading(),null);assert.equal(recoveryButton(),undefined);assert.doesNotMatch(container.textContent,/목록 밖 찜 공고|미확정/);assert.equal(writes().length,2);
});
test("[F-3 보강] 실패로 남은 예약은 화면 이동·재조회에서 쓰이지 않고, 이후 마우스 재확인에도 이동 없음",async()=>{
 await uncertainDelete();const b=retryButton();b.focus();fx.on("DELETE",base+"/2",json(503,{}));await press(b);assert.ok((document.activeElement) === (retryButton()), "DOM 참조 일치 여부: document.activeElement === retryButton()");
 retryButton().blur();const log=focusLog();try{await press(byText(favList(),"button","찜 목록 새로 조회"));await nav("홈");await nav("MY");await nav("홈");await press(retryButton());await settle();assert.deepEqual(log.seen,[]);}finally{log.stop();}sameWrites(3);
});
test("[F-3 보강] 실패 뒤 다시 키보드로 재확인해 거절 → 최신 상태 확인 버튼",async()=>{await uncertainDelete();const b=retryButton();b.focus();fx.on("DELETE",base+"/2",json(503,{}));await press(b);assert.ok((document.activeElement) === (retryButton()), "DOM 참조 일치 여부: document.activeElement === retryButton()");fx.on("DELETE",base+"/2",rejection(409));await press(retryButton());await settle();assert.ok((document.activeElement) === (recoveryButton()), "DOM 참조 일치 여부: document.activeElement === recoveryButton()");sameWrites(3);});
test("[F-3 보강] 이전 성공은 거절 뒤에도 남고 초점은 같은 공고의 최신 상태 확인 버튼으로",async()=>{
 let on=false;const one=()=>({jobPostingId:1,available:true,favorite:on,version:on?1:0,favoritedAt:on?at:null,updatedAt:on?at:null});fx.always("PUT",base+"/1",()=>{on=true;return json(200,one());});
 const delegate=globalThis.fetch;globalThis.fetch=(input,init={})=>String(input).startsWith(base+"/status?")?(fx.calls.push({url:String(input),method:"GET",init}),Promise.resolve(json(200,{items:new URL("http://l"+input).searchParams.get("postingIds").split(",").map(Number).map(id=>id===1?one():state(id))}))):delegate(input,init);
 await openFarm();await press(homeFav());fx.on("DELETE",base+"/1",json(503,{}));await press(homeFav());const b=retryButton();b.focus();fx.on("DELETE",base+"/1",rejection(409));await press(b);await settle();
 assert.match(container.querySelector('[aria-label="찜 처리 안내"]').textContent,/이전에 확인한 결과: 찜 등록/);assert.equal(recoveryButton().closest("[data-favorite-notice]").dataset.favoriteNotice,"1");assert.ok((document.activeElement) === (recoveryButton()), "DOM 참조 일치 여부: document.activeElement === recoveryButton()");
 const d=writes().filter(c=>c.method==="DELETE");assert.equal(d.length,2);assert.equal(d[0].init.headers["Idempotency-Key"],d[1].init.headers["Idempotency-Key"]);assert.equal(d[0].init.body,d[1].init.body);
});
for(const [name,go] of [["일자리 탭",async()=>{const t=[...container.querySelectorAll(".bottom-nav button")].find(x=>/일자리|공고/.test(x.textContent));await press(t);}],["MY 첫 화면",async()=>{await nav("홈");await nav("MY");}],["공고 상세",async()=>{await nav("홈");fx.on("GET","/api/farm/job-postings/1",()=>new Promise(()=>{}));await press(container.querySelector(".farm-home-job-item button"));}]])test("[회귀 F-4] "+name+"에서 재확인 성공 → 안내가 사라져도 초점이 body로 빠지지 않아야 함",async()=>{
 await uncertainDelete();await go();assert.ok((favList()) === (null), "찜 목록이 없는 화면");assert.equal(homeHeading(),null,"홈이 아닌 화면");const b=retryButton();assert.ok(b,"재확인 버튼이 보임");b.focus();await press(b);await settle();assert.equal(b.isConnected,false);sameWrites(2);
 const screen=container.querySelector(".farm-screen");
 const expected=screen.querySelector("#farm-list-title")??container.querySelector("#farm-profile-title")??screen.querySelector("h2")??screen;
 assert.ok((document.activeElement) === (expected), "현재 화면의 제목 또는 로딩 화면 영역으로 연결");
 assert.equal(expected.tabIndex,-1);
});

for(const page of ["일자리","MY"])test("[회귀 F-4] "+page+" 재확인 대기 중 옮긴 초점을 빼앗지 않음",async()=>{
 await uncertainDelete();if(page==="일자리")await nav("일자리");else{await nav("홈");await nav("MY");}
 let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));retryButton().focus();await press(retryButton());
 const other=byText(container,".bottom-nav button","홈");other.focus();
 active=false;version=2;done(json(200,state(2)));await settle();assert.ok((document.activeElement) === (other), "DOM 참조 일치 여부: document.activeElement === other");sameWrites(2);
});
test("[회귀 F-4] 로딩 공고에서 성공 후 응답·재조회가 초점을 다시 옮기지 않음",async()=>{
 await uncertainDelete();await nav("홈");fx.on("GET","/api/farm/job-postings/1",()=>new Promise(()=>{}));await press(container.querySelector(".farm-home-job-item button"));
 retryButton().focus();await press(retryButton());await settle();const screen=container.querySelector(".farm-screen");assert.ok((document.activeElement) === (screen), "DOM 참조 일치 여부: document.activeElement === screen");
 const other=byText(container,".bottom-nav button","홈");other.focus();await act(async()=>window.dispatchEvent(new window.Event("pageshow")));await settle();assert.ok((document.activeElement) === (other), "DOM 참조 일치 여부: document.activeElement === other");sameWrites(2);
});
test("[회귀 F-4] 공통 복원 대기 중 다른 회원 확인이면 이전 화면에 초점 복원 안 함",async()=>{
 await uncertainDelete();await nav("일자리");let done;fx.on("DELETE",base+"/2",()=>new Promise(r=>{done=r;}));retryButton().focus();await press(retryButton());
 const screen=container.querySelector(".farm-screen"),heading=screen.querySelector("h2");sessionReply=()=>json(200,{...WORKER,id:WORKER.id+1});await fire(window,"focus");
 done(json(200,{...state(2),favorite:false,version:2}));await settle();assert.ok((document.activeElement) !== (heading), "DOM 참조 일치 여부: document.activeElement !== heading");assert.ok((document.activeElement) !== (screen), "DOM 참조 일치 여부: document.activeElement !== screen");assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");sameWrites(2);
});

// F-4 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const {detail:postingDetail4}=await import("./farm-job-support.mjs");
const screen4=()=>container.querySelector(".farm-screen"),DETAIL4="/api/farm/job-postings/1";
async function openDetail4(reply){await nav("홈");fx.on("GET",DETAIL4,reply);await press(container.querySelector(".farm-home-job-item button"));}
const VIEWS4=[
 ["일자리",()=>nav("일자리"),()=>container.querySelector("#farm-list-title")],
 ["MY 첫 화면",async()=>{await nav("홈");await nav("MY");},()=>container.querySelector("#farm-profile-title")],
 ["상세 로딩",()=>openDetail4(()=>new Promise(()=>{})),screen4],
 ["상세 완료",()=>openDetail4(json(200,postingDetail4(1))),()=>container.querySelector(".farm-detail-title-row h2")],
];
async function wait4(go,{mouse=false}={}){await uncertainDelete();await go();const done=deferDelete(),b=retryButton();assert.ok(b);if(mouse)document.activeElement.blur?.();else b.focus();await press(b);return{b,done};}
for(const [name,go,target] of VIEWS4){
 test("[F-4 보강] "+name+" 성공: 정확한 목적지로 한 번만, 세션 확인·재조회가 다시 옮기지 않음",async()=>{const {b,done}=await wait4(go),log=focusLog();try{
  await done(success());await settle();const t=target();assert.ok(t,"목적지");assert.equal(b.isConnected,false);assert.ok((document.activeElement) === (t), "DOM 참조 일치 여부: document.activeElement === t");assert.deepEqual(log.seen,[t]);assert.equal(t.tabIndex,-1);
  t.blur();fx.on("GET",DETAIL4,()=>new Promise(()=>{}));await fire(window,"focus");await settle();assert.ok((document.activeElement) === (document.body), "DOM 참조 일치 여부: document.activeElement === document.body");assert.deepEqual(log.seen,[t]);}finally{log.stop();}sameWrites(2);});
 for(const status of [409,404])test("[F-4 보강] "+name+" 거절 "+status+": 같은 공고의 복구 버튼, 기본 Tab 순서 유지",async()=>{const {done}=await wait4(go),log=focusLog();try{await done(rejection(status));await settle();const r=recoveryButton();assert.ok(r);assert.ok((document.activeElement) === (r), "DOM 참조 일치 여부: document.activeElement === r");assert.deepEqual(log.seen,[r]);assert.equal(r.tabIndex,0);assert.equal(r.hasAttribute("tabindex"),false);assert.equal(r.closest("[data-favorite-notice]").dataset.favoriteNotice,"2");}finally{log.stop();}sameWrites(2);});
 for(const [n,reply] of [["503",()=>json(503,{})],["HTML 404",()=>new Response("<html>",{status:404,headers:{"Content-Type":"text/html"}})]])test("[F-4 보강] "+name+" "+n+": 미확정·버튼 초점 유지, 다음 성공에서 목적지",async()=>{const {b,done}=await wait4(go);await done(reply());assert.ok((retryButton()) === (b), "DOM 참조 일치 여부: retryButton() === b");assert.ok((document.activeElement) === (b), "DOM 참조 일치 여부: document.activeElement === b");await press(b);await settle();assert.ok((document.activeElement) === (target()), "DOM 참조 일치 여부: document.activeElement === target()");sameWrites(3);});
 test("[F-4 보강] "+name+" 옮긴 초점 유지, 옮겼다 풀면 복원 없음",async()=>{for(const blur of [false,true]){const o=document.createElement("button");document.body.append(o);try{const {done}=await wait4(go);o.focus();if(blur)o.blur();await done(success());await settle();assert.ok((document.activeElement) === (blur?document.body:o), "DOM 참조 일치 여부: document.activeElement === blur?document.body:o");sameWrites(2);}finally{o.remove();}if(!blur){await act(async()=>root.unmount());fx.calls.length=0;active=true;version=1;root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}}});
 for(const [n,reply] of [["성공",()=>success()],["거절",()=>rejection(409)]])test("[F-4 보강] "+name+" 마우스 "+n+": 이동 없음",async()=>{const {done}=await wait4(go,{mouse:true}),log=focusLog();try{await done(reply());await settle();assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.deepEqual(log.seen,[]);}finally{log.stop();}sameWrites(2);});
 for(const n of ["숨김","pagehide","창 이탈"])test("[F-4 보강] "+name+" 대기 중 "+n+": 이동·추가 쓰기 없음",async()=>{const {done}=await wait4(go),log=focusLog();fx.always("GET",DETAIL4,()=>new Promise(()=>{}));try{
  if(n==="숨김"){Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await fire(document,"visibilitychange");await done(success());}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}await fire(document,"visibilitychange");}
  else if(n==="pagehide"){await fire(window,"pagehide");await done(success());await fire(window,"pageshow");}
  else{await fire(window,"blur");await fire(window,"focus");await done(success());}
  await settle();assert.deepEqual(log.seen,[]);if(n!=="창 이탈")assert.ok(retryButton(),"미확정 유지");}finally{log.stop();}sameWrites(2);});
 test("[F-4 보강] "+name+" 대기 중 다른 화면으로 이탈: 이동 없음, 미확정 유지",async()=>{const {done}=await wait4(go),log=focusLog();const home=byText(container,".bottom-nav button","홈")??container.querySelector("button[aria-label*='뒤로']");try{if(home)await press(home);await done(success());await settle();assert.deepEqual(log.seen,[]);assert.ok(retryButton());}finally{log.stop();}sameWrites(2);});
 for(const [n,r] of [["다른 회원",()=>json(200,{...WORKER,id:9})],["로그아웃",()=>json(401,{})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})]])test("[F-4 보강] "+name+" 대기 중 "+n+": 정보 숨김, 늦은 성공·이동 차단",async()=>{const {done}=await wait4(go),old=[target(),screen4()],log=focusLog();try{fx.always("GET",DETAIL4,()=>new Promise(()=>{}));sessionReply=r;await fire(window,"focus");await done(json(200,{...state(2),favorite:false,version:2}));await settle();assert.deepEqual(log.seen.filter(e=>old.includes(e)||e.tagName==="H2"),[]);}finally{log.stop();}assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.doesNotMatch(container.textContent,/목록 밖 찜 공고|미확정/);assert.equal(writes().length,2);});
}
test("[F-4 보강] 로딩 중 재확인을 누르고 상세가 먼저 도착하면 상세 제목으로",async()=>{await uncertainDelete();let loaded;await openDetail4(()=>new Promise(r=>{loaded=r;}));const done=deferDelete();retryButton().focus();await press(retryButton());loaded(json(200,postingDetail4(1)));await settle();await done(success());await settle();assert.ok((document.activeElement) === (container.querySelector(".farm-detail-title-row h2")), "DOM 참조 일치 여부: document.activeElement === container.querySelector(\".farm-detail-title-row h2\")");sameWrites(2);});
test("[F-4 보강] 로딩 영역으로 복원한 뒤 도착한 상세가 초점을 옮기지 않음",async()=>{await uncertainDelete();let loaded;await openDetail4(()=>new Promise(r=>{loaded=r;}));retryButton().focus();await press(retryButton());await settle();assert.ok((document.activeElement) === (screen4()), "DOM 참조 일치 여부: document.activeElement === screen4()");loaded(json(200,postingDetail4(1)));await settle();assert.ok(container.querySelector(".farm-detail-title-row h2"));assert.ok((document.activeElement) === (screen4()), "DOM 참조 일치 여부: document.activeElement === screen4()");sameWrites(2);});
test("[F-4 보강] 상세 조회 실패 화면에서 성공 → body가 아닌 현재 화면 안",async()=>{await uncertainDelete();await openDetail4(json(500,{}));retryButton().focus();await press(retryButton());await settle();assert.ok((retryButton()) === (undefined), "DOM 참조 일치 여부: retryButton() === undefined");assert.ok((document.activeElement) === (screen4().querySelector("h2")??screen4()), "DOM 참조 일치 여부: document.activeElement === screen4().querySelector(\"h2\")??screen4()");sameWrites(2);});
test("[F-4 보강] 내 근무 화면에서 성공 → 현재 화면 제목 또는 화면 영역",async()=>{fx.always("GET","/api/farm/me/applications?status=ALL&limit=20",()=>json(200,{items:[],nextCursor:null,hasMore:false}));await uncertainDelete();await nav("내 근무");const b=retryButton();assert.ok(b);b.focus();await press(b);await settle();assert.ok((document.activeElement) === (screen4().querySelector("h2")??screen4()), "DOM 참조 일치 여부: document.activeElement === screen4().querySelector(\"h2\")??screen4()");sameWrites(2);});
test("[F-4 보강] 공통 영역은 이름 있는 영역이고 Tab 순서에 들어가지 않음",async()=>{await openFarm();assert.equal(screen4().getAttribute("role"),"region");assert.equal(screen4().getAttribute("aria-label"),"농업 화면");assert.equal(screen4().getAttribute("tabindex"),"-1");});
