// useFarmConditionConfirmation.ts(회원·지원 ID별 재확인 기록) 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다. 실제 브라우저·서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CONFIRM_TIMEOUT, CONFIRM_URL, CSRF_URL, ME_URL, REQUEST, confirmCalls, initialBody, reconfirmBody } from "./farm-condition-confirmation-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmConditionConfirmation, confirmationKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmConditionConfirmation.ts");

const OTHER = { ...WORKER, id: 1002, name: "다른 가상 근로자" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmConditionConfirmation(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = WORKER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const entry = (id = 1, member = WORKER.id) => hook.states[confirmationKey(member, REQUEST(id))];
async function start(kind = "submit", r = REQUEST()) { let p; await act(async () => { p = hook[kind](r); }); return [p]; }
async function run(kind = "submit", r = REQUEST()) { const [p] = await start(kind, r); await settle(); return await p; }
const bodies = () => confirmCalls(fx).map(c => [c.url, JSON.parse(c.init.body).termsVersion]);
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const prepare = async r => { let v; await act(async () => { v = hook.prepareNew(r); }); return v; };
const reset = async r => { await act(async () => { hook.reset(r); }); };

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CONFIRM_TIMEOUT, 15000]); logs = captureConsole(); session = WORKER; visibility = "visible";
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("성공·새 버전", () => {
  test("RECONFIRMATION 200 → success·결과 보존, 같은 버전 재제출은 요청 없음", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    const r = await run();
    assert.equal(r.conditionConfirmation.acknowledgementId, 55);
    assert.equal(entry().phase, "success"); assert.equal(entry().everSent, true);
    assert.equal(await run(), null);
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("성공 뒤 새 조건 버전(3)이 생기면 새 버전으로 다시 제출 가능", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await run();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3, acknowledgementId: 56 })));
    const r = await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(r.conditionConfirmation.confirmedTermsVersion, 3);
    assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
  });
  test("INITIAL_APPLICATION 결과도 success로 보존(새 시각 없음)", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(200, initialBody()));
    await run();
    assert.equal(entry().result.conditionConfirmation.acknowledgedAt, null);
  });
  test("요청 기록은 회원·지원 ID별: 다른 지원 건은 서로 막지 않음(순차)", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(1), json(500, {}));
    await run();
    fx.on("POST", CONFIRM_URL(2), json(200, reconfirmBody(2)));
    await run("submit", REQUEST(2));
    assert.equal(entry(1).unresolved, true); assert.equal(entry(2).phase, "success");
  });
});

describe("중복 클릭·동시 요청", () => {
  test("같은 틱 두 번 제출 → POST 1회", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    let a, b; await act(async () => { a = hook.submit(REQUEST()); b = hook.submit(REQUEST()); });
    await settle();
    assert.equal(await b, null); assert.ok(await a);
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("진행 중에는 다른 지원 건·retry·prepareNew·reset 모두 시작하지 않음", async () => {
    await render();
    const gate = deferred(); fx.on("POST", CONFIRM_URL(), () => gate.promise);
    const [p] = await start();
    await waitFor(() => confirmCalls(fx).length === 1);
    assert.equal(await hook.submit(REQUEST(2)), null);
    assert.equal(await hook.retry(REQUEST()), null);
    assert.equal(await prepare(REQUEST()), false);
    await reset(REQUEST());
    assert.equal(entry().phase, "submitting");
    gate.resolve(json(200, reconfirmBody())); await settle(); await p;
    assert.equal(confirmCalls(fx).length, 1);
  });
});

describe("409·거절", () => {
  test("409 TERMS_VERSION_CONFLICT → rejected, 자동 재전송 없음, reset 뒤 새 버전 제출만 가능", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "TERMS_VERSION_CONFLICT" }));
    await run();
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false);
    await settle(20);
    assert.equal(confirmCalls(fx).length, 1, "자동 재전송 없음");
    await reset(REQUEST());
    assert.equal(entry(), undefined);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
    await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
  });
});

describe("미확정·재확인", () => {
  test("전송 후 5xx → uncertain, 일반 제출 차단, retry는 같은 지원 ID·최초 버전만", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await run();
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null, "미확정 건은 새 버전으로도 제출 불가");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    const r = await run("retry", REQUEST(1, { termsVersion: 3 }));
    assert.ok(r);
    assert.deepEqual(bodies(), [[CONFIRM_URL(1), 2], [CONFIRM_URL(1), 2]], "상세 버전이 바뀌어도 최초 버전 2");
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
  });
  test("기록 없는 건 retry → 요청 없음", async () => {
    await render();
    assert.equal(await run("retry"), null);
    assert.deepEqual(fx.calls, []);
  });
  for (const [name, setup] of [
    ["/me 500", () => fx.on("GET", ME_URL, json(500, {}))],
    ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))],
    ["두 번째 /me 다른 회원", () => { fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, OTHER)); }],
    ["/me 401", () => fx.on("GET", ME_URL, json(401, {}))],
  ]) {
    test("미확정 재확인의 전처리 실패(" + name + ")는 미확정·최초 전송 이력을 지우지 않고 prepareNew·reset으로도 못 지움", async () => {
      await render();
      fx.on("POST", CONFIRM_URL(), () => new TypeError("lost"));
      await run();
      setup();
      assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true); assert.equal(entry().phase, "uncertain");
      assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
      await reset(REQUEST());
      assert.equal(entry().unresolved, true);
      assert.equal(confirmCalls(fx).length, 1, "재확인 POST 미전송");
    });
  }
  test("재확인 POST가 409면 미확정 해제·거절", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(502, {}));
    await run();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "APPLICATION_NOT_PENDING" }));
    await run("retry");
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected");
  });
  test("재확인 중 또 잘못된 성공 응답이면 미확정 유지", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await run();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(9)));
    await run("retry");
    assert.equal(entry().unresolved, true);
  });
});

describe("전송 전 실패와 결과 확인 분리", () => {
  test("전송 전 /me 401 → sessionBlocked·everSent false, retry로 첫 POST 금지, 일반 제출도 차단", async () => {
    await render();
    fx.on("GET", ME_URL, json(401, {}));
    await run();
    assert.equal(entry().sessionBlocked, true); assert.equal(entry().everSent, false); assert.equal(entry().unresolved, false);
    assert.equal(await run("retry"), null);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null);
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("미전송 세션 차단 건은 prepareNew(명시적 새 확인 준비) 뒤에만 최신 버전 첫 POST", async () => {
    await render();
    fx.on("GET", ME_URL, json(401, {}));
    await run();
    await reset(REQUEST());
    assert.ok(entry(), "reset으로 세션 차단 기록을 지우지 않음");
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), true);
    assert.equal(entry(), undefined);
    assert.deepEqual(confirmCalls(fx), [], "준비만으로 요청 없음");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
    await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.deepEqual(bodies(), [[CONFIRM_URL(1), 3]]);
  });
  test("세션 차단이 아닌 전송 전 실패(CSRF 500) → prepareNew 거부, retry 금지, 일반 제출로만 첫 POST", async () => {
    await render();
    fx.on("GET", CSRF_URL, json(500, {}));
    await run();
    assert.equal(entry().phase, "rejected"); assert.equal(entry().sessionBlocked, false); assert.equal(entry().everSent, false);
    assert.equal(await prepare(REQUEST()), false);
    assert.equal(await run("retry"), null);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await run();
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("POST 후 마지막 /me 401 → 미확정+세션 차단+everSent, prepareNew 거부, 같은 회원 재인증 뒤 최초 버전 retry 가능", async () => {
    await render();
    fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(401, {}));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await run();
    assert.equal(entry().unresolved, true); assert.equal(entry().sessionBlocked, true); assert.equal(entry().everSent, true);
    assert.equal(entry().result, null, "성공으로 표시하지 않음");
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
    await render(null); await render(WORKER.id);
    assert.equal(entry().unresolved, true, "같은 회원 재인증 뒤 기록 유지");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await run("retry", REQUEST(1, { termsVersion: 3 }));
    assert.deepEqual(bodies().map(b => b[1]), [2, 2]);
    assert.equal(entry().phase, "success"); assert.equal(entry().sessionBlocked, false);
  });
});

describe("이탈·숨김·회원 변경", () => {
  test("전처리 중 탭 숨김 → 중단, POST 없음, 미전송 거절", async () => {
    await render();
    const gate = deferred(); fx.on("GET", CSRF_URL, () => gate.promise);
    const [p] = await start();
    await hide();
    assert.equal(await p, null);
    gate.resolve(json(200, CSRF)); await settle();
    assert.deepEqual(confirmCalls(fx), []);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().everSent, false); assert.equal(entry().unresolved, false);
  });
  test("숨김 상태에서는 submit·prepareNew를 시작하지 않고 복귀 뒤 가능", async () => {
    await render();
    await hide();
    assert.equal(await run(), null);
    assert.deepEqual(fx.calls, []);
    await show();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    assert.ok(await run());
  });
  test("POST 대기 중 pagehide → 롤백으로 보지 않고 미확정·everSent, 늦은 200은 무시", async () => {
    await render();
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise);
    const [p] = await start();
    await waitFor(() => confirmCalls(fx).length === 1);
    await windowEvent("pagehide");
    late.resolve(json(200, reconfirmBody())); await settle();
    assert.equal(await p, null);
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true);
    assert.equal(entry().result, null, "늦은 응답이 상태를 덮지 않음");
  });
  test("cancel(key) 전처리 중 → 미전송 거절, 다른 키 cancel은 무시", async () => {
    await render();
    const gate = deferred(); fx.on("GET", CSRF_URL, () => gate.promise);
    const [p] = await start();
    await act(async () => { hook.cancel(confirmationKey(WORKER.id, REQUEST(2))); });
    assert.equal(entry().phase, "submitting");
    await act(async () => { hook.cancel(confirmationKey(WORKER.id, REQUEST(1))); });
    assert.equal(await p, null);
    assert.equal(entry().phase, "rejected"); assert.deepEqual(confirmCalls(fx), []);
  });
  test("POST 대기 중 회원 null(재인증) → 요청 중단·미확정, 같은 회원 복귀 뒤 재확인 가능", async () => {
    await render();
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise);
    const [p] = await start();
    await waitFor(() => confirmCalls(fx).length === 1);
    await render(null);
    late.resolve(json(200, reconfirmBody())); await settle(); await p;
    await render(WORKER.id);
    assert.equal(entry().unresolved, true);
  });
  test("다른 회원에게 이전 회원의 결과·미확정 기록이 보이지 않고 제출도 독립", async () => {
    await render();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await run();
    session = OTHER; await render(OTHER.id);
    assert.equal(entry(1, OTHER.id), undefined);
    assert.ok(!Object.keys(hook.states).some(k => k.startsWith(OTHER.id + ":")));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    assert.ok(await run(), "다른 회원은 자기 요청을 새로 보냄");
    session = WORKER; await render(WORKER.id);
    assert.equal(entry(1, WORKER.id).unresolved, true, "원래 회원 기록 유지");
  });
});

describe("POST 인증 거절 뒤 최신 확인창과 이전 이력 보호", () => {
  for (const status of [401, 403]) {
    test("최초 POST " + status + "는 재인증 후 명시적 준비로 최신 버전 확인", async () => {
      await render(); fx.on("POST", CONFIRM_URL(), json(status, {})); await run();
      assert.equal(entry().freshConfirmationRequired, true);
      assert.equal(entry().everSent, true);
      assert.equal(entry().unresolved, false);
      assert.equal(await run("retry"), null);
      await render(null); await render(WORKER.id);
      assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null);
      assert.equal(confirmCalls(fx).length, 1);
      assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), true);
      assert.equal(confirmCalls(fx).length, 1, "준비·재인증만으로 POST 없음");
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
      await run("submit", REQUEST(1, { termsVersion: 3 }));
      assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
    });
    test("이전 미확정의 재확인 POST " + status + "와 전처리 실패도 최초 미확정 유지", async () => {
      await render(); fx.on("POST", CONFIRM_URL(), json(503, {})); await run();
      fx.on("POST", CONFIRM_URL(), json(status, {})); await run("retry", REQUEST(1, { termsVersion: 3 }));
      assert.equal(entry().unresolved, true); assert.equal(entry().freshConfirmationRequired, false);
      assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
      await reset(REQUEST()); assert.equal(entry().unresolved, true);
      fx.on("GET", CSRF_URL, json(500, {})); await run("retry");
      assert.equal(entry().unresolved, true); assert.equal(entry().freshConfirmationRequired, false);
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run("retry", REQUEST(1, { termsVersion: 3 }));
      assert.deepEqual(bodies().map(b => b[1]), [2, 2, 2]);
    });
    test("이전 성공의 재확인 POST " + status + " 반복 거절에도 이력 보존·계정 변경 시 결과 숨김", async () => {
      await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
      for (let i = 0; i < 2; i++) {
        fx.on("POST", CONFIRM_URL(), json(status, {})); await run("retry", REQUEST(1, { termsVersion: 3 }));
        assert.equal(entry().phase, "success"); assert.equal(entry().result, null);
        assert.equal(entry().freshConfirmationRequired, false);
        assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
      }
      session = OTHER; await render(OTHER.id);
      assert.equal(entry(1, OTHER.id), undefined);
      await render(null); session = WORKER; await render(WORKER.id);
      assert.equal(entry().result, null, "재인증만으로 이전 결과를 노출하지 않음");
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run("retry");
      assert.equal(entry().result.conditionConfirmation.acknowledgementId, 55);
      assert.equal(entry().sessionBlocked, false);
      assert.deepEqual(bodies().map(b => b[1]), [2, 2, 2, 2]);
    });
  }
  test("이전 성공 재확인 중 이탈해도 성공 사실을 미확정으로 바꾸지 않음", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    const gate = deferred(); fx.on("POST", CONFIRM_URL(), () => gate.promise);
    const [pending] = await start("retry"); await settle(); await hide();
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    assert.equal(entry().result.conditionConfirmation.acknowledgementId, 55);
    gate.resolve(json(200, reconfirmBody())); await pending; await settle();
  });
  test("다른 기록 reset·prepareNew로 세션 차단된 성공 결과가 다시 노출되지 않음", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    fx.on("POST", CONFIRM_URL(), json(403, {})); await run("retry");
    fx.on("POST", CONFIRM_URL(2), json(404, {})); await run("submit", REQUEST(2)); await reset(REQUEST(2));
    assert.equal(entry().result, null); assert.equal(entry().phase, "success");
    fx.on("GET", ME_URL, json(401, {})); await run("submit", REQUEST(3));
    assert.equal(await prepare(REQUEST(3)), true);
    assert.equal(entry().result, null); assert.equal(entry().freshConfirmationRequired, false);
  });
});

// POST 401/403 재검증 보완(검증자 추가, 2026-12-01): 일반 제출 우회·반복 거절·이전 성공의 전처리 실패.
describe("POST 인증 거절 재검증 보완(검증자)", () => {
  test("이전 미확정의 재확인 POST 403 뒤 일반 submit(새 버전)·prepareNew·reset으로 우회 불가, everSent 유지", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), () => new TypeError("lost")); await run();
    fx.on("POST", CONFIRM_URL(), json(403, {})); await run("retry");
    assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true); assert.equal(entry().freshConfirmationRequired, false);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null);
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
    await reset(REQUEST());
    assert.equal(entry().unresolved, true);
    assert.equal(confirmCalls(fx).length, 2);
  });
  test("최초 거절 뒤 새 확인 준비 → 다시 POST 401이면 다시 최신 확인 필요, retry 금지", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(401, {})); await run();
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), true);
    fx.on("POST", CONFIRM_URL(), json(401, {})); await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().freshConfirmationRequired, true); assert.equal(entry().sessionBlocked, true); assert.equal(entry().unresolved, false);
    assert.equal(await run("retry"), null);
    assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
  });
  test("최초 거절 뒤 새 확인 준비 → 전송 전 /me 401이면 미전송 세션 차단(everSent false·최신 확인 필요 아님)", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(403, {})); await run();
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), true);
    fx.on("GET", ME_URL, json(401, {})); await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().everSent, false); assert.equal(entry().freshConfirmationRequired, false); assert.equal(entry().sessionBlocked, true);
    assert.equal(await run("retry"), null);
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("최초 거절 기록은 reset으로 지워지지 않고 일반 submit도 차단", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(401, {})); await run();
    await reset(REQUEST());
    assert.equal(entry().freshConfirmationRequired, true);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null);
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("이전 성공의 재확인이 전처리 CSRF 500·/me 401로 실패해도 성공 이력 유지, /me 401 동안만 결과 숨김", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    fx.on("GET", CSRF_URL, json(500, {})); await run("retry");
    assert.equal(entry().phase, "success"); assert.equal(entry().result.conditionConfirmation.acknowledgementId, 55, "세션 차단 아님 → 결과 표시 유지");
    fx.on("GET", ME_URL, json(401, {})); await run("retry");
    assert.equal(entry().phase, "success"); assert.equal(entry().result, null, "세션 차단 중 숨김"); assert.equal(entry().freshConfirmationRequired, false);
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run("retry");
    assert.equal(entry().result.conditionConfirmation.acknowledgementId, 55);
    assert.equal(confirmCalls(fx).length, 2, "전처리 실패는 POST 없음");
  });
  test("이전 성공 재확인 POST 대기 중 pagehide → 성공 사실 유지, 중단을 무시한 늦은 401도 덮지 않음", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise);
    const [p] = await start("retry");
    await waitFor(() => confirmCalls(fx).length === 2);
    await windowEvent("pagehide");
    late.resolve(json(401, {})); await settle(); await p;
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false); assert.equal(entry().sessionBlocked, false);
    assert.equal(entry().result.conditionConfirmation.acknowledgementId, 55);
  });
});

describe("PR #85: 마지막 성공과 새 버전 요청 분리", () => {
  for (const failureKind of ["409", "401", "이탈"]) {
    test("버전 2 성공 뒤 버전 3 " + failureKind + "에도 마지막 성공 보존", async () => {
      await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
      const prior = entry().lastSuccess;
      const request3 = REQUEST(1, { termsVersion: 3 });
      if (failureKind === "이탈") {
        const gate = deferred(); fx.on("POST", CONFIRM_URL(), () => gate.promise);
        const [pending] = await start("submit", request3); await settle(); await hide();
        assert.equal(entry().unresolved, true, "새 버전의 미확정은 이전 성공으로 덮지 않음");
        gate.resolve(json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
        await pending; await settle();
      } else {
        fx.on("POST", CONFIRM_URL(), json(Number(failureKind), { code: "WORK_STATE_CONFLICT" }));
        await run("submit", request3);
      }
      assert.equal(entry().request.termsVersion, 3);
      assert.equal(entry().result, null, "새 요청 결과와 이전 성공 분리");
      if (failureKind === "401") {
        assert.equal(entry().lastSuccess, null, "세션 차단 중 이전 성공도 숨김");
        session = OTHER; await render(OTHER.id); assert.equal(entry(1, OTHER.id), undefined);
        await render(null); session = WORKER; await render(WORKER.id);
        assert.equal(entry().lastSuccess, null);
        assert.equal(await prepare(request3), true);
        assert.deepEqual(entry().lastSuccess, prior, "동일 회원의 명시적 새 확인 준비 뒤 이전 성공 보존");
      } else {
        assert.deepEqual(entry().lastSuccess, prior);
        assert.equal(entry().lastSuccess.conditionConfirmation.confirmedTermsVersion, 2);
        if (failureKind === "409") {
          await reset(request3);
          assert.equal(entry().phase, "idle"); assert.deepEqual(entry().lastSuccess, prior);
        }
      }
      assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
    });
  }
  test("선행 미확정 뒤 WORK_STATE_CONFLICT는 최초 미확정을 지우지 않음", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(503, {})); await run();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await run("retry");
    assert.equal(entry().unresolved, true); assert.equal(entry().error.code, "WORK_STATE_CONFLICT");
    await reset(REQUEST()); assert.equal(entry().unresolved, true);
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), false);
    assert.deepEqual(bodies().map(b => b[1]), [2, 2]);
  });
});

// PR #85 재검증 보완(검증자 추가, 2026-12-02): 새 버전 미확정의 재확인 버전, 전송 전 실패, 다른 기록 정리, 충돌 뒤 일반 제출.
describe("PR #85 재검증 보완(검증자)", () => {
  test("버전 2 성공 뒤 버전 3 POST 500 → 버전 3 미확정, 재확인은 버전 3 원요청으로만, 성공 뒤 마지막 성공이 버전 3", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    fx.on("POST", CONFIRM_URL(), json(500, {})); await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true); assert.equal(entry().result, null, "이전 성공으로 새 미확정을 성공 처리하지 않음");
    assert.equal(entry().lastSuccess.conditionConfirmation.confirmedTermsVersion, 2);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 4 })), null, "미확정 중 새 제출 불가");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3, acknowledgementId: 56 })));
    await run("retry", REQUEST(1, { termsVersion: 4 }));
    assert.deepEqual(bodies().map(b => b[1]), [2, 3, 3]);
    assert.equal(entry().lastSuccess.conditionConfirmation.confirmedTermsVersion, 3);
  });
  test("버전 2 성공 뒤 버전 3 전송 전 /me 401 → 차단 중 마지막 성공 숨김, 재인증만으로는 숨김 유지, prepareNew 뒤 idle로 버전 2 보존", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    fx.on("GET", ME_URL, json(401, {})); await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().sessionBlocked, true); assert.equal(entry().everSent, false); assert.equal(entry().lastSuccess, null);
    await render(null); await render(WORKER.id);
    assert.equal(entry().lastSuccess, null);
    assert.equal(await prepare(REQUEST(1, { termsVersion: 3 })), true);
    assert.equal(entry().phase, "idle"); assert.equal(entry().lastSuccess.conditionConfirmation.confirmedTermsVersion, 2);
    assert.equal(await run("retry"), null, "idle 기록은 결과 확인 POST 대상이 아님");
    assert.deepEqual(bodies().map(b => b[1]), [2]);
  });
  test("다른 지원 건의 reset·prepareNew가 차단된 기록의 result·lastSuccess를 다시 노출하지 않음", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run();
    fx.on("POST", CONFIRM_URL(), json(401, {})); await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().lastSuccess, null);
    fx.on("POST", CONFIRM_URL(2), json(409, { code: "TERMS_VERSION_CONFLICT" })); await run("submit", REQUEST(2)); await reset(REQUEST(2));
    assert.equal(entry().result, null); assert.equal(entry().lastSuccess, null);
    fx.on("GET", ME_URL, json(401, {})); await run("submit", REQUEST(3));
    assert.equal(await prepare(REQUEST(3)), true);
    assert.equal(entry().result, null); assert.equal(entry().lastSuccess, null);
  });
  test("최초 WORK_STATE_CONFLICT → 거절(미확정 아님), retry 금지, reset 뒤 새 제출만 가능", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await run();
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.equal(entry().freshConfirmationRequired, false);
    await settle(20);
    assert.equal(confirmCalls(fx).length, 1, "자동 재전송 없음");
    await reset(REQUEST());
    assert.equal(entry(), undefined, "이전 성공이 없으면 기록 제거");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
    await run("submit", REQUEST(1, { termsVersion: 3 }));
    assert.deepEqual(bodies().map(b => b[1]), [2, 3]);
  });
  test("선행 미확정 뒤 WORK_STATE_CONFLICT → 일반 제출(새 버전)로도 우회 불가, 최초 버전 재확인 유지", async () => {
    await render(); fx.on("POST", CONFIRM_URL(), () => new TypeError("lost")); await run();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await run("retry", REQUEST(1, { termsVersion: 3 }));
    assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 3 })), null);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await run("retry", REQUEST(1, { termsVersion: 3 }));
    assert.deepEqual(bodies().map(b => b[1]), [2, 2, 2]);
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "success");
  });
});
