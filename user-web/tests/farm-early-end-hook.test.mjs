// useFarmEarlyEnd.ts(회원·근무 ID별 개인별 조기 종료 요청 기록) 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ACTUAL, ASSIGNMENT, CSRF_URL, EARLY_END_TIMEOUT, EARLY_END_URL, ME_URL, WEATHER, bodyOf, earlyEndCalls, flow, receiptBody, scope } from "./farm-early-end-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmEarlyEnd, earlyEndKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmEarlyEnd.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmEarlyEnd(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const entry = (n = 1, member = EMPLOYER.id) => hook.states[earlyEndKey(member, ASSIGNMENT(n))];
const input = (extra = {}, n = 1) => ({ ...scope(n), actualEndAt: ACTUAL, ...WEATHER, ...extra });
const CHANGED = { actualEndAt: "2026-12-20T13:00:00+09:00", reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: "바뀐 설명" };
async function start(kind, arg) { let p; await act(async () => { p = kind === "retry" ? hook.retry(arg ?? ASSIGNMENT(1)) : hook.submit(arg ?? input()); }); return [p]; }
async function run(kind, arg) { const [p] = await start(kind, arg); await settle(); return await p; }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
async function unresolvedBy503() {
  await render(); fx.on("POST", EARLY_END_URL(), json(503, { code: "SERVICE_UNAVAILABLE" }));
  assert.equal(await run("submit"), null);
  assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain");
}
const otherPosts = () => fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/early-end"));

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([EARLY_END_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
  localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(otherPosts(), [], "조기 종료 외 POST(정상 완료 등) 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 사유·결과·토큰 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  for (const line of logs.lines) assert.ok(!line.includes(CSRF.token) && !line.includes(WEATHER.reasonDetail), "로그에 토큰·사유 없음");
});

describe("초기 확인·성공·같은 내용 재확인", () => {
  test("마운트 때 /me 1회 확인 뒤 ready(확인 전에는 기록 불가), 회원 없음이면 확인 없음", async () => {
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await render();
    assert.equal(hook.ready, false, "확인 전 준비 안 됨");
    assert.equal(await run("submit"), null, "확인 전 제출 거절");
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(hook.ready, true); assert.deepEqual(flow(fx), ["me"]);
    await render(null); assert.equal(hook.ready, false); assert.equal(fx.calls.filter(c => c.url === ME_URL).length, 1, "회원 없음은 확인 없음");
  });

  test("200 → success 보관, 같은 근무 새 제출은 보내지 않음, 재확인은 최초 종료 시각·정규화 사유 그대로·200", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    assert.equal((await run("submit", input({ reasonDetail: "  강수로 작업 중단 " }))).changeId, 8001);
    assert.equal(entry().phase, "success"); assert.equal(entry().request.reasonDetail, "강수로 작업 중단");
    assert.equal(await run("submit", input(CHANGED)), null, "성공 뒤 새 제출 없음");
    assert.equal(earlyEndCalls(fx).length, 1);
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ updatedAt: "2026-12-23T00:00:00Z", sourceVersion: "42" })));
    assert.equal((await run("retry")).sourceVersion, "42", "사유 보완 뒤 같은 내용 재요청도 성공");
    const [a, b] = earlyEndCalls(fx); assert.equal(a.init.body, b.init.body);
    assert.deepEqual(bodyOf(b), { actualEndAt: ACTUAL, reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 중단" });
  });

  test("입력 기한 이후(단말 시계 2099년)에도 재확인은 최초 종료 시각·사유·설명으로 전송, 서버의 기존 결과 200 수용", async () => {
    await unresolvedBy503();
    const realNow = Date.now; Date.now = () => Date.parse("2099-01-01T00:00:00Z");
    try {
      fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
      assert.equal((await run("retry")).changeId, 8001);
    } finally { Date.now = realNow; }
    const [a, b] = earlyEndCalls(fx); assert.equal(b.init.body, a.init.body); assert.equal(bodyOf(b).actualEndAt, ACTUAL);
  });

  test("성공 건 재확인이 409·503이어도 최초 결과 유지(삭제하지 않음)", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await run("submit");
    for (const reply of [json(409, { code: "EARLY_END_CONTENT_CONFLICT" }), json(503, {}), json(409, { code: "EARLY_END_DEADLINE_PASSED" }), json(409, { code: "WORK_STATE_CONFLICT" })]) {
      fx.on("POST", EARLY_END_URL(), reply); assert.equal(await run("retry"), null);
      assert.equal(entry().phase, "success"); assert.equal(entry().result.changeId, 8001); assert.equal(entry().unresolved, false);
    }
  });

  test("요청 이력은 근무 ID별로 분리: 근무 7001 미확정이 근무 7002 기록을 막지 않음(진행 중이 아닐 때)", async () => {
    await unresolvedBy503();
    fx.on("POST", EARLY_END_URL(ASSIGNMENT(2)), json(200, receiptBody({}, WEATHER, 2)));
    assert.equal((await run("submit", input({}, 2))).assignmentId, ASSIGNMENT(2));
    assert.equal(entry(1).unresolved, true); assert.equal(entry(2).phase, "success");
  });

  test("busy: 전송 중 busy=true, 다른 근무 제출도 거절", async () => {
    await render(); const reply = deferred(); fx.on("POST", EARLY_END_URL(), reply.promise);
    const [p] = await start("submit");
    await waitFor(() => earlyEndCalls(fx).length === 1);
    assert.equal(hook.busy, true); assert.equal(entry().phase, "submitting");
    assert.equal(await run("submit", input({}, 2)), null);
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal((await p).changeId, 8001); assert.equal(hook.busy, false); assert.equal(earlyEndCalls(fx).length, 1);
  });
});

describe("결과 미확정", () => {
  for (const [name, reply] of [["503", () => json(503, {})], ["통신 실패", () => new TypeError("Failed to fetch")],
    ["잘못된 성공 응답(다른 실제 종료)", () => json(200, receiptBody({ effectiveAt: "2026-12-20T05:00:00.000001Z" }))],
    ["200 뒤 /me 500", () => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); }]]) {
    test(name + " → 미확정, 새 종료 시각·사유 제출 차단, 재확인은 최초 스냅샷 그대로", async () => {
      await render(); fx.on("POST", EARLY_END_URL(), reply);
      assert.equal(await run("submit"), null);
      assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
      assert.equal(await run("submit", input(CHANGED)), null, "다른 종료 시각·사유 새 제출 차단");
      assert.equal(earlyEndCalls(fx).length, 1);
      fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
      assert.equal((await run("retry")).changeId, 8001);
      const [a, b] = earlyEndCalls(fx); assert.equal(b.init.body, a.init.body);
      assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    });
  }
  test("최초 미확정 → 재확인 /me 500 → 미확정 → 재확인 CSRF 실패 → 미확정 → 재확인 CSRF 뒤 /me 로그아웃 → 미확정(POST 없음) → 같은 고용주 복구 뒤 재확인 성공", async () => {
    await unresolvedBy503();
    fx.on("GET", ME_URL, json(500, {})); assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, json(500, {})); assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, () => { session = null; return json(200, CSRF); });
    assert.equal(await run("retry"), null);
    assert.equal(hook.ready, false, "로그아웃 확인 → 차단");
    assert.equal(earlyEndCalls(fx).length, 1, "재확인 POST는 나가지 않음");
    session = EMPLOYER; await windowEvent("focus");
    assert.equal(entry().unresolved, true, "복구 뒤에도 미확정 유지");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).changeId, 8001);
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
  });
  // 서버 endWork 순서: 입력 검증(400) → 고용주(403) → 소유(404) → 스트림·근무 잠금 → 완료(WORK_ALREADY_COMPLETED)
  // → 기존 변경: CANCELLED(WORK_ALREADY_CANCELLED)·내용 다름(EARLY_END_CONTENT_CONFLICT)·같음(200 최초 결과, 기한 무관)
  // → 시작 전(WORK_NOT_STARTED) → 기한 초과(EARLY_END_DEADLINE_PASSED) → 시각 범위(400) → 저장.
  // 완료 API는 조기 종료된 근무를 완료하지 않고(WorkCompletionService), 기한은 시간이 지나도 되돌아가지 않으므로 아래 4개는 '이 내용이 저장되지 않았고 앞으로도 저장될 수 없음'을 뜻한다.
  for (const code of ["EARLY_END_CONTENT_CONFLICT", "EARLY_END_DEADLINE_PASSED", "WORK_ALREADY_CANCELLED", "WORK_ALREADY_COMPLETED"]) {
    test("미확정 → 재확인 409 " + code + " → 미확정 해제(rejected), 코드 안내, 자동 POST·자동 정상 완료 없음", async () => {
      await unresolvedBy503();
      fx.on("POST", EARLY_END_URL(), json(409, { code }));
      assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected"); assert.equal(entry().error.code, code);
      await settle(30); assert.equal(earlyEndCalls(fx).length, 2);
    });
  }
  // WORK_NOT_STARTED는 기존 변경 조회 뒤에 나오지만, 지연된 최초 요청이 시작 이후 도착해 저장될 가능성을 배제하지 못하므로 미확정을 유지한다(문서 계약).
  for (const [name, reply] of [["409 WORK_NOT_STARTED", json(409, { code: "WORK_NOT_STARTED" })], ["409 WORK_STATE_CONFLICT", json(409, { code: "WORK_STATE_CONFLICT" })],
    ["409 코드 없음", json(409, {})], ["400", json(400, { code: "INVALID_REQUEST" })], ["404", json(404, { code: "WORK_ASSIGNMENT_NOT_FOUND" })], ["415", json(415, {})],
    ["500", json(500, {})], ["503", json(503, { code: "SERVICE_UNAVAILABLE" })], ["알 수 없는 409 코드", json(409, { code: "SOMETHING_NEW" })]]) {
    test("미확정 → 재확인 " + name + " → 미확정 유지(일괄 해제 안 함), 새 제출 계속 차단", async () => {
      await unresolvedBy503();
      fx.on("POST", EARLY_END_URL(), reply); assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, true, name); assert.equal(entry().phase, "uncertain");
      assert.equal(await run("submit", input(CHANGED)), null);
      assert.equal(earlyEndCalls(fx).length, 2);
    });
  }
  test("미확정 → 재확인 POST 403 → 미확정 유지·세션 차단·기록 숨김, 같은 고용주 focus 확인 뒤 복구", async () => {
    await unresolvedBy503();
    fx.on("POST", EARLY_END_URL(), json(403, {})); assert.equal(await run("retry"), null);
    assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); assert.deepEqual(hook.states, {});
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(entry().unresolved, true);
  });
});

describe("최초 명확한 거절", () => {
  for (const code of ["WORK_NOT_STARTED", "WORK_ALREADY_CANCELLED", "WORK_ALREADY_COMPLETED", "EARLY_END_CONTENT_CONFLICT", "EARLY_END_DEADLINE_PASSED", "WORK_STATE_CONFLICT"]) {
    test("최초 409 " + code + " → rejected(미확정 아님), 자동 재전송 없음, 같은 요청 재확인 대상 아님", async () => {
      await render(); fx.on("POST", EARLY_END_URL(), json(409, { code }));
      assert.equal(await run("submit"), null);
      assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.code, code);
      await settle(30); assert.equal(earlyEndCalls(fx).length, 1);
      assert.equal(await run("retry"), null, "거절 건은 같은 요청 재확인 대상 아님");
    });
  }
  test("최초 400(시각 범위) 거절 뒤 새 확인으로 다른 종료 시각 제출 가능", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(400, { code: "INVALID_REQUEST" }));
    await run("submit");
    assert.equal(entry().phase, "rejected");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ effectiveAt: "2026-12-20T04:00:00Z" }, CHANGED)));
    assert.equal((await run("submit", input(CHANGED))).effectiveAt, "2026-12-20T04:00:00Z");
    assert.equal(bodyOf(earlyEndCalls(fx)[1]).actualEndAt, CHANGED.actualEndAt);
  });
  test("최초 POST 401 → 기록 숨김·세션 차단, 같은 고용주 focus 확인 뒤 rejected로 복구, 자동 재전송 없음", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(401, {}));
    await run("submit");
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(entry().phase, "rejected");
    await settle(30); assert.equal(earlyEndCalls(fx).length, 1);
  });
});

describe("이탈·늦은 응답·계정 변경", () => {
  test("CSRF 조회 중(전송 전) blur → 중단, 복귀 뒤 rejected(미확정 아님), POST 없음", async () => {
    await render(); const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    const [p] = await start("submit"); await settle(4);
    await windowEvent("blur");
    assert.equal(await p, null); assert.equal(hook.ready, false);
    csrf.resolve(json(200, CSRF)); await settle();
    await windowEvent("focus");
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected");
    assert.equal(earlyEndCalls(fx).length, 0);
  });
  for (const ev of ["blur", "pagehide", "hidden"]) {
    test("POST 전송 뒤 " + ev + " → 늦은 200 무시, 복귀 시 미확정 보존·자동 POST 없음", async () => {
      await render(); const late = lateIgnoringAbort(); fx.on("POST", EARLY_END_URL(), late.promise);
      const [p] = await start("submit");
      await waitFor(() => earlyEndCalls(fx).length === 1);
      if (ev === "hidden") await hide(); else await windowEvent(ev);
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
      late.resolve(json(200, receiptBody())); await settle();
      assert.equal(await p, null);
      if (ev === "hidden") await show(); else await windowEvent(ev === "pagehide" ? "pageshow" : "focus");
      assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
      await settle(20); assert.equal(earlyEndCalls(fx).length, 1);
    });
  }
  test("문서 숨김 상태에서는 submit·retry 거절", async () => {
    await unresolvedBy503(); visibility = "hidden";
    assert.equal(await run("submit", input({}, 2)), null); assert.equal(await run("retry"), null);
    assert.equal(earlyEndCalls(fx).length, 1);
  });
  test("POST 진행 중 언마운트 → 중단·경고 없음, 늦은 응답 무시", async () => {
    await render(); const late = lateIgnoringAbort(); fx.on("POST", EARLY_END_URL(), late.promise);
    await start("submit"); await waitFor(() => earlyEndCalls(fx).length === 1);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    late.resolve(json(200, receiptBody())); await flush(20);
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, true);
  });
  test("focus 확인 대기 중 차단(오류 아님)·기록 숨김, 200 뒤 그대로 복구", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await run("submit");
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await windowEvent("focus");
    assert.equal(hook.ready, false); assert.equal(hook.sessionError, null); assert.deepEqual(hook.states, {});
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(hook.ready, true); assert.equal(entry().result.changeId, 8001);
  });
  for (const [name, who, status] of [["다른 고용주", OTHER, 200], ["로그아웃", null, 401], ["403", EMPLOYER, 403], ["같은 ID 근로자", { ...EMPLOYER, role: "WORKER" }, 200]]) {
    test("성공 뒤 focus에서 " + name + " 확인 → 결과 숨김, 다음 blur·일시 500으로 해제되지 않고 같은 고용주 200 뒤에만 복구", async () => {
      await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await run("submit");
      if (status === 403) fx.on("GET", ME_URL, json(403, {})); else session = who;
      await windowEvent("focus");
      assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); assert.deepEqual(hook.states, {});
      await windowEvent("blur"); assert.equal(hook.sessionError.sessionChanged, true, "blur로 해제 안 됨");
      session = EMPLOYER; fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
      assert.equal(hook.sessionError.sessionChanged, true, "500으로 해제 안 됨"); assert.deepEqual(hook.states, {});
      await windowEvent("focus");
      assert.equal(hook.ready, true); assert.equal(entry().result.changeId, 8001);
      assert.equal(earlyEndCalls(fx).length, 1);
    });
  }
  test("성공 건 재확인 401 → 인증 새로고침 재마운트: /me 확인 대기 중 숨김, 다른 회원이면 계속 숨김, 같은 고용주 확인 뒤에만 결과 복구", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await run("submit");
    fx.on("POST", EARLY_END_URL(), json(401, {})); await run("retry");
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await render(null); await render(EMPLOYER.id);
    assert.equal(hook.ready, false, "재마운트 확인 대기"); assert.deepEqual(hook.states, {});
    me.resolve(json(200, OTHER)); await settle();
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}, "다른 회원 응답이면 계속 숨김");
    await render(null); await render(EMPLOYER.id);
    assert.equal(hook.ready, true); assert.equal(entry().result.changeId, 8001, "같은 고용주 확인 뒤 복구");
    assert.equal(earlyEndCalls(fx).length, 2, "복구만으로 POST 없음");
  });
  test("회원 ID가 바뀌면 이전 회원 기록 미노출·재확인 불가, 원래 회원으로 돌아오면 복구", async () => {
    await render(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await run("submit");
    session = OTHER; await render(OTHER.id);
    assert.deepEqual(hook.states, {});
    assert.equal(await run("retry"), null);
    session = EMPLOYER; await render(EMPLOYER.id);
    assert.equal(entry().result.changeId, 8001);
    assert.equal(earlyEndCalls(fx).length, 1);
  });
});
