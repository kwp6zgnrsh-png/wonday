// useFarmAuth.ts 실제 훅을 jsdom + react-dom/client + act로 실행한다. 모의 fetch·제어 타이머를 사용하며 실제 서버는 없다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { AUTH_TIMEOUT, CSRF, EMPLOYER, WORKER, deferred, empty, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h, StrictMode } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmAuth } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmAuth.ts");

let fx, clock, root, container, auth, history;
function Probe() { auth = useFarmAuth(); history.push({ status: auth.status, operation: auth.operation, member: auth.member, error: auth.error }); return null; }
async function mount(strict = false) {
  container = document.createElement("div");
  document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(strict ? h(StrictMode, null, h(Probe)) : h(Probe)); });
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; }
const settle = async () => { await act(async () => { await flush(8); }); };
beforeEach(() => { fx = installFetch(); clock = installTimers(); history = []; auth = null; });
afterEach(async () => { if (root) await unmount(); clock.restore(); container?.remove(); });

describe("최초 복원", () => {
  test("초기 상태는 로그인 확인 중(checking·restore), /me 200이면 서버 회원으로 인증", async () => {
    const me = deferred();
    fx.on("GET", "/api/farm/auth/me", me.promise);
    await mount();
    assert.equal(history[0].status, "checking");
    assert.equal(history[0].operation, "restore");
    assert.equal(history[0].member, null);
    assert.equal(auth.status, "checking");
    me.resolve(json(200, WORKER));
    await settle();
    assert.equal(auth.status, "authenticated");
    assert.deepEqual(auth.member, WORKER);
    assert.equal(auth.operation, null);
    assert.equal(auth.error, null);
    assert.deepEqual(fx.auth(), ["GET /me"]);
  });

  test("/me 401이면 미인증, 500이면 오류 상태와 안내", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await settle();
    assert.equal(auth.status, "anonymous");
    assert.equal(auth.member, null);
    assert.equal(auth.error, null);
    await unmount();
    fx.on("GET", "/api/farm/auth/me", empty(500));
    await mount(); await settle();
    assert.equal(auth.status, "error");
    assert.match(auth.error, /일시적으로 응답하지 못했어요/);
    assert.equal(auth.operation, null);
  });

  test("세션 확인 오류 후 refresh로 다시 확인해 복구(확인 중 → 인증)", async () => {
    fx.on("GET", "/api/farm/auth/me", new TypeError("down"));
    await mount(); await settle();
    assert.equal(auth.status, "error");
    const me = deferred();
    fx.on("GET", "/api/farm/auth/me", me.promise);
    let done;
    await act(async () => { done = auth.refresh(); });
    assert.equal(auth.status, "checking");
    assert.equal(auth.operation, "restore");
    assert.equal(auth.error, null);
    me.resolve(json(200, EMPLOYER));
    await act(async () => { await done; });
    assert.equal(auth.status, "authenticated");
    assert.deepEqual(auth.member, EMPLOYER);
  });

  test("/me가 15초 응답하지 않으면 실제 대기 없이 제어 타이머로 오류 전환", async () => {
    fx.on("GET", "/api/farm/auth/me", deferred().promise);
    await mount(); await settle();
    assert.equal(auth.status, "checking");
    assert.deepEqual(clock.delays(), [AUTH_TIMEOUT]);
    await act(async () => { clock.fire(AUTH_TIMEOUT); await flush(8); });
    assert.equal(auth.status, "error");
    assert.match(auth.error, /요청 시간이 초과됐어요/);
    assert.equal(clock.timers.size, 0);
  });
});

describe("중복 호출 차단", () => {
  test("복원 중에는 login·logout·refresh가 요청을 보내지 않음", async () => {
    const me = deferred();
    fx.on("GET", "/api/farm/auth/me", me.promise);
    await mount();
    let results;
    await act(async () => { results = await Promise.all([auth.login("user01", "pw"), auth.logout(), auth.refresh()]); });
    assert.deepEqual(results, [null, false, undefined]);
    assert.deepEqual(fx.auth(), ["GET /me"]);
    me.resolve(empty(401)); await settle();
    assert.equal(auth.status, "anonymous");
  });

  test("로그인 중 두 번째 login·logout·refresh 무시, 끝난 뒤에는 다시 호출 가능", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await settle();
    const loginPost = deferred();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", loginPost.promise).on("GET", "/api/farm/auth/me", json(200, WORKER));
    let first, extra;
    await act(async () => { first = auth.login("user01", "pw"); await flush(); });
    assert.equal(auth.operation, "login");
    await act(async () => { extra = await Promise.all([auth.login("user02", "pw2"), auth.logout(), auth.refresh()]); });
    assert.deepEqual(extra, [null, false, undefined]);
    assert.deepEqual(fx.auth(), ["GET /me", "GET /csrf", "POST /login"]);
    loginPost.resolve(empty(204));
    let member;
    await act(async () => { member = await first; });
    assert.deepEqual(member, WORKER);
    assert.equal(auth.operation, null);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(204));
    let ok;
    await act(async () => { ok = await auth.logout(); });
    assert.equal(ok, true);
  });
});

describe("로그인·로그아웃 상태", () => {
  test("로그인 성공: 서버 /me 회원을 저장·반환, 실패: 인증하지 않고 오류 안내", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await settle();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(401));
    let result;
    await act(async () => { result = await auth.login("user01", "wrong"); });
    assert.equal(result, null);
    assert.equal(auth.status, "anonymous");
    assert.equal(auth.member, null);
    assert.match(auth.error, /아이디와 비밀번호를 확인해 주세요/);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await act(async () => { result = await auth.login("user01", "right"); });
    assert.deepEqual(result, EMPLOYER);
    assert.equal(auth.status, "authenticated");
    assert.deepEqual(auth.member, EMPLOYER);
    assert.equal(auth.error, null, "이전 오류 제거");
  });

  test("로그인 204 후 /me 401이면 인증하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await settle();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", empty(401));
    let result;
    await act(async () => { result = await auth.login("user01", "pw"); });
    assert.equal(result, null);
    assert.equal(auth.status, "anonymous");
    assert.match(auth.error, /로그인 세션을 확인하지 못했어요/);
  });

  test("로그아웃 성공: 회원 제거·미인증, 실패: 기존 회원·인증 유지하고 오류 안내", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await settle();
    const post = deferred();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", post.promise);
    let pending;
    await act(async () => { pending = auth.logout(); await flush(); });
    assert.equal(auth.operation, "logout");
    assert.deepEqual(auth.member, WORKER, "처리 중에도 회원 유지");
    post.resolve(empty(500));
    let ok;
    await act(async () => { ok = await pending; });
    assert.equal(ok, false);
    assert.equal(auth.status, "authenticated");
    assert.deepEqual(auth.member, WORKER);
    assert.match(auth.error, /일시적으로/);
    assert.equal(auth.operation, null);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(204));
    await act(async () => { ok = await auth.logout(); });
    assert.equal(ok, true);
    assert.equal(auth.status, "anonymous");
    assert.equal(auth.member, null);
    assert.equal(auth.error, null);
  });
});

describe("언마운트·늦은 응답·StrictMode", () => {
  test("복원 중 언마운트: 요청 중단, 늦게 도착한 응답이 상태를 바꾸지 않음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", "/api/farm/auth/me", late.promise);
    await mount();
    const before = history.length;
    await unmount();
    assert.equal(fx.calls[0].signal.aborted, true);
    late.resolve(json(200, WORKER));
    await flush(8);
    assert.equal(history.length, before, "언마운트 후 렌더 없음");
  });

  test("로그인 중 언마운트: 요청 중단, 결과 null, 이후 렌더 없음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await settle();
    const late = lateIgnoringAbort();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", late.promise).on("GET", "/api/farm/auth/me", json(200, WORKER));
    let pending;
    await act(async () => { pending = auth.login("user01", "pw"); await flush(); });
    const before = history.length;
    await unmount();
    assert.equal(fx.calls.at(-1).signal.aborted, true);
    late.resolve(empty(204));
    assert.equal(await pending, null);
    await flush(8);
    assert.equal(history.length, before);
  });

  test("StrictMode: 첫 effect 요청은 중단, 이전 요청의 늦은 200이 최신 401 결과를 덮지 않음, 이후 로그인 가능", async () => {
    const first = lateIgnoringAbort(), second = deferred();
    fx.on("GET", "/api/farm/auth/me", first.promise).on("GET", "/api/farm/auth/me", second.promise);
    await mount(true);
    assert.equal(fx.calls.length, 2, "StrictMode effect 재실행으로 /me 2회");
    assert.equal(fx.calls[0].signal.aborted, true);
    assert.equal(fx.calls[1].signal.aborted, false);
    second.resolve(empty(401)); await settle();
    assert.equal(auth.status, "anonymous");
    first.resolve(json(200, EMPLOYER)); await settle();
    assert.equal(auth.status, "anonymous", "늦은 이전 응답 무시");
    assert.equal(auth.member, null);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(204)).on("GET", "/api/farm/auth/me", json(200, WORKER));
    let member;
    await act(async () => { member = await auth.login("user01", "pw"); });
    assert.deepEqual(member, WORKER, "cleanup 뒤 operation이 남아 로그인이 막히지 않음");
  });

  test("StrictMode: 정상 복원(두 번째 요청 200)", async () => {
    fx.on("GET", "/api/farm/auth/me", deferred().promise).on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(true); await settle();
    assert.equal(auth.status, "authenticated");
    assert.deepEqual(auth.member, WORKER);
    assert.equal(auth.operation, null);
  });

  test("재마운트(새로고침 해당) 시 /me로 다시 복원", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await mount(); await settle();
    await unmount();
    fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await mount(); await settle();
    assert.deepEqual(fx.auth(), ["GET /me", "GET /me"]);
    assert.equal(auth.status, "authenticated");
  });
});
