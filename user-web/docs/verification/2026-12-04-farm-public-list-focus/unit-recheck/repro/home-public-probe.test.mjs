// 진단 프로브(검증자 작성, 2026-12-04): tests/farm-home-tabs-screen.test.mjs의 준비 코드(3~38행)를 그대로 복사하고 import 경로만 바꿨다. 아래 프로브 테스트만 새로 작성했다. 모든 fetch는 모의다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "../../../../../tests/farm-login-support.mjs";
import { installApplyTimers } from "../../../../../tests/farm-apply-support.mjs";
import { CAL_PREFIX, LIST_PREFIX, ME, OPTIONS, PREFS, T, calendar, cals, daysOf, lists, noPrefs, ok, options, page, prefs, query, route, shiftMonth, thisMonth, writes } from "../../../../../tests/farm-home-tabs-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: Home } = await vite.ssrLoadModule("/src/domains/farm/components/FarmServerHomeJobs.tsx");
const { useFarmPostingList } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobQuery.ts");
let fx, clock, root, container, session, saved, listReply, calReply, opened, favored, settings, checks, postingIds, visibility;
const M = thisMonth();
const settle = async (n = 30) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent, btn = l => byText(container, "button", l);
const tab = l => press(byText(container, '[aria-label="홈 일자리 분류"] button', l)), view = l => press(byText(container, '[aria-label="일자리 보기 방식"] button', l));
const cards = () => [...container.querySelectorAll(".farm-home-job-item")].map(a => a.querySelector("strong").textContent);
const day = d => container.querySelector(`[aria-label^="${d} 모집 공고"]`);
const choose = async (i, v) => { const el = container.querySelectorAll("select")[i]; await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); };
const filtered = () => lists(fx).filter(c => Object.keys(query(c)).some(k => !["page", "size"].includes(k)));
const onPostingIds = ids => postingIds.push(ids), onOpen = j => opened.push(j), onFavorite = j => favored.push(j), onSettings = () => settings++, onCheckSession = () => checks++;
function Wrapper() { const base = useFarmPostingList(WORKER.id); return h(Home, { baseQuery: base, memberId: WORKER.id, onSettings, onOpen, onCheckSession, favoriteIds: [2], onFavorite, onPostingIds }); }
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(Wrapper))); await settle(); }
beforeEach(async () => {
  fx = installFetch(); clock = installApplyTimers([T, 15000]); session = WORKER; saved = prefs(); opened = []; favored = []; settings = 0; checks = 0; postingIds = []; visibility = "visible";
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  listReply = q => ok(page(q.dates?.length ? [7] : q.regions || q.cropCodes ? [5, 4] : [1, 2, 3], { page: Number(q.page[0]), hasNext: !q.regions && !q.dates && q.page[0] === "0" }));
  calReply = q => ok(calendar(q.month[0], { 3: 2, 20: 1 }, 2));
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", PREFS, () => ok(saved)).always("GET", OPTIONS, () => ok(options()));
  route(fx, [[CAL_PREFIX, c => calReply(c.query)], [LIST_PREFIX, c => listReply(c.query)]]);
  await start();
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); await settle(4); clock.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(writes(fx), [], "쓰기 없음"); assert.ok(!fx.calls.some(c => c.url.includes("/csrf")), "GET 조회에 CSRF 없음");
});
// P1: 수정된 계정 변경 테스트가 '맞춤 일자리'로 옮겨져 빠진 경우 — 일반(전체) 공고가 이탈 뒤 계정 변경 확인 시 숨겨지는지
for (const v of ["목록형", "캘린더형"])
  for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: WORKER.id + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }]])
    test("[P1] 전체 " + v + ": blur 뒤 복귀에서 " + l + " → 일반 공고·달력 숨김, 로그인 상태 확인", async () => {
      if (v === "캘린더형") await view(v);
      assert.ok(cards().length > 0, "이탈 전 일반 공고 표시");
      await fire("blur"); assert.ok(cards().length > 0, "이탈 중 일반 공고 유지");
      session = who; await fire("focus");
      assert.deepEqual(cards(), []); assert.equal(day(M + "-03"), null);
      assert.ok(btn("로그인 상태 확인")); await press(btn("로그인 상태 확인")); assert.equal(checks, 1);
    });
// P2: 지역별(일반) 목록 — blur 중 유지, 복귀 401 뒤 숨김
test("[P2] 지역별: blur 중 목록 유지·찜 잠금, 복귀 401이면 숨김", async () => {
  await tab("지역별 일자리"); await choose(0, "41"); const before = cards(); assert.ok(before.length > 0);
  await fire("blur"); assert.deepEqual(cards(), before);
  assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b => b.disabled));
  session = null; await fire("focus"); assert.deepEqual(cards(), []);
});
// P3: 잠긴 찜 버튼은 클릭해도 onFavorite가 호출되지 않음(disabled 속성으로 차단되는지)
test("[P3] 이탈 중 잠긴 찜 버튼 클릭 → onFavorite 호출 없음", async () => {
  await fire("blur"); const fav = container.querySelector(".farm-job-list-actions button"); assert.equal(fav.disabled, true);
  await act(async () => { fav.dispatchEvent(new window.MouseEvent("click", { bubbles: true })); }); await settle();
  assert.equal(favored.length, 0);
  await fire("focus"); await press(container.querySelector(".farm-job-list-actions button")); assert.equal(favored.length, 1, "복귀 성공 뒤 정상 동작");
});
