import assert from "node:assert/strict";
import { after, beforeEach, test } from "node:test";
import { installFetch, json, empty, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
import { cancellationResult, partialResult, CANCELLATION_DATE as DATE } from "./cancellation-batch-fixtures.mjs";
const vite = await viteServer(); after(() => vite.close()); const api = await vite.ssrLoadModule("/src/api/adminCancellationBatchApi.ts");
const ROOT = "/api/insurance/admin/claims/intake-batches"; let fx;
beforeEach(() => { fx = installFetch(); fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" })); });
test("관리자·CSRF 확인 후 선택한 근무일을POST하고200 결과 수신", async () => {
  let started = 0; fx.on("POST", ROOT, json(200, cancellationResult()));
  assert.deepEqual(await api.runCancellationBatch(DATE, ADMIN.id, undefined, () => started++), cancellationResult());
  assert.equal(started, 1); assert.deepEqual(fx.calls.map(c => c.method + " " + c.url), ["GET /api/insurance/auth/me", "GET /api/insurance/auth/csrf", "GET /api/insurance/auth/me", "POST " + ROOT]);
  assert.deepEqual(JSON.parse(fx.calls.at(-1).init.body), { date: DATE }); assert.equal(fx.calls.at(-1).init.headers["X-CSRF-TOKEN"], "csrf");
  assert.equal(fx.calls.at(-1).init.credentials, "same-origin"); assert.equal(fx.calls.at(-1).init.cache, "no-store");
});
test("기준일18시 경계를 한국시간으로 판단하고 미래·잘못된 날짜를 전송 전 차단", async () => {
  assert.equal(api.canRunCancellationBatch("2026-12-05", Date.parse("2026-12-05T08:59:59Z")), false);
  assert.equal(api.canRunCancellationBatch("2026-12-05", Date.parse("2026-12-05T09:00:00Z")), true);
  for (const date of ["9999-12-31", "2025-02-30", ""]) await assert.rejects(api.runCancellationBatch(date, ADMIN.id));
  assert.equal(fx.calls.length, 0);
});
test("부분 실패·재시도 대기와 추가 접수0건을 보존", () => {
  assert.equal(api.parseCancellationBatch(partialResult(), DATE).state, "PARTIAL");
  assert.equal(api.parseCancellationBatch(cancellationResult(DATE, 0), DATE).outcomes.RECEIVED, 0);
  const failure = { ...cancellationResult(), state: "PARTIAL", collection: { ...cancellationResult().collection, completedLinks: 0, failures: [{ linkId: 1, code: "WORK_COLLECTION_FAILED" }] } };
  assert.equal(api.parseCancellationBatch(failure, DATE).collection.failures.length, 1);
});
test("다른 날짜·기준시각·잘못된 건수·거짓 완료 응답은 거절", () => {
  for (const invalid of [{ ...cancellationResult(), date: "2025-08-13" }, { ...cancellationResult(), asOf: DATE + "T17:00:00+09:00" },
    { ...cancellationResult(), processedEvents: 20 }, { ...partialResult(), state: "COMPLETED" }, { ...partialResult(), hasMoreEvents: false },
    { ...partialResult(), nextRetryAt: null }, { ...cancellationResult(), retryWaitingEvents: 1 },
    { ...cancellationResult(), collection: { ...cancellationResult().collection, remainingLinkIds: [1] } }]) assert.throws(() => api.parseCancellationBatch(invalid, DATE));
});
test("관리자 변경·CSRF 오류는 실제POST 시작 전에 거절", async () => {
  let started = false; fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, id: ADMIN.id + 1 }));
  await assert.rejects(api.runCancellationBatch(DATE, ADMIN.id, undefined, () => started = true), e => e.status === 403);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "Authorization", token: "bad" }));
  await assert.rejects(api.runCancellationBatch(DATE, ADMIN.id, undefined, () => started = true));
  assert.equal(started, false); assert.ok(fx.calls.every(c => c.method === "GET"));
});
test("120초 응답 기한 초과와 사전 취소를 처리하고 추가POST하지 않음", async () => {
  const originalSet = globalThis.setTimeout, originalClear = globalThis.clearTimeout; const pending = new Map(); let next = 0;
  globalThis.setTimeout = (fn, ms, ...args) => { if (ms !== 120000) return originalSet(fn, ms, ...args); const id = "intake-" + ++next; pending.set(id, fn); return id; };
  globalThis.clearTimeout = id => { if (!pending.delete(id)) originalClear(id); };
  try {
    fx.on("POST", ROOT, call => new Promise((resolve, reject) => call.signal.addEventListener("abort", () => reject(new DOMException("Aborted", "AbortError")))));
    const result = api.runCancellationBatch(DATE, ADMIN.id); const rejected = assert.rejects(result);
    for (let i = 0; i < 10 && pending.size === 0; i++) await new Promise(resolve => setImmediate(resolve));
    assert.equal(pending.size, 1); [...pending.values()][0](); await rejected; assert.equal(pending.size, 0);
  } finally { globalThis.setTimeout = originalSet; globalThis.clearTimeout = originalClear; }
  const abort = new AbortController(); abort.abort(); await assert.rejects(api.runCancellationBatch(DATE, ADMIN.id, abort.signal));
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
});
test("권한 오류와 서버의18시 거절은 고정 안내로 전달", async () => {
  fx.on("POST", ROOT, empty(401)); await assert.rejects(api.runCancellationBatch(DATE, ADMIN.id), e => e.status === 401);
  fx.on("POST", ROOT, json(400, { code: "BATCH_CUTOFF_NOT_REACHED" })); await assert.rejects(api.runCancellationBatch(DATE, ADMIN.id), e => e.message.includes("18시"));
});
