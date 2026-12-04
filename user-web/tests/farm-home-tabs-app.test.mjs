// App 전체에서 근로자 홈 전체·맞춤·지역별 탭 연결을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
// 실제 서버·지도·브라우저는 검증하지 않는다. 일자리 화면의 지역별 지도·상세검색 UI는 대상이 아니다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { DETAIL_URL, detail } from "./farm-job-support.mjs";
import { CAL_PREFIX, CSRF_URL, LIST_PREFIX, ME, OPTIONS, PREFS, T, calendar, cals, lists, ok, options, page, prefs, query, route, thisMonth, writes } from "./farm-home-tabs-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const FAV_STATUS = "/api/farm/me/favorites/status?";
let fx, clock, root, container, member, saved, favorites;
const M = thisMonth();
const settle = async (n = 30) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const fire = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent, home = () => $('[aria-label="홈의 모집 공고"]');
const tab = l => press(byText(container, '[aria-label="홈 일자리 분류"] button', l)), view = l => press(byText(container, '[aria-label="일자리 보기 방식"] button', l));
const cards = () => [...(home()?.querySelectorAll(".farm-home-job-item") ?? [])].map(a => a.querySelector("strong").textContent);
const choose = async (i, v) => { const el = home().querySelectorAll("select")[i]; await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); };
const statusIds = () => fx.calls.filter(c => c.url.startsWith(FAV_STATUS)).map(c => new URL("http://x" + c.url).searchParams.get("postingIds"));
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); await press(byText(container, ".studio-links button", agriworkName)); assert.ok(home(), "근로자 홈 탭"); }
beforeEach(async () => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); member = WORKER; saved = prefs(); favorites = [2, 5];
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
  fx.always("GET", ME, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", PREFS, () => ok(saved)).always("GET", OPTIONS, () => ok(options()))
    .always("GET", "/api/farm/me/applications/summary", () => ok({ totalCount: 0 })).always("GET", "/api/farm/me/favorites/summary", () => ok({ totalCount: favorites.length }))
    .always("GET", DETAIL_URL(5), () => ok(detail(5)));
  route(fx, [
    [FAV_STATUS, c => ok({ items: c.query.postingIds[0].split(",").map(Number).map(jobPostingId => ({ jobPostingId, available: true, favorite: favorites.includes(jobPostingId), version: favorites.includes(jobPostingId) ? 1 : 0, favoritedAt: favorites.includes(jobPostingId) ? "2026-12-03T00:00:00Z" : null, updatedAt: favorites.includes(jobPostingId) ? "2026-12-03T00:00:00Z" : null })) })],
    [CAL_PREFIX, c => ok(calendar(c.query.month[0], { 3: 2 }, 2))],
    [LIST_PREFIX, c => ok(page(c.query.regions?.includes("41500") || c.query.cropCodes ? [5, 4] : c.query.regions ? [8] : [1, 2, 3], { page: Number(c.query.page[0]) }))],
  ]);
  await start();
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); await settle(4); clock.restore(); delete document.hasFocus;
  assert.deepEqual(fx.unexpected.filter(u => /\/api\/farm\//.test(u)), []); assert.deepEqual(writes(fx), [], "쓰기 없음"); assert.ok(!fx.calls.some(c => c.url === CSRF_URL), "조회에 CSRF 없음");
});

test("홈 전체·목록형은 App 공고 목록 query 재사용: 첫 페이지 GET 1회, 찜 상태는 표시 공고만 조회", async () => {
  assert.deepEqual(cards(), ["[가상] 공고 1", "[가상] 공고 2", "[가상] 공고 3"]);
  assert.equal(lists(fx).length, 1, "중복 첫 페이지 조회 없음"); assert.deepEqual(query(lists(fx)[0]), { page: ["0"], size: ["20"] });
  assert.ok(statusIds().includes("1,2,3")); assert.equal(cals(fx).length, 0);
  assert.equal(home().querySelectorAll(".farm-home-job-item")[1].querySelector(".farm-job-list-actions button").getAttribute("aria-pressed"), "true", "찜 상태 표시");
});
test("맞춤 탭: 저장 조건으로 조회, 찜 상태 대상 갱신, 카드는 기존 상세로 이동", async () => {
  await tab("맞춤 일자리"); assert.deepEqual(cards(), ["[가상] 공고 5", "[가상] 공고 4"]);
  assert.deepEqual(query(lists(fx).at(-1)), { page: ["0"], size: ["20"], regions: ["41500"], cropCodes: ["FT01010100010100"], workGroupIds: ["OPEN_FIELD_HARVEST"] });
  assert.ok(statusIds().some(s => ["4", "5"].every(id => s.split(",").includes(id))), "표시한 맞춤 공고의 찜 상태 조회");
  assert.equal(home().querySelectorAll(".farm-home-job-item")[0].querySelector(".farm-job-list-actions button").getAttribute("aria-pressed"), "true", "공고 5 찜 표시");
  await press(home().querySelector(".farm-home-job-row")); assert.ok(fx.calls.some(c => c.url === DETAIL_URL(5)), "기존 상세 조회"); assert.equal(home(), null);
});
test("캘린더형: 서버 월 집계 조회, 홈 밖 화면 상태·맞춤 저장값을 바꾸지 않음", async () => {
  await view("캘린더형"); assert.deepEqual(query(cals(fx).at(-1)), { month: [M] }); assert.match(text(), /이달 조건에 맞는 공고 2건/);
});
test("지역 선택은 홈에서만: MY 맞춤 저장 조건 쓰기 없음, 맞춤 탭은 저장 조건 그대로", async () => {
  await tab("지역별 일자리"); await choose(0, "11"); assert.deepEqual(query(lists(fx).at(-1)).regions, ["11"]); assert.deepEqual(cards(), ["[가상] 공고 8"]);
  await tab("맞춤 일자리"); assert.deepEqual(query(lists(fx).at(-1)).regions, ["41500"]);
});
test("지역 선택 뒤 일자리 화면으로 가도 그 화면 조회에 홈 지역이 섞이지 않음", async () => {
  await tab("지역별 일자리"); await choose(0, "11"); const n = lists(fx).length;
  await press(byText(container, ".bottom-nav button", "일자리"));
  assert.ok(lists(fx).slice(n).every(c => !query(c).regions), "일자리 화면 조회에 홈 지역 없음");
});
test("blur → 홈 공고 숨김, focus 뒤 재확인하고 복원", async () => {
  await tab("맞춤 일자리"); await fire("blur"); assert.deepEqual(cards(), []); await fire("focus"); assert.deepEqual(cards(), ["[가상] 공고 5", "[가상] 공고 4"]);
});
for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: WORKER.id + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }]])
  test("복귀에서 " + l + " → 홈 공고 숨김, 쓰기 없음", async () => { await tab("맞춤 일자리"); await fire("blur"); member = who; await fire("focus"); assert.deepEqual(cards(), []); });

test("[회귀 H-1] 기존 홈 툴바 새로고침은 공고와 찜 건수를 함께 재조회",async()=>{
 const toolbar=home().querySelector(".farm-home-list-toolbar");
 const button=toolbar.querySelector('[aria-label="목록 새로고침"]');
 assert.ok(button.querySelector("svg"));assert.ok(toolbar.querySelector('[aria-label="일자리 보기 방식"]'));
 assert.equal(home().querySelectorAll('button[aria-label="목록 새로고침"]').length,1);
 assert.equal([...home().querySelectorAll(".farm-query-pages button")].some(b=>b.textContent.includes("목록 새로고침")),false,"별도 갱신 경로의 하단 버튼 없음");
 const count=()=>fx.calls.filter(c=>c.url==="/api/farm/me/favorites/summary").length;
 const before=count(),reads=lists(fx).length;await press(button);assert.equal(lists(fx).length,reads+1);assert.ok(count()>before);
});
