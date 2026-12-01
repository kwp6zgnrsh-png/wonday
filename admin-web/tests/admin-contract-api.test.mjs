import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { CONTRACT, CONTRACT_DETAIL } from "./contract-fixtures.mjs";
import { CLAIM, page } from "./fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminContractApi.ts");
let fx, timers;
const filters = { name: "", memberId: "", contractId: "", status: "", limit: 20 };
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => { assert.equal(timers.pending.size, 0); timers.restore(); });

test("계약 목록의 이름·회원·계약·상태·커서를 GET으로 전달", async () => {
  fx.on("GET", "/api/insurance/admin/contracts?limit=20&beforeId=43&name=%EA%B9%80+%25_&memberId=3&contractId=42&status=ACTIVE", json(200, page([CONTRACT])));
  assert.deepEqual(await api.getAdminContracts({ ...filters, name: "김 %_", memberId: "3", contractId: "42", status: "ACTIVE" }, 43), page([CONTRACT]));
  const call = fx.calls[0]; assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store"); assert.equal(call.init.body, undefined); assert.equal(call.method, "GET");
});
test("잘못된 검색 조건·ID·커서는 호출 전에 거부", async () => {
  for (const bad of [{ name: "x".repeat(101) }, { name: "x\nx" }, { memberId: "abc" }, { contractId: "0" }, { contractId: "9007199254740992" }, { status: "bad-status" }, { limit: 101 }])
    await assert.rejects(api.getAdminContracts({ ...filters, ...bad }), error => error.code === "INVALID_CONTRACT_QUERY");
  await assert.rejects(api.getAdminContracts(filters, -1)); await assert.rejects(api.getAdminContract(0)); assert.equal(fx.calls.length, 0);
});
test("계약 상세는 요청 ID·보장 기간을 검증하고 추가 식별정보를 버림", async () => {
  fx.on("GET", "/api/insurance/admin/contracts/42", json(200, { ...CONTRACT_DETAIL, identityNumber: "private", contract: { ...CONTRACT, phone: "01012345678" } }));
  assert.deepEqual(await api.getAdminContract(42), CONTRACT_DETAIL);
  for (const bad of [{ ...CONTRACT, id: 43 }, { ...CONTRACT, coverageTo: CONTRACT.coverageFrom }, { ...CONTRACT, acceptedAt: "bad-time" }]) {
    fx.on("GET", "/api/insurance/admin/contracts/42", json(200, { ...CONTRACT_DETAIL, contract: bad })); await assert.rejects(api.getAdminContract(42));
  }
});
test("계약 목록 순서·중복·페이지 커서를 검증", async () => {
  for (const value of [page([CONTRACT, CONTRACT]), { items: [CONTRACT], hasMore: true, nextBeforeId: 99 }, { items: [], hasMore: true, nextBeforeId: null }]) {
    fx.on("GET", "/api/insurance/admin/contracts?limit=20", json(200, value)); await assert.rejects(api.getAdminContracts(filters));
  }
});
test("같은 고객의 다른 계약 접수와 다른 고객 접수를 받아들이지 않음", async () => {
  const url = "/api/insurance/admin/claims?limit=20&memberId=3&contractId=42";
  fx.on("GET", url, json(200, page([CLAIM]))); assert.deepEqual(await api.getAdminContractClaims(42, 3), page([CLAIM]));
  for (const bad of [{ ...CLAIM, contractId: 43 }, { ...CLAIM, memberId: 4 }]) {
    fx.on("GET", url, json(200, page([bad]))); await assert.rejects(api.getAdminContractClaims(42, 3));
  }
});
test("401·403 지연 오류 JSON보다 HTTP 상태를 우선하고 고정 오류 문구 사용", async () => {
  for (const status of [401, 403]) {
    fx.on("GET", "/api/insurance/admin/contracts/42", call => stalledJson(status, call.signal)); await assert.rejects(api.getAdminContract(42), error => error.status === status);
  }
  fx.on("GET", "/api/insurance/admin/contracts/42", json(404, { code: "CONTRACT_NOT_FOUND", message: "private-text" }));
  await assert.rejects(api.getAdminContract(42), error => error.code === "CONTRACT_NOT_FOUND" && !error.message.includes("private-text"));
});
test("취소된 계약 요청의 지연 응답과 본문 시간 초과 처리", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  fx.on("GET", "/api/insurance/admin/contracts/42", reply.promise);
  const rejected = assert.rejects(api.getAdminContract(42, controller.signal), error => error.name === "AbortError");
  controller.abort(); reply.resolve(json(200, CONTRACT_DETAIL)); await rejected;
  fx.on("GET", "/api/insurance/admin/contracts/42", call => stalledJson(200, call.signal));
  const timedOut = assert.rejects(api.getAdminContract(42), error => error.status === null); await flush(); timers.fire(); await timedOut;
});
