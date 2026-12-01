import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
import { CLAIM } from "./fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminDashboardApi.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });
test("대시보드는 기간을 GET으로 전달하고 실제 전체 집계와 최근 접수를 구분", async () => {
  for (const days of [7, 14]) {
    const expected = dashboardFixture(days); fx.on("GET", "/api/insurance/admin/dashboard?days=" + days, json(200, expected));
    assert.deepEqual(await api.getAdminDashboard(days), expected);
  }
  assert.ok(fx.calls.every(call => call.method === "GET" && call.init.credentials === "same-origin" && call.init.cache === "no-store" && call.init.body === undefined));
});
test("지원하지 않는 기간은 네트워크 호출 전에 거부", async () => {
  for (const days of [0, -1, 30, NaN, 7.1]) await assert.rejects(api.getAdminDashboard(days), error => error.code === "INVALID_DASHBOARD_QUERY");
  assert.equal(fx.calls.length, 0);
});
test("집계 합계·중복 상태·안전하지 않은 숫자·최근 접수 순서를 검증", async () => {
  const valid = dashboardFixture();
  for (const bad of [{ ...valid, customerCount: -1 }, { ...valid, customerCount: 9007199254740992 },
    { ...valid, contracts: { total: 8, byStatus: valid.contracts.byStatus } }, { ...valid, claims: { total: 2, byStatus: [{ status: "REVIEWING", count: 1 }, { status: "REVIEWING", count: 1 }] } },
    { ...valid, recentClaims: [] }, { ...valid, claims: { total: 2, byStatus: [{ status: "REVIEWING", count: 2 }] }, recentClaims: [CLAIM, CLAIM] }]) {
    fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, bad)); await assert.rejects(api.getAdminDashboard(7));
  }
});
test("GMT+9 날짜 경계·기간·일자 누락·일별 합계를 검증", async () => {
  const valid = dashboardFixture();
  for (const bad of [{ ...valid, timezone: "UTC" }, { ...valid, days: 14 }, { ...valid, toDate: "2026-12-02" }, { ...valid, fromDate: "2026-11-24" },
    { ...valid, dailyClaims: valid.dailyClaims.slice(1) }, { ...valid, dailyClaims: valid.dailyClaims.map(row => ({ ...row, count: 1 })) },
    { ...valid, dailyClaims: valid.dailyClaims.map((row, i) => i === 0 ? { ...row, date: "2026-11-24" } : row) }]) {
    fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, bad)); await assert.rejects(api.getAdminDashboard(7));
  }
});
test("응답의 추가 개인정보는 결과에 보존하지 않음", async () => {
  const expected = dashboardFixture();
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, { ...expected, identityNumber: "private", recentClaims: [{ ...CLAIM, phone: "01012345678" }] }));
  assert.deepEqual(await api.getAdminDashboard(7), expected);
});
test("401·403은 끝나지 않는 JSON보다 먼저 전달하고 서버 원문은 고정 메시지로 교체", async () => {
  for (const status of [401, 403]) {
    fx.on("GET", "/api/insurance/admin/dashboard?days=7", call => stalledJson(status, call.signal)); await assert.rejects(api.getAdminDashboard(7), error => error.status === status);
  }
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(400, { code: "INVALID_DASHBOARD_QUERY", message: "private" }));
  await assert.rejects(api.getAdminDashboard(7), error => error.code === "INVALID_DASHBOARD_QUERY" && !error.message.includes("private"));
});
test("화면 이동 취소 후 늦은 응답과 본문 읽기 시간 초과 처리", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise);
  const rejected = assert.rejects(api.getAdminDashboard(7, controller.signal), error => error.name === "AbortError"); controller.abort(); reply.resolve(json(200, dashboardFixture())); await rejected;
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", call => stalledJson(200, call.signal));
  const timedOut = assert.rejects(api.getAdminDashboard(7), error => error.status === null); await flush(); timers.fire(); await timedOut;
});
