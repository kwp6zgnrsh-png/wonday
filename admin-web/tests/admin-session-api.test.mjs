import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminClaimApi.ts");
const ME = "/api/insurance/auth/me", DEMO = "/api/insurance/auth/admin-demo-session";
let fx, timers;
beforeEach(() => {
  fx = installFetch(); timers = installTimers();
  fx.always("GET", ME, () => json(200, ADMIN)).always("GET", DEMO, () => json(200, { enabled: true }))
    .always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "demo-csrf" }))
    .always("POST", DEMO, () => json(200, { ...ADMIN, role: "DEMO_ADMIN" }));
});
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });

test("미인증은 분리된 시연 세션을 확인하고 운영 관리자 권한 대신 합성 시안으로 전환", async () => {
  fx.on("GET", ME, empty(401)).on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" }));
  await assert.rejects(api.getAdminIdentity(), error => error.code === "ADMIN_DEMO_PREVIEW");
  assert.deepEqual(fx.calls.map(call => call.method + " " + call.url), ["GET " + ME, "GET " + DEMO, "GET /api/insurance/auth/csrf", "POST " + DEMO, "GET " + ME]);
  const sent = fx.calls[3]; assert.equal(sent.init.headers["X-CSRF-TOKEN"], "demo-csrf"); assert.equal(sent.init.credentials, "same-origin");
  assert.equal(sent.init.body, undefined); assert.equal(sent.init.cache, "no-store");
});

test("기존 관리자는 유지하고 공개 ADMIN을 허용하지 않는 서버는 근로자·권한 거부 응답을 유지", async () => {
  await api.getAdminIdentity(); assert.equal(fx.calls.length, 1);
  fx.on("GET", ME, json(200, { ...ADMIN, role: "WORKER" })); await assert.rejects(api.getAdminIdentity(), error => error.status === 403);
  fx.on("GET", ME, empty(403)); await assert.rejects(api.getAdminIdentity(), error => error.status === 403);
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

for (const original of [empty(401), json(200, { ...ADMIN, role: "WORKER" }), json(200, { ...ADMIN, role: "DEMO_ADMIN" })]) test(`공개 ADMIN 모드에서는 입력 없이 실제 세션 준비·쿠키 확인 (${original.status})`, async () => {
  fx.on("GET", ME, original).on("GET", DEMO, json(200, { enabled: false, publicPreview: true, publicAdmin: true }))
    .on("POST", DEMO, json(200, ADMIN));
  assert.deepEqual(await api.getAdminIdentity(), ADMIN);
  const sent = fx.calls.find(call => call.method === "POST");
  assert.equal(sent.init.body, undefined); assert.equal(sent.init.headers["X-CSRF-TOKEN"], "demo-csrf");
  assert.equal(fx.calls.at(-1).url, ME);
});

test("시연 비활성·구버전·설정 조회 실패는 최초 401을 유지하고 POST하지 않음", async () => {
  for (const response of [json(200, { enabled: false }), empty(404), empty(503)]) {
    fx.on("GET", ME, empty(401)).on("GET", DEMO, response);
    await assert.rejects(api.getAdminIdentity(), error => error.status === 401);
  }
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("세션 준비 뒤에도 미인증이면 한 번만 시도하고 무한 로그인하지 않음", async () => {
  fx.on("GET", ME, empty(401)).on("GET", ME, empty(401));
  await assert.rejects(api.getAdminIdentity(), error => error.status === 401); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
});

test("동시 세션 확인은 한 번의 로그인으로 합치고 한 호출의 취소가 다른 호출을 끊지 않음", async () => {
  const reply = deferred(), cancel = new AbortController();
  fx.on("GET", ME, empty(401)).on("GET", ME, empty(401)).on("GET", DEMO, reply.promise);
  const one = assert.rejects(api.getAdminIdentity(cancel.signal), error => error.name === "AbortError"); const two = assert.rejects(api.getAdminIdentity(), error => error.code === "ADMIN_DEMO_PREVIEW");
  await flush(); cancel.abort(); await one; reply.resolve(json(200, { enabled: true }));
  fx.on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" }));
  await two; assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  assert.equal(fx.calls.filter(call => call.method === "GET" && call.url === DEMO).length, 1);
});

test("서버 시연 기능을 끈 공개 화면은 세션 발급 없이 합성 시안만 사용", async () => {
  fx.on("GET", ME, empty(401)).on("GET", DEMO, json(200, { enabled: false, publicPreview: true }));
  await assert.rejects(api.getAdminIdentity(), error => error.status === 401);
  assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
});

test("시연 발급 응답이 일반 ADMIN을 부여하면 수용하지 않음", async () => {
  fx.on("GET", ME, empty(401)).on("POST", DEMO, json(200, ADMIN)); await assert.rejects(api.getAdminIdentity());
  assert.equal(fx.calls.filter(call => call.url === ME).length, 1);
});

test("마지막 호출자가 떠나면 로그인 준비를 취소하고 나중 요청은 새로 준비", async () => {
  const reply = deferred(), cancel = new AbortController(); let signal;
  fx.on("GET", ME, empty(401)).on("GET", DEMO, call => { signal = call.signal; return reply.promise; });
  const failed = assert.rejects(api.getAdminIdentity(cancel.signal), error => error.name === "AbortError"); await flush(); cancel.abort(); await failed; await flush();
  assert.equal(signal.aborted, true); assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
  fx.on("GET", ME, empty(401)); assert.deepEqual(await api.getAdminIdentity(), ADMIN);
});

test("잘못된 CSRF 정보는 세션 POST 전에 차단", async () => {
  fx.on("GET", ME, empty(401)).on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "Authorization", token: "bad" }));
  await assert.rejects(api.getAdminIdentity()); assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
});

for (const status of [401, 403]) test(`세션 준비 ${status}는 JSON 본문을 기다리지 않고 권한 상태 유지`, async () => {
  fx.on("GET", ME, empty(401)).on("POST", DEMO, call => stalledJson(status, call.signal));
  await assert.rejects(api.getAdminIdentity(), error => error.status === status);
});
