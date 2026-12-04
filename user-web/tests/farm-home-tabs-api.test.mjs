// farmHomeApi(월별 캘린더·홈 세션 확인) 단위 테스트(검증자 작성, 2026-12-04). 모의 fetch만 사용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CAL_PREFIX, ME, T, calendar, query } from "./farm-home-tabs-support.mjs";
installDom();
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmHomeApi.ts");
let fx, clock, session;
const W = WORKER.id, NONE = { regions: [], cropCodes: [], workGroupIds: [] };
const URL_ = (m, extra = "") => CAL_PREFIX + (extra ? extra + "&" : "") + "month=" + m;
const fail = async (p, check = {}) => { let e; try { await p; } catch (x) { e = x; } assert.ok(e, "실패해야 함"); assert.equal(e.name, "FarmJobApiError"); for (const [k, v] of Object.entries(check)) assert.deepEqual(e[k], v, k); return e; };
beforeEach(() => { fx = installFetch(); clock = installApplyTimers([T, 15000]); session = WORKER; fx.always("GET", ME, () => session ? json(200, session) : json(401, {})); });
afterEach(() => { clock.restore(); assert.deepEqual(fx.unexpected, []); assert.equal(fx.calls.filter(c => c.method !== "GET" || c.url.includes("/csrf")).length, 0, "CSRF·쓰기 없음"); });

test("조건 없음: 세션 → 캘린더 GET(no-store·same-origin) → 세션, 응답 그대로", async () => {
  fx.on("GET", URL_("2026-12"), json(200, calendar("2026-12", { 20: 2, 21: 1 }, 2)));
  const v = await api.getHomeCalendar(W, "2026-12", NONE);
  assert.equal(v.postingCount, 2); assert.equal(v.days.length, 31);
  assert.deepEqual(fx.calls.map(c => c.url === ME ? "me" : "cal"), ["me", "cal", "me"]);
  const init = fx.calls[1].init; assert.equal(init.cache, "no-store"); assert.equal(init.credentials, "same-origin"); assert.equal(init.redirect, "error"); assert.equal(init.method, undefined);
});
test("저장 조건: 정렬·중복 제거·시도 전체가 하위 지역 흡수, 날짜·시간·검색어는 붙이지 않음", async () => {
  const f = { regions: ["41500", "41", "11110"], cropCodes: ["B1", "A1", "A1"], workGroupIds: ["OPEN_FIELD_HARVEST"] };
  let seen; fx.always("GET", URL_("2026-12", "regions=11110&regions=41&cropCodes=A1&cropCodes=B1&workGroupIds=OPEN_FIELD_HARVEST"), c => { seen = c; return json(200, calendar("2026-12")); });
  await api.getHomeCalendar(W, "2026-12", f);
  assert.deepEqual(query(seen), { regions: ["11110", "41"], cropCodes: ["A1", "B1"], workGroupIds: ["OPEN_FIELD_HARVEST"], month: ["2026-12"] });
});
for (const [m, n] of [["2028-02", 29], ["2026-02", 28], ["2026-04", 30], ["2100-02", 28]])
  test("월 길이 " + m + " = " + n + "일 응답만 허용", async () => {
    fx.on("GET", URL_(m), json(200, calendar(m))); assert.equal((await api.getHomeCalendar(W, m, NONE)).days.length, n);
  });
test("잘못된 월은 요청 없이 400", async () => {
  for (const m of ["2026-13", "2026-00", "0000-01", "2026-1", "202612", "2026-12-01", ""]) await fail(api.getHomeCalendar(W, m, NONE), { status: 400 });
  assert.equal(fx.calls.length, 0);
});
const bad = m => [
  ["다른 달", { ...calendar(m), month: "2026-11" }], ["날짜 수 부족", { ...calendar(m), days: calendar(m).days.slice(1) }],
  ["날짜 순서", { ...calendar(m), days: [...calendar(m).days].reverse() }], ["음수 건수", { ...calendar(m), postingCount: -1 }],
  ["날짜 건수가 월 공고 수 초과", calendar(m, { 3: 5 }, 2)], ["소수 건수", calendar(m, { 3: 0.5 }, 1)], ["asOf 없음", { ...calendar(m), asOf: null }],
  ["배열 아님", []], ["문자열 건수", { ...calendar(m), postingCount: "2" }],
];
for (const [l, body] of bad("2026-12")) test("잘못된 응답(" + l + ")은 실패, 0건으로 바꾸지 않음", async () => {
  fx.on("GET", URL_("2026-12"), json(200, body)); await fail(api.getHomeCalendar(W, "2026-12", NONE), { message: "월별 모집 현황 응답을 확인하지 못했어요." });
});
test("서버 400·500은 일반 실패, 401·403은 세션 변경", async () => {
  fx.on("GET", URL_("2026-12"), json(400, { code: "INVALID_SEARCH" })); await fail(api.getHomeCalendar(W, "2026-12", NONE), { status: 400, sessionChanged: false });
  fx.on("GET", URL_("2026-12"), json(500, {})); await fail(api.getHomeCalendar(W, "2026-12", NONE), { status: 500, sessionChanged: false });
  fx.on("GET", URL_("2026-12"), json(401, {})); await fail(api.getHomeCalendar(W, "2026-12", NONE), { sessionChanged: true });
  fx.on("GET", URL_("2026-12"), json(403, {})); await fail(api.getHomeCalendar(W, "2026-12", NONE), { sessionChanged: true });
});
for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: W + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }], ["고용주 계정", EMPLOYER]]) {
  test("요청 전 " + l + " → 세션 변경, 캘린더 GET 없음", async () => { session = who; await fail(api.getHomeCalendar(W, "2026-12", NONE), { sessionChanged: true }); assert.equal(fx.calls.length, 1); });
  test("응답 뒤 " + l + " → 받은 집계 버림, 세션 변경", async () => { fx.on("GET", URL_("2026-12"), () => { session = who; return json(200, calendar("2026-12")); }); await fail(api.getHomeCalendar(W, "2026-12", NONE), { sessionChanged: true }); });
  test("홈 세션 확인(requireHomeWorker): " + l + " → 세션 변경", async () => { session = who; await fail(api.requireHomeWorker(W), { sessionChanged: true }); });
}
test("20초 시간 초과·호출자 중단은 실패(응답 없음을 0건으로 만들지 않음)", async () => {
  const d = deferred(); fx.on("GET", URL_("2026-12"), () => d.promise); const p = api.getHomeCalendar(W, "2026-12", NONE); await flush(20);
  clock.fire(T); await fail(p); assert.ok(fx.calls[1].signal.aborted);
  const d2 = deferred(); fx.on("GET", URL_("2026-12"), () => d2.promise); const c = new AbortController(); const p2 = api.getHomeCalendar(W, "2026-12", NONE, c.signal); await flush(20);
  c.abort(); await fail(p2);
});
test("조건이 4096바이트 계약을 넘으면 요청 없이 실패(던지는 값이 렌더 오류 대상이 아님은 화면 테스트에서 확인)", async () => {
  const cropCodes = Array.from({ length: 100 }, (_, i) => "C" + String(i).padStart(39, "0"));
  let e; try { await api.getHomeCalendar(W, "2026-12", { regions: [], cropCodes, workGroupIds: [] }); } catch (x) { e = x; }
  assert.ok(e); assert.match(e.message, /4,096바이트/); assert.equal(fx.calls.length, 0);
});
test("홈 세션 확인 성공: /me 1회, CSRF 없음", async () => { await api.requireHomeWorker(W); assert.deepEqual(fx.calls.map(c => c.url), [ME]); assert.ok(CSRF); });
