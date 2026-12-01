import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";
import { CONTRACT, CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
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
async function mount(hash = "#contracts") {
  history.replaceState(null, "", "/" + hash); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function search(values) {
  const form = $('[aria-label="계약 조회 조건"]'); for (const [key, value] of Object.entries(values)) setInput(form.querySelector(`[name=${key}]`), value);
  await act(async () => form.requestSubmit()); await settle();
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([CONTRACT])))
    .always("GET", "/api/insurance/admin/contracts/42", () => json(200, CONTRACT_DETAIL))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/customers/3", () => json(200, CUSTOMER_DETAIL))
    .always("GET", "/api/insurance/admin/customers/3/contracts?limit=20", () => json(200, page([CUSTOMER_CONTRACT])))
    .always("GET", "/api/insurance/admin/claims?limit=20&memberId=3", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history?limit=20", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("계약 관리 기본 화면은 관리자 세션 확인 후 실제 목록을 조회하고 시연·로그인 폼을 표시하지 않음", async () => {
  await mount(); assert.match($(".admin-contract-results").textContent, /실제 계약 고객/); assert.equal($(".preview-banner"), null); assert.equal($('[name=password]'), null);
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.ok(fx.calls.every(call => call.method === "GET"));
});
test("관리자 확인이 끝나기 전 계약을 요청하지 않고 권한 오류 후 재확인", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount(); assert.equal(fx.calls.length, 1);
  reply.resolve(empty(403)); await settle(); assert.ok($(".admin-access-error"));
  await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-contract-results"));
});
test("검색 조건과 현재 커서를 전달하고 상세에서 복귀하면 필터 유지", async () => {
  fx.always("GET", "/api/insurance/admin/contracts?limit=20&name=%EC%8B%A4%EC%A0%9C&memberId=3&contractId=42&status=ACTIVE", () => json(200, page([CONTRACT])));
  await mount(); await search({ name: "실제", memberId: "3", contractId: "42", status: "ACTIVE" }); await press("button", "계약 #42"); await press("button", "목록으로");
  assert.equal($('[name=name]').value, "실제"); assert.equal($('[name=contractId]').value, "42"); assert.ok($(".admin-contract-results"));
  const before = fx.calls.length; await search({ contractId: "abc" }); assert.equal(fx.calls.length, before); assert.match($("#main-content").textContent, /표시 개수를 확인/);
});
test("목록 더보기 실패 시 기존 계약을 보존하고 동일 커서로 재시도", async () => {
  fx.on("GET", "/api/insurance/admin/contracts?limit=20", json(200, page([CONTRACT], true)));
  fx.on("GET", "/api/insurance/admin/contracts?limit=20&beforeId=42", empty(500)); await mount(); await press("button", "계약 더 불러오기"); assert.match($(".admin-contract-results").textContent, /계약 #42/);
  fx.on("GET", "/api/insurance/admin/contracts?limit=20&beforeId=42", json(200, page([{ ...CONTRACT, id: 41 }])));
  await press("button", "계약 다음 페이지 다시 조회"); assert.match($(".admin-contract-results").textContent, /계약 #41/);
  assert.equal(fx.calls.filter(call => call.url.endsWith("beforeId=42")).length, 2);
});
test("상세 약관은 텍스트로 표시하고 계약 접수 필터와 실제 보상 상세 이동", async () => {
  await mount("#contracts/42"); assert.match($(".admin-contract-detail").textContent, /가입 당시 약관 <script>unsafe\(\)<\/script>/); assert.equal($(".admin-contract-detail script"), null);
  assert.match($(".admin-contract-claims").textContent, /접수 #101/); await press("button", "접수 #101"); assert.equal(location.hash, "#claims/101"); assert.ok($(".admin-claim-evidence"));
});
test("계약 상세에서 실제 고객으로 이동하고 고객 계약 목록에서 실제 계약으로 복귀", async () => {
  await mount("#contracts/42"); await press("button", "실제 계약 고객"); assert.equal(location.hash, "#customers/3"); assert.ok($(".admin-customer-detail"));
  await press(".admin-customer-contracts button", "계약 #42"); assert.equal(location.hash, "#contracts/42"); assert.ok($(".admin-contract-detail"));
});
test("접수 실패·빈 결과를 계약 근거와 구분하고 재조회로 복구", async () => {
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", empty(500)); await mount("#contracts/42");
  assert.match($(".admin-contract-detail").textContent, /가입 당시 약관/); assert.ok($(".admin-contract-claims [role=alert]"));
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", json(200, page([]))); await press(".admin-contract-claims button", "다시 조회"); assert.match($(".admin-contract-claims").textContent, /보상 접수가 없어요/);
});
for (const status of [401, 403]) test(`${status} 지연 접수 오류 본문보다 권한 거부를 우선해 계약 상세 전체 제거`, async () => {
  const reply = deferred(); let signal;
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42", call => { signal = call.signal; return reply.promise; });
  await mount("#contracts/42"); assert.ok($(".admin-contract-detail")); reply.resolve(stalledJson(status, signal)); await settle(); assert.ok($(".admin-access-error")); assert.equal($(".admin-contract-detail"), null);
});
test("잘못된 URL과 없는 계약을 구분하고 예시 계약으로 대체하지 않음", async () => {
  await mount("#contracts/abc"); assert.match($("#main-content").textContent, /계약 번호를 확인/); assert.equal(fx.calls.length, 1);
  fx.on("GET", "/api/insurance/admin/contracts/99", json(404, { code: "CONTRACT_NOT_FOUND" })); await go("#contracts/99"); assert.match($("#main-content").textContent, /계약을 찾을 수 없어요/); assert.equal($(".admin-contract-claims"), null);
});
test("계약 전환 후 늦은 상세 응답이 이전 계약을 되살리지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/contracts/42", reply.promise); await mount("#contracts/42");
  fx.on("GET", "/api/insurance/admin/contracts/43", json(200, { ...CONTRACT_DETAIL, contract: { ...CONTRACT, id: 43, productName: "다음 계약 상품" } }));
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3&contractId=43", json(200, page([]))); await go("#contracts/43"); reply.resolve(json(200, CONTRACT_DETAIL)); await settle();
  assert.match($(".admin-contract-detail").textContent, /다음 계약 상품/); assert.ok(!$(".admin-contract-detail").textContent.includes("계약 ID#42"));
});
test("대시보드의 예시 계약 링크는 실제 같은 번호를 열지 않고 실제 목록으로 이동", async () => {
  await mount("#dashboard"); await press(".dashboard-customer", "김하루"); await press("button", "가입 계약"); assert.equal(location.hash, "#contracts"); assert.ok($(".admin-contract-results"));
  assert.ok(fx.calls.every(call => !call.url.includes("contracts/208")));
});
test("명시적 계약 UI 미리보기는 예시 화면을 유지하고 API를 호출하지 않음", async () => {
  await mount("?preview=1#contracts/208"); assert.equal($(".preview-banner"), null); assert.match($(".contract-selected-heading").textContent, /김하루/); assert.match($(".contract-product-number").textContent, /#208/); assert.equal(fx.calls.length, 0);
});
test("빈 계약과 통신 실패를 구분하고 조회 결과를 브라우저 저장소에 기록하지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/contracts?limit=20", json(200, page([]))); await mount(); assert.match($(".admin-contract-results").textContent, /조건에 맞는 계약이 없어요/);
  fx.on("GET", "/api/insurance/admin/contracts?limit=20", empty(500)); await press("button", "목록 새로고침"); assert.ok($(".admin-query-error"));
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

for (const status of [401, 403]) test(`${status} 목록 더보기의 지연 권한 오류는 기존 계약 행을 제거`, async () => {
  fx.on("GET", "/api/insurance/admin/contracts?limit=20", json(200, page([CONTRACT], true)));
  fx.on("GET", "/api/insurance/admin/contracts?limit=20&beforeId=42", call => stalledJson(status, call.signal));
  await mount(); assert.ok($(".admin-contract-results")); await press("button", "계약 더 불러오기");
  assert.ok($(".admin-access-error")); assert.equal($(".admin-contract-results"), null);
});

test("계약 접수 더보기는 같은 계약·회원 필터와 마지막 성공 커서로 재조회", async () => {
  const url = "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42";
  fx.on("GET", url, json(200, page([CLAIM], true))); await mount("#contracts/42");
  const next = "/api/insurance/admin/claims?limit=20&beforeId=101&memberId=3&contractId=42";
  fx.on("GET", next, empty(500)); await press("button", "접수 더 불러오기"); assert.match($(".admin-contract-claims").textContent, /접수 #101/);
  fx.on("GET", next, json(200, page([{ ...CLAIM, id: 100 }]))); await press("button", "접수 다음 페이지 다시 조회");
  assert.match($(".admin-contract-claims").textContent, /접수 #100/); assert.equal(fx.calls.filter(call => call.url === next).length, 2);
});
