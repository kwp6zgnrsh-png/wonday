// App.tsx 전체를 jsdom에서 렌더링해 농업 로그인 연결만 확인한다. 모든 fetch는 모의 함수이며 실제 농업·보험 서버로 나가지 않는다.
// 농업 인증 외 경로(날씨·보험 등)는 모의 함수가 599로 응답하고 기록만 한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/agriworkBrand.ts");

let fx, clock, root, container;
const settle = async (n = 10) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const $ = selector => container.querySelector(selector);
const sidebar = text => byText(container, ".studio-links button", text);
async function openFarm() { await act(async () => { click(sidebar(agriworkName)); }); await settle(); }
async function openInsurance() { await act(async () => { click(sidebar("WON데이 보험")); }); await settle(); }
async function openMy() { await act(async () => { click(byText(container, ".bottom-nav button", "MY")); }); await settle(); }
const loginInput = () => $("input[name=loginId]");
async function submitLogin(loginId, password) {
  setInput(loginInput(), loginId); setInput($("input[name=password]"), password);
  await act(async () => { loginInput().form.requestSubmit(); await flush(); });
}
const loginReplies = (me, login = empty(204)) => fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", login)
  .on("GET", "/api/farm/auth/me", me);
const profileText = () => $(".farm-profile-account")?.textContent ?? "";
const logoutButton = () => $(".farm-profile-logout");

beforeEach(() => { localStorage.clear(); fx = installFetch(); clock = installTimers(); });
afterEach(async () => { if (root) await unmount(); clock.restore(); });

describe("기존 체험 로그인 제거", () => {
  test("localStorage의 기존 로그인 플래그·회원 ID·역할·브라우저 회원만으로 인증되지 않음(/me 401이면 로그인 화면)", async () => {
    localStorage.setItem("onday-farm-login", "true");
    localStorage.setItem("wonday-farm-member-id", JSON.stringify("worker.demo"));
    localStorage.setItem("onday-role", JSON.stringify("고용주"));
    localStorage.setItem("wonday-farm-members-v1", JSON.stringify([{ id: "local01", name: "로컬 회원", role: "고용주", salt: "s", passwordHash: "h" }]));
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount();
    await openFarm();
    assert.ok(loginInput(), "로그인 화면");
    assert.equal(profileText(), "");
    assert.equal(loginInput().value, "");
    assert.deepEqual(fx.auth(), ["GET /me"]);
  });

  test("고정 체험 계정(worker.demo/onday2026)은 서버가 401이면 통과하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(401));
    await submitLogin("worker.demo", "onday2026"); await settle();
    assert.ok(loginInput(), "여전히 로그인 화면");
    assert.match($("[role=alert]").textContent, /아이디와 비밀번호를 확인해 주세요/);
  });
});

describe("서버 회원 연결", () => {
  test("근로자 탭에서 고용주 계정 로그인: 서버 역할(고용주)·이름으로 화면 전환, 프로필에 서버 이름", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    loginReplies(json(200, EMPLOYER));
    await submitLogin("boss01", "pw"); await settle();
    assert.equal(loginInput(), null, "로그인 화면 종료");
    assert.ok(byText(container, ".bottom-nav button", "MY"));
    await openMy();
    assert.match(profileText(), /고용주 계정/);
    assert.match(profileText(), /가상 고용주님/);
    assert.ok(!profileText().includes("이온농장"), "고정 표시 이름으로 대체하지 않음");
  });

  test("재마운트(새로고침 해당): /me 200으로 로그인 복원, 자격 증명 재입력 없음, 근로자 이름·역할 표시", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm();
    assert.equal(loginInput(), null);
    await openMy();
    assert.match(profileText(), /근로자 계정/);
    assert.match(profileText(), /가상 근로자님/);
    await unmount();
    fx.on("GET", "/api/farm/auth/me", json(200, EMPLOYER));
    await mount(); await openFarm(); await openMy();
    assert.match(profileText(), /가상 고용주님/);
    assert.deepEqual(fx.auth(), ["GET /me", "GET /me"]);
    assert.ok(!fx.auth().some(x => x.includes("login")));
  });

  test("체험 급여 계좌는 역할이 아니라 서버 회원 ID별로 분리(기존 역할 키 값은 사용하지 않음)", async () => {
    localStorage.setItem("wonday-demo-salary-accounts", JSON.stringify({
      근로자: { bank: "가상은행", accountNumber: "1111222233", holder: "역할키예금주" },
      [String(WORKER.id)]: { bank: "가상은행", accountNumber: "4444555566", holder: "회원키예금주" },
    }));
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm(); await openMy();
    const text = $(".farm-profile").textContent;
    assert.ok(!text.includes("역할키예금주"), "역할 키 계좌 미표시");
    assert.ok(text.includes("회원키예금주") || text.includes("5566"), "회원 ID 키 계좌 표시");
  });

  test("고용주 공고 소유자 ID는 서버 회원 ID: farmer.demo 데모 공고로 대체하지 않음", async () => {
    const { employerJobs } = await vite.ssrLoadModule("/src/farmEmployerJobs.ts");
    const jobs = [{ id: "a", demoPosting: true }, { id: "b", employerId: String(EMPLOYER.id) }, { id: "c", employerId: "farmer.demo" }];
    assert.deepEqual(employerJobs(jobs, String(EMPLOYER.id)).map(j => j.id), ["b"]);
    assert.deepEqual(employerJobs(jobs, "").map(j => j.id), []);
  });
});

describe("로그아웃", () => {
  test("프로필 로그아웃: CSRF → 서버 logout, 처리 중 버튼 잠금·중복 클릭 차단, 204 후 로그인 화면", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm(); await openMy();
    const post = deferred();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", post.promise);
    await act(async () => { click(logoutButton()); await flush(); });
    assert.equal(logoutButton().disabled, true);
    assert.equal(logoutButton().textContent, "로그아웃 중…");
    await act(async () => { click(logoutButton()); logoutButton().disabled = false; click(logoutButton()); await flush(); });
    assert.equal(fx.auth().filter(x => x === "POST /logout").length, 1, "중복 POST 없음");
    post.resolve(empty(204)); await settle();
    assert.ok(loginInput(), "로그인 화면으로");
    assert.equal(fx.calls.find(c => c.url.endsWith("/logout")).init.headers["X-CSRF-TOKEN"], CSRF.token);
  });

  test("로그아웃 실패: 화면만 로그아웃하지 않고 회원 유지·오류 안내", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm(); await openMy();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(500));
    await act(async () => { click(logoutButton()); await flush(); }); await settle();
    assert.equal(loginInput(), null);
    assert.match(profileText(), /가상 근로자님/);
    assert.match($(".farm-auth-error[role=alert]").textContent, /일시적으로 응답하지 못했어요/);
    assert.equal(logoutButton().disabled, false);
  });
});

describe("다른 앱 이동·회원가입·보험", () => {
  test("로그인 응답 대기 중 보험 앱으로 이동: 늦은 로그인 성공이 화면을 농업으로 강제 전환하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    const post = deferred();
    loginReplies(json(200, WORKER), post.promise);
    await submitLogin("user01", "pw");
    await openInsurance();
    const before = $(".bottom-nav").getAttribute("aria-label");
    assert.equal(before, "보험 메뉴");
    post.resolve(empty(204)); await settle();
    assert.equal($(".bottom-nav").getAttribute("aria-label"), "보험 메뉴", "보험 화면 유지");
    assert.equal(loginInput(), null);
    await openFarm();
    assert.equal(loginInput(), null, "세션은 서버 확인대로 인증 상태");
  });

  test("서버 연결 전 회원가입: 안내 표시·완료 버튼 비활성, 제출해도 인증 상태·로컬 회원 생성 없음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    await act(async () => { click(byText(container, "button", "처음이신가요? 회원가입")); }); await settle();
    const done = byText(container, "button", "회원가입 완료");
    assert.ok(done);
    assert.equal(done.disabled, true);
    assert.match($(".farm-signup").textContent, /회원가입 화면 연결은 준비 중이에요/);
    await act(async () => { $(".farm-signup form").requestSubmit(); await flush(); }); await settle();
    assert.ok($(".farm-signup"), "가입 화면 유지(완료 처리 없음)");
    assert.equal(localStorage.getItem("wonday-farm-members-v1"), null);
    assert.equal(localStorage.getItem("onday-farm-login"), null);
    assert.deepEqual(fx.auth(), ["GET /me"], "가입으로 농업 인증 요청 없음");
  });

  test("보험 로그인은 보험 서버 세션을 사용하며 농업 인증 상태를 변경하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401)).on("GET", "/api/insurance/auth/me", empty(401));
    await mount(); await openInsurance(); await openMy();
    const input = $(".insurance-server-login input[name=loginId]");
    assert.ok(input, "보험 로그인 화면");
    assert.equal(input.value, "", "기존 체험 계정을 자동 입력하지 않음");
    fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", empty(204))
      .on("GET", "/api/insurance/auth/me", json(200, WORKER));
    setInput(input, "insurance-worker"); setInput($(".insurance-server-login input[name=password]"), "sample-password");
    await act(async () => { input.form.requestSubmit(); await flush(); }); await settle();
    assert.equal($(".insurance-server-login"), null);
    assert.equal(localStorage.getItem("onday-ins-login"), null);
    assert.deepEqual(fx.auth(), ["GET /me"]);
    assert.equal(fx.calls.filter(c => c.url === "/api/insurance/auth/login").length, 1);

  });
});
