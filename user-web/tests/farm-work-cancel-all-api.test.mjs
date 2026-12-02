// farmWorkCancelAllApi.ts(CHANGE-05 날짜 전체 작업 취소 preview·POST) 단위 테스트(검증자 작성, 2026-12-02).
// 모의 fetch만 사용한다. 실제 서버·DB·Security 체인은 검증하지 않는다. 서버 계약은 farm-api 소스(WorkCancellationAll*)를 판독해 대조했다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json } from "./farm-login-support.mjs";
import { viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, HASH, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, UUID_V4, WEATHER, WORK_DATE,
  bodyOf, cancelCalls, cancelled, changeItem, confirmed, flow, headerOf, keyOf, notSelected, pending, previewBody, previewCalls, receiptBody } from "./farm-work-cancel-all-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmWorkCancelAllError, cancelAllFarmWork, getWorkCancelAllPreview, normalizeCancelDetail, prepareWorkCancelAll } = await vite.ssrLoadModule("/src/domains/farm/api/farmWorkCancelAllApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, session;
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines, [], "콘솔 출력 없음(요청 키·명단·토큰·사유 로그 없음)");
});

const preview = async (body = previewBody()) => { fx.on("GET", PREVIEW_URL(), json(200, body)); return getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE); };
const request = async (body, input = WEATHER) => prepareWorkCancelAll(await preview(body), input);
const capture = promise => Object.assign(promise.then(value => ({ value }), error => ({ error })), { captured: true });
async function rejects(promise, check) {
  const { error, value } = await (promise.captured ? promise : capture(promise));
  assert.ok(error instanceof FarmWorkCancelAllError, "FarmWorkCancelAllError여야 함: " + (error ?? JSON.stringify(value)));
  if (check) check(error);
  return error;
}
const throwsCancel = (fn, check) => { let caught; try { fn(); } catch (e) { caught = e; } assert.ok(caught instanceof FarmWorkCancelAllError, "동기 오류: " + caught); if (check) check(caught); return caught; };
const submit = async (body = receiptBody(), r) => { const req = r ?? await request(); fx.on("POST", CANCEL_URL(), typeof body === "function" || body instanceof Response ? body : json(200, body)); return { req, result: cancelAllFarmWork(EMPLOYER.id, req) }; };

describe("preview 조회", () => {
  test("/me → GET preview → /me, same-origin·no-store·redirect=error·신호, Accept만·본문·CSRF 없음, 결과 동결·타이머 정리", async () => {
    const result = await preview();
    assert.deepEqual(flow(fx), ["me", "preview", "me"]);
    const call = previewCalls(fx)[0];
    assert.equal(call.url, "/api/farm/job-postings/1/schedules/11/work-cancellations/preview");
    assert.equal(call.method, "GET");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.ok(call.init.signal instanceof AbortSignal);
    assert.deepEqual(call.init.headers, { Accept: "application/json" });
    assert.equal(call.init.body, undefined);
    assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
    assert.deepEqual([result.confirmedCount, result.alreadyCancelledCount, result.pendingCount, result.items.length], [2, 1, 1, 4]);
    assert.ok(Object.isFrozen(result) && Object.isFrozen(result.items) && Object.isFrozen(result.items[0]));
    assert.equal(clock.timers.size, 0, "20초 제한 타이머 정리");
  });

  test("명단 확인값 대문자 hex는 소문자로 정규화", async () => {
    assert.equal((await preview(previewBody({ targetsVersion: HASH.toUpperCase() }))).targetsVersion, HASH);
  });

  test("OPEN·PAUSED·CLOSED·REMOVED 조회 허용, 0명·기존 취소자만·미선정 포함 명단 허용", async () => {
    for (const recruitmentStatus of ["OPEN", "PAUSED", "CLOSED", "REMOVED"]) assert.equal((await preview(previewBody({ recruitmentStatus }))).recruitmentStatus, recruitmentStatus);
    assert.equal((await preview(previewBody({ items: [] }))).items.length, 0);
    const onlyCancelled = await preview(previewBody({ items: [cancelled(1), cancelled(2), notSelected(3)] }));
    assert.deepEqual([onlyCancelled.confirmedCount, onlyCancelled.alreadyCancelledCount, onlyCancelled.pendingCount], [0, 2, 0]);
    const finished = await preview(previewBody({ items: [confirmed(1, { workStatus: "EARLY_ENDED" }), confirmed(2, { workStatus: "COMPLETED" })] }));
    assert.equal(finished.items.length, 2, "조기 종료·완료도 조회는 허용(확정 단계에서 차단)");
  });

  const broken = {
    "다른 공고 ID": previewBody({ jobPostingId: 2 }),
    "다른 일정 ID": previewBody({ workScheduleId: 12 }),
    "존재하지 않는 날짜": previewBody({ workDate: "2026-02-30" }),
    "알 수 없는 모집 상태": previewBody({ recruitmentStatus: "DRAFT" }),
    "63자리 확인값": previewBody({ targetsVersion: "a".repeat(63) }),
    "확정 인원 불일치": previewBody({ confirmedCount: 3 }),
    "기존 취소 인원 불일치": previewBody({ alreadyCancelledCount: 0 }),
    "대기 인원 불일치": previewBody({ pendingCount: 2 }),
    "음수 인원": previewBody({ items: [], confirmedCount: -1 }),
    "items 배열 아님": previewBody({ items: {} }),
    "지원 ID 중복": previewBody({ items: [confirmed(1), pending(2, { applicationId: 101 })] }),
    "근로자 ID 중복(회차 달라도)": previewBody({ items: [cancelled(1), pending(2, { workerId: 501, applicationRound: 2 })] }),
    "근무 ID 중복": previewBody({ items: [confirmed(1), confirmed(2, { assignmentId: 7001 })] }),
    "근무 있음 + SELECTED 아님": previewBody({ items: [confirmed(1, { applicationStatus: "PENDING" })] }),
    "근무 있음 + 알 수 없는 근무 상태": previewBody({ items: [confirmed(1, { workStatus: "STARTED" })] }),
    "근무 없음 + 상태 불일치": previewBody({ items: [pending(1, { workStatus: "NOT_SELECTED" })] }),
    "근무 없음 + SELECTED": previewBody({ items: [pending(1, { applicationStatus: "SELECTED", workStatus: "SELECTED" })] }),
    "회차 0": previewBody({ items: [pending(1, { applicationRound: 0 })] }),
    "회차 int 초과": previewBody({ items: [pending(1, { applicationRound: 2147483648 })] }),
    "문자열 ID": previewBody({ items: [pending(1, { applicationId: "101" })] }),
  };
  for (const [name, body] of Object.entries(broken)) {
    test("잘못된 preview(" + name + ") → 오류, 결과 미확정 아님", async () => {
      await rejects(preview(body), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    });
  }

  test("preview 200이지만 HTML·JSON 아님 → 오류", async () => {
    fx.on("GET", PREVIEW_URL(), html(200));
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => assert.equal(e.outcomeUnknown, false));
  });
  test("preview 409 WORK_STATE_CONFLICT·404·500 → 코드별 오류, 세션 변경 아님", async () => {
    fx.on("GET", PREVIEW_URL(), json(409, { code: "WORK_STATE_CONFLICT" }));
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.status, 409); assert.equal(e.code, "WORK_STATE_CONFLICT"); assert.match(e.message, /지원·근무 상태가 변경/); assert.equal(e.sessionChanged, false); });
    fx.on("GET", PREVIEW_URL(), json(404, { code: "WORK_SCHEDULE_NOT_FOUND" }));
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.status, 404); assert.match(e.message, /모집 날짜를 찾을 수 없어요/); });
    fx.on("GET", PREVIEW_URL(), json(500, {}));
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.status, 500); assert.equal(e.outcomeUnknown, false); });
  });
  test("preview 401·403 → 세션 변경", async () => {
    for (const status of [401, 403]) {
      fx.on("GET", PREVIEW_URL(), json(status, {}));
      await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.status, status); assert.equal(e.sessionChanged, true); });
    }
  });
  test("요청 전 /me가 다른 고용주·근로자·로그아웃 → preview 요청 자체 없음", async () => {
    for (const who of [OTHER, WORKER, null]) {
      session = who;
      await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => assert.equal(e.sessionChanged, true));
    }
    assert.equal(previewCalls(fx).length, 0);
  });
  test("응답 뒤 /me가 다른 고용주 → 결과 반환하지 않음(세션 변경)", async () => {
    fx.on("GET", PREVIEW_URL(), () => { session = OTHER; return json(200, previewBody()); });
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => assert.equal(e.sessionChanged, true));
  });
  test("/me 500 → 세션 변경 아님(일시 오류)", async () => {
    fx.on("GET", ME_URL, json(500, {}));
    await rejects(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE), e => { assert.equal(e.sessionChanged, false); assert.equal(previewCalls(fx).length, 0); });
  });
  test("잘못된 ID(0·음수·소수)는 요청 없이 거절", async () => {
    for (const [m, p, s] of [[0, 1, 11], [2002, -1, 11], [2002, 1, 1.5]]) await rejects(getWorkCancelAllPreview(m, p, s));
    assert.equal(fx.calls.length, 0);
  });
  test("조회 중 중단 → 오류, 이후 POST 없음", async () => {
    const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    const controller = new AbortController();
    const pendingPreview = capture(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE, controller.signal));
    await flush(6); controller.abort();
    await rejects(pendingPreview, e => assert.equal(e.outcomeUnknown, false));
    assert.equal(cancelCalls(fx).length, 0);
  });
  test("20초 제한 → 중단 오류", async () => {
    const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    const pendingPreview = capture(getWorkCancelAllPreview(EMPLOYER.id, POSTING, SCHEDULE));
    await flush(6); clock.fire(CANCEL_TIMEOUT);
    await rejects(pendingPreview, e => assert.equal(e.outcomeUnknown, false));
  });
});

describe("사유·설명 검증과 요청 준비", () => {
  test("WEATHER+세부 사유, FARM_CIRCUMSTANCES·OTHER+null 허용", async () => {
    for (const weatherReasonCode of ["RAIN", "WIND", "HEAT", "OTHER"]) assert.equal((await request(undefined, { ...WEATHER, weatherReasonCode })).weatherReasonCode, weatherReasonCode);
    for (const reasonCode of ["FARM_CIRCUMSTANCES", "OTHER"]) {
      const r = await request(undefined, { reasonCode, weatherReasonCode: null, reasonDetail: null });
      assert.equal(r.reasonCode, reasonCode); assert.equal(r.weatherReasonCode, null); assert.equal(r.reasonDetail, null);
    }
  });
  const badReasons = {
    "사유 없음": { reasonCode: "", weatherReasonCode: null, reasonDetail: null },
    "알 수 없는 사유": { reasonCode: "SICK", weatherReasonCode: null, reasonDetail: null },
    "WEATHER인데 세부 없음": { reasonCode: "WEATHER", weatherReasonCode: null, reasonDetail: null },
    "WEATHER인데 알 수 없는 세부": { reasonCode: "WEATHER", weatherReasonCode: "SNOW", reasonDetail: null },
    "농장 사정인데 세부 있음": { reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: "RAIN", reasonDetail: null },
    "기타인데 세부 있음": { reasonCode: "OTHER", weatherReasonCode: "OTHER", reasonDetail: null },
    "설명이 문자열 아님": { reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: 5 },
  };
  for (const [name, input] of Object.entries(badReasons)) {
    test("잘못된 사유(" + name + ") → INVALID_REQUEST, 키 생성·요청 없음", async () => {
      const p = await preview(); const before = fx.calls.length;
      throwsCancel(() => prepareWorkCancelAll(p, input), e => { assert.equal(e.code, "INVALID_REQUEST"); assert.equal(e.status, 400); });
      assert.equal(fx.calls.length, before);
    });
  }
  test("설명 정규화: 서버 Character.isWhitespace∪isSpaceChar와 같은 문자만 양 끝 제거, 중간·FEFF·NEL 유지, 빈 값은 null", () => {
    assert.equal(normalizeCancelDetail(null), null);
    assert.equal(normalizeCancelDetail(""), null);
    assert.equal(normalizeCancelDetail(" \t\n\r\u000b\f\u001c\u001f        　"), null);
    assert.equal(normalizeCancelDetail("　 비 와서  취소 \n"), "비 와서  취소");
    assert.equal(normalizeCancelDetail("﻿내용﻿"), "﻿내용﻿", "FEFF는 Java 공백 아님");
    assert.equal(normalizeCancelDetail("\u0085내용\u0085"), "\u0085내용\u0085", "NEL(U+0085)은 Java 공백 아님");
    assert.equal(normalizeCancelDetail("​내용​"), "​내용​", "ZWSP는 Java 공백 아님");
    assert.equal(normalizeCancelDetail("᠎내용"), "᠎내용", "U+180E는 현재 Java 공백 아님");
  });
  test("설명 길이: 정리 후 500 코드 포인트까지(이모지 500개·앞뒤 공백 포함 허용), 501은 REASON_DETAIL_TOO_LONG", async () => {
    const emoji500 = "🌧".repeat(500);
    assert.equal(emoji500.length, 1000, "UTF-16 길이는 1000");
    const ok = await request(undefined, { ...WEATHER, reasonDetail: "  " + emoji500 + "　\n" });
    assert.equal(ok.reasonDetail, emoji500);
    assert.equal((await request(undefined, { ...WEATHER, reasonDetail: "가".repeat(500) })).reasonDetail.length, 500);
    const p = await preview();
    throwsCancel(() => prepareWorkCancelAll(p, { ...WEATHER, reasonDetail: "🌧".repeat(501) }), e => { assert.equal(e.code, "REASON_DETAIL_TOO_LONG"); assert.equal(e.status, 400); });
    throwsCancel(() => prepareWorkCancelAll(p, { ...WEATHER, reasonDetail: "가".repeat(499) + "🌧🌧" }), e => assert.equal(e.code, "REASON_DETAIL_TOO_LONG"));
    assert.equal((await request(undefined, { ...WEATHER, reasonDetail: "  　 " })).reasonDetail, null, "공백만이면 null");
  });
  test("요청 스냅샷: UUID v4 새 키(준비마다 다름), 확인값·인원·CONFIRMED 근무 ID만 오름차순, 동결", async () => {
    const p = await preview(previewBody({ items: [confirmed(9, { assignmentId: 7009 }), cancelled(3), confirmed(1), pending(4)] }));
    const a = prepareWorkCancelAll(p, WEATHER), b = prepareWorkCancelAll(p, WEATHER);
    assert.match(a.idempotencyKey, UUID_V4); assert.notEqual(a.idempotencyKey, b.idempotencyKey);
    assert.equal(a.expectedTargetsVersion, HASH);
    assert.deepEqual([...a.assignmentIds], [7001, 7009], "CONFIRMED만, 기존 취소(7003) 제외, 오름차순");
    assert.deepEqual([a.confirmedCount, a.alreadyCancelledCount, a.pendingCount, a.workDate, a.recruitmentStatus], [2, 1, 1, WORK_DATE, "OPEN"]);
    assert.ok(Object.isFrozen(a) && Object.isFrozen(a.assignmentIds));
  });
  test("PAUSED·CLOSED·0명·기존 취소자만도 요청 준비 가능", async () => {
    for (const recruitmentStatus of ["PAUSED", "CLOSED"]) assert.equal((await request(previewBody({ recruitmentStatus }))).recruitmentStatus, recruitmentStatus);
    assert.equal((await request(previewBody({ items: [] }))).assignmentIds.length, 0);
    assert.equal((await request(previewBody({ items: [cancelled(1)] }))).confirmedCount, 0);
  });
  test("REMOVED·조기 종료·완료가 있으면 준비 거절(요청 없음)", async () => {
    const removed = await preview(previewBody({ recruitmentStatus: "REMOVED" }));
    throwsCancel(() => prepareWorkCancelAll(removed, WEATHER), e => assert.equal(e.code, "RECRUITMENT_CANCELLED"));
    for (const workStatus of ["EARLY_ENDED", "COMPLETED"]) {
      const p = await preview(previewBody({ items: [confirmed(1), confirmed(2, { workStatus })] }));
      throwsCancel(() => prepareWorkCancelAll(p, WEATHER), e => assert.equal(e.code, "WORK_ALREADY_FINISHED"));
    }
    assert.equal(cancelCalls(fx).length, 0);
  });
  test("시작 여부는 단말 시계로 막지 않음: 아주 먼 미래 시계에서도 준비·전송 가능", async () => {
    const realNow = Date.now; Date.now = () => Date.parse("2099-01-01T00:00:00Z");
    try {
      const { result } = await submit();
      assert.equal((await result).newlyCancelledCount, 2);
    } finally { Date.now = realNow; }
  });
  test("변조된 스냅샷(인원·근무 ID 불일치, 키 형식, REMOVED)은 cancelAllFarmWork에서 요청 없이 거절", async () => {
    const r = await request(); const before = fx.calls.length;
    for (const bad of [{ ...r, assignmentIds: [7001] }, { ...r, confirmedCount: 3 }, { ...r, idempotencyKey: "not-a-uuid" }, { ...r, recruitmentStatus: "REMOVED" },
      { ...r, assignmentIds: [7001, 7001] }, { ...r, expectedTargetsVersion: "x" }, { ...r, reasonCode: "WEATHER", weatherReasonCode: null }]) {
      // cancelAllFarmWork는 async 함수가 아니어서 스냅샷 검사 실패를 동기로 던진다(훅은 await·try 안에서 호출하므로 같은 경로로 잡힌다. OBSERVATIONS 참고).
      let outcome;
      try { outcome = capture(cancelAllFarmWork(EMPLOYER.id, bad)); } catch (e) { outcome = Promise.resolve({ error: e }); outcome.captured = true; }
      await rejects(outcome, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.code, "INVALID_REQUEST"); });
    }
    assert.equal(fx.calls.length, before);
  });
});

describe("POST 전송", () => {
  test("/me → CSRF → /me → POST → /me, 헤더·본문 4필드만(고용주·대상·인원·시각 없음), 결과 동결·대조", async () => {
    const { req, result } = await submit();
    const value = await result;
    assert.deepEqual(flow(fx), ["me", "preview", "me", "me", "csrf", "me", "POST", "me"], "preview 흐름 뒤 POST 흐름");
    const call = cancelCalls(fx)[0];
    assert.equal(call.url, "/api/farm/job-postings/1/schedules/11/work-cancellations");
    assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error");
    assert.deepEqual(Object.keys(call.init.headers).sort(), ["Accept", "Content-Type", "Idempotency-Key", "X-CSRF-TOKEN"].sort());
    assert.equal(headerOf(call, "X-CSRF-TOKEN"), CSRF.token); assert.equal(headerOf(call, "Content-Type"), "application/json");
    assert.equal(keyOf(call), req.idempotencyKey); assert.match(keyOf(call), UUID_V4);
    assert.deepEqual(bodyOf(call), { expectedTargetsVersion: HASH, reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가" });
    assert.ok(!call.url.includes(req.idempotencyKey) && !call.url.includes("?"), "URL에 키·사유 없음");
    assert.deepEqual([value.newlyCancelledCount, value.alreadyCancelledCount, value.notSelectedCount, value.items.map(x => x.assignmentId)], [2, 1, 1, [7001, 7002]]);
    assert.ok(Object.isFrozen(value) && Object.isFrozen(value.items) && Object.isFrozen(value.items[0]));
    assert.equal(clock.timers.size, 0);
  });
  test("설명 null·FARM_CIRCUMSTANCES는 weatherReasonCode·reasonDetail을 null로 전송", async () => {
    const r = await request(undefined, { reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: " \n " });
    const { result } = await submit(undefined, r); await result;
    assert.deepEqual(bodyOf(cancelCalls(fx)[0]), { expectedTargetsVersion: HASH, reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: null });
  });
  test("0명(새 취소 0·기존 취소만) 성공", async () => {
    const r = await request(previewBody({ items: [cancelled(1), cancelled(2)] }));
    const { result } = await submit(receiptBody({ items: [], alreadyCancelledCount: 2, notSelectedCount: 0 }), r);
    const value = await result; assert.deepEqual([value.newlyCancelledCount, value.alreadyCancelledCount, value.items.length], [0, 2, 0]);
  });
  test("X-XSRF-TOKEN 헤더 이름도 허용", async () => {
    fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-XSRF-TOKEN" }));
    const { result } = await submit(); await result;
    assert.equal(headerOf(cancelCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
  for (const [name, reply] of [["다른 헤더 이름", json(200, { ...CSRF, headerName: "X-Custom-Token" })], ["공백 토큰", json(200, { ...CSRF, token: "   " })],
    ["CSRF 403", json(403, {})], ["CSRF 500", json(500, {})]]) {
    test("CSRF 이상(" + name + ") → POST 없음, 결과 미확정 아님", async () => {
      const r = await request(); fx.on("GET", CSRF_URL, reply);
      await rejects(cancelAllFarmWork(EMPLOYER.id, r), e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
      assert.equal(cancelCalls(fx).length, 0);
    });
  }
  test("CSRF 뒤 /me가 다른 고용주 → POST 없음(세션 변경)", async () => {
    const r = await request();
    fx.on("GET", CSRF_URL, () => { session = OTHER; return json(200, CSRF); });
    await rejects(cancelAllFarmWork(EMPLOYER.id, r), e => { assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
    assert.equal(cancelCalls(fx).length, 0);
  });
  test("CSRF 조회 중 중단 → POST 없음, 전송 전 중단은 미확정 아님", async () => {
    const r = await request(); const reply = deferred(); fx.on("GET", CSRF_URL, reply.promise);
    const controller = new AbortController(); let sent = false;
    const p = capture(cancelAllFarmWork(EMPLOYER.id, r, controller.signal, () => { sent = true; }));
    await flush(8); controller.abort();
    await rejects(p, e => { assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, false); });
    assert.equal(sent, false); assert.equal(cancelCalls(fx).length, 0);
  });
  test("전송 뒤 중단·통신 실패·20초 제한 → 결과 미확정(requestSent), onSent 1회", async () => {
    for (const mode of ["abort", "network", "timeout"]) {
      const r = await request(); const reply = deferred();
      fx.on("POST", CANCEL_URL(), mode === "network" ? new TypeError("Failed to fetch") : reply.promise);
      const controller = new AbortController(); let sent = 0;
      const p = capture(cancelAllFarmWork(EMPLOYER.id, r, controller.signal, () => { sent++; }));
      await flush(12);
      if (mode === "abort") controller.abort(); if (mode === "timeout") clock.fire(CANCEL_TIMEOUT);
      await rejects(p, e => { assert.equal(e.outcomeUnknown, true, mode); assert.equal(e.requestSent, true); });
      assert.equal(sent, 1, mode);
    }
  });
  for (const status of [500, 502, 503]) {
    test("POST " + status + " → 결과 미확정", async () => {
      const { result } = await submit(json(status, {}));
      await rejects(result, e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.status, status); });
    });
  }
  const codes = ["WORK_CANCELLATION_TARGETS_CHANGED", "IDEMPOTENCY_KEY_CONFLICT", "RECRUITMENT_CANCELLED", "SCHEDULE_NOT_CANCELLABLE", "WORK_STATE_CONFLICT",
    "WORK_ALREADY_STARTED", "WORK_ALREADY_FINISHED"];
  for (const code of codes) {
    test("POST 409 " + code + " → 명확한 거절(미확정 아님), 코드 보존·안내", async () => {
      const { result } = await submit(json(409, { code }));
      await rejects(result, e => { assert.equal(e.status, 409); assert.equal(e.code, code); assert.equal(e.outcomeUnknown, false); assert.equal(e.requestSent, true); assert.ok(!/요청이 거절됐어요/.test(e.message), "코드별 안내"); });
    });
  }
  test("POST 400 REASON_DETAIL_TOO_LONG·INVALID_REQUEST, 404, 415 → 거절(미확정 아님)", async () => {
    for (const [status, body] of [[400, { code: "REASON_DETAIL_TOO_LONG" }], [400, { code: "INVALID_REQUEST" }], [404, { code: "JOB_POSTING_NOT_FOUND" }], [415, {}]]) {
      const { result } = await submit(json(status, body));
      await rejects(result, e => { assert.equal(e.status, status); assert.equal(e.outcomeUnknown, false); });
    }
  });
  test("POST 409 본문이 JSON이 아니어도 거절로 처리(미확정 아님)", async () => {
    const { result } = await submit(html(409));
    await rejects(result, e => { assert.equal(e.status, 409); assert.equal(e.code, null); assert.equal(e.outcomeUnknown, false); });
  });
  test("POST 401·403 → 세션 변경, 미확정 아님", async () => {
    for (const status of [401, 403]) {
      const { result } = await submit(json(status, {}));
      await rejects(result, e => { assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
    }
  });
  test("POST 200 뒤 /me가 다른 고용주 → 성공으로 표시하지 않음(미확정+세션 변경)", async () => {
    const { result } = await submit(() => { session = OTHER; return json(200, receiptBody()); });
    await rejects(result, e => { assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, true); });
  });
  test("POST 200 뒤 /me 500 → 미확정(성공 표시 안 함)", async () => {
    const { result } = await submit(() => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); });
    await rejects(result, e => assert.equal(e.outcomeUnknown, true));
  });

  const badReceipts = {
    "HTML 200": null,
    "모집 상태 OPEN": receiptBody({ recruitmentStatus: "OPEN" }),
    "다른 일정": receiptBody({ workScheduleId: 12 }),
    "새 취소 인원 불일치": receiptBody({ newlyCancelledCount: 3 }),
    "기존 취소 인원 불일치": receiptBody({ alreadyCancelledCount: 0 }),
    "미선정 인원 불일치": receiptBody({ notSelectedCount: 2 }),
    "대상 ID 순서 다름": receiptBody({ items: [changeItem(7002, 1), changeItem(7001, 2)] }),
    "대상 ID 다름": receiptBody({ items: [changeItem(7001, 1), changeItem(7003, 2)] }),
    "변경 ID 중복": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 1)] }),
    "변경 유형 EARLY_ENDED": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { changeType: "EARLY_ENDED" })] }),
    "버전 0": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { sourceVersion: "0" })] }),
    "버전 앞자리 0": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { sourceVersion: "02" })] }),
    "버전 숫자형": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { sourceVersion: 2 })] }),
    "버전 long 초과": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { sourceVersion: "9223372036854775808" })] }),
    "시각 불일치": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { updatedAt: "2026-12-02T00:30:01.123456Z" })] }),
    "시각 오프셋 없음": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { effectiveAt: "2026-12-02T00:30:00", recordedAt: "2026-12-02T00:30:00", updatedAt: "2026-12-02T00:30:00" })] }),
    "시각 7자리 소수": receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { effectiveAt: "2026-12-02T00:30:00.1234567Z", recordedAt: "2026-12-02T00:30:00.1234567Z", updatedAt: "2026-12-02T00:30:00.1234567Z" })] }),
    "항목 수 부족": receiptBody({ items: [changeItem(7001, 1)], newlyCancelledCount: 2 }),
  };
  for (const [name, body] of Object.entries(badReceipts)) {
    test("잘못된 성공 응답(" + name + ") → 성공 아님, 결과 미확정", async () => {
      const { result } = await submit(body === null ? html(200) : json(200, body));
      await rejects(result, e => { assert.equal(e.outcomeUnknown, true); assert.equal(e.requestSent, true); assert.match(e.message, /확정되지 않았어요/); });
    });
  }
  test("서버 형식 시각(+09:00 오프셋·소수 없음·마이크로초) 허용", async () => {
    for (const time of ["2026-12-02T09:30:00+09:00", "2026-12-02T00:30:00Z", "2026-12-02T00:30:00.5Z"]) {
      const { result } = await submit(receiptBody({ items: [changeItem(7001, 1), changeItem(7002, 2, { effectiveAt: time, recordedAt: time, updatedAt: time })] }));
      assert.equal((await result).items[1].effectiveAt, time);
    }
  });
  test("같은 요청 스냅샷으로 두 번 보내면 같은 키·같은 본문(최초·동일 재요청 모두 200)", async () => {
    const r = await request();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())).on("POST", CANCEL_URL(), json(200, receiptBody()));
    const a = await cancelAllFarmWork(EMPLOYER.id, r), b = await cancelAllFarmWork(EMPLOYER.id, r);
    const [c1, c2] = cancelCalls(fx);
    assert.equal(keyOf(c1), keyOf(c2)); assert.equal(c1.init.body, c2.init.body);
    assert.deepEqual(a, b);
  });
});
