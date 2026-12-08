import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CONTRACT, CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { CUSTOMER, CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
import { STATION, JOB, COLLECTION, SUCCESS_JOB } from "./weather-fixtures.mjs";
import {evidence,progress,historyFixture} from "./weather-evidence-fixtures.mjs";
import {batch} from "./weather-batch-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React=await import("react"), {createRoot}=await import("react-dom/client");
const {act,createElement:h}=React, vite=await viteServer(); after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/App.tsx");
let fx,timers,root,container;
const $=selector=>container.querySelector(selector);
const settle=async()=>{await act(async()=>{await flush();});};
async function press(selector,text){const button=byText(container,selector,text);assert.ok(button,text);await act(async()=>click(button));await settle();}
async function go(hash){await act(async()=>{location.hash=hash;window.dispatchEvent(new HashChangeEvent("hashchange"));});await settle();}
async function mount(route,query="preview=1"){history.replaceState(null,"","/"+(query?"?"+query:"")+"#"+route);container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
beforeEach(()=>{
  localStorage.clear();sessionStorage.clear();fx=installFetch();timers=installTimers();
  const today=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
  for(const date of new Set([today,JOB.observationDate,'2026-11-29'])){
    fx.always('GET','/api/insurance/admin/weather/batches?date='+date,()=>json(200,batch(date)))
      .always('GET','/api/insurance/admin/weather/batches/history?date='+date,()=>json(200,{date,events:[],truncated:false}));
  }
  fx.always('GET','/api/insurance/admin/weather/collections/501/observations',()=>json(200,evidence()))
    .always('GET','/api/insurance/admin/weather/collections/501',()=>json(200,{collection:COLLECTION,pages:['<original/>']}));

  window.HTMLDialogElement.prototype.showModal=function(){this.open=true;};window.HTMLDialogElement.prototype.close=function(){this.open=false;};
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN))
    .always("GET","/api/insurance/admin/dashboard?days=7",()=>json(200,dashboardFixture()))
    .always("GET","/api/insurance/weather/stations",()=>json(200,[STATION]))
    .always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([CLAIM])))
    .always("GET","/api/insurance/admin/claims/101",()=>json(200,DETAIL))
    .always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([HISTORY])))
    .always("GET","/api/insurance/admin/contracts?limit=20",()=>json(200,page([CONTRACT])))
    .always("GET","/api/insurance/admin/contracts/42",()=>json(200,CONTRACT_DETAIL))
    .always("GET","/api/insurance/admin/claims?limit=20&memberId=3&contractId=42",()=>json(200,page([CLAIM])))
    .always("GET","/api/insurance/admin/customers?limit=20",()=>json(200,page([CUSTOMER])))
    .always("GET","/api/insurance/admin/customers/3",()=>json(200,CUSTOMER_DETAIL))
    .always("GET","/api/insurance/admin/customers/3/contracts?limit=20",()=>json(200,page([CUSTOMER_CONTRACT])))
    .always("GET","/api/insurance/admin/claims?limit=20&memberId=3",()=>json(200,page([CLAIM])))
    .always("GET","/api/insurance/admin/weather/collection-jobs?limit=20",()=>json(200,page([JOB])))
    .always("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,()=>json(200,{...JOB,lastCollectionId:null}))
    .always("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}/attempts?limit=20`,()=>json(200,page([])));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}timers.restore();});

for (const [route,selector] of [["contracts",".contract-sheet.contract-claims-sheet"],["contracts/42",".contract-linked-row"],["customers",".workflow-layout"],["customers/3",".customer-detail-columns"],["claims",".review-selection-workspace"],["claims/101",".review-workspace"],["payments",".payment-workspace"],["weather",".operations-workspace"],[`weather/${JOB.id}`,".preview-data-detail"],["stations",".station-sheet"],["dashboard",".admin-live-dashboard"]]) {
  for (const query of ["","preview=1"]) test(`${query || "기본 주소"}#${route}: 동일한 확정 화면·실제 API 사용`,async()=>{
    await mount(route,query);assert.ok($(selector),selector);
    assert.equal(new URL(location.href).searchParams.has("preview"),false);assert.equal(location.hash,"#"+route);
    assert.equal(fx.calls[0].url,"/api/insurance/auth/me");assert.ok(!$(".admin-login-layout"));assert.ok(!$(".operations-design"));
    assert.ok(fx.calls.every(call=>call.method==="GET"));
  });
}
test("preview만 replaceState로 제거하고 관측소·날짜·주소지·기타 조회 조건과 상세 ID를 유지",async()=>{
  const query=`weatherStation=${STATION.stationCode}&preview=1&weatherDate=${JOB.observationDate}&weatherLocation=${encodeURIComponent("가평 로컬 농장")}&custom=keep&preview=0`;
  fx.on("GET",`/api/insurance/admin/weather/collection-jobs?limit=20&stationCode=${STATION.stationCode}&date=${JOB.observationDate}`,json(200,page([JOB])));
  const length=history.length;await mount(`weather/${JOB.id}`,query);
  const params=new URL(location.href).searchParams;assert.equal(params.has("preview"),false);assert.equal(params.get("weatherStation"),STATION.stationCode);
  assert.equal(params.get("weatherDate"),JOB.observationDate);assert.equal(params.get("weatherLocation"),"가평 로컬 농장");assert.equal(params.get("custom"),"keep");
  assert.equal(location.hash,`#weather/${JOB.id}`);assert.equal(history.length,length);assert.ok($(".preview-data-detail"));
});
test("진입 뒤 오래된 해시 링크로 이동해도 preview만 제거하고 고객 ID 유지",async()=>{
  await mount("contracts","");await act(async()=>{history.replaceState(null,"","/?preview=1&custom=keep#customers/3");window.dispatchEvent(new HashChangeEvent("hashchange"));});await settle();
  assert.equal(location.search,"?custom=keep");assert.equal(location.hash,"#customers/3");assert.ok($(".customer-detail-columns"));
});
test("ID가 잘못된 기본 주소는 데이터 조회나 변경 없이 오류로 표시",async()=>{
  await mount("claims/not-a-number","");assert.match(container.textContent,/조회 번호를 확인/);
  assert.ok(!fx.calls.some(call=>call.url.startsWith("/api/insurance/admin/claims")));assert.ok(fx.calls.every(call=>call.method==="GET"));
});
test("기본 진입과 메뉴 이동은 주소에 preview를 다시 붙이지 않음",async()=>{
  await mount("","");assert.ok($(".review-selection-workspace"));await press(".sidebar nav button","계약 관리");
  assert.equal(location.search,"");assert.equal(location.hash,"#contracts");assert.ok($(".contract-sheet"));
});

test("preview 계약 시트는 기존 열·배치를 유지하고 서버 계약·근무·보장기간만 표시",async()=>{
  await mount("contracts");assert.ok($(".contract-sheet.contract-claims-sheet"));
  assert.equal(container.querySelectorAll(".contract-sheet th").length,21);
  assert.ok($(".contract-sheet tbody").textContent.includes(CONTRACT.memberName));
  assert.match($(".contract-sheet tbody").textContent,/경기 가평군 약정 농장/);
  assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,1);
  assert.ok(!container.textContent.includes("윤다온"));assert.ok(!container.textContent.includes("김하루"));
  assert.ok($(".contract-terminate-button").disabled);assert.ok(fx.calls.every(call=>call.method==="GET"));
});
test("보상 접수가 없는 서버 계약도 시트에 남고 가짜 근무·접수는 만들지 않음",async()=>{
  fx.on("GET","/api/insurance/admin/claims?limit=20&memberId=3&contractId=42",json(200,page([])));
  await mount("contracts");assert.match($(".contract-sheet tbody").textContent,/접수 없음/);
  assert.ok(!$(".contract-sheet tbody").textContent.includes("#101"));
});
test("preview 보상 상세는 원래 좌우 심사·결정·진행 단계를 유지하고 저장 근거 사용",async()=>{
  await mount("claims/101");assert.ok($(".review-selection-left"));assert.ok($(".review-selection-right"));
  assert.ok($(".review-workspace .review-evidence"));assert.ok($(".review-decision"));assert.ok($(".review-tracking-row"));
  assert.match($(".review-work-facts").textContent,/경기 가평군 약정 농장/);
  assert.equal(location.hash,"#claims/101");assert.ok(!container.textContent.includes("82.4"));
  assert.ok(byText(container,"button","승인 검토").disabled);
});
test("심사 목록 선택은 실제 접수 ID를 유지하고 기존 상세 레이아웃으로 이동",async()=>{
  await mount("claims");await press(".review-selection-list button","테스트 근로자");
  assert.equal(location.hash,"#claims/101");assert.ok($(".review-workspace"));
});
test("preview 고객은 보험·청구가 없는 실제 회원도 표시하며 customers를 계약으로 바꾸지 않음",async()=>{
  await mount("customers");assert.equal(location.hash,"#customers");
  assert.ok($("tbody").textContent.includes(CUSTOMER.name));assert.ok(!container.textContent.includes("예시 고객"));
  await press(".customer-identity-link",CUSTOMER.name);assert.equal(location.hash,"#customers/3");
  assert.ok($(".customer-detail-columns"));assert.match(container.textContent,/계약 #42/);
});
test("preview 실제 빈 DB는 빈 목록이며 multipleClaims로 합성 접수를 추가하지 않음",async()=>{
  fx.on("GET","/api/insurance/admin/contracts?limit=20",json(200,page([])));
  await mount("contracts");assert.equal(container.querySelectorAll("tbody tr").length,0);
  assert.ok(!container.textContent.includes("강지우"));assert.ok(!container.textContent.includes("윤다온"));
});
test("목록 다음 페이지 실패는 기존 계약을 유지하며 같은 커서로 재조회",async()=>{
  fx.on("GET","/api/insurance/admin/contracts?limit=20",json(200,page([CONTRACT],true)));
  await mount("contracts");const url="/api/insurance/admin/contracts?limit=20&beforeId=42";
  fx.on("GET",url,empty(500));await press("button","더 불러오기");assert.equal(container.querySelectorAll("tbody tr").length,1);
  fx.on("GET",url,json(200,page([])));await press("button","다음 페이지 다시 조회");
  assert.equal(fx.calls.filter(call=>call.url===url).length,2);
});
test("preview 권한 오류는 더미 자료로 대체하지 않고 실제 화면 자료를 숨김",async()=>{
  fx.on("GET","/api/insurance/admin/contracts?limit=20",empty(403));await mount("contracts");
  assert.ok($(".admin-access-error"));assert.ok(!$(".contract-sheet"));assert.ok(!container.textContent.includes("윤다온"));
});
test("기상자료는 오른쪽 회차 목록과 기존 상세 경로를 사용",async()=>{
  fx.on('GET','/api/insurance/admin/weather/batches?date='+JOB.observationDate,json(200,progress()));
  fx.always('GET',`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,()=>json(200,SUCCESS_JOB));
  await mount('weather','weatherRunDate='+JOB.observationDate);assert.ok($('.preview-work-list'));
  assert.equal($('.review-selection-left input[type=search]'),null);
  await press('.preview-work-list button',STATION.name);assert.ok($('.preview-data-detail'));assert.ok($('.observations-table'));
});
test("지급 화면은 서버 상태를 조회하고 고정 승인 고객·금액을 추가하지 않음",async()=>{
  await mount("payments");assert.ok($(".payment-workspace"));assert.ok(!$(".payment-information"));
  assert.ok(!container.textContent.includes("윤다온"));assert.ok(!container.textContent.includes("60,000"));
});
test("반려 확정은 CSRF·원래 접수 ID로 한 번 전송한 뒤 서버 상태를 다시 조회",async()=>{
  await mount("claims/101");await press("button","반려 검토");
  fx.on("GET","/api/insurance/auth/csrf",json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  const reply=deferred();fx.on("POST","/api/insurance/admin/claims/101/reject",reply.promise);
  await act(async()=>{setInput($("dialog textarea"),"근무 근거 확인");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 반려 확정");assert.equal(fx.calls.filter(call=>call.method==="POST").length,1);
  const call=fx.calls.find(call=>call.method==="POST");assert.deepEqual(JSON.parse(call.init.body),{reason:"근무 근거 확인",expectedUpdatedAt:CLAIM.updatedAt});
  assert.equal(call.init.headers["X-CSRF-TOKEN"],"test-csrf");assert.ok(byText(container,"dialog button","저장 중").disabled);
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim:{...CLAIM,status:"REJECTED"}}));
  reply.resolve(empty(204));await settle();assert.ok(!$("dialog"));assert.match(container.textContent,/반려/);
});

test("선택 상세가 늦어도 검색을 유지하고 이전 접수 응답을 새 선택에 덮어쓰지 않음",async()=>{
  const other={...CLAIM,id:100,memberName:"다른 근로자"};
  fx.on("GET","/api/insurance/admin/claims?limit=20",json(200,page([CLAIM,other])));
  fx.always("GET","/api/insurance/admin/claims/100",()=>json(200,{...DETAIL,claim:other,weatherStation:{...DETAIL.weatherStation,claimCaseId:100}}))
    .always("GET","/api/insurance/admin/claims/100/history?limit=20",()=>json(200,page([])));
  const reply=deferred();reply.promise.ignoreAbort=true;fx.on("GET","/api/insurance/admin/claims/101",reply.promise);
  await mount("claims");await act(async()=>setInput($('.review-selection-list-panel input[type=search]'),"근로자"));await settle();
  await press(".review-selection-list button",CLAIM.memberName);assert.equal($('.review-selection-list-panel input[type=search]').value,"근로자");
  await press(".review-selection-list button",other.memberName);reply.resolve(json(200,DETAIL));await settle();
  assert.match($(".review-selection-right").textContent,/다른 근로자/);assert.equal(location.hash,"#claims/100");
  assert.equal(fx.calls.find(call=>call.url==="/api/insurance/admin/claims/101").signal.aborted,true);
});
test("이력 조회 실패에서도 근무 근거는 유지하고 권한 오류 시에는 모두 숨김",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101/history?limit=20",empty(500));await mount("claims/101");
  assert.match($(".review-work-facts").textContent,/경기 가평군/);assert.match($(".review-decision").textContent,/처리 이력을 확인하지 못/);
  await go("#contracts");fx.on("GET","/api/insurance/admin/claims/101/history?limit=20",empty(403));await go("#claims/101");
  assert.ok($(".admin-access-error"));assert.ok(!$(".review-work-facts"));
});
test("실제 서버 반려 이력이 진행 단계의 처리 시각과 사유에 표시",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101",json(200,{...DETAIL,claim:{...CLAIM,status:"REJECTED"}}))
    .on("GET","/api/insurance/admin/claims/101/history?limit=20",json(200,page([{...HISTORY,action:"REJECT",toStatus:"REJECTED",reason:"실제 API 반려 사유",createdAt:"2026-12-01T18:10:00+09:00"}])));
  await mount("claims/101");assert.match($(".review-tracking-steps").textContent,/반려 처리/);
  // 반려는 심사 결정이 아니라 마지막 단계에 '반려'로 표시하고, 지급 단계는 보이지 않는다.
  const last=$(".review-tracking-steps li:last-child");assert.match(last.textContent,/^반려/);assert.ok(last.className.includes("step-rejected"));
  assert.ok(![...container.querySelectorAll(".review-tracking-steps li > strong")].some(e=>e.textContent==="지급"));
  assert.match($(".review-tracking-steps li:nth-child(4)").textContent,/심사 완료/);
  assert.equal($(".review-tracking-steps .step-current"),null);
  assert.match($(".amount-summary").textContent,/반려로 지급 없음/);assert.ok(!$(".review-decision").textContent.includes("승인에 필요한 점수와 지급표"));
  assert.ok(!$(".review-tracking-steps").textContent.includes("처리 일시 미기록"));
  assert.match($(".review-decision").textContent,/실제 API 반려 사유/);
});
test("preview 더보기의 지연 JSON 권한 오류도 기존 자료를 제거",async()=>{
  fx.on("GET","/api/insurance/admin/claims?limit=20",json(200,page([CLAIM],true)));await mount("claims");
  fx.on("GET","/api/insurance/admin/claims?limit=20&beforeId=101",call=>stalledJson(403,call.signal));
  await press("button","더 불러오기");assert.ok($(".admin-access-error"));assert.ok(!$(".review-selection-list"));
});
test("preview 재시도 완료 후 새 상세를 조회하면서 실행 결과 안내를 유지",async()=>{
  await mount(`weather/${JOB.id}`);await press("button","재시도 준비");
  fx.on("GET","/api/insurance/auth/csrf",json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}))
    .on("POST",`/api/insurance/admin/weather/collection-jobs/${JOB.id}/retry`,json(200,COLLECTION));
  fx.always("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,()=>json(200,SUCCESS_JOB))
    .always("GET","/api/insurance/admin/weather/collections/501",()=>json(200,{collection:COLLECTION,pages:["not-for-ui"]}));
  await press("button","재시도 실행");assert.match(container.textContent,/수집 결과를 확인했어요/);
  assert.match($(".data-meta").textContent,/144건/);assert.ok(!container.textContent.includes("not-for-ui"));
});

// PR #87: 계약 개별 링크·부분 실패·기상 조건/부가 근거·심사 근거 회귀.
test("첫 20개 밖의 계약 링크는 상세 API로 읽어 기존 시트에 강조 표시",async()=>{
  const newest=Array.from({length:20},(_,i)=>({...CONTRACT,id:100-i}));
  fx.on("GET","/api/insurance/admin/contracts?limit=20",json(200,page(newest,true)));
  for(const contract of newest)fx.always("GET",`/api/insurance/admin/claims?limit=20&memberId=3&contractId=${contract.id}`,()=>json(200,page([])));
  await mount("contracts/42","");assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,21);
  assert.match($(".contract-linked-row").textContent,/#42/);assert.match($(".contract-linked-row").textContent,/경기 가평군/);
  assert.ok(fx.calls.some(c=>c.url==="/api/insurance/admin/contracts/42"));assert.ok(byText(container,"button","더 불러오기"));
});
test("없는 계약 링크는 목록을 남기고 계약 404를 구분해 표시",async()=>{
  fx.on("GET","/api/insurance/admin/contracts/999",json(404,{code:"CONTRACT_NOT_FOUND"}));await mount("contracts/999","");
  assert.match(container.textContent,/계약을 찾을 수 없어요/);assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,1);assert.equal($(".contract-linked-row"),null);
});
test("한 접수 상세 500에서도 계약과 접수 요약·다음 커서를 보존하고 장애 행에 표시",async()=>{
  const second={...CONTRACT,id:41,memberName:"다른 계약 고객"};
  fx.on("GET","/api/insurance/admin/contracts?limit=20",json(200,page([CONTRACT,second],true)))
    .always("GET","/api/insurance/admin/claims?limit=20&memberId=3&contractId=41",()=>json(200,page([])))
    .on("GET","/api/insurance/admin/claims/101",empty(500));
  await mount("contracts","");assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,2);
  assert.match($(".contract-sheet tbody").textContent,/#101/);assert.match($(".contract-sheet tbody").textContent,/근무 상세 조회 실패/);assert.match($(".contract-sheet tbody").textContent,/다른 계약 고객/);
  fx.on("GET","/api/insurance/admin/contracts?limit=20&beforeId=41",json(200,page([])));await press("button","더 불러오기");
  assert.ok(fx.calls.some(c=>c.url.endsWith("beforeId=41")));assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,2);
});
test("다음 계약 페이지의 접수 상세 실패도 정상 계약을 추가하고 다음 커서를 전진",async()=>{
  fx.on("GET","/api/insurance/admin/contracts?limit=20",json(200,page([CONTRACT],true)));
  const older={...CONTRACT,id:41}, claim={...CLAIM,id:100,contractId:41};
  fx.on("GET","/api/insurance/admin/contracts?limit=20&beforeId=42",json(200,page([older],true)))
    .always("GET","/api/insurance/admin/claims?limit=20&memberId=3&contractId=41",()=>json(200,page([claim])))
    .on("GET","/api/insurance/admin/claims/100",empty(500));
  await mount("contracts","");await press("button","더 불러오기");assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,2);
  assert.match($(".contract-sheet tbody").textContent,/근무 상세 조회 실패/);
  fx.on("GET","/api/insurance/admin/contracts?limit=20&beforeId=41",json(200,page([])));await press("button","더 불러오기");assert.ok(fx.calls.some(c=>c.url.endsWith("beforeId=41")));
});
test("계약의 접수 상세 403은 부분 오류로 낮추지 않고 전체 자료를 숨김",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101",empty(403));await mount("contracts","");assert.ok($(".admin-access-error"));assert.equal($(".contract-sheet"),null);
});
test("날짜 변경은 새 회차를 조회하고 이전 검색·상세를 초기화",async()=>{
  await mount('weather',`weatherRunDate=${JOB.observationDate}&custom=keep`);
  await act(async()=>setInput($('[aria-label="작업 목록 관측소 검색"]'),'없는 관측소'));await settle();
  await act(async()=>setInput($('[aria-label="수집 기준일"]'),'2026-11-29'));await settle();
  assert.ok(fx.calls.some(c=>c.url==='/api/insurance/admin/weather/batches?date=2026-11-29'));
  assert.equal($('[aria-label="작업 목록 관측소 검색"]').value,'');assert.equal(new URL(location.href).searchParams.get('custom'),'keep');
});
test("회차 검색과 상태 필터는 작업 목록에 적용하고 로그에는 적용하지 않음",async()=>{
  fx.on('GET','/api/insurance/admin/weather/batches?date='+JOB.observationDate,json(200,progress()));
  fx.on('GET','/api/insurance/admin/weather/batches/history?date='+JOB.observationDate,json(200,historyFixture()));
  await mount('weather','weatherRunDate='+JOB.observationDate);
  await act(async()=>setInput($('[aria-label="작업 목록 관측소 검색"]'),STATION.stationCode));await settle();
  assert.equal(container.querySelectorAll('.preview-work-list>button').length,1);
  await press('.preview-batch-tabs button','수집 실패');assert.equal(container.querySelectorAll('.preview-work-list>button').length,0);
  await press('.preview-batch-tabs button','실시간 로그');assert.equal($('[aria-label="작업 목록 관측소 검색"]'),null);assert.equal(container.querySelectorAll('.live-event').length,2);
});
for(const extra of ["attempts","original"])test(`응답 유실 뒤 ${extra} 500에도 작업·재시도 유지, 같은 키 재전송과 부가 조회 복구`,async()=>{
  const job={...JOB,lastCollectionId:COLLECTION.id};
  fx.always("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,()=>json(200,job))
    .always("GET",`/api/insurance/admin/weather/collections/${COLLECTION.id}`,()=>json(200,{collection:COLLECTION}));
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test"}));
  const retry=`/api/insurance/admin/weather/collection-jobs/${JOB.id}/retry`;
  fx.on("POST",retry,new Error("lost"));await mount(`weather/${JOB.id}`,"");await press("button","재시도 준비");await press("button","재시도 실행");
  const first=fx.calls.find(c=>c.method==="POST");assert.ok(byText(container,"button","동일 요청 다시 보내기"));
  const path=extra==="attempts"?`/api/insurance/admin/weather/collection-jobs/${JOB.id}/attempts?limit=20`:`/api/insurance/admin/weather/collections/${COLLECTION.id}/observations`;
  fx.on("GET",path,empty(500));await go("#contracts");await go(`#weather/${JOB.id}`);
  assert.ok($(".preview-data-detail"));assert.ok(byText(container,"button","동일 요청 다시 보내기"));assert.match(container.textContent,/자료를 불러오지 못/);
  const same=deferred();fx.on("POST",retry,same.promise);await press("button","동일 요청 다시 보내기");
  const calls=fx.calls.filter(c=>c.method==="POST");assert.equal(calls.length,2);assert.equal(calls[1].init.headers["Idempotency-Key"],first.init.headers["Idempotency-Key"]);
  same.resolve(empty(503));await settle();
  await press("button",extra==="attempts"?"수집 이력 다시 조회":"관측자료 다시 조회");assert.ok(!container.textContent.includes(extra==="attempts"?"수집 시도 이력을 확인하지 못":"저장 원본 정보를 확인하지 못"));
});
test("시도 이력이 지연돼도 작업·재시도를 먼저 표시하고 원본 정보는 독립적으로 표시",async()=>{
  const waiting=deferred();fx.on("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,json(200,{...JOB,lastCollectionId:COLLECTION.id}))
    .on("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}/attempts?limit=20`,waiting.promise)
    .on("GET",`/api/insurance/admin/weather/collections/${COLLECTION.id}/observations`,json(200,evidence()));
  await mount(`weather/${JOB.id}`,"");assert.ok($(".admin-weather-retry"));assert.match(container.textContent,/144건/);assert.match(container.textContent,/수집 이력을 확인하고 있어요/);
  waiting.resolve(json(200,page([])));await settle();assert.ok(!container.textContent.includes("수집 이력을 확인하고 있어요"));
});
for(const path of [`/api/insurance/admin/weather/collection-jobs/${JOB.id}/attempts?limit=20`,`/api/insurance/admin/weather/collections/${COLLECTION.id}/observations`])test(`기상 부가 근거 403은 실제 작업과 재시도를 모두 숨김: ${path}`,async()=>{
  fx.on("GET",`/api/insurance/admin/weather/collection-jobs/${JOB.id}`,json(200,{...JOB,lastCollectionId:COLLECTION.id})).on("GET",path,empty(403));
  await mount(`weather/${JOB.id}`,"");assert.ok($(".admin-access-error"));assert.equal($(".admin-weather-retry"),null);
});
test("심사 근거는 작목·작업·작업군 코드를 이름으로 표시하고 관측소 선정 기준은 표시하지 않음",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101",json(200,{...DETAIL,work:{...DETAIL.work,agreedCropCode:"VC02100100100102",agreedWorkTypeCode:"0058",agreedWorkGroupId:"FACILITY_TRANSPLANTING"}}));
  await mount("claims/101","");const text=$(".review-work-facts").textContent;
  assert.match(text,/작물 \/ 작업노지가을배추 \/ 수확/);assert.match(text,/약정 작업군시설 정식/);assert.ok(!text.includes("FACILITY_TRANSPLANTING"));assert.ok(!text.includes("VC02100100100102"));
  assert.match(text,/477802A001/);assert.match(text,/1,250 m/);
  assert.ok(!text.includes("관측소 선정 기준"));assert.ok(!text.includes("nearest-gyeonggi-haversine-v1"));
});
test("코드표에 없는 작목·작업 코드는 이름을 지어내지 않고 미등록 코드로 표시",async()=>{
  await mount("claims/101","");
  assert.match($(".review-work-facts").textContent,/CABBAGE \(미등록 코드\) \/ HARVEST \(미등록 코드\)/);
});
test("지급 완료 이력은 거래참조값 없이 원뱅킹 지급 완료로만 표시",async()=>{
  const claim={...CLAIM,status:"PAID"};
  fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([claim])))
    .always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim,review:{ready:false,approved:true,blockedReason:"ALREADY_APPROVED",assessmentId:7,targetIndex:"R1",score:80,payoutBandId:8,amount:28460,ruleVersion:"payout-v1"}}))
    .always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([{...HISTORY,id:203,action:"PAYMENT_COMPLETED",fromStatus:"APPROVED",toStatus:"PAID",reason:"원뱅킹 지급 완료: 69c4c36f-fd73-40c2-b78e-e13d4d66e5e7",assessmentId:7},HISTORY])))
    .always("GET","/api/insurance/admin/claims/101/payout",()=>json(200,{payoutId:1,claimCaseId:101,amount:28460,currency:"KRW",status:"PAID",transactionRef:"69c4c36f-fd73-40c2-b78e-e13d4d66e5e7",requestedAt:"2026-12-06T22:35:00+09:00",paidAt:"2026-12-06T22:50:00+09:00"}));
  await mount("payments/101","");
  const history=$(".payment-history").textContent;
  assert.match(history,/지급 완료/);assert.match(history,/원뱅킹 지급 완료/);assert.ok(!container.textContent.includes("69c4c36f"));
});
test("작업군 미확보와 관측소 미선정을 확인된 근거처럼 대신 표시하지 않음",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101",json(200,{...DETAIL,work:{...DETAIL.work,agreedWorkGroupId:null},weatherStation:null}));
  await mount("claims/101","");assert.match($(".review-work-facts").textContent,/약정 작업군미확보/);assert.match($(".review-work-facts").textContent,/선정 관측소미선정/);assert.ok(!$(".review-work-facts").textContent.includes("477802A001"));
});


test("보류 확정과 심사 재개는 서버 상태·이력을 재조회하고 이전 보류 기록을 유지",async()=>{
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  const held={...CLAIM,status:"ON_HOLD",updatedAt:"2026-12-01T12:00:00+09:00"};
  const holdHistory={...HISTORY,id:202,actorId:ADMIN.id,action:"HOLD",fromStatus:"REVIEWING",toStatus:"ON_HOLD",reason:"자료 보완"};
  fx.on("POST","/api/insurance/admin/claims/101/hold",()=>{
    fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([held])));
    fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim:held}));
    fx.always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([holdHistory,HISTORY])));
    return empty(204);
  });
  await mount("claims/101");await press("button","보류 검토");
  await act(async()=>{setInput($("dialog textarea"),"자료 보완");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 보류 확정");
  assert.ok(!$("dialog"));assert.match(container.textContent,/보류 중/);
  assert.ok(byText(container,"button","심사 재개 검토"));assert.ok(!byText(container,"button","승인 검토"));
  // 보류는 최종 결정이 아니므로 심사 결정 단계에 멈춰 있고, 마지막 단계는 지급 그대로다.
  const decisionStep=$(".review-tracking-steps li:nth-child(4)");
  assert.ok(decisionStep.className.includes("step-held"));assert.ok(decisionStep.className.includes("step-current"));
  assert.match(decisionStep.textContent,/보류 중 · 심사 재개 대기/);assert.ok(!decisionStep.textContent.includes("대기 중"));
  assert.match($(".review-tracking-steps li:last-child").textContent,/^지급/);
  fx.on("POST","/api/insurance/admin/claims/101/resume",()=>{
    fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([CLAIM])));
    fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,DETAIL));
    fx.always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([{...holdHistory,id:203,action:"RESUME",fromStatus:"ON_HOLD",toStatus:"REVIEWING"},holdHistory,HISTORY])));
    return empty(204);
  });
  await press("button","심사 재개 검토");
  await act(async()=>{setInput($("dialog textarea"),"자료 확인 완료");click($("dialog input[type=checkbox]"));});
  await press("dialog button","심사 재개 확정");
  assert.ok(byText(container,"button","보류 검토"));assert.match($(".review-rejection-history").textContent,/보류/);assert.match($(".review-rejection-history").textContent,/심사 재개/);
  const calls=fx.calls.filter(c=>c.method==="POST");assert.equal(calls.length,2);
  assert.equal(JSON.parse(calls[1].init.body).expectedUpdatedAt,held.updatedAt);
});
test("승인 가능 점수·지급표 금액 표시 후 승인하고 지급은 실행하지 않음",async()=>{
  const decision={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R1",score:82.4,payoutBandId:8,amount:99610,ruleVersion:"payout-v1"};
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,review:decision}));
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  fx.on("POST","/api/insurance/admin/claims/101/approve",()=>{
    const approved={...CLAIM,status:"APPROVED"};
    fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([approved])));
    fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim:approved,review:{...decision,ready:false,approved:true,blockedReason:"ALREADY_APPROVED"}}));
    fx.always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([{...HISTORY,id:202,action:"APPROVE",toStatus:"APPROVED",actorId:ADMIN.id,assessmentId:7}])));
    return empty(204);
  });
  await mount("claims/101");assert.match($(".review-decision").textContent,/82.4/);assert.match($(".review-decision").textContent,/99,610/);
  assert.ok(!byText(container,"button","승인 검토").disabled);await press("button","승인 검토");
  assert.match($("dialog").textContent,/지급표 기준 금액/);
  await act(async()=>{setInput($("dialog textarea"),"산정 근거 확인");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 승인 확정");
  // 승인 204는 지급 완료가 아니다. 승인 완료와 지급 진행을 구분해 표시한다.
  assert.ok(!$("dialog"));assert.match(container.textContent,/승인 완료/);assert.ok(!container.textContent.includes("보험금 지급이 완료됐어요"));assert.ok(!byText(container,"button","승인 검토"));
  assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);assert.ok(!fx.calls.some(c=>/\/pay$/.test(c.url)));
});
test("기존 반려 확인 창은 이전 토큰을 보내고 409에서는 상태를 바꾸지 않음",async()=>{
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  await mount("claims/101");await press("button","반려 검토");
  const resumed={...CLAIM,updatedAt:"2026-12-02T09:00:00+09:00"};
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim:resumed}));
  fx.always("GET","/api/insurance/admin/claims/101/history?limit=20",()=>json(200,page([
    {...HISTORY,id:203,action:"RESUME",fromStatus:"ON_HOLD",toStatus:"REVIEWING",reason:"자료 재확인 완료"},
    {...HISTORY,id:202,action:"HOLD",fromStatus:"REVIEWING",toStatus:"ON_HOLD",reason:"확인 보류"},HISTORY])));
  fx.on("POST","/api/insurance/admin/claims/101/reject",call=>{
    assert.equal(JSON.parse(call.init.body).expectedUpdatedAt,CLAIM.updatedAt);
    return json(409,{code:"CLAIM_STATE_CHANGED"});
  });
  await act(async()=>{setInput($("dialog textarea"),"이전 상세에서 판단");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 반려 확정");
  assert.match($("dialog [role=alert]").textContent,/변경됐어요/);
  assert.ok(byText(container,"dialog button","접수 반려 확정").disabled);
  await press("dialog button","취소");await go("#claims");await go("#claims/101");
  assert.match($(".review-rejection-history").textContent,/자료 재확인 완료/);
  assert.ok(byText(container,"button","반려 검토"));assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);
});

test("승인 확인은 상세에서 본 정책 버전을 유지하고 변경 응답에는 승인 완료로 표시하지 않음",async()=>{
  const review={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R1",score:90,payoutBandId:8,amount:99610,ruleVersion:"payout-v1"};
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,review}));
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  await mount("claims/101");await press("button","승인 검토");
  fx.on("POST","/api/insurance/admin/claims/101/approve",call=>{
    const body=JSON.parse(call.init.body);assert.equal(body.expectedRuleVersion,"payout-v1");assert.equal(body.expectedAmount,99610);
    return json(409,{code:"APPROVAL_RESULT_CHANGED"});
  });
  await act(async()=>{setInput($("dialog textarea"),"정책 확인");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 승인 확정");assert.match($("dialog [role=alert]").textContent,/변경됐어요/);
  assert.ok(byText(container,"dialog button","접수 승인 확정").disabled);assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);
});

test("승인 스냅샷이 없는 과거 승인 건은 지급표 금액이 달라져도 승인 금액 미확인",async()=>{
  const claim={...CLAIM,status:"APPROVED"};
  const review={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R1",score:90,payoutBandId:8,amount:99610,ruleVersion:"payout-v1"};
  fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([claim])));
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim,review}));
  await mount("payments/101");assert.equal($(".payment-amount-box strong").textContent,"미확인");
  assert.ok(!$(".payment-amount-box").textContent.includes("99,610"));
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim,review:{...review,amount:56920,ruleVersion:"payout-v2"}}));
  await go("#claims");await go("#payments/101");
  assert.equal($(".payment-amount-box strong").textContent,"미확인");assert.ok(!$(".payment-amount-box").textContent.includes("56,920"));
  // 지급은 최종 승인 시 서버가 시작한다. 서버 접수 지급 화면에는 별도 지급 실행 버튼이 없다.
  assert.ok(!byText(container,"button","모의 지급 진행"));assert.ok(!byText(container,"button","지급 실행"));assert.equal(fx.calls.filter(c=>c.method==="POST").length,0);
});

test("연간 잔여 한도가 작은 경우 차감된 승인 금액과 지급표 원래 금액을 함께 확인",async()=>{
  const review={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R1",score:90,payoutBandId:8,amount:50390,ruleVersion:"payout-v1",scheduledAmount:99610,annualLimit:150000,annualRemaining:50390};
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,review}));
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
  fx.on("POST","/api/insurance/admin/claims/101/approve",call=>{
    assert.equal(JSON.parse(call.init.body).expectedAmount,50390);
    fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,claim:{...CLAIM,status:"APPROVED"},review:{...review,ready:false,approved:true,blockedReason:"ALREADY_APPROVED"}}));
    return empty(204);
  });
  await mount("claims/101");await press("button","승인 검토");
  assert.match($("dialog").textContent,/연간 잔여 한도 적용 금액/);assert.match($("dialog").textContent,/지급표 산정액 99,610원/);
  assert.match($("dialog").textContent,/승인 전 잔여 한도 50,390원/);
  await act(async()=>{setInput($("dialog textarea"),"잔여 한도 확인");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 승인 확정");assert.ok(!$("dialog"));assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);
});

test("지급표 미등록은 승인 비활성 사유로 표시하고 보류는 가능",async()=>{
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,review:{ready:false,approved:false,blockedReason:"PAYOUT_TABLE_MISSING",assessmentId:null,targetIndex:null,score:null,payoutBandId:null,amount:null,ruleVersion:null}}));
  await mount("claims/101");assert.match($(".review-decision").textContent,/지급표가 아직 등록되지/);
  assert.ok(byText(container,"button","승인 검토").disabled);assert.ok(!byText(container,"button","보류 검토").disabled);
});

test("도농 작업군만 있는 신규 접수도 상세와 작업명을 표시한다",async()=>{
  fx.on("GET","/api/insurance/admin/claims/101",json(200,{...DETAIL,work:{...DETAIL.work,agreedWorkTypeCode:null,agreedWorkGroupId:"OPEN_FIELD_HARVEST"}}));
  await mount("claims/101","");
  assert.ok($(".review-workspace"));
  assert.match($(".review-work-facts").textContent,/노지 수확/);
  assert.ok(!container.textContent.includes("응답 내용을 확인하지 못했어요"));
});

test("서버 접수에 근무 좌표·선정 관측소가 있으면 자료 확인 단계를 완료로 표시하고 관측소 선정 시각을 사용",async()=>{
  await mount("claims/101","");
  const step=[...container.querySelectorAll(".review-tracking-steps li")].find(li=>li.textContent.includes("자료 확인"));
  assert.ok(step.className.includes("step-done"));assert.match(step.textContent,/18:00/);assert.match(step.textContent,/근무·기상 자료 준비/);
  assert.ok(!step.textContent.includes("대기 중"));assert.ok(!step.textContent.includes("모델 연동 대기"));
  assert.match(byText(container,".customer-filters button","자료 확인 필요").textContent,/자료 확인 필요\s*0/);
});
test("선정 관측소가 없는 서버 접수만 자료 확인 필요로 분류",async()=>{
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,{...DETAIL,weatherStation:null}));
  await mount("claims/101","");
  const step=[...container.querySelectorAll(".review-tracking-steps li")].find(li=>li.textContent.includes("자료 확인"));
  assert.ok(!step.className.includes("step-done"));
  assert.match(byText(container,".customer-filters button","자료 확인 필요").textContent,/자료 확인 필요\s*1/);
});
test("심사 상세 하단에 접수 증빙 자료 영역을 표시하지 않음",async()=>{
  await mount("claims/101","");
  assert.ok(!container.textContent.includes("증빙 자료"));assert.ok(!fx.calls.some(call=>call.url.includes("/documents")));
});
