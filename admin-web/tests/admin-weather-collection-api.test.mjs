import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { empty, installFetch, installTimers, json, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB, REQUEST_KEY } from "./weather-fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminWeatherApi.ts");
const TARGET = { stationCode: JOB.stationCode, date: JOB.observationDate };
const ROOT = "/api/insurance/admin/weather/collections", JOB_ROOT = "/api/insurance/admin/weather/collection-jobs";
let fx, timers;
beforeEach(() => {
  fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf-test" }));
});
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });

test("수집 요청은 관리자·CSRF 확인 후 관측소와 날짜만 JSON으로 전송", async () => {
  fx.on("POST", ROOT, json(200, COLLECTION));
  assert.deepEqual(await api.collectWeather({ ...TARGET, extra: "ignored" }, REQUEST_KEY, 1), COLLECTION);
  assert.deepEqual(fx.calls.map(call => call.method), ["GET", "GET", "GET", "POST"]);
  const call = fx.calls.at(-1); assert.deepEqual(JSON.parse(call.init.body), TARGET);
  assert.equal(call.init.headers["Content-Type"], "application/json"); assert.equal(call.init.headers["Idempotency-Key"], REQUEST_KEY);
  assert.equal(call.init.headers["X-CSRF-TOKEN"], "csrf-test"); assert.equal(call.init.credentials, "same-origin");
});

test("잘못된 관측일·미래 날짜·코드·요청 키는 전송 전 차단하고 GMT+9 날짜 경계 적용", async () => {
  assert.equal(api.weatherToday(new Date("2026-11-30T14:59:59Z")), "2026-11-30");
  assert.equal(api.weatherToday(new Date("2026-11-30T15:00:00Z")), "2026-12-01");
  const tomorrow = new Date(new Date(api.weatherToday()).getTime() + 86400000).toISOString().slice(0, 10);
  for (const value of [{ ...TARGET, date: "2026-02-29" }, { ...TARGET, date: tomorrow }, { ...TARGET, stationCode: "../" }, { ...TARGET, date: "" }]) await assert.rejects(api.collectWeather(value, REQUEST_KEY, 1));
  await assert.rejects(api.collectWeather(TARGET, "invalid-key", 1)); assert.equal(fx.calls.length, 0);
});

test("신규 수집도 응답의 관측소·날짜를 검증하고 빈 정상 응답과 잘못된 응답을 구분", async () => {
  for (const saved of [{ ...COLLECTION, stationCode: "OTHER" }, { ...COLLECTION, observationDate: "2026-11-29" }, { ...COLLECTION, state: "EMPTY" }]) {
    fx.on("POST", ROOT, json(200, saved)); await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1));
  }
  const saved = { ...COLLECTION, state: "EMPTY", observationCount: 0 };
  fx.on("POST", ROOT, json(200, saved)); assert.deepEqual(await api.collectWeather(TARGET, REQUEST_KEY, 1), saved);
});

test("관리자 변경이나 잘못된 CSRF는 수집 POST를 실행하지 않음", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, id: 2 })); await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1), error => error.status === 403);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "Authorization", token: "bad" })); await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1));
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("POST 시작 표시는 사전 인증·CSRF·취소를 통과한 후에만 기록", async () => {
  let started = 0; const markStarted = () => { started++; };
  fx.on("GET", "/api/insurance/auth/me", empty(401));
  await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1, undefined, markStarted)); assert.equal(started, 0);
  fx.on("GET", "/api/insurance/auth/csrf", empty(403));
  await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1, undefined, markStarted)); assert.equal(started, 0);
  const abort = new AbortController(); abort.abort();
  await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1, abort.signal, markStarted)); assert.equal(started, 0);
  fx.on("POST", ROOT, new Error("response-lost"));
  await assert.rejects(api.collectWeather(TARGET, REQUEST_KEY, 1, undefined, markStarted)); assert.equal(started, 1);
});

test("수집 실패 영수증은 요청한 관측소·날짜의 작업인지 확인한 뒤 확정", async () => {
  const receipt = new api.WeatherRequestError("failed", 503, "WEATHER_SERVICE_UNAVAILABLE", 301, 701);
  fx.on("GET", JOB_ROOT + "/301", json(200, JOB));
  assert.deepEqual(await api.getCollectionRequestResult(receipt, TARGET), { known: true, jobId: 301, attempt: null });
  fx.on("GET", JOB_ROOT + "/301", json(200, { ...JOB, stationCode: "OTHER" })); await assert.rejects(api.getCollectionRequestResult(receipt, TARGET));
  fx.on("GET", JOB_ROOT + "/301", json(200, { ...JOB, observationDate: "2026-11-29" })); await assert.rejects(api.getCollectionRequestResult(receipt, TARGET));
});

test("수집 실패 저장 장애도 RUNNING은 키를 유지하고 해당 종료 이력만 확정 근거로 사용", async () => {
  const receipt = new api.WeatherRequestError("storage", 503, "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", 301, 701);
  fx.always("GET", JOB_ROOT + "/301", () => json(200, JOB));
  fx.on("GET", JOB_ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, state: "RUNNING", finishedAt: null, errorCode: null }])));
  assert.equal((await api.getCollectionRequestResult(receipt, TARGET)).known, false);
  fx.on("GET", JOB_ROOT + "/301/attempts?limit=20", json(200, page([ATTEMPT])));
  assert.deepEqual(await api.getCollectionRequestResult(receipt, TARGET), { known: true, jobId: 301, attempt: ATTEMPT });
  fx.on("GET", JOB_ROOT + "/301", empty(500)); await assert.rejects(api.getCollectionRequestResult(receipt, TARGET));
});

test("자료 유실·알 수 없는 오류는 미확인으로 유지하고 실행 전 거부만 즉시 해제", async () => {
  assert.equal((await api.getCollectionRequestResult(new Error("network"), TARGET)).known, false);
  const denied = new api.WeatherRequestError("unsupported", 400, "UNSUPPORTED_WEATHER_STATION", null, null);
  assert.equal((await api.getCollectionRequestResult(denied, TARGET)).known, true);
  const running = new api.WeatherRequestError("running", 409, "WEATHER_COLLECTION_IN_PROGRESS", 301, 701);
  fx.on("GET", JOB_ROOT + "/301", json(200, JOB)); assert.equal((await api.getCollectionRequestResult(running, TARGET)).known, false);
});
