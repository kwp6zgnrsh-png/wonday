// farmApplicantApi.ts(WORK-01 목록·상세·연락처 GET) 단위 테스트(검증자 작성, 2026-12-01).
// fetch는 모의 함수다. 실제 농업 서버·DB·Security 체인·프록시는 사용하지 않는다(모의하지 않은 요청은 599로 기록).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, deferred, empty, flush, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CONTACT_URL, DETAIL_URL, LIST_URL as baseListUrl, MASKED, PHONE, POSTING, SCHEDULE, conditions, contact, detail, item, page } from "./farm-applicants-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { getApplicants, getApplicantDetail, getApplicantContact, FarmApplicantError, applicantFilters } = await vite.ssrLoadModule("/src/domains/farm/api/farmApplicantApi.ts");

const ME_URL = "/api/farm/auth/me";
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock;
const me = (...members) => { for (const m of members) fx.on("GET", ME_URL, m === 401 ? empty(401) : json(200, m)); };
async function rejection(promise) { try { await promise; } catch (error) { return error; } assert.fail("거절되어야 함"); }
const LIST_URL = (args={}) => baseListUrl({status:"PENDING",...args});
const list = (status = "PENDING", limit = 20, cursor = null, signal) => getApplicants(EMPLOYER.id, POSTING, SCHEDULE, status, limit, cursor, signal);
const seq = () => fx.calls.map(c => c.method + " " + c.url.replace("/api/farm", "").replace(/\?.*$/, "?…"));
const INVALID = /지원자 조회 응답을 확인하지 못했어요/;

beforeEach(() => { fx = installFetch(); clock = installApplyTimers([15000]); });
afterEach(() => { clock.restore(); });

describe("목록 요청 형식·세션", () => {
  test("/me → GET 목록 → /me, 기본 PENDING·20명, GET·same-origin·no-store·redirect error·JSON Accept, CSRF·본문 없음", async () => {
    me(EMPLOYER, EMPLOYER); fx.on("GET", LIST_URL(), json(200, page([item(1), item(2)])));
    const result = await list();
    assert.deepEqual(seq(), ["GET /auth/me", "GET /job-postings/1/schedules/11/applications?…", "GET /auth/me"]);
    const call = fx.calls[1];
    assert.equal(call.url, "/api/farm/job-postings/1/schedules/11/applications?status=PENDING&limit=20");
    assert.equal(call.init.method, "GET");
    assert.deepEqual([call.init.credentials, call.init.cache, call.init.redirect], ["same-origin", "no-store", "error"]);
    assert.equal(call.init.headers.Accept, "application/json");
    assert.ok(!Object.keys(call.init.headers).some(k => /csrf|xsrf/i.test(k)) && call.init.body === undefined);
    assert.deepEqual(result.items.map(x => x.applicationId), [101, 102]);
    assert.deepEqual(fx.pending(), []);
  });
  test("필터 5종·최대 100명·커서는 쿼리로 전달", async () => {
    assert.deepEqual([...applicantFilters], ["PENDING", "ALL", "SELECTED", "NOT_SELECTED", "WITHDRAWN"]);
    me(EMPLOYER, EMPLOYER); fx.on("GET", LIST_URL({ status: "ALL", limit: 100, cursor: "c-2" }), json(200, page([item(1)])));
    await list("ALL", 100, "c-2");
    assert.equal(fx.calls[1].url.split("?")[1], "status=ALL&limit=100&cursor=c-2");
  });
  test("잘못된 조회 조건·ID는 요청 없이 400, 회원 ID 오류는 세션 오류", async () => {
    for (const args of [["CANCELLED", 20, null], ["PENDING", 0, null], ["PENDING", 101, null], ["PENDING", 1.5, null], ["PENDING", 20, ""], ["PENDING", 20, "x".repeat(2049)]]) {
      assert.equal((await rejection(Promise.resolve().then(() => list(...args)))).status, 400, JSON.stringify(args));
    }
    for (const [p, s] of [[0, 11], [1, -1], [1.5, 11]]) {
      assert.equal((await rejection(Promise.resolve().then(() => getApplicants(EMPLOYER.id, p, s, "PENDING", 20, null)))).status, 400);
    }
    const error = await rejection(getApplicants(0, POSTING, SCHEDULE, "PENDING", 20, null));
    assert.equal(error.sessionChanged, true);
    assert.deepEqual(fx.calls, []);
  });
  test("요청 전 /me가 다른 고용주·근로자·로그아웃이면 목록 요청 없음", async () => {
    for (const member of [OTHER, WORKER, 401]) {
      fx = installFetch(); me(member);
      const error = await rejection(list());
      assert.equal(error.sessionChanged, true);
      assert.deepEqual(seq(), ["GET /auth/me"]);
    }
  });
  test("응답 뒤 /me가 다른 계정이면 받은 명단을 반환하지 않음", async () => {
    me(EMPLOYER, OTHER); fx.on("GET", LIST_URL(), json(200, page([item(1)])));
    assert.equal((await rejection(list())).sessionChanged, true);
  });
  test("통신 오류·15초 시간 초과·호출자 중단", async () => {
    me(EMPLOYER); fx.on("GET", LIST_URL(), new TypeError("down"));
    assert.match((await rejection(list())).message, /지원자 정보를 불러오지 못했어요/);
    fx = installFetch(); me(EMPLOYER); const reply = deferred(); fx.on("GET", LIST_URL(), reply.promise);
    const pending = list(); await flush(10);
    clock.fire(15000);
    assert.match((await rejection(pending)).message, /시간이 초과/);
    fx = installFetch(); me(EMPLOYER); fx.on("GET", LIST_URL(), deferred().promise);
    const controller = new AbortController(); const aborted = list("PENDING", 20, null, controller.signal); await flush(10);
    controller.abort();
    assert.equal((await rejection(aborted)).name, "AbortError");
  });
});

describe("목록 응답 검증", () => {
  const ok = async body => { fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", LIST_URL(), json(200, body)); return list(); };
  const bad = async (body, label, status = "PENDING") => {
    fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", LIST_URL({ status }), json(200, body));
    assert.match((await rejection(list(status))).message, INVALID, label);
  };
  test("공고·일정 ID·날짜·모집 상태·집계 관계·페이지 관계가 어긋나면 거절", async () => {
    await bad(page([item(1)], { jobPostingId: 2 }), "공고 ID");
    await bad(page([item(1)], { workScheduleId: 12 }), "일정 ID");
    await bad(page([item(1)], { workDate: "2026-02-30" }), "날짜");
    await bad(page([item(1)], { recruitmentStatus: "DELETED" }), "모집 상태");
    await bad(page([item(1)], { remainingSlots: 3 }), "남은 자리 ≠ 정원-확정");
    await bad(page([item(1)], { headcount: 0, confirmedCount: 0, remainingSlots: 0 }), "정원 0");
    await bad(page(Array.from({ length: 21 }, (_, i) => item(i + 1))), "limit 초과");
    await bad(page([item(1)], { hasMore: true, nextCursor: null }), "hasMore·커서 불일치");
    await bad(page([item(1)], { hasMore: false, nextCursor: "c-2" }), "커서만 있음");
    await bad(page([], { hasMore: true, nextCursor: "c-2" }), "빈 페이지 다음 있음");
    await bad(page([item(1), item(1)]), "중복 지원 ID");
    await bad(page([item(1), item(2, { workerId: 501 })]), "중복 근로자");
    await bad(page([item(1, { status: "SELECTED", workStatus: "CONFIRMED" })]), "필터와 다른 상태");
  });
  test("같은 커서를 다음 커서로 돌려주면(무한 반복) 거절", async () => {
    fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", LIST_URL({ cursor: "c-2" }), json(200, page([item(1)], { hasMore: true, nextCursor: "c-2" })));
    assert.match((await rejection(list("PENDING", 20, "c-2"))).message, INVALID);
  });
  test("항목 형식: 마스킹 번호·연락처 상태·연락처 권한·지원 시각·조건 확인·근무 상태가 어긋나면 거절", async () => {
    await bad(page([item(1, { maskedPhone: PHONE(1) })]), "전체 번호를 마스킹 칸에");
    await bad(page([item(1, { maskedPhone: "010-1234-5671" })]), "마스킹 안 됨");
    await bad(page([item(1, { maskedPhone: null })]), "AVAILABLE인데 번호 없음");
    await bad(page([item(1, { phoneState: "NOT_REGISTERED" })]), "미등록인데 번호 있음");
    await bad(page([item(1, { phoneState: "UNKNOWN", maskedPhone: null })]), "알 수 없는 연락처 상태");
    await bad(page([item(1, { status: "NOT_SELECTED", workStatus: "NOT_SELECTED", canViewContact: true })], { }), "미선정인데 연락처 권한", "NOT_SELECTED");
    await bad(page([item(1, { appliedAt: "2026-12-01T09:00:00" })]), "시간대 없는 UTC 시각");
    await bad(page([item(1, { appliedTimeBasis: "KST" })]), "시각 기준");
    await bad(page([item(1, { conditionConfirmation: null })]), "조건 확인 없음");
    await bad(page([item(1, { workStatus: "DONE" })]), "근무 상태");
    await bad(page([item(1, { applicationRound: 0 })]), "회차");
    await bad(page([item(1, { conditionComparisonStatus: "SAME" })]), "비교 상태");
  });
  test("전체·상태별·빈 명단 허용, 정원보다 확정이 많으면 남은 자리 0, 서버 순서 유지", async () => {
    const mixed = await (async () => { fx = installFetch(); me(EMPLOYER, EMPLOYER);
      fx.on("GET", LIST_URL({ status: "ALL" }), json(200, page([item(3), item(1, { status: "SELECTED", workStatus: "CONFIRMED", assignmentId: 9 }), item(2, { status: "NOT_SELECTED", workStatus: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: "RECRUITMENT_CLOSED" })])));
      return list("ALL"); })();
    assert.deepEqual(mixed.items.map(x => x.applicationId), [103, 101, 102], "서버 순서 유지");
    assert.deepEqual((await ok(page([]))).items, []);
    const full = await ok(page([item(1)], { headcount: 2, confirmedCount: 3, remainingSlots: 0 }));
    assert.equal(full.remainingSlots, 0);
  });
  test("미등록·형식 이상 번호는 null 그대로(가상 번호로 보완하지 않음), 시간대 미확인 과거 시각은 원문 보존", async () => {
    const result = await ok(page([item(1, { phoneState: "NOT_REGISTERED", maskedPhone: null }), item(2, { phoneState: "INVALID_FORMAT", maskedPhone: null }),
      item(3, { appliedAt: null, legacyAppliedAt: "2025-03-01T09:30:00", appliedTimeBasis: "LEGACY_LOCAL_UNKNOWN_ZONE" })]));
    assert.deepEqual(result.items.map(x => x.maskedPhone), [null, null, MASKED(3)]);
    assert.deepEqual([result.items[2].appliedAt, result.items[2].legacyAppliedAt], [null, "2025-03-01T09:30:00"]);
  });
  test("응답의 임의 추가 필드(전체 번호 등)는 결과에 복사하지 않음", async () => {
    const result = await ok({ ...page([item(1, { phone: PHONE(1), residentNumber: "9001011234567", raw: { phone: PHONE(1) } })]), extraPhone: PHONE(2) });
    const text = JSON.stringify(result);
    assert.ok(!text.includes(PHONE(1)) && !text.includes(PHONE(2)) && !text.includes("9001011234567"), text);
    assert.deepEqual(Object.keys(result.items[0]).sort(), ["applicationId", "applicationRound", "appliedAt", "appliedTermsVersion", "appliedTimeBasis",
      "assignmentId", "canViewContact", "conditionComparisonStatus", "conditionConfirmation", "latestTermsVersion", "legacyAppliedAt", "maskedPhone",
      "name", "notSelectedReasonCode", "phoneState", "status", "workStatus", "workerId"]);
  });
});

describe("HTTP 오류 구분", () => {
  const fail = async (reply, url = LIST_URL(), run = () => list()) => { fx = installFetch(); me(EMPLOYER); fx.on("GET", url, reply); return rejection(run()); };
  test("401·403은 세션 오류, 403 CONTACT_ACCESS_DENIED는 세션 오류가 아님", async () => {
    for (const status of [401, 403]) {
      const error = await fail(json(status, { code: "FORBIDDEN" }));
      assert.equal(error.sessionChanged, true, String(status));
      assert.match(error.message, /고용주 로그인 상태를 확인/);
    }
    const denied = await fail(json(403, { code: "CONTACT_ACCESS_DENIED" }), CONTACT_URL(101), () => getApplicantContact(EMPLOYER.id, POSTING, SCHEDULE, 101, 501));
    assert.equal(denied.sessionChanged, false);
    assert.equal(denied.code, "CONTACT_ACCESS_DENIED");
    assert.match(denied.message, /상세를 새로 조회/);
  });
  test("INVALID_CURSOR·404·500·비JSON 200·깨진 JSON 200", async () => {
    const cursor = await fail(json(400, { code: "INVALID_CURSOR" }));
    assert.equal(cursor.code, "INVALID_CURSOR");
    assert.match(cursor.message, /처음부터 다시 조회/);
    assert.match((await fail(json(404, { code: "NOT_FOUND" }))).message, /찾을 수 없어요/);
    const server = await fail(json(500, {}));
    assert.equal(server.status, 500);
    assert.equal(server.sessionChanged, false);
    assert.match((await fail(new Response(JSON.stringify(page([])), { status: 200, headers: { "Content-Type": "text/html" } }))).message, INVALID);
    assert.match((await fail(new Response("{bad", { status: 200, headers: { "Content-Type": "application/json" } }))).message, INVALID);
  });
  test("오류 코드는 대문자·밑줄 형식만 인식(임의 문자열을 코드로 쓰지 않음)", async () => {
    assert.equal((await fail(json(400, { code: "<b>INVALID_CURSOR</b>" }))).code, null);
  });
});

describe("상세", () => {
  const read = (id = 101) => getApplicantDetail(EMPLOYER.id, POSTING, SCHEDULE, id);
  const reply = body => { fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", DETAIL_URL(101), json(200, body)); };
  test("선택한 지원 ID 경로만 조회하고 조건·약정을 그대로 반환", async () => {
    reply(detail(1, { changedFields: ["dailyWage"], latestConditions: conditions({ dailyWage: 130000 }), conditionComparisonStatus: "CHANGED" }));
    const result = await read();
    assert.equal(fx.calls[1].url, "/api/farm/job-postings/1/schedules/11/applications/101");
    assert.deepEqual([result.appliedConditions.dailyWage, result.latestConditions.dailyWage, result.changedFields], [120000, 130000, ["dailyWage"]]);
    assert.equal(result.assignment, null);
  });
  test("지원 ID가 다르거나 조건·비교 필드 형식이 어긋나면 거절", async () => {
    for (const [label, body] of [["ID", detail(2)], ["가용성", detail(1, { appliedConditions: conditions({ availability: "MAYBE" }) })],
      ["시각 형식", detail(1, { latestConditions: conditions({ plannedStartAt: "2026-12-20T08:00:00" }) })],
      ["변경 목록", detail(1, { changedFields: "dailyWage" })], ["비교 완료", detail(1, { comparisonComplete: "true" })],
      ["위도 범위", detail(1, { appliedConditions: conditions({ latitude: 91 }) })], ["약정 형식", detail(1, { assignment: { assignmentId: 0 } })]]) {
      reply(body);
      assert.match((await rejection(read())).message, INVALID, label);
    }
  });
  test("과거 조건·약정의 null을 최신 값으로 채우지 않음, 부분 기록·비교 불가 유지", async () => {
    const applied = conditions({ availability: "PARTIAL", dailyWage: null, workGroupId: null, breakStartAt: null, breakEndAt: null, unavailableFields: ["dailyWage"] });
    const agreed = { ...conditions({ dailyWage: null, workGroupId: null }) }; delete agreed.description; delete agreed.headcount;
    reply(detail(1, { appliedConditions: applied, comparisonComplete: false, unavailableComparisonFields: ["dailyWage"], conditionComparisonStatus: "UNKNOWN",
      assignment: { assignmentId: 9, confirmedAt: "2026-12-02T01:00:00Z", completedAt: "2026-12-20T09:00:00Z", agreedConditions: agreed,
        change: { changeType: "EARLY_ENDED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: null, effectiveAt: "2026-12-20T05:00:00Z", recordedAt: "2026-12-20T05:01:00Z", updatedAt: "2026-12-20T05:01:00Z" } } }));
    const result = await read();
    assert.deepEqual([result.appliedConditions.dailyWage, result.appliedConditions.workGroupId, result.appliedConditions.breakStartAt], [null, null, null]);
    assert.equal(result.appliedConditions.availability, "PARTIAL");
    assert.deepEqual(result.unavailableComparisonFields, ["dailyWage"]);
    assert.deepEqual([result.assignment.agreedConditions.dailyWage, result.assignment.agreedConditions.workGroupId], [null, null]);
    assert.ok(!("headcount" in result.assignment.agreedConditions) && !("description" in result.assignment.agreedConditions), "약정에 현재 정원·내용을 채우지 않음");
    assert.deepEqual([result.assignment.completedAt, result.assignment.change.effectiveAt], ["2026-12-20T09:00:00Z", "2026-12-20T05:00:00Z"]);
  });
  test("상세 응답의 전체 번호 등 추가 필드는 결과에 복사하지 않음", async () => {
    reply({ ...detail(1), phone: PHONE(1), appliedConditions: { ...conditions(), workerPhone: PHONE(1) } });
    const text = JSON.stringify(await read());
    assert.ok(!text.includes(PHONE(1)), text);
  });
});

describe("연락처", () => {
  const read = (applicationId = 101, workerId = 501, signal) => getApplicantContact(EMPLOYER.id, POSTING, SCHEDULE, applicationId, workerId, signal);
  const reply = body => { fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", CONTACT_URL(101), json(200, body)); };
  test("/me → GET contact → /me, 숫자 10~11자리 번호만 허용", async () => {
    reply(contact(1));
    const result = await read();
    assert.deepEqual(seq(), ["GET /auth/me", "GET /job-postings/1/schedules/11/applications/101/contact", "GET /auth/me"]);
    assert.deepEqual(result, { applicationId: 101, workerId: 501, name: "가상 지원자 1", phone: PHONE(1), phoneState: "AVAILABLE" });
  });
  test("미등록·형식 이상은 null, 번호를 만들어 채우지 않음", async () => {
    for (const phoneState of ["NOT_REGISTERED", "INVALID_FORMAT"]) {
      reply(contact(1, { phone: null, phoneState }));
      assert.equal((await read()).phone, null);
    }
  });
  test("지원·근로자 ID 불일치, 하이픈·짧은 번호, 상태와 번호 불일치는 거절", async () => {
    for (const [label, body] of [["지원 ID", contact(2)], ["근로자 ID", contact(1, { workerId: 999 })], ["하이픈", contact(1, { phone: "010-1234-5671" })],
      ["9자리", contact(1, { phone: "010123456" })], ["AVAILABLE·null", contact(1, { phone: null })], ["미등록·번호", contact(1, { phoneState: "NOT_REGISTERED" })],
      ["알 수 없는 상태", contact(1, { phoneState: "HIDDEN", phone: null })]]) {
      reply(body);
      assert.match((await rejection(read())).message, INVALID, label);
    }
  });
  test("근로자 ID가 잘못되면 요청 없이 400", async () => {
    assert.equal((await rejection(Promise.resolve().then(() => read(101, 0)))).status, 400);
    assert.deepEqual(fx.calls, []);
  });
  test("연락처 응답 뒤 /me가 다른 계정이면 번호를 반환하지 않음", async () => {
    fx = installFetch(); me(EMPLOYER, OTHER); fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    assert.equal((await rejection(read())).sessionChanged, true);
  });
});

describe("PR #133 지원 취소 필터 응답 계약", () => {
  test("WITHDRAWN은 NOT_SELECTED + WORKER_WITHDRAWN을 수용", async () => {
    me(EMPLOYER, EMPLOYER);
    fx.on("GET", LIST_URL({ status: "WITHDRAWN" }), json(200, page([item(1, { status: "NOT_SELECTED", workStatus: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: "WORKER_WITHDRAWN" })])));
    const result = await list("WITHDRAWN");
    assert.equal(result.items.length, 1);
    assert.equal(result.items[0].status, "NOT_SELECTED");
    assert.equal(result.items[0].notSelectedReasonCode, "WORKER_WITHDRAWN");
    assert.deepEqual(fx.pending(), []);
  });
  for (const reason of [null, "RECRUITMENT_CLOSED"]) test("WITHDRAWN 일반 미선정 거절 " + reason, async () => {
    me(EMPLOYER, EMPLOYER);
    fx.on("GET", LIST_URL({ status: "WITHDRAWN" }), json(200, page([item(1, { status: "NOT_SELECTED", workStatus: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: reason })])));
    const error = await rejection(list("WITHDRAWN"));
    assert.ok(error instanceof FarmApplicantError);
    assert.match(error.message, INVALID);
  });
  test("WORKER_WITHDRAWN 사유만 있고 NOT_SELECTED가 아니면 거절", async () => {
    me(EMPLOYER, EMPLOYER);
    fx.on("GET", LIST_URL({ status: "WITHDRAWN" }), json(200, page([item(1, { notSelectedReasonCode: "WORKER_WITHDRAWN" })])));
    assert.ok(await rejection(list("WITHDRAWN")) instanceof FarmApplicantError);
  });
});
