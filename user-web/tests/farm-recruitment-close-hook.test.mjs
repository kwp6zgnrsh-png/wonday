// useFarmRecruitmentClose.ts(회원·공고·일정별 모집 마감 요청 기록) 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CLOSE_TIMEOUT, CLOSE_URL, CSRF_URL, HASH2, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, SCHEDULE2, WORK_DATE2,
  bodyOf, closeCalls, flow, keyOf, previewBody, receiptBody } from "./farm-recruitment-close-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmRecruitmentClose, recruitmentCloseKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmRecruitmentClose.ts");
const { getRecruitmentClosePreview, prepareRecruitmentClose } = await vite.ssrLoadModule("/src/domains/farm/api/farmRecruitmentCloseApi.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmRecruitmentClose(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const KEY = (member = EMPLOYER.id, s = SCHEDULE) => recruitmentCloseKey(member, POSTING, s);
const entry = (member, s) => hook.states[KEY(member, s)];
// 실제 preview 응답 → prepareRecruitmentClose로 만든 요청(UUID v4 키 자동 생성)
async function prepared(body = previewBody(), s = SCHEDULE) {
  fx.on("GET", PREVIEW_URL(POSTING, s), json(200, body));
  return prepareRecruitmentClose(await getRecruitmentClosePreview(EMPLOYER.id, POSTING, s));
}
async function start(kind, arg) { let p; await act(async () => { p = kind === "retry" ? hook.retry(POSTING, arg ?? SCHEDULE) : hook.submit(arg); }); return [p]; }
async function run(kind, arg) { const [p] = await start(kind, arg); await settle(); return await p; }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CLOSE_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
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
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 요청 키·명단 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL에 요청 키·명단 없음");
  for (const line of logs.lines) assert.ok(!/[0-9a-f]{8}-[0-9a-f]{4}-4/i.test(line) && !line.includes(CSRF.token), "로그에 키·토큰 없음");
});

describe("성공·같은 요청 재확인", () => {
  test("200 → success, result·lastSuccess 보관, 같은 요청 일반 제출은 다시 보내지 않음, 재확인은 최초 키·본문", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    const result = await run("submit", r);
    assert.equal(result.closureId, 9001);
    assert.equal(entry().phase, "success"); assert.equal(entry().result.closureId, 9001); assert.equal(entry().lastSuccess.closureId, 9001);
    assert.equal(await run("submit", r), null, "성공한 같은 키의 일반 제출 무시");
    assert.equal(closeCalls(fx).length, 1);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).closureId, 9001);
    const [a, b] = closeCalls(fx);
    assert.equal(keyOf(a), keyOf(b)); assert.deepEqual(bodyOf(a), bodyOf(b));
  });

  test("성공 건 재확인 중 503(미확정)이 나도 기존 성공 유지(미확정으로 바꾸지 않음)", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r);
    fx.on("POST", CLOSE_URL(), json(503, {}));
    assert.equal(await run("retry"), null);
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    assert.equal(entry().result.closureId, 9001); assert.equal(entry().lastSuccess.closureId, 9001);
    assert.ok(entry().error.outcomeUnknown);
  });

  test("재개·모집 취소 이후 과거 성공 키 재확인: 서버가 돌려준 최초 결과를 당시 스냅샷으로 검증해 표시", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r);
    // 서버는 같은 키에 저장된 최초 응답을 돌려준다(현재 상태가 REMOVED여도). 프런트는 요청 당시 인원으로 대조한다.
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).notSelectedCount, 1);
    assert.deepEqual(bodyOf(closeCalls(fx)[1]), { expectedTargetsVersion: r.expectedTargetsVersion });
    // 최초 결과와 다른 인원(현재 화면 집계 등)이면 받아들이지 않는다.
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ notSelectedCount: 0 })));
    assert.equal(await run("retry"), null);
    assert.equal(entry().result.notSelectedCount, 1, "기존 성공 결과 유지");
  });
});

describe("중복 클릭·여러 날짜 동시 쓰기", () => {
  test("같은 틱 두 번 제출 → POST 1회, busy", async () => {
    await render();
    const r = await prepared();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    let first, second;
    await act(async () => { first = hook.submit(r); second = hook.submit(r); });
    await settle();
    assert.equal(await second, null);
    assert.equal(hook.busy, true); assert.equal(entry().phase, "submitting");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal((await first).closureId, 9001);
    assert.equal(closeCalls(fx).length, 1); assert.equal(hook.busy, false);
  });

  test("한 날짜 마감 진행 중 다른 날짜 제출 → 무시(동시 쓰기 없음)", async () => {
    await render();
    const r1 = await prepared();
    const r2 = await prepared(previewBody({ workScheduleId: SCHEDULE2, workDate: WORK_DATE2, targetsVersion: HASH2 }), SCHEDULE2);
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    const [p1] = await start("submit", r1); await settle();
    assert.equal(await run("submit", r2), null);
    assert.equal(entry(undefined, SCHEDULE2), undefined);
    reply.resolve(json(200, receiptBody())); await settle(); await p1;
    assert.deepEqual(closeCalls(fx).map(c => c.url), [CLOSE_URL()]);
  });
});

describe("명확한 거절과 새 준비", () => {
  test("409 TARGETS_CHANGED → rejected·미확정 아님, 자동 POST·자동 키 변경 없음, 새 preview 키로만 다음 POST", async () => {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" }));
    assert.equal(await run("submit", r1), null);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.code, "TARGETS_CHANGED");
    await settle(30);
    assert.equal(closeCalls(fx).length, 1, "자동 재전송 없음");
    assert.equal(await run("submit", r1), null, "이미 보낸 키를 일반 제출로 다시 쓰지 않음");
    assert.equal(await run("retry"), null, "미확정·성공이 아니면 재확인 경로 없음");
    assert.equal(closeCalls(fx).length, 1);
    const r2 = await prepared(previewBody({ targetsVersion: HASH2 }));
    assert.notEqual(r2.idempotencyKey, r1.idempotencyKey);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("submit", r2)).closureId, 9001);
    assert.equal(keyOf(closeCalls(fx)[1]), r2.idempotencyKey);
    assert.deepEqual(bodyOf(closeCalls(fx)[1]), { expectedTargetsVersion: HASH2 }, "새 명단 확인값");
  });

  test("최초 POST 401 → 세션 차단(ready false·sessionError), 미확정 아님 → 같은 고용주 재확인 뒤 새 준비 요청만 전송", async () => {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), json(401, {}));
    assert.equal(await run("submit", r1), null);
    assert.equal(hook.ready, false); assert.ok(hook.sessionError);
    assert.deepEqual(hook.states, {}, "차단 중 기록 비노출");
    await windowEvent("focus");
    assert.equal(hook.ready, true);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false);
    assert.equal(closeCalls(fx).length, 1, "재인증만으로 POST 없음");
    const r2 = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("submit", r2)).closureId, 9001);
    assert.equal(entry().result.closureId, 9001, "같은 회원이 새로 확인한 성공은 표시");
  });
});

describe("결과 미확정", () => {
  for (const [name, reply] of [["503", () => json(503, {})], ["통신 오류", () => new TypeError("network")], ["잘못된 성공 응답", () => json(200, receiptBody({ notSelectedCount: 5 }))]]) {
    test("POST " + name + " → uncertain, 새 키 제출로 우회 불가, 같은 키·본문 재확인만", async () => {
      await render();
      const r1 = await prepared();
      fx.on("POST", CLOSE_URL(), reply());
      assert.equal(await run("submit", r1), null);
      assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
      const r2 = await prepared(previewBody({ targetsVersion: HASH2 }));
      assert.equal(await run("submit", r2), null, "새 키 준비·새 제출로 미확정 우회 불가");
      assert.equal(closeCalls(fx).length, 1);
      fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
      assert.equal((await run("retry")).closureId, 9001);
      assert.equal(keyOf(closeCalls(fx)[1]), r1.idempotencyKey); assert.deepEqual(bodyOf(closeCalls(fx)[1]), bodyOf(closeCalls(fx)[0]));
      assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    });
  }

  test("성공 응답 뒤 /me 실패 → 미확정 + 세션 차단, 같은 회원 재확인 뒤 같은 키 재확인으로 해소", async () => {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), () => { session = null; return json(200, receiptBody()); });
    assert.equal(await run("submit", r1), null);
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
    session = EMPLOYER; await windowEvent("focus");
    assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).closureId, 9001);
    assert.equal(keyOf(closeCalls(fx)[1]), r1.idempotencyKey);
  });

  test("재확인의 /me 401·CSRF 실패·POST 401·403·409가 선행 미확정을 지우지 않음, 최초 키·본문·당시 인원 유지", async () => {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await run("submit", r1);
    const failures = [
      () => fx.on("GET", ME_URL, json(401, {})),
      () => fx.on("GET", CSRF_URL, json(500, {})),
      () => fx.on("POST", CLOSE_URL(), json(401, {})),
      () => fx.on("POST", CLOSE_URL(), json(403, { code: "EMPLOYER_ROLE_REQUIRED" })),
      () => fx.on("POST", CLOSE_URL(), json(409, { code: "IDEMPOTENCY_KEY_CONFLICT" })),
    ];
    for (const failure of failures) {
      failure();
      assert.equal(await run("retry"), null);
      if (!hook.ready) await windowEvent("focus");
      assert.equal(hook.ready, true);
      assert.equal(entry().unresolved, true, "미확정 유지"); assert.equal(entry().phase, "uncertain"); assert.equal(entry().result, null);
      assert.equal(await run("submit", await prepared(previewBody({ targetsVersion: HASH2 }))), null, "새 키로 우회 불가");
    }
    for (const call of closeCalls(fx)) { assert.equal(keyOf(call), r1.idempotencyKey); assert.deepEqual(bodyOf(call), { expectedTargetsVersion: r1.expectedTargetsVersion }); }
    // 최초 스냅샷(확정 2·대기 1)으로 대조: 당시와 다른 미선정 인원은 미확정 유지
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ notSelectedCount: 0 })));
    assert.equal(await run("retry"), null); assert.equal(entry().unresolved, true);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).notSelectedCount, 1);
  });
});

describe("이전 성공과 새 요청 분리", () => {
  async function succeededThenReopened() {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r1);
    // 재개된 뒤 새 명단으로 새 마감 요청을 준비한다(서버 상태가 다시 OPEN).
    return prepared(previewBody({ targetsVersion: HASH2, items: [] }));
  }

  test("이전 성공 뒤 새 요청 503 → 새 요청은 미확정(성공으로 덮지 않음), 이전 성공은 lastSuccess로 보존", async () => {
    const r2 = await succeededThenReopened();
    fx.on("POST", CLOSE_URL(), json(503, {}));
    assert.equal(await run("submit", r2), null);
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true);
    assert.equal(entry().result, null, "현재 요청 결과 없음");
    assert.equal(entry().lastSuccess.closureId, 9001, "이전 성공 보존");
    assert.equal(entry().request.idempotencyKey, r2.idempotencyKey);
    // 재확인은 새 요청(r2)의 키·본문으로만
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ closureId: 9002, confirmedCount: 0, notSelectedCount: 0 })));
    assert.equal((await run("retry")).closureId, 9002);
    assert.equal(keyOf(closeCalls(fx)[2]), r2.idempotencyKey); assert.deepEqual(bodyOf(closeCalls(fx)[2]), { expectedTargetsVersion: HASH2 });
    assert.equal(entry().lastSuccess.closureId, 9002);
  });

  test("이전 성공 뒤 새 요청 409·전송 중 이탈 → 이전 성공 유지, 현재 요청 상태는 별도", async () => {
    let r2 = await succeededThenReopened();
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" }));
    await run("submit", r2);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().result, null); assert.equal(entry().lastSuccess.closureId, 9001);
    r2 = await prepared(previewBody({ targetsVersion: HASH2, items: [] }));
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    await start("submit", r2); await waitFor(() => closeCalls(fx).length === 3);
    await hide();
    assert.equal(hook.ready, false); assert.deepEqual(hook.states, {}, "숨김 중 이전 성공·현재 요청 모두 비노출");
    await show();
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true, "보낸 요청은 롤백으로 보지 않음");
    assert.equal(entry().lastSuccess.closureId, 9001, "이전 성공 유지"); assert.equal(entry().result, null);
  });
});

describe("이탈·계정 변경", () => {
  test("전처리(/me) 중 visibilitychange hidden → POST 없음, 미확정 아님, 늦은 /me 응답 뒤에도 POST 없음", async () => {
    await render();
    const r = await prepared();
    const late = lateIgnoringAbort(); fx.on("GET", ME_URL, late.promise);
    await start("submit", r); await settle(4);
    await hide();
    late.resolve(json(200, EMPLOYER)); await settle(20);
    assert.equal(closeCalls(fx).length, 0);
    await show();
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().error.outcomeUnknown, false);
  });

  for (const event of ["blur", "pagehide"]) {
    test(event + ": CSRF 대기 중 이탈 → POST 없음, 화면 차단 → focus·pageshow 뒤 /me 확인으로 복귀", async () => {
      await render();
      const r = await prepared();
      const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
      await start("submit", r); await settle(4);
      await windowEvent(event);
      assert.equal(hook.ready, false); assert.deepEqual(hook.states, {});
      csrf.resolve(json(200, CSRF)); await settle(20);
      assert.equal(closeCalls(fx).length, 0);
      const mark = fx.calls.length;
      await windowEvent(event === "blur" ? "focus" : "pageshow");
      assert.deepEqual(flow({ calls: fx.calls.slice(mark) }), ["me"], "복귀 시 동일 고용주 확인만, 자동 POST 없음");
      assert.equal(hook.ready, true); assert.equal(entry().phase, "rejected");
    });
  }

  test("POST 전송 뒤 pagehide → 미확정, 늦은 200 응답이 숨긴 상태를 성공으로 덮지 않음", async () => {
    await render();
    const r = await prepared();
    const late = lateIgnoringAbort(); fx.on("POST", CLOSE_URL(), late.promise);
    await start("submit", r); await waitFor(() => closeCalls(fx).length === 1);
    await windowEvent("pagehide");
    late.resolve(json(200, receiptBody())); await settle(20);
    await windowEvent("pageshow");
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().result, null);
  });

  test("복귀 /me가 다른 고용주면 차단 유지(sessionError), 이전 기록 비노출", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r);
    await windowEvent("blur"); session = OTHER; await windowEvent("focus");
    assert.equal(hook.ready, false); assert.ok(hook.sessionError); assert.deepEqual(hook.states, {});
  });

  test("로그아웃(null)·다른 회원 훅에는 이전 회원의 성공·미확정 기록이 보이지 않음, 같은 회원 복귀 시 다시 보임", async () => {
    await render();
    const r1 = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r1);
    const r2 = await prepared(previewBody({ workScheduleId: SCHEDULE2, workDate: WORK_DATE2, targetsVersion: HASH2 }), SCHEDULE2);
    fx.on("POST", CLOSE_URL(POSTING, SCHEDULE2), json(503, {}));
    await run("submit", r2);
    assert.equal(Object.keys(hook.states).length, 2);
    await render(null);
    assert.deepEqual(hook.states, {}); assert.equal(hook.ready, false);
    assert.equal(await run("retry"), null);
    session = OTHER; await render(OTHER.id);
    assert.deepEqual(hook.states, {}, "다른 회원에게 이전 회원 기록 없음");
    assert.equal(await run("retry"), null); assert.equal(hook.busy, false);
    session = EMPLOYER; await render(EMPLOYER.id);
    assert.equal(entry().result.closureId, 9001); assert.equal(entry(undefined, SCHEDULE2).unresolved, true);
    assert.equal(closeCalls(fx).length, 2, "재진입만으로 POST 없음");
  });

  test("세션 차단 중 성공 건 재확인 401 → result·lastSuccess 모두 숨김, 같은 회원의 같은 키 재확인 성공 뒤에만 표시", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await run("submit", r);
    fx.on("POST", CLOSE_URL(), json(401, {}));
    await run("retry");
    await windowEvent("focus");
    assert.equal(hook.ready, true);
    assert.equal(entry().result, null); assert.equal(entry().lastSuccess, null, "차단 기록의 이전 성공도 숨김");
    assert.equal(entry().phase, "success", "내부 성공 이력은 유지(재확인 경로)");
    assert.equal(await run("submit", await prepared(previewBody({ targetsVersion: HASH2 }))), null, "차단된 성공 건은 새 제출로 덮지 않음");
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).closureId, 9001);
    assert.equal(entry().result.closureId, 9001); assert.equal(entry().lastSuccess.closureId, 9001);
  });

  test("숨김 상태(visibilityState hidden)·회원 없음에서는 제출하지 않음", async () => {
    await render();
    const r = await prepared();
    visibility = "hidden";
    assert.equal(await run("submit", r), null);
    visibility = "visible";
    await render(null);
    assert.equal(await run("submit", r), null);
    assert.equal(closeCalls(fx).length, 0);
  });

  test("POST 대기 중 20초 제한 → 미확정", async () => {
    await render();
    const r = await prepared();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    await start("submit", r); await waitFor(() => closeCalls(fx).length === 1);
    await act(async () => { clock.fire(CLOSE_TIMEOUT); }); await settle();
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true);
  });
});

// D-1 재검증 보완(검증자 추가, 2026-12-02): 포커스 복귀 확인 결과의 분류와 유지
describe("D-1 재검증 보완: 포커스 복귀 확인 분류", () => {
  test("/me 500(일시적) → ready false·세션 변경 아님, 기록 유지 → 다음 200에서 복구", async () => {
    await render();
    const r = await prepared();
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await run("submit", r);
    fx.on("GET", ME_URL, json(500, {}));
    await windowEvent("focus");
    assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, false);
    await windowEvent("focus");
    assert.equal(hook.ready, true); assert.equal(hook.sessionError, null);
    assert.equal(entry().unresolved, true, "미확정 기록 유지");
  });

  for (const status of [401, 403]) {
    test("/me " + status + " → 확인된 세션 변경, 이후 blur·hidden·500에도 유지, 같은 고용주 200 뒤에만 해제", async () => {
      await render();
      fx.on("GET", ME_URL, json(status, {}));
      await windowEvent("focus");
      assert.equal(hook.ready, false); assert.equal(hook.sessionError.sessionChanged, true);
      await windowEvent("blur");
      assert.equal(hook.sessionError.sessionChanged, true, "blur가 확인된 변경을 지우지 않음");
      await hide(); visibility = "visible";
      assert.equal(hook.sessionError.sessionChanged, true, "hidden이 확인된 변경을 지우지 않음");
      fx.on("GET", ME_URL, json(500, {}));
      await windowEvent("focus");
      assert.equal(hook.sessionError.sessionChanged, true, "일시적 500이 확인된 변경을 덮지 않음");
      session = OTHER; await windowEvent("focus");
      assert.equal(hook.ready, false, "다른 고용주 확인으로 해제하지 않음");
      session = EMPLOYER; await windowEvent("focus");
      assert.equal(hook.ready, true); assert.equal(hook.sessionError, null);
    });
  }
});

describe("PR 리뷰: 명단 변경으로 미확정 해소", () => {
  test("미확정 → 같은 키 TARGETS_CHANGED → 새 명단·새 키로 제출", async () => {
    await render();
    const first = await prepared();
    fx.on("POST", CLOSE_URL(), json(503, {})); await run("submit", first);
    assert.equal(entry().unresolved, true);
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" })); await run("retry");
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected");
    assert.equal(keyOf(closeCalls(fx)[1]), first.idempotencyKey);
    assert.equal(await run("retry"), null);
    const next = await prepared(previewBody({ targetsVersion: HASH2 }));
    assert.equal(closeCalls(fx).length, 2, "조회만으로 POST 없음");
    fx.on("POST", CLOSE_URL(), json(200, receiptBody())); await run("submit", next);
    assert.equal(entry().phase, "success");
    assert.notEqual(keyOf(closeCalls(fx)[2]), first.idempotencyKey);
    assert.deepEqual(bodyOf(closeCalls(fx)[2]), { expectedTargetsVersion: HASH2 });
  });
});

// PR 피드백 재검증 보완(검증자 추가, 2026-12-02): 미확정 재확인에서 TARGETS_CHANGED만 미성공 확정으로 보고, 그 밖의 거절은 미확정을 유지한다.
describe("PR 피드백 재검증 보완: TARGETS_CHANGED 외 재확인 거절", () => {
  for (const [status, code] of [[409, "WORK_STATE_CONFLICT"], [409, "RECRUITMENT_CANCELLED"], [409, "RECRUITMENT_CLOSE_NOT_ALLOWED"], [404, "WORK_SCHEDULE_NOT_FOUND"], [400, "INVALID_REQUEST"], [409, null]]) {
    test("미확정 재확인 " + status + " " + code + " → 미확정 유지, 새 키 제출 차단", async () => {
      await render();
      const first = await prepared();
      fx.on("POST", CLOSE_URL(), json(503, {})); await run("submit", first);
      fx.on("POST", CLOSE_URL(), json(status, code ? { code } : {})); await run("retry");
      assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain");
      assert.equal(await run("submit", await prepared(previewBody({ targetsVersion: HASH2 }))), null);
      assert.equal(closeCalls(fx).length, 2);
      assert.ok(closeCalls(fx).every(c => keyOf(c) === first.idempotencyKey));
    });
  }

  test("성공 건의 재확인이 TARGETS_CHANGED를 받아도 기존 성공 결과 유지", async () => {
    await render();
    const first = await prepared();
    fx.on("POST", CLOSE_URL(), json(200, receiptBody())); await run("submit", first);
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" })); await run("retry");
    assert.equal(entry().phase, "success"); assert.equal(entry().result.closureId, 9001); assert.equal(entry().lastSuccess.closureId, 9001);
  });

  test("미확정 재확인 TARGETS_CHANGED 뒤에도 자동 POST 없음, 이전 키 재사용 일반 제출 거절", async () => {
    await render();
    const first = await prepared();
    fx.on("POST", CLOSE_URL(), json(503, {})); await run("submit", first);
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" })); await run("retry");
    await settle(30);
    assert.equal(closeCalls(fx).length, 2, "자동 재전송 없음");
    assert.equal(await run("submit", first), null, "이미 보낸 키로 새 제출 불가");
    assert.equal(closeCalls(fx).length, 2);
  });
});
