// 작업군 단일 선택(작업형태 nullable) 조회·표시 호환 단위 테스트(검증자 작성, 2026-12-01).
// 대상: 고용주·근로자 공고 조회 파서와 카드 표시, 내 지원 조건 표, 보험 청구 상세 파서·표시.
// React/jsdom + 모의 fetch만 사용한다. 실제 농업·보험 서버, DB, 실제 브라우저는 검증하지 않는다.
// Vite는 viteServer()(envDir:false, 셸 VITE_* 제거)로 실제 .env·.env.local 값을 읽지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { MINE_URL, empPosting, mineBody } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail as workerDetail, page as workerPage, posting as workerPosting } from "./farm-job-support.mjs";
import { conditions } from "./farm-app-history-support.mjs";
import { CLAIM_DETAIL } from "./insurance-claim-fixtures.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { getEmployerPostings } = await vite.ssrLoadModule("/src/domains/farm/api/farmEmployerJobApi.ts");
const { employerPostingCard } = await vite.ssrLoadModule("/src/domains/farm/model/farmEmployerJobPresentation.ts");
const { getFarmPostings, getFarmPosting } = await vite.ssrLoadModule("/src/domains/farm/api/farmJobApi.ts");
const { postingCard, detailCard } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const { ConditionPanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicationHistory.tsx");
const claimApi = await vite.ssrLoadModule("/src/domains/insurance/api/insuranceClaimApi.ts");
const { default: InsuranceClaimDetail } = await vite.ssrLoadModule("/src/domains/insurance/components/InsuranceClaimDetail.tsx");

const NEW = { workTypeCode: null, workTypeName: null };
let fx, root, container;
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function show(element) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(element); }); await settle();
  return container.textContent;
}
async function unmount() { if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); } }
beforeEach(() => { fx = installFetch(); });
afterEach(async () => {
  await unmount();
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
});
const postingsOf = result => result.postings ?? result.jobPostings;

describe("고용주 내 공고 조회·카드", () => {
  const mine = postings => { fx.always("GET", ME_URL, () => json(200, EMPLOYER)); fx.on("GET", MINE_URL, json(200, mineBody(postings))); };
  test("새 공고의 workTypeCode·workTypeName null을 거절하지 않고, 기존 코드 공고와 함께 그대로 보존", async () => {
    mine([empPosting(1, NEW), empPosting(2)]);
    const [fresh, legacy] = postingsOf(await getEmployerPostings(EMPLOYER.id));
    assert.equal(fresh.workTypeCode, null); assert.equal(fresh.workTypeName, null);
    assert.equal(fx.calls.find(c => c.url === MINE_URL).init.headers["X-Farm-Posting-Contract"], "2", "새 웹은 실제 null을 받는 조회 계약을 명시");
    assert.equal(legacy.workTypeCode, "0003"); assert.equal(legacy.workTypeName, "가상 작업");
  });
  test("작업형태가 숫자·누락이면 전체 응답을 거절(null 허용이 형식 검증을 풀지 않음)", async () => {
    for (const bad of [{ workTypeCode: 3 }, { workTypeCode: undefined }]) {
      fx = installFetch(); mine([empPosting(1, bad)]);
      await assert.rejects(getEmployerPostings(EMPLOYER.id), undefined, JSON.stringify(bad));
    }
  });
  test("카드: 작업형태가 없으면 작업군 이름, 기존 공고는 기존 작업형태 이름 유지", () => {
    assert.equal(employerPostingCard(empPosting(1, NEW), "e").type, "노지 수확");
    assert.equal(employerPostingCard(empPosting(1, { ...NEW, workGroupId: "FACILITY_PESTICIDE_SPRAYING" }), "e").type, "시설 농약 살포");
    assert.equal(employerPostingCard(empPosting(2), "e").type, "가상 작업");
    assert.equal(employerPostingCard(empPosting(3, { workTypeName: null }), "e").type, "0003", "이름 없는 기존 코드는 코드 유지");
  });
});

describe("근로자 공고 목록·상세 조회·카드", () => {
  test("목록·상세의 workTypeCode null 허용, 카드는 작업군 이름, 기존 값은 유지", async () => {
    fx.always("GET", ME_URL, () => json(200, WORKER));
    fx.on("GET", LIST_URL(), json(200, workerPage([workerPosting(1, NEW), workerPosting(2)])));
    const list = await getFarmPostings(WORKER.id);
    const items = list.jobPostings ?? list.postings ?? list.items;
    assert.equal(items[0].workTypeCode, null); assert.equal(items[1].workTypeCode, "0003");
    assert.equal(postingCard(items[0]).type, "노지 수확");
    assert.equal(postingCard(items[1]).type, "가상 작업");
    fx.on("GET", DETAIL_URL(7), json(200, workerDetail(7, NEW)));
    const one = await getFarmPosting(WORKER.id, 7);
    for (const url of [LIST_URL(), DETAIL_URL(7)]) {
      assert.equal(fx.calls.find(c => c.url === url).init.headers["X-Farm-Posting-Contract"], "2", "목록·상세 모두 새 조회 계약 사용");
    }
    assert.equal(one.workTypeCode, null);
    assert.equal(detailCard(one).type, "노지 수확");
  });
  test("작업형태가 숫자면 목록 거절", async () => {
    fx.always("GET", ME_URL, () => json(200, WORKER));
    fx.on("GET", LIST_URL(), json(200, workerPage([workerPosting(1, { workTypeCode: 58 })])));
    await assert.rejects(getFarmPostings(WORKER.id));
  });
});

describe("내 지원 조건 표(ConditionPanel)", () => {
  const rows = () => [...container.querySelectorAll("dt")].map(dt => dt.textContent);
  const value = label => [...container.querySelectorAll("dt")].find(dt => dt.textContent.startsWith(label))?.nextElementSibling?.textContent;
  test("작업군이 있는 새 조건의 작업형태 null은 '작업 유형' 행을 숨기고 '확인 불가'로 표시하지 않음", async () => {
    // 공용 conditions()의 좌표 기본값은 null(위도·경도 '확인 불가')이므로 이 테스트에서는 좌표를 채워 작업형태 행만 본다.
    const text = await show(h(ConditionPanel, { title: "최신 조건", values: conditions({ ...NEW, latitude: 37.1, longitude: 127.1 }) }));
    assert.ok(!rows().some(r => r.startsWith("작업 유형")), rows().join(","));
    assert.ok(!text.includes("확인 불가"), text);
    assert.equal(value("작업군"), "노지 수확");
  });
  test("작업군·작업형태가 모두 없는 과거 불완전 기록은 '작업 유형 확인 불가'를 그대로 표시", async () => {
    await show(h(ConditionPanel, { title: "지원 당시 조건", values: conditions({ ...NEW, workGroupId: null }) }));
    assert.equal(value("작업 유형"), "확인 불가");
    assert.equal(value("작업군"), "확인 불가");
  });
  test("서버가 작업형태를 확인 불가로 표시한 기록은 작업군이 있어도 숨기지 않음", async () => {
    await show(h(ConditionPanel, { title: "지원 당시 조건", values: conditions({ ...NEW, unavailableFields: ["workTypeCode"] }) }));
    assert.equal(value("작업 유형"), "기록 확인 불가");
  });
  test("기존 작업형태가 있는 기록은 기존 이름을 유지", async () => {
    await show(h(ConditionPanel, { title: "약정", values: conditions() }));
    assert.equal(value("작업 유형"), "수확");
  });
});

describe("보험 청구 상세", () => {
  const detailWith = work => ({ ...CLAIM_DETAIL, work: { ...CLAIM_DETAIL.work, ...work } });
  test("작업형태 null + 작업군은 허용하고 값을 바꾸지 않음, 기존 코드도 그대로", async () => {
    fx.on("GET", "/api/insurance/claims/501", json(200, detailWith({ agreedWorkTypeCode: null })));
    const fresh = await claimApi.getInsuranceClaim(501);
    assert.equal(fresh.work.agreedWorkTypeCode, null); assert.equal(fresh.work.agreedWorkGroupId, "OPEN_FIELD_HARVEST");
    fx.on("GET", "/api/insurance/claims/501", json(200, CLAIM_DETAIL));
    assert.equal((await claimApi.getInsuranceClaim(501)).work.agreedWorkTypeCode, "HARVEST");
  });
  test("작업형태·작업군 모두 없음, 빈 문자열·공백 코드, 숫자 코드, 필드 누락은 거절", async () => {
    for (const work of [{ agreedWorkTypeCode: null, agreedWorkGroupId: null }, { agreedWorkTypeCode: null, agreedWorkGroupId: "" },
      { agreedWorkTypeCode: "" }, { agreedWorkTypeCode: "   " }, { agreedWorkTypeCode: 3 }, { agreedWorkTypeCode: undefined }]) {
      fx = installFetch(); fx.on("GET", "/api/insurance/claims/501", json(200, detailWith(work)));
      await assert.rejects(claimApi.getInsuranceClaim(501), undefined, JSON.stringify(work));
    }
  });
  test("표시: 새 약정은 작업 코드 행 없이 작업군 표시, 기존 약정은 '기존 작업 코드'로 원문 표시", async () => {
    const props = { claimId: 501, onSessionCheck: () => {}, onRefreshList: () => {} };
    fx.on("GET", "/api/insurance/claims/501", json(200, detailWith({ agreedWorkTypeCode: null })));
    let text = await show(h(InsuranceClaimDetail, props));
    assert.ok(text.includes("작업군"), text);
    assert.ok(!text.includes("작업 코드") && !text.includes("null"), text);
    await unmount();
    fx.on("GET", "/api/insurance/claims/501", json(200, CLAIM_DETAIL));
    text = await show(h(InsuranceClaimDetail, props));
    assert.ok(text.includes("기존 작업 코드HARVEST"), text);
  });
});
