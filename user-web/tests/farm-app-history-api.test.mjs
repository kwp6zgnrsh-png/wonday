// farmApplicationHistoryApi.ts(APP-04 내 지원 내역) 단위 테스트. /me·지원 내역 API는 모두 모의 fetch이며 실제 농업 서버로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, deferred, html, installDom, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { BASE, DETAIL, HISTORY, LIST, SUMMARY_URL, agreed, assignmentOf, card, detail, history, item, page } from "./farm-app-history-support.mjs";

installDom();
const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmApplicationHistoryApi.ts");
const { FarmApplicationQueryError, getApplicationCount, getApplicationDetail, getApplicationHistory, getMyApplications } = api;

const TIMEOUT = 15000;
let fx, clock;
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([TIMEOUT]); });
afterEach(() => clock.restore());

async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const me = (reply = json(200, WORKER)) => fx.on("GET", ME_URL, reply);
// 정상 흐름: /me → 조회 → /me
const reply = (url, value) => { me(); fx.on("GET", url, value); me(); };
const order = () => fx.calls.map(c => c.method + " " + c.url);
const apiCalls = () => fx.calls.filter(c => c.url.startsWith(BASE));
const list = (opts = {}) => getMyApplications(WORKER.id, opts.status ?? "ALL", opts.from ?? null, opts.to ?? null, opts.cursor ?? null, opts.signal, opts.limit);
const raw = (status, text, type = "application/json") => new Response(text, { status, headers: { "Content-Type": type } });

describe("요청 URL·방식", () => {
  test("목록 기본: /me → GET ?status=ALL&limit=20 → /me, same-origin·no-store·redirect:error·Accept JSON만", async () => {
    reply(LIST(), json(200, page([item(1)])));
    const result = await list();
    assert.deepEqual(order(), ["GET " + ME_URL, "GET " + LIST(), "GET " + ME_URL]);
    const { init } = apiCalls()[0];
    assert.equal(init.method, "GET");
    assert.equal(init.credentials, "same-origin");
    assert.equal(init.cache, "no-store");
    assert.equal(init.redirect, "error");
    assert.deepEqual(init.headers, { Accept: "application/json" });
    assert.equal(init.body, undefined);
    assert.equal(result.items[0].applicationId, 1);
    assert.equal(result.hasMore, false);
  });

  test("상태·기간·개수·커서 → status·limit·fromDate·toDate·cursor 쿼리, 회원 ID 미전송", async () => {
    const url = LIST({ status: "CONFIRMED", limit: 50, from: "2026-12-01", to: "2026-12-31", cursor: "abc_-1" });
    reply(url, json(200, page([agreed(1)])));
    await list({ status: "CONFIRMED", limit: 50, from: "2026-12-01", to: "2026-12-31", cursor: "abc_-1" });
    assert.equal(apiCalls()[0].url, url);
    assert.ok(!apiCalls()[0].url.includes(String(WORKER.id)));
  });

  test("summary·상세·과거 회차 URL", async () => {
    reply(SUMMARY_URL, json(200, { totalCount: 4 }));
    assert.equal(await getApplicationCount(WORKER.id), 4);
    reply(DETAIL(7), json(200, detail(7)));
    assert.equal((await getApplicationDetail(WORKER.id, 7)).applicationId, 7);
    reply(HISTORY(7), json(200, history([item(3, { current: false })], 7)));
    assert.equal((await getApplicationHistory(WORKER.id, 7, null)).currentApplicationId, 7);
    reply(HISTORY(7, "next_1"), json(200, history([], null)));
    await getApplicationHistory(WORKER.id, 7, "next_1");
    assert.deepEqual(apiCalls().map(c => c.url), [SUMMARY_URL, DETAIL(7), HISTORY(7), HISTORY(7, "next_1")]);
    assert.ok(apiCalls().every(c => c.init.method === "GET" && c.init.cache === "no-store" && c.init.credentials === "same-origin"));
  });
});

describe("입력 검증(요청 없음)", () => {
  for (const [label, run] of [
    ["회원 ID 0", () => getMyApplications(0, "ALL", null, null, null)], ["회원 ID 소수", () => getApplicationCount(1.5)],
    ["회원 ID 문자열", () => getApplicationDetail("1001", 7)], ["limit 0", () => list({ limit: 0 })], ["limit 101", () => list({ limit: 101 })],
    ["limit 1.5", () => list({ limit: 1.5 })], ["상태 UNKNOWN", () => list({ status: "UNKNOWN" })], ["상태 소문자", () => list({ status: "pending" })],
    ["시작일만", () => list({ from: "2026-12-01" })], ["종료일만", () => list({ to: "2026-12-31" })],
    ["역전", () => list({ from: "2026-12-31", to: "2026-12-01" })], ["없는 날짜", () => list({ from: "2026-02-30", to: "2026-03-01" })],
    ["한 자리 월", () => list({ from: "2026-2-01", to: "2026-03-01" })], ["0000년", () => list({ from: "0000-01-01", to: "2026-03-01" })],
    ["상세 ID 0", () => getApplicationDetail(WORKER.id, 0)], ["상세 ID 음수", () => getApplicationDetail(WORKER.id, -1)],
    ["과거 회차 ID 소수", () => getApplicationHistory(WORKER.id, 1.5, null)]]) {
    test(label + " → FarmApplicationQueryError, 요청 없음", async () => {
      const error = await rejects(run());
      assert.ok(error instanceof FarmApplicationQueryError);
      assert.deepEqual(fx.calls, []);
    });
  }
});

describe("세션 확인", () => {
  // Response 본문은 한 번만 읽을 수 있어 테스트마다 새 응답을 만든다.
  for (const [label, value] of [["로그인 만료 401", () => json(401, {})], ["다른 근로자", () => json(200, { ...WORKER, id: 1002 })], ["고용주", () => json(200, EMPLOYER)]]) {
    test("조회 전 /me " + label + " → 지원 내역 요청 없이 401", async () => {
      me(value());
      const error = await rejects(list());
      assert.equal(error.status, 401);
      assert.deepEqual(apiCalls(), []);
    });
    test("조회 후 /me " + label + " → 받은 목록을 반환하지 않고 401", async () => {
      me(); fx.on("GET", LIST(), json(200, page([item(1)]))); me(value());
      const error = await rejects(list());
      assert.ok(error instanceof FarmApplicationQueryError);
      assert.equal(error.status, 401);
    });
  }

  test("/me 서버 오류 → 일반 오류(상태 보존), 지원 내역 요청 없음", async () => {
    me(json(500, {}));
    const error = await rejects(getApplicationCount(WORKER.id));
    assert.ok(error instanceof FarmApplicationQueryError);
    assert.equal(error.status, 500);
    assert.deepEqual(apiCalls(), []);
  });
});

describe("오류 응답 분류", () => {
  for (const [label, response] of [["JSON", () => json(401, { code: "AUTHENTICATION_REQUIRED" })], ["깨진 JSON", () => raw(401, "{")],
    ["HTML", () => html(401)], ["빈 본문", () => new Response(null, { status: 401 })]]) {
    test("401 " + label + " → status 401·로그인 안내(일반 통신 오류로 놓치지 않음)", async () => {
      me(); fx.on("GET", SUMMARY_URL, response());
      const error = await rejects(getApplicationCount(WORKER.id));
      assert.equal(error.status, 401);
      assert.match(error.message, /로그인 상태/);
    });
  }

  test("403 깨진 JSON → status 403", async () => {
    me(); fx.on("GET", DETAIL(7), raw(403, "<oops"));
    const error = await rejects(getApplicationDetail(WORKER.id, 7));
    assert.equal(error.status, 403);
    assert.match(error.message, /로그인 상태/);
  });

  for (const [status, code, pattern] of [[404, "APPLICATION_NOT_FOUND", /찾을 수 없어요/], [400, "INVALID_REQUEST", /조회 기간과 조건/],
    [400, "INVALID_CURSOR", /처음부터 다시 조회/], [503, "SERVICE_UNAVAILABLE", /불러오지 못했어요/], [500, "INTERNAL_SERVER_ERROR", /불러오지 못했어요/]]) {
    test(status + " " + code + " → status·code 보존, 공개 문구", async () => {
      me(); fx.on("GET", LIST(), json(status, { code, message: "<b>서버 원문 SECRET</b>" }));
      const error = await rejects(list());
      assert.equal(error.status, status);
      assert.equal(error.code, code);
      assert.match(error.message, pattern);
      assert.ok(!error.message.includes("SECRET"));
    });
  }

  for (const [label, response] of [["HTML", () => html(200)], ["깨진 JSON", () => raw(200, "{")], ["Content-Type 없음", () => new Response("{}", { status: 200 })]]) {
    test("200 " + label + " → 잘못된 성공 응답으로 거절", async () => {
      me(); fx.on("GET", SUMMARY_URL, response()); me();
      const error = await rejects(getApplicationCount(WORKER.id));
      assert.ok(error instanceof FarmApplicationQueryError);
      assert.equal(error.status, null);
    });
  }
});

describe("목록 응답 검증", () => {
  const bad = [
    ["객체 아님", []], ["items 배열 아님", { items: {}, nextCursor: null, hasMore: false }],
    ["101건 초과", page(Array.from({ length: 101 }, (_, i) => item(i + 1)))],
    ["hasMore↔nextCursor 불일치", { items: [item(1)], nextCursor: "abc", hasMore: false }],
    ["hasMore인데 0건", { items: [], nextCursor: "abc", hasMore: true }], ["빈 커서 문자열", { items: [item(1)], nextCursor: "", hasMore: true }],
    ["257자 커서", page([item(1)], "a".repeat(257))], ["지원 ID 중복", page([item(1), item(1)])],
    ["과거 회차가 섞임", page([item(1, { current: false })])], ["알 수 없는 표시 상태", page([item(1, { displayStatus: "DONE" })])],
    ["비교 상태 오류", page([item(1, { conditionComparisonStatus: "SAME" })])], ["조건 확인 정보 없음", page([item(1, { conditionConfirmation: null })])],
    ["존재하지 않는 근무일", page([item(1, {}, { workDate: "2026-02-30" })])], ["시각 형식 오류", page([item(1, { appliedAt: "2026-12-01 15:00" })])],
    ["음수 일급", page([item(1, {}, { dailyWage: -1 })])], ["unavailableFields 배열 아님", page([item(1, {}, { unavailableFields: "workDate" })])],
    ["약정 없는데 AGREED", page([item(1, {}, { source: "AGREED" })])], ["약정 있는데 LATEST", page([agreed(1, {}, { source: "LATEST" })])],
    ["cardSummary 없음", page([{ ...item(1), cardSummary: null }])], ["가용성 값 오류", page([item(1, {}, { availability: "FULL" })])],
    ["지원 ID 0", page([item(0)])], ["최신 버전 0", page([item(1, { latestTermsVersion: 0 })])],
  ];
  for (const [label, body] of bad) {
    test(label + " → 거절", async () => {
      reply(LIST(), json(200, body));
      assert.ok(await rejects(list()) instanceof FarmApplicationQueryError);
    });
  }

  test("상태 필터와 다른 항목·limit 초과 → 거절", async () => {
    reply(LIST({ status: "PENDING" }), json(200, page([item(1, { displayStatus: "CONFIRMED", assignmentId: 7 }, { source: "AGREED" })])));
    await rejects(list({ status: "PENDING" }));
    reply(LIST({ limit: 1 }), json(200, page([item(1), item(2)])));
    await rejects(list({ limit: 1 }));
  });

  test("기간 조회에서 카드 근무일이 범위 밖·미확인이면 거절(양 끝 날짜는 허용)", async () => {
    const range = { from: "2026-12-10", to: "2026-12-12" };
    reply(LIST(range), json(200, page([item(1, {}, { workDate: "2026-12-10" }), item(2, {}, { workDate: "2026-12-12" })])));
    assert.equal((await list(range)).items.length, 2);
    reply(LIST(range), json(200, page([item(1, {}, { workDate: "2026-12-13" })])));
    await rejects(list(range));
    reply(LIST(range), json(200, page([item(1, {}, { workDate: null, availability: "PARTIAL", unavailableFields: ["workDate"] })])));
    await rejects(list(range));
  });

  test("전체 기간: UNKNOWN 표시 상태·근무일 미확인·기존 지원 시각(nullable 기록) 허용, 기존 workDate와 카드 근무일 분리", async () => {
    const rows = [
      item(1, { displayStatus: "UNKNOWN" }),
      item(2, { workDate: null }, { workDate: null, availability: "PARTIAL", unavailableFields: ["workDate"] }),
      item(3, { appliedAt: null, legacyAppliedAt: "2025-05-01T08:30:00.000001", appliedTimeBasis: "LEGACY_LOCAL_UNKNOWN_ZONE", appliedTermsVersion: null }),
      agreed(4, { workDate: "2026-12-10" }, { workDate: "2026-12-11", plannedStartAt: null, plannedEndAt: null, dailyWage: null,
        availability: "PARTIAL", unavailableFields: ["plannedStartAt", "plannedEndAt", "dailyWage"] }),
      item(5, { displayStatus: "CANCELLED", cancellationType: "SCHEDULE_CANCELLED" }, { changeType: null, reasonCode: "RECRUITMENT_CLOSED" }),
    ];
    reply(LIST(), json(200, page(rows, "next")));
    const result = await list();
    assert.deepEqual(result.items.map(x => x.applicationId), [1, 2, 3, 4, 5]);
    assert.equal(result.items[3].workDate, "2026-12-10");
    assert.equal(result.items[3].cardSummary.workDate, "2026-12-11");
    assert.equal(result.nextCursor, "next");
  });
});

describe("상세·과거 회차·건수 응답 검증", () => {
  test("상세: 요청 ID와 다른 응답·조건 묶음 오류·약정/변경 기록 형식 오류 → 거절", async () => {
    for (const body of [detail(8), detail(7, { appliedConditions: null }), detail(7, { latestConditions: { availability: "X" } }),
      detail(7, { changedFields: "workDate" }), detail(7, { comparisonComplete: "yes" }),
      detail(7, { appliedConditions: { ...detail(7).appliedConditions, breakStartAt: "12:00" } }),
      detail(7, { assignment: assignmentOf({ assignmentId: 0 }) }), detail(7, { assignment: assignmentOf({ agreedConditions: null }) }),
      detail(7, { assignment: assignmentOf({ change: { changeType: "CANCELLED", reasonCode: null, weatherReasonCode: null, reasonDetail: null,
        effectiveAt: null, recordedAt: null, updatedAt: null } }) })]) {
      reply(DETAIL(7), json(200, body));
      assert.ok(await rejects(getApplicationDetail(WORKER.id, 7)) instanceof FarmApplicationQueryError);
    }
  });

  test("상세: 약정·변경 기록·nullable 휴게·좌표 허용", async () => {
    const body = detail(7, { assignment: assignmentOf({ completedAt: "2026-12-10T17:00:00+09:00", change: { changeType: "EARLY_ENDED", reasonCode: "WEATHER",
      weatherReasonCode: "RAIN", reasonDetail: null, effectiveAt: "2026-12-10T12:30:00+09:00", recordedAt: null, updatedAt: null } }),
      latestConditions: { ...detail(7).latestConditions, breakStartAt: null, breakEndAt: null, latitude: 37.5, longitude: 127.1 } });
    reply(DETAIL(7), json(200, body));
    const result = await getApplicationDetail(WORKER.id, 7);
    assert.equal(result.assignment.change.reasonCode, "WEATHER");
  });

  test("과거 회차: 현재 회차가 섞이면 거절, currentApplicationId 형식 오류 거절, null 허용", async () => {
    reply(HISTORY(7), json(200, history([item(3)], 7)));
    await rejects(getApplicationHistory(WORKER.id, 7, null));
    reply(HISTORY(7), json(200, history([item(3, { current: false })], "7")));
    await rejects(getApplicationHistory(WORKER.id, 7, null));
    reply(HISTORY(7), json(200, history([item(3, { current: false })], null)));
    assert.equal((await getApplicationHistory(WORKER.id, 7, null)).currentApplicationId, null);
  });

  for (const [label, body] of [["음수", { totalCount: -1 }], ["소수", { totalCount: 1.5 }], ["문자열", { totalCount: "3" }], ["누락", {}], ["배열", [3]]]) {
    test("건수 " + label + " → 거절(0으로 바꾸지 않음)", async () => {
      reply(SUMMARY_URL, json(200, body));
      assert.ok(await rejects(getApplicationCount(WORKER.id)) instanceof FarmApplicationQueryError);
    });
  }

  test("건수 0은 실제 0건으로 반환", async () => {
    reply(SUMMARY_URL, json(200, { totalCount: 0 }));
    assert.equal(await getApplicationCount(WORKER.id), 0);
  });
});

describe("시간 제한·중단·정리·저장소", () => {
  test("응답 대기 15초 초과 → 요청 신호 중단, 거절", async () => {
    const pending = deferred();
    me(); fx.on("GET", LIST(), pending.promise);
    const run = rejects(list());
    for (let i = 0; i < 4; i++) await new Promise(r => setImmediate(r));
    clock.fire(TIMEOUT);
    assert.ok(await run instanceof FarmApplicationQueryError);
    assert.equal(apiCalls()[0].signal.aborted, true);
  });

  test("본문 수신 중 멈춤도 15초 제한으로 중단·거절", async () => {
    me(); fx.on("GET", SUMMARY_URL, call => stalledBody(call.signal));
    const run = rejects(getApplicationCount(WORKER.id));
    for (let i = 0; i < 4; i++) await new Promise(r => setImmediate(r));
    clock.fire(TIMEOUT);
    assert.ok(await run instanceof FarmApplicationQueryError);
  });

  test("호출자 중단 → 요청 신호 중단, 이미 중단된 신호면 지원 내역 요청 없음", async () => {
    const pending = deferred();
    const caller = new AbortController();
    me(); fx.on("GET", LIST(), pending.promise);
    const run = rejects(list({ signal: caller.signal }));
    for (let i = 0; i < 3; i++) await new Promise(r => setImmediate(r));
    caller.abort();
    await run;
    assert.equal(apiCalls()[0].signal.aborted, true);
    const before = apiCalls().length;
    const aborted = new AbortController(); aborted.abort();
    me(); fx.on("GET", LIST(), json(200, page([])));
    await rejects(list({ signal: aborted.signal }));
    assert.equal(apiCalls().length, before);
  });

  for (const outcome of ["성공", "실패"]) {
    test(outcome + " 완료 시 15초 타이머·호출자 abort 리스너 정리", async () => {
      const caller = new AbortController();
      const added = [], removed = [];
      const add = caller.signal.addEventListener.bind(caller.signal), remove = caller.signal.removeEventListener.bind(caller.signal);
      caller.signal.addEventListener = (t, fn, o) => { added.push(fn); add(t, fn, o); };
      caller.signal.removeEventListener = (t, fn, o) => { removed.push(fn); remove(t, fn, o); };
      if (outcome === "성공") reply(SUMMARY_URL, json(200, { totalCount: 2 })); else { me(); fx.on("GET", SUMMARY_URL, json(503, {})); }
      const run = getApplicationCount(WORKER.id, caller.signal);
      if (outcome === "성공") assert.equal(await run, 2); else await rejects(run);
      assert.equal(added.length, 1);
      assert.deepEqual(removed, added);
      assert.deepEqual(clock.delays(), [], "15초 타이머 정리(/me 포함)");
    });
  }

  test("조회 결과를 localStorage·sessionStorage에 저장하지 않음", async () => {
    reply(LIST(), json(200, page([item(1), agreed(2)])));
    await list();
    reply(DETAIL(1), json(200, detail(1)));
    await getApplicationDetail(WORKER.id, 1);
    assert.equal(localStorage.length, 0);
    assert.equal(sessionStorage.length, 0);
  });
});

// PR #133: WITHDRAWN은 별도 응답 상태가 아니라 상태·사유 조합이다.
describe("지원 취소 필터 응답 계약", () => {
  for (const range of [{}, { from: "2026-12-01", to: "2026-12-31" }]) {
    test("WITHDRAWN 서버 취소 행 수용 " + JSON.stringify(range), async () => {
      const opts = { status: "WITHDRAWN", ...range };
      reply(LIST(opts), json(200, page([item(1, { applicationStatus: "NOT_SELECTED", displayStatus: "NOT_SELECTED", notSelectedReasonCode: "WORKER_WITHDRAWN" })])));
      const result = await list(opts);
      assert.equal(result.items.length, 1);
      assert.equal(result.items[0].displayStatus, "NOT_SELECTED");
      assert.equal(result.items[0].notSelectedReasonCode, "WORKER_WITHDRAWN");
      assert.equal(apiCalls()[0].url, LIST(opts));
      assert.deepEqual(fx.pending(), []);
    });
    for (const reason of [null, "RECRUITMENT_CLOSED"]) test("WITHDRAWN 일반 미선정 거절 " + JSON.stringify([range, reason]), async () => {
      const opts = { status: "WITHDRAWN", ...range };
      reply(LIST(opts), json(200, page([item(1, { applicationStatus: "NOT_SELECTED", displayStatus: "NOT_SELECTED", notSelectedReasonCode: reason })])));
      assert.ok(await rejects(list(opts)) instanceof FarmApplicationQueryError);
    });
  }
  test("WORKER_WITHDRAWN 사유만 있고 NOT_SELECTED가 아니면 거절", async () => {
    reply(LIST({ status: "WITHDRAWN" }), json(200, page([item(1, { notSelectedReasonCode: "WORKER_WITHDRAWN" })])));
    assert.ok(await rejects(list({ status: "WITHDRAWN" })) instanceof FarmApplicationQueryError);
  });
});

test("[PR133 회귀] WITHDRAWN도 카드 근무일의 검색 기간을 준수", async () => {
  const opts = { status: "WITHDRAWN", from: "2026-12-11", to: "2026-12-31" };
  reply(LIST(opts), json(200, page([item(1, { applicationStatus: "NOT_SELECTED", displayStatus: "NOT_SELECTED", notSelectedReasonCode: "WORKER_WITHDRAWN" })])));
  assert.ok(await rejects(list(opts)) instanceof FarmApplicationQueryError);
});
