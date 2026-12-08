// farmAuthApi.ts 실제 모듈을 vite SSR로 불러와 모의 fetch·제어 타이머로 실행한다. 실제 네트워크·서버는 사용하지 않는다.
// vite.config.ts는 설정 파일을 불러와 값과 rewrite 함수만 검사한다(프록시 연결은 하지 않음).
import assert from "node:assert/strict";
import path from "node:path";
import { after, beforeEach, afterEach, describe, test } from "node:test";
import { loadConfigFromFile } from "vite";
import { CSRF, EMPLOYER, WORKER, deferred, empty, flush, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/farm/api/farmAuthApi.ts");
const { getFarmMe, loginFarm, logoutFarm, FarmAuthError } = api;

let fx, clock;
beforeEach(() => { fx = installFetch(); clock = installTimers(); });
afterEach(() => { clock.restore(); });

const loginFlow = (me = WORKER) => fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(204))
  .on("GET", "/api/farm/auth/me", json(200, me));
const rejects = async (promise, check) => {
  await assert.rejects(promise, error => { check(error); return true; });
};
const authError = (status, pattern) => error => {
  assert.ok(error instanceof FarmAuthError, "FarmAuthError: " + error);
  if (status !== undefined) assert.equal(error.status, status);
  if (pattern) assert.match(error.message, pattern);
};

describe("요청 공통 옵션", () => {
  test("모든 요청은 /api/farm/auth 아래, same-origin·no-store·redirect error·Accept JSON·중단 신호", async () => {
    loginFlow();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(204));
    await loginFarm("user01", "pw");
    await logoutFarm();
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /login", "GET /me", "GET /csrf", "POST /logout"]);
    for (const call of fx.calls) {
      assert.ok(call.url.startsWith("/api/farm/auth/"), call.url);
      assert.equal(call.init.credentials, "same-origin");
      assert.equal(call.init.cache, "no-store");
      assert.equal(call.init.redirect, "error");
      assert.equal(call.init.headers.Accept, "application/json");
      assert.ok(call.signal instanceof AbortSignal);
    }
  });
});

describe("로그인", () => {
  test("순서 CSRF → POST login → GET me, JSON 본문, CSRF 응답의 헤더 이름으로 토큰 전달, 서버 회원 반환", async () => {
    fx.on("GET", "/api/farm/auth/csrf", json(200, { ...CSRF, headerName: "X-XSRF-CUSTOM", token: "tok-abc" }))
      .on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", json(200, { ...EMPLOYER, extra: "ignored" }));
    const member = await loginFarm("  user01  ", "pw");
    assert.deepEqual(member, { id: 2002, name: "가상 고용주", role: "EMPLOYER", nationalityType: null });
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /login", "GET /me"]);
    const post = fx.calls[1];
    assert.equal(post.init.method, "POST");
    assert.equal(post.init.headers["X-XSRF-CUSTOM"], "tok-abc");
    assert.equal(post.init.headers["X-CSRF-TOKEN"], undefined);
    assert.equal(post.init.headers["Content-Type"], "application/json");
    assert.equal(typeof post.init.body, "string");
    assert.deepEqual(JSON.parse(post.init.body), { loginId: "user01", password: "pw" });
    assert.equal(fx.calls[2].init.headers["X-XSRF-CUSTOM"], undefined, "/me에는 CSRF 헤더 없음");
  });

  test("loginId 앞뒤 공백만 제거, 비밀번호는 공백·특수문자 그대로이고 &·+·=·%·공백·한글이 올바르게 인코딩", async () => {
    const password = "  a&b+c=d%e f한/?#  ";
    loginFlow();
    await loginFarm("\t user 01 \n", password);
    const body = JSON.parse(fx.calls[1].init.body);
    assert.equal(body.loginId, "user 01");
    assert.equal(body.password, password, "JSON을 해석한 값이 입력과 같음");
  });

  test("login 204만으로 성공하지 않음: 이후 /me 401·잘못된 회원·500이면 실패", async () => {
    for (const [reply, status] of [[empty(401), 401], [json(200, { ...WORKER, role: "ADMIN" }), null], [json(500, {}), 500]]) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", reply);
      await rejects(loginFarm("user01", "pw"), authError(status));
      assert.deepEqual(fx.auth(), ["GET /csrf", "POST /login", "GET /me"]);
    }
  });

  test("login 실패 응답(401·403·404·500·200)이면 /me를 조회하지 않고 상태별 안내", async () => {
    const cases = [[401, /아이디와 비밀번호를 확인해 주세요/], [403, /요청 확인에 실패했어요/], [404, /농업 API에 연결하지 못했어요/],
      [500, /일시적으로 응답하지 못했어요/], [503, /일시적으로 응답하지 못했어요/], [200, /로그인 상태를 확인하지 못했어요/]];
    for (const [status, pattern] of cases) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", status === 200 ? json(200, {}) : empty(status));
      await rejects(loginFarm("user01", "pw"), authError(status, pattern));
      assert.deepEqual(fx.auth(), ["GET /csrf", "POST /login"], String(status));
    }
  });

  test("CSRF 조회 실패·잘못된 응답이면 로그인 POST를 보내지 않음", async () => {
    const bad = [empty(500), empty(403), empty(401), html(200), json(200, null), json(200, []), json(200, { headerName: "X-CSRF-TOKEN" }),
      json(200, { headerName: "X-CSRF-TOKEN", token: "" }), json(200, { headerName: "X-CSRF-TOKEN", token: 123 }),
      json(200, { token: "t" }), new TypeError("network")];
    for (const reply of bad) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", reply);
      await rejects(loginFarm("user01", "pw"), authError());
      assert.deepEqual(fx.auth(), ["GET /csrf"]);
    }
  });

  test("잘못된 CSRF 헤더 이름(공백·숫자 시작·밑줄·콜론·빈 값·비문자열)과 덮어쓰면 안 되는 헤더(Cookie·Authorization·Host·Content-Type·Accept) 거절", async () => {
    for (const headerName of ["X CSRF", "1-token", "x_token", "X-Token:", "", "X-Token\n", 42, "Cookie", "authorization", "HOST", "content-type", "Accept"]) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", json(200, { headerName, token: "t" }));
      await rejects(loginFarm("user01", "pw"), authError(undefined, /로그인 요청 확인 정보를 받지 못했어요|확인하지 못했어요/));
      assert.deepEqual(fx.auth(), ["GET /csrf"], String(headerName));
    }
  });

  test("브라우저 금지 요청 헤더(Fetch 표준의 Origin·Referer·Content-Length·Connection·Set-Cookie·Proxy-*·Sec-*)도 CSRF 헤더로 받지 않음", async () => {
    const accepted = [];
    for (const headerName of ["Origin", "Referer", "Content-Length", "Connection", "Set-Cookie", "Proxy-Authorization", "Sec-Fetch-Mode", "Transfer-Encoding"]) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", json(200, { headerName, token: "t" })).on("POST", "/api/farm/auth/login", empty(204))
        .on("GET", "/api/farm/auth/me", json(200, WORKER));
      try { await loginFarm("user01", "pw"); } catch { /* 거절이 기대값 */ }
      if (fx.auth().includes("POST /login")) accepted.push(headerName);
    }
    assert.deepEqual(accepted, [], "금지 헤더를 CSRF 헤더로 사용해 POST를 보냄(브라우저가 조용히 제거하면 403이 됨)");
  });
});

describe("로그아웃", () => {
  test("매번 CSRF를 새로 조회해 그 토큰으로 logout POST, 204면 성공", async () => {
    fx.on("GET", "/api/farm/auth/csrf", json(200, { ...CSRF, token: "first" })).on("POST", "/api/farm/auth/logout", empty(204))
      .on("GET", "/api/farm/auth/csrf", json(200, { ...CSRF, token: "second" })).on("POST", "/api/farm/auth/logout", empty(204));
    await logoutFarm();
    await logoutFarm();
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /logout", "GET /csrf", "POST /logout"]);
    assert.equal(fx.calls[1].init.headers["X-CSRF-TOKEN"], "first");
    assert.equal(fx.calls[3].init.headers["X-CSRF-TOKEN"], "second");
    assert.equal(fx.calls[1].init.body, undefined);
  });

  test("logout 204가 아니면 실패(200·401·403·500·통신 오류), CSRF 실패면 POST 없음", async () => {
    for (const [reply, pattern] of [[json(200, {}), /로그아웃을 완료하지 못했어요/], [empty(401), /로그아웃을 완료하지 못했어요/],
        [empty(403), /요청 확인에 실패/], [empty(500), /일시적으로/], [new TypeError("down"), /연결하지 못했어요/]]) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", reply);
      await rejects(logoutFarm(), authError(undefined, pattern));
    }
    fx = installFetch();
    fx.on("GET", "/api/farm/auth/csrf", empty(500));
    await rejects(logoutFarm(), authError(500));
    assert.deepEqual(fx.auth(), ["GET /csrf"]);
  });
});

describe("/me 응답", () => {
  test("200: WORKER·EMPLOYER, DOMESTIC·FOREIGN·null·생략(null), 네 필드만 반환", async () => {
    const cases = [
      [{ id: 1, name: "a", role: "WORKER", nationalityType: "DOMESTIC" }, "DOMESTIC"],
      [{ id: 2, name: "b", role: "EMPLOYER", nationalityType: "FOREIGN" }, "FOREIGN"],
      [{ id: 3, name: "c", role: "WORKER", nationalityType: null }, null],
      [{ id: 4, name: "d", role: "EMPLOYER" }, null],
      [{ id: Number.MAX_SAFE_INTEGER, name: "e", role: "WORKER", phone: "01000000000", loginId: "x" }, null]];
    for (const [body, nationality] of cases) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/me", json(200, body, { "Content-Type": "application/json;charset=UTF-8" }));
      const member = await getFarmMe();
      assert.deepEqual(member, { id: body.id, name: body.name, role: body.role, nationalityType: nationality });
      assert.deepEqual(Object.keys(member), ["id", "name", "role", "nationalityType"]);
    }
  });

  test("401은 오류가 아니라 미로그인(null)", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    assert.equal(await getFarmMe(), null);
    fx.on("GET", "/api/farm/auth/me", json(401, { code: "UNAUTHORIZED" }));
    assert.equal(await getFarmMe(), null);
  });

  test("잘못된 ID·이름·역할·국적, 배열·null·문자열 응답 거절", async () => {
    const bad = [{ id: 0, name: "a", role: "WORKER" }, { id: -1, name: "a", role: "WORKER" }, { id: 1.5, name: "a", role: "WORKER" },
      { id: "1", name: "a", role: "WORKER" }, { id: 2 ** 53, name: "a", role: "WORKER" }, { name: "a", role: "WORKER" },
      { id: 1, name: "", role: "WORKER" }, { id: 1, name: "   ", role: "WORKER" }, { id: 1, name: 3, role: "WORKER" }, { id: 1, role: "WORKER" },
      { id: 1, name: "a", role: "ADMIN" }, { id: 1, name: "a", role: "worker" }, { id: 1, name: "a" },
      { id: 1, name: "a", role: "WORKER", nationalityType: "KOREAN" }, { id: 1, name: "a", role: "WORKER", nationalityType: 1 },
      [], [WORKER], null, "WORKER", 1];
    for (const body of bad) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/me", json(200, body));
      await rejects(getFarmMe(), authError(undefined, /회원 정보를 확인할 수 없어요/));
    }
  });

  test("HTML 응답·Content-Type 없음·깨진 JSON·예상하지 않은 상태코드는 성공 아님", async () => {
    const replies = [[html(200), /응답을 확인할 수 없어요/], [new Response("{}", { status: 200, headers: { "Content-Type": "" } }), /응답을 확인할 수 없어요/],
      [new Response("{\"id\":", { status: 200, headers: { "Content-Type": "application/json" } }), /응답을 읽지 못했어요/],
      [empty(204), /로그인 상태를 확인하지 못했어요/], [json(201, WORKER), /로그인 상태를 확인하지 못했어요/],
      [empty(400), /로그인 상태를 확인하지 못했어요/], [empty(403), /요청 확인에 실패/], [empty(404), /연결 경로를 확인/],
      [empty(500), /일시적으로/], [empty(502), /일시적으로/], [new TypeError("Failed to fetch"), /농업 서버에 연결하지 못했어요/]];
    for (const [reply, pattern] of replies) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/me", reply);
      await rejects(getFarmMe(), authError(undefined, pattern));
    }
  });
});

describe("시간 제한·중단 신호·정리", () => {
  test("응답 헤더 대기 중 15초가 지나면 중단·연결 오류, 그 전에는 끝나지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", deferred().promise);
    let settled = false;
    const result = getFarmMe().finally(() => { settled = true; });
    await flush();
    assert.deepEqual(clock.delays(), [15000]);
    assert.equal(settled, false);
    clock.fire(15000);
    await rejects(result, authError(null, /요청 시간이 초과됐어요/));
    assert.equal(fx.calls[0].signal.aborted, true);
    assert.equal(clock.timers.size, 0);
  });

  test("15초 제한은 응답 본문을 읽는 동안에도 적용", async () => {
    fx.on("GET", "/api/farm/auth/me", call => stalledBody(call.signal));
    let settled = false;
    const result = getFarmMe().finally(() => { settled = true; });
    await flush();
    assert.equal(settled, false, "본문 대기 중");
    assert.deepEqual(clock.delays(), [15000], "본문 대기 중에도 타이머 유지");
    clock.fire(15000);
    await rejects(result, authError(null, /요청 시간이 초과됐어요/));
    assert.equal(clock.timers.size, 0);
  });

  test("외부 신호 중단: 요청 중이면 AbortError로 중단, 이미 중단된 신호면 즉시 실패하고 로그인 POST 없음", async () => {
    fx.on("GET", "/api/farm/auth/me", deferred().promise);
    const controller = new AbortController();
    const result = getFarmMe(controller.signal);
    await flush();
    controller.abort();
    await rejects(result, error => assert.equal(error.name, "AbortError"));
    assert.equal(fx.calls[0].signal.aborted, true);

    fx = installFetch();
    fx.always("GET", "/api/farm/auth/csrf", json(200, CSRF));
    const aborted = new AbortController(); aborted.abort();
    await assert.rejects(loginFarm("user01", "pw", aborted.signal));
    assert.ok(!fx.auth().includes("POST /login"));
    await assert.rejects(logoutFarm(aborted.signal));
    assert.ok(!fx.auth().includes("POST /logout"));
    await assert.rejects(getFarmMe(aborted.signal));
    assert.equal(clock.timers.size, 0);
  });

  test("외부 신호 중단은 본문 읽기 중에도 적용", async () => {
    fx.on("GET", "/api/farm/auth/me", call => stalledBody(call.signal));
    const controller = new AbortController();
    const result = getFarmMe(controller.signal);
    await flush();
    controller.abort();
    await assert.rejects(result);
    assert.equal(clock.timers.size, 0);
  });

  test("요청 종료 후 타이머와 외부 신호 리스너 정리(성공·HTTP 실패·통신 실패·중단)", async () => {
    const replies = [json(200, WORKER), empty(500), new TypeError("down"), empty(401)];
    for (const reply of replies) {
      fx = installFetch();
      fx.on("GET", "/api/farm/auth/me", reply);
      const controller = new AbortController();
      let added = 0, removed = 0;
      const add = controller.signal.addEventListener.bind(controller.signal), remove = controller.signal.removeEventListener.bind(controller.signal);
      controller.signal.addEventListener = (...args) => { added++; add(...args); };
      controller.signal.removeEventListener = (...args) => { removed++; remove(...args); };
      await getFarmMe(controller.signal).catch(() => {});
      assert.equal(added, 1);
      assert.equal(removed, 1);
      assert.equal(clock.timers.size, 0);
      controller.abort();
      assert.equal(fx.calls[0].signal.aborted, false, "종료 후 외부 중단이 끝난 요청에 전파되지 않음");
    }
    fx = installFetch();
    loginFlow();
    await loginFarm("user01", "pw");
    assert.equal(clock.timers.size, 0, "로그인 3개 요청 모두 타이머 정리");
  });

  test("API 모듈은 웹 저장소·console·document.cookie를 사용하지 않음(호출 감시)", async () => {
    const touched = [];
    const trap = name => new Proxy({}, { get(_, prop) { touched.push(name + "." + String(prop)); return () => {}; } });
    const saved = { localStorage: globalThis.localStorage, sessionStorage: globalThis.sessionStorage, console: globalThis.console };
    Object.defineProperty(globalThis, "localStorage", { value: trap("localStorage"), configurable: true, writable: true });
    Object.defineProperty(globalThis, "sessionStorage", { value: trap("sessionStorage"), configurable: true, writable: true });
    const realConsole = globalThis.console;
    globalThis.console = trap("console");
    try {
      loginFlow();
      fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(204));
      await loginFarm("user01", "secret-pw");
      await logoutFarm();
      fx.on("GET", "/api/farm/auth/me", empty(500));
      await getFarmMe().catch(() => {});
    } finally {
      globalThis.console = realConsole;
      Object.defineProperty(globalThis, "localStorage", { value: saved.localStorage, configurable: true, writable: true });
      Object.defineProperty(globalThis, "sessionStorage", { value: saved.sessionStorage, configurable: true, writable: true });
    }
    assert.deepEqual(touched, []);
  });
});

describe("개발 프록시 vite.config.ts (설정값·rewrite 함수만)", () => {
  const configFile = path.resolve("vite.config.ts");
  async function load(target) {
    const saved = process.env.FARM_API_TARGET;
    if (target === undefined) delete process.env.FARM_API_TARGET; else process.env.FARM_API_TARGET = target;
    try {
      const loaded = await loadConfigFromFile({ command: "serve", mode: "development" }, configFile, undefined, "silent", undefined, "runner");
      return loaded.config.server.proxy;
    } finally {
      if (saved === undefined) delete process.env.FARM_API_TARGET; else process.env.FARM_API_TARGET = saved;
    }
  }

  test("/api/farm/auth/* → 농업 서버 /api/auth/*, 기본 대상 127.0.0.1:8081", async () => {
    const proxy = await load(undefined);
    const farm = proxy["/api/farm/"];
    assert.equal(farm.target, "http://127.0.0.1:8081");
    assert.equal(farm.rewrite("/api/farm/auth/me"), "/api/auth/me");
    assert.equal(farm.rewrite("/api/farm/auth/csrf"), "/api/auth/csrf");
    assert.equal(farm.rewrite("/api/farm/auth/login"), "/api/auth/login");
    assert.equal(farm.rewrite("/api/farm/auth/logout"), "/api/auth/logout");
    assert.equal(farm.rewrite("/api/farm/auth/me?x=/api/farm/"), "/api/auth/me?x=/api/farm/", "앞부분만 바꿈");
    assert.equal(farm.rewrite("/api/farmer/x"), "/api/farmer/x", "/api/farm 다음이 / 일 때만 바꿈");
  });

  test("FARM_API_TARGET 설정 시 지정 주소, 빈 값이면 기본 주소", async () => {
    assert.equal((await load("http://127.0.0.1:18081"))["/api/farm/"].target, "http://127.0.0.1:18081");
    assert.equal((await load(""))["/api/farm/"].target, "http://127.0.0.1:8081");
  });

  test("보험 은행 연결 프록시와 기존 경로·대상·rewrite 결과 유지, 농업 경로와 겹치지 않음", async () => {
    const proxy = await load(undefined);
    const expected = {
      "/api/insurance/banking/": ["/api/insurance/banking/member-link", "/api/banking/member-link"],
      "/api/insurance/member/": ["/api/insurance/member/consent-draft", "/api/member/consent-draft"],
      "/api/insurance/admin/claims": ["/api/insurance/admin/claims/1", "/api/admin/claims/1"],
      "/api/insurance/admin/weather/": ["/api/insurance/admin/weather/x", "/api/admin/weather/x"],
      "/api/insurance/weather/": ["/api/insurance/weather/today", "/api/weather/today"],
      "/api/insurance/platform/link": ["/api/insurance/platform/link", "/api/platform/link"],
      "/api/insurance/rewards/": ["/api/insurance/rewards/1", "/api/rewards/1"],
      "/api/insurance/platform/salary-account": ["/api/insurance/platform/salary-account", "/api/platform/salary-account"],
      "/api/insurance/claims": ["/api/insurance/claims/2", "/api/claims/2"],
      "/api/insurance/contracts": ["/api/insurance/contracts/3", "/api/contracts/3"],
      "/api/insurance/products": ["/api/insurance/products", "/api/products"],
      "/api/insurance/consultation/": ["/api/insurance/consultation/messages", "/api/consultation/messages"],
      "/api/insurance/auth/": ["/api/insurance/auth/login", "/api/auth/login"],
    };
    assert.deepEqual(Object.keys(proxy).sort(), ["/api/farm/", "/api/wonbank/", ...Object.keys(expected)].sort());
    assert.equal(proxy["/api/wonbank/"].rewrite("/api/wonbank/auth/me"), "/api/auth/me");
    assert.equal(proxy["/api/wonbank/"].rewrite("/api/wonbank/accounts?next=/api/wonbank/"), "/api/accounts?next=/api/wonbank/");
    for (const [key, [input, output]] of Object.entries(expected)) {
      assert.equal(proxy[key].target, "http://127.0.0.1:8080", key);
      assert.equal(proxy[key].rewrite(input), output, key);
    }
    const consultation = proxy["/api/insurance/consultation/"];
    assert.equal(consultation.rewrite("/api/insurance/consultation/status"), "/api/consultation/status");
    assert.equal(consultation.rewrite("/api/insurance/consultation/messages?next=/api/insurance/consultation/"),
      "/api/consultation/messages?next=/api/insurance/consultation/", "쿼리의 경로는 보존");
    assert.equal(typeof proxy["/api/insurance/contracts"].configure, "function");
    const handlers = {};
    proxy["/api/insurance/contracts"].configure({ on: (event, fn) => { handlers[event] = fn; } });
    const response = { headers: { location: "/api/contracts/9" } };
    handlers.proxyRes(response);
    assert.equal(response.headers.location, "/api/insurance/contracts/9");
    assert.ok(!Object.keys(expected).some(key => key.startsWith("/api/farm")));
  });
});
