// App.tsx 전체를 jsdom에서 렌더링해 APP-04 내 지원 내역·전체 건수 연결을 확인한다.
// 모든 fetch는 모의 함수이며 실제 농업·보험 서버로 나가지 않는다(모의하지 않은 경로는 599로 응답하고 기록만 한다).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail as postingDetail, page as postingPage, posting } from "./farm-job-support.mjs";
import { APPLY_URL, CSRF_URL, headerOf, installApplyTimers, postCalls, receiptFor } from "./farm-apply-support.mjs";
import { INS_URL } from "./farm-insurance-support.mjs";
import { BASE, DETAIL, LIST, SUMMARY_URL, detail, item, page } from "./farm-app-history-support.mjs";
import { MINE_URL, mineBody, mineCalls } from "./farm-employer-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const WORKS_KEY = "onday-works-v2";
let fx, clock, root, container, member, total;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const nav = text => press(byText(container, ".bottom-nav button", text));
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const summaryCalls = () => fx.calls.filter(c => c.url === SUMMARY_URL).length;
const listCalls = () => fx.calls.filter(c => c.url.startsWith(BASE + "?")).map(c => c.url);
const homeCount = () => byText(container, ".farm-home-stat-card", "지원 현황")?.querySelector("strong").textContent;
const myCount = () => byText(container, ".farm-profile-metrics button", "지원한 일자리")?.querySelector("strong").textContent;
const historyWrites = () => fx.calls.filter(c => c.method !== "GET" && c.url.startsWith(BASE));

beforeEach(() => {
  localStorage.clear(); fx = installFetch(); clock = installApplyTimers([20000, 8000]); member = WORKER; total = 3;
  fx.always("GET", ME_URL, () => json(200, member))
    .always("GET", LIST_URL(), () => json(200, postingPage([posting(1)])))
    .always("GET", DETAIL_URL(1), () => json(200, postingDetail(1)))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }))
    // 2026-12-03 서버 찜 연결: 근로자 화면이 찜 건수·상태를 조회한다(farm-favorites-api.md). 모의 응답만 추가하고 기존 기대는 유지한다.
    .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/favorites/status?postingIds=1", () => json(200, { items: [1].map(id => ({ jobPostingId: id, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) }))
    .always("GET", SUMMARY_URL, () => json(200, { totalCount: total }))
    .always("GET", LIST(), () => json(200, page([item(1), item(2)])));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
  assert.deepEqual(historyWrites(), [], "지원 내역 쓰기 요청 없음");
});

describe("홈·MY 전체 건수", () => {
  test("홈과 MY가 summary의 같은 전체 건수 사용(목록 페이지로 집계하지 않음)", async () => {
    total = 37;
    await mount(); await openFarm();
    assert.equal(homeCount(), "37건");
    assert.equal(summaryCalls(), 1);
    await nav("MY");
    assert.equal(myCount(), "37건");
    assert.equal(summaryCalls(), 2, "MY 진입 시 다시 조회");
    assert.equal($(".farm-server-applications"), null, "MY에는 지원 목록을 중복 표시하지 않음");
  });

  test("브라우저 모의 works(같은 공고 여러 날짜)를 건수·목록에 합치지 않음", async () => {
    localStorage.setItem(WORKS_KEY, JSON.stringify([
      { id: "AS-1", job: { id: 99, title: "로컬 모의 공고" }, date: "2026-12-10", worker: "김하루", status: "지원 중" },
      { id: "AS-2", job: { id: 99, title: "로컬 모의 공고" }, date: "2026-12-11", worker: "김하루", status: "지원 중" }]));
    total = 5;
    await mount(); await openFarm();
    assert.equal(homeCount(), "5건");
    await press(byText(container, ".farm-home-stat-card", "지원 현황"));
    assert.ok(!container.textContent.includes("로컬 모의 공고"));
    assert.equal(container.querySelectorAll(".farm-server-application-card").length, 2);
  });

  test("조회 중·실패 시 임의의 0건을 표시하지 않음, 실패 → 다시 조회로 복구", async () => {
    const reply = deferred();
    fx.on("GET", SUMMARY_URL, reply.promise).on("GET", SUMMARY_URL, json(503, {}));
    await mount(); await openFarm();
    assert.equal(homeCount(), "—건");
    assert.match(container.textContent, /전체 지원 건수를 확인하고 있어요/);
    reply.resolve(json(200, { totalCount: 0 })); await settle();
    assert.equal(homeCount(), "0건", "실제 0건은 0건");
    await nav("MY");
    assert.equal(myCount(), "—건", "실패는 0건이 아님");
    total = 2;
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.equal(myCount(), "2건");
  });

  test("건수 조회 401 → 근로자 화면 대신 로그인 상태 확인", async () => {
    fx.on("GET", SUMMARY_URL, json(401, {}));
    await mount(); await openFarm();
    assert.ok(byText(container, "[role=alert] button", "로그인 상태 확인"));
    assert.equal($(".farm-home-stat-card"), null);
  });

  // 2026-12-01 main 통합 재검증(검증자): 이전에는 /mine을 모의하지 않아 고용주 화면이 599(내 공고 조회 실패) 상태에서 단언했다.
  // 정상 조회 상태에서도 APP-04 API를 부르지 않는지 확인하도록 /mine 빈 응답을 보완했다. 기존 단언(summary 0회, 목록 0건)은 유지.
  test("고용주는 지원 건수·지원 내역 API를 요청하지 않음", async () => {
    member = EMPLOYER;
    fx.always("GET", MINE_URL, () => json(200, mineBody([])));
    await mount(); await openFarm();
    await nav("MY");
    assert.equal(summaryCalls(), 0);
    assert.deepEqual(listCalls(), []);
    assert.ok(mineCalls(fx).length >= 1, "고용주 화면은 본인 공고를 정상 조회한 상태");
    assert.equal($(".farm-employer-query [role=alert]")?.textContent ?? null, null, "내 공고 조회 실패 안내 없음");
  });
});

describe("건수 클릭·내 근무 진입", () => {
  test("홈 건수 클릭 → 내 근무, 전체 기간·전체 상태·20건 첫 조회", async () => {
    await mount(); await openFarm();
    await press(byText(container, ".farm-home-stat-card", "지원 현황"));
    assert.deepEqual(listCalls(), [LIST()]);
    assert.equal($('[aria-label="근무 기간 선택"]').value, "전체 기간");
    assert.equal(byText(container, ".farm-work-status-filter button", "전체").getAttribute("aria-pressed"), "true");
  });

  test("MY에서 상태·기간을 바꾼 뒤 건수를 다시 누르면 전체 기간·전체 상태로 초기화", async () => {
    fx.always("GET", LIST({ status: "COMPLETED" }), () => json(200, page([])));
    await mount(); await openFarm(); await nav("내 근무");
    await press(byText(container, ".farm-work-status-filter button", "근무 완료"));
    assert.equal(listCalls().at(-1), LIST({ status: "COMPLETED" }));
    await nav("MY");
    await press(byText(container, ".farm-profile-metrics button", "지원한 일자리"));
    assert.equal(listCalls().at(-1), LIST());
    assert.equal(byText(container, ".farm-work-status-filter button", "전체").getAttribute("aria-pressed"), "true");
    assert.equal($('[aria-label="근무 기간 선택"]').value, "전체 기간");
  });

  test("내 근무 탭 → 실제 지원 내역 목록(전체 기간), 카드 클릭 시 상세, 원래 공고 보기 → 기존 공고 화면", async () => {
    fx.always("GET", DETAIL(1), () => json(200, detail(1, { jobPostingId: 1 })));
    await mount(); await openFarm();
    await nav("내 근무");
    assert.deepEqual(listCalls(), [LIST()]);
    await press($(".farm-server-application-card .farm-work-summary"));
    assert.ok($(".farm-application-detail"));
    const before = fx.calls.filter(c => c.url === DETAIL_URL(1)).length;
    await press(byText(container, "button", "원래 공고 보기"));
    assert.ok(fx.calls.filter(c => c.url === DETAIL_URL(1)).length > before, "서버 공고 상세 조회");
    assert.equal($(".farm-application-detail"), null);
    assert.ok($(".farm-server-date"), "기존 서버 공고 상세 화면(날짜 선택)");
    assert.equal(postCalls(fx).length, 0, "공고 화면 진입만으로 지원 POST 없음");
  });
});

describe("APP-02·보험 안내와의 공존", () => {
  async function openPostingAndSelect() {
    await mount(); await openFarm();
    await press($(".farm-home-job-row"));
    await press($(".farm-server-date"));
  }

  test("지원 201 → 상세 화면에서는 건수 조회 없음, 홈 복귀 시 새 건수 조회, 보험 안내 유지", async () => {
    fx.on("POST", APPLY_URL(1), receiptFor(1)).on("GET", INS_URL, json(200, { status: "NOT_INSURED" }));
    await openPostingAndSelect();
    const beforeApply = summaryCalls();
    await press($(".farm-server-apply button"));
    assert.match($(".farm-application-receipt").textContent, /지원 접수 완료/);
    assert.ok($(".farm-application-complete"), "미가입 보험 안내 창 유지");
    assert.equal(summaryCalls(), beforeApply, "상세 화면에서는 건수 조회 안 함");
    await press($("[aria-label='지원 완료 창 닫기']"));
    total = 4;
    await nav("홈");
    assert.equal(summaryCalls(), beforeApply + 1);
    assert.equal(homeCount(), "4건");
  });

  test("미확정 → 같은 요청 재확인: 건수 조회가 요청 키·화면을 방해하지 않음", async () => {
    fx.on("POST", APPLY_URL(1), new TypeError("Failed to fetch")).on("POST", APPLY_URL(1), receiptFor(1, 200))
      .on("GET", INS_URL, json(200, { status: "INSURED" }));
    await openPostingAndSelect();
    const before = summaryCalls();
    await press($(".farm-server-apply button"));
    assert.ok(byText(container, "button", "같은 요청으로 접수 확인"));
    assert.equal(summaryCalls(), before);
    await press(byText(container, "button", "같은 요청으로 접수 확인"));
    assert.match($(".farm-application-receipt").textContent, /기존 접수 결과 확인/);
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
    assert.equal(summaryCalls(), before);
  });
});
