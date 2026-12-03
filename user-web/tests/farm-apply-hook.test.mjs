// useFarmApplication.ts 단위 테스트: 중복 차단, 요청 키·선택 스냅샷, 미확정 재확인, 거절 후 새 지원, 늦은 응답.
// jsdom + 모의 fetch. 실제 서버·브라우저는 사용하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { APPLY_URL, CSRF_URL, UUID_V4, bodyOf, headerOf, installApplyTimers, postCalls, receiptFor } from "./farm-apply-support.mjs";
import { CSRF } from "./farm-login-support.mjs";
import { captureConsole, storageDump } from "./farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmApplication } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmApplication.ts");

let fx, clock, root, container, hook, logs, member;
function Harness({ memberId, postingId }) { hook = useFarmApplication(memberId, postingId); return null; }
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function mount(memberId = WORKER.id, postingId = 7) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, postingId })); });
  await settle();
}
async function run(fn) { let value; await act(async () => { value = await fn(); }); await settle(); return value; }
const A = [{ workScheduleId: 103, termsVersion: 2 }, { workScheduleId: 101, termsVersion: 1 }];

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers(); logs = captureConsole(); member = WORKER;
  fx.always("GET", ME_URL, () => json(200, member));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("최초 전송과 중복 차단", () => {
  test("중복 호출 → POST 1회, 두 번째는 null, 진행 중 phase=submitting", async () => {
    const reply = deferred();
    fx.on("POST", APPLY_URL(7), reply.promise);
    await mount();
    let first, second;
    await act(async () => { first = hook.submit(A); second = hook.submit(A); });
    assert.equal(await second, null);
    await settle();
    assert.equal(hook.phase, "submitting");
    assert.equal(postCalls(fx).length, 1);
    reply.resolve(receiptFor(7)({ init: postCalls(fx)[0].init }));
    await settle();
    assert.equal((await first).status, 201);
    assert.equal(hook.phase, "success");
    assert.equal(postCalls(fx).length, 1);
  });

  test("선택 내용을 일정 ID 오름차순으로 고정, 조건 버전 그대로, UUID v4 키", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7));
    await mount();
    const result = await run(() => hook.submit(A));
    const post = postCalls(fx)[0];
    assert.deepEqual(bodyOf(post), { schedules: [{ workScheduleId: 101, termsVersion: 1 }, { workScheduleId: 103, termsVersion: 2 }] });
    assert.match(headerOf(post, "Idempotency-Key"), UUID_V4);
    assert.equal(result.status, 201);
    assert.deepEqual(hook.result.applications.map(a => a.workScheduleId), [101, 103]);
  });

  test("호출 후 원본 배열을 바꿔도 전송 내용은 고정(스냅샷)", async () => {
    const reply = deferred();
    fx.on("POST", APPLY_URL(7), reply.promise).on("POST", APPLY_URL(7), receiptFor(7, 200));
    await mount();
    const rows = [{ workScheduleId: 101, termsVersion: 1 }];
    await act(async () => { void hook.submit(rows); });
    rows[0].termsVersion = 99; rows.push({ workScheduleId: 102, termsVersion: 1 });
    reply.resolve(json(500, {}));
    await settle();
    assert.equal(hook.phase, "uncertain");
    await run(() => hook.retry());
    assert.deepEqual(bodyOf(postCalls(fx)[1]), { schedules: [{ workScheduleId: 101, termsVersion: 1 }] });
  });
});

describe("미확정 결과와 같은 요청 재확인", () => {
  test("500 → uncertain: 새 지원·reset 차단, retry는 같은 키·같은 본문·새 CSRF, 200 → 기존 접수 결과", async () => {
    let csrfCount = 0;
    fx.always("GET", CSRF_URL, () => json(200, { ...CSRF, token: "csrf-" + (++csrfCount) }));
    fx.on("POST", APPLY_URL(7), json(500, {})).on("POST", APPLY_URL(7), receiptFor(7, 200));
    await mount();
    await run(() => hook.submit(A));
    assert.equal(hook.phase, "uncertain");
    assert.equal(hook.error.outcomeUnknown, true);
    assert.equal(await run(() => hook.submit([{ workScheduleId: 105, termsVersion: 1 }])), null, "새 지원 차단");
    await run(() => hook.reset());
    assert.equal(hook.phase, "uncertain", "미확정에서 reset 불가");
    assert.equal(postCalls(fx).length, 1);
    const result = await run(() => hook.retry());
    const [first, second] = postCalls(fx);
    assert.equal(headerOf(second, "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
    assert.equal(second.init.body, first.init.body);
    assert.deepEqual([headerOf(first, "X-CSRF-TOKEN"), headerOf(second, "X-CSRF-TOKEN")], ["csrf-1", "csrf-2"], "CSRF는 새로 조회");
    assert.equal(result.status, 200);
    assert.equal(hook.phase, "success");
    assert.equal(hook.result.status, 200);
  });

  test("미확정 재확인도 실패하면 계속 uncertain, 같은 키 유지, 자동 재전송 없음", async () => {
    fx.on("POST", APPLY_URL(7), new TypeError("Failed to fetch")).on("POST", APPLY_URL(7), json(503, {}));
    await mount();
    await run(() => hook.submit(A));
    await run(() => hook.retry());
    assert.equal(hook.phase, "uncertain");
    assert.equal(postCalls(fx).length, 2);
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
    await settle(30);
    assert.equal(postCalls(fx).length, 2);
  });

  for (const [label, url, reply] of [
    ["CSRF 500", CSRF_URL, () => json(500, {})],
    ["CSRF 403", CSRF_URL, () => json(403, {})],
    ["/me 통신 실패", ME_URL, () => new TypeError("Failed to fetch")],
    ["/me 401", ME_URL, () => json(401, {})],
  ]) {
    test("최초 POST 미확정 → 재확인 전처리 실패(" + label + ") → 미확정·키 유지 → 재확인 200", async () => {
      fx.on("POST", APPLY_URL(7), new TypeError("Failed to fetch"));
      await mount();
      await run(() => hook.submit(A));
      const first = postCalls(fx)[0];
      assert.equal(hook.phase, "uncertain");
      fx.on("GET", url, reply());
      await run(() => hook.retry());
      assert.equal(postCalls(fx).length, 1, "재확인 POST는 전처리 실패로 전송되지 않음");
      assert.equal(hook.error.requestSent, false);
      assert.equal(hook.error.outcomeUnknown, false, "이번 호출 전처리 실패와 최초 미확정을 구분");
      assert.equal(hook.phase, "uncertain", "최초 POST의 미확정은 계속 유지");
      await run(() => hook.reset());
      assert.equal(hook.phase, "uncertain");
      assert.equal(await run(() => hook.submit([{ workScheduleId: 105, termsVersion: 9 }])), null);
      assert.equal(postCalls(fx).length, 1, "새 키 지원 차단");
      fx.on("POST", APPLY_URL(7), receiptFor(7, 200));
      const confirmed = await run(() => hook.retry());
      const second = postCalls(fx)[1];
      assert.equal(headerOf(second, "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
      assert.equal(second.init.body, first.init.body);
      assert.equal(confirmed.status, 200);
      assert.equal(hook.phase, "success");
      assert.equal(hook.sessionBlocked, false);
    });
  }

  test("미확정 이후 같은 요청 POST의 명시적 조건 거절은 전처리 실패와 구분해 새 조건 확인 허용", async () => {
    fx.on("POST", APPLY_URL(7), new TypeError("Failed to fetch"))
      .on("POST", APPLY_URL(7), json(409, { code: "SCHEDULE_TERMS_CHANGED" }));
    await mount();
    await run(() => hook.submit(A));
    await run(() => hook.retry());
    assert.equal(hook.error.requestSent, true);
    assert.equal(hook.phase, "rejected", "서버가 같은 요청을 명시적으로 거절한 경우");
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
    await run(() => hook.reset());
    assert.equal(hook.phase, "idle");
  });

  for (const label of ["다른 회원", "로그아웃"]) {
    test("성공 후 " + label + " 감지 → receipt 숨김 유지 → 동일 회원 재확인 성공 때만 다시 표시", async () => {
      let session = WORKER;
      fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
      fx.on("POST", APPLY_URL(7), receiptFor(7));
      await mount();
      const original = await run(() => hook.submit(A));
      const first = postCalls(fx)[0];
      session = label === "다른 회원" ? { ...WORKER, id: 1002 } : null;
      await run(() => hook.retry());
      assert.equal(hook.sessionBlocked, true);
      assert.equal(hook.result, null, "기존 성공의 공개 반환을 차단");
      assert.equal(postCalls(fx).length, 1, "다른 세션으로 POST 없음");
      await run(() => hook.reset());
      assert.equal(hook.sessionBlocked, true);
      assert.equal(await run(() => hook.submit(A)), null);

      fx.on("GET", ME_URL, new TypeError("Failed to fetch"));
      await run(() => hook.retry());
      assert.equal(hook.error.sessionChanged, false);
      assert.equal(hook.sessionBlocked, true, "후속 일시 실패가 표시 제한을 해제하지 않음");
      assert.equal(hook.result, null);

      session = WORKER;
      const reply = deferred();
      fx.on("POST", APPLY_URL(7), reply.promise);
      let confirmation;
      await act(async () => { confirmation = hook.retry(); });
      await settle();
      assert.equal(hook.phase, "submitting");
      assert.equal(hook.sessionBlocked, true);
      assert.equal(hook.result, null, "error가 비워지는 재확인 대기 중에도 이전 receipt 미표시");
      const second = postCalls(fx)[1];
      assert.equal(headerOf(second, "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
      assert.equal(second.init.body, first.init.body);
      reply.resolve(receiptFor(7, 200)(second));
      await settle();
      assert.equal((await confirmation).status, 200);
      assert.equal(hook.sessionBlocked, false);
      assert.deepEqual(hook.result.applications, original.applications);
    });
  }

  test("확인된 성공의 일시적 재확인 실패는 새 미확정 요청으로 만들지 않아 reset·새 날짜 지원 가능", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7))
      .on("POST", APPLY_URL(7), json(500, {})).on("POST", APPLY_URL(7), receiptFor(7));
    await mount();
    await run(() => hook.submit(A));
    const first = postCalls(fx)[0];
    await run(() => hook.retry());
    assert.equal(hook.phase, "success");
    assert.equal(hook.sessionBlocked, false);
    assert.ok(hook.result);
    await run(() => hook.reset());
    assert.equal(hook.phase, "idle");
    const next = await run(() => hook.submit([{ workScheduleId: 105, termsVersion: 1 }]));
    assert.equal(next.status, 201);
    assert.notEqual(headerOf(postCalls(fx)[2], "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
  });

  test("성공 후 재확인 200: 같은 키·본문, 지원 ID·회차·최초 시각 유지", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7, 201)).on("POST", APPLY_URL(7), receiptFor(7, 200));
    await mount();
    const first = await run(() => hook.submit(A));
    const second = await run(() => hook.retry());
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
    assert.equal(postCalls(fx)[1].init.body, postCalls(fx)[0].init.body);
    assert.equal(second.status, 200);
    assert.deepEqual(second.applications.map(a => [a.applicationId, a.applicationRound, a.appliedAt]),
      first.applications.map(a => [a.applicationId, a.applicationRound, a.appliedAt]));
    assert.equal(hook.result.status, 200);
  });

  test("이미 확인된 성공은 재확인 실패(500·형식 오류)로 사라지지 않음", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7)).on("POST", APPLY_URL(7), json(500, {})).on("POST", APPLY_URL(7), json(200, { jobPostingId: 8, applications: [] }));
    await mount();
    await run(() => hook.submit(A));
    await run(() => hook.retry());
    assert.equal(hook.phase, "success");
    assert.equal(hook.result.status, 201);
    assert.ok(hook.error);
    await run(() => hook.retry());
    assert.equal(hook.phase, "success");
    assert.equal(hook.result.applications.length, 2);
  });
});

describe("확정된 거절 후 새 지원", () => {
  test("409 SCHEDULE_TERMS_CHANGED → rejected: retry·submit 차단, reset 후 새 키·새 조건 버전", async () => {
    fx.on("POST", APPLY_URL(7), json(409, { code: "SCHEDULE_TERMS_CHANGED" })).on("POST", APPLY_URL(7), receiptFor(7));
    await mount();
    await run(() => hook.submit(A));
    assert.equal(hook.phase, "rejected");
    assert.equal(hook.error.code, "SCHEDULE_TERMS_CHANGED");
    assert.equal(await run(() => hook.retry()), null, "거절 후 같은 키 재전송 없음");
    assert.equal(await run(() => hook.submit(A)), null, "reset 전 새 지원 없음");
    assert.equal(postCalls(fx).length, 1);
    await run(() => hook.reset());
    assert.equal(hook.phase, "idle");
    assert.equal(hook.error, null);
    await run(() => hook.submit([{ workScheduleId: 101, termsVersion: 2 }, { workScheduleId: 103, termsVersion: 3 }]));
    const [first, second] = postCalls(fx);
    assert.notEqual(headerOf(second, "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
    assert.deepEqual(bodyOf(second).schedules.map(s => s.termsVersion), [2, 3]);
    assert.equal(hook.phase, "success");
  });

  test("POST 전 실패(CSRF 403) → rejected(미확정 아님), POST 없음", async () => {
    fx.always("GET", CSRF_URL, () => json(403, {}));
    await mount();
    await run(() => hook.submit(A));
    assert.equal(hook.phase, "rejected");
    assert.equal(hook.error.outcomeUnknown, false);
    assert.equal(postCalls(fx).length, 0);
  });

  test("성공 후 reset → 다음 submit은 새 키", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7)).on("POST", APPLY_URL(7), receiptFor(7, 201, { base: 9100, round: 2 }));
    await mount();
    await run(() => hook.submit(A));
    await run(() => hook.reset());
    assert.equal(hook.result, null);
    await run(() => hook.submit(A));
    assert.notEqual(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
  });
});

describe("계정·공고 변경과 늦은 응답", () => {
  for (const [label, next] of [["계정 변경", { memberId: 1002, postingId: 7 }], ["공고 변경", { memberId: WORKER.id, postingId: 8 }]]) {
    test(`${label}: 대기 POST 중단, 늦은 성공 미표시, submit 결과 null`, async () => {
      const late = lateIgnoringAbort();
      fx.on("POST", APPLY_URL(7), late.promise);
      await mount();
      let pending;
      await act(async () => { pending = hook.submit(A); });
      await settle();
      assert.equal(postCalls(fx).length, 1);
      if (next.memberId !== WORKER.id) member = { ...WORKER, id: next.memberId };
      await mount(next.memberId, next.postingId);
      assert.equal(postCalls(fx)[0].signal.aborted, true);
      late.resolve(receiptFor(7)({ init: postCalls(fx)[0].init }));
      await settle();
      assert.equal(await pending, null);
      assert.equal(hook.phase, "idle");
      assert.equal(hook.result, null);
    });
  }

  test("unmount 중 대기 POST → 중단, 늦은 응답으로 경고 없음, 결과 null", async () => {
    const late = lateIgnoringAbort();
    fx.on("POST", APPLY_URL(7), late.promise);
    await mount();
    let pending;
    await act(async () => { pending = hook.submit(A); });
    await settle();
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(postCalls(fx)[0].signal.aborted, true);
    late.resolve(receiptFor(7)({ init: postCalls(fx)[0].init }));
    await flush(10);
    assert.equal(await pending, null);
  });

  test("이전 공고의 성공 결과는 다른 공고에서 보이지 않음", async () => {
    fx.on("POST", APPLY_URL(7), receiptFor(7));
    await mount();
    await run(() => hook.submit(A));
    assert.equal(hook.phase, "success");
    await mount(WORKER.id, 8);
    assert.equal(hook.phase, "idle");
    assert.equal(hook.result, null);
    assert.equal(await run(() => hook.retry()), null, "다른 공고에서 이전 키 재확인 없음");
    assert.equal(postCalls(fx).length, 1);
  });
});

describe("요청 키 보관 범위", () => {
  test("키·스냅샷을 localStorage·sessionStorage·console에 남기지 않음", async () => {
    fx.on("POST", APPLY_URL(7), json(500, {})).on("POST", APPLY_URL(7), receiptFor(7, 200));
    await mount();
    await run(() => hook.submit(A));
    await run(() => hook.retry());
    const key = headerOf(postCalls(fx)[0], "Idempotency-Key");
    const dump = storageDump();
    assert.ok(!dump.includes(key));
    assert.ok(!dump.includes("workScheduleId"));
    assert.ok(!logs.lines.join("\n").includes(key));
  });
});
