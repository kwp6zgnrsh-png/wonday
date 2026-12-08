import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, HISTORY, page } from "./fixtures.mjs";
import { APPROVED_REVIEW, READY_REVIEW, claimWith, detailWith, payout } from "./payout-fixtures.mjs";
import { STATION } from "./weather-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React=await import("react"), {createRoot}=await import("react-dom/client");
const {act,createElement:h}=React, vite=await viteServer(); after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/App.tsx");
const {PAYOUT_POLL_MS}=await vite.ssrLoadModule("/src/hooks/useClaimPayout.ts");
const PAYOUT="/api/insurance/admin/claims/101/payout", DETAIL_URL="/api/insurance/admin/claims/101", HISTORY_URL="/api/insurance/admin/claims/101/history?limit=20";
let fx,timers,polls,root,container;
const $=selector=>container.querySelector(selector);
const settle=async()=>{await act(async()=>{await flush();});};
async function press(selector,text){const button=byText(container,selector,text);assert.ok(button,text);await act(async()=>click(button));await settle();}
async function go(hash){await act(async()=>{location.hash=hash;window.dispatchEvent(new HashChangeEvent("hashchange"));});await settle();}
async function mount(route){history.replaceState(null,"","/#"+route);container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
const posts=()=>fx.calls.filter(call=>call.method==="POST");
const payoutCalls=(url=PAYOUT)=>fx.calls.filter(call=>call.url===url);
const panel=()=>$("[aria-label='보험금 지급 상태']");
// 지급 상태 자동 조회 타이머만 붙잡아 테스트가 직접 실행한다.
function installPollTimers(){
  const original=globalThis.setTimeout, originalClear=globalThis.clearTimeout; const pending=new Map(); let next=0;
  globalThis.setTimeout=(fn,delay,...args)=>{ if(delay!==PAYOUT_POLL_MS)return original(fn,delay,...args); const id=`poll-${++next}`;pending.set(id,()=>fn(...args));return id; };
  globalThis.clearTimeout=id=>{ if(!pending.delete(id))originalClear(id); };
  return { pending, async fire(){ const [id,fn]=[...pending][0]??[];assert.ok(fn,"예약된 지급 조회가 없음");pending.delete(id);await act(async()=>fn());await settle(); },
    restore(){globalThis.setTimeout=original;globalThis.clearTimeout=originalClear;} };
}
function approveFlow(){
  fx.always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}));
}
async function confirmApproval(){
  await press("button","승인 검토");
  await act(async()=>{setInput($("dialog textarea"),"승인 근거 확인");click($("dialog input[type=checkbox]"));});
  await press("dialog button","접수 승인 확정");
}
beforeEach(()=>{
  localStorage.clear();sessionStorage.clear();fx=installFetch();timers=installTimers();polls=installPollTimers();
  window.HTMLDialogElement.prototype.showModal=function(){this.open=true;};window.HTMLDialogElement.prototype.close=function(){this.open=false;};
  const today=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN))
    .always("GET","/api/insurance/admin/dashboard?days=7",()=>json(200,dashboardFixture()))
    .always("GET","/api/insurance/weather/stations",()=>json(200,[STATION]))
    .always("GET",'/api/insurance/admin/weather/batches?date='+today,()=>json(200,{date:today,runs:[],stations:[]}))
    .always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([CLAIM])))
    .always("GET",DETAIL_URL,()=>json(200,detailWith("REVIEWING",101,READY_REVIEW)))
    .always("GET",HISTORY_URL,()=>json(200,page([HISTORY])));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}polls.restore();timers.restore();});

const approvedServer=(status="APPROVED")=>{
  fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([claimWith(status)])));
  fx.always("GET",DETAIL_URL,()=>json(200,detailWith(status)));
  fx.always("GET",HISTORY_URL,()=>json(200,page([{...HISTORY,id:202,action:"APPROVE",fromStatus:"REVIEWING",toStatus:"APPROVED",actorId:ADMIN.id,assessmentId:7},HISTORY])));
};

test("승인 204 뒤 지급 결과 확인 중(CONFIRMING)이면 지급 완료로 표시하지 않고, PAID를 확인하면 자동 조회를 멈춤",async()=>{
  approveFlow();
  fx.on("POST","/api/insurance/admin/claims/101/approve",()=>{approvedServer();fx.always("GET",PAYOUT,()=>json(200,payout("CONFIRMING")));return empty(204);});
  await mount("claims/101");await confirmApproval();
  assert.equal(posts().length,1);assert.ok(!$("dialog"));
  // 승인 후 상세·이력·지급 상태를 다시 읽는다.
  assert.ok(fx.calls.filter(c=>c.url===DETAIL_URL).length>=2);assert.ok(fx.calls.filter(c=>c.url===HISTORY_URL).length>=2);assert.equal(payoutCalls().length,1);
  assert.match(container.textContent,/최종 승인이 저장됐어요/);
  assert.match(panel().textContent,/지급 결과 확인 중/);assert.match(panel().textContent,/지급 완료 전/);
  assert.ok(!panel().textContent.includes("88,000"+"원 · 지급 완료"));assert.ok(!container.textContent.includes("보험금 지급이 완료됐어요"));
  assert.ok(!$(".review-tracking-steps li:last-child").className.includes("step-done"));
  assert.equal(polls.pending.size,1);
  // 다음 조회에서도 확인 중이면 계속 확인한다.
  await polls.fire();assert.equal(payoutCalls().length,2);assert.equal(polls.pending.size,1);
  // 지급 완료로 바뀌면 상세·이력을 한 번 다시 읽고 자동 조회를 멈춘다.
  approvedServer("PAID");fx.always("GET",PAYOUT,()=>json(200,payout("PAID")));
  await polls.fire();
  assert.match(panel().textContent,/지급 완료/);assert.match(panel().textContent,/88,000원/);assert.match(panel().textContent,/10:05/);
  assert.equal(polls.pending.size,0);assert.equal(posts().length,1);
  assert.ok(!container.textContent.includes("wb-txn-secret-ref"));
});

test("PAID 응답의 실제 지급 금액·완료 시각을 표시하고 승인 금액으로 대체하지 않음",async()=>{
  approvedServer("PAID");fx.always("GET",PAYOUT,()=>json(200,payout("PAID")));
  await mount("payments/101");
  assert.match(panel().textContent,/실제 지급 금액88,000원/);assert.match(panel().textContent,/지급 완료 시각.*10:05/);
  assert.match(panel().textContent,/지급 요청 시각.*10:00/);assert.match($(".payment-amount-box").textContent,/99,610원/);
  assert.ok(!container.textContent.includes("wb-txn-secret-ref"));assert.equal(polls.pending.size,0);
  assert.ok(!byText(container,"button","모의 지급 진행"));assert.equal(posts().length,0);
});

test("승인 확정 중복 클릭은 한 번만 전송하고, 응답이 유실되면 승인을 다시 보내지 않고 서버 상태를 먼저 확인",async()=>{
  approveFlow();const reply=deferred();
  fx.on("POST","/api/insurance/admin/claims/101/approve",reply.promise);
  await mount("claims/101");
  await press("button","승인 검토");await act(async()=>{setInput($("dialog textarea"),"승인 근거 확인");click($("dialog input[type=checkbox]"));});
  const confirm=byText(container,"dialog button","접수 승인 확정");
  await act(async()=>{click(confirm);click(confirm);});await settle();
  assert.equal(posts().length,1);assert.ok(byText(container,"dialog button","저장 중").disabled);
  // 서버는 승인을 저장했지만 응답이 유실된 경우
  approvedServer();fx.always("GET",PAYOUT,()=>json(200,payout("READY")));
  await act(async()=>{reply.resolve(new TypeError("connection reset"));});await settle();
  assert.equal(posts().length,1);assert.ok(!$("dialog"));
  assert.match(container.textContent,/응답을 받지 못했지만 서버에 최종 승인이 저장된 것을 확인했어요/);
  assert.match(panel().textContent,/지급 대기/);assert.ok(!panel().textContent.includes("지급 완료 시각10"));
});

test("응답 유실 뒤 서버에 승인이 없으면 재전송하지 않고 재검토를 안내",async()=>{
  approveFlow();fx.on("POST","/api/insurance/admin/claims/101/approve",empty(502));
  await mount("claims/101");await confirmApproval();
  assert.equal(posts().length,1);assert.match($("dialog [role=alert]").textContent,/승인이 저장되지 않은 것으로 확인됐어요/);
  assert.ok(byText(container,"dialog button","접수 승인 확정").disabled);
  await act(async()=>click(byText(container,"dialog button","접수 승인 확정")));await settle();assert.equal(posts().length,1);
  assert.equal(payoutCalls().length,0);
});

test("승인 409는 최신 승인 근거를 다시 읽어 재검토하게 하고 지급 상태를 조회하지 않음",async()=>{
  approveFlow();fx.on("POST","/api/insurance/admin/claims/101/approve",json(409,{code:"APPROVAL_RESULT_CHANGED"}));
  await mount("claims/101");await confirmApproval();
  assert.match($("dialog [role=alert]").textContent,/최신 승인 근거를 다시 불러와요/);
  const before=fx.calls.filter(c=>c.url===DETAIL_URL).length;
  fx.always("GET",DETAIL_URL,()=>json(200,detailWith("REVIEWING",101,{...READY_REVIEW,amount:56920,ruleVersion:"payout-v2"})));
  await press("dialog button","취소");
  assert.ok(fx.calls.filter(c=>c.url===DETAIL_URL).length>before);assert.match($(".review-decision").textContent,/56,920/);
  assert.ok(!byText(container,"button","승인 검토").disabled);assert.equal(posts().length,1);assert.equal(payoutCalls().length,0);
});

test("승인 후 지급 건 404와 서버 오류를 구분하고 오류에서는 자동 조회를 멈춤",async()=>{
  approvedServer();fx.on("GET",PAYOUT,json(404,{code:"PAYOUT_NOT_FOUND"}));
  await mount("claims/101");
  assert.match(panel().textContent,/승인은 저장됐지만 지급 정보를 찾지 못했어요/);assert.ok(!panel().textContent.includes("0원"));
  assert.ok(!panel().textContent.includes("지급 완료"));assert.equal(polls.pending.size,0);
  fx.on("GET",PAYOUT,json(503,{code:"PAYOUT_QUERY_UNAVAILABLE"}));await press("button","지급 상태 새로고침");
  assert.match(panel().textContent,/지금은 지급 정보를 조회할 수 없어요/);assert.match(panel().textContent,/자동 확인을 멈췄어요/);
  assert.equal(polls.pending.size,0);assert.equal(payoutCalls().length,2);
  fx.on("GET",PAYOUT,json(200,payout("CONFIRMING")));await press("button","지급 상태 새로고침");
  assert.match(panel().textContent,/지급 결과 확인 중/);assert.equal(payoutCalls().length,3);assert.equal(posts().length,0);
});

test("승인 전 접수는 지급 상태를 조회하지 않고 지급 건 미생성을 안내",async()=>{
  await mount("claims/101");
  assert.equal(payoutCalls().length,0);assert.match($(".review-tracking-steps").textContent,/최종 승인 후 지급 건 생성/);
});

test("지급 조회 중 로그인 만료(401)는 접근 오류로 넘기고 자동 조회를 멈춤",async()=>{
  approvedServer();fx.on("GET",PAYOUT,json(200,payout("CONFIRMING")));
  await mount("claims/101");assert.equal(polls.pending.size,1);
  fx.always("GET",PAYOUT,()=>empty(401));
  await polls.fire();
  assert.ok($(".admin-access-error"));assert.ok(!panel());assert.equal(polls.pending.size,0);
  const count=payoutCalls().length;await settle();assert.equal(payoutCalls().length,count);assert.equal(posts().length,0);
});

test("다른 청구로 이동하면 이전 청구의 늦은 지급 응답을 무시하고 타이머를 정리",async()=>{
  const OTHER="/api/insurance/admin/claims/102";
  approvedServer();
  fx.always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([claimWith("APPROVED",102),claimWith("APPROVED")])));
  fx.always("GET",OTHER,()=>json(200,detailWith("APPROVED",102))).always("GET",OTHER+"/history?limit=20",()=>json(200,page([])));
  const late=deferred();fx.on("GET",PAYOUT,late.promise);
  fx.always("GET",OTHER+"/payout",()=>json(200,payout("CONFIRMING",{payoutId:502,claimCaseId:102,amount:12345})));
  await mount("claims/101");const first=payoutCalls()[0];
  await go("#claims/102");
  assert.ok(first.signal.aborted);
  await act(async()=>{late.resolve(json(200,payout("PAID")));});await settle();
  assert.match(panel().textContent,/12,345원/);assert.ok(!panel().textContent.includes("88,000"));assert.match(panel().textContent,/지급 결과 확인 중/);
  assert.equal(polls.pending.size,1);
  await go("#customers");assert.equal(polls.pending.size,0);
});

test("화면을 떠나면 진행 중인 지급 조회를 취소하고 늦은 응답으로 상태를 바꾸지 않음",async()=>{
  approvedServer();const late=deferred();fx.on("GET",PAYOUT,late.promise);
  fx.always("GET","/api/insurance/admin/customers?limit=20",()=>json(200,page([])));
  await mount("claims/101");const call=payoutCalls()[0];
  await go("#customers");assert.ok(call.signal.aborted);
  await act(async()=>{late.resolve(json(200,payout("PAID")));});await settle();
  assert.ok(!panel());assert.equal(polls.pending.size,0);assert.equal(payoutCalls().length,1);
});

test("APPROVED만 보고 지급 완료로 표시하지 않음",async()=>{
  approvedServer();fx.always("GET",PAYOUT,()=>json(200,payout("READY")));
  await mount("payments/101");
  assert.match(panel().textContent,/지급 대기/);assert.match(panel().textContent,/지급 완료 전/);
  assert.ok(!$(".review-tracking-steps li:last-child").className.includes("step-done"));
  assert.ok(!container.textContent.includes("보험금 지급이 완료됐어요"));
  void APPROVED_REVIEW;
});
