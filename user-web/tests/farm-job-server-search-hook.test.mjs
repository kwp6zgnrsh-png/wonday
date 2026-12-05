// useFarmPostingList(검색)·useFarmPostingRegion 훅 단위 테스트(검증자 작성, 2026-12-03). React/jsdom + 모의 fetch.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { page, posting, range } from "./farm-job-support.mjs";
import { CHOICE, CSRF_URL, ID, ME_URL, OTHER, POSTING, REGION_URL, TIMEOUT, bodyOf, ok, putCalls, region, request, stored } from "./farm-job-server-search-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { useFarmPostingList } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobQuery.ts");
const { useFarmPostingRegion } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmPostingRegion.ts");
const { emptyServerSearch: empty, serverSearchParams } = await vite.ssrLoadModule("/src/domains/farm/model/farmServerSearch.ts");
let fx, clock, root, container, hook, member, visibility, seen;
function List({ memberId, search }) { hook = useFarmPostingList(memberId, search); seen.push(hook.items.map(i => i.jobPostingId).join()); return null; }
function Region({ memberId }) { hook = useFarmPostingRegion(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(type, props) { if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); } await act(async () => { root.render(h(type, props)); }); await settle(); }
const windowEvent = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([TIMEOUT, 15000]); member = EMPLOYER; visibility = "visible"; seen = [];
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } await settle(4); assert.deepEqual(clock.delays(), []); clock.restore(); delete document.visibilityState; assert.deepEqual(fx.unexpected, []); });

describe("검색 목록", () => {
  const url = (search = empty, p = 0) => { const q = new URLSearchParams({ page: String(p), size: "20" }); for (const [k, v] of serverSearchParams(search)) q.append(k, v); return "/api/farm/job-postings?" + q; };
  const A = { ...empty, q: "사과" }, B = { ...empty, regions: ["41"] };
  const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?")).map(c => c.url);
  const ids = () => hook.items.map(i => i.jobPostingId);
  const show = (search, memberId = WORKER.id) => render(List, { memberId, search });
  beforeEach(() => { member = WORKER; });
  test("조건 변경 → 첫 페이지부터, 이전 결과는 즉시 숨김", async () => {
    fx.on("GET", url(A), ok(page(range(1, 20), { hasNext: true }))).on("GET", url(A, 1), ok(page([posting(21)], { page: 1 })));
    await show(A); await act(async () => { void hook.loadMore(); }); await settle(); assert.equal(ids().length, 21);
    const d = deferred(); fx.on("GET", url(B), d.promise); await show(B); assert.deepEqual(ids(), []); assert.equal(hook.status, "loading"); assert.equal(hook.hasNext, false);
    d.resolve(ok(page([posting(50)]))); await settle(); assert.deepEqual(ids(), [50]); assert.deepEqual(lists(), [url(A), url(A, 1), url(B)]);
  });
  test("다음 페이지는 같은 조건으로 요청하고 전체를 자동으로 모으지 않음", async () => { fx.on("GET", url(A), ok(page(range(1, 20), { hasNext: true }))).on("GET", url(A, 1), ok(page(range(21, 40), { page: 1, hasNext: true }))); await show(A); assert.equal(lists().length, 1); await act(async () => { void hook.loadMore(); }); await settle(); assert.deepEqual(lists(), [url(A), url(A, 1)]); assert.equal(hook.hasNext, true); });
  test("이전 조건의 늦은 첫 응답 폐기", async () => { const late = lateIgnoringAbort(); fx.on("GET", url(A), late.promise); await show(A); fx.on("GET", url(B), ok(page([posting(50)]))); await show(B); late.resolve(ok(page([posting(1)]))); await settle(); assert.deepEqual(ids(), [50]); });
  test("이전 조건의 늦은 다음 페이지 응답 폐기", async () => { fx.on("GET", url(A), ok(page(range(1, 20), { hasNext: true }))); await show(A); const late = lateIgnoringAbort(); fx.on("GET", url(A, 1), late.promise); await act(async () => { void hook.loadMore(); }); await settle(); fx.on("GET", url(B), ok(page([posting(50)]))); await show(B); late.resolve(ok(page([posting(21)], { page: 1 }))); await settle(); assert.deepEqual(ids(), [50]); assert.equal(hook.loadingMore, false); });
  test("같은 뜻의 조건(순서·공백·대소문자·중복)이면 다시 요청하지 않음", async () => { const s = { ...empty, regions: ["11110", "41"], q: "apple 사과" }; fx.on("GET", url(s), ok(page([posting(1)]))); await show(s); await show({ ...empty, regions: ["41", "11110", "41500"], q: " APPLE  사과 apple " }); assert.equal(lists().length, 1); assert.deepEqual(ids(), [1]); });
  test("회원 변경 → 이전 회원 결과가 한 번도 다시 보이지 않음", async () => { fx.on("GET", url(A), ok(page([posting(1)]))); await show(A); member = { ...WORKER, id: 1002 }; seen.length = 0; const d = deferred(); fx.on("GET", url(A), d.promise); await show(A, 1002); assert.ok(seen.every(s => s === ""), seen.join("|")); d.resolve(ok(page([posting(9)]))); await settle(); assert.deepEqual(ids(), [9]); });
  test("로그아웃 → 숨김, 늦은 응답 폐기", async () => { const late = lateIgnoringAbort(); fx.on("GET", url(A), late.promise); await show(A); await show(A, null); late.resolve(ok(page([posting(1)]))); await settle(); assert.deepEqual(ids(), []); assert.equal(hook.status, "idle"); });
  test("조건을 초기화하면 조건 없는 첫 페이지", async () => { fx.on("GET", url(A), ok(page([]))).on("GET", url(), ok(page([posting(3)]))); await show(A); await show(empty); assert.deepEqual(ids(), [3]); });
  test("400이면 오류로 표시하고 이전 결과를 남기지 않음", async () => { fx.on("GET", url(A), ok(page([posting(1)]))).on("GET", url(B), json(400, { code: "INVALID_SEARCH" })); await show(A); await show(B); assert.equal(hook.status, "error"); assert.deepEqual(ids(), []); });
});

describe("검색 지역 보완", () => {
  const show = (memberId = ID) => render(Region, { memberId });
  const entry = (p = POSTING) => hook.states[ID + ":" + p];
  const get = (v = region()) => fx.on("GET", REGION_URL(), v?.jobPostingId ? ok(v) : v);
  const onPut = r => fx.on("PUT", REGION_URL(), r);
  const load = async v => { get(v); await act(async () => { await hook.load(POSTING); }); await settle(); };
  const save = async (choice = CHOICE, retry = false) => { let r; await act(async () => { r = await hook.save(POSTING, choice, retry); }); await settle(); return r; };
  const start = async (choice = CHOICE, retry = false) => { await act(async () => { void hook.save(POSTING, choice, retry); }); await settle(); };
  const unknown = async () => { await show(); await load(); onPut(json(503, {})); await save(); assert.equal(entry().unresolved, true); };
  const conflict = async () => { await show(); await load(); onPut(json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" })); await save(); };

  test("읽기 → 저장 성공: 최신 버전을 쓰고 응답을 성공으로 기록", async () => { await show(); await load(stored("41110", 4)); onPut(ok(stored("41500", 5))); assert.ok(await save()); assert.deepEqual(bodyOf(putCalls(fx)[0]), request(CHOICE, 4)); assert.equal(entry().success.version, 5); assert.equal(entry().draft, null); });
  test("읽지 않으면 저장할 수 없음", async () => { await show(); assert.equal(await save(), null); assert.equal(putCalls(fx).length, 0); });
  test("저장 중 두 번째 저장·조회 차단", async () => { await show(); await load(); const d = deferred(); onPut(d.promise); await start(); await save(OTHER); await act(async () => { assert.equal(await hook.load(POSTING), null); }); assert.equal(putCalls(fx).length, 1); d.resolve(ok(stored())); await settle(); assert.equal(entry().saving, false); });
  for (const st of [400, 403, 404, 409, 415]) test(st + " → 초안 유지·비교 필요·저장 잠금", async () => { await show(); await load(); onPut(json(st, { code: "X" })); await save(); assert.deepEqual(entry().draft, CHOICE); assert.equal(entry().needsComparison, true); assert.equal(entry().unresolved, false); await save(OTHER); assert.equal(putCalls(fx).length, 1); });
  for (const [l, bad] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")], ["깨진 응답", () => ok(region({ version: -1 }))]]) test("409 뒤 최신 비교 실패(" + l + ") → 초안·비교 필요·잠금 유지", async () => { await conflict(); await load(bad()); assert.deepEqual(entry().draft, CHOICE); assert.equal(entry().needsComparison, true); assert.equal(entry().error?.status, 409); await save(); assert.equal(putCalls(fx).length, 1); await load(stored("41110", 1)); assert.equal(entry().needsComparison, false); onPut(ok(stored("41500", 2))); await save(); assert.deepEqual(bodyOf(putCalls(fx)[1]), request(CHOICE, 1)); });
  test("409 → 최신 조회만으로 PUT을 보내지 않음", async () => { await conflict(); await load(stored("41110", 3)); assert.equal(putCalls(fx).length, 1); assert.deepEqual(entry().draft, CHOICE); });

  test("미확정 → 새 저장 잠금, 재확인은 최초 본문 그대로", async () => { await unknown(); await save(OTHER); assert.equal(putCalls(fx).length, 1); onPut(ok(stored())); await save(OTHER, true); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); assert.equal(entry().unresolved, false); assert.ok(entry().success); });
  test("미확정 → 시간이 지나도 자동 재전송 없음", async () => { await unknown(); await windowEvent("focus"); await settle(20); assert.equal(putCalls(fx).length, 1); });
  test("미확정 → 조회에서 반영 확인 → 실제 PUT 성공과 구분", async () => { await unknown(); await load(stored("41500", 1)); assert.equal(entry().unresolved, false); assert.equal(entry().success, null); assert.match(entry().notice, /최초 요청의 성공 여부와 별도/); assert.equal(putCalls(fx).length, 1); });
  test("미확정 → 조회에서 아직 그대로 → 미확정 유지", async () => { await unknown(); await load(region()); assert.equal(entry().unresolved, true); assert.deepEqual(entry().draft, CHOICE); await save(OTHER); assert.equal(putCalls(fx).length, 1); });
  test("미확정 → 조회에서 다른 값으로 변경됨 → 초안 유지, 새 확인으로만 저장", async () => { await unknown(); await load(stored("41110", 1)); assert.equal(entry().unresolved, false); assert.deepEqual(entry().draft, CHOICE); assert.equal(putCalls(fx).length, 1); });
  test("미확정 → 조회 실패 → 미확정·초안 유지", async () => { await unknown(); await load(json(500, {})); assert.equal(entry().unresolved, true); assert.deepEqual(entry().draft, CHOICE); });
  for (const st of [400, 403, 415]) test("미확정 재확인이 " + st + " → 확정할 수 없으므로 미확정 유지", async () => { await unknown(); onPut(json(st, {})); await save(CHOICE, true); assert.equal(entry().unresolved, true); });
  for (const st of [404, 409]) test("미확정 재확인이 PUT " + st + " → 해제하고 비교 필요", async () => { await unknown(); onPut(json(st, {})); await save(CHOICE, true); assert.equal(entry().unresolved, false); assert.equal(entry().needsComparison, true); assert.deepEqual(entry().draft, CHOICE); });
  // 재시도 전송 전 실패는 최초 PUT의 결과를 말해 주지 않으므로 어떤 상태 코드여도 미확정을 풀면 안 된다.
  for (const st of [400, 403, 404, 409, 429, 500, 503]) for (const [where, u] of [["로그인 확인", ME_URL], ["보안 토큰", CSRF_URL]]) test(`미확정 재확인 전송 전 ${where} ${st} → PUT 없음·미확정 유지·새 저장 잠금`, async () => {
    await unknown(); const original = structuredClone(entry().request); fx.on("GET", u, json(st, {})); await save(CHOICE, true);
    assert.equal(putCalls(fx).length, 1);
    if (hook.ready) { assert.equal(entry().unresolved, true, "최초 저장의 미확정 유지"); await load(region()); await save(OTHER); assert.equal(putCalls(fx).length, 1, "새 저장 없음"); }
    else { await act(async () => hook.restoreVerifiedSession(EMPLOYER)); assert.equal(entry().unresolved, true, "복구 뒤 미확정 유지"); }
    assert.deepEqual(entry().request, original, "선행 미확정의 최초 요청 본문 보존");
  });
  test("이전 성공 뒤 새 미확정 → 성공·미확정·초안 모두 보존", async () => { await show(); await load(); onPut(ok(stored("41500", 1))); await save(); onPut(new TypeError("x")); await load(stored("41500", 1)); await save(OTHER); assert.equal(entry().success.districtCode, "41500"); assert.equal(entry().unresolved, true); assert.deepEqual(entry().draft, OTHER); assert.deepEqual(entry().request, request(OTHER, 1)); });
  test("이전 성공 뒤 새 409 → 성공·초안 보존", async () => { await show(); await load(); onPut(ok(stored("41500", 1))); await save(); onPut(json(409, {})); await load(stored("41500", 1)); await save(OTHER); assert.equal(entry().success.districtCode, "41500"); assert.deepEqual(entry().draft, OTHER); });
  test("다른 공고는 서로 섞이지 않음", async () => { await unknown(); fx.on("GET", REGION_URL(2), ok(region({ jobPostingId: 2 }))); await act(async () => { await hook.load(2); }); assert.equal(entry(2).unresolved, false); assert.equal(entry(1).unresolved, true); });

  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("저장 중 " + l + " 확인 → 중단·숨김·늦은 성공 무시, 같은 회원 복구 뒤 미확정", async () => {
    await show(); await load(); const late = lateIgnoringAbort(); onPut(late.promise); await start(); member = who; await windowEvent("focus");
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); assert.ok(putCalls(fx)[0].signal.aborted); late.resolve(ok(stored())); await settle();
    await act(async () => hook.restoreVerifiedSession(who)); assert.equal(hook.ready, false);
    member = EMPLOYER; await act(async () => hook.restoreVerifiedSession(EMPLOYER)); assert.equal(hook.ready, true); assert.equal(entry().unresolved, true); assert.equal(entry().success, null); assert.deepEqual(entry().draft, CHOICE); assert.equal(putCalls(fx).length, 1);
  });
  test("회원 변경 → 이전 회원 상태 미노출, 돌아와도 남의 상태와 섞이지 않음", async () => { await unknown(); member = { ...EMPLOYER, id: 9 }; await show(9); assert.deepEqual(hook.states, {}); member = EMPLOYER; await show(ID); assert.equal(entry().unresolved, true); });
  test("저장 중 세션 확인 대기·일시 실패 → PUT 유지, 성공 반영", async () => { await show(); await load(); const d = deferred(); onPut(d.promise); await start(); const me = deferred(); fx.on("GET", ME_URL, me.promise); await windowEvent("focus"); assert.equal(hook.ready, false); assert.ok(!putCalls(fx)[0].signal.aborted); me.resolve(json(503, {})); await settle(); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); await act(async () => hook.recheckSession()); await settle(); assert.equal(entry().success.version, 1); });
  for (const ev of ["pagehide"]) test(ev + " → 중단·숨김, 복귀 뒤 미확정", async () => { await show(); await load(); onPut(deferred().promise); await start(); await windowEvent(ev); assert.ok(putCalls(fx)[0].signal.aborted); assert.deepEqual(hook.states, {}); await windowEvent("focus"); assert.equal(entry().unresolved, true); });
  test("탭 숨김 → 중단, 해제 → 중단", async () => { await show(); await load(); onPut(deferred().promise); await start(); visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("훅 해제 → 전송 중 PUT 중단", async () => { await show(); await load(); onPut(deferred().promise); await start(); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("저장 401 → 숨김, 일시 확인 실패로 풀리지 않음, 같은 회원 복구", async () => { await show(); await load(); onPut(json(401, {})); await save(); assert.equal(hook.ready, false); fx.on("GET", ME_URL, json(500, {})); await act(async () => hook.recheckSession()); await settle(); assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); await act(async () => hook.restoreVerifiedSession(EMPLOYER)); assert.deepEqual(entry().draft, CHOICE); assert.equal(entry().needsComparison, true); assert.equal(putCalls(fx).length, 1); });
  test("전송 전 중단 → 미확정이 아님", async () => { await show(); await load(); fx.on("GET", CSRF_URL, deferred().promise); await start(); await act(async () => hook.cancel(POSTING)); assert.equal(entry().unresolved, false); assert.equal(putCalls(fx).length, 0); });
  test("조회 취소는 진행 중인 저장을 중단하지 않음", async () => { await show(); await load(); const d = deferred(); onPut(d.promise); await start(); await act(async () => hook.cancelRead(POSTING)); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); assert.ok(entry().success); });
  test("세션 확인 20초 시간 초과 → 다시 확인 가능", async () => { await show(); fx.on("GET", ME_URL, deferred().promise); await windowEvent("focus"); await act(async () => clock.fire(TIMEOUT)); await settle(); assert.equal(hook.ready, false); await act(async () => hook.recheckSession()); await settle(); assert.equal(hook.ready, true); });

  // D-1~D-3 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
  const kept = (original, n) => { assert.equal(putCalls(fx).length, n, "PUT 추가 없음"); assert.equal(entry().unresolved, true); assert.equal(entry().saving, false); assert.deepEqual(entry().request, original); assert.equal(entry().draft.districtCode, original.districtCode); };
  for (const st of [404, 409]) for (const [where, u] of [["로그인 확인", ME_URL], ["보안 토큰", CSRF_URL]]) {
    test(`[D-1 보강] 전송 전 ${where} ${st}가 세 번 이어져도 유지, 이후 실제 재확인은 최초 본문`, async () => { await unknown(); const o = structuredClone(entry().request); for (let i = 0; i < 3; i++) { fx.on("GET", u, json(st, { code: "SEARCH_REGION_VERSION_CONFLICT" })); await save(CHOICE, true); kept(o, 1); } await save(OTHER); kept(o, 1); onPut(ok(stored())); await save(CHOICE, true); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); assert.equal(entry().unresolved, false); });
    test(`[D-1 보강] 이전 성공+새 미확정 뒤 전송 전 ${where} ${st} → 성공·미확정·본문·초안 보존`, async () => { await show(); await load(); onPut(ok(stored("41500", 1))); await save(); await load(stored("41500", 1)); onPut(json(503, {})); await save(OTHER); const o = structuredClone(entry().request); fx.on("GET", u, json(st, {})); await save(OTHER, true); kept(o, 2); assert.equal(entry().success.districtCode, "41500"); });
    test(`[D-1 보강] 첫 저장의 전송 전 ${where} ${st} → 보낸 적이 없으므로 미확정이 아니고 초안 유지`, async () => { await show(); await load(); fx.on("GET", u, json(st, {})); await save(); assert.equal(putCalls(fx).length, 0); assert.equal(entry().unresolved, false); assert.deepEqual(entry().draft, CHOICE); });
  }
  for (const st of [404, 409]) test(`[D-1 보강] 두 번째 로그인 확인(PUT 직전) ${st} → 미확정 유지`, async () => { await unknown(); const o = structuredClone(entry().request); fx.on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(st, {})); await save(CHOICE, true); kept(o, 1); });
  for (const st of [404, 409]) test(`[D-1 보강] 이전 성공+새 미확정 뒤 실제 PUT ${st} → 거절로 해제, 이전 성공 보존`, async () => { await show(); await load(); onPut(ok(stored("41500", 1))); await save(); await load(stored("41500", 1)); onPut(json(503, {})); await save(OTHER); onPut(json(st, {})); await save(OTHER, true); assert.equal(entry().unresolved, false); assert.equal(entry().needsComparison, true); assert.equal(entry().success.districtCode, "41500"); assert.equal(entry().draft.districtCode, "41110"); });
  for (const st of [404, 409]) test(`[D-1 보강] 재확인 PUT 200 뒤 로그인 재확인 ${st} → 성공으로도 거절로도 확정하지 않음`, async () => { await unknown(); const o = structuredClone(entry().request); onPut(() => { fx.on("GET", ME_URL, json(st, {})); return ok(stored()); }); await save(CHOICE, true); kept(o, 2); assert.equal(entry().success, null); });
  test("[D-1 보강] 재확인 PUT 409 뒤 다른 회원 확인 → 숨김, 같은 회원 복구 뒤 미확정 유지", async () => { await unknown(); const o = structuredClone(entry().request); onPut(() => { fx.on("GET", ME_URL, json(200, { ...EMPLOYER, id: 9 })); return json(409, {}); }); await save(CHOICE, true); assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); await act(async () => hook.restoreVerifiedSession(EMPLOYER)); kept(o, 2); });
  for (const [where, u] of [["로그인 확인", ME_URL], ["보안 토큰", CSRF_URL]]) {
    test(`[D-1 보강] 재확인 ${where} 대기 중 20초 초과 → 미확정 유지`, async () => { await unknown(); const o = structuredClone(entry().request); fx.on("GET", u, deferred().promise); await start(CHOICE, true); await act(async () => clock.fire(TIMEOUT)); await settle(); kept(o, 1); });
    test(`[D-1 보강] 재확인 ${where} 대기 중 페이지 이탈 → 늦은 404·복귀 뒤에도 미확정 유지`, async () => { await unknown(); const o = structuredClone(entry().request), late = lateIgnoringAbort(); fx.on("GET", u, late.promise); await start(CHOICE, true); await windowEvent("pagehide"); late.resolve(json(404, {})); await settle(); await windowEvent("focus"); kept(o, 1); });
  }
  test("blur는 전송 중 PUT과 최초 본문을 유지하고 확인 완료 전 자료를 숨김", async () => {
    await show(); await load(); const d=deferred(); onPut(d.promise); await start();
    const first=putCalls(fx)[0]; await windowEvent("blur");
    assert.equal(first.signal.aborted,false); assert.deepEqual(hook.states,{});
    await act(async()=>hook.restoreVerifiedSession(EMPLOYER)); assert.equal(hook.ready,false,"배경의 인증 응답은 숨김 해제 금지");
    d.resolve(ok(stored())); await settle(); assert.deepEqual(hook.states,{});
    await windowEvent("focus"); assert.equal(entry().success.version,1); assert.equal(putCalls(fx).length,1);
    assert.deepEqual(entry().request,request());
  });
  test("blur 뒤 늦은 세션 확인은 자료를 다시 표시하지 않고 다음 focus에서 확인", async () => {
    await show(); await load(); await act(async()=>hook.remember(POSTING,CHOICE));
    const late=lateIgnoringAbort(); fx.on("GET",ME_URL,late.promise); await windowEvent("focus");
    await windowEvent("blur"); late.resolve(ok(EMPLOYER)); await settle(); assert.equal(hook.ready,false);
    assert.deepEqual(hook.states,{}); await windowEvent("focus"); assert.equal(hook.ready,true);
    assert.deepEqual(entry().draft,CHOICE); assert.equal(putCalls(fx).length,0);
  });
  test("blur는 지역 GET만 취소하고 늦은 응답은 원래 초안을 덮지 않음", async () => {
    await show(); await load(); await act(async()=>hook.remember(POSTING,OTHER));
    const late=lateIgnoringAbort(); get(late.promise); await act(async()=>{void hook.load(POSTING);}); await settle();
    await windowEvent("blur"); late.resolve(ok(stored())); await settle(); await windowEvent("focus");
    assert.deepEqual(entry().draft,OTHER); assert.equal(entry().current.version,0); assert.equal(putCalls(fx).length,0);
  });

});

describe("D-4 최신 초안 회귀", () => {
  for (const [name, reply] of [["성공", () => ok(stored("41110", 3))], ["실패", () => json(500, {})]]) {
    test("비교 조회 " + name + " 뒤에도 조회 중 마지막 선택과 최초 요청 본문 보존", async () => {
      await render(Region, { memberId: ID });
      fx.on("GET", REGION_URL(), ok(region())); await act(async () => { await hook.load(POSTING); });
      fx.on("PUT", REGION_URL(), json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" }));
      await act(async () => { await hook.save(POSTING, CHOICE); });
      const original = { ...hook.states[ID + ":" + POSTING].request }, delayed = deferred();
      fx.on("GET", REGION_URL(), delayed.promise);
      let pending; await act(async () => { pending = hook.load(POSTING); }); await settle();
      const newest = { provinceCode: "41", districtCode: "41111" };
      await act(async () => hook.remember(POSTING, newest));
      delayed.resolve(reply()); await act(async () => { await pending; }); await settle();
      const state = hook.states[ID + ":" + POSTING];
      assert.deepEqual(state.draft, newest);
      assert.deepEqual(state.request, original);
      assert.equal(putCalls(fx).length, 1, "조회는 새 PUT을 보내지 않음");
      assert.equal(state.needsComparison, name === "실패");
    });
  }
});

// D-4 재검증 보강(검증자 작성, 2026-12-03).
describe("D-4 재검증 보강", () => {
  const entry = () => hook.states[ID + ":" + POSTING], LAST = { provinceCode: "41", districtCode: "41111" };
  const load = async v => { fx.on("GET", REGION_URL(), v); await act(async () => { await hook.load(POSTING); }); await settle(); };
  async function failed(reply) { await render(Region, { memberId: ID }); await load(ok(region())); fx.on("PUT", REGION_URL(), reply); await act(async () => { await hook.save(POSTING, CHOICE); }); await settle(); }
  async function waiting(reply, late = false) { await failed(reply); const d = late ? lateIgnoringAbort() : deferred(); fx.on("GET", REGION_URL(), d.promise); await act(async () => { void hook.load(POSTING); }); await settle(); await act(async () => hook.remember(POSTING, LAST)); return d; }
  const finish = async (d, v) => { d.resolve(v); await settle(); };
  for (const [l, v] of [["200", () => ok(stored("41110", 3))], ["500", () => json(500, {})], ["깨진 응답", () => ok(region({ version: -1 }))]]) test("409 → 조회 중 변경 → " + l + ": 마지막 초안·최초 본문, PUT 추가 없음", async () => { const d = await waiting(json(409, {})); const o = structuredClone(entry().request); await finish(d, v()); assert.deepEqual(entry().draft, LAST); assert.deepEqual(entry().request, o); assert.equal(entry().loading, false); assert.equal(entry().needsComparison, l !== "200"); assert.equal(putCalls(fx).length, 1); if (l !== "200") { await act(async () => { await hook.save(POSTING, LAST); }); await settle(); assert.equal(putCalls(fx).length, 1, "비교 전 저장 차단"); } });
  test("미확정 → 조회 중 다른 초안 → 반영 확인: 미확정은 풀리고 새 초안은 남으며 성공으로 기록하지 않음", async () => { const d = await waiting(json(503, {})); await finish(d, ok(stored("41500", 1))); assert.equal(entry().unresolved, false); assert.deepEqual(entry().draft, LAST); assert.equal(entry().success, null); assert.equal(putCalls(fx).length, 1); });
  for (const [l, v] of [["변화 없음", () => ok(region())], ["500", () => json(500, {})]]) test("미확정 → 조회 중 다른 초안 → " + l + ": 미확정·초안·최초 본문 유지, 새 저장 차단", async () => { const d = await waiting(json(503, {})); await finish(d, v()); assert.equal(entry().unresolved, true); assert.deepEqual(entry().draft, LAST); assert.deepEqual(entry().request, request()); await act(async () => { await hook.save(POSTING, LAST); }); assert.equal(putCalls(fx).length, 1); });
  test("조회 취소 뒤 늦은 응답 → 마지막 초안과 비교 필요 유지", async () => { const d = await waiting(json(409, {}), true); await act(async () => hook.cancelRead(POSTING)); await finish(d, ok(stored("41110", 3))); assert.deepEqual(entry().draft, LAST); assert.equal(entry().needsComparison, true); assert.equal(entry().loading, false); });
  test("조회 중 회원 변경 → 늦은 응답이 어느 회원에도 반영되지 않고 원래 회원 초안 보존", async () => { const d = await waiting(json(409, {}), true); member = { ...EMPLOYER, id: 9 }; await render(Region, { memberId: 9 }); await finish(d, ok(stored("41110", 3))); assert.deepEqual(hook.states, {}); member = EMPLOYER; await render(Region, { memberId: ID }); assert.deepEqual(entry().draft, LAST); assert.equal(entry().needsComparison, true); assert.equal(entry().current.version, 0); });
  test("조회 중 변경 뒤 조회 401 → 숨김, 같은 회원 복구 뒤 마지막 초안", async () => { const d = await waiting(json(409, {})); await finish(d, json(401, {})); assert.deepEqual(hook.states, {}); await act(async () => hook.restoreVerifiedSession(EMPLOYER)); assert.deepEqual(entry().draft, LAST); assert.equal(entry().needsComparison, true); assert.equal(putCalls(fx).length, 1); });
});
