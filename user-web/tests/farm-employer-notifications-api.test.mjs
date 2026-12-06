// farmNotificationApi 고용주 경로 단위 테스트(검증자 작성, 2026-12-04). 모의 fetch만 사용한다. 실제 서버·CSRF 필터·세션은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, LIST, ME, READ, SUMMARY, T, FIRST_READ_AT, flow, note, ok, page, puts, readOk } from "./farm-employer-notifications-support.mjs";
installDom();
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmNotificationApi.ts");
let fx, clock, session;
const E = EMPLOYER.id;
const list = (o = {}) => api.getNotifications(E, "EMPLOYER", o.status ?? "ALL", o.limit ?? 20, o.cursor ?? null, o.signal);
const fail = async (p, check = {}) => { let e; try { await p; } catch (x) { e = x; } assert.ok(e, "실패해야 함"); assert.equal(e.name, "FarmNotificationError"); for (const [k, v] of Object.entries(check)) assert.deepEqual(e[k], v, k); return e; };
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([T, 15000]); session = EMPLOYER;
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => { clock.restore(); assert.deepEqual(fx.unexpected, []); });

test("목록: 요청 전후 세션 확인, no-store·same-origin·redirect error, 최신순 응답 그대로 반환", async () => {
  fx.on("GET", LIST(), ok(page([note(3), note(2)])));
  const v = await list();
  assert.deepEqual(v.items.map(n => n.notificationId), [3, 2]); assert.equal(v.hasMore, false); assert.equal(v.nextCursor, null);
  assert.deepEqual(flow(fx), ["me", "GET ?status=ALL&limit=20", "me"]);
  const init = fx.calls[1].init; assert.equal(init.method, "GET"); assert.equal(init.cache, "no-store"); assert.equal(init.credentials, "same-origin"); assert.equal(init.redirect, "error");
});
test("UNREAD·서버 커서 전달, 다음 커서·hasMore 반환, 빈 결과", async () => {
  fx.on("GET", LIST("UNREAD", 2, "abc_1"), ok(page([note(5), note(4)], "next_2")));
  const v = await list({ status: "UNREAD", limit: 2, cursor: "abc_1" }); assert.equal(v.nextCursor, "next_2"); assert.equal(v.hasMore, true);
  fx.on("GET", LIST(), ok(page([]))); assert.deepEqual((await list()).items, []);
});
test("건수: 읽지 않은 수 반환, 잘못된 건수는 실패(0으로 바꾸지 않음)", async () => {
  fx.on("GET", SUMMARY, ok({ unreadCount: 4 })); assert.equal(await api.getNotificationSummary(E, "EMPLOYER"), 4);
  for (const bad of [{ unreadCount: -1 }, { unreadCount: "3" }, { unreadCount: 1.5 }, {}, null]) { fx.on("GET", SUMMARY, ok(bad)); await fail(api.getNotificationSummary(E, "EMPLOYER")); }
  fx.on("GET", SUMMARY, json(500, {})); await fail(api.getNotificationSummary(E, "EMPLOYER"), { status: 500, sessionChanged: false });
});
const badPages = [
  ["객체 아님", []], ["items 없음", { nextCursor: null, hasMore: false }], ["limit 초과", page([note(3), note(2), note(1)])],
  ["hasMore와 커서 불일치", { items: [note(3)], nextCursor: null, hasMore: true }], ["커서 형식", page([note(3)], "a b")],
  ["근로자 사건 종류", page([note(3, { kind: "SELECTED" })])], ["모르는 종류", page([note(3, { kind: "X" })])],
  ["중복 ID", page([note(3), note(3)])], ["오름차순", page([note(2), note(3)])], ["ID 0", page([note(0)])],
  ["지원 ID 없음", page([note(3, { applicationId: null })])], ["근무일 형식", page([note(3, { workDate: "2026-02-30" })])],
  ["시각 형식", page([note(3, { occurredAt: "2026-12-04 01:00" })])], ["hasMore인데 빈 목록", { items: [], nextCursor: "n1", hasMore: true }],
];
for (const [l, body] of badPages) test("잘못된 응답(" + l + ")은 실패, 빈 목록으로 바꾸지 않음", async () => { fx.on("GET", LIST("ALL", 2), ok(body)); await fail(list({ limit: 2 }), { message: "알림 응답을 확인하지 못했어요. 다시 조회해 주세요." }); });
test("UNREAD 응답에 읽은 항목이 있으면 실패, 같은 커서를 다음 커서로 주면 실패", async () => {
  fx.on("GET", LIST("UNREAD"), ok(page([note(3, { readAt: FIRST_READ_AT })]))); await fail(list({ status: "UNREAD" }));
  fx.on("GET", LIST("ALL", 20, "c1"), ok(page([note(3)], "c1"))); await fail(list({ cursor: "c1" }));
});
test("조회 조건 오류는 요청 없이 실패(status·limit·커서 형식)", async () => {
  for (const o of [{ status: "INVALID" }, { limit: 0 }, { limit: 101 }, { limit: 1.5 }, { cursor: "a/b" }, { cursor: "" }]) await fail(list(o), { status: 400 });
  assert.equal(fx.calls.length, 0);
});
for (const [l, who] of [["로그아웃", null], ["다른 회원", { ...EMPLOYER, id: E + 1 }], ["근로자 역할", { ...EMPLOYER, role: "WORKER" }]]) {
  test("요청 전 " + l + " → 세션 변경 오류, 알림 GET 없음", async () => { session = who; await fail(list(), { sessionChanged: true }); assert.deepEqual(flow(fx), ["me"]); });
  test("응답 뒤 " + l + " → 받은 목록 버리고 세션 변경 오류", async () => { fx.on("GET", LIST(), () => { session = who; return ok(page([note(3)])); }); await fail(list(), { sessionChanged: true }); });
}
test("서버 401·403은 세션 변경, 500·응답 유실은 일반 실패", async () => {
  fx.on("GET", LIST(), json(401, {})); await fail(list(), { sessionChanged: true, status: 401 });
  fx.on("GET", LIST(), json(403, { code: "NOTIFICATION_SESSION_CHANGED" })); await fail(list(), { sessionChanged: true, status: 403 });
  fx.on("GET", LIST(), json(500, {})); await fail(list(), { sessionChanged: false, status: 500, outcomeUnknown: false });
  fx.on("GET", LIST(), () => new TypeError("network")); await fail(list(), { sessionChanged: false, outcomeUnknown: false });
});
test("INVALID_CURSOR는 처음부터 다시 조회 안내와 코드 보존", async () => {
  fx.on("GET", LIST("ALL", 20, "old1"), json(400, { code: "INVALID_CURSOR" })); await fail(list({ cursor: "old1" }), { code: "INVALID_CURSOR", message: "처음부터 알림을 다시 조회해 주세요." });
});
test("잘못된 회원 ID·역할은 요청 없이 세션 오류", async () => {
  await fail(api.getNotifications(0, "EMPLOYER", "ALL", 20, null), { sessionChanged: true });
  await fail(api.getNotifications(E, "ADMIN", "ALL", 20, null), { sessionChanged: true });
  assert.equal(fx.calls.length, 0);
});

// ── 읽음 PUT ──
test("읽음: 세션 → CSRF → 세션 → PUT(CSRF 헤더) → 세션, 전송 표시 콜백 1회", async () => {
  fx.on("PUT", READ(7), ok(readOk(7, FIRST_READ_AT))); let sent = 0;
  const v = await api.markNotificationRead(E, "EMPLOYER", 7, undefined, () => sent++);
  assert.deepEqual(v, { notificationId: 7, readAt: FIRST_READ_AT }); assert.equal(sent, 1);
  assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT /7/read", "me"]);
  const put = puts(fx)[0]; assert.equal(put.init.headers[CSRF.headerName], CSRF.token); assert.equal(put.init.cache, "no-store");
});
test("같은 알림 재요청은 서버가 준 최초 readAt을 그대로 반환(덮어쓰지 않음)", async () => {
  fx.on("PUT", READ(7), ok(readOk(7, FIRST_READ_AT))).on("PUT", READ(7), ok(readOk(7, FIRST_READ_AT)));
  const a = await api.markNotificationRead(E, "EMPLOYER", 7), b = await api.markNotificationRead(E, "EMPLOYER", 7); assert.deepEqual(a, b);
});
for (const [l, setup] of [
  ["CSRF 실패", () => fx.always("GET", CSRF_URL, () => json(500, {}))],
  ["CSRF 형식 오류", () => fx.always("GET", CSRF_URL, () => json(200, { headerName: "X-CSRF-TOKEN", token: "" }))],
  ["전 세션 로그아웃", () => { session = null; }],
  ["CSRF 뒤 다른 회원", () => fx.always("GET", CSRF_URL, () => { session = { ...EMPLOYER, id: E + 1 }; return json(200, CSRF); })],
  ["CSRF 뒤 역할 변경", () => fx.always("GET", CSRF_URL, () => { session = { ...EMPLOYER, role: "WORKER" }; return json(200, CSRF); })],
]) test("전처리 실패(" + l + ")는 PUT 없음, 미확정 아님", async () => {
  setup(); let sent = 0; const e = await fail(api.markNotificationRead(E, "EMPLOYER", 7, undefined, () => sent++), { outcomeUnknown: false });
  assert.equal(puts(fx).length, 0); assert.equal(sent, 0); assert.ok(e);
});
for (const [l, reply, unknown] of [["500", () => json(500, {}), true], ["502", () => json(502, {}), true], ["응답 유실", () => new TypeError("x"), true], ["깨진 성공", () => ok({}), true], ["다른 ID 성공", () => ok(readOk(8)), true], ["404", () => json(404, { code: "NOTIFICATION_NOT_FOUND" }), false], ["400", () => json(400, {}), false]])
  test("전송 후 " + l + " → 미확정 " + unknown, async () => { fx.on("PUT", READ(7), reply); await fail(api.markNotificationRead(E, "EMPLOYER", 7), { outcomeUnknown: unknown }); assert.equal(puts(fx).length, 1); });
test("전송 후 시간 초과(20초)는 중단·미확정", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); const p = api.markNotificationRead(E, "EMPLOYER", 7); await flush(20);
  assert.equal(puts(fx).length, 1); clock.fire(T); const e = await fail(p, { outcomeUnknown: true }); assert.ok(puts(fx)[0].signal.aborted); assert.ok(e);
});
test("전송 후 호출자 중단(이탈)도 미확정, 전송 전 중단은 PUT 없음", async () => {
  const d = deferred(); fx.on("PUT", READ(7), () => d.promise); const c = new AbortController(); const p = api.markNotificationRead(E, "EMPLOYER", 7, c.signal); await flush(20);
  c.abort(); await fail(p, { outcomeUnknown: true }); assert.ok(puts(fx)[0].signal.aborted);
  const c2 = new AbortController(); c2.abort(); await fail(api.markNotificationRead(E, "EMPLOYER", 8, c2.signal), { outcomeUnknown: false }); assert.equal(puts(fx).length, 1);
});
test("PUT 401·세션 변경 403은 세션 오류(서버 거절, 미확정 아님), 일반 403은 미확정", async () => {
  fx.on("PUT", READ(7), json(401, {})); await fail(api.markNotificationRead(E, "EMPLOYER", 7), { sessionChanged: true, outcomeUnknown: false });
  fx.on("PUT", READ(7), json(403, { code: "NOTIFICATION_SESSION_CHANGED" })); await fail(api.markNotificationRead(E, "EMPLOYER", 7), { sessionChanged: true, outcomeUnknown: false });
  fx.on("PUT", READ(7), json(403, {})); await fail(api.markNotificationRead(E, "EMPLOYER", 7), { sessionChanged: false, outcomeUnknown: true });
});
test("잘못된 알림 ID는 요청 없이 실패", async () => {
  for (const id of [0, -1, 1.5, Number.MAX_SAFE_INTEGER + 2]) await fail(api.markNotificationRead(E, "EMPLOYER", id), { status: 400 });
  assert.equal(fx.calls.length, 0);
});
test("고용주 응답에 근로자 대상 항목(근로자 역할 조회 규칙)과 혼동 없음: WORKER 조회는 이름이 있으면 실패", async () => {
  session = WORKER; fx.on("GET", LIST(), ok(page([note(3, { kind: "SELECTED", workerName: "가상 지원자" })])));
  await fail(api.getNotifications(WORKER.id, "WORKER", "ALL", 20, null));
});

test("READ 필터는 읽은 알림만 허용하고 커서를 전달한다", async () => {
  fx.on("GET", LIST("READ", 2, "read_1"), ok(page([note(8, {readAt:FIRST_READ_AT})], "read_2")));
  const result = await list({status:"READ",limit:2,cursor:"read_1"});
  assert.equal(result.items[0].readAt,FIRST_READ_AT);
  assert.equal(result.nextCursor,"read_2");
  fx.on("GET",LIST("READ"),ok(page([note(9)])));
  await fail(list({status:"READ"}));
});
