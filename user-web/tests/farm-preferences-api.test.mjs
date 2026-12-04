// 맞춤 설정 API 단위 테스트(검증자 작성, 2026-12-04). 모의 fetch만 사용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { AT, CROP, CSRF_URL, GROUP, ME, T, URL_, accept, bodyOf, fields, flow, none, ok, puts, saved } from "./farm-preferences-support.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmPreferencesApi.ts");
let fx, clock, sent;
const put = (input = { expectedVersion: 0, ...fields() }, signal) => api.putPreferences(WORKER.id, input, signal, () => { sent++; });
const fail = async p => { try { await p; } catch (e) { assert.equal(e.name, "FarmPreferencesError"); return e; } assert.fail("거절되어야 함"); };
beforeEach(() => { fx = installFetch(); clock = installApplyTimers([T, 15000]); sent = 0; fx.always("GET", ME, () => json(200, WORKER)).always("GET", CSRF_URL, () => json(200, CSRF)); });
afterEach(() => { assert.equal(clock.timers.size, 0, "타이머 정리"); clock.restore(); assert.deepEqual(fx.unexpected, []); });

test("GET: 세션 → 조회 → 세션, 요청 옵션과 미등록 version 0", async () => {
  fx.on("GET", URL_, ok(none())); const v = await api.getPreferences(WORKER.id);
  assert.deepEqual(v, none()); assert.deepEqual(flow(fx), ["me", "GET", "me"]); const { init } = fx.calls[1];
  assert.deepEqual([init.credentials, init.cache, init.redirect, init.body], ["same-origin", "no-store", "error", undefined]); assert.ok(Object.isFrozen(v));
});
test("PUT: 세션 → CSRF → 마지막 세션 → PUT → 세션, 본문은 네 항목뿐·정렬·지역 정규화", async () => {
  fx.on("PUT", URL_, accept);
  const dirty = { expectedVersion: 3, ...fields(["41500", "41", "11110", "41"], ["FT2", "FT1", "FT2"], [GROUP, "FACILITY_HARVEST"]), dates: ["2026-12-20"], startTime: "09:00", endTime: "18:00", q: "사과", memberId: 9 };
  const v = await put(dirty);
  assert.deepEqual(flow(fx), ["me", "csrf", "me", "PUT", "me"]); assert.equal(sent, 1); assert.equal(v.version, 4);
  assert.deepEqual(bodyOf(puts(fx)[0]), { expectedVersion: 3, regions: ["11110", "41"], cropCodes: ["FT1", "FT2"], workGroupIds: ["FACILITY_HARVEST", GROUP] });
  const { headers } = puts(fx)[0].init; assert.equal(headers["X-CSRF-TOKEN"], CSRF.token); assert.ok(!puts(fx)[0].url.includes("?"));
});
test("빈 조건 저장 허용", async () => { fx.on("PUT", URL_, accept); const v = await put({ expectedVersion: 0, ...fields([], [], []) }); assert.equal(v.registered, true); assert.equal(v.version, 1); assert.equal(api.hasPreferences(v), false); });
test("같은 내용 재요청: 같은 버전(무변경)과 다음 버전 응답을 모두 성공으로 인정", async () => {
  for (const v of [2, 3]) { fx.on("PUT", URL_, ok(saved(v))); assert.equal((await put({ expectedVersion: 2, ...fields() })).version, v); }
});
for (const [l, setup] of [
  ["첫 세션 만료", () => fx.on("GET", ME, json(401, {}))], ["첫 세션 다른 회원", () => fx.on("GET", ME, json(200, { ...WORKER, id: 9 }))], ["첫 세션 고용주", () => fx.on("GET", ME, json(200, { ...EMPLOYER, id: WORKER.id }))],
  ["첫 세션 500", () => fx.on("GET", ME, json(500, {}))], ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))], ["CSRF 빈 토큰", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, token: " " }))], ["CSRF 줄바꿈", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, token: "a\nb" }))], ["CSRF 다른 헤더", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "Authorization" }))],
  ["마지막 세션 만료", () => fx.on("GET", ME, json(200, WORKER)).on("GET", ME, json(401, {}))], ["마지막 세션 다른 회원", () => fx.on("GET", ME, json(200, WORKER)).on("GET", ME, json(200, { ...WORKER, id: 9 }))],
]) test("전처리 실패(" + l + ") → PUT 0회, 미전송·미확정 아님", async () => { setup(); const e = await fail(put()); assert.equal(puts(fx).length, 0); assert.equal(sent, 0); assert.deepEqual([e.requestSent, e.outcomeUnknown, e.definiteRejection], [false, false, false]); if (/세션 (만료|다른|고용주)/.test(l)) assert.equal(e.sessionChanged, true); });
for (const [l, input] of [["음수 버전", { expectedVersion: -1, ...fields() }], ["소수 버전", { expectedVersion: 1.5, ...fields() }], ["int 초과", { expectedVersion: 2147483648, ...fields() }], ["지역 형식", { expectedVersion: 0, ...fields(["4150"]) }], ["품목 형식", { expectedVersion: 0, ...fields([], ["a-b"]) }], ["작업군", { expectedVersion: 0, ...fields([], [], ["PRUNING"]) }], ["지역 101개", { expectedVersion: 0, ...fields(Array(101).fill("41")) }], ["주소 4096 초과", { expectedVersion: 0, ...fields([], Array.from({ length: 100 }, (_, i) => String(i).padStart(40, "0"))) }]])
  test("잘못된 입력(" + l + ") → 요청 0회", () => { assert.throws(() => put(input), e => e.status === 400); assert.equal(fx.calls.length, 0); });
for (const [status, code] of [[400, "INVALID_PREFERENCES"], [403, null], [403, "WORKER_ROLE_REQUIRED"], [409, "PREFERENCES_VERSION_CONFLICT"], [409, "PREFERENCES_WRITE_CONFLICT"], [409, "PREFERENCES_VERSION_EXHAUSTED"]])
  test("확정 거절 " + status + " " + code, async () => { fx.on("PUT", URL_, json(status, code ? { code } : {})); const e = await fail(put()); assert.deepEqual([e.status, e.code, e.requestSent, e.definiteRejection, e.outcomeUnknown, e.sessionChanged], [status, code, true, true, false, code === "WORKER_ROLE_REQUIRED"]); });
test("PUT 401은 본문을 읽지 않고 세션 변경", async () => { fx.on("PUT", URL_, html(401)); const e = await fail(put()); assert.deepEqual([e.status, e.sessionChanged, e.definiteRejection, e.outcomeUnknown], [401, true, true, false]); });
for (const [l, r] of [["500", () => json(500, {})], ["503", () => json(503, {})], ["코드 없는 400", () => json(400, {})], ["모르는 409", () => json(409, { code: "X" })], ["404", () => json(404, {})], ["415", () => json(415, {})], ["201", () => json(201, saved())], ["204", () => new Response(null, { status: 204 })], ["HTML 200", () => html(200)], ["깨진 JSON", () => new Response("{", { status: 200, headers: { "Content-Type": "application/json" } })], ["연결 끊김", () => new TypeError("x")],
  ["다른 내용", () => ok(saved(1, fields(["11"])))], ["건너뛴 버전", () => ok(saved(2))], ["이전 버전", () => ok(none())], ["updatedAt 없음", () => ok({ ...saved(), updatedAt: null })], ["문자 버전", () => ok({ ...saved(), version: "1" })]])
  test("전송 뒤 확인 불가(" + l + ") → 미확정", async () => { fx.on("PUT", URL_, r()); const e = await fail(put()); assert.deepEqual([e.requestSent, e.outcomeUnknown, e.definiteRejection], [true, true, false]); });
test("409를 받았어도 뒤 세션 확인이 실패하면 미확정", async () => { fx.on("GET", ME, json(200, WORKER)).on("GET", ME, json(200, WORKER)).on("GET", ME, json(500, {})).on("PUT", URL_, json(409, { code: "PREFERENCES_VERSION_CONFLICT" })); const e = await fail(put()); assert.deepEqual([e.status, e.outcomeUnknown, e.definiteRejection], [409, true, false]); });
test("200 뒤 세션이 다른 회원 → 결과를 돌려주지 않고 미확정·세션 변경", async () => { fx.on("GET", ME, json(200, WORKER)).on("GET", ME, json(200, WORKER)).on("GET", ME, json(200, { ...WORKER, id: 9 })).on("PUT", URL_, accept); const e = await fail(put()); assert.deepEqual([e.outcomeUnknown, e.sessionChanged], [true, true]); });
test("시간 초과: 전송 전이면 PUT 0회, 전송 뒤면 미확정", async () => {
  for (const [url, method, unknown] of [[CSRF_URL, "GET", false], [URL_, "PUT", true]]) { const before = puts(fx).length; fx.on(method, url, () => deferred().promise); const p = fail(put()); await flush(12); clock.fire(T); const e = await p; assert.equal(e.outcomeUnknown, unknown); assert.equal(puts(fx).length - before, unknown ? 1 : 0); }
});
test("응답 본문이 멈춘 채 시간 초과 → 미확정", async () => { fx.on("PUT", URL_, c => stalledBody(c.signal)); const p = fail(put()); await flush(12); clock.fire(T); const e = await p; assert.equal(e.outcomeUnknown, true); });
test("이미 중단된 신호·잘못된 회원 번호 → 요청 없음", async () => { await fail(put(undefined, AbortSignal.abort())); for (const id of [0, -1, 1.5]) await fail(api.getPreferences(id)); assert.equal(fx.calls.length, 0); });
for (const [l, v] of [["배열", []], ["null", null], ["미등록인데 조건 있음", { ...none(), regions: ["41"] }], ["미등록 version 1", { ...none(), version: 1 }], ["등록 version 0", saved(0)], ["지역 null", { ...saved(), regions: null }], ["모르는 작업군", saved(1, fields([], [], ["X"]))], ["int 초과", saved(2147483648)], ["시각 형식", { ...saved(), updatedAt: "yesterday" }], ["registered 문자", { ...saved(), registered: "true" }]])
  test("GET 계약 위반(" + l + ") 거절", async () => { fx.on("GET", URL_, ok(v)); const e = await fail(api.getPreferences(WORKER.id)); assert.equal(e.sessionChanged, false); assert.equal(e.outcomeUnknown, false); });
for (const s of [403, 404, 500]) test("GET " + s + "는 오류, 세션 변경 아님", async () => { fx.on("GET", URL_, json(s, {})); const e = await fail(api.getPreferences(WORKER.id)); assert.deepEqual([e.status, e.sessionChanged, e.requestSent], [s, false, false]); });
test("GET 뒤 세션 변경이면 자료를 돌려주지 않음", async () => { fx.on("GET", ME, json(200, WORKER)).on("GET", ME, json(401, {})).on("GET", URL_, ok(saved())); assert.equal((await fail(api.getPreferences(WORKER.id))).sessionChanged, true); });
test("검색 변환: 세 조건만 전달, 날짜·시간·검색어는 빈 값", () => { const s = api.preferencesSearch({ ...saved(), dates: ["2026-12-20"].slice(1), q: "" }); assert.deepEqual([s.regions, s.cropCodes, s.workGroupIds, s.dates, s.startTime, s.endTime, s.q], [["41"], [CROP], [GROUP], [], "", "", ""]); });
test("같은 내용 비교는 순서·중복·상위 지역 정리를 무시", () => { assert.ok(api.samePreferences(fields(["41", "41500"]), fields(["41"]))); assert.ok(!api.samePreferences(fields(["41"]), fields(["11"]))); assert.ok(!api.samePreferences(fields(["bad"]), fields(["bad"]))); assert.equal(saved().updatedAt, AT); });
