// farmWorkCompletionApi.ts(개인별 근무 완료 POST) 단위 테스트(검증자 작성, 2026-12-02).
// 모의 fetch만 사용한다. 실제 서버·DB·Security 체인은 검증하지 않는다. 계약은 user-web/docs/farm-work-completion-api.md와
// farm-api/docs/work-completion-api.md를 따른다(서버 소스 실행 없음).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ASSIGNMENT, COMPLETED_AT, COMPLETION_TIMEOUT, COMPLETION_URL, CSRF_URL, ME_URL, completionCalls, flow, headerOf, receiptBody, scope } from "./farm-work-completion-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmWorkCompletionError, completeFarmWork, prepareCompletion, requireCompletionEmployer } = await vite.ssrLoadModule("/src/domains/farm/api/farmWorkCompletionApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const SECRET = "서버 내부 문구 SQL stack trace";
let fx, clock, logs, session;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([COMPLETION_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines, [], "콘솔 출력 없음(토큰·서버 문구 로그 없음)");
});

const capture = promise => Object.assign(promise.then(value => ({ value }), error => ({ error })), { captured: true });
async function rejects(promise, check) {
  const { error, value } = await (promise.captured ? promise : capture(promise));
  assert.ok(error instanceof FarmWorkCompletionError, "FarmWorkCompletionError여야 함: " + (error ?? JSON.stringify(value)));
  assert.ok(!error.message.includes(CSRF.token), "오류 문구에 CSRF 값 없음");
  assert.ok(!error.message.includes(SECRET), "오류 문구에 서버 원문 없음");
  if (check) check(error);
  return error;
}
const throwsEarly = (fn, check) => { let caught; try { fn(); } catch (e) { caught = e; } assert.ok(caught instanceof FarmWorkCompletionError, "동기 오류: " + caught); if (check) check(caught); return caught; };
const send = (reply = json(200, receiptBody()), request = scope(), signal, onSent) => { fx.on("POST", COMPLETION_URL(request.assignmentId), reply); return completeFarmWork(EMPLOYER.id, request, signal, onSent); };

describe("요청 형식", () => {
  test("/me → CSRF → /me → 본문 없는 POST → /me, same-origin·no-store·redirect=error·AbortSignal, 헤더는 Accept·CSRF만", async () => {
    let sent = 0;
    const result = await send(undefined, scope(), undefined, () => { sent++; });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    const call = completionCalls(fx)[0];
    assert.equal(call.url, "/api/farm/work-assignments/7001/completion");
    assert.equal(call.method, "POST");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.equal(call.init.body, undefined, "본문 없음(완료 시각·처리자·요청 키 없음)");
    assert.deepEqual(Object.keys(call.init.headers).sort(), ["Accept", "X-CSRF-TOKEN"]);
    assert.equal(headerOf(call, "Content-Type"), undefined); assert.equal(headerOf(call, "Idempotency-Key"), undefined);
    assert.equal(headerOf(call, "X-CSRF-TOKEN"), CSRF.token);
    assert.ok(!call.url.includes("?"), "URL에 문맥 없음");
    assert.deepEqual({ ...result }, { assignmentId: 7001, completedAt: COMPLETED_AT });
    assert.ok(Object.isFrozen(result));
    assert.equal(sent, 1, "onSent는 POST 직전 1회");
    assert.equal(clock.timers.size, 0, "20초 제한·인증 타이머 정리");
  });
  test("같은 요청 두 번 → 같은 URL·같은 헤더 키, 반복 200도 성공(최초 completedAt 그대로)", async () => {
    const a = await send(); const b = await send();
    const [x, y] = completionCalls(fx);
    assert.equal(x.url, y.url); assert.deepEqual(Object.keys(x.init.headers), Object.keys(y.init.headers));
    assert.equal(a.completedAt, b.completedAt);
  });
  test("다른 근무 ID 경로로 보냄", async () => {
    await send(json(200, receiptBody({}, 2)), scope(2));
    assert.equal(completionCalls(fx)[0].url, COMPLETION_URL(ASSIGNMENT(2)));
  });
  test("단말 시계가 약정 종료 전·먼 미래·과거여도 전송(서버가 판단)", async () => {
    for (const at of ["2026-12-19T00:00:00Z", "2099-01-01T00:00:00Z", "2000-01-01T00:00:00Z"]) {
      const realNow = Date.now; Date.now = () => Date.parse(at);
      try { await send(); } finally { Date.now = realNow; }
    }
    assert.equal(completionCalls(fx).length, 3);
  });
  test("CSRF 헤더 이름 X-XSRF-TOKEN·소문자 x-csrf-token 허용", async () => {
    for (const headerName of ["X-XSRF-TOKEN", "x-csrf-token", "x-xsrf-token"]) {
      fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName }));
      fx.calls.length = 0; await send();
      assert.equal(headerOf(completionCalls(fx)[0], headerName), CSRF.token, headerName);
    }
  });
  test("완료 시각 표기 호환: 오프셋·소수 없음·6자리 소수 허용(결과는 서버 값 그대로)", async () => {
    for (const completedAt of ["2026-12-20T17:00:00+09:00", "2026-12-20T08:00Z", "2026-12-20T08:00:00.000001Z"]) {
      assert.equal((await send(json(200, receiptBody({ completedAt })))).completedAt, completedAt);
    }
  });
});

describe("입력 검증", () => {
  test("정상 입력은 필요한 5필드만 남긴 동결 객체", () => {
    const r = prepareCompletion({ ...scope(), extra: "x", completedAt: "2026-12-20T00:00:00Z" });
    assert.deepEqual({ ...r }, scope()); assert.ok(Object.isFrozen(r));
  });
  const bad = { "근무 ID 0": { assignmentId: 0 }, "지원 ID 음수": { applicationId: -1 }, "공고 ID 소수": { postingId: 1.5 }, "일정 ID 문자열": { scheduleId: "11" },
    "근무 ID 초과": { assignmentId: Number.MAX_SAFE_INTEGER + 1 }, "시간대 없음": { timeZone: "" }, "시간대 공백": { timeZone: "  " }, "시간대 숫자": { timeZone: 9 } };
  for (const [name, extra] of Object.entries(bad)) {
    test("잘못된 입력(" + name + ") → 400 INVALID_REQUEST, 요청 없음", async () => {
      throwsEarly(() => prepareCompletion(scope(1, extra)), e => { assert.equal(e.code, "INVALID_REQUEST"); assert.equal(e.status, 400); });
      await rejects(completeFarmWork(EMPLOYER.id, scope(1, extra)).catch(e => { throw e; }), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
      assert.equal(fx.calls.length, 0);
    });
  }
  test("고용주 ID가 유효하지 않으면 요청 없음(세션 변경)", async () => {
    for (const memberId of [0, -1, 1.5, null]) await rejects(completeFarmWork(memberId, scope()).catch(e => { throw e; }), e => assert.equal(e.sessionChanged, true));
    assert.equal(fx.calls.length, 0);
  });
});

describe("세션·역할 확인", () => {
  test("requireCompletionEmployer: 같은 ID 고용주만 통과, 다른 고용주·근로자·같은 ID 근로자·로그아웃은 401 세션 변경", async () => {
    await requireCompletionEmployer(EMPLOYER.id);
    for (const who of [OTHER, WORKER, { ...EMPLOYER, role: "WORKER" }, null]) {
      session = who;
      await rejects(requireCompletionEmployer(EMPLOYER.id), e => { assert.equal(e.status, 401); assert.equal(e.sessionChanged, true); });
    }
  });
  test("요청 전 /me가 다른 고용주·근로자·같은 ID 근로자·로그아웃 → POST 없음(세션 변경), /me 500 → POST 없음(세션 변경 아님)", async () => {
    for (const who of [OTHER, WORKER, { ...EMPLOYER, role: "WORKER" }, null]) {
      session = who; await rejects(completeFarmWork(EMPLOYER.id, scope()), e => { assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
    }
    session = EMPLOYER; fx.on("GET", ME_URL, json(500, {}));
    await rejects(completeFarmWork(EMPLOYER.id, scope()), e => { assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); assert.match(e.message, /전송되지 않았어요/); });
    assert.equal(completionCalls(fx).length, 0);
  });
  test("CSRF 뒤 /me가 다른 고용주·같은 ID 근로자·500 → POST 없음, onSent 없음", async () => {
    let sent = 0;
    for (const change of [() => { session = OTHER; }, () => { session = { ...EMPLOYER, role: "WORKER" }; }, () => { fx.on("GET", ME_URL, json(500, {})); }]) {
      session = EMPLOYER;
      fx.on("GET", CSRF_URL, () => { change(); return json(200, CSRF); });
      await rejects(completeFarmWork(EMPLOYER.id, scope(), undefined, () => { sent++; }), e => { assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
    }
    assert.equal(sent, 0); assert.equal(completionCalls(fx).length, 0);
  });
});

describe("CSRF 이상", () => {
  const cases = [["허용 외 헤더 이름", json(200, { ...CSRF, headerName: "X-Custom-Token" })], ["공백 토큰", json(200, { ...CSRF, token: "   " })],
    ["CRLF 토큰", json(200, { ...CSRF, token: "abc\r\nX-Evil: 1" })], ["LF 토큰", json(200, { ...CSRF, token: "abc\nd" })],
    ["빈 토큰", json(200, { ...CSRF, token: "" })], ["금지 헤더 이름", json(200, { ...CSRF, headerName: "Cookie" })],
    ["CSRF 403", json(403, {})], ["CSRF 500", json(500, {})], ["CSRF HTML 200", html(200)], ["CSRF 통신 실패", new TypeError("Failed to fetch")]];
  for (const [name, reply] of cases) {
    test("CSRF 이상(" + name + ") → POST 없음, 미확정 아님, onSent 없음, 문구에 토큰 없음", async () => {
      fx.on("GET", CSRF_URL, reply); let sent = 0;
      await rejects(completeFarmWork(EMPLOYER.id, scope(), undefined, () => { sent++; }), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
      assert.equal(sent, 0); assert.equal(completionCalls(fx).length, 0);
    });
  }
});

describe("중단·시간 제한", () => {
  test("CSRF 조회 중 중단·이미 중단된 신호 → POST 없음, onSent 없음, 미확정 아님(늦은 CSRF 응답도 무시)", async () => {
    const reply = deferred(); fx.on("GET", CSRF_URL, reply.promise);
    const controller = new AbortController(); let sent = 0;
    const p = capture(completeFarmWork(EMPLOYER.id, scope(), controller.signal, () => { sent++; }));
    await flush(8); controller.abort();
    await rejects(p, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); assert.match(e.message, /전송되지 않았어요/); });
    reply.resolve(json(200, CSRF)); await flush(8);
    const aborted = new AbortController(); aborted.abort();
    await rejects(completeFarmWork(EMPLOYER.id, scope(), aborted.signal), e => assert.equal(e.requestSent, false));
    assert.equal(sent, 0); assert.equal(completionCalls(fx).length, 0);
    assert.equal(clock.timers.size, 0);
  });
  test("요청 전 20초 제한(CSRF 대기) → POST 없음, 미확정 아님", async () => {
    const reply = deferred(); fx.on("GET", CSRF_URL, reply.promise);
    const p = capture(completeFarmWork(EMPLOYER.id, scope()));
    await flush(8); clock.fire(COMPLETION_TIMEOUT);
    await rejects(p, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    assert.equal(completionCalls(fx).length, 0);
  });
  test("전송 뒤 중단·통신 실패·20초 제한 → 미확정(requestSent), onSent 1회", async () => {
    for (const mode of ["abort", "network", "timeout"]) {
      const reply = deferred(); fx.on("POST", COMPLETION_URL(), mode === "network" ? new TypeError("Failed to fetch") : reply.promise);
      const controller = new AbortController(); let sent = 0;
      const p = capture(completeFarmWork(EMPLOYER.id, scope(), controller.signal, () => { sent++; }));
      await flush(12);
      if (mode === "abort") controller.abort(); if (mode === "timeout") clock.fire(COMPLETION_TIMEOUT);
      await rejects(p, e => { assert.equal(e.outcomeUnknown, true, mode); assert.equal(e.requestSent, true); assert.equal(e.status, null); assert.match(e.message, /확정되지 않았어요/); });
      assert.equal(sent, 1, mode);
    }
  });
  test("200 본문 읽기 중 20초 제한 → 미확정", async () => {
    const p = capture(send(call => stalledBody(call.signal, 200)));
    await flush(12); clock.fire(COMPLETION_TIMEOUT);
    await rejects(p, e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); });
  });
  test("받은 거절 상태(409·403·404)는 본문 읽기 중 시간 제한이 나도 유지(미확정 아님)", async () => {
    for (const status of [409, 403, 404]) {
      const p = capture(send(call => stalledBody(call.signal, status)));
      await flush(12); clock.fire(COMPLETION_TIMEOUT);
      await rejects(p, e => { assert.equal(e.status, status, String(status)); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.equal(e.sessionChanged, false); });
    }
  });
});

describe("응답 처리", () => {
  const badReceipts = {
    "HTML 200": null, "다른 근무 ID": receiptBody({ assignmentId: 7002 }), "근무 ID 문자열": receiptBody({ assignmentId: "7001" }),
    "완료 시각 없음": { assignmentId: 7001 }, "완료 시각 null": receiptBody({ completedAt: null }), "완료 시각 오프셋 없음": receiptBody({ completedAt: "2026-12-20T08:00:00" }),
    "완료 시각 7자리 소수": receiptBody({ completedAt: "2026-12-20T08:00:00.1234567Z" }), "없는 날짜": receiptBody({ completedAt: "2026-02-30T08:00:00Z" }),
    "완료 시각 숫자": receiptBody({ completedAt: 1766217600000 }), "배열 본문": [receiptBody()],
  };
  for (const [name, body] of Object.entries(badReceipts)) {
    test("잘못된 성공 응답(" + name + ") → 성공 아님, 미확정", async () => {
      await rejects(send(body === null ? html(200) : json(200, body)), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); assert.match(e.message, /확정되지 않았어요/); });
    });
  }
  test("200 JSON 파싱 실패 → 미확정", async () => {
    await rejects(send(new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })), e => assert.equal(e.outcomeUnknown, true));
  });
  test("201·204 → 성공 아님, 미확정", async () => {
    for (const status of [201, 204]) await rejects(send(status === 204 ? new Response(null, { status }) : json(status, receiptBody())), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.status, status); });
  });
  for (const status of [500, 502, 503, 504]) {
    test("POST " + status + " → 미확정, 상태 보존, 서버 원문 미노출", async () => {
      await rejects(send(json(status, { code: "SERVICE_UNAVAILABLE", message: SECRET })), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.status, status); assert.equal(e.requestSent, true); });
    });
  }
  test("POST 200 뒤 /me가 다른 고용주·같은 ID 근로자·500 → 성공으로 표시하지 않음(미확정)", async () => {
    for (const change of [() => { session = OTHER; }, () => { session = { ...EMPLOYER, role: "WORKER" }; }]) {
      session = EMPLOYER;
      await rejects(send(() => { change(); return json(200, receiptBody()); }), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, true); });
    }
    session = EMPLOYER;
    await rejects(send(() => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); }), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, false); });
  });
});

describe("명확한 거절", () => {
  const codeMessages = { WORK_NOT_FINISHED: /약정 종료 시각 전/, WORK_ALREADY_CANCELLED: /취소된 근무/, WORK_ALREADY_EARLY_ENDED: /조기 종료된 근무/ };
  for (const [code, pattern] of Object.entries(codeMessages)) {
    test("POST 409 " + code + " → 거절(미확정 아님), 코드 보존·코드별 안내, 확인 /me 뒤 종료", async () => {
      await rejects(send(json(409, { code, message: SECRET })), e => { assert.equal(e.status, 409); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.equal(e.sessionChanged, false); assert.match(e.message, pattern); });
      assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    });
  }
  test("404 WORK_ASSIGNMENT_NOT_FOUND·400·415·코드 없는 409·알 수 없는 코드 409·HTML 409·깨진 JSON 409 → 거절(미확정 아님)", async () => {
    for (const [status, reply, pattern, code] of [[404, json(404, { code: "WORK_ASSIGNMENT_NOT_FOUND" }), /찾을 수 없어요/, "WORK_ASSIGNMENT_NOT_FOUND"],
      [400, json(400, { code: "INVALID_REQUEST" }), /확정 근무 번호/, "INVALID_REQUEST"], [415, json(415, {}), /거절됐어요/, null],
      [409, json(409, {}), /거절됐어요/, null], [409, json(409, { code: "SOMETHING_NEW", message: SECRET }), /거절됐어요/, "SOMETHING_NEW"],
      [409, html(409), /거절됐어요/, null], [409, new Response("{", { status: 409, headers: { "Content-Type": "application/json" } }), /거절됐어요/, null]]) {
      await rejects(send(reply), e => { assert.equal(e.status, status); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.match(e.message, pattern); });
    }
  });
  test("POST 401 → 세션 변경(미확정 아님), 추가 /me 없음", async () => {
    await rejects(send(json(401, {})), e => { assert.equal(e.status, 401); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST"]);
  });
  test("POST 401 본문이 깨져도 401 유지", async () => {
    await rejects(send(new Response("{", { status: 401, headers: { "Content-Type": "application/json" } })), e => { assert.equal(e.status, 401); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
  });
  test("POST 403 EMPLOYER_ROLE_REQUIRED → 역할 거절(세션 변경), 추가 /me 없음", async () => {
    await rejects(send(json(403, { code: "EMPLOYER_ROLE_REQUIRED" })), e => { assert.equal(e.status, 403); assert.equal(e.code, "EMPLOYER_ROLE_REQUIRED"); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST"]);
  });
  test("기본 403(코드 없음·HTML·깨진 JSON) + 같은 고용주 확인 → 보안 확인 거절(세션 변경 아님, 미확정 아님)", async () => {
    for (const reply of [json(403, {}), html(403), new Response("{", { status: 403, headers: { "Content-Type": "application/json" } }), empty403()]) {
      fx.calls.length = 0;
      await rejects(send(reply), e => { assert.equal(e.status, 403); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.match(e.message, /보안 확인으로 요청이 거절됐어요/); });
      assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    }
  });
  test("기본 403 + 확인 결과 다른 고용주·같은 ID 근로자·로그아웃 → 세션 변경(403 유지)", async () => {
    for (const who of [OTHER, { ...EMPLOYER, role: "WORKER" }, null]) {
      session = EMPLOYER;
      await rejects(send(() => { session = who; return json(403, {}); }), e => { assert.equal(e.status, 403); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
    }
  });
  test("409 거절 뒤 확인 /me가 다른 고용주 → 세션 변경(409 유지, 미확정 아님)", async () => {
    await rejects(send(() => { session = OTHER; return json(409, { code: "WORK_NOT_FINISHED" }); }), e => { assert.equal(e.status, 409); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
  });
  test("409 거절 뒤 확인 /me 500 → 409 유지, 미확정 아님(코드는 잃음: OBSERVATIONS 참조)", async () => {
    const e = await rejects(send(() => { fx.on("GET", ME_URL, json(500, {})); return json(409, { code: "WORK_NOT_FINISHED" }); }));
    assert.equal(e.status, 409); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.equal(e.sessionChanged, false);
    assert.equal(e.code, null);
  });
});

function empty403() { return new Response(null, { status: 403 }); }
