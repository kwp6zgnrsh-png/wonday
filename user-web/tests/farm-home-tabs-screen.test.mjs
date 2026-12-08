// FarmServerHomeJobs(홈 전체·맞춤·지역별 탭) 화면 단위 테스트(검증자 작성, 2026-12-04).
// 실제 훅(useFarmPostingList·useFarmPreferences·useFarmSearchOptions)과 모의 fetch를 쓴다. App 연결은 app 테스트가 맡는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CAL_PREFIX, LIST_PREFIX, ME, OPTIONS, PREFS, T, calendar, cals, daysOf, lists, noPrefs, ok, options, page, prefs, query, route, shiftMonth, thisMonth, writes } from "./farm-home-tabs-support.mjs";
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

test("처음(전체·목록형): 기존 목록 query 1회만, 조건 목록·캘린더·관심 조건·지역 조회 없음", async () => {
  assert.deepEqual(cards(), ["[가상] 공고 1", "[가상] 공고 2", "[가상] 공고 3"]);
  assert.equal(lists(fx).length, 1); assert.deepEqual(query(lists(fx)[0]), { page: ["0"], size: ["20"] });
  assert.equal(cals(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === PREFS || c.url === OPTIONS));
  assert.deepEqual([...container.querySelectorAll('[aria-label="홈 일자리 분류"] button')].map(b => b.textContent), ["전체 일자리", "맞춤 일자리", "지역별 일자리"]);
  assert.deepEqual(postingIds.at(-1), [1, 2, 3], "찜 상태 조회 대상");
});
test("전체 목록의 다음 페이지 버튼은 1개, 누르면 다음 페이지만 조회", async () => {
  assert.equal([...container.querySelectorAll("button")].filter(b => b.textContent === "다음 공고 불러오기").length, 1);
  await press(btn("다음 공고 불러오기")); assert.deepEqual(query(lists(fx).at(-1)).page, ["1"]); assert.equal(lists(fx).length, 2);
});
test("카드·찜·상세 이동 유지: 찜 표시, 찜 버튼은 onFavorite, 카드는 onOpen", async () => {
  const fav = container.querySelectorAll(".farm-home-job-item")[1].querySelector(".farm-job-list-actions button"); assert.equal(fav.getAttribute("aria-pressed"), "true");
  await press(fav); assert.equal(favored[0].id, 2);
  await press(container.querySelectorAll(".farm-home-job-row")[0]); assert.equal(opened[0].id, 1);
});
test("전체·캘린더형: 서버 월 집계 표시, 목록 첫 페이지 수를 전체 건수로 쓰지 않음, 목록은 이달 전체 날짜로 조회", async () => {
  calReply = q => ok(calendar(q.month[0], { 3: 2, 20: 1 }, 57)); await view("캘린더형");
  assert.equal(cals(fx).length, 1); assert.deepEqual(query(cals(fx)[0]), { month: [M] });
  assert.match(text(), /이달 조건에 맞는 공고 57건/); assert.match(text(), /조회한 모집 공고 1건/);
  assert.deepEqual(query(filtered()[0]).dates, daysOf(M)); assert.equal(day(M + "-01").disabled, true); assert.equal(day(M + "-03").disabled, false);
});
test("날짜 클릭은 같은 조건에 날짜만 더해 첫 페이지 검색, 이달 전체 날짜로 복귀", async () => {
  await tab("맞춤 일자리"); await view("캘린더형"); await press(day(M + "-03"));
  assert.deepEqual(query(filtered().at(-1)), { page: ["0"], size: ["20"], regions: ["41500"], cropCodes: ["FT01010100010100"], workGroupIds: ["OPEN_FIELD_HARVEST"], dates: [M + "-03"] });
  assert.match(text(), new RegExp(M + "-03 · 조회한 모집 공고"));
  await press(btn("이달 전체 날짜")); assert.deepEqual(query(filtered().at(-1)).dates, daysOf(M));
});
test("월 변경: 새 달 집계, 선택 날짜 해제, 새 달 날짜로 첫 페이지 조회", async () => {
  await view("캘린더형"); await press(day(M + "-03")); await press($('[aria-label="다음 달"]'));
  const N = shiftMonth(M, 1); assert.deepEqual(query(cals(fx).at(-1)).month, [N]); assert.equal(container.querySelector('[aria-pressed="true"][aria-label*="모집 공고"]'), null);
  assert.deepEqual(query(filtered().at(-1)), { page: ["0"], size: ["20"], dates: daysOf(N) });
  await press($('[aria-label="이전 달"]')); await press($('[aria-label="이전 달"]')); assert.deepEqual(query(cals(fx).at(-1)).month, [shiftMonth(M, -1)]);
});
test("분류 변경은 선택 날짜 해제", async () => {
  await view("캘린더형"); await press(day(M + "-03")); await tab("맞춤 일자리");
  assert.equal(container.querySelector('[aria-pressed="true"][aria-label*="모집 공고"]'), null); assert.deepEqual(query(filtered().at(-1)).dates, daysOf(M));
});
test("맞춤: 서버에 저장한 지역·품목·작업군만 사용(목록·캘린더), 날짜·시간·검색어 없음", async () => {
  await tab("맞춤 일자리"); assert.equal(fx.calls.filter(c => c.url === PREFS).length, 1);
  assert.deepEqual(query(filtered().at(-1)), { page: ["0"], size: ["20"], regions: ["41500"], cropCodes: ["FT01010100010100"], workGroupIds: ["OPEN_FIELD_HARVEST"] });
  await view("캘린더형"); assert.deepEqual(query(cals(fx).at(-1)), { regions: ["41500"], cropCodes: ["FT01010100010100"], workGroupIds: ["OPEN_FIELD_HARVEST"], month: [M] });
  await press(btn("맞춤 조건 설정")); assert.equal(settings, 1);
});
test("맞춤 빈 조건: 전체 조회 없이 설정 안내, 목록·캘린더 요청 없음", async () => {
  saved = noPrefs(); await tab("맞춤 일자리"); await view("캘린더형");
  assert.match(text(), /관심 조건을 먼저 저장해 주세요/); assert.equal(filtered().length, 0); assert.equal(cals(fx).length, 0); assert.equal(lists(fx).length, 1, "기존 전체 목록 1회 외 추가 조회 없음");
  assert.deepEqual(cards(), []);
});
test("맞춤 조회 실패: 오류와 다시 조회, 전체 목록으로 대체하지 않음", async () => {
  fx.on("GET", PREFS, json(500, {})); await tab("맞춤 일자리");
  assert.ok(btn("관심 조건 다시 조회")); assert.equal(filtered().length, 0); assert.deepEqual(cards(), []);
});
test("지역: 미선택은 전체 지역, 시·도·시군구 표준 코드로 검색, 변경 시 선택 날짜 해제, 저장 맞춤 조회·쓰기 없음", async () => {
  await tab("지역별 일자리"); assert.deepEqual(query(filtered().length ? filtered().at(-1) : lists(fx).at(-1)), { page: ["0"], size: ["20"] });
  await choose(0, "41"); assert.deepEqual(query(filtered().at(-1)).regions, ["41"]);
  await view("캘린더형"); await press(day(M + "-03")); await choose(1, "41500");
  assert.deepEqual(query(filtered().at(-1)), { page: ["0"], size: ["20"], regions: ["41500"], dates: daysOf(M) }); assert.deepEqual(query(cals(fx).at(-1)).regions, ["41500"]);
  assert.match(text(), /지역 코드가 없는 공고는 특정 지역 검색에서 제외돼요/);
  assert.ok(!fx.calls.some(c => c.url === PREFS), "지역 탭은 맞춤 설정을 읽거나 바꾸지 않음");
});
test("지역 선택은 홈 안에서만: 맞춤 탭으로 가면 저장 조건 그대로", async () => {
  await tab("지역별 일자리"); await choose(0, "11"); await tab("맞춤 일자리");
  assert.deepEqual(query(filtered().at(-1)).regions, ["41500"]);
});
test("검색 주소 4096바이트 초과: 렌더 오류 없이 조건 축소 안내, 목록 요청 없음, 날짜 하나 고르면 조회", async () => {
  saved = prefs(Array.from({ length: 60 }, (_, i) => String(41100 + i)), Array.from({ length: 100 }, (_, i) => "C" + String(i).padStart(15, "0")));
  await tab("맞춤 일자리"); const before = filtered().length; await view("캘린더형");
  assert.match(text(), /4,096바이트까지 지원해요\. 날짜를 하나 선택하거나 맞춤 조건을 줄여 주세요/); assert.equal(filtered().length, before, "초과 조건으로 목록 요청 없음");
  await press(day(M + "-03")); assert.deepEqual(query(filtered().at(-1)).dates, [M + "-03"]); assert.doesNotMatch(text(), /4,096바이트/);
});
test("캘린더 실패와 목록 실패를 구분, 실패를 0건으로 표시하지 않음", async () => {
  calReply = () => json(500, {}); await view("캘린더형");
  assert.match(text(), /월별 모집 현황을 조회하지 못했어요/); assert.doesNotMatch(text(), /이달 조건에 맞는 공고 0건/); assert.match(text(), /조회한 모집 공고 1건/, "목록은 별도 표시");
  calReply = q => ok(calendar(q.month[0], { 3: 2 }, 2)); listReply = () => json(500, {}); await press(btn("월별 현황 다시 조회")); await press($('[aria-label="목록 새로고침"]'));
  assert.match(text(), /이달 조건에 맞는 공고 2건/); assert.match(text(), /조회한 모집 공고 —건/); assert.doesNotMatch(text(), /조건에 맞는 모집 공고가 없어요/);
});
test("잘못된 캘린더 응답은 오류, 날짜 버튼 없음", async () => {
  calReply = q => ok({ ...calendar(q.month[0]), days: [] }); await view("캘린더형");
  assert.match(text(), /월별 모집 현황 응답을 확인하지 못했어요/); assert.equal(day(M + "-01"), null);
});
test("늦은 이전 달 응답은 현재 달에 반영하지 않음", async () => {
  const late = lateIgnoringAbort(); calReply = q => q.month[0] === M ? (() => late.promise) : ok(calendar(q.month[0], { 9: 4 }, 4));
  await view("캘린더형"); await press($('[aria-label="다음 달"]')); assert.match(text(), /이달 조건에 맞는 공고 4건/);
  late.resolve(json(200, calendar(M, { 3: 9 }, 9))); await settle(); assert.match(text(), /이달 조건에 맞는 공고 4건/); assert.doesNotMatch(text(), /9건/);
});
test("늦은 이전 지역 목록 응답은 현재 지역 결과에 반영하지 않음", async () => {
  const late = lateIgnoringAbort(); listReply = q => q.regions?.[0] === "41" ? (() => late.promise) : ok(page(q.regions ? [8] : [1, 2, 3], { page: 0 }));
  await tab("지역별 일자리"); await choose(0, "41"); await choose(0, "11"); assert.deepEqual(cards(), ["[가상] 공고 8"]);
  late.resolve(json(200, page([99]))); await settle(); assert.deepEqual(cards(), ["[가상] 공고 8"]);
});
test("blur: 일반 공고 유지·찜 잠금, focus 뒤 같은 근로자 자동 확인·복구", async () => {
  const before=cards();await fire("blur"); assert.deepEqual(cards(), before); assert.doesNotMatch(text(), /창으로 돌아오면 로그인 상태를 자동 확인/);
  assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>b.disabled));
  assert.equal(btn("로그인 상태 확인"),undefined,"창 이탈은 오류나 수동 확인 단계가 아님");
  const me = fx.calls.filter(c => c.url === ME).length; await fire("focus"); assert.ok(fx.calls.filter(c => c.url === ME).length > me, "복귀 재확인");
  assert.deepEqual(cards(), ["[가상] 공고 1", "[가상] 공고 2", "[가상] 공고 3"]);
});
for (const [l, leave, back] of [["pagehide", () => fire("pagehide"), () => fire("pageshow")], ["탭 숨김", async () => { visibility = "hidden"; await fire("visibilitychange", document); }, async () => { visibility = "visible"; await fire("visibilitychange", document); }]])
  test(l + ": 숨김 뒤 복귀하면 재확인 후 복원", async () => { await tab("맞춤 일자리"); await leave(); assert.deepEqual(cards(), []); await back(); assert.deepEqual(cards(), ["[가상] 공고 5", "[가상] 공고 4"]); });
for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: WORKER.id + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }]])
  test("복귀에서 " + l + " → 공고·달력 숨김, 로그인 상태 확인", async () => {
    await tab("맞춤 일자리");await view("캘린더형"); await fire("blur"); session = who; await fire("focus");
    assert.deepEqual(cards(), []); assert.equal(day(M + "-03"), null); await press(btn("로그인 상태 확인")); assert.equal(checks, 1);
  });
test("캘린더 응답 대기 중 blur → 늦은 응답은 표시되지 않고, 복귀 뒤 다시 조회", async () => {
  const d = deferred(); calReply = q => () => d.promise; await tab("맞춤 일자리"); await view("캘린더형"); const n = cals(fx).length;
  await fire("blur"); calReply = q => ok(calendar(q.month[0], { 3: 2 }, 3)); d.resolve(json(200, calendar(M, { 3: 1 }, 1))); await settle();
  await fire("focus"); assert.ok(cals(fx).length > n); assert.match(text(), /이달 조건에 맞는 공고 3건/);
});

test("[회귀 H-2] 이탈 없는 focus의 확인 대기·500은 기존 홈 카드를 유지",async()=>{
 const before=cards(),gate=deferred();fx.always("GET",ME,()=>gate.promise.then(()=>json(500,{})));
 await fire("focus");assert.deepEqual(cards(),before);
 gate.resolve();await settle();assert.deepEqual(cards(),before);assert.match(text(),/로그인 상태를 확인하지 못했어요/);
 fx.always("GET",ME,()=>json(200,WORKER));await fire("focus");assert.deepEqual(cards(),before);assert.doesNotMatch(text(),/로그인 상태를 확인하지 못했어요/);
});
for(const [label,reply] of [["401",()=>json(401,{})],["403",()=>json(403,{})],["다른 회원",()=>json(200,{...WORKER,id:WORKER.id+1})]])test("[회귀 H-2] 이탈 없는 focus라도 "+label+"가 확인되면 홈 정보 숨김",async()=>{
 fx.always("GET",ME,reply);await fire("focus");assert.deepEqual(cards(),[]);
});
test("[회귀 H-2] 배경 확인 중 실제 blur가 오면 늦은 성공은 조작 잠금을 풀지 않음",async()=>{
 const late=lateIgnoringAbort();fx.on("GET",ME,late.promise);await fire("focus");
 await fire("blur");const visible=cards();assert.equal(visible.length,3);late.resolve(json(200,WORKER));await settle();assert.deepEqual(cards(),visible);assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>b.disabled));
 await fire("focus");assert.equal(cards().length,3);
});

test("[회귀 H-1R] 홈 분류·보기 전환에도 새로고침은 툴바 아이콘 하나만 유지",async()=>{
 for(const category of ["전체 일자리","맞춤 일자리","지역별 일자리"]){
  await tab(category);
  for(const kind of ["목록형","캘린더형"]){
   await view(kind);
   assert.equal(container.querySelectorAll('button[aria-label="목록 새로고침"]').length,1,category+" "+kind);
   assert.equal([...container.querySelectorAll(".farm-query-pages button")].some(b=>b.textContent.includes("목록 새로고침")),false,"하단 중복 새로고침 없음");
   assert.ok(container.querySelector(".farm-home-list-toolbar .farm-home-refresh"));
  }
 }
});

test("[회귀 PR142-2] 캘린더 날짜 선택 → 목록은 날짜 조건·날짜 문구 제거, 달력 복귀도 선택 해제",async()=>{
 await tab("맞춤 일자리");await view("캘린더형");await press(day(M+"-03"));
 assert.deepEqual(query(filtered().at(-1)).dates,[M+"-03"]);
 assert.match($(".farm-home-results").textContent,new RegExp(M+"-03"));
 await view("목록형");
 const q=query(filtered().at(-1));
 assert.deepEqual(q,{page:["0"],size:["20"],regions:["41500"],cropCodes:["FT01010100010100"],workGroupIds:["OPEN_FIELD_HARVEST"]});
 assert.doesNotMatch($(".farm-home-results").textContent,new RegExp(M+"-03"));
 await view("캘린더형");
 assert.equal(container.querySelector('[aria-pressed="true"][aria-label*="모집 공고"]'),null);
 assert.deepEqual(query(filtered().at(-1)).dates,daysOf(M));
});

test("[복귀 회귀] 지연된 자동 확인 중 일반 공고 유지, 찜은 성공 후에만 해제",async()=>{
 const before=cards();await fire("blur");const gate=deferred();
 fx.on("GET",ME,()=>gate.promise);await fire("focus");
 assert.deepEqual(cards(),before);assert.match(text(),/로그인 상태를 확인하고 있어요/);
 assert.equal(btn("로그인 상태 확인"),undefined);
 assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>b.disabled));
 gate.resolve(json(200,WORKER));await settle();
 assert.deepEqual(cards(),before);assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>!b.disabled));
});
test("[복귀 회귀] 복귀 확인 500은 일반 목록 유지·조작 잠금, 다음 focus 성공 시 자동 복구",async()=>{
 const before=cards();await fire("blur");fx.on("GET",ME,json(500,{}));await fire("focus");
 assert.deepEqual(cards(),before);assert.ok(container.querySelector('[role="alert"]'));assert.ok(btn("로그인 상태 확인"));
 assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>b.disabled));
 await fire("focus");assert.deepEqual(cards(),before);assert.ok([...container.querySelectorAll(".farm-job-list-actions button")].every(b=>!b.disabled));
});
test("[복귀 회귀] 맞춤 목록·조건은 blur 중 숨기고 같은 회원 확인 후 복원",async()=>{
 await tab("맞춤 일자리");assert.deepEqual(cards(),["[가상] 공고 5","[가상] 공고 4"]);
 await fire("blur");assert.deepEqual(cards(),[]);assert.equal(text().includes("[가상] 공고 5"),false);
 await fire("focus");assert.deepEqual(cards(),["[가상] 공고 5","[가상] 공고 4"]);
});

for (const v of ["목록형", "캘린더형"])
  for (const [label, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: WORKER.id + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }]])
    test("[공개 목록 계정 보호] 전체 " + v + ": blur 뒤 " + label + " 확인 시 이전 공고 숨김", async () => {
      if (v === "캘린더형") await view(v);
      assert.ok(cards().length > 0);
      await fire("blur"); assert.ok(cards().length > 0, "이탈 중 일반 공고 유지");
      session = who; await fire("focus");
      assert.deepEqual(cards(), []); assert.equal(day(M + "-03"), null);
      assert.ok(btn("로그인 상태 확인")); await press(btn("로그인 상태 확인")); assert.equal(checks, 1);
    });
