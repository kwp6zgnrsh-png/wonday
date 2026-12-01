import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB, STATION, REQUEST_KEY } from "./weather-fixtures.mjs";
installDom(); const React=await import("react"); const {createRoot}=await import("react-dom/client");const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:Collection}=await vite.ssrLoadModule("/src/pages/AdminWeatherCollection.tsx");
const ROOT="/api/insurance/admin/weather/collections",JOB_ROOT="/api/insurance/admin/weather/collection-jobs";
let fx,timers,root,container,requests,retries,denied,settled,selected,shown;
const settle=async()=>{await act(async()=>{await flush();});};const posts=()=>fx.calls.filter(c=>c.method==="POST");
async function press(text){const b=byText(container,"button",text);assert.ok(b,text);await act(async()=>click(b));await settle();}
async function unmount(){if(root){await act(async()=>root.unmount());root=null;container.remove();}}
async function mount(adminId=ADMIN.id){container=document.createElement("div");document.body.append(container);root=createRoot(container);
 await act(async()=>root.render(h(Collection,{adminId,stations:[STATION],catalogReady:true,initial:{stationCode:STATION.stationCode,date:JOB.observationDate},requests,retryRequests:retries,onDenied:e=>denied.push(e),onStarted:()=>7,onSettled:(target,generation)=>settled.push({target,generation}),onSelect:id=>selected.push(id),onShowTarget:t=>shown.push(t)})));await settle();}
async function prepare(date=JOB.observationDate){const form=container.querySelector("form");assert.ok(form);setInput(form.querySelector("[name=date]"),date);await act(async()=>form.dispatchEvent(new Event("submit",{bubbles:true,cancelable:true})));await settle();}
async function start(){await prepare();await press("수집 실행");}
beforeEach(()=>{requests=new Map();retries=new Map();denied=[];settled=[];selected=[];shown=[];fx=installFetch();timers=installTimers();
 fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"csrf-test"}))
 .always("GET",JOB_ROOT+"/301",()=>json(200,JOB)).always("GET",JOB_ROOT+"/301/attempts?limit=20",()=>json(200,page([ATTEMPT])));});
afterEach(async()=>{await unmount();timers.restore();});
test("기존 수집 위젯은 준비·취소만으로 POST하지 않고 서버 관측소를 사용",async()=>{await mount();assert.match(container.textContent,/가평 관측소/);await prepare();await press("수집 취소");assert.equal(posts().length,0);});
test("실행 확인은 CSRF·대상·키로 한 번 전송하고 결과 대상과 시작 세대를 상위에 전달",async()=>{
 const reply=deferred();fx.on("POST",ROOT,reply.promise);await mount();await prepare();await act(async()=>{const b=byText(container,"button","수집 실행");click(b);click(b);});await settle();
 assert.equal(posts().length,1);assert.equal(posts()[0].init.headers["X-CSRF-TOKEN"],"csrf-test");assert.match(posts()[0].init.headers["Idempotency-Key"],/^[0-9a-f-]{36}$/);
 assert.deepEqual(JSON.parse(posts()[0].init.body),{stationCode:STATION.stationCode,date:JOB.observationDate});reply.resolve(json(200,COLLECTION));await settle();
 assert.equal(requests.size,0);assert.deepEqual(settled,[{target:{stationCode:STATION.stationCode,date:JOB.observationDate},generation:7}]);await press("수집 대상 목록 보기");assert.deepEqual(shown[0],settled[0].target);
});
test("응답 유실 후 재마운트에도 같은 대상·본문·키를 재전송",async()=>{
 fx.on("POST",ROOT,new Error("network"));await mount();await start();const first=posts()[0];await unmount();await mount();fx.on("POST",ROOT,json(200,COLLECTION));await press("같은 수집 요청 다시 보내기");
 assert.equal(posts()[1].init.headers["Idempotency-Key"],first.init.headers["Idempotency-Key"]);assert.equal(posts()[1].init.body,first.init.body);assert.equal(requests.size,0);
});
test("동일 대상 미확인 재시도는 신규 수집을 막고 기존 상세로 안내하며 다른 날짜는 허용",async()=>{
 retries.set(`${ADMIN.id}:301`,{jobId:301,stationCode:STATION.stationCode,date:JOB.observationDate,requestKey:REQUEST_KEY,postStarted:true});await mount();await prepare();
 assert.equal(posts().length,0);await press("미확인 재시도 작업 #301 확인");assert.deepEqual(selected,[301]);
 await prepare("2026-11-29");fx.on("POST",ROOT,json(200,{...COLLECTION,observationDate:"2026-11-29"}));await press("수집 실행");assert.equal(posts().length,1);
});
test("응답 유실 뒤 인증 만료는 원래 키를 보존하고 같은 계정 접근 복구 후 확인",async()=>{
 fx.on("POST",ROOT,new Error("network"));await mount();await start();const first=posts()[0];fx.on("GET","/api/insurance/auth/me",empty(401));await press("같은 수집 요청 다시 보내기");
 assert.equal(denied[0].status,401);assert.equal(requests.size,1);assert.equal(posts().length,1);await unmount();await mount();fx.on("POST",ROOT,json(200,COLLECTION));await press("같은 수집 요청 다시 보내기");
 assert.equal(posts()[1].init.headers["Idempotency-Key"],first.init.headers["Idempotency-Key"]);assert.equal(posts()[1].init.body,first.init.body);
});
test("저장 장애와 진행 중 이력은 키 유지, 해당 시도의 종료 확인 뒤에만 신규 수집 허용",async()=>{
 const error={code:"WEATHER_COLLECTION_STORAGE_UNAVAILABLE",jobId:301,attemptId:701};fx.on("POST",ROOT,json(503,error)).on("GET",JOB_ROOT+"/301/attempts?limit=20",json(200,page([{...ATTEMPT,state:"RUNNING",finishedAt:null,errorCode:null}])));
 await mount();await start();const key=posts()[0].init.headers["Idempotency-Key"];assert.equal(requests.size,1);assert.equal(settled.length,0);
 fx.on("POST",ROOT,json(503,error));await press("같은 수집 요청 다시 보내기");assert.equal(posts()[1].init.headers["Idempotency-Key"],key);assert.equal(requests.size,0);assert.match(container.textContent,/시도 #701 종료 확인/);
});
test("저장 장애 후 이력 403은 키를 보존하고 다른 관리자에게 기존 요청을 보이지 않음",async()=>{
 fx.on("POST",ROOT,json(503,{code:"WEATHER_COLLECTION_STORAGE_UNAVAILABLE",jobId:301,attemptId:701})).on("GET",JOB_ROOT+"/301/attempts?limit=20",empty(403));await mount();await start();
 assert.equal(denied[0].status,403);assert.equal(requests.size,1);await unmount();await mount(ADMIN.id+1);assert.ok(container.querySelector("form"));assert.equal(byText(container,"button","같은 수집 요청 다시 보내기"),undefined);
});
test("최초 POST 이전 권한 실패는 전송하지 않은 키만 폐기",async()=>{fx.on("GET","/api/insurance/auth/me",empty(401));await mount();await start();assert.equal(posts().length,0);assert.equal(requests.size,0);assert.equal(denied[0].status,401);});
