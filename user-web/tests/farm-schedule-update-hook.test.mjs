// useFarmScheduleUpdate.ts(회원·공고·일정별 수정 기록, 초안, 미확정, 세션 확인) 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 문서 가시성은 모의한다. 실제 브라우저 탭 전환·실제 서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CSRF_URL, ME_URL, MINE_URL, POSTING, PUT_URL, SCHEDULE, SCHEDULE2, UPDATE_TIMEOUT, body, bodyOf, mine, putCalls, receipt, row, row2, savedRow } from "./farm-schedule-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmScheduleUpdate, scheduleUpdateKey } = await vite.ssrLoadModule("/src/useFarmScheduleUpdate.ts");
const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 }, AS_WORKER = { ...WORKER, id: ID };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmScheduleUpdate(memberId); return null; }
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); }); await settle();
}
const KEY = (member = ID, s = SCHEDULE) => scheduleUpdateKey(member, POSTING, s);
const entry = (member, s) => hook.states[KEY(member, s)];
async function start(fn) { let p; await act(async () => { p = fn(hook); }); return [p]; }
async function run(fn) { const [p] = await start(fn); await settle(); return await p; }
const serve = value => fx.on("GET", MINE_URL, value && value.jobPostings ? json(200, value) : value);
async function load(value = mine(), s = SCHEDULE) { serve(value); return run(x => x.load(POSTING, s)); }
const save = (b = body(), s = SCHEDULE) => run(x => x.save(POSTING, s, b));
const retry = (b = body()) => run(x => x.save(POSTING, SCHEDULE, b, true));
const onPut = (r, s = SCHEDULE) => fx.on("PUT", PUT_URL(POSTING, s), r);
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function visible(v) { visibility = v; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function ready() { await render(); await load(); }
async function unknown() { await ready(); onPut(json(503, {})); assert.equal(await save(), null); assert.equal(entry().unresolved, true); }
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]); logs = captureConsole(); session = () => json(200, EMPLOYER); visibility = "visible"; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session()).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.equal(localStorage.length + sessionStorage.length, 0, "브라우저 저장소 사용 없음"); assert.equal(location.href, "http://localhost:5173/");
  for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes("2026-12-20T22"), "로그에 토큰·초안 없음");
});
const as = who => { session = () => who ? json(200, who) : json(401, {}); };

describe("조회와 저장 성공", () => {
  test("조회만으로 CSRF·PUT 없음, 기준 저장", async () => { await ready(); assert.equal(entry().current.schedule.termsVersion, 3); assert.equal(putCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL)); });
  test("저장 성공: 버전 4, 초안 제거, 마지막 성공, 일급·정원 관련 값 유지", async () => {
    await ready(); await run(async x => x.rememberDraft(POSTING, SCHEDULE, body())); onPut(json(200, receipt()));
    assert.equal((await save()).termsVersion, 4); const e = entry();
    assert.deepEqual([e.lastSuccess.termsVersion, e.draft, e.error, e.unresolved, e.saving, e.needsComparison, e.current.schedule.termsVersion, e.current.schedule.remainingSlots], [4, null, null, false, false, false, 4, 3]);
  });
  test("조회하지 않은 일정은 저장 안 함", async () => { await render(); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 0); });
  test("조회 버전과 다른 버전의 본문은 저장 안 함", async () => { await ready(); assert.equal(await save(body({ expectedTermsVersion: 4 })), null); assert.equal(putCalls(fx).length, 0); });
  for (const [l, r] of [["확정 근무", row({ confirmedCount: 1 })], ["REMOVED", row({ status: "REMOVED", recruiting: false })]]) test(l + " 일정은 저장 안 함", async () => { await render(); await load(mine(r)); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 0); });
  test("서버 조회 기준 이미 시작한 일정은 저장 안 함", async () => { await render(); await load(mine(row(), { asOf: "2026-12-19T23:00:00Z" })); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 0); });
  test("입력 오류는 400 오류로 남기고 PUT 없음", async () => { await ready(); await save(body({ breakEndAt: null })); assert.equal(entry().error.status, 400); assert.equal(putCalls(fx).length, 0); });
  test("무변경 저장은 버전 유지가 정상", async () => { await ready(); const same = { expectedTermsVersion: 3, workDate: row().workDate, plannedStartAt: row().plannedStartAt, plannedEndAt: row().plannedEndAt, breakStartAt: row().breakStartAt, breakEndAt: row().breakEndAt }; onPut(json(200, { jobPostingId: 1, workScheduleId: 11, status: "OPEN", ...same, expectedTermsVersion: undefined, termsVersion: 3 })); assert.equal((await save(same)).termsVersion, 3); });
  test("실제 변경인데 버전이 그대로면 미확정", async () => { await ready(); onPut(json(200, receipt({ termsVersion: 3 }))); assert.equal(await save(), null); assert.ok(entry().unresolved); assert.equal(entry().lastSuccess, null); });
  test("무변경인데 버전이 오르면 미확정", async () => { await render(); await load(mine(savedRow({ termsVersion: 3 }))); onPut(json(200, receipt())); assert.equal(await save(), null); assert.ok(entry().unresolved); });
  test("저장 중 중복 저장·조회·초안 변경 무시", async () => { await ready(); const d = deferred(); onPut(d.promise); const [p] = await start(x => x.save(POSTING, SCHEDULE, body())); await waitPut(1); assert.equal(await save(), null); assert.equal(await run(x => x.load(POSTING, SCHEDULE)), null); await run(async x => x.rememberDraft(POSTING, SCHEDULE, body({ plannedEndAt: "2026-12-21T07:00:00" }))); assert.equal(entry().draft.plannedEndAt, body().plannedEndAt); d.resolve(json(200, receipt())); await settle(); await p; assert.equal(putCalls(fx).length, 1); });
  test("일정별로 기록 분리", async () => { await ready(); await load(mine(), SCHEDULE2); onPut(json(200, receipt())); await save(); assert.equal(entry(ID, SCHEDULE2).lastSuccess, null); });
});

describe("비교 필요 상태와 초안", () => {
  for (const st of [409, 403]) for (const [l, bad] of [["500", () => json(500, {})], ["통신 실패", () => new TypeError("x")], ["404", () => json(404, {})]]) test(`PUT ${st} → 비교 GET ${l} → GET 200`, async () => {
    await ready(); onPut(json(st, st === 409 ? { code: "SCHEDULE_VERSION_CONFLICT" } : {})); await save();
    assert.ok(entry().needsComparison); assert.deepEqual(entry().draft, body()); assert.equal(await save(), null);
    await load(bad()); assert.ok(entry().needsComparison, "GET 실패 뒤에도 유지"); assert.deepEqual(entry().draft, body()); assert.equal(await save(), null);
    await load(mine(row({ termsVersion: 5 }))); assert.ok(!entry().needsComparison); assert.deepEqual(entry().draft, body()); assert.equal(entry().error, null);
    await settle(); assert.equal(putCalls(fx).length, 1, "GET 성공만으로 자동 PUT 없음");
    onPut(json(200, receipt({ termsVersion: 6 }))); await save(body({ expectedTermsVersion: 5 })); assert.equal(entry().lastSuccess.termsVersion, 6); assert.equal(bodyOf(putCalls(fx)[1]).expectedTermsVersion, 5);
  });
  test("409 뒤 최신 조회해도 옛 버전 본문은 저장 안 함", async () => { await ready(); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await save(); await load(mine(row({ termsVersion: 4 }))); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 1); });
  test("전처리 실패는 미전송, 미확정 아님, 초안 유지", async () => { await ready(); fx.on("GET", CSRF_URL, json(500, {})); await save(); assert.equal(entry().unresolved, false); assert.deepEqual(entry().draft, body()); assert.equal(entry().error.requestSent, false); });
  test("초안은 비교 실패와 무관하게 보관되고 draftFor로 읽음", async () => { await ready(); const d = body({ plannedEndAt: "2026-12-21T05:00:00" }); await run(async x => x.rememberDraft(POSTING, SCHEDULE, d)); await load(json(500, {})); assert.deepEqual(hook.draftFor(KEY()), d); assert.equal(hook.draftFor(KEY(2003)), null); });
  test("PUT 400은 초안 유지·미확정 아님", async () => { await ready(); onPut(json(400, { code: "DUPLICATE_WORK_DATE", field: "workDate" })); await save(); assert.deepEqual([entry().unresolved, entry().error.code], [false, "DUPLICATE_WORK_DATE"]); assert.deepEqual(entry().draft, body()); });
});

describe("미확정과 같은 내용 재확인", () => {
  for (const [label, reply] of [["500", () => json(500, {})], ["통신 실패", () => new TypeError("offline")]]) {
    test("미확정 재확인 409 뒤 /me " + label + " → 미확정 해제·초안 보존·최신 비교 전 저장 차단", async () => {
      await unknown();
      fx.on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, reply());
      onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT", field: "plannedStartAt" }));
      assert.equal(await retry(), null);
      const e = entry();
      assert.equal(e.unresolved, false); assert.equal(e.needsComparison, true);
      assert.equal(e.error.status, 409); assert.equal(e.error.code, "SCHEDULE_VERSION_CONFLICT");
      assert.equal(e.error.field, "plannedStartAt"); assert.doesNotMatch(e.error.message, /미확정/);
      assert.deepEqual(e.draft, body()); assert.equal(e.lastSuccess, null);
      assert.equal(await save(), null); assert.equal(await retry(), null);
      assert.equal(putCalls(fx).length, 2, "확정 거절 뒤 자동 재전송 없음");
    });
  }
  for (const [l, r] of [["503", () => json(503, {})], ["통신 오류", () => new TypeError("x")], ["잘못된 200", () => json(200, {})]]) test(l + " → 미확정, 새 저장·초안 변경 차단, 자동 재전송 없음", async () => {
    await ready(); onPut(r()); await save(); assert.ok(entry().unresolved); assert.equal(await save(body({ plannedEndAt: "2026-12-21T07:00:00" })), null);
    await run(async x => x.rememberDraft(POSTING, SCHEDULE, body({ plannedEndAt: "2026-12-21T07:00:00" }))); assert.deepEqual(entry().draft, body()); await settle(); assert.equal(putCalls(fx).length, 1);
  });
  test("재확인은 다른 입력을 줘도 최초 버전·본문", async () => { await unknown(); onPut(json(200, receipt())); await retry(body({ expectedTermsVersion: 9, plannedEndAt: "2026-12-21T09:00:00" })); assert.deepEqual(bodyOf(putCalls(fx)[1]), body()); assert.equal(entry().unresolved, false); assert.equal(entry().lastSuccess.termsVersion, 4); });
  for (const [l, set] of [["/me 500", () => fx.on("GET", ME_URL, json(500, {}))], ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))], ["CSRF 형식 오류", () => fx.on("GET", CSRF_URL, json(200, { headerName: "X-Other", token: "a" }))]])
    test("재확인 전처리 실패(" + l + ") → 미확정 유지, 다시 재확인 같은 본문", async () => { await unknown(); set(); await retry(); assert.ok(entry().unresolved); assert.equal(putCalls(fx).length, 1); onPut(json(200, receipt())); await retry(); assert.deepEqual(bodyOf(putCalls(fx)[1]), body()); });
  for (const [l, r] of [["503", () => json(503, {})], ["403", () => json(403, {})], ["409 일반 충돌", () => json(409, { code: "SCHEDULE_UPDATE_CONFLICT" })]]) test("재확인 " + l + " → 미확정 유지", async () => { await unknown(); onPut(r()); await retry(); assert.ok(entry().unresolved); });
  test("최신 조회가 같은 버전·이전 값이면 미확정 유지, 재확인 본문도 그대로", async () => { await unknown(); await load(); assert.ok(entry().unresolved); onPut(json(200, receipt())); await retry(); assert.deepEqual(bodyOf(putCalls(fx)[1]), body()); });
  for (const code of ["SCHEDULE_VERSION_CONFLICT", "SCHEDULE_ALREADY_CONFIRMED", "SCHEDULE_NOT_EDITABLE", "WORK_ALREADY_STARTED", "SCHEDULE_START_NOT_FUTURE", "SCHEDULE_START_TIME_UNAVAILABLE"]) test("재확인 409 " + code + " → 미확정 해제, 최초 초안 복구, 비교 필요", async () => {
    await unknown(); onPut(json(409, { code })); await retry(); assert.equal(entry().unresolved, false); assert.ok(entry().needsComparison); assert.deepEqual(entry().draft, body()); assert.equal(await save(), null);
    await load(mine(row({ termsVersion: 5 }))); assert.deepEqual(entry().draft, body()); await settle(); assert.equal(putCalls(fx).length, 2, "자동 PUT 없음");
  });
  test("재확인 404 → 확정 거절로 해제", async () => { await unknown(); onPut(json(404, {})); await retry(); assert.equal(entry().unresolved, false); });
  test("최신 GET이 먼저 버전 증가(다른 값)를 확인 → 미확정 해제, 초안 보존, 성공으로 기록 안 함", async () => { await unknown(); await load(mine(row({ termsVersion: 5 }))); assert.equal(entry().unresolved, false); assert.deepEqual(entry().draft, body()); assert.equal(entry().lastSuccess, null); assert.match(entry().notice, /초안과 비교/); onPut(json(200, receipt({ termsVersion: 6 }))); await save(body({ expectedTermsVersion: 5 })); assert.equal(entry().lastSuccess.termsVersion, 6); });
  test("최신 GET이 제출 값과 같음 → '현재 반영'으로만 안내, 성공 결과 아님", async () => { await unknown(); await load(mine(savedRow())); assert.equal(entry().unresolved, false); assert.equal(entry().lastSuccess, null); assert.match(entry().notice, /현재 일정에 입력 내용이 반영/); assert.match(entry().notice, /최초 요청의 성공 여부와 별도/); assert.equal(putCalls(fx).length, 1); });
  test("미확정 뒤 비교 GET 실패 → 미확정·초안 유지", async () => { await unknown(); await load(json(500, {})); assert.ok(entry().unresolved); assert.deepEqual(entry().draft, body()); });
  test("미확정이 아니면 재확인 안 함", async () => { await ready(); assert.equal(await retry(), null); assert.equal(putCalls(fx).length, 0); });
});

describe("이전 성공 보존", () => {
  const second = body({ expectedTermsVersion: 4, plannedEndAt: "2026-12-21T07:00:00" });
  async function done() { await ready(); onPut(json(200, receipt())); await save(); }
  for (const [l, r] of [["409", () => json(409, { code: "SCHEDULE_VERSION_CONFLICT" })], ["400", () => json(400, {})], ["503", () => json(503, {})], ["통신 오류", () => new TypeError("x")]]) test("새 요청 " + l, async () => { await done(); onPut(r()); await save(second); assert.equal(entry().lastSuccess.termsVersion, 4); assert.deepEqual(entry().draft, second); });
  test("새 요청 중 이탈(blur) → 이전 성공 + 미확정", async () => { await done(); onPut(deferred().promise); await start(x => x.save(POSTING, SCHEDULE, second)); await waitPut(2); await windowEvent("blur"); await windowEvent("focus"); assert.equal(entry().lastSuccess.termsVersion, 4); assert.ok(entry().unresolved); });
  test("비교 GET 실패", async () => { await done(); await load(json(500, {})); assert.equal(entry().lastSuccess.termsVersion, 4); });
});

describe("요청 수명", () => {
  async function inflight() { await ready(); const d = lateIgnoringAbort(); onPut(d.promise); const [p] = await start(x => x.save(POSTING, SCHEDULE, body())); await waitPut(1); return [d, p]; }
  for (const name of ["blur", "pagehide"]) test(name + " → 즉시 중단·숨김, 미확정 보존, 늦은 성공 무시", async () => { const [d, p] = await inflight(); await windowEvent(name); assert.ok(putCalls(fx)[0].signal.aborted); assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); d.resolve(json(200, receipt())); await settle(); assert.equal(await p, null); await windowEvent("focus"); assert.ok(entry().unresolved); assert.equal(entry().lastSuccess, null); assert.equal(putCalls(fx).length, 1); });
  test("탭 숨김 → 중단, 다시 보이면 /me 확인 뒤 복구, PUT 추가 없음", async () => { await inflight(); await visible("hidden"); assert.ok(putCalls(fx)[0].signal.aborted); await visible("visible"); assert.ok(hook.ready && entry().unresolved); assert.equal(putCalls(fx).length, 1); });
  test("전송 전 blur → 미확정 아님", async () => { await ready(); fx.on("GET", CSRF_URL, deferred().promise); await start(x => x.save(POSTING, SCHEDULE, body())); await settle(); await windowEvent("blur"); await windowEvent("focus"); assert.equal(entry().unresolved, false); assert.equal(putCalls(fx).length, 0); assert.deepEqual(entry().draft, body()); });
  test("blur 없는 focus → 중단 없음, 확인 중 숨김, 같은 요청 성공 표시", async () => { const [d, p] = await inflight(); const g = deferred(); session = () => g.promise.then(() => json(200, EMPLOYER)); await windowEvent("focus"); assert.ok(!putCalls(fx)[0].signal.aborted); assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); session = () => json(200, EMPLOYER); g.resolve(); await settle(); d.resolve(json(200, receipt())); await settle(); assert.equal((await p).termsVersion, 4); assert.equal(entry().lastSuccess.termsVersion, 4); });
  for (const [l, bad] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test("focus 확인 일시 실패 " + l + " → PUT 계속, 복구 뒤 성공 표시", async () => { const [d, p] = await inflight(); session = bad; await windowEvent("focus"); assert.ok(!putCalls(fx)[0].signal.aborted); assert.equal(hook.ready, false); assert.ok(!hook.sessionError.sessionChanged); as(EMPLOYER); d.resolve(json(200, receipt())); await settle(); await p; await windowEvent("focus"); assert.equal(entry().lastSuccess.termsVersion, 4); assert.equal(putCalls(fx).length, 1); });
  test("focus 확인 시간 초과 → PUT 계속, 차단 유지", async () => { const [d, p] = await inflight(); session = () => new Promise(() => {}); await windowEvent("focus"); clock.fire(15000); await settle(); assert.equal(hook.ready, false); assert.ok(hook.sessionError); as(EMPLOYER); d.resolve(json(200, receipt())); await settle(); await p; });
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("focus에서 " + l + " → 중단·숨김, 일시 실패로 풀리지 않음, 재인증만으로 PUT 없음", async () => {
    const [d, p] = await inflight(); as(who); await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); assert.ok(hook.sessionError.sessionChanged); assert.deepEqual(hook.states, {}); assert.equal(hook.draftFor(KEY()), null);
    d.resolve(json(200, receipt())); await settle(); await p; session = () => json(500, {}); await windowEvent("focus"); assert.ok(hook.sessionError.sessionChanged); assert.deepEqual(hook.states, {});
    as(EMPLOYER); await windowEvent("focus"); assert.ok(entry().unresolved); assert.equal(entry().lastSuccess, null); assert.equal(putCalls(fx).length, 1);
  });
  test("같은 일정 취소(패널 제거) → 중단·미확정, 다른 일정 요청은 유지", async () => { await ready(); await load(mine(), SCHEDULE2); onPut(deferred().promise); await start(x => x.save(POSTING, SCHEDULE, body())); await waitPut(1); await run(async x => x.cancel(KEY(ID, SCHEDULE2))); assert.ok(!putCalls(fx)[0].signal.aborted); await run(async x => x.cancel(KEY())); assert.ok(putCalls(fx)[0].signal.aborted); assert.ok(entry().unresolved); });
  test("훅 제거 → 중단", async () => { await inflight(); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("조회 대기 중 이탈 → 늦은 조회 결과 무시", async () => { await render(); const d = lateIgnoringAbort(); serve(d.promise); const [p] = await start(x => x.load(POSTING, SCHEDULE)); await settle(); await windowEvent("blur"); d.resolve(json(200, mine())); await settle(); assert.equal(await p, null); await windowEvent("focus"); assert.equal(entry().current, null); assert.equal(entry().loading, false); });
});

describe("계정 변경과 복구", () => {
  for (const [label, reply] of [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, AS_WORKER)], ["로그아웃", () => json(401, {})], ["권한 거절", () => json(403, {})]]) {
    test("D-3: 이전 성공 뒤 409·" + label + " → 로그인 안내·정보 숨김·같은 회원 복구 후 성공 보존", async () => {
      await ready(); onPut(json(200, receipt())); await save();
      const next = body({ expectedTermsVersion: 4, plannedEndAt: "2026-12-21T07:00:00" });
      fx.on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, reply());
      onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT", field: "expectedTermsVersion" }));
      assert.equal(await save(next), null);
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); assert.equal(hook.draftFor(KEY()), null);
      assert.match(hook.sessionError.message, /로그인/); assert.doesNotMatch(hook.sessionError.message, /조건 버전/);
      assert.deepEqual([hook.sessionError.status, hook.sessionError.code, hook.sessionError.field, hook.sessionError.sessionChanged],
        [409, "SCHEDULE_VERSION_CONFLICT", "expectedTermsVersion", true]);
      await run(async x => x.restoreVerifiedSession(EMPLOYER));
      assert.equal(entry().lastSuccess.termsVersion, 4); assert.deepEqual(entry().draft, next);
      assert.equal(entry().needsComparison, true); assert.equal(putCalls(fx).length, 2, "재인증만으로 PUT 없음");
    });
  }
  test("회원 전환 → 이전 초안·성공 미노출, 복귀 뒤 보존, PUT 추가 없음", async () => { await ready(); onPut(json(200, receipt())); await save(); await render(2003); assert.deepEqual(hook.states, {}); assert.equal(hook.draftFor(KEY()), null); await render(null); assert.deepEqual(hook.states, {}); await render(ID); assert.equal(entry().lastSuccess.termsVersion, 4); assert.equal(putCalls(fx).length, 1); });
  test("회원 전환 중 진행 PUT 중단, 늦은 응답이 새 회원에 섞이지 않음", async () => { await ready(); const d = lateIgnoringAbort(); onPut(d.promise); const [p] = await start(x => x.save(POSTING, SCHEDULE, body())); await waitPut(1); await render(2003); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); await p; assert.deepEqual(hook.states, {}); await render(ID); assert.ok(entry().unresolved); assert.equal(entry().lastSuccess, null); });
  for (const st of [401, 403]) test("PUT " + st + "(세션 거절) → 숨김, 같은 고용주 확인 결과로만 복구, PUT 없음", async () => {
    await ready(); onPut(json(200, receipt())); await save(); onPut(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await save(body({ expectedTermsVersion: 4, plannedEndAt: "2026-12-21T07:00:00" }));
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    for (const who of [null, OTHER, AS_WORKER]) { await run(async x => x.restoreVerifiedSession(who)); assert.equal(hook.ready, false); }
    await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.ok(hook.ready); assert.equal(entry().lastSuccess.termsVersion, 4); assert.equal(entry().error, null); assert.equal(entry().draft.plannedEndAt, "2026-12-21T07:00:00"); assert.equal(putCalls(fx).length, 2);
  });
  test("숨긴 문서에서는 복구하지 않음", async () => { await ready(); await visible("hidden"); await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.equal(hook.ready, false); });
  test("로그인 안 됨 → 아무 요청 없음", async () => { await render(null); assert.equal(await run(x => x.load(POSTING, SCHEDULE)), null); await windowEvent("focus"); assert.equal(fx.calls.length, 0); });
  test("비교 GET 세션 변경 → 숨김", async () => { await ready(); as(OTHER); assert.equal(await run(x => x.load(POSTING, SCHEDULE)), null); assert.equal(hook.ready, false); assert.ok(hook.sessionError.sessionChanged); });
  test("focus 연속: 먼저 시작한 확인의 늦은 실패가 나중 성공을 덮지 않음", async () => { await ready(); const d = lateIgnoringAbort(); session = () => d.promise; await windowEvent("focus"); as(EMPLOYER); await windowEvent("focus"); assert.ok(hook.ready); d.resolve(json(401, {})); await settle(); assert.ok(hook.ready); });
});

describe("D-2 재검증 보강(검증자): 이력과 정보 보호", () => {
  const conflict = () => onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" }));
  // save의 /me 두 번(전송 전)은 정상, 세 번째(거절 뒤)만 바꾼다.
  const afterReject = reply => { fx.on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, reply); };
  const second = body({ expectedTermsVersion: 4, plannedEndAt: "2026-12-21T07:00:00" });
  test("이전 성공 → 새 저장 미확정 → 재확인 409 + /me 500 → 이전 성공·새 초안 유지, 미확정 해제, 비교 뒤 사용자 저장만", async () => {
    await ready(); onPut(json(200, receipt())); await save(); onPut(json(503, {})); await save(second); assert.ok(entry().unresolved); conflict(); afterReject(json(500, {})); await retry();
    assert.deepEqual([entry().unresolved, entry().needsComparison, entry().lastSuccess.termsVersion, entry().error.status, entry().error.code], [false, true, 4, 409, "SCHEDULE_VERSION_CONFLICT"]); assert.deepEqual(entry().draft, second); assert.ok(hook.ready, "일시 실패로 숨기지 않음");
    assert.equal(await save(second), null); await load(json(500, {})); assert.ok(entry().needsComparison); await load(mine(savedRow({ termsVersion: 6 }))); await settle(); assert.equal(putCalls(fx).length, 3, "자동 PUT 없음"); assert.deepEqual(entry().draft, second);
    onPut(json(200, receipt({ plannedEndAt: second.plannedEndAt, termsVersion: 7 }))); await save({ ...second, expectedTermsVersion: 6 }); assert.equal(entry().lastSuccess.termsVersion, 7);
  });
  for (const [l, reply] of [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, AS_WORKER)], ["로그아웃", () => json(401, {})]]) test("미확정 재확인 409 뒤 " + l + " → 숨김, 같은 고용주 확인 뒤 기록 복구, PUT 없음", async () => {
    await unknown(); conflict(); afterReject(reply()); await retry(); assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); assert.ok(hook.sessionError.sessionChanged); assert.equal(hook.draftFor(KEY()), null);
    await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.deepEqual(entry().draft, body()); assert.equal(entry().lastSuccess, null); assert.ok(entry().needsComparison); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 2);
  });
  test("재확인 409 본문 정지(코드 없음) → 거절 상태·비교 필요, 코드가 없으므로 미확정은 유지", async () => {
    await unknown(); const { stalledBody } = await import("./farm-login-support.mjs"); onPut(c => stalledBody(c.signal, 409)); const [p] = await start(x => x.save(POSTING, SCHEDULE, body(), true)); await waitPut(2); await settle(); await act(async () => clock.fire(UPDATE_TIMEOUT)); await settle(); await p; assert.deepEqual([entry().error.status, entry().error.code, entry().unresolved, entry().needsComparison], [409, null, true, true]); assert.doesNotMatch(entry().error.message, /미확정/); assert.equal(putCalls(fx).length, 2);
  });
});
