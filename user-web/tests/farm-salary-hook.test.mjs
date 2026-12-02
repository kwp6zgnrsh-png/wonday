// useFarmSalaryAccount.ts 단위 테스트: 조회 상태, 중복 차단, 버전, 409·결과 미확정 잠금, 해제 후 조회 실패, 회원·화면 변경.
// jsdom + 모의 fetch. 실제 농업 서버·은행으로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CSRF_URL, DELETE_URL, INPUT, SALARY_URL, none, putOk, registered, salaryCalls, writes } from "./farm-salary-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmSalaryAccount } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSalaryAccount.ts");

const B = { ...WORKER, id: 1002, name: "가상 근로자 B" };
let fx, root, container, hook, logs, session;
function Harness({ memberId }) { hook = useFarmSalaryAccount(memberId); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount(memberId = WORKER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
async function run(fn) { let value; await act(async () => { value = await fn(); }); await settle(); return value; }
const gets = () => salaryCalls(fx).filter(c => c.init.method === "GET").length;
const noContent = () => new Response(null, { status: 204 });

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); logs = captureConsole(); session = WORKER;
  fx.always("GET", ME_URL, () => json(200, session)).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("최초 조회", () => {
  test("로딩 → 등록 계좌, 로딩 중에는 쓰기 불가", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, reply.promise);
    await mount();
    assert.deepEqual([hook.loading, hook.busy, hook.phase, hook.account], [true, true, "loading", null]);
    assert.equal(await run(() => hook.save(INPUT)), false);
    assert.equal(await run(() => hook.remove()), false);
    assert.deepEqual(writes(fx), []);
    reply.resolve(json(200, registered())); await settle();
    assert.deepEqual([hook.loading, hook.phase, hook.needsRefresh], [false, "ready", false]);
    assert.equal(hook.account.version, 3);
  });

  test("미등록(version 0)과 조회 실패를 구분, 실패는 미등록으로 바꾸지 않고 쓰기 불가", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.deepEqual(hook.account, none(0));
    await act(async () => { root.unmount(); }); root = null; container.remove();
    fx.on("GET", SALARY_URL, json(503, {}));
    await mount();
    assert.equal(hook.phase, "error");
    assert.equal(hook.account, null);
    assert.equal(hook.needsRefresh, true);
    assert.equal(hook.error.status, 503);
    assert.equal(await run(() => hook.save(INPUT)), false);
    assert.deepEqual(writes(fx), []);
  });
});

describe("저장·해제와 버전", () => {
  test("한 창 중복 클릭: 같은 tick의 두 번째 저장은 즉시 false, PUT 1회", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, reply.promise);
    await mount();
    let first, second;
    await act(async () => { first = hook.save(INPUT); second = hook.save(INPUT); await flush(6); });
    assert.equal(await second, false);
    assert.equal(hook.phase, "saving");
    assert.equal(hook.busy, true);
    reply.resolve(putOk()(writes(fx)[0])); await settle();
    assert.equal(await first, true);
    assert.equal(writes(fx).length, 1);
  });

  test("PUT 성공 응답의 새 버전을 다음 변경에 사용", async () => {
    fx.on("GET", SALARY_URL, json(200, registered({ version: 3 }))).on("PUT", SALARY_URL, putOk()).on("DELETE", DELETE_URL(4), noContent())
      .on("GET", SALARY_URL, json(200, none(5)));
    await mount();
    assert.equal(await run(() => hook.save(INPUT)), true);
    assert.equal(hook.account.version, 4);
    assert.equal(hook.notice, "급여 계좌를 저장했어요.");
    assert.equal(JSON.parse(writes(fx)[0].init.body).version, 3);
    assert.equal(await run(() => hook.remove()), true);
    assert.equal(writes(fx)[1].url, DELETE_URL(4));
  });

  test("DELETE 204 뒤 GET으로 최신 상태·버전 반영, 안내 문구", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("DELETE", DELETE_URL(3), noContent()).on("GET", SALARY_URL, json(200, none(4)));
    await mount();
    assert.equal(await run(() => hook.remove()), true);
    assert.deepEqual(hook.account, none(4));
    assert.match(hook.notice, /해제 요청이 처리됐어요/);
    assert.equal(gets(), 2);
  });
});

describe("409 버전 충돌", () => {
  for (const [label, action, method, url] of [["저장", h => h.save(INPUT), "PUT", SALARY_URL], ["해제", h => h.remove(), "DELETE", DELETE_URL(3)]]) {
    test(label + " 409 → blocked·needsRefresh, 추가 쓰기 차단, 자동 재전송 없음, 최신 GET 뒤 다시 저장 가능", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())).on(method, url, json(409, { code: "SALARY_ACCOUNT_VERSION_CONFLICT" }))
        .on("GET", SALARY_URL, json(200, registered({ version: 6, accountHolderName: "다른 화면 예금주" }))).on("PUT", SALARY_URL, putOk());
      await mount();
      assert.equal(await run(() => action(hook)), false);
      assert.deepEqual([hook.phase, hook.needsRefresh, hook.error.status], ["blocked", true, 409]);
      assert.equal(await run(() => hook.save(INPUT)), false);
      assert.equal(await run(() => hook.remove()), false);
      await settle(20);
      assert.equal(writes(fx).length, 1, "추가·자동 재전송 없음");
      assert.equal(await run(() => hook.refresh()), true);
      assert.equal(hook.account.version, 6);
      assert.equal(hook.needsRefresh, false);
      assert.equal(await run(() => hook.save(INPUT)), true);
      assert.equal(JSON.parse(writes(fx)[1].init.body).version, 6, "최신 버전으로 저장");
    });
  }
});

describe("결과 미확정", () => {
  const unknownCases = [
    ["PUT 통신 실패", "PUT", SALARY_URL, () => new TypeError("Failed to fetch")], ["PUT 503", "PUT", SALARY_URL, () => json(503, {})],
    ["PUT 잘못된 성공 응답", "PUT", SALARY_URL, () => putOk({ version: 9 })], ["DELETE 통신 실패", "DELETE", DELETE_URL(3), () => new TypeError("Failed to fetch")],
    ["DELETE 500", "DELETE", DELETE_URL(3), () => json(500, {})], ["DELETE 200(204 아님)", "DELETE", DELETE_URL(3), () => json(200, none(4))],
  ];
  for (const [label, method, url, reply] of unknownCases) {
    test(label + " → 추가 쓰기 차단, 최신 GET으로만 해소, 이전 쓰기 자동 재실행 없음", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())).on(method, url, reply()).on("GET", SALARY_URL, json(200, registered({ version: 4 })));
      await mount();
      assert.equal(await run(() => method === "PUT" ? hook.save(INPUT) : hook.remove()), false);
      assert.deepEqual([hook.phase, hook.needsRefresh], ["blocked", true]);
      assert.equal(await run(() => hook.save(INPUT)), false);
      assert.equal(await run(() => hook.remove()), false);
      assert.equal(await run(() => hook.refresh()), true);
      assert.equal(writes(fx).length, 1, "이전 쓰기 재실행 없음");
      assert.deepEqual([hook.phase, hook.needsRefresh, hook.account.version], ["ready", false, 4]);
    });
  }

  for (const [label, prepare] of [["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))],
    ["CSRF 헤더 이름 오류", () => fx.on("GET", CSRF_URL, json(200, { ...CSRF, headerName: "X-OTHER" }))]]) {
    test("쓰기 전 실패(" + label + ") → 서버 저장 가능성과 구분: 잠그지 않고 사용자가 다시 저장 가능", async () => {
      fx.on("GET", SALARY_URL, json(200, registered()));
      await mount();
      prepare();
      assert.equal(await run(() => hook.save(INPUT)), false);
      assert.deepEqual([hook.phase, hook.needsRefresh], ["ready", false]);
      assert.ok(hook.error);
      assert.deepEqual(writes(fx), []);
      fx.on("PUT", SALARY_URL, putOk());
      assert.equal(await run(() => hook.save(INPUT)), true);
    });
  }

  test("쓰기 진행 중 최신 조회 요청은 거부(쓰기 취소·중복 GET 없음)", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, reply.promise);
    await mount();
    let saving;
    await act(async () => { saving = hook.save(INPUT); await flush(6); });
    assert.equal(hook.refresh(), false);
    await settle();
    assert.equal(writes(fx)[0].signal.aborted, false);
    assert.equal(gets(), 1);
    reply.resolve(putOk()(writes(fx)[0])); await settle();
    assert.equal(await saving, true);
  });
});

describe("해제 후 조회 실패", () => {
  test("DELETE 204 → GET 실패: 해제 실패로 바꾸지 않음, 새 버전·미등록 상태를 만들지 않음, 재시도는 GET만", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("DELETE", DELETE_URL(3), noContent()).on("GET", SALARY_URL, json(503, {}))
      .on("GET", SALARY_URL, json(200, none(4)));
    await mount();
    assert.equal(await run(() => hook.remove()), false);
    assert.match(hook.notice, /해제 성공 응답을 받았지만 최신 상태는 확인하지 못했어요/);
    assert.equal(hook.error.status, 503, "오류는 최신 조회 실패");
    assert.equal(hook.account, null, "확인되지 않은 미등록·버전을 만들지 않음");
    assert.deepEqual([hook.phase, hook.needsRefresh], ["blocked", true]);
    assert.equal(await run(() => hook.remove()), false);
    assert.equal(await run(() => hook.refresh()), true);
    assert.equal(writes(fx).length, 1, "DELETE 자동·추가 재시도 없음");
    assert.deepEqual(hook.account, none(4));
  });

  test("DELETE 204 뒤 세션 확인 통신 실패도 해제 성공 응답 안내, 추가 쓰기 차단", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("DELETE", DELETE_URL(3), noContent());
    await mount();
    let calls = 0;
    fx.always("GET", ME_URL, () => (++calls === 3 ? new TypeError("Failed to fetch") : json(200, session)));
    assert.equal(await run(() => hook.remove()), false);
    assert.match(hook.notice, /해제 성공 응답을 받았지만/);
    assert.equal(hook.needsRefresh, true);
    assert.equal(await run(() => hook.save(INPUT)), false);
  });
});

describe("회원·화면 변경", () => {
  for (const [label, reply] of [["PUT 401", () => json(401, {})], ["PUT 403", () => json(403, {})]]) {
    test(label + " → 이전 계좌·버전 숨김, sessionBlocked, 쓰기 차단", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, reply());
      await mount();
      await run(() => hook.save(INPUT));
      assert.equal(hook.account, null);
      assert.equal(hook.sessionBlocked, true);
      assert.equal(await run(() => hook.save(INPUT)), false);
    });
  }

  test("쓰기 직전 계정 변경 감지 → 계좌 숨김·sessionBlocked, PUT 없음", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    session = B;
    await run(() => hook.save(INPUT));
    assert.equal(hook.account, null);
    assert.equal(hook.sessionBlocked, true);
    assert.deepEqual(writes(fx), []);
  });

  test("조회 401 → 계좌 없음·sessionBlocked", async () => {
    fx.on("GET", SALARY_URL, json(401, {}));
    await mount();
    assert.deepEqual([hook.account, hook.sessionBlocked], [null, true]);
  });

  test("회원 변경 → 이전 회원 계좌 즉시 미노출, 이전 회원의 늦은 조회 응답 무시", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", SALARY_URL, late.promise).on("GET", SALARY_URL, json(200, none(1)));
    await mount(WORKER.id);
    session = B;
    await mount(B.id);
    late.resolve(json(200, registered())); await settle();
    assert.deepEqual(hook.account, none(1));
  });

  test("다시 조회 중에는 이전 owner의 계좌를 표시하지 않음, 이전 조회의 늦은 응답 무시", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, json(200, registered())).on("GET", SALARY_URL, reply.promise);
    await mount();
    await run(() => hook.refresh());
    assert.deepEqual([hook.account, hook.loading], [null, true]);
    reply.resolve(json(200, registered({ version: 9 }))); await settle();
    assert.equal(hook.account.version, 9);
  });

  test("저장 중 화면 종료 → PUT 신호 중단, 늦은 응답에도 경고 없음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, late.promise);
    await mount();
    await act(async () => { void hook.save(INPUT); await flush(6); });
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(writes(fx)[0].signal.aborted, true);
    late.resolve(putOk()(writes(fx)[0])); await flush(12);
  });

  test("훅 상태·저장소에 계좌번호 원문이 없음", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, json(409, {}));
    await mount();
    await run(() => hook.save(INPUT));
    const snapshot = JSON.stringify({ account: hook.account, error: hook.error?.message, notice: hook.notice, phase: hook.phase });
    assert.ok(!snapshot.includes("1002123456789") && !snapshot.includes("1002-123-456789"));
    assert.equal(localStorage.length + sessionStorage.length, 0);
  });
});


describe("저장 전처리와 전송 알림 전달", () => {
  test("전처리 실패에는 알리지 않고 사용자가 다시 저장하면 PUT 직전 한 번 알림", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    let cleared = 0;
    const beforeSend = () => { cleared++; assert.equal(writes(fx).length, 0); };
    fx.on("GET", CSRF_URL, json(500, {}));
    assert.equal(await run(() => hook.save(INPUT, beforeSend)), false);
    assert.equal(cleared, 0);
    assert.equal(hook.needsRefresh, false);
    fx.on("PUT", SALARY_URL, putOk());
    assert.equal(await run(() => hook.save(INPUT, beforeSend)), true);
    assert.equal(cleared, 1);
    assert.equal(writes(fx).length, 1);
  });
});


describe("PR67 P2: pagehide 무효화와 pageshow 재조회", () => {
  async function event(name) {
    await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: true }); window.dispatchEvent(e); });
    await settle();
  }
  for (const stage of ["CSRF", "마지막 /me"]) {
    test(stage + " 대기 중 이탈·즉시 복원 → 늦은 응답 전에도 GET, PUT 없음", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())); await mount();
      const late = lateIgnoringAbort();
      if (stage === "CSRF") fx.on("GET", CSRF_URL, late.promise);
      else fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, late.promise);
      let saving;
      await act(async () => { saving = hook.save(INPUT); await flush(8); });
      await event("pagehide");
      assert.equal(await run(() => hook.save(INPUT)), false);
      assert.equal(await run(() => hook.remove()), false);
      assert.equal(hook.refresh(), false, "숨겨진 페이지에서 새 요청 없음");
      fx.on("GET", SALARY_URL, json(200, registered({ version: 8 })));
      await event("pageshow");
      assert.equal(hook.account.version, 8);
      assert.equal(gets(), 2);
      late.resolve(json(200, stage === "CSRF" ? CSRF : WORKER)); await settle();
      assert.equal(await saving, false);
      assert.deepEqual(writes(fx), []);
      assert.equal(hook.account.version, 8);
    });
  }
  for (const method of ["PUT", "DELETE"]) {
    test(method + " 전송 후 이탈·즉시 복원 → 최신 버전만 반영, 재전송 없음", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())); await mount();
      const late = lateIgnoringAbort();
      fx.on(method, method === "PUT" ? SALARY_URL : DELETE_URL(3), late.promise);
      let writing;
      await act(async () => { writing = method === "PUT" ? hook.save(INPUT) : hook.remove(); await flush(8); });
      assert.equal(writes(fx).length, 1);
      fx.on("GET", SALARY_URL, json(200, registered({ version: 9 })));
      await event("pagehide"); await event("pageshow");
      assert.equal(hook.account.version, 9);
      assert.equal(hook.phase, "ready");
      late.resolve(method === "PUT" ? putOk()(writes(fx)[0]) : noContent()); await settle();
      assert.equal(await writing, false);
      assert.equal(hook.account.version, 9);
      assert.equal(writes(fx).length, 1);
      assert.equal(gets(), 2);
    });
  }
});


// 검증자 추가(2026-12-01 pr67-review-recheck): 최초 조회 중 이탈·복원, 복원 뒤 409 보호 유지.
describe("검증자 추가: PR67 P2 보완", () => {
  async function event(name, persisted = true) {
    await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); });
    await settle();
  }
  test("최초 GET 대기 중 이탈·복원 → 새 GET 결과 유지, 늦은 최초 GET 응답이 덮어쓰지 않음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", SALARY_URL, late.promise);
    await mount();
    assert.equal(hook.loading, true);
    await event("pagehide");
    fx.on("GET", SALARY_URL, json(200, registered({ version: 8 })));
    await event("pageshow");
    assert.equal(hook.account.version, 8);
    late.resolve(json(200, registered({ version: 1 }))); await settle();
    assert.equal(hook.account.version, 8, "늦은 최초 응답 무시");
    assert.equal(gets(), 2);
  });
  test("pageshow(persisted=false)는 조회를 예약하지 않음", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    await event("pageshow", false);
    assert.equal(gets(), 1);
  });
  test("복원 뒤 저장 409 → 최신 조회 요구·자동 재전송 없음 유지", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    await event("pagehide");
    fx.on("GET", SALARY_URL, json(200, registered({ version: 5 })));
    await event("pageshow");
    fx.on("PUT", SALARY_URL, json(409, {}));
    assert.equal(await run(() => hook.save(INPUT)), false);
    assert.equal(hook.needsRefresh, true);
    assert.equal(JSON.parse(writes(fx)[0].init.body).version, 5, "복원 뒤 조회 버전 사용");
    assert.equal(await run(() => hook.save(INPUT)), false);
    assert.equal(writes(fx).length, 1);
  });
});
