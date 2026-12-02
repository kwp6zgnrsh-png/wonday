// farmConditionConfirmationApi.ts(근로자 조건 재확인 POST) 단위 테스트(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수다. 모의하지 않은 요청은 599로 응답하고 실패로 본다. 실제 서버·Security 체인·CSRF 검증은 확인하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CONFIRM_TIMEOUT, CONFIRM_URL, CSRF_URL, ME_URL, REQUEST, confirmCalls, flow, headerOf, initialBody, reconfirmBody } from "./farm-condition-confirmation-support.mjs";

installDom();
const vite = await viteServer();
after(() => vite.close());
const { confirmFarmConditions, FarmConfirmationError } = await vite.ssrLoadModule("/src/domains/farm/api/farmConditionConfirmationApi.ts");

const OTHER = { ...WORKER, id: 1002, name: "다른 가상 근로자" };
let fx, clock;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CONFIRM_TIMEOUT, 15000]);
  fx.always("GET", ME_URL, () => json(200, WORKER));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => { clock.restore(); assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음"); });
const confirm = (r = REQUEST(), signal, onSent) => confirmFarmConditions(WORKER.id, r, signal, onSent);
async function failure(promise) {
  try { await promise; } catch (e) { assert.ok(e instanceof FarmConfirmationError, "FarmConfirmationError: " + e); return e; }
  assert.fail("실패해야 함");
}

describe("요청 계약", () => {
  test("/me → CSRF → /me → POST → /me 순서, POST 옵션·헤더·본문 termsVersion만", async () => {
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    let sentAt = null;
    await confirm(REQUEST(), undefined, () => { sentAt = fx.calls.length; });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    assert.equal(sentAt, 3, "onSent는 POST 직전에 한 번");
    const [call] = confirmCalls(fx);
    assert.equal(call.url, CONFIRM_URL(1));
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal, "AbortSignal 전달");
    assert.equal(headerOf(call, "X-CSRF-TOKEN"), CSRF.token);
    assert.equal(headerOf(call, "Content-Type"), "application/json");
    assert.deepEqual(JSON.parse(call.init.body), { termsVersion: 2 }, "회원 ID·회차·조건 원문·시각은 본문에 없음");
  });
  test("X-XSRF-TOKEN 헤더 이름도 허용", async () => {
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await confirm();
    assert.equal(headerOf(confirmCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
  test("허용 목록 밖 CSRF 헤더 이름 → POST 없이 거절, 전송 안 됨", async () => {
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-Other-Token" }));
    const e = await failure(confirm());
    assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false);
    assert.deepEqual(confirmCalls(fx), []);
  });
  for (const [name, body] of [["토큰 빈 값", { ...CSRF, token: "" }], ["헤더 이름 없음", { parameterName: "_csrf", token: "t" }]]) {
    test("CSRF 응답 이상(" + name + ") → POST 없음", async () => {
      fx.on("GET", CSRF_URL, json(200, body));
      const e = await failure(confirm());
      assert.equal(e.requestSent, false);
      assert.deepEqual(confirmCalls(fx), []);
    });
  }
  for (const [name, r] of [["지원 ID 0", REQUEST(0)], ["회차 0", REQUEST(1, { applicationRound: 0 })], ["버전 0", REQUEST(1, { termsVersion: 0 })],
    ["버전 소수", REQUEST(1, { termsVersion: 1.5 })], ["버전 int 초과", REQUEST(1, { termsVersion: 2147483648 })]]) {
    test("요청 값 이상(" + name + ") → 네트워크 요청 없이 400", async () => {
      const e = await failure(confirm(r));
      assert.equal(e.status, 400); assert.deepEqual(fx.calls, []);
    });
  }
  test("회원 ID가 양의 정수가 아니면 요청 없음", async () => {
    const e = await failure(confirmFarmConditions(0, REQUEST()));
    assert.equal(e.status, 400); assert.deepEqual(fx.calls, []);
  });
});

describe("세션·회원 차단", () => {
  for (const [name, setup] of [
    ["비로그인(/me 401)", () => fx.on("GET", ME_URL, json(401, {}))],
    ["다른 근로자", () => fx.on("GET", ME_URL, json(200, OTHER))],
    ["고용주", () => fx.on("GET", ME_URL, json(200, { ...EMPLOYER, id: WORKER.id }))],
    ["CSRF 뒤 두 번째 /me가 다른 근로자", () => { fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, OTHER)); }],
  ]) {
    test("전송 전 " + name + " → POST 없음, 세션 변경·미전송", async () => {
      setup();
      const e = await failure(confirm());
      assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false);
      assert.deepEqual(confirmCalls(fx), []);
    });
  }
  test("/me 500(세션 아닌 실패) → POST 없음, 세션 변경 아님·미전송", async () => {
    fx.on("GET", ME_URL, json(500, {}));
    const e = await failure(confirm());
    assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); assert.equal(e.sessionChanged, false);
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("POST 200 뒤 마지막 /me가 401 → 성공으로 표시하지 않고 미확정·세션 변경·전송됨", async () => {
    fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(401, {}));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    const e = await failure(confirm());
    assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, true);
  });
  test("POST 401·403 → 세션 변경, 전송됨, 미확정 아님(서버 거절)", async () => {
    for (const status of [401, 403]) {
      fx.on("POST", CONFIRM_URL(), json(status, {}));
      const e = await failure(confirm());
      assert.equal(e.status, status); assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, true); assert.equal(e.outcomeUnknown, false);
    }
  });
});

describe("성공 응답 검증", () => {
  test("RECONFIRMATION 200 → 기록 ID·요청 버전·확인 시각을 응답 그대로 반환(동결)", async () => {
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    const r = await confirm();
    assert.deepEqual(JSON.parse(JSON.stringify(r)), { applicationId: 1, applicationRound: 1, status: "PENDING", conditionConfirmation: {
      source: "RECONFIRMATION", confirmedTermsVersion: 2, latestTermsConfirmed: true, acknowledgementId: 55, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00+09:00" } });
    assert.ok(Object.isFrozen(r) && Object.isFrozen(r.conditionConfirmation));
  });
  test("INITIAL_APPLICATION 200 → 새 기록·시각 없음(null 3필드)", async () => {
    fx.on("POST", CONFIRM_URL(), json(200, initialBody()));
    const r = await confirm();
    assert.equal(r.conditionConfirmation.source, "INITIAL_APPLICATION");
    assert.equal(r.conditionConfirmation.acknowledgementId, null); assert.equal(r.conditionConfirmation.acknowledgedAt, null);
  });
  test("같은 버전 재확인 결과는 서버가 돌려준 최초 기록 ID·시각을 그대로 유지", async () => {
    const first = reconfirmBody(1, {}, { acknowledgementId: 41, acknowledgedAt: "2026-11-30T08:00:00Z" });
    fx.on("POST", CONFIRM_URL(), json(200, first)); fx.on("POST", CONFIRM_URL(), json(200, first));
    const a = await confirm(), b = await confirm();
    assert.equal(a.conditionConfirmation.acknowledgementId, 41); assert.equal(b.conditionConfirmation.acknowledgementId, 41);
    assert.equal(b.conditionConfirmation.acknowledgedAt, "2026-11-30T08:00:00Z");
  });
  test("응답의 불필요한 필드는 결과에 남기지 않음", async () => {
    fx.on("POST", CONFIRM_URL(), json(200, { ...reconfirmBody(), memberId: 1001, phone: "010-0000-0000" }));
    const r = await confirm();
    assert.deepEqual(Object.keys(r).sort(), ["applicationId", "applicationRound", "conditionConfirmation", "status"]);
  });
  const bad = [
    ["지원 ID 불일치", reconfirmBody(2)],
    ["회차 불일치", reconfirmBody(1, { applicationRound: 2 })],
    ["상태 SELECTED", reconfirmBody(1, { status: "SELECTED" })],
    ["conditionConfirmation 없음", { applicationId: 1, applicationRound: 1, status: "PENDING" }],
    ["확인 버전 불일치", reconfirmBody(1, {}, { confirmedTermsVersion: 1 })],
    ["latestTermsConfirmed false", reconfirmBody(1, {}, { latestTermsConfirmed: false })],
    ["알 수 없는 source", reconfirmBody(1, {}, { source: "APPLICATION" })],
    ["RECONFIRMATION 기록 ID 없음", reconfirmBody(1, {}, { acknowledgementId: null })],
    ["RECONFIRMATION 기록 ID 0", reconfirmBody(1, {}, { acknowledgementId: 0 })],
    ["RECONFIRMATION 기록 버전 불일치", reconfirmBody(1, {}, { acknowledgedTermsVersion: 1 })],
    ["RECONFIRMATION 시각 오프셋 없음", reconfirmBody(1, {}, { acknowledgedAt: "2026-12-01T10:00:00" })],
    ["RECONFIRMATION 시각 없는 날짜", reconfirmBody(1, {}, { acknowledgedAt: "2026-02-30T10:00:00Z" })],
    ["RECONFIRMATION 시각 null", reconfirmBody(1, {}, { acknowledgedAt: null })],
    ["INITIAL_APPLICATION에 기록 ID", initialBody(1, {}, { acknowledgementId: 3 })],
    ["INITIAL_APPLICATION에 시각", initialBody(1, {}, { acknowledgedAt: "2026-12-01T10:00:00Z" })],
    ["INITIAL_APPLICATION에 기록 버전", initialBody(1, {}, { acknowledgedTermsVersion: 2 })],
    ["배열 본문", [reconfirmBody()]],
  ];
  for (const [name, body] of bad) {
    test("잘못된 성공 응답(" + name + ") → 완료 아님, 미확정·전송됨", async () => {
      fx.on("POST", CONFIRM_URL(), json(200, body));
      const e = await failure(confirm());
      assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
    });
  }
  test("200인데 JSON이 아닌 본문 → 미확정", async () => {
    fx.on("POST", CONFIRM_URL(), new Response("ok", { status: 200, headers: { "Content-Type": "text/plain" } }));
    const e = await failure(confirm());
    assert.equal(e.outcomeUnknown, true);
  });
  test("201 등 200이 아닌 2xx는 성공으로 보지 않음(미확정)", async () => {
    fx.on("POST", CONFIRM_URL(), json(201, reconfirmBody()));
    const e = await failure(confirm());
    assert.equal(e.outcomeUnknown, true);
  });
});

describe("409·거절", () => {
  for (const code of ["TERMS_VERSION_CONFLICT", "APPLICATION_NOT_PENDING", "SELECTION_NOT_ALLOWED", "WORK_ALREADY_STARTED", "WORK_TERMS_UNAVAILABLE"]) {
    test("409 " + code + " → 안내 문구·코드, 미확정 아님, 자동 재전송 없음", async () => {
      fx.on("POST", CONFIRM_URL(), json(409, { code, message: "서버 원문 SERVER-RAW" }));
      const e = await failure(confirm());
      assert.equal(e.status, 409); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true);
      assert.ok(!e.message.includes("SERVER-RAW"), "서버 원문 비노출");
      assert.equal(confirmCalls(fx).length, 1);
    });
  }
  test("알 수 없는 409 코드 → 미확정(결과 불명)", async () => {
    fx.on("POST", CONFIRM_URL(), json(409, { code: "SOMETHING_NEW" }));
    const e = await failure(confirm());
    assert.equal(e.outcomeUnknown, true);
  });
  for (const status of [400, 404, 415]) {
    test(status + " → 확정 거절, 미확정 아님", async () => {
      fx.on("POST", CONFIRM_URL(), json(status, {}));
      const e = await failure(confirm());
      assert.equal(e.status, status); assert.equal(e.outcomeUnknown, false);
    });
  }
});

describe("전송 후 실패는 미확정", () => {
  for (const [name, reply] of [["500", json(500, {})], ["503", json(503, {})], ["통신 실패", () => new TypeError("network lost")]]) {
    test(name + " → 미확정·전송됨", async () => {
      fx.on("POST", CONFIRM_URL(), reply);
      const e = await failure(confirm());
      assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
    });
  }
  test("20초 제한 → POST 중단, 미확정", async () => {
    const gate = deferred();
    fx.on("POST", CONFIRM_URL(), () => gate.promise);
    const p = failure(confirm());
    for (let i = 0; i < 20 && confirmCalls(fx).length === 0; i++) await new Promise(r => setImmediate(r));
    assert.ok(clock.delays().includes(CONFIRM_TIMEOUT));
    clock.fire(CONFIRM_TIMEOUT);
    const e = await p;
    assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
  });
  test("호출자 중단(전송 전) → POST 없음, 미전송", async () => {
    const gate = deferred(); fx.on("GET", CSRF_URL, () => gate.promise);
    const controller = new AbortController(); let sent = false;
    const p = failure(confirm(REQUEST(), controller.signal, () => { sent = true; }));
    await new Promise(r => setImmediate(r)); await new Promise(r => setImmediate(r));
    controller.abort();
    const e = await p;
    assert.equal(e.requestSent, false); assert.equal(sent, false);
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("호출자 중단(전송 후) → 미확정·전송됨, 중단을 무시한 늦은 200도 성공으로 바꾸지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise);
    const controller = new AbortController();
    const p = failure(confirm(REQUEST(), controller.signal));
    for (let i = 0; i < 20 && confirmCalls(fx).length === 0; i++) await new Promise(r => setImmediate(r));
    controller.abort();
    late.resolve(json(200, reconfirmBody()));
    const e = await p;
    assert.equal(e.requestSent, true); assert.equal(e.outcomeUnknown, true);
  });
  test("이미 중단된 신호 → 요청 없음", async () => {
    const controller = new AbortController(); controller.abort();
    const e = await failure(confirm(REQUEST(), controller.signal));
    assert.equal(e.requestSent, false); assert.deepEqual(confirmCalls(fx), []);
  });
  test("성공·실패 뒤 20초 타이머 정리", async () => {
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await confirm();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await failure(confirm());
    assert.ok(!clock.delays().includes(CONFIRM_TIMEOUT));
  });
});

describe("POST 인증 거절과 성공 뒤 세션 실패 구분", () => {
  for (const status of [401, 403]) {
    test("POST " + status + " 헤더는 본문·후속 세션 조회 없이 명확한 거절", async () => {
      let reads = 0;
      fx.on("POST", CONFIRM_URL(), { status, headers: new Headers({ "Content-Type": "application/json" }), json: async () => { reads++; throw Error("본문 오류"); } });
      const e = await failure(confirm());
      assert.equal(e.postRejected, true);
      assert.equal(e.requestSent, true);
      assert.equal(e.outcomeUnknown, false);
      assert.equal(e.sessionChanged, true);
      assert.equal(e.status, status);
      assert.equal(reads, 0);
      assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST"]);
    });
  }
  test("200 뒤 마지막 세션 실패는 POST 거절이 아니라 결과 미확정", async () => {
    fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(401, {}));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    const e = await failure(confirm());
    assert.equal(e.postRejected, false);
    assert.equal(e.outcomeUnknown, true);
    assert.equal(e.sessionChanged, true);
  });
});

// POST 401/403 재검증 보완(검증자 추가, 2026-12-01): 본문 지연·비JSON 본문과 다른 실패 유형의 구분.
describe("POST 인증 거절 재검증 보완(검증자)", () => {
  for (const status of [401, 403]) {
    test("POST " + status + " 본문 읽기가 끝나지 않아도 즉시 명확한 거절, 후속 /me 없음, 20초 타이머 정리", async () => {
      let reads = 0;
      fx.on("POST", CONFIRM_URL(), () => ({ status, ok: false, headers: new Headers({ "Content-Type": "application/json" }), json: () => { reads++; return new Promise(() => {}); } }));
      const e = await failure(confirm());
      assert.equal(e.postRejected, true); assert.equal(e.requestSent, true); assert.equal(e.outcomeUnknown, false);
      assert.equal(reads, 0, "본문을 기다리지 않음");
      assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST"]);
      assert.ok(!clock.delays().includes(CONFIRM_TIMEOUT));
    });
    test("POST " + status + " 비JSON 본문도 명확한 거절", async () => {
      fx.on("POST", CONFIRM_URL(), new Response("<html>denied</html>", { status, headers: { "Content-Type": "text/html" } }));
      const e = await failure(confirm());
      assert.equal(e.postRejected, true); assert.equal(e.outcomeUnknown, false);
    });
  }
  for (const [name, setup] of [
    ["500", () => fx.on("POST", CONFIRM_URL(), json(500, {}))],
    ["통신 실패", () => fx.on("POST", CONFIRM_URL(), () => new TypeError("lost"))],
    ["409", () => fx.on("POST", CONFIRM_URL(), json(409, { code: "TERMS_VERSION_CONFLICT" }))],
    ["404", () => fx.on("POST", CONFIRM_URL(), json(404, {}))],
    ["전송 전 /me 401", () => fx.on("GET", ME_URL, json(401, {}))],
    ["전송 전 CSRF 403", () => fx.on("GET", CSRF_URL, json(403, {}))],
    ["200 뒤 마지막 /me 403", () => { fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(403, {})); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); }],
    ["200 뒤 마지막 /me 다른 회원", () => { fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(200, OTHER)); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); }],
  ]) {
    test(name + "는 postRejected가 아님", async () => {
      setup();
      const e = await failure(confirm());
      assert.equal(e.postRejected, false);
    });
  }
});

describe("PR #85 WORK_STATE_CONFLICT", () => {
  test("최초 POST의 서버 충돌은 결과 미확정이 아닌 최신 상태 조회 대상", async () => {
    fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" }));
    const e = await failure(confirm());
    assert.equal(e.status, 409); assert.equal(e.code, "WORK_STATE_CONFLICT");
    assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true);
    assert.match(e.message, /최신 상세/); assert.equal(confirmCalls(fx).length, 1);
  });
});
