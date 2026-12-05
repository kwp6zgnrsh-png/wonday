import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { WORKER, byText, click, deferred, empty, flush, html, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => click(button)); await settle();
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await press(".studio-links button", "WON데이 보험");
  await press(".bottom-nav button", "상품");
}
async function openProduct(id = PRODUCT.id) {
  const card = [...container.querySelectorAll(".product-track article")].find(item => item.getAttribute("aria-label") === (id === PRODUCT.id ? PRODUCT.name : "두 번째 서버 상품"));
  assert.ok(card);
  await act(async () => click(card.querySelector("button"))); await settle();
}
beforeEach(() => {
  localStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", empty(401));
  fx.always("GET", "/api/insurance/claims", () => json(200, []));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("정식 프로젝트 상품의 연 보험료·분납·연간 지급 한도를 구분해 표시", async () => {
  const product={...PRODUCT,premiumTerms:{amount:139000,currency:"KRW",billingPeriod:"ANNUAL",installments:{count:12,regularCount:11,regularAmount:11600,finalAmount:11400,interval:"P1M"}}};
  fx.on("GET","/api/insurance/products",json(200,[product]));
  fx.on("GET",`/api/insurance/products/${PRODUCT.id}`,json(200,{...DETAIL,product,payoutRules:{currency:"KRW",annualAmountLimit:23906400}}));
  await mount();assert.equal($(".product-premium-amount").textContent,"월 11,600원");
  assert.equal($(".product-premium-amount").nextElementSibling,$(".product-track .primary"));
  await openProduct();const text=$(".insurance-product-detail").textContent;
  assert.match(text,/1~11회 각 11,600원/);assert.match(text,/12회차 11,400원/);assert.match(text,/연간 누적 보험금 최대\s*23,906,400원/);
  assert.ok(!text.includes("월 139,000원"));assert.equal(fx.calls.filter(c=>c.method==="POST").length,0);
});

test("단일 기상보험의 친근한 소개는 화면에서 관리하고 상품명과 가격은 서버 값을 표시한다", async () => {
  const product={...PRODUCT,productCode:"WONDAY-FARM-WEATHER-ANNUAL",description:"DB의 이전 설명 Step7",premiumTerms:{amount:139000,currency:"KRW",billingPeriod:"ANNUAL"}};
  fx.on("GET","/api/insurance/products",json(200,[product]));
  fx.on("GET",`/api/insurance/products/${PRODUCT.id}`,json(200,{...DETAIL,product}));
  await mount();assert.match($(".product-description").textContent,/갑작스러운 비와 강한 바람/);
  assert.ok(!$(".insurance-products").textContent.includes("Step7"));assert.match($(".product-premium-amount").textContent,/연 139,000원/);
  assert.equal($(".insurance-products .product-benefit").textContent,"1일 최대 고정 보장기준일급의 70% 지급");
  await openProduct();assert.match($(".insurance-product-detail").textContent,/하루의 소득 걱정을 덜어드려요/);
  assert.equal($(".insurance-product-detail .product-benefit").textContent,"1일 최대 고정 보장기준일급의 70% 지급");
  assert.ok($(".insurance-product-detail").textContent.includes(PRODUCT.name));assert.ok(!$(".insurance-product-detail").textContent.includes("DB의 이전 설명"));
});

test("목록 로딩·빈 상품은 고정 시연 상품으로 대체하지 않음", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/products", reply.promise); await mount();
  assert.match($(".insurance-products").textContent, /목록을 불러오는 중/);
  assert.equal($(".product-track"), null);
  reply.resolve(json(200, [])); await settle();
  assert.match($(".insurance-products").textContent, /판매 중인 보험 상품이 없어요/);
  assert.ok(!$(".insurance-products").textContent.includes("든든한 하루"));
  assert.equal(byText(container, "button", "상품 자세히 보기"), undefined);
});

test("비로그인 상태에서 서버 상품 수·이름·설명·금액을 표시하고 재시도로 복구", async () => {
  fx.on("GET", "/api/insurance/products", empty(500)); await mount();
  assert.ok($(".insurance-products [role=alert]"));
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT]));
  await press("button", "상품 목록 다시 불러오기");
  const text = $(".insurance-products").textContent;
  for (const value of [PRODUCT.name, PRODUCT.description, "5,000원", "1 / 1"]) assert.ok(text.includes(value));
  assert.ok(!text.includes("9,900")); assert.ok(!text.includes("30일")); assert.ok(!text.includes("월 5,000원"));
  assert.equal($('button[aria-label="다음 상품"]').disabled, true);
  assert.equal(fx.calls.filter(call => call.method !== "GET").length, 0);
});

test("상품 ID로 상세를 조회하고 최신 버전·약관·작업군·GMT+9 판매기간을 표시", async () => {
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT]));
  const latest = { ...DETAIL, product: { ...PRODUCT, name: "최신 서버 상품", versionNo: 3, productVersionId: 53,
    premiumTerms: { amount: 7000, currency: "KRW" }, salesStartAt: "2026-11-01T00:00:00Z" },
    termsText: "최신 약관입니다.\n<script>danger()</script>" };
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, latest));
  await mount(); await openProduct();
  const detail = $(".insurance-product-detail");
  for (const value of [latest.product.name, "7,000원", "노지 수확", "시설 정식", "09:00 (GMT+9)", "종료일 미정"]) assert.ok(detail.textContent.includes(value), value);
  await act(async () => click(detail.querySelector(".weather-terms-open")));
  const document = $(".weather-terms-document");
  for (const line of latest.termsText.split("\n")) assert.ok(document.textContent.includes(line));
  assert.equal(document.querySelector("script"), null, "약관을 HTML로 실행하지 않음");
  await act(async () => click(document.querySelector('[aria-label="보험 약관 닫기"]')));
  assert.ok(!detail.textContent.includes("threshold")); assert.ok(!detail.textContent.includes("9,900"));
  await agreeProductTerms(); await press("button", "상품 가입하기");
  assert.ok($(".insurance-server-login"), "미로그인 가입 동작은 기존 인증 흐름으로");
  assert.equal($("[role=dialog]"), null);
  assert.equal(fx.calls.filter(call => call.method !== "GET").length, 0, "조회만으로 가입·결제 요청 없음");
});

test("로그인한 근로자는 상세 조회에서 확인한 최신 상품 이름으로 가입 체험을 시작", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER));
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT]))
    .on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, { ...DETAIL, product: { ...PRODUCT, name: "변경된 상품 이름" } }));
  await mount(); await openProduct(); await agreeProductTerms(); await press("button", "상품 가입하기");
  assert.match($(".enrollment-header").textContent, /변경된 상품 이름/);
  assert.ok(container.textContent.includes("개인정보 동의"));
  assert.equal(fx.calls.filter(call => call.method !== "GET").length, 0);
});

test("상세 로딩·판매 종료 404 상태에서는 가입 버튼을 제공하지 않고 재조회", async () => {
  const reply = deferred();
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT])).on("GET", `/api/insurance/products/${PRODUCT.id}`, reply.promise);
  await mount(); await openProduct();
  assert.match($("[role=dialog]").textContent, /상세를 불러오는 중/);
  assert.equal(byText(container, "button", "상품 가입하기"), undefined);
  reply.resolve(empty(404)); await settle();
  assert.match($("[role=dialog] [role=alert]").textContent, /판매 중인 상품이 아니거나/);
  assert.equal(byText(container, "button", "상품 가입하기"), undefined);
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, DETAIL));
  await press("button", "상품 상세 다시 불러오기");
  assert.ok($(".insurance-product-detail"));
});

test("닫은 상세의 늦은 응답은 다른 상품 모달을 덮거나 다시 열지 않음", async () => {
  const second = { ...PRODUCT, id: 32, name: "두 번째 서버 상품", productVersionId: 60 };
  const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT, second]))
    .on("GET", `/api/insurance/products/${PRODUCT.id}`, reply.promise)
    .on("GET", "/api/insurance/products/32", json(200, { ...DETAIL, product: second, termsText: "두 번째 약관" }));
  await mount(); await openProduct();
  await act(async () => click($(".sheet-close"))); await settle();
  assert.equal(fx.calls.find(call => call.url.endsWith("/31")).signal.aborted, true);
  await openProduct(32); reply.resolve(json(200, DETAIL)); await settle();
  await act(async () => click($(".insurance-product-detail .weather-terms-open")));
  assert.match($(".weather-terms-document").textContent, /두 번째 약관/);
  assert.ok(!$(".weather-terms-document").textContent.includes(DETAIL.termsText));
  await act(async () => click($(".weather-terms-document [aria-label='보험 약관 닫기']")));
  await act(async () => click($(".sheet-close"))); await settle();
  assert.equal($("[role=dialog]"), null);
});

test("조회 중 다른 앱으로 이동하면 요청을 중단하고 늦은 응답이 새 입력을 건드리지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/products", reply.promise); await mount();
  await press(".studio-links button", agriworkName);
  const input = $('input[name=loginId]'); setInput(input, "작성 중인 아이디");
  reply.resolve(json(200, [PRODUCT])); await settle();
  assert.equal(fx.calls.find(call => call.url === "/api/insurance/products").signal.aborted, true);
  assert.ok($(".farm-ui")); assert.equal(input.value, "작성 중인 아이디");
  assert.equal($("[role=dialog]"), null);
});

test("상품 조회 시간 제한 후 안내·재시도를 제공하고 HTML 응답도 빈 목록으로 오인하지 않음", async () => {
  fx.on("GET", "/api/insurance/products", deferred().promise); await mount();
  await act(async () => timers.fire(15000)); await settle();
  assert.ok($(".insurance-products [role=alert]"));
  fx.on("GET", "/api/insurance/products", html(200));
  await press("button", "상품 목록 다시 불러오기");
  assert.ok($(".insurance-products [role=alert]"));
  assert.ok(!$(".insurance-products").textContent.includes("판매 중인 보험 상품이 없어요"));
  fx.on("GET", "/api/insurance/products", json(200, []));
  await press("button", "상품 목록 다시 불러오기");
  assert.match($(".insurance-products").textContent, /판매 중인 보험 상품이 없어요/);
});

test("상세를 다시 열면 재조회하여 이전 성공 정보로 판매 종료 상품의 가입을 허용하지 않음", async () => {
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT])).on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, DETAIL));
  await mount(); await openProduct(); assert.ok(byText(container, "button", "상품 가입하기"));
  await act(async () => click($(".sheet-close"))); await settle();
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, empty(404));
  await openProduct();
  assert.ok($("[role=dialog] [role=alert]"));
  assert.equal(byText(container, "button", "상품 가입하기"), undefined);
});

async function agreeProductTerms() {
  const box = $(".insurance-product-detail .weather-terms-item input");
  assert.ok(box);
  await act(async () => click(box));
  const reader = $(".weather-terms-document .weather-terms-full-scroll");
  assert.ok(reader);
  await act(async () => click($(".weather-terms-document .weather-terms-confirm")));
  assert.ok(box.checked);
}
test("미동의 항목이 있으면 상품 가입 단계로 이동하지 않고 체크를 취소하면 다시 차단한다", async () => {
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT]));
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, DETAIL));
  await mount(); await openProduct();
  await press("button", "상품 가입하기");
  assert.ok($(".insurance-product-detail"));
  assert.match($(".insurance-product-detail [role=alert]").textContent, /모든 약관/);
  await agreeProductTerms();
  await act(async () => click($(".insurance-product-detail .weather-terms-item input")));
  await press("button", "상품 가입하기");
  assert.ok($(".insurance-product-detail"));
  assert.match($(".insurance-product-detail [role=alert]").textContent, /모든 약관/);
});
