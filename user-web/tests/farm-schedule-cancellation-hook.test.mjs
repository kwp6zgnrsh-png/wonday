// useFarmScheduleCancellation.ts(회원·공고·일정별 기록, 미확정, 재확인, 세션) 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 실제 브라우저 탭 전환·실제 서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, ME_URL, POSTING, RESOLVED_409, S1, S2, gone, posts, preview, receipt, request, row } from "./farm-schedule-cancellation-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmScheduleCancellation, scheduleCancellationKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmScheduleCancellation.ts");
const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 }, AS_WORKER = { ...WORKER, id: ID };
const PEOPLE = [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]];
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmScheduleCancellation(memberId); return null; }
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) { if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); } await act(async () => { root.render(h(Harness, { memberId })); }); await settle(); }
const entry = (s = S1, p = POSTING, m = ID) => hook.states[scheduleCancellationKey(m, p, s)];
async function start(fn) { let p; await act(async () => { p = fn(hook); }); return [p]; }
async function run(fn) { const [p] = await start(fn); await settle(); return await p; }
const submit = (extra = {}) => run(x => x.submit(request(extra)));
const retry = (s = S1) => run(x => x.retry(POSTING, s));
const onPost = (r, s = S1, p = POSTING) => fx.on("POST", CANCEL_URL(s, p), r);
const onCsrfFail = () => fx.on("GET", CSRF_URL, json(500, {}));
const waitPost = async n => { for (let i = 0; i < 30 && posts(fx).length < n; i++) await settle(2); assert.equal(posts(fx).length, n); };
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function visible(v) { visibility = v; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const as = who => { session = () => who ? json(200, who) : json(401, {}); };
const restore = who => run(async x => x.restoreVerifiedSession(who));
const observe = (r = gone()) => run(async x => x.observe(preview(r)));
async function unknown() { await render(); onPost(json(503, {})); assert.equal(await submit(), null); assert.equal(entry().unresolved, true); }
async function succeed() { await render(); onPost(json(200, receipt())); assert.ok(await submit()); }
async function inflight(late = false) { await render(); const d = late ? lateIgnoringAbort() : deferred(); onPost(d.promise); const [p] = await start(x => x.submit(request())); await waitPost(1); return [d, p]; }
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole(); session = () => json(200, EMPLOYER); visibility = "visible"; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session()).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.equal(localStorage.length + sessionStorage.length, 0); assert.equal(location.href, "http://localhost:5173/");
  for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes("expectedTermsVersion"));
});

describe("저장과 구분", () => {
  test("마운트만으로 요청 없음", async () => { await render(); assert.equal(fx.calls.length, 0); });
  test("성공 → 결과 보관, 미확정·오류 없음", async () => { await succeed(); const e = entry(); assert.deepEqual([e.phase, e.result.termsVersion, e.error, e.unresolved, e.observedRemoved], ["success", 3, null, false, false]); });
  test("연속 호출 → POST 1회, 다른 날짜도 동시에 보내지 않음", async () => { const [d, p] = await inflight(); assert.ok(hook.busy); assert.equal(await submit(), null); assert.equal(await submit({ scheduleId: S2 }), null); assert.equal(await retry(), null); d.resolve(json(200, receipt())); await settle(); assert.ok(await p); assert.equal(posts(fx).length, 1); assert.ok(!hook.busy); });
  test("성공 뒤 새 취소 없음, 다시 확인만 같은 본문", async () => { await succeed(); assert.equal(await submit({ expectedTermsVersion: 4 }), null); onPost(json(200, receipt())); assert.ok(await retry()); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); });
  test("일정·공고별로 섞이지 않음", async () => { await succeed(); onPost(json(409, { code: "SCHEDULE_ALREADY_CONFIRMED" }), S2); await submit({ scheduleId: S2, expectedTermsVersion: 1 }); onPost(json(503, {}), S1, 2); await submit({ postingId: 2 }); assert.deepEqual([entry().phase, entry(S2).phase, entry(S1, 2).phase], ["success", "rejected", "uncertain"]); assert.equal(entry(S2).result, null); });
  test("기록 없는 날짜의 재확인 없음", async () => { await render(); assert.equal(await retry(), null); assert.equal(fx.calls.length, 0); });
  test("잘못된 요청은 보내지 않음", async () => { await render(); await run(x => x.submit(request({ expectedTermsVersion: 0 })).catch(() => null)); assert.equal(fx.calls.length, 0); });
});

describe("거절과 복구", () => {
  for (const code of RESOLVED_409) test("409 " + code + " → 확정 거절, 새 확인으로 다시 보낼 수 있음", async () => { await render(); onPost(json(409, { code })); await submit(); assert.deepEqual([entry().phase, entry().unresolved, entry().error.code], ["rejected", false, code]); onPost(json(200, receipt({ termsVersion: 4 }))); assert.ok(await submit({ expectedTermsVersion: 4 })); assert.equal(posts(fx)[1].init.body, '{"expectedTermsVersion":4}'); });
  for (const st of [400, 403, 404, 415]) test(st + " 첫 거절 → 미확정 아님", async () => { await render(); onPost(json(st, {})); await submit(); assert.deepEqual([entry().unresolved, entry().error.status], [false, st]); });
  test("본문이 멈춘 409 → 상태 보존", async () => { await render(); onPost(c => stalledBody(c.signal, 409)); const [p] = await start(x => x.submit(request())); await waitPost(1); await act(async () => clock.fire(CANCEL_TIMEOUT)); await settle(); assert.equal(await p, null); assert.deepEqual([entry().error.status, entry().unresolved], [409, false]); });
  test("첫 요청 전처리 실패 → 미확정 아님, 다시 보낼 수 있음", async () => { await render(); onCsrfFail(); await submit(); assert.deepEqual([entry().phase, entry().unresolved], ["rejected", false]); assert.equal(posts(fx).length, 0); onPost(json(200, receipt())); assert.ok(await submit()); });
});

describe("미확정과 재확인", () => {
  for (const [l, r] of [["통신 오류", () => new TypeError("x")], ["500", () => json(500, {})], ["깨진 200", () => json(200, {})], ["201", () => json(201, receipt())]]) test(l + " → 미확정, 새 취소·자동 POST 없음", async () => { await render(); onPost(r()); await submit(); assert.deepEqual([entry().phase, entry().unresolved, entry().result], ["uncertain", true, null]); assert.equal(await submit({ expectedTermsVersion: 4 }), null); await windowEvent("focus"); await restore(EMPLOYER); assert.equal(posts(fx).length, 1); });
  test("시간 초과 → 미확정", async () => { await render(); onPost(deferred().promise); const [p] = await start(x => x.submit(request())); await waitPost(1); await act(async () => clock.fire(CANCEL_TIMEOUT)); await settle(); assert.equal(await p, null); assert.equal(entry().unresolved, true); });
  for (const [l, fail] of [["CSRF 500", () => onCsrfFail()], ["/me 500", () => fx.on("GET", ME_URL, json(500, {}))], ["CSRF 값 오류", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, token: "" }))]]) test("재확인 전처리 실패(" + l + ") 반복 → 미확정·최초 본문 유지 → 재확인 성공", async () => { await unknown(); for (let i = 0; i < 2; i++) { fail(); assert.equal(await retry(), null); assert.deepEqual([entry().unresolved, entry().phase], [true, "uncertain"]); assert.equal(await submit({ expectedTermsVersion: 9 }), null); } assert.equal(posts(fx).length, 1); onPost(json(200, receipt())); assert.ok(await retry()); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.deepEqual([entry().phase, entry().unresolved], ["success", false]); });
  test("재확인 전처리 중 이탈 → 미확정 유지", async () => { await unknown(); const d = deferred(); fx.on("GET", CSRF_URL, d.promise); const [p] = await start(x => x.retry(POSTING, S1)); await settle(); await windowEvent("blur"); d.resolve(json(200, CSRF)); await settle(); await p; await windowEvent("focus"); assert.equal(entry().unresolved, true); assert.equal(posts(fx).length, 1); });
  for (const [l, st, code] of [["404 공고", 404, "JOB_POSTING_NOT_FOUND"], ["404 일정", 404, "WORK_SCHEDULE_NOT_FOUND"], ...RESOLVED_409.map(c => [c, 409, c])]) test("재확인 " + l + " → 미확정 해제, 새 확인으로 다시 보냄", async () => { await unknown(); onPost(json(st, { code })); await retry(); assert.deepEqual([entry().unresolved, entry().phase], [false, "rejected"]); onPost(json(200, receipt({ termsVersion: 5 }))); assert.ok(await submit({ expectedTermsVersion: 5 })); assert.equal(posts(fx)[2].init.body, '{"expectedTermsVersion":5}'); });
  for (const [l, r] of [["403", () => json(403, {})], ["503", () => json(503, {})], ["통신 오류", () => new TypeError("x")], ["모르는 409", () => json(409, { code: "OTHER" })], ["본문 깨진 409", () => new Response("{", { status: 409 })]]) test("재확인 " + l + " → 미확정 유지", async () => { await unknown(); onPost(r()); await retry(); assert.equal(entry().unresolved, true); });
  for (const st of [401, 403]) test(`재확인 ${st} 인증 실패 → 숨김, 같은 회원 복원 뒤 미확정 유지·POST 없음`, async () => { await unknown(); onPost(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await retry(); assert.ok(!hook.ready); await restore(EMPLOYER); assert.deepEqual([entry().unresolved, entry().error], [true, null]); assert.equal(posts(fx).length, 2); });
});

describe("이전 성공과 현재 상태 확인", () => {
  for (const [l, r] of [["통신 오류", () => new TypeError("x")], ["503", () => json(503, {})], ["409", () => json(409, { code: "SCHEDULE_VERSION_CONFLICT" })], ["404", () => json(404, {})], ["403", () => json(403, {})], ["다른 결과", () => json(200, receipt({ cancelledAt: "2026-12-04T00:00:00Z" }))]]) test("성공 뒤 재확인 " + l + " → 최초 성공 보존, 미확정 아님", async () => { await succeed(); onPost(r()); await retry(); assert.deepEqual([entry().phase, entry().result.cancelledAt, entry().unresolved], ["success", receipt().cancelledAt, false]); assert.ok(entry().error); });
  test("성공 뒤 재확인 전처리 실패·이탈 → 성공 보존", async () => { await succeed(); onCsrfFail(); await retry(); assert.ok(entry().result); onPost(lateIgnoringAbort().promise); await start(x => x.retry(POSTING, S1)); await waitPost(2); await windowEvent("blur"); await windowEvent("focus"); assert.deepEqual([entry().phase, entry().unresolved], ["success", false]); assert.ok(entry().result); });
  test("미확정 → 최신 REMOVED 확인 → 성공 영수증 없이 해제, 최초 본문 보존, 새 취소·재확인 없음", async () => { await unknown(); const first = entry().request; await observe(); assert.deepEqual([entry().unresolved, entry().result, entry().observedRemoved, entry().error], [false, null, true, null]); assert.deepEqual(entry().request, first); assert.equal(await submit(), null); assert.equal(await retry(), null); assert.equal(posts(fx).length, 1); });
  test("REMOVED가 아니면 미확정 유지", async () => { await unknown(); await observe(row()); assert.equal(entry().unresolved, true); });
  test("성공 뒤 REMOVED 확인 → 성공 보존", async () => { await succeed(); await observe(); assert.ok(entry().result); assert.equal(entry().phase, "success"); });
  test("기록이 없으면 확인만으로 기록을 만들지 않음", async () => { await render(); await observe(); assert.equal(entry(), undefined); });
  test("저장 중 확인은 무시", async () => { const [d] = await inflight(); await observe(); assert.equal(entry().phase, "submitting"); d.resolve(json(200, receipt())); await settle(); assert.ok(entry().result); });
});

describe("세션과 수명", () => {
  test("focus 확인 중 POST 유지, 확인은 하나로 합침, 뒤에 성공 표시", async () => { const [d] = await inflight(); const g = deferred(); session = () => g.promise; const n = fx.calls.length; await windowEvent("focus"); await windowEvent("focus"); await windowEvent("pageshow"); assert.equal(fx.calls.length, n + 1); assert.ok(!hook.ready); assert.deepEqual(hook.states, {}); assert.ok(!posts(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); g.resolve(json(200, EMPLOYER)); await settle(); d.resolve(json(200, receipt())); await settle(); assert.ok(entry().result); assert.equal(posts(fx).length, 1); });
  for (const [l, r] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test("확인 일시 실패(" + l + ") → POST 유지, 로그인 확인으로 복구", async () => { const [d] = await inflight(); session = r; await windowEvent("focus"); assert.ok(!hook.ready && !hook.sessionError.sessionChanged && !posts(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); d.resolve(json(200, receipt())); await settle(); await run(async x => x.recheckSession()); await settle(); assert.ok(entry().result); });
  test("확인 시간 초과 → POST 유지", async () => { const [d] = await inflight(); session = () => deferred().promise; await windowEvent("focus"); await act(async () => clock.fire(15000)); await settle(); assert.ok(!posts(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); d.resolve(json(200, receipt())); await settle(); await windowEvent("focus"); assert.ok(entry().result); });
  for (const ev of ["blur", "pagehide", "hidden"]) test(ev + " → 중단, 늦은 성공 무시, 복귀 뒤 미확정", async () => { const [d, p] = await inflight(true); if (ev === "hidden") await visible("hidden"); else await windowEvent(ev); assert.ok(posts(fx)[0].signal.aborted && !hook.ready); d.resolve(json(200, receipt())); await settle(); assert.equal(await p, null); if (ev === "hidden") await visible("visible"); else await windowEvent(ev === "blur" ? "focus" : "pageshow"); assert.deepEqual([entry().unresolved, entry().result], [true, null]); assert.equal(posts(fx).length, 1); });
  test("전송 전 이탈 → POST 없음·미확정 아님", async () => { await render(); const d = deferred(); fx.on("GET", CSRF_URL, d.promise); const [p] = await start(x => x.submit(request())); await settle(); await windowEvent("blur"); d.resolve(json(200, CSRF)); await settle(); assert.equal(await p, null); await windowEvent("focus"); assert.equal(entry().unresolved, false); assert.equal(posts(fx).length, 0); });
  test("다른 날짜 이탈 취소는 이 요청을 끊지 않음", async () => { const [d] = await inflight(); await run(async x => x.cancel(scheduleCancellationKey(ID, POSTING, S2))); assert.ok(!posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.ok(entry().result); });
  for (const [l, who] of PEOPLE) test("POST 중 " + l + " 확인 → 중단·숨김, 일시 실패로 풀리지 않음, 같은 회원 확인으로 복구", async () => { const [d] = await inflight(true); as(who); await windowEvent("focus"); assert.ok(posts(fx)[0].signal.aborted && hook.sessionError.sessionChanged); d.resolve(json(200, receipt())); await settle(); assert.deepEqual(hook.states, {}); session = () => json(500, {}); await windowEvent("focus"); assert.ok(!hook.ready && hook.sessionError.sessionChanged); as(EMPLOYER); await run(async x => x.recheckSession()); await settle(); assert.deepEqual([entry().unresolved, entry().result], [true, null]); assert.equal(posts(fx).length, 1); });
  for (const [l, who] of PEOPLE) test("성공 응답 뒤 " + l + " → 결과 저장 안 함", async () => { await render(); onPost(() => { as(who); return json(200, receipt()); }); assert.equal(await submit(), null); assert.ok(!hook.ready); await restore(EMPLOYER); assert.deepEqual([entry().unresolved, entry().result], [true, null]); });
  test("이전 성공 뒤 재확인 401 → 숨김, 복원하면 성공 다시 보임·POST 없음", async () => { await succeed(); onPost(json(401, {})); await retry(); assert.ok(!hook.ready); await restore(EMPLOYER); assert.ok(entry().result); assert.equal(entry().error, null); assert.equal(posts(fx).length, 2); });
  for (const [l, who] of [["다른 고용주", OTHER], ["근로자", AS_WORKER], ["없음", null]]) test("복원 회원이 " + l + " → 복구 안 함", async () => { await succeed(); onPost(json(401, {})); await retry(); await restore(who); assert.ok(!hook.ready); });
  test("숨긴 탭에서는 복구 안 함", async () => { await succeed(); await visible("hidden"); await restore(EMPLOYER); assert.ok(!hook.ready); });
  for (const next of [OTHER.id, null]) test("회원 " + (next ?? "로그아웃") + " 전환 → 중단·미노출, 되돌아오면 미확정", async () => { const [d] = await inflight(true); await render(next); assert.ok(posts(fx)[0].signal.aborted); assert.equal(entry(), undefined); assert.ok(!hook.busy); d.resolve(json(200, receipt())); await settle(); await render(ID); assert.deepEqual([entry().unresolved, entry().result], [true, null]); });
  test("언마운트 → 중단, 이후 이벤트에 요청 없음", async () => { await inflight(true); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(posts(fx)[0].signal.aborted); const n = fx.calls.length; window.dispatchEvent(new window.Event("focus")); await flush(5); assert.equal(fx.calls.length, n); });
  test("확인 실패로 가려진 동안 취소·재확인 없음", async () => { await unknown(); session = () => json(500, {}); await windowEvent("focus"); const n = fx.calls.length; assert.equal(await submit({ scheduleId: S2 }), null); assert.equal(await retry(), null); assert.equal(fx.calls.length, n); });
});

test("D-2 회귀: 409 뒤 최신 정상 조회 관찰은 오류만 정리하고 최초 요청을 보존", async () => {
  await render(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await submit();
  const original = entry().request;
  assert.equal(entry().error.status, 409);
  await observe(row({ termsVersion: 4 }));
  assert.equal(entry().error, null); assert.equal(entry().unresolved, false);
  assert.deepEqual(entry().request, original); assert.equal(entry().result, null);
  assert.equal(posts(fx).length, 1);
});

test("D-1 회귀: 최신 OPEN 관찰만으로 선행 미확정을 해제하거나 본문을 바꾸지 않음", async () => {
  await unknown(); const original = entry().request;
  await observe(row());
  assert.equal(entry().unresolved, true); assert.deepEqual(entry().request, original);
  assert.equal(entry().result, null); assert.equal(posts(fx).length, 1);
});

test("O-3 회귀: 확정 404 뒤 최신 정상 조회는 오류만 정리하고 최초 요청 보존", async () => {
  await render(); onPost(json(404, { code: "WORK_SCHEDULE_NOT_FOUND" })); await submit();
  const original = entry().request; assert.equal(entry().error.status, 404);
  await observe(row()); assert.equal(entry().error, null); assert.equal(entry().unresolved, false);
  assert.deepEqual(entry().request, original); assert.equal(entry().result, null); assert.equal(posts(fx).length, 1);
});

// 2026-12-03 D-3·O-3 재검증에서 추가: 최신 관찰은 확정 404·409 표시만 정리하고 다른 기록을 건드리지 않는다.
for (const [st, code] of [[404, "WORK_SCHEDULE_NOT_FOUND"], [409, "SCHEDULE_VERSION_CONFLICT"]]) test("O-3 보강: 이전 성공 뒤 재확인 " + st + " → 관찰 → 오류만 정리, 성공·최초 본문 유지", async () => {
  await render(); onPost(json(200, receipt())); await submit(); const result = entry().result, original = entry().request;
  onPost(json(st, { code })); await retry(); assert.equal(entry().error.status, st);
  await observe(row()); assert.equal(entry().error, null); assert.deepEqual(entry().result, result); assert.deepEqual(entry().request, original);
  assert.equal(await submit(), null); assert.equal(posts(fx).length, 2);
});
for (const st of [404, 409]) test("O-3 보강: 미확정 재확인이 전송 전 " + st + " → 관찰해도 미확정·오류·본문 유지", async () => {
  await unknown(); const original = entry().request; fx.on("GET", CSRF_URL, json(st, {})); await retry();
  assert.equal(entry().unresolved, true); assert.equal(posts(fx).length, 1); const error = entry().error;
  await observe(row()); assert.equal(entry().unresolved, true); assert.ok(error && entry().error === error); assert.deepEqual(entry().request, original); assert.equal(entry().result, null);
});
for (const st of [400, 403, 415]) test("O-3 보강: " + st + " 거절은 정리 대상이 아님", async () => { await render(); onPost(json(st, {})); await submit(); await observe(row()); assert.equal(entry().error?.status, st); });
