// App.tsx 전체를 jsdom에서 렌더링해 고용주 내 공고 → 공고 상세 → 근무일 → 날짜별 지원자 조회 연결을 확인한다(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록). 실제 브라우저·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, byText, click, flush, installDom, installFetch, installTimers, json, viteServer } from "./farm-login-support.mjs";
import { MINE_URL, empPosting, mineBody } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, PHONE, detail, item, listCalls, page, queryOf } from "./farm-applicants-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const ME_URL = "/api/farm/auth/me";
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
// 공고 1(일정 11·12)과 공고 2(일정 21·22)는 같은 농장 주소가 아니므로 농장 2곳
const P1 = empPosting(1, { title: "[가상] 사과 수확" }), P2 = empPosting(2, { title: "[가상] 배 선별" });
let fx, clock, root, container, member, focused;
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const nav = text => press(byText(container, ".bottom-nav button", text));
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const writes = () => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
const scheduleButtons = () => [...container.querySelectorAll("button")].filter(b => b.textContent === "이 날짜 지원자 조회");
async function openMyPostings(farmIndex = 0) {
  await mount(); await openFarm(); await nav("내 공고");
  await press([...container.querySelectorAll(".farm-management-farms button")][farmIndex]);
}

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installTimers(); member = EMPLOYER; focused = true;
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => focused });
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {}))
    .always("GET", MINE_URL, () => json(200, mineBody([P1, P2])))
    .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
    .always("GET", LIST_URL({ schedule: 12 }), () => json(200, page([item(3)], { workScheduleId: 12, workDate: "2026-12-21" })))
    .always("GET", LIST_URL({ posting: 2, schedule: 21 }), () => json(200, page([item(4)], { jobPostingId: 2, workScheduleId: 21 })));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); delete document.hasFocus;
  assert.deepEqual(writes(), [], "쓰기 요청 없음(선정 등 미연결)");
  assert.ok(!fx.calls.some(c => c.url.includes("/csrf")), "CSRF 요청 없음");
});

describe("진입 경로", () => {
  test("내 공고 → 지원 현황(날짜 선택) → 공고 → 상세의 근무일 → 그 날짜 지원자 조회, 돌아가기", async () => {
    await openMyPostings();
    const status = byText(container, ".farm-management-menu button", "지원 현황");
    assert.equal(status.disabled, false);
    assert.match(status.textContent, /날짜 선택/);
    await press(status);
    assert.equal($(".farm-management-status"), null, "서버 모드에서 모의 지원 상태 필터 없음");
    assert.equal($(".farm-schedule-farm-day"), null, "서버 모드에서 여러 날짜를 묶는 모의 명단 없음");
    assert.match(text(), /여러 날짜의 명단을 합쳐 표시하지 않아요/);
    await press(byText(container, ".farm-schedule-posting", "[가상] 사과 수확"));
    assert.deepEqual(scheduleButtons().length, 2);
    assert.deepEqual(listCalls(fx), [], "날짜를 고르기 전에는 지원자 조회 없음");
    await press(scheduleButtons()[0]);
    assert.equal(listCalls(fx).at(-1).url.split("?")[0], "/api/farm/job-postings/1/schedules/11/applications");
    assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status: "PENDING", limit: "20" });
    assert.ok(text().includes("2026.12.20 지원자"));
    assert.ok(text().includes("가상 지원자 1") && text().includes("가상 지원자 2"));
    await press(byText(container, "button", "날짜별 모집 현황으로"));
    assert.equal(scheduleButtons().length, 2);
    assert.ok(!text().includes("가상 지원자 1"));
  });
  test("등록 공고 카드 → 상세 → 둘째 근무일 선택 시 그 일정 ID로만 조회", async () => {
    await openMyPostings();
    await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
    await press(scheduleButtons()[1]);
    assert.equal(listCalls(fx).at(-1).url.split("?")[0], "/api/farm/job-postings/1/schedules/12/applications");
    assert.ok(text().includes("2026.12.21 지원자") && text().includes("가상 지원자 3"));
    assert.ok(!text().includes("가상 지원자 1"));
  });
  test("지원자 상세를 연 뒤 다른 공고로 이동하면 이전 공고의 지원자·상세가 남지 않음", async () => {
    fx.on("GET", DETAIL_URL(101), json(200, detail(1)));
    await openMyPostings();
    await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
    await press(scheduleButtons()[0]);
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.ok($(".farm-applicant-detail"));
    await nav("내 공고");
    await press([...container.querySelectorAll(".farm-management-farms button")][1]);
    await press(byText(container, ".farm-job-card", "[가상] 배 선별"));
    assert.equal($(".farm-applicant-detail"), null);
    assert.ok(!text().includes("가상 지원자 1"));
    assert.equal(scheduleButtons().length, 2, "새 공고는 날짜별 현황부터");
  });
  test("알림 메뉴는 알림 API를 조회하고 알림 선택 전 날짜별 명단·쓰기 요청은 없음", async () => {
    const notifications="/api/farm/me/notifications?status=ALL&limit=20";
    fx.always("GET",notifications,()=>json(200,{items:[],nextCursor:null,hasMore:false}))
      .always("GET","/api/farm/me/notifications/summary",()=>json(200,{unreadCount:0}));
    await mount(); await openFarm(); await nav("이력서 알림");
    const alerts=$('[aria-label="고용주 지원 알림"]');
    assert.ok(alerts);assert.match(alerts.textContent,/읽지 않은 알림 0건/);
    assert.equal(alerts.querySelector('[role="alert"]'),null,"누락된 모의 응답을 조회 오류로 통과시키지 않음");
    assert.ok(fx.calls.some(c=>c.method==="GET"&&c.url===notifications));
    assert.ok(fx.calls.some(c=>c.method==="GET"&&c.url==="/api/farm/me/notifications/summary"));
    assert.deepEqual(listCalls(fx), [],"조회만으로 날짜별 지원자 명단 요청 없음");
  });
});

describe("세션·계정 변경", () => {
  test("지원자 조회 중 세션 확인 실패 → 로그인 상태 확인 → 다른 고용주로 확인되면 이전 지원자·상세 제거", async () => {
    fx.on("GET", DETAIL_URL(101), json(200, detail(1)));
    await openMyPostings();
    await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
    await press(scheduleButtons()[0]);
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    fx.on("GET", DETAIL_URL(101), json(401, {}));
    await press(byText(container, ".farm-applicant-detail-host button", "상세 새로 조회"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!text().includes("가상 지원자 1"));
    member = OTHER;
    await press(byText(container, "button", "로그인 상태 확인"));
    assert.equal($(".farm-applicant-detail"), null);
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(PHONE(1)));
  });
  test("근로자에게는 고용주 지원자 API 요청 없음", async () => {
    member = { ...EMPLOYER, id: 1001, role: "WORKER", name: "가상 근로자" };
    fx.always("GET", "/api/farm/job-postings?page=0&size=20", () => json(200, { jobPostings: [], page: 0, size: 20, hasNext: false }));
    await mount(); await openFarm();
    assert.ok(!fx.calls.some(c => /\/schedules\/\d+\/applications/.test(c.url)));
  });
});
