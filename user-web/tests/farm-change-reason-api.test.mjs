// farmChangeReasonApi.ts(CHANGE-04 변경 결과 조회·사유 보완) 단위 테스트(검증자 작성, 2026-12-02).
// 모의 fetch만 사용한다. 실제 서버·DB·Security 체인은 실행하지 않았다.
// 기대값은 farm-api 소스(WorkChangeReasonApi·Service·Input·CancellationInput·ErrorHandler·SecurityConfig)를 판독해 정했다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, empty, flush, html, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ASSIGNMENT, CHANGE_TIMEOUT, CSRF_URL, GET_URL, ME_URL, PUT_URL, body, bodyOf, flow, getCalls, headerOf, putCalls, result, saved } from "./farm-change-reason-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmChangeReasonError, changeInstant, getWorkChange, isChangeVersion, normalizeChangeDetail, prepareChangeReason, sameChangeReason, updateWorkChangeReason }
  = await vite.ssrLoadModule("/src/domains/farm/api/farmChangeReasonApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, session;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CHANGE_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => typeof session === "function" ? session() : session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines, [], "콘솔 출력 없음(사유·본문·토큰 로그 없음)");
});
const capture = promise => promise.then(value => ({ value }), error => ({ error }));
async function rejects(promise, check) {
  const { error, value } = await capture(promise);
  assert.ok(error instanceof FarmChangeReasonError, "FarmChangeReasonError여야 함: " + (error ?? JSON.stringify(value)));
  if (check) check(error);
  return error;
}
const throwsSync = (fn, check) => { let caught; try { fn(); } catch (e) { caught = e; } assert.ok(caught instanceof FarmChangeReasonError, "동기 오류: " + caught); if (check) check(caught); return caught; };
const get = (reply, role = "EMPLOYER", member = EMPLOYER.id) => { if (reply !== undefined) fx.on("GET", GET_URL(), reply); return getWorkChange(member, role, ASSIGNMENT); };
const put = (reply, b = body(), onSent) => { if (reply !== undefined) fx.on("PUT", PUT_URL(), reply); return updateWorkChangeReason(EMPLOYER.id, ASSIGNMENT, b, undefined, onSent); };

describe("조회 GET", () => {
  test("/me → GET → /me, 경로·메서드·same-origin·no-store·redirect=error·신호, Accept만·본문·CSRF 없음, 결과 동결·타이머 정리", async () => {
    const value = await get(json(200, result()));
    assert.deepEqual(flow(fx), ["me", "GET change", "me"]);
    const call = getCalls(fx)[0];
    assert.equal(call.url, "/api/farm/work-assignments/9/change"); assert.equal(call.method, "GET");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.deepEqual(call.init.headers, { Accept: "application/json" }); assert.equal(call.init.body, undefined);
    assert.ok(Object.isFrozen(value)); assert.equal(value.sourceVersion, "3"); assert.equal(value.recordedAt, "2026-12-19T09:00:01.654321+09:00");
    assert.equal(clock.timers.size, 0);
  });
  test("근로자 조회: /me WORKER 일치 시 성공, 역할이 다르면(같은 ID) 세션 변경", async () => {
    session = WORKER;
    assert.equal((await get(json(200, result()), "WORKER", WORKER.id)).changeId, 8001);
    session = { ...WORKER, role: "EMPLOYER" };
    await rejects(getWorkChange(WORKER.id, "WORKER", ASSIGNMENT), e => { assert.equal(e.sessionChanged, true); assert.equal(e.status, 401); });
    assert.equal(getCalls(fx).length, 1, "역할이 다르면 GET 전 중단");
  });
  test("요청 전 /me가 다른 회원·로그아웃이면 GET 없음", async () => {
    for (const s of [OTHER, null]) {
      session = s;
      await rejects(getWorkChange(EMPLOYER.id, "EMPLOYER", ASSIGNMENT), e => assert.equal(e.sessionChanged, true));
    }
    assert.equal(getCalls(fx).length, 0);
  });
  test("GET 200 뒤 /me가 다른 회원이면 결과를 성공 처리하지 않음", async () => {
    let n = 0; session = () => json(200, n++ === 0 ? EMPLOYER : OTHER);
    await rejects(get(json(200, result())), e => { assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false, "GET은 미확정이 아님"); });
  });
  test("잘못된 회원·근무 ID는 요청 없이 400", async () => {
    for (const [m, a] of [[0, 9], [-1, 9], [1.5, 9], [Number.NaN, 9], [EMPLOYER.id, 0], [EMPLOYER.id, -9], [EMPLOYER.id, 9.5], [EMPLOYER.id, 2 ** 53]]) {
      await rejects(getWorkChange(m, "EMPLOYER", a), e => assert.equal(e.status, 400));
    }
    assert.deepEqual(fx.calls, []);
  });
  test("401·403은 세션 변경, 404 코드별 안내·400·500은 세션 유지", async () => {
    for (const s of [401, 403]) await rejects(get(json(s, { code: "FARM_ROLE_REQUIRED" })), e => { assert.equal(e.status, s); assert.equal(e.sessionChanged, true); });
    await rejects(get(json(404, { code: "WORK_CHANGE_NOT_FOUND" })), e => { assert.equal(e.code, "WORK_CHANGE_NOT_FOUND"); assert.match(e.message, /취소·조기 종료 기록이 없어요/); assert.equal(e.sessionChanged, false); });
    await rejects(get(json(404, { code: "WORK_ASSIGNMENT_NOT_FOUND" })), e => assert.match(e.message, /근무를 찾지 못했어요/));
    await rejects(get(json(500, {})), e => { assert.equal(e.status, 500); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); });
    await rejects(get(new TypeError("network")), e => { assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
  });
  const bad = {
    "다른 근무 ID": { assignmentId: 10 }, "변경 번호 0": { changeId: 0 }, "변경 번호 문자열": { changeId: "8001" }, "변경 유형 기타": { changeType: "COMPLETED" },
    "시간대 공백": { agreedTimeZone: " " }, "버전 숫자": { sourceVersion: 3 }, "버전 0": { sourceVersion: "0" }, "버전 앞자리 0": { sourceVersion: "03" },
    "버전 Long 초과": { sourceVersion: "9223372036854775808" }, "버전 20자리": { sourceVersion: "12345678901234567890" }, "버전 음수": { sourceVersion: "-1" },
    "사유 코드 기타": { reasonCode: "SICK" }, "기상인데 세부 없음": { reasonCode: "WEATHER", weatherReasonCode: null },
    "비기상인데 세부 있음": { reasonCode: "OTHER", weatherReasonCode: "RAIN" }, "세부 코드 기타": { weatherReasonCode: "SNOW" }, "설명 숫자": { reasonDetail: 1 },
    "존재하지 않는 날짜": { effectiveAt: "2026-02-30T09:00:00+09:00" }, "24시": { recordedAt: "2026-12-19T24:00:00+09:00" },
    "오프셋 없음": { updatedAt: "2026-12-19T09:00:00" }, "오프셋 범위 초과": { effectiveAt: "2026-12-19T09:00:00+19:00" }, "소수 7자리": { recordedAt: "2026-12-19T09:00:00.1234567+09:00" },
    "종료가 시작보다 이름": { agreedEndAt: "2026-12-20T07:00:00+09:00" }, "종료=시작": { agreedEndAt: "2026-12-20T08:00:00+09:00" },
    "휴게 한쪽만": { agreedBreakEndAt: null }, "휴게 시각 형식 오류": { agreedBreakStartAt: "12:00" },
  };
  for (const [name, extra] of Object.entries(bad)) test("잘못된 응답 구조는 성공 처리하지 않음: " + name, async () => {
    await rejects(get(json(200, result(extra))), e => { assert.match(e.message, /응답을 확인하지 못했어요/); assert.equal(e.sessionChanged, false); });
  });
  test("배열·null·HTML 200은 성공 처리하지 않음", async () => {
    await rejects(get(json(200, [result()]))); await rejects(get(json(200, null))); await rejects(get(html(200)));
  });
  test("큰 버전(Long 최댓값) 문자열과 마이크로초·오프셋 원문 보존, 휴게 없음 허용", async () => {
    const value = await get(json(200, result({ sourceVersion: "9223372036854775807", agreedBreakStartAt: null, agreedBreakEndAt: null, effectiveAt: "2026-12-19T00:00:00.000001Z" })));
    assert.equal(value.sourceVersion, "9223372036854775807"); assert.equal(value.effectiveAt, "2026-12-19T00:00:00.000001Z");
    assert.equal(value.agreedBreakStartAt, null);
  });
});

describe("시각·버전 도우미", () => {
  test("changeInstant: 오프셋 표기 차이는 같은 순간, 마이크로초 1 차이는 다른 순간(밀리초로 자르지 않음)", () => {
    assert.equal(changeInstant("2026-12-19T09:00:01.654321+09:00"), changeInstant("2026-12-19T00:00:01.654321Z"));
    assert.equal(changeInstant("2026-12-19T09:00:01.654321+09:00"), changeInstant("2026-12-18T18:30:01.654321-05:30"));
    assert.notEqual(changeInstant("2026-12-19T09:00:01.654321+09:00"), changeInstant("2026-12-19T09:00:01.654322+09:00"));
    assert.equal(changeInstant("2026-12-19T09:00+09:00"), changeInstant("2026-12-19T00:00:00.000000Z"), "초 생략 허용");
    for (const v of [null, 1, "2026-12-19", "2026-13-01T00:00:00Z", "2026-12-19T09:60:00Z", "2026-12-19T09:00:00+18:30"]) assert.equal(changeInstant(v), null, String(v));
  });
  test("isChangeVersion: 1~Long 최댓값 문자열만", () => {
    for (const v of ["1", "3", "9223372036854775807"]) assert.equal(isChangeVersion(v), true, v);
    for (const v of ["0", "01", "-1", "1.0", "1e3", " 3", "9223372036854775808", 3, null, ""]) assert.equal(isChangeVersion(v), false, String(v));
  });
});

describe("입력 검증 prepareChangeReason(서버 WorkChangeReasonInput·CancellationInput 대조)", () => {
  test("사유·기상 세부 조합: 기상은 세부 필수, 비기상은 세부 null만", () => {
    for (const w of ["RAIN", "WIND", "HEAT", "OTHER"]) assert.equal(prepareChangeReason(body({ reasonCode: "WEATHER", weatherReasonCode: w })).weatherReasonCode, w);
    for (const r of ["FARM_CIRCUMSTANCES", "OTHER"]) assert.equal(prepareChangeReason(body({ reasonCode: r, weatherReasonCode: null })).weatherReasonCode, null);
    for (const extra of [{ reasonCode: "WEATHER", weatherReasonCode: null }, { reasonCode: "WEATHER", weatherReasonCode: "SNOW" }, { reasonCode: "OTHER", weatherReasonCode: "RAIN" },
      { reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: "" }, { reasonCode: "SICK" }, { reasonCode: null }]) throwsSync(() => prepareChangeReason(body(extra)), e => assert.equal(e.status, 400));
  });
  test("문자열 버전만: 형식·Long 범위·숫자 거절, 큰 정수 문자열은 정밀도 그대로", () => {
    for (const v of ["0", "01", "-1", "9223372036854775808", 3, null, "3 "]) throwsSync(() => prepareChangeReason(body({ expectedSourceVersion: v })));
    assert.equal(prepareChangeReason(body({ expectedSourceVersion: "9223372036854775807" })).expectedSourceVersion, "9223372036854775807");
  });
  test("설명 null·빈 문자열·공백만은 삭제(null)", () => {
    for (const d of [null, "", "   ", "\t\n\r", "　       \u001c"]) assert.equal(prepareChangeReason(body({ reasonDetail: d })).reasonDetail, null, JSON.stringify(d));
  });
  test("양 끝 공백 정리는 서버(isWhitespace||isSpaceChar)와 동일, 중간 공백·줄바꿈·FEFF·NEL은 보존", () => {
    assert.equal(prepareChangeReason(body({ reasonDetail: " \t가 \n 나　" })).reasonDetail, "가 \n 나");
    assert.equal(prepareChangeReason(body({ reasonDetail: "﻿사유﻿" })).reasonDetail, "﻿사유﻿", "FEFF는 Java 공백이 아님");
    assert.equal(prepareChangeReason(body({ reasonDetail: "\u0085사유​" })).reasonDetail, "\u0085사유​", "NEL·ZWSP는 Java 공백이 아님");
    assert.equal(normalizeChangeDetail(" a "), "a");
  });
  test("500 코드 포인트 제한(정리 뒤 기준, 보조 평면 문자 1개 = 1)", () => {
    assert.equal(Array.from(prepareChangeReason(body({ reasonDetail: "😀".repeat(500) })).reasonDetail).length, 500);
    assert.equal(prepareChangeReason(body({ reasonDetail: "  " + "가".repeat(500) + "  " })).reasonDetail.length, 500);
    throwsSync(() => prepareChangeReason(body({ reasonDetail: "😀".repeat(501) })), e => assert.match(e.message, /500자/));
  });
  test("결과는 4필드 동결 객체(요청 키·임의 필드 없음)", () => {
    const r = prepareChangeReason({ ...body(), idempotencyKey: "x", changeType: "EARLY_ENDED" });
    assert.deepEqual(Object.keys(r).sort(), ["expectedSourceVersion", "reasonCode", "reasonDetail", "weatherReasonCode"]); assert.ok(Object.isFrozen(r));
  });
  test("sameChangeReason: 서버처럼 저장값을 정리해 비교", () => {
    const b = prepareChangeReason(body({ reasonDetail: "농장 사정으로 중단" }));
    assert.equal(sameChangeReason(result({ reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: " 농장 사정으로 중단 " }), b), true);
    assert.equal(sameChangeReason(result({ reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "다름" }), b), false);
    assert.equal(sameChangeReason(result({ reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null }), prepareChangeReason(body({ reasonCode: "OTHER", reasonDetail: "  " }))), true);
  });
});

describe("사유 보완 PUT", () => {
  test("/me → CSRF → /me → PUT → /me, 헤더·본문 정확, 요청 키 없음, onSent 1회(전송 직전)", async () => {
    let sentAt = null;
    const value = await put(json(200, saved()), body(), () => { sentAt = putCalls(fx).length; });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT reason", "me"]);
    assert.equal(sentAt, 0, "onSent는 PUT fetch 직전");
    const call = putCalls(fx)[0];
    assert.equal(call.url, "/api/farm/work-assignments/9/change/reason");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.deepEqual(call.init.headers, { Accept: "application/json", "Content-Type": "application/json", "X-CSRF-TOKEN": CSRF.token });
    assert.equal(headerOf(call, "Idempotency-Key"), undefined);
    assert.deepEqual(bodyOf(call), { expectedSourceVersion: "3", reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 중단" });
    assert.equal(typeof bodyOf(call).expectedSourceVersion, "string");
    assert.equal(value.sourceVersion, "4"); assert.equal(clock.timers.size, 0);
  });
  test("설명 삭제는 reasonDetail null로 전송(필드 생략 아님), 큰 버전은 문자열 그대로", async () => {
    await put(json(200, saved(body({ reasonDetail: null, expectedSourceVersion: "9223372036854775806" }))), body({ reasonDetail: "   ", expectedSourceVersion: "9223372036854775806" }));
    const sent = putCalls(fx)[0].init.body;
    assert.ok(sent.includes('"reasonDetail":null')); assert.ok(sent.includes('"expectedSourceVersion":"9223372036854775806"'));
  });
  test("근로자 /me·다른 회원은 CSRF 전 중단(PUT 0)", async () => {
    for (const s of [WORKER, { ...EMPLOYER, role: "WORKER" }, OTHER, null]) {
      session = s;
      await rejects(put(undefined), e => { assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
    }
    assert.equal(putCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
  });
  test("CSRF 전처리 실패(헤더 이름·빈 값·공백·줄바꿈·HTTP 실패) → 전송 전 실패, PUT 0", async () => {
    for (const csrf of [json(200, { ...CSRF, headerName: "X-Other" }), json(200, { ...CSRF, token: "   " }), json(200, { ...CSRF, token: "a\r\nb" }),
      json(500, {}), json(200, { headerName: "X-CSRF-TOKEN" })]) {
      fx.on("GET", CSRF_URL, csrf);
      await rejects(put(undefined), e => { assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
    }
    assert.equal(putCalls(fx).length, 0);
  });
  test("X-XSRF-TOKEN 헤더 이름은 허용", async () => {
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    await put(json(200, saved()));
    assert.equal(headerOf(putCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
  test("CSRF 뒤 두 번째 /me가 다른 회원이면 PUT 0", async () => {
    let n = 0; session = () => json(200, n++ === 0 ? EMPLOYER : OTHER);
    await rejects(put(undefined), e => { assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); });
    assert.equal(putCalls(fx).length, 0);
  });
  test("잘못된 입력은 /me 전에 거절(요청 0)", async () => {
    await rejects(updateWorkChangeReason(EMPLOYER.id, ASSIGNMENT, body({ expectedSourceVersion: "0" })), e => assert.equal(e.status, 400));
    await rejects(updateWorkChangeReason(EMPLOYER.id, 0, body()), e => assert.equal(e.status, 400));
    assert.deepEqual(fx.calls, []);
  });
  test("같은 내용 200(현재 버전 유지) 응답은 성공으로 받음", async () => {
    const same = result({ reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 중단" });
    assert.equal((await put(json(200, same))).sourceVersion, "3");
  });
  test("200이지만 응답 내용이 요청과 다르거나 버전이 요청보다 낮으면 결과 미확정", async () => {
    await rejects(put(json(200, saved(body(), { reasonDetail: "다른 설명" }))), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); });
    await rejects(put(json(200, saved(body(), { sourceVersion: "2" }))), e => assert.equal(e.outcomeUnknown, true));
    await rejects(put(json(200, saved(body(), { assignmentId: 10 }))), e => assert.equal(e.outcomeUnknown, true));
    await rejects(put(html(200)), e => assert.equal(e.outcomeUnknown, true));
    await rejects(put(new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })), e => assert.equal(e.outcomeUnknown, true));
  });
  test("409 버전 충돌·상태 충돌·범위 소진, 404·400·415는 결과 확정(미확정 아님), 전송됨 표시", async () => {
    const cases = [[409, "WORK_CHANGE_VERSION_CONFLICT", /다른 창에서 변경 기록을 수정했어요/], [409, "WORK_STATE_CONFLICT", /다른 변경과 충돌/],
      [409, "WORK_CHANGE_VERSION_EXHAUSTED", /담당자에게 문의/], [404, "WORK_CHANGE_NOT_FOUND", /기록이 없어요/], [404, "WORK_ASSIGNMENT_NOT_FOUND", /근무를 찾지 못했어요/],
      [400, "INVALID_REQUEST", /요청이 거절됐어요/], [415, "INVALID_REQUEST", /요청이 거절됐어요/]];
    for (const [status, code, message] of cases) await rejects(put(json(status, { code })), e => {
      assert.equal(e.status, status); assert.equal(e.code, code); assert.match(e.message, message);
      assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.equal(e.sessionChanged, false);
    });
  });
  test("전송 후 통신 실패·5xx·본문 없는 응답은 결과 미확정(전송 전 실패와 구분)", async () => {
    for (const reply of [new TypeError("network"), json(500, {}), json(502, {}), json(503, { code: "SERVICE_UNAVAILABLE" }), empty(204), json(201, saved())]) {
      await rejects(put(reply), e => { assert.equal(e.outcomeUnknown, true, String(reply.status ?? reply)); assert.equal(e.requestSent, true); });
    }
  });
  test("PUT 200 뒤 /me가 다른 회원·로그아웃·/me 실패면 결과 미확정(성공 단정 안 함)", async () => {
    for (const after of [json(200, OTHER), json(401, {}), json(500, {})]) {
      let n = 0; session = () => n++ < 2 ? json(200, EMPLOYER) : after;
      await rejects(put(json(200, saved())), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); });
    }
  });
  test("PUT 401·403은 전송됨·미확정 아님으로 분류", async () => {
    for (const s of [401, 403]) await rejects(put(empty(s)), e => { assert.equal(e.status, s); assert.equal(e.requestSent, true); assert.equal(e.outcomeUnknown, false); });
  });
  test("본문 없는 PUT 403 뒤 같은 고용주 확인 → 세션 차단 없이 보안 거절 안내", async () => {
    await rejects(put(empty(403)), e => {
      assert.equal(e.status, 403); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false);
      assert.equal(e.requestSent, true); assert.match(e.message, /작성 내용을 유지/);
    });
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT reason", "me"]);
    assert.equal(putCalls(fx).length, 1);
  });
  for (const [name, who] of [["다른 고용주", OTHER], ["근로자", { ...EMPLOYER, role: "WORKER" }], ["로그아웃", null]]) {
    test("PUT 403 뒤 " + name + " 확인 → 이전 정보 차단, 자동 재전송 없음", async () => {
      await rejects(put(() => { session = who; return empty(403); }), e => {
        assert.equal(e.status, 403); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false);
      });
      assert.equal(putCalls(fx).length, 1);
    });
  }
  test("역할 거절 JSON 403은 같은 ID의 /me 응답으로도 해제하지 않음", async () => {
    await rejects(put(json(403, { code: "EMPLOYER_ROLE_REQUIRED" })), e => {
      assert.equal(e.code, "EMPLOYER_ROLE_REQUIRED"); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false);
    });
    assert.equal(putCalls(fx).length, 1);
  });
  test("PUT 403 뒤 /me 500은 계정 변경·결과 미확정으로 단정하지 않음", async () => {
    await rejects(put(() => { session = () => json(500, {}); return empty(403); }), e => {
      assert.equal(e.status, 403); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false);
      assert.match(e.message, /로그인 상태를 확인하지 못했어요/);
    });
  });
  test("전송 전 중단 신호는 PUT 0, 전송 후 중단·20초 제한은 미확정", async () => {
    const before = new AbortController(); before.abort();
    await rejects(updateWorkChangeReason(EMPLOYER.id, ASSIGNMENT, body(), before.signal), e => assert.equal(e.requestSent, false));
    assert.equal(putCalls(fx).length, 0);
    const reply = deferred(); fx.on("PUT", PUT_URL(), reply.promise);
    const controller = new AbortController();
    const pending = capture(updateWorkChangeReason(EMPLOYER.id, ASSIGNMENT, body(), controller.signal));
    for (let i = 0; i < 20 && putCalls(fx).length === 0; i++) await flush(2);
    controller.abort();
    const { error } = await pending; assert.equal(error.outcomeUnknown, true); assert.equal(error.requestSent, true);
    const slow = deferred(); fx.on("PUT", PUT_URL(), slow.promise);
    const timed = capture(put(undefined));
    for (let i = 0; i < 20 && putCalls(fx).length < 2; i++) await flush(2);
    clock.fire(CHANGE_TIMEOUT);
    const t = await timed; assert.equal(t.error.outcomeUnknown, true);
    assert.equal(clock.timers.size, 0);
  });
});

describe("결함 검토: PUT 403 직후 세션 판단", () => {
  // SecurityConfig: CSRF 거절은 AccessDeniedHandlerImpl 기본 403(본문 없음), 역할 거절은 JSON 403(EMPLOYER_ROLE_REQUIRED).
  // 같은 고용주 세션에서 CSRF 토큰만 거절된 경우, /me 확인 없이 계정 변경으로 단정하면 화면이 닫힌다.
  test("본문 없는 PUT 403 뒤 /me 확인 여부와 sessionChanged 분류 기록", async () => {
    const e = await rejects(put(empty(403)));
    const after = flow(fx).slice(flow(fx).indexOf("PUT reason") + 1);
    process.stdout.write("CR-OBSERVE api put403 sessionChanged=" + e.sessionChanged + " meAfterPut=" + after.filter(x => x === "me").length + String.fromCharCode(10));
    assert.equal(e.requestSent, true);
  });
});
