// farmWorkGroupUpdateApi.ts(최신 공고 조회, CSRF, PUT, 응답 검증) 단위 테스트(검증자 작성, 2026-12-03).
// 모의 fetch만 쓴다. 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { AS_OF, CSRF_URL, FROM, ME_URL, MINE_URL, POSTING, PUT_URL, UPDATE_TIMEOUT, VERSIONS, body, bodyOf, flow, mine, noop, posting, putCalls, receipt, snapshot } from "./farm-work-group-update-support.mjs";
const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmWorkGroupUpdateApi.ts");
const ID = EMPLOYER.id, OTHER = { ...EMPLOYER, id: 2003 }, AS_WORKER = { ...WORKER, id: ID };
let fx, clock, logs, sent;
const put = (input = body(), signal, snap = snapshot()) => api.updateWorkGroup(ID, snap, input, signal, () => sent++);
const fail = async p => { const e = await p.then(() => assert.fail("실패해야 함"), x => x); assert.ok(e instanceof api.FarmWorkGroupError, String(e?.stack ?? e)); return e; };
const me = (...replies) => { for (const r of replies) fx.on("GET", ME_URL, r); };
const ok = () => json(200, EMPLOYER);
const onPut = r => fx.on("PUT", PUT_URL(), r);
const PEOPLE = [["다른 고용주", () => json(200, OTHER)], ["같은 ID 근로자", () => json(200, AS_WORKER)], ["로그아웃", () => json(401, {})], ["/me 403", () => json(403, {})]];
const GLITCH = [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]];
beforeEach(() => { fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]); logs = captureConsole(); sent = 0; fx.always("GET", ME_URL, () => json(200, EMPLOYER)).always("GET", CSRF_URL, () => json(200, CSRF)); });
afterEach(() => {
  clock.restore(); logs.restore(); assert.deepEqual(fx.unexpected, []); assert.equal(clock.timers.size, 0, "남은 타이머 없음");
  for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes("SERVER-RAW") && !l.includes(EMPLOYER.name));
  for (const c of fx.calls) assert.ok(!c.url.includes(CSRF.token) && !c.url.includes("?") && !c.url.includes("FACILITY"));
});

describe("최신 공고 조회", () => {
  test("/me → 내 공고 → /me, 전체 일정·asOf 9자리 유지", async () => { fx.on("GET", MINE_URL, json(200, mine())); const s = await api.getWorkGroupPosting(ID, POSTING); assert.deepEqual(flow(fx), ["me", "mine", "me"]); assert.equal(s.asOf, AS_OF); assert.deepEqual(s.posting.schedules.map(x => x.workScheduleId).sort(), [11, 12, 13]); });
  test("null 작업군 유지", async () => { fx.on("GET", MINE_URL, json(200, mine(posting({ workGroupId: null })))); assert.equal((await api.getWorkGroupPosting(ID, POSTING)).posting.workGroupId, null); });
  test("없는 공고 404", async () => { fx.on("GET", MINE_URL, json(200, mine())); const e = await fail(api.getWorkGroupPosting(ID, 9)); assert.deepEqual([e.status, e.sessionChanged], [404, false]); });
  for (const v of [0, -1, 1.5, "1", null]) test("잘못된 ID " + v + " → 요청 없음", async () => { assert.equal((await fail(api.getWorkGroupPosting(ID, v))).status, 400); assert.equal(fx.calls.length, 0); });
  for (const st of [401, 403]) test(st + " → 세션 변경", async () => { fx.on("GET", MINE_URL, json(st, {})); assert.ok((await fail(api.getWorkGroupPosting(ID, POSTING))).sessionChanged); });
  for (const [l, r] of GLITCH) test(l + " → 세션 변경 아님", async () => { fx.on("GET", MINE_URL, r()); const e = await fail(api.getWorkGroupPosting(ID, POSTING)); assert.ok(!e.sessionChanged && !e.outcomeUnknown); });
  for (const [l, r] of PEOPLE) for (const late of [false, true]) test(l + (late ? "(조회 뒤)" : "(조회 전)") + " → 세션 변경", async () => { fx.on("GET", MINE_URL, json(200, mine())); if (late) me(ok()); me(r()); assert.ok((await fail(api.getWorkGroupPosting(ID, POSTING))).sessionChanged); });
});

describe("저장 순서와 요청", () => {
  test("/me → CSRF → /me → PUT → /me, 쿠키·옵션·헤더·본문", async () => {
    onPut(json(200, receipt({ leak: "SERVER-RAW" }))); const r = await put(); assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT", "me"]); assert.equal(sent, 1);
    const c = putCalls(fx)[0]; assert.equal(c.url, "/api/farm/job-postings/1/work-group"); assert.deepEqual([c.init.credentials, c.init.cache, c.init.redirect], ["same-origin", "no-store", "error"]); assert.ok(c.signal instanceof AbortSignal);
    assert.deepEqual(c.init.headers, { Accept: "application/json", "Content-Type": "application/json", [CSRF.headerName]: CSRF.token }); assert.deepEqual(bodyOf(c), body(), "작업군·전체 버전 외 필드(일급·정원·시간·상태) 없음"); assert.deepEqual(r, receipt()); assert.ok(Object.isFrozen(r) && Object.isFrozen(r.schedules));
  });
  test("입력 순서가 섞여도 정렬해 전송, 추가 필드는 버림", async () => { onPut(json(200, receipt())); await put({ ...body(), dailyWage: 1, expectedSchedules: [...VERSIONS].reverse().map(v => ({ ...v, status: "OPEN" })) }); assert.deepEqual(bodyOf(putCalls(fx)[0]), body()); });
  for (const name of ["X-CSRF-TOKEN", "x-xsrf-token"]) test("허용 헤더 " + name, async () => { fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: name })); onPut(json(200, receipt())); await put(); assert.equal(putCalls(fx)[0].init.headers[name], CSRF.token); });
  for (const c of [{ headerName: "X-Other" }, { headerName: "Authorization" }, { headerName: "Cookie" }, { headerName: "" }, { token: "" }, { token: "  " }, { token: "a\r\nX: 1" }, { token: "a\nb" }, { token: 3 }]) test("잘못된 CSRF " + JSON.stringify(c) + " → PUT 없음", async () => { fx.on("GET", CSRF_URL, json(200, { ...CSRF, ...c })); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(!e.requestSent && !e.outcomeUnknown); assert.equal(sent, 0); });
  for (const [l, b] of [["작업군 오류", body("UNKNOWN")], ["일정 누락", body(undefined, VERSIONS.slice(0, 2))], ["REMOVED 누락 대신 중복", body(undefined, [VERSIONS[0], VERSIONS[1], VERSIONS[1]])], ["다른 버전", body(undefined, [{ ...VERSIONS[0], termsVersion: 4 }, ...VERSIONS.slice(1)])], ["없는 일정", body(undefined, [{ ...VERSIONS[0], workScheduleId: 99 }, ...VERSIONS.slice(1)])], ["null 항목", body(undefined, [null, ...VERSIONS.slice(1)])], ["문자열 ID", body(undefined, [{ workScheduleId: "11", termsVersion: 3 }, ...VERSIONS.slice(1)])], ["목록 아님", { workGroupId: "FACILITY_HARVEST", expectedSchedules: null }]]) test("본문 " + l + " → 요청 없음", async () => { assert.equal((await fail(put(b))).status, 400); assert.equal(fx.calls.length, 0); });
});

describe("전송 전 실패", () => {
  for (const at of [0, 1]) { for (const [l, r] of PEOPLE) test(`${at + 1}번째 /me ${l} → PUT 없음, 세션 변경`, async () => { if (at) me(ok()); me(r()); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(e.sessionChanged && !e.outcomeUnknown && !e.requestSent); assert.match(e.message, /로그인/); });
    for (const [l, r] of GLITCH) test(`${at + 1}번째 /me ${l} → PUT 없음, 세션 변경 아님`, async () => { if (at) me(ok()); me(r()); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(!e.sessionChanged && !e.outcomeUnknown); }); }
  for (const [l, r] of [["500", json(500, {})], ["HTML", html(200)], ["통신 오류", new TypeError("x")]]) test("CSRF " + l + " → PUT 없음", async () => { fx.on("GET", CSRF_URL, r); const e = await fail(put()); assert.equal(putCalls(fx).length, 0); assert.ok(!e.outcomeUnknown); });
  test("이미 중단된 신호 → 요청 없음", async () => { const c = new AbortController(); c.abort(); assert.ok(!(await fail(put(body(), c.signal))).outcomeUnknown); assert.equal(fx.calls.length, 0); });
  for (const url of [ME_URL, CSRF_URL]) for (const how of ["중단", "시간 초과"]) test(url + " 대기 중 " + how + " → PUT 없음", async () => { const c = new AbortController(); fx.on("GET", url, deferred().promise); const p = fail(put(body(), c.signal)); await flush(); if (how === "중단") c.abort(); else clock.fire(UPDATE_TIMEOUT); assert.ok(!(await p).outcomeUnknown); assert.equal(putCalls(fx).length, 0); });
});

describe("성공 응답 검증", () => {
  const rows = f => ({ schedules: f(structuredClone(receipt().schedules)) });
  for (const [l, patch] of [["공고 ID", { jobPostingId: 2 }], ["문자열 공고 ID", { jobPostingId: "1" }], ["다른 작업군", { workGroupId: "OPEN_FIELD_TRANSPLANTING" }], ["작업군 null", { workGroupId: null }], ["changed 누락", { changed: undefined }], ["changed 문자열", { changed: "true" }], ["실제 변경인데 changed=false", noop("FACILITY_HARVEST")], ["일정 누락", rows(r => r.slice(0, 2))], ["일정 추가", rows(r => [...r, { workScheduleId: 14, termsVersion: 1, changed: false }])], ["일정 중복", rows(r => [r[0], r[0], r[2]])], ["모르는 일정", rows(r => [{ ...r[0], workScheduleId: 99 }, r[1], r[2]])], ["버전 +2", rows(r => { r[0].termsVersion = 5; return r; })], ["버전 그대로", rows(r => { r[0].termsVersion = 3; return r; })], ["문자열 버전", rows(r => { r[0].termsVersion = "4"; return r; })], ["대상인데 changed=false", rows(r => { r[1].changed = false; return r; })], ["REMOVED changed=true", rows(r => { r[2].changed = true; return r; })], ["REMOVED 버전 +1", rows(r => { r[2].termsVersion = 6; return r; })], ["null 항목", rows(r => [null, r[1], r[2]])], ["목록 아님", { schedules: {} }]])
    test("어긋남: " + l + " → 미확정", async () => { onPut(json(200, receipt(patch))); const e = await fail(put()); assert.ok(e.outcomeUnknown && e.requestSent && !e.sessionChanged); });
  test("응답 일정 순서는 달라도 됨", async () => { onPut(json(200, receipt(rows(r => r.reverse())))); assert.equal((await put()).changed, true); });
  test("같은 작업군 no-op: 전체 버전 유지·changed=false", async () => { onPut(json(200, noop())); const r = await put(body(FROM)); assert.equal(r.changed, false); assert.deepEqual(r.schedules.map(x => x.termsVersion), [3, 1, 5]); });
  for (const [l, v] of [["changed=true", { ...noop(), changed: true }], ["버전 증가", { ...noop(), schedules: receipt().schedules }]]) test("no-op 응답인데 " + l + " → 미확정", async () => { onPut(json(200, v)); assert.ok((await fail(put(body(FROM)))).outcomeUnknown); });
  test("기존 null → 선택값은 실제 변경", async () => { onPut(json(200, receipt())); assert.equal((await put(body(), undefined, snapshot(posting({ workGroupId: null })))).changed, true); });
  for (const [l, r] of [["HTML", () => html(200)], ["배열", () => json(200, [])], ["null", () => json(200, null)], ["깨진 JSON", () => new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })]]) test("본문 " + l + " → 미확정", async () => { onPut(r()); assert.ok((await fail(put())).outcomeUnknown); });
  for (const st of [201, 202, 204, 206, 304, 429, 500, 502, 503]) test("HTTP " + st + " → 성공 아님·미확정", async () => { onPut([204, 304].includes(st) ? new Response(null, { status: st }) : json(st, receipt())); const e = await fail(put()); assert.ok(e.outcomeUnknown && !e.sessionChanged); });
  for (const [l, r] of PEOPLE) test("성공 뒤 " + l + " → 성공 표시 안 함, 미확정, 로그인 안내", async () => { me(ok(), ok(), r()); onPut(json(200, receipt())); const e = await fail(put()); assert.ok(e.outcomeUnknown && e.sessionChanged); assert.match(e.message, /로그인/); });
  for (const [l, r] of GLITCH) test("성공 뒤 /me " + l + " → 미확정", async () => { me(ok(), ok(), r()); onPut(json(200, receipt())); const e = await fail(put()); assert.ok(e.outcomeUnknown && !e.sessionChanged); });
  test("통신 오류 → 미확정", async () => { onPut(new TypeError("x")); const e = await fail(put()); assert.ok(e.outcomeUnknown && e.requestSent); });
  for (const how of ["중단", "시간 초과"]) test("PUT 대기 중 " + how + " → 미확정", async () => { const c = new AbortController(); onPut(deferred().promise); const p = fail(put(body(), c.signal)); await flush(20); if (how === "중단") c.abort(); else clock.fire(UPDATE_TIMEOUT); assert.ok((await p).outcomeUnknown); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("200 본문 정지 → 미확정", async () => { onPut(c => stalledBody(c.signal)); const p = fail(put()); await flush(20); clock.fire(UPDATE_TIMEOUT); assert.ok((await p).outcomeUnknown); });
});

describe("확정 거절", () => {
  const CODES = [["SCHEDULE_VERSION_CONFLICT", /일정 또는 조건/], ["JOB_POSTING_ALREADY_CONFIRMED", /확정 근무/], ["WORK_ALREADY_STARTED", /이미 시작/], ["WORK_GROUP_NOT_EDITABLE", /모집 일정/], ["TIME_ZONE_UNAVAILABLE", /시간대/], ["SCHEDULE_VERSION_EXHAUSTED", /버전/]];
  for (const [code, re] of CODES) test("409 " + code, async () => { onPut(json(409, { code, message: "SERVER-RAW" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.outcomeUnknown, e.requestSent, e.sessionChanged], [409, code, false, true, false]); assert.match(e.message, re); assert.ok(!e.message.includes("SERVER-RAW")); });
  for (const [st, code] of [[400, "INVALID_EXPECTED_SCHEDULES"], [404, "JOB_POSTING_NOT_FOUND"], [409, "UNKNOWN"], [415, "X"]]) test(st + " " + code, async () => { onPut(json(st, { code, message: "SERVER-RAW" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.outcomeUnknown], [st, code, false]); assert.ok(!e.message.includes("SERVER-RAW")); });
  for (const st of [400, 403, 404, 409, 415]) {
    for (const [l, r] of [["HTML", () => html(st)], ["깨진 JSON", () => new Response("{", { status: st, headers: { "Content-Type": "application/json" } })], ["빈 본문", () => new Response(null, { status: st })]]) test(st + " 본문 " + l + " → 상태 유지", async () => { onPut(r()); const e = await fail(put()); assert.equal(e.status, st); assert.ok(!e.outcomeUnknown && !e.sessionChanged); });
    test(st + " 본문 정지 → 시간 초과여도 상태 유지, '미확정' 안내 없음", async () => { onPut(c => stalledBody(c.signal, st)); const p = fail(put()); await flush(20); clock.fire(UPDATE_TIMEOUT); const e = await p; assert.equal(e.status, st); assert.ok(!e.outcomeUnknown && e.requestSent); assert.doesNotMatch(e.message, /미확정/); });
    for (const [l, r] of GLITCH) test(st + " 뒤 /me " + l + " → 상태·코드 유지", async () => { me(ok(), ok(), r()); onPut(json(st, { code: "SCHEDULE_VERSION_CONFLICT" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.outcomeUnknown, e.sessionChanged], [st, "SCHEDULE_VERSION_CONFLICT", false, false]); assert.doesNotMatch(e.message, /미확정/); });
    for (const [l, r] of PEOPLE) test(st + " 뒤 " + l + " → 상태·코드 유지 + 로그인 안내", async () => { me(ok(), ok(), r()); onPut(json(st, { code: "SCHEDULE_VERSION_CONFLICT" })); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.outcomeUnknown, e.sessionChanged], [st, "SCHEDULE_VERSION_CONFLICT", false, true]); assert.match(e.message, /로그인/); assert.doesNotMatch(e.message, /조건이 변경|보안/); });
  }
  test("401 → 본문을 기다리지 않고 세션 변경", async () => { onPut(c => stalledBody(c.signal, 401)); const e = await fail(put()); assert.deepEqual([e.status, e.sessionChanged, e.outcomeUnknown], [401, true, false]); });
  test("403 EMPLOYER_ROLE_REQUIRED → 세션 변경", async () => { onPut(json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); assert.ok((await fail(put())).sessionChanged); });
  test("같은 고용주의 기본 403 → 세션 유지, 보안 안내", async () => { onPut(json(403, {})); const e = await fail(put()); assert.ok(!e.sessionChanged); assert.match(e.message, /보안/); });
});

describe("PR 리뷰: 준비 뒤 일부 날짜 모집 취소", () => {
  test("한 날짜는 같은 버전 미변경, 나머지는 +1인 정상 응답 수용", async () => {
    const expected = receipt({ schedules: receipt().schedules.map(row => row.workScheduleId === 12
      ? { ...row, termsVersion: 1, changed: false } : row) });
    onPut(json(200, expected));
    assert.deepEqual(await put(), expected);
    assert.equal(putCalls(fx).length, 1);
    assert.deepEqual(bodyOf(putCalls(fx)[0]), body());
  });
  test("전체 changed=true인데 변경 일정이 하나도 없으면 미확정", async () => {
    onPut(json(200, { ...noop("FACILITY_HARVEST"), changed: true }));
    assert.ok((await fail(put())).outcomeUnknown);
  });
});

// 2026-12-03 PR 피드백 재검증에서 추가
describe("PR 피드백 재검증: 취소 허용과 거절의 경계", () => {
  const cancelled = (patch = {}) => receipt({ schedules: receipt().schedules.map(row => row.workScheduleId === 12 ? { workScheduleId: 12, termsVersion: 1, changed: false, ...patch } : row) });
  for (const [l, v] of [["취소 날짜인데 버전 +1", cancelled({ termsVersion: 2 })], ["취소 날짜 버전 감소", cancelled({ termsVersion: 0 })], ["변경인데 버전 그대로", cancelled({ changed: true })], ["변경인데 버전 +2", cancelled({ changed: true, termsVersion: 3 })], ["기존 REMOVED 변경", receipt({ schedules: receipt().schedules.map(r => r.workScheduleId === 13 ? { ...r, termsVersion: 6, changed: true } : r) })], ["기존 REMOVED 변경만 있음", receipt({ schedules: [{ workScheduleId: 11, termsVersion: 3, changed: false }, { workScheduleId: 12, termsVersion: 1, changed: false }, { workScheduleId: 13, termsVersion: 6, changed: true }] })], ["취소 날짜 누락", receipt({ schedules: receipt().schedules.filter(r => r.workScheduleId !== 12) })], ["취소 날짜 중복", (c => ({ ...c, schedules: [c.schedules[1], c.schedules[1], c.schedules[2]] }))(cancelled())], ["전체 changed=false인데 일부 변경", { ...cancelled(), changed: false }]]) test(l + " → 미확정", async () => { onPut(json(200, v)); const e = await fail(put()); assert.ok(e.outcomeUnknown && !e.sessionChanged); });
  test("no-op인데 한 날짜만 변경 → 미확정", async () => { onPut(json(200, { ...noop(), schedules: noop().schedules.map(r => r.workScheduleId === 11 ? { ...r, termsVersion: 4, changed: true } : r) })); assert.ok((await fail(put(body(FROM)))).outcomeUnknown); });
});
