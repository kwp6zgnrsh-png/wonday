import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, flush, installDom, installFetch, installTimers, json, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, HISTORY, page } from "./fixtures.mjs";
import { READY_REVIEW, detailWith } from "./payout-fixtures.mjs";
import { STATION } from "./weather-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React=await import("react"), {createRoot}=await import("react-dom/client");
const {act,createElement:h}=React, vite=await viteServer(); after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/App.tsx");
const {ASSESSMENT_POLL_MS,ASSESSMENT_POLL_LIMIT}=await vite.ssrLoadModule("/src/hooks/useClaimAssessment.ts");
const DETAIL_URL="/api/insurance/admin/claims/101", HISTORY_URL="/api/insurance/admin/claims/101/history?limit=20";
const REQUEST_URL="/api/insurance/admin/claims/101/assessment-requests";
const AUTO_ID="7d8f8c1e-1111-3aaa-8bbb-0123456789ab", MANUAL_ID="0f0e0d0c-2222-4bbb-9ccc-abcdefabcdef";
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
let fx,timers,polls,root,container;
const $=selector=>container.querySelector(selector);
const settle=async()=>{await act(async()=>{await flush();});};
async function mount(route){history.replaceState(null,"","/#"+route);container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
const retry=()=>$(".assessment-retry");
const approve=()=>byText(container,"button","승인 검토");
const posts=()=>fx.calls.filter(call=>call.method==="POST");
const jobCalls=id=>fx.calls.filter(call=>call.url==="/api/insurance/admin/assessment-requests/"+id);
const detailCalls=()=>fx.calls.filter(call=>call.url===DETAIL_URL);
const latest=(requestId,status,extra={})=>({requestId,status,targetIndex:"R1",assessmentId:status==="CALCULATED"?8:null,errorCode:null,
  requestedAt:"2026-12-08T10:00:00+09:00",completedAt:status==="REQUESTED"?null:"2026-12-08T10:01:00+09:00",automatic:requestId===AUTO_ID,...extra});
const detail=(assessment,review=READY_REVIEW)=>({...detailWith("REVIEWING",101,review),assessment});
const job=(requestId,status,extra={})=>({jobId:41,requestId,claimCaseId:101,targetIndex:"R1",status,assessmentId:status==="CALCULATED"?8:null,errorCode:null,
  requestedAt:"2026-12-08T10:00:00+09:00",completedAt:status==="REQUESTED"?null:"2026-12-08T10:01:00+09:00",...extra});
// 계산 상태 자동 조회 타이머만 붙잡아 테스트가 직접 실행한다.
function installPollTimers(){
  const original=globalThis.setTimeout, originalClear=globalThis.clearTimeout; const pending=new Map(); let next=0;
  globalThis.setTimeout=(fn,delay,...args)=>{ if(delay!==ASSESSMENT_POLL_MS)return original(fn,delay,...args); const id=`assessment-${++next}`;pending.set(id,()=>fn(...args));return id; };
  globalThis.clearTimeout=id=>{ if(!pending.delete(id))originalClear(id); };
  return { pending, async fire(){ const [id,fn]=[...pending][0]??[];assert.ok(fn,"예약된 계산 조회가 없음");pending.delete(id);await act(async()=>fn());await settle(); },
    restore(){globalThis.setTimeout=original;globalThis.clearTimeout=originalClear;} };
}
const serve=value=>fx.always("GET",DETAIL_URL,()=>json(200,value));
beforeEach(()=>{
  localStorage.clear();sessionStorage.clear();fx=installFetch();timers=installTimers();polls=installPollTimers();
  const today=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN))
    .always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}))
    .always("GET","/api/insurance/admin/dashboard?days=7",()=>json(200,dashboardFixture()))
    .always("GET","/api/insurance/weather/stations",()=>json(200,[STATION]))
    .always("GET",'/api/insurance/admin/weather/batches?date='+today,()=>json(200,{date:today,runs:[],stations:[]}))
    .always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([{...CLAIM,status:"REVIEWING"}])))
    .always("GET",HISTORY_URL,()=>json(200,page([HISTORY])));
  serve(detail({enabled:true,requestable:true,latest:latest(AUTO_ID,"CALCULATED")}));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}polls.restore();timers.restore();});

test("재요청은 산정액 행 오른쪽에 있고, 누르면 새 요청 키로 한 번만 요청한 뒤 계산 중 표시와 승인 잠금을 보여 줌",async()=>{
  await mount("claims/101");
  assert.ok(retry(),"재요청 버튼");assert.ok(retry().closest(".amount-summary"));assert.equal(retry().textContent,"재요청");
  // 화면 진입만으로는 계산을 요청하지 않는다.
  assert.equal(posts().length,0);assert.equal(polls.pending.size,0);
  assert.match(container.textContent,/82\.4/);assert.equal(approve().disabled,false);
  fx.on("POST",REQUEST_URL,()=>json(202,job(MANUAL_ID,"REQUESTED")));
  await act(async()=>click(retry()));await settle();
  const post=posts();assert.equal(post.length,1);
  const headers=new Headers(post[0].init.headers);
  assert.match(headers.get("Idempotency-Key"),UUID);assert.equal(headers.get("X-CSRF-TOKEN"),"test-csrf");
  assert.equal(retry().disabled,true);assert.match(retry().textContent,/계산 중/);assert.ok($(".assessment-spinner"));
  assert.ok($(".score-summary.assessment-loading"));assert.ok($(".amount-summary.assessment-loading"));
  assert.match(container.textContent,/위험지수를 다시 계산하고 있어요/);
  assert.equal(approve().disabled,true);
  // 계산 중에 다시 눌러도 요청하지 않는다.
  await act(async()=>click(retry()));await settle();assert.equal(posts().length,1);
  fx.always("GET","/api/insurance/admin/assessment-requests/"+MANUAL_ID,()=>json(200,job(MANUAL_ID,"REQUESTED")));
  await polls.fire();assert.equal(jobCalls(MANUAL_ID).length,1);assert.equal(polls.pending.size,1);
  // 계산이 끝나면 상세를 다시 읽어 서버가 준 새 점수와 산정액을 보여 준다.
  const before=detailCalls().length;
  serve(detail({enabled:true,requestable:true,latest:latest(MANUAL_ID,"CALCULATED")},{...READY_REVIEW,assessmentId:8,score:90.65,amount:120000}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+MANUAL_ID,()=>json(200,job(MANUAL_ID,"CALCULATED")));
  await polls.fire();
  assert.ok(detailCalls().length>before);assert.equal(polls.pending.size,0);
  assert.match(container.textContent,/90\.65/);assert.match(container.textContent,/120,000원/);
  assert.equal(retry().textContent,"재요청");assert.equal(retry().disabled,false);assert.equal(approve().disabled,false);
  assert.ok(!$(".assessment-loading"));assert.equal(posts().length,1);
});

test("계산 기능이 꺼져 있거나 심사 대기가 아니면 재요청 버튼을 보여 주지 않음",async()=>{
  serve(detail({enabled:false,requestable:false,latest:null}));
  await mount("claims/101");
  assert.ok($(".amount-summary"));assert.equal(retry(),null);assert.equal(posts().length,0);
});

test("서버 자동 요청이 계산 중이면 요청 없이 진행 상태만 이어서 확인함",async()=>{
  serve(detail({enabled:true,requestable:false,latest:latest(AUTO_ID,"REQUESTED")},{...READY_REVIEW,ready:false,blockedReason:"MODEL_CALCULATION_IN_PROGRESS"}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+AUTO_ID,()=>json(200,job(AUTO_ID,"REQUESTED")));
  await mount("claims/101");
  assert.equal(posts().length,0);assert.equal(retry().disabled,true);assert.match(retry().textContent,/계산 중/);
  assert.equal(polls.pending.size,1);await polls.fire();assert.equal(jobCalls(AUTO_ID).length,1);
  serve(detail({enabled:true,requestable:true,latest:latest(AUTO_ID,"CALCULATED")}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+AUTO_ID,()=>json(200,job(AUTO_ID,"CALCULATED")));
  await polls.fire();
  assert.equal(polls.pending.size,0);assert.equal(retry().textContent,"재요청");assert.equal(posts().length,0);
});

test("이미 계산 중(409)이면 안내하고 상세를 다시 읽어 진행 중인 요청을 확인함",async()=>{
  await mount("claims/101");
  fx.on("POST",REQUEST_URL,()=>{
    serve(detail({enabled:true,requestable:false,latest:latest(AUTO_ID,"REQUESTED")}));
    return json(409,{code:"ASSESSMENT_ALREADY_REQUESTED",message:"server text"});
  });
  fx.always("GET","/api/insurance/admin/assessment-requests/"+AUTO_ID,()=>json(200,job(AUTO_ID,"REQUESTED")));
  await act(async()=>click(retry()));await settle();
  assert.equal(posts().length,1);assert.ok(!container.textContent.includes("server text"));
  assert.match(retry().textContent,/계산 중/);assert.equal(polls.pending.size,1);
  await polls.fire();assert.equal(jobCalls(AUTO_ID).length,1);
});

test("응답을 받지 못한 요청은 다시 누를 때 같은 요청 키를 씀",async()=>{
  await mount("claims/101");
  fx.on("POST",REQUEST_URL,()=>Promise.reject(new TypeError("network")));
  await act(async()=>click(retry()));await settle();
  assert.match(container.textContent,/다시 시도해 주세요|연결 상태/);assert.equal(retry().disabled,false);
  fx.on("POST",REQUEST_URL,()=>json(200,job(MANUAL_ID,"REQUESTED")));
  await act(async()=>click(retry()));await settle();
  const [first,second]=posts().map(call=>new Headers(call.init.headers).get("Idempotency-Key"));
  assert.equal(first,second);
});

test("계산이 끝났지만 실패하면 실패 안내를 보여 주고 다시 요청할 수 있음",async()=>{
  await mount("claims/101");
  fx.on("POST",REQUEST_URL,()=>json(202,job(MANUAL_ID,"REQUESTED")));
  await act(async()=>click(retry()));await settle();
  serve(detail({enabled:true,requestable:true,latest:latest(MANUAL_ID,"FAILED",{errorCode:"WORKER_FAILED"})}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+MANUAL_ID,()=>json(200,job(MANUAL_ID,"FAILED",{errorCode:"WORKER_FAILED"})));
  await polls.fire();
  assert.match(container.textContent,/계산이 실패했어요 \(WORKER_FAILED\)/);assert.equal(retry().disabled,false);
});

test("기상 자료 부족으로 보류(PENDING)되면 점수 대신 보류 사유를 안내함",async()=>{
  await mount("claims/101");
  fx.on("POST",REQUEST_URL,()=>json(202,job(MANUAL_ID,"REQUESTED")));
  await act(async()=>click(retry()));await settle();
  serve(detail({enabled:true,requestable:true,latest:latest(MANUAL_ID,"PENDING",{errorCode:"INSUFFICIENT_WEATHER"})},
    {...READY_REVIEW,ready:false,blockedReason:"MODEL_QUALITY_PENDING",assessmentId:null,score:null,amount:null,payoutBandId:null}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+MANUAL_ID,()=>json(200,job(MANUAL_ID,"PENDING",{errorCode:"INSUFFICIENT_WEATHER"})));
  await polls.fire();
  assert.match(container.textContent,/기상 자료가 부족해 위험지수를 계산하지 못했어요 \(INSUFFICIENT_WEATHER\)/);
  assert.equal(retry().disabled,false);assert.equal(polls.pending.size,0);
});

test("계산은 끝났지만 승인할 수 없으면(지급표 없음) 점수는 보여 주고 산정액은 표시하지 않음",async()=>{
  serve(detail({enabled:true,requestable:true,latest:latest(MANUAL_ID,"CALCULATED",{score:10.25})},
    {...READY_REVIEW,ready:false,blockedReason:"PAYOUT_TABLE_MISSING",assessmentId:null,targetIndex:null,score:null,amount:null,payoutBandId:null,ruleVersion:null}));
  await mount("claims/101");
  assert.match($(".score-summary").textContent,/R1 위험지수10\.25 \/ 100/);
  assert.match($(".amount-summary").textContent,/지급표 확인 필요/);
  assert.match(container.textContent,/지급표가 아직 등록되지 않았어요/);
  assert.equal(approve().disabled,true);
});

for (const [reason,label] of [["NO_PAYABLE_AMOUNT","지급 대상 아님"],["MODEL_RESULT_NOT_PAYABLE","지급 대상 아님"],["ANNUAL_LIMIT_EXHAUSTED","한도 소진"],
  ["DAILY_ALREADY_APPROVED","당일 지급 완료"],["PAYOUT_TABLE_AMBIGUOUS","지급표 확인 필요"],["MODEL_QUALITY_PENDING","확인 필요"]]) {
  test(`승인 불가 사유 ${reason}이면 산정액 자리에 '${label}'을 표시함`,async()=>{
    serve(detail({enabled:true,requestable:true,latest:latest(MANUAL_ID,"CALCULATED",{score:10.25})},
      {...READY_REVIEW,ready:false,blockedReason:reason,assessmentId:null,targetIndex:null,score:null,amount:null,payoutBandId:null,ruleVersion:null}));
    await mount("claims/101");
    assert.equal($(".amount-summary strong").textContent,label);
  });
}

test("반려된 접수도 계산이 끝난 점수를 보여 주고, 진행 단계 분석 결과에 점수를 표시함",async()=>{
  fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([{...CLAIM,status:"REJECTED"}])));
  serve({...detailWith("REJECTED",101,{...READY_REVIEW,ready:false,blockedReason:"CLAIM_NOT_REVIEWING",assessmentId:null,targetIndex:null,score:null,amount:null,payoutBandId:null,ruleVersion:null}),
    assessment:{enabled:true,requestable:false,latest:latest(MANUAL_ID,"CALCULATED",{score:10.25})}});
  await mount("claims/101");
  assert.match($(".score-summary").textContent,/R1 위험지수10\.25 \/ 100/);
  assert.match($(".amount-summary").textContent,/반려로 지급 없음/);
  assert.equal(retry(),null);
  assert.match($(".review-tracking-steps li:nth-child(3)").textContent,/R1 위험지수 10\.25점/);
  assert.ok($(".review-tracking-steps li:nth-child(3)").className.includes("step-done"));
});

test("계산 완료가 아닌 요청에 점수가 있으면 응답을 신뢰하지 않음",async()=>{
  serve(detail({enabled:true,requestable:false,latest:latest(AUTO_ID,"REQUESTED",{score:50})}));
  await mount("claims/101");
  assert.equal(retry(),null);assert.ok(!container.textContent.includes("50 / 100"));
});

test("약 2분 동안 결과가 없으면 자동 조회를 멈추고 길어지고 있다고 안내함",async()=>{
  serve(detail({enabled:true,requestable:false,latest:latest(AUTO_ID,"REQUESTED")}));
  fx.always("GET","/api/insurance/admin/assessment-requests/"+AUTO_ID,()=>json(200,job(AUTO_ID,"REQUESTED")));
  await mount("claims/101");
  for(let i=0;i<=ASSESSMENT_POLL_LIMIT;i+=1)await polls.fire();
  assert.equal(polls.pending.size,0);assert.equal(jobCalls(AUTO_ID).length,ASSESSMENT_POLL_LIMIT+1);
  assert.match(container.textContent,/계산이 길어지고 있어요/);assert.ok(!$(".assessment-loading"));
});
