// useFarmWorkCompletion.ts(회원·근무 ID별 개인별 근무 완료 요청 기록) 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ASSIGNMENT, COMPLETED_AT, COMPLETION_TIMEOUT, COMPLETION_URL, CSRF_URL, ME_URL, completionCalls, flow, receiptBody, scope } from "./farm-work-completion-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmWorkCompletion, workCompletionKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCompletion.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const SAME_ID_WORKER = { ...EMPLOYER, role: "WORKER" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmWorkCompletion(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const entry = (n = 1, member = EMPLOYER.id) => hook.states[workCompletionKey(member, ASSIGNMENT(n))];
async function start(kind, arg) { let p; await act(async () => { p = kind === "retry" ? hook.retry(arg ?? ASSIGNMENT(1)) : hook.submit(arg ?? scope()); }); return [p]; }
async function run(kind, arg) { const [p] = await start(kind, arg); await settle(); return await p; }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function restore(member) { await act(async () => { hook.restoreVerifiedSession(member); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
async function unresolvedBy503() {
  await render(); fx.on("POST", COMPLETION_URL(), json(503, { code: "SERVICE_UNAVAILABLE" }));
  assert.equal(await run("submit"), null);
  assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain");
}
async function succeeded() {
  await render(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
  assert.equal((await run("submit")).completedAt, COMPLETED_AT);
  assert.equal(entry().phase, "success");
}
const otherPosts = () => fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/completion"));

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([COMPLETION_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
  localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(otherPosts(), [], "완료 외 POST(급여 지급 등) 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 결과·토큰 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  for (const line of logs.lines) assert.ok(!line.includes(CSRF.token), "로그에 토큰 없음");
});

describe("기본 동작", () => {
  test("진행 중 POST와 세션 확인을 유지하고 수동 재검증은 같은 /me를 기다림", async () => {
    await render(); const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    const [result] = await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
    const request = completionCalls(fx)[0], me = deferred(); fx.on("GET", ME_URL, me.promise);
    await windowEvent("focus");
    const count = fx.calls.filter(c => c.url === ME_URL).length;
    await act(async () => { hook.recheckSession(); hook.recheckSession(); }); await settle();
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, count);
    assert.equal(request.signal.aborted, false); assert.equal(hook.ready, false);
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(hook.ready, true); assert.equal(request.signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(await result); assert.equal(entry().phase, "success");
    assert.equal(completionCalls(fx).length, 1);
  });
  test("수동 재검증에서 다른 고용주를 확인하면 진행 중 POST 중단·기록 숨김", async () => {
    await render(); const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    const [result] = await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
    session = OTHER;
    await act(async () => { hook.recheckSession(); }); await settle();
    assert.equal(completionCalls(fx)[0].signal.aborted, true);
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    assert.equal(hook.sessionError?.sessionChanged, true);
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(await result, null); assert.deepEqual(hook.states, {});
  });
  test("마운트만으로 요청 없음(App이 확인한 회원 사용), 회원 없음이면 ready=false·제출 거절", async () => {
    await render();
    assert.equal(hook.ready, true); assert.equal(fx.calls.length, 0, "마운트 시 /me·POST 없음");
    await render(null); assert.equal(hook.ready, false);
    assert.equal(await run("submit"), null); assert.equal(fx.calls.length, 0);
  });
  test("200 → success 보관, 같은 근무 새 제출은 보내지 않음, 재확인은 같은 본문 없는 POST", async () => {
    await succeeded();
    assert.deepEqual({ ...entry().result }, { assignmentId: ASSIGNMENT(1), completedAt: COMPLETED_AT });
    assert.equal(await run("submit"), null, "성공 뒤 새 제출 없음"); assert.equal(completionCalls(fx).length, 1);
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).completedAt, COMPLETED_AT);
    const [a, b] = completionCalls(fx); assert.equal(a.url, b.url); assert.equal(b.init.body, undefined);
    assert.equal(entry().phase, "success");
  });
  test("재확인 200이 같은 Instant의 다른 표기(+09:00)면 성공 유지", async () => {
    await succeeded();
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody({ completedAt: "2026-12-20T17:00:00.123456+09:00" })));
    assert.ok(await run("retry")); assert.equal(entry().phase, "success"); assert.equal(entry().error, null);
  });
  test("busy: 전송 중 busy=true, 같은 근무 중복 클릭·다른 근무 제출·재확인 모두 거절(POST 1회)", async () => {
    await render(); const reply = deferred(); fx.on("POST", COMPLETION_URL(), reply.promise);
    const [p] = await start("submit");
    await waitFor(() => completionCalls(fx).length === 1);
    assert.equal(hook.busy, true); assert.equal(entry().phase, "submitting");
    assert.equal(await run("submit"), null, "중복 클릭"); assert.equal(await run("submit", scope(2)), null); assert.equal(await run("retry"), null);
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal((await p).completedAt, COMPLETED_AT); assert.equal(hook.busy, false); assert.equal(completionCalls(fx).length, 1);
  });
  test("동기 연속 호출(같은 act 안 두 번 클릭) → POST 1회", async () => {
    await render(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    let a, b; await act(async () => { a = hook.submit(scope()); b = hook.submit(scope()); }); await settle();
    assert.ok(await a); assert.equal(await b, null); assert.equal(completionCalls(fx).length, 1);
  });
  test("근무 ID별 분리: 근무 7001 미확정이 근무 7002 완료를 막지 않음", async () => {
    await unresolvedBy503();
    fx.on("POST", COMPLETION_URL(ASSIGNMENT(2)), json(200, receiptBody({}, 2)));
    assert.equal((await run("submit", scope(2))).assignmentId, ASSIGNMENT(2));
    assert.equal(entry(1).unresolved, true); assert.equal(entry(2).phase, "success");
  });
  test("잘못된 입력은 prepareCompletion 오류를 호출자에게 전달(요청 없음)", async () => {
    await render();
    let error; await act(async () => { try { await hook.submit(scope(1, { timeZone: "" })); } catch (e) { error = e; } });
    assert.equal(error?.code, "INVALID_REQUEST"); assert.equal(fx.calls.length, 0);
  });
});

describe("결과 미확정과 같은 요청 재확인", () => {
  for (const [name, reply] of [["503", () => json(503, {})], ["통신 실패", () => new TypeError("Failed to fetch")],
    ["다른 근무 ID 200", () => json(200, receiptBody({ assignmentId: 7009 }))], ["완료 시각 오프셋 없음 200", () => json(200, receiptBody({ completedAt: "2026-12-20T08:00:00" }))],
    ["200 뒤 /me 500", () => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); }]]) {
    test(name + " → 미확정, 새 제출 차단(우회 없음), 재확인은 같은 URL·본문 없음", async () => {
      await render(); fx.on("POST", COMPLETION_URL(), reply);
      assert.equal(await run("submit"), null);
      assert.equal(entry().unresolved, true); assert.equal(entry().result, null); assert.equal(entry().phase, "uncertain");
      assert.equal(await run("submit"), null, "새 제출로 우회 불가"); assert.equal(completionCalls(fx).length, 1);
      fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
      assert.equal((await run("retry")).completedAt, COMPLETED_AT);
      const [a, b] = completionCalls(fx); assert.equal(b.url, a.url); assert.equal(b.init.body, undefined);
      assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    });
  }
  test("POST 통신 실패 → 재확인 CSRF 500 → 재확인 /me 실패 → 재확인 CSRF 뒤 로그아웃 아님(/me 500) → 미확정 유지 → 재확인 200 성공", async () => {
    await render(); fx.on("POST", COMPLETION_URL(), new TypeError("Failed to fetch"));
    assert.equal(await run("submit"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, json(500, {})); assert.equal(await run("retry"), null);
    assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain"); assert.equal(entry().error.requestSent, false);
    fx.on("GET", ME_URL, json(500, {})); assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, () => { fx.on("GET", ME_URL, json(500, {})); return json(200, CSRF); });
    assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    assert.equal(await run("submit"), null, "전처리 실패 뒤에도 새 제출 우회 불가");
    assert.equal(completionCalls(fx).length, 1, "전처리 실패 재확인은 POST 없음");
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    assert.ok(await run("retry")); assert.equal(entry().phase, "success"); assert.equal(completionCalls(fx).length, 2);
  });
  for (const [name, reply] of [["409 WORK_NOT_FINISHED", json(409, { code: "WORK_NOT_FINISHED" })], ["409 WORK_ALREADY_CANCELLED", json(409, { code: "WORK_ALREADY_CANCELLED" })],
    ["409 WORK_ALREADY_EARLY_ENDED", json(409, { code: "WORK_ALREADY_EARLY_ENDED" })], ["404", json(404, { code: "WORK_ASSIGNMENT_NOT_FOUND" })]]) {
    test("미확정 → 재확인 " + name + " → 확정 거절로 미확정 해제, 재확인 경로 닫힘, 다음 완료는 새 제출로만", async () => {
      await unresolvedBy503();
      fx.on("POST", COMPLETION_URL(), reply); assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected"); assert.equal(entry().result, null);
      assert.equal(await run("retry"), null, "확정 거절 뒤 재확인 없음"); assert.equal(completionCalls(fx).length, 2);
      fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
      assert.ok(await run("submit"), "새 제출은 허용(화면이 최신 상세·새 확인창을 요구)"); assert.equal(entry().phase, "success");
    });
  }
  for (const [name, reply] of [["알 수 없는 409 코드", json(409, { code: "SOMETHING_NEW" })], ["코드 없는 409", json(409, {})], ["400", json(400, { code: "INVALID_REQUEST" })],
    ["415", json(415, {})], ["500", json(500, {})], ["기본 403(같은 고용주)", json(403, {})]]) {
    test("미확정 → 재확인 " + name + " → 미확정 유지(새 제출 우회 불가)", async () => {
      await unresolvedBy503();
      fx.on("POST", COMPLETION_URL(), reply); assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, true, name); assert.equal(entry().phase, "uncertain");
      assert.equal(await run("submit"), null); assert.equal(completionCalls(fx).length, 2);
    });
  }
  test("미확정 → 재확인 409 WORK_NOT_FINISHED + 확인 /me 500 → 코드를 잃어 미확정 유지(보수적)", async () => {
    await unresolvedBy503();
    fx.on("POST", COMPLETION_URL(), () => { fx.on("GET", ME_URL, json(500, {})); return json(409, { code: "WORK_NOT_FINISHED" }); });
    assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
  });
  test("미확정 없이 첫 제출이 409 거절 → rejected, 재확인 없음, 새 제출 가능", async () => {
    await render(); fx.on("POST", COMPLETION_URL(), json(409, { code: "WORK_NOT_FINISHED" }));
    assert.equal(await run("submit"), null);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.code, "WORK_NOT_FINISHED");
    assert.equal(await run("retry"), null); assert.equal(completionCalls(fx).length, 1);
  });
  test("재확인·새 제출 시 단말 시계 무관(2099년·2000년)", async () => {
    await unresolvedBy503();
    const realNow = Date.now;
    try {
      Date.now = () => Date.parse("2099-01-01T00:00:00Z"); fx.on("POST", COMPLETION_URL(), json(503, {})); assert.equal(await run("retry"), null);
      Date.now = () => Date.parse("2000-01-01T00:00:00Z"); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); assert.ok(await run("retry"));
    } finally { Date.now = realNow; }
    assert.equal(completionCalls(fx).length, 3);
  });
});

describe("이전 성공 보존", () => {
  test("재확인 200이 다른 completedAt → 성공으로 바꾸지 않고 최초 결과 보존, 미확정 오류 표시", async () => {
    await succeeded();
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody({ completedAt: "2026-12-20T09:00:00Z" })));
    assert.equal(await run("retry"), null);
    assert.equal(entry().phase, "success"); assert.equal(entry().result.completedAt, COMPLETED_AT, "최초 완료 시각 보존");
    assert.equal(entry().error.outcomeUnknown, true); assert.match(entry().error.message, /최초 완료 시각과 재확인 결과가 달라요/);
    assert.equal(entry().unresolved, false);
  });
  test("재확인 전처리 실패(CSRF 500·/me 500)·POST 503·통신 실패·409·404 → 최초 결과 유지", async () => {
    await succeeded();
    const steps = [() => fx.on("GET", CSRF_URL, json(500, {})), () => fx.on("GET", ME_URL, json(500, {})),
      () => fx.on("POST", COMPLETION_URL(), json(503, {})), () => fx.on("POST", COMPLETION_URL(), new TypeError("Failed to fetch")),
      () => fx.on("POST", COMPLETION_URL(), json(409, { code: "WORK_ALREADY_CANCELLED" })), () => fx.on("POST", COMPLETION_URL(), json(404, {}))];
    for (const step of steps) {
      step(); assert.equal(await run("retry"), null);
      assert.equal(entry().phase, "success"); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(entry().unresolved, false);
    }
  });
  test("재확인 중 blur(전송 후)·전송 전 → 최초 결과 유지, 늦은 응답 무시", async () => {
    await succeeded();
    const late = lateIgnoringAbort(); fx.on("POST", COMPLETION_URL(), late.promise);
    await start("retry"); await waitFor(() => completionCalls(fx).length === 2);
    await windowEvent("blur");
    late.resolve(json(200, receiptBody({ completedAt: "2026-12-20T09:00:00Z" }))); await settle();
    await windowEvent("focus");
    assert.equal(entry().phase, "success"); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(entry().unresolved, false);
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await start("retry"); await waitFor(() => fx.calls.filter(c => c.url === CSRF_URL).length >= 2);
    await windowEvent("blur"); csrf.resolve(json(200, CSRF)); await settle();
    await windowEvent("focus");
    assert.equal(entry().phase, "success"); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(completionCalls(fx).length, 2);
  });
  for (const [name, reply] of [["401", json(401, {})], ["403 EMPLOYER_ROLE_REQUIRED", json(403, { code: "EMPLOYER_ROLE_REQUIRED" })]]) {
    test("이전 성공 → 재확인 POST " + name + " → 결과 숨김·차단 → 같은 고용주 로그인 확인(restoreVerifiedSession)만으로 결과 복구, 추가 POST·focus 없음", async () => {
      await succeeded();
      fx.on("POST", COMPLETION_URL(), reply); assert.equal(await run("retry"), null);
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}, "차단 중 결과 숨김"); assert.equal(hook.sessionError?.sessionChanged, true);
      assert.equal(await run("retry"), null, "차단 중 재확인 없음");
      await restore(OTHER); assert.equal(hook.ready, false, "다른 고용주로는 복구 안 됨");
      await restore(SAME_ID_WORKER); assert.equal(hook.ready, false, "같은 ID 근로자로는 복구 안 됨");
      await restore(null); assert.equal(hook.ready, false);
      const before = fx.calls.length;
      await restore(EMPLOYER);
      assert.equal(hook.ready, true); assert.equal(hook.sessionError, null);
      assert.equal(entry().result.completedAt, COMPLETED_AT, "결과 복구"); assert.equal(entry().phase, "success"); assert.equal(entry().sessionBlocked, false);
      assert.equal(entry().error, null, "세션 오류 정리");
      assert.equal(fx.calls.length, before, "복구만으로 요청 없음");
    });
  }
  test("이전 성공 → 재확인 기본 403(같은 고용주) → 차단 없음, 결과 계속 표시", async () => {
    await succeeded();
    fx.on("POST", COMPLETION_URL(), json(403, {})); assert.equal(await run("retry"), null);
    assert.equal(hook.ready, true); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(entry().error.status, 403); assert.equal(entry().sessionBlocked, false);
  });
  test("탭 숨김 중에는 restoreVerifiedSession 무시", async () => {
    await succeeded(); fx.on("POST", COMPLETION_URL(), json(401, {})); await run("retry");
    visibility = "hidden"; await restore(EMPLOYER); assert.equal(hook.ready, false);
    visibility = "visible"; await restore(EMPLOYER); assert.equal(hook.ready, true);
  });
});

describe("첫 인증 거절", () => {
  test("새 완료 첫 POST 401 → 차단, 재인증 전 제출 불가, 재인증 뒤 새 제출만 가능(재확인 없음, 결과 없음)", async () => {
    await render(); fx.on("POST", COMPLETION_URL(), json(401, {}));
    assert.equal(await run("submit"), null);
    assert.equal(hook.ready, false); assert.equal(await run("submit"), null); assert.equal(completionCalls(fx).length, 1);
    await restore(EMPLOYER);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().result, null); assert.equal(entry().error, null);
    assert.equal(await run("retry"), null, "재확인 경로 없음");
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    assert.ok(await run("submit")); assert.equal(completionCalls(fx).length, 2);
  });
  test("미확정 → 재확인 POST 401 → 재인증 뒤에도 미확정 유지(새 제출 차단, 재확인만)", async () => {
    await unresolvedBy503();
    fx.on("POST", COMPLETION_URL(), json(401, {})); assert.equal(await run("retry"), null);
    await restore(EMPLOYER);
    assert.equal(entry().unresolved, true); assert.equal(await run("submit"), null);
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); assert.ok(await run("retry"));
  });
});

describe("계정·역할·요청 수명", () => {
  test("성공 뒤 다른 고용주·근로자(null)로 바뀌면 결과 숨김, 같은 고용주로 돌아오면 다시 보임", async () => {
    await succeeded();
    await render(OTHER.id); assert.equal(entry(), undefined); assert.deepEqual(hook.states, {});
    await render(null); assert.deepEqual(hook.states, {}); assert.equal(hook.ready, false);
    await render(EMPLOYER.id); assert.equal(entry().result.completedAt, COMPLETED_AT);
  });
  test("전송 중 계정 변경 → 요청 중단, 늦은 200은 다른 고용주 화면에 반영되지 않음, 원래 고용주 기록은 미확정", async () => {
    await render(); const late = lateIgnoringAbort(); fx.on("POST", COMPLETION_URL(), late.promise);
    await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
    await render(OTHER.id);
    assert.equal(completionCalls(fx)[0].signal.aborted, true, "요청 신호 중단");
    late.resolve(json(200, receiptBody())); await settle();
    assert.deepEqual(hook.states, {}); assert.equal(hook.busy, false);
    await render(EMPLOYER.id);
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
  });
  test("전송 전(CSRF 대기) 계정 변경 → POST 없음, 원래 고용주 기록은 rejected(미확정 아님)", async () => {
    await render(); const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await start("submit"); await waitFor(() => fx.calls.some(c => c.url === CSRF_URL));
    await render(OTHER.id); csrf.resolve(json(200, CSRF)); await settle();
    await render(EMPLOYER.id);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.requestSent, false);
    assert.equal(completionCalls(fx).length, 0);
  });
  test("언마운트 중 요청 → 신호 중단, React 경고 없음", async () => {
    await render(); const reply = deferred(); fx.on("POST", COMPLETION_URL(), reply.promise);
    await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(completionCalls(fx)[0].signal.aborted, true);
  });
});

describe("blur·visibilitychange·pagehide와 복귀", () => {
  for (const [name, leave, back] of [["blur/focus", () => windowEvent("blur"), () => windowEvent("focus")], ["visibilitychange", hide, show],
    ["pagehide/pageshow", () => windowEvent("pagehide"), () => windowEvent("pageshow")]]) {
    test(name + ": 떠나면 결과 숨김·요청 중단(전송 후는 미확정), 복귀 시 /me 확인 대기 중 숨김, 같은 고용주면 복구, 자동 POST 없음", async () => {
      await render(); const late = lateIgnoringAbort(); fx.on("POST", COMPLETION_URL(), late.promise);
      await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
      await leave();
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
      late.resolve(json(200, receiptBody())); await settle();
      const me = deferred(); fx.on("GET", ME_URL, me.promise);
      await back();
      assert.equal(hook.ready, false, "확인 대기 중 숨김"); assert.deepEqual(hook.states, {});
      assert.equal(await run("retry"), null, "확인 대기 중 재확인 거절");
      me.resolve(json(200, EMPLOYER)); await settle();
      assert.equal(hook.ready, true); assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true);
      assert.equal(completionCalls(fx).length, 1, "복귀로 자동 POST 없음");
    });
  }
  test("복귀 /me 실패(500) → 계속 숨김, 세션 변경 아님 오류, 자동 POST 없음 → 다시 복귀 성공 시 복구", async () => {
    await succeeded();
    await windowEvent("blur"); fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); assert.equal(hook.sessionError?.sessionChanged, false);
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(completionCalls(fx).length, 1);
  });
  test("복귀 /me 시간 제한(20초) → 숨김 유지", async () => {
    await succeeded();
    await windowEvent("blur"); const me = deferred(); fx.on("GET", ME_URL, me.promise); await windowEvent("focus");
    clock.fire(COMPLETION_TIMEOUT); await settle();
    assert.equal(hook.ready, false); assert.ok(hook.sessionError);
    me.resolve(json(200, EMPLOYER)); await settle(); assert.equal(hook.ready, false, "중단 뒤 늦은 응답 무시");
  });
  for (const [name, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", SAME_ID_WORKER], ["로그아웃", null]]) {
    test("복귀 /me가 " + name + " → 숨김·세션 변경 오류, 결과·재확인 불가", async () => {
      await succeeded();
      await windowEvent("blur"); session = who; await windowEvent("focus");
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}); assert.equal(hook.sessionError?.sessionChanged, true);
      assert.equal(await run("retry"), null); assert.equal(completionCalls(fx).length, 1);
    });
  }
  test("blur 없이 focus만 와도 /me 확인(전송 중 요청은 중단하지 않음)", async () => {
    await render(); const reply = deferred(); fx.on("POST", COMPLETION_URL(), reply.promise);
    const [p] = await start("submit"); await waitFor(() => completionCalls(fx).length === 1);
    await windowEvent("focus");
    assert.equal(completionCalls(fx)[0].signal.aborted, false, "focus만으로 요청 중단 없음");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.ok(await p); assert.equal(entry().phase, "success");
  });
  test("떠난 상태(hidden)에서는 제출 거절", async () => {
    await render(); await windowEvent("blur");
    assert.equal(await run("submit"), null); assert.equal(fx.calls.filter(c => c.url !== ME_URL).length, 0);
  });
  test("전송 전 blur → POST 없음, rejected(미확정 아님), 복귀 뒤 새 제출 가능", async () => {
    await render(); const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await start("submit"); await waitFor(() => fx.calls.some(c => c.url === CSRF_URL));
    await windowEvent("blur"); csrf.resolve(json(200, CSRF)); await settle();
    await windowEvent("focus");
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.requestSent, false);
    assert.equal(completionCalls(fx).length, 0);
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); assert.ok(await run("submit"));
  });
  test("떠남·복귀 흐름에서 /me 외 요청 없음(근로자 역할 회원은 처음부터 null)", async () => {
    await render(null); await windowEvent("blur"); await windowEvent("focus");
    assert.equal(fx.calls.length, 0, "회원 없음은 복귀 확인도 없음");
    void WORKER; assert.deepEqual(flow(fx), []);
  });
});

describe("PR 피드백 재검증 보강(검증자): 공유 세션 확인의 끝", () => {
  const meCount = () => fx.calls.filter(c => c.url === ME_URL).length;
  const recheck = async () => { await act(async () => { hook.recheckSession(); }); await settle(); };
  async function submitting() { await render(); const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise); const [p] = await start("submit"); await waitFor(() => completionCalls(fx).length === 1); return [post, p]; }
  test("확인 시간 초과 뒤 다시 누르면 새 /me로 복구, 진행 POST는 유지되고 그 결과를 표시", async () => {
    const [post, p] = await submitting(); fx.on("GET", ME_URL, deferred().promise); await recheck();
    await act(async () => { clock.fire(15000); }); await settle(); assert.equal(hook.ready, false); assert.ok(hook.sessionError && !hook.sessionError.sessionChanged);
    const count = meCount(); await recheck(); assert.equal(meCount(), count + 1, "끝난 확인에 묶이지 않음"); assert.equal(hook.ready, true);
    assert.equal(completionCalls(fx)[0].signal.aborted, false); post.resolve(json(200, receiptBody())); await settle(); assert.ok(await p); assert.equal(entry().phase, "success"); assert.equal(completionCalls(fx).length, 1);
  });
  test("연속 일시 실패 뒤 복구에도 POST 1회·같은 신호", async () => {
    const [post, p] = await submitting(); for (let i = 0; i < 3; i++) { fx.on("GET", ME_URL, i === 1 ? new TypeError("x") : json(500, {})); await recheck(); assert.equal(hook.ready, false); assert.equal(completionCalls(fx)[0].signal.aborted, false); }
    await recheck(); assert.equal(hook.ready, true); post.resolve(json(200, receiptBody())); await settle(); await p; assert.equal(entry().phase, "success"); assert.equal(completionCalls(fx).length, 1);
  });
  test("확인 대기 중 blur(실제 이탈) → POST 중단, 이전 확인의 늦은 200으로 풀리지 않음, focus는 새로 확인", async () => {
    await submitting(); const old = lateIgnoringAbort(); fx.on("GET", ME_URL, old.promise); await recheck(); await windowEvent("blur");
    assert.equal(completionCalls(fx)[0].signal.aborted, true); old.resolve(json(200, EMPLOYER)); await settle(); assert.equal(hook.ready, false);
    const count = meCount(); await windowEvent("focus"); assert.equal(meCount(), count + 1); assert.equal(hook.ready, true); assert.equal(entry().unresolved, true); assert.equal(completionCalls(fx).length, 1);
  });
  for (const [label, who] of [["같은 ID 근로자", SAME_ID_WORKER], ["로그아웃", null]]) test("수동 재검증에서 " + label + " → POST 중단·기록 숨김, 일시 실패로 안 풀림, 복구 뒤 미확정만", async () => {
    const [post, p] = await submitting(); session = who; await recheck(); assert.equal(completionCalls(fx)[0].signal.aborted, true); assert.deepEqual(hook.states, {}); post.resolve(json(200, receiptBody())); await settle(); await p;
    fx.on("GET", ME_URL, json(500, {})); await recheck(); assert.equal(hook.sessionError?.sessionChanged, true); assert.deepEqual(hook.states, {});
    session = EMPLOYER; await recheck(); assert.equal(hook.ready, true); assert.equal(entry().unresolved, true); assert.equal(entry().result, null); assert.equal(completionCalls(fx).length, 1);
  });
  test("수동 재검증 뒤에도 이전 성공 유지, POST 없음", async () => { await succeeded(); await recheck(); assert.equal(entry().phase, "success"); assert.equal(entry().result.completedAt, COMPLETED_AT); assert.equal(completionCalls(fx).length, 1); });
});
