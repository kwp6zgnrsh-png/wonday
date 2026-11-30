import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
let fx, timers, root, container;
const settle = async () => { await act(async () => { await flush(10); }); };
const $ = selector => container.querySelector(selector);
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await act(async () => click(byText(container, ".studio-links button", "WON데이 보험"))); await settle();
  await act(async () => click(byText(container, ".bottom-nav button", "MY"))); await settle();
}
async function unmount() { await act(async () => root.unmount()); root = null; container.remove(); }
async function submitLogin() {
  setInput($(".insurance-server-login input[name=loginId]"), "worker");
  setInput($(".insurance-server-login input[name=password]"), "sample-password");
  await act(async () => { $(".insurance-server-login form").requestSubmit(); await flush(); }); await settle();
}
const loginReplies = member => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF))
  .on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, member));
beforeEach(() => {
  localStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", empty(401));
});
afterEach(async () => { if (root) await unmount(); timers.restore(); });

test("기존 로컬 로그인 플래그로 인증하지 않고 자격 증명을 자동 입력하지 않음", async () => {
  localStorage.setItem("onday-ins-login", "true");
  localStorage.setItem("wonday-demo-account", JSON.stringify("haru.demo"));
  await mount();
  assert.ok($(".insurance-server-login"));
  assert.equal($("input[name=loginId]").value, "");
  assert.equal($("input[name=password]").value, "");
});

test("실패한 로그인은 MY를 열지 않고 비밀번호를 비움", async () => {
  await mount();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", empty(401));
  await submitLogin();
  assert.ok($(".insurance-server-login"));
  assert.match($("[role=alert]").textContent, /아이디와 비밀번호/);
  assert.equal($("input[name=password]").value, "");
  assert.equal(localStorage.getItem("onday-ins-login"), null);
});

test("서버 이름으로 로그인하고 재마운트 시 /me로 복원, 인증정보를 저장소에 쓰지 않음", async () => {
  await mount(); loginReplies(WORKER); await submitLogin();
  assert.equal($(".insurance-server-login"), null);
  assert.ok(container.textContent.includes(WORKER.name));
  assert.equal(localStorage.getItem("onday-ins-login"), null);
  assert.equal(localStorage.getItem("wonday-demo-account"), null);
  assert.equal(localStorage.getItem("wonday-display-names"), null);
  await unmount(); fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount();
  assert.equal($(".insurance-server-login"), null);
  assert.ok(container.textContent.includes(WORKER.name));
});

test("로그아웃 처리 중 중복 요청 차단, 실패 시 로그인 유지, 성공 후 로그인 화면", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount();
  const reply = deferred();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/logout", reply.promise);
  const button = byText(container, "button", "보험 앱 로그아웃");
  await act(async () => { click(button); click(button); await flush(); });
  assert.equal(button.disabled, true);
  reply.resolve(empty(500)); await settle();
  assert.equal($(".insurance-server-login"), null);
  assert.match($("[role=alert]").textContent, /일시적으로/);
  assert.equal(fx.calls.filter(c => c.url.endsWith("/logout")).length, 1);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/logout", empty(204));
  await act(async () => click(byText(container, "button", "보험 앱 로그아웃"))); await settle();
  assert.ok($(".insurance-server-login"));
});

test("회원가입은 국적을 서버에 보내며 성공 후 로그인은 별도로 요구", async () => {
  await mount();
  await act(async () => click(byText(container, ".insurance-server-login button", "회원가입"))); await settle();
  const form = $(".insurance-server-signup");
  setInput(form.querySelector('[name=name]'), "가입자");
  setInput(form.querySelector('[name=loginId]'), "signup-worker");
  setInput(form.querySelector('[name=password]'), "sample-password");
  form.querySelector('select').value = "FOREIGN";
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/signup", json(201, WORKER));
  await act(async () => form.requestSubmit()); await settle();
  assert.equal($(".insurance-server-signup"), null);
  assert.ok($(".insurance-server-login"));
  assert.equal(JSON.parse(fx.calls.find(c => c.url.endsWith("/signup")).init.body).nationalityType, "FOREIGN");
  assert.equal(fx.calls.filter(c => c.url.endsWith("/login")).length, 0);
});

test("관리자 계정은 고객용 MY로 진입하지 않고 안내와 로그아웃 제공", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, role: "ADMIN" })); await mount();
  assert.ok($(".insurance-server-login"));
  assert.ok(byText(container, "button", "관리자 계정 로그아웃"));
  assert.match($("[role=alert]").textContent, /근로자 계정/);
});

test("서버 세션 확인 실패는 재확인으로 복구", async () => {
  fx.on("GET", "/api/insurance/auth/me", empty(500)); await mount();
  assert.ok($(".insurance-server-login"));
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await act(async () => click(byText(container, "button", "로그인 상태 다시 확인"))); await settle();
  assert.equal($(".insurance-server-login"), null);
});

test("로그인 처리 중 중복 제출을 차단하고 다른 앱 이동 후 늦은 응답이 화면을 바꾸지 않음", async () => {
  await mount();
  const reply = deferred();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", reply.promise)
    .on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await submitLogin();
  assert.equal($(".insurance-server-login button[type=submit], .insurance-server-login button.primary").disabled, true);
  await act(async () => $(".insurance-server-login form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })));
  await act(async () => click(byText(container, ".studio-links button", "도농인력중개플랫폼")));
  reply.resolve(empty(204)); await settle();
  assert.equal(fx.calls.filter(c => c.url.endsWith("/insurance/auth/login")).length, 1);
  assert.ok($(".farm-ui"));
});

test("중복 아이디 가입은 완료하지 않고 안내·입력값 유지·비밀번호 비움", async () => {
  await mount();
  await act(async () => click(byText(container, ".insurance-server-login button", "회원가입"))); await settle();
  const form = $(".insurance-server-signup");
  setInput(form.querySelector('[name=name]'), "가입자");
  setInput(form.querySelector('[name=loginId]'), "duplicate-worker");
  setInput(form.querySelector('[name=password]'), "sample-password");
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/signup", json(409, {}));
  await act(async () => form.requestSubmit()); await settle();
  assert.ok($(".insurance-server-signup"));
  assert.equal(form.querySelector('[name=loginId]').value, "duplicate-worker");
  assert.equal(form.querySelector('[name=password]').value, "");
  assert.match(form.querySelector('[role=alert]').textContent, /이미 사용/);
});
