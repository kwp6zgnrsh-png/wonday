// App.tsx 전체에서 근로자 서버 검색과 고용주 검색 지역 보완 연결을 확인한다(검증자 작성, 2026-12-03). 모든 fetch는 모의 함수다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { DETAIL_URL, detail, page, posting, range, recruitingSchedule } from "./farm-job-support.mjs";
import * as wg from "./farm-work-group-update-support.mjs";
import { CHOICE, CSRF_URL, ME_URL, OPTIONS_URL, REGION_URL, TIMEOUT, bodyOf, ok, options, putCalls, region, request, stored } from "./farm-job-server-search-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, member, reply, realFetch, meGate;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent, btn = (l, scope = container) => byText(scope, "button", l);
async function choose(el, v) { await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(3); }
async function type(el, v) { await act(async () => setInput(el, v)); await settle(3); }
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => { root.render(h(App)); }); await settle(); await press(btn(agriworkName, $(".studio-links"))); }
const nav = l => press(byText(container, ".bottom-nav button", l));
// 목록 주소는 조건마다 달라지므로 reply(URLSearchParams, call)로 답한다.
const isList = u => u.startsWith("/api/farm/job-postings?");
const lists = () => fx.calls.filter(c => isList(c.url)).map(c => new URL("http://x" + c.url).searchParams);
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([TIMEOUT, 15000]); member = WORKER; meGate = null; reply = () => ok(page([posting(1)]));
  // PR134: 검색과 함께 조회되는 찜 배경 API도 정상 응답으로 준비한다.
  fx.always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }));
  realFetch = globalThis.fetch;
  globalThis.fetch = (input, init = {}) => { const u = String(input);
    if (u.startsWith("/api/farm/me/favorites/status?")) fx.always("GET", u, () => json(200, { items: new URL("http://local" + u).searchParams.get("postingIds").split(",").map(Number).map(jobPostingId => ({ jobPostingId, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) }));
    if (isList(u)) fx.always("GET", u, call => reply(new URL("http://x" + u).searchParams, call)); return realFetch(input, init); };
  const meReply = () => member ? json(200, member) : json(401, {});
  fx.always("GET", ME_URL, () => meGate ? meGate.promise.then(meReply) : meReply()).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", OPTIONS_URL, () => ok(options())).always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); } await settle(4); clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/api/farm/") && /job-postings|job-search|\/auth\/|\/favorites(?:[/?]|$)/.test(u)), []);
  for (const s of [localStorage, sessionStorage]) for (let i = 0; i < s.length; i++) assert.ok(!(s.getItem(s.key(i)) ?? "").includes(CSRF.token));
});

describe("근로자 검색", () => {
  const form = () => $('form[aria-label="공고 서버 상세검색"]'), apply = () => press(btn("적용", form()));
  const cards = () => [...container.querySelectorAll(".farm-job-card")];
  async function toList() { await start(); await nav("일자리"); assert.ok(form()); }
  async function search(group = "OPEN_FIELD_HARVEST") { await pickSearchGroups([group]); await apply(); }
  for(const mode of ["500","pending"])test("[PR126 P2-2] 선택지 "+mode+"에도 날짜·시간·작업군이 목록 요청으로 전달",async()=>{
    const gate=deferred();fx.always("GET",OPTIONS_URL,()=>mode==="500"?json(500,{}):gate.promise);
    await toList();const f=form();await pickSearchGroups(["OPEN_FIELD_HARVEST"]);
    await type(f.querySelector("input[type=date]"),"2026-12-20");await press(btn("날짜 추가",f));
    await pickTime("시작 시간","09:00");await pickTime("종료 시간","18:00");
    const before=lists().length;await search();assert.equal(lists().length,before+1);
    const query=lists().at(-1);assert.deepEqual(query.getAll("workGroupIds"),["OPEN_FIELD_HARVEST"]);
    assert.deepEqual(query.getAll("dates"),["2026-12-20"]);assert.equal(query.get("startTime"),"09:00");assert.equal(query.get("endTime"),"18:00");assert.equal(query.get("workGroupIds"),"OPEN_FIELD_HARVEST");
    if(mode==="pending"){gate.resolve(ok(options()));await settle();}
  });
  test("지역·작업군 적용 → 선택한 조건으로 첫 페이지 요청 1회, 응답을 화면에서 다시 거르지 않음", async () => {
    await toList(); const n = lists().length; reply = () => ok(page([posting(7, { title: "[가상] 제목에 검색어 없음", workLocation: "부산광역시 어딘가" })]));
    await choose(form().querySelectorAll("select")[0], "41"); await press(btn("지역 추가", form())); await search();
    assert.equal(lists().length, n + 1); const s = lists().at(-1); assert.deepEqual(s.getAll("regions"), ["41"]); assert.equal(s.get("workGroupIds"), "OPEN_FIELD_HARVEST"); assert.equal(s.get("page"), "0"); assert.equal(cards().length, 1); assert.match(cards()[0].textContent, /제목에 검색어 없음/);
  });
  test("상세검색과 지역 지도는 각각 표시하고 메뉴 모두 활성", async () => { await toList(); const modes = [...container.querySelectorAll(".farm-browse-modes button")]; assert.deepEqual(modes.filter(b => b.disabled).map(b => b.textContent), []); await press(modes.find(b => b.textContent === "지역별 일자리")); assert.equal(form(), null); assert.ok(container.querySelector('svg[aria-label="경기도 시·군 선택 지도"]')); assert.equal(lists().at(-1).get("regions"), "41"); });
  test("2페이지까지 본 뒤 조건 변경 → 1페이지부터, 이전 카드 즉시 사라짐", async () => {
    reply = s => ok(s.get("page") === "1" ? page([posting(21)], { page: 1 }) : page(range(1, 20), { hasNext: true })); await toList(); await press(btn("다음 공고 불러오기"));
    const d = deferred(); reply = () => d.promise; await search(); assert.equal(cards().length, 0); assert.equal(lists().at(-1).get("page"), "0"); d.resolve(ok(page([posting(50)]))); await settle(); assert.equal(cards().length, 1);
  });
  test("자동으로 다음 페이지를 모으지 않고, 다음 페이지도 같은 조건", async () => { reply = s => ok(s.get("page") === "1" ? page(range(21, 22), { page: 1, hasNext: true }) : page(range(1, 20), { hasNext: true })); await toList(); await search(); const n = lists().length; await press(btn("다음 공고 불러오기")); assert.equal(lists().length, n + 1); assert.equal(lists().at(-1).get("workGroupIds"), "OPEN_FIELD_HARVEST"); assert.equal(lists().at(-1).get("page"), "1"); });
  test("늦은 이전 조건 응답이 새 결과를 덮지 않음", async () => { await toList(); const late = lateIgnoringAbort(); reply = s => s.get("workGroupIds") === "OPEN_FIELD_HARVEST" ? late.promise : ok(page([posting(9)])); await search(); await search("FACILITY_HARVEST"); late.resolve(ok(page([posting(1)]))); await settle(); assert.match(cards()[0].textContent, /공고 9/); assert.equal(cards().length, 1); });
  test("날짜 조건 → 카드에 일치 날짜, 상세는 전체 일정", async () => {
    await toList(); reply = () => ok(page([posting(1, { recruitingWorkDates: ["2026-12-09"], recruitingSchedules: [recruitingSchedule(12, "2026-12-09")] })])); await type(form().querySelector("input[type=date]"), "2026-12-09"); await press(btn("날짜 추가", form())); await apply();
    assert.match(cards()[0].textContent, /검색 조건에 맞는 근무일: 2026\.12\.09 · 전체 일정은 상세에서 확인/); assert.doesNotMatch(cards()[0].textContent, /12\.07/);
    fx.always("GET", DETAIL_URL(1), () => ok(detail(1))); await press(cards()[0].querySelector(".farm-job-open, button") ?? cards()[0]); assert.equal(container.querySelectorAll(".farm-server-date").length, 2);
  });
  test("날짜·시간 조건이 없으면 '조건에 맞는'이라고 쓰지 않음", async () => { await toList(); await search(); assert.match(cards()[0].textContent, /모집 근무일: 2026\.12\.07 · 2026\.12\.09/); });
  test("조건 초기화 → 조건 없는 첫 페이지", async () => { await toList(); await search(); await press(btn("초기화",form().querySelector(".farm-search-summary-toolbar"))); assert.equal(lists().at(-1).toString(), "page=0&size=20"); });
  test("서버 400 → 오류 표시, 이전 카드 없음", async () => { await toList(); reply = () => json(400, { code: "INVALID_SEARCH" }); await search(); assert.equal(cards().length, 0); assert.ok($("[role=alert]")); });
  test("홈으로 가면 검색 없는 목록, 돌아오면 적용했던 조건", async () => { await toList(); await search(); await nav("홈"); assert.equal(lists().at(-1).has("workGroupIds"), false); await nav("일자리"); assert.equal(lists().at(-1).get("workGroupIds"), "OPEN_FIELD_HARVEST"); assert.ok(form().querySelector(".farm-search-work-groups input:checked")); });
  test("다른 회원으로 바뀌면 이전 조건·결과가 남지 않음", async () => { await toList(); reply = () => ok(page([posting(1, { title: "[가상] 이전 회원 결과" })])); await search(); member = { ...WORKER, id: 1002, name: "다른 근로자" }; reply = () => ok(page([posting(2)])); const n = lists().length; reply = () => json(401, {}); await press([...container.querySelectorAll("button")].find(b => /새로고침/.test(b.textContent + (b.getAttribute("aria-label") ?? "")))); assert.doesNotMatch(text(), /이전 회원 결과/); reply = () => ok(page([posting(2)])); await press(byText(container, "[role=alert] button", "로그인 상태 다시 확인")); await settle(30); assert.doesNotMatch(text(), /이전 회원 결과/); assert.ok(lists().length > n); assert.equal(lists().at(-1).has("workGroupIds"), false, "새 회원 요청에 이전 작업군 없음"); if (!form()) await nav("일자리"); assert.equal(form().querySelector(".farm-search-work-groups input:checked"), null); });
  test("검색 조건·결과가 주소창에 남지 않음", async () => { await toList(); await search(); assert.ok(!decodeURIComponent(location.href).includes("OPEN_FIELD_HARVEST")); });
});

// 등록된 검색 지역이 있는 공고는 보완 UI 없이 현황을 표시한다.
test("공고 상세는 검색 지역 편집 없이 날짜·인원 현황을 먼저 보여주며 지역 조회/저장 요청을 하지 않는다",async()=>{
  member=EMPLOYER;fx.always("GET",wg.MINE_URL,()=>json(200,wg.mine(wg.posting({provinceCode:"41",districtCode:"41500"}))));
  await start();await nav("내 공고");await press($(".farm-management-farms button"));
  await press(byText(container,".farm-job-card","[가상] 사과 수확"));
  assert.equal(container.querySelector(".farm-posting-region"),null);
  assert.equal(container.querySelector('[aria-label="날짜별 모집 현황"] > .farm-employer-schedule')?.querySelectorAll('.farm-employer-counts > div').length,4);
  assert.equal(fx.calls.filter(call=>call.url.includes("/search-region")).length,0);
  assert.deepEqual(putCalls(fx),[]);
});

// PR #126 P2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("P2 재검증 보강", () => {
  const form = () => $('form[aria-label="공고 서버 상세검색"]'), apply = () => press(btn("적용", form()));
  async function toList() { await start(); await nav("일자리"); assert.ok(form()); }
  async function addDates(n) { for (let i = 0; i < n; i++) { await type(form().querySelector("input[type=date]"), new Date(Date.UTC(2026, 0, i + 1)).toISOString().slice(0, 10)); await press(btn("날짜 추가", form())); } }
  test("[P2-1 보강] 초과 조건은 인증·목록 요청 없이 이전 목록 유지, 줄이면 요청 1회", async () => {
    await toList(); fx.always("GET", OPTIONS_URL, () => json(500, {}));
    await addDates(238); await pickSearchGroups(["OPEN_FIELD_HARVEST", "FACILITY_HARVEST", "OPEN_FIELD_TRANSPLANTING"]); const n = fx.calls.length, l = lists().length, cards = container.querySelectorAll(".farm-job-card").length;
    await apply(); assert.equal(fx.calls.length, n); assert.equal(lists().length, l); assert.match(form().textContent, /검색 조건이 너무 많아요/); assert.equal(form().querySelectorAll(".farm-search-work-groups input:checked").length, 3); assert.equal(container.querySelectorAll(".farm-job-card").length, cards);
    await pickSearchGroups([]); await apply(); assert.equal(lists().length, l + 1); assert.equal(lists().at(-1).getAll("dates").length, 238);
  });
  test("[P2-2 보강] 선택지 500 → 검색 뒤 다음 페이지도 같은 조건 유지", async () => {
    fx.always("GET", OPTIONS_URL, () => json(500, {})); reply = p => ok(page(range(Number(p.get("page")) * 20 + 1, Number(p.get("page")) * 20 + 20), { page: Number(p.get("page")), hasNext: true }));
    await toList(); await pickSearchGroups(["OPEN_FIELD_HARVEST"]); await apply(); const more = [...container.querySelectorAll("button")].find(b => /다음|더 보기|더보기/.test(b.textContent) && !b.disabled); assert.ok(more, "다음 페이지 버튼"); await press(more);
    assert.equal(lists().at(-1).get("page"), "1"); assert.equal(lists().at(-1).get("workGroupIds"), "OPEN_FIELD_HARVEST");
  });
  for (const [l, who] of [["로그아웃", null], ["다른 회원", { ...WORKER, id: 1002, name: "다른 회원" }], ["고용주", EMPLOYER]]) test("[P2-2 보강] 선택지 실패 상태에서 검색 중 " + l + " → 검색 결과를 보이지 않음", async () => { fx.always("GET", OPTIONS_URL, () => json(500, {})); await toList(); reply = () => ok(page([posting(9, { title: "[가상] 새 결과" })])); member = who; await pickSearchGroups(["OPEN_FIELD_HARVEST"]); await apply(); assert.doesNotMatch(text(), /새 결과/); });
  test("[P2-2 보강] 세션 만료가 확인된 선택지 → 검색 요청 없음", async () => { fx.always("GET", OPTIONS_URL, () => json(401, {})); await toList(); const n = lists().length; assert.ok(btn("적용", form()).disabled); await act(async () => { form().dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle(); assert.equal(lists().length, n); });
});

async function pickTime(label,value){
 const picker=container.querySelector('summary[aria-label="'+label+' 선택"]').parentElement;
 picker.open=true;await press([...picker.querySelectorAll('button')].find(b=>b.textContent===value));
}
async function pickSearchGroups(codes){
 const labels=[...container.querySelectorAll('.farm-search-work-groups label')];
 const names={OPEN_FIELD_HARVEST:'노지 수확',FACILITY_HARVEST:'시설 수확',OPEN_FIELD_TRANSPLANTING:'노지 정식'};
 for(const label of labels){const box=label.querySelector('input');const want=codes.some(c=>names[c]===label.textContent);if(box.checked!==want)await press(box);}
}
async function pickSearchCrops(codes){
 for(const code of codes){const crop=options().crops.find(c=>c.code===code);assert.ok(crop);await type(container.querySelector('input[aria-label="품목 찾기"]'),crop.name);const label=[...container.querySelectorAll('.farm-crop-detail-options label')].find(l=>l.textContent===crop.name);assert.ok(label);if(!label.querySelector('input').checked)await press(label.querySelector('input'));}
}

describe("고용주 검색 지역 보완", () => {
  let mine;
  const panel = () => $(".farm-posting-region"), ptext = () => panel()?.textContent ?? "", dialog = () => $("[role=dialog]"), trigger = () => btn("검색 지역 확인·보완", panel());
  async function toDetail() { await start(); await toDetailAgain(); }
  async function toDetailAgain() { await nav("내 공고"); await press($(".farm-management-farms button")); await press(byText(container, ".farm-job-card", "[가상] 사과 수확")); assert.ok(panel()); }
  async function toConfirm(v = region()) { fx.on("GET", REGION_URL(), ok(v)); await press(trigger()); await choose(dialog().querySelector("[name=provinceCode]"), "41"); await choose(dialog().querySelector("[name=districtCode]"), "41500"); await press(dialog().querySelector("input[type=checkbox]")); await press(btn("저장 내용 확인", dialog())); }
  const onPut = r => fx.on("PUT", REGION_URL(), r), save = () => press(btn("검색 지역 저장", dialog()));
  const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
  async function inflight(late = false) { await toDetail(); await toConfirm(); const d = late ? lateIgnoringAbort() : deferred(); onPut(d.promise); await save(); await waitPut(1); return d; }
  const mines = () => fx.calls.filter(c => c.url === wg.MINE_URL).length;
  beforeEach(() => { member = EMPLOYER; mine = () => json(200, wg.mine()); fx.always("GET", wg.MINE_URL, () => mine()); });
  test("상세 → 보완 저장 → 공고 재조회 1회, 성공 안내 유지", async () => { await toDetail(); await toConfirm(); onPut(ok(stored())); const n = mines(); await save(); assert.deepEqual(bodyOf(putCalls(fx)[0]), request(CHOICE, 0)); assert.equal(mines(), n + 1); assert.match(ptext(), /저장했어요/); assert.ok(!dialog()); });
  test("저장 성공 뒤 공고 재조회가 실패해도 저장 성공은 유지", async () => { await toDetail(); await toConfirm(); onPut(() => { mine = () => json(500, {}); return ok(stored()); }); await save(); mine = () => json(200, wg.mine()); const r = btn("내 공고 다시 조회") ?? btn("다시 조회") ?? btn("내 공고 새로고침"); if (!panel()) await press(r); assert.match(ptext(), /저장했어요/); });
  test("저장 중 다른 공고 변경 버튼 잠금, 끝나면 해제", async () => { const d = await inflight(); await press(btn("입력창 닫기", dialog())); const b = () => btn("작업군 수정", $(".farm-work-group-update")); assert.ok(b().disabled); d.resolve(ok(stored())); await settle(); assert.ok(!b().disabled); });
  test("저장 중 공고 재조회·세션 확인 대기 → PUT 유지, 성공", async () => { const d = await inflight(); await press(btn("입력창 닫기", dialog())); await press(btn("내 공고 새로고침")); meGate = deferred(); await windowEvent("focus"); assert.ok(!putCalls(fx)[0].signal.aborted); const g = meGate; meGate = null; g.resolve(); await settle(); d.resolve(ok(stored())); await settle(); assert.match(ptext(), /저장했어요/); assert.ok(!dialog()); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 2003 }], ["같은 ID 근로자", { ...WORKER, id: EMPLOYER.id }], ["로그아웃", null]]) test("저장 중 " + l + " → 중단·숨김, 같은 고용주 복구 뒤 미확정·자동 PUT과 창 없음", async () => {
    const d = await inflight(true); member = who; await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); assert.doesNotMatch(ptext(), /저장했어요|미확정/); assert.ok(!dialog());
    member = EMPLOYER; await windowEvent("focus"); const b = btn("로그인 상태 확인"); if (b) await press(b); await settle(30); if (!panel()) await toDetailAgain();
    assert.equal(putCalls(fx).length, 1); assert.ok(!dialog()); assert.match(ptext(), /미확정/); assert.doesNotMatch(ptext(), /저장했어요/);
  });
  test("저장 401 → 로그인 확인 → 같은 고용주 복구, 초안은 남고 PUT·창 자동 실행 없음", async () => { await toDetail(); await toConfirm(); onPut(json(401, {})); await save(); assert.ok(!dialog()); await press(btn("로그인 상태 확인")); if (!panel()) await toDetailAgain(); assert.equal(putCalls(fx).length, 1); assert.ok(!dialog()); fx.on("GET", REGION_URL(), ok(region())); await press(btn("최신 검색 지역과 비교", panel()) ?? trigger()); assert.equal(dialog().querySelector("[name=districtCode]").value, "41500"); });
  test("화면 이탈 → 중단, 돌아오면 미확정", async () => { await inflight(true); await press(btn("입력창 닫기", dialog())); await nav("내 공고"); assert.ok(putCalls(fx)[0].signal.aborted); await toDetailAgain(); assert.match(ptext(), /미확정/); assert.equal(putCalls(fx).length, 1); });
  test("pagehide → 중단·창 닫힘, 복귀 뒤 미확정만", async () => {
    const d=await inflight(true); await windowEvent("pagehide"); assert.ok(putCalls(fx)[0].signal.aborted);
    d.resolve(ok(stored())); await settle();
    await act(async()=>{const e=new window.Event("pageshow");Object.defineProperty(e,"persisted",{value:true});window.dispatchEvent(e);});
    await settle(30); assert.ok(!dialog()); assert.match(ptext(),/미확정/); assert.doesNotMatch(ptext(),/저장했어요/);
  });
  test("[PR158 CI] blur 중 승인된 PUT 유지·개인정보 숨김, 같은 고용주 복귀 후 최초 성공 표시", async () => {
    const d=await inflight(true), original=putCalls(fx)[0]; await windowEvent("blur");
    assert.equal(original.signal.aborted,false); assert.ok(!dialog()); assert.doesNotMatch(ptext(),/최근 저장 응답|41500|이천시/);
    const gate=deferred(); meGate=gate; await windowEvent("focus");
    assert.equal(original.signal.aborted,false); assert.ok(!dialog()); assert.equal(putCalls(fx).length,1);
    meGate=null; gate.resolve(); await settle(30); d.resolve(ok(stored())); await settle(30);
    assert.match(ptext(),/저장했어요/); assert.ok(!dialog()); assert.equal(putCalls(fx).length,1);
    assert.equal(putCalls(fx)[0].init.body,original.init.body);
  });
  test("[PR158 CI] 저장 전 확인창의 blur는 초안을 복구하고 재동의 전 새 PUT 없음", async () => {
    await toDetail(); await toConfirm(); await windowEvent("blur"); assert.ok(!dialog());
    const gate=deferred(); meGate=gate; await windowEvent("focus"); assert.ok(!dialog()); assert.equal(putCalls(fx).length,0);
    meGate=null; gate.resolve(); await settle(30);
    assert.ok(dialog()); assert.equal(dialog().querySelector("[name=districtCode]").value,CHOICE.districtCode);
    assert.equal(dialog().querySelector("input[type=checkbox]").checked,false);
    assert.equal(btn("저장 내용 확인",dialog()).disabled,true); assert.equal(putCalls(fx).length,0);
  });
  test("[PR158 CI] blur 뒤 통신 결과 미확정도 최초 본문 유지·자동 PUT 없이 사용자 재확인", async () => {
    const d=await inflight(true), original=putCalls(fx)[0]; await windowEvent("blur");
    assert.equal(original.signal.aborted,false); d.resolve(json(503,{})); await settle();
    assert.doesNotMatch(ptext(),/미확정|최근 저장 응답/); await windowEvent("focus"); await settle(30);
    assert.ok(dialog()); assert.match(ptext(),/미확정/); assert.equal(putCalls(fx).length,1);
    onPut(ok(stored())); await press(btn("같은 요청으로 검색 지역 결과 확인",dialog()));
    assert.equal(putCalls(fx).length,2); assert.equal(putCalls(fx)[1].init.body,original.init.body);
    assert.match(ptext(),/저장했어요/);
  });
  test("409 뒤 '최신 검색 지역과 비교' 조회 중 작업군 수정 창을 열어도 창은 하나", async () => { await toDetail(); await toConfirm(); onPut(json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" })); await save(); await press(btn("돌아가기", dialog())); const d = deferred(); fx.on("GET", REGION_URL(), d.promise); await press(btn("최신 검색 지역과 비교", panel())); const b = btn("작업군 수정", $(".farm-work-group-update")); if (!b.disabled) await press(b); d.resolve(ok(region())); await settle(); const n = container.querySelectorAll("[role=dialog]").length; assert.ok(n <= 1, "열린 창 " + n + "개"); });
  test("근로자 화면에는 보완 패널이 없음", async () => { member = WORKER; await start(); await nav("일자리"); assert.ok(!panel()); assert.ok(!fx.calls.some(c => c.url.includes("search-region"))); });

  // D-2 재검증 보강(검증자 작성, 2026-12-03). 실제 App에서 어느 쪽이 먼저 준비되든 창은 정확히 하나다.
  for (const [l, reply] of [["409", () => json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" })], ["미확정", () => json(503, {})]]) for (const first of ["비교", "작업군"]) test(`[D-2 보강] ${l} 뒤 ${first} 먼저 준비 → 창은 정확히 하나, 닫은 뒤 다른 쪽도 열림`, async () => {
    await toDetail(); await toConfirm(); onPut(reply()); await save(); await press(btn("돌아가기", dialog()));
    const d = deferred(), wgBtn = () => btn("작업군 수정", $(".farm-work-group-update")), cmp = () => btn("최신 검색 지역과 비교", panel()), n = () => container.querySelectorAll("[role=dialog]").length;
    const esc = async () => { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: "Escape", bubbles: true, cancelable: true })); }); await settle(); };
    if (first === "비교") { fx.on("GET", REGION_URL(), d.promise); await press(cmp()); if (!wgBtn().disabled) await press(wgBtn()); d.resolve(ok(region())); }
    else { mine = () => d.promise; await press(wgBtn()); mine = () => json(200, wg.mine()); const c = fx.calls.filter(x => x.url === REGION_URL()).length; await press(cmp()); assert.equal(fx.calls.filter(x => x.url === REGION_URL()).length, c, "비교 조회를 시작하지 않음"); d.resolve(json(200, wg.mine())); }
    await settle(30); assert.equal(n(), 1); await esc(); assert.equal(n(), 0);
    if (first === "비교") await press(wgBtn()); else { fx.on("GET", REGION_URL(), ok(region())); await press(cmp()); }
    assert.equal(n(), 1); await esc(); assert.equal(n(), 0); assert.equal(putCalls(fx).length, 1);
  });

  // D-4 재검증 보강(검증자 작성, 2026-12-03).
  for (const [l, v] of [["200", () => ok(stored("41110", 3))], ["500", () => json(500, {})]]) test("[D-4 보강] 실제 App: 409 → 비교 조회 중 선택 변경 → " + l + " 뒤 마지막 선택, PUT 추가 없음", async () => { await toDetail(); await toConfirm(); onPut(json(409, { code: "SEARCH_REGION_VERSION_CONFLICT" })); await save(); const d = deferred(); fx.on("GET", REGION_URL(), d.promise); await press(btn("최신 검색 지역과 비교", dialog())); await choose(dialog().querySelector("[name=districtCode]"), "41111"); d.resolve(v()); await settle(); assert.equal(dialog().querySelector("[name=districtCode]").value, "41111"); assert.ok(btn("저장 내용 확인", dialog()).disabled); assert.equal(putCalls(fx).length, 1); });
});


 test("누락 지역 보완 저장 뒤 재조회한 코드는 보완 UI를 닫고 근로자 시군 검색에 사용된다",async()=>{
 member=EMPLOYER;let saved=false;
 fx.always("GET",wg.MINE_URL,()=>ok(wg.mine(wg.posting({provinceCode:saved?"41":null,districtCode:saved?"41500":null}))));
 fx.on("GET",REGION_URL(),ok(region()));fx.on("PUT",REGION_URL(),()=>{saved=true;return ok(stored())});
 await start();await nav("내 공고");await press($(".farm-management-farms button"));await press(byText(container,".farm-job-card","[가상] 사과 수확"));
 assert.ok($(".farm-posting-region"));await press(btn("검색 지역 확인·보완",$(".farm-posting-region")));
 let d=$("[role=dialog]");await choose(d.querySelector('[name=provinceCode]'),"41");await choose(d.querySelector('[name=districtCode]'),"41500");await press(d.querySelector('input[type=checkbox]'));await press(btn("저장 내용 확인",d));await press(btn("검색 지역 저장",$("[role=dialog]")));
 assert.equal(saved,true);assert.deepEqual(bodyOf(putCalls(fx)[0]),request(CHOICE,0));assert.equal($(".farm-posting-region"),null);
 await act(async()=>root.unmount());container.remove();root=null;member=WORKER;await start();await nav("일자리");const f=$('form[aria-label="공고 서버 상세검색"]');await choose(f.querySelectorAll('select')[0],"41");await choose(f.querySelectorAll('select')[1],"41500");await press(btn("지역 추가",f));await press(btn("적용",f));assert.equal(lists().at(-1).get("regions"),"41500");
 });
