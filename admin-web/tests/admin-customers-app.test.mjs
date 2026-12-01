import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CUSTOMER, CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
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
async function mount(hash = "#customers") {
  history.replaceState(null, "", "/" + hash); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function search(name, id = "") {
  const form = $('[aria-label="고객 조회 조건"]'); setInput(form.querySelector('[name=name]'), name); setInput(form.querySelector('[name=memberId]'), id);
  await act(async () => form.requestSubmit()); await settle();
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/customers?limit=20", () => json(200, page([CUSTOMER])))
    .always("GET", "/api/insurance/admin/customers/3", () => json(200, CUSTOMER_DETAIL))
    .always("GET", "/api/insurance/admin/customers/3/contracts?limit=20", () => json(200, page([CUSTOMER_CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history?limit=20", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("고객 메뉴는 실제 자료만 표시하고 로그인·시연 옵션·예시 고객을 표시하지 않음", async () => {
  await mount(); assert.match($(".admin-customer-results").textContent, /실제 보험 고객/); assert.match($(".admin-customer-results").textContent, /\*\*\*-\*\*\*\*-5678/);
  assert.equal($(".preview-banner"), null); assert.equal($('[name=password]'), null); assert.ok(!$("#main-content").textContent.includes("김하루"));
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("관리자 접근 확인 전에는 고객 API를 호출하지 않으며 권한 오류 후 재확인 가능", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount(); assert.equal(fx.calls.length, 1);
  reply.resolve(empty(401)); await settle(); assert.ok($(".admin-access-error")); assert.equal($(".admin-customer-results"), null);
  await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-customer-results"));
});
test("이름·회원 ID로 조회하고 상세 복귀 시 검색 조건 유지, 잘못된 ID는 전송하지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/customers?limit=20&name=%EC%8B%A4%EC%A0%9C&memberId=3", json(200, page([CUSTOMER])));
  await mount(); await search("실제", "3"); await press("button", "실제 보험 고객"); assert.equal(location.hash, "#customers/3");
  await press("button", "목록으로"); assert.equal($('[name=name]').value, "실제"); assert.equal($('[name=memberId]').value, "3");
  const before = fx.calls.length; await search("실제", "abc"); assert.equal(fx.calls.length, before); assert.match($("#main-content").textContent, /표시 개수를 확인/);
});
test("다음 고객 페이지 실패는 기존 고객·커서를 보존하고 같은 페이지를 재조회", async () => {
  fx.on("GET", "/api/insurance/admin/customers?limit=20", json(200, page([CUSTOMER], true)));
  fx.on("GET", "/api/insurance/admin/customers?limit=20&beforeId=3", empty(500)); await mount(); await press("button", "고객 더 불러오기");
  assert.match($(".admin-customer-results").textContent, /실제 보험 고객/);
  fx.on("GET", "/api/insurance/admin/customers?limit=20&beforeId=3", json(200, page([{ ...CUSTOMER, id: 2, name: "다음 고객" }])));
  await press("button", "고객 다음 페이지 다시 조회"); assert.match($(".admin-customer-results").textContent, /다음 고객/);
  assert.equal(fx.calls.filter(call => call.url.endsWith("beforeId=3")).length, 2);
});
test("고객 상세의 계약·접수를 독립 조회하고 실제 접수 상세로 이동", async () => {
  await mount("#customers/3"); assert.match($(".admin-customer-detail").textContent, /현재 동의 유효/);
  assert.match($(".admin-customer-contracts").textContent, /계약 #42/); assert.match($(".admin-customer-claims").textContent, /접수 #101/);
  await press("button", "접수 #101"); assert.equal(location.hash, "#claims/101"); assert.match($(".admin-claim-evidence").textContent, /약정 당시|약정 농장/); assert.ok($(".admin-claim-history"));
});
test("계약 실패가 접수 조회를 막지 않고 재조회로 복구", async () => {
  fx.on("GET", "/api/insurance/admin/customers/3/contracts?limit=20", empty(500)); await mount("#customers/3");
  assert.ok($(".admin-customer-contracts [role=alert]")); assert.match($(".admin-customer-claims").textContent, /접수 #101/);
  await press(".admin-customer-contracts button", "다시 조회"); assert.match($(".admin-customer-contracts").textContent, /계약 #42/);
});
test("계약·접수 빈 결과와 미연결·국적 미확보를 명시적으로 표시", async () => {
  fx.on("GET", "/api/insurance/admin/customers/3", json(200, { customer: { ...CUSTOMER, nationalityType: null, phoneMasked: null }, platformLink: { linked: false, consentRequired: true, consentVersion: null, consentedAt: null } }));
  fx.on("GET", "/api/insurance/admin/customers/3/contracts?limit=20", json(200, page([]))); fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3", json(200, page([])));
  await mount("#customers/3"); assert.match($(".admin-customer-detail").textContent, /미연결/); assert.match($(".admin-customer-detail").textContent, /미확보/);
  assert.match($(".admin-customer-contracts").textContent, /가입 계약이 없어요/); assert.match($(".admin-customer-claims").textContent, /보상 접수가 없어요/);
});
for (const status of [401, 403]) test(`${status} 지연 오류 본문은 기존 고객 상세·계약·접수를 모두 제거`, async () => {
  const reply = deferred(); let signal;
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3", call => { signal = call.signal; return reply.promise; });
  await mount("#customers/3"); assert.ok($(".admin-customer-contracts"));
  reply.resolve(stalledJson(status, signal)); await settle(); assert.ok($(".admin-access-error")); assert.equal($(".admin-customer-detail"), null);
  assert.ok(!$("#main-content").textContent.includes("실제 보험 고객"));
});
test("잘못된 고객 URL은 조회하지 않고 없는 고객은 시연 자료로 대체하지 않음", async () => {
  await mount("#customers/abc"); assert.match($("#main-content").textContent, /고객 번호를 확인/); assert.equal(fx.calls.length, 1);
  fx.on("GET", "/api/insurance/admin/customers/99", json(404, { code: "CUSTOMER_NOT_FOUND" })); await go("#customers/99");
  assert.match($("#main-content").textContent, /고객을 찾을 수 없어요/); assert.equal($(".admin-customer-contracts"), null);
});
test("고객 전환·메뉴 이동 중 늦은 응답은 이전 고객 자료를 되살리지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/customers/3", reply.promise);
  await mount("#customers/3"); fx.on("GET", "/api/insurance/admin/customers/4", json(200, { ...CUSTOMER_DETAIL, customer: { ...CUSTOMER, id: 4, name: "다른 고객" } }));
  fx.on("GET", "/api/insurance/admin/customers/4/contracts?limit=20", json(200, page([]))); fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=4", json(200, page([])));
  await go("#customers/4"); reply.resolve(json(200, CUSTOMER_DETAIL)); await settle(); assert.match($(".admin-customer-detail").textContent, /다른 고객/); assert.ok(!$(".admin-customer-detail").textContent.includes("실제 보험 고객"));
  await go("#dashboard"); assert.equal($(".admin-customer-detail"), null);
});
test("예시 지급의 고객 이동은 실제 같은 번호의 고객을 열지 않고 목록으로 이동", async () => {
  await mount("#payments/104"); await press("button", "고객 이력에서 확인"); assert.equal(location.hash, "#customers"); assert.ok($(".admin-customer-results"));
  assert.ok(fx.calls.every(call => !call.url.includes("customers/24")));
});
test("이전 모의 자료를 무시하고 조회 자료를 브라우저 저장소에 남기지 않음", async () => {
  localStorage.setItem("wonday-admin", "old-demo"); await mount("#customers/3");
  assert.equal(localStorage.getItem("wonday-admin"), "old-demo"); assert.equal(localStorage.length, 1); assert.equal(sessionStorage.length, 0);
});

test("미리보기 계약 표는 전체 정보와 42행을 제공하고 행 선택으로 해당 심사에 이동", async () => {
  await mount("?preview=1#contracts/208");
  assert.ok($(".contract-sheet"));
  assert.equal(container.querySelectorAll(".contract-sheet tbody tr").length,42);
  assert.equal($(".contract-customer-detail"),null);
  assert.match($(".contract-linked-row").textContent,/김하루/);
  assert.equal($(".contract-sheet thead th:nth-child(2)").textContent,"회원 번호");
  await press(".contract-sheet tbody tr", "강지우");
  assert.equal(location.hash,"#claims/1001");
  assert.match($(".review-progress-identity").textContent,/강지우.*접수 #1001/);
  assert.equal(fx.calls.length,0);
});

test("미리보기 계약 해지는 확인 취소 시 유지되며 확인 후 로컬 상태만 변경", async () => {
  await mount("?preview=1#contracts");
  window.confirm=()=>false;
  await press(".contract-terminate-button","계약 해지");
  assert.equal(location.hash,"#contracts");
  assert.equal(container.querySelectorAll(".contract-terminate-button").length,42);
  window.confirm=()=>true;
  await press(".contract-terminate-button","계약 해지");
  assert.equal(container.querySelectorAll(".contract-terminate-button").length,41);
  assert.match($(".contract-sheet").textContent,/해지 완료/);
  assert.equal(fx.calls.length,0);
});

test("UI 미리보기 심사는 계약·근거·분석을 표시하고 중복 처리 이력을 숨김", async () => {
  await mount("?preview=1#claims/108");
  assert.equal($(".review-history-strip"), null);
  assert.equal($(".detail-tabs"), null);
  assert.equal(container.querySelectorAll(".review-section").length, 2);
  assert.ok($(".review-decision"));
  assert.match($(".review-contract-link").textContent, /계약번호 #208/);
  assert.equal($(".review-work-weather-link").hash, "#weather");
  assert.equal(fx.calls.length, 0);
});

test("지급 미리보기는 고객 선택과 지급 상세·처리 이력을 한 화면에 표시", async () => {
 await mount("?preview=1#payments/104");
 assert.ok($(".review-selection-list"));
 assert.match($(".payment-information").textContent,/지급 상세/);
 assert.match($(".payment-information").textContent,/계약번호/);
 assert.match($(".payment-information").textContent,/60,000원/);
 assert.match($(".payment-information").textContent,/모의 지급 진행/);
 assert.match($(".payment-history").textContent,/승인/);
 assert.equal(fx.calls.length,0);
});

test("운영 미리보기는 수집 작업 목록을 유지하며 우측 상세를 표시", async () => {
 await mount("?preview=1#weather");
 assert.ok($(".operations-workspace"));
 const first=$(".operations-workspace .review-selection-list button");
 assert.ok(first);
 await act(async()=>first.click());
 assert.ok($(".operations-selected-content .detail-panel"));
 assert.ok($(".operations-workspace .review-selection-list"));
 assert.match($(".operations-selected-content").textContent,/수집 작업 정보/);
 assert.match($(".operations-selected-content").textContent,/수집 시도 이력/);
 assert.equal(fx.calls.length,0);
});
