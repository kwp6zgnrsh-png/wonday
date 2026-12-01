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

test("공개 시연 세션은 합성 화면만 표시하고 운영 데이터 API는 호출하지 않음", async () => {
  fx.on("GET", ME, empty(401)).on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" })); await mount();
  assert.ok(!$(".admin-live-dashboard")); assert.match($("#main-content").textContent, /합성 데이터 시연/);
  assert.ok(!fx.calls.some(call => call.url.startsWith("/api/insurance/admin/")));
  assert.ok(!$('[name=password]')); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("기본 비활성 서버에서도 추가 설정·세션 발급 없이 합성 화면은 사용 가능", async () => {
  fx.on("GET", ME, empty(401)).on("GET", DEMO, json(200, { enabled: false, publicPreview: true })); await mount();
  assert.match($("#main-content").textContent, /합성 데이터 시연/); assert.equal(fx.calls.filter(call => call.url.includes("admin/dashboard")).length, 0);
  assert.equal(fx.calls.filter(call => call.method === "POST").length, 0);
});

test("자동 접속 실패 뒤 재확인으로 세션 준비를 다시 시도해 복구", async () => {
  fx.on("GET", ME, empty(401)).on("POST", DEMO, json(503, { code: "ADMIN_DEMO_UNAVAILABLE" })); await mount(); assert.ok($(".admin-access-error"));
  fx.on("GET", ME, empty(401)).on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" })); await act(async () => click(byText(container, "button", "접근 상태 다시 확인"))); await settle();
  assert.match($("#main-content").textContent, /합성 데이터 시연/); assert.equal(fx.calls.filter(call => call.method === "POST").length, 2);
});

test("운영 세션 만료 후 시연으로 전환하면 실제 자료를 제거하고 이후 조회·변경도 합성 시안만 사용", async () => {
  await mount(); fx.on("GET", ME, empty(401)).on("GET", ME, json(200, { ...ADMIN, role: "DEMO_ADMIN" }));
  await act(async () => { location.hash = "#claims"; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  assert.ok(!$(".admin-claim-results")); assert.match($("#main-content").textContent, /합성 데이터 시연/);
  const before = fx.calls.length;
  await act(async () => { location.hash = "#dashboard"; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  assert.equal(fx.calls.length, before); assert.ok(!$(".admin-live-dashboard"));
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
