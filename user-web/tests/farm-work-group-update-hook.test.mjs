// useFarmWorkGroupUpdate.ts(회원·공고별 기록, 초안, 충돌, 미확정, 세션 확인) 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 문서 가시성은 모의한다. 실제 브라우저 탭 전환·실제 서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { AS_OF, CSRF_URL, FROM, ME_URL, MINE_URL, POSTING, PUT_URL, TO, TO2, UPDATE_TIMEOUT, VERSIONS, body, bodyOf, flow, mine, noop, posting, putCalls, receipt, removed, s1, s2, saved } from "./farm-work-group-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmWorkGroupUpdate, workGroupUpdateKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkGroupUpdate.ts");
const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 }, AS_WORKER = { ...WORKER, id: ID };
const PEOPLE = [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]];
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmWorkGroupUpdate(memberId); return null; }
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); }); await settle();
}
const entry = (member = ID) => hook.states[workGroupUpdateKey(member, POSTING)];
async function start(fn) { let p; await act(async () => { p = fn(hook); }); return [p]; }
async function run(fn) { const [p] = await start(fn); await settle(); return await p; }
const serve = v => fx.on("GET", MINE_URL, v?.jobPostings ? json(200, v) : v);
async function load(v = mine()) { serve(v); return run(x => x.load(POSTING)); }
const save = (g = TO) => run(x => x.save(POSTING, g));
const retry = (g = TO) => run(x => x.save(POSTING, g, true));
const onPut = r => fx.on("PUT", PUT_URL(), r);
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function visible(v) { visibility = v; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function ready() { await render(); await load(); }
async function unknown() { await ready(); onPut(json(503, {})); assert.equal(await save(), null); assert.equal(entry().unresolved, true); }
async function succeed() { await ready(); onPut(json(200, receipt())); assert.ok(await save()); }
async function inflight(late = false) { await ready(); const d = late ? lateIgnoringAbort() : deferred(); onPut(d.promise); const [p] = await start(x => x.save(POSTING, TO)); await waitPut(1); return [d, p]; }
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
const as = who => { session = () => who ? json(200, who) : json(401, {}); };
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
  for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes(TO), "로그에 토큰·초안 없음");
});

describe("조회와 저장 성공", () => {
  test("마운트·조회만으로 CSRF·PUT 없음", async () => { await render(); assert.equal(fx.calls.length, 0); await load(); assert.deepEqual(flow(fx), ["me", "mine", "me"]); assert.equal(entry().current.asOf, AS_OF); });
  test("저장 성공: 전체 버전 전송, 초안 제거, 새 버전 반영, REMOVED 버전 유지, 다른 값 유지", async () => {
    await ready(); await run(async x => x.rememberDraft(POSTING, TO)); onPut(json(200, receipt())); assert.equal((await save()).changed, true);
    const e = entry(); assert.deepEqual(bodyOf(putCalls(fx)[0]), body()); assert.deepEqual([e.draft, e.error, e.unresolved, e.saving, e.needsComparison, e.lastSuccess.workGroupId], [null, null, false, false, false, TO]);
    assert.deepEqual(e.current.posting, saved());
  });
  test("연속 저장은 직전 성공의 새 버전을 사용", async () => { await succeed(); onPut(json(200, { ...receipt(), workGroupId: TO2, schedules: receipt().schedules.map(x => x.changed ? { ...x, termsVersion: x.termsVersion + 1 } : x) })); assert.ok(await save(TO2)); assert.deepEqual(bodyOf(putCalls(fx)[1]).expectedSchedules.map(x => x.termsVersion), [4, 2, 5]); });
  test("조회 전 저장 없음, 잘못된 코드 저장 없음", async () => { await render(); assert.equal(await save(), null); await load(); assert.equal(await save("BAD"), null); assert.equal(putCalls(fx).length, 0); });
  for (const [l, p] of [["확정 근무", posting({ schedules: [s1({ confirmedCount: 1 })] })], ["전체 취소", posting({ schedules: [removed()] })], ["시간대 없음", posting({ timeZone: null, schedules: [s1({ recruiting: false })], recruiting: false })]]) test("수정 불가 공고: " + l + " → PUT 없음", async () => { await render(); await load(mine(p)); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 0); });
  test("연속 호출 → PUT 1회, 저장 중 조회도 없음", async () => { const [d, p] = await inflight(); assert.ok(hook.busy); assert.equal(await run(x => x.save(POSTING, TO2)), null); assert.equal(await run(x => x.load(POSTING)), null); d.resolve(json(200, receipt())); await settle(); assert.ok(await p); assert.equal(putCalls(fx).length, 1); assert.ok(!hook.busy); });
  test("조회 중 저장·중복 조회 없음", async () => { await render(); const d = deferred(); serve(d.promise); const [p] = await start(x => x.load(POSTING)); await settle(); assert.equal(await run(x => x.load(POSTING)), null); assert.equal(await save(), null); d.resolve(json(200, mine())); await settle(); assert.ok(await p); assert.equal(fx.calls.filter(c => c.url === MINE_URL).length, 1); });
  test("조회 취소 → 늦은 응답 무시, 기존 기준 유지", async () => { await ready(); const d = lateIgnoringAbort(); serve(d.promise); const [p] = await start(x => x.load(POSTING)); await settle(); await run(async x => x.cancelRead(POSTING)); d.resolve(json(200, mine(saved()))); await settle(); assert.equal(await p, null); assert.equal(entry().current.posting.workGroupId, FROM); assert.equal(entry().loading, false); });
  test("조회 취소 호출은 PUT을 중단하지 않음", async () => { const [d, p] = await inflight(); await run(async x => x.cancelRead(POSTING)); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.ok(await p); });
  test("초안: 올바른 코드·빈 값만, 저장 중·미확정에는 바뀌지 않음", async () => { await ready(); for (const [v, want] of [[TO, TO], ["BAD", TO], ["", ""], [TO2, TO2]]) { await run(async x => x.rememberDraft(POSTING, v)); assert.equal(hook.draftFor(POSTING), want); } onPut(json(503, {})); await save(TO); await run(async x => x.rememberDraft(POSTING, TO2)); assert.equal(hook.draftFor(POSTING), TO); });
});

describe("거절·충돌·이전 성공", () => {
  for (const [st, code] of [[409, "SCHEDULE_VERSION_CONFLICT"], [403, null]]) for (const [l, bad] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test(`${st} → 비교 ${l} 실패 → 성공 전 추가 PUT 없음 → 최신 버전으로 저장`, async () => {
    await ready(); onPut(json(st, code ? { code } : {})); assert.equal(await save(), null); assert.deepEqual([entry().needsComparison, entry().unresolved, entry().draft, entry().error.status], [true, false, TO, st]);
    assert.equal(await save(), null); assert.equal(await load(bad()), null); assert.equal(entry().needsComparison, true); assert.equal(entry().draft, TO); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 1);
    const latest = posting({ workGroupId: TO2, schedules: [removed(), s2(), s1({ termsVersion: 8 })] }); await load(mine(latest)); assert.deepEqual([entry().needsComparison, entry().draft, entry().error], [false, TO, null]); assert.equal(putCalls(fx).length, 1, "조회만으로 저장하지 않음");
    onPut(json(200, receipt({ schedules: receipt().schedules.map(x => x.workScheduleId === 11 ? { ...x, termsVersion: 9 } : x) }))); assert.ok(await save()); assert.equal(bodyOf(putCalls(fx)[1]).expectedSchedules[0].termsVersion, 8);
  });
  for (const st of [400, 404, 415]) test(st + " 거절 → 미확정 아님, 초안 유지", async () => { await ready(); onPut(json(st, { code: "X" })); await save(); assert.deepEqual([entry().unresolved, entry().draft, entry().error.status], [false, TO, st]); });
  test("본문이 멈춘 409도 충돌로 유지", async () => { await ready(); onPut(c => stalledBody(c.signal, 409)); const [p] = await start(x => x.save(POSTING, TO)); await waitPut(1); await act(async () => clock.fire(UPDATE_TIMEOUT)); await settle(); assert.equal(await p, null); assert.deepEqual([entry().error.status, entry().unresolved, entry().needsComparison], [409, false, true]); });
  for (const [l, r, unresolved] of [["503", () => json(503, {}), true], ["통신 오류", () => new TypeError("x"), true], ["409", () => json(409, { code: "WORK_ALREADY_STARTED" }), false], ["403", () => json(403, {}), false], ["400", () => json(400, {}), false]]) test("이전 성공 뒤 다른 작업군 " + l + " → 이전 성공 유지", async () => { await succeed(); onPut(r()); await save(TO2); assert.deepEqual([entry().lastSuccess.workGroupId, entry().unresolved, entry().draft], [TO, unresolved, TO2]); });
  test("이전 성공 뒤 전송 전 CSRF 실패 → 이전 성공 유지·미확정 아님·재저장 가능", async () => { await succeed(); fx.on("GET", CSRF_URL, json(500, {})); assert.equal(await save(TO2), null); assert.deepEqual([entry().lastSuccess.workGroupId, entry().unresolved, entry().needsComparison], [TO, false, false]); assert.equal(putCalls(fx).length, 1); });
  test("이전 성공 뒤 다른 작업군 저장 중 이탈 → 이전 성공 유지, 미확정", async () => { await succeed(); onPut(lateIgnoringAbort().promise); await start(x => x.save(POSTING, TO2)); await waitPut(2); await windowEvent("blur"); await windowEvent("focus"); assert.deepEqual([entry().lastSuccess.workGroupId, entry().unresolved, entry().draft], [TO, true, TO2]); });
});

describe("미확정", () => {
  for (const [l, r] of [["통신 오류", () => new TypeError("x")], ["500", () => json(500, {})], ["깨진 200", () => json(200, {})], ["201", () => json(201, receipt())]]) test(l + " → 미확정, 새 저장 잠금, 자동 PUT 없음", async () => { await ready(); onPut(r()); await save(); assert.deepEqual([entry().unresolved, entry().draft, entry().lastSuccess], [true, TO, null]); assert.equal(await save(TO2), null); assert.equal(await save(TO), null); await windowEvent("focus"); assert.equal(putCalls(fx).length, 1); });
  test("시간 초과 → 미확정", async () => { await ready(); onPut(deferred().promise); const [p] = await start(x => x.save(POSTING, TO)); await waitPut(1); await act(async () => clock.fire(UPDATE_TIMEOUT)); await settle(); assert.equal(await p, null); assert.equal(entry().unresolved, true); });
  for (const [l, url, r] of [["CSRF 500", CSRF_URL, () => json(500, {})], ["CSRF 통신 오류", CSRF_URL, () => new TypeError("x")], ["/me 500", ME_URL, () => json(500, {})], ["CSRF 값 오류", CSRF_URL, () => json(200, { ...CSRF, token: "" })]]) test("재시도 전처리 실패(" + l + ") → 미확정·최초 본문 유지, 다음 재시도 본문 동일", async () => {
    await unknown(); const first = putCalls(fx)[0].init.body; fx.on("GET", url, r()); assert.equal(await retry(TO2), null); assert.equal(entry().unresolved, true); assert.equal(putCalls(fx).length, 1);
    onPut(json(200, receipt())); assert.ok(await retry(TO2)); assert.equal(putCalls(fx)[1].init.body, first); assert.deepEqual([entry().unresolved, entry().lastSuccess.workGroupId], [false, TO]);
  });
  test("재시도 전처리가 반복 실패해도 잠금 유지", async () => { await unknown(); for (let i = 0; i < 3; i++) { fx.on("GET", CSRF_URL, json(500, {})); await retry(); } assert.equal(entry().unresolved, true); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 1); });
  test("최신 조회를 한 뒤에도(변화 없음) 재시도는 최초 작업군·버전", async () => { await unknown(); await load(); assert.equal(entry().unresolved, true); onPut(json(200, noop(TO))); await retry(TO2); assert.deepEqual(bodyOf(putCalls(fx)[1]), body()); });
  test("서버가 이미 반영한 요청의 재시도 409 → 미확정 해제·비교 경로", async () => { await unknown(); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await retry(); assert.deepEqual([entry().unresolved, entry().needsComparison, entry().draft], [false, true, TO]); });
  for (const code of ["JOB_POSTING_ALREADY_CONFIRMED", "WORK_ALREADY_STARTED", "WORK_GROUP_NOT_EDITABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_VERSION_EXHAUSTED"]) test("재시도 명시 거절 " + code + " → 해제", async () => { await unknown(); onPut(json(409, { code })); await retry(); assert.equal(entry().unresolved, false); });
  test("재시도 404 → 해제", async () => { await unknown(); onPut(json(404, { code: "JOB_POSTING_NOT_FOUND" })); await retry(); assert.equal(entry().unresolved, false); });
  // D-4 일반 회귀: 미확정 해제와 최신 비교 필요를 분리한다.
  test("재시도 404 → 해제 뒤 최신 비교를 요구(문서: 확정 가능한 404·알려진 409)", async () => {
    await unknown(); onPut(json(404, { code: "JOB_POSTING_NOT_FOUND" })); await retry();
    assert.equal(entry().unresolved, false); assert.equal(entry().needsComparison, true);
    assert.equal(entry().draft, TO); assert.equal(entry().lastSuccess, null);
    assert.equal(await save(TO2), null); assert.equal(putCalls(fx).length, 2);
    await load(json(500, {})); assert.equal(entry().needsComparison, true); assert.equal(entry().draft, TO);
    assert.equal(await save(), null); await load(); assert.equal(entry().needsComparison, false);
    assert.equal(entry().draft, TO); assert.equal(putCalls(fx).length, 2, "조회만으로 PUT 없음");
  });
  for (const [l, r] of [["403", () => json(403, {})], ["503", () => json(503, {})], ["통신 오류", () => new TypeError("x")], ["모르는 409", () => json(409, { code: "OTHER" })], ["본문 깨진 409", () => new Response("{", { status: 409 })]]) test("재시도 " + l + " → 잠금 유지", async () => { await unknown(); onPut(r()); await retry(); assert.equal(entry().unresolved, true); });
  for (const st of [401, 403]) test(`재시도 ${st} 인증 실패 → 숨김, 다시 확인되면 미확정 유지`, async () => { await unknown(); onPut(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await retry(); assert.ok(!hook.ready); await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.equal(entry().unresolved, true); assert.equal(putCalls(fx).length, 2); });
  const reread = async v => { await unknown(); await load(v); return entry(); };
  // D-2 일반 회귀: 현재 반영은 성공 영수증을 만들지 않고 완료된 초안만 정리한다.
  test("최신 조회에 선택값(버전 증가) → '현재 반영'만, 성공 영수증 없음", async () => {
    const e = await reread(mine(saved()));
    assert.deepEqual([e.unresolved, e.lastSuccess, e.draft], [false, null, null]);
    assert.deepEqual(e.request, body(TO, VERSIONS)); assert.match(e.notice, /반영/);
    assert.doesNotMatch(e.notice, /변경했어요/); assert.equal(putCalls(fx).length, 1);
  });
  test("선택값이지만 버전이 낮은 일정 → 유지", async () => { const p = saved(); p.schedules[2].termsVersion = 2; assert.equal((await reread(mine(p))).unresolved, true); });
  test("선택값이지만 요청한 일정이 빠짐 → '현재 반영'이라고 하지 않음", async () => { const p = saved(); p.schedules = p.schedules.slice(1); assert.doesNotMatch((await reread(mine(p))).notice ?? "", /반영되어/); });
  for (const [l, p] of [["버전 변경 + 다른 작업군", saved(TO2)], ["버전만 변경", saved(FROM)], ["일정 추가", posting({ schedules: [removed(), s2(), s1(), s1({ workScheduleId: 14, workDate: "2026-12-23", plannedStartAt: "2026-12-23T08:00:00", plannedEndAt: "2026-12-23T17:00:00", breakStartAt: "2026-12-23T12:00:00", breakEndAt: "2026-12-23T13:00:00" })] })], ["일정 하나 빠짐", posting({ schedules: [removed(), s1()] })]]) test(l + " → 초안 비교 경로", async () => { const e = await reread(mine(p)); assert.deepEqual([e.unresolved, e.draft, e.lastSuccess], [false, TO, null]); assert.match(e.notice, /비교/); assert.equal(putCalls(fx).length, 1); });
  test("같은 버전·기존 작업군 → 유지", async () => assert.equal((await reread(mine())).unresolved, true));
  test("낮은 버전 → 유지", async () => assert.equal((await reread(mine(posting({ schedules: [removed(), s2(), s1({ termsVersion: 2 })] })))).unresolved, true));
  test("한 일정은 증가, 다른 일정은 감소 → 유지", async () => assert.equal((await reread(mine(posting({ schedules: [removed({ termsVersion: 4 }), s2(), s1({ termsVersion: 9 })] })))).unresolved, true));
  for (const [l, r] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")], ["깨진 200", () => json(200, {})]]) test("최신 조회 " + l + " → 유지", async () => { const e = await reread(r()); assert.deepEqual([e.unresolved, e.draft], [true, TO]); });
  test("최신 조회에서 공고 없음 → 유지(초안 보관)", async () => { const e = await reread(mine(posting({ jobPostingId: 2 }))); assert.equal(e.draft, TO); assert.equal(e.unresolved, true); });
});

describe("세션과 수명", () => {
  test("focus 확인 중 PUT 유지, 결과는 확인 뒤 표시", async () => { const [d, p] = await inflight(); const g = deferred(); session = () => g.promise; await windowEvent("focus"); await windowEvent("focus"); await windowEvent("pageshow"); assert.ok(!hook.ready); assert.deepEqual(hook.states, {}); assert.ok(!putCalls(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); g.resolve(json(200, EMPLOYER)); await settle(); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.ok(await p); assert.equal(entry().lastSuccess.workGroupId, TO); assert.equal(putCalls(fx).length, 1); });
  for (const [l, r] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test("focus 확인 일시 실패(" + l + ") → PUT 유지, 다시 확인 뒤 성공 표시", async () => { const [d] = await inflight(); session = r; await windowEvent("focus"); assert.ok(!hook.ready && !hook.sessionError.sessionChanged); assert.ok(!putCalls(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); d.resolve(json(200, receipt())); await settle(); await run(async x => x.recheckSession()); await settle(); assert.equal(entry().lastSuccess.workGroupId, TO); });
  test("focus 확인 시간 초과 → PUT 유지", async () => { const [d] = await inflight(); session = () => deferred().promise; await windowEvent("focus"); await act(async () => clock.fire(15000)); await settle(); assert.ok(!putCalls(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); d.resolve(json(200, receipt())); await settle(); await windowEvent("focus"); assert.equal(entry().lastSuccess.workGroupId, TO); });
  for (const ev of ["blur", "pagehide", "hidden"]) test(ev + " → 중단·숨김, 늦은 성공 무시, 복귀 뒤 미확정", async () => { const [d, p] = await inflight(true); if (ev === "hidden") await visible("hidden"); else await windowEvent(ev); assert.ok(putCalls(fx)[0].signal.aborted && !hook.ready); d.resolve(json(200, receipt())); await settle(); assert.equal(await p, null); if (ev === "hidden") await visible("visible"); else await windowEvent(ev === "blur" ? "focus" : "pageshow"); assert.deepEqual([entry().unresolved, entry().lastSuccess, entry().draft], [true, null, TO]); assert.equal(putCalls(fx).length, 1); });
  test("전송 전 이탈 → PUT 없음·미확정 아님", async () => { await ready(); const d = deferred(); fx.on("GET", CSRF_URL, d.promise); const [p] = await start(x => x.save(POSTING, TO)); await settle(); await windowEvent("blur"); d.resolve(json(200, CSRF)); await settle(); assert.equal(await p, null); await windowEvent("focus"); assert.equal(entry().unresolved, false); assert.equal(putCalls(fx).length, 0); });
  for (const [l, who] of PEOPLE) test("PUT 중 " + l + " 확인 → 중단·숨김, 일시 실패로 풀리지 않고 같은 고용주 확인으로만 복구", async () => { const [d] = await inflight(true); as(who); await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted && hook.sessionError.sessionChanged); assert.deepEqual(hook.states, {}); d.resolve(json(200, receipt())); await settle(); session = () => json(500, {}); await windowEvent("focus"); assert.ok(!hook.ready && hook.sessionError.sessionChanged); as(EMPLOYER); await run(async x => x.recheckSession()); await settle(); assert.ok(hook.ready); assert.deepEqual([entry().unresolved, entry().lastSuccess], [true, null]); assert.equal(putCalls(fx).length, 1); });
  for (const [l, who] of PEOPLE) test("성공 응답 뒤 " + l + " → 성공 저장 안 함", async () => { await ready(); onPut(() => { as(who); return json(200, receipt()); }); assert.equal(await save(), null); assert.ok(!hook.ready && hook.sessionError.sessionChanged); as(EMPLOYER); await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.deepEqual([entry().unresolved, entry().lastSuccess, entry().error], [true, null, null]); });
  for (const [l, who] of [["다른 고용주", OTHER], ["근로자", AS_WORKER], ["없음", null]]) test("검증 회원이 " + l + "이면 복구하지 않음", async () => { await ready(); onPut(json(401, {})); await save(); await run(async x => x.restoreVerifiedSession(who)); assert.ok(!hook.ready); });
  test("숨긴 탭에서는 복구하지 않음", async () => { await ready(); await visible("hidden"); await run(async x => x.restoreVerifiedSession(EMPLOYER)); assert.ok(!hook.ready); });
  for (const next of [OTHER.id, null]) test("회원 " + (next ?? "로그아웃") + " 전환 → PUT 중단, 기록 미노출, 되돌아오면 미확정만", async () => { const [d] = await inflight(true); await render(next); assert.ok(putCalls(fx)[0].signal.aborted); assert.equal(entry(), undefined); assert.equal(hook.draftFor(POSTING), null); assert.ok(!hook.busy); d.resolve(json(200, receipt())); await settle(); await render(ID); assert.deepEqual([entry().unresolved, entry().lastSuccess], [true, null]); });
  test("언마운트 → 중단, 이후 이벤트에 요청 없음", async () => { await inflight(true); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(putCalls(fx)[0].signal.aborted); const n = fx.calls.length; window.dispatchEvent(new window.Event("focus")); await flush(5); assert.equal(fx.calls.length, n); });
  test("확인 중·차단 중에는 조회·저장·초안 없음", async () => { await ready(); session = () => json(500, {}); await windowEvent("focus"); const n = fx.calls.length; assert.equal(await run(x => x.load(POSTING)), null); assert.equal(await save(), null); assert.equal(hook.draftFor(POSTING), null); assert.equal(fx.calls.length, n); });
});

describe("미확정 기록의 요청 기준", () => {
  test("재시도 성공 뒤 현재 값은 새 작업군·새 버전", async () => { await unknown(); onPut(json(200, receipt())); await retry(); assert.deepEqual(entry().current.posting, saved()); assert.deepEqual(entry().request, body(TO, VERSIONS)); });
});

describe("D-2 회귀: 이전 성공과 현재 반영은 별도로 보존", () => {
  test("이전 성공 → 다른 작업군 미확정 → 현재 반영 확인 뒤 초안만 정리하고 이전 성공·최초 본문 보존", async () => {
    await succeed(); onPut(new TypeError("lost response")); await save(TO2);
    const firstRequest = entry().request; assert.equal(entry().draft, TO2);
    await load(mine(saved(TO2, 2)));
    assert.equal(entry().unresolved, false); assert.equal(entry().draft, null);
    assert.equal(entry().lastSuccess.workGroupId, TO); assert.deepEqual(entry().request, firstRequest);
    assert.match(entry().notice, /최초 요청의 성공 여부와 별도/); assert.equal(putCalls(fx).length, 2);
  });
});
