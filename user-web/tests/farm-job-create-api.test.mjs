// farmJobCreateApi.ts(등록 선택지 조회·공고 등록) 단위 테스트(검증자 작성, 2026-12-01).
// fetch는 모의 함수다. 실제 농업 서버·DB·Security 체인·프록시는 사용하지 않는다(모의하지 않은 요청은 599로 기록).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, empty, flush, json, installFetch, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CREATE_TIMEOUT, CREATE_URL, CSRF_URL, DRAFT, ME_URL, OPTIONS, OPTIONS_TIMEOUT, OPTIONS_URL, created, createCalls, csrfOk,
  draft, headerOf, optionCalls, optionsOk, posts, receiptBody, sequence } from "./farm-job-create-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { getPostingOptions, createFarmPosting, FarmJobCreateError } = await vite.ssrLoadModule("/src/domains/farm/api/farmJobCreateApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock;
const me = (...members) => { for (const m of members) fx.on("GET", ME_URL, m === 401 ? empty(401) : json(200, m)); };
async function rejection(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const UNKNOWN = /다시 등록하지 말고 내 공고에서 먼저 확인/;

beforeEach(() => { fx = installFetch(); clock = installApplyTimers([CREATE_TIMEOUT, OPTIONS_TIMEOUT]); });
afterEach(() => { clock.restore(); });

describe("등록 선택지 조회 GET /options", () => {
  test("요청 순서 /me → options → /me, same-origin·no-store·redirect error·JSON Accept, 결과 동결", async () => {
    me(EMPLOYER, EMPLOYER); optionsOk(fx);
    const result = await getPostingOptions(EMPLOYER.id);
    assert.deepEqual(sequence(fx), ["GET /auth/me", "GET /job-postings/options", "GET /auth/me"]);
    const call = optionCalls(fx)[0];
    assert.equal(call.method, "GET");
    assert.deepEqual([call.init.credentials, call.init.cache, call.init.redirect], ["same-origin", "no-store", "error"]);
    assert.equal(headerOf(call, "Accept"), "application/json");
    assert.ok(!headerOf(call, "X-CSRF-TOKEN") && !call.init.body);
    // 갱신(2026-12-01 작업군 단일 선택): 이전 기대는 응답 전체(crops+workTypes). 새 화면은 crops만 사용하므로 결과는 crops만이다.
    assert.deepEqual(JSON.parse(JSON.stringify(result)), { crops: OPTIONS.crops });
    assert.ok(Object.isFrozen(result) && Object.isFrozen(result.crops) && Object.isFrozen(result.crops[0]));
    assert.deepEqual(fx.pending(), []);
  });
  test("요청 전 세션이 다른 고용주·근로자·로그아웃이면 options 요청 없이 세션 변경 오류", async () => {
    for (const [member, status] of [[OTHER, 403], [WORKER, 403], [401, 401]]) {
      fx = installFetch(); me(member);
      const error = await rejection(getPostingOptions(EMPLOYER.id));
      assert.ok(error instanceof FarmJobCreateError);
      assert.equal(error.sessionChanged, true);
      assert.equal(error.status, status);
      assert.deepEqual(optionCalls(fx), []);
    }
  });
  test("응답 뒤 세션이 바뀌면 받은 선택지를 반환하지 않음", async () => {
    me(EMPLOYER, OTHER); optionsOk(fx);
    const error = await rejection(getPostingOptions(EMPLOYER.id));
    assert.equal(error.sessionChanged, true);
  });
  test("200이 아닌 응답: 401·403은 세션 문제, 404·500은 일반 조회 실패", async () => {
    for (const [status, session] of [[401, true], [403, true], [404, false], [500, false], [204, false]]) {
      fx = installFetch(); me(EMPLOYER); fx.on("GET", OPTIONS_URL, status === 204 ? empty(204) : json(status, {}));
      const error = await rejection(getPostingOptions(EMPLOYER.id));
      assert.equal(error.status, status);
      assert.equal(error.sessionChanged, session, String(status));
      assert.match(error.message, /등록 선택지를 불러오지 못했어요/);
    }
  });
  test("잘못된 응답 형식은 모두 거절(빈 목록·중복 코드·40자 초과 코드·빈 이름·비JSON·배열 본문 등)", async () => {
    const bad = [
      json(200, { crops: [], workTypes: OPTIONS.workTypes }),
      // 갱신(2026-12-01): 이전 거절 사례 { crops, workTypes: [] }와 { crops }(workTypes 없음)는 새 계약에서 허용되므로 이 목록에서 뺐다.
      // 대신 아래 "작업형태 선택지는 검사·사용하지 않음" 테스트에서 허용과 결과 형식을 확인한다.
      json(200, { crops: [OPTIONS.crops[0], { ...OPTIONS.crops[0], name: "다른 이름" }], workTypes: OPTIONS.workTypes }),
      json(200, { crops: [{ code: "X".repeat(41), name: "긴 코드" }], workTypes: OPTIONS.workTypes }),
      json(200, { crops: [{ code: "A1", name: " " }], workTypes: OPTIONS.workTypes }),
      json(200, { crops: [{ code: " ", name: "이름" }], workTypes: OPTIONS.workTypes }),
      json(200, { crops: [{ code: 1, name: "숫자 코드" }], workTypes: OPTIONS.workTypes }),
      json(200, { crops: [null], workTypes: OPTIONS.workTypes }),
      json(200, { workTypes: OPTIONS.workTypes }),
      json(200, [OPTIONS]),
      new Response(JSON.stringify(OPTIONS), { status: 200, headers: { "Content-Type": "text/html" } }),
      new Response("{broken", { status: 200, headers: { "Content-Type": "application/json" } }),
    ];
    for (const [i, reply] of bad.entries()) {
      fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", OPTIONS_URL, reply);
      const error = await rejection(getPostingOptions(EMPLOYER.id));
      assert.ok(error instanceof FarmJobCreateError, "case " + i);
      assert.match(error.message, /공고 등록 정보를 확인할 수 없어요/, "case " + i);
    }
  });
  test("40자 코드는 허용(서버 cropCode 최대 길이와 같음)", async () => {
    me(EMPLOYER, EMPLOYER); fx.on("GET", OPTIONS_URL, json(200, { crops: [{ code: "C".repeat(40), name: "긴 코드" }], workTypes: OPTIONS.workTypes }));
    assert.equal((await getPostingOptions(EMPLOYER.id)).crops[0].code.length, 40);
  });
  test("통신 오류는 조회 미완료 오류, 같은 함수 재호출로 재조회 성공", async () => {
    me(EMPLOYER); fx.on("GET", OPTIONS_URL, new TypeError("network down"));
    const error = await rejection(getPostingOptions(EMPLOYER.id));
    assert.match(error.message, /조회를 완료하지 못했어요/);
    me(EMPLOYER, EMPLOYER); optionsOk(fx);
    assert.equal((await getPostingOptions(EMPLOYER.id)).crops.length, 3);
    assert.equal(optionCalls(fx).length, 2);
  });
  test("15초 시간 초과는 요청을 중단하고 조회 미완료 오류", async () => {
    me(EMPLOYER); const reply = deferred(); fx.on("GET", OPTIONS_URL, reply.promise);
    const pending = getPostingOptions(EMPLOYER.id);
    await flush(10);
    assert.equal(optionCalls(fx).length, 1);
    clock.fire(OPTIONS_TIMEOUT);
    const error = await rejection(pending);
    assert.match(error.message, /조회를 완료하지 못했어요/);
    assert.equal(optionCalls(fx)[0].signal.aborted, true);
  });
  test("호출자 중단은 그대로 전달(결과를 반환하지 않음)", async () => {
    me(EMPLOYER); const reply = deferred(); fx.on("GET", OPTIONS_URL, reply.promise);
    const controller = new AbortController();
    const pending = getPostingOptions(EMPLOYER.id, controller.signal);
    await flush(10);
    controller.abort();
    const error = await rejection(pending);
    assert.equal(error.name, "AbortError");
    assert.equal(optionCalls(fx)[0].signal.aborted, true);
  });
});

describe("공고 등록 POST: 순서·요청 형식", () => {
  test("/me → CSRF → 마지막 /me → POST → 성공 후 /me, POST 형식과 본문은 요청 스냅숏 그대로", async () => {
    me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx); fx.on("POST", CREATE_URL, created());
    const result = await createFarmPosting(EMPLOYER.id, draft());
    assert.deepEqual(sequence(fx), ["GET /auth/me", "GET /auth/csrf", "GET /auth/me", "POST /job-postings", "GET /auth/me"]);
    const post = createCalls(fx)[0];
    assert.deepEqual([post.init.credentials, post.init.cache, post.init.redirect], ["same-origin", "no-store", "error"]);
    assert.equal(headerOf(post, "Content-Type"), "application/json");
    assert.equal(headerOf(post, "Accept"), "application/json");
    assert.equal(headerOf(post, CSRF.headerName), CSRF.token);
    assert.deepEqual(JSON.parse(post.init.body), JSON.parse(JSON.stringify(DRAFT)));
    assert.deepEqual(Object.keys(JSON.parse(post.init.body)).sort(), Object.keys(DRAFT).sort());
    // 갱신(2026-12-01): 공용 DRAFT에서 workTypeCode를 뺐으므로 위 두 단언의 기대 본문도 작업형태가 없는 본문으로 바뀌었다. 명시적으로도 확인한다.
    assert.ok(!("workTypeCode" in JSON.parse(post.init.body)), "작업형태 미전송");
    assert.deepEqual(JSON.parse(JSON.stringify(result)), { jobPostingId: 501, employerId: EMPLOYER.id, headcount: 2,
      schedules: [{ workScheduleId: 9001, workDate: "2026-12-20", status: "OPEN" }, { workScheduleId: 9002, workDate: "2026-12-21", status: "OPEN" }] });
    assert.ok(Object.isFrozen(result));
  });
  test("요청 본문에 소유자 ID·모집 상태 등 추가 필드를 싣지 않음(초안에 섞여 있어도 제거)", async () => {
    me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx); fx.on("POST", CREATE_URL, created());
    const tainted = { ...draft(), employerId: 9999, status: "CLOSED", jobPostingId: 7,
      schedules: DRAFT.schedules.map(s => ({ ...s, status: "CLOSED", workScheduleId: 1 })) };
    await createFarmPosting(EMPLOYER.id, tainted);
    const body = JSON.parse(createCalls(fx)[0].init.body);
    assert.ok(!("employerId" in body) && !("status" in body) && !("jobPostingId" in body));
    assert.ok(body.schedules.every(s => !("status" in s) && !("workScheduleId" in s)));
  });
  test("호출 뒤 초안 객체를 바꿔도 전송 본문은 호출 시점 스냅숏", async () => {
    const reply = deferred(); fx.on("GET", ME_URL, reply.promise); me(EMPLOYER, EMPLOYER); csrfOk(fx); fx.on("POST", CREATE_URL, created());
    const mutable = { ...draft(), schedules: DRAFT.schedules.map(s => ({ ...s })) };
    const pending = createFarmPosting(EMPLOYER.id, mutable);
    mutable.title = "바뀐 제목"; mutable.schedules[0].workDate = "2027-01-01";
    reply.resolve(json(200, EMPLOYER));
    await pending;
    const body = JSON.parse(createCalls(fx)[0].init.body);
    assert.equal(body.title, DRAFT.title);
    assert.equal(body.schedules[0].workDate, "2026-12-20");
  });
  test("onSend는 POST 직전 한 번만 호출", async () => {
    me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx); fx.on("POST", CREATE_URL, created());
    const marks = [];
    await createFarmPosting(EMPLOYER.id, draft(), undefined, () => marks.push(fx.calls.length));
    assert.deepEqual(marks, [3], "/me·CSRF·/me 3회 뒤, POST 전");
  });
  test("X-XSRF-TOKEN 헤더도 허용", async () => {
    me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx, { ...CSRF, headerName: "X-XSRF-TOKEN" }); fx.on("POST", CREATE_URL, created());
    await createFarmPosting(EMPLOYER.id, draft());
    assert.equal(headerOf(createCalls(fx)[0], "X-XSRF-TOKEN"), CSRF.token);
  });
});

describe("공고 등록: 전송 전 차단(POST 없음, 입력 유지 가능한 오류)", () => {
  test("CSRF 헤더 이름이 X-CSRF-TOKEN·X-XSRF-TOKEN이 아니면 POST 없음", async () => {
    for (const headerName of ["X-Other-Token", "X-CSRF", "Authorization"]) {
      fx = installFetch(); me(EMPLOYER, EMPLOYER); csrfOk(fx, { ...CSRF, headerName });
      const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
      assert.ok(error instanceof FarmJobCreateError, headerName);
      assert.equal(error.outcomeUnknown, false);
      assert.deepEqual(posts(fx), [], headerName);
    }
  });
  test("CSRF 조회 실패(500)·통신 오류는 POST 없이 '보내지 못했어요', 결과 미확정 아님", async () => {
    me(EMPLOYER); fx.on("GET", CSRF_URL, json(500, {}));
    let error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
    assert.equal(error.outcomeUnknown, false);
    assert.match(error.message, /보내지 못했어요. 입력 내용은 유지/);
    fx = installFetch(); me(EMPLOYER); fx.on("GET", CSRF_URL, new TypeError("down"));
    error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
    assert.equal(error.outcomeUnknown, false);
    assert.deepEqual(posts(fx), []);
  });
  test("첫 /me 또는 마지막 /me에서 계정이 바뀌면 POST 없음(세션 변경)", async () => {
    me(OTHER);
    let error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
    assert.equal(error.sessionChanged, true);
    assert.deepEqual(sequence(fx), ["GET /auth/me"]);
    fx = installFetch(); me(EMPLOYER, WORKER); csrfOk(fx);
    error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
    assert.equal(error.sessionChanged, true);
    assert.equal(error.outcomeUnknown, false);
    assert.deepEqual(posts(fx), []);
  });
  test("전송 직전(CSRF 대기 중) 호출자가 중단하면 POST 없음, onSend 미호출, 결과 미확정 아님", async () => {
    me(EMPLOYER); const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    const controller = new AbortController(); let sent = 0;
    const pending = createFarmPosting(EMPLOYER.id, draft(), controller.signal, () => sent++);
    await flush(10);
    controller.abort();
    const error = await rejection(pending);
    assert.equal(error.outcomeUnknown, false);
    assert.equal(sent, 0);
    assert.deepEqual(posts(fx), []);
  });
  test("onSend 안에서 중단되면 POST를 보내지 않음", async () => {
    me(EMPLOYER, EMPLOYER); csrfOk(fx);
    const controller = new AbortController();
    const error = await rejection(createFarmPosting(EMPLOYER.id, draft(), controller.signal, () => controller.abort()));
    assert.equal(error.outcomeUnknown, false);
    assert.deepEqual(posts(fx), []);
  });
  test("잘못된 초안·회원 ID는 네트워크 요청 없이 400 오류", async () => {
    const bad = [
      draft({ title: " " }), draft({ title: "가".repeat(201) }), draft({ description: "" }), draft({ cropCode: "X".repeat(41) }),
      draft({ workGroupId: "OTHER" }), draft({ workLocation: "" }), draft({ timeZone: "Asia/Seoul" }),
      draft({ latitude: "37.1" }), draft({ latitude: 91 }), draft({ longitude: Number.NaN }), draft({ headcount: 0 }),
      draft({ headcount: 2147483648 }), draft({ dailyWage: 1.5 }), draft({ schedules: [] }),
      draft({ schedules: [DRAFT.schedules[0], DRAFT.schedules[0]] }),
      draft({ schedules: [{ ...DRAFT.schedules[0], breakEndAt: null }] }),
      draft({ schedules: [{ ...DRAFT.schedules[0], plannedStartAt: "2026-12-21T08:00:00" }] }),
      draft({ schedules: [{ ...DRAFT.schedules[0], plannedEndAt: "2026-12-20T07:00:00" }] }),
      draft({ schedules: [{ ...DRAFT.schedules[0], breakStartAt: "2026-12-20T18:00:00", breakEndAt: "2026-12-20T19:00:00" }] }),
      draft({ schedules: [{ ...DRAFT.schedules[0], workDate: "2026-02-30" }] }),
    ];
    for (const [i, value] of bad.entries()) {
      const error = await rejection(createFarmPosting(EMPLOYER.id, value));
      assert.equal(error.status, 400, "case " + i);
      assert.equal(error.outcomeUnknown, false, "case " + i);
    }
    for (const id of [0, -1, 1.5, "2002", null]) assert.equal((await rejection(createFarmPosting(id, draft()))).status, 400);
    assert.deepEqual(fx.calls, []);
  });
});

describe("공고 등록: 서버 응답 구분", () => {
  const sent = () => { me(EMPLOYER, EMPLOYER); csrfOk(fx); };
  test("400·401·403·404·409·415·422는 등록 거절(결과 미확정 아님), 401·403은 세션 문제", async () => {
    for (const status of [400, 401, 403, 404, 409, 415, 422]) {
      fx = installFetch(); sent(); fx.on("POST", CREATE_URL, json(status, { message: "가상 거절" }));
      const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
      assert.equal(error.status, status);
      assert.equal(error.outcomeUnknown, false, String(status));
      assert.equal(error.sessionChanged, status === 401 || status === 403, String(status));
      assert.match(error.message, /공고가 등록되지 않았어요/);
      assert.equal(posts(fx).length, 1, "자동 재전송 없음");
    }
  });
  test("5xx·200·202·204 등 201 이외 응답은 결과 미확정, 재전송 없음", async () => {
    for (const status of [500, 502, 503, 200, 202, 204, 302]) {
      fx = installFetch(); sent();
      fx.on("POST", CREATE_URL, status === 204 ? empty(204) : call => json(status, receiptBody(JSON.parse(call.init.body))));
      const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
      assert.equal(error.outcomeUnknown, true, String(status));
      assert.match(error.message, UNKNOWN);
      assert.equal(posts(fx).length, 1);
    }
  });
  test("POST 통신 오류는 결과 미확정(이미 전송됐을 수 있음), 재전송 없음", async () => {
    sent(); fx.on("POST", CREATE_URL, new TypeError("connection reset"));
    const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
    assert.equal(error.outcomeUnknown, true);
    assert.equal(posts(fx).length, 1);
  });
  test("201이지만 공고 번호·소유자·정원·일정 번호·날짜·OPEN 상태가 어긋나면 결과 미확정", async () => {
    const mutations = [
      b => ({ ...b, jobPostingId: 0 }), b => ({ ...b, jobPostingId: "501" }), b => ({ ...b, employerId: OTHER.id }),
      b => ({ ...b, headcount: 3 }), b => ({ ...b, schedules: b.schedules.slice(1) }),
      b => ({ ...b, schedules: [b.schedules[0], { ...b.schedules[1], workDate: "2026-12-22" }] }),
      b => ({ ...b, schedules: [b.schedules[0], { ...b.schedules[1], status: "CLOSED" }] }),
      b => ({ ...b, schedules: [b.schedules[0], { ...b.schedules[1], workScheduleId: b.schedules[0].workScheduleId }] }),
      b => ({ ...b, schedules: [b.schedules[0], { ...b.schedules[1], workDate: b.schedules[0].workDate }] }),
      b => ({ ...b, schedules: [b.schedules[0], { ...b.schedules[1], workScheduleId: -1 }] }),
      () => [],
    ];
    for (const [i, mutate] of mutations.entries()) {
      fx = installFetch(); sent(); fx.on("POST", CREATE_URL, created({ mutate }));
      const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
      assert.equal(error.outcomeUnknown, true, "case " + i);
      assert.equal(error.status, 201, "case " + i);
    }
    fx = installFetch(); sent();
    fx.on("POST", CREATE_URL, new Response("not json", { status: 201, headers: { "Content-Type": "text/plain" } }));
    assert.equal((await rejection(createFarmPosting(EMPLOYER.id, draft()))).outcomeUnknown, true);
  });
  test("성공 응답 뒤 세션이 다른 계정·로그아웃·확인 실패면 성공으로 반환하지 않고 결과 미확정", async () => {
    for (const last of [OTHER, 401, "error"]) {
      fx = installFetch(); sent(); fx.on("POST", CREATE_URL, created());
      if (last === "error") fx.on("GET", ME_URL, new TypeError("down")); else me(last);
      const error = await rejection(createFarmPosting(EMPLOYER.id, draft()));
      assert.equal(error.outcomeUnknown, true, String(last));
      assert.equal(error.sessionChanged, last !== "error", String(last));
    }
  });
  test("POST 대기 중 20초 시간 초과 → 결과 미확정, 재전송 없음", async () => {
    sent(); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    const pending = createFarmPosting(EMPLOYER.id, draft());
    await flush(10);
    assert.equal(posts(fx).length, 1);
    clock.fire(CREATE_TIMEOUT);
    const error = await rejection(pending);
    assert.equal(error.outcomeUnknown, true);
    assert.match(error.message, UNKNOWN);
    assert.equal(posts(fx).length, 1);
  });
  test("이미 전송한 뒤 호출자가 중단해도 '취소됨'이 아니라 결과 미확정으로 알림", async () => {
    sent(); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    const controller = new AbortController();
    const pending = createFarmPosting(EMPLOYER.id, draft(), controller.signal);
    await flush(10);
    controller.abort();
    const error = await rejection(pending);
    assert.equal(error.outcomeUnknown, true);
    assert.doesNotMatch(error.message, /취소/);
    assert.equal(posts(fx).length, 1);
  });
});

// 작업군 단일 선택 보완(검증자 추가, 2026-12-01): 선택지 응답의 workTypes 무시, 요청 스냅숏의 작업형태 제거.
describe("작업군 단일 선택 보완(검증자)", () => {
  test("작업형태 선택지는 검사·사용하지 않음: workTypes 없음·빈 배열·이상한 값이어도 crops만 반환", async () => {
    for (const body of [{ crops: OPTIONS.crops }, { crops: OPTIONS.crops, workTypes: [] }, { crops: OPTIONS.crops, workTypes: "깨진 값" }]) {
      fx = installFetch(); me(EMPLOYER, EMPLOYER); fx.on("GET", OPTIONS_URL, json(200, body));
      const result = await getPostingOptions(EMPLOYER.id);
      assert.deepEqual(JSON.parse(JSON.stringify(result)), { crops: OPTIONS.crops });
      assert.ok(Object.isFrozen(result));
    }
  });
  test("요청 객체에 이전 workTypeCode가 섞여 있어도 POST 본문에는 넣지 않음(숨은 기본값·임의 코드 없음)", async () => {
    me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await createFarmPosting(EMPLOYER.id, { ...draft(), workTypeCode: "0058" });
    const body = JSON.parse(createCalls(fx)[0].init.body);
    assert.ok(!("workTypeCode" in body));
    assert.equal(body.workGroupId, "OPEN_FIELD_HARVEST");
  });
  test("작업군 누락·허용값 외는 작업형태가 있어도 전송 전 거절(POST 없음)", async () => {
    for (const bad of [{ ...draft(), workGroupId: undefined, workTypeCode: "0058" }, draft({ workGroupId: null }), draft({ workGroupId: "" }), draft({ workGroupId: "harvest" })]) {
      fx = installFetch(); me(EMPLOYER, EMPLOYER, EMPLOYER); csrfOk(fx);
      const error = await rejection(createFarmPosting(EMPLOYER.id, bad));
      assert.ok(error instanceof FarmJobCreateError);
      assert.deepEqual(posts(fx), []);
    }
  });
});
