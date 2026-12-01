import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
const vite=await viteServer();after(()=>vite.close());const api=await vite.ssrLoadModule("/src/api/adminAccessApi.ts");
const ROOT="/api/insurance/auth/";let fx,timers;
beforeEach(()=>{fx=installFetch();timers=installTimers();fx.always("GET",ROOT+"csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"admin-csrf"})).always("GET",ROOT+"me",()=>json(200,ADMIN));});
afterEach(()=>{assert.equal(timers.pending.size,0);timers.restore();});
test("실제 관리자 전용 POST 뒤 세션을 다시 확인하며 인증 정보를 URL에 넣지 않음",async()=>{
  fx.on("POST",ROOT+"admin-login",json(200,ADMIN));assert.deepEqual(await api.connectAdmin(" operator ","test-password"),ADMIN);
  assert.deepEqual(fx.calls.map(c=>c.method+" "+c.url),["GET "+ROOT+"csrf","POST "+ROOT+"admin-login","GET "+ROOT+"me"]);
  const call=fx.calls[1];assert.deepEqual(JSON.parse(call.init.body),{loginId:"operator",password:"test-password"});assert.equal(call.init.headers["X-CSRF-TOKEN"],"admin-csrf");
  assert.ok(fx.calls.every(c=>c.init.credentials==="same-origin" && c.init.cache==="no-store" && c.init.redirect==="error"));
});
test("근로자·시연 계정과 계정이 다른 재확인은 운영 인증으로 인정하지 않음",async()=>{
  for(const role of ["WORKER","DEMO_ADMIN"]){fx.on("POST",ROOT+"admin-login",json(200,{...ADMIN,role}));await assert.rejects(api.connectAdmin("operator","test-password"),e=>e.status===403);}
  fx.on("POST",ROOT+"admin-login",json(200,ADMIN)).on("GET",ROOT+"me",json(200,{...ADMIN,id:2}));await assert.rejects(api.connectAdmin("operator","test-password"),e=>e.status===403);
  assert.ok(!fx.calls.some(c=>c.url.includes("admin-demo-session")));
});
test("쿠키가 적용되지 않은 로그인은 200 응답만으로 성공 처리하지 않음",async()=>{
  fx.on("POST",ROOT+"admin-login",json(200,ADMIN)).on("GET",ROOT+"me",empty(401));await assert.rejects(api.connectAdmin("operator","test-password"),e=>e.status===401);
});
test("잘못된 입력·CSRF는 POST 전에 거부하고 오래된 시연 세션의 공개 CSRF만 한 번 재확인",async()=>{
  for(const [id,pw] of [["","pw"],["x".repeat(101),"pw"],["op\u0000erator","pw"],["operator","가".repeat(25)]])await assert.rejects(api.connectAdmin(id,pw));assert.equal(fx.calls.length,0);
  fx.on("GET",ROOT+"csrf",json(200,{headerName:"Authorization",token:"bad"}));await assert.rejects(api.connectAdmin("operator","pw"));assert.ok(fx.calls.every(c=>c.method==="GET"));
  fx.on("GET",ROOT+"csrf",empty(401)).on("POST",ROOT+"admin-login",json(200,ADMIN));assert.deepEqual(await api.connectAdmin("operator","pw"),ADMIN);
});
for(const status of [401,403])test(`로그인 ${status} 오류 본문 시간 초과가 권한 상태를 덮어쓰지 않음`,async()=>{
  fx.on("POST",ROOT+"admin-login",call=>stalledJson(status,call.signal));await assert.rejects(api.connectAdmin("operator","pw"),e=>e.status===status);
});
test("로그아웃은 회전 후 CSRF로 204를 받고 실제 미인증까지 확인",async()=>{
  fx.on("POST",ROOT+"logout",empty(204)).on("GET",ROOT+"me",empty(401));await api.disconnectAdmin();assert.equal(fx.calls[1].init.headers["X-CSRF-TOKEN"],"admin-csrf");
  fx.on("POST",ROOT+"logout",empty(204));await assert.rejects(api.disconnectAdmin());
});
test("명시적 접속 확인은 일반·시연 세션을 승격하거나 자동 발급하지 않음",async()=>{
  for(const role of ["WORKER","DEMO_ADMIN"]){fx.on("GET",ROOT+"me",json(200,{...ADMIN,role}));await assert.rejects(api.checkAdminSession(),e=>e.status===403);}
  assert.ok(fx.calls.every(c=>c.method==="GET" && c.url===ROOT+"me"));
});
test("시간 초과와 취소는 접속 미확인으로 남고 추가 POST를 보내지 않음",async()=>{
  fx.on("POST",ROOT+"admin-login",call=>stalledJson(200,call.signal));const rejected=assert.rejects(api.connectAdmin("operator","pw"));await flush();timers.fire();await rejected;
  const reply=deferred(),cancel=new AbortController();fx.on("POST",ROOT+"admin-login",reply.promise);const aborted=assert.rejects(api.connectAdmin("operator","pw",cancel.signal),e=>e.name==="AbortError");await flush();cancel.abort();await aborted;
  assert.equal(fx.calls.filter(c=>c.method==="POST").length,2);
});
