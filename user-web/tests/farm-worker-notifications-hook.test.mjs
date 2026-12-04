// useFarmNotifications 근로자 경로 단위 테스트(검증자 작성, 2026-12-04). React/jsdom + 모의 fetch. 실제 서버·브라우저 포커스는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, LIST, ME, READ, READ_AT, SUMMARY, T, lists, note, ok, page, puts, readOk, summaries } from "./farm-worker-notifications-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { useFarmNotifications } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmNotifications.ts");
const OTHER = { ...WORKER, id: WORKER.id + 1, name: "가상 근로자2" };
let fx, clock, root, hook, member, role, enabled, session, visibility, items, unread;
function Harness() { hook = useFarmNotifications(member, role, enabled); return null; }
const settle = async () => { await act(async () => { await flush(30); }); };
const render = async () => { await act(async () => root.render(h(Harness))); await settle(); };
const run = async fn => { let p; await act(async () => { p = fn(); }); await settle(); return p; };
const mark = id => run(() => hook.mark(id));
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const ids = () => hook.data.page?.items.map(n => n.notificationId) ?? null;
beforeEach(async () => {
  fx = installFetch(); clock = installApplyTimers([T, 15000]); member = WORKER.id; role = "WORKER"; enabled = true; session = WORKER; visibility = "visible";
  items = [note(7), note(6, { readAt: "2026-12-03T00:00:00Z" })]; unread = 1;
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", LIST(), () => ok(page(items))).always("GET", SUMMARY, () => ok({ unreadCount: unread }));
  root = createRoot(document.createElement("div")); await render();
});
afterEach(async () => { await act(async () => root.unmount()); await settle(); clock.restore(); delete document.visibilityState; assert.deepEqual(fx.unexpected, []); });

test("처음: 목록·건수 각 1회 조회, 쓰기 없음", async () => {
  assert.equal(hook.ready, true); assert.deepEqual(ids(), [7, 6]); assert.equal(hook.data.count, 1);
  assert.equal(lists(fx).length, 1); assert.equal(summaries(fx).length, 1); assert.equal(puts(fx).length, 0);
});
test("비활성(enabled=false)이면 조회하지 않음", async () => {
  enabled = false; root.unmount(); root = createRoot(document.createElement("div")); const before = fx.calls.length; await render();
  assert.equal(fx.calls.length, before); assert.equal(hook.ready, false); assert.equal(hook.loading, false);
});
for (const [l, reply] of [["목록 500", { list: () => json(500, {}) }], ["건수 500", { sum: () => json(500, {}) }], ["목록 응답 깨짐", { list: () => ok({}) }]])
  test("조회 실패(" + l + ")는 오류 표시, 건수를 0으로 바꾸지 않음(null)", async () => {
    if (reply.list) fx.on("GET", LIST(), reply.list); if (reply.sum) fx.on("GET", SUMMARY, reply.sum);
    await run(() => hook.refresh());
    assert.equal(hook.ready, false); assert.ok(hook.error); assert.equal(hook.data.count, null); assert.equal(hook.data.page, null);
  });
test("빈 결과는 빈 목록·0건으로 준비", async () => { items = []; unread = 0; await run(() => hook.refresh()); assert.equal(hook.ready, true); assert.deepEqual(ids(), []); assert.equal(hook.data.count, 0); });
test("커서 다음 페이지·처음부터·UNREAD 전환", async () => {
  fx.on("GET", LIST(), ok(page([note(9), note(8)], "c_2"))); await run(() => hook.refresh()); assert.equal(hook.data.page.hasMore, true);
  fx.on("GET", LIST("ALL", 20, "c_2"), ok(page([note(7)]))); await run(() => hook.next()); assert.deepEqual(ids(), [7]); assert.equal(hook.data.page.hasMore, false);
  fx.always("GET", LIST("UNREAD"), () => ok(page([note(7)]))); await run(() => hook.setStatus("UNREAD")); assert.equal(hook.status, "UNREAD"); assert.deepEqual(ids(), [7]);
  await run(() => hook.first()); assert.equal(lists(fx).at(-1).url, LIST("UNREAD"));
  assert.equal(puts(fx).length, 0);
});

test("읽음 성공: true 반환, 이전 성공 기록·목록 readAt 반영, 재조회", async () => {
  fx.on("PUT", READ(7), ok(readOk(7))); items = [note(7, { readAt: READ_AT }), items[1]]; const before = lists(fx).length;
  assert.equal(await mark(7), true);
  assert.deepEqual(hook.data.success[7], readOk(7)); assert.equal(hook.data.page.items[0].readAt, READ_AT); assert.deepEqual(hook.data.pending, []);
  assert.equal(lists(fx).length, before + 1, "성공 뒤 재조회"); assert.equal(puts(fx).length, 1);
});
test("전송 후 500 → 미확정 보존, 다른 알림 성공은 독립, 재확인 전처리 실패로 미확정 해제 없음, 자동 PUT 없음", async () => {
  fx.on("PUT", READ(7), json(500, {})); assert.equal(await mark(7), false); assert.deepEqual(hook.data.pending, [7]); assert.ok(hook.error);
  await run(() => hook.refresh()); assert.deepEqual(hook.data.pending, [7], "재조회해도 목록이 아직 미읽음이면 미확정 유지");
  fx.on("PUT", READ(6), ok(readOk(6))); assert.equal(await mark(6), true); assert.deepEqual(hook.data.pending, [7]); assert.ok(hook.data.success[6]);
  fx.on("GET", CSRF_URL, json(500, {})); assert.equal(await mark(7), false); assert.deepEqual(hook.data.pending, [7], "전처리 실패는 해제하지 않음"); assert.ok(hook.data.success[6], "이전 성공 유지");
  const n = puts(fx).length; await fire("blur"); await fire("focus"); await run(() => hook.refresh()); assert.equal(puts(fx).length, n, "자동 PUT 없음");
  fx.on("PUT", READ(7), ok(readOk(7))); assert.equal(await mark(7), true); assert.deepEqual(hook.data.pending, []);
});
test("전송 전 실패(CSRF)는 새 미확정을 만들지 않음, 404도 미확정 아님", async () => {
  fx.on("GET", CSRF_URL, json(500, {})); assert.equal(await mark(7), false); assert.deepEqual(hook.data.pending, []); assert.equal(puts(fx).length, 0);
  fx.on("PUT", READ(7), json(404, { code: "NOTIFICATION_NOT_FOUND" })); assert.equal(await mark(7), false); assert.deepEqual(hook.data.pending, []);
});
test("전송 후 20초 시간 초과 → 미확정", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); let p; await act(async () => { p = hook.mark(7); }); await settle();
  await act(async () => { clock.fire(T); }); await settle(); assert.equal(await p, false); assert.deepEqual(hook.data.pending, [7]); assert.ok(puts(fx)[0].signal.aborted);
});
test("연속 클릭은 PUT 1회(진행 중에는 다른 읽음도 거절)", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); let a, b, c;
  await act(async () => { a = hook.mark(7); b = hook.mark(7); c = hook.mark(6); }); await settle();
  assert.equal(puts(fx).length, 1); assert.equal(await b, false); assert.equal(await c, false);
  d.resolve(ok(readOk(7))); await settle(); assert.equal(await a, true);
});

test("[회귀 N-1] 일반 blur: 즉시 정보 숨김, 진행 PUT 유지, 늦은 성공은 자동 이동 불가(false), focus 재확인 뒤 성공 표시", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); let p; await act(async () => { p = hook.mark(7); }); await settle();
  await fire("blur"); assert.equal(hook.ready, false); assert.equal(hook.data.page, null); assert.equal(hook.data.count, null);
  assert.equal(puts(fx)[0].signal.aborted, false, "blur는 PUT을 끊지 않음");
  d.resolve(ok(readOk(7))); await settle(); assert.equal(await p, false, "숨김 중 늦은 성공은 이동 허용 안 함"); assert.equal(hook.ready, false);
  await run(() => hook.refresh()); assert.equal(hook.ready, false, "숨김 중 refresh로 자료 복원 안 함");
  const reads = lists(fx).length;
  items = [note(7, { readAt: READ_AT })]; await fire("focus");
  assert.ok(lists(fx).length > reads, "복귀 리스너 유지 및 최신 목록 조회"); assert.equal(hook.ready, true); assert.ok(hook.data.success[7]); assert.deepEqual(hook.data.pending, []);
  assert.equal(puts(fx).length, 1);
});
test("blur 뒤 늦게 온 목록 응답은 무시", async () => {
  const late = lateIgnoringAbort(); fx.on("GET", LIST(), () => late.promise); await act(async () => { hook.refresh(); }); await settle();
  await fire("blur"); late.resolve(ok(page([note(99)]))); await settle(); assert.equal(hook.ready, false); assert.equal(hook.data.page, null);
  await fire("focus"); assert.deepEqual(ids(), [7, 6]);
});
for (const [l, leave, back] of [
  ["pagehide", () => fire("pagehide"), () => fire("pageshow")],
  ["탭 숨김", async () => { visibility = "hidden"; await fire("visibilitychange", document); }, async () => { visibility = "visible"; await fire("visibilitychange", document); }],
]) test(l + ": 진행 PUT 중단·정보 숨김·미확정 보존, 돌아와도 자동 PUT 없음", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); let p; await act(async () => { p = hook.mark(7); }); await settle();
  await leave(); assert.ok(puts(fx)[0].signal.aborted); assert.equal(hook.ready, false); assert.equal(await p, false);
  assert.equal(await run(() => hook.mark(6)), false, "숨김 중 읽음 거절"); assert.equal(puts(fx).length, 1);
  await back(); assert.equal(hook.ready, true); assert.deepEqual(hook.data.pending, [7]); assert.equal(puts(fx).length, 1);
});
test("준비 전·숨김 상태의 읽음은 요청 없이 false", async () => {
  const d = deferred(); fx.on("GET", LIST(), () => d.promise); await act(async () => { hook.refresh(); }); await settle();
  assert.equal(hook.ready, false); assert.equal(await run(() => hook.mark(7)), false); assert.equal(puts(fx).length, 0);
  d.resolve(ok(page(items))); await settle();
  visibility = "hidden"; assert.equal(await run(() => hook.mark(7)), false); assert.equal(puts(fx).length, 0);
});
test("계정 변경(다른 근로자): 진행 PUT 중단, 이전 계정의 성공·미확정 숨김, 돌아오면 그 계정 것만 복원", async () => {
  fx.on("PUT", READ(6), ok(readOk(6))); await mark(6);
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); await act(async () => { void hook.mark(7); }); await settle();
  member = OTHER.id; session = OTHER; items = [note(30)]; await render();
  assert.ok(puts(fx)[1].signal.aborted, "계정 변경은 PUT 중단"); assert.deepEqual(ids(), [30]); assert.deepEqual(hook.data.pending, []); assert.deepEqual(hook.data.success, {});
  member = WORKER.id; session = WORKER; items = [note(7), note(6, { readAt: READ_AT })]; await render();
  assert.deepEqual(hook.data.pending, [7]); assert.ok(hook.data.success[6]);
});
for (const [l, who] of [["로그아웃", null], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }], ["다른 회원", OTHER]])
  test("재조회 중 " + l + " 확인 → 세션 오류, 정보 숨김, 쓰기 없음", async () => {
    session = who; await run(() => hook.refresh()); assert.equal(hook.ready, false); assert.equal(hook.error?.sessionChanged, true); assert.equal(hook.data.page, null);
    assert.equal(await run(() => hook.mark(7)), false); assert.equal(puts(fx).length, 0);
  });
// ── 근로자 전용 추가 ──
test("같은 ID의 역할 전환(WORKER→EMPLOYER): 근로자 목록·성공·미확정 숨김, 다시 WORKER면 그 기록만 복원", async () => {
  fx.on("PUT", READ(6), ok(readOk(6))); await mark(6);
  fx.on("PUT", READ(7), json(500, {})); await mark(7); assert.deepEqual(hook.data.pending, [7]);
  role = "EMPLOYER"; session = { ...WORKER, role: "EMPLOYER" }; items = [note(40, { kind: "APPLICATION_RECEIVED", workerName: "가상 지원자" })]; await render();
  assert.deepEqual(hook.data.pending, []); assert.deepEqual(hook.data.success, {}); assert.ok(!(ids() ?? []).includes(7));
  role = "WORKER"; session = WORKER; items = [note(7), note(6, { readAt: READ_AT })]; await render();
  assert.deepEqual(hook.data.pending, [7]); assert.ok(hook.data.success[6]); assert.equal(puts(fx).length, 2, "역할 복귀에 자동 PUT 없음");
});
test("같은 근로자 재인증(blur→focus)은 목록·건수만 다시 조회하고 PUT 없음", async () => {
  const before = lists(fx).length; await fire("blur"); assert.equal(hook.ready, false); await fire("focus");
  assert.equal(hook.ready, true); assert.equal(lists(fx).length, before + 1); assert.equal(puts(fx).length, 0);
});
