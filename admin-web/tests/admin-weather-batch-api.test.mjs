import assert from "node:assert/strict";
import { after, beforeEach, test } from "node:test";
import { installFetch, json, empty, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
import { batch, BATCH_DATE } from "./weather-batch-fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminWeatherBatchApi.ts");
const ROOT = "/api/insurance/admin/weather/batches"; let fx;
beforeEach(() => { fx = installFetch(); fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" })); });
test("선택 날짜·18시 기준·건수를 검증해 진행률 조회", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, json(200, batch())); assert.deepEqual(await api.getWeatherBatch(BATCH_DATE), batch());
  const call = fx.calls.at(-1); assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store");
});
test("다른 날짜·잘못된 집계·대상 중복·성공률은 거절", () => {
  for (const bad of [{ ...batch(), date: "2025-07-18" }, { ...batch(), total: 45 }, { ...batch(), successRate: 100 }, { ...batch(), state: "SUCCEEDED" },
    { ...batch(BATCH_DATE, 1, 0, true), targets: Array(46).fill(batch(BATCH_DATE, 1, 0, true).targets[0]) }]) assert.throws(() => api.parseWeatherBatch(bad, BATCH_DATE));
});
test("미래·잘못된 날짜는 조회 및 수집 전 차단", async () => {
  for (const date of ["2025-02-30", "9999-12-31", "0001-01-01", ""]) {
    assert.throws(() => api.getWeatherBatch(date)); await assert.rejects(api.startWeatherBatch(date, false, ADMIN.id));
  } assert.equal(fx.calls.length, 0);
});
test("관리자 재확인·CSRF 후 날짜와 실패 재개 여부를 보내고202 수신", async () => {
  fx.on("POST", ROOT, json(202, batch(BATCH_DATE, 2, 0, true)));
  await api.startWeatherBatch(BATCH_DATE, true, ADMIN.id);
  assert.deepEqual(fx.calls.map(c => c.method + " " + c.url), ["GET /api/insurance/auth/me", "GET /api/insurance/auth/csrf", "GET /api/insurance/auth/me", "POST " + ROOT]);
  assert.equal(fx.calls.at(-1).init.headers["X-CSRF-TOKEN"], "csrf"); assert.deepEqual(JSON.parse(fx.calls.at(-1).init.body), { date: BATCH_DATE, retryFailed: true });
});
test("계정 변경·CSRF 오류면POST하지 않음", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, id: ADMIN.id + 1 }));
  await assert.rejects(api.startWeatherBatch(BATCH_DATE, false, ADMIN.id), e => e.status === 403);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "Authorization", token: "bad" }));
  await assert.rejects(api.startWeatherBatch(BATCH_DATE, false, ADMIN.id)); assert.ok(fx.calls.every(c => c.method === "GET"));
});
test("진행률 권한 오류와 기상 설정 오류를 구분", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, empty(401)); await assert.rejects(api.getWeatherBatch(BATCH_DATE), e => e.status === 401);
  fx.on("POST", ROOT, json(503, { code: "WEATHER_SERVICE_NOT_CONFIGURED" }));
  await assert.rejects(api.startWeatherBatch(BATCH_DATE, false, ADMIN.id), e => e.status === 503 && e.message.includes("인증키"));
});
