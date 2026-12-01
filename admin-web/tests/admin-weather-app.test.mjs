import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB } from "./weather-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: Retry } = await vite.ssrLoadModule("/src/components/WeatherRetryAction.tsx");
const ROOT = "/api/insurance/admin/weather/collection-jobs";
let fx, timers, root, container, keys, denied, results, starts;
const settle = async () => { await act(async () => { await flush(); }); };
const posts = () => fx.calls.filter(call => call.method === "POST");
async function press(text) { const button = byText(container, "button", text); assert.ok(button, text); await act(async () => click(button)); await settle(); }
async function unmount() { if (root) { await act(async () => root.unmount()); root=null; container.remove(); } }
async function mount(adminId=ADMIN.id) {
  container=document.createElement("div"); document.body.append(container); root=createRoot(container);
  await act(async () => root.render(h(Retry, { job:JOB, adminId, requestKeys:keys, onDenied:e=>denied.push(e), onStarted:()=>{starts++; results.length=0;}, onSettled:m=>results.push(m) }))); await settle();
}
async function start() { await press("재시도 준비"); await press("재시도 실행"); }
beforeEach(()=>{
  keys=new Map(); denied=[]; results=[]; starts=0; fx=installFetch(); timers=installTimers();
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN))
    .always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"csrf-test"}))
    .always("GET",ROOT+"/301/attempts?limit=20",()=>json(200,page([ATTEMPT])));
});
afterEach(async()=>{await unmount(); timers.restore();});
test("재시도 준비·취소는 전송하지 않고 중복 클릭에도 CSRF·UUID로 한 번만 실행",async()=>{
  await mount(); await press("재시도 준비"); await press("취소"); assert.equal(posts().length,0);
  await press("재시도 준비"); const reply=deferred(); fx.on("POST",ROOT+"/301/retry",reply.promise);
  await act(async()=>{const b=byText(container,"button","재시도 실행"); click(b);click(b);});await settle();
  assert.equal(posts().length,1);assert.equal(posts()[0].init.headers["X-CSRF-TOKEN"],"csrf-test");assert.match(posts()[0].init.headers["Idempotency-Key"],/^[0-9a-f-]{36}$/);
  reply.resolve(json(200,COLLECTION));await settle();assert.equal(keys.size,0);assert.match(results[0],/144건/);
});
test("응답 유실 후 재마운트해도 같은 관리자·대상·키로 확인",async()=>{
  fx.on("POST",ROOT+"/301/retry",new Error("network"));await mount();await start();const first=posts()[0];assert.equal(keys.size,1);
  await unmount();await mount();fx.on("POST",ROOT+"/301/retry",json(200,COLLECTION));await press("동일 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"],first.init.headers["Idempotency-Key"]);assert.equal(keys.size,0);
});
test("저장 503와 RUNNING 이력은 키를 유지하고 해당 시도 종료 확인 후에만 폐기",async()=>{
  const failure={code:"WEATHER_COLLECTION_STORAGE_UNAVAILABLE",jobId:301,attemptId:702};
  const running={...ATTEMPT,id:702,attemptNumber:2,triggerType:"RETRY",state:"RUNNING",finishedAt:null,errorCode:null};
  fx.on("GET",ROOT+"/301/attempts?limit=20",json(200,page([running,ATTEMPT]))).on("POST",ROOT+"/301/retry",json(503,failure));
  await mount();await start();const key=posts()[0].init.headers["Idempotency-Key"];assert.equal(keys.size,1);assert.equal(results.length,0);
  fx.on("POST",ROOT+"/301/retry",json(503,failure)).on("GET",ROOT+"/301/attempts?limit=20",json(200,page([{...running,state:"FAILED",finishedAt:JOB.updatedAt,errorCode:failure.code},ATTEMPT])));
  await press("동일 요청 다시 보내기");assert.equal(posts()[1].init.headers["Idempotency-Key"],key);assert.equal(keys.size,0);assert.match(results[0],/시도 #702 종료 확인/);
});
test("새 재시도 시작과 본문 시간 초과 뒤 이전 결과 안내를 남기지 않음",async()=>{
  fx.on("POST",ROOT+"/301/retry",json(503,{code:"WEATHER_SERVICE_UNAVAILABLE",jobId:301,attemptId:701}));await mount();await start();assert.equal(results.length,1);await unmount();await mount();
  fx.on("POST",ROOT+"/301/retry",call=>stalledJson(200,call.signal));await start();assert.equal(results.length,0);
  await act(async()=>timers.fire());await settle();assert.equal(results.length,0);assert.equal(keys.size,1);assert.equal(starts,2);
});
for(const status of [401,403]) test(`POST 후 인증 ${status}는 미확인 키를 남기고 접근 거부 통지`,async()=>{
  fx.on("POST",ROOT+"/301/retry",empty(status));await mount();await start();assert.equal(denied[0].status,status);assert.equal(keys.size,1);
});
test("최초 POST 전 인증 실패는 새 키를 폐기하고 외부 요청을 보내지 않음",async()=>{
  fx.on("GET","/api/insurance/auth/me",empty(401));await mount();await start();assert.equal(posts().length,0);assert.equal(keys.size,0);assert.equal(denied[0].status,401);
});
test("저장 실패 확인 이력의 권한 오류에도 기존 키 유지",async()=>{
  fx.on("POST",ROOT+"/301/retry",json(503,{code:"WEATHER_COLLECTION_STORAGE_UNAVAILABLE",jobId:301,attemptId:702})).on("GET",ROOT+"/301/attempts?limit=20",empty(403));
  await mount();await start();assert.equal(keys.size,1);assert.equal(denied[0].status,403);
});
test("이동 시 응답은 취소하고 결과 미확인 키만 보존하며 다른 관리자에게 노출하지 않음",async()=>{
  const reply=deferred();fx.on("POST",ROOT+"/301/retry",reply.promise);await mount();await start();const call=posts()[0];await unmount();assert.equal(call.signal.aborted,true);
  reply.resolve(json(200,COLLECTION));await settle();assert.equal(results.length,0);assert.equal(keys.size,1);
  await mount(ADMIN.id+1);assert.equal(byText(container,"button","동일 요청 다시 보내기"),undefined);assert.ok(byText(container,"button","재시도 준비"));
});
