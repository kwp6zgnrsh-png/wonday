import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {byText,click,deferred,empty,flush,installDom,installFetch,installTimers,json,setInput,viteServer} from "./support.mjs";
import {ADMIN,CLAIM,page} from "./fixtures.mjs";
import {CUSTOMER} from "./customer-fixtures.mjs";
import {dashboardFixture} from "./dashboard-fixtures.mjs";
import {COLLECTION,JOB,STATION} from "./weather-fixtures.mjs";
installDom();const React=await import("react"),{createRoot}=await import("react-dom/client");const{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());const{default:App}=await vite.ssrLoadModule("/src/App.tsx");
const AUTH="/api/insurance/auth/",COLLECT="/api/insurance/admin/weather/collections",JOBS="/api/insurance/admin/weather/collection-jobs";
let fx,timers,root,container;const $=q=>container.querySelector(q);const settle=async()=>{await act(async()=>{await flush();});};
async function press(text){const button=byText(container,"button",text);assert.ok(button,text);await act(async()=>click(button));await settle();}
async function mount(path="/?preview=1#dashboard"){history.replaceState(null,"",path);container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
async function go(hash){await act(async()=>{location.hash=hash;window.dispatchEvent(new HashChangeEvent("hashchange"));});await settle();}
async function login(){await press("관리자 계정으로 접속");const form=$(".admin-session-dialog form");setInput(form.querySelector("[name=loginId]"),"operator");setInput(form.querySelector("[name=password]"),"test-password");await act(async()=>form.requestSubmit());await settle();}
beforeEach(()=>{
 localStorage.clear();sessionStorage.clear();fx=installFetch();timers=installTimers();
 fx.always("GET",AUTH+"me",()=>json(200,ADMIN)).always("GET",AUTH+"csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test-csrf"}))
  .always("GET",AUTH+"admin-demo-session",()=>json(200,{enabled:false,publicPreview:true})).always("POST",AUTH+"admin-login",()=>json(200,ADMIN))
  .always("GET","/api/insurance/admin/dashboard?days=7",()=>json(200,dashboardFixture()))
  .always("GET","/api/insurance/admin/customers?limit=20",()=>json(200,page([{...CUSTOMER,name:"보험 미가입 신규 회원"}])))
  .always("GET","/api/insurance/admin/claims?limit=20",()=>json(200,page([CLAIM])))
  .always("GET","/api/insurance/weather/stations",()=>json(200,[STATION])).always("GET",JOBS+"?limit=20",()=>json(200,page([JOB])));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());root=null;container.remove();}timers.restore();});
test("별도 페이지 없이 접속창에서 로그인하고 명시적 시안을 나와 실제 미가입 고객 표시",async()=>{
 await mount();assert.equal(fx.calls.length,0);await login();assert.equal(location.hash,"#customers");assert.equal(new URLSearchParams(location.search).get("preview"),null);
 assert.match($(".admin-customer-results").textContent,/보험 미가입 신규 회원/);assert.equal($(".admin-session-dialog"),null);assert.ok(!$("#main-content").textContent.includes("합성 데이터 시연"));
 assert.equal(localStorage.length,0);assert.equal(sessionStorage.length,0);assert.ok(!fx.calls.some(c=>c.url.includes("operator")||c.url.includes("test-password")));
});
test("비밀번호 오류는 실제 자료를 숨긴 채 접속창에 고정 오류 표시하며 입력 비밀번호 제거",async()=>{
 fx.on("POST",AUTH+"admin-login",json(401,{message:"private-internal-detail"}));await mount("/#dashboard");assert.ok($(".admin-live-dashboard"));await login();
 assert.equal($(".admin-live-dashboard"),null);assert.ok($(".admin-session-gate"));assert.match($(".admin-session-dialog").textContent,/관리자 계정 여부/);
 assert.equal($('[name=password]').value,"");assert.ok(!container.textContent.includes("private-internal-detail"));
});
test("일반·시연 계정의 성공 모양 응답도 접속에 실패하며 운영 API를 호출하지 않음",async()=>{
 fx.on("POST",AUTH+"admin-login",json(200,{...ADMIN,role:"WORKER"}));await mount();await login();assert.equal($(".admin-customer-results"),null);
 assert.ok(!fx.calls.some(c=>c.url.startsWith("/api/insurance/admin/")));assert.match($(".admin-session-dialog").textContent,/일반 회원·시연 계정/);
});
test("중복 제출은 한 번만 보내고 느린 인증 동안 실제 화면·예전 조회 응답을 표시하지 않음",async()=>{
 const pending=deferred();fx.on("POST",AUTH+"admin-login",pending.promise);await mount("/#dashboard");await login();
 const form=$(".admin-session-dialog form");await act(async()=>form.dispatchEvent(new Event("submit",{bubbles:true,cancelable:true})));await settle();
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,1);assert.equal($(".admin-live-dashboard"),null);assert.ok(byText(container,"button","접속 확인 중…").disabled);
 pending.resolve(json(200,ADMIN));await settle();assert.ok($(".admin-customer-results"));
});
test("로그아웃 확인 후 실제 자료를 제거하고 공개 시안으로 전환",async()=>{
 await mount("/#dashboard");fx.on("POST",AUTH+"logout",empty(204)).on("GET",AUTH+"me",empty(401));await press("로그아웃");
 assert.equal($(".admin-live-dashboard"),null);assert.match($("#main-content").textContent,/합성 데이터 시연/);assert.equal(new URLSearchParams(location.search).get("preview"),"1");
 assert.equal(byText(container,"button","로그아웃"),undefined);
});
test("로그아웃 응답 유실은 완료라고 표시하지 않고 명시적 접속 재확인 후에만 실제 자료 복구",async()=>{
 const pending=deferred();fx.on("POST",AUTH+"logout",pending.promise);await mount("/#dashboard");await press("로그아웃");assert.equal($(".admin-live-dashboard"),null);
 await act(async()=>timers.fire());await settle();assert.ok($(".admin-session-gate"));assert.equal($(".admin-customer-results"),null);
 await press("접속 상태 확인");assert.ok($(".admin-customer-results"));
});
test("접속 중 화면 위치가 변경되면 늦은 성공이 이전 화면으로 되돌리지 않음",async()=>{
 const pending=deferred();fx.on("POST",AUTH+"admin-login",pending.promise);await mount();await login();await go("#claims");pending.resolve(json(200,ADMIN));await settle();
 assert.equal(location.hash,"#claims");assert.ok($(".admin-claim-results"));
});
test("미확인 기상 요청은 로그아웃·재접속 후에도 같은 관리자에게 동일 키로 복구",async()=>{
 fx.on("POST",COLLECT,new Error("lost-response"));await mount("/#weather");const form=$('[aria-label="기상자료 수집 요청"]');
 setInput(form.querySelector('[name=stationCode]'),STATION.stationCode);setInput(form.querySelector('[name=date]'),JOB.observationDate);
 await act(async()=>form.dispatchEvent(new Event("submit",{bubbles:true,cancelable:true})));await settle();await press("수집 실행");
 const original=fx.calls.find(c=>c.method==="POST"&&c.url===COLLECT);assert.ok(byText(container,"button","같은 수집 요청 다시 보내기"));
 fx.on("POST",AUTH+"logout",empty(204)).on("GET",AUTH+"me",empty(401));await press("로그아웃");await login();await go("#weather");
 assert.ok(byText(container,"button","같은 수집 요청 다시 보내기"));
 fx.on("POST",COLLECT,json(200,COLLECTION));await press("같은 수집 요청 다시 보내기");
 const requests=fx.calls.filter(c=>c.method==="POST"&&c.url===COLLECT);assert.equal(requests.length,2);assert.equal(requests[1].init.headers["Idempotency-Key"],original.init.headers["Idempotency-Key"]);assert.equal(requests[1].init.body,original.init.body);
});
