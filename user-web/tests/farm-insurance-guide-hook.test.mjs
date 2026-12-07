// useFarmInsuranceGuide.ts 단위 테스트: begin 전 미조회, 상태별 표시, 재확인, dismiss·문맥·회원 변경·언마운트 뒤 늦은 응답.
// jsdom + 모의 fetch. 실제 농업·보험 서버·브라우저는 사용하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ERROR_NOTICE, INS_TIMEOUT, INS_URL, LINK_NOTICE, PENDING_NOTICE } from "./farm-insurance-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmInsuranceGuide } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmInsuranceGuide.ts");

const B = { ...WORKER, id: 1002, name: "가상 근로자 B" };
let fx, clock, root, container, hook, logs, session;
function Harness({ memberId, contextKey }) { hook = useFarmInsuranceGuide(memberId, contextKey); return null; }
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function mount(memberId = WORKER.id, contextKey = "detail:7") {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, contextKey })); });
  await settle();
}
async function run(fn) { await act(async () => { fn(); }); await settle(); }
const insCalls = () => fx.calls.filter(c => c.url === INS_URL);
const view = () => ({ showGuide: hook.showGuide, status: hook.status, notice: hook.notice });

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([INS_TIMEOUT, 15000]);
  logs = captureConsole(); session = WORKER;
  fx.always("GET", ME_URL, () => json(200, session));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("시작 조건과 상태별 표시", () => {
  test("begin 전에는 조회하지 않고 안내 창·문구 없음", async () => {
    await mount();
    assert.deepEqual(insCalls(), []);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  test("memberId가 없으면 begin해도 조회·문구 없음", async () => {
    await mount(null);
    await run(() => hook.begin());
    assert.deepEqual(insCalls(), []);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  test("begin 뒤 응답 전: 조회 중 문구, 안내 창 미표시", async () => {
    const reply = deferred();
    fx.on("GET", INS_URL, reply.promise);
    await mount();
    await run(() => hook.begin());
    assert.equal(insCalls().length, 1);
    assert.match(hook.notice, PENDING_NOTICE);
    assert.equal(hook.showGuide, false);
    assert.equal(hook.status, null);
    reply.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.equal(hook.showGuide, true);
  });

  test("INSURED → 안내 창·문구 없음", async () => {
    fx.on("GET", INS_URL, json(200, { status: "INSURED" }));
    await mount(); await run(() => hook.begin());
    assert.deepEqual(view(), { showGuide: false, status: "INSURED", notice: "" });
  });

  test("NOT_INSURED → 안내 창 표시, 별도 문구 없음", async () => {
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await mount(); await run(() => hook.begin());
    assert.deepEqual(view(), { showGuide: true, status: "NOT_INSURED", notice: "" });
  });

  test("LINK_REQUIRED → 미가입으로 바꾸지 않고 연결 확인 문구와 안내 창 표시", async () => {
    fx.on("GET", INS_URL, json(200, { status: "LINK_REQUIRED" }));
    await mount(); await run(() => hook.begin());
    assert.equal(hook.showGuide, true);
    assert.equal(hook.status, "LINK_REQUIRED");
    assert.match(hook.notice, LINK_NOTICE);
    assert.match(hook.notice, /지원은 완료됐어요/);
  });

  test("LINK_REQUIRED 안내를 닫거나 회원이 바뀌면 이전 안내를 다시 표시하지 않음", async () => {
    fx.always("GET", INS_URL, () => json(200, { status: "LINK_REQUIRED" }));
    await mount(); await run(() => hook.begin());
    assert.equal(hook.showGuide, true);
    await run(() => hook.dismiss());
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    await settle();
    assert.equal(insCalls().length, 1);
    await run(() => hook.begin());
    assert.equal(hook.showGuide, true);
    session = B;
    await mount(B.id);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  test("계정 변경 전에 시작한 늦은 LINK_REQUIRED 응답은 배너를 띄우지 않음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", INS_URL, late.promise);
    await mount(); await run(() => hook.begin());
    session = B;
    await mount(B.id);
    assert.equal(insCalls()[0].signal.aborted, true);
    late.resolve(json(200, { status: "LINK_REQUIRED" })); await settle();
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  for (const [label, reply] of [["503", json(503, { code: "INSURANCE_STATUS_UNAVAILABLE" })], ["통신 실패", new TypeError("Failed to fetch")],
    ["알 수 없는 status", json(200, { status: "UNKNOWN" })], ["조회 후 세션 변경", null]]) {
    test("조회 오류(" + label + ") → 조회 불가 문구, 미가입으로 바꾸지 않음", async () => {
      if (reply) fx.on("GET", INS_URL, reply);
      else fx.on("GET", INS_URL, () => { session = B; return json(200, { status: "NOT_INSURED" }); });
      await mount(); await run(() => hook.begin());
      assert.equal(hook.status, "ERROR");
      assert.equal(hook.showGuide, false);
      assert.match(hook.notice, ERROR_NOTICE);
      assert.match(hook.notice, /지원은 완료됐어요/);
    });
  }
});

describe("재확인과 닫기", () => {
  test("재확인 begin은 이전 판정을 쓰지 않고 새 조회 결과 사용", async () => {
    const second = deferred();
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" })).on("GET", INS_URL, second.promise);
    await mount(); await run(() => hook.begin());
    assert.equal(hook.showGuide, true);
    await run(() => hook.begin());
    assert.equal(insCalls().length, 2);
    assert.equal(hook.showGuide, false, "새 조회 대기 중 이전 NOT_INSURED 판정 미사용");
    assert.equal(hook.status, null);
    assert.match(hook.notice, PENDING_NOTICE);
    second.resolve(json(200, { status: "INSURED" })); await settle();
    assert.deepEqual(view(), { showGuide: false, status: "INSURED", notice: "" });
  });

  test("표시 중 dismiss → 안내 창 제거", async () => {
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await mount(); await run(() => hook.begin());
    await run(() => hook.dismiss());
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  for (const outcome of ["NOT_INSURED", "오류"]) {
    test("대기 중 dismiss → 요청 중단, 늦은 " + outcome + " 응답이 안내 창·문구를 다시 띄우지 않음", async () => {
      const late = lateIgnoringAbort();
      fx.on("GET", INS_URL, late.promise);
      await mount(); await run(() => hook.begin());
      await run(() => hook.dismiss());
      assert.equal(insCalls()[0].signal.aborted, true, "대기 요청 중단");
      assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
      if (outcome === "오류") late.resolve(json(500, {})); else late.resolve(json(200, { status: "NOT_INSURED" }));
      await settle();
      assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    });
  }
});

describe("문맥·회원 변경과 늦은 응답", () => {
  test("결과 표시 뒤 화면·공고·모달 문맥이 바뀌면 이전 결과 미노출, 원래 문맥으로 돌아와도 미노출", async () => {
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await mount(WORKER.id, "detail:7"); await run(() => hook.begin());
    assert.equal(hook.showGuide, true);
    await mount(WORKER.id, "detail:8");
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    await mount(WORKER.id, "detail:7");
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    assert.equal(insCalls().length, 1, "문맥 복귀로 재조회하지 않음");
  });

  test("대기 중 문맥 변경 → 요청 중단, 늦은 응답 무시", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", INS_URL, late.promise);
    await mount(WORKER.id, "detail:7"); await run(() => hook.begin());
    await mount(WORKER.id, "modal:다른 창");
    assert.equal(insCalls()[0].signal.aborted, true);
    late.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    await mount(WORKER.id, "detail:7");
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  test("결과 표시 뒤 다른 회원·로그아웃(memberId null)으로 바뀌면 이전 결과 미노출, 같은 회원 복귀에도 미노출", async () => {
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await mount(WORKER.id); await run(() => hook.begin());
    await mount(B.id);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    await mount(null);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
    await mount(WORKER.id);
    assert.deepEqual(view(), { showGuide: false, status: null, notice: "" });
  });

  test("이전 회원의 늦은 응답이 새 회원의 요청 결과를 덮어쓰지 않음", async () => {
    const lateA = lateIgnoringAbort(), replyB = deferred();
    fx.on("GET", INS_URL, lateA.promise).on("GET", INS_URL, replyB.promise);
    await mount(WORKER.id); await run(() => hook.begin());
    session = B;
    await mount(B.id); await run(() => hook.begin());
    assert.equal(insCalls().length, 2);
    replyB.resolve(json(200, { status: "INSURED" })); await settle();
    lateA.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.deepEqual(view(), { showGuide: false, status: "INSURED", notice: "" });
  });

  test("같은 회원의 이전 요청이 늦게 와도 새 요청 결과를 덮어쓰지 않음", async () => {
    const late1 = lateIgnoringAbort(), reply2 = deferred();
    fx.on("GET", INS_URL, late1.promise).on("GET", INS_URL, reply2.promise);
    await mount(); await run(() => hook.begin()); await run(() => hook.begin());
    assert.equal(insCalls()[0].signal.aborted, true, "이전 요청 중단");
    late1.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.equal(hook.showGuide, false, "이전 요청 결과 미사용");
    assert.match(hook.notice, PENDING_NOTICE);
    reply2.resolve(json(200, { status: "LINK_REQUIRED" })); await settle();
    assert.equal(hook.status, "LINK_REQUIRED");
  });

  test("언마운트 뒤 늦은 응답 무시(요청 중단, React 경고 없음)", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", INS_URL, late.promise);
    await mount(); await run(() => hook.begin());
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(insCalls()[0].signal.aborted, true);
    late.resolve(json(200, { status: "NOT_INSURED" })); await flush(12);
  });

  test("조회 결과를 브라우저 저장소에 남기지 않음", async () => {
    fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await mount(); await run(() => hook.begin());
    assert.equal(localStorage.length, 0);
    assert.equal(sessionStorage.length, 0);
  });
});
