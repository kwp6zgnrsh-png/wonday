import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
import { CONTRACT, CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { dashboardFixture } from "./dashboard-fixtures.mjs";
import { batch, BATCH_DATE } from "./weather-batch-fixtures.mjs";
import { cancellationResult } from "./cancellation-batch-fixtures.mjs";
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
async function period(days) { await press("button", "최근 7일"); await press(".period-picker-panel button", `최근 ${days}일`); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/weather/batches?date=" + BATCH_DATE, () => json(200, batch()))
    .always("GET", "/api/insurance/admin/dashboard?days=7", () => json(200, dashboardFixture()))
    .always("GET", "/api/insurance/admin/dashboard?days=14", () => json(200, dashboardFixture(14)))
    .always("GET", "/api/insurance/admin/customers?limit=20", () => json(200, page([])))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/customers/3", () => json(200, CUSTOMER_DETAIL))
    .always("GET", "/api/insurance/admin/customers/3/contracts?limit=20", () => json(200, page([CUSTOMER_CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/contracts/42", () => json(200, CONTRACT_DETAIL))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history?limit=20", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("대시보드는 관리자 세션 확인 후 서버 집계·접수 추이·기상 수집률을 표시", async () => {
  await mount(); const content = $(".admin-live-dashboard").textContent;
  assert.match(content, /전체 1건/); assert.match(content, /기상 수집률/); assert.match(content, /0 \/ 46건 기상자료 수집 완료/); assert.match(content, /2026-11-25 ~ 2026-12-01/);
  assert.doesNotMatch(content, /GMT/); assert.equal($(".preview-banner"), null); assert.equal($(".collection-card"), null); assert.ok(!content.includes("예시 산정액")); assert.equal($('[name=password]'), null);
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("관리자 확인 중에는 집계를 요청하지 않으며 미인증·권한 오류에서 재확인 가능", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount(); assert.equal(fx.calls.length, 1);
  reply.resolve(empty(401)); await settle(); assert.ok($(".admin-access-error")); await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-live-dashboard"));
});
test("최근 접수 선택 상세의 고객·계약·접수 링크는 실제 서버 ID로 이동", async () => {
  await mount(); await press(".live-recent-claims button", "접수 #101");
  assert.equal(location.hash, "#dashboard"); assert.match($(".dashboard-detail").textContent, /경기 가평군 약정 농장/);
  await press(".dashboard-detail button", "계약 #42"); assert.equal(location.hash, "#contracts/42"); assert.ok($(".contract-linked-row"));
  await go("#dashboard"); await press(".live-recent-claims button", "접수 #101"); await press(".dashboard-detail button", "회원 #3");
  assert.equal(location.hash, "#customers/3"); assert.ok($(".customer-detail-panel"));
  await go("#dashboard"); await press(".live-recent-claims button", "접수 #101"); await press(".dashboard-detail button", "접수 #101");
  assert.equal(location.hash, "#claims/101"); assert.match($(".review-selected-content").textContent, /테스트 근로자/);
});
test("계약 메뉴와 전체 접수 링크는 실제 목록으로 이동", async () => {
  await mount(); await press(".sidebar nav button", "계약 관리"); assert.equal(location.hash, "#contracts"); assert.ok($(".contract-sheet"));
  await go("#dashboard"); await press("button", "전체 접수 보기"); assert.equal(location.hash, "#claims"); assert.match($(".review-selection-workspace").textContent, /테스트 근로자/); assert.ok(!$(".review-selection-workspace [role=alert]"));
});
test("7일·14일 변경은 서버 기간과 날짜 표를 함께 바꾸고 이전 요청을 취소", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await mount();
  const old = fx.calls.find(call => call.url.endsWith("days=7")); await period(14); assert.equal(old.signal.aborted, true);
  reply.resolve(json(200, dashboardFixture())); await settle(); assert.match($(".live-daily-claims").textContent, /2026-11-18 ~ 2026-12-01/); assert.equal($(".live-daily-claims tbody").children.length, 14);
});
test("새로고침은 기존 카드를 유지하며 갱신 중 안내 후 최신 서버 집계로 교체", async () => {
  await mount(); const reply = deferred(); fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await press("button", "대시보드 새로고침"); assert.ok($(".admin-live-dashboard")); assert.match($(".live-dashboard-toolbar").textContent, /집계 갱신 중/);
  reply.resolve(json(200, { ...dashboardFixture(), generatedAt: "2026-12-01T12:34:00+09:00" })); await settle(); assert.match($(".live-dashboard-toolbar").textContent, /12:34/);
});

for (const status of [200, 503]) test(`접수 진행 중 집계 새로고침 ${status}에서도 최초 POST와 카드 상태를 유지`, async () => {
  const post = deferred(), aggregate = deferred(); post.promise.ignoreAbort = true;
  fx.always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" }));
  fx.on("POST", "/api/insurance/admin/claims/intake-batches", post.promise);
  await mount(); await press("button", "선택일 수집·접수"); const card = $(".weather-preview-card"), call = fx.calls.find(c => c.method === "POST");
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", aggregate.promise); await press("button", "대시보드 새로고침");
  try {
    assert.equal(call.signal.aborted, false); assert.equal($(".weather-preview-card"), card); assert.equal($("#collect-selected-day").disabled, true);
    aggregate.resolve(status === 200 ? json(200, dashboardFixture()) : empty(503)); await settle();
    assert.equal($(".weather-preview-card"), card); assert.equal($("#collect-selected-day").disabled, true);
    await press("button", "선택일 수집·접수 중…"); assert.equal(fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/claims/intake-batches")).length, 1);
    if (status === 503) assert.ok($(".live-dashboard-toolbar [role=alert]"));
    post.resolve(json(200, cancellationResult())); await settle(); assert.match($(".combined-task-status").textContent, /새 접수 2건/);
    assert.equal(fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/claims/intake-batches")).length, 1);
  } finally { aggregate.resolve(empty(503)); post.resolve(json(200, cancellationResult())); await settle(); }
});

test("접수 진행 중 집계 기간을 바꿔도 요청과 결과를 유지", async () => {
  const post = deferred(), aggregate = deferred(); post.promise.ignoreAbort = true;
  fx.always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" }));
  fx.on("POST", "/api/insurance/admin/claims/intake-batches", post.promise);
  await mount(); await press("button", "선택일 수집·접수"); const card = $(".weather-preview-card"), call = fx.calls.find(c => c.method === "POST");
  fx.on("GET", "/api/insurance/admin/dashboard?days=14", aggregate.promise); await period(14);
  try {
    assert.equal(call.signal.aborted, false); assert.equal($(".weather-preview-card"), card);
    aggregate.resolve(json(200, dashboardFixture(14))); await settle(); assert.equal($(".weather-preview-card"), card);
    post.resolve(json(200, cancellationResult())); await settle(); assert.match($(".combined-task-status").textContent, /완료 · 새 접수 2건/);
    assert.equal(fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/claims/intake-batches")).length, 1);
  } finally { aggregate.resolve(json(200, dashboardFixture(14))); post.resolve(json(200, cancellationResult())); await settle(); }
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
test("정상 빈 집계는 0건과 모든 날짜를 표시", async () => {
  const value = dashboardFixture(); value.customerCount = 0; value.contracts = value.claims = { total: 0, byStatus: [] }; value.recentClaims = []; value.dailyClaims.forEach(row => { row.count = 0; });
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, value)); await mount(); assert.match($(".review-summary").textContent, /전체 0건/); assert.match($(".live-recent-claims").textContent, /등록된 보상 접수가 없어요/); assert.equal($(".live-daily-claims tbody").children.length, 7);
});
test("미지원 상태는 저장 코드를 표시하고 지급·승인 동작을 만들지 않음", async () => {
  const value = dashboardFixture(); value.claims.byStatus[0].status = "NEEDS_REVIEW"; value.recentClaims[0] = { ...CLAIM, status: "NEEDS_REVIEW" };
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, value)); await mount(); assert.match($(".admin-live-dashboard").textContent, /상태 확인 필요 \(NEEDS_REVIEW\)/); assert.equal(byText(container, "button", "승인"), undefined);
});
test("메뉴 이동 뒤 늦은 집계 응답은 다른 화면을 덮어쓰지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/dashboard?days=7", reply.promise); await mount();
  await go("#contracts"); reply.resolve(json(200, dashboardFixture())); await settle(); assert.ok($(".contract-sheet")); assert.equal($(".admin-live-dashboard"), null);
});
test("기존 preview 주소도 별도 시안 없이 운영 대시보드와 실제 집계를 표시", async () => {
  await mount("?preview=1#dashboard"); assert.equal($(".preview-banner"), null); assert.equal($(".collection-card"), null); assert.ok($(".admin-live-dashboard"));
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me");
  assert.ok(fx.calls.some(call => call.url === "/api/insurance/admin/dashboard?days=7"));
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("운영 대시보드는 3카드·고객 목록·선택 상세 배치를 사용", async () => {
  await mount();
  assert.equal(container.querySelectorAll(".overview-cards > .overview-card").length, 3);
  assert.ok($(".review-summary .summary-actions")); assert.ok($(".occurrence-card"));
  assert.ok($(".customer-workspace .dashboard-customers")); assert.ok($(".dashboard-selection-empty"));
  assert.equal(fx.calls.filter(call => call.url.includes("/admin/claims/101")).length, 0);
  await press(".live-recent-claims button", "접수 #101");
  assert.ok($(".dashboard-detail .customer-profile-summary")); assert.ok($(".detail-facts-grid"));
  assert.match($(".dashboard-detail").textContent, /가평 관측소/);
  assert.ok(!$(".dashboard-detail").textContent.includes("예시 산정액"));
});

test("고객 검색·상태 필터는 최근 접수만 대상으로 하며 선택 상세를 초기화", async () => {
  await mount(); await press(".live-recent-claims button", "접수 #101");
  await act(async () => setInput($('[aria-label="고객 또는 접수번호 검색"]'), "없는 회원")); await settle();
  assert.equal($(".dashboard-customer"), null); assert.ok($(".dashboard-selection-empty")); assert.equal($(".customer-profile-summary"), null);
  await act(async () => setInput($('[aria-label="고객 또는 접수번호 검색"]'), "101")); await settle();
  assert.match($(".dashboard-customer").textContent, /테스트 근로자/);
  await press(".customer-filters button", "지급 대기"); assert.equal($(".dashboard-customer"), null);
  await press(".customer-filters button", "전체 접수"); assert.ok($(".dashboard-customer"));
  assert.ok($(".customer-list-footer").textContent.includes("최대 10건"));
});

test("상단 심사 집계는 최근 접수 수가 아닌 서버 전체 집계를 사용", async () => {
  const data = dashboardFixture();
  data.claims = { total: 12, byStatus: [{ status: "REVIEWING", count: 3 }, { status: "APPROVED", count: 2 }, { status: "PAID", count: 5 }, { status: "REJECTED", count: 2 }] };
  data.recentClaims = Array.from({ length: 10 }, (_, index) => ({ ...CLAIM, id: 120 - index }));
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, data)); await mount();
  assert.match($(".review-summary").textContent, /전체 12건/); assert.match($(".review-summary .overview-number").textContent, /75%/);
  assert.equal(container.querySelectorAll(".dashboard-customer").length, 10);
  assert.equal($(".summary-actions button strong").textContent, "3");
});

for (const status of [401, 403]) test(`${status} 선택 상세 권한 상실은 목록·집계·선택 상세를 함께 제거`, async () => {
  await mount(); fx.on("GET", "/api/insurance/admin/claims/101", call => stalledJson(status, call.signal));
  await press(".live-recent-claims button", "접수 #101");
  assert.ok($(".admin-access-error")); assert.equal($(".admin-live-dashboard"), null); assert.ok(!container.textContent.includes("테스트 근로자"));
});

test("선택 상세 장애는 실패 안내와 재조회를 제공하고 서버 자료로 복구", async () => {
  await mount(); fx.on("GET", "/api/insurance/admin/claims/101", empty(500)); await press(".live-recent-claims button", "접수 #101");
  assert.ok($(".dashboard-detail [role=alert]")); assert.ok($(".dashboard-customer"));
  await press(".dashboard-detail button", "상세 다시 조회"); assert.match($(".dashboard-detail").textContent, /가평 관측소/);
});

test("운영 기간 선택은 서버 지원 7일·14일만 노출", async () => {
  await mount(); await press("button", "최근 7일"); assert.equal(byText(container, ".period-picker-panel button", "최근 30일"), undefined);
  assert.equal(container.querySelectorAll(".period-picker-panel button").length, 2);
});

test("접수 A의 늦은 상세 응답은 새로 선택한 B 상세를 덮어쓰지 않음", async () => {
  const data = dashboardFixture();
  data.claims = { total: 2, byStatus: [{ status: "REVIEWING", count: 2 }] };
  data.recentClaims = [{ ...CLAIM, id: 102, memberName: "새 접수 고객" }, CLAIM];
  fx.on("GET", "/api/insurance/admin/dashboard?days=7", json(200, data)); await mount();
  const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/admin/claims/101", reply.promise);
  await press(".live-recent-claims button", "접수 #101");
  fx.on("GET", "/api/insurance/admin/claims/102", json(200, { ...DETAIL, claim: data.recentClaims[0], weatherStation: { ...DETAIL.weatherStation, claimCaseId: 102 } }));
  await press(".live-recent-claims button", "접수 #102"); reply.resolve(json(200, DETAIL)); await settle();
  assert.match($(".customer-profile-summary").textContent, /새 접수 고객/);
  assert.ok(!$(".dashboard-detail").textContent.includes("테스트 근로자"));
  assert.ok(fx.calls.find(call => call.url.endsWith("/admin/claims/101")).signal.aborted);
});
