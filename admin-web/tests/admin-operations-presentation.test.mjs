import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { flush, installDom, installFetch, json, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CONTRACT, CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { CUSTOMER, CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
import { JOB, ATTEMPT, STATION } from "./weather-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
let fx, root, container;
const $ = selector => container.querySelector(selector);
async function mount(path) {
  history.replaceState(null, "", "/" + path); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await act(async () => { await flush(); });
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch();
  const weather = "/api/insurance/admin/weather/collection-jobs";
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/dashboard?days=7", () => json(200, dashboardFixture()))
    .always("GET", "/api/insurance/admin/claims", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history", () => json(200, page([HISTORY])))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([CONTRACT])))
    .always("GET", "/api/insurance/admin/contracts/42", () => json(200, CONTRACT_DETAIL))
    .always("GET", "/api/insurance/admin/customers?limit=20", () => json(200, page([CUSTOMER])))
    .always("GET", "/api/insurance/admin/customers/3", () => json(200, CUSTOMER_DETAIL))
    .always("GET", "/api/insurance/admin/customers/3/contracts?limit=20", () => json(200, page([CUSTOMER_CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/weather/stations", () => json(200, [STATION]))
    .always("GET", weather + "?limit=20", () => json(200, page([JOB])))
    .always("GET", weather + "/301", () => json(200, { ...JOB, lastCollectionId: null }))
    .always("GET", weather + "/301/attempts?limit=20", () => json(200, page([ATTEMPT])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } });

for (const [path, selector] of [
  ["", ".live-claims .review-selection-workspace"], ["#claims", ".live-claim-list"], ["#claims/101", ".live-review-detail .review-detail-columns"],
  ["#contracts", ".admin-contract-results.contract-sheet"], ["#contracts/42", ".live-contract-detail"],
  ["#customers", ".admin-customer-results .customer-identity-link"], ["#customers/3", ".admin-customer-detail.customer-detail-columns"],
  ["#weather", ".live-weather-workspace"], ["#weather/301", ".live-weather-detail-grid"], ["#stations", ".admin-weather-stations.station-sheet"],
]) test(`${path || "/"}: 운영 디자인 적용과 실제 자료 조회 유지`, async () => {
  await mount(path); assert.ok($("#main-content.operations-design")); assert.ok($(selector));
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.ok(fx.calls.every(call => call.method === "GET"));
});

for (const path of ["#dashboard", "#payments", "#payments/104"]) test(`${path}: 제외한 화면은 운영 디자인 범위에 포함하지 않음`, async () => {
  await mount(path); assert.equal($("#main-content.operations-design"), null);
});

for (const path of ["#contracts", "#contracts/102", "#claims", "#claims/107", "#customers", "#customers/3", "#weather", "#weather/305", "#stations"]) {
  test(`preview=1${path}: 기존 시안과 무API 동작을 유지`, async () => {
    await mount("?preview=1" + path); assert.equal($("#main-content.operations-design"), null); assert.equal(fx.calls.length, 0);
    assert.match($("#main-content").textContent, /합성 데이터 시연/);
  });
}
