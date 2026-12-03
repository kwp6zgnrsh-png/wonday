// farmSelectionApi.ts(고용주 선정 POST) 단위 테스트(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수다(모의하지 않은 경로는 599로 기록하고 실패 처리). 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, deferred, empty, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, ME_URL, REQUEST, SELECT_TIMEOUT, SELECT_URL, flow, headerOf, receiptBody, selectCalls } from "./farm-selection-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { selectFarmApplicant, FarmSelectionError } = await vite.ssrLoadModule("/src/domains/farm/api/farmSelectionApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, me;
const call = (r = REQUEST(), signal, onSent) => selectFarmApplicant(EMPLOYER.id, r, signal, onSent);
async function rejection(promise) { try { await promise; } catch (e) { return e; } assert.fail("거절되어야 함"); }
// 선정 오류의 판단 필드만 비교
const facts = e => ({ outcomeUnknown: e.outcomeUnknown, sessionChanged: e.sessionChanged, requestSent: e.requestSent, status: e.status, code: e.code });

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([SELECT_TIMEOUT, 15000]); me = [];
  // /me는 호출 순서별 응답(me 배열) → 없으면 같은 고용주
  fx.always("GET", ME_URL, () => me.length ? me.shift() : json(200, EMPLOYER));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
});

describe("정상 흐름", () => {
  test("/me → CSRF → /me → POST → /me 순서, POST 경로·옵션·허용 CSRF 헤더, 본문은 termsVersion만", async () => {
    let sentAt = null;
    fx.on("POST", SELECT_URL(), c => { assert.equal(sentAt, 3, "onSent는 POST 직전"); return json(201, receiptBody()); });
    const result = await call(REQUEST(), undefined, () => { sentAt = fx.calls.length; });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    const post = selectCalls(fx)[0];
    assert.equal(post.url, "/api/farm/job-postings/1/schedules/11/applications/101/selection");
    assert.equal(post.init.method, "POST");
    assert.equal(post.init.credentials, "same-origin"); assert.equal(post.init.cache, "no-store"); assert.equal(post.init.redirect, "error");
    assert.equal(headerOf(post, "X-CSRF-TOKEN"), CSRF.token);
    assert.equal(headerOf(post, "Content-Type"), "application/json");
    assert.equal(headerOf(post, "Accept"), "application/json");
    assert.deepEqual(JSON.parse(post.init.body), { termsVersion: 1 }, "workerId·고용주 ID·시각을 보내지 않음");
    assert.ok(!post.url.includes("?"));
    assert.deepEqual(result, { httpStatus: 201, applicationId: 101, workScheduleId: 11, workerId: 501, status: "SELECTED", assignmentId: 7001,
      agreedTermsVersion: 1, confirmedAt: "2026-12-01T09:00:00+09:00", workStatus: "CONFIRMED", completedAt: null, agreedWorkGroupId: "OPEN_FIELD_HARVEST" });
    assert.ok(Object.isFrozen(result));
    assert.deepEqual(clock.delays().filter(d => d === SELECT_TIMEOUT), [], "20초 타이머 정리");
  });
  test("X-XSRF-TOKEN 헤더 이름도 허용", async () => {
    fx.always("GET", CSRF_URL, () => json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await call();
    assert.equal(headerOf(selectCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
  test("허용되지 않은 CSRF 헤더 이름이면 POST하지 않고 전송 전 실패", async () => {
    fx.always("GET", CSRF_URL, () => json(200, { ...CSRF, headerName: "X-Custom-Token" }));
    const e = await rejection(call());
    assert.ok(e instanceof FarmSelectionError);
    assert.deepEqual(selectCalls(fx), []);
    assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false);
  });
  test("termsVersion은 요청 객체의 값 그대로(버전 2)", async () => {
    fx.on("POST", SELECT_URL(), json(201, receiptBody(1, { agreedTermsVersion: 2 })));
    const r = await call(REQUEST(1, { termsVersion: 2 }));
    assert.deepEqual(JSON.parse(selectCalls(fx)[0].init.body), { termsVersion: 2 });
    assert.equal(r.agreedTermsVersion, 2);
  });
});

describe("기존 결과 200·약정 null 호환", () => {
  test("200 기존 결과: 약정 버전·확정 시각·작업군 null 허용, 추정값을 채우지 않음", async () => {
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { agreedTermsVersion: null, confirmedAt: null, agreedWorkGroupId: null })));
    const r = await call();
    assert.equal(r.httpStatus, 200);
    assert.equal(r.agreedTermsVersion, null); assert.equal(r.confirmedAt, null); assert.equal(r.agreedWorkGroupId, null);
  });
  test("200 기존 결과: 요청과 다른 약정 버전(이전 버전으로 확정된 건)은 그대로 보여 줌", async () => {
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { agreedTermsVersion: 1 })));
    const r = await call(REQUEST(1, { termsVersion: 3 }));
    assert.equal(r.agreedTermsVersion, 1);
  });
  test("200 기존 결과: 조기 종료(완료 시각 없음)·완료(완료 시각 있음) 구분", async () => {
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { workStatus: "EARLY_ENDED" })));
    assert.equal((await call()).workStatus, "EARLY_ENDED");
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { workStatus: "COMPLETED", completedAt: "2026-12-20T17:00:00+09:00" })));
    const done = await call();
    assert.equal(done.workStatus, "COMPLETED"); assert.equal(done.completedAt, "2026-12-20T17:00:00+09:00");
  });
});

describe("잘못된 성공 응답은 결과 미확정", () => {
  const bad201 = [
    ["지원 ID 불일치", { applicationId: 102 }], ["일정 ID 불일치", { workScheduleId: 12 }], ["근로자 ID 불일치", { workerId: 502 }],
    ["상태 SELECTED 아님", { status: "PENDING" }], ["확정 번호 0", { assignmentId: 0 }], ["확정 번호 문자열", { assignmentId: "7001" }],
    ["201인데 약정 버전이 요청과 다름", { agreedTermsVersion: 2 }], ["201인데 약정 버전 null", { agreedTermsVersion: null }],
    ["201인데 확정 시각 null", { confirmedAt: null }], ["201인데 작업군 null", { agreedWorkGroupId: null }],
    ["201인데 조기 종료", { workStatus: "EARLY_ENDED" }], ["시간대 없는 확정 시각", { confirmedAt: "2026-12-01T09:00:00" }],
    ["존재하지 않는 날짜", { confirmedAt: "2026-02-30T09:00:00Z" }], ["알 수 없는 작업군", { agreedWorkGroupId: "OPEN_FIELD_UNKNOWN" }],
    ["알 수 없는 근무 상태", { workStatus: "CANCELLED" }], ["확정인데 완료 시각 있음", { completedAt: "2026-12-20T17:00:00Z" }],
  ];
  for (const [name, extra] of bad201) {
    test("201 " + name + " → 미확정(전송됨)", async () => {
      fx.on("POST", SELECT_URL(), json(201, receiptBody(1, extra)));
      const e = await rejection(call());
      assert.deepEqual(facts(e), { outcomeUnknown: true, sessionChanged: false, requestSent: true, status: 201, code: null });
      assert.match(e.message, /선정 결과를 확인하지 못했어요/);
    });
  }
  test("200 완료인데 완료 시각 null → 미확정", async () => {
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { workStatus: "COMPLETED", completedAt: null })));
    assert.equal((await rejection(call())).outcomeUnknown, true);
  });
  test("JSON이 아니거나 본문을 읽지 못한 201 → 미확정", async () => {
    fx.on("POST", SELECT_URL(), new Response("<html>", { status: 201, headers: { "Content-Type": "text/html" } }));
    assert.equal((await rejection(call())).outcomeUnknown, true);
    fx.on("POST", SELECT_URL(), new Response("{", { status: 201, headers: { "Content-Type": "application/json" } }));
    assert.equal((await rejection(call())).outcomeUnknown, true);
    fx.on("POST", SELECT_URL(), empty(201));
    assert.equal((await rejection(call())).outcomeUnknown, true);
  });
});

describe("409·확정 거절", () => {
  const codes = [["TERMS_VERSION_CONFLICT", /근무 조건이 변경/], ["CONDITION_RECONFIRMATION_REQUIRED", /최신 조건을 재확인/],
    ["APPLICATION_NOT_PENDING", /지원 대기자만/], ["SELECTION_NOT_ALLOWED", /마감되거나 모집 취소/], ["WORK_ALREADY_STARTED", /근무 시작 전까지만/],
    ["CAPACITY_FULL", /정원이 찼어요/], ["ALREADY_CONFIRMED", /이미 유효한 확정 근무/], ["WORK_ASSIGNMENT_CANCELLED", /취소된 확정 근무는 다시 선정할 수 없어요/]];
  for (const [code, message] of codes) {
    test("409 " + code + " → 확정 거절(미확정 아님), 코드별 안내, 재전송 없음", async () => {
      fx.on("POST", SELECT_URL(), json(409, { code, message: "<b>서버 원문</b>" }));
      const e = await rejection(call());
      assert.deepEqual(facts(e), { outcomeUnknown: false, sessionChanged: false, requestSent: true, status: 409, code });
      assert.match(e.message, message);
      assert.ok(!e.message.includes("서버 원문"), "서버 원문을 그대로 쓰지 않음");
      assert.equal(selectCalls(fx).length, 1);
    });
  }
  test("409 알 수 없는 코드·코드 없음 → 미확정", async () => {
    fx.on("POST", SELECT_URL(), json(409, { code: "SOMETHING_NEW" }));
    assert.equal((await rejection(call())).outcomeUnknown, true);
    fx.on("POST", SELECT_URL(), json(409, {}));
    assert.equal((await rejection(call())).outcomeUnknown, true);
  });
  test("400·404·415 → 확정 거절, 401·403 → 세션 확인(미확정 아님)", async () => {
    for (const status of [400, 404, 415]) {
      fx.on("POST", SELECT_URL(), json(status, {}));
      const e = await rejection(call());
      assert.deepEqual([e.outcomeUnknown, e.sessionChanged, e.status], [false, false, status]);
    }
    for (const status of [401, 403]) {
      fx.on("POST", SELECT_URL(), json(status, {}));
      const e = await rejection(call());
      assert.deepEqual([e.outcomeUnknown, e.sessionChanged, e.status], [false, true, status]);
    }
  });
});

describe("전송 후 실패는 미확정", () => {
  for (const status of [500, 502, 503]) {
    test(status + " → 미확정(전송됨)", async () => {
      fx.on("POST", SELECT_URL(), json(status, {}));
      assert.deepEqual(facts(await rejection(call())), { outcomeUnknown: true, sessionChanged: false, requestSent: true, status, code: null });
    });
  }
  test("POST 통신 실패(TypeError) → 미확정", async () => {
    fx.on("POST", SELECT_URL(), () => new TypeError("network"));
    const e = await rejection(call());
    assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
  });
  test("POST 대기 중 20초 초과 → 중단·미확정", async () => {
    const reply = deferred(); fx.on("POST", SELECT_URL(), reply.promise);
    const p = call();
    await new Promise(r => setImmediate(r)); await new Promise(r => setImmediate(r));
    for (let i = 0; i < 20 && !selectCalls(fx).length; i++) await new Promise(r => setImmediate(r));
    assert.equal(selectCalls(fx).length, 1);
    clock.fire(SELECT_TIMEOUT);
    const e = await rejection(p);
    assert.equal(e.outcomeUnknown, true); assert.equal(selectCalls(fx)[0].signal.aborted, true);
  });
  test("POST 대기 중 호출자 중단 → 미확정, 중단을 무시한 늦은 201도 결과로 쓰지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    const controller = new AbortController();
    const p = call(REQUEST(), controller.signal);
    for (let i = 0; i < 20 && !selectCalls(fx).length; i++) await new Promise(r => setImmediate(r));
    controller.abort();
    late.resolve(json(201, receiptBody()));
    const e = await rejection(p);
    assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
  });
  test("201 뒤 마지막 /me가 다른 고용주·401 → 미확정이면서 세션 변경", async () => {
    for (const reply of [json(200, OTHER), json(401, {})]) {
      me = [json(200, EMPLOYER), json(200, EMPLOYER), reply];
      fx.on("POST", SELECT_URL(), json(201, receiptBody()));
      const e = await rejection(call());
      assert.deepEqual([e.outcomeUnknown, e.sessionChanged, e.requestSent], [true, true, true]);
    }
  });
  test("마지막 /me 500 → 미확정(전송됨)", async () => {
    me = [json(200, EMPLOYER), json(200, EMPLOYER), json(500, {})];
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    const e = await rejection(call());
    assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true);
  });
});

describe("전송 전 실패는 POST 없음", () => {
  test("첫 /me 401·다른 고용주·근로자 → 세션 변경, POST 없음, 미전송", async () => {
    for (const reply of [json(401, {}), json(200, OTHER), json(200, { ...EMPLOYER, role: "WORKER" })]) {
      me = [reply];
      const e = await rejection(call());
      assert.deepEqual([e.outcomeUnknown, e.sessionChanged, e.requestSent], [false, true, false]);
    }
    assert.deepEqual(selectCalls(fx), []);
  });
  test("CSRF 실패·두 번째 /me 변경 → POST 없음, 미전송", async () => {
    fx.on("GET", CSRF_URL, json(500, {}));
    let e = await rejection(call());
    assert.deepEqual([e.outcomeUnknown, e.requestSent], [false, false]);
    me = [json(200, EMPLOYER), json(200, OTHER)];
    e = await rejection(call());
    assert.deepEqual([e.outcomeUnknown, e.sessionChanged, e.requestSent], [false, true, false]);
    assert.deepEqual(selectCalls(fx), []);
  });
  test("이미 중단된 신호·전처리 중 중단 → POST 없음, 미전송", async () => {
    const aborted = new AbortController(); aborted.abort();
    let e = await rejection(call(REQUEST(), aborted.signal));
    assert.equal(e.requestSent, false);
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    const controller = new AbortController();
    const p = call(REQUEST(), controller.signal);
    for (let i = 0; i < 20 && !fx.calls.some(c => c.url === CSRF_URL); i++) await new Promise(r => setImmediate(r));
    controller.abort();
    e = await rejection(p);
    assert.deepEqual([e.requestSent, e.outcomeUnknown], [false, false]);
    assert.deepEqual(selectCalls(fx), []);
  });
  test("잘못된 요청 값(0·음수·소수·문자열)은 네트워크 없이 거절", async () => {
    for (const bad of [{ applicationId: 0 }, { scheduleId: -1 }, { termsVersion: 1.5 }, { workerId: "501" }, { postingId: null }]) {
      const e = await rejection(call(REQUEST(1, bad)));
      assert.equal(e.status, 400);
    }
    const e = await rejection(selectFarmApplicant(0, REQUEST()));
    assert.equal(e.status, 400);
    assert.deepEqual(fx.calls, []);
  });
});


describe("R-1 회귀: 선정 POST의 명확한 인증 거절", () => {
  for(const status of [401,403]) {
    test("POST "+status+"는 본문·후속 세션 조회와 구분해 확정 거절로 표시", async()=>{
      let reads=0;const denied=json(status,{});
      denied.json=()=>{reads++;return Promise.reject(new Error("본문 수신 실패"));};
      fx.on("POST",SELECT_URL(),denied);
      const error=await rejection(call());
      assert.deepEqual([error.status,error.postRejected,error.requestSent,error.outcomeUnknown,error.sessionChanged],[status,true,true,false,true]);
      assert.equal(reads,0,"인증 거절은 본문 수신에 의존하지 않음");
      assert.deepEqual(flow(fx),["me","csrf","me","POST"]);
    });
  }
  test("성공 POST 뒤 마지막 /me 401은 POST 거절로 오인하지 않음",async()=>{
    me=[json(200,EMPLOYER),json(200,EMPLOYER),json(401,{})];
    fx.on("POST",SELECT_URL(),json(201,receiptBody()));
    const error=await rejection(call());
    assert.equal(error.postRejected,false);assert.equal(error.outcomeUnknown,true);
  });
});
