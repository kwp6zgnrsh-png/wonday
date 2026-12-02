// useFarmWorkCancelAll.ts(회원·공고·일정별 날짜 전체 취소 요청 기록) 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, HASH2, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, SCHEDULE2, WEATHER, WORK_DATE2,
  bodyOf, cancelCalls, changeItem, confirmed, keyOf, previewBody, receiptBody } from "./farm-work-cancel-all-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmWorkCancelAll, workCancelAllKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCancelAll.ts");
const { getWorkCancelAllPreview, prepareWorkCancelAll } = await vite.ssrLoadModule("/src/domains/farm/api/farmWorkCancelAllApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmWorkCancelAll(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const KEY = (member = EMPLOYER.id, s = SCHEDULE) => workCancelAllKey(member, POSTING, s);
const entry = (member, s) => hook.states[KEY(member, s)];
async function prepared(body = previewBody(), s = SCHEDULE, input = WEATHER) {
  fx.on("GET", PREVIEW_URL(POSTING, s), json(200, body));
  return prepareWorkCancelAll(await getWorkCancelAllPreview(EMPLOYER.id, POSTING, s), input);
}
async function start(kind, arg) { let p; await act(async () => { p = kind === "retry" ? hook.retry(POSTING, arg ?? SCHEDULE) : hook.submit(arg); }); return [p]; }
async function run(kind, arg) { const [p] = await start(kind, arg); await settle(); return await p; }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
async function unresolvedBy503() {
  await render(); const r = await prepared();
  fx.on("POST", CANCEL_URL(), json(503, {}));
  assert.equal(await run("submit", r), null);
  assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain");
  return r;
}

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
  localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 요청 키·명단·사유 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL에 요청 키·사유 없음");
  for (const line of logs.lines) assert.ok(!/[0-9a-f]{8}-[0-9a-f]{4}-4/i.test(line) && !line.includes(CSRF.token) && !line.includes(WEATHER.reasonDetail), "로그에 키·토큰·사유 없음");
});

describe("성공·같은 요청 재확인", () => {
  test("200 → success 보관, 같은 키 일반 제출은 다시 보내지 않음, 재확인은 최초 키·본문(사유 포함)·200", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    assert.equal((await run("submit", r)).newlyCancelledCount, 2);
    assert.equal(entry().phase, "success"); assert.equal(entry().result.items.length, 2); assert.equal(entry().lastSuccess.notSelectedCount, 1);
    assert.equal(await run("submit", r), null, "성공한 같은 키 일반 제출 무시");
    assert.equal(cancelCalls(fx).length, 1);
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).newlyCancelledCount, 2);
    const [a, b] = cancelCalls(fx);
    assert.equal(keyOf(a), keyOf(b)); assert.deepEqual(bodyOf(a), bodyOf(b));
    assert.equal(bodyOf(b).reasonDetail, WEATHER.reasonDetail);
  });

  test("성공 건 재확인이 409 WORK_CANCELLATION_TARGETS_CHANGED여도 최초 결과 유지", async () => {
    await render(); const r = await prepared();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", r);
    fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_CANCELLATION_TARGETS_CHANGED" }));
    assert.equal(await run("retry"), null);
    assert.equal(entry().phase, "success"); assert.equal(entry().result.newlyCancelledCount, 2); assert.equal(entry().unresolved, false);
  });

  test("이전 성공 뒤 같은 날짜 새 요청(새 키)이 503 → 이전 성공(lastSuccess)은 유지, 현재 요청은 미확정으로 구분", async () => {
    await render();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    const second = await prepared(previewBody({ targetsVersion: HASH2, recruitmentStatus: "PAUSED" }));
    fx.on("POST", CANCEL_URL(), json(503, {}));
    assert.equal(await run("submit", second), null);
    assert.equal(entry().unresolved, true); assert.equal(entry().result, null, "현재 요청 결과는 없음");
    assert.equal(entry().lastSuccess.newlyCancelledCount, 2, "이전 성공 이력 유지");
    assert.notEqual(keyOf(cancelCalls(fx)[1]), keyOf(cancelCalls(fx)[0]));
  });

  test("busy: 전송 중 busy=true, 다른 날짜 제출도 거절, 끝나면 false", async () => {
    await render(); const r = await prepared(); const r2 = await prepared(previewBody({ workScheduleId: SCHEDULE2, workDate: WORK_DATE2 }), SCHEDULE2);
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    const [p] = await start("submit", r);
    await waitFor(() => cancelCalls(fx).length === 1);
    assert.equal(hook.busy, true); assert.equal(entry().phase, "submitting");
    assert.equal(await run("submit", r2), null, "진행 중 다른 날짜 제출 거절");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal((await p).newlyCancelledCount, 2); assert.equal(hook.busy, false);
    assert.equal(cancelCalls(fx).length, 1);
  });
});

describe("결과 미확정", () => {
  for (const [name, reply] of [["503", () => json(503, {})], ["통신 실패", () => new TypeError("Failed to fetch")],
    ["잘못된 성공 응답", () => json(200, receiptBody({ newlyCancelledCount: 5 }))], ["200 뒤 /me 500", () => { fx.on("GET", ME_URL, json(500, {})); return json(200, receiptBody()); }]]) {
    test(name + " → 미확정, 새 요청(새 키) 차단, 재확인은 최초 키·본문", async () => {
      await render(); const r = await prepared();
      fx.on("POST", CANCEL_URL(), reply);
      assert.equal(await run("submit", r), null);
      assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain"); assert.equal(entry().result, null);
      const fresh = await prepared(previewBody({ targetsVersion: HASH2 }), SCHEDULE, { reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: "바뀐 사유" });
      assert.equal(await run("submit", fresh), null, "미확정 중 새 요청 차단");
      assert.equal(cancelCalls(fx).length, 1);
      fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
      assert.equal((await run("retry")).newlyCancelledCount, 2);
      const [a, b] = cancelCalls(fx);
      assert.equal(keyOf(b), keyOf(a)); assert.equal(b.init.body, a.init.body, "최초 사유·확인값 유지");
      assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    });
  }

  // 서버 순서: 고용주 잠금 → 공고 → 일정 → 같은 키 영수증 → REMOVED·상태 → WORK_STATE_CONFLICT(근무 대조) → 확인값 → 조기종료·완료 → 시작
  // 아래 5개 코드는 모두 영수증 조회 뒤에서만 나오므로 해당 키의 미성공을 확정한다.
  for (const code of ["WORK_CANCELLATION_TARGETS_CHANGED", "RECRUITMENT_CANCELLED", "SCHEDULE_NOT_CANCELLABLE", "WORK_ALREADY_STARTED", "WORK_ALREADY_FINISHED"]) {
    test("미확정 → 같은 키 재확인 409 " + code + " → 미확정 해제(rejected), 자동 POST 없음, 새 키로만 다음 요청", async () => {
      const r = await unresolvedBy503();
      fx.on("POST", CANCEL_URL(), json(409, { code }));
      assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected"); assert.equal(entry().error.code, code);
      await settle(30); assert.equal(cancelCalls(fx).length, 2, "자동 POST 없음");
      assert.equal(await run("submit", r), null, "같은 옛 키 재사용 금지");
      const fresh = await prepared(previewBody({ targetsVersion: HASH2 }));
      fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
      assert.equal((await run("submit", fresh)).newlyCancelledCount, 2);
      assert.notEqual(keyOf(cancelCalls(fx)[2]), keyOf(cancelCalls(fx)[0]), "새 키");
      assert.deepEqual(bodyOf(cancelCalls(fx)[2]).expectedTargetsVersion, HASH2);
    });
  }
  const keep = {
    "409 IDEMPOTENCY_KEY_CONFLICT": () => json(409, { code: "IDEMPOTENCY_KEY_CONFLICT" }),
    "409 WORK_STATE_CONFLICT": () => json(409, { code: "WORK_STATE_CONFLICT" }),
    "409 코드 없음": () => json(409, {}),
    "400 INVALID_REQUEST": () => json(400, { code: "INVALID_REQUEST" }),
    "404": () => json(404, { code: "WORK_SCHEDULE_NOT_FOUND" }),
    "415": () => json(415, {}),
    "503 재발": () => json(503, {}),
  };
  for (const [name, reply] of Object.entries(keep)) {
    test("미확정 → 재확인 " + name + " → 미확정 유지(일괄 해제하지 않음), 새 요청 계속 차단", async () => {
      await unresolvedBy503();
      fx.on("POST", CANCEL_URL(), reply);
      assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, true, name); assert.equal(entry().phase, "uncertain");
      const fresh = await prepared(previewBody({ targetsVersion: HASH2 }));
      assert.equal(await run("submit", fresh), null);
    });
  }
  test("미확정 → 재확인의 /me 500·CSRF 실패·CSRF 뒤 /me 401만으로 미확정을 해제하지 않음(POST 없음)", async () => {
    await unresolvedBy503();
    fx.on("GET", ME_URL, json(500, {}));
    assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, json(500, {}));
    assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, () => { session = null; return json(200, CSRF); });
    assert.equal(await run("retry"), null);
    assert.equal(cancelCalls(fx).length, 1, "재확인 POST는 나가지 않음");
    session = EMPLOYER; await windowEvent("focus");
    assert.equal(entry().unresolved, true, "세션 차단 뒤 같은 회원 복구에도 미확정 유지");
  });
  test("미확정 → 재확인 POST 401 → 미확정 유지·세션 차단, 같은 고용주 확인 뒤 복구", async () => {
    await unresolvedBy503();
    fx.on("POST", CANCEL_URL(), json(401, {}));
    assert.equal(await run("retry"), null);
    assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); assert.deepEqual(hook.states, {});
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(entry().unresolved, true);
  });
});

describe("최초 명확한 거절", () => {
  test("최초 409 WORK_CANCELLATION_TARGETS_CHANGED → rejected(미확정 아님), 새 키 요청 가능, 옛 키 재사용 금지", async () => {
    await render(); const r = await prepared();
    fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_CANCELLATION_TARGETS_CHANGED" }));
    assert.equal(await run("submit", r), null);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false);
    assert.equal(await run("submit", r), null, "이미 보낸 키 재사용 안 함");
    const fresh = await prepared(previewBody({ targetsVersion: HASH2, items: [confirmed(1)] }));
    fx.on("POST", CANCEL_URL(), json(200, receiptBody({ items: [changeItem(7001)], alreadyCancelledCount: 0, notSelectedCount: 0 })));
    assert.equal((await run("submit", fresh)).newlyCancelledCount, 1);
  });
  test("최초 409 WORK_STATE_CONFLICT·IDEMPOTENCY_KEY_CONFLICT → 미확정 아님(최초 거절), 새 키 요청 가능", async () => {
    for (const code of ["WORK_STATE_CONFLICT", "IDEMPOTENCY_KEY_CONFLICT"]) {
      if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
      await render(); const r = await prepared();
      fx.on("POST", CANCEL_URL(), json(409, { code }));
      await run("submit", r);
      assert.equal(entry().unresolved, false, code); assert.equal(entry().phase, "rejected");
    }
  });
  test("최초 POST 401 → 세션 차단·정보 숨김, 같은 고용주 focus 확인 뒤 rejected로 복구(자동 POST 없음)", async () => {
    await render(); const r = await prepared();
    fx.on("POST", CANCEL_URL(), json(401, {}));
    await run("submit", r);
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(entry().phase, "rejected");
    assert.equal(cancelCalls(fx).length, 1);
  });
});

describe("이탈·늦은 응답·계정 변경", () => {
  test("CSRF 조회 중(전송 전) blur → 중단, 미확정 아님, 복귀(focus)만으로 POST 없음", async () => {
    await render(); const r = await prepared();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    const [p] = await start("submit", r); await settle(4);
    await windowEvent("blur");
    assert.equal(await p, null);
    assert.equal(hook.ready, false, "이탈 중 변경 차단"); assert.deepEqual(hook.states, {}, "이탈 중 기록 숨김");
    await windowEvent("focus"); await settle(20);
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected", "전송 전 중단은 미확정 아님");
    assert.equal(cancelCalls(fx).length, 0);
  });
  for (const ev of ["blur", "pagehide", "hidden"]) {
    test("POST 전송 뒤 " + ev + " → 미확정 보존(롤백으로 보지 않음), 늦은 200 무시, 복귀만으로 POST 없음", async () => {
      await render(); const r = await prepared();
      const late = lateIgnoringAbort(); fx.on("POST", CANCEL_URL(), late.promise);
      const [p] = await start("submit", r);
      await waitFor(() => cancelCalls(fx).length === 1);
      if (ev === "hidden") await hide(); else await windowEvent(ev);
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
      late.resolve(json(200, receiptBody())); await settle();
      assert.equal(await p, null, "늦은 응답 반영 안 함");
      if (ev === "hidden") await show(); else await windowEvent(ev === "pagehide" ? "pageshow" : "focus");
      await settle(20);
      assert.equal(entry().unresolved, true, "전송 이력은 미확정 보존"); assert.equal(entry().phase, "uncertain"); assert.equal(entry().result, null, "늦은 200은 반영 안 함");
      assert.equal(cancelCalls(fx).length, 1, "복귀만으로 POST 없음");
      assert.equal(hook.ready, true);
    });
  }
  test("문서 숨김 상태에서는 submit·retry 거절", async () => {
    await render(); const r = await prepared();
    visibility = "hidden";
    assert.equal(await run("submit", r), null); assert.equal(await run("retry"), null);
    assert.equal(cancelCalls(fx).length, 0);
  });
  test("POST 진행 중 언마운트 → 경고 없이 중단, 늦은 응답 무시", async () => {
    await render(); const r = await prepared();
    const late = lateIgnoringAbort(); fx.on("POST", CANCEL_URL(), late.promise);
    await start("submit", r);
    await waitFor(() => cancelCalls(fx).length === 1);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    late.resolve(json(200, receiptBody())); await flush(20);
    assert.equal(cancelCalls(fx)[0].signal.aborted, true);
  });
  test("focus 확인 대기 중 ready=false(변경만 차단), 200 뒤 ready·기록 그대로", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await windowEvent("focus");
    assert.equal(hook.ready, false); assert.equal(hook.sessionError, null, "대기는 오류 아님"); assert.deepEqual(hook.states, {});
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(hook.ready, true); assert.equal(entry().result.newlyCancelledCount, 2);
  });
  test("focus /me 500 → 차단·세션 변경 아님, 다음 200 확인 뒤 복구", async () => {
    await render();
    fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
    assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, false);
    await windowEvent("focus"); assert.equal(hook.ready, true);
  });
  for (const [name, who, status] of [["다른 고용주", OTHER, 200], ["로그아웃", null, 401], ["403", EMPLOYER, 403]]) {
    test("성공 뒤 focus에서 " + name + " 확인 → 결과 숨김·세션 변경, 이후 500으로 해제되지 않고 같은 고용주 200 뒤 복구", async () => {
      await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
      if (status === 403) fx.on("GET", ME_URL, json(403, {})); else session = who;
      await windowEvent("focus");
      assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true); assert.deepEqual(hook.states, {});
      session = EMPLOYER; fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
      assert.equal(hook.sessionError.sessionChanged, true, "일시 오류로 확인된 세션 변경을 해제하지 않음");
      await windowEvent("focus");
      assert.equal(hook.ready, true); assert.equal(entry().result.newlyCancelledCount, 2, "같은 고용주 확인 뒤 보관 결과 복구");
      assert.equal(cancelCalls(fx).length, 1);
    });
  }
  for (const status of [401, 403]) test("성공 건 재확인 " + status + " → 명시적 인증 확인 뒤 focus 없이 보관 결과 복구", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    fx.on("POST", CANCEL_URL(), json(status, {}));
    assert.equal(await run("retry"), null);
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    await render(null); await render(EMPLOYER.id);
    assert.equal(hook.ready, true, "새 소유자로 준비됨");
    assert.equal(entry().result, null, "회원 ID 복원만으로는 검증 전 결과를 보여주지 않음"); assert.equal(entry().lastSuccess, null);
    assert.equal(await run("submit", await prepared(previewBody({ targetsVersion: HASH2 }))), null, "숨김 상태의 성공 건 위에 새 요청 금지");
    await act(async () => { hook.restoreVerifiedSession(OTHER); }); await settle();
    assert.equal(entry().result, null, "다른 회원 검증으로는 이전 회원 차단을 풀지 않음");
    await act(async () => { hook.restoreVerifiedSession({ ...EMPLOYER, role: "WORKER" }); }); await settle();
    assert.equal(entry().result, null, "고용주 확인 없이 차단을 풀지 않음");
    await act(async () => { hook.restoreVerifiedSession(EMPLOYER); }); await settle();
    assert.equal(entry().result.newlyCancelledCount, 2, "명시적으로 확인한 같은 고용주 결과 복구");
    assert.equal(cancelCalls(fx).length, 2);
  });

  test("회원 ID가 바뀌면 이전 회원 기록 미노출, 원래 회원으로 돌아오면 복구", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    session = OTHER; await render(OTHER.id);
    assert.deepEqual(hook.states, {});
    assert.equal(await run("retry"), null, "다른 회원은 이전 회원 기록으로 재확인 불가");
    session = EMPLOYER; await render(EMPLOYER.id);
    assert.equal(entry().result.newlyCancelledCount, 2);
    await render(null); assert.deepEqual(hook.states, {}); assert.equal(hook.ready, false);
  });
});

// 검증자 보강(PR #91 피드백 재검증, 2026-12-02): focus 경로 복구 유지, 복구 시 미확정·키·본문 보존, 잘못된 입력 무시.
describe("PR #91 재검증 보강: restoreVerifiedSession과 focus 경로", () => {
  for (const status of [401, 403]) test("성공 건 재확인 " + status + " → 재마운트 없이 focus의 /me(같은 고용주)로도 복구, 다른 회원 /me로는 미복구", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    fx.on("POST", CANCEL_URL(), json(status, {})); assert.equal(await run("retry"), null);
    assert.deepEqual(hook.states, {}); assert.equal(hook.ready, false);
    session = OTHER; await windowEvent("focus");
    assert.deepEqual(hook.states, {}, "다른 회원 확인으로는 이전 고용주 기록 미노출"); assert.equal(hook.ready, false);
    session = EMPLOYER; await windowEvent("focus");
    assert.equal(entry().result.newlyCancelledCount, 2, "focus 경로 복구 유지"); assert.equal(hook.ready, true);
    assert.equal(cancelCalls(fx).length, 2, "복구만으로 POST 없음");
  });

  test("미확정(503) → 재확인 401 → restoreVerifiedSession(같은 고용주) → 미확정·새 제출 금지 유지, 재확인은 최초 키·본문", async () => {
    const r = await unresolvedBy503();
    fx.on("POST", CANCEL_URL(), json(401, {})); assert.equal(await run("retry"), null);
    assert.deepEqual(hook.states, {});
    await act(async () => { hook.restoreVerifiedSession(EMPLOYER); }); await settle();
    assert.equal(entry().unresolved, true, "미확정 유지"); assert.equal(entry().result, null);
    assert.equal(await run("submit", await prepared(previewBody({ targetsVersion: HASH2 }))), null, "미확정 위 새 요청 금지");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).newlyCancelledCount, 2);
    const calls = cancelCalls(fx);
    assert.equal(calls.length, 3);
    assert.equal(keyOf(calls[2]), keyOf(calls[0])); assert.deepEqual(bodyOf(calls[2]), bodyOf(calls[0]));
  });

  test("restoreVerifiedSession: null·id 0·소수 id·숨김 문서는 무시, 화면에 다시 보이면 같은 고용주 호출로 복구", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    fx.on("POST", CANCEL_URL(), json(401, {})); assert.equal(await run("retry"), null);
    for (const m of [null, { ...EMPLOYER, id: 0 }, { ...EMPLOYER, id: 1.5 }]) {
      await act(async () => { hook.restoreVerifiedSession(m); }); await settle();
      assert.deepEqual(hook.states, {}, "무시: " + JSON.stringify(m?.id ?? null)); assert.equal(hook.ready, false);
    }
    visibility = "hidden";
    await act(async () => { hook.restoreVerifiedSession(EMPLOYER); }); await settle();
    assert.deepEqual(hook.states, {}, "숨김 문서에서는 복구 안 함"); assert.equal(hook.ready, false);
    visibility = "visible";
    await act(async () => { hook.restoreVerifiedSession(EMPLOYER); }); await settle();
    assert.equal(entry().result.newlyCancelledCount, 2); assert.equal(hook.ready, true);
    assert.equal(cancelCalls(fx).length, 2);
  });

  test("관찰: blur 상태에서 restoreVerifiedSession(같은 고용주) 호출 시 복구 여부 기록(blur 대조군 포함)", async () => {
    await render(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await run("submit", await prepared());
    await windowEvent("blur");
    assert.equal(hook.ready, false, "대조군: blur는 결과를 숨기고 새 요청을 막음");
    await windowEvent("focus"); assert.equal(entry().result.newlyCancelledCount, 2);
    fx.on("POST", CANCEL_URL(), json(401, {})); assert.equal(await run("retry"), null);
    await windowEvent("blur");
    await act(async () => { hook.restoreVerifiedSession(EMPLOYER); }); await settle();
    process.stdout.write("PR91-OBSERVE hook blur-restore ready=" + hook.ready + " resultVisible=" + !!entry()?.result + String.fromCharCode(10));
    assert.equal(cancelCalls(fx).length, 2, "자동 POST 없음");
  });
});
