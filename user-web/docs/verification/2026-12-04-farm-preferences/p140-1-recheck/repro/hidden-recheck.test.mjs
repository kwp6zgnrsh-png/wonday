// useFarmPreferences 단위 테스트(검증자 작성, 2026-12-04). React/jsdom + 모의 fetch. 실제 서버·브라우저는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "../../../../../tests/farm-login-support.mjs";
import { installApplyTimers } from "../../../../../tests/farm-apply-support.mjs";
import { CSRF_URL, ME, T, URL_, accept, bodyOf, fields, gets, none, ok, puts, saved } from "../../../../../tests/farm-preferences-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { useFarmPreferences } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmPreferences.ts");
let fx, clock, root, hook, member, enabled, session, stored, visibility, renders;
const A = fields(["41"]), B = fields(["11"]), C = fields(["26"]);
function Harness() { hook = useFarmPreferences(member, enabled); renders.push({ ready: hook.ready, current: hook.state.current }); return null; }
const settle = async () => { await act(async () => { await flush(28); }); };
const render = async () => { await act(async () => root.render(h(Harness))); await settle(); };
const run = async fn => { let p; await act(async () => { p = fn(); }); await settle(); return p; };
const save = (d = A) => run(() => hook.save(d)), retry = () => run(() => hook.retry()), load = () => run(() => hook.load());
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const s = () => hook.state, conflict = () => json(409, { code: "PREFERENCES_VERSION_CONFLICT" });
beforeEach(async () => {
  fx = installFetch(); clock = installApplyTimers([T, 15000]); member = WORKER.id; enabled = true; session = WORKER; stored = none(); visibility = "visible"; renders = [];
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", URL_, () => ok(stored));
  root = createRoot(document.createElement("div")); await render();
});
afterEach(async () => { await act(async () => root.unmount()); await settle(); clock.restore(); delete document.visibilityState; assert.deepEqual(fx.unexpected, []); });

test("처음: 미등록 version 0을 한 번 조회, 쓰기 없음, 브라우저 저장소 사용 없음", async () => { assert.equal(hook.ready, true); assert.deepEqual(s().current, none()); assert.equal(gets(fx).length, 1); assert.equal(puts(fx).length, 0); assert.equal(localStorage.length + sessionStorage.length, 0); });
test("저장 성공: 현재·이전 성공 갱신, 초안 정리", async () => { fx.on("PUT", URL_, accept); await act(async () => hook.remember(A)); await save(); assert.equal(s().current.version, 1); assert.equal(s().lastSuccess.version, 1); assert.equal(s().draft, null); assert.equal(s().unresolved, false); assert.equal(bodyOf(puts(fx)[0]).expectedVersion, 0); });
test("빈 조건 저장", async () => { fx.on("PUT", URL_, accept); await save(fields([], [], [])); assert.equal(s().current.registered, true); });
test("같은 버튼 연속 실행은 PUT 1회", async () => { const d = deferred(); fx.on("PUT", URL_, () => d.promise); await act(async () => { void hook.save(A); void hook.save(A); void hook.save(B); }); await settle(); assert.equal(puts(fx).length, 1); d.resolve(ok(saved(1, A))); await settle(); assert.equal(s().saving, false); });
for (const [l, reply] of [["409", conflict], ["코드 없는 403", () => json(403, {})]])
  test(l + " → 최신 GET 실패 → 저장 계속 막힘·초안 보존 → GET 성공 → 명시적 저장만", async () => {
    stored = saved(3, A); await load(); await act(async () => hook.remember(B)); fx.on("PUT", URL_, reply()); await save(B);
    assert.equal(s().needsComparison, true); assert.deepEqual(s().draft, B);
    for (let i = 0; i < 2; i++) { fx.on("GET", URL_, json(500, {})); await load(); assert.equal(s().needsComparison, true); assert.ok(s().readError); assert.deepEqual(s().draft, B); await save(B); assert.equal(puts(fx).length, 1); }
    const rev = s().readRevision; stored = saved(5, C); await load(); assert.equal(s().needsComparison, false); assert.equal(s().readRevision, rev + 1); assert.deepEqual(s().draft, B); assert.equal(puts(fx).length, 1, "자동 저장 없음");
    fx.on("PUT", URL_, accept); await save(B); assert.equal(bodyOf(puts(fx)[1]).expectedVersion, 5); assert.equal(s().current.version, 6);
  });
for (const [l, reply] of [["500", () => json(500, {})], ["응답 유실", () => new TypeError("x")], ["깨진 성공", () => ok({})]])
  test("미확정(" + l + "): 새 저장·초안 변경 잠금, 같은 본문 재확인으로 복구", async () => {
    fx.on("PUT", URL_, reply()); await save(); assert.equal(s().unresolved, true); const first = s().request;
    await save(B); await act(async () => hook.remember(B)); assert.equal(puts(fx).length, 1); assert.deepEqual(s().draft, A);
    fx.on("PUT", URL_, accept); await retry(); assert.equal(s().unresolved, false); assert.equal(s().lastSuccess.version, 1); assert.equal(puts(fx)[0].init.body, puts(fx)[1].init.body); assert.deepEqual(s().request, first);
  });
test("시간 초과 → 미확정", async () => { fx.on("PUT", URL_, () => deferred().promise); await act(async () => { void hook.save(A); }); await settle(); await act(async () => clock.fire(T)); await settle(); assert.equal(s().unresolved, true); assert.equal(s().saving, false); });
for (const [l, setup] of [["세션 500", () => fx.on("GET", ME, json(500, {}))], ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))]])
  test("재확인 전처리 실패(" + l + ") 뒤 최초 본문·미확정 보존 → 다음 재확인은 같은 본문", async () => { fx.on("PUT", URL_, json(500, {})); await save(); const first = s().request; setup(); await retry(); assert.equal(puts(fx).length, 1); assert.equal(s().unresolved, true); assert.deepEqual(s().request, first); assert.deepEqual(s().draft, A); fx.on("PUT", URL_, accept); await retry(); assert.equal(puts(fx)[1].init.body, puts(fx)[0].init.body); assert.equal(s().unresolved, false); });
test("재확인에서 일반 403 → 최초 미확정·본문 유지, 같은 버전 조회로는 풀리지 않음, 버전 변경 조회로 비교", async () => {
  fx.on("PUT", URL_, json(500, {})); await save(); const first = s().request; fx.on("PUT", URL_, json(403, {})); await retry(); assert.equal(s().unresolved, true); assert.equal(s().needsComparison, true); assert.deepEqual(s().request, first);
  await load(); assert.equal(s().unresolved, true); assert.deepEqual(s().request, first); await save(B); assert.equal(puts(fx).length, 2);
  stored = saved(1, A); await load(); assert.equal(s().unresolved, false); assert.match(s().notice, /반영을 확인/); assert.equal(s().lastSuccess, null, "최초 요청 성공으로 단정하지 않음");
});
test("재확인에서 400 → 최초 미확정 유지", async () => { fx.on("PUT", URL_, json(500, {})); await save(); fx.on("PUT", URL_, json(400, { code: "INVALID_PREFERENCES" })); await retry(); assert.equal(s().unresolved, true); });
test("재확인에서 409 → 비교 필요, 새 저장은 조회 뒤", async () => { fx.on("PUT", URL_, json(500, {})); await save(); fx.on("PUT", URL_, conflict()); await retry(); assert.equal(s().needsComparison, true); await save(B); assert.equal(puts(fx).length, 2); });
test("미확정 중 다른 저장으로 버전이 바뀐 조회 → 안내, 초안 보존, 자동 저장 없음", async () => { fx.on("PUT", URL_, json(500, {})); await save(); stored = saved(4, C); await load(); assert.equal(s().unresolved, false); assert.match(s().notice, /다른 저장/); assert.deepEqual(s().draft, A); assert.equal(puts(fx).length, 1); });
test("조회 실패는 현재 내용·미확정을 지우지 않음", async () => { fx.on("PUT", URL_, json(500, {})); await save(); fx.on("GET", URL_, json(500, {})); await load(); assert.equal(s().unresolved, true); assert.deepEqual(s().current, none()); });
for (const [l, r, unresolved] of [["500", () => json(500, {}), true], ["400", () => json(400, { code: "INVALID_PREFERENCES" }), false], ["409", conflict, false]])
  test("새 저장 실패(" + l + ")에도 이전 성공·초안 보존", async () => { fx.on("PUT", URL_, accept); await save(A); fx.on("PUT", URL_, r()); await act(async () => hook.remember(B)); await save(B); assert.equal(s().lastSuccess.version, 1); assert.deepEqual(s().lastSuccess.regions, ["41"]); assert.deepEqual(s().draft, B); assert.equal(s().unresolved, unresolved); });
for (const [l, setup] of [["CSRF", () => fx.on("GET", CSRF_URL, json(500, {}))], ["세션", () => fx.on("GET", ME, json(500, {}))]]) test("새 저장 전처리 실패(" + l + "): PUT 0회, 미확정 아님, 이전 성공·초안 보존", async () => { fx.on("PUT", URL_, accept); await save(A); setup(); await save(B); assert.equal(puts(fx).length, 1); assert.equal(s().unresolved, false); assert.equal(s().lastSuccess.version, 1); assert.deepEqual(s().draft, B); });
test("이미 성공한 요청 재확인 실패는 미확정으로 바꾸지 않음", async () => { fx.on("PUT", URL_, accept); await save(A); fx.on("PUT", URL_, json(500, {})); await retry(); assert.equal(s().unresolved, false); assert.equal(s().lastSuccess.version, 1); });
test("성공한 요청 재확인은 새 초안을 지우지 않음", async () => { fx.on("PUT", URL_, accept); await save(A); await act(async () => hook.remember(B)); fx.on("PUT", URL_, accept); await retry(); assert.deepEqual(s().draft, B); });
test("잘못된 초안은 요청 없음", async () => { await save(fields(["x"])); assert.equal(puts(fx).length, 0); });
test("저장 중 조회 요청은 저장이 끝난 뒤 실행", async () => { const d = deferred(); fx.on("PUT", URL_, () => d.promise); await act(async () => { void hook.save(A); }); await settle(); const n = gets(fx).length; await load(); assert.equal(gets(fx).length, n); stored = saved(1, A); d.resolve(ok(stored)); await settle(); assert.equal(gets(fx).length, n + 1); });
for (const [l, hide, showAgain] of [["숨김", async () => { visibility = "hidden"; await fire("visibilitychange", document); }, async () => { visibility = "visible"; await fire("visibilitychange", document); }], ["pagehide", () => fire("pagehide"), () => fire("pageshow")]])
  test(l + ": 저장 중 이탈 → 중단·미확정·자료 숨김, 복원 뒤 자동 PUT 없음·늦은 응답 무시", async () => {
    const late = lateIgnoringAbort(); fx.on("PUT", URL_, () => late.promise); await act(async () => { void hook.save(A); }); await settle();
    await hide(); assert.equal(puts(fx)[0].signal.aborted, true); assert.equal(hook.ready, false); assert.equal(s().current, null);
    await showAgain(); assert.equal(hook.ready, true); assert.equal(s().unresolved, true); late.resolve(ok(saved(1, A))); await settle(); assert.equal(s().lastSuccess, null); assert.equal(puts(fx).length, 1);
  });
test("전처리 중 이탈 → PUT 0회, 미확정 아님", async () => { fx.on("GET", CSRF_URL, () => deferred().promise); await act(async () => { void hook.save(A); }); await settle(); await fire("pagehide"); await fire("pageshow"); assert.equal(puts(fx).length, 0); assert.equal(s().unresolved, false); assert.deepEqual(s().draft, A); });
test("blur는 즉시 가리고 저장은 유지, focus 확인 뒤 복구", async () => { const d = deferred(); fx.on("PUT", URL_, () => d.promise); await act(async () => { void hook.save(A); }); await settle(); await fire("blur"); assert.equal(hook.ready, false); assert.equal(puts(fx)[0].signal.aborted, false); await fire("focus"); stored = saved(1, A); d.resolve(ok(stored)); await settle(); assert.equal(s().lastSuccess.version, 1); assert.equal(puts(fx).length, 1); });
test("복귀 확인 중·실패 중에는 자료를 숨기고 다시 확인으로 복구", async () => { stored = saved(1, A); await load(); await fire("blur"); const d = deferred(); fx.on("GET", ME, () => d.promise); await fire("focus"); assert.equal(hook.ready, false); assert.equal(s().current, null); d.resolve(json(500, {})); await settle(); assert.equal(hook.ready, false); assert.ok(hook.sessionError); await run(async () => hook.recheckSession()); assert.equal(hook.ready, true); assert.equal(s().current.version, 1); });
for (const [l, next] of [["로그아웃", null], ["다른 회원", { ...WORKER, id: 9 }], ["고용주", { ...EMPLOYER, id: WORKER.id }]])
  test("복귀에서 " + l + " 확인 → 숨김, 같은 회원 복구 시 자동 PUT 없음·이전 성공 보존", async () => { fx.on("PUT", URL_, accept); await save(A); stored = saved(1, A); session = next; await fire("focus"); assert.equal(hook.ready, false); assert.equal(s().current, null); assert.equal(s().lastSuccess, null); assert.equal(hook.sessionError.sessionChanged, true); await save(B); assert.equal(puts(fx).length, 1); session = WORKER; await fire("focus"); assert.equal(hook.ready, true); assert.equal(s().lastSuccess.version, 1); assert.equal(puts(fx).length, 1); });
test("A→B→A: 자료·초안·미확정 분리, 늦은 A 응답은 B에 영향 없음", async () => {
  const late = lateIgnoringAbort(); fx.on("PUT", URL_, () => late.promise); await act(async () => { void hook.save(A); }); await settle();
  member = 9; session = { ...WORKER, id: 9 }; renders = []; await render(); assert.ok(renders.every(r => r.current === null || r.current.version === 0)); late.resolve(ok(saved(1, A))); await settle(); assert.equal(s().unresolved, false); assert.equal(s().draft, null); assert.equal(s().lastSuccess, null);
  member = WORKER.id; session = WORKER; await render(); assert.equal(s().unresolved, true); assert.deepEqual(s().draft, A); assert.equal(s().lastSuccess, null); assert.equal(puts(fx).length, 1);
});
test("PUT 401 → 차단·비교 필요, 같은 회원 복구 뒤 조회하고 자동 저장 없음", async () => { fx.on("PUT", URL_, json(401, {})); await save(); assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); await run(async () => hook.recheckSession()); assert.equal(hook.ready, true); assert.equal(s().needsComparison, false); assert.deepEqual(s().draft, A); assert.equal(puts(fx).length, 1); });
test("PUT 401 복구의 최신 GET 실패 → 비교 필요 유지", async () => { fx.on("PUT", URL_, json(401, {})); await save(); fx.on("GET", URL_, json(500, {})); await run(async () => hook.recheckSession()); assert.equal(s().needsComparison, true); await save(A); assert.equal(puts(fx).length, 1); });
test("화면 이탈(비활성)은 저장을 중단하고 미확정으로 보존, 재진입 자동 PUT 없음", async () => { fx.on("PUT", URL_, () => deferred().promise); await act(async () => { void hook.save(A); }); await settle(); enabled = false; await render(); assert.equal(puts(fx)[0].signal.aborted, true); assert.equal(hook.ready, false); enabled = true; await render(); assert.equal(s().unresolved, true); assert.equal(puts(fx).length, 1); });
test("[회귀 D-3] 화면을 나갔다 돌아올 때 세션을 다시 확인하기 전에는 이전 자료를 한 번도 그리지 않아야 함", async () => {
  stored = saved(1, A); await load(); enabled = false; await render(); session = { ...WORKER, id: 9 }; enabled = true; renders = []; await render();
  assert.equal(hook.ready, false); assert.deepEqual(renders.filter(r => r.ready || r.current), [], "확인 전 이전 자료 노출");
});
test("회원 없음·비활성은 요청 없음", async () => { const n = fx.calls.length; member = null; await render(); assert.equal(hook.ready, false); assert.equal(await save(), null); assert.equal(fx.calls.length, n); });

// PR #140: blur 뒤 늦은 세션 응답은 복귀 확인을 대신할 수 없다.
test("[회귀 PR140] blur 뒤 늦은 세션 확인은 자료를 열지 않고 focus의 새 확인을 기다림",async()=>{
 stored=saved(2,A);await load();
 const old=lateIgnoringAbort();fx.on("GET",ME,()=>old.promise);await fire("focus");
 const n=gets(fx).length;await fire("blur");old.resolve(json(200,WORKER));await settle();
 assert.equal(hook.ready,false);assert.equal(s().current,null);assert.equal(gets(fx).length,n);
 const fresh=deferred();fx.on("GET",ME,()=>fresh.promise);await fire("focus");assert.equal(hook.ready,false);
 fresh.resolve(json(200,WORKER));await settle();assert.equal(hook.ready,true);assert.equal(s().current.version,2);
});

// P140-1: 명시적인 재확인은 포커스 이벤트가 없어도 복귀 검증을 시작한다.
test("[회귀 P140-1] blur 뒤 명시적 재확인은 새 확인을 기다리고 연속 호출을 합침",async()=>{
 stored=saved(2,A);await load();await fire("blur");const n=fx.calls.filter(c=>c.url===ME).length,d=deferred();
 fx.on("GET",ME,()=>d.promise);await run(async()=>{hook.recheckSession();hook.recheckSession();});
 assert.equal(fx.calls.filter(c=>c.url===ME).length,n+1);assert.equal(hook.ready,false);assert.equal(s().current,null);
 d.resolve(json(200,WORKER));await settle();assert.equal(hook.ready,true);assert.equal(s().current.version,2);assert.equal(puts(fx).length,0);
});
for(const [name,next] of [["로그아웃",null],["다른 회원",{...WORKER,id:9}],["역할 변경",{...EMPLOYER,id:WORKER.id}]])test("[회귀 P140-1] focus 없는 명시적 확인의 "+name+"은 이전 자료를 복원하지 않음",async()=>{
 stored=saved(2,A);await load();await fire("blur");session=next;await run(async()=>hook.recheckSession());
 assert.equal(hook.ready,false);assert.equal(s().current,null);assert.equal(s().lastSuccess,null);assert.equal(hook.sessionError.sessionChanged,true);assert.equal(puts(fx).length,0);
});
test("[회귀 P140-1] focus 없는 확인은 진행 PUT·초안을 중단하거나 재전송하지 않음",async()=>{
 const d=deferred();fx.on("PUT",URL_,()=>d.promise);await act(async()=>{void hook.save(A);});await settle();
 const signal=puts(fx)[0].init.signal;await fire("blur");await run(async()=>hook.recheckSession());
 assert.equal(signal.aborted,false);assert.equal(puts(fx).length,1);assert.deepEqual(s().draft,A);
 stored=saved(1,A);d.resolve(ok(stored));await settle();assert.equal(s().lastSuccess.version,1);assert.equal(puts(fx).length,1);
});
test("H1 문서가 hidden이면 명시적 확인도 요청하지 않고, visible 복귀 때 새 확인", async () => {
  stored = saved(2, A); await load(); await fire("blur"); const n = fx.calls.filter(c => c.url === ME).length;
  Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true });
  try { await run(async () => hook.recheckSession()); assert.equal(fx.calls.filter(c => c.url === ME).length, n, "hidden인데 요청"); assert.equal(hook.ready, false); }
  finally { Object.defineProperty(document, "visibilityState", { value: "visible", configurable: true }); }
  await fire("visibilitychange", document); await settle(); assert.ok(fx.calls.filter(c => c.url === ME).length > n, "visible 복귀 확인 없음"); assert.equal(hook.ready, true);
});
