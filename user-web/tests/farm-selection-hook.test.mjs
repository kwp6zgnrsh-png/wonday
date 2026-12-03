// useFarmSelection.ts(회원·공고·일정·지원 ID별 선정 기록) 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저·서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CSRF_URL, ME_URL, REQUEST, SELECT_TIMEOUT, SELECT_URL, receiptBody, selectCalls } from "./farm-selection-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmSelection, selectionKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSelection.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId }) { hook = useFarmSelection(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const KEY = (n = 1, member = EMPLOYER.id) => selectionKey(member, REQUEST(n));
const entry = (n = 1, member) => hook.states[KEY(n, member)];
// submit/retry의 Promise를 배열로 감싸 반환(대기 중 상태를 보려고 완료까지 기다리지 않음)
async function start(kind = "submit", r = REQUEST()) { let p; await act(async () => { p = hook[kind](r); }); return [p]; }
async function run(kind = "submit", r = REQUEST()) { const [p] = await start(kind, r); await settle(); return await p; }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function show() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([SELECT_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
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

describe("성공·기존 결과", () => {
  test("신규 201 → success·결과 보관, 같은 건 일반 제출은 다시 보내지 않음, 결과 확인(retry)은 최초 요청으로 200 기존 결과", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    const result = await run();
    assert.equal(result.httpStatus, 201);
    assert.equal(entry().phase, "success"); assert.equal(entry().result.assignmentId, 7001);
    assert.equal(await run("submit"), null, "성공한 건은 일반 제출 무시");
    assert.equal(selectCalls(fx).length, 1);
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    const again = await run("retry", REQUEST(1, { termsVersion: 9 }));
    assert.equal(again.httpStatus, 200);
    assert.deepEqual(JSON.parse(selectCalls(fx)[1].init.body), { termsVersion: 1 }, "최초 요청 버전");
    assert.equal(entry().phase, "success"); assert.equal(entry().result.httpStatus, 200);
  });
  test("결과 확인 중 미확정이 나도 기존 성공 결과는 유지(미확정으로 바꾸지 않음)", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await run();
    fx.on("POST", SELECT_URL(), json(503, {}));
    assert.equal(await run("retry"), null);
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
    assert.equal(entry().result.assignmentId, 7001); assert.ok(entry().error.outcomeUnknown);
  });
});

describe("중복 클릭·동시 요청", () => {
  test("같은 틱 두 번 제출 → POST 1회", async () => {
    await render();
    const reply = deferred(); fx.on("POST", SELECT_URL(), reply.promise);
    let a, b; await act(async () => { a = hook.submit(REQUEST()); b = hook.submit(REQUEST()); });
    await waitFor(() => selectCalls(fx).length === 1);
    assert.equal(entry().phase, "submitting");
    reply.resolve(json(201, receiptBody())); await settle();
    assert.equal((await a).httpStatus, 201); assert.equal(await b, null);
    assert.equal(selectCalls(fx).length, 1);
  });
  test("한 건 진행 중에는 다른 지원자 선정도 시작하지 않음", async () => {
    await render();
    const reply = deferred(); fx.on("POST", SELECT_URL(), reply.promise);
    const [a] = await start();
    await waitFor(() => selectCalls(fx).length === 1);
    assert.equal(await run("submit", REQUEST(2)), null);
    assert.equal(entry(2), undefined);
    reply.resolve(json(201, receiptBody())); await settle(); await a;
    assert.equal(selectCalls(fx).length, 1);
  });
});

describe("확정 거절(409 등)", () => {
  test("409 → rejected·안내, 자동 재전송 없음, reset 뒤에만 새로 제출 가능", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(409, { code: "CAPACITY_FULL" }));
    assert.equal(await run(), null);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false); assert.match(entry().error.message, /정원이 찼어요/);
    assert.equal(selectCalls(fx).length, 1);
    await act(async () => { hook.reset(REQUEST()); });
    assert.equal(entry(), undefined);
    assert.equal(selectCalls(fx).length, 1, "reset은 요청하지 않음");
  });
  test("409 TERMS_VERSION_CONFLICT → 같은 버전 자동 재선정 없음", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(409, { code: "TERMS_VERSION_CONFLICT" }));
    await run(); await settle(20);
    assert.equal(selectCalls(fx).length, 1);
    assert.match(entry().error.message, /근무 조건이 변경/);
  });
});

describe("미확정·재확인", () => {
  test("전송 후 5xx → uncertain, 일반 제출 차단, 재확인은 같은 지원 ID·최초 버전만 사용", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(500, {}));
    await run();
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().unresolved, true);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 2 })), null, "미확정 건은 일반 제출 불가");
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    const r = await run("retry", REQUEST(1, { termsVersion: 2 }));
    assert.equal(r.httpStatus, 200);
    assert.deepEqual(selectCalls(fx).map(c => [c.url, JSON.parse(c.init.body).termsVersion]), [[SELECT_URL(), 1], [SELECT_URL(), 1]]);
    assert.equal(entry().phase, "success"); assert.equal(entry().unresolved, false);
  });
  test("기록이 없는 건의 retry는 아무것도 보내지 않음", async () => {
    await render();
    assert.equal(await run("retry"), null);
    assert.deepEqual(fx.calls, []);
  });
  for (const [name, setup] of [
    ["/me 500", () => fx.on("GET", ME_URL, json(500, {}))],
    ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))],
    ["두 번째 /me 다른 고용주", () => { fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, OTHER)); }],
    ["/me 401", () => fx.on("GET", ME_URL, json(401, {}))],
  ]) {
    test("미확정 재확인의 전처리 실패(" + name + ")는 이전 미확정을 해제하지 않음", async () => {
      await render();
      fx.on("POST", SELECT_URL(), () => new TypeError("lost"));
      await run();
      assert.equal(entry().unresolved, true);
      setup();
      assert.equal(await run("retry"), null);
      assert.equal(entry().unresolved, true); assert.equal(entry().phase, "uncertain");
      assert.equal(selectCalls(fx).length, 1, "재확인 POST 미전송");
    });
  }
  test("재확인 POST가 409 확정 거절이면 미확정 해제·거절로 전환", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(502, {}));
    await run();
    fx.on("POST", SELECT_URL(), json(409, { code: "APPLICATION_NOT_PENDING" }));
    await run("retry");
    assert.equal(entry().unresolved, false); assert.equal(entry().phase, "rejected");
  });
  test("재확인 중 또 미확정이면 미확정 유지", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(500, {}));
    await run();
    fx.on("POST", SELECT_URL(), json(201, receiptBody(1, { applicationId: 999 })));
    await run("retry");
    assert.equal(entry().unresolved, true);
  });
});

describe("요청 전 이탈·전송 후 이탈", () => {
  test("cancel(key): 전처리 중이면 POST 없음·미확정 아님", async () => {
    await render();
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    const [p] = await start();
    await act(async () => { hook.cancel(KEY()); }); await settle();
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(await p, null);
    assert.deepEqual(selectCalls(fx), []);
    assert.equal(entry().phase, "rejected"); assert.equal(entry().unresolved, false);
  });
  test("cancel(key): POST 대기 중이면 미확정, 중단을 무시한 늦은 201도 성공으로 바꾸지 않음, 이후 같은 건 재확인 가능", async () => {
    await render();
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    const [p] = await start();
    await waitFor(() => selectCalls(fx).length === 1);
    await act(async () => { hook.cancel(KEY()); }); await settle();
    late.resolve(json(201, receiptBody())); await settle();
    assert.equal(await p, null);
    assert.equal(entry().phase, "uncertain"); assert.equal(entry().result, null);
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).httpStatus, 200);
  });
  test("다른 키의 cancel은 진행 중 요청을 건드리지 않음", async () => {
    await render();
    const reply = deferred(); fx.on("POST", SELECT_URL(), reply.promise);
    const [p] = await start();
    await waitFor(() => selectCalls(fx).length === 1);
    await act(async () => { hook.cancel(KEY(2)); });
    reply.resolve(json(201, receiptBody())); await settle();
    assert.equal((await p).httpStatus, 201);
  });
  test("탭 숨김: 전처리 중이면 POST 없음, 숨김 중 제출 무시, 보이면 다시 제출 가능", async () => {
    await render();
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    const [p] = await start();
    await hide();
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(await p, null); assert.deepEqual(selectCalls(fx), []);
    assert.equal(await run("submit", REQUEST(2)), null, "숨김 중 제출 무시");
    assert.deepEqual(fx.calls.filter(c => c.url === ME_URL).length, 1);
    await show();
    fx.on("POST", SELECT_URL(102), json(201, receiptBody(2)));
    assert.equal((await run("submit", REQUEST(2))).httpStatus, 201);
  });
  test("탭 숨김·pagehide: POST 대기 중이면 미확정, 늦은 응답 무시", async () => {
    for (const leave of [hide, () => windowEvent("pagehide")]) {
      visibility = "visible"; await windowEvent("pageshow");
      await render();
      const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
      const [p] = await start("submit");
      await waitFor(() => selectCalls(fx).filter(c => !c.signal.aborted).length === 1);
      await leave();
      late.resolve(json(201, receiptBody())); await settle();
      assert.equal(await p, null);
      assert.equal(entry().phase, "uncertain"); assert.equal(entry().result, null);
      await act(async () => { root.unmount(); }); root = null; container.remove();
    }
  });
});

describe("회원 변경·재인증", () => {
  test("다른 회원에게는 이전 회원의 기록 키가 보이지 않고, 같은 회원 복귀 시 미확정 기록 유지", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(500, {}));
    await run();
    assert.equal(entry().unresolved, true);
    await render(null);
    session = OTHER; await render(OTHER.id);
    assert.equal(entry(1, OTHER.id), undefined, "다른 회원 키에는 기록 없음");
    assert.equal(await run("retry"), null, "다른 회원은 이전 회원 건을 재확인할 수 없음");
    assert.deepEqual(selectCalls(fx).length, 1);
    session = EMPLOYER; await render(null); await render(EMPLOYER.id);
    assert.equal(entry().unresolved, true, "재인증(null 경유) 뒤에도 미확정 유지");
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).httpStatus, 200);
  });
  test("POST 대기 중 회원이 null로 바뀌면(재인증) 요청 중단·미확정으로 기록", async () => {
    await render();
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    const [p] = await start();
    await waitFor(() => selectCalls(fx).length === 1);
    await render(null);
    late.resolve(json(201, receiptBody())); await settle();
    assert.equal(await p, null);
    await render(EMPLOYER.id);
    assert.equal(entry().phase, "uncertain");
  });
  test("세션 변경(전송 전 /me 401) → sessionBlocked, 결과 숨김, reset으로 해제되지 않음", async () => {
    await render();
    fx.on("GET", ME_URL, json(401, {}));
    await run();
    assert.equal(entry().sessionBlocked, true); assert.equal(entry().unresolved, false); assert.equal(entry().result, null);
    await act(async () => { hook.reset(REQUEST()); });
    assert.ok(entry(), "세션 차단 기록은 reset으로 지우지 않음");
    assert.equal(await run("submit"), null, "세션 차단 건은 일반 제출 불가");
  });
  test("세션 차단 후 같은 회원으로 재확인(retry) 성공 → 차단 해제", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(401, {}));
    await run();
    assert.deepEqual([entry().sessionBlocked, entry().unresolved, entry().result], [true, true, null], "201 뒤 /me 401은 미확정+세션 차단");
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    assert.equal((await run("retry")).httpStatus, 200);
    assert.deepEqual([entry().sessionBlocked, entry().unresolved, entry().phase], [false, false, "success"]);
  });
});


describe("F01 회귀: 미전송 요청과 결과 확인 분리", () => {
  test("전송 전 세션 실패는 retry로 첫 POST를 보내지 않으며 명시적 새 확인 준비 후 최신 버전 사용", async () => {
    await render();
    fx.on("GET", ME_URL, json(401, {})); await run();
    assert.equal(entry().everSent,false);
    assert.equal(await run("retry"),null);
    assert.deepEqual(selectCalls(fx),[]);
    await render(null); await render(EMPLOYER.id);
    assert.equal(entry().sessionBlocked,true,"재인증만으로 자동 해제하지 않음");
    let prepared; await act(async()=>{prepared=hook.prepareNew(REQUEST(1,{termsVersion:2}));});
    assert.equal(prepared,true); assert.equal(entry(),undefined);
    assert.deepEqual(selectCalls(fx),[],"확인창 준비는 요청하지 않음");
    fx.on("POST",SELECT_URL(),json(201,receiptBody(1,{agreedTermsVersion:2})));
    await run("submit",REQUEST(1,{termsVersion:2}));
    assert.deepEqual(selectCalls(fx).map(c=>JSON.parse(c.init.body)),[{termsVersion:2}]);
  });
  test("한 번 전송된 미확정 기록은 후속 전처리 실패 뒤에도 새 확인 준비로 지울 수 없음", async () => {
    await render();
    fx.on("POST",SELECT_URL(),json(201,receiptBody()));
    fx.on("GET",ME_URL,json(200,EMPLOYER));fx.on("GET",ME_URL,json(200,EMPLOYER));fx.on("GET",ME_URL,json(401,{}));
    await run();
    assert.equal(entry().everSent,true);assert.equal(entry().unresolved,true);
    fx.on("GET",ME_URL,json(401,{}));await run("retry");
    assert.equal(entry().error.requestSent,false,"이번 재확인 POST는 미전송");
    assert.equal(entry().everSent,true,"최초 전송 이력은 유지");
    let prepared;await act(async()=>{prepared=hook.prepareNew(REQUEST(1,{termsVersion:2}));hook.reset(REQUEST());});
    assert.equal(prepared,false);assert.equal(entry().unresolved,true);
    fx.on("POST",SELECT_URL(),json(200,receiptBody()));await run("retry",REQUEST(1,{termsVersion:2}));
    assert.deepEqual(selectCalls(fx).map(c=>JSON.parse(c.init.body)),[{termsVersion:1},{termsVersion:1}]);
  });
});

// F01 재검증 보완(검증자 추가, 2026-12-01): 기존 테스트가 직접 단언하지 않던 everSent·prepareNew 경계.
describe("F01 재검증 보완(검증자)", () => {
  test("최초 전송 뒤 재확인의 CSRF 실패도 everSent·미확정을 지우지 않고 prepareNew·reset·일반 제출로 우회되지 않음", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(503, {}));
    await run();
    assert.equal(entry().everSent, true); assert.equal(entry().unresolved, true);
    fx.on("GET", CSRF_URL, json(500, {}));
    assert.equal(await run("retry"), null);
    assert.equal(entry().everSent, true, "최초 전송 이력 유지"); assert.equal(entry().unresolved, true, "미확정 유지");
    let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); hook.reset(REQUEST()); });
    assert.equal(prepared, false); assert.equal(entry().unresolved, true); assert.equal(entry().everSent, true);
    assert.equal(await run("submit", REQUEST(1, { termsVersion: 2 })), null, "일반 제출도 차단");
    assert.equal(selectCalls(fx).length, 1, "재확인 POST 미전송");
  });
  test("세션 차단이 아닌 전송 전 실패(CSRF 500)는 prepareNew 대상이 아니고 retry로 보내지 않으며, 일반 제출로만 최신 버전 첫 POST", async () => {
    await render();
    fx.on("GET", CSRF_URL, json(500, {}));
    await run();
    assert.equal(entry().everSent, false); assert.equal(entry().sessionBlocked, false); assert.equal(entry().unresolved, false);
    let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
    assert.equal(prepared, false, "세션 차단이 아닌 건은 prepareNew 거부");
    assert.equal(await run("retry"), null, "미전송 건 retry 금지");
    assert.deepEqual(selectCalls(fx), []);
    fx.on("POST", SELECT_URL(), json(201, receiptBody(1, { agreedTermsVersion: 2 })));
    await run("submit", REQUEST(1, { termsVersion: 2 }));
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }]);
  });
  test("미전송 세션 차단 건을 prepareNew로 정리한 뒤 다시 전송 전 세션 실패면 다시 차단되고 everSent는 false 유지", async () => {
    await render();
    fx.on("GET", ME_URL, json(401, {}));
    await run();
    let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
    assert.equal(prepared, true);
    fx.on("GET", ME_URL, json(401, {}));
    await run("submit", REQUEST(1, { termsVersion: 2 }));
    assert.equal(entry().sessionBlocked, true); assert.equal(entry().everSent, false); assert.equal(entry().unresolved, false);
    assert.equal(await run("retry"), null);
    assert.deepEqual(selectCalls(fx), []);
  });
});


describe("R-1 회귀: 인증 거절 후 최신 확인창 준비", () => {
  for(const status of [401,403]){
    test("POST "+status+" 거절은 retry 금지·재인증 후 명시적 준비로 최신 버전 사용",async()=>{
      await render();fx.on("POST",SELECT_URL(),json(status,{}));await run();
      assert.deepEqual([entry().everSent,entry().unresolved,entry().freshConfirmationRequired],[true,false,true]);
      assert.equal(await run("retry"),null);
      await render(null);await render(EMPLOYER.id);
      assert.equal(entry().freshConfirmationRequired,true);
      assert.equal(await run("submit",REQUEST(1,{termsVersion:2})),null,"재인증만으로 새 선정하지 않음");
      let prepared;await act(async()=>{prepared=hook.prepareNew(REQUEST(1,{termsVersion:2}));});
      assert.equal(prepared,true);assert.equal(selectCalls(fx).length,1,"준비는 POST하지 않음");
      fx.on("POST",SELECT_URL(),json(201,receiptBody(1,{agreedTermsVersion:2})));
      await run("submit",REQUEST(1,{termsVersion:2}));
      assert.deepEqual(selectCalls(fx).map(c=>JSON.parse(c.init.body)),[{termsVersion:1},{termsVersion:2}]);
    });
    test("이전 미확정의 재확인 POST "+status+" 거절은 최초 미확정을 해제하지 않음",async()=>{
      await render();fx.on("POST",SELECT_URL(),json(503,{}));await run();
      fx.on("POST",SELECT_URL(),json(status,{}));await run("retry",REQUEST(1,{termsVersion:2}));
      assert.equal(entry().unresolved,true);assert.equal(entry().freshConfirmationRequired,false);
      let prepared;await act(async()=>{prepared=hook.prepareNew(REQUEST(1,{termsVersion:2}));hook.reset(REQUEST());});
      assert.equal(prepared,false);assert.equal(entry().unresolved,true);
      fx.on("POST",SELECT_URL(),json(200,receiptBody()));await run("retry",REQUEST(1,{termsVersion:2}));
      assert.deepEqual(selectCalls(fx).map(c=>JSON.parse(c.init.body)),[{termsVersion:1},{termsVersion:1},{termsVersion:1}]);
    });
  }
});


// R1-D1 회귀(2026-12-01): 성공 이력 보존과 세션 차단 중 결과 숨김을 함께 확인한다.
// 기대(이전 미확정 보호와 같은 취지): 이미 성공한 건의 '기존 확정 결과 확인' POST만 401/403으로 거절되면
// 그 거절은 성공 결과를 뒤집지 않는다. 새 확인 필요(fresh)로 바꾸지 않고, prepareNew로 기록을 지워 새 선정 확인창을 열 수 없어야 한다.
describe("R1-D1 회귀: 성공 뒤 결과 재확인 POST 인증 거절", () => {
  for (const status of [401, 403]) {
    test("성공 건의 결과 재확인 POST " + status + " 거절은 최신 확인창 재선정 대상으로 바꾸지 않음",
      async () => {
      await render();
      fx.on("POST", SELECT_URL(), json(201, receiptBody()));
      await run();
      assert.equal(entry().phase, "success"); assert.ok(entry().result, "전제: 성공 결과 보관");
      fx.on("POST", SELECT_URL(), json(status, {}));
      await run("retry");
      assert.equal(selectCalls(fx).length, 2, "재확인 POST 1건만 추가");
      assert.equal(entry().freshConfirmationRequired, false, "이전 성공 건은 '거절됐으니 최신 조건으로 다시 선정' 대상이 아님");
      let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
      assert.equal(prepared, false, "이전 성공 기록을 지우고 새 선정 확인창을 열 수 없음");
      assert.equal(selectCalls(fx).length, 2, "준비 단계 POST 없음");
      assert.equal(entry().phase, "success", "재확인 거절이 이전 성공을 뒤집지 않음");
      assert.equal(entry().sessionBlocked, true);
      assert.equal(entry().result, null, "세션 차단 중 성공 결과는 화면에 전달하지 않음");
      session = OTHER; await render(OTHER.id);
      assert.equal(entry(1, OTHER.id), undefined, "다른 회원에게 이전 회원의 결과를 표시하지 않음");
      await render(null); session = EMPLOYER; await render(EMPLOYER.id);
      assert.equal(entry().result, null, "같은 회원 재진입만으로 결과를 다시 노출하지 않음");
      assert.equal(await run("submit", REQUEST(1, { termsVersion: 2 })), null);
      assert.equal(selectCalls(fx).length, 2, "재인증만으로 새 선정 POST 없음");
      fx.on("POST", SELECT_URL(), json(status, {}));
      await run("retry", REQUEST(1, { termsVersion: 2 }));
      assert.equal(entry().phase, "success", "인증 거절이 반복되어도 내부 성공 이력 유지");
      assert.equal(entry().freshConfirmationRequired, false);
      assert.equal(entry().result, null);
      fx.on("POST", SELECT_URL(), json(200, receiptBody()));
      const recovered = await run("retry", REQUEST(1, { termsVersion: 2 }));
      assert.equal(recovered.assignmentId, 7001);
      assert.equal(entry().sessionBlocked, false);
      assert.equal(entry().result.assignmentId, 7001, "같은 회원 검증과 결과 재확인 성공 후 표시 복구");
      assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body)), Array(4).fill({ termsVersion: 1 }), "모든 재확인은 최초 버전을 유지");
    });
  }
});


// R1-D1 재검증 보완(검증자 추가, 2026-12-01): 다른 기록의 정리·준비와 진행 중 재확인 중단이 성공 이력·결과 숨김을 바꾸지 않는지.
describe("R1-D1 재검증 보완: 다른 기록 정리·재확인 중단", () => {
  async function blockedSuccess() {
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await run();
    fx.on("POST", SELECT_URL(), json(403, {}));
    await run("retry");
    assert.deepEqual([entry().phase, entry().sessionBlocked, entry().result], ["success", true, null], "전제: 성공 이력 + 세션 차단 중 결과 숨김");
  }
  test("다른 기록의 reset·prepareNew로 상태를 갱신해도 차단된 성공 결과를 다시 노출하지 않음", async () => {
    await render(); await blockedSuccess();
    fx.on("POST", SELECT_URL(102), json(404, {}));
    await run("submit", REQUEST(2));
    assert.equal(entry(2).phase, "rejected");
    await act(async () => { hook.reset(REQUEST(2)); });
    assert.equal(entry(2), undefined, "다른 기록 reset 적용");
    assert.equal(entry().result, null, "reset 후에도 차단된 결과 숨김 유지");
    session = null;
    await run("submit", REQUEST(3));
    assert.deepEqual([entry(3).sessionBlocked, entry(3).everSent], [true, false], "전제: 미전송 세션 차단 기록");
    session = EMPLOYER;
    let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(3)); });
    assert.equal(prepared, true);
    assert.equal(entry().result, null, "prepareNew 후에도 차단된 결과 숨김 유지");
    assert.deepEqual([entry().phase, entry().freshConfirmationRequired], ["success", false]);
    assert.equal(selectCalls(fx).length, 3, "준비·정리는 POST 없음");
  });
  test("진행 중 결과 재확인을 중단(cancel·탭 숨김)해도 기존 성공 이력 보존, 이후 같은 건 재확인으로 복구", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await run();
    const first = deferred(); fx.on("POST", SELECT_URL(), first.promise);
    const [a] = await start("retry");
    await waitFor(() => selectCalls(fx).length === 2);
    await act(async () => { hook.cancel(); }); await settle();
    assert.equal(await a, null);
    assert.deepEqual([entry().phase, entry().unresolved, entry().result?.assignmentId], ["success", false, 7001], "차단 전 중단: 성공 결과 유지·표시");
    first.resolve(json(200, receiptBody())); await settle();
    fx.on("POST", SELECT_URL(), json(403, {}));
    await run("retry");
    const second = deferred(); fx.on("POST", SELECT_URL(), second.promise);
    const [b] = await start("retry");
    await waitFor(() => selectCalls(fx).length === 4);
    await hide();
    assert.equal(await b, null);
    assert.deepEqual([entry().phase, entry().unresolved, entry().sessionBlocked, entry().result], ["success", false, true, null], "차단 중 중단: 이력 유지·결과 숨김");
    second.resolve(json(200, receiptBody())); await settle();
    await show();
    let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
    assert.equal(prepared, false, "중단 뒤에도 성공 기록을 지울 수 없음");
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    assert.equal((await run("retry", REQUEST(1, { termsVersion: 2 }))).assignmentId, 7001);
    assert.equal(entry().result.assignmentId, 7001, "같은 건 재확인 성공으로 표시 복구");
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [1, 1, 1, 1, 1], "모든 요청이 최초 버전");
  });
});

// PR #84 회귀: App 내 성공 응답이 없어도 기존 확정 확인은 신규 선정과 구분한다.
describe("PR #84: 최초 기존 확정 결과 확인의 인증 복구", () => {
  for (const status of [401, 403]) {
    for (const stage of ["POST", "첫 세션", "마지막 전처리 세션"]) {
      test(stage + " " + status + " 실패 뒤 재인증은 자동 POST 없이 기존 결과 확인만 복구", async () => {
        await render();
        if (stage === "POST") fx.on("POST", SELECT_URL(), json(status, {}));
        else {
          if (stage === "마지막 전처리 세션") fx.on("GET", ME_URL, json(200, EMPLOYER));
          fx.on("GET", ME_URL, json(status, {}));
        }
        await run("confirmExisting");
        assert.equal(entry().intent, "existing");
        assert.equal(entry().freshConfirmationRequired, false);
        assert.equal(entry().sessionBlocked, true);
        assert.equal(entry().result, null);
        const sent = stage === "POST" ? 1 : 0;
        assert.equal(selectCalls(fx).length, sent);
        let prepared;
        await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
        assert.equal(prepared, false, "기존 확정 확인 실패를 새 선정 확인창으로 바꾸지 않음");
        await render(null); await render(EMPLOYER.id);
        assert.equal(selectCalls(fx).length, sent, "재진입만으로 요청하지 않음");
        assert.equal(await run("submit", REQUEST(1, { termsVersion: 2 })), null, "일반 선정으로 우회하지 않음");
        fx.on("POST", SELECT_URL(), json(200, receiptBody()));
        const result = await run("confirmExisting", REQUEST(1, { termsVersion: 2 }));
        assert.equal(result.httpStatus, 200);
        assert.equal(entry().result.assignmentId, 7001);
        assert.equal(entry().sessionBlocked, false);
        assert.equal(entry().freshConfirmationRequired, false);
        assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), Array(sent + 1).fill(1), "같은 확인 기록은 최초 버전 보존");
      });
    }
  }
});


// PR #84 재검증 보완(검증자 추가, 2026-12-01): 기존 확정 확인 경로와 이전 기록(미확정·성공)·계정 전환의 결합.
describe("PR #84 재검증 보완: 기존 확정 확인과 이전 기록", () => {
  test("기존 확정 확인이 세션 차단되면 다른 회원·로그아웃에는 기록이 없고, 같은 회원 복귀 시에도 결과는 숨김", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(403, {}));
    await run("confirmExisting");
    assert.deepEqual([entry().intent, entry().sessionBlocked], ["existing", true]);
    session = OTHER; await render(OTHER.id);
    assert.equal(entry(1, OTHER.id), undefined, "다른 회원 키에 이전 회원 기록 없음");
    await render(null); session = EMPLOYER; await render(EMPLOYER.id);
    assert.equal(entry().result, null);
    assert.equal(entry().intent, "existing");
  });
  for (const stage of ["POST 401", "첫 세션 403"]) {
    test("이전 신규 선정 미확정 뒤 기존 확정 확인의 " + stage + " 실패는 미확정을 해제하지 않고 최초 버전 유지", async () => {
      await render();
      fx.on("POST", SELECT_URL(), json(503, {}));
      await run();
      assert.equal(entry().unresolved, true, "전제: 미확정");
      if (stage === "POST 401") fx.on("POST", SELECT_URL(), json(401, {}));
      else fx.on("GET", ME_URL, json(403, {}));
      await run("confirmExisting", REQUEST(1, { termsVersion: 2 }));
      assert.equal(entry().unresolved, true, "미확정 유지");
      assert.equal(entry().freshConfirmationRequired, false);
      let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); hook.reset(REQUEST()); });
      assert.equal(prepared, false); assert.equal(entry().unresolved, true, "reset 우회 불가");
      fx.on("POST", SELECT_URL(), json(200, receiptBody()));
      assert.equal((await run("confirmExisting", REQUEST(1, { termsVersion: 3 }))).assignmentId, 7001);
      assert.ok(selectCalls(fx).every(c => JSON.parse(c.init.body).termsVersion === 1), "모든 POST가 최초 버전");
    });
  }
  test("신규 선정 201 성공 뒤 기존 확정 확인 403 반복에도 성공 이력 유지·결과 숨김, 200으로 표시 복구", async () => {
    await render();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await run();
    for (let i = 0; i < 2; i++) {
      fx.on("POST", SELECT_URL(), json(403, {}));
      await run("confirmExisting", REQUEST(1, { termsVersion: 2 }));
      assert.deepEqual([entry().phase, entry().sessionBlocked, entry().result, entry().freshConfirmationRequired], ["success", true, null, false]);
      let prepared; await act(async () => { prepared = hook.prepareNew(REQUEST(1, { termsVersion: 2 })); });
      assert.equal(prepared, false);
    }
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await run("confirmExisting", REQUEST(1, { termsVersion: 2 }));
    assert.equal(entry().result.assignmentId, 7001);
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [1, 1, 1, 1]);
  });
});
