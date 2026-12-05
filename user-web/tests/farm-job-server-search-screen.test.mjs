// 검색 조건 화면·등록 지역 확인·검색 지역 보완 창 화면 단위 테스트(검증자 작성, 2026-12-03). React/jsdom + 모의 fetch.
// 작업군 수정 패널을 함께 그려 두 창이 겹치지 않는지 본다. 실제 브라우저·서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import * as wg from "./farm-work-group-update-support.mjs";
import { ADDRESS, CHOICE, CSRF_URL, ID, ME_URL, OPTIONS_URL, OTHER, POSTING, REGION_URL, TIMEOUT, bodyOf, flow, ok, options, putCalls, region, request, stored } from "./farm-job-server-search-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const C = "/src/domains/farm/components/";
const { default: Controls } = await vite.ssrLoadModule(C + "FarmServerSearchControls.tsx");
const { default: CreateRegion } = await vite.ssrLoadModule(C + "FarmCreateSearchRegion.tsx");
const { default: Panel } = await vite.ssrLoadModule(C + "FarmPostingRegionPanel.tsx");
const { default: GroupPanel } = await vite.ssrLoadModule(C + "FarmWorkGroupUpdatePanel.tsx");
const { useFarmPostingRegion } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmPostingRegion.ts");
const { useFarmWorkGroupUpdate } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkGroupUpdate.ts");
const { farmEmployerModalOwners } = await vite.ssrLoadModule("/src/domains/farm/model/farmEmployerModalOwners.ts");
const { emptyServerSearch: empty } = await vite.ssrLoadModule("/src/domains/farm/model/farmServerSearch.ts");
const { workGroupName } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
let fx, clock, logs, root, container, member, visibility, optionsReply;
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function draw(el) { if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); } await act(async () => { root.render(el); }); await settle(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
async function type(el, v) { await act(async () => setInput(el, v)); await settle(3); }
async function choose(el, v) { await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(3); }
async function multi(el, values) { await act(async () => { for (const o of el.options) o.selected = values.includes(o.value); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(3); }
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function key(k, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: k, shiftKey, bubbles: true, cancelable: true })); }); await settle(3); }
const $ = s => container.querySelector(s), btn = (label, scope = container) => byText(scope, "button", label);
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([TIMEOUT, 15000]); logs = captureConsole(); member = EMPLOYER; visibility = "visible"; optionsReply = () => ok(options()); localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", OPTIONS_URL, () => optionsReply());
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); } await settle(4);
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.ok(!farmEmployerModalOwners.has(document), "창 소유권 정리"); assert.equal(document.querySelectorAll("[inert]").length, 0);
  assert.equal(localStorage.length + sessionStorage.length, 0); assert.ok(!logs.lines.some(l => l.includes(CSRF.token)));
});

describe("검색 조건 화면", () => {
  let applied, checks;
  const show = (value = empty) => draw(h(Controls, { memberId: WORKER.id, applied: value, onApply: v => applied.push(v), onCheckSession: () => checks++ }));
  const tab = l => press(btn(l, $(".farm-search-panel-tabs")));
  const selects = () => [...container.querySelectorAll("select")], submit = () => press(btn("적용")), alert = () => [...container.querySelectorAll("[role=alert]")].map(e => e.textContent).join();
  beforeEach(() => { applied = []; checks = 0; member = WORKER; });
  test("여섯 조건을 골라 적용하면 코드와 정리된 검색어가 한 번 전달된다", async () => {
    await show({ ...empty, q: "  Apple APPLE  100% " }); await choose(selects()[0], "41"); await choose(selects()[1], "41500"); await press(btn("지역 추가")); await choose(selects()[0], "11"); await press(btn("지역 추가"));
    await pickSearchCrops( ["FT01010100010100"]); await pickSearchGroups( ["OPEN_FIELD_HARVEST", "FACILITY_HARVEST"]);
    for (const d of ["2026-12-21", "2026-12-20"]) { await type($("input[type=date]"), d); await press(btn("날짜 추가")); }
    await pickTime("시작 시간","09:00"); await pickTime("종료 시간","18:00");
    assert.equal(applied.length, 0, "적용 전에는 검색하지 않음"); await submit();
    assert.deepEqual(applied, [{ regions: ["11", "41500"], cropCodes: ["FT01010100010100"], workGroupIds: ["FACILITY_HARVEST", "OPEN_FIELD_HARVEST"], dates: ["2026-12-20", "2026-12-21"], startTime: "09:00", endTime: "18:00", q: "apple 100%" }]);
  });
  test("시도 전체를 추가하면 하위 선택이 정리된다", async () => { await show(); await choose(selects()[0], "41"); await choose(selects()[1], "41500"); await press(btn("지역 추가")); await choose(selects()[0], "41"); await choose(selects()[1], ""); await press(btn("지역 추가")); await submit(); assert.deepEqual(applied[0].regions, ["41"]); });
  for(const entry of ["지역 추가","직접 적용"]) test("[PR147] "+entry+" 후 삭제한 지역은 재검색에 포함되지 않음",async()=>{
    await show();await choose(selects()[0],"41");await choose(selects()[1],"41500");
    if(entry==="지역 추가")await press(btn("지역 추가"));else await submit();
    await press(btn("경기도 이천시 ×"));
    await press(btn("적용"));assert.deepEqual(applied.at(-1).regions,[]);
    await submit();assert.deepEqual(applied.at(-1).regions,[]);
    assert.equal(selects()[0].value,"");assert.equal(selects()[1].value,"");
    assert.match(container.querySelector('.farm-search-condition-summary').textContent,/근무지역 0/);
  });
  test("선택한 지역·날짜를 하나씩 뺄 수 있다", async () => { await show({ ...empty, regions: ["41500", "11"], dates: ["2026-12-20"] }); await press(btn("경기도 이천시 ×")); await press(btn("2026-12-20 ×")); await submit(); assert.deepEqual(applied[0].regions, ["11"]); assert.deepEqual(applied[0].dates, []); });
  test("조건 초기화 → 빈 조건을 바로 적용", async () => { await show({ ...empty, regions: ["41"], q: "사과" }); await press(btn("초기화", container.querySelector(".farm-search-summary-toolbar"))); assert.deepEqual(applied, [empty]); assert.equal(container.querySelector(".farm-search-input-row"), null); });
  for (const [l, v] of [["시간 역전", { startTime: "18:00", endTime: "09:00" }], ["검색어 초과", { q: "a b c d e f g h i j k" }]]) test("잘못된 조건(" + l + ") → 안내만, 적용·입력 삭제 없음", async () => { await show({ ...empty, ...v }); await submit(); assert.equal(applied.length, 0); assert.ok(alert()); if (v.q) { await submit(); assert.equal(applied.length, 0); } });
  test("탭을 바꿔도 고른 조건이 유지된다", async () => { await show(); await choose(selects()[0], "41"); await press(btn("지역 추가")); for (const t of ["품목", "작업군", "근무일·시간", "근무지역"]) await tab(t); await submit(); assert.deepEqual(applied[0].regions, ["41"]); });
  test("품목 찾기를 바꿔도 이미 고른 품목이 빠지지 않는다", async () => { await show(); await pickSearchCrops( ["FT01010100010100"]); await type($("input[aria-label='품목 찾기']"), "딸기"); await submit(); assert.deepEqual(applied[0].cropCodes, ["FT01010100010100"]); });
  test("선택지 실패 → 다시 조회, 세션 만료 → 로그인 확인", async () => { optionsReply = () => json(500, {}); await show(); assert.ok(!btn("적용").disabled); optionsReply = () => ok(options()); await press(btn("검색 선택지 다시 조회")); assert.ok(!btn("적용").disabled); await act(async () => root.unmount()); root = null; container.remove(); member = null; await show(); await press(btn("로그인 상태 확인")); assert.equal(checks, 1); });
  for (const [l, code] of [["시도", "41"], ["시군구", "41500"]]) test("적용된 " + l + " 조건이 있는데 선택지를 불러오는 중이면 undefined를 보이지 않는다", async () => { const d = deferred(); optionsReply = () => d.promise; await show({ ...empty, regions: [code] }); const during = container.textContent; d.resolve(ok(options())); await settle(); assert.doesNotMatch(during, /undefined/); assert.ok(during.includes(code), "이름 조회 전에도 선택한 지역 코드 유지"); });
  for(const kind of ["500","pending"])test("[PR126 P2-2] 선택지 "+kind+"에도 독립 조건 검색·기존 지역 보존",async()=>{
    const gate=deferred(); optionsReply=()=>kind==="500"?json(500,{}):gate.promise;
    await show({...empty,regions:["41"],q:"사과"});
    assert.ok(selects()[0].closest("fieldset").disabled);assert.ok(container.querySelector(".farm-crop-picker").closest("fieldset").disabled);
    assert.ok(!container.querySelector(".farm-search-work-groups").closest("fieldset").disabled);assert.ok(!btn("적용").disabled);
    await pickSearchGroups(["OPEN_FIELD_HARVEST"]);
    await type($("input[type=date]"),"2026-12-20");await press(btn("날짜 추가"));
    await pickTime("시작 시간","09:00");await submit();
    assert.deepEqual(applied[0].regions,["41"]);assert.deepEqual(applied[0].workGroupIds,["OPEN_FIELD_HARVEST"]);
    assert.deepEqual(applied[0].dates,["2026-12-20"]);assert.equal(applied[0].startTime,"09:00");assert.equal(applied[0].q,"사과");
    if(kind==="pending"){gate.resolve(ok(options()));await settle();}
  });
  test("[PR126 P2-1] 주소 한도 초과는 초안을 남기고 적용하지 않음, 줄인 뒤 검색 가능",async()=>{
    const dates=Array.from({length:238},(_,i)=>new Date(Date.UTC(2026,0,i+1)).toISOString().slice(0,10));
    await show({...empty,dates,q:"가".repeat(100)});await submit();
    assert.equal(applied.length,0);assert.match(alert(),/줄여/);await submit();assert.equal(applied.length,0);
    await press(btn("초기화", container.querySelector(".farm-search-summary-toolbar")));assert.deepEqual(applied,[empty]);
  });
  test("선택지 조회 실패 때도 undefined를 보이지 않는다", async () => { optionsReply = () => json(500, {}); await show({ ...empty, regions: ["41500"] }); assert.doesNotMatch(container.textContent, /undefined/); });
  test("늦은 이전 회원 선택지는 쓰지 않는다", async () => { const late = lateIgnoringAbort(); optionsReply = () => late.promise; await show(); member = { ...WORKER, id: 1002 }; optionsReply = () => ok(options({ districts: [] })); await draw(h(Controls, { memberId: 1002, applied: empty, onApply() {}, onCheckSession() {} })); late.resolve(ok(options())); await settle(); assert.equal(selects()[0].options.length, 1); });
  // D-3 재검증 보강(검증자 작성, 2026-12-03).
  for (const [l, code, safe, named] of [["시도", "41", "시·도 코드 41 전체 ×", "경기도 전체 ×"], ["시군구", "41500", "지역 코드 41500 ×", "경기도 이천시 ×"]]) {
    test(`[D-3 보강] ${l}: 조회 중 → 실패 → 다시 조회 성공까지 선택값 보존`, async () => { const d = deferred(); optionsReply = () => d.promise; await show({ ...empty, regions: [code] }); assert.ok(btn(safe)); d.resolve(json(500, {})); await settle(); assert.ok(btn(safe)); assert.doesNotMatch(container.textContent, /undefined|null/); optionsReply = () => ok(options()); await press(btn("검색 선택지 다시 조회")); assert.ok(btn(named)); assert.ok(!btn(safe)); await submit(); assert.deepEqual(applied[0].regions, [code]); });
    test(`[D-3 보강] ${l}: 조회는 성공했지만 그 지역이 목록에 없으면 코드 안내`, async () => { optionsReply = () => ok(options({ districts: [] })); await show({ ...empty, regions: [code] }); assert.ok(btn(safe)); await submit(); assert.deepEqual(applied[0].regions, [code]); });
  }
  test("[D-3 보강] 여러 지역은 코드로 서로 구분되고 순서·값이 그대로", async () => { optionsReply = () => json(500, {}); await show({ ...empty, regions: ["11", "41110", "41500"] }); assert.deepEqual([...container.querySelectorAll(".farm-active-filters button")].map(b => b.textContent), ["시·도 코드 11 전체 ×", "지역 코드 41110 ×", "지역 코드 41500 ×"]); });
});

describe("등록 화면 지역 확인", () => {
  const show = (address = ADDRESS, disabled = false) => draw(h("form", null, h(CreateRegion, { memberId: ID, address, disabled, onCheckSession() {} })));
  const data = () => new FormData($("form")), box = () => $("input[type=checkbox]"), district = () => $("select[name=districtCode]");
  test("지역을 고르고 확인해야 값이 생긴다", async () => { await show(); assert.ok(box().disabled); assert.equal(data().get("searchRegionConfirmed"), null); await choose(district(), "41500"); await press(box()); assert.deepEqual([...data()], [["provinceCode", "41"], ["districtCode", "41500"], ["searchRegionConfirmed", "yes"]]); });
  test("주소가 바뀌면 이전 선택과 확인이 풀린다", async () => { await show(); await choose(district(), "41500"); await press(box()); await show("경기도 수원시 다른로 2"); assert.equal(district().value, ""); assert.equal(box().checked, false); });
  test("지역을 다시 고르면 확인이 풀린다", async () => { await show(); await choose(district(), "41500"); await press(box()); await choose(district(), "41110"); assert.equal(box().checked, false); });
  test("목록 조회 실패 → 다시 조회", async () => { optionsReply = () => json(500, {}); await show(); assert.ok(district().disabled); optionsReply = () => ok(options()); await press(btn("지역 목록 다시 조회")); assert.ok(!district().disabled); });
  test("등록 처리 중에는 바꿀 수 없다", async () => { await show(); await choose(district(), "41500"); await show(ADDRESS, true); assert.ok(district().disabled && box().disabled); });
});

describe("검색 지역 보완 창", () => {
  let changed, source, loading;
  const groupSnapshot = wg.snapshot();
  function Harness({ memberId, source, loading }) {
    const actions = useFarmPostingRegion(memberId), group = useFarmWorkGroupUpdate(memberId);
    if (memberId === null) return null;
    const busy = actions.busy || group.busy;
    return h("main", null, h("button", { id: "outside" }, "바깥"),
      h("div", { id: "region" }, h(Panel, { memberId, postingId: POSTING, sourceLoading: loading, sourceToken: source, actions: { ...actions, busy }, onChanged: () => changed++ })),
      h("div", { id: "wg" }, h(GroupPanel, { memberId, postingId: POSTING, snapshot: groupSnapshot, sourceLoading: false, actions: { ...group, busy }, onChanged: () => {} })));
  }
  const render = (memberId = ID) => draw(h(Harness, { memberId, source, loading }));
  const panel = () => $(".farm-posting-region"), text = () => panel().textContent, dialog = () => $('[aria-label="검색 지역 확인·보완"][role=dialog]'), dialogs = () => container.querySelectorAll("[role=dialog]").length;
  const OPEN = "검색 지역 확인·보완", COMPARE = "최신 검색 지역과 비교", RETRY = "같은 요청으로 검색 지역 결과 확인";
  const get = (v = region()) => fx.on("GET", REGION_URL(), v?.jobPostingId ? ok(v) : v), onPut = r => fx.on("PUT", REGION_URL(), r);
  const trigger = () => btn(OPEN, panel());
  async function open(v) { if (!root) await render(); get(v); await press(trigger()); }
  const province = () => dialog().querySelector("[name=provinceCode]"), district = () => dialog().querySelector("[name=districtCode]"), box = () => dialog().querySelector("input[type=checkbox]");
  async function fill(c = CHOICE) { await choose(province(), c.provinceCode); await choose(district(), c.districtCode); }
  async function toConfirm(c = CHOICE, v) { await open(v); await fill(c); await press(box()); await press(btn("저장 내용 확인", dialog())); }
  const save = () => press(btn("검색 지역 저장", dialog()));
  const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
  async function inflight() { await toConfirm(); const d = deferred(); onPut(d.promise); await save(); await waitPut(1); return d; }
  async function conflict() { await toConfirm(); onPut(json(409, { code: "SEARCH_REGION_VERSION_CONFLICT", message: "SERVER-RAW" })); await save(); }
  async function unknown() { await toConfirm(); onPut(json(503, {})); await save(); }
  const shut = () => press(btn("돌아가기", dialog()));
  beforeEach(() => { changed = 0; source = {}; loading = false; });

  test("최신 조회 → 선택·확인 → 저장 내용 확인 → 저장을 거쳐야 PUT 1회, 성공 뒤 창 닫힘·재조회", async () => {
    await open(); assert.match(dialog().textContent, new RegExp(ADDRESS)); assert.match(dialog().textContent, /지역 미등록 · 버전 0/); assert.ok(btn("저장 내용 확인", dialog()).disabled);
    await fill(); assert.ok(btn("저장 내용 확인", dialog()).disabled); await press(box()); await press(btn("저장 내용 확인", dialog())); assert.equal(putCalls(fx).length, 0); assert.match(dialog().textContent, /경기도 이천시/);
    onPut(ok(stored())); await save(); assert.deepEqual(bodyOf(putCalls(fx)[0]), request()); assert.equal(dialogs(), 0); assert.equal(changed, 1); assert.match(text(), /검색 지역을 저장했어요/); assert.equal(document.activeElement, trigger());
  });
  test("저장 성공 뒤 최근 저장 응답과 성공 안내가 남는다", async () => { await toConfirm(); onPut(ok(stored())); await save(); assert.match(text(), /최근 저장 응답: /); assert.match(text(), /주소·좌표·약정 조건은 유지돼요/); });
  test("열기만 해서는 선택·확인을 대신 채우지 않음(미등록)", async () => { await open(); assert.equal(province().value, ""); assert.equal(box().checked, false); });
  test("선택을 바꾸면 확인이 풀리고 다시 확인해야 저장 가능", async () => { await open(); await fill(); await press(box()); await fill(OTHER); assert.equal(box().checked, false); assert.ok(btn("저장 내용 확인", dialog()).disabled); });
  test("목록에 없는 기존 코드는 확인할 수 없음", async () => { await open(stored("41999", 2)); assert.ok(box().disabled); });
  test("'선택 다시 확인' → PUT 없음", async () => { await toConfirm(); await press(btn("선택 다시 확인", dialog())); assert.ok(province()); assert.equal(putCalls(fx).length, 0); });
  test("저장 버튼 연속 클릭 → PUT 1회", async () => { await toConfirm(); const d = deferred(); onPut(d.promise); const b = btn("검색 지역 저장", dialog()); await act(async () => { click(b); click(b); }); await waitPut(1); d.resolve(ok(stored())); await settle(); assert.equal(putCalls(fx).length, 1); });
  test("준비 버튼 연속 클릭 → GET 1회", async () => { await render(); get(); const b = trigger(); await act(async () => { click(b); click(b); }); await settle(); assert.equal(fx.calls.filter(c => c.url === REGION_URL()).length, 1); assert.equal(dialogs(), 1); });
  test("최신 조회 실패 → 창 없음·소유권 해제", async () => { await open(json(500, {})); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); assert.ok(panel().querySelector("[role=alert]")); });
  test("409 → 초안 유지·확인 풀림·저장 잠금, 비교 실패해도 유지, 비교 성공 뒤 새 확인과 최신 버전으로만 저장", async () => {
    await conflict(); assert.equal(district().value, "41500"); assert.equal(box().checked, false); assert.doesNotMatch(dialog().textContent, /SERVER-RAW/);
    await press(box()); assert.ok(btn("저장 내용 확인", dialog()).disabled);
    get(json(500, {})); await press(btn(COMPARE, dialog())); assert.equal(district().value, "41500"); await press(box()); assert.ok(btn("저장 내용 확인", dialog()).disabled);
    get(stored("41110", 3)); await press(btn(COMPARE, dialog())); assert.equal(district().value, "41500"); assert.match(dialog().textContent, /수원시 · 버전 3/); assert.equal(box().checked, false); assert.equal(putCalls(fx).length, 1);
    await press(box()); await press(btn("저장 내용 확인", dialog())); onPut(ok(stored("41500", 4))); await save(); assert.deepEqual(bodyOf(putCalls(fx)[1]), request(CHOICE, 3));
  });
  test("창을 닫고 '최신 검색 지역과 비교'로 다시 열어도 초안이 보이고 자동 저장 없음", async () => { await conflict(); await shut(); get(stored("41110", 3)); await press(btn(COMPARE, panel())); assert.equal(district().value, "41500"); assert.equal(putCalls(fx).length, 1); await key("Escape"); assert.equal(dialogs(), 0); });
  test("미확정 → 새 저장·창 열기 잠금, 같은 본문 재확인 성공 뒤 재조회", async () => { await unknown(); assert.ok(box().disabled && province().disabled); await shut(); assert.ok(trigger().disabled); onPut(ok(stored())); await press(btn(RETRY, panel())); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); assert.equal(changed, 1); assert.doesNotMatch(text(), /미확정/); });
  test("미확정 → 열린 창에서 재확인 성공 → 이전 입력창이 저장 가능한 상태로 남지 않음", async () => { await unknown(); onPut(ok(stored())); await press(btn(RETRY, dialog())); if (dialog()) { await press(box()); assert.ok(btn("저장 내용 확인", dialog()).disabled); } assert.equal(putCalls(fx).length, 2); });
  test("미확정 → 조회에서 반영 확인 → 저장 성공 문구와 구분", async () => { await unknown(); await shut(); get(stored("41500", 1)); await press(btn(COMPARE, panel())); assert.match(container.textContent, /최초 요청의 성공 여부와 별도/); assert.doesNotMatch(text(), /최근 저장 응답|검색 지역을 저장했어요/); assert.equal(putCalls(fx).length, 1); });
  test("이전 성공 뒤 새 미확정 → 두 안내가 함께 보임", async () => { await toConfirm(); onPut(ok(stored())); await save(); await toConfirm(OTHER, stored()); onPut(new TypeError("x")); await save(); await shut(); assert.match(text(), /최근 저장 응답/); assert.match(text(), /미확정/); });

  test("Tab·Shift+Tab은 창 안에서 돌고 Escape는 닫고 초점을 되돌림", async () => { await open(); const list = [...dialog().querySelectorAll("button:not(:disabled),select:not(:disabled),input:not(:disabled)")]; list.at(-1).focus(); await key("Tab"); assert.equal(document.activeElement, list[0]); await key("Tab", true); assert.equal(document.activeElement, list.at(-1)); await act(async () => $("#outside").focus()); assert.ok(dialog().contains(document.activeElement)); await key("Escape"); assert.equal(dialogs(), 0); assert.equal(document.activeElement, trigger()); });
  test("바깥은 inert, 창 안 클릭은 닫지 않고 배경 클릭은 닫음", async () => { await open(); assert.ok($("#outside").hasAttribute("inert") && $("#wg").hasAttribute("inert")); await press(dialog()); assert.equal(dialogs(), 1); await press($(".modal-shade")); assert.equal(dialogs(), 0); });
  test("저장 중 창 닫기 → PUT 유지, 성공 안내, 창 다시 안 열림", async () => { const d = await inflight(); await press(btn("입력창 닫기", dialog())); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); assert.equal(dialogs(), 0); assert.match(text(), /저장했어요/); assert.equal(changed, 1); });
  test("저장 중 부모 재조회 → PUT 유지·성공 뒤 창 없음", async () => { const d = await inflight(); loading = true; await render(); loading = false; source = {}; await render(); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); assert.equal(dialogs(), 0); assert.match(text(), /저장했어요/); });
  test("입력 중 부모 재조회 → 창은 닫히고 초안은 보관", async () => { await open(); await fill(); source = {}; await render(); assert.equal(dialogs(), 0); await open(); assert.equal(district().value, "41500"); assert.equal(box().checked, false); });
  test("준비 중 부모 재조회 → 늦은 응답이 창을 열지 않음", async () => { await render(); const late = lateIgnoringAbort(); get(late.promise); await press(trigger()); source = {}; await render(); late.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); await open(); assert.equal(dialogs(), 1); });
  for (const ev of ["pagehide"]) test(ev + " → 창 닫힘·PUT 중단, 복귀 뒤 자동 창·PUT 없음·미확정", async () => { await inflight(); await windowEvent(ev); assert.ok(putCalls(fx)[0].signal.aborted); assert.equal(dialogs(), 0); await windowEvent("focus"); assert.equal(dialogs(), 0); assert.match(text(), /미확정/); assert.equal(putCalls(fx).length, 1); });
  test("저장 중 세션 확인 일시 실패 → PUT 유지, 창 재표시 없음", async () => { const d = await inflight(); fx.on("GET", ME_URL, json(503, {})); await windowEvent("focus"); assert.equal(dialogs(), 0); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); await press(btn("로그인 상태 확인", panel())); assert.match(text(), /저장했어요/); assert.equal(dialogs(), 0); assert.equal(putCalls(fx).length, 1); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("저장 중 " + l + " → 초안·주소·결과 숨김, 늦은 성공 무시", async () => { await toConfirm(); const late = lateIgnoringAbort(); onPut(late.promise); await save(); await waitPut(1); member = who; await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); late.resolve(ok(stored())); await settle(); assert.equal(dialogs(), 0); assert.doesNotMatch(text(), /이천|미확정|저장했어요/); });
  test("패널 해제 → PUT 중단·소유권 정리", async () => { await inflight(); await draw(h("div")); assert.ok(putCalls(fx)[0].signal.aborted); assert.ok(!farmEmployerModalOwners.has(document)); });
  test("지역 목록 실패 → 저장 불가, 다시 조회 뒤 가능", async () => { optionsReply = () => json(500, {}); await open(); assert.ok(box().disabled); optionsReply = () => ok(options()); await press(btn("지역 목록 다시 조회", dialog())); await fill(); assert.ok(!box().disabled); });
  test("서버 순서: 열기는 지역 조회 뒤 목록 조회, 저장 전에는 CSRF 없음", async () => { await open(); assert.ok(!flow(fx).includes("csrf")); });

  // 작업군 수정 창과 겹치지 않는지(같은 문서에 창은 하나)
  const group = () => $("#wg .farm-work-group-update"), groupTrigger = () => btn("작업군 수정", group());
  test("작업군 수정 창이 열려 있으면 지역 조회를 시작하지 않음", async () => { await render(); fx.on("GET", wg.MINE_URL, json(200, wg.mine())); await press(groupTrigger()); assert.equal(dialogs(), 1); const n = fx.calls.length; await press(trigger()); assert.equal(fx.calls.length, n); await key("Escape"); });
  test("지역 준비 중에는 작업군 수정 창을 열 수 없음", async () => { await render(); const d = deferred(); get(d.promise); await press(trigger()); const n = fx.calls.length; if (!groupTrigger().disabled) await press(groupTrigger()); assert.equal(fx.calls.length, n); d.resolve(ok(region())); await settle(); assert.equal(dialogs(), 1); await key("Escape"); });
  for (const [l, prepare] of [["409", conflict], ["미확정", unknown]]) {
    test(l + " 뒤 '최신 검색 지역과 비교' 조회 중 작업군 수정 창을 열어도 창이 두 개가 되지 않음", async () => { await prepare(); await shut(); const d = deferred(); get(d.promise); await press(btn(COMPARE, panel())); if (!groupTrigger().disabled) { fx.on("GET", wg.MINE_URL, json(200, wg.mine())); await press(groupTrigger()); } d.resolve(ok(region())); await settle(); const n = dialogs(); for (let i = 0; i < 3 && dialogs(); i++) await key("Escape"); assert.ok(n <= 1, "열린 창 " + n + "개"); assert.equal(n, 1, "먼저 준비한 확인창 하나가 실제로 열림"); });
    test(l + " 뒤 작업군 수정 준비 중 '최신 검색 지역과 비교'를 눌러도 창이 두 개가 되지 않음", async () => { await prepare(); await shut(); const d = deferred(); fx.on("GET", wg.MINE_URL, d.promise); await press(groupTrigger()); get(region()); await press(btn(COMPARE, panel())); d.resolve(json(200, wg.mine())); await settle(); const n = dialogs(); for (let i = 0; i < 3 && dialogs(); i++) await key("Escape"); fx.pending(); assert.ok(n <= 1, "열린 창 " + n + "개"); assert.equal(n, 1, "먼저 준비한 확인창 하나가 실제로 열림"); });
  }
  test("[회귀 D-2] 열린 편집기 안의 비교 실패는 소유권을 유지하고 닫으면 해제", async () => { await conflict(); assert.ok(dialog()); const before = putCalls(fx).length; get(json(500, {})); await press(btn(COMPARE, dialog())); assert.equal(dialogs(), 1); assert.ok(farmEmployerModalOwners.has(document)); assert.equal(putCalls(fx).length, before); await shut(); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); await open(); assert.equal(dialogs(), 1); });
  test("작업군 이름 표시는 그대로(함께 그린 패널 확인)", async () => { await render(); assert.ok(group().textContent.includes(workGroupName(wg.FROM))); });

  // D-1~D-3 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
  const foreign = {}, hold = () => farmEmployerModalOwners.set(document, foreign), release = () => { assert.ok(farmEmployerModalOwners.get(document) === foreign, "남의 소유권 유지"); farmEmployerModalOwners.delete(document); };
  const regionGets = () => fx.calls.filter(c => c.url === REGION_URL() && c.method === "GET").length;
  for (const [l, u] of [["로그인 확인", ME_URL], ["보안 토큰", CSRF_URL]]) for (const st of [404, 409]) test(`[D-1 보강] 재확인 전 ${l} ${st} → 화면에서도 미확정·초안 유지, 새 저장 잠금`, async () => { await unknown(); fx.on("GET", u, json(st, {})); await press(btn(RETRY, dialog())); assert.equal(putCalls(fx).length, 1); assert.equal(district().value, "41500"); assert.ok(box().disabled && btn("저장 내용 확인", dialog()).disabled); await shut(); assert.ok(trigger().disabled); assert.match(text(), /미확정/); onPut(ok(stored())); await press(btn(RETRY, panel())); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); assert.doesNotMatch(text(), /미확정/); });
  for (const [l, prepare] of [["409", conflict], ["미확정", unknown]]) {
    test(`[D-2 보강] ${l}: 다른 창이 소유 중이면 비교 조회를 시작하지 않고, 풀리면 다시 가능`, async () => { await prepare(); await shut(); hold(); const n = regionGets(); await press(btn(COMPARE, panel())); assert.equal(regionGets(), n); assert.equal(dialogs(), 0); release(); get(); await press(btn(COMPARE, panel())); assert.equal(dialogs(), 1); });
    test(`[D-2 보강] ${l}: 닫힌 상태의 비교 실패 → 창 없음·소유권 해제, 작업군 수정 가능`, async () => { await prepare(); await shut(); get(json(500, {})); await press(btn(COMPARE, panel())); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); fx.on("GET", wg.MINE_URL, json(200, wg.mine())); await press(groupTrigger()); assert.equal(dialogs(), 1); await key("Escape"); });
    test(`[D-2 보강] ${l}: 비교 버튼 연속 클릭 → 조회 1회·창 1개`, async () => { await prepare(); await shut(); const n = regionGets(), b = btn(COMPARE, panel()); get(); await act(async () => { click(b); click(b); }); await settle(); assert.equal(regionGets(), n + 1); assert.equal(dialogs(), 1); });
    for (const ev of ["blur", "pagehide"]) test(`[D-2 보강] ${l}: 비교 준비 중 ${ev} → 소유권 해제, 늦은 응답·복귀로 창이 열리지 않음`, async () => { await prepare(); await shut(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, panel())); assert.ok(farmEmployerModalOwners.has(document)); await windowEvent(ev); assert.ok(!farmEmployerModalOwners.has(document)); late.resolve(ok(region())); await settle(); await windowEvent("focus"); assert.equal(dialogs(), 0); assert.ok(btn(COMPARE, panel()), "다시 비교 가능"); });
    test(`[D-2 보강] ${l}: 비교 준비 중 부모 재조회 → 소유권 해제, 늦은 응답 무시`, async () => { await prepare(); await shut(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, panel())); source = {}; await render(); assert.ok(!farmEmployerModalOwners.has(document)); late.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); get(); await press(btn(COMPARE, panel())); assert.equal(dialogs(), 1); assert.equal(district().value, "41500"); });
    test(`[D-2 보강] ${l}: 비교로 연 창을 닫으면 초점이 패널 안으로 돌아감`, async () => { await prepare(); await shut(); get(); await press(btn(COMPARE, panel())); await key("Escape"); assert.ok(panel().contains(document.activeElement) || document.activeElement === panel()); });
    test(`[D-2 보강] ${l}: 열린 편집기 비교 조회 중 닫기 → 소유권 해제, 늦은 응답으로 다시 열리지 않음`, async () => { await prepare(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, dialog())); assert.ok(farmEmployerModalOwners.has(document)); await key("Escape"); assert.ok(!farmEmployerModalOwners.has(document)); late.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); });
    test(`[D-2 보강] ${l}: 열린 편집기 비교 실패가 이어져도 소유권 유지, 성공하면 같은 창`, async () => { await prepare(); for (let i = 0; i < 3; i++) { get(json(500, {})); await press(btn(COMPARE, dialog())); assert.equal(dialogs(), 1); assert.ok(farmEmployerModalOwners.has(document)); assert.equal(district().value, "41500"); } get(); await press(btn(COMPARE, dialog())); assert.equal(dialogs(), 1); });
  }
  test("[D-2 보강] 일반 열기: 다른 창이 소유 중이면 조회하지 않음", async () => { await render(); hold(); const n = regionGets(); await press(trigger()); assert.equal(regionGets(), n); release(); });
  for (const [l, act1] of [["이탈", () => windowEvent("blur")], ["부모 재조회", () => { source = {}; return render(); }], ["패널 해제", () => draw(h("div"))]]) {
    test(`[D-2 보강] 다른 창이 소유 중일 때 ${l} → 남의 소유권을 지우지 않음`, async () => { await render(); hold(); await act1(); release(); });
    test(`[D-2 보강] 비교 준비 뒤 소유권이 다른 창으로 넘어간 상태에서 ${l}·늦은 응답 → 남의 소유권 유지, 창 없음`, async () => { await conflict(); await shut(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, panel())); hold(); await act1(); late.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); release(); });
  }
  test("[D-2 보강] 조회 완료 시점에 소유권이 바뀌어 있으면 창을 열지 않음", async () => { await conflict(); await shut(); const d = deferred(); get(d.promise); await press(btn(COMPARE, panel())); hold(); d.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); release(); });
  test("[D-2 보강] 조회 중 소유권 없이 열린 다른 창이 있으면 겹쳐 열지 않고 자기 소유권 해제", async () => { await conflict(); await shut(); const d = deferred(); get(d.promise); await press(btn(COMPARE, panel())); const other = document.createElement("div"); other.setAttribute("role", "dialog"); other.setAttribute("aria-modal", "true"); document.body.append(other); d.resolve(ok(region())); await settle(); other.remove(); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test(`[D-2 보강] 비교 준비 중 ${l} → 숨김·소유권 해제·늦은 응답 무시`, async () => { await unknown(); await shut(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, panel())); member = who; await windowEvent("focus"); late.resolve(ok(region())); await settle(); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); assert.doesNotMatch(text(), /이천|미확정/); });
  test("[D-2 보강] 저장 중 창을 닫고 부모 재조회해도 PUT 유지, 소유권 없음", async () => { const d = await inflight(); await press(btn("입력창 닫기", dialog())); assert.ok(!farmEmployerModalOwners.has(document)); source = {}; await render(); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(ok(stored())); await settle(); assert.match(text(), /저장했어요/); });
  for (const [l, reply] of [["성공", () => ok(stored("41110", 3))], ["실패", () => json(500, {})]]) test(`[회귀 D-4] 열린 편집기에서 비교 조회 중 바꾼 선택은 조회 ${l} 뒤에도 남고, 닫고 다시 열어도 남음`, async () => { await conflict(); const d = deferred(); get(d.promise); await press(btn(COMPARE, dialog())); assert.ok(!district().disabled, "조회 중에도 바꿀 수 있음(전제)"); await choose(district(), "41111"); d.resolve(reply()); await settle(); const shown = district().value; await shut(); get(stored("41110", 3)); await press(btn(COMPARE, panel()) ?? trigger()); assert.deepEqual([shown, district().value], ["41111", "41111"]); });

  // D-4 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
  const LAST = "41111", pendingCompare = async prepare => { await prepare(); const d = deferred(); get(d.promise); await press(btn(COMPARE, dialog())); return d; };
  const locked = () => { assert.ok(btn("저장 내용 확인", dialog()).disabled, "저장 잠금"); };
  test("[D-4 보강] 409→조회 중 변경→200: 마지막 선택, 서버 값 따로 표시, 확인 풀림, 새 확인 뒤 최신 버전으로만 저장", async () => {
    const d = await pendingCompare(conflict), first = putCalls(fx)[0].init.body; await choose(district(), LAST); if (!box().disabled) await press(box()); locked();
    d.resolve(ok(stored("41110", 3))); await settle(); assert.equal(district().value, LAST); assert.match(dialog().textContent, /최신 검색 지역: 경기도 수원시 · 버전 3/); assert.equal(box().checked, false); locked(); assert.equal(putCalls(fx).length, 1); assert.equal(putCalls(fx)[0].init.body, first);
    await press(box()); await press(btn("저장 내용 확인", dialog())); assert.match(dialog().textContent, /저장할 검색 지역: 경기도 수원시 장안구/); assert.equal(putCalls(fx).length, 1); onPut(ok(stored(LAST, 4))); await save(); assert.deepEqual(bodyOf(putCalls(fx)[1]), request({ provinceCode: "41", districtCode: LAST }, 3)); assert.equal(dialogs(), 0);
  });
  test("[D-4 보강] 409→조회 중 변경→500: 선택·비교 필요·잠금 유지, 다시 조회해 성공해도 마지막 선택", async () => {
    const d = await pendingCompare(conflict); await choose(district(), LAST); d.resolve(json(500, {})); await settle(); assert.equal(district().value, LAST); if (!box().checked) await press(box()); locked(); assert.ok(!btn(COMPARE, dialog()).disabled); assert.equal(putCalls(fx).length, 1);
    get(json(500, {})); await press(btn(COMPARE, dialog())); assert.equal(district().value, LAST); locked(); get(stored("41110", 3)); await press(btn(COMPARE, dialog())); assert.equal(district().value, LAST); assert.equal(box().checked, false); locked(); assert.equal(putCalls(fx).length, 1);
  });
  for (const [l, reply] of [["200", () => ok(stored("41110", 3))], ["500", () => json(500, {})]]) {
    test("[D-4 보강] 조회 중 여러 번 변경 → " + l + " 뒤 마지막 값", async () => { const d = await pendingCompare(conflict); for (const v of [LAST, "41110", LAST]) await choose(district(), v); d.resolve(reply()); await settle(); assert.equal(district().value, LAST); });
    test("[D-4 보강] 조회 중 시·도만 바꾼 미완성 선택 → " + l + " 뒤에도 유지, 저장 잠금", async () => { const d = await pendingCompare(conflict); await choose(province(), "11"); d.resolve(reply()); await settle(); assert.equal(province().value, "11"); assert.equal(district().value, ""); locked(); assert.equal(putCalls(fx).length, 1); });
    test("[D-4 보강] 조회 중 변경 뒤 창 닫기 → 늦은 " + l + " 무시, 다시 비교하면 마지막 선택", async () => { await conflict(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, dialog())); await choose(district(), LAST); await shut(); late.resolve(reply()); await settle(); assert.equal(dialogs(), 0); get(stored("41110", 3)); await press(btn(COMPARE, panel())); assert.equal(district().value, LAST); assert.equal(box().checked, false); assert.equal(putCalls(fx).length, 1); });
  }
  test("[D-4 보강] 이전 성공 뒤 409 → 조회 중 변경 → 성공 안내와 마지막 선택을 함께 보존", async () => { await toConfirm(); onPut(ok(stored())); await save(); await toConfirm(OTHER, stored()); onPut(json(409, {})); await save(); const d = deferred(); get(d.promise); await press(btn(COMPARE, dialog())); await choose(district(), LAST); d.resolve(ok(stored("41110", 3))); await settle(); assert.equal(district().value, LAST); assert.match(text(), /최근 저장 응답/); assert.equal(putCalls(fx).length, 2); });
  test("[D-4 보강] 미확정 비교 중에는 선택을 바꿀 수 없고, 같은 값 확인·재확인 본문 유지", async () => { const d = await pendingCompare(unknown); assert.ok(district().disabled); d.resolve(ok(region())); await settle(); assert.equal(district().value, "41500"); locked(); onPut(ok(stored())); await press(btn(RETRY, dialog())); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("[D-4 보강] 조회 중 변경 뒤 " + l + " → 숨김·늦은 응답 무시·소유권 해제", async () => { await conflict(); const late = lateIgnoringAbort(); get(late.promise); await press(btn(COMPARE, dialog())); await choose(district(), LAST); member = who; await windowEvent("focus"); late.resolve(ok(stored("41110", 3))); await settle(); assert.equal(dialogs(), 0); assert.ok(!farmEmployerModalOwners.has(document)); assert.doesNotMatch(text(), /장안구|수원시|이천|41111/); });
  test("창 전환은 지역 선택을 보관하고 같은 고용주 확인 후 편집기로 복원, 확인 체크는 초기화", async () => {
    await toConfirm();
    await windowEvent("blur");
    assert.equal(dialogs(), 0); assert.doesNotMatch(text(), new RegExp(ADDRESS));
    assert.ok(farmEmployerModalOwners.has(document), "숨긴 편집기 소유권 유지");
    assert.equal(document.querySelectorAll("[inert]").length, 0, "배경 비활성화와 포커스 트랩 해제");
    const d=deferred(); fx.on("GET",ME_URL,d.promise);
    await windowEvent("focus"); assert.equal(dialogs(), 0);
    d.resolve(ok(EMPLOYER)); await settle();
    assert.equal(dialogs(),1); assert.equal(district().value,CHOICE.districtCode);
    assert.equal(box().checked,false); assert.equal(btn("저장 내용 확인",dialog()).disabled,true);
    assert.equal(putCalls(fx).length,0); assert.equal(regionGets(),1,"복귀가 지역 GET을 자동 재전송하지 않음");
  });
  test("탭 숨김에도 지역 선택은 보관하고 visible 복귀 확인 뒤 복원", async () => {
    await open(); await fill();
    visibility="hidden"; await act(async()=>document.dispatchEvent(new window.Event("visibilitychange"))); await settle();
    assert.equal(dialogs(),0); assert.doesNotMatch(text(),new RegExp(ADDRESS));
    visibility="visible"; await act(async()=>document.dispatchEvent(new window.Event("visibilitychange"))); await settle();
    assert.equal(dialogs(),1); assert.equal(district().value,CHOICE.districtCode); assert.equal(putCalls(fx).length,0);
  });
  test("저장 중 blur는 PUT을 유지하고 완료 뒤 같은 회원 복귀에서 성공을 복구", async () => {
    const d=await inflight(); await windowEvent("blur");
    assert.equal(putCalls(fx)[0].signal.aborted,false); assert.equal(dialogs(),0);
    d.resolve(ok(stored())); await settle(); assert.equal(changed,1);
    assert.doesNotMatch(text(),/최근 저장 응답/);
    await windowEvent("focus"); assert.match(text(),/최근 저장 응답/); assert.equal(putCalls(fx).length,1);
  });
  test("복귀 확인 500은 초안을 가린 채 보관하고 재확인 성공 뒤 복원", async () => {
    await open(); await fill(); await windowEvent("blur");
    fx.on("GET",ME_URL,json(500,{})); await windowEvent("focus");
    assert.equal(dialogs(),0); assert.doesNotMatch(text(),new RegExp(ADDRESS));
    await press(btn("로그인 상태 확인",panel())); await settle();
    assert.equal(dialogs(),1); assert.equal(district().value,CHOICE.districtCode); assert.equal(putCalls(fx).length,0);
  });
  for(const [label,who] of [["다른 고용주",{...EMPLOYER,id:9}],["근로자 역할",{...WORKER,id:ID}],["로그아웃",null]])
    test("편집 중 창 전환 후 "+label+" 확인은 이전 창·주소·지역을 복원하지 않음",async()=>{
      await open(); await fill(); await windowEvent("blur"); member=who; await windowEvent("focus");
      assert.equal(dialogs(),0); assert.ok(!farmEmployerModalOwners.has(document));
      assert.doesNotMatch(text(),new RegExp(ADDRESS)); assert.equal(putCalls(fx).length,0);
      member=EMPLOYER; await windowEvent("focus"); assert.equal(dialogs(),0,"인증 거절 후 자동 편집 복원 없음");
    });
  test("미확정 저장의 창 전환은 초안을 유지하고 복귀가 자동 PUT을 보내지 않음", async () => {
    await unknown(); const first=putCalls(fx)[0]; await windowEvent("blur"); await windowEvent("focus");
    assert.equal(dialogs(),1); assert.equal(district().value,CHOICE.districtCode); assert.ok(district().disabled);
    assert.equal(putCalls(fx).length,1);
    onPut(ok(stored())); await press(btn(RETRY,dialog())); assert.equal(putCalls(fx)[1].init.body,first.init.body);
  });

  test("[PR158 P2] 지역 인증 반복 500·작업군 인증 성공: 숨긴 편집 닫기로 소유권 해제, 늦은 지역 인증은 창을 다시 열지 않음", async () => {
    await open(); await fill(); await windowEvent("blur");
    fx.on("GET",ME_URL,json(500,{})); await windowEvent("focus");
    const groupButton=()=>btn("작업군 수정",$(".farm-work-group-update"));
    const hidden=()=>{assert.equal(dialog(),null);assert.doesNotMatch(text(),new RegExp(ADDRESS));assert.doesNotMatch(text(),/이천시|41500/);};
    hidden(); assert.equal(groupButton().disabled,false,"작업군 인증은 성공");
    assert.ok(farmEmployerModalOwners.has(document)); assert.equal(document.querySelectorAll("[inert]").length,0);
    fx.on("GET",ME_URL,json(500,{})); await press(btn("로그인 상태 확인",panel())); hidden();
    const late=deferred(); fx.on("GET",ME_URL,late.promise); await press(btn("로그인 상태 확인",panel()));
    const closeButton=btn("보관한 지역 편집 닫기",panel()); assert.ok(closeButton); await press(closeButton);
    assert.ok(!farmEmployerModalOwners.has(document)); assert.equal(document.activeElement,panel()); hidden();
    fx.on("GET",wg.MINE_URL,json(200,wg.mine())); await press(groupButton());
    assert.equal(dialogs(),1); assert.ok($('[role="dialog"][aria-label="공고 작업군 수정"]'));
    late.resolve(ok(EMPLOYER)); await settle();
    assert.equal(dialogs(),1); assert.equal(dialog(),null,"사용자가 닫은 지역 창은 인증 성공에도 미복원");
    assert.equal(putCalls(fx).length,0); await key("Escape"); assert.equal(dialogs(),0);
    get(); await press(trigger()); assert.equal(district().value,CHOICE.districtCode,"명시적으로 다시 열면 보관 초안 복구");
    assert.equal(box().checked,false); assert.equal(putCalls(fx).length,0);
  });
  test("[PR158 P2] 숨긴 편집 닫기는 승인된 PUT을 취소하지 않고 배경 성공을 확인 전까지 가림", async () => {
    const d=await inflight(); const original=putCalls(fx)[0]; await windowEvent("blur");
    fx.on("GET",ME_URL,json(500,{})); await windowEvent("focus");
    await press(btn("보관한 지역 편집 닫기",panel()));
    assert.equal(original.signal.aborted,false); assert.ok(!farmEmployerModalOwners.has(document));
    assert.doesNotMatch(text(),new RegExp(ADDRESS)); d.resolve(ok(stored())); await settle();
    assert.equal(changed,1); assert.equal(dialogs(),0); assert.doesNotMatch(text(),/최근 저장 응답/);
    await press(btn("로그인 상태 확인",panel())); assert.equal(dialogs(),0); assert.match(text(),/최근 저장 응답/);
    assert.equal(putCalls(fx).length,1); assert.equal(putCalls(fx)[0].init.body,original.init.body);
  });
  test("[PR158 P2] 미확정 편집을 숨긴 채 닫아도 초안·최초 본문을 보존하고 자동 PUT 없이 수동 재확인", async () => {
    await unknown(); const original=putCalls(fx)[0]; await windowEvent("blur");
    fx.on("GET",ME_URL,json(500,{})); await windowEvent("focus");
    await press(btn("보관한 지역 편집 닫기",panel())); assert.ok(!farmEmployerModalOwners.has(document));
    await press(btn("로그인 상태 확인",panel())); assert.equal(dialogs(),0); assert.equal(putCalls(fx).length,1);
    assert.match(text(),/미확정/); get(); await press(btn(COMPARE,panel()));
    assert.equal(district().value,CHOICE.districtCode); assert.equal(district().disabled,true);
    onPut(ok(stored())); await press(btn(RETRY,dialog()));
    assert.equal(putCalls(fx).length,2); assert.equal(putCalls(fx)[1].init.body,original.init.body);
  });

});

// PR #126 P2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("P2 재검증 보강", () => {
  let applied, checks; const CROP = "FT01010100010100", days = n => Array.from({ length: n }, (_, i) => new Date(Date.UTC(2026, 0, i + 1)).toISOString().slice(0, 10));
  const show = (value = empty) => draw(h(Controls, { memberId: WORKER.id, applied: value, onApply: v => applied.push(v), onCheckSession: () => checks++ }));
  const selects = () => [...container.querySelectorAll("select")], submit = () => press(btn("적용")), alert = () => [...container.querySelectorAll("[role=alert]")].map(e => e.textContent).join();
  const submitForm = async () => { await act(async () => { $("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle(); };
  beforeEach(() => { applied = []; checks = 0; member = WORKER; });
  for (const [l, reply] of [["500", () => json(500, {})], ["404", () => json(404, {})], ["통신 오류", () => new TypeError("x")], ["HTML 200", () => new Response("<html>", { status: 200, headers: { "Content-Type": "text/html" } })], ["형식 오류", () => ok({})]]) test("[P2-2 보강] 선택지 " + l + " → 지역·품목만 잠김, 기존 지역·품목 유지한 채 검색, 다시 조회 성공 뒤 정상 복구", async () => {
    optionsReply = reply; await show({ ...empty, regions: ["41"], cropCodes: [CROP], q: "사과" });
    assert.deepEqual([...container.querySelectorAll("fieldset")].map(f => f.disabled), [true, true, false, false]); assert.ok(!btn("적용").disabled);
    await submit(); assert.deepEqual([applied[0].regions, applied[0].cropCodes, applied[0].q], [["41"], [CROP], "사과"]);
    optionsReply = () => ok(options()); await press(btn("검색 선택지 다시 조회")); assert.deepEqual([...container.querySelectorAll("fieldset")].map(f => f.disabled), [false, false, false, false]); assert.equal(alert(), "");
    assert.ok(container.querySelector(".farm-crop-picker + .farm-preference-region-tags button"),"복구 뒤 품목 태그 유지"); await submit(); assert.deepEqual(applied[1], applied[0]);
  });
  test("[P2-2 보강] 응답 대기 중 입력한 초안이 늦은 선택지 도착 뒤에도 유지", async () => { const d = deferred(); optionsReply = () => d.promise; await show({ ...empty, cropCodes: [CROP], q: "배" }); await pickSearchGroups( ["OPEN_FIELD_HARVEST"]); await pickTime("시작 시간","09:00"); await pickTime("종료 시간","18:00"); d.resolve(ok(options())); await settle(); await submit(); assert.deepEqual(applied[0], { ...empty, cropCodes: [CROP], workGroupIds: ["OPEN_FIELD_HARVEST"], startTime: "09:00", endTime: "18:00", q: "배" }); });
  async function selectIndependentDraft() {
    await press(btn("작업군", $(".farm-search-panel-tabs")));
    await pickSearchGroups(["OPEN_FIELD_HARVEST"]);
    await press(btn("근무일·시간", $(".farm-search-panel-tabs")));
    await type($("input[type=date]"), "2026-12-20");
    await press(btn("날짜 추가"));
  }
  function assertIndependentDraft() {
    const group = [...container.querySelectorAll(".farm-search-work-groups label")].find(label => label.textContent === "노지 수확");
    assert.equal(group.querySelector("input").checked, true, "고른 작업군 표시 유지");
    assert.ok(btn("2026-12-20 ×"), "추가한 근무일 태그 유지");
  }
  test("[P2-2 보강] 다시 조회 중에도 검색 가능, 다시 실패해도 UI 초안과 재적용 값 유지", async () => {
    optionsReply = () => json(500, {});
    await show();
    await selectIndependentDraft();
    assertIndependentDraft();
    const d = deferred();
    optionsReply = () => d.promise;
    await press(btn("검색 선택지 다시 조회"));
    await submit();
    const expected = { ...empty, workGroupIds: ["OPEN_FIELD_HARVEST"], dates: ["2026-12-20"] };
    assert.deepEqual(applied, [expected], "재조회 대기 중 선택한 필터로 적용");
    d.resolve(json(500, {}));
    await settle();
    assert.ok(alert(), "두 번째 조회 실패 표시");
    assertIndependentDraft();
    assert.ok(!btn("적용").disabled);
    await submit();
    assert.deepEqual(applied, [expected, expected], "실패 후 재적용에도 작업군·날짜 유지");
  });
  for (const [l, who] of [["로그아웃", () => null], ["다른 회원", () => ({ ...WORKER, id: 1002 })], ["고용주", () => EMPLOYER]]) test("[P2-2 보강] 재조회에서 " + l + " 확인 → 적용 차단과 기존 필터 표시 보존", async () => {
    optionsReply = () => json(500, {});
    await show();
    await selectIndependentDraft();
    member = who();
    await press(btn("검색 선택지 다시 조회"));
    assert.ok(btn("적용").disabled);
    await press(btn("적용"));
    await submitForm();
    await press(btn("초기화", container.querySelector(".farm-search-summary-toolbar")));
    assert.deepEqual(applied, [], "버튼·폼 제출·초기화로 적용 콜백을 호출하지 않음");
    assertIndependentDraft();
    assert.ok(container.querySelector(".farm-search-work-groups").closest("fieldset").disabled);
    await press(btn("로그인 상태 확인"));
    assert.equal(checks, 1);
    assertIndependentDraft();
  });
  test("[P2-2 보강] 선택지 401 → 검색 차단", async () => { optionsReply = () => json(401, {}); await show({ ...empty, q: "배" }); await submitForm(); assert.ok(btn("적용").disabled); assert.equal(applied.length, 0); });
  for (const [l, who] of [["로그아웃", null], ["다른 회원", { ...WORKER, id: 1002 }]]) test("[P2-2 보강] 선택지 403 뒤 " + l + " 확인 → 검색 차단", async () => { optionsReply = () => { member = who; return json(403, {}); }; await show({ ...empty, q: "배" }); await submitForm(); assert.ok(btn("적용").disabled); assert.equal(applied.length, 0); });
  test("[P2-2 보강] 선택지 403이어도 같은 회원으로 확인되면 일반 실패로 처리(독립 조건 검색 가능)", async () => { optionsReply = () => json(403, {}); await show({ ...empty, q: "배" }); await submit(); assert.equal(applied.length, 1); assert.ok(btn("검색 선택지 다시 조회")); });
  test("[P2-1 보강] 초과 → 날짜 하나씩 줄이면 적용되고 안내가 사라짐", async () => { await show({ ...empty, dates: days(238), q: "가".repeat(20) }); await submit(); assert.equal(applied.length, 0); assert.match(alert(), /줄여/); assert.equal(btn("2026-01-01 ×") !== undefined, true); for (const d of days(12)) await press(btn(d + " ×")); await submit(); assert.equal(applied.length, 1); assert.equal(applied[0].dates.length, 226); assert.equal(applied[0].q, "가".repeat(20)); assert.equal(alert(), ""); });
  test("[P2-1 보강] 한도에 걸린 날짜 추가는 안내하고 기존 초안·입력 날짜 유지", async () => { await show({ ...empty, dates: days(237), q: "a".repeat(15) }); for (const d of ["2027-01-01", "2027-01-02"]) { await type($("input[type=date]"), d); await press(btn("날짜 추가")); } assert.match(alert(), /줄여/); assert.equal($("input[type=date]").value, "2027-01-02"); assert.equal(applied.length, 0); assert.equal(applied.length, 0); });
  test("[P2-1 보강] 선택지 실패 중 초과도 초안 유지, 조건 초기화로 다시 검색 가능", async () => { optionsReply = () => json(500, {}); await show({ ...empty, regions: ["41"], dates: days(236), q: "가".repeat(50) }); await submit(); assert.equal(applied.length, 0); assert.match(alert(), /줄여/); assert.equal(applied.length, 0); await press(btn("초기화", container.querySelector(".farm-search-summary-toolbar"))); assert.deepEqual(applied, [empty]); });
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
