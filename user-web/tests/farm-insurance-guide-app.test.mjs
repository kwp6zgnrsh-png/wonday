// App.tsx 전체를 jsdom에서 렌더링해 실제 APP-02 접수 성공 뒤의 보험 가입 상태 조회·안내 연결을 확인한다.
// 모든 fetch는 모의 함수이며 실제 농업·보험 서버로 나가지 않는다(모의하지 않은 경로는 599로 응답하고 기록만 한다).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail, page, posting } from "./farm-job-support.mjs";
import { APPLY_URL, CSRF_URL, headerOf, installApplyTimers, postCalls, receiptFor } from "./farm-apply-support.mjs";
import { ERROR_NOTICE, INS_TIMEOUT, INS_URL, LINK_NOTICE, PENDING_NOTICE } from "./farm-insurance-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const WORKS_KEY = "onday-works-v2";
let fx, clock, root, container, member;
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = selector => container.querySelector(selector);
const nav = text => press(byText(container, ".bottom-nav button", text));
const insCalls = () => fx.calls.filter(c => c.url === INS_URL);
const banner = () => $(".farm-application-complete");
const receipt = () => $(".farm-application-receipt");
const guideNotice = () => [...container.querySelectorAll("p.fine[role=status]")]
  .filter(p => !p.closest(".farm-application-complete"))
  .map(p => p.textContent).join(" ");
const order = () => fx.calls.map(c => c.method + " " + c.url);

beforeEach(() => {
  localStorage.clear(); fx = installFetch(); clock = installApplyTimers([20000, INS_TIMEOUT, 15000]); member = WORKER;
  fx.always("GET", ME_URL, () => json(200, member))
    .always("GET", LIST_URL(), () => json(200, page([posting(1)])))
    .always("GET", DETAIL_URL(1), () => json(200, detail(1)))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/favorites/status?postingIds=1", () => json(200, {
      items: [{ jobPostingId: 1, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null }],
    }))
    // 근로자 MY의 급여 계좌와 APP-04 조회를 모두 모의해 보험 안내 검사를 분리한다.
    .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }))
    .always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/applications?status=ALL&limit=20", () => json(200, { items: [], nextCursor: null, hasMore: false }));
});
afterEach(async () => { if (root) await unmount(); clock.restore(); });

// 농업 앱 → 근로자 홈 공고 → 상세 → 첫 날짜 선택까지
async function openDetailAndSelect() {
  await mount();
  await press(byText(container, ".studio-links button", agriworkName));
  await press($(".farm-home-job-row"));
  await press($(".farm-server-date"));
}
const submit = () => press($(".farm-server-apply button"));

describe("시작 조건", () => {
  test("공고 조회·상세·날짜 선택만으로는 보험 상태를 조회하지 않음", async () => {
    await openDetailAndSelect();
    assert.deepEqual(insCalls(), []);
    assert.equal(banner(), null);
    assert.equal(guideNotice(), "");
  });

  test("실제 지원 201 검증 뒤에만 조회 시작, 응답 전 광고 창을 먼저 띄우지 않음 → NOT_INSURED면 기존 안내 창", async () => {
    const reply = deferred();
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, reply.promise);
    await openDetailAndSelect();
    await submit();
    const calls = order();
    assert.ok(calls.indexOf("GET " + INS_URL) > calls.indexOf("POST " + APPLY_URL(1)), "POST 성공 뒤 조회");
    assert.equal(insCalls().length, 1);
    assert.match(receipt().textContent, /지원 접수 완료/);
    assert.equal(banner(), null, "조회 완료 전 광고 창 없음");
    assert.match(guideNotice(), PENDING_NOTICE);
    const before = receipt().textContent;
    reply.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.ok(banner(), "미가입이면 기존 FarmApplicationBanner 표시");
    assert.ok(byText(banner(), "button", "WONDAY 보험 알아보기"));
    assert.ok(byText(banner(), "button", "내 지원 내역 확인"));
    assert.equal(receipt().textContent, before, "지원 번호·회차·접수 시각 유지");
    assert.equal(guideNotice(), "");
    assert.equal(postCalls(fx).length, 1);
  });

  for (const [label, reply] of [["400 입력 거절", json(400, { code: "INVALID_REQUEST" })], ["409 조건 변경", json(409, { code: "SCHEDULE_TERMS_CHANGED" })],
    ["통신 실패(미확정)", new TypeError("Failed to fetch")], ["503(미확정)", json(503, {})]]) {
    test("지원 " + label + " → 보험 안내 시작 안 함", async () => {
      fx.on("POST", APPLY_URL(1), reply);
      await openDetailAndSelect();
      await submit();
      assert.equal(receipt(), null);
      assert.deepEqual(insCalls(), []);
      assert.equal(banner(), null);
      assert.equal(guideNotice(), "");
    });
  }

  test("미확정 뒤 같은 요청 재확인 200 → 그때 조회 시작", async () => {
    fx.on("POST", APPLY_URL(1), new TypeError("Failed to fetch")).on("POST", APPLY_URL(1), receiptFor(1, 200))
      .on("GET", INS_URL, json(200, { status: "INSURED" }));
    await openDetailAndSelect();
    await submit();
    assert.deepEqual(insCalls(), []);
    await press(byText(container, "button", "같은 요청으로 접수 확인"));
    assert.match(receipt().textContent, /기존 접수 결과 확인/);
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
    assert.equal(insCalls().length, 1);
    assert.equal(banner(), null);
  });
});

describe("상태별 결과 (접수 성공 유지)", () => {
  test("INSURED → 접수 결과 유지, 광고 창·별도 문구 생략", async () => {
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, json(200, { status: "INSURED" }));
    await openDetailAndSelect(); await submit();
    assert.match(receipt().textContent, /지원 접수 완료.*지원 번호 9001 · 1회차.*접수 시각/s);
    assert.equal(banner(), null);
    assert.equal($(".modal-shade"), null);
    assert.equal(guideNotice(), "");
  });

  test("LINK_REQUIRED → 접수 결과 유지, 보험 배너 안에서 계정 연결 확인 안내, 닫은 뒤 재표시 없음", async () => {
    const reply = deferred();
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, reply.promise);
    await openDetailAndSelect(); await submit();
    const before = receipt().textContent;
    assert.equal(banner(), null, "조회 대기 중 미연결·미가입으로 단정하지 않음");
    reply.resolve(json(200, { status: "LINK_REQUIRED" })); await settle();
    assert.match(receipt().textContent, /지원 접수 완료/);
    assert.ok(banner(), "보험 계정이 연결되지 않은 사용자에게도 배너 제공");
    assert.match(banner().querySelector('[role="status"]').textContent, LINK_NOTICE);
    assert.ok(byText(banner(), "button", "WONDAY 보험 알아보기"));
    assert.ok(byText(banner(), "button", "내 지원 내역 확인"));
    assert.equal(receipt().textContent, before);
    assert.equal(guideNotice(), "", "배너와 배경에 안내 문구를 중복 표시하지 않음");
    assert.equal(postCalls(fx).length, 1);
    await press($("[aria-label='지원 완료 창 닫기']"));
    await settle(20);
    assert.equal(banner(), null);
    assert.equal(guideNotice(), "");
    assert.equal(receipt().textContent, before);
    assert.equal(insCalls().length, 1);
  });

  for (const [label, reply] of [["503", json(503, { code: "INSURANCE_STATUS_UNAVAILABLE" })], ["통신 실패", new TypeError("Failed to fetch")]]) {
    test("조회 실패(" + label + ") → 접수 성공 유지, 조회 불가 문구, 지원 POST 재전송 없음", async () => {
      fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, reply);
      await openDetailAndSelect(); await submit();
      const before = receipt().textContent;
      await settle(30);
      assert.match(guideNotice(), ERROR_NOTICE);
      assert.equal(banner(), null);
      assert.equal(receipt().textContent, before);
      assert.match(before, /지원 접수 완료/);
      assert.equal(postCalls(fx).length, 1, "보험 조회 실패로 지원 POST를 다시 보내지 않음");
      assert.equal(insCalls().length, 1, "보험 조회 자동 반복 없음");
      assert.equal($(".farm-server-application .farm-auth-error"), null, "지원 결과 영역에 오류로 표시하지 않음");
    });
  }

  test("성공 후 '접수 결과 다시 확인' 200 → 가입 상태를 새로 조회해 새 판정 사용", async () => {
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("POST", APPLY_URL(1), receiptFor(1, 200))
      .on("GET", INS_URL, json(200, { status: "INSURED" })).on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await openDetailAndSelect(); await submit();
    assert.equal(banner(), null);
    await press(byText(receipt(), "button", "접수 결과 다시 확인"));
    assert.equal(insCalls().length, 2);
    assert.match(receipt().textContent, /기존 접수 결과 확인.*지원 번호 9001/s);
    assert.ok(banner(), "새 조회의 NOT_INSURED 반영");
  });
});

describe("기존 안내 창 동작 보존", () => {
  async function showBanner() {
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await openDetailAndSelect(); await submit();
    assert.ok(banner());
  }

  test("닫기 버튼 → 안내 창 닫힘, 다시 뜨지 않음, 접수 결과 유지", async () => {
    await showBanner();
    await press($("[aria-label='지원 완료 창 닫기']"));
    assert.equal(banner(), null);
    await settle(20);
    assert.equal(banner(), null);
    assert.match(receipt().textContent, /지원 접수 완료/);
    assert.equal(insCalls().length, 1);
  });

  test("'WONDAY 보험 알아보기' → 안내 창 닫고 보험 앱 상품으로 이동", async () => {
    await showBanner();
    await press(byText(banner(), "button", "WONDAY 보험 알아보기"));
    assert.equal(banner(), null);
    assert.equal(byText(container, ".bottom-nav button", "상품")?.getAttribute("aria-current"), "page");
  });

  test("'내 지원 내역 확인' → 안내 창 닫고 내 근무로 이동, 모의 근무 내역 저장 없음", async () => {
    const worksBefore = localStorage.getItem(WORKS_KEY);
    await showBanner();
    await press(byText(banner(), "button", "내 지원 내역 확인"));
    assert.equal(banner(), null);
    assert.equal(byText(container, ".bottom-nav button", "내 근무")?.getAttribute("aria-current"), "page");
    assert.equal(localStorage.getItem(WORKS_KEY), worksBefore, "실제 접수를 모의 applyToJob 경로로 저장하지 않음");
  });
});

describe("화면 이동·계정 변경·늦은 응답", () => {
  test("조회 대기 중 다른 탭으로 이동 → 요청 중단, 늦은 NOT_INSURED가 돌아와도 안내 창·문구 없음", async () => {
    const late = lateIgnoringAbort();
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, late.promise);
    await openDetailAndSelect(); await submit();
    await nav("MY");
    assert.equal(insCalls()[0].signal.aborted, true);
    late.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.equal(banner(), null);
    assert.equal(guideNotice(), "");
    await nav("홈");
    assert.equal(banner(), null);
    assert.equal(guideNotice(), "");
  });

  test("조회 대기 중 로그아웃 → 늦은 응답 무시, 안내 창·문구 없음", async () => {
    const late = lateIgnoringAbort();
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, late.promise);
    await openDetailAndSelect(); await submit();
    await nav("MY");
    fx.on("POST", "/api/farm/auth/logout", empty(204));
    member = null;
    fx.always("GET", ME_URL, () => json(401, {}));
    await press($(".farm-profile-logout"));
    assert.ok($("input[name=loginId]"), "로그인 화면");
    late.resolve(json(200, { status: "NOT_INSURED" })); await settle();
    assert.equal(banner(), null);
    assert.equal(guideNotice(), "");
  });

  test("성공 뒤 다른 회원 세션으로 재확인 → 접수 결과 숨김 정책 유지, 보험 조회 추가 없음", async () => {
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, json(200, { status: "INSURED" }));
    await openDetailAndSelect(); await submit();
    assert.equal(insCalls().length, 1);
    member = { ...WORKER, id: 1002, name: "가상 근로자 B" };
    await press(byText(receipt(), "button", "접수 결과 다시 확인"));
    assert.equal(receipt(), null, "세션 변경 시 이전 접수 결과 숨김");
    assert.equal(postCalls(fx).length, 1, "다른 회원으로 POST 없음");
    assert.equal(insCalls().length, 1, "실패한 재확인으로 보험 조회를 시작하지 않음");
    assert.equal(banner(), null);
  });
});
