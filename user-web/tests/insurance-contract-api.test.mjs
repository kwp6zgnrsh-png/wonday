import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, deferred, empty, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { CONTRACT, ENROLLMENT } from "./insurance-contract-fixtures.mjs";

const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceContractApi.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); }); afterEach(() => timers.restore());
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));

test("가입은 CSRF → 계약 POST, 정확한 동의·버전·내외국인 문자열만 보내며 201 계약으로 성공 확인", async () => {
  for (const nationalityType of ["DOMESTIC", "FOREIGN"]) {
    csrf().on("POST", "/api/insurance/contracts", json(201, { ...CONTRACT, secret: "not-returned" }));
    assert.deepEqual(await api.enrollInsuranceContract({ ...ENROLLMENT, memberId: 999, amount: 9900,
      identity: { ...ENROLLMENT.identity, nationalityType, name: " 가상 근로자 ", phone: "010-0000-0000", identityNumber: "900101-1234567" } }), CONTRACT);
    const call = fx.calls.at(-1);
    assert.deepEqual(JSON.parse(call.init.body), { ...ENROLLMENT, identity: { ...ENROLLMENT.identity, nationalityType } });
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.equal(call.init.headers[CSRF.headerName], CSRF.token); assert.equal(call.init.headers["Content-Type"], "application/json");
  }
  assert.equal(fx.calls.length, 4); assert.equal(timers.timers.size, 0);
});

test("본인정보를 생략하면 identity 없이 보내고 서버가 저장된 본인정보로 확인한다", async () => {
  const { identity: _identity, ...withoutIdentity } = ENROLLMENT;
  csrf().on("POST", "/api/insurance/contracts", json(201, CONTRACT));
  assert.deepEqual(await api.enrollInsuranceContract(withoutIdentity), CONTRACT);
  const body = JSON.parse(fx.calls.at(-1).init.body);
  assert.deepEqual(body, withoutIdentity); assert.equal("identity" in body, false);
});

test("약관·농업 동의 누락, 잘못된 버전·본인정보는 요청 전 차단", async () => {
  const cases = [{ ...ENROLLMENT, termsAccepted: false }, { ...ENROLLMENT, platformConsentAccepted: false }, { ...ENROLLMENT, productVersionId: 0 },
    ...[undefined, null, "", " ", "a".repeat(65)].map(consentVersion => ({ ...ENROLLMENT, consentVersion })),
    ...[{ name: " " }, { name: "가상\n근로자" }, { phone: "bad" }, { identityNumber: "123" }, { nationalityType: "OTHER" }]
      .map(change => ({ ...ENROLLMENT, identity: { ...ENROLLMENT.identity, ...change } }))];
  for (const input of cases) await assert.rejects(api.enrollInsuranceContract(input), error => error.status === 400 && !error.outcomeUnknown);
  assert.equal(fx.calls.length, 0);
});

test("CSRF 실패·금지 헤더는 POST를 보내지 않아 재시도 가능한 오류", async () => {
  for (const response of [empty(403), json(200, { ...CSRF, headerName: "Authorization" }), new Error("offline")]) {
    fx.on("GET", "/api/insurance/auth/csrf", response);
    await assert.rejects(api.enrollInsuranceContract(ENROLLMENT), error => !error.outcomeUnknown);
  }
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("계약 목록은 배열·필드·시각을 검증하고 빈 목록·미지원 상태·추가 필드를 안전하게 처리", async () => {
  fx.on("GET", "/api/insurance/contracts", json(200, [])); assert.deepEqual(await api.getInsuranceContracts(), []);
  fx.on("GET", "/api/insurance/contracts", json(200, [{ ...CONTRACT, status: "UNKNOWN", secret: "not-returned" }]));
  assert.deepEqual(await api.getInsuranceContracts(), [{ ...CONTRACT, status: "UNKNOWN" }]);
  for (const value of [null, {}, [CONTRACT, CONTRACT], [{ ...CONTRACT, id: 0 }], [{ ...CONTRACT, id: "1" }],
    [{ ...CONTRACT, acceptedAt: "2026-11-30T00:00:00" }], [{ ...CONTRACT, coverageTo: CONTRACT.coverageFrom }]]) {
    fx.on("GET", "/api/insurance/contracts", json(200, value)); await assert.rejects(api.getInsuranceContracts());
  }
});

test("201이어도 계약 형식·선택 버전·생성 상태가 다르면 결과 미확정으로 분류", async () => {
  for (const value of [null, {}, { ...CONTRACT, productVersionId: 999 }, { ...CONTRACT, status: "EXPIRED" },
    { ...CONTRACT, coverageTo: "bad" }, { ...CONTRACT, termsText: null }]) {
    csrf().on("POST", "/api/insurance/contracts", json(201, value));
    await assert.rejects(api.enrollInsuranceContract(ENROLLMENT), error => error.outcomeUnknown);
  }
});

test("POST 통신 실패·잘못된 성공 상태·서버 오류·HTML은 결과 미확정이며 자동 재전송하지 않음", async () => {
  for (const response of [new Error("offline"), empty(500), empty(408), empty(200), empty(204), html(201)]) {
    const count = fx.calls.length; csrf().on("POST", "/api/insurance/contracts", response);
    await assert.rejects(api.enrollInsuranceContract(ENROLLMENT), error => error.outcomeUnknown);
    assert.equal(fx.calls.length - count, 2);
  }
});

test("알려진 거부는 HTTP·고정 코드로 안내하고 서버의 개인정보 포함 message는 전달하지 않음", async () => {
  for (const [status, code] of [[400, null], [401, null], [403, null], [404, "WORKER_IDENTITY_NOT_MATCHED"], [409, null],
    [409, "CONSENT_VERSION_MISMATCH"], [409, "NATIONALITY_TYPE_MISMATCH"], [503, "FOREIGN_VERIFICATION_NOT_READY"]]) {
    csrf().on("POST", "/api/insurance/contracts", json(status, { code, message: ENROLLMENT.identity.identityNumber }));
    await assert.rejects(api.enrollInsuranceContract(ENROLLMENT), error => {
      assert.equal(error.status, status); assert.equal(error.code, code);
      assert.ok(!error.message.includes(ENROLLMENT.identity.identityNumber)); return true;
    });
  }
});

test("15초 제한은 POST 응답·본문 읽기까지 유지하며 결과 미확정으로 처리", async () => {
  for (const response of [deferred().promise, call => stalledBody(call.signal, 201)]) {
    csrf().on("POST", "/api/insurance/contracts", response);
    const rejected = assert.rejects(api.enrollInsuranceContract(ENROLLMENT), error => error.outcomeUnknown);
    for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve));
    timers.fire(15000); await rejected; assert.equal(timers.timers.size, 0);
  }
});

test("외부 중단은 요청에 전달하고 늦은 성공 응답을 반환하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  csrf().on("POST", "/api/insurance/contracts", reply.promise);
  const rejected = assert.rejects(api.enrollInsuranceContract(ENROLLMENT, controller.signal));
  for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve));
  controller.abort(); reply.resolve(json(201, CONTRACT)); await rejected;
  assert.equal(fx.calls.at(-1).signal.aborted, true); assert.equal(timers.timers.size, 0);
});
