// farmJobApi.ts 단위 테스트. fetch·/me·타이머는 모두 모의이며 실제 농업 서버·DB로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { AUTH_TIMEOUT, EMPLOYER, WORKER, deferred, empty, flush, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail, detailSchedule, jobCalls, meAlways, nonGet, page, posting, range, recruitingSchedule } from "./farm-job-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmJobApi.ts");
const { FarmJobApiError, getFarmPosting, getFarmPostings, isFarmJobSessionError } = api;

let fx, clock;
beforeEach(() => { fx = installFetch(); clock = installTimers(); });
afterEach(() => clock.restore());

async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const INVALID = /공고 응답을 확인할 수 없어요/;

describe("요청 형식", () => {
  test("목록: /me → GET /api/farm/job-postings?page=0&size=20 → /me, same-origin·no-store·redirect=error, 본문·CSRF 없음", async () => {
    meAlways(fx).on("GET", LIST_URL(), json(200, page([posting(1)])));
    const result = await getFarmPostings(WORKER.id);
    assert.equal(result.jobPostings.length, 1);
    assert.deepEqual(fx.calls.map(c => c.method + " " + c.url), ["GET " + ME_URL, "GET " + LIST_URL(), "GET " + ME_URL]);
    const call = jobCalls(fx)[0];
    assert.equal(call.init.method, "GET");
    assert.equal(call.init.credentials, "same-origin");
    assert.equal(call.init.cache, "no-store");
    assert.equal(call.init.redirect, "error");
    assert.equal(call.init.body, undefined);
    // 갱신(2026-12-01 PR P2-1 조회 계약): 이전 기대 ["accept"]. 새 웹은 실제 null을 받는 버전 2 계약 헤더를 함께 보낸다. 그 밖의 헤더(CSRF 등)가 없다는 목적은 유지.
    assert.deepEqual(Object.keys(call.init.headers).map(k => k.toLowerCase()), ["accept", "x-farm-posting-contract"]);
    assert.equal(call.init.headers["X-Farm-Posting-Contract"], "2");
    assert.ok(!fx.calls.some(c => c.url.includes("/csrf")), "CSRF 발급 없음");
    assert.deepEqual(nonGet(fx), []);
    assert.ok(!JSON.stringify(fx.calls.map(c => c.init)).match(/token|authorization|cookie/i), "토큰·쿠키 헤더 전송 없음");
  });

  test("상세: GET /api/farm/job-postings/{id}, 같은 옵션, 전후 /me", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)));
    const result = await getFarmPosting(WORKER.id, 7);
    assert.equal(result.jobPostingId, 7);
    assert.deepEqual(fx.calls.map(c => c.url), [ME_URL, DETAIL_URL(7), ME_URL]);
    const call = jobCalls(fx)[0];
    assert.deepEqual([call.init.method, call.init.credentials, call.init.cache], ["GET", "same-origin", "no-store"]);
    assert.deepEqual(nonGet(fx), []);
  });

  test("page·size 지정 시 그 값으로 요청하고 응답의 page·size와 대조", async () => {
    meAlways(fx).on("GET", LIST_URL(3, 5), json(200, page([posting(1)], { page: 3, size: 5 })));
    const result = await getFarmPostings(WORKER.id, 3, 5);
    assert.deepEqual([result.page, result.size, result.hasNext], [3, 5, false]);
  });
});

describe("입력값 거절(요청 없음)", () => {
  for (const [label, run, status] of [
    ["page -1", () => getFarmPostings(WORKER.id, -1), 400], ["page 1.5", () => getFarmPostings(WORKER.id, 1.5), 400],
    ["page NaN", () => getFarmPostings(WORKER.id, Number.NaN), 400], ["size 0", () => getFarmPostings(WORKER.id, 0, 0), 400],
    ["size 101", () => getFarmPostings(WORKER.id, 0, 101), 400], ["size 2.5", () => getFarmPostings(WORKER.id, 0, 2.5), 400],
    ["공고 ID 0", () => getFarmPosting(WORKER.id, 0), 400], ["공고 ID -3", () => getFarmPosting(WORKER.id, -3), 400],
    ["공고 ID 1.5", () => getFarmPosting(WORKER.id, 1.5), 400], ["공고 ID 문자열", () => getFarmPosting(WORKER.id, "7"), 400],
    ["공고 ID 2^53", () => getFarmPosting(WORKER.id, 2 ** 53), 400],
    ["회원 ID 0", () => getFarmPostings(0), 401], ["회원 ID null", () => getFarmPosting(null, 7), 401],
  ]) {
    test(label, async () => {
      const error = await rejects(run());
      assert.ok(error instanceof FarmJobApiError);
      assert.equal(error.status, status);
      assert.equal(fx.calls.length, 0, "fetch 호출 없음");
    });
  }
});

describe("세션 확인", () => {
  test("요청 전 /me 401 → 401 세션 오류, 공고 요청 없음", async () => {
    fx.on("GET", ME_URL, empty(401));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.equal(error.status, 401);
    assert.ok(isFarmJobSessionError(error));
    assert.equal(jobCalls(fx).length, 0);
  });
  test("요청 전 /me가 다른 회원 → sessionChanged, 공고 요청 없음", async () => {
    fx.on("GET", ME_URL, json(200, { ...WORKER, id: 1002 }));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.equal(error.sessionChanged, true);
    assert.ok(isFarmJobSessionError(error));
    assert.equal(jobCalls(fx).length, 0);
  });
  test("요청 전 /me가 같은 ID의 고용주 역할 → sessionChanged", async () => {
    fx.on("GET", ME_URL, json(200, { ...EMPLOYER, id: WORKER.id }));
    const error = await rejects(getFarmPosting(WORKER.id, 7));
    assert.equal(error.sessionChanged, true);
    assert.equal(jobCalls(fx).length, 0);
  });
  for (const [label, after] of [["만료(401)", empty(401)], ["다른 근로자", json(200, { ...WORKER, id: 1002 })], ["고용주로 변경", json(200, { ...EMPLOYER, id: WORKER.id })]]) {
    test(`응답 후 /me ${label} → 받은 목록을 반환하지 않고 세션 오류`, async () => {
      fx.on("GET", ME_URL, json(200, WORKER)).on("GET", LIST_URL(), json(200, page([posting(1)]))).on("GET", ME_URL, after);
      const error = await rejects(getFarmPostings(WORKER.id));
      assert.ok(error instanceof FarmJobApiError);
      assert.ok(isFarmJobSessionError(error));
    });
  }
  test("/me 서버 오류(500)는 FarmJobApiError(500)로 변환", async () => {
    fx.on("GET", ME_URL, json(500, {}));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.ok(error instanceof FarmJobApiError);
    assert.equal(error.status, 500);
    assert.equal(isFarmJobSessionError(error), false);
  });
});

describe("HTTP·네트워크 오류", () => {
  for (const [status, pattern, session] of [
    [401, /로그인이 만료/, true], [403, /근로자 계정으로/, true], [404, /공고를 찾을 수 없어요/, false],
    [500, /불러오지 못했어요/, false], [503, /불러오지 못했어요/, false], [400, /불러오지 못했어요/, false],
  ]) {
    test(`공고 응답 ${status} → 상태·안내 유지, 세션 오류 여부 ${session}`, async () => {
      meAlways(fx).on("GET", DETAIL_URL(7), json(status, { code: "X", message: "서버 원문" }));
      const error = await rejects(getFarmPosting(WORKER.id, 7));
      assert.equal(error.status, status);
      assert.match(error.message, pattern);
      assert.equal(isFarmJobSessionError(error), session);
      assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1, "실패 응답 뒤 /me 재확인 없이 종료");
    });
  }
  test("네트워크 오류(fetch TypeError) → 연결 실패 안내", async () => {
    meAlways(fx).on("GET", LIST_URL(), new TypeError("Failed to fetch"));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.ok(error instanceof FarmJobApiError);
    assert.match(error.message, /연결하지 못했어요/);
    assert.equal(error.status, null);
  });
  test("비JSON(text/html 200) → 형식 오류, 본문 사용 안 함", async () => {
    meAlways(fx).on("GET", LIST_URL(), html(200));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.match(error.message, INVALID);
  });
  test("Content-Type 없는 200 → 형식 오류", async () => {
    meAlways(fx).on("GET", LIST_URL(), new Response(JSON.stringify(page([posting(1)])), { status: 200 }));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.match(error.message, INVALID);
  });
  test("깨진 JSON → FarmJobApiError로 거절(결과 없음)", async () => {
    meAlways(fx).on("GET", LIST_URL(), new Response("{\"jobPostings\":[", { status: 200, headers: { "Content-Type": "application/json" } }));
    const error = await rejects(getFarmPostings(WORKER.id));
    assert.ok(error instanceof FarmJobApiError);
    assert.match(error.message, INVALID);
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1, "본문 실패 뒤 /me 재확인 없음");
  });
  test("시간 초과: 15초 타이머가 공고 요청을 중단하고 FarmJobApiError로 거절", async () => {
    const pending = deferred();
    meAlways(fx).on("GET", LIST_URL(), pending.promise);
    const promise = getFarmPostings(WORKER.id);
    await flush();
    assert.ok(clock.delays().includes(AUTH_TIMEOUT), "15초 제한 설정");
    clock.fire(AUTH_TIMEOUT);
    const error = await rejects(promise);
    assert.ok(error instanceof FarmJobApiError);
    assert.equal(jobCalls(fx)[0].signal.aborted, true, "공고 요청 신호 중단");
    assert.match(error.message, /요청 시간이 초과됐어요/);
  });
  test("시간 초과(본문 대기 중) → 거절, 이후 /me 재확인 없음", async () => {
    meAlways(fx).on("GET", LIST_URL(), call => stalledBody(call.signal));
    const promise = getFarmPostings(WORKER.id);
    await flush();
    clock.fire(AUTH_TIMEOUT);
    const error = await rejects(promise);
    assert.ok(error instanceof FarmJobApiError);
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1);
    assert.match(error.message, /요청 시간이 초과됐어요/);
  });
  test("성공 후 타이머 정리", async () => {
    meAlways(fx).on("GET", LIST_URL(), json(200, page([])));
    await getFarmPostings(WORKER.id);
    assert.equal(clock.timers.size, 0);
  });
});

describe("호출자 중단", () => {
  test("응답 본문 대기 중 중단 → 거절, 결과 반환·두 번째 /me 없음", async () => {
    meAlways(fx).on("GET", LIST_URL(), call => stalledBody(call.signal));
    const controller = new AbortController();
    const promise = getFarmPostings(WORKER.id, 0, 20, controller.signal);
    await flush();
    controller.abort();
    const error = await rejects(promise);
    assert.equal(error.name, "AbortError");
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1);
  });
  test("공고 응답 대기 중 중단 → 공고 요청 신호도 중단", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), deferred().promise);
    const controller = new AbortController();
    const promise = getFarmPosting(WORKER.id, 7, controller.signal);
    await flush();
    controller.abort();
    await rejects(promise);
    assert.equal(jobCalls(fx)[0].signal.aborted, true);
  });
  test("이미 중단된 신호 → 공고 요청 없음", async () => {
    meAlways(fx);
    const controller = new AbortController(); controller.abort();
    await rejects(getFarmPostings(WORKER.id, 0, 20, controller.signal));
    assert.equal(jobCalls(fx).length, 0);
  });
});

describe("목록 응답 검증", () => {
  const mutate = fn => { const body = page([posting(1), posting(2)]); fn(body); return body; };
  const cases = [
    ["본문이 배열", () => [posting(1)]],
    ["page 불일치", () => mutate(b => { b.page = 1; })],
    ["size 불일치", () => mutate(b => { b.size = 10; })],
    ["hasNext 문자열", () => mutate(b => { b.hasNext = "false"; })],
    ["jobPostings 없음", () => mutate(b => { delete b.jobPostings; })],
    ["항목 수 > size", () => page(range(1, 21))],
    ["hasNext=true인데 빈 목록", () => page([], { hasNext: true })],
    ["중복 공고 ID", () => page([posting(1), posting(1, { title: "중복" })])],
    ["공고 ID 0", () => mutate(b => { b.jobPostings[0].jobPostingId = 0; })],
    ["공고 ID 문자열", () => mutate(b => { b.jobPostings[0].jobPostingId = "1"; })],
    ["공고 ID 소수", () => mutate(b => { b.jobPostings[0].jobPostingId = 1.5; })],
    ["제목 없음", () => mutate(b => { delete b.jobPostings[0].title; })],
    ["cropName 숫자", () => mutate(b => { b.jobPostings[0].cropName = 3; })],
    ["정원 0", () => mutate(b => { b.jobPostings[0].headcount = 0; })],
    ["일급 소수", () => mutate(b => { b.jobPostings[0].dailyWage = 1000.5; })],
    ["일급 문자열", () => mutate(b => { b.jobPostings[0].dailyWage = "120000"; })],
    ["위도 91", () => mutate(b => { b.jobPostings[0].latitude = 91; })],
    ["경도 -181", () => mutate(b => { b.jobPostings[0].longitude = -181; })],
    ["위도만 null", () => mutate(b => { b.jobPostings[0].latitude = null; })],
    ["좌표 문자열", () => mutate(b => { b.jobPostings[0].latitude = "37.2"; })],
    ["작업군 허용값 외", () => mutate(b => { b.jobPostings[0].workGroupId = "UNKNOWN"; })],
    ["존재하지 않는 날짜(2026-02-30)", () => mutate(b => { b.jobPostings[0].recruitingWorkDates[0] = "2026-02-30"; b.jobPostings[0].recruitingSchedules[0].workDate = "2026-02-30"; })],
    ["날짜 형식(2026/12/07)", () => mutate(b => { b.jobPostings[0].recruitingWorkDates[0] = "2026/12/07"; })],
    ["모집 날짜 빈 배열", () => mutate(b => { b.jobPostings[0].recruitingWorkDates = []; b.jobPostings[0].recruitingSchedules = []; })],
    ["모집 날짜 중복", () => mutate(b => { b.jobPostings[0].recruitingWorkDates = ["2026-12-07", "2026-12-07"]; b.jobPostings[0].recruitingSchedules[1].workDate = "2026-12-07"; })],
    ["일정 수와 날짜 수 불일치", () => mutate(b => { b.jobPostings[0].recruitingSchedules.pop(); })],
    ["일정 날짜가 모집 날짜에 없음", () => mutate(b => { b.jobPostings[0].recruitingSchedules[1].workDate = "2026-12-10"; })],
    ["중복 일정 ID", () => mutate(b => { b.jobPostings[0].recruitingSchedules[1].workScheduleId = b.jobPostings[0].recruitingSchedules[0].workScheduleId; })],
    ["일정 ID 0", () => mutate(b => { b.jobPostings[0].recruitingSchedules[0].workScheduleId = 0; })],
    ["확정 인원 음수", () => mutate(b => { b.jobPostings[0].recruitingSchedules[0].confirmedCount = -1; })],
    ["canApply=true인데 남은 자리 0", () => mutate(b => { Object.assign(b.jobPostings[0].recruitingSchedules[0], { remainingSlots: 0 }); })],
    ["canApply=true인데 사유 있음", () => mutate(b => { b.jobPostings[0].recruitingSchedules[0].unavailableReason = "CAPACITY_FULL"; })],
    ["canApply=false인데 사유 null", () => mutate(b => { b.jobPostings[0].recruitingSchedules[0].canApply = false; })],
    ["canApply 문자열", () => mutate(b => { b.jobPostings[0].recruitingSchedules[0].canApply = "true"; })],
  ];
  for (const [label, body] of cases) {
    test(label + " → 형식 오류", async () => {
      meAlways(fx).on("GET", LIST_URL(), json(200, body()));
      const error = await rejects(getFarmPostings(WORKER.id));
      assert.ok(error instanceof FarmJobApiError);
      assert.match(error.message, INVALID);
    });
  }
  test("workGroupId null·누락인 기존 공고 → 조회 가능, null로 정규화", async () => {
    const missing = posting(2); delete missing.workGroupId;
    meAlways(fx).on("GET", LIST_URL(), json(200, page([posting(1, { workGroupId: null }), missing])));
    const result = await getFarmPostings(WORKER.id);
    assert.deepEqual(result.jobPostings.map(p => p.workGroupId), [null, null]);
  });
  test("정원 충족·이미 지원 날짜(canApply=false+사유), 좌표 없음, 이름 null 허용", async () => {
    const full = posting(1, {
      cropName: null, workTypeName: null, latitude: null, longitude: null,
      recruitingSchedules: [recruitingSchedule(11, "2026-12-07", { confirmedCount: 3, remainingSlots: 0, canApply: false, unavailableReason: "CAPACITY_FULL" }),
        recruitingSchedule(12, "2026-12-09", { canApply: false, unavailableReason: "ALREADY_APPLIED" })],
    });
    meAlways(fx).on("GET", LIST_URL(), json(200, page([full], { hasNext: true })));
    const result = await getFarmPostings(WORKER.id);
    assert.equal(result.jobPostings.length, 1);
    assert.equal(result.hasNext, true);
    assert.deepEqual(result.jobPostings[0].recruitingSchedules.map(s => s.unavailableReason), ["CAPACITY_FULL", "ALREADY_APPLIED"]);
  });
  test("빈 목록 + hasNext=false → 정상", async () => {
    meAlways(fx).on("GET", LIST_URL(), json(200, page([])));
    assert.deepEqual(await getFarmPostings(WORKER.id), { jobPostings: [], page: 0, size: 20, hasNext: false });
  });
});

describe("상세 응답 검증", () => {
  const mutate = fn => { const body = detail(7); fn(body); return body; };
  const cases = [
    ["요청 ID와 응답 ID 불일치", () => detail(8)],
    ["description 없음", () => mutate(b => { delete b.description; })],
    ["timeZone 빈 문자열", () => mutate(b => { b.timeZone = ""; })],
    ["schedules 없음", () => mutate(b => { delete b.schedules; })],
    ["시작 시각 25시", () => mutate(b => { b.schedules[0].plannedStartAt = "2026-12-07T25:00:00"; })],
    ["시작 시각 형식(공백 구분)", () => mutate(b => { b.schedules[0].plannedStartAt = "2026-12-07 09:00:00"; })],
    ["시작 시각에 오프셋", () => mutate(b => { b.schedules[0].plannedStartAt = "2026-12-07T09:00:00+09:00"; })],
    ["시작 날짜 ≠ workDate", () => mutate(b => { b.schedules[0].plannedStartAt = "2026-12-08T09:00:00"; })],
    ["휴게 시작만 있음", () => mutate(b => { b.schedules[0].breakEndAt = null; })],
    ["모집 상태 허용값 외", () => mutate(b => { b.schedules[0].status = "DRAFT"; })],
    ["PAUSED인데 canApply=true", () => mutate(b => { b.schedules[0].status = "PAUSED"; })],
    ["조건 버전 0", () => mutate(b => { b.schedules[0].termsVersion = 0; })],
    ["중복 일정 ID", () => mutate(b => { b.schedules[1].workScheduleId = b.schedules[0].workScheduleId; })],
    ["canApply=false인데 사유 null", () => mutate(b => { b.schedules[0].canApply = false; })],
    ["남은 자리 소수", () => mutate(b => { b.schedules[0].remainingSlots = 1.5; })],
  ];
  for (const [label, body] of cases) {
    test(label + " → 형식 오류", async () => {
      meAlways(fx).on("GET", DETAIL_URL(7), json(200, body()));
      const error = await rejects(getFarmPosting(WORKER.id, 7));
      assert.match(error.message, INVALID);
    });
  }
  test("정상 상세: 날짜별 시간·휴게 없음·상태·알 수 없는 사유 문자열·workGroupId null 허용", async () => {
    const body = detail(7, { workGroupId: null });
    body.schedules.push(detailSchedule(73, "2026-12-11", { status: "CLOSED", canApply: false, unavailableReason: "SOMETHING_NEW" }));
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, body));
    const result = await getFarmPosting(WORKER.id, 7);
    assert.equal(result.workGroupId, null);
    assert.deepEqual(result.schedules.map(s => [s.plannedStartAt, s.breakStartAt, s.status]), [
      ["2026-12-07T09:00:00", "2026-12-07T12:00:00", "OPEN"], ["2026-12-09T10:00:00", null, "OPEN"], ["2026-12-11T09:00:00", "2026-12-11T12:00:00", "CLOSED"]]);
    assert.equal(result.timeZone, "GMT+9");
  });
  test("초 생략(HH:mm)·소수 초 시각 허용, workGroupId 누락 → null", async () => {
    const body = detail(7); delete body.workGroupId;
    body.schedules[0].plannedStartAt = "2026-12-07T09:00"; body.schedules[0].plannedEndAt = "2026-12-07T17:00:00.5";
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, body));
    const result = await getFarmPosting(WORKER.id, 7);
    assert.equal(result.workGroupId, null);
  });
  test("일정이 하나도 없는 상세 → 정상(빈 배열)", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [] })));
    assert.deepEqual((await getFarmPosting(WORKER.id, 7)).schedules, []);
  });
});

describe("서버 시작 상태 파싱", () => {
  for (const beforeStart of [true, false]) {
    test("beforeStart " + beforeStart + " 보존", async () => {
      meAlways(fx).on("GET", DETAIL_URL(1), json(200, detail(1, { schedules: [detailSchedule(101, "2026-12-10", { beforeStart })] })));
      assert.equal((await getFarmPosting(WORKER.id, 1)).schedules[0].beforeStart, beforeStart);
    });
  }
  test("시작 상태가 문자열이면 거절", async () => {
    meAlways(fx).on("GET", DETAIL_URL(1), json(200, detail(1, { schedules: [detailSchedule(101, "2026-12-10", { beforeStart: "true" })] })));
    await assert.rejects(getFarmPosting(WORKER.id, 1));
  });
});

// PR #85 재검증 보완(검증자 추가, 2026-12-02): beforeStart의 null·숫자 거절과 이전 서버 응답(필드 누락) 허용.
describe("서버 시작 상태 파싱 보완(검증자)", () => {
  for (const [name, value] of [["null", null], ["숫자 1", 1], ["숫자 0", 0]]) {
    test("beforeStart " + name + "이면 거절", async () => {
      meAlways(fx).on("GET", DETAIL_URL(1), json(200, detail(1, { schedules: [detailSchedule(101, "2026-12-10", { beforeStart: value })] })));
      await assert.rejects(getFarmPosting(WORKER.id, 1));
    });
  }
  test("beforeStart가 없는 이전 서버 응답은 다른 조회 화면을 위해 허용하고 값을 추측하지 않음(undefined)", async () => {
    const schedule = detailSchedule(101, "2026-12-10"); delete schedule.beforeStart;
    meAlways(fx).on("GET", DETAIL_URL(1), json(200, detail(1, { schedules: [schedule] })));
    const parsed = await getFarmPosting(WORKER.id, 1);
    assert.equal(parsed.schedules[0].beforeStart, undefined);
    assert.ok(!("beforeStart" in parsed.schedules[0]) || parsed.schedules[0].beforeStart === undefined);
  });
});
