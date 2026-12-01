import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
import { CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => { const previous = location.hash; click(button); if (location.hash !== previous) window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
}
async function go(hash) { await act(async () => { location.hash = hash; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle(); }
async function mount(hash = "#dashboard") {
  history.replaceState(null, "", "/" + hash); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function period(days) { await act(async () => setInput($('[aria-label="접수 추이 조회 기간"]'), String(days))); await settle(); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/dashboard?days=7", () => json(200, dashboardFixture()))
    .always("GET", "/api/insurance/admin/dashboard?days=14", () => json(200, dashboardFixture(14)))
    .always("GET", "/api/insurance/admin/customers?limit=20", () => json(200, page([])))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([])))
    .always("GET", "/api/insurance/admin/claims", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/customers/3", () => json(200, CUSTOMER_DETAIL))
    .always("GET", "/api/insurance/admin/customers/3/contracts?limit=20", () => json(200, page([CUSTOMER_CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/contracts/42", () => json(200, CONTRACT_DETAIL))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history?limit=20", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("대시보드는 관리자 세션 확인 후 서버 전체 집계·상태·추이를 표시하고 시연 지급액·수집률을 표시하지 않음", async () => {
  await mount(); const content = $(".admin-live-dashboard").textContent;
  assert.match(content, /22명/); assert.match(content, /7건/); assert.match(content, /보장 시작 예정/); assert.match(content, /2026-11-25 ~ 2026-12-01/);
  assert.equal($(".preview-banner"), null); assert.equal($(".collection-card"), null); assert.ok(!content.includes("예시 산정액")); assert.equal($('[name=password]'), null);
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("관리자 확인 중에는 집계를 요청하지 않으며 미인증·권한 오류에서 재확인 가능", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount(); assert.equal(fx.calls.length, 1);
  reply.resolve(empty(401)); await settle(); assert.ok($(".admin-access-error")); await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-live-dashboard"));
});
test("최근 접수의 고객·계약·접수 링크는 실제 서버 상세를 열고 시연 ID로 대체하지 않음", async () => {
  await mount(); await press(".live-recent-claims button", "계약 #42"); assert.equal(location.hash, "#contracts/42"); assert.ok($(".admin-contract-detail"));
  await go("#dashboard"); await press(".live-recent-claims button", "회원 #3"); assert.equal(location.hash, "#customers/3"); assert.ok($(".admin-customer-detail"));
  await go("#dashboard"); await press(".live-recent-claims button", "접수 #101"); assert.equal(location.hash, "#claims/101"); assert.match($(".live-claim-facts").textContent, /테스트 근로자/); assert.equal(fx.calls.filter(call => call.url.endsWith("/admin/claims/101")).length, 1);
});
test("전체 고객·계약·접수 링크는 실제 목록으로 이동", async () => {
  await mount(); await press("button", "고객 목록 보기"); assert.equal(location.hash, "#customers"); assert.ok($(".admin-customer-results"));
  await go("#dashboard"); await press("button", "계약 목록 보기"); assert.equal(location.hash, "#contracts"); assert.ok($(".admin-contract-results"));
  await go("#dashboard"); await press("button", "접수 목록 보기"); assert.equal(location.hash, "#claims"); assert.match($(".live-claims tbody").textContent, /테스트 근로자/); assert.ok(!$(".live-claims [role=alert]"));
});
test("7일·14일 변경은 서버 기간과 날짜 표를 함께 바꾸고 이전 요청을 취소", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await mount();
  const old = fx.calls.find(call => call.url.endsWith("days=7")); await period(14); assert.equal(old.signal.aborted, true);
  reply.resolve(json(200, dashboardFixture())); await settle(); assert.match($(".live-daily-claims").textContent, /2026-11-18 ~ 2026-12-01/); assert.equal($(".live-daily-claims tbody").children.length, 14);
});
test("새로고침은 기존 집계를 로딩 상태로 바꾸고 최신 서버 집계로 교체", async () => {
  await mount(); const reply = deferred(); fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await press("button", "대시보드 새로고침"); assert.equal($(".admin-live-dashboard"), null);
  reply.resolve(json(200, { ...dashboardFixture(), customerCount: 99 })); await settle(); assert.match($(".admin-live-dashboard").textContent, /99명/);
});
for (const status of [401, 403]) test(`${status} 새로고침의 지연 JSON 오류도 접근 재확인으로 전환`, async () => {
  await mount(); fx.on("GET", "/api/insurance/admin/dashboard?days=7", call => stalledJson(status, call.signal)); await press("button", "대시보드 새로고침");
  assert.ok($(".admin-access-error")); assert.equal($(".admin-live-dashboard"), null); assert.ok(!$("#main-content").textContent.includes("테스트 근로자"));
});
test("통신 실패와 잘못된 집계는 0건으로 표시하지 않고 재조회로 복구", async () => {
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", empty(500)); await mount(); assert.ok($(".admin-query-error")); assert.equal($(".overview-cards"), null);
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, { ...dashboardFixture(), customerCount: -1 })); await press("button", "다시 조회"); assert.ok($(".admin-query-error"));
  await press("button", "다시 조회"); assert.ok($(".admin-live-dashboard"));
});
test("정상 빈 집계는 0명·0건과 모든 날짜를 표시", async () => {
  const value = dashboardFixture(); value.customerCount = 0; value.contracts = value.claims = { total: 0, byStatus: [] }; value.recentClaims = []; value.dailyClaims.forEach(row => { row.count = 0; });
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, value)); await mount(); assert.match($(".admin-live-dashboard").textContent, /0명/); assert.match($(".live-recent-claims").textContent, /등록된 보상 접수가 없어요/); assert.equal($(".live-daily-claims tbody").children.length, 7);
});
test("미지원 상태는 저장 코드를 표시하고 지급·승인 동작을 만들지 않음", async () => {
  const value = dashboardFixture(); value.claims.byStatus[0].status = "NEEDS_REVIEW"; value.recentClaims[0] = { ...CLAIM, status: "NEEDS_REVIEW" };
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, value)); await mount(); assert.match($(".admin-live-dashboard").textContent, /상태 확인 필요 \(NEEDS_REVIEW\)/); assert.equal(byText(container, "button", "승인"), undefined);
});
test("메뉴 이동 뒤 늦은 집계 응답은 다른 화면을 덮어쓰지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await mount();
  await go("#contracts"); reply.resolve(json(200, dashboardFixture())); await settle(); assert.ok($(".admin-contract-results")); assert.equal($(".admin-live-dashboard"), null);
});
test("시안 미리보기는 기존 대시보드를 유지하며 실제 API·브라우저 저장소를 사용하지 않음", async () => {
  await mount("?preview=1#dashboard"); assert.equal($(".preview-banner"), null); assert.ok($(".collection-card")); assert.equal($(".admin-live-dashboard"), null); assert.equal(fx.calls.length, 0);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});
