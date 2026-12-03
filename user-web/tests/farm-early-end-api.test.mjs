// farmEarlyEndApi.ts(CHANGE-03 개인별 조기 종료 POST) 단위 테스트(검증자 작성, 2026-12-02).
// 모의 fetch만 사용한다. 실제 서버·DB·Security 체인은 검증하지 않는다. 서버 계약은 farm-api 소스(WorkEarlyEnd*·EarlyEndInput·WorkChangeRecorder.endWork)를 판독해 대조했다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ACTUAL, ASSIGNMENT, CSRF_URL, EARLY_END_TIMEOUT, EARLY_END_URL, ME_URL, WEATHER, bodyOf, earlyEndCalls, flow, headerOf, receiptBody, scope } from "./farm-early-end-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmEarlyEndError, recordFarmEarlyEnd, normalizeEarlyEndDetail, prepareEarlyEnd } = await vite.ssrLoadModule("/src/domains/farm/api/farmEarlyEndApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, session;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([EARLY_END_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines, [], "콘솔 출력 없음(토큰·사유 로그 없음)");
});

const input = (extra = {}) => ({ ...scope(), actualEndAt: ACTUAL, ...WEATHER, ...extra });
const capture = promise => Object.assign(promise.then(value => ({ value }), error => ({ error })), { captured: true });
async function rejects(promise, check) {
  const { error, value } = await (promise.captured ? promise : capture(promise));
  assert.ok(error instanceof FarmEarlyEndError, "FarmEarlyEndError여야 함: " + (error ?? JSON.stringify(value)));
  if (check) check(error);
  return error;
}
const throwsEarly = (fn, check) => { let caught; try { fn(); } catch (e) { caught = e; } assert.ok(caught instanceof FarmEarlyEndError, "동기 오류: " + caught); if (check) check(caught); return caught; };
const send = (reply = json(200, receiptBody()), request = input(), signal, onSent) => { fx.on("POST", EARLY_END_URL(request.assignmentId), reply); return recordFarmEarlyEnd(EMPLOYER.id, request, signal, onSent); };

describe("요청 형식", () => {
  test("/me → CSRF → /me → POST → /me, same-origin·no-store·redirect=error, 헤더는 Accept·Content-Type·CSRF만, 본문은 실제 종료+사유 3필드만", async () => {
    const result = await send();
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "POST", "me"]);
    const call = earlyEndCalls(fx)[0];
    assert.equal(call.url, "/api/farm/work-assignments/7001/early-end");
    assert.equal(call.method, "POST");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.deepEqual(Object.keys(call.init.headers).sort(), ["Accept", "Content-Type", "X-CSRF-TOKEN"]);
    assert.equal(headerOf(call, "Idempotency-Key"), undefined, "요청 키 없음");
    assert.deepEqual(bodyOf(call), { actualEndAt: "2026-12-20T14:00:00+09:00", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 중단" },
      "고용주·공고·일정·지원 ID·약정 시간대·기록 시각·명단 확인값·조건 버전 없음");
    assert.ok(!call.url.includes("?"), "URL에 사유·문맥 없음");
    assert.deepEqual([result.assignmentId, result.changeId, result.changeType, result.sourceVersion], [7001, 8001, "EARLY_ENDED", "41"]);
    assert.equal(result.effectiveAt, "2026-12-20T05:00:00Z"); assert.equal(result.recordedAt, "2026-12-20T05:10:00.123456Z");
    assert.ok(Object.isFrozen(result));
    assert.equal(clock.timers.size, 0, "20초 제한 타이머 정리");
  });
  test("actualEndAt은 입력 문자열 그대로 전송(Z·소수초 표기 재구성 없음)", async () => {
    for (const actualEndAt of ["2026-12-20T05:00:00Z", "2026-12-20T05:00:00.000001Z", "2026-12-20T14:00+09:00"]) {
      fx.calls.length = 0;
      await send(json(200, receiptBody({ effectiveAt: actualEndAt.startsWith("2026-12-20T14") ? "2026-12-20T05:00:00Z" : actualEndAt })), input({ actualEndAt }));
      assert.equal(bodyOf(earlyEndCalls(fx)[0]).actualEndAt, actualEndAt);
    }
  });
  test("FARM_CIRCUMSTANCES·OTHER는 세부 null, 공백 설명은 null로 전송", async () => {
    const r = input({ reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: "　 \n" });
    await send(json(200, receiptBody({}, { reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null })), r);
    assert.deepEqual(bodyOf(earlyEndCalls(fx)[0]), { actualEndAt: ACTUAL, reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null });
  });
  test("같은 입력으로 두 번 보내면 같은 본문(동일 재요청 200 계약)", async () => {
    await send(); await send();
    const [a, b] = earlyEndCalls(fx); assert.equal(a.init.body, b.init.body); assert.equal(a.url, b.url);
  });
  test("단말 시계가 약정 시작 전·기한 후·먼 미래여도 전송(서버가 판단)", async () => {
    for (const at of ["2026-12-19T00:00:00Z", "2026-12-25T00:00:00Z", "2099-01-01T00:00:00Z"]) {
      const realNow = Date.now; Date.now = () => Date.parse(at);
      try { await send(); } finally { Date.now = realNow; }
    }
    assert.equal(earlyEndCalls(fx).length, 3);
  });
  test("X-XSRF-TOKEN 헤더 이름 허용", async () => {
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    await send(); assert.equal(headerOf(earlyEndCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
});

describe("입력 검증", () => {
  test("WEATHER+세부 4종, FARM_CIRCUMSTANCES·OTHER+null 허용, 결과는 동결", () => {
    for (const weatherReasonCode of ["RAIN", "WIND", "HEAT", "OTHER"]) assert.equal(prepareEarlyEnd(input({ weatherReasonCode })).weatherReasonCode, weatherReasonCode);
    for (const reasonCode of ["FARM_CIRCUMSTANCES", "OTHER"]) assert.equal(prepareEarlyEnd(input({ reasonCode, weatherReasonCode: null })).reasonCode, reasonCode);
    assert.ok(Object.isFrozen(prepareEarlyEnd(input())));
  });
  const bad = {
    "사유 없음": { reasonCode: "" }, "알 수 없는 사유": { reasonCode: "SICK", weatherReasonCode: null },
    "WEATHER 세부 없음": { weatherReasonCode: null }, "알 수 없는 세부": { weatherReasonCode: "SNOW" },
    "농장 사정+세부": { reasonCode: "FARM_CIRCUMSTANCES" }, "기타+세부": { reasonCode: "OTHER", weatherReasonCode: "OTHER" },
    "설명 숫자": { reasonDetail: 5 }, "근무 ID 0": { assignmentId: 0 }, "지원 ID 음수": { applicationId: -1 }, "공고 ID 소수": { postingId: 1.5 },
    "시간대 없음": { timeZone: "" }, "시간대 공백": { timeZone: "  " }, "시간대 숫자": { timeZone: 9 },
    "종료 오프셋 없음": { actualEndAt: "2026-12-20T14:00:00" }, "종료 소수 7자리": { actualEndAt: "2026-12-20T14:00:00.1234567+09:00" },
    "종료 없는 날짜": { actualEndAt: "2026-02-30T14:00:00+09:00" }, "종료 숫자": { actualEndAt: 1766206800000 }, "종료 null": { actualEndAt: null },
  };
  for (const [name, extra] of Object.entries(bad)) {
    test("잘못된 입력(" + name + ") → INVALID_REQUEST, 요청 없음", async () => {
      throwsEarly(() => prepareEarlyEnd(input(extra)), e => { assert.equal(e.code, "INVALID_REQUEST"); assert.equal(e.status, 400); });
      await rejects(recordFarmEarlyEnd(EMPLOYER.id, input(extra)).catch(e => { throw e; }), e => assert.equal(e.outcomeUnknown, false));
      assert.equal(fx.calls.length, 0);
    });
  }
  test("정규화: 서버 Character.isWhitespace∪isSpaceChar와 같은 문자만 양 끝 제거, 중간 공백·줄바꿈·FEFF·NEL·ZWSP·U+180E 유지, 빈 값 null", () => {
    assert.equal(normalizeEarlyEndDetail(null), null); assert.equal(normalizeEarlyEndDetail(""), null);
    assert.equal(normalizeEarlyEndDetail(" \t\n\r\u000b\f\u001c\u001f        　"), null);
    assert.equal(normalizeEarlyEndDetail("　 비 와서\n\n  중단 \n"), "비 와서\n\n  중단");
    assert.equal(normalizeEarlyEndDetail("﻿내용﻿"), "﻿내용﻿");
    assert.equal(normalizeEarlyEndDetail("\u0085내용\u0085"), "\u0085내용\u0085");
    assert.equal(normalizeEarlyEndDetail("​내용​"), "​내용​");
    assert.equal(normalizeEarlyEndDetail("᠎내용"), "᠎내용");
    assert.equal(normalizeEarlyEndDetail(" 🌧 "), "🌧", "서로게이트 쌍은 잘리지 않음");
  });
  test("길이: 정리 후 500 코드 포인트(이모지 500·앞뒤 공백 포함 허용), 501 거절", () => {
    assert.equal(prepareEarlyEnd(input({ reasonDetail: "  " + "🌧".repeat(500) + "　\n" })).reasonDetail, "🌧".repeat(500));
    assert.equal(prepareEarlyEnd(input({ reasonDetail: "가".repeat(500) })).reasonDetail.length, 500);
    assert.equal(prepareEarlyEnd(input({ reasonDetail: "가".repeat(498) + " 나" })).reasonDetail.length, 500, "중간 공백도 1자");
    throwsEarly(() => prepareEarlyEnd(input({ reasonDetail: "🌧".repeat(501) })), e => assert.equal(e.code, "INVALID_REQUEST"));
    throwsEarly(() => prepareEarlyEnd(input({ reasonDetail: "가".repeat(499) + "🌧🌧" })));
    assert.equal(prepareEarlyEnd(input({ reasonDetail: " 　 " })).reasonDetail, null);
  });
  test("전송 본문은 정규화된 설명(FEFF 유지)", async () => {
    const r = input({ reasonDetail: "  ﻿설명  " });
    await send(json(200, receiptBody({}, { ...WEATHER, reasonDetail: "﻿설명" })), r);
    assert.equal(bodyOf(earlyEndCalls(fx)[0]).reasonDetail, "﻿설명");
  });
});

describe("응답 호환성", () => {
  test("effectiveAt은 표기가 달라도 같은 Instant면 허용(+09:00 요청 ↔ Z 응답, Z 요청 ↔ +09:00 응답)", async () => {
    assert.equal((await send(json(200, receiptBody({ effectiveAt: "2026-12-20T05:00:00.000000Z" })))).effectiveAt, "2026-12-20T05:00:00.000000Z");
    await send(json(200, receiptBody({ effectiveAt: "2026-12-20T14:00:00+09:00" })), input({ actualEndAt: "2026-12-20T05:00:00Z" }));
  });
  test("실제 종료와 최초 기록 시각이 달라도 허용(같다고 가정하지 않음)", async () => {
    const result = await send(json(200, receiptBody({ recordedAt: "2026-12-21T06:59:59.999999Z", updatedAt: "2026-12-21T06:59:59.999999Z" })));
    assert.notEqual(result.recordedAt, result.effectiveAt);
  });
  test("기존 기록이 바깥 공백을 보존해 반환해도 정규화 기준 같은 내용이면 허용(결과는 서버 값 그대로)", async () => {
    const result = await send(json(200, receiptBody({ reasonDetail: "  강수로 작업 중단\n" })));
    assert.equal(result.reasonDetail, "  강수로 작업 중단\n");
  });
  test("사유 보완된 기록: updatedAt이 최초 기록보다 늦고 버전이 커도 허용", async () => {
    const result = await send(json(200, receiptBody({ recordedAt: "2026-12-20T14:10:00+09:00", updatedAt: "2026-12-23T10:00:00.5+09:00", sourceVersion: "9223372036854775807" })));
    assert.equal(result.updatedAt, "2026-12-23T10:00:00.5+09:00"); assert.equal(result.sourceVersion, "9223372036854775807");
  });
  const badReceipts = {
    "HTML 200": null, "다른 근무 ID": receiptBody({ assignmentId: 7002 }), "변경 ID 0": receiptBody({ changeId: 0 }),
    "변경 유형 CANCELLED": receiptBody({ changeType: "CANCELLED" }), "다른 사유": receiptBody({ reasonCode: "OTHER", weatherReasonCode: null }),
    "다른 세부": receiptBody({ weatherReasonCode: "WIND" }), "다른 설명": receiptBody({ reasonDetail: "다른 설명" }),
    "설명 null(요청은 있음)": receiptBody({ reasonDetail: null }), "설명 숫자": receiptBody({ reasonDetail: 1 }),
    "실제 종료 1초 다름": receiptBody({ effectiveAt: "2026-12-20T05:00:01Z" }), "실제 종료 1마이크로초 다름": receiptBody({ effectiveAt: "2026-12-20T05:00:00.000001Z" }),
    "실제 종료가 기록 시각": receiptBody({ effectiveAt: "2026-12-20T05:10:00.123456Z" }), "실제 종료 오프셋 없음": receiptBody({ effectiveAt: "2026-12-20T05:00:00" }),
    "실제 종료 null": receiptBody({ effectiveAt: null }),
    "버전 0": receiptBody({ sourceVersion: "0" }), "버전 앞자리 0": receiptBody({ sourceVersion: "041" }), "버전 숫자형": receiptBody({ sourceVersion: 41 }),
    "버전 long 초과": receiptBody({ sourceVersion: "9223372036854775808" }), "기록 시각 오프셋 없음": receiptBody({ recordedAt: "2026-12-20T05:10:00" }),
    "갱신 시각 7자리 소수": receiptBody({ updatedAt: "2026-12-20T05:10:00.1234567Z" }), "없는 날짜": receiptBody({ recordedAt: "2026-02-30T00:30:00Z" }),
  };
  for (const [name, body] of Object.entries(badReceipts)) {
    test("잘못된 성공 응답(" + name + ") → 성공 아님, 결과 미확정", async () => {
      await rejects(send(body === null ? html(200) : json(200, body)), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); assert.match(e.message, /확정되지 않았어요/); });
    });
  }
  test("200 JSON 파싱 실패 → 미확정", async () => {
    await rejects(send(new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })), e => assert.equal(e.outcomeUnknown, true));
  });
});

describe("오류·중단", () => {
  for (const [name, reply] of [["다른 헤더 이름", json(200, { ...CSRF, headerName: "X-Custom-Token" })], ["공백 토큰", json(200, { ...CSRF, token: "  " })], ["CSRF 403", json(403, {})], ["CSRF 500", json(500, {})]]) {
    test("CSRF 이상(" + name + ") → POST 없음, 미확정 아님", async () => {
      fx.on("GET", CSRF_URL, reply);
      await rejects(recordFarmEarlyEnd(EMPLOYER.id, input()), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
      assert.equal(earlyEndCalls(fx).length, 0);
    });
  }
  test("요청 전 /me가 다른 고용주·근로자·같은 ID 근로자·로그아웃·500 → POST 없음(500 외는 세션 변경)", async () => {
    for (const who of [OTHER, WORKER, { ...EMPLOYER, role: "WORKER" }, null]) { session = who; await rejects(recordFarmEarlyEnd(EMPLOYER.id, input()), e => assert.equal(e.sessionChanged, true)); }
    session = EMPLOYER; fx.on("GET", ME_URL, json(500, {}));
    await rejects(recordFarmEarlyEnd(EMPLOYER.id, input()), e => { assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); });
    assert.equal(earlyEndCalls(fx).length, 0);
  });
  test("CSRF 뒤 /me가 다른 고용주 → POST 없음", async () => {
    fx.on("GET", CSRF_URL, () => { session = OTHER; return json(200, CSRF); });
    await rejects(recordFarmEarlyEnd(EMPLOYER.id, input()), e => { assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); });
    assert.equal(earlyEndCalls(fx).length, 0);
  });
  test("고용주 ID가 유효하지 않으면 요청 없음", async () => {
    await rejects(recordFarmEarlyEnd(0, input()), e => assert.equal(e.sessionChanged, true));
    assert.equal(fx.calls.length, 0);
  });
  test("CSRF 조회 중 중단·이미 중단된 신호 → POST 없음, onSent 없음, 미확정 아님(늦은 CSRF 응답도 무시)", async () => {
    const reply = deferred(); fx.on("GET", CSRF_URL, reply.promise);
    const controller = new AbortController(); let sent = 0;
    const p = capture(recordFarmEarlyEnd(EMPLOYER.id, input(), controller.signal, () => { sent++; }));
    await flush(8); controller.abort();
    await rejects(p, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    reply.resolve(json(200, CSRF)); await flush(8);
    const aborted = new AbortController(); aborted.abort();
    await rejects(recordFarmEarlyEnd(EMPLOYER.id, input(), aborted.signal), e => assert.equal(e.requestSent, false));
    assert.equal(sent, 0); assert.equal(earlyEndCalls(fx).length, 0);
  });
  test("전송 뒤 중단·통신 실패·20초 제한 → 미확정(requestSent), onSent 1회", async () => {
    for (const mode of ["abort", "network", "timeout"]) {
      const reply = deferred(); fx.on("POST", EARLY_END_URL(), mode === "network" ? new TypeError("Failed to fetch") : reply.promise);
      const controller = new AbortController(); let sent = 0;
      const p = capture(recordFarmEarlyEnd(EMPLOYER.id, input(), controller.signal, () => { sent++; }));
      await flush(12);
      if (mode === "abort") controller.abort(); if (mode === "timeout") clock.fire(EARLY_END_TIMEOUT);
      await rejects(p, e => { assert.equal(e.outcomeUnknown, true, mode); assert.equal(e.requestSent, true); });
      assert.equal(sent, 1, mode);
    }
  });
  for (const status of [500, 502, 503]) {
    test("POST " + status + " → 미확정", async () => { await rejects(send(json(status, { code: "SERVICE_UNAVAILABLE" })), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.status, status); }); });
  }
  const codeMessages = {
    EARLY_END_CONTENT_CONFLICT: /이미 저장된 조기 종료 내용과 달라요.*최신 상세/, EARLY_END_DEADLINE_PASSED: /24시간.*담당자에게 문의.*정상 완료로 자동 변경하지 않아요/,
    WORK_NOT_STARTED: /약정 근무 시작 시각부터/, WORK_ALREADY_CANCELLED: /취소된 근무/, WORK_ALREADY_COMPLETED: /완료된 근무/, WORK_STATE_CONFLICT: /근무 상태가 변경됐어요/,
  };
  for (const [code, pattern] of Object.entries(codeMessages)) {
    test("POST 409 " + code + " → 명확한 거절(미확정 아님), 코드 보존·코드별 안내", async () => {
      await rejects(send(json(409, { code, message: "서버 문구" })), e => { assert.equal(e.status, 409); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.match(e.message, pattern); });
    });
  }
  test("400 INVALID_REQUEST(시각 범위)·404·415·코드 없는 409·HTML 409 → 거절(미확정 아님)", async () => {
    for (const [status, reply, pattern] of [[400, json(400, { code: "INVALID_REQUEST" }), /약정 시작 이상·종료 미만/], [404, json(404, { code: "WORK_ASSIGNMENT_NOT_FOUND" }), /찾을 수 없어요/],
      [415, json(415, { code: "INVALID_REQUEST" }), /약정 시작/], [409, json(409, {}), /요청이 거절됐어요/], [409, html(409), /요청이 거절됐어요/]]) {
      await rejects(send(reply), e => { assert.equal(e.status, status); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.match(e.message, pattern); });
    }
  });
  test("POST 401·403 → 세션 변경, 미확정 아님", async () => {
    for (const status of [401, 403]) await rejects(send(json(status, { code: "EMPLOYER_ROLE_REQUIRED" })), e => { assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); });
  });
  test("POST 200 뒤 /me가 다른 고용주·500 → 성공으로 표시하지 않음(미확정)", async () => {
    await rejects(send(() => { session = OTHER; return json(200, receiptBody()); }), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, true); });
    session = EMPLOYER;
    await rejects(send(() => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); }), e => assert.equal(e.outcomeUnknown, true));
  });
  test("다른 근무 ID 경로로 보냄", async () => {
    await send(json(200, receiptBody({}, WEATHER, 2)), input(scope(2)));
    assert.equal(earlyEndCalls(fx)[0].url, EARLY_END_URL(ASSIGNMENT(2)));
  });
});
