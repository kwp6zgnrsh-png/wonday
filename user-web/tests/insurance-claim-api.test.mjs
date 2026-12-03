import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { CLAIM, CLAIMS, CLAIM_DETAIL } from "./insurance-claim-fixtures.mjs";

const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceClaimApi.ts");
const view = await vite.ssrLoadModule("/src/domains/insurance/model/insuranceClaimPresentation.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); }); afterEach(() => timers.restore());

test("보상 목록·상세는 보험 세션 GET만 사용하고 회원 ID·서버 토큰을 보내지 않음", async () => {
  fx.on("GET", "/api/insurance/claims", json(200, [CLAIM])).on("GET", "/api/insurance/claims/501", json(200, CLAIM_DETAIL));
  assert.deepEqual(await api.getInsuranceClaims(), [CLAIM]); assert.deepEqual(await api.getInsuranceClaim(501), CLAIM_DETAIL);
  for (const call of fx.calls) {
    assert.equal(call.method, "GET"); assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store");
    assert.equal(call.init.redirect, "error"); assert.deepEqual(call.init.headers, { Accept: "application/json" }); assert.equal(call.init.body, undefined);
  }
  assert.equal(timers.timers.size, 0);
});

test("빈 목록은 정상이며 응답의 추가 개인정보 필드는 보관하지 않음", async () => {
  fx.on("GET", "/api/insurance/claims", json(200, [])); assert.deepEqual(await api.getInsuranceClaims(), []);
  fx.on("GET", "/api/insurance/claims", json(200, [{ ...CLAIM, memberId: 999, identityNumber: "do-not-keep" }]));
  assert.deepEqual(await api.getInsuranceClaims(), [CLAIM]);
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, secret: "do-not-keep",
    work: { ...CLAIM_DETAIL.work, workerId: 77, identityNumber: "do-not-keep" }, weatherStation: { ...CLAIM_DETAIL.weatherStation, stationId: 99 } }));
  assert.deepEqual(await api.getInsuranceClaim(501), CLAIM_DETAIL);
});

test("반려 사유는 청구 상세에서 보존한다", async () => {
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, claim: { ...CLAIM, status: "REJECTED" }, rejectionReason: "추가 근무 확인서가 필요합니다." }));
  assert.equal((await api.getInsuranceClaim(501)).rejectionReason, "추가 근무 확인서가 필요합니다.");
});

test("보류는 진행 중 청구로 집계하고 심사 보류로 표시", async () => {
  fx.on("GET", "/api/insurance/claims", json(200, [{ ...CLAIM, status: "ON_HOLD" }]));
  const claims = await api.getInsuranceClaims();
  assert.equal(view.inProgressClaimCount(claims), 1);
  assert.equal(view.claimStatus(claims[0].status), "심사 보류");
  assert.equal(view.unknownClaimCount(claims), 0);
});

test("알 수 없는 상태는 진행 중·종료로 추측하지 않고 별도 확인 대상으로 분리", async () => {
  fx.on("GET", "/api/insurance/claims", json(200, CLAIMS)); const claims = await api.getInsuranceClaims();
  assert.equal(view.inProgressClaimCount(claims), 2); assert.equal(view.unknownClaimCount(claims), 1);
  assert.equal(view.claimGroup("NEW_STATUS"), "상태 확인 필요"); assert.match(view.claimStatus("NEW_STATUS"), /상태 확인 필요/);
});

test("목록 형식·중복 접수 ID·필수 필드·잘못된 시각을 검증", async () => {
  for (const value of [null, {}, [CLAIM, CLAIM], [{ ...CLAIM, id: 0 }], [{ ...CLAIM, contractId: "1" }],
    [{ ...CLAIM, assignmentId: 0 }], [{ ...CLAIM, productName: "" }], [{ ...CLAIM, status: "" }],
    [{ ...CLAIM, openedAt: "2026-11-30T18:00:00" }], [{ ...CLAIM, updatedAt: "2026-11-29T18:00:00+09:00" }]]) {
    fx.on("GET", "/api/insurance/claims", json(200, value)); await assert.rejects(api.getInsuranceClaims());
  }
});

test("상세는 요청 접수·약정 근무·관측소의 ID 연결을 검사", async () => {
  for (const value of [{}, { ...CLAIM_DETAIL, claim: { ...CLAIM, id: 999 } },
    { ...CLAIM_DETAIL, work: { ...CLAIM_DETAIL.work, assignmentId: 999 } },
    { ...CLAIM_DETAIL, weatherStation: { ...CLAIM_DETAIL.weatherStation, claimCaseId: 999 } }]) {
    fx.on("GET", "/api/insurance/claims/501", json(200, value)); await assert.rejects(api.getInsuranceClaim(501));
  }
});

test("관측소 미선정과 과거 작업군 null은 정상이며 잘못된 약정·관측소는 오류", async () => {
  const legacy = { ...CLAIM_DETAIL, work: { ...CLAIM_DETAIL.work, agreedWorkGroupId: null }, weatherStation: null };
  fx.on("GET", "/api/insurance/claims/501", json(200, legacy)); assert.deepEqual(await api.getInsuranceClaim(501), legacy);
  const cases = [
    ...[{ agreedWorkDate: "2026-02-30" }, { agreedStartAt: "bad" }, { agreedEndAt: CLAIM_DETAIL.work.agreedStartAt },
      { agreedDailyWage: "120000" }, { agreedWorkGroupId: {} }].map(change => ({ ...CLAIM_DETAIL, work: { ...CLAIM_DETAIL.work, ...change } })),
    ...[{ distanceMeters: -1 }, { selectedAt: "bad" }, { stationCode: "" }].map(change => ({ ...CLAIM_DETAIL, weatherStation: { ...CLAIM_DETAIL.weatherStation, ...change } })),
    { ...CLAIM_DETAIL, weatherStation: undefined },
  ];
  for (const value of cases) { fx.on("GET", "/api/insurance/claims/501", json(200, value)); await assert.rejects(api.getInsuranceClaim(501)); }
});

test("잘못된 접수 번호는 네트워크 호출 전에 거부", async () => {
  for (const value of [0, -1, NaN, Infinity, Number.MAX_SAFE_INTEGER + 1, "501", "../1"]) {
    await assert.rejects(api.getInsuranceClaim(value), error => error.status === 400);
  }
  assert.equal(fx.calls.length, 0);
});

test("인증·권한·없는 접수·서버 오류는 고정 안내를 사용하고 서버 오류 원문을 노출하지 않음", async () => {
  for (const status of [401, 403, 404, 500]) {
    fx.on("GET", "/api/insurance/claims/501", json(status, { message: "sensitive-stored-payload" }));
    await assert.rejects(api.getInsuranceClaim(501), error => { assert.equal(error.status, status); assert.ok(!error.message.includes("sensitive")); return true; });
  }
});

test("통신 실패·HTML·깨진 JSON·잘못된 성공 상태는 빈 목록으로 처리하지 않음", async () => {
  for (const response of [new Error("offline"), html(200), new Response("{bad", { headers: { "Content-Type": "application/json" } }), empty(204)]) {
    fx.on("GET", "/api/insurance/claims", response); await assert.rejects(api.getInsuranceClaims());
  }
});

test("15초 제한은 응답 대기와 JSON 본문 읽기까지 적용하고 타이머를 정리", async () => {
  for (const response of [deferred().promise, call => stalledBody(call.signal, 200)]) {
    fx.on("GET", "/api/insurance/claims", response);
    const rejected = assert.rejects(api.getInsuranceClaims());
    for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve));
    timers.fire(15000); await rejected; assert.equal(timers.timers.size, 0);
  }
});

test("화면 종료 신호는 전달하고 중단을 무시한 늦은 응답도 반환하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  fx.on("GET", "/api/insurance/claims/501", reply.promise);
  const rejected = assert.rejects(api.getInsuranceClaim(501, controller.signal)); controller.abort(); reply.resolve(json(200, CLAIM_DETAIL));
  await rejected; assert.equal(fx.calls[0].signal.aborted, true); assert.equal(timers.timers.size, 0);
});
