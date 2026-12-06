import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { deferred, empty, flush, installFetch, installTimers, json, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";

const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule("/src/api/adminClaimApi.ts");
const filters = { status: "REVIEWING", memberId: "3", limit: 20 };
let fx, timers;
beforeEach(() => { fx = installFetch(); timers = installTimers(); }); afterEach(() => timers.restore());

test("관리자 세션 확인과 목록·상세·이력은 GET으로만 조회", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, ADMIN))
    .on("GET", "/api/insurance/admin/claims?limit=20&status=REVIEWING&memberId=3", json(200, page([CLAIM])))
    .on("GET", "/api/insurance/admin/claims/101", json(200, DETAIL))
    .on("GET", "/api/insurance/admin/claims/101/history?limit=20", json(200, page([HISTORY])));
  assert.deepEqual(await api.getAdminIdentity(), ADMIN); assert.deepEqual(await api.getAdminClaims(filters), page([CLAIM]));
  assert.deepEqual(await api.getAdminClaim(101), DETAIL); assert.deepEqual(await api.getAdminClaimHistory(101), page([HISTORY]));
  for (const call of fx.calls) {
    assert.equal(call.method, "GET"); assert.equal(call.init.credentials, "same-origin"); assert.equal(call.init.cache, "no-store");
    assert.equal(call.init.redirect, "error"); assert.deepEqual(call.init.headers, { Accept: "application/json" }); assert.equal(call.init.body, undefined);
  }
  assert.equal(timers.pending.size, 0);
});

test("관리자가 아닌 me 응답은 거부하고 추가 개인정보 필드는 제거", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, role: "WORKER" }));
  await assert.rejects(api.getAdminIdentity(), error => error.status === 403);
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...ADMIN, password: "never-keep" })); assert.deepEqual(await api.getAdminIdentity(), ADMIN);
  fx.on("GET", "/api/insurance/admin/claims/101", json(200, { ...DETAIL, secret: "never-keep", claim: { ...CLAIM, phone: "never-keep" }, work: { ...DETAIL.work, identityNumber: "never-keep" } }));
  assert.deepEqual(await api.getAdminClaim(101), DETAIL);
});

test("다음 페이지는 같은 필터와 커서를 전달하고 빈 페이지도 허용", async () => {
  fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101&status=REVIEWING&memberId=3", json(200, page([{ ...CLAIM, id: 100 }])));
  assert.equal((await api.getAdminClaims(filters, 101)).items[0].id, 100);
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20&beforeId=201", json(200, page([])));
  assert.deepEqual(await api.getAdminClaimHistory(101, 201), page([]));
});

test("중복·역순·커서 불일치·범위 밖 행은 페이지 성공으로 표시하지 않음", async () => {
  for (const value of [[], page([CLAIM, CLAIM]), page([{ ...CLAIM, id: 100 }, CLAIM]), { ...page([CLAIM], true), nextBeforeId: 999 },
    { items: [], hasMore: true, nextBeforeId: 1 }, { ...page([CLAIM]), nextBeforeId: 101 }, page(Array.from({ length: 21 }, (_, i) => ({ ...CLAIM, id: 200 - i })))]) {
    fx.on("GET", "/api/insurance/admin/claims?limit=20&status=REVIEWING&memberId=3", json(200, value)); await assert.rejects(api.getAdminClaims(filters));
  }
  fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101&status=REVIEWING&memberId=3", json(200, page([CLAIM])));
  await assert.rejects(api.getAdminClaims(filters, 101));
});

test("필터와 ID 형식 오류는 네트워크 호출 전에 고정 오류로 거부", async () => {
  for (const change of [{ memberId: "0" }, { memberId: "1e3" }, { memberId: "abc" }, { memberId: "9223372036854775808" },
    { status: "reviewing" }, { status: "A".repeat(41) }, { limit: 0 }, { limit: 101 }, { limit: 1.5 }]) {
    await assert.rejects(api.getAdminClaims({ ...filters, ...change }), error => error.code === "INVALID_CLAIM_QUERY");
  }
  for (const id of [0, -1, "101", NaN, Number.MAX_SAFE_INTEGER + 1]) {
    await assert.rejects(api.getAdminClaim(id), error => error.code === "INVALID_CLAIM_ID");
    await assert.rejects(api.getAdminClaimHistory(id), error => error.code === "INVALID_CLAIM_ID");
  }
  assert.equal(fx.calls.length, 0);
});

test("상세의 접수·계약·근무 연결 ID와 필수 시각·좌표 쌍 검증", async () => {
  for (const value of [{ ...DETAIL, claim: { ...CLAIM, id: 999 } }, { ...DETAIL, contract: { ...DETAIL.contract, id: 999 } },
    { ...DETAIL, work: { ...DETAIL.work, assignmentId: 999 } }, { ...DETAIL, work: { ...DETAIL.work, agreedLatitude: null } },
    { ...DETAIL, work: { ...DETAIL.work, agreedWorkDate: "2026-02-30" } }, { ...DETAIL, work: { ...DETAIL.work, agreedStartAt: "bad" } },
    { ...DETAIL, weatherStation: { ...DETAIL.weatherStation, claimCaseId: 999 } }, { ...DETAIL, weatherStation: undefined }]) {
    fx.on("GET", "/api/insurance/admin/claims/101", json(200, value)); await assert.rejects(api.getAdminClaim(101));
  }
});

test("과거 좌표·작업군·기상 사유·관측소 null을 보존하고 미지원 상태도 숨기지 않음", async () => {
  const legacy = { ...DETAIL, claim: { ...CLAIM, status: "FUTURE_STATUS" },
    work: { ...DETAIL.work, agreedLatitude: null, agreedLongitude: null, agreedWorkGroupId: null },
    intakeSource: { ...DETAIL.intakeSource, weatherReasonCode: null }, weatherStation: null };
  fx.on("GET", "/api/insurance/admin/claims/101", json(200, legacy)); assert.deepEqual(await api.getAdminClaim(101), legacy);
});

test("401·403 및 업무 오류의 고정 코드를 유지하고 오류 원문은 노출하지 않음", async () => {
  for (const [status, code] of [[401, null], [403, null], [400, "INVALID_CLAIM_ID"], [404, "CLAIM_NOT_FOUND"], [500, "CLAIM_DATA_INVALID"]]) {
    fx.on("GET", "/api/insurance/admin/claims/101", json(status, { code, message: "private-original-payload" }));
    await assert.rejects(api.getAdminClaim(101), error => { assert.equal(error.status, status); assert.equal(error.code, code); assert.ok(!error.message.includes("private-")); return true; });
  }
});

test("HTML·깨진 JSON·잘못된 성공 상태는 빈 페이지로 바꾸지 않음", async () => {
  for (const response of [new Error("offline"), empty(204), new Response("<html>"), new Response("{bad", { headers: { "Content-Type": "application/json" } })]) {
    fx.on("GET", "/api/insurance/admin/claims/101", response); await assert.rejects(api.getAdminClaim(101));
  }
});

test("15초 제한은 응답 대기와 본문 읽기까지 적용", async () => {
  for (const response of [deferred().promise, call => ({ status: 200, headers: new Headers({ "Content-Type": "application/json" }),
    json: () => new Promise((_, reject) => call.signal.addEventListener("abort", () => reject(new DOMException("Aborted", "AbortError")))) })]) {
    fx.on("GET", "/api/insurance/admin/claims/101", response); const rejected = assert.rejects(api.getAdminClaim(101));
    await flush(); timers.fire(); await rejected; assert.equal(timers.pending.size, 0);
  }
});

test("이동으로 취소한 요청의 늦은 성공도 반환하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
  fx.on("GET", "/api/insurance/admin/claims/101", reply.promise); const rejected = assert.rejects(api.getAdminClaim(101, controller.signal));
  controller.abort(); reply.resolve(json(200, DETAIL)); await rejected; assert.equal(fx.calls[0].signal.aborted, true);
});

test("401·403은 끝나지 않는 오류 JSON을 읽지 않고 HTTP 상태를 즉시 유지", async () => {
  for (const status of [401, 403]) {
    let bodyReads = 0;
    fx.on("GET", "/api/insurance/admin/claims/101", call => stalledJson(status, call.signal, () => { bodyReads++; }));
    const rejected = assert.rejects(api.getAdminClaim(101), error => error.status === status);
    await flush(); timers.fire(); await rejected;
    assert.equal(bodyReads, 0); assert.equal(timers.pending.size, 0);
  }
});

test("화면 이동으로 취소한 뒤 늦게 도착한 401·403도 접근 오류로 되살리지 않음", async () => {
  for (const status of [401, 403]) {
    const reply = deferred(); reply.promise.ignoreAbort = true; const controller = new AbortController();
    fx.on("GET", "/api/insurance/admin/claims/101", reply.promise);
    const rejected = assert.rejects(api.getAdminClaim(101, controller.signal), error => error.name === "AbortError");
    await flush(); controller.abort(); reply.resolve(json(status, {})); await rejected;
    assert.equal(timers.pending.size, 0);
  }
});

test("신규 작업군 방식의 null 작업코드를 허용하고 둘 다 없는 입력은 거절", async () => {
  for (const group of ["OPEN_FIELD_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"]) {
    const detail={...DETAIL,work:{...DETAIL.work,agreedWorkTypeCode:null,agreedWorkGroupId:group}};
    fx.on("GET","/api/insurance/admin/claims/101",json(200,detail));
    assert.deepEqual(await api.getAdminClaim(101),detail);
  }
  for(const code of [null, "", undefined]) {
    fx.on("GET","/api/insurance/admin/claims/101",json(200,{...DETAIL,work:{...DETAIL.work,agreedWorkTypeCode:code,agreedWorkGroupId:null}}));
    await assert.rejects(api.getAdminClaim(101));
  }
});
