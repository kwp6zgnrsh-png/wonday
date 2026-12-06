// farmEmployerJobApi.ts 단위 테스트(검증자 작성, 2026-12-01). fetch·/me·타이머는 모두 모의이며 실제 농업 서버·DB로 요청하지 않는다.
// 서버 집계의 정확성(DISTINCT·표시 상태)은 여기서 증명하지 않는다. 프런트가 응답을 어떻게 요청·검증·복사하는지만 확인한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { AUTH_TIMEOUT, EMPLOYER, WORKER, deferred, flush, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { AS_OF, MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { FarmEmployerJobError, getEmployerPostings } = await vite.ssrLoadModule("/src/domains/farm/api/farmEmployerJobApi.ts");

let fx, clock;
beforeEach(() => { fx = installFetch(); clock = installTimers(); });
afterEach(() => clock.restore());
async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const INVALID = /내 공고 응답을 확인할 수 없어요/;
const me = (member = EMPLOYER) => fx.on("GET", ME_URL, json(200, member));
const flow = (reply, after = EMPLOYER) => { me(); fx.on("GET", MINE_URL, reply); me(after); };

describe("요청 형식", () => {
  test("/me → GET /api/farm/job-postings/mine → /me, same-origin·no-store·redirect=error·Accept JSON, CSRF·본문·고용주 ID 파라미터 없음", async () => {
    flow(json(200, mineBody([empPosting(1)])));
    await getEmployerPostings(EMPLOYER.id);
    assert.deepEqual(fx.calls.map(c => c.method + " " + c.url), ["GET " + ME_URL, "GET " + MINE_URL, "GET " + ME_URL]);
    const call = mineCalls(fx)[0];
    assert.equal(call.init.method, "GET");
    assert.equal(call.init.credentials, "same-origin");
    assert.equal(call.init.cache, "no-store");
    assert.equal(call.init.redirect, "error");
    assert.equal(call.init.body, undefined);
    // 갱신(2026-12-01 PR P2-1 조회 계약): 이전 기대 ["accept"]. 새 웹은 실제 null을 받는 버전 2 계약 헤더를 함께 보낸다. 그 밖의 헤더(CSRF 등)가 없다는 목적은 유지.
    assert.deepEqual(Object.keys(call.init.headers).map(k => k.toLowerCase()), ["accept", "x-farm-posting-contract"]);
    assert.equal(call.init.headers["X-Farm-Posting-Contract"], "2");
    assert.ok(!fx.calls.some(c => c.url.includes("csrf")));
    assert.ok(!call.url.includes(String(EMPLOYER.id)));
  });

  test("정상 응답: 서버 집계·모집 여부·asOf 그대로, 정해진 필드만 복사", async () => {
    const posting = { ...empPosting(1, { schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 1, confirmedCount: 1 }),
      empSchedule(12, "2026-12-21", { applicantCount: 1, pendingCount: 1, recruiting: false, status: "PAUSED" })] }), employerPhone: "010-0000-0000" };
    posting.schedules[0].workerNames = ["가상"];
    flow(json(200, { ...mineBody([posting], { applicantCount: 2, pendingCount: 1 }), debug: "x" }));
    const result = await getEmployerPostings(EMPLOYER.id);
    assert.equal(result.asOf, AS_OF);
    assert.deepEqual(result.summary, { postingCount: 1, recruitingPostingCount: 1, applicantCount: 2, pendingCount: 1 });
    const p = result.jobPostings[0];
    assert.equal(p.applicantCount, 2);
    assert.equal(p.pendingCount, 1);
    assert.equal(p.recruiting, true);
    assert.deepEqual(p.schedules.map(s => [s.applicantCount, s.pendingCount, s.confirmedCount, s.remainingSlots, s.recruiting]), [[2, 1, 1, 2, true], [1, 1, 0, 3, false]]);
    assert.ok(!("employerPhone" in p) && !("workerNames" in p.schedules[0]) && !("debug" in result));
  });

  test("상위 인원이 하위 합보다 작은 응답(중복 제거)은 정상", async () => {
    // 날짜 합 2+2=4, 공고 2명 / 공고 합 2+2=4, 고용주 전체 3명
    const a = empPosting(1, { schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 2 }), empSchedule(12, "2026-12-21", { applicantCount: 2, pendingCount: 2 })] });
    const b = empPosting(2, { schedules: [empSchedule(21, "2026-12-20", { applicantCount: 2, pendingCount: 1 })] });
    flow(json(200, mineBody([a, b], { applicantCount: 3, pendingCount: 2 })));
    const result = await getEmployerPostings(EMPLOYER.id);
    assert.equal(result.summary.applicantCount, 3);
    assert.equal(result.jobPostings[0].applicantCount, 2);
  });

  test("다음 날·여러 날 종료, 시작·종료 null, 휴게 없음, 일정 없는 공고, 좌표 null은 허용", async () => {
    const rows = [empSchedule(11, "2026-12-20", { plannedStartAt: "2026-12-20T22:00:00", plannedEndAt: "2026-12-21T06:00:00", breakStartAt: "2026-12-21T01:00:00", breakEndAt: "2026-12-21T02:00:00" }),
      empSchedule(12, "2026-12-22", { plannedEndAt: "2026-12-24T08:00:00", breakStartAt: null, breakEndAt: null }),
      empSchedule(13, "2026-12-23", { plannedStartAt: null, plannedEndAt: null, recruiting: false })];
    flow(json(200, mineBody([empPosting(1, { schedules: rows }), empPosting(2, { schedules: [], latitude: null, longitude: null, workGroupId: null, cropName: null, workTypeName: null })])));
    const result = await getEmployerPostings(EMPLOYER.id);
    assert.equal(result.jobPostings[0].schedules[0].plannedEndAt, "2026-12-21T06:00:00");
    assert.equal(result.jobPostings[0].schedules[2].plannedStartAt, null);
    assert.deepEqual(result.jobPostings[1].schedules, []);
    assert.equal(result.jobPostings[1].latitude, null);
  });

  test("빈 목록과 집계 0", async () => {
    flow(json(200, mineBody([])));
    const result = await getEmployerPostings(EMPLOYER.id);
    assert.deepEqual(result.jobPostings, []);
    assert.deepEqual(result.summary, { postingCount: 0, recruitingPostingCount: 0, applicantCount: 0, pendingCount: 0 });
  });
});

describe("세션 확인", () => {
  for (const [label, member] of [["근로자", WORKER], ["다른 고용주", { ...EMPLOYER, id: 2003 }]]) {
    test("요청 전 /me가 " + label + " → 세션 오류, /mine 요청 없음", async () => {
      me(member);
      const error = await rejects(getEmployerPostings(EMPLOYER.id));
      assert.ok(error instanceof FarmEmployerJobError);
      assert.equal(error.sessionChanged, true);
      assert.deepEqual(mineCalls(fx), []);
    });
    test("응답 후 /me가 " + label + " → 받은 공고를 반환하지 않음", async () => {
      flow(json(200, mineBody([empPosting(1)])), member);
      const error = await rejects(getEmployerPostings(EMPLOYER.id));
      assert.equal(error.sessionChanged, true);
      assert.equal(error.data, undefined);
    });
  }
  test("요청 전 /me 401 → 세션 오류", async () => {
    fx.on("GET", ME_URL, json(401, {}));
    const error = await rejects(getEmployerPostings(EMPLOYER.id));
    assert.equal(error.sessionChanged, true);
    assert.deepEqual(mineCalls(fx), []);
  });
  test("잘못된 회원 ID(0·소수·null)는 요청하지 않음", async () => {
    for (const id of [0, 1.5, null]) {
      const error = await rejects(getEmployerPostings(id));
      assert.equal(error.sessionChanged, true);
    }
    assert.deepEqual(fx.calls, []);
  });
});

describe("HTTP·형식 오류", () => {
  for (const [status, session] of [[401, true], [403, true], [404, false], [500, false], [503, false]]) {
    test(`/mine ${status} → 상태 보존, 세션 오류 ${session}`, async () => {
      me(); fx.on("GET", MINE_URL, json(status, {}));
      const error = await rejects(getEmployerPostings(EMPLOYER.id));
      assert.ok(error instanceof FarmEmployerJobError);
      assert.equal(error.status, status);
      assert.equal(error.sessionChanged, session);
    });
  }
  test("200 이외 2xx(204)는 성공으로 처리하지 않음", async () => {
    me(); fx.on("GET", MINE_URL, new Response(null, { status: 204 }));
    assert.equal((await rejects(getEmployerPostings(EMPLOYER.id))).status, 204);
  });
  test("비JSON(text/html 200) → 형식 오류", async () => {
    me(); fx.on("GET", MINE_URL, html(200));
    assert.match((await rejects(getEmployerPostings(EMPLOYER.id))).message, INVALID);
  });
  test("깨진 JSON → 형식 오류, 이후 /me 재확인 없음", async () => {
    me(); fx.on("GET", MINE_URL, new Response("{\"jobPostings\":[", { status: 200, headers: { "Content-Type": "application/json" } }));
    assert.match((await rejects(getEmployerPostings(EMPLOYER.id))).message, INVALID);
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1);
  });
  test("fetch 통신 실패 → 일반 조회 실패(형식 오류 아님)", async () => {
    me(); fx.on("GET", MINE_URL, new TypeError("Failed to fetch"));
    const error = await rejects(getEmployerPostings(EMPLOYER.id));
    assert.ok(error instanceof FarmEmployerJobError);
    assert.doesNotMatch(error.message, INVALID);
  });
});

describe("응답 관계 검증(어긋나면 전체 거절)", () => {
  const s = (extra = {}) => empSchedule(11, "2026-12-20", extra);
  const cases = [
    ["날짜 대기 > 날짜 지원자", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: 1, pendingCount: 2 })], applicantCount: 1, pendingCount: 2 })], { applicantCount: 1, pendingCount: 2 })],
    ["모집 중인데 PAUSED", () => mineBody([empPosting(1, { schedules: [s({ status: "PAUSED" })] })])],
    ["모집 중인데 시작 시각 null", () => mineBody([empPosting(1, { schedules: [s({ plannedStartAt: null, plannedEndAt: null })] })])],
    ["시작 날짜 ≠ 근무일", () => mineBody([empPosting(1, { schedules: [s({ plannedStartAt: "2026-12-21T08:00:00" })] })])],
    ["공고 recruiting이 날짜와 불일치", () => mineBody([empPosting(1, { recruiting: false })], { recruitingPostingCount: 0 })],
    ["공고 지원자 > 날짜 합", () => mineBody([empPosting(1, { applicantCount: 1 })], { applicantCount: 1 })],
    ["날짜 지원자 > 공고 지원자", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: 2 })], applicantCount: 1 })], { applicantCount: 1 })],
    ["남은 정원 ≠ 정원 − 확정", () => mineBody([empPosting(1, { schedules: [s({ confirmedCount: 1, remainingSlots: 3 })] })])],
    ["음수 지원자", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: -1 })], applicantCount: 0 })])],
    ["소수 대기", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: 1, pendingCount: 0.5 })], applicantCount: 1 })], { applicantCount: 1 })],
    ["중복 공고 ID", () => mineBody([empPosting(1), empPosting(1)])],
    ["공고 안 중복 일정 ID", () => mineBody([empPosting(1, { schedules: [s(), s()] })])],
    ["요약 공고 수 불일치", () => mineBody([empPosting(1)], { postingCount: 2 })],
    ["요약 모집 중 공고 수 불일치", () => mineBody([empPosting(1)], { recruitingPostingCount: 0 })],
    ["요약 지원자 > 공고 합", () => mineBody([empPosting(1)], { applicantCount: 1 })],
    ["요약 지원자 < 공고 인원", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: 2 })] })], { applicantCount: 1 })],
    ["요약 대기 > 요약 지원자", () => mineBody([empPosting(1, { schedules: [s({ applicantCount: 1, pendingCount: 1 })] })], { applicantCount: 1, pendingCount: 2 })],
    ["asOf 오프셋 없음", () => mineBody([], {}, "2026-12-10T00:00:00")],
    ["asOf 날짜만", () => mineBody([], {}, "2026-12-10")],
    ["알 수 없는 상태", () => mineBody([empPosting(1, { schedules: [s({ status: "DRAFT", recruiting: false })], recruiting: false })], { recruitingPostingCount: 0 })],
    ["summary 누락", () => ({ jobPostings: [], asOf: AS_OF })],
  ];
  for (const [label, body] of cases) {
    test(label + " → 형식 오류, 결과 반환 없음", async () => {
      me(); fx.on("GET", MINE_URL, json(200, body()));
      assert.match((await rejects(getEmployerPostings(EMPLOYER.id))).message, INVALID);
      assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1, "검증 실패 뒤 /me 재확인 없음");
    });
  }
});

describe("시간 제한·중단", () => {
  test("응답 대기 15초 → 시간 초과 안내, 요청 중단·타이머 정리", async () => {
    me(); fx.on("GET", MINE_URL, deferred().promise);
    const pending = getEmployerPostings(EMPLOYER.id); await flush();
    clock.fire(AUTH_TIMEOUT);
    const error = await rejects(pending);
    assert.match(error.message, /시간이 초과/);
    assert.equal(mineCalls(fx)[0].signal.aborted, true);
    assert.equal([...clock.timers.values()].filter(t => t.ms === AUTH_TIMEOUT).length, 0);
  });
  test("본문 대기 15초 → 시간 초과", async () => {
    me(); fx.on("GET", MINE_URL, call => stalledBody(call.signal));
    const pending = getEmployerPostings(EMPLOYER.id); await flush();
    clock.fire(AUTH_TIMEOUT);
    assert.match((await rejects(pending)).message, /시간이 초과/);
  });
  test("응답 헤더 대기 중 호출자 중단 → AbortError 그대로, 결과 반환 없음", async () => {
    me(); fx.on("GET", MINE_URL, deferred().promise);
    const controller = new AbortController();
    const pending = getEmployerPostings(EMPLOYER.id, controller.signal); await flush();
    controller.abort();
    assert.equal((await rejects(pending)).name, "AbortError");
    assert.equal(mineCalls(fx)[0].signal.aborted, true);
  });
  // 관찰 O-2: 본문 읽기 중 호출자 중단은 json() 실패 처리에서 형식 오류(FarmEmployerJobError)로 바뀐다.
  // 훅은 중단된 요청 결과를 무시하므로 화면 영향은 없다. 여기서는 결과를 반환하지 않는 것만 고정한다.
  test("본문 대기 중 호출자 중단 → 거절(결과 반환 없음), 시간 초과 안내로 바꾸지 않음", async () => {
    me(); fx.on("GET", MINE_URL, call => stalledBody(call.signal));
    const controller = new AbortController();
    const pending = getEmployerPostings(EMPLOYER.id, controller.signal); await flush();
    controller.abort();
    const error = await rejects(pending);
    assert.doesNotMatch(error.message, /시간이 초과/);
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1, "중단 뒤 /me 재확인 없음");
  });
  test("이미 중단된 신호 → /mine 요청 없음", async () => {
    me();
    const controller = new AbortController(); controller.abort();
    await rejects(getEmployerPostings(EMPLOYER.id, controller.signal));
    assert.deepEqual(mineCalls(fx), []);
  });
});

// FIX_REQUEST F01 재현: 서버는 기존 공고의 time_zone NULL을 null로 응답하도록 보존한다(JobPostingQueryServiceTest
// legacyPostingWithNullTimeZoneKeepsNull). 프런트가 이를 거절하면 그 고용주의 내 공고 전체가 형식 오류가 된다.
// F01 수정: null은 보존하고 일반 회귀 테스트로 항상 실행한다. 최초 실패 기록은 기존 보고서에 보존한다.
describe("F01 회귀: 기존 공고의 null 시간대", () => {
  test("기존 공고의 timeZone null이 있어도 내 공고 목록을 읽을 수 있어야 함", async () => {
    const legacy = empPosting(2, { timeZone: null, schedules: [empSchedule(21, "2026-12-20", { recruiting: false })], recruiting: false });
    flow(json(200, mineBody([empPosting(1), legacy])));
    const result = await getEmployerPostings(EMPLOYER.id);
    assert.equal(result.jobPostings.length, 2);
    assert.equal(result.jobPostings[1].timeZone, null);
  });
});

// null 수용이 잘못된 모집 여부까지 허용하는 예외가 되지 않도록 고정한다.
test("F01: null 시간대의 모집 중 true 응답은 계속 거절", async () => {
  flow(json(200, mineBody([empPosting(1, { timeZone: null })])));
  assert.ok((await rejects(getEmployerPostings(EMPLOYER.id))) instanceof FarmEmployerJobError);
});

test("검색 지역 코드가 있거나 누락된 공고의 코드를 그대로 보존한다",async()=>{
 for(const fields of [{provinceCode:"41",districtCode:"41500"},{provinceCode:null,districtCode:null}]){
 flow(json(200,mineBody([empPosting(1,fields)])));const result=await getEmployerPostings(EMPLOYER.id);assert.equal(result.jobPostings[0].districtCode,fields.districtCode);assert.equal(result.jobPostings[0].provinceCode,fields.provinceCode);
 }
});
