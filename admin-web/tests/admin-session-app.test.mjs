import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, empty, flush, installDom, installFetch, installTimers, json, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, page } from "./fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const DEMO = "/api/insurance/auth/admin-demo-session", ME = "/api/insurance/auth/me";
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
async function navigate(action) {
  // location.hash 변경은 jsdom에서도 비동기 이벤트다. setImmediate 반복만으로는
  // hashchange 타이머가 실행됐다고 보장할 수 없으므로 실제 화면 이동을 기다린다.
  await act(async () => {
    const changed = new Promise(resolve => window.addEventListener("hashchange", resolve, { once: true }));
    action();
    await changed;
  });
  await settle();
}
async function mount() {
  history.replaceState(null, "", "/#dashboard"); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", ME, () => json(200, ADMIN)).always("GET", DEMO, () => json(200, { enabled: true }))
    .always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "demo-csrf" }))
    .always("POST", DEMO, () => json(200, { ...ADMIN, role: "DEMO_ADMIN" }))
    .always("GET", "/api/insurance/admin/dashboard?days=7", () => json(200, dashboardFixture()))
    .always("GET", "/api/insurance/admin/claims?limit=20", () => json(200, page([CLAIM])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("공개 시연 세션은 운영 대시보드를 열거나 합성 대시보드로 대체하지 않음", async () => {
  fx.on("GET", ME, empty(401)).on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" })); await mount();
  assert.ok(!$(".admin-live-dashboard")); assert.ok($(".admin-access-error")); assert.equal($(".overview-cards"), null);
  assert.ok(!fx.calls.some(call => call.url.startsWith("/api/insurance/admin/")));
  assert.ok(!$('[name=password]')); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("운영 세션이 없는 비활성 서버에서는 합성 대시보드 대신 접근 오류 표시", async () => {
  fx.on("GET", ME, empty(401)).on("GET", DEMO, json(200, { enabled: false, publicPreview: true })); await mount();
  assert.ok($(".admin-access-error")); assert.equal($(".overview-cards"), null); assert.equal(fx.calls.filter(call => call.url.includes("admin/dashboard")).length, 0);
  assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
});

test("자동 접속 실패 뒤 재확인으로 세션 준비를 다시 시도해 복구", async () => {
  fx.on("GET", ME, empty(401)).on("POST", DEMO, json(503, { code: "ADMIN_DEMO_UNAVAILABLE" })); await mount(); assert.ok($(".admin-access-error"));
  fx.on("GET", ME, empty(401)).on("GET", ME, json(200, ADMIN))
    .on("GET", DEMO, json(200, { enabled: false, publicAdmin: true })).on("POST", DEMO, json(200, ADMIN));
  await act(async () => click(byText(container, "button", "접근 상태 다시 확인"))); await settle();
  assert.ok($(".admin-live-dashboard")); assert.equal(fx.calls.filter(call => call.method === "POST").length, 2);
});

test("운영 세션 만료 후 보상 심사 진입은 자동 시연 전환 없이 로그인 화면을 표시", async () => {
  await mount();
  const before = fx.calls.length;
  fx.on("GET", ME, empty(401));
  await navigate(() => { location.hash = "#claims"; });
  assert.ok($(".admin-login-layout")); assert.ok($('[name=loginId]')); assert.ok($('[name=password]'));
  assert.ok(!$(".admin-live-dashboard")); assert.ok(!$(".live-claims"));
  assert.ok(!$("#main-content").textContent.includes("합성 데이터 시연"));
  assert.deepEqual(fx.calls.slice(before).map(call => [call.method, call.url]), [["GET", ME]]);
});

test("보상 목록 조회 후 세션이 만료되면 기존 자료와 처리 폼을 숨기고 로그인 화면 표시", async () => {
  fx.always("GET", "/api/insurance/admin/claims", () => json(200, page([CLAIM])));
  await mount();
  await navigate(() => { location.hash = "#claims"; });
  assert.match($(".live-claims").textContent, new RegExp(CLAIM.memberName));
  const before = fx.calls.length;
  fx.on("GET", ME, empty(401));
  const openClaim = byText(container, ".live-claims button", `#${CLAIM.id}`);
  assert.ok(openClaim);
  await navigate(() => click(openClaim));
  assert.ok($(".admin-login-layout")); assert.ok($('[name=password]'));
  assert.ok(!$(".live-claims")); assert.ok(!$(".live-claim-form"));
  assert.ok(!$("#main-content").textContent.includes(CLAIM.memberName));
  assert.ok(!$("#main-content").textContent.includes("합성 데이터 시연"));
  assert.deepEqual(fx.calls.slice(before).map(call => [call.method, call.url]), [["GET", ME]]);
});

test("실제 관리자 세션은 기존 운영 대시보드·API를 계속 사용", async () => {
  await mount(); assert.ok($(".admin-live-dashboard")); assert.ok(!$("#main-content").textContent.includes("합성 데이터 시연"));
  assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
});

test("공개 관리자 기본 진입은 ID·비밀번호 입력 없이 실제 대시보드를 표시", async () => {
  fx.on("GET", ME, empty(401)).on("GET", DEMO, json(200, { enabled: false, publicPreview: true, publicAdmin: true }))
    .on("POST", DEMO, json(200, ADMIN));
  await mount(); assert.ok($(".admin-live-dashboard")); assert.ok(!$('[name=password]')); assert.ok(!$('[name=loginId]'));
  assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("공개 관리자 준비 실패는 가짜 데이터로 대체하지 않고 재확인 후 실제 대시보드 복구", async () => {
  fx.always("GET", DEMO, () => json(200, { enabled: false, publicAdmin: true }))
    .always("POST", DEMO, () => json(200, ADMIN));
  fx.on("GET", ME, empty(401)).on("POST", DEMO, json(503, { code: "ADMIN_DEMO_UNAVAILABLE" }));
  await mount(); assert.ok($(".admin-access-error")); assert.ok(!$(".admin-live-dashboard"));
  fx.on("GET", ME, empty(401)); await act(async () => click(byText(container, "button", "접근 상태 다시 확인"))); await settle();
  assert.ok($(".admin-live-dashboard")); assert.ok(!$('[name=password]'));
});
