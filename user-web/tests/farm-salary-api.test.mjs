// farmSalaryAccountApi.ts 단위 테스트. /me·CSRF·계좌 API는 모두 모의 fetch이며 실제 농업 서버·은행으로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, html, installDom, installFetch, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, DELETE_URL, INPUT, NORMALIZED, SALARY_URL, TIMEOUT, mask, none, putOk, registered, salaryCalls, writes } from "./farm-salary-support.mjs";

installDom();
const vite = await viteServer();
after(() => vite.close());
const { FarmSalaryAccountError, getSalaryAccount, normalizeSalaryAccount, removeSalaryAccount, replaceSalaryAccount } =
  await vite.ssrLoadModule("/src/domains/farm/api/farmSalaryAccountApi.ts");

const SECRET = "<b>서버 원문 SERVER-RAW 1002123456789</b>";
let fx, clock;
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([TIMEOUT]); });
afterEach(() => clock.restore());

async function rejects(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail("거절되어야 함");
}
const me = (reply = () => json(200, WORKER)) => fx.on("GET", ME_URL, reply);
const csrf = (body = CSRF) => fx.on("GET", CSRF_URL, json(200, body));
const order = () => fx.calls.map(c => c.method + " " + c.url);
// GET: /me → GET → /me
const getFlow = reply => { me(); fx.on("GET", SALARY_URL, reply); me(); };
// 쓰기: /me → CSRF → /me → PUT/DELETE → /me
const writeFlow = (method, url, reply) => { me(); csrf(); me(); fx.on(method, url, reply); me(); };
const put = (version = 3, input = INPUT) => replaceSalaryAccount(WORKER.id, input, version);
const raw = (status, text, type = "application/json") => new Response(text, { status, headers: { "Content-Type": type } });

describe("조회(GET)와 응답 검증", () => {
  test("/me → GET → /me, same-origin·no-store·redirect:error·Accept만, CSRF·본문 없음", async () => {
    getFlow(json(200, registered()));
    const state = await getSalaryAccount(WORKER.id);
    assert.deepEqual(order(), ["GET " + ME_URL, "GET " + SALARY_URL, "GET " + ME_URL]);
    const { init } = salaryCalls(fx)[0];
    assert.equal(init.method, "GET");
    assert.equal(init.credentials, "same-origin");
    assert.equal(init.cache, "no-store");
    assert.equal(init.redirect, "error");
    assert.deepEqual(init.headers, { Accept: "application/json" });
    assert.equal(init.body, undefined);
    assert.deepEqual(state, registered());
  });

  test("미등록·version 0 정상, 추가 응답 필드는 상태에 복사하지 않음", async () => {
    getFlow(json(200, { ...none(0), accountNumber: "1002123456789", internal: "x" }));
    const state = await getSalaryAccount(WORKER.id);
    assert.deepEqual(state, none(0));
    assert.deepEqual(Object.keys(state).sort(), ["accountHolderName", "bankCode", "maskedAccountNumber", "registered", "version"]);
    getFlow(json(200, { ...registered(), accountNumber: "1002123456789" }));
    assert.equal("accountNumber" in await getSalaryAccount(WORKER.id), false);
  });

  test("마스킹 형식: 4자리 이하 전체 별표·30자리(별표 26+4) 허용", async () => {
    for (const masked of ["*", "****", "*6789", "*".repeat(26) + "1234"]) {
      getFlow(json(200, registered({ maskedAccountNumber: masked })));
      assert.equal((await getSalaryAccount(WORKER.id)).maskedAccountNumber, masked);
    }
  });

  for (const [label, id] of [["0", 0], ["음수", -1], ["소수", 1.5], ["문자열", "1001"], ["null", null]]) {
    test("회원 ID " + label + " → 요청 없이 401·sessionChanged", async () => {
      const error = await rejects(getSalaryAccount(id));
      assert.ok(error instanceof FarmSalaryAccountError);
      assert.equal(error.status, 401);
      assert.equal(error.sessionChanged, true);
      assert.deepEqual(fx.calls, []);
    });
  }

  for (const [label, reply] of [["로그인 만료", () => json(401, {})], ["다른 근로자", () => json(200, { ...WORKER, id: 1002 })], ["고용주", () => json(200, EMPLOYER)]]) {
    test("조회 전 /me " + label + " → 계좌 요청 없이 sessionChanged", async () => {
      me(reply);
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.equal(error.sessionChanged, true);
      assert.deepEqual(salaryCalls(fx), []);
    });
    test("조회 후 /me " + label + " → 받은 계좌를 반환하지 않음", async () => {
      me(); fx.on("GET", SALARY_URL, json(200, registered())); me(reply);
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.equal(error.sessionChanged, true);
    });
  }

  const badBodies = [
    ["객체 아님", []], ["registered 누락", { ...registered(), registered: undefined }], ["registered 문자열", { ...registered(), registered: "true" }],
    ["version 음수", registered({ version: -1 })], ["version 소수", registered({ version: 1.5 })], ["version 문자열", registered({ version: "3" })],
    ["version 안전 범위 밖", registered({ version: Number.MAX_SAFE_INTEGER + 1 })], ["은행 코드 2자리", registered({ bankCode: "04" })],
    ["은행 코드 4자리", registered({ bankCode: "0040" })], ["은행 코드 숫자형", registered({ bankCode: 4 })],
    ["마스킹 없는 원문", registered({ maskedAccountNumber: "1002123456789" })], ["마스킹 끝 3자리", registered({ maskedAccountNumber: "***456" })],
    ["마스킹 별표 27개", registered({ maskedAccountNumber: "*".repeat(27) + "1234" })], ["빈 예금주", registered({ accountHolderName: "  " })],
    ["101자 예금주", registered({ accountHolderName: "가".repeat(101) })], ["등록인데 번호 null", registered({ maskedAccountNumber: null })],
    ["미등록인데 은행 있음", { ...none(1), bankCode: "004" }], ["미등록인데 번호 있음", { ...none(1), maskedAccountNumber: "****" }],
    ["미등록인데 예금주 있음", { ...none(1), accountHolderName: "가상" }], ["미등록 필드 누락", { registered: false, version: 0 }],
  ];
  for (const [label, body] of badBodies) {
    test("잘못된 응답(" + label + ") → 거절, 미등록으로 바꾸지 않음", async () => {
      getFlow(json(200, body));
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.ok(error instanceof FarmSalaryAccountError);
      assert.equal(error.outcomeUnknown, false, "GET은 결과 미확정이 아님");
    });
  }

  for (const [label, response] of [["HTML 200", () => html(200)], ["깨진 JSON 200", () => raw(200, "{")], ["Content-Type 없음", () => new Response("{}", { status: 200 })],
    ["404", () => json(404, { code: "NOT_FOUND" })], ["500", () => json(500, { message: SECRET })], ["503", () => json(503, {})]]) {
    test("조회 실패(" + label + ") → 오류, 미등록 상태를 만들지 않음, 서버 원문 미노출", async () => {
      getFlow(response());
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.ok(error instanceof FarmSalaryAccountError);
      assert.ok(!error.message.includes("SERVER-RAW") && !error.message.includes("1002123456789"));
    });
  }

  for (const status of [401, 403]) {
    test("조회 " + status + "(깨진 JSON이어도) → status·sessionChanged", async () => {
      me(); fx.on("GET", SALARY_URL, raw(status, "{oops"));
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.equal(error.status, status);
      assert.equal(error.sessionChanged, true);
    });
  }
});

describe("입력 정규화", () => {
  test("하이픈 제거·앞자리 0 보존·예금주 앞뒤 공백 제거", () => {
    assert.deepEqual(normalizeSalaryAccount(INPUT), NORMALIZED);
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountNumber: "0012-0034" }).accountNumber, "00120034");
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountNumber: "0" }).accountNumber, "0");
  });

  test("은행 대표 형식과 무관하게 숫자 1~30자리 허용(우리은행 대표 13자리 밖 1자리·30자리)", () => {
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountNumber: "7" }).accountNumber, "7");
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountNumber: "1".repeat(30) }).accountNumber, "1".repeat(30));
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountNumber: "12-34-56-78-90-12-34-56-78-90-12-34-56-78-90" }).accountNumber, "123456789012345678901234567890");
  });

  for (const [label, accountNumber] of [["빈 값", ""], ["하이픈만", "---"], ["31자리", "1".repeat(31)], ["문자", "1002a123"], ["공백", "1002 123"],
    ["마스킹 문자열", "*********6789"], ["전각 숫자", "１００２"], ["유니코드 대시", "1002–123"], ["점", "1002.123"], ["101자 하이픈", "1-".repeat(51)]]) {
    test("계좌번호 " + label + " → 400 거절", () => {
      assert.throws(() => normalizeSalaryAccount({ ...INPUT, accountNumber }), error => error instanceof FarmSalaryAccountError && error.status === 400);
    });
  }

  for (const [label, bankCode] of [["빈 값", ""], ["2자리", "02"], ["4자리", "0200"], ["문자", "abc"], ["custom", "custom"], ["공백 포함", " 020"]]) {
    test("은행 코드 " + label + " → 400 거절", () => {
      assert.throws(() => normalizeSalaryAccount({ ...INPUT, bankCode }), error => error.status === 400);
    });
  }

  test("예금주: 공백만·101자 거절, 앞뒤 공백 제외 100자 허용", () => {
    assert.throws(() => normalizeSalaryAccount({ ...INPUT, accountHolderName: "   " }), error => error.status === 400);
    assert.throws(() => normalizeSalaryAccount({ ...INPUT, accountHolderName: "가".repeat(101) }), error => error.status === 400);
    assert.equal(normalizeSalaryAccount({ ...INPUT, accountHolderName: " " + "가".repeat(100) + " " }).accountHolderName, "가".repeat(100));
  });

  test("잘못된 입력이면 PUT 요청 자체를 보내지 않음", async () => {
    await rejects(put(3, { ...INPUT, accountNumber: "*********6789" }));
    assert.deepEqual(fx.calls, []);
  });
});

describe("CSRF", () => {
  test("PUT: /me → 새 CSRF → /me → PUT → /me, X-CSRF-TOKEN 한 개", async () => {
    writeFlow("PUT", SALARY_URL, putOk());
    await put();
    assert.deepEqual(order(), ["GET " + ME_URL, "GET " + CSRF_URL, "GET " + ME_URL, "PUT " + SALARY_URL, "GET " + ME_URL]);
    const headers = writes(fx)[0].init.headers;
    assert.equal(headers["X-CSRF-TOKEN"], CSRF.token);
    assert.equal(Object.keys(headers).filter(k => /csrf|xsrf/i.test(k)).length, 1);
  });

  test("요청마다 새 CSRF 조회, X-XSRF-TOKEN 이름도 허용", async () => {
    me(); csrf({ ...CSRF, headerName: "X-XSRF-TOKEN", token: "xsrf-a" }); me(); fx.on("DELETE", DELETE_URL(3), new Response(null, { status: 204 })); me();
    await removeSalaryAccount(WORKER.id, 3);
    assert.equal(writes(fx)[0].init.headers["X-XSRF-TOKEN"], "xsrf-a");
    writeFlow("DELETE", DELETE_URL(4), new Response(null, { status: 204 }));
    await removeSalaryAccount(WORKER.id, 4);
    assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 2);
  });

  for (const [label, body] of [["허용 밖 이름 X-CSRF", { ...CSRF, headerName: "X-CSRF" }], ["Authorization", { ...CSRF, headerName: "Authorization" }],
    ["Cookie", { ...CSRF, headerName: "Cookie" }], ["Content-Type", { ...CSRF, headerName: "Content-Type" }], ["빈 토큰", { ...CSRF, token: "" }],
    ["공백 토큰", { ...CSRF, token: "   " }], ["개행 토큰", { ...CSRF, token: "abc\ndef" }], ["CR 토큰", { ...CSRF, token: "abc\rdef" }],
    ["헤더 이름 누락", { token: "abc" }], ["객체 아님", ["X-CSRF-TOKEN", "abc"]]]) {
    test("CSRF " + label + " → 쓰기 요청 없음, 결과 미확정 아님", async () => {
      me(); fx.on("GET", CSRF_URL, json(200, body)); me();
      const error = await rejects(put());
      assert.ok(error instanceof FarmSalaryAccountError);
      assert.equal(error.outcomeUnknown, false);
      assert.deepEqual(writes(fx), []);
    });
  }

  for (const [label, reply] of [["403", json(403, {})], ["500", json(500, {})], ["통신 실패", new TypeError("Failed to fetch")]]) {
    test("CSRF 조회 " + label + " → 쓰기 요청 없음", async () => {
      me(); fx.on("GET", CSRF_URL, reply);
      const error = await rejects(removeSalaryAccount(WORKER.id, 3));
      assert.equal(error.outcomeUnknown, false);
      assert.deepEqual(writes(fx), []);
    });
  }

  test("CSRF 조회 뒤 /me가 다른 회원 → 쓰기 요청 없음·sessionChanged", async () => {
    me(); csrf(); me(() => json(200, { ...WORKER, id: 1002 }));
    const error = await rejects(put());
    assert.equal(error.sessionChanged, true);
    assert.deepEqual(writes(fx), []);
  });

  test("토큰을 URL·저장소·오류 문구에 노출하지 않음", async () => {
    writeFlow("PUT", SALARY_URL, json(409, { code: "SALARY_ACCOUNT_VERSION_CONFLICT", message: CSRF.token }));
    const error = await rejects(put());
    assert.ok(!error.message.includes(CSRF.token));
    assert.ok(fx.calls.every(c => !c.url.includes(CSRF.token)));
    assert.equal(localStorage.length + sessionStorage.length, 0);
  });
});

describe("PUT·DELETE와 버전", () => {
  test("PUT 본문은 정규화된 계좌 전체 + 조회 당시 version, Content-Type JSON", async () => {
    writeFlow("PUT", SALARY_URL, putOk());
    const state = await put(7);
    const call = writes(fx)[0];
    assert.equal(call.init.method, "PUT");
    assert.deepEqual(JSON.parse(call.init.body), { ...NORMALIZED, version: 7 });
    assert.equal(call.init.headers["Content-Type"], "application/json");
    assert.equal(call.init.credentials, "same-origin");
    assert.equal(call.init.redirect, "error");
    assert.deepEqual(state, { registered: true, bankCode: "020", maskedAccountNumber: mask("1002123456789"), accountHolderName: "가상 예금주", version: 8 });
  });

  test("DELETE는 version 쿼리만, 본문·Content-Type 없음, 204만 성공", async () => {
    writeFlow("DELETE", DELETE_URL(5), new Response(null, { status: 204 }));
    assert.equal(await removeSalaryAccount(WORKER.id, 5), undefined);
    const call = writes(fx)[0];
    assert.equal(call.url, DELETE_URL(5));
    assert.equal(call.init.body, undefined);
    assert.equal(call.init.headers["Content-Type"], undefined);
  });

  for (const [label, version] of [["음수", -1], ["소수", 1.5], ["문자열", "3"], ["NaN", NaN], ["안전 범위 최댓값", Number.MAX_SAFE_INTEGER], ["범위 밖", Number.MAX_SAFE_INTEGER + 2]]) {
    test("version " + label + " → PUT·DELETE 모두 요청 없음", async () => {
      await rejects(put(version));
      await rejects(removeSalaryAccount(WORKER.id, version));
      assert.deepEqual(fx.calls, []);
    });
  }

  for (const [label, extra] of [["미등록", { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null }],
    ["다른 은행", { bankCode: "004" }], ["다른 예금주", { accountHolderName: "다른 사람" }], ["다른 마스킹", { maskedAccountNumber: "*********0000" }],
    ["버전 동일", { version: 3 }], ["버전 +2", { version: 5 }], ["마스킹 원문", { maskedAccountNumber: "1002123456789" }]]) {
    test("PUT 200이지만 " + label + " → 저장 완료로 처리하지 않음(결과 미확정)", async () => {
      writeFlow("PUT", SALARY_URL, putOk(extra));
      const error = await rejects(put(3));
      assert.ok(error instanceof FarmSalaryAccountError);
      assert.equal(error.outcomeUnknown, true);
    });
  }

  for (const [label, response] of [["200", () => json(200, none(4))], ["202", () => new Response(null, { status: 202 })], ["201", () => json(201, {})]]) {
    test("DELETE " + label + " → 성공으로 처리하지 않음(결과 미확정)", async () => {
      writeFlow("DELETE", DELETE_URL(3), response());
      const error = await rejects(removeSalaryAccount(WORKER.id, 3));
      assert.equal(error.outcomeUnknown, true);
      assert.equal(error.operationCompleted, false);
    });
  }
});

describe("오류와 결과 미확정", () => {
  for (const [status, code, unknown, session] of [[400, "INVALID_SALARY_ACCOUNT", false, false], [401, null, false, true], [403, "CSRF", false, true],
    [409, "SALARY_ACCOUNT_VERSION_CONFLICT", false, false], [500, null, true, false], [502, null, true, false], [503, null, true, false]]) {
    test("PUT " + status + " → status·code 보존, 결과 미확정=" + unknown + ", sessionChanged=" + session, async () => {
      writeFlow("PUT", SALARY_URL, json(status, code ? { code, message: SECRET } : { message: SECRET }));
      const error = await rejects(put());
      assert.equal(error.status, status);
      assert.equal(error.code, code);
      assert.equal(error.outcomeUnknown, unknown);
      assert.equal(error.sessionChanged, session);
      assert.equal(error.operationCompleted, false);
      assert.ok(!error.message.includes("SERVER-RAW") && !error.message.includes("1002123456789"));
    });
  }

  test("쓰기 전 /me 통신 실패 → 결과 미확정 아님(서버 저장 가능성 없음)", async () => {
    me(() => new TypeError("Failed to fetch"));
    const error = await rejects(put());
    assert.equal(error.outcomeUnknown, false);
    assert.deepEqual(writes(fx), []);
  });

  test("PUT 전송 후 통신 실패 → 결과 미확정", async () => {
    writeFlow("PUT", SALARY_URL, new TypeError("Failed to fetch"));
    const error = await rejects(put());
    assert.equal(error.outcomeUnknown, true);
    assert.equal(error.status, null);
    assert.equal(writes(fx).length, 1, "자동 재전송 없음");
  });

  test("PUT 전송 후 15초 시간 초과 → 요청 중단·결과 미확정", async () => {
    const reply = deferred();
    me(); csrf(); me(); fx.on("PUT", SALARY_URL, reply.promise);
    const run = rejects(put());
    for (let i = 0; i < 8; i++) await new Promise(r => setImmediate(r));
    clock.fire(TIMEOUT);
    const error = await run;
    assert.equal(error.outcomeUnknown, true);
    assert.equal(writes(fx)[0].signal.aborted, true);
  });

  test("PUT 200 본문 수신 중 멈춤 → 시간 제한으로 중단·결과 미확정", async () => {
    me(); csrf(); me(); fx.on("PUT", SALARY_URL, call => stalledBody(call.signal));
    const run = rejects(put());
    for (let i = 0; i < 8; i++) await new Promise(r => setImmediate(r));
    clock.fire(TIMEOUT);
    assert.equal((await run).outcomeUnknown, true);
  });

  test("PUT 200 깨진 JSON → 결과 미확정", async () => {
    writeFlow("PUT", SALARY_URL, raw(200, "{"));
    assert.equal((await rejects(put())).outcomeUnknown, true);
  });

  test("DELETE 전송 후 통신 실패 → 결과 미확정, 재전송 없음", async () => {
    writeFlow("DELETE", DELETE_URL(3), new TypeError("Failed to fetch"));
    const error = await rejects(removeSalaryAccount(WORKER.id, 3));
    assert.equal(error.outcomeUnknown, true);
    assert.equal(writes(fx).length, 1);
  });

  for (const [label, reply, session] of [["다른 회원", () => json(200, { ...WORKER, id: 1002 }), true], ["401", () => json(401, {}), true],
    ["통신 실패", () => new TypeError("Failed to fetch"), false]]) {
    test("DELETE 204 뒤 /me " + label + " → 성공 응답 수신 사실(operationCompleted) 보존", async () => {
      me(); csrf(); me(); fx.on("DELETE", DELETE_URL(3), new Response(null, { status: 204 })); me(reply);
      const error = await rejects(removeSalaryAccount(WORKER.id, 3));
      assert.equal(error.operationCompleted, true);
      assert.equal(error.sessionChanged, session);
    });
  }

  test("PUT 200 뒤 /me 다른 회원 → operationCompleted·sessionChanged, 상태 반환 없음", async () => {
    me(); csrf(); me(); fx.on("PUT", SALARY_URL, putOk()); me(() => json(200, EMPLOYER));
    const error = await rejects(put());
    assert.equal(error.operationCompleted, true);
    assert.equal(error.sessionChanged, true);
  });

  for (const outcome of ["성공", "실패"]) {
    test(outcome + " 완료 시 15초 타이머·호출자 abort 리스너 정리", async () => {
      const caller = new AbortController();
      const added = [], removed = [];
      const add = caller.signal.addEventListener.bind(caller.signal), remove = caller.signal.removeEventListener.bind(caller.signal);
      caller.signal.addEventListener = (t, fn, o) => { added.push(fn); add(t, fn, o); };
      caller.signal.removeEventListener = (t, fn, o) => { removed.push(fn); remove(t, fn, o); };
      if (outcome === "성공") writeFlow("PUT", SALARY_URL, putOk()); else writeFlow("PUT", SALARY_URL, json(409, {}));
      const run = replaceSalaryAccount(WORKER.id, INPUT, 3, caller.signal);
      if (outcome === "성공") await run; else await rejects(run);
      assert.equal(added.length, 1);
      assert.deepEqual(removed, added);
      assert.deepEqual(clock.delays(), []);
    });
  }

  test("호출자 중단(PUT 대기 중) → 요청 신호 중단", async () => {
    const reply = deferred(), caller = new AbortController();
    me(); csrf(); me(); fx.on("PUT", SALARY_URL, reply.promise);
    const run = rejects(replaceSalaryAccount(WORKER.id, INPUT, 3, caller.signal));
    for (let i = 0; i < 8; i++) await new Promise(r => setImmediate(r));
    caller.abort();
    await run;
    assert.equal(writes(fx)[0].signal.aborted, true);
  });

  test("계좌번호 원문을 저장소에 남기지 않음", async () => {
    writeFlow("PUT", SALARY_URL, putOk());
    await put();
    assert.equal(localStorage.length + sessionStorage.length, 0);
  });
});


describe("저장 직전 입력 정리 알림", () => {
  test("CSRF 대기 동안 호출하지 않고, 마지막 세션 확인 후 PUT 직전에 한 번 호출", async () => {
    const token = deferred(), events = [];
    me(); fx.on("GET", CSRF_URL, token.promise); me();
    fx.on("PUT", SALARY_URL, call => {
      events.push("PUT"); assert.deepEqual(events, ["clear", "PUT"]);
      return putOk()(call);
    }); me();
    const saving = replaceSalaryAccount(WORKER.id, INPUT, 3, undefined, () => events.push("clear"));
    await flush();
    assert.deepEqual(events, []);
    assert.deepEqual(writes(fx), []);
    token.resolve(json(200, CSRF));
    await saving;
    assert.deepEqual(events, ["clear", "PUT"]);
  });

  for (const [label, reply] of [["CSRF 500", () => json(500, {})],
    ["CSRF 헤더 오류", () => json(200, { ...CSRF, headerName: "X-OTHER" })]]) {
    test(label + "이면 입력 정리 알림·PUT 없음", async () => {
      let cleared = 0;
      me(); fx.on("GET", CSRF_URL, reply());
      const error = await rejects(replaceSalaryAccount(WORKER.id, INPUT, 3, undefined, () => { cleared++; }));
      assert.equal(error.outcomeUnknown, false);
      assert.equal(cleared, 0);
      assert.deepEqual(writes(fx), []);
    });
  }

  test("쓰기 직전 계정 변경이면 정리 알림 없이 거절(화면은 세션 차단으로 입력 제거)", async () => {
    let cleared = 0;
    me(); csrf(); me(() => json(200, { ...WORKER, id: 1002 }));
    const error = await rejects(replaceSalaryAccount(WORKER.id, INPUT, 3, undefined, () => { cleared++; }));
    assert.equal(error.sessionChanged, true);
    assert.equal(cleared, 0);
    assert.deepEqual(writes(fx), []);
  });
});


describe("PR67 P3: 서버에 저장된 예금주의 문자열 호환", () => {
  for (const holder of ["\u00a0", "\u2007", "\u202f", "\ufeff"]) {
    test("Java에서 공백으로 제거하지 않는 U+" + holder.codePointAt(0).toString(16) + " 저장값은 조회 가능", async () => {
      getFlow(json(200, registered({ accountHolderName: holder })));
      const account = await getSalaryAccount(WORKER.id);
      assert.equal(account.accountHolderName, holder);
      assert.equal(account.version, 3);
    });
  }
  test("U+00A0 예금주 GET 뒤 새 예금주로 PUT", async () => {
    getFlow(json(200, registered({ accountHolderName: "\u00a0", version: 7 })));
    const previous = await getSalaryAccount(WORKER.id);
    writeFlow("PUT", SALARY_URL, putOk());
    const account = await replaceSalaryAccount(WORKER.id, { ...INPUT, accountHolderName: "새 예금주" }, previous.version);
    assert.equal(account.accountHolderName, "새 예금주");
    assert.equal(account.version, 8);
    assert.equal(JSON.parse(writes(fx)[0].init.body).version, 7);
  });
  test("U+00A0 예금주 GET 뒤 조회 버전으로 DELETE", async () => {
    getFlow(json(200, registered({ accountHolderName: "\u00a0", version: 9 })));
    const previous = await getSalaryAccount(WORKER.id);
    writeFlow("DELETE", DELETE_URL(9), new Response(null, { status: 204 }));
    await removeSalaryAccount(WORKER.id, previous.version);
    assert.equal(writes(fx)[0].url, DELETE_URL(9));
  });
  test("서버가 거절하는 빈 문자열·Java 공백만인 저장값은 여전히 거절", async () => {
    for (const holder of ["", " \t\n", "\u2003"]) {
      getFlow(json(200, registered({ accountHolderName: holder })));
      const error = await rejects(getSalaryAccount(WORKER.id));
      assert.ok(error instanceof FarmSalaryAccountError);
    }
  });
  test("새 입력은 기존 trim 검증을 유지해 U+00A0만인 예금주를 거절", () => {
    assert.throws(() => normalizeSalaryAccount({ ...INPUT, accountHolderName: "\u00a0" }), /예금주/);
  });
});


// 검증자 추가(2026-12-01 pr67-review-recheck): 서버 SalaryAccountValidator는 strip()·isBlank()(Character.isWhitespace) 기준이다.
// Java 21 Character.isWhitespace의 경계 문자로 저장값 판정 목록을 확인한다.
describe("검증자 추가: 저장 예금주 Java 공백 판정 경계", () => {
  const javaWhitespace = ["\u0009", "\u000b", "\u000c", "\u001c", "\u001f", " ", " ", " ", " ", " ", " ", " ", " ", "　"];
  for (const holder of javaWhitespace) {
    test("Java 공백 U+" + holder.codePointAt(0).toString(16).padStart(4, "0") + "만인 저장값 거절", async () => {
      getFlow(json(200, registered({ accountHolderName: holder + holder })));
      assert.ok((await rejects(getSalaryAccount(WORKER.id))) instanceof FarmSalaryAccountError);
    });
  }
  for (const holder of ["\u0085", "᠎", "​"]) {
    test("Java 공백이 아닌 U+" + holder.codePointAt(0).toString(16).padStart(4, "0") + " 저장값은 조회 가능", async () => {
      getFlow(json(200, registered({ accountHolderName: holder })));
      assert.equal((await getSalaryAccount(WORKER.id)).accountHolderName, holder);
    });
  }
  test("Java 공백과 비공백 문자가 섞인 저장값은 조회 가능", async () => {
    getFlow(json(200, registered({ accountHolderName: "　 " })));
    assert.equal((await getSalaryAccount(WORKER.id)).accountHolderName, "　 ");
  });
});
