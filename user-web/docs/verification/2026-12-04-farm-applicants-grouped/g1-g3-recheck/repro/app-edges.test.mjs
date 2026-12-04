// App 전체에서 공고별 지원자별 보기와 기존 상세 연결을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "../../../../../tests/farm-login-support.mjs";
import { installApplyTimers } from "../../../../../tests/farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody } from "../../../../../tests/farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detail, detailCalls, item, page } from "../../../../../tests/farm-applicants-support.mjs";
import { CSRF_URL, SELECT_URL, receiptBody, selectCalls } from "../../../../../tests/farm-selection-support.mjs";
import { ME, URL_, date, gpage, groupCalls, person, withdrawn } from "../../../../../tests/farm-posting-applicants-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, member, allowWrites;
const settle = async (n = 20) => { await act(async () => { await flush(n); }); }, press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), btn = (l, scope = container) => byText(scope, "button", l), text = () => container.textContent, box = () => $('[aria-label="공고별 지원자별 보기"]');
const fire = async (n, init = {}) => { await act(async () => { window.dispatchEvent(Object.assign(new window.Event(n), init)); }); }, writes = () => fx.calls.filter(c => c.method !== "GET");
const filter = l => press([...box().querySelectorAll(".farm-applicant-filters button")].find(b => b.textContent === l));
const choose = async v => { const el = box().querySelector("select"); await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); };
const lastQuery = () => Object.fromEntries(new URL("http://x" + groupCalls(fx).at(-1).url).searchParams);
async function toPosting() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); await press(btn(agriworkName, $(".studio-links"))); await press(byText(container, ".bottom-nav button", "내 공고")); await press($(".farm-management-farms button")); await press(byText(container, ".farm-job-card", "[가상] 사과 수확")); }
async function open() { await toPosting(); await press(btn("공고 지원자별 보기")); assert.ok(box()); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([20000, 15000]); member = EMPLOYER; allowWrites = false;
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
  fx.always("GET", ME, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => json(200, mineBody([empPosting(1, { title: "[가상] 사과 수확", schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 2 }), empSchedule(12, "2026-12-21")] })])))
    .always("GET", LIST_URL(), () => json(200, page([item(1)]))).always("GET", LIST_URL({ schedule: 12 }), () => json(200, page([item(2)], { workScheduleId: 12, workDate: "2026-12-21" })))
    .always("GET", DETAIL_URL(101), () => json(200, detail(1))).always("GET", DETAIL_URL(102, 1, 12), () => json(200, detail(2)));
  for (const status of ["ALL", "PENDING", "CONFIRMED", "NOT_SELECTED", "WITHDRAWN", "CANCELLED", "EARLY_ENDED", "COMPLETED", "UNKNOWN"]) for (const limit of [20, 50, 100]) fx.always("GET", URL_({ status, limit }), () => json(200, gpage(["ALL", "PENDING"].includes(status) ? [person(1, [date(1), date(2, { workScheduleId: 12, workDate: "2026-12-21" })])] : [])));
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); await settle(4); clock.restore(); delete document.hasFocus;
  assert.deepEqual(fx.unexpected.filter(u => /\/api\/farm\/job-postings/.test(u)), []); if (!allowWrites) { assert.deepEqual(writes(), []); assert.ok(!fx.calls.some(c => c.url === CSRF_URL), "CSRF 조회 없음"); }
});
const pressed = () => [...box().querySelectorAll(".farm-applicant-filters button")].find(b => b.getAttribute("aria-pressed") === "true").textContent;
test("P1 G-1 조회 인원·다음 페이지가 상세 왕복 뒤에도 유지", async () => {
  fx.on("GET", URL_({ limit: 50 }), json(200, gpage([person(1)], { hasMore: true, nextCursor: "c50" }))).on("GET", URL_({ limit: 50, cursor: "c50" }), json(200, gpage([person(2, [date(1)])])));
  await open(); await choose("50"); await press(btn("다음 페이지")); assert.match(box().textContent, /가상 지원자 2/);
  fx.on("GET", URL_({ limit: 50, cursor: "c50" }), json(200, gpage([person(2, [date(1)])])));
  await press(box().querySelector("li button")); await press(btn("← 지원자별 보기로"));
  assert.equal(box().querySelector("select").value, "50"); assert.deepEqual(lastQuery(), { status: "ALL", limit: "50", cursor: "c50" }); assert.match(box().textContent, /가상 지원자 2/);
});
test("P2 G-1 다른 공고에 들어가면 필터가 전체로 초기화", async () => {
  fx.always("GET", MINE_URL, () => json(200, mineBody([empPosting(1, { title: "[가상] 사과 수확", schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 2 }), empSchedule(12, "2026-12-21")] }), empPosting(2, { title: "[가상] 배 수확", schedules: [empSchedule(21, "2026-12-22")] })])));
  fx.always("GET", URL_({ posting: 2 }), () => json(200, gpage([], { jobPostingId: 2 })));
  await open(); await filter("지원 대기"); assert.equal(pressed(), "지원 대기");
  await press(byText(container, ".bottom-nav button", "내 공고")); if ($(".farm-management-farms button")) await press($(".farm-management-farms button"));
  await press(byText(container, ".farm-job-card", "[가상] 배 수확")); await press(btn("공고 지원자별 보기"));
  assert.equal(pressed(), "전체"); assert.deepEqual(lastQuery(), { status: "ALL", limit: "20" });
});
test("P3 G-3 지원자별 보기에서 연 상세의 뒤로 버튼 문구는 '지원자별 보기로'", async () => { await open(); await press(box().querySelector("li button")); assert.equal(btn("← 지원자별 보기로")?.textContent, "← 지원자별 보기로"); assert.equal(btn("← 날짜별 모집 현황으로"), undefined); });
test("P4 G-3 날짜별로 연 상세는 기존 문구·동작 유지 (지원자별 보기를 다녀온 뒤에도)", async () => {
  await open(); await press(btn("← 날짜별 모집 현황으로")); assert.equal(box(), null);
  await press(btn("이 날짜 지원자 조회")); const back = btn("← 날짜별 모집 현황으로"); assert.ok(back, "날짜별 진입 문구"); assert.equal(btn("← 지원자별 보기로"), undefined);
  await press(back); assert.equal(box(), null); assert.ok(btn("이 날짜 지원자 조회"));
});
