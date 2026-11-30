import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { CUSTOMER, CUSTOMER_DETAIL, CUSTOMER_CONTRACT } from "./customer-fixtures.mjs";
import { CLAIM, page } from "./fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminCustomerApi.ts");
let fx, timers;
const filters = { name: "", memberId: "", limit: 20 };
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });

test("고객 이름·회원 ID·커서를 인코딩하고 GET 세션 쿠키로만 조회", async () => {
  fx.on("GET", "/api/insurance/admin/customers?limit=20&beforeId=4&name=%EA%B9%80+%25_&memberId=3", json(200, page([CUSTOMER])));
  assert.deepEqual(await api.getAdminCustomers({ ...filters, name: "김 %_", memberId: "3" }, 4), page([CUSTOMER]));
  const call = fx.calls[0]; assert.equal(call.method, "GET"); assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.body, undefined);
});
test("입력 형식·범위 오류는 요청 전에 거부", async () => {
  for (const bad of [{ name: "a".repeat(101) }, { name: "x\nx" }, { memberId: "abc" }, { memberId: "0" }, { memberId: "9007199254740992" }, { limit: 0 }, { limit: 101 }])
    await assert.rejects(api.getAdminCustomers({ ...filters, ...bad }), error => error.code === "INVALID_CUSTOMER_QUERY");
  await assert.rejects(api.getAdminCustomer(-1)); await assert.rejects(api.getAdminCustomerContracts(3, 0)); assert.equal(fx.calls.length, 0);
});
test("응답의 추가 식별정보를 버리고 마스킹된 전화번호만 허용", async () => {
  fx.on("GET", "/api/insurance/admin/customers/3", json(200, { ...CUSTOMER_DETAIL, identityNumber: "private", customer: { ...CUSTOMER, phone: "01012345678", identityNumber: "private" } }));
  assert.deepEqual(await api.getAdminCustomer(3), CUSTOMER_DETAIL);
  fx.on("GET", "/api/insurance/admin/customers?limit=20", json(200, page([{ ...CUSTOMER, phoneMasked: "01012345678" }])));
  await assert.rejects(api.getAdminCustomers(filters));
});
test("다른 고객의 프로필·계약·접수나 잘못된 연결 상태를 화면 데이터로 받아들이지 않음", async () => {
  for (const value of [{ ...CUSTOMER_DETAIL, customer: { ...CUSTOMER, id: 4 } }, { ...CUSTOMER_DETAIL, platformLink: { ...CUSTOMER_DETAIL.platformLink, linked: false } }]) {
    fx.on("GET", "/api/insurance/admin/customers/3", json(200, value)); await assert.rejects(api.getAdminCustomer(3));
  }
  fx.on("GET", "/api/insurance/admin/customers/3/contracts?limit=20", json(200, page([{ ...CUSTOMER_CONTRACT, memberId: 4 }])));
  await assert.rejects(api.getAdminCustomerContracts(3));
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=3", json(200, page([{ ...CLAIM, memberId: 4 }])));
  await assert.rejects(api.getAdminCustomerClaims(3));
});
test("고객·계약 페이지의 역순·커서·기간을 검증", async () => {
  for (const value of [{ items: [CUSTOMER, CUSTOMER], hasMore: false, nextBeforeId: null }, { items: [CUSTOMER], hasMore: true, nextBeforeId: 999 }]) {
    fx.on("GET", "/api/insurance/admin/customers?limit=20", json(200, value)); await assert.rejects(api.getAdminCustomers(filters));
  }
  fx.on("GET", "/api/insurance/admin/customers/3/contracts?limit=20", json(200, page([{ ...CUSTOMER_CONTRACT, coverageTo: CUSTOMER_CONTRACT.coverageFrom }])));
  await assert.rejects(api.getAdminCustomerContracts(3));
});
test("미연결·이전 회원의 국적·연락처 미확보를 명시적으로 유지", async () => {
  const detail = { customer: { ...CUSTOMER, nationalityType: null, phoneMasked: null }, platformLink: { linked: false, consentRequired: true, consentVersion: null, consentedAt: null } };
  fx.on("GET", "/api/insurance/admin/customers/3", json(200, detail)); assert.deepEqual(await api.getAdminCustomer(3), detail);
});
test("401·403은 지연 JSON보다 우선하고 404·400은 고정 메시지로 처리", async () => {
  for (const status of [401, 403]) {
    fx.on("GET", "/api/insurance/admin/customers/3", call => stalledJson(status, call.signal));
    await assert.rejects(api.getAdminCustomer(3), error => error.status === status);
  }
  for (const [status, code] of [[404, "CUSTOMER_NOT_FOUND"], [400, "INVALID_CUSTOMER_QUERY"]]) {
    fx.on("GET", "/api/insurance/admin/customers/3", json(status, { code, message: "private-server-text" }));
    await assert.rejects(api.getAdminCustomer(3), error => error.code === code && !error.message.includes("private-server-text"));
  }
});
test("화면 이동 취소 후 늦은 고객 응답과 본문 시간 초과를 처리", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  fx.on("GET", "/api/insurance/admin/customers/3", reply.promise);
  const rejected = assert.rejects(api.getAdminCustomer(3, controller.signal), error => error.name === "AbortError");
  controller.abort(); reply.resolve(json(200, CUSTOMER_DETAIL)); await rejected;
  fx.on("GET", "/api/insurance/admin/customers/3", call => stalledJson(200, call.signal));
  const timedOut = assert.rejects(api.getAdminCustomer(3), error => error.status === null); await flush(); timers.fire(); await timedOut;
});
