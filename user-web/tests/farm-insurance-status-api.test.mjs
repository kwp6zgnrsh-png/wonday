// farmInsuranceStatusApi.ts 단위 테스트. /me·보험 상태 조회는 모두 모의 fetch이며 실제 농업·보험 서버로 요청하지 않는다.
// 서비스 토큰은 서버 전용이라 브라우저 요청에 없어야 한다(값은 가상 문자열로만 확인).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, deferred, html, installDom, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { INS_URL, INS_TIMEOUT, STATUSES } from "./farm-insurance-support.mjs";

installDom();
const vite = await viteServer();
after(() => vite.close());
const { FarmInsuranceStatusError, getFarmInsuranceStatus } = await vite.ssrLoadModule("/src/domains/farm/api/farmInsuranceStatusApi.ts");

let fx, clock;
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([INS_TIMEOUT, 15000]); });
afterEach(() => clock.restore());

async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const me = (reply = json(200, WORKER)) => fx.on("GET", ME_URL, reply);
const happy = (status = "INSURED") => { me(); fx.on("GET", INS_URL, json(200, { status })); me(); };
const order = () => fx.calls.map(c => c.method + " " + c.url);
const insCalls = () => fx.calls.filter(c => c.url === INS_URL);

describe("요청 형식과 순서", () => {
  test("/me → GET /api/farm/me/insurance-status → /me, same-origin·no-store·redirect:error·Accept JSON만, 서비스 토큰 없음", async () => {
    happy("INSURED");
    assert.equal(await getFarmInsuranceStatus(WORKER.id), "INSURED");
    assert.deepEqual(order(), ["GET " + ME_URL, "GET " + INS_URL, "GET " + ME_URL]);
    const { init } = insCalls()[0];
    assert.equal(init.method, "GET");
    assert.equal(init.credentials, "same-origin");
    assert.equal(init.cache, "no-store");
    assert.equal(init.redirect, "error");
    assert.deepEqual(init.headers, { Accept: "application/json" });
    assert.equal(init.body, undefined);
    assert.ok(init.signal instanceof AbortSignal);
    const raw = JSON.stringify(init);
    for (const word of ["Authorization", "Bearer", "SERVICE_TOKEN", "service-token", "memberId", "workerId"]) assert.ok(!raw.includes(word), word);
    assert.ok(!insCalls()[0].url.includes("?"), "회원 ID를 쿼리로 보내지 않음");
  });

  for (const status of STATUSES) {
    test(status + " 그대로 반환", async () => {
      happy(status);
      assert.equal(await getFarmInsuranceStatus(WORKER.id), status);
    });
  }

  test("charset 포함 JSON Content-Type 허용", async () => {
    me(); fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" }, { "Content-Type": "application/json; charset=UTF-8" })); me();
    assert.equal(await getFarmInsuranceStatus(WORKER.id), "NOT_INSURED");
  });
});

describe("현재 근로자 확인", () => {
  for (const [label, id] of [["0", 0], ["음수", -1], ["소수", 1.5], ["NaN", NaN], ["안전 정수 초과", Number.MAX_SAFE_INTEGER + 1], ["문자열", "1001"], ["null", null]]) {
    test("근로자 ID " + label + " → 요청 없이 거절", async () => {
      const error = await rejects(getFarmInsuranceStatus(id));
      assert.ok(error instanceof FarmInsuranceStatusError);
      assert.deepEqual(fx.calls, []);
    });
  }

  for (const [label, reply] of [["로그인 만료 401", json(401, {})], ["다른 근로자", json(200, { ...WORKER, id: 1002 })],
    ["고용주", json(200, EMPLOYER)], ["/me 500", json(500, {})], ["/me 통신 실패", new TypeError("Failed to fetch")]]) {
    test("조회 전 /me " + label + " → 보험 상태를 요청하지 않고 거절", async () => {
      me(reply);
      const error = await rejects(getFarmInsuranceStatus(WORKER.id));
      assert.ok(error instanceof FarmInsuranceStatusError);
      assert.deepEqual(insCalls(), []);
    });
  }

  for (const [label, reply] of [["로그인 만료 401", json(401, {})], ["다른 근로자", json(200, { ...WORKER, id: 1002 })], ["고용주", json(200, EMPLOYER)]]) {
    test("조회 후 /me " + label + " → 받은 정상 상태(NOT_INSURED)를 반환하지 않음", async () => {
      me(); fx.on("GET", INS_URL, json(200, { status: "NOT_INSURED" })); me(reply);
      const error = await rejects(getFarmInsuranceStatus(WORKER.id));
      assert.ok(error instanceof FarmInsuranceStatusError);
      assert.equal(insCalls().length, 1);
    });
  }
});

describe("응답 계약 위반 거절", () => {
  for (const status of [400, 401, 403, 404, 409, 500, 502, 503]) {
    test("HTTP " + status + " → 거절, 상태코드 보존", async () => {
      me(); fx.on("GET", INS_URL, json(status, { status: "NOT_INSURED", code: "INSURANCE_STATUS_UNAVAILABLE" }));
      const error = await rejects(getFarmInsuranceStatus(WORKER.id));
      assert.ok(error instanceof FarmInsuranceStatusError);
      assert.equal(error.status, status);
      assert.equal(error.message, "보험 가입 여부를 확인하지 못했어요.");
    });
  }

  for (const [label, response] of [["text/html", () => html(200)], ["Content-Type 없음", () => new Response(JSON.stringify({ status: "INSURED" }), { status: 200 })],
    ["text/plain", () => new Response(JSON.stringify({ status: "INSURED" }), { status: 200, headers: { "Content-Type": "text/plain" } })]]) {
    test("Content-Type " + label + " → 거절", async () => {
      me(); fx.on("GET", INS_URL, response());
      assert.ok(await rejects(getFarmInsuranceStatus(WORKER.id)) instanceof FarmInsuranceStatusError);
    });
  }

  const raw = text => new Response(text, { status: 200, headers: { "Content-Type": "application/json" } });
  for (const [label, body] of [["깨진 JSON", "{"], ["빈 본문", ""], ["배열", "[]"], ["null", "null"], ["문자열", "\"INSURED\""], ["빈 객체", "{}"],
    ["status null", "{\"status\":null}"], ["status 숫자", "{\"status\":1}"], ["소문자", "{\"status\":\"insured\"}"],
    ["알 수 없는 값", "{\"status\":\"UNKNOWN\"}"], ["오류 코드만", "{\"code\":\"INSURANCE_STATUS_UNAVAILABLE\"}"]]) {
    test("본문 " + label + " → 거절, 미가입으로 바꾸지 않음", async () => {
      me(); fx.on("GET", INS_URL, raw(body)); me();
      assert.ok(await rejects(getFarmInsuranceStatus(WORKER.id)) instanceof FarmInsuranceStatusError);
    });
  }
});

describe("중단·시간 초과·정리", () => {
  test("보험 조회 통신 실패 → FarmInsuranceStatusError(status null)", async () => {
    me(); fx.on("GET", INS_URL, new TypeError("Failed to fetch"));
    const error = await rejects(getFarmInsuranceStatus(WORKER.id));
    assert.ok(error instanceof FarmInsuranceStatusError);
    assert.equal(error.status, null);
  });

  test("8초 시간 초과 → 요청 신호 중단, 거절", async () => {
    const reply = deferred();
    me(); fx.on("GET", INS_URL, reply.promise);
    const pending = rejects(getFarmInsuranceStatus(WORKER.id));
    await new Promise(r => setImmediate(r)); await new Promise(r => setImmediate(r));
    assert.ok(clock.delays().includes(INS_TIMEOUT));
    clock.fire(INS_TIMEOUT);
    const error = await pending;
    assert.ok(error instanceof FarmInsuranceStatusError);
    assert.equal(insCalls()[0].signal.aborted, true);
  });

  test("본문 수신 중 멈춤 → 시간 초과로 중단·거절", async () => {
    me(); fx.on("GET", INS_URL, call => stalledBody(call.signal));
    const pending = rejects(getFarmInsuranceStatus(WORKER.id));
    for (let i = 0; i < 4; i++) await new Promise(r => setImmediate(r));
    clock.fire(INS_TIMEOUT);
    assert.ok(await pending instanceof FarmInsuranceStatusError);
  });

  test("호출자 중단(요청 중) → 보험 요청 신호 중단, 거절", async () => {
    const reply = deferred();
    const caller = new AbortController();
    me(); fx.on("GET", INS_URL, reply.promise);
    const pending = rejects(getFarmInsuranceStatus(WORKER.id, caller.signal));
    for (let i = 0; i < 3; i++) await new Promise(r => setImmediate(r));
    caller.abort();
    await pending;
    assert.equal(insCalls()[0].signal.aborted, true);
  });

  test("이미 중단된 신호 → 보험 상태를 요청하지 않음", async () => {
    const caller = new AbortController(); caller.abort();
    me(); fx.on("GET", INS_URL, json(200, { status: "INSURED" })); me();
    await rejects(getFarmInsuranceStatus(WORKER.id, caller.signal));
    assert.deepEqual(insCalls(), []);
  });

  for (const outcome of ["성공", "실패"]) {
    test(outcome + " 완료 시 8초 타이머와 호출자 abort 리스너 정리", async () => {
      const caller = new AbortController();
      const added = [], removed = [];
      const add = caller.signal.addEventListener.bind(caller.signal), remove = caller.signal.removeEventListener.bind(caller.signal);
      caller.signal.addEventListener = (type, fn, opts) => { added.push(fn); add(type, fn, opts); };
      caller.signal.removeEventListener = (type, fn, opts) => { removed.push(fn); remove(type, fn, opts); };
      if (outcome === "성공") happy("LINK_REQUIRED"); else { me(); fx.on("GET", INS_URL, json(503, {})); }
      const run = getFarmInsuranceStatus(WORKER.id, caller.signal);
      if (outcome === "성공") assert.equal(await run, "LINK_REQUIRED"); else await rejects(run);
      assert.equal(added.length, 1);
      assert.deepEqual(removed, added, "같은 리스너 제거");
      assert.ok(!clock.delays().includes(INS_TIMEOUT), "8초 타이머 정리");
    });
  }

  test("조회 결과를 localStorage·sessionStorage에 저장하지 않음", async () => {
    happy("NOT_INSURED");
    await getFarmInsuranceStatus(WORKER.id);
    assert.equal(localStorage.length, 0);
    assert.equal(sessionStorage.length, 0);
  });
});
