// farmApplyApi.ts(APP-02 지원 접수) 단위 테스트. fetch·/me·CSRF·타이머는 모두 모의이며 실제 농업 서버로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, empty, flush, html, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { APPLY_TIMEOUT, APPLY_URL, CSRF_URL, SERVER_SECRET_MESSAGE, UUID_V4, bodyOf, csrfOk, headerOf, installApplyTimers, postCalls, receiptBody, receiptFor } from "./farm-apply-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmApplyError, applyFarmJob, createFarmApplyKey } = await vite.ssrLoadModule("/src/domains/farm/api/farmApplyApi.ts");

const KEY = "3f1c2b6a-8d4e-4f7a-9b2c-1a2b3c4d5e6f";
const SCHEDULES = [{ workScheduleId: 101, termsVersion: 1 }, { workScheduleId: 102, termsVersion: 3 }];
const request = (extra = {}) => ({ jobPostingId: 7, requestKey: KEY, schedules: SCHEDULES, ...extra });

let fx, clock;
beforeEach(() => { fx = installFetch(); clock = installApplyTimers(); });
afterEach(() => clock.restore());

async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const me = (member = WORKER) => fx.on("GET", ME_URL, json(200, member));
// 정상 흐름: /me → CSRF → /me → POST → /me
function happy(reply = receiptFor(7)) { me(); csrfOk(fx); me(); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("POST", APPLY_URL(7), reply); }
const order = () => fx.calls.map(c => c.method + " " + c.url);
const FULL_ORDER = ["GET " + ME_URL, "GET " + CSRF_URL, "GET " + ME_URL, "POST " + APPLY_URL(7), "GET " + ME_URL];

describe("요청 형식과 순서", () => {
  test("/me → CSRF → /me → POST → /me, 정확한 URL·POST·same-origin·no-store·redirect=error", async () => {
    happy();
    const result = await applyFarmJob(WORKER.id, request());
    assert.equal(result.status, 201);
    assert.deepEqual(order(), FULL_ORDER);
    const post = postCalls(fx)[0];
    assert.equal(post.url, "/api/farm/job-postings/7/applications");
    assert.deepEqual([post.init.method, post.init.credentials, post.init.cache, post.init.redirect], ["POST", "same-origin", "no-store", "error"]);
  });

  test("헤더: Content-Type JSON, Idempotency-Key, 새로 조회한 CSRF 헤더, Accept", async () => {
    happy();
    await applyFarmJob(WORKER.id, request());
    const post = postCalls(fx)[0];
    assert.equal(headerOf(post, "Content-Type"), "application/json");
    assert.equal(headerOf(post, "Idempotency-Key"), KEY);
    assert.equal(headerOf(post, "X-CSRF-TOKEN"), CSRF.token);
    assert.equal(headerOf(post, "Accept"), "application/json");
    assert.deepEqual(Object.keys(post.init.headers).map(k => k.toLowerCase()).sort(), ["accept", "content-type", "idempotency-key", "x-csrf-token"]);
  });

  test("본문은 일정 ID·조건 버전만(회원 ID·기타 필드 없음), URL에도 회원 ID 없음", async () => {
    happy();
    await applyFarmJob(WORKER.id, request({ schedules: [{ workScheduleId: 101, termsVersion: 1, canApply: true, memberId: WORKER.id, workerId: 5 }] }));
    const post = postCalls(fx)[0];
    assert.deepEqual(bodyOf(post), { schedules: [{ workScheduleId: 101, termsVersion: 1 }] });
    assert.ok(!post.url.includes(String(WORKER.id)));
    assert.ok(!post.init.body.includes(String(WORKER.id)));
  });

  test("선택한 조건 버전을 그대로 전송(POST 직전 교체 없음)", async () => {
    happy();
    await applyFarmJob(WORKER.id, request({ schedules: [{ workScheduleId: 101, termsVersion: 4 }, { workScheduleId: 102, termsVersion: 9 }] }));
    assert.deepEqual(bodyOf(postCalls(fx)[0]).schedules.map(s => s.termsVersion), [4, 9]);
  });

  test("100개 일정은 허용(한 번 POST)", async () => {
    happy();
    const schedules = Array.from({ length: 100 }, (_, i) => ({ workScheduleId: i + 1, termsVersion: 1 }));
    const result = await applyFarmJob(WORKER.id, request({ schedules }));
    assert.equal(postCalls(fx).length, 1);
    assert.equal(bodyOf(postCalls(fx)[0]).schedules.length, 100);
    assert.equal(result.applications.length, 100);
  });

  test("성공 결과는 동결(freeze)되고 서버 값 그대로", async () => {
    happy();
    const result = await applyFarmJob(WORKER.id, request());
    assert.ok(Object.isFrozen(result) && Object.isFrozen(result.applications) && Object.isFrozen(result.applications[0]));
    assert.deepEqual(result.applications.map(a => [a.applicationId, a.workScheduleId, a.applicationRound, a.status, a.appliedTermsVersion]),
      [[9001, 101, 1, "PENDING", 1], [9002, 102, 1, "PENDING", 3]]);
  });

  test("동일 요청 재확인 200 → status 200", async () => {
    happy(receiptFor(7, 200, { round: 2 }));
    const result = await applyFarmJob(WORKER.id, request());
    assert.equal(result.status, 200);
    assert.equal(result.applications[0].applicationRound, 2);
  });
});

describe("입력값 거절(요청 없음)", () => {
  const bad = [
    ["회원 ID 0", 0, request()], ["회원 ID 문자열", "1001", request()],
    ["공고 ID 0", WORKER.id, request({ jobPostingId: 0 })], ["공고 ID 소수", WORKER.id, request({ jobPostingId: 1.5 })],
    ["키 v1 UUID", WORKER.id, request({ requestKey: "3f1c2b6a-8d4e-1f7a-9b2c-1a2b3c4d5e6f" })],
    ["키 빈 문자열", WORKER.id, request({ requestKey: "" })], ["키 variant 오류", WORKER.id, request({ requestKey: "3f1c2b6a-8d4e-4f7a-1b2c-1a2b3c4d5e6f" })],
    ["일정 0개", WORKER.id, request({ schedules: [] })],
    ["일정 101개", WORKER.id, request({ schedules: Array.from({ length: 101 }, (_, i) => ({ workScheduleId: i + 1, termsVersion: 1 })) })],
    ["중복 일정", WORKER.id, request({ schedules: [{ workScheduleId: 101, termsVersion: 1 }, { workScheduleId: 101, termsVersion: 2 }] })],
    ["조건 버전 0", WORKER.id, request({ schedules: [{ workScheduleId: 101, termsVersion: 0 }] })],
    ["조건 버전 문자열", WORKER.id, request({ schedules: [{ workScheduleId: 101, termsVersion: "1" }] })],
    ["일정 ID 소수", WORKER.id, request({ schedules: [{ workScheduleId: 1.5, termsVersion: 1 }] })],
    ["일정 null", WORKER.id, request({ schedules: [null] })],
    ["schedules 배열 아님", WORKER.id, request({ schedules: { workScheduleId: 1 } })],
    ["요청 null", WORKER.id, null],
  ];
  for (const [label, memberId, value] of bad) {
    test(label, async () => {
      const error = await rejects(applyFarmJob(memberId, value));
      assert.ok(error instanceof FarmApplyError);
      assert.equal(error.status, 400);
      assert.equal(error.outcomeUnknown, false);
      assert.equal(fx.calls.length, 0);
    });
  }
});

describe("세션 확인", () => {
  for (const [label, reply, status] of [["비로그인(401)", empty(401), 401], ["다른 근로자", json(200, { ...WORKER, id: 1002 }), 409], ["고용주", json(200, EMPLOYER), 409]]) {
    test(`요청 전 /me ${label} → CSRF·POST 없음, 결과 확정(미확정 아님)`, async () => {
      fx.on("GET", ME_URL, reply);
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.equal(error.status, status);
      assert.equal(error.sessionChanged, true);
      assert.equal(error.outcomeUnknown, false);
      assert.deepEqual(order(), ["GET " + ME_URL]);
    });
  }
  test("CSRF 조회 중 계정 변경(POST 직전 /me가 다른 회원) → POST 없음", async () => {
    me(); csrfOk(fx); me({ ...WORKER, id: 1002 });
    const error = await rejects(applyFarmJob(WORKER.id, request()));
    assert.equal(error.sessionChanged, true);
    assert.equal(error.outcomeUnknown, false);
    assert.equal(postCalls(fx).length, 0);
  });
  for (const [label, reply] of [["다른 회원", json(200, { ...WORKER, id: 1002 })], ["만료(401)", empty(401)], ["고용주", json(200, { ...EMPLOYER, id: WORKER.id })]]) {
    test(`201 응답 후 /me ${label} → 접수 성공으로 반환하지 않음(미확정·세션 오류)`, async () => {
      me(); csrfOk(fx); me(); fx.on("POST", APPLY_URL(7), receiptFor(7)); fx.on("GET", ME_URL, reply);
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.ok(error instanceof FarmApplyError);
      assert.equal(error.sessionChanged, true);
      assert.equal(error.outcomeUnknown, true);
      assert.equal(postCalls(fx).length, 1);
    });
  }
  test("응답 후 /me 네트워크 오류 → 미확정(성공 반환 없음)", async () => {
    me(); csrfOk(fx); me(); fx.on("POST", APPLY_URL(7), receiptFor(7)); fx.on("GET", ME_URL, new TypeError("Failed to fetch"));
    const error = await rejects(applyFarmJob(WORKER.id, request()));
    assert.equal(error.outcomeUnknown, true);
  });
});

describe("CSRF", () => {
  const variants = [
    ["발급 403", json(403, {})], ["발급 500", json(500, {})], ["헤더 이름 없음", json(200, { token: "t" })],
    ["Cookie 헤더(공통 차단)", json(200, { headerName: "Cookie", token: "t" })],
    ["Authorization 헤더(공통 차단)", json(200, { headerName: "Authorization", token: "t" })],
    ["Content-Type 헤더(공통 차단)", json(200, { headerName: "Content-Type", token: "t" })],
    ["공백 포함 이름", json(200, { headerName: "X CSRF", token: "t" })],
    ["X-Custom-Token(공통은 통과, 지원 요청 허용목록 밖)", json(200, { headerName: "X-Custom-Token", token: "t" })],
    ["Idempotency-Key 덮어쓰기 시도", json(200, { headerName: "Idempotency-Key", token: "t" })],
    ["빈 토큰", json(200, { headerName: "X-CSRF-TOKEN", token: "" })],
    ["숫자 토큰", json(200, { headerName: "X-CSRF-TOKEN", token: 5 })],
    ["HTML 응답", html(200)],
    ["깨진 JSON", new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })],
    ["네트워크 오류", new TypeError("Failed to fetch")],
  ];
  for (const [label, reply] of variants) {
    test(`${label} → POST 없음, POST 전 실패(미확정 아님)`, async () => {
      me(); fx.on("GET", CSRF_URL, reply); me();
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.ok(error instanceof FarmApplyError);
      assert.equal(error.outcomeUnknown, false);
      assert.equal(postCalls(fx).length, 0);
    });
  }
  test("X-XSRF-TOKEN(대소문자 무관) 허용, 그 이름으로 전송", async () => {
    me(); csrfOk(fx, { headerName: "x-xsrf-token", token: "xsrf-1" }); me(); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("POST", APPLY_URL(7), receiptFor(7));
    await applyFarmJob(WORKER.id, request());
    assert.equal(headerOf(postCalls(fx)[0], "x-xsrf-token"), "xsrf-1");
  });
  test("CSRF는 요청마다 새로 조회(두 번 지원 → CSRF 2회)", async () => {
    happy(); happy();
    await applyFarmJob(WORKER.id, request());
    await applyFarmJob(WORKER.id, request());
    assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 2);
  });
});

describe("요청 키", () => {
  test("createFarmApplyKey: UUID v4, 매번 다름", () => {
    const keys = Array.from({ length: 20 }, () => createFarmApplyKey());
    for (const key of keys) assert.match(key, UUID_V4);
    assert.equal(new Set(keys).size, 20);
  });
  const withCrypto = (value, fn) => {
    const descriptor = Object.getOwnPropertyDescriptor(globalThis, "crypto");
    Object.defineProperty(globalThis, "crypto", { value, configurable: true, writable: true });
    try { return fn(); } finally { Object.defineProperty(globalThis, "crypto", descriptor); }
  };
  test("randomUUID 없으면 getRandomValues로 v4 형식 생성(버전·variant 비트)", () => {
    const real = globalThis.crypto;
    const key = withCrypto({ getRandomValues: array => real.getRandomValues(array) }, () => createFarmApplyKey());
    assert.match(key, UUID_V4);
    const zero = withCrypto({ getRandomValues: array => array.fill(0xff) }, () => createFarmApplyKey());
    assert.match(zero, UUID_V4);
  });
  test("안전한 난수 API가 없으면 키를 만들지 않고 FarmApplyError", () => {
    const error = withCrypto(undefined, () => { try { createFarmApplyKey(); } catch (e) { return e; } return null; });
    assert.ok(error instanceof FarmApplyError);
  });
});

describe("성공 응답 검증", () => {
  const ok = (fn, status = 201) => call => { const body = receiptBody(7, bodyOf(call).schedules); fn(body); return json(status, body); };
  const cases = [
    ["공고 ID 불일치", ok(b => { b.jobPostingId = 8; })],
    ["applications 없음", ok(b => { delete b.applications; })],
    ["일정 누락(1개만)", ok(b => { b.applications.pop(); })],
    ["추가 일정", ok(b => { b.applications.push({ ...b.applications[0], applicationId: 9100, workScheduleId: 103 }); })],
    ["같은 일정 중복(개수는 같음)", ok(b => { b.applications[1] = { ...b.applications[0], applicationId: 9100 }; })],
    ["요청하지 않은 일정", ok(b => { b.applications[1].workScheduleId = 199; })],
    ["조건 버전 불일치", ok(b => { b.applications[1].appliedTermsVersion = 2; })],
    ["상태 SELECTED", ok(b => { b.applications[0].status = "SELECTED"; })],
    ["상태 소문자 pending", ok(b => { b.applications[0].status = "pending"; })],
    ["지원 ID 0", ok(b => { b.applications[0].applicationId = 0; })],
    ["지원 ID 중복", ok(b => { b.applications[1].applicationId = b.applications[0].applicationId; })],
    ["회차 0", ok(b => { b.applications[0].applicationRound = 0; })],
    ["회차 문자열", ok(b => { b.applications[0].applicationRound = "1"; })],
    ["접수 시각 오프셋 없음", ok(b => { b.applications[0].appliedAt = "2026-11-30T10:15:30"; })],
    ["접수 시각 존재하지 않는 날짜", ok(b => { b.applications[0].appliedAt = "2026-02-30T10:15:30+09:00"; })],
    ["접수 시각 초 없음", ok(b => { b.applications[0].appliedAt = "2026-11-30T10:15+09:00"; })],
    ["접수 시각 문자열 아님", ok(b => { b.applications[0].appliedAt = 1764465330000; })],
    ["깨진 JSON 201", () => new Response("{\"jobPostingId\":7,", { status: 201, headers: { "Content-Type": "application/json" } })],
    ["비JSON 201", () => html(201)],
    ["빈 본문 201", () => empty(201)],
    ["202 Accepted", ok(() => {}, 202)],
    ["204 No Content", () => empty(204)],
  ];
  for (const [label, reply] of cases) {
    test(`${label} → 정상 접수로 처리하지 않음(미확정, 같은 키 확인 대상)`, async () => {
      happy(reply);
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.ok(error instanceof FarmApplyError);
      assert.equal(error.outcomeUnknown, true);
      assert.equal(postCalls(fx).length, 1, "자동 재전송 없음");
    });
  }
  test("접수 시각 Z·+09:00·소수 초 허용, 응답 순서가 달라도 정상", async () => {
    happy(call => { const body = receiptBody(7, bodyOf(call).schedules); body.applications[0].appliedAt = "2026-11-30T01:15:30.123456Z"; body.applications.reverse(); return json(201, body); });
    const result = await applyFarmJob(WORKER.id, request());
    assert.equal(result.applications.length, 2);
  });
});

describe("오류 분류", () => {
  const rejected = [
    [409, "SCHEDULE_TERMS_CHANGED", /근무 조건이 변경됐어요/], [409, "ALREADY_APPLIED", /이미 지원 대기 중/],
    [409, "ALREADY_CONFIRMED", /이미 확정된 날짜/], [409, "CAPACITY_FULL", /정원이 찼어요/],
    [409, "RECRUITMENT_PAUSED", /일시중단/], [409, "RECRUITMENT_CLOSED", /마감/], [409, "RECRUITMENT_CANCELLED", /모집 취소/],
    [409, "SCHEDULE_STARTED", /근무가 시작/], [409, "IDEMPOTENCY_KEY_CONFLICT", /새로 지원/], [409, "APPLICATION_ROUND_EXHAUSTED", /회차/],
    [404, "JOB_POSTING_NOT_FOUND", /공고를 찾을 수 없어요/], [404, "WORK_SCHEDULE_NOT_FOUND", /일정이 달라졌어요/],
    [400, "INVALID_REQUEST", /다시 확인해 주세요/], [415, "INVALID_REQUEST", /다시 확인해 주세요/],
  ];
  for (const [status, code, pattern] of rejected) {
    test(`${status} ${code} → 확정된 거절, 서버 원문 대신 정해진 안내`, async () => {
      happy(json(status, { code, message: SERVER_SECRET_MESSAGE }));
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.deepEqual([error.status, error.code, error.outcomeUnknown], [status, code, false]);
      assert.match(error.message, pattern);
      assert.ok(!error.message.includes("SERVER-RAW-MESSAGE"));
      assert.equal(postCalls(fx).length, 1);
    });
  }
  test("403(보안 확인 만료) → 세션 오류·확정된 거절, 서버 원문 미사용", async () => {
    happy(json(403, { code: "FORBIDDEN", message: SERVER_SECRET_MESSAGE }));
    const error = await rejects(applyFarmJob(WORKER.id, request()));
    assert.deepEqual([error.status, error.sessionChanged, error.outcomeUnknown], [403, true, false]);
    assert.ok(!error.message.includes("SERVER-RAW-MESSAGE"));
  });

  const uncertain = [
    ["409 APPLICATION_CONFLICT", json(409, { code: "APPLICATION_CONFLICT", message: SERVER_SECRET_MESSAGE })],
    ["409 알 수 없는 코드", json(409, { code: "SOMETHING_NEW", message: SERVER_SECRET_MESSAGE })],
    ["409 본문 없음", empty(409)], ["500", json(500, { code: "INTERNAL_SERVER_ERROR", message: SERVER_SECRET_MESSAGE })],
    ["502 HTML", html(502, "<html><body>" + SERVER_SECRET_MESSAGE + "</body></html>")], ["503", json(503, {})],
    ["429", json(429, {})], ["400 알 수 없는 코드", json(400, { code: "NEW_VALIDATION" })],
    ["POST 네트워크 오류", new TypeError("Failed to fetch")],
  ];
  for (const [label, reply] of uncertain) {
    test(`${label} → 결과 미확정(같은 키 확인 대상), 자동 재전송 없음, 서버 원문 미노출`, async () => {
      happy(reply);
      const error = await rejects(applyFarmJob(WORKER.id, request()));
      assert.ok(error instanceof FarmApplyError);
      assert.equal(error.outcomeUnknown, true);
      assert.ok(!error.message.includes("SERVER-RAW-MESSAGE") && !error.message.includes("<"));
      assert.match(error.message, /같은 요청으로 접수 확인/);
      assert.equal(postCalls(fx).length, 1);
    });
  }

  test("시간 초과(20초, POST 대기 중) → 미확정, POST 신호 중단, 재전송 없음", async () => {
    me(); csrfOk(fx); me(); fx.on("POST", APPLY_URL(7), deferred().promise);
    const promise = applyFarmJob(WORKER.id, request());
    await flush(10);
    assert.equal(postCalls(fx).length, 1);
    assert.ok(clock.delays().includes(APPLY_TIMEOUT));
    clock.fire(APPLY_TIMEOUT);
    const error = await rejects(promise);
    assert.equal(error.outcomeUnknown, true);
    assert.equal(postCalls(fx)[0].signal.aborted, true);
    assert.equal(postCalls(fx).length, 1);
  });

  test("시간 초과(POST 전, CSRF 대기 중) → POST 없음, 미확정 아님", async () => {
    me(); fx.on("GET", CSRF_URL, deferred().promise);
    const promise = applyFarmJob(WORKER.id, request());
    await flush(10);
    clock.fire(APPLY_TIMEOUT);
    const error = await rejects(promise);
    assert.equal(error.outcomeUnknown, false);
    assert.equal(postCalls(fx).length, 0);
  });

  test("호출자 중단(POST 대기 중) → 거절, 성공 반환 없음", async () => {
    me(); csrfOk(fx); me(); fx.on("POST", APPLY_URL(7), deferred().promise);
    const controller = new AbortController();
    const promise = applyFarmJob(WORKER.id, request(), controller.signal);
    await flush(10);
    controller.abort();
    await rejects(promise);
    assert.equal(postCalls(fx)[0].signal.aborted, true);
  });

  test("성공 후 타이머 정리", async () => {
    happy();
    await applyFarmJob(WORKER.id, request());
    assert.equal(clock.timers.size, 0);
  });
});
