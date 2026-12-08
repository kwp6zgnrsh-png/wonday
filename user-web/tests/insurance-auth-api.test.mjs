import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, deferred, empty, flush, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceAuthApi.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => timers.restore());
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));
const signup = { loginId: " new-worker ", name: " 가입 이름 ", password: "sample-&+password", nationalityType: "FOREIGN" };

test("보험 로그인은 CSRF → JSON POST → /me 검증, 쿠키·헤더·비밀번호 원문 유지", async () => {
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, WORKER));
  assert.deepEqual(await api.loginInsurance(" worker ", "pass +&한글"), WORKER);
  assert.deepEqual(fx.calls.map(c => c.url), ["/api/insurance/auth/csrf", "/api/insurance/auth/login", "/api/insurance/auth/me"]);
  const post = fx.calls[1];
  assert.equal(post.init.headers["Content-Type"], "application/json");
  assert.equal(typeof post.init.body, "string");
  assert.deepEqual(JSON.parse(post.init.body), { loginId: "worker", password: "pass +&한글" });
  assert.equal(post.init.headers[CSRF.headerName], CSRF.token);
  for (const call of fx.calls) { assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.redirect, "error"); }
});

test("204 이후 /me가 401이거나 잘못된 회원이면 로그인 성공으로 반환하지 않음", async () => {
  for (const response of [empty(401), json(200, { ...WORKER, role: "EMPLOYER" }), html(200)]) {
    csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", response);
    await assert.rejects(api.loginInsurance("worker", "password"), api.InsuranceAuthError);
  }
});

test("/me는 미로그인 401만 null, WORKER·ADMIN 허용 및 응답의 추가 필드 제거", async () => {
  fx.on("GET", "/api/insurance/auth/me", empty(401));
  assert.equal(await api.getInsuranceMe(), null);
  for (const role of ["WORKER", "ADMIN"]) {
    fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, role, passwordHash: "private" }));
    assert.deepEqual(await api.getInsuranceMe(), { ...WORKER, role });
  }
  for (const bad of [{ ...WORKER, id: 0 }, { ...WORKER, name: "" }, { ...WORKER, nationalityType: "OTHER" }, [], null]) {
    fx.on("GET", "/api/insurance/auth/me", json(200, bad));
    await assert.rejects(api.getInsuranceMe(), api.InsuranceAuthError);
  }
});

test("회원가입은 JSON·국적·CSRF를 전송하며 계정 생성 후 자동 로그인하지 않음", async () => {
  csrf().on("POST", "/api/insurance/auth/signup", json(201, WORKER));
  assert.equal(await api.signupInsurance(signup), undefined);
  const post = fx.calls[1];
  assert.equal(post.init.headers[CSRF.headerName], CSRF.token);
  assert.deepEqual(JSON.parse(post.init.body), { ...signup, name: "가입 이름", loginId: "new-worker" });
  assert.ok(!fx.calls.some(c => c.url.endsWith("/login") || c.url.endsWith("/me")));
});

test("가입 중복·검증 오류·서버 실패는 안전한 오류 안내로 반환", async () => {
  for (const [status, pattern] of [[409, /이미 사용/], [400, /가입 정보/], [500, /일시적으로/]]) {
    csrf().on("POST", "/api/insurance/auth/signup", json(status, { message: "private-server-value" }));
    await assert.rejects(api.signupInsurance(signup), error => error.status === status && pattern.test(error.message) && !error.message.includes("private-server-value"));
  }
});

test("CSRF 응답 오류와 위험한 헤더는 POST 전 차단", async () => {
  for (const headerName of ["Cookie", "Content-Type", "Authorization", "Origin", "Sec-Test", "bad header"]) {
    fx.on("GET", "/api/insurance/auth/csrf", json(200, { ...CSRF, headerName }));
    await assert.rejects(api.loginInsurance("worker", "password"), api.InsuranceAuthError);
  }
  assert.ok(!fx.calls.some(c => c.method === "POST"));
});

test("로그아웃은 새 CSRF로 POST, 실패 시 성공으로 처리하지 않음", async () => {
  csrf().on("POST", "/api/insurance/auth/logout", empty(204));
  await api.logoutInsurance();
  csrf().on("POST", "/api/insurance/auth/logout", empty(500));
  await assert.rejects(api.logoutInsurance(), api.InsuranceAuthError);
});

test("응답과 본문 읽기 시간 제한·취소 신호가 동작", async () => {
  fx.on("GET", "/api/insurance/auth/me", call => stalledBody(call.signal));
  const promise = api.getInsuranceMe();
  const rejected = assert.rejects(promise, api.InsuranceAuthError);
  await flush(); timers.fire(15000); await rejected;
  const response = deferred();
  fx.on("GET", "/api/insurance/auth/me", response.promise);
  const controller = new AbortController();
  const cancelled = assert.rejects(api.getInsuranceMe(controller.signal), { name: "AbortError" });
  controller.abort(); await cancelled;
  assert.equal(timers.timers.size, 0);
});

test('회원가입은 전화번호·식별번호를 문자열로 보내며 불완전한 입력은 POST 전에 거절한다', async () => {
  const input = { ...signup, phone: '01012345678', identityNumber: '0001011234567' };
  csrf().on('POST', '/api/insurance/auth/signup', json(201, WORKER));
  await api.signupInsurance(input);
  assert.equal(JSON.parse(fx.calls.at(-1).init.body).identityNumber, '0001011234567');
  assert.equal(JSON.parse(fx.calls.at(-1).init.body).phone, '01012345678');
  const count = fx.calls.length;
  for (const bad of [{ ...input, phone: undefined }, { ...input, identityNumber: undefined }, { ...input, identityNumber: '000101123456' }, { ...input, phone: '010-1234-5678' }])
    await assert.rejects(api.signupInsurance(bad), error => error.status === 400);
  assert.equal(fx.calls.length, count);
});

test('농업 본인정보 불일치와 연결 장애를 별도 메시지로 분류하고 원문은 숨긴다', async () => {
  for (const [status, code, pattern] of [[404, 'WORKER_IDENTITY_NOT_MATCHED', /^인증정보가 다릅니다/], [503, 'FARM_SERVICE_UNAVAILABLE', /도농 서버에 연결하지 못/], [409, 'PLATFORM_LINK_CONFLICT', /다른 보험 계정/], [409, 'CONSENT_VERSION_MISMATCH', /약관이 변경/]]) {
    csrf().on('POST', '/api/insurance/auth/signup', json(status, { code, message: 'private-identity-value' }));
    await assert.rejects(api.signupInsurance(signup), error => error.status === status && pattern.test(error.message) && !error.message.includes('private-identity-value'));
  }
});
