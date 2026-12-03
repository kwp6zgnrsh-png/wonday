// FarmLogin.tsx 실제 화면 + 실제 useFarmAuth를 jsdom에서 렌더링하고, 입력·제출·클릭 결과를 확인한다. fetch는 모의 함수다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h, useState } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmLogin } = await vite.ssrLoadModule("/src/domains/farm/components/FarmLogin.tsx");
const { useFarmAuth } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmAuth.ts");

let fx, clock, root, container, successes, roleChanges, signups, currentRole;
function Screen({ workerOnly = false, initialRole = "근로자" }) {
  const auth = useFarmAuth();
  const [role, setRole] = useState(initialRole);
  currentRole = role;
  return h(FarmLogin, { auth, role, workerOnly, onRoleChange: value => { roleChanges.push(value); setRole(value); },
    onSuccess: member => successes.push(member), onSignup: () => signups.push(true) });
}
async function mount(props = {}) {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(Screen, props)); });
}
const settle = async () => { await act(async () => { await flush(8); }); };
const $ = selector => container.querySelector(selector);
const id = () => $("input[name=loginId]"), pw = () => $("input[name=password]"), submitButton = () => $("button[type=submit]");
const roleButton = text => byText(container, ".segmented button", text);
const alertText = () => $("[role=alert]")?.textContent ?? null;
async function submit(loginId, password) {
  setInput(id(), loginId); setInput(pw(), password);
  await act(async () => { $("form").requestSubmit(); await flush(); });
}
const ready = async (props) => { fx.on("GET", "/api/farm/auth/me", empty(401)); await mount(props); await settle(); };
const loginReplies = (me, login = empty(204)) => fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", login)
  .on("GET", "/api/farm/auth/me", me);

beforeEach(() => { fx = installFetch(); clock = installTimers(); successes = []; roleChanges = []; signups = []; });
afterEach(async () => { if (root) await act(async () => { root.unmount(); }); root = null; container?.remove(); clock.restore(); });

describe("초기 화면", () => {
  test("고정 체험 계정이 채워져 있지 않음, 확인 중에는 입력·제출·역할·회원가입 잠금과 상태 안내", async () => {
    const me = deferred();
    fx.on("GET", "/api/farm/auth/me", me.promise);
    await mount();
    assert.equal(id().value, "");
    assert.equal(pw().value, "");
    assert.equal(id().defaultValue, "");
    assert.equal(pw().defaultValue, "");
    assert.ok(!container.innerHTML.includes("worker.demo") && !container.innerHTML.includes("farmer.demo") && !container.innerHTML.includes("onday2026"));
    assert.equal(pw().type, "password");
    assert.equal(id().autocomplete, "username");
    assert.equal(pw().autocomplete, "current-password");
    for (const el of [id(), pw(), submitButton(), roleButton("근로자"), roleButton("고용주"), byText(container, "button", "회원가입")]) assert.equal(el.disabled, true);
    assert.match(submitButton().textContent, /로그인 상태 확인 중…/);
    assert.equal($("[role=status]").textContent, "서버에서 로그인 상태를 확인하고 있어요.");
    assert.equal($("form").getAttribute("aria-busy"), "true");
    me.resolve(empty(401)); await settle();
    for (const el of [id(), pw(), submitButton(), roleButton("근로자"), roleButton("고용주")]) assert.equal(el.disabled, false);
    assert.match(submitButton().textContent, /^로그인/);
    assert.equal($("[role=status]"), null);
  });
});

describe("로그인 제출", () => {
  test("입력값이 실제 로그인 요청으로 연결: loginId 공백 제거·비밀번호 그대로, 성공 시 서버 회원으로 onSuccess", async () => {
    await ready();
    loginReplies(json(200, WORKER));
    await submit("  user01 ", " p&w+=x ");
    await settle();
    assert.deepEqual(fx.auth(), ["GET /me", "GET /csrf", "POST /login", "GET /me"]);
    const body = fx.calls[2].init.body;
    assert.equal(body.get("loginId"), "user01");
    assert.equal(body.get("password"), " p&w+=x ");
    assert.deepEqual(successes, [WORKER]);
    assert.equal(alertText(), null);
  });

  test("처리 중: 입력·제출·역할 선택 차단, 다시 제출·역할 클릭해도 요청·변경 없음", async () => {
    await ready();
    const post = deferred();
    loginReplies(json(200, WORKER), post.promise);
    await submit("user01", "pw");
    for (const el of [id(), pw(), submitButton(), roleButton("근로자"), roleButton("고용주")]) assert.equal(el.disabled, true);
    assert.match(submitButton().textContent, /로그인 중…/);
    await act(async () => { $("form").requestSubmit(); click(roleButton("고용주")); await flush(); });
    assert.deepEqual(fx.auth(), ["GET /me", "GET /csrf", "POST /login"]);
    assert.deepEqual(roleChanges, []);
    assert.equal(currentRole, "근로자");
    post.resolve(empty(204)); await settle();
    assert.equal(successes.length, 1);
  });

  test("로그인 실패(401): 비밀번호 비움·아이디 유지·오류 표시, onSuccess 없음", async () => {
    await ready();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(401));
    await submit("user01", "wrong-pw");
    await settle();
    assert.equal(pw().value, "");
    assert.equal(id().value, "user01");
    assert.equal(alertText(), "아이디와 비밀번호를 확인해 주세요.");
    assert.deepEqual(successes, []);
    assert.equal(submitButton().disabled, false);
  });

  test("연결 장애·CSRF 오류도 비밀번호 비움·오류 표시, 체험 로그인으로 통과하지 않음", async () => {
    await ready();
    fx.on("GET", "/api/farm/auth/csrf", new TypeError("down"));
    await submit("worker.demo", "onday2026");
    await settle();
    assert.equal(pw().value, "");
    assert.match(alertText(), /농업 서버에 연결하지 못했어요/);
    assert.deepEqual(successes, []);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(403));
    await submit("worker.demo", "onday2026"); await settle();
    assert.match(alertText(), /요청 확인에 실패했어요/);
    assert.deepEqual(successes, []);
  });

  test("선택한 역할(고용주)과 서버 역할(WORKER)이 달라도 서버 회원으로 onSuccess", async () => {
    await ready();
    await act(async () => { click(roleButton("고용주")); });
    assert.equal(currentRole, "고용주");
    assert.equal(roleButton("고용주").getAttribute("aria-pressed"), "true");
    loginReplies(json(200, WORKER));
    await submit("user01", "pw"); await settle();
    assert.deepEqual(successes, [WORKER]);
    assert.equal(successes[0].role, "WORKER");
  });

  test("workerOnly: 역할 탭·회원가입 숨김, 고용주 응답이면 근로자 성공 흐름에 들어가지 않고 안내", async () => {
    await ready({ workerOnly: true });
    assert.equal($(".segmented"), null);
    assert.equal(byText(container, "button", "회원가입"), undefined);
    assert.match(container.textContent, /등록된 근로자 계정으로 로그인해 주세요/);
    loginReplies(json(200, EMPLOYER));
    await submit("boss01", "pw"); await settle();
    assert.deepEqual(successes, []);
    assert.equal(alertText(), "근로자 계정으로 로그인해 주세요.");
    assert.equal(pw().value, "");
  });

  test("workerOnly: 근로자 응답이면 onSuccess", async () => {
    await ready({ workerOnly: true });
    loginReplies(json(200, WORKER));
    await submit("user01", "pw"); await settle();
    assert.deepEqual(successes, [WORKER]);
  });
});

describe("세션 확인 오류·기타", () => {
  test("세션 확인 오류: 안내와 「로그인 상태 다시 확인」, 누르면 /me 재조회 후 복구", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(503));
    await mount(); await settle();
    assert.match(alertText(), /일시적으로 응답하지 못했어요/);
    const retry = byText(container, "button", "로그인 상태 다시 확인");
    assert.ok(retry);
    assert.equal(retry.disabled, false);
    const me = deferred();
    fx.on("GET", "/api/farm/auth/me", me.promise);
    await act(async () => { click(retry); await flush(); });
    assert.equal(submitButton().disabled, true);
    assert.match(submitButton().textContent, /로그인 상태 확인 중…/);
    me.resolve(empty(401)); await settle();
    assert.deepEqual(fx.auth(), ["GET /me", "GET /me"]);
    assert.equal(byText(container, "button", "로그인 상태 다시 확인"), undefined);
    assert.equal(alertText(), null);
  });

  test("회원가입 링크는 onSignup 호출, 역할 선택은 onRoleChange", async () => {
    await ready();
    await act(async () => { click(byText(container, "button", "회원가입")); click(roleButton("고용주")); });
    assert.equal(signups.length, 1);
    assert.deepEqual(roleChanges, ["고용주"]);
  });
});


describe("근로자 전용 화면의 고용주 계정 전환", () => {
  test("로그아웃 버튼 제공 → 처리 중 잠금·중복 차단 → 근로자로 다시 로그인 가능", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await mount({ workerOnly: true }); await settle();
    const leave = byText(container, "button", "로그아웃하고 다른 계정으로 로그인");
    assert.ok(leave);
    const reply = deferred();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", reply.promise);
    await act(async () => { click(leave); click(leave); await flush(); });
    assert.equal(leave.disabled, true);
    assert.equal(leave.textContent, "로그아웃 중…");
    assert.equal(submitButton().disabled, true);
    assert.equal(fx.auth().filter(call => call === "POST /logout").length, 1);
    reply.resolve(empty(204)); await settle();
    assert.equal(alertText(), null);
    assert.equal(byText(container, "button", "로그아웃하고 다른 계정으로 로그인"), undefined);
    loginReplies(json(200, WORKER));
    await submit("worker", "fake-password"); await settle();
    assert.equal(successes.length, 1);
    assert.equal(successes[0].role, "WORKER");
  });

  test("로그아웃 실패는 실패 안내와 재시도 수단 유지, 성공으로 표시하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await mount({ workerOnly: true }); await settle();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(500));
    await act(async () => { click(byText(container, "button", "로그아웃하고 다른 계정으로 로그인")); await flush(); });
    await settle();
    assert.match(alertText(), /일시적으로 응답하지 못했어요/);
    assert.ok(byText(container, "button", "로그아웃하고 다른 계정으로 로그인"));
    assert.deepEqual(successes, []);
  });
});
