import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, installFetch, json, viteServer } from "./farm-login-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmScheduleCancellationApi.ts");
const request = { postingId: 1, scheduleId: 11, expectedTermsVersion: 3 };
const url = "/api/farm/job-postings/1/schedules/11/cancel";
const result = { jobPostingId: 1, workScheduleId: 11, workDate: "2026-12-20", status: "REMOVED", termsVersion: 3, cancelledAt: "2026-12-03T00:00:00.123456Z" };
let fx;
beforeEach(() => {
  fx = installFetch();
  fx.always("GET", "/api/farm/auth/me", () => json(200, EMPLOYER))
    .always("GET", "/api/farm/auth/csrf", () => json(200, CSRF));
});
afterEach(() => { assert.deepEqual(fx.unexpected, []); });
const send = input => api.cancelFarmSchedule(EMPLOYER.id, input ?? request);
test("CSRF·전후 세션 확인, 본문은 조건 버전만 전송", async () => {
  fx.on("POST", url, json(200, result));
  assert.deepEqual(await send(), result);
  assert.deepEqual(fx.calls.map(c => c.method + " " + c.url), [
    "GET /api/farm/auth/me", "GET /api/farm/auth/csrf", "GET /api/farm/auth/me", "POST " + url, "GET /api/farm/auth/me",
  ]);
  const post = fx.calls.find(c => c.method === "POST");
  assert.deepEqual(JSON.parse(post.init.body), { expectedTermsVersion: 3 });
  assert.equal(post.init.headers[CSRF.headerName], CSRF.token);
});
test("동일 재요청은 최초 버전 본문을 다시 보내고 동일 취소 결과를 수용", async () => {
  fx.on("POST", url, json(200, result)).on("POST", url, json(200, result));
  assert.deepEqual(await send(), await send());
  const posts = fx.calls.filter(c => c.method === "POST");
  assert.equal(posts.length, 2); assert.equal(posts[0].init.body, posts[1].init.body);
});
test("다른 세션이 더 최신 버전에서 취소한 결과와 기존 null 시각을 수용", async () => {
  const value = { ...result, workDate: "2026-12-21", termsVersion: 4, cancelledAt: null };
  fx.on("POST", url, json(200, value));
  assert.deepEqual(await send(), value);
});
for (const patch of [{ workScheduleId: 12 }, { status: "OPEN" }, { termsVersion: 2 }, { cancelledAt: "invalid" }]) {
  test("잘못된 성공 응답은 미확정: " + JSON.stringify(patch), async () => {
    fx.on("POST", url, json(200, { ...result, ...patch }));
    await assert.rejects(send(), e => e.outcomeUnknown && e.requestSent);
  });
}
test("409는 확정 거절로 분류하고 자동 재전송하지 않음", async () => {
  fx.on("POST", url, json(409, { code: "SCHEDULE_VERSION_CONFLICT" }));
  await assert.rejects(send(), e => e.status === 409 && !e.outcomeUnknown && e.code === "SCHEDULE_VERSION_CONFLICT");
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
});
test("POST 통신 오류는 미확정", async () => {
  fx.on("POST", url, new TypeError("lost"));
  await assert.rejects(send(), e => e.outcomeUnknown && e.requestSent);
});
test("최종 /me에서 다른 고용주면 성공 결과를 반환하지 않음", async () => {
  fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER))
    .on("GET", "/api/farm/auth/me", json(200, EMPLOYER))
    .on("GET", "/api/farm/auth/me", json(200, { ...EMPLOYER, id: EMPLOYER.id + 1 }))
    .on("POST", url, json(200, result));
  await assert.rejects(send(), e => e.sessionChanged && e.requestSent && e.outcomeUnknown);
});
test("잘못된 조건 버전은 요청을 보내지 않음", async () => {
  await assert.rejects(send({ ...request, expectedTermsVersion: 0 }));
  assert.equal(fx.calls.length, 0);
});

// 2026-12-03 검증자 보강: 순서·전처리·응답 검증·거절 보존. 위 기존 검사는 그대로 둔다.
import { describe } from "node:test";
import { WORKER, deferred, flush, html, stalledBody } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import * as s from "./farm-schedule-cancellation-support.mjs";
describe("검증자 보강", () => {
  const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 };
  const PEOPLE = [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, { ...WORKER, id: ID })], ["로그아웃", () => json(401, {})], ["/me 403", () => json(403, {})]];
  const GLITCH = [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]];
  let clock, logs, sent;
  const post = (input = s.request(), signal, id = ID) => api.cancelFarmSchedule(id, input, signal, () => sent++);
  const fail = async p => { const e = await p.then(() => assert.fail("실패해야 함"), x => x); assert.ok(e instanceof api.FarmScheduleCancellationError, String(e?.stack ?? e)); return e; };
  const me = (...list) => { for (const r of list) fx.on("GET", s.ME_URL, r); };
  const ok = () => json(200, EMPLOYER), onPost = r => fx.on("POST", url, r);
  beforeEach(() => { clock = installApplyTimers([s.CANCEL_TIMEOUT, 15000]); logs = captureConsole(); sent = 0; });
  afterEach(() => { clock.restore(); logs.restore(); assert.equal(clock.timers.size, 0, "남은 타이머 없음"); for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes("SERVER-RAW")); for (const c of fx.calls) assert.ok(!c.url.includes(CSRF.token) && !c.url.includes("?")); });

  test("옵션·헤더·본문, 전송 알림 1회, 결과 변경 불가·추가 필드 제거", async () => { onPost(json(200, s.receipt({ leak: "SERVER-RAW" }))); const r = await post({ ...s.request(), reason: "x", memberId: 1, cancelledAt: "y", requestKey: "z" }); assert.equal(sent, 1); const c = s.posts(fx)[0]; assert.deepEqual([c.init.credentials, c.init.cache, c.init.redirect], ["same-origin", "no-store", "error"]); assert.deepEqual(c.init.headers, { Accept: "application/json", "Content-Type": "application/json", [CSRF.headerName]: CSRF.token }); assert.equal(c.init.body, '{"expectedTermsVersion":3}'); assert.deepEqual(r, s.receipt()); assert.ok(Object.isFrozen(r)); });
  test("준비한 요청은 변경 불가", () => assert.ok(Object.isFrozen(api.prepareScheduleCancellation(s.request()))));
  for (const key of ["postingId", "scheduleId", "expectedTermsVersion"]) for (const v of [0, -1, 1.5, "1", null, undefined, NaN, 2 ** 53]) test(key + "=" + v + " → 요청 없음", async () => { assert.equal((await fail(post(s.request({ [key]: v })))).status, 400); assert.equal(fx.calls.length, 0); });
  test("버전 상한은 허용, 초과는 거절", async () => { onPost(json(200, s.receipt({ termsVersion: 2147483647 }))); await post(s.request({ expectedTermsVersion: 2147483647 })); const n = fx.calls.length; await fail(post(s.request({ expectedTermsVersion: 2147483648 }))); assert.equal(fx.calls.length, n); });
  for (const v of [0, null, "2002"]) test("회원 ID " + v + " → 요청 없음", async () => { assert.ok((await fail(post(s.request(), undefined, v))).sessionChanged); assert.equal(fx.calls.length, 0); });
  for (const name of ["X-CSRF-TOKEN", "x-xsrf-token"]) test("허용 CSRF 헤더 " + name, async () => { fx.on("GET", s.CSRF_URL, json(200, { ...CSRF, headerName: name })); onPost(json(200, s.receipt())); await post(); assert.equal(s.posts(fx)[0].init.headers[name], CSRF.token); });
  for (const c of [{ headerName: "X-Other" }, { headerName: "Cookie" }, { headerName: "" }, { token: "" }, { token: " " }, { token: "a\r\nX: 1" }, { token: 3 }]) test("잘못된 CSRF " + JSON.stringify(c) + " → POST 없음", async () => { fx.on("GET", s.CSRF_URL, json(200, { ...CSRF, ...c })); const e = await fail(post()); assert.equal(s.posts(fx).length, 0); assert.ok(!e.requestSent && !e.outcomeUnknown); assert.equal(sent, 0); });
  for (const at of [0, 1]) {
    for (const [l, r] of PEOPLE) test((at + 1) + "번째 /me " + l + " → POST 없음·세션 변경", async () => { if (at) me(ok()); me(r()); const e = await fail(post()); assert.equal(s.posts(fx).length, 0); assert.ok(e.sessionChanged && !e.outcomeUnknown && !e.requestSent); });
    for (const [l, r] of GLITCH) test((at + 1) + "번째 /me " + l + " → POST 없음·세션 변경 아님", async () => { if (at) me(ok()); me(r()); const e = await fail(post()); assert.equal(s.posts(fx).length, 0); assert.ok(!e.sessionChanged && !e.outcomeUnknown); });
  }
  for (const [l, r] of [["500", () => json(500, {})], ["HTML", () => html(200)], ["통신 오류", () => new TypeError("x")]]) test("CSRF " + l + " → POST 없음", async () => { fx.on("GET", s.CSRF_URL, r()); assert.ok(!(await fail(post())).outcomeUnknown); assert.equal(s.posts(fx).length, 0); });
  test("이미 중단됨 → 요청 없음", async () => { const c = new AbortController(); c.abort(); await fail(post(s.request(), c.signal)); assert.equal(fx.calls.length, 0); });
  for (const u of [s.ME_URL, s.CSRF_URL]) for (const how of ["중단", "시간 초과"]) test(u + " 대기 중 " + how + " → POST 없음", async () => { const c = new AbortController(); fx.on("GET", u, deferred().promise); const p = fail(post(s.request(), c.signal)); await flush(); if (how === "중단") c.abort(); else clock.fire(s.CANCEL_TIMEOUT); assert.ok(!(await p).outcomeUnknown); assert.equal(s.posts(fx).length, 0); });

  for (const patch of [{ jobPostingId: 2 }, { jobPostingId: "1" }, { workScheduleId: "11" }, { workDate: "2026-02-30" }, { workDate: "20261220" }, { workDate: null }, { status: "CLOSED" }, { status: null }, { termsVersion: 2147483648 }, { termsVersion: "3" }, { termsVersion: 3.5 }, { cancelledAt: undefined }, { cancelledAt: "" }, { cancelledAt: 1 }, { cancelledAt: "2026-12-03T00:00:00" }, { cancelledAt: "2026-12-03T09:00:00+09:00" }, { cancelledAt: "2026-13-03T00:00:00Z" }, { cancelledAt: "2026-12-03T00:00:00.1234567Z" }]) test("성공 응답 어긋남 " + JSON.stringify(patch) + " → 미확정", async () => { onPost(json(200, s.receipt(patch))); const e = await fail(post()); assert.ok(e.outcomeUnknown && e.requestSent && !e.sessionChanged); });
  for (const at of ["2026-12-03T00:00Z", "2026-12-03T00:00:00Z", "2026-12-03T00:00:00.1Z", "2026-12-03T00:00:00+00:00", null]) test("취소 시각 " + at + " 수용", async () => { onPost(json(200, s.receipt({ cancelledAt: at }))); assert.equal((await post()).cancelledAt, at); });
  for (const [l, r] of [["HTML", () => html(200)], ["배열", () => json(200, [])], ["null", () => json(200, null)], ["깨진 JSON", () => new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })]]) test("본문 " + l + " → 미확정", async () => { onPost(r()); assert.ok((await fail(post())).outcomeUnknown); });
  for (const st of [201, 202, 204, 304, 429, 500, 502, 503]) test("HTTP " + st + " → 미확정", async () => { onPost([204, 304].includes(st) ? new Response(null, { status: st }) : json(st, s.receipt())); const e = await fail(post()); assert.ok(e.outcomeUnknown && !e.sessionChanged); });
  for (const [l, r] of PEOPLE) test("성공 뒤 " + l + " → 결과 반환 안 함, 로그인 안내", async () => { me(ok(), ok(), r()); onPost(json(200, s.receipt())); const e = await fail(post()); assert.ok(e.outcomeUnknown && e.sessionChanged); });
  for (const [l, r] of GLITCH) test("성공 뒤 /me " + l + " → 미확정·세션 변경 아님", async () => { me(ok(), ok(), r()); onPost(json(200, s.receipt())); const e = await fail(post()); assert.ok(e.outcomeUnknown && !e.sessionChanged); });
  for (const how of ["중단", "시간 초과"]) test("POST 대기 중 " + how + " → 미확정·신호 중단", async () => { const c = new AbortController(); onPost(deferred().promise); const p = fail(post(s.request(), c.signal)); await flush(20); if (how === "중단") c.abort(); else clock.fire(s.CANCEL_TIMEOUT); assert.ok((await p).outcomeUnknown); assert.ok(s.posts(fx)[0].signal.aborted); });
  test("200 본문 정지 → 미확정", async () => { onPost(c => stalledBody(c.signal)); const p = fail(post()); await flush(20); clock.fire(s.CANCEL_TIMEOUT); assert.ok((await p).outcomeUnknown); });

  for (const code of s.RESOLVED_409) test("409 " + code + " → 확정 거절·코드별 안내", async () => { onPost(json(409, { code, message: "SERVER-RAW" })); const e = await fail(post()); assert.deepEqual([e.status, e.code, e.outcomeUnknown, e.requestSent, e.sessionChanged], [409, code, false, true, false]); assert.equal(e.message, api.scheduleCancellationMessages[code]); });
  for (const st of [400, 403, 404, 409, 415]) {
    for (const [l, r] of [["HTML", () => html(st)], ["깨진 JSON", () => new Response("{", { status: st, headers: { "Content-Type": "application/json" } })], ["빈 본문", () => new Response(null, { status: st })]]) test(st + " 본문 " + l + " → 상태 유지", async () => { onPost(r()); const e = await fail(post()); assert.equal(e.status, st); assert.ok(!e.outcomeUnknown && !e.sessionChanged); });
    test(st + " 본문 정지 → 시간 초과여도 상태 유지", async () => { onPost(c => stalledBody(c.signal, st)); const p = fail(post()); await flush(20); clock.fire(s.CANCEL_TIMEOUT); const e = await p; assert.equal(e.status, st); assert.ok(!e.outcomeUnknown && e.requestSent); assert.doesNotMatch(e.message, /미확정/); });
    for (const [l, r] of GLITCH) test(st + " 뒤 /me " + l + " → 상태·코드 유지", async () => { me(ok(), ok(), r()); onPost(json(st, { code: "SCHEDULE_VERSION_CONFLICT" })); const e = await fail(post()); assert.deepEqual([e.status, e.code, e.outcomeUnknown, e.sessionChanged], [st, "SCHEDULE_VERSION_CONFLICT", false, false]); });
    for (const [l, r] of PEOPLE) test(st + " 뒤 " + l + " → 상태 유지 + 로그인 안내만", async () => { me(ok(), ok(), r()); onPost(json(st, { code: "SCHEDULE_ALREADY_CONFIRMED" })); const e = await fail(post()); assert.deepEqual([e.status, e.outcomeUnknown, e.sessionChanged], [st, false, true]); assert.match(e.message, /로그인/); assert.doesNotMatch(e.message, /확정 근무/); });
  }
  test("401 → 본문을 기다리지 않고 세션 변경", async () => { onPost(c => stalledBody(c.signal, 401)); const e = await fail(post()); assert.deepEqual([e.status, e.sessionChanged, e.outcomeUnknown], [401, true, false]); });
  test("403 EMPLOYER_ROLE_REQUIRED → 세션 변경, 기본 403은 유지", async () => { onPost(json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); assert.ok((await fail(post())).sessionChanged); onPost(json(403, {})); const e = await fail(post()); assert.ok(!e.sessionChanged); assert.match(e.message, /보안/); });

  describe("최신 일정 조회", () => {
    const get = (p = 1, sc = 11) => api.getScheduleCancellationPreview(ID, p, sc);
    test("/me → 내 공고 → /me, 해당 날짜·asOf", async () => { fx.on("GET", s.MINE_URL, json(200, s.mine())); const v = await get(); assert.deepEqual(s.flow(fx), ["me", "mine", "me"]); assert.equal(v.schedule.workScheduleId, 11); assert.equal(v.asOf, s.AS_OF); });
    for (const [p, sc, code] of [[9, 11, "JOB_POSTING_NOT_FOUND"], [1, 99, "WORK_SCHEDULE_NOT_FOUND"]]) test(code, async () => { fx.on("GET", s.MINE_URL, json(200, s.mine())); const e = await fail(get(p, sc)); assert.deepEqual([e.status, e.code, e.sessionChanged], [404, code, false]); });
    for (const a of [[0, 11], [1, 0], ["1", 11]]) test("잘못된 ID " + a + " → 요청 없음", async () => { await fail(get(...a)); assert.equal(fx.calls.length, 0); });
    for (const st of [401, 403]) test(st + " → 세션 변경", async () => { fx.on("GET", s.MINE_URL, json(st, {})); assert.ok((await fail(get())).sessionChanged); });
    for (const [l, r] of GLITCH) test(l + " → 세션 변경 아님", async () => { fx.on("GET", s.MINE_URL, r()); assert.ok(!(await fail(get())).sessionChanged); });
    for (const [l, r] of PEOPLE) test("조회 뒤 " + l + " → 세션 변경", async () => { fx.on("GET", s.MINE_URL, json(200, s.mine())); me(ok(), r()); assert.ok((await fail(get())).sessionChanged); });
  });
});
