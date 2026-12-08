import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { empty, installFetch, installTimers, json, viteServer } from "./support.mjs";
import { payout } from "./payout-fixtures.mjs";
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminPayoutApi.ts");
const URL = "/api/insurance/admin/claims/101/payout";
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); });
afterEach(() => timers.restore());

test("지급 완료 응답은 실제 금액·요청·완료 시각만 남기고 거래참조값은 버림",async()=>{
  fx.on("GET",URL,json(200,payout("PAID")));
  const result=await api.getAdminClaimPayout(101);
  assert.deepEqual(result,{payoutId:501,claimCaseId:101,amount:88000,currency:"KRW",status:"PAID",requestedAt:"2026-12-08T10:00:00+09:00",paidAt:"2026-12-08T10:05:00+09:00"});
  assert.ok(!JSON.stringify(result).includes("wb-txn-secret-ref"));
  assert.equal(fx.calls[0].method,"GET");assert.equal(fx.calls[0].url,URL);
});
test("404는 지급 완료나 0원이 아니라 지급 건 없음(null)으로 구분",async()=>{
  fx.on("GET",URL,json(404,{code:"PAYOUT_NOT_FOUND",message:"조회할 지급 정보를 찾을 수 없습니다."}));
  assert.equal(await api.getAdminClaimPayout(101),null);
});
test("서버 조회 불가·로그인 만료·권한 부족·일반 오류를 상태 코드로 구분",async()=>{
  fx.on("GET",URL,json(503,{code:"PAYOUT_QUERY_UNAVAILABLE"}));
  await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===503&&e.code==="PAYOUT_QUERY_UNAVAILABLE"&&/지금은 지급 정보를 조회할 수 없어요/.test(e.message));
  fx.on("GET",URL,empty(401));await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===401);
  fx.on("GET",URL,empty(403));await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===403);
  fx.on("GET",URL,empty(500));await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===500);
  fx.on("GET",URL,new TypeError("network"));await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===null);
});
test("상태·완료 시각·청구 번호가 맞지 않는 응답은 지급 상태로 쓰지 않음",async()=>{
  for(const body of [payout("PAID",{paidAt:null}),payout("CONFIRMING",{paidAt:"2026-12-08T10:05:00+09:00"}),payout("DONE"),
    payout("READY",{claimCaseId:102}),payout("READY",{amount:0}),payout("READY",{amount:-1}),payout("READY",{currency:""})]){
    fx.on("GET",URL,json(200,body));
    await assert.rejects(api.getAdminClaimPayout(101),e=>e.status===null&&/지급 정보 응답/.test(e.message));
  }
});
test("잘못된 청구 번호는 요청하지 않음",async()=>{
  await assert.rejects(api.getAdminClaimPayout(0),e=>e.status===400);assert.equal(fx.calls.length,0);
});
