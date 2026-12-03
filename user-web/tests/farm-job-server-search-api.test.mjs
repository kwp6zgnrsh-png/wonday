// 검색 조건 정리·전송과 검색 지역 API 클라이언트 단위 테스트(검증자 작성, 2026-12-03). 모의 fetch만 사용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { page } from "./farm-job-support.mjs";
import { CHOICE, CSRF_URL, ID, ME_URL, OPTIONS_URL, POSTING, REGION_URL, TIMEOUT, flow, ok, options, putCalls, region, request, stored } from "./farm-job-server-search-support.mjs";
const vite = await viteServer(); after(() => vite.close());
const { emptyServerSearch: empty, normalizeServerSearch: normalize, serverSearchParams: params } = await vite.ssrLoadModule("/src/domains/farm/model/farmServerSearch.ts");
const { getFarmPostings } = await vite.ssrLoadModule("/src/domains/farm/api/farmJobApi.ts");
const { getJobSearchOptions, getPostingSearchRegion, putPostingSearchRegion } = await vite.ssrLoadModule("/src/domains/farm/api/farmJobSearchApi.ts");
let fx, clock, me;
beforeEach(() => { fx = installFetch(); clock = installApplyTimers([TIMEOUT, 15000]); me = EMPLOYER; fx.always("GET", ME_URL, () => me ? json(200, me) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)); });
afterEach(() => { assert.deepEqual(clock.delays(), [], "타이머 정리"); clock.restore(); assert.deepEqual(fx.unexpected, []); });
const fail = async p => { try { await p; } catch (e) { return e; } assert.fail("거절되어야 함"); };
const put = (body = request(), signal, sent) => putPostingSearchRegion(ID, POSTING, body, signal, sent);
const onPut = r => fx.on("PUT", REGION_URL(), r);

describe("조건 정리", () => {
  for (const [l, c] of [["탭", "\t"], ["줄바꿈", "\n"], ["nbsp", " "], ["전각", "　"], ["BOM", "﻿"], ["줄 구분", " "], ["좁은 nbsp", " "]])
    test("공백 정리: " + l, () => assert.equal(normalize({ ...empty, q: c + "사과" + c + c + "배" + c }).q, "사과 배"));
  test("서버와 같은 순서: 정리·소문자·중복 제거 뒤 제한", () => {
    assert.equal(normalize({ ...empty, q: "Apple ".repeat(50) }).q, "apple");
    assert.equal(normalize({ ...empty, q: "a b c d e f g h i j A B" }).q, "a b c d e f g h i j");
    assert.equal([...normalize({ ...empty, q: "가".repeat(49) + " " + "나".repeat(50) }).q].length, 100);
    assert.throws(() => normalize({ ...empty, q: "가".repeat(50) + " " + "나".repeat(50) }));
  });
  test("개수 제한·형식·빈 값 거절", () => {
    for (const bad of [{ regions: ["4"] }, { regions: ["415"] }, { regions: ["４１"] }, { regions: [""] }, { regions: Array(101).fill("41") }, { cropCodes: ["A-1"] }, { cropCodes: ["A".repeat(41)] }, { cropCodes: Array(101).fill("A") },
      { workGroupIds: Array(7).fill("OPEN_FIELD_HARVEST") }, { dates: Array(367).fill("2026-12-20") }, { dates: ["2026-2-3"] }, { startTime: "9:00" }, { endTime: "24:00" }, { startTime: "17:00", endTime: "09:00" }, { regions: null }])
      assert.throws(() => normalize({ ...empty, ...bad }), JSON.stringify(bad).slice(0, 60));
  });
  test("한쪽 시간만 허용, 배열 중복 제거, 원본 불변", () => {
    const source = Object.freeze({ ...empty, dates: Object.freeze(["2026-12-21", "2026-12-20", "2026-12-21"]), startTime: "09:00" });
    const v = normalize(source); assert.deepEqual(v.dates, ["2026-12-20", "2026-12-21"]); assert.equal(v.endTime, ""); assert.equal(source.dates.length, 3);
    assert.equal(normalize({ ...empty, endTime: "18:00" }).endTime, "18:00");
  });
});

describe("목록 요청에 조건 전달", () => {
  const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?"));
  test("모든 조건이 반복 파라미터와 정리된 q로 전달된다", async () => {
    me = WORKER; const search = { regions: ["41", "41500", "11110"], cropCodes: ["B1", "A1"], workGroupIds: ["OPEN_FIELD_HARVEST", "FACILITY_HARVEST"], dates: ["2026-12-21", "2026-12-20"], startTime: "09:00", endTime: "18:00", q: "  사과%  A_b & C+d " };
    const q = new URLSearchParams({ page: "2", size: "20" }); for (const [k, v] of params(search)) q.append(k, v);
    fx.on("GET", "/api/farm/job-postings?" + q, ok(page([], { page: 2 })));
    await getFarmPostings(WORKER.id, 2, 20, undefined, search);
    const sent = new URL("http://x" + lists()[0].url).searchParams;
    assert.deepEqual(sent.getAll("regions"), ["11110", "41"]); assert.deepEqual(sent.getAll("cropCodes"), ["A1", "B1"]); assert.deepEqual(sent.getAll("workGroupIds"), ["FACILITY_HARVEST", "OPEN_FIELD_HARVEST"]);
    assert.deepEqual(sent.getAll("dates"), ["2026-12-20", "2026-12-21"]); assert.equal(sent.get("startTime"), "09:00"); assert.equal(sent.get("endTime"), "18:00"); assert.equal(sent.get("q"), "사과% a_b & c+d"); assert.equal(sent.get("page"), "2");
  });
  test("조건이 없으면 기존 주소 그대로", async () => { me = WORKER; fx.on("GET", "/api/farm/job-postings?page=0&size=20", ok(page([]))); await getFarmPostings(WORKER.id); assert.equal(lists().length, 1); });
  test("잘못된 조건이면 요청을 보내지 않음", async () => { await fail(getFarmPostings(WORKER.id, 0, 20, undefined, { ...empty, q: "😀".repeat(101) })); assert.equal(lists().length, 0); });
});

describe("선택지·지역 조회", () => {
  test("선택지: 앞뒤 세션 확인, no-store", async () => { fx.on("GET", OPTIONS_URL, ok(options())); assert.deepEqual(await getJobSearchOptions(ID), options()); assert.deepEqual(flow(fx), ["me", "options", "me"]); assert.equal(fx.calls[1].init.cache, "no-store"); assert.equal(fx.calls[1].init.redirect, "error"); });
  for (const [l, bad] of [["배열 아님", options({ crops: {} })], ["코드 짝 오류", options({ districts: [{ provinceCode: "11", code: "41500", provinceName: "a", name: "b" }] })], ["이름 누락", options({ districts: [{ provinceCode: "41", code: "41500", name: "b" }] })], ["null", null]])
    test("선택지 응답 거절: " + l, async () => { fx.on("GET", OPTIONS_URL, ok(bad)); assert.equal((await fail(getJobSearchOptions(ID))).outcomeUnknown, false); });
  test("지역 조회: null 보존", async () => { fx.on("GET", REGION_URL(), ok(region())); assert.deepEqual(await getPostingSearchRegion(ID, POSTING), region()); });
  for (const [l, bad] of [["다른 공고", region({ jobPostingId: 2 })], ["한쪽만 null", region({ provinceCode: "41" })], ["짝 오류", stored("41500", 1, { provinceCode: "11" })], ["버전 음수", region({ version: -1 })], ["버전 문자", region({ version: "0" })], ["시각 오류", stored("41500", 1, { confirmedAt: "x" })], ["출처 오류", stored("41500", 1, { source: "AUTO" })], ["주소 없음", region({ workLocation: null })]])
    test("지역 응답 거절: " + l, async () => { fx.on("GET", REGION_URL(), ok(bad)); await fail(getPostingSearchRegion(ID, POSTING)); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) {
    test("요청 전 " + l + " → 조회하지 않음", async () => { me = who; assert.equal((await fail(getPostingSearchRegion(ID, POSTING))).sessionChanged, true); assert.deepEqual(flow(fx), ["me"]); });
    test("응답 뒤 " + l + " → 결과를 쓰지 않음", async () => { fx.on("GET", REGION_URL(), () => { me = who; return ok(stored()); }); assert.equal((await fail(getPostingSearchRegion(ID, POSTING))).sessionChanged, true); });
  }
});

describe("지역 저장", () => {
  test("me → csrf → me → PUT → me 순서, 본문·헤더·전송 알림 1회", async () => {
    onPut(ok(stored())); let sent = 0; assert.deepEqual(await put(request(), undefined, () => { sent++; assert.equal(putCalls(fx).length, 0); }), stored());
    assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT", "me"]); assert.equal(sent, 1);
    const c = putCalls(fx)[0]; assert.equal(c.init.body, '{"expectedVersion":0,"provinceCode":"41","districtCode":"41500","confirmed":true}');
    assert.equal(c.init.headers["X-CSRF-TOKEN"], CSRF.token); assert.equal(c.init.headers["Content-Type"], "application/json"); assert.equal(c.init.credentials, "same-origin");
  });
  for (const [l, bad] of [["미확인", { ...request(), confirmed: false }], ["짝 오류", request({ provinceCode: "11", districtCode: "41500" })], ["버전 소수", request(CHOICE, 0.5)], ["버전 초과", request(CHOICE, 2147483648)], ["코드 형식", request({ provinceCode: "41", districtCode: "4150" })], ["null", null]])
    test("잘못된 입력은 요청 없음: " + l, async () => { assert.equal((await fail(put(bad))).outcomeUnknown, false); assert.equal(fx.calls.length, 0); });
  for (const st of [400, 403, 404, 409, 415]) test(st + " → 거절 확정(미확정 아님), 상태·코드 보존", async () => { onPut(json(st, { code: "X", message: "<b>서버 원문</b>" })); const e = await fail(put()); assert.equal(e.status, st); assert.equal(e.code, "X"); assert.equal(e.outcomeUnknown, false); assert.equal(e.sessionChanged, false); assert.doesNotMatch(e.message, /서버 원문/); });
  test("401 → 세션 만료", async () => { onPut(json(401, {})); const e = await fail(put()); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, false); });
  test("403 역할 코드 → 세션 변경", async () => { onPut(json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); assert.equal((await fail(put())).sessionChanged, true); });
  for (const st of [500, 503, 302, 429]) test(st + " → 미확정", async () => { onPut(json(st, {})); assert.equal((await fail(put())).outcomeUnknown, true); });
  for (const [l, r] of [["통신 오류", new TypeError("x")], ["HTML 200", html(200)], ["다른 지역 200", ok(stored("41110"))], ["낮은 버전 200", "low"], ["null 200", ok(null)]])
    test("전송 뒤 " + l + " → 미확정", async () => { if (r === "low") { onPut(ok(stored("41500", 1))); assert.equal((await fail(put(request(CHOICE, 5)))).outcomeUnknown, true); return; } onPut(r); assert.equal((await fail(put())).outcomeUnknown, true); });
  test("전송 뒤 20초 시간 초과 → 미확정, 본문만 늦어도 같음", async () => { for (const r of [deferred().promise, c => stalledBody(c.signal)]) { onPut(r); const p = fail(put()); await flush(10); clock.fire(TIMEOUT); assert.equal((await p).outcomeUnknown, true); } });
  test("409 본문이 멈춰도 시간 초과 뒤 409로 확정", async () => { onPut(c => stalledBody(c.signal, 409)); const p = fail(put()); await flush(10); clock.fire(TIMEOUT); const e = await p; assert.equal(e.status, 409); assert.equal(e.outcomeUnknown, false); });
  for (const [l, set] of [["csrf 503", () => fx.on("GET", CSRF_URL, json(503, {}))], ["csrf 금지 헤더", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "Authorization" }))], ["csrf 줄바꿈", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, token: "a\r\nb" }))], ["me 500", () => fx.on("GET", ME_URL, json(500, {}))]])
    test("전송 전 실패(" + l + ") → PUT 없음·미확정 아님", async () => { set(); let sent = 0; const e = await fail(put(request(), undefined, () => sent++)); assert.equal(e.outcomeUnknown, false); assert.equal(sent, 0); assert.equal(putCalls(fx).length, 0); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) {
    test("CSRF 사이 " + l + " → PUT 없음", async () => { fx.on("GET", CSRF_URL, () => { me = who; return json(200, CSRF); }); assert.equal((await fail(put())).sessionChanged, true); assert.equal(putCalls(fx).length, 0); });
    test("PUT 200 뒤 " + l + " → 성공으로 쓰지 않고 미확정", async () => { onPut(() => { me = who; return ok(stored()); }); const e = await fail(put()); assert.equal(e.sessionChanged, true); assert.equal(e.outcomeUnknown, true); });
  }
  test("PUT 200 뒤 세션 확인 일시 실패 → 미확정(계정 변경 아님)", async () => { onPut(() => { fx.on("GET", ME_URL, json(503, {})); return ok(stored()); }); const e = await fail(put()); assert.equal(e.outcomeUnknown, true); assert.equal(e.sessionChanged, false); });
  test("409 뒤 세션 확인 일시 실패 → 409 유지", async () => { onPut(() => { fx.on("GET", ME_URL, json(503, {})); return json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" }); }); const e = await fail(put()); assert.equal(e.status, 409); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); });
  test("이미 중단된 신호 → 요청 없음", async () => { const c = new AbortController(); c.abort(); await fail(put(request(), c.signal)); assert.equal(fx.calls.length, 0); });
  test("전송 뒤 중단 → 같은 신호로 중단·미확정", async () => { const c = new AbortController(); onPut(deferred().promise); const p = fail(put(request(), c.signal)); await flush(10); c.abort(); assert.equal((await p).outcomeUnknown, true); assert.ok(putCalls(fx)[0].signal.aborted); });
});

 test("[PR126 P2-1] 주소 한도 초과는 인증·목록 fetch 전에 거절",async()=>{
  const dates=Array.from({length:366},(_,i)=>new Date(Date.UTC(2026,0,i+1)).toISOString().slice(0,10));
  const before=fx.calls.length;
  await assert.rejects(getFarmPostings(WORKER.id,0,20,undefined,{...empty,dates,cropCodes:Array.from({length:100},(_,i)=>"C"+i)}),/줄여/);
  assert.equal(fx.calls.length,before);
 });

// PR #126 P2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("P2-1 재검증 보강", () => {
  const P = "/api/farm/job-postings?page=2147483647&size=100", days = n => Array.from({ length: n }, (_, i) => new Date(Date.UTC(2026, 0, i + 1)).toISOString().slice(0, 10));
  const N = Math.floor((4096 - P.length - 4) / 17), edge = { ...empty, dates: days(N), q: "a".repeat(4096 - P.length - N * 17 - 3) };
  beforeEach(() => { me = WORKER; });
  for (const [p, s] of [[0, 20], [1, 20], [9, 100], [2147483647, 100]]) test("한도를 꽉 채운 조건의 " + p + "쪽/" + s + "개 요청 → 실제 주소도 4096 이하", async () => {
    const real = globalThis.fetch, urls = []; globalThis.fetch = (u, i) => String(u).startsWith("/api/farm/job-postings?") ? (urls.push(String(u)), Promise.resolve(ok({ ...page([]), page: p, size: s }))) : real(u, i);
    try { await getFarmPostings(WORKER.id, p, s, undefined, edge); } finally { globalThis.fetch = real; }
    assert.equal(urls.length, 1); assert.ok(urls[0].length <= 4096); if (p === 2147483647) assert.equal(urls[0].length, 4096);
  });
  for (const p of [0, 1, 2147483647]) test("1바이트 초과는 " + p + "쪽에서도 인증·목록 요청 없음", async () => { await assert.rejects(getFarmPostings(WORKER.id, p, 20, undefined, { ...edge, q: edge.q + "a" }), /줄여/); assert.equal(fx.calls.length, 0); });
  for (const p of [2147483648, Number.MAX_SAFE_INTEGER, -1, 1.5]) test("지원 범위 밖 페이지 " + p + " → 요청 없음", async () => { const e = await fail(getFarmPostings(WORKER.id, p, 20)); assert.equal(e.status, 400); assert.equal(fx.calls.length, 0); });
  test("서버 400 INVALID_SEARCH → 성공으로 처리하지 않음, 자동 재요청 없음", async () => { const u = "/api/farm/job-postings?page=0&size=20&q=x"; fx.on("GET", u, json(400, { code: "INVALID_SEARCH", field: "search", message: "x" })); const e = await fail(getFarmPostings(WORKER.id, 0, 20, undefined, { ...empty, q: "x" })); assert.equal(e.status, 400); assert.equal(fx.calls.filter(c => c.url === u).length, 1); });
});
