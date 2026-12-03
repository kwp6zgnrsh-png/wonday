// farmScheduleUpdateApi.ts(최신 일정 조회, CSRF, PUT, 응답 검증) 단위 테스트(검증자 작성, 2026-12-03).
// 모의 fetch만 쓴다. 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CSRF_URL, ME_URL, MINE_URL, POSTING, PUT_URL, SCHEDULE, UPDATE_TIMEOUT, body, bodyOf, flow, mine, putCalls, receipt, row } from "./farm-schedule-update-support.mjs";
const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmScheduleUpdateApi.ts");
const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 }, AS_WORKER = { ...WORKER, id: ID };
let fx, clock, logs, sent;
const put = (input = body(), signal, zone = "Asia/Seoul") => api.updateFarmSchedule(ID, POSTING, SCHEDULE, zone, input, signal, () => sent++);
const fail = async p => { const e = await p.then(() => assert.fail("실패해야 함"), x => x); assert.ok(e instanceof api.FarmScheduleUpdateError, String(e?.stack ?? e)); return e; };
const me = (...replies) => { for (const r of replies) fx.on("GET", ME_URL, r); };
const ok = () => json(200, EMPLOYER);
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]); logs = captureConsole(); sent = 0;
  fx.always("GET", ME_URL, () => json(200, EMPLOYER)).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(() => {
  clock.restore(); logs.restore(); assert.deepEqual(fx.unexpected, []);
  for (const line of logs.lines) assert.ok(!line.includes(CSRF.token) && !line.includes("SERVER-RAW") && !line.includes(EMPLOYER.name), "로그에 토큰·원문·이름 없음");
  for (const c of fx.calls) assert.ok(!c.url.includes(CSRF.token) && !c.url.includes("?"), "URL에 토큰·조건 없음");
});

describe("최신 일정 조회", () => {
  test("/me → 내 공고 → /me, 시간대·asOf(9자리)·버전 그대로", async () => {
    fx.on("GET", MINE_URL, json(200, mine()));
    const s = await api.getScheduleForUpdate(ID, POSTING, SCHEDULE);
    assert.deepEqual(flow(fx), ["me", "mine", "me"]); assert.equal(s.asOf, "2026-12-10T00:00:00.123456789Z"); assert.equal(s.timeZone, "Asia/Seoul"); assert.equal(s.schedule.termsVersion, 3);
    const c = fx.calls.find(x => x.url === MINE_URL); assert.equal(c.init.credentials, "same-origin"); assert.equal(c.init.cache, "no-store"); assert.equal(c.init.redirect, "error"); assert.ok(c.signal);
  });
  for (const [p, s] of [[9, SCHEDULE], [POSTING, 99]]) test(`없는 공고·일정 ${p}/${s} → 404`, async () => { fx.on("GET", MINE_URL, json(200, mine())); assert.equal((await fail(api.getScheduleForUpdate(ID, p, s))).status, 404); });
  for (const v of [0, -1, 1.5, NaN, "11"]) test("잘못된 ID " + v + " → 요청 없음", async () => { assert.equal((await fail(api.getScheduleForUpdate(ID, POSTING, v))).status, 400); assert.equal(fx.calls.length, 0); });
  for (const st of [401, 403]) test(st + " → 세션 변경", async () => { fx.on("GET", MINE_URL, json(st, {})); const e = await fail(api.getScheduleForUpdate(ID, POSTING, SCHEDULE)); assert.equal(e.status, st); assert.ok(e.sessionChanged); });
  test("500 → 세션 변경 아님, 미확정 아님", async () => { fx.on("GET", MINE_URL, json(500, {})); const e = await fail(api.getScheduleForUpdate(ID, POSTING, SCHEDULE)); assert.equal(e.status, 500); assert.ok(!e.sessionChanged && !e.outcomeUnknown); });
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) for (const i of [0, 1])
    test(`${l}(${i ? "조회 뒤" : "조회 전"}) → 세션 변경`, async () => { fx.on("GET", MINE_URL, json(200, mine())); if (i) me(ok()); me(who ? json(200, who) : json(401, {})); assert.ok((await fail(api.getScheduleForUpdate(ID, POSTING, SCHEDULE))).sessionChanged); });
});

describe("저장 순서와 요청", () => {
  test("/me → CSRF → /me → PUT → /me, 요청 옵션·헤더·본문, 결과", async () => {
    fx.on("PUT", PUT_URL(), json(200, receipt({ leak: "SERVER-RAW" })));
    const r = await put();
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT", "me"]); assert.equal(sent, 1);
    const c = putCalls(fx)[0]; assert.equal(c.url, "/api/farm/job-postings/1/schedules/11");
    assert.deepEqual([c.init.credentials, c.init.cache, c.init.redirect], ["same-origin", "no-store", "error"]); assert.ok(c.signal instanceof AbortSignal);
    assert.deepEqual(c.init.headers, { Accept: "application/json", "Content-Type": "application/json", [CSRF.headerName]: CSRF.token }, "요청 키 등 추가 헤더 없음");
    assert.deepEqual(bodyOf(c), body()); assert.deepEqual(r, receipt()); assert.ok(Object.isFrozen(r)); assert.equal(clock.timers.size, 0);
  });
  test("휴게 없음은 본문에 null 두 개", async () => { const b = body({ breakStartAt: null, breakEndAt: null }); fx.on("PUT", PUT_URL(), json(200, receipt({ breakStartAt: null, breakEndAt: null }))); await put(b); assert.deepEqual(bodyOf(putCalls(fx)[0]), b); });
  test("추가 필드는 보내지 않음", async () => { fx.on("PUT", PUT_URL(), json(200, receipt())); await put(body({ dailyWage: 1 })); assert.deepEqual(bodyOf(putCalls(fx)[0]), body()); });
  for (const name of ["X-CSRF-TOKEN", "x-xsrf-token"]) test("허용 CSRF 헤더 " + name, async () => { fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: name })); fx.on("PUT", PUT_URL(), json(200, receipt())); await put(); assert.equal(putCalls(fx)[0].init.headers[name], CSRF.token); });
  for (const c of [{ headerName: "X-Other" }, { headerName: "Authorization" }, { headerName: "Cookie" }, { headerName: "Content-Type" }, { token: "" }, { token: "  " }, { token: "a\r\nX: 1" }, { token: "a\nb" }, { token: 3 }, { headerName: "" }])
    test("잘못된 CSRF " + JSON.stringify(c) + " → PUT 없음, 미전송", async () => { fx.on("GET", CSRF_URL, json(200, { ...CSRF, ...c })); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(!e.requestSent && !e.outcomeUnknown); assert.equal(sent, 0); });
  for (const bad of [body({ plannedEndAt: body().plannedStartAt }), body({ breakEndAt: null }), body({ expectedTermsVersion: 0 })]) test("잘못된 본문 → 요청 없음", async () => { assert.equal((await fail(put(bad))).status, 400); assert.equal(fx.calls.length, 0); });
});

describe("전송 전 실패", () => {
  for (const at of [0, 1]) for (const [l, reply, changed] of [["다른 고용주", () => json(200, OTHER), true], ["같은 ID 근로자", () => json(200, AS_WORKER), true], ["로그아웃", () => json(401, {}), true], ["403", () => json(403, {}), true], ["500", () => json(500, {}), false], ["통신 오류", () => new TypeError("x"), false]])
    test(`${at + 1}번째 /me ${l} → PUT 없음`, async () => { if (at) me(ok()); me(reply()); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.equal(e.sessionChanged, changed); assert.ok(!e.outcomeUnknown && !e.requestSent); });
  for (const [l, reply] of [["403", json(403, {})], ["500", json(500, {})], ["HTML", html(200)], ["통신 오류", new TypeError("x")]]) test("CSRF " + l + " → PUT 없음", async () => { fx.on("GET", CSRF_URL, reply); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(!e.outcomeUnknown); });
  test("이미 중단된 신호 → 요청 없음", async () => { const c = new AbortController(); c.abort(); const e = await fail(put(body(), c.signal)); assert.equal(fx.calls.length, 0); assert.ok(!e.outcomeUnknown); });
  for (const step of ["me", "csrf"]) test(step + " 대기 중 중단·시간 초과 → PUT 없음", async () => {
    for (const how of ["abort", "timeout"]) { const c = new AbortController(), d = deferred(); fx.on("GET", step === "me" ? ME_URL : CSRF_URL, d.promise); const p = fail(put(body(), c.signal)); await flush(); if (how === "abort") c.abort(); else clock.fire(UPDATE_TIMEOUT); const e = await p; assert.ok(!e.outcomeUnknown); }
    assert.equal(putCalls(fx).length, 0); assert.equal(clock.timers.size, 0);
  });
});

describe("성공 응답 검증(어긋나면 미확정)", () => {
  const bad = [["공고 ID", { jobPostingId: 2 }], ["일정 ID", { workScheduleId: 12 }], ["문자열 ID", { workScheduleId: "11" }], ["버전 감소", { termsVersion: 2 }], ["버전 +2", { termsVersion: 5 }], ["문자열 버전", { termsVersion: "4" }],
    ["버전 없음", { termsVersion: undefined }], ["상태 REMOVED", { status: "REMOVED" }], ["상태 없음", { status: undefined }], ["근무일 다름", { workDate: "2026-12-22" }], ["시작 다름", { plannedStartAt: "2026-12-20T22:00:00.000001" }], ["종료 null", { plannedEndAt: null }],
    ["휴게 누락", { breakStartAt: undefined, breakEndAt: undefined }], ["휴게 null", { breakStartAt: null, breakEndAt: null }], ["오프셋 붙음", { plannedStartAt: "2026-12-20T22:00:00+09:00" }]];
  for (const [l, patch] of bad) test(l, async () => { fx.on("PUT", PUT_URL(), json(200, receipt(patch))); const e = await fail(put()); assert.ok(e.outcomeUnknown && e.requestSent && !e.sessionChanged); });
  for (const [l, reply] of [["HTML", html(200)], ["배열", json(200, [])], ["null", json(200, null)], ["깨진 JSON", new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })]]) test("본문 " + l, async () => { fx.on("PUT", PUT_URL(), reply); assert.ok((await fail(put())).outcomeUnknown); });
  for (const st of [201, 202, 204, 206, 304, 429, 500, 502, 503]) test("HTTP " + st + " → 성공 아님·미확정", async () => { fx.on("PUT", PUT_URL(), [204, 304].includes(st) ? new Response(null, { status: st }) : json(st, receipt())); const e = await fail(put()); assert.ok(e.outcomeUnknown); });
  test("무변경 200(같은 버전)도 API 단계에서는 허용", async () => { fx.on("PUT", PUT_URL(), json(200, receipt({ termsVersion: 3 }))); assert.equal((await put()).termsVersion, 3); });
  test("소수초 표기 차이는 같은 값", async () => { fx.on("PUT", PUT_URL(), json(200, receipt({ plannedStartAt: "2026-12-20T22:00" }))); assert.equal((await put()).plannedStartAt, "2026-12-20T22:00"); });
  for (const [l, reply, changed] of [["500", () => json(500, {}), false], ["다른 고용주", () => json(200, OTHER), true], ["같은 ID 근로자", () => json(200, AS_WORKER), true], ["로그아웃", () => json(401, {}), true]])
    test("성공 뒤 /me " + l + " → 성공 표시 안 함, 미확정", async () => { me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(200, receipt())); const e = await fail(put()); assert.ok(e.outcomeUnknown); assert.equal(e.sessionChanged, changed); });
});

describe("전송 뒤 중단·통신 실패는 미확정", () => {
  test("통신 오류", async () => { fx.on("PUT", PUT_URL(), new TypeError("x")); const e = await fail(put()); assert.ok(e.outcomeUnknown && e.requestSent); assert.equal(e.status, null); });
  for (const how of ["abort", "timeout"]) test("PUT 대기 중 " + how, async () => { const c = new AbortController(); fx.on("PUT", PUT_URL(), deferred().promise); const p = fail(put(body(), c.signal)); await flush(20); assert.equal(sent, 1); if (how === "abort") c.abort(); else clock.fire(UPDATE_TIMEOUT); const e = await p; assert.ok(e.outcomeUnknown); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("200 본문 정지 → 시간 초과 → 미확정", async () => { fx.on("PUT", PUT_URL(), c => stalledBody(c.signal)); const p = fail(put()); await flush(20); clock.fire(UPDATE_TIMEOUT); assert.ok((await p).outcomeUnknown); });
});

describe("확정 거절", () => {
  const CODES = ["SCHEDULE_VERSION_CONFLICT", "SCHEDULE_ALREADY_CONFIRMED", "SCHEDULE_NOT_EDITABLE", "WORK_ALREADY_STARTED", "SCHEDULE_START_NOT_FUTURE", "SCHEDULE_START_TIME_UNAVAILABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_VERSION_EXHAUSTED"];
  for (const code of CODES) test("409 " + code + " → 코드·필드 보존, 서버 원문 미노출", async () => { fx.on("PUT", PUT_URL(), json(409, { code, field: "plannedStartAt", message: "SERVER-RAW" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.field, e.outcomeUnknown, e.requestSent], [409, code, "plannedStartAt", false, true]); assert.ok(!e.message.includes("SERVER-RAW")); });
  for (const [st, code] of [[400, "DUPLICATE_WORK_DATE"], [400, "INVALID_BREAK_TIME"], [404, "WORK_SCHEDULE_NOT_FOUND"], [415, "X"], [409, "UNKNOWN"]]) test(`${st} ${code} → 확정 거절`, async () => { fx.on("PUT", PUT_URL(), json(st, { code })); const e = await fail(put()); assert.equal(e.status, st); assert.ok(!e.outcomeUnknown); });
  for (const st of [400, 404, 409, 415]) for (const [l, reply] of [["HTML", () => html(st)], ["깨진 JSON", () => new Response("{", { status: st, headers: { "Content-Type": "application/json" } })], ["빈 본문", () => new Response(null, { status: st })]]) test(`${st} 본문 ${l} → 상태 유지`, async () => { fx.on("PUT", PUT_URL(), reply()); const e = await fail(put()); assert.equal(e.status, st); assert.ok(!e.outcomeUnknown); });
  for (const st of [400, 403, 404, 409]) test(st + " 본문 정지 → 시간 초과여도 받은 거절 상태 유지", async () => { fx.on("PUT", PUT_URL(), c => stalledBody(c.signal, st)); const p = fail(put()); await flush(20); clock.fire(UPDATE_TIMEOUT); const e = await p; assert.equal(e.status, st); assert.ok(!e.outcomeUnknown && e.requestSent); });
  // 상태(확정 거절)와 안내 문구가 서로 어긋나면 사용자가 잘못된 다음 행동을 고른다.
  for (const how of ["본문 정지", "거절 뒤 /me 500"]) test(`409 ${how} → 확정 거절인데 '미확정' 문구를 쓰지 않음`, async () => {
    if (how === "본문 정지") fx.on("PUT", PUT_URL(), c => stalledBody(c.signal, 409)); else { me(ok(), ok(), json(500, {})); fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); }
    const p = fail(put()); await flush(20); if (how === "본문 정지") clock.fire(UPDATE_TIMEOUT); const e = await p;
    assert.equal(e.outcomeUnknown, false); assert.doesNotMatch(e.message, /미확정/);
  });
  // 본문에서 이미 읽은 코드는 그 뒤 /me 일시 실패로 사라지면 안 된다(미확정 해제 판단에 쓰임).
  for (const [label, reply] of [["500", () => json(500, {})], ["통신 실패", () => new TypeError("offline")]]) {
    test("409 코드를 읽은 뒤 /me " + label + " → 상태·코드·필드·거절 안내 보존", async () => {
      me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT", field: "plannedStartAt" }));
      const e = await fail(put());
      assert.deepEqual([e.status, e.code, e.field, e.outcomeUnknown, e.requestSent, e.sessionChanged],
        [409, "SCHEDULE_VERSION_CONFLICT", "plannedStartAt", false, true, false]);
      assert.match(e.message, /조건 버전이 변경/); assert.doesNotMatch(e.message, /미확정/);
    });
  }
  for (const st of [400, 404, 409]) for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER]]) test(`${st} 뒤 ${l} → 거절 상태 유지 + 세션 변경`, async () => { me(ok(), ok(), json(200, who)); fx.on("PUT", PUT_URL(), json(st, {})); const e = await fail(put()); assert.equal(e.status, st); assert.ok(e.sessionChanged && !e.outcomeUnknown); });
});

describe("401·403 구분", () => {
  test("401 → 세션 변경, 확정 거절, 본문을 기다리지 않음", async () => { fx.on("PUT", PUT_URL(), c => stalledBody(c.signal, 401)); const e = await fail(put()); assert.equal(e.status, 401); assert.ok(e.sessionChanged && !e.outcomeUnknown); });
  test("같은 고용주의 기본 403 → 세션 유지", async () => { fx.on("PUT", PUT_URL(), json(403, {})); const e = await fail(put()); assert.equal(e.status, 403); assert.ok(!e.sessionChanged && !e.outcomeUnknown); });
  test("403 EMPLOYER_ROLE_REQUIRED → 세션 변경", async () => { fx.on("PUT", PUT_URL(), json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); assert.ok((await fail(put())).sessionChanged); });
  for (const [l, reply, changed] of [["다른 고용주", () => json(200, OTHER), true], ["같은 ID 근로자", () => json(200, AS_WORKER), true], ["로그아웃", () => json(401, {}), true], ["500", () => json(500, {}), false], ["통신 오류", () => new TypeError("x"), false]])
    test("403 뒤 /me " + l + " → 403 유지, 세션 변경 " + changed, async () => { me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(403, {})); const e = await fail(put()); assert.equal(e.status, 403); assert.equal(e.sessionChanged, changed); assert.ok(!e.outcomeUnknown); });
});

describe("D-2 재검증 보강(검증자): 거절 정보와 세션 안내", () => {
  for (const [l, reply] of [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, AS_WORKER)], ["로그아웃", () => json(401, {})], ["/me 403", () => json(403, {})]]) {
    test("409 코드 뒤 " + l + " → 상태·코드·필드 유지 + 세션 변경, 미확정 아님", async () => { me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT", field: "expectedTermsVersion" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.field, e.sessionChanged, e.outcomeUnknown, e.requestSent], [409, "SCHEDULE_VERSION_CONFLICT", "expectedTermsVersion", true, false, true]); });
    // 이 문구는 정보를 숨긴 뒤 '로그인 상태 확인' 버튼 옆에 나온다. 로그인 원인을 알려야 하고, 이전 계정의 저장 거절 내용을 다른 계정에 보이면 안 된다.
    // D-3 일반 회귀: 내부 거절 정보와 사용자에게 노출하는 인증 안내를 분리한다.
    test("409 코드 뒤 " + l + " → 안내는 저장 충돌이 아니라 로그인 확인", async () => {
      me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT", field: "expectedTermsVersion" }));
      const e = await fail(put());
      assert.match(e.message, /로그인/); assert.doesNotMatch(e.message, /조건 버전|최신 일정|미확정/);
      assert.deepEqual([e.status, e.code, e.field, e.sessionChanged, e.outcomeUnknown, e.requestSent],
        [409, "SCHEDULE_VERSION_CONFLICT", "expectedTermsVersion", true, false, true]);
    });
  }
  for (const st of [400, 404, 409, 415]) test(st + " 코드를 읽은 뒤 /me 통신 실패·중단 → 상태·코드·필드 유지", async () => { for (const how of ["offline", "abort", "timeout"]) { const c = new AbortController(); me(ok(), ok(), how === "offline" ? new TypeError("x") : deferred().promise); fx.on("PUT", PUT_URL(), json(st, { code: "DUPLICATE_WORK_DATE", field: "workDate", message: "SERVER-RAW" })); const p = fail(put(body(), c.signal)); await flush(20); if (how === "abort") c.abort(); if (how === "timeout") clock.fire(UPDATE_TIMEOUT); const e = await p; assert.deepEqual([e.status, e.code, e.field, e.outcomeUnknown, e.sessionChanged], [st, "DUPLICATE_WORK_DATE", "workDate", false, false], how); assert.doesNotMatch(e.message, /미확정|SERVER-RAW/); } });
  test("500 응답 뒤 처리 실패는 여전히 미확정", async () => { fx.on("PUT", PUT_URL(), c => stalledBody(c.signal, 500)); const p = fail(put()); await flush(20); clock.fire(UPDATE_TIMEOUT); const e = await p; assert.ok(e.outcomeUnknown); });
});

describe("D-3 재검증 보강(검증자): 모든 거절 상태의 로그인 안내", () => {
  for (const st of [400, 404, 409, 415]) for (const [l, reply] of [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, AS_WORKER)], ["로그아웃", () => json(401, {})]])
    test(st + " 뒤 " + l + " → 로그인 안내, 상태·코드·필드 유지", async () => { me(ok(), ok(), reply()); fx.on("PUT", PUT_URL(), json(st, { code: "DUPLICATE_WORK_DATE", field: "workDate" })); const e = await fail(put()); assert.match(e.message, /로그인/); assert.doesNotMatch(e.message, /근무일|미확정/); assert.deepEqual([e.status, e.code, e.field, e.sessionChanged, e.outcomeUnknown], [st, "DUPLICATE_WORK_DATE", "workDate", true, false]); });
  test("409 코드 없는 본문 뒤 다른 고용주 → 로그인 안내", async () => { me(ok(), ok(), json(200, OTHER)); fx.on("PUT", PUT_URL(), html(409)); const e = await fail(put()); assert.match(e.message, /로그인/); assert.deepEqual([e.status, e.code, e.sessionChanged], [409, null, true]); });
  test("같은 회원이면 409 원래 안내 그대로", async () => { fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); const e = await fail(put()); assert.match(e.message, /조건 버전이 변경/); assert.equal(e.sessionChanged, false); });
});
