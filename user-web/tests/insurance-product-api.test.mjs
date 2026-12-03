import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, html, installFetch, installTimers, json, stalledBody, viteServer } from "./farm-login-support.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";

const vite = await viteServer();
after(() => vite.close());
const api = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceProductApi.ts");
const presentation = await vite.ssrLoadModule("/src/domains/insurance/model/insuranceProductPresentation.ts");
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => timers.restore());

test("공개 상품 목록·상세는 보험 프록시 GET을 사용하고 가입·CSRF 요청을 보내지 않음", async () => {
  fx.on("GET", "/api/insurance/products", json(200, [PRODUCT]))
    .on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, DETAIL));
  assert.deepEqual(await api.getInsuranceProducts(), [PRODUCT]);
  assert.deepEqual(await api.getInsuranceProduct(PRODUCT.id), DETAIL);
  for (const { init } of fx.calls) {
    assert.equal(init.method, "GET"); assert.equal(init.credentials, "same-origin");
    assert.equal(init.cache, "no-store"); assert.equal(init.redirect, "error");
    assert.deepEqual(init.headers, { Accept: "application/json" });
    assert.equal(init.body, undefined);
  }
  assert.equal(fx.calls.length, 2);
  assert.equal(timers.timers.size, 0);
});

test("빈 목록은 정상이며 미정 규칙 JSON은 원형을 유지하고 추가 응답 필드는 제거", async () => {
  fx.on("GET", "/api/insurance/products", json(200, []));
  assert.deepEqual(await api.getInsuranceProducts(), []);
  const detail = { ...DETAIL, product: { ...PRODUCT, description: null, premiumTerms: ["정책 협의 중"] },
    eligibleWorkGroups: { version: "later" }, payoutRules: null };
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, { ...detail, internal: "secret", product: { ...detail.product, internal: "secret" } }));
  assert.deepEqual(await api.getInsuranceProduct(PRODUCT.id), detail);
});

test("상품 목록의 형식 오류·중복 ID·잘못된 식별자·시간대를 성공으로 표시하지 않음", async () => {
  const changes = [null, {}, { items: [PRODUCT] }, [null], [{ ...PRODUCT, id: 0 }], [{ ...PRODUCT, id: Number.MAX_SAFE_INTEGER + 1 }],
    [{ ...PRODUCT, name: " " }], [{ ...PRODUCT, productVersionId: -1 }], [{ ...PRODUCT, versionNo: 0 }],
    [{ ...PRODUCT, salesStartAt: "2026-11-01T09:00:00" }], [{ ...PRODUCT, salesEndAt: "invalid" }],
    [{ ...PRODUCT, premiumTerms: undefined }], [{ ...PRODUCT, coveragePeriod: undefined }],
    [{ ...PRODUCT, coveragePeriod: "P3M" }], [{ ...PRODUCT, coveragePeriod: "p1y" }], [PRODUCT, PRODUCT]];
  for (const value of changes) {
    fx.on("GET", "/api/insurance/products", json(200, value));
    await assert.rejects(api.getInsuranceProducts(), api.InsuranceProductError);
  }
});

test("상세는 요청한 ID와 일치해야 하며 약관·규칙 필드가 누락되면 실패", async () => {
  for (const value of [null, PRODUCT, { ...DETAIL, product: { ...PRODUCT, id: 32 } }, { ...DETAIL, termsText: null },
    { ...DETAIL, payoutRules: undefined }, { ...DETAIL, product: { ...PRODUCT, salesStartAt: null } },
    { ...DETAIL, windowRule: { coveragePeriod: "P3M" } }, { ...DETAIL, windowRule: {} }]) {
    fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, value));
    await assert.rejects(api.getInsuranceProduct(PRODUCT.id), api.InsuranceProductError);
  }
  const count = fx.calls.length;
  for (const id of [0, -1, 1.5, NaN, "31", Number.MAX_SAFE_INTEGER + 1]) await assert.rejects(api.getInsuranceProduct(id));
  assert.equal(fx.calls.length, count, "잘못된 ID로 요청하지 않음");
});

test("판매 종료 404·권한 응답·서버 오류·HTML·깨진 JSON·통신 장애를 구분해 실패", async () => {
  for (const response of [empty(404), empty(401), empty(403), empty(500), empty(204), html(200),
    new Response("{", { status: 200, headers: { "Content-Type": "application/json" } }), new Error("offline")]) {
    fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, response);
    await assert.rejects(api.getInsuranceProduct(PRODUCT.id), error => {
      assert.ok(error instanceof api.InsuranceProductError);
      if (response.status === 404) { assert.equal(error.status, 404); assert.match(error.message, /판매 중인 상품이 아니거나/); }
      return true;
    });
  }
});

test("15초 시간 제한은 응답과 본문 읽기에 적용하고 완료 후 타이머를 정리", async () => {
  for (const response of [deferred().promise, call => stalledBody(call.signal)]) {
    fx.on("GET", "/api/insurance/products", response);
    const pending = api.getInsuranceProducts(); const rejected = assert.rejects(pending, api.InsuranceProductError);
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(timers.delays(), [15000]); timers.fire(15000); await rejected;
    assert.equal(timers.timers.size, 0);
  }
});

test("화면 종료 시 외부 중단을 전달하며 중단을 무시한 응답도 성공으로 반환하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true;
  const controller = new AbortController();
  fx.on("GET", "/api/insurance/products", reply.promise);
  const pending = api.getInsuranceProducts(controller.signal); const rejected = assert.rejects(pending);
  controller.abort(); reply.resolve(json(200, [PRODUCT])); await rejected;
  assert.equal(fx.calls[0].signal.aborted, true);
  assert.equal(timers.timers.size, 0);
});

test("연간 보험료와 12회 분납을 구분하고 합계가 맞지 않는 분납표는 표시하지 않음", () => {
  const premium={amount:139000,currency:"KRW",billingPeriod:"ANNUAL",installments:{count:12,regularCount:11,regularAmount:11600,finalAmount:11400,interval:"P1M"}};
  assert.equal(presentation.productPremiumLabel(premium),"연 139,000원");
  assert.equal(presentation.productInstallments(premium),"12회 분납 · 1~11회 각 11,600원 · 12회차 11,400원");
  assert.equal(presentation.productInstallments({...premium,amount:240000}),null);
  assert.equal(presentation.productInstallments({...premium,installments:{...premium.installments,finalAmount:11600}}),null);
  assert.equal(presentation.productAnnualLimit({annualAmountLimit:23906400,currency:"KRW"}),"연간 누적 보험금 최대 23,906,400원");
  assert.equal(presentation.productAnnualLimit({annualAmountLimit:null,currency:"KRW"}),null);
});

test("보험료에 주기·보장 일수를 덧붙이지 않고 미정 JSON은 약관 확인으로 안내", () => {
  assert.equal(presentation.productPremium({ status: "PENDING_PRICING", currency: "KRW", coveragePeriod: "P1Y" }), "산정 중");
  assert.equal(presentation.productPremium({ status: "PENDING_PRICING", currency: "KRW", amount: 0 }), "산정 중");
  assert.equal(presentation.productPremium(PRODUCT.premiumTerms), "5,000원");
  assert.equal(presentation.productPremium({ amount: 0, currency: "KRW" }), "0원");
  for (const value of [null, {}, [], "미정", { amount: -1, currency: "KRW" }, { amount: 5000 },
    { amount: 5000, currency: "USD" }, { amount: "5000", currency: "KRW" }]) {
    assert.equal(presentation.productPremium(value), "상품 약관에서 확인");
  }
  assert.equal(presentation.productWorkGroups(DETAIL.eligibleWorkGroups), "노지 수확 · 시설 정식");
  assert.equal(presentation.productWorkGroups(["HARVEST"]), "상품 약관에서 확인");
  assert.match(presentation.productSaleTime("2026-11-01T00:00:00Z"), /09:00.*GMT\+9/);
  assert.equal(presentation.productPremiumLabel({ amount: 5000, currency: "KRW" }), "5,000원");
  assert.equal(presentation.productPremiumLabel({ amount: 5000, currency: "KRW", paymentPeriod: "P1M" }), "월 5,000원");
  assert.equal(presentation.productPremiumLabel({ status: "PENDING_PRICING", paymentPeriod: "P1M" }), "산정 중");
  assert.equal(presentation.productPremiumLabel({ paymentPeriod: "P1M" }), "상품 약관에서 확인");
});
