// farmRecruitmentCloseApi.ts(WORK-05 일반 모집 마감 preview·POST) 단위 테스트(검증자 작성, 2026-12-02).
// 모의 fetch만 사용한다. 실제 서버·DB·Security 체인은 검증하지 않는다. 서버 계약은 farm-api 소스(RecruitmentCloseApi 등)와 대조했다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installFetch, json, html, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CLOSE_TIMEOUT, CLOSE_URL, CSRF_URL, HASH, HASH2, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, UUID_V4, WORK_DATE,
  bodyOf, closeCalls, confirmed, flow, headerOf, keyOf, notSelected, pending, previewBody, previewCalls, receiptBody } from "./farm-recruitment-close-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmRecruitmentCloseApi.ts");
const { FarmRecruitmentCloseError, closeFarmRecruitment, getRecruitmentClosePreview, prepareRecruitmentClose } = api;

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, session;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CLOSE_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines, [], "콘솔 출력 없음(요청 키·명단·토큰 로그 없음)");
});

const preview = async (body = previewBody()) => { fx.on("GET", PREVIEW_URL(), json(200, body)); return getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE); };
const request = async (body) => prepareRecruitmentClose(await preview(body));
// 거절을 즉시 붙잡아 둔다(중단 뒤 대기하는 동안 처리되지 않은 거절 경고가 나지 않게).
const capture = promise => Object.assign(promise.then(value => ({ value }), error => ({ error })), { captured: true });
async function rejects(promise, check) {
  const { error } = await (promise.captured ? promise : capture(promise));
  assert.ok(error instanceof FarmRecruitmentCloseError, "FarmRecruitmentCloseError: " + error);
  if (check) check(error);
  return error;
}

describe("preview 조회", () => {
  test("/me → GET preview → /me(요청 전후 본인 확인), same-origin·no-store·redirect=error·중단 신호, Accept만·본문·CSRF 없음", async () => {
    const result = await preview();
    assert.deepEqual(flow(fx), ["me", "preview", "me"]);
    const call = previewCalls(fx)[0];
    assert.equal(call.url, "/api/farm/job-postings/1/schedules/11/recruitment-close/preview");
    assert.equal(call.method, "GET");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.deepEqual(call.init.headers, { Accept: "application/json" });
    assert.equal(call.init.body, undefined);
    assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
    assert.equal(result.confirmedCount, 2); assert.equal(result.pendingCount, 1); assert.equal(result.items.length, 3);
    assert.ok(Object.isFrozen(result) && Object.isFrozen(result.items) && Object.isFrozen(result.items[0]));
    assert.equal(clock.timers.size, 0, "20초 제한 타이머 정리");
  });

  test("명단 확인값은 소문자로 정규화, 대문자 64자리 hex도 허용", async () => {
    const result = await preview(previewBody({ targetsVersion: HASH.toUpperCase() }));
    assert.equal(result.targetsVersion, HASH);
  });

  test("확정·취소·조기종료·완료와 대기·미선정 조합: 확정 인원은 취소 제외, 대기는 PENDING만", async () => {
    const items = [confirmed(1), confirmed(2, { workStatus: "CANCELLED" }), confirmed(3, { workStatus: "EARLY_ENDED" }), confirmed(4, { workStatus: "COMPLETED" }),
      pending(5), pending(6, { applicationRound: 2 }), notSelected(7)];
    const result = await preview(previewBody({ items }));
    assert.equal(result.confirmedCount, 3); assert.equal(result.pendingCount, 2);
  });

  test("0명 명단(EMPTY)과 PAUSED·CLOSED·REMOVED 상태 조회 허용", async () => {
    for (const recruitmentStatus of ["OPEN", "PAUSED", "CLOSED", "REMOVED"]) {
      const result = await preview(previewBody({ items: [], recruitmentStatus }));
      assert.equal(result.recruitmentStatus, recruitmentStatus);
      assert.equal(result.confirmedCount, 0); assert.equal(result.pendingCount, 0);
    }
  });

  const bad = {
    "공고 ID 불일치": previewBody({ jobPostingId: 2 }),
    "일정 ID 불일치": previewBody({ workScheduleId: 12 }),
    "없는 날짜": previewBody({ workDate: "2026-02-30" }),
    "날짜 형식": previewBody({ workDate: "2026/12/20" }),
    "모르는 상태": previewBody({ recruitmentStatus: "STARTED" }),
    "해시 63자리": previewBody({ targetsVersion: HASH.slice(1) }),
    "해시 비hex": previewBody({ targetsVersion: "g".repeat(64) }),
    "해시 누락": previewBody({ targetsVersion: undefined }),
    "확정 인원 음수": previewBody({ confirmedCount: -1 }),
    "대기 인원 문자열": previewBody({ pendingCount: "1" }),
    "items 배열 아님": { ...previewBody(), items: {} },
    "지원 ID 중복": previewBody({ items: [confirmed(1), pending(3, { applicationId: 101 })] }),
    "근로자 ID 중복": previewBody({ items: [confirmed(1), pending(3, { workerId: 501 })] }),
    "근무 ID 중복": previewBody({ items: [confirmed(1), confirmed(2, { assignmentId: 7001 })] }),
    "대기 인원 합계 불일치": { ...previewBody(), pendingCount: 2 },
    "확정 인원 합계 불일치(취소 포함 계산)": { ...previewBody({ items: [confirmed(1), confirmed(2, { workStatus: "CANCELLED" })] }), confirmedCount: 2 },
    "근무 있음 + 지원 PENDING": previewBody({ items: [confirmed(1, { applicationStatus: "PENDING" })] }),
    "근무 있음 + 근무 상태 PENDING": previewBody({ items: [confirmed(1, { workStatus: "PENDING" })] }),
    "근무 없음 + SELECTED": previewBody({ items: [pending(1, { applicationStatus: "SELECTED", workStatus: "SELECTED" })] }),
    "근무 없음 + 상태 불일치": previewBody({ items: [pending(1, { workStatus: "NOT_SELECTED" })] }),
    "회차 0": previewBody({ items: [pending(1, { applicationRound: 0 })] }),
    "회차 int 초과": previewBody({ items: [pending(1, { applicationRound: 2147483648 })] }),
    "지원 ID 0": previewBody({ items: [pending(1, { applicationId: 0 })] }),
    "근로자 ID 안전 정수 초과": previewBody({ items: [pending(1, { workerId: 2 ** 53 })] }),
    "근무 ID 문자열": previewBody({ items: [confirmed(1, { assignmentId: "7001" })] }),
    "배열 응답": [],
  };
  for (const [name, body] of Object.entries(bad)) {
    test("잘못된 preview 거절: " + name, async () => {
      await rejects(preview(body), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); assert.match(e.message, /모집 명단 응답을 확인할 수 없어요/); });
    });
  }

  test("/me가 근로자·다른 고용주·비로그인이면 preview 요청 없이 세션 변경", async () => {
    for (const s of [WORKER, OTHER, null]) {
      session = s;
      await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.sessionChanged, true); assert.equal(e.status, 401); });
    }
    assert.equal(previewCalls(fx).length, 0);
  });

  test("preview 401·403 → 세션 변경, 409 WORK_STATE_CONFLICT·404·500·비JSON 200 → 미확정 아님", async () => {
    fx.on("GET", PREVIEW_URL(), json(401, {}));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.sessionChanged, true); assert.equal(e.status, 401); });
    fx.on("GET", PREVIEW_URL(), json(403, { code: "EMPLOYER_ROLE_REQUIRED" }));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.sessionChanged, true); assert.equal(e.status, 403); });
    fx.on("GET", PREVIEW_URL(), json(409, { code: "WORK_STATE_CONFLICT", message: "<b>서버 원문</b>" }));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => {
      assert.equal(e.code, "WORK_STATE_CONFLICT"); assert.equal(e.status, 409); assert.equal(e.outcomeUnknown, false); assert.ok(!e.message.includes("서버 원문"));
    });
    fx.on("GET", PREVIEW_URL(), json(404, { code: "WORK_SCHEDULE_NOT_FOUND" }));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.code, "WORK_SCHEDULE_NOT_FOUND"); assert.match(e.message, /찾을 수 없어요/); });
    fx.on("GET", PREVIEW_URL(), json(503, { code: "SERVICE_UNAVAILABLE" }));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    fx.on("GET", PREVIEW_URL(), html(200));
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => assert.equal(e.outcomeUnknown, false));
  });

  test("preview 뒤 /me가 다른 회원이면 결과를 돌려주지 않음", async () => {
    fx.on("GET", PREVIEW_URL(), () => { session = OTHER; return json(200, previewBody()); });
    await rejects(getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE), e => assert.equal(e.sessionChanged, true));
  });

  test("잘못된 회원·공고·일정 ID는 요청 없이 거절", async () => {
    for (const args of [[0, POSTING, SCHEDULE], [EMPLOYER.id, 0, SCHEDULE], [EMPLOYER.id, POSTING, -1], [EMPLOYER.id, 1.5, SCHEDULE]]) {
      await rejects(getRecruitmentClosePreview(...args), e => assert.equal(e.status, 400));
    }
    assert.equal(fx.calls.length, 0);
  });

  test("20초 제한: preview 대기 중 시간 초과 → 중단, 미확정 아님", async () => {
    const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    const p = getRecruitmentClosePreview(EMPLOYER.id, POSTING, SCHEDULE);
    await flush(10);
    assert.deepEqual(clock.delays(), [CLOSE_TIMEOUT]);
    clock.fire(CLOSE_TIMEOUT);
    await rejects(p, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    assert.ok(previewCalls(fx)[0].signal.aborted);
  });
});

describe("요청 준비(prepare)", () => {
  test("UUID v4 키 자동 생성(매번 새 키), 확인값·인원·상태 스냅샷", async () => {
    const p = await preview();
    const a = prepareRecruitmentClose(p), b = prepareRecruitmentClose(p);
    assert.match(a.idempotencyKey, UUID_V4); assert.match(b.idempotencyKey, UUID_V4);
    assert.notEqual(a.idempotencyKey, b.idempotencyKey);
    assert.deepEqual({ ...a, idempotencyKey: "k" }, { jobPostingId: POSTING, workScheduleId: SCHEDULE, workDate: WORK_DATE, idempotencyKey: "k",
      expectedTargetsVersion: HASH, confirmedCount: 2, pendingCount: 1, recruitmentStatus: "OPEN" });
    assert.ok(Object.isFrozen(a));
  });

  test("REMOVED는 새 마감 요청을 만들지 않음(RECRUITMENT_CANCELLED)", async () => {
    const p = await preview(previewBody({ recruitmentStatus: "REMOVED" }));
    assert.throws(() => prepareRecruitmentClose(p), e => e instanceof FarmRecruitmentCloseError && e.code === "RECRUITMENT_CANCELLED");
  });

  test("변조된 preview(인원 합계 불일치)는 준비 거절", async () => {
    const p = await preview();
    assert.throws(() => prepareRecruitmentClose({ ...p, pendingCount: 0 }), FarmRecruitmentCloseError);
  });

  test("crypto.randomUUID가 v4가 아닌 값을 주면 준비 거절(임의 키 사용 안 함)", async () => {
    const p = await preview();
    const original = globalThis.crypto.randomUUID;
    globalThis.crypto.randomUUID = () => "00000000-0000-1000-8000-000000000000";
    try { assert.throws(() => prepareRecruitmentClose(p), e => e instanceof FarmRecruitmentCloseError && /요청 키/.test(e.message)); }
    finally { globalThis.crypto.randomUUID = original; }
  });
});

describe("마감 POST: 순서·헤더·본문", () => {
  test("/me → CSRF → /me → POST → /me, Idempotency-Key·X-CSRF-TOKEN·JSON, 본문은 expectedTargetsVersion만", async () => {
    const r = await request();
    const mark = fx.calls.length;
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    let sentAt = -1;
    const result = await closeFarmRecruitment(EMPLOYER.id, r, undefined, () => { sentAt = fx.calls.length; });
    assert.deepEqual(flow({ calls: fx.calls.slice(mark) }), ["me", "csrf", "me", "POST", "me"]);
    assert.equal(sentAt, mark + 3, "전송 직전에 onSent 호출");
    const call = closeCalls(fx)[0];
    assert.equal(call.url, "/api/farm/job-postings/1/schedules/11/recruitment-close");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.equal(keyOf(call), r.idempotencyKey); assert.match(keyOf(call), UUID_V4);
    assert.equal(headerOf(call, "X-CSRF-TOKEN"), CSRF.token);
    assert.equal(headerOf(call, "Content-Type"), "application/json");
    assert.deepEqual(bodyOf(call), { expectedTargetsVersion: HASH });
    for (const leaked of ["employerId", "memberId", "confirmedCount", "pendingCount", "recruitmentStatus", "closedAt", "workDate"]) assert.ok(!(leaked in bodyOf(call)));
    assert.deepEqual(result, { jobPostingId: POSTING, workScheduleId: SCHEDULE, recruitmentStatus: "CLOSED", closureId: 9001,
      closedAt: "2026-12-02T09:30:00.123456+09:00", confirmedCount: 2, notSelectedCount: 1 });
    assert.equal(clock.timers.size, 0);
  });

  test("요청 객체에 섞인 고용주 ID·인원 필드는 본문으로 나가지 않음", async () => {
    const r = await request();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeFarmRecruitment(EMPLOYER.id, { ...r, employerId: 999, notSelectedCount: 7, closedAt: "x" });
    assert.deepEqual(bodyOf(closeCalls(fx)[0]), { expectedTargetsVersion: HASH });
  });

  test("같은 요청 스냅샷 재전송은 최초 키·본문 그대로", async () => {
    const r = await request();
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await rejects(closeFarmRecruitment(EMPLOYER.id, r));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeFarmRecruitment(EMPLOYER.id, r);
    const [a, b] = closeCalls(fx);
    assert.equal(keyOf(a), keyOf(b)); assert.deepEqual(bodyOf(a), bodyOf(b));
  });

  test("X-XSRF-TOKEN 허용", async () => {
    const r = await request();
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeFarmRecruitment(EMPLOYER.id, r);
    assert.equal(headerOf(closeCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });

  for (const [name, body] of Object.entries({ "허용되지 않은 헤더 이름": { ...CSRF, headerName: "X-Other-Token" }, "공백 토큰": { ...CSRF, token: "   " }, "CSRF 403": null })) {
    test("CSRF 이상(" + name + ") → POST 없음, 미전송·미확정 아님", async () => {
      const r = await request();
      fx.on("GET", CSRF_URL, body ? json(200, body) : json(403, {}));
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
      assert.equal(closeCalls(fx).length, 0);
    });
  }

  test("CSRF 뒤 두 번째 /me가 다른 회원·비로그인 → POST 없음, 세션 변경", async () => {
    for (const next of [OTHER, null]) {
      const r = await request();
      fx.on("GET", CSRF_URL, () => { session = next; return json(200, CSRF); });
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
      session = EMPLOYER;
    }
    assert.equal(closeCalls(fx).length, 0);
  });

  test("잘못된 요청 스냅샷(비v4 키·해시·REMOVED·0 ID)은 네트워크 없이 INVALID_REQUEST", async () => {
    const r = await request();
    const mark = fx.calls.length;
    for (const broken of [{ ...r, idempotencyKey: "00000000-0000-1000-8000-000000000000" }, { ...r, expectedTargetsVersion: "abc" },
      { ...r, recruitmentStatus: "REMOVED" }, { ...r, jobPostingId: 0 }, { ...r, workDate: "2026-13-01" }, { ...r, pendingCount: -1 }]) {
      assert.throws(() => closeFarmRecruitment(EMPLOYER.id, broken), e => e instanceof FarmRecruitmentCloseError && e.code === "INVALID_REQUEST");
    }
    assert.equal(fx.calls.length, mark);
  });
});

describe("마감 응답 검증", () => {
  test("CLOSED 기존 상태 확인: closureId·closedAt 모두 null + 미선정 0 허용", async () => {
    const r = await request(previewBody({ recruitmentStatus: "CLOSED", items: [confirmed(1), confirmed(2)] }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ closureId: null, closedAt: null, notSelectedCount: 0 })));
    const result = await closeFarmRecruitment(EMPLOYER.id, r);
    assert.equal(result.closureId, null); assert.equal(result.closedAt, null); assert.equal(result.notSelectedCount, 0);
  });

  test("CLOSED 기존 상태 확인: 이력 번호·시각이 있는 기존 마감도 허용", async () => {
    const r = await request(previewBody({ recruitmentStatus: "CLOSED", items: [confirmed(1), confirmed(2)] }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ notSelectedCount: 0, closedAt: "2026-12-01T00:00:00Z" })));
    assert.equal((await closeFarmRecruitment(EMPLOYER.id, r)).closureId, 9001);
  });

  test("0명 OPEN 마감과 PAUSED 마감 성공", async () => {
    let r = await request(previewBody({ items: [] }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ confirmedCount: 0, notSelectedCount: 0 })));
    assert.equal((await closeFarmRecruitment(EMPLOYER.id, r)).notSelectedCount, 0);
    r = await request(previewBody({ recruitmentStatus: "PAUSED" }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await closeFarmRecruitment(EMPLOYER.id, r)).recruitmentStatus, "CLOSED");
  });

  const wrong = {
    "공고 ID 불일치": { jobPostingId: 2 },
    "일정 ID 불일치": { workScheduleId: 12 },
    "상태 OPEN": { recruitmentStatus: "OPEN" },
    "이력만 null": { closureId: null },
    "시각만 null": { closedAt: null },
    "OPEN 요청인데 이력·시각 모두 null": { closureId: null, closedAt: null, notSelectedCount: 1 },
    "시각 형식(오프셋 없음)": { closedAt: "2026-12-02T09:30:00" },
    "시각 형식(분 단위만)": { closedAt: "2026-12-02T09:30+09:00" },
    "확정 유지 인원이 요청 당시와 다름": { confirmedCount: 3 },
    "미선정 인원이 요청 당시 대기와 다름": { notSelectedCount: 0 },
    "음수 인원": { notSelectedCount: -1 },
    "이력 번호 0": { closureId: 0 },
  };
  for (const [name, extra] of Object.entries(wrong)) {
    test("잘못된 성공 응답 → 결과 미확정: " + name, async () => {
      const r = await request();
      fx.on("POST", CLOSE_URL(), json(200, receiptBody(extra)));
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); assert.match(e.message, /같은 요청으로 결과를 다시 확인/); });
    });
  }

  test("CLOSED 요청인데 미선정 1명 응답 → 미확정(기존 상태 확인은 새 미선정 없음)", async () => {
    const r = await request(previewBody({ recruitmentStatus: "CLOSED", items: [confirmed(1), confirmed(2), pending(3)] }));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ notSelectedCount: 1 })));
    await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => assert.equal(e.outcomeUnknown, true));
  });
});

describe("POST 실패 분류", () => {
  const unknownCases = {
    "503": () => json(503, { code: "SERVICE_UNAVAILABLE" }),
    "500": () => json(500, { code: "INTERNAL_SERVER_ERROR" }),
    "502 비JSON": () => html(502),
    "통신 오류": () => new TypeError("Failed to fetch"),
    "200 비JSON": () => html(200),
    "200 JSON 깨짐": () => new Response("{", { status: 200, headers: { "Content-Type": "application/json" } }),
    "201(성공 코드 아님)": () => json(201, receiptBody()),
  };
  for (const [name, reply] of Object.entries(unknownCases)) {
    test("결과 미확정: " + name, async () => {
      const r = await request();
      fx.on("POST", CLOSE_URL(), reply());
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); assert.equal(e.sessionChanged, false); });
    });
  }

  test("성공 응답 뒤 /me 401(세션 변경) → 미확정 + 세션 변경, 결과 미반환", async () => {
    const r = await request();
    fx.on("POST", CLOSE_URL(), () => { session = null; return json(200, receiptBody()); });
    await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, true); });
  });

  test("성공 응답 뒤 /me 500 → 미확정(세션 변경 아님)", async () => {
    const r = await request();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(500, {}));
    await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, false); });
  });

  const rejected = {
    "409 TARGETS_CHANGED": [409, "TARGETS_CHANGED", /명단이 변경됐어요/],
    "409 WORK_STATE_CONFLICT": [409, "WORK_STATE_CONFLICT", /상태가 변경됐어요/],
    "409 IDEMPOTENCY_KEY_CONFLICT": [409, "IDEMPOTENCY_KEY_CONFLICT", /요청 키의 내용이 달라요/],
    "409 RECRUITMENT_CANCELLED": [409, "RECRUITMENT_CANCELLED", /모집 취소된 날짜/],
    "409 RECRUITMENT_CLOSE_NOT_ALLOWED": [409, "RECRUITMENT_CLOSE_NOT_ALLOWED", /새로 마감할 수 없어요/],
    "400 INVALID_REQUEST": [400, "INVALID_REQUEST", /마감 요청 정보를 확인할 수 없어요/],
    "404 JOB_POSTING_NOT_FOUND": [404, "JOB_POSTING_NOT_FOUND", /본인 공고를 찾을 수 없어요/],
    "415 INVALID_REQUEST": [415, "INVALID_REQUEST", /마감 요청 정보/],
    "409 모르는 코드": [409, "SOMETHING_NEW", /요청이 거절됐어요/],
  };
  for (const [name, [status, code, message]] of Object.entries(rejected)) {
    test("명확한 거절(미확정 아님): " + name, async () => {
      const r = await request();
      fx.on("POST", CLOSE_URL(), json(status, { code, message: "<script>서버 원문</script>" }));
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => {
        assert.equal(e.status, status); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true);
        assert.match(e.message, message); assert.ok(!e.message.includes("서버 원문"));
      });
    });
  }

  test("409 비JSON 본문도 명확한 거절", async () => {
    const r = await request();
    fx.on("POST", CLOSE_URL(), html(409));
    await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.status, 409); assert.equal(e.code, null); assert.equal(e.outcomeUnknown, false); });
  });

  test("POST 401·403 → 세션 변경, 전송됨, 미확정 아님", async () => {
    for (const status of [401, 403]) {
      const r = await request();
      fx.on("POST", CLOSE_URL(), json(status, { code: "EMPLOYER_ROLE_REQUIRED" }));
      await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => { assert.equal(e.status, status); assert.equal(e.sessionChanged, true); assert.equal(e.requestSent, true); assert.equal(e.outcomeUnknown, false); });
    }
  });
});

describe("중단·시간 제한", () => {
  test("전처리 중 외부 중단 → POST 없음, 미전송·미확정 아님", async () => {
    const r = await request();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    const controller = new AbortController(); let sent = false;
    const p = closeFarmRecruitment(EMPLOYER.id, r, controller.signal, () => { sent = true; });
    await flush(10); controller.abort();
    await rejects(p, e => { assert.equal(e.requestSent, false); assert.equal(e.outcomeUnknown, false); });
    assert.equal(sent, false); assert.equal(closeCalls(fx).length, 0);
  });

  test("중단을 무시한 늦은 /me 응답 뒤에도 POST로 이어지지 않음", async () => {
    const r = await request();
    const late = lateIgnoringAbort(); fx.on("GET", ME_URL, late.promise);
    const controller = new AbortController();
    const p = capture(closeFarmRecruitment(EMPLOYER.id, r, controller.signal));
    await flush(10); controller.abort();
    late.resolve(json(200, EMPLOYER));
    await rejects(p, e => assert.equal(e.requestSent, false));
    await flush(10);
    assert.equal(closeCalls(fx).length, 0); assert.ok(fx.calls.filter(c => c.url === CSRF_URL).every(c => c.signal.aborted), "늦은 /me 뒤 CSRF 조회는 이미 중단된 신호로만 시도(실제 전송 없음)");
  });

  test("중단을 무시한 늦은 CSRF 응답 뒤에도 POST 없음", async () => {
    const r = await request();
    const late = lateIgnoringAbort(); fx.on("GET", CSRF_URL, late.promise);
    const controller = new AbortController();
    const p = capture(closeFarmRecruitment(EMPLOYER.id, r, controller.signal));
    await flush(10); controller.abort();
    late.resolve(json(200, CSRF));
    await rejects(p, e => assert.equal(e.requestSent, false));
    await flush(10);
    assert.equal(closeCalls(fx).length, 0);
  });

  test("전송 뒤 외부 중단 → 미확정(롤백으로 보지 않음)", async () => {
    const r = await request();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    const controller = new AbortController();
    const p = closeFarmRecruitment(EMPLOYER.id, r, controller.signal);
    await flush(14); assert.equal(closeCalls(fx).length, 1);
    controller.abort();
    await rejects(p, e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); });
  });

  test("POST 대기 중 20초 제한 → 중단 신호, 미확정", async () => {
    const r = await request();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    const p = closeFarmRecruitment(EMPLOYER.id, r);
    await flush(14);
    assert.ok(clock.delays().includes(CLOSE_TIMEOUT));
    clock.fire(CLOSE_TIMEOUT);
    await rejects(p, e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); });
    assert.ok(closeCalls(fx)[0].signal.aborted);
  });

  test("이미 중단된 신호로 호출 → 요청 자체가 나가지 않음", async () => {
    const r = await request();
    const mark = fx.calls.length; const controller = new AbortController(); controller.abort();
    await rejects(closeFarmRecruitment(EMPLOYER.id, r, controller.signal), e => assert.equal(e.requestSent, false));
    assert.equal(closeCalls(fx).length, 0);
    assert.ok(fx.calls.slice(mark).every(c => c.signal?.aborted ?? true));
  });
});

test("서버 계약 대조: 오류 코드 상수가 서버 RecruitmentCloseException·ErrorHandler 코드와 같은 이름", async () => {
  // 서버 소스에서 확인한 코드 목록(TARGETS_CHANGED·IDEMPOTENCY_KEY_CONFLICT·RECRUITMENT_CANCELLED·RECRUITMENT_CLOSE_NOT_ALLOWED·
  // WORK_STATE_CONFLICT·WORK_SCHEDULE_NOT_FOUND·JOB_POSTING_NOT_FOUND·INVALID_REQUEST)는 모두 전용 안내 문구로 바뀐다.
  for (const code of ["TARGETS_CHANGED", "IDEMPOTENCY_KEY_CONFLICT", "RECRUITMENT_CANCELLED", "RECRUITMENT_CLOSE_NOT_ALLOWED", "WORK_STATE_CONFLICT", "WORK_SCHEDULE_NOT_FOUND", "JOB_POSTING_NOT_FOUND", "INVALID_REQUEST"]) {
    const r = await request();
    fx.on("POST", CLOSE_URL(), json(code.endsWith("NOT_FOUND") ? 404 : code === "INVALID_REQUEST" ? 400 : 409, { code }));
    await rejects(closeFarmRecruitment(EMPLOYER.id, r), e => assert.ok(!/요청이 거절됐어요/.test(e.message), code + " 전용 문구"));
  }
  assert.equal(HASH2.length, 64);
});
