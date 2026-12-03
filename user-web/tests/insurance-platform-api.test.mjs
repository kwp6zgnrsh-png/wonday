import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, deferred, empty, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { INPUT, LINKED, UNLINKED } from "./insurance-platform-fixtures.mjs";

const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insurancePlatformLinkApi.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => timers.restore());
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));

test("연동 GET은 보험 세션·no-store를 사용하고 서버 동의 상태만 반환", async () => {
  for (const value of [UNLINKED, LINKED, { ...LINKED, requiredConsentVersion: "v2", consentRequired: true }]) {
    fx.on("GET", "/api/insurance/platform/link", json(200, { ...value, workerId: 12, identityNumber: INPUT.identity.identityNumber }));
    const expected = { ...value };
    if (expected.consentDocument?.version !== expected.requiredConsentVersion) delete expected.consentDocument;
    assert.deepEqual(await api.getPlatformLink(), expected);
  }
  for (const { init } of fx.calls) {
    assert.equal(init.method, "GET"); assert.equal(init.credentials, "same-origin");
    assert.equal(init.cache, "no-store"); assert.equal(init.redirect, "error");
    assert.deepEqual(init.headers, { Accept: "application/json" }); assert.equal(init.body, undefined);
  }
});

test("동의·본인 확인은 CSRF → 보험 POST, 내·외국인 번호는 문자열로 보내고 회원·근로자 ID를 보내지 않음", async () => {
  for (const nationalityType of ["DOMESTIC", "FOREIGN"]) {
    csrf().on("POST", "/api/insurance/platform/link", json(200, LINKED));
    const input = { ...INPUT, memberId: 999, workerId: 123, identity: { ...INPUT.identity, nationalityType, name: " 가상 근로자 ",
      phone: "010-0000-0000", identityNumber: "900101-1234567", residentRegistrationNumber: "should-not-send" } };
    assert.deepEqual(await api.registerPlatformLink(input), LINKED);
    const call = fx.calls.at(-1);
    assert.equal(call.init.headers[CSRF.headerName], CSRF.token);
    assert.equal(call.init.headers["Content-Type"], "application/json");
    assert.deepEqual(JSON.parse(call.init.body), { ...INPUT, identity: { ...INPUT.identity, nationalityType } });
  }
  assert.deepEqual(fx.calls.map(call => `${call.method} ${call.url}`), [
    "GET /api/insurance/auth/csrf", "POST /api/insurance/platform/link", "GET /api/insurance/auth/csrf", "POST /api/insurance/platform/link",
  ]);
});

test("동의 누락·버전·식별정보 형식 오류는 CSRF 요청 전 차단", async () => {
  const cases = [{ ...INPUT, platformConsentAccepted: false }, { ...INPUT, consentVersion: "" }, { ...INPUT, consentVersion: "v".repeat(65) },
    ...[{ name: " " }, { name: "가상\n근로자" }, { phone: "010-abcd-0000" }, { identityNumber: "123" }, { nationalityType: "OTHER" }]
      .map(change => ({ ...INPUT, identity: { ...INPUT.identity, ...change } }))];
  for (const input of cases) await assert.rejects(api.registerPlatformLink(input), error => error.status === 400);
  assert.equal(fx.calls.length, 0);
});

test("잘못된 CSRF·금지 헤더는 식별정보를 POST하지 않음", async () => {
  for (const reply of [empty(500), json(200, { ...CSRF, headerName: "Cookie" }), json(200, { ...CSRF, token: "" })]) {
    fx.on("GET", "/api/insurance/auth/csrf", reply);
    await assert.rejects(api.registerPlatformLink(INPUT), api.PlatformLinkError);
  }
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("연동·동의의 모순 상태·HTML·누락 필드는 정상 연동으로 처리하지 않음", async () => {
  const values = [null, [], {}, { ...UNLINKED, linked: "false" }, { ...UNLINKED, consentRequired: false },
    { ...UNLINKED, consentVersion: "v1" }, { ...LINKED, consentedAt: null }, { ...LINKED, consentedAt: "2026-11-30T09:00:00" },
    { ...LINKED, requiredConsentVersion: "v2" }, { ...LINKED, consentRequired: true }];
  for (const value of values) {
    fx.on("GET", "/api/insurance/platform/link", json(200, value)); await assert.rejects(api.getPlatformLink());
  }
  fx.on("GET", "/api/insurance/platform/link", html(200)); await assert.rejects(api.getPlatformLink());
  for (const value of [UNLINKED, { ...LINKED, requiredConsentVersion: "v2", consentVersion: "v2" }]) {
    csrf().on("POST", "/api/insurance/platform/link", json(200, value)); await assert.rejects(api.registerPlatformLink(INPUT));
  }
});

test("고정 오류 코드로 안전한 메시지를 표시하고 서버의 식별정보 포함 message를 노출하지 않음", async () => {
  for (const [status, code] of [[400, "INVALID_REQUEST"], [404, "WORKER_IDENTITY_NOT_MATCHED"], [409, "CONSENT_VERSION_MISMATCH"],
    [409, "PLATFORM_LINK_CONFLICT"], [409, "NATIONALITY_TYPE_MISMATCH"], [409, "WORKER_IDENTITY_AMBIGUOUS"],
    [502, "INVALID_PLATFORM_RESPONSE"], [503, "FOREIGN_VERIFICATION_NOT_READY"], [503, "FARM_SERVICE_UNAVAILABLE"]]) {
    fx.on("GET", "/api/insurance/platform/link", json(status, { code, message: INPUT.identity.identityNumber }));
    await assert.rejects(api.getPlatformLink(), error => {
      assert.equal(error.code, code); assert.equal(error.status, status);
      assert.ok(!error.message.includes(INPUT.identity.identityNumber)); return true;
    });
  }
});

test("세션·권한 오류는 본문이 없거나 깨져도 HTTP 상태를 유지", async () => {
  for (const status of [401, 403]) {
    for (const reply of [empty(status), new Response("{", { status, headers: { "Content-Type": "application/json" } })]) {
      fx.on("GET", "/api/insurance/platform/link", reply);
      await assert.rejects(api.getPlatformLink(), error => error.status === status);
    }
  }
});

test("응답·본문 읽기 시간 제한과 외부 중단을 적용하고 타이머를 정리", async () => {
  for (const reply of [deferred().promise, call => stalledBody(call.signal)]) {
    fx.on("GET", "/api/insurance/platform/link", reply);
    const rejected = assert.rejects(api.getPlatformLink());
    await new Promise(resolve => setImmediate(resolve)); timers.fire(15000); await rejected;
    assert.equal(timers.timers.size, 0);
  }
  const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/platform/link", reply.promise);
  const controller = new AbortController(); const rejected = assert.rejects(api.getPlatformLink(controller.signal));
  controller.abort(); reply.resolve(json(200, LINKED)); await rejected;
  assert.equal(fx.calls.at(-1).signal.aborted, true); assert.equal(timers.timers.size, 0);
});
