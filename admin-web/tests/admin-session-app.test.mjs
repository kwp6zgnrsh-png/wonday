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
    .always("POST", DEMO, () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/dashboard?days=7", () => json(200, dashboardFixture()))
    .always("GET", "/api/insurance/admin/claims?limit=20", () => json(200, page([CLAIM])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("첫 관리자 진입은 로그인 화면 없이 세션을 준비하고 실제 대시보드 조회", async () => {
  fx.on("GET", ME, empty(401)); await mount(); assert.ok($(".admin-live-dashboard")); assert.ok(!$(".admin-access-error"));
  assert.ok(!$('[name=password]')); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("시연 모드가 꺼져 있으면 자료 조회 없이 접근 재확인을 유지", async () => {
  fx.on("GET", ME, empty(401)).on("GET", DEMO, json(200, { enabled: false })); await mount();
  assert.ok($(".admin-access-error")); assert.equal(fx.calls.filter(call => call.url.includes("admin/dashboard")).length, 0);
});

test("자동 접속 실패 뒤 재확인으로 세션 준비를 다시 시도해 복구", async () => {
  fx.on("GET", ME, empty(401)).on("POST", DEMO, json(503, { code: "ADMIN_DEMO_UNAVAILABLE" })); await mount(); assert.ok($(".admin-access-error"));
  fx.on("GET", ME, empty(401)); await act(async () => click(byText(container, "button", "접근 상태 다시 확인"))); await settle();
  assert.ok($(".admin-live-dashboard")); assert.equal(fx.calls.filter(call => call.method === "POST").length, 2);
});

test("세션 만료 후 메뉴 진입도 자동으로 준비하고 일반 회원은 승격하지 않음", async () => {
  await mount(); fx.on("GET", ME, empty(401));
  await act(async () => { location.hash = "#claims"; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  assert.ok($(".admin-claim-results")); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
  fx.on("GET", ME, json(200, { ...ADMIN, role: "WORKER" }));
  await act(async () => { location.hash = "#dashboard"; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  assert.ok($(".admin-access-error")); assert.equal(fx.calls.filter(call => call.method === "POST").length, 1);
});
