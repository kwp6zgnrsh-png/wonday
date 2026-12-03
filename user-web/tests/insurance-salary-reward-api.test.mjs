import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, deferred, empty, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { ELIGIBLE, OTHER_BANK, NO_ACCOUNT, UNAVAILABLE, REWARD_KEY } from "./insurance-salary-reward-fixtures.mjs";

const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceSalaryRewardApi.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); }); afterEach(() => timers.restore());
const route = "/api/insurance/rewards/salary-account/checks";
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));

test("보험 CSRF → 대상 확인 POST에 UUID만 전달하고 계좌번호·회원 ID·혜택을 보내지 않음", async () => {
  csrf().on("POST", route, json(200, { ...ELIGIBLE, accountNumber: "never-keep", memberId: 999, discount: 10 }));
  assert.deepEqual(await api.checkSalaryReward(REWARD_KEY.toUpperCase()), ELIGIBLE);
  assert.deepEqual(fx.calls.map(call => call.method), ["GET", "POST"]);
  const call = fx.calls[1]; assert.equal(call.url, route); assert.equal(call.init.body, undefined);
  assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
  assert.deepEqual(call.init.headers, { Accept: "application/json", [CSRF.headerName]: CSRF.token, "Idempotency-Key": REWARD_KEY });
  assert.equal(timers.timers.size, 0);
});

test("우리은행·타 은행·미등록·조회 실패를 서로 다른 결과로 보존", async () => {
  for (const result of [ELIGIBLE, OTHER_BANK, NO_ACCOUNT, UNAVAILABLE,
    ...["WORKER_NOT_FOUND", "INVALID_PLATFORM_RESPONSE", "SALARY_ACCOUNT_QUERY_NOT_READY"].map(sourceErrorCode => ({ ...UNAVAILABLE, sourceErrorCode }))]) {
    csrf().on("POST", route, json(200, result)); assert.deepEqual(await api.checkSalaryReward(REWARD_KEY), result);
  }
});

test("모순된 은행·등록 상태·판정·실패 사유는 성공으로 표시하지 않음", async () => {
  const cases = [{ ...ELIGIBLE, bankCode: "004" }, { ...ELIGIBLE, registered: false }, { ...ELIGIBLE, reasonCode: "OTHER_BANK" },
    { ...ELIGIBLE, sourceErrorCode: "FARM_SERVICE_UNAVAILABLE" }, { ...OTHER_BANK, bankCode: "020" }, { ...OTHER_BANK, bankCode: 4 },
    { ...NO_ACCOUNT, bankCode: "020" }, { ...UNAVAILABLE, registered: false }, { ...UNAVAILABLE, sourceErrorCode: null },
    { ...UNAVAILABLE, sourceErrorCode: "OTHER_ERROR" }, { ...ELIGIBLE, result: "PAID" }];
  for (const value of cases) {
    csrf().on("POST", route, json(200, value)); await assert.rejects(api.checkSalaryReward(REWARD_KEY), error => error.outcomeUnknown);
  }
});

test("필수 ID·시각·규칙 버전과 JSON 형식을 검사", async () => {
  for (const value of [null, [], {}, { ...ELIGIBLE, id: 0 }, { ...ELIGIBLE, id: "42" }, { ...ELIGIBLE, ruleVersion: "future-rule" },
    { ...ELIGIBLE, checkedAt: "2026-11-30T19:00:00" }, { ...ELIGIBLE, recordedAt: "2026-11-29T19:00:00+09:00" }]) {
    csrf().on("POST", route, json(200, value)); await assert.rejects(api.checkSalaryReward(REWARD_KEY));
  }
});

test("잘못된 UUID는 CSRF·대상 확인 호출 전에 거부", async () => {
  for (const key of ["", "bad", "../1", REWARD_KEY + " "]) await assert.rejects(api.checkSalaryReward(key), error => error.status === 400 && !error.outcomeUnknown);
  assert.equal(fx.calls.length, 0);
});

test("CSRF 실패는 POST를 보내지 않았으므로 미확정 결과로 분류하지 않음", async () => {
  for (const response of [empty(401), empty(403), new Error("offline"), json(200, { ...CSRF, headerName: "Authorization" })]) {
    fx.on("GET", "/api/insurance/auth/csrf", response);
    await assert.rejects(api.checkSalaryReward(REWARD_KEY), error => !error.outcomeUnknown);
  }
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("인증·연결 오류는 고정 코드로 안내하고 서버 오류 원문은 노출하지 않음", async () => {
  for (const [status, code] of [[400, null], [401, null], [403, "WORKER_ACCOUNT_REQUIRED"], [409, "PLATFORM_LINK_REQUIRED"], [409, "PLATFORM_LINK_CHANGED"]]) {
    csrf().on("POST", route, json(status, { code, message: "sensitive-account-number" }));
    await assert.rejects(api.checkSalaryReward(REWARD_KEY), error => {
      assert.equal(error.status, status); assert.equal(error.code, code); assert.equal(error.outcomeUnknown, false);
      assert.ok(!error.message.includes("sensitive")); return true;
    });
  }
});

test("POST 통신 실패·서버 오류·HTML·잘못된 성공 상태는 결과 미확정이며 자동 재전송하지 않음", async () => {
  for (const response of [new Error("offline"), empty(500), empty(204), empty(201), html(200), new Response("{bad", { headers: { "Content-Type": "application/json" } })]) {
    const before = fx.calls.length; csrf().on("POST", route, response);
    await assert.rejects(api.checkSalaryReward(REWARD_KEY), error => error.outcomeUnknown); assert.equal(fx.calls.length - before, 2);
  }
});

test("POST의 15초 제한은 응답 대기와 JSON 본문 읽기까지 유지", async () => {
  for (const response of [deferred().promise, call => stalledBody(call.signal, 200)]) {
    csrf().on("POST", route, response); const rejected = assert.rejects(api.checkSalaryReward(REWARD_KEY), error => error.outcomeUnknown);
    for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve));
    timers.fire(15000); await rejected; assert.equal(timers.timers.size, 0);
  }
});

test("화면 중단 신호를 전달하고 중단을 무시한 늦은 성공 응답도 반환하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  csrf().on("POST", route, reply.promise); const rejected = assert.rejects(api.checkSalaryReward(REWARD_KEY, controller.signal));
  for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve));
  controller.abort(); reply.resolve(json(200, ELIGIBLE)); await rejected;
  assert.equal(fx.calls[1].signal.aborted, true); assert.equal(timers.timers.size, 0);
});
