import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB, REQUEST_KEY, STATION } from "./weather-fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminWeatherApi.ts");
let fx, timers;
const filters = { state: "", stationCode: "", date: "", limit: 20 };
const ROOT = "/api/insurance/admin/weather/collection-jobs";
beforeEach(() => {
  fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf-test" }));
});
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });
test("수집 작업·상세·시도 이력·관측소를 GET으로 조회", async () => {
  fx.on("GET", ROOT + "?limit=20&beforeId=302&state=FAILED&stationCode=477802A001&date=2026-11-30", json(200, page([JOB])));
  assert.deepEqual(await api.getWeatherJobs({ ...filters, state: "FAILED", stationCode: STATION.stationCode, date: JOB.observationDate }, 302), page([JOB]));
  fx.on("GET", ROOT + "/301", json(200, JOB)); assert.deepEqual(await api.getWeatherJob(301), JOB);
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([ATTEMPT]))); assert.deepEqual(await api.getWeatherAttempts(301), page([ATTEMPT]));
  fx.on("GET", "/api/insurance/weather/stations", json(200, [STATION])); assert.deepEqual(await api.getWeatherStations(), [STATION]);
  assert.ok(fx.calls.every(call => call.method === "GET" && call.init.credentials === "same-origin" && call.init.cache === "no-store"));
});
test("잘못된 필터·ID·커서는 요청 전에 거부", async () => {
  for (const bad of [{ state: "OTHER" }, { date: "2026-02-29" }, { stationCode: "../x" }, { limit: 101 }]) await assert.rejects(api.getWeatherJobs({ ...filters, ...bad }));
  await assert.rejects(api.getWeatherJob(0)); await assert.rejects(api.getWeatherAttempts(301, 0)); assert.equal(fx.calls.length, 0);
});
test("자동 수집 여부를 보존하고 잘못된 시스템 표식은 거부", async () => {
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, systemRequest: true }])));
  assert.equal((await api.getWeatherAttempts(301)).items[0].systemRequest, true);
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, systemRequest: "true" }])));
  await assert.rejects(api.getWeatherAttempts(301));
});
test("목록의 역순·커서·요청 작업 ID·상태 조합을 검증", async () => {
  for (const value of [page([JOB, JOB]), { items: [JOB], hasMore: true, nextBeforeId: 999 }]) {
    fx.on("GET", ROOT + "?limit=20", json(200, value)); await assert.rejects(api.getWeatherJobs(filters));
  }
  for (const value of [{ ...JOB, id: 302 }, { ...JOB, state: "RUNNING", leaseExpiresAt: null }, { ...JOB, retryable: false }]) {
    fx.on("GET", ROOT + "/301", json(200, value)); await assert.rejects(api.getWeatherJob(301));
  }
});
test("실행 중과 실행 기한 만료의 서버 retryable 상태를 보존", async () => {
  for (const retryable of [false, true]) {
    const running = { ...JOB, state: "RUNNING", leaseExpiresAt: "2026-12-01T09:15:00+09:00", lastErrorCode: null, retryable };
    fx.on("GET", ROOT + "/301", json(200, running)); assert.deepEqual(await api.getWeatherJob(301), running);
  }
});
test("원본 ID·관측소·관측일을 검사하고 XML pages를 화면 결과에 남기지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/weather/collections/501", json(200, { collection: COLLECTION, pages: ["private-provider-xml"] }));
  assert.deepEqual(await api.getWeatherCollection(501, JOB), COLLECTION);
  for (const collection of [{ ...COLLECTION, id: 502 }, { ...COLLECTION, observationDate: "2026-11-29" }, { ...COLLECTION, stationCode: "OTHER" }, { ...COLLECTION, state: "EMPTY" }]) {
    fx.on("GET", "/api/insurance/admin/weather/collections/501", json(200, { collection })); await assert.rejects(api.getWeatherCollection(501, JOB));
  }
});
test("원본 0건은 수집 실패가 아닌 빈 응답으로 구분", async () => {
  const value = { ...COLLECTION, state: "EMPTY", observationCount: 0 };
  fx.on("POST", ROOT + "/301/retry", json(200, value)); assert.deepEqual(await api.retryWeatherJob(JOB, REQUEST_KEY, 1), value);
});
test("관측소 중복·잘못된 좌표를 거부하고 미확보 좌표는 null 유지", async () => {
  for (const value of [[STATION, STATION], [{ ...STATION, latitude: 100 }]]) {
    fx.on("GET", "/api/insurance/weather/stations", json(200, value)); await assert.rejects(api.getWeatherStations());
  }
  const missing = { ...STATION, coordinatesAvailable: false, latitude: null, longitude: null, metadataSyncedAt: null };
  fx.on("GET", "/api/insurance/weather/stations", json(200, [missing])); assert.deepEqual(await api.getWeatherStations(), [missing]);
});
test("재시도는 현재 관리자·CSRF·같은 요청 키를 사용한 명시적 POST", async () => {
  fx.on("POST", ROOT + "/301/retry", json(200, COLLECTION)); await api.retryWeatherJob(JOB, REQUEST_KEY, 1);
  assert.deepEqual(fx.calls.map(call => call.method + " " + call.url), ["GET /api/insurance/auth/me", "GET /api/insurance/auth/csrf", "GET /api/insurance/auth/me", "POST " + ROOT + "/301/retry"]);
  const call = fx.calls.at(-1); assert.equal(call.init.headers["X-CSRF-TOKEN"], "csrf-test"); assert.equal(call.init.headers["Idempotency-Key"], REQUEST_KEY); assert.equal(call.init.body, undefined);
});
test("CSRF 조회 전후 관리자 계정 변경과 잘못된 CSRF 응답에서는 POST하지 않음", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, id: 2 })); await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => error.status === 403);
  fx.on("GET", "/api/insurance/auth/me", json(200, ADMIN)).on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, id: 2 }));
  await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => error.status === 403);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "Authorization", token: "private" })); await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1));
  assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("재시도 키 오류와 중간 취소는 POST 전에 차단", async () => {
  await assert.rejects(api.retryWeatherJob(JOB, "bad-key", 1)); assert.equal(fx.calls.length, 0);
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/csrf", reply.promise); const controller = new AbortController();
  const rejected = assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1, controller.signal)); await flush(); controller.abort(); await rejected;
  assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("실패 영수증의 허용된 코드·ID만 사용하고 동일 요청 결과 확인 가능 여부 구분", async () => {
  const cases = [
    [503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 301, attemptId: 701 }, true],
    [503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 701 }, false],
    [409, { code: "WEATHER_COLLECTION_IN_PROGRESS", jobId: 301, attemptId: 701 }, false],
    [409, { code: "WEATHER_COLLECTION_IN_PROGRESS", jobId: 301 }, true],
    [409, { code: "WEATHER_COLLECTION_NOT_RETRYABLE", jobId: 301 }, true],
    [503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 999, attemptId: 701 }, false],
    [500, { code: "UNKNOWN_ERROR", jobId: 301, attemptId: 701 }, false],
  ];
  for (const [status, body, known] of cases) {
    fx.on("POST", ROOT + "/301/retry", json(status, { ...body, message: "private-provider-url" }));
    await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => !error.message.includes("private-provider-url") && api.retryResultIsKnown(error, 301) === known);
  }
});

test("저장 실패는 같은 작업의 해당 시도 종료 이력을 확인해야 확정", async () => {
  const receipt = new api.WeatherRequestError("storage", 503, "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", 301, 701);
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, state: "RUNNING", finishedAt: null, errorCode: null }])));
  assert.equal(await api.getStoredRetryResult(receipt, 301), null);
  // 새 시도가 끝났어도 이전 요청의 해당 시도 ID가 끝나지 않았으면 키를 해제하지 않는다.
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, id: 702 }, { ...ATTEMPT, state: "RUNNING", finishedAt: null, errorCode: null }])));
  assert.equal(await api.getStoredRetryResult(receipt, 301), null);
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, id: 702 }], true)));
  fx.on("GET", ROOT + "/301/attempts?limit=20&beforeId=702", json(200, page([ATTEMPT])));
  assert.deepEqual(await api.getStoredRetryResult(receipt, 301), ATTEMPT);
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, id: 702 }])));
  assert.equal(await api.getStoredRetryResult(receipt, 301), null);
  fx.on("GET", ROOT + "/301/attempts?limit=20", empty(500));
  await assert.rejects(api.getStoredRetryResult(receipt, 301));
  const calls = fx.calls.length;
  assert.equal(await api.getStoredRetryResult(receipt, 999), null);
  assert.equal(fx.calls.length, calls);
});
test("재시도 응답이 끊기면 오류를 확정 실패로 분류하지 않음", async () => {
  fx.on("POST", ROOT + "/301/retry", new Error("private-network"));
  await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => error.status === null && !api.retryResultIsKnown(error, 301) && !error.message.includes("private-network"));
  fx.on("POST", ROOT + "/301/retry", call => stalledJson(200, call.signal));
  const failed = assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => !api.retryResultIsKnown(error, 301)); await flush(); timers.fire(); await failed;
});
for (const status of [401, 403]) test(`${status} 재시도 오류 본문을 기다리지 않고 권한 오류 전달`, async () => {
  fx.on("POST", ROOT + "/301/retry", call => stalledJson(status, call.signal)); await assert.rejects(api.retryWeatherJob(JOB, REQUEST_KEY, 1), error => error.status === status);
});
test("읽기 요청의 본문 제한·화면 이동 취소와 안전한 오류 문구 유지", async () => {
  fx.on("GET", ROOT + "/301", call => stalledJson(200, call.signal)); const timedOut = assert.rejects(api.getWeatherJob(301), error => error.status === null); await flush(); timers.fire(); await timedOut;
  fx.on("GET", ROOT + "/301", json(404, { code: "WEATHER_COLLECTION_JOB_NOT_FOUND", message: "private" })); await assert.rejects(api.getWeatherJob(301), error => error.code === "WEATHER_COLLECTION_JOB_NOT_FOUND" && !error.message.includes("private"));
  const controller = new AbortController(); controller.abort(); await assert.rejects(api.getWeatherJob(301, controller.signal));
});
