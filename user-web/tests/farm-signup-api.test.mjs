// farmAuthApi.ts의 signupFarm 실제 모듈을 vite SSR로 불러와 모의 fetch·제어 타이머로 실행한다.
// 실제 네트워크·농업 서버·DB는 사용하지 않는다. 모의 201은 실제 DB 저장·암호화를 뜻하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { AUTH_TIMEOUT, CSRF, deferred, empty, flush, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { REQUEST, captureConsole, created } from "./farm-signup-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { signupFarm, loginFarm, FarmAuthError } = await vite.ssrLoadModule("/src/domains/farm/api/farmAuthApi.ts");

let fx, clock;
beforeEach(() => { fx = installFetch(); clock = installTimers(); });
afterEach(() => { clock.restore(); });

const SIGNUP = "/api/farm/auth/signup";
const ACCOUNT = { bankCode: "004", accountNumber: "0012345612345", accountHolderName: "가상 예금주" };
const csrfOk = (body = CSRF) => fx.on("GET", "/api/farm/auth/csrf", json(200, body));
const signupReply = reply => csrfOk().on("POST", SIGNUP, reply);
const posts = () => fx.calls.filter(c => c.method === "POST");
const authError = (status, pattern) => error => {
  assert.ok(error instanceof FarmAuthError, "FarmAuthError: " + error);
  assert.equal(error.status, status);
  if (pattern) assert.match(error.message, pattern);
  return true;
};
// 오류 안내에 입력 개인정보(아이디·전화번호·식별번호·비밀번호)가 섞이지 않았는지
const noPersonalData = message => {
  for (const value of [REQUEST.loginId, REQUEST.phone, REQUEST.identityNumber, REQUEST.password.trim(), ACCOUNT.accountNumber]) {
    assert.ok(!message.includes(value), "안내에 입력값 포함: " + value);
  }
};

describe("요청 순서와 형식", () => {
  test("CSRF GET → POST /api/farm/auth/signup, JSON 본문·CSRF 헤더·같은 출처 쿠키·no-store·redirect 거절, 가입 후 로그인·/me 요청 없음", async () => {
    signupReply(json(201, created(REQUEST)));
    const member = await signupFarm(REQUEST);
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup"]);
    const [csrf, post] = fx.calls;
    assert.equal(post.url, SIGNUP);
    assert.equal(post.method, "POST");
    assert.equal(post.init.headers["Content-Type"], "application/json");
    assert.equal(post.init.headers.Accept, "application/json");
    assert.equal(post.init.headers[CSRF.headerName], CSRF.token);
    assert.deepEqual(JSON.parse(post.init.body), REQUEST);
    for (const call of [csrf, post]) {
      assert.equal(call.init.credentials, "same-origin");
      assert.equal(call.init.cache, "no-store");
      assert.equal(call.init.redirect, "error");
      assert.ok(call.signal instanceof AbortSignal);
    }
    assert.deepEqual(member, created(REQUEST));
    assert.equal(clock.timers.size, 0, "시간 제한 타이머 정리");
  });

  test("CSRF 응답의 headerName(사용자 정의 이름)으로 토큰 전달, 선택 계좌를 본문에 그대로 포함(앞자리 0 유지)", async () => {
    csrfOk({ headerName: "X-XSRF-CUSTOM", token: "custom-token" }).on("POST", SIGNUP, json(201, created(REQUEST)));
    await signupFarm({ ...REQUEST, salaryAccount: ACCOUNT });
    const post = posts()[0];
    assert.equal(post.init.headers["X-XSRF-CUSTOM"], "custom-token");
    assert.equal(post.init.headers[CSRF.headerName], undefined);
    assert.deepEqual(JSON.parse(post.init.body).salaryAccount, ACCOUNT);
  });

  test("요청 본문과 CSRF 토큰을 console에 출력하지 않음(성공·실패)", async () => {
    const out = captureConsole();
    try {
      signupReply(json(201, created(REQUEST)));
      await signupFarm({ ...REQUEST, salaryAccount: ACCOUNT });
      signupReply(json(409, { code: "LOGIN_ID_ALREADY_EXISTS", message: "중복" }));
      await assert.rejects(signupFarm(REQUEST));
    } finally { out.restore(); }
    assert.deepEqual(out.lines, []);
  });
});

describe("CSRF 단계 실패", () => {
  const cases = [
    ["CSRF 500", empty(500)],
    ["CSRF 403", empty(403)],
    ["CSRF 200이지만 HTML(프록시 오설정)", html(200)],
    ["토큰 없음", json(200, { headerName: "X-CSRF-TOKEN", token: "" })],
    ["헤더 이름 형식 오류", json(200, { headerName: "X CSRF", token: "t" })],
  ];
  for (const [name, reply] of cases) {
    test(`${name}: signup POST를 보내지 않음`, async () => {
      fx.on("GET", "/api/farm/auth/csrf", reply);
      await assert.rejects(signupFarm(REQUEST), error => error instanceof FarmAuthError);
      assert.deepEqual(fx.auth(), ["GET /csrf"]);
    });
  }

  test("D-1 차단이 가입 요청에도 적용: 브라우저 금지·기존 요청 헤더 이름이면 POST 없음", async () => {
    const names = ["Origin", "Referer", "Cookie", "Set-Cookie", "Content-Type", "Content-Length", "Host", "Authorization",
      "Accept", "Connection", "Transfer-Encoding", "Proxy-Authorization", "Sec-Fetch-Mode"];
    for (const headerName of names) {
      fx.on("GET", "/api/farm/auth/csrf", json(200, { headerName, token: "t" }));
      await assert.rejects(signupFarm(REQUEST), authError(null, /요청 확인 정보를 받지 못했어요/), headerName);
    }
    assert.equal(posts().length, 0);
  });
});

describe("201 응답 검증", () => {
  test("유효한 201 회원 응답(WORKER·DOMESTIC, EMPLOYER·FOREIGN)만 가입 성공", async () => {
    for (const request of [REQUEST, { ...REQUEST, role: "EMPLOYER", nationalityType: "FOREIGN" }]) {
      signupReply(json(201, created(request, 77)));
      assert.deepEqual(await signupFarm(request), created(request, 77));
    }
  });

  test("201 이외 성공 코드(200·204)는 가입 성공으로 처리하지 않음", async () => {
    for (const reply of [json(200, created(REQUEST)), empty(204)]) {
      signupReply(reply);
      await assert.rejects(signupFarm(REQUEST), error => error instanceof FarmAuthError && error.status !== 201);
    }
  });

  const broken = [
    ["id 0", { ...created(REQUEST), id: 0 }],
    ["id 음수", { ...created(REQUEST), id: -1 }],
    ["id 문자열", { ...created(REQUEST), id: "3003" }],
    ["id 안전 정수 초과", { ...created(REQUEST), id: 2 ** 53 }],
    ["loginId 다름", { ...created(REQUEST), loginId: "other01" }],
    ["loginId 없음", { ...created(REQUEST), loginId: undefined }],
    ["이름 공백", { ...created(REQUEST), name: "  " }],
    ["이름 없음", { ...created(REQUEST), name: undefined }],
    ["역할 다름", { ...created(REQUEST), role: "EMPLOYER" }],
    ["역할 알 수 없음", { ...created(REQUEST), role: "ADMIN" }],
    ["국적 다름", { ...created(REQUEST), nationalityType: "FOREIGN" }],
    ["국적 null", { ...created(REQUEST), nationalityType: null }],
    ["배열", [created(REQUEST)]],
  ];
  for (const [name, body] of broken) {
    test(`201이지만 응답 이상(${name}): 실패로 단정하지 않고 입력한 아이디로 로그인 확인 안내, 재전송·자동 로그인 없음`, async () => {
      signupReply(json(201, body));
      await assert.rejects(signupFarm(REQUEST), authError(201, /가입 요청은 처리됐지만 결과를 확인하지 못했어요. 입력한 아이디로 로그인을 시도해 주세요/));
      assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup"]);
    });
  }

  test("201이지만 JSON이 아니거나 본문을 읽지 못함: 같은 확인 안내", async () => {
    for (const reply of [html(201), new Response("{broken", { status: 201, headers: { "Content-Type": "application/json" } })]) {
      signupReply(reply);
      await assert.rejects(signupFarm(REQUEST), authError(201, /입력한 아이디로 로그인을 시도해 주세요/));
    }
    assert.equal(posts().length, 2);
  });
});

describe("오류 응답 안내", () => {
  // 서버 본문의 원문 메시지와 입력 개인정보를 안내에 그대로 노출하지 않는지 함께 본다.
  const raw = `서버 원문 ${REQUEST.loginId} ${REQUEST.phone} ${REQUEST.identityNumber}`;
  const cases = [
    [400, { code: "INVALID_SIGNUP", message: raw }, /필수 항목과 입력 형식을 확인해 주세요/],
    [403, { code: "FORBIDDEN", message: raw }, /요청 확인에 실패했어요/],
    [409, { code: "LOGIN_ID_ALREADY_EXISTS", message: raw }, /이미 사용 중인 아이디예요/],
    [409, { code: "IDENTITY_ALREADY_EXISTS", message: raw }, /이미 가입된 식별정보예요/],
    [409, { code: "OTHER", message: raw }, /이미 가입된 정보가 있는지 확인해 주세요/],
    [503, { code: "SERVICE_UNAVAILABLE", message: raw }, /현재 회원가입을 처리할 수 없어요/],
    [500, { code: "INTERNAL_SERVER_ERROR", message: raw }, /일시적으로 응답하지 못했어요/],
  ];
  for (const [status, body, pattern] of cases) {
    test(`${status} ${body.code}: 상태별 안내, 서버 원문·입력 개인정보 미노출, 재전송 없음`, async () => {
      signupReply(json(status, body));
      await assert.rejects(signupFarm(REQUEST), error => {
        authError(status, pattern)(error);
        assert.ok(!error.message.includes("서버 원문"));
        noPersonalData(error.message);
        return true;
      });
      assert.equal(posts().length, 1);
    });
  }

  test("아이디 중복과 식별정보 중복은 서로 다른 안내", async () => {
    const messages = [];
    for (const code of ["LOGIN_ID_ALREADY_EXISTS", "IDENTITY_ALREADY_EXISTS"]) {
      signupReply(json(409, { code }));
      await signupFarm(REQUEST).catch(error => messages.push(error.message));
    }
    assert.equal(messages.length, 2);
    assert.notEqual(messages[0], messages[1]);
  });
});

describe("POST 이후 연결 실패·시간 제한·중단", () => {
  test("POST 연결 실패: 자동 재전송 없이 서버 결과 확인(입력한 아이디로 로그인) 안내", async () => {
    signupReply(new TypeError("Failed to fetch"));
    await assert.rejects(signupFarm(REQUEST), authError(null, /서버의 가입 결과를 확인하지 못했어요. 입력한 아이디로 로그인해 본 뒤 다시 시도해 주세요/));
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup"]);
  });

  test("POST 15초 시간 제한(제어 타이머): 요청 중단, 재전송 없음, 같은 확인 안내", async () => {
    const post = deferred();
    signupReply(post.promise);
    const pending = signupFarm(REQUEST);
    await flush();
    assert.deepEqual(clock.delays(), [AUTH_TIMEOUT], "POST 시간 제한 타이머만 남음");
    clock.fire(AUTH_TIMEOUT);
    await assert.rejects(pending, authError(null, /서버의 가입 결과를 확인하지 못했어요/));
    assert.equal(posts()[0].signal.aborted, true);
    assert.equal(posts().length, 1);
    await flush();
    assert.equal(posts().length, 1, "시간 제한 뒤에도 재전송 없음");
  });

  test("호출자 중단(화면 종료): AbortError 그대로 전달, 안내 메시지로 바꾸지 않음, 타이머 정리", async () => {
    const post = deferred();
    signupReply(post.promise);
    const controller = new AbortController();
    const pending = signupFarm(REQUEST, controller.signal);
    await flush();
    controller.abort();
    await assert.rejects(pending, error => error.name === "AbortError" && !(error instanceof FarmAuthError));
    assert.equal(posts()[0].signal.aborted, true);
    assert.equal(clock.timers.size, 0);
  });
});

describe("가입 후 별도 로그인", () => {
  test("가입 201 뒤 별도 loginFarm: 기존 CSRF → login → /me 흐름, /me의 역할·nationalityType(DOMESTIC·FOREIGN) 사용", async () => {
    for (const nationalityType of ["DOMESTIC", "FOREIGN"]) {
      const request = { ...REQUEST, nationalityType, role: "EMPLOYER" };
      signupReply(json(201, created(request)));
      await signupFarm(request);
      const me = { id: 3003, name: "서버 회원 이름", role: "EMPLOYER", nationalityType };
      csrfOk().on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", json(200, me));
      assert.deepEqual(await loginFarm(request.loginId, request.password), me);
    }
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup", "GET /csrf", "POST /login", "GET /me",
      "GET /csrf", "POST /signup", "GET /csrf", "POST /login", "GET /me"]);
  });
});


describe("PR67 P3: 응답 헤더와 본문 시간 초과의 구분", () => {
  test("409 헤더 수신 뒤 JSON 본문 시간 초과 → 409와 일반 중복 안내 보존", async () => {
    signupReply(call => stalledBody(call.signal, 409));
    let failure;
    const done = signupFarm(REQUEST).catch(error => { failure = error; });
    await flush();
    assert.equal(posts().length, 1);
    clock.fire(AUTH_TIMEOUT); await done;
    authError(409, /이미 가입된 정보가 있는지 확인해 주세요/)(failure);
    assert.ok(!failure.message.includes("가입 결과를 확인하지 못했어요"));
    assert.ok(!failure.message.includes("아이디로 로그인해 본 뒤"));
    noPersonalData(failure.message);
    assert.equal(posts()[0].signal.aborted, true);
    assert.equal(posts().length, 1);
    assert.equal(clock.timers.size, 0);
  });
  test("POST 헤더 수신 전 시간 초과 → 기존 결과 미확정 안내 유지", async () => {
    const reply = deferred(); signupReply(reply.promise);
    let failure;
    const done = signupFarm(REQUEST).catch(error => { failure = error; });
    await flush(); clock.fire(AUTH_TIMEOUT); await done;
    authError(null, /서버의 가입 결과를 확인하지 못했어요/)(failure);
    assert.equal(posts().length, 1);
    assert.equal(clock.timers.size, 0);
  });
  test("201 헤더 수신 뒤 본문 시간 초과 → 가입 처리 응답을 보존", async () => {
    signupReply(call => stalledBody(call.signal, 201));
    let failure;
    const done = signupFarm(REQUEST).catch(error => { failure = error; });
    await flush(); clock.fire(AUTH_TIMEOUT); await done;
    authError(201, /가입 요청은 처리됐지만 결과를 확인하지 못했어요/)(failure);
    assert.equal(posts().length, 1);
    assert.equal(clock.timers.size, 0);
  });
  test("409 본문이 JSON이 아니거나 깨져도 상태와 일반 중복 안내 보존", async () => {
    for (const response of [html(409), new Response("{", { status: 409, headers: { "Content-Type": "application/json" } })]) {
      signupReply(response);
      await assert.rejects(signupFarm(REQUEST), authError(409, /이미 가입된 정보가 있는지 확인해 주세요/));
    }
    assert.equal(posts().length, 2);
  });
});
