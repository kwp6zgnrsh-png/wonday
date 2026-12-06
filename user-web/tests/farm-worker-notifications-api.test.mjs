// farmNotificationApi 근로자 경로 단위 테스트(검증자 작성, 2026-12-04). 모의 fetch만 사용한다. 실제 서버·CSRF 필터·세션은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, FIRST_READ_AT, KINDS, LIST, ME, READ, SUMMARY, T, flow, note, ok, page, puts, readOk } from "./farm-worker-notifications-support.mjs";
installDom();
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmNotificationApi.ts");
let fx, clock, session;
const W = WORKER.id;
const list = (o = {}) => api.getNotifications(W, "WORKER", o.status ?? "ALL", o.limit ?? 20, o.cursor ?? null, o.signal);
const fail = async (p, check = {}) => { let e; try { await p; } catch (x) { e = x; } assert.ok(e, "실패해야 함"); assert.equal(e.name, "FarmNotificationError"); for (const [k, v] of Object.entries(check)) assert.deepEqual(e[k], v, k); return e; };
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([T, 15000]); session = WORKER;
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => { clock.restore(); assert.deepEqual(fx.unexpected, []); });

test("목록: 요청 전후 세션 확인, GET no-store·same-origin·redirect error, CSRF 없음", async () => {
  fx.on("GET", LIST(), ok(page([note(3), note(2)])));
  const v = await list();
  assert.deepEqual(v.items.map(n => n.notificationId), [3, 2]); assert.equal(v.hasMore, false);
  assert.deepEqual(flow(fx), ["me", "GET ?status=ALL&limit=20", "me"]);
  const init = fx.calls[1].init; assert.equal(init.method, "GET"); assert.equal(init.cache, "no-store"); assert.equal(init.credentials, "same-origin"); assert.equal(init.redirect, "error");
});
test("근로자 사건 6종 모두 허용, 항목은 지원 ID·공고·일정·근무일·시각만 복사(추가 필드 버림)", async () => {
  fx.on("GET", LIST(), ok(page(KINDS.map((kind, i) => ({ ...note(20 - i, { kind }), phone: "010-0000-5678", reason: "비공개" })))));
  const v = await list(); assert.deepEqual(v.items.map(n => n.kind), KINDS);
  for (const n of v.items) assert.deepEqual(Object.keys(n).sort(), ["applicationId", "jobPostingId", "kind", "notificationId", "occurredAt", "readAt", "title", "workDate", "workScheduleId", "workerName"]);
});
test("UNREAD·서버 커서 전달·다음 커서, 빈 결과", async () => {
  fx.on("GET", LIST("UNREAD", 2, "w_1"), ok(page([note(5), note(4)], "w_2")));
  const v = await list({ status: "UNREAD", limit: 2, cursor: "w_1" }); assert.equal(v.nextCursor, "w_2"); assert.equal(v.hasMore, true);
  fx.on("GET", LIST(), ok(page([]))); assert.deepEqual((await list()).items, []);
});
test("건수: 읽지 않은 수, 잘못된 건수·500은 실패(0으로 바꾸지 않음)", async () => {
  fx.on("GET", SUMMARY, ok({ unreadCount: 2 })); assert.equal(await api.getNotificationSummary(W, "WORKER"), 2);
  for (const bad of [{ unreadCount: -1 }, { unreadCount: "3" }, {}, null]) { fx.on("GET", SUMMARY, ok(bad)); await fail(api.getNotificationSummary(W, "WORKER")); }
  fx.on("GET", SUMMARY, json(500, {})); await fail(api.getNotificationSummary(W, "WORKER"), { status: 500, sessionChanged: false });
});
const badPages = [
  ["고용주 사건 종류", page([note(3, { kind: "APPLICATION_RECEIVED" })])], ["모르는 종류", page([note(3, { kind: "SCHEDULE_CHANGED" })])],
  ["근로자 응답에 이름", page([note(3, { workerName: "가상 지원자" })])], ["중복 ID", page([note(3), note(3)])], ["오름차순", page([note(2), note(3)])],
  ["지원 ID 0", page([note(3, { applicationId: 0 })])], ["근무일 형식", page([note(3, { workDate: "2026-13-01" })])], ["읽음 시각 형식", page([note(3, { readAt: "어제" })])],
  ["hasMore와 커서 불일치", { items: [note(3)], nextCursor: "n1", hasMore: false }], ["limit 초과", page([note(3), note(2), note(1)])],
];
for (const [l, body] of badPages) test("잘못된 응답(" + l + ")은 실패, 빈 목록으로 바꾸지 않음", async () => { fx.on("GET", LIST("ALL", 2), ok(body)); await fail(list({ limit: 2 }), { message: "알림 응답을 확인하지 못했어요. 다시 조회해 주세요." }); });
test("UNREAD 응답에 읽은 항목은 실패, 같은 커서 반복은 실패", async () => {
  fx.on("GET", LIST("UNREAD"), ok(page([note(3, { readAt: FIRST_READ_AT })]))); await fail(list({ status: "UNREAD" }));
  fx.on("GET", LIST("ALL", 20, "c1"), ok(page([note(3)], "c1"))); await fail(list({ cursor: "c1" }));
});
test("조회 조건 오류는 요청 없이 실패", async () => {
  for (const o of [{ status: "INVALID" }, { limit: 0 }, { limit: 101 }, { cursor: "a/b" }]) await fail(list(o), { status: 400 });
  assert.equal(fx.calls.length, 0);
});
for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: W + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }], ["고용주 계정", EMPLOYER]]) {
  test("요청 전 " + l + " → 세션 변경, 알림 GET 없음", async () => { session = who; await fail(list(), { sessionChanged: true }); assert.deepEqual(flow(fx), ["me"]); });
  test("응답 뒤 " + l + " → 받은 목록 버리고 세션 변경", async () => { fx.on("GET", LIST(), () => { session = who; return ok(page([note(3)])); }); await fail(list(), { sessionChanged: true }); });
}
test("서버 401·403은 세션 변경, 500·네트워크 오류는 일반 실패, INVALID_CURSOR 코드 보존", async () => {
  fx.on("GET", LIST(), json(401, {})); await fail(list(), { sessionChanged: true, status: 401 });
  fx.on("GET", LIST(), json(403, { code: "NOTIFICATION_SESSION_CHANGED" })); await fail(list(), { sessionChanged: true, status: 403 });
  fx.on("GET", LIST(), json(500, {})); await fail(list(), { sessionChanged: false, status: 500 });
  fx.on("GET", LIST(), () => new TypeError("network")); await fail(list(), { sessionChanged: false, outcomeUnknown: false });
  fx.on("GET", LIST("ALL", 20, "old1"), json(400, { code: "INVALID_CURSOR" })); await fail(list({ cursor: "old1" }), { code: "INVALID_CURSOR" });
});
test("20초 시간 초과·호출자 중단은 GET 실패(미확정 아님)", async () => {
  const d = deferred(); fx.on("GET", LIST(), () => d.promise); const p = list(); await flush(20); clock.fire(T); await fail(p, { outcomeUnknown: false });
  const d2 = deferred(); fx.on("GET", LIST(), () => d2.promise); const c = new AbortController(); const p2 = list({ signal: c.signal }); await flush(20); c.abort(); await fail(p2, { outcomeUnknown: false });
});

// ── 읽음 PUT ──
test("읽음: 세션 → CSRF → 세션 → PUT(CSRF 헤더) → 세션, 전송 콜백 1회, 같은 재요청은 최초 readAt 그대로", async () => {
  fx.on("PUT", READ(7), ok(readOk(7, FIRST_READ_AT))).on("PUT", READ(7), ok(readOk(7, FIRST_READ_AT))); let sent = 0;
  const a = await api.markNotificationRead(W, "WORKER", 7, undefined, () => sent++);
  assert.deepEqual(a, { notificationId: 7, readAt: FIRST_READ_AT }); assert.equal(sent, 1);
  assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT /7/read", "me"]);
  assert.equal(puts(fx)[0].init.headers[CSRF.headerName], CSRF.token);
  assert.deepEqual(await api.markNotificationRead(W, "WORKER", 7), a);
});
for (const [l, setup] of [
  ["CSRF 실패", () => fx.always("GET", CSRF_URL, () => json(500, {}))],
  ["CSRF 토큰 없음", () => fx.always("GET", CSRF_URL, () => json(200, { headerName: "X-CSRF-TOKEN", token: " " }))],
  ["로그아웃", () => { session = null; }],
  ["CSRF 뒤 다른 근로자", () => fx.always("GET", CSRF_URL, () => { session = { ...WORKER, id: W + 1 }; return json(200, CSRF); })],
  ["CSRF 뒤 고용주 역할", () => fx.always("GET", CSRF_URL, () => { session = { ...WORKER, role: "EMPLOYER" }; return json(200, CSRF); })],
]) test("전송 전 실패(" + l + ")는 PUT 없음, 미확정 아님", async () => {
  setup(); let sent = 0; await fail(api.markNotificationRead(W, "WORKER", 7, undefined, () => sent++), { outcomeUnknown: false });
  assert.equal(puts(fx).length, 0); assert.equal(sent, 0);
});
for (const [l, reply, unknown] of [["500", () => json(500, {}), true], ["응답 유실", () => new TypeError("x"), true], ["깨진 성공", () => ok({ notificationId: 7 }), true], ["다른 ID 성공", () => ok(readOk(8)), true], ["404(다른 근로자·고용주 알림)", () => json(404, { code: "NOTIFICATION_NOT_FOUND" }), false], ["400", () => json(400, {}), false]])
  test("전송 후 " + l + " → 미확정 " + unknown, async () => { fx.on("PUT", READ(7), reply); await fail(api.markNotificationRead(W, "WORKER", 7), { outcomeUnknown: unknown }); assert.equal(puts(fx).length, 1); });
test("전송 후 응답 뒤 세션 변경은 세션 오류로 실패(성공 값 반환 안 함)", async () => {
  fx.on("PUT", READ(7), () => { session = { ...WORKER, id: W + 1 }; return ok(readOk(7)); });
  await fail(api.markNotificationRead(W, "WORKER", 7), { sessionChanged: true }); assert.equal(puts(fx).length, 1);
});
test("전송 후 시간 초과·호출자 중단은 미확정, 전송 전 중단은 PUT 없음", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); const p = api.markNotificationRead(W, "WORKER", 7); await flush(20);
  clock.fire(T); await fail(p, { outcomeUnknown: true }); assert.ok(puts(fx)[0].signal.aborted);
  const d2 = deferred(); fx.on("PUT", READ(8), () => d2.promise); const c = new AbortController(); const p2 = api.markNotificationRead(W, "WORKER", 8, c.signal); await flush(20);
  c.abort(); await fail(p2, { outcomeUnknown: true });
  const c3 = new AbortController(); c3.abort(); await fail(api.markNotificationRead(W, "WORKER", 9, c3.signal), { outcomeUnknown: false }); assert.equal(puts(fx).length, 2);
});
test("PUT 401·세션 변경 403은 세션 오류(미확정 아님)", async () => {
  fx.on("PUT", READ(7), json(401, {})); await fail(api.markNotificationRead(W, "WORKER", 7), { sessionChanged: true, outcomeUnknown: false });
  fx.on("PUT", READ(7), json(403, { code: "NOTIFICATION_SESSION_CHANGED" })); await fail(api.markNotificationRead(W, "WORKER", 7), { sessionChanged: true, outcomeUnknown: false });
});

test("READ 필터는 읽은 알림만 허용하고 커서를 전달한다", async () => {
  fx.on("GET", LIST("READ", 2, "read_1"), ok(page([note(8, {readAt:FIRST_READ_AT})], "read_2")));
  const result = await list({status:"READ",limit:2,cursor:"read_1"});
  assert.equal(result.items[0].readAt,FIRST_READ_AT);
  assert.equal(result.nextCursor,"read_2");
  fx.on("GET",LIST("READ"),ok(page([note(9)])));
  await fail(list({status:"READ"}));
});
