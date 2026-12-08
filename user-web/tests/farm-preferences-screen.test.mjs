// 맞춤 설정 편집기·맞춤 목록 화면 단위 테스트(검증자 작성, 2026-12-04). React/jsdom + 모의 fetch.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { page, posting, range } from "./farm-job-support.mjs";
import { options } from "./farm-job-server-search-support.mjs";
import { CROP, CSRF_URL, GROUP, ME, OPTIONS, T, URL_, accept, bodyOf, fields, none, ok, puts, saved } from "./farm-preferences-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { FarmPreferencesEditor, FarmMatchedJobs } = await vite.ssrLoadModule("/src/domains/farm/components/FarmServerPreferences.tsx");
const { useFarmPreferences } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmPreferences.ts");
const { useFarmPostingList } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobQuery.ts");
const { preferencesSearch, emptyPreferences, hasPreferences } = await vite.ssrLoadModule("/src/domains/farm/api/farmPreferencesApi.ts");
let fx, clock, root, container, stored, session, optionsReply, listReply, log, matched, editing, enabled, realFetch;
function Harness() {
  const actions = useFarmPreferences(WORKER.id, enabled), view = actions.state.current, [edit, setEdit] = React.useState(editing);
  const query = useFarmPostingList(matched && actions.ready && !actions.state.loading && !actions.state.readError && view && hasPreferences(view) ? WORKER.id : null, preferencesSearch(view ?? emptyPreferences));
  return matched ? h(FarmMatchedJobs, { actions, query, onSettings: () => log.push("settings"), onOpen: j => log.push("open" + j.id), onCheckSession: () => log.push("check"), favoriteIds: [2], onToggleFavorite: j => log.push("fav" + j.id) })
    : h("div", { className: "farm-screen" }, h(FarmPreferencesEditor, { memberId: WORKER.id, actions, editing: edit, onEdit: () => setEdit(true), onClose: () => { log.push("close"); setEdit(false); }, onSaved: () => { log.push("saved"); setEdit(false); }, onCheckSession: () => log.push("check") }));
}
const settle = async () => { await act(async () => { await flush(28); }); };
const draw = async () => { await act(async () => root.render(h(Harness))); await settle(); };
const btn = l => byText(container, "button", l), text = () => container.textContent;
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const form = () => container.querySelector("form"), sel = () => [...form().querySelectorAll("select")], saveBtn = () => byText(form(), "button", "관심 조건 저장"), check = () => form().querySelector(".farm-preferences-confirm input");
async function choose(el, v) { await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); }
async function multi(el, vs) {
  const isGroup = [...el.options].some(o=>o.value==="OPEN_FIELD_HARVEST");
  for (const v of vs) { await choose(el,v); await press(btn(isGroup?"작업군 추가":"품목 추가")); }
 }
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?")).map(c => new URL("http://x" + c.url).searchParams);
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); stored = none(); session = WORKER; optionsReply = () => ok(options()); listReply = () => ok(page([posting(1), posting(2)])); log = []; matched = false; editing = true; enabled = true; realFetch = globalThis.fetch;
  globalThis.fetch = (i, init = {}) => { const u = String(i); if (u.startsWith("/api/farm/job-postings?")) fx.always("GET", u, () => listReply(new URL("http://x" + u).searchParams)); return realFetch(i, init); };
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", URL_, () => ok(stored)).always("GET", OPTIONS, () => optionsReply());
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
});
afterEach(async () => { await act(async () => root.unmount()); container.remove(); await settle(); clock.restore(); assert.deepEqual(fx.unexpected, []); assert.equal(localStorage.length + sessionStorage.length, 0); });

describe("편집기", () => {
  test("지역·품목·작업군을 골라 확인한 뒤 저장, 날짜·시간·검색어 입력 없음", async () => {
    await draw(); assert.equal(form().querySelector("input[type=date],input[type=time]"), null);
    await choose(sel()[0], "41"); await choose(sel()[1], "41500"); await press(btn("지역 추가")); await pickCrops( [CROP]); await pickGroups( [GROUP]);
    assert.equal(saveBtn().disabled, true, "확인 전"); await press(check()); fx.on("PUT", URL_, accept); await press(saveBtn());
    assert.deepEqual(bodyOf(puts(fx)[0]), { expectedVersion: 0, ...fields(["41500"]) }); assert.deepEqual(log, ["saved"]);
  });
  test("시·도 전체를 추가하면 하위 지역을 합치고, 칩으로 뺄 수 있음", async () => { await draw(); for (const d of ["41500", "41110", ""]) { await choose(sel()[0], "41"); await choose(sel()[1], d); await press(btn("지역 추가")); } assert.ok(btn("경기도 전체 ×")); assert.equal(btn("경기도 이천시 ×"), undefined); await press(btn("경기도 전체 ×")); assert.equal(btn("경기도 전체 ×"), undefined); });
  test("빈 조건도 확인 뒤 저장", async () => { stored = saved(2); await draw(); for(const field of form().querySelectorAll(".farm-preference-fields > fieldset")){const reset=field.querySelector("legend button");if(reset&&!reset.disabled)await press(reset);} await press(check()); fx.on("PUT", URL_, accept); await press(saveBtn()); assert.deepEqual(bodyOf(puts(fx)[0]), { expectedVersion: 2, ...fields([], [], []) }); });
  test("확인 뒤 내용을 바꾸면 확인이 풀림", async () => { await draw(); await press(check()); assert.equal(saveBtn().disabled, false); await pickGroups( [GROUP]); assert.equal(check().checked, false); assert.equal(saveBtn().disabled, true); });
  for (const [l, r] of [["409", () => json(409, { code: "PREFERENCES_VERSION_CONFLICT" })], ["일반 403", () => json(403, {})]])
    test(l + " → GET 실패 → GET 성공 → 재확인 → 저장", async () => {
      stored = saved(1); await draw(); await pickGroups( ["FACILITY_HARVEST"]); await press(check()); fx.on("PUT", URL_, r()); await press(saveBtn());
      assert.equal(saveBtn().disabled, true); fx.on("GET", URL_, json(500, {})); if(btn("기존 맞춤 설정 확인하기").getAttribute("aria-expanded")==="true")await press(btn("기존 맞춤 설정 확인하기"));await press(btn("기존 맞춤 설정 확인하기")); assert.equal(saveBtn().disabled, true); assert.equal(check().disabled, true); assert.match(form().querySelector('select option[value="OPEN_FIELD_HARVEST"]').closest("fieldset").textContent,/시설 수확/);
      await act(async () => form().dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }))); await settle(); assert.equal(puts(fx).length, 1);
      stored = saved(l === "409" ? 2 : 1, fields(["11"])); if(btn("기존 맞춤 설정 확인하기").getAttribute("aria-expanded")==="true")await press(btn("기존 맞춤 설정 확인하기"));await press(btn("기존 맞춤 설정 확인하기")); assert.equal(check().checked, false, "다시 확인 필요"); assert.equal(saveBtn().disabled, true); assert.deepEqual([...form().querySelector('select option[value="OPEN_FIELD_HARVEST"]').closest("fieldset").querySelectorAll(".farm-preference-region-tags button")].map(b=>b.getAttribute("aria-label").replace(/ 삭제$/,"")).map(name=>name==="시설 수확"?"FACILITY_HARVEST":name==="노지 수확"?"OPEN_FIELD_HARVEST":name), ["FACILITY_HARVEST"]);
      await press(check()); fx.on("PUT", URL_, accept); await press(saveBtn()); assert.equal(bodyOf(puts(fx)[1]).expectedVersion, stored.version); assert.deepEqual(bodyOf(puts(fx)[1]).workGroupIds, ["FACILITY_HARVEST"]);
    });
  test("미확정: 입력·저장 잠금, 닫고 다시 열어도 유지, 같은 내용 확인으로 복구", async () => {
    await draw(); await pickGroups( [GROUP]); await press(check()); fx.on("PUT", URL_, json(500, {})); await press(saveBtn());
    assert.equal(form().querySelector("fieldset").disabled, true); assert.equal(saveBtn().disabled, true); await press(btn("입력창 닫기")); assert.match(text(), /미확정/); await press(btn("맞춤 설정")); assert.equal(puts(fx).length, 1);
    fx.on("PUT", URL_, accept); await press(btn("같은 내용으로 저장 결과 확인")); assert.equal(puts(fx)[0].init.body, puts(fx)[1].init.body); assert.deepEqual(log, ["close", "saved"]);
  });
  test("저장 중 닫아도 전송 요청을 유지하고 늦은 성공이 화면을 옮기지 않음", async () => { await draw(); await press(check()); const d = deferred(); fx.on("PUT", URL_, () => d.promise); await press(saveBtn()); const request=puts(fx)[0]; await press(btn("입력창 닫기")); assert.equal(request.init.signal?.aborted,false); d.resolve(ok(saved(1, fields([], [], [])))); await settle(); assert.deepEqual(log, ["close"]); assert.doesNotMatch(text(), /미확정/); assert.equal(puts(fx).length,1); });
  for (const [l, reply] of [["실패", () => json(500, {})], ["대기", () => deferred().promise]])
    test("선택지 조회 " + l + ": 지역·품목만 막히고 저장된 지역 빼기·작업군·저장은 가능", async () => {
      optionsReply = reply; stored = saved(1, fields(["41", "11"])); await draw(); assert.ok(sel()[0].matches(":disabled")); assert.ok(form().querySelector(".farm-crop-picker").closest("fieldset").matches(":disabled")); assert.ok(!sel()[2].matches(":disabled"));
      assert.deepEqual([...form().querySelectorAll(".farm-crop-picker + .farm-preference-region-tags button")].map(()=>CROP), [CROP], "저장 품목 유지"); assert.ok(!/undefined/.test(text())); assert.equal(btn("11 전체 ×").matches(":disabled"),false,"저장된 지역 삭제는 선택지 조회와 독립");await press(btn("11 전체 ×")); await pickGroups( ["FACILITY_HARVEST"]); await press(check()); fx.on("PUT", URL_, accept); await press(saveBtn());
      assert.deepEqual(bodyOf(puts(fx)[0]), { expectedVersion: 1, ...fields(["41"], [CROP], ["FACILITY_HARVEST"]) });
    });
  test("선택지 다시 조회로 복구", async () => { optionsReply = () => json(500, {}); await draw(); optionsReply = () => ok(options()); await press(btn("선택지 다시 조회")); assert.ok(!sel()[0].matches(":disabled")); });
  test("선택지 응답에서 세션 변경 → 편집기 숨김", async () => { optionsReply = () => json(401, {}); stored = saved(); await draw(); assert.equal(form(), null); await press(btn("관심 조건 로그인 상태 확인")); assert.deepEqual(log, ["check"]); assert.equal(puts(fx).length, 0); });
  test("처음 조회 실패 → 입력·저장 막힘, 비교 버튼으로 복구", async () => { fx.on("GET", URL_, json(500, {})); await draw(); assert.equal(saveBtn().disabled, true); assert.equal(check().disabled, true); if(btn("기존 맞춤 설정 확인하기").getAttribute("aria-expanded")==="true")await press(btn("기존 맞춤 설정 확인하기"));await press(btn("기존 맞춤 설정 확인하기")); await press(check()); assert.equal(saveBtn().disabled, false); });
  test("blur에서 즉시 숨김, focus 뒤 초안 보존·다시 확인 필요·자동 PUT 없음", async () => { await draw(); await pickGroups( [GROUP]); await press(check()); await fire("blur"); assert.equal(form(), null); await fire("focus"); assert.deepEqual([...form().querySelector('select option[value="OPEN_FIELD_HARVEST"]').closest("fieldset").querySelectorAll(".farm-preference-region-tags button")].map(b=>b.getAttribute("aria-label").replace(/ 삭제$/,"")).map(name=>name==="시설 수확"?"FACILITY_HARVEST":name==="노지 수확"?"OPEN_FIELD_HARVEST":name), [GROUP]); assert.equal(check().checked, false); assert.equal(puts(fx).length, 0); });
  test("품목 찾기를 바꿔도 고른 품목 유지", async () => { await draw(); await pickCrops( [CROP]); const i = form().querySelector("input:not([type])"); await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value").set.call(i, "딸기"); i.dispatchEvent(new window.Event("input", { bubbles: true })); }); assert.deepEqual([...form().querySelectorAll(".farm-crop-picker + .farm-preference-region-tags button")].map(()=>CROP), [CROP]); });
  test("키보드: 열기 → 편집기 안 입력칸, 닫기 → 맞춤 설정 버튼", async () => { editing = false; await draw(); const b = btn("맞춤 설정"); b.focus(); await press(b); assert.ok(form().contains(document.activeElement) && document.activeElement !== document.body); const c = btn("입력창 닫기"); c.focus(); await press(c); assert.ok(document.activeElement === btn("맞춤 설정")); });
});
describe("맞춤 목록", () => {
  beforeEach(() => { matched = true; });
  for (const [l, v] of [["미등록", none()], ["빈 조건", saved(1, fields([], [], []))]]) test(l + " → 공고 조회 0회·설정 안내", async () => { stored = v; await draw(); assert.equal(lists().length, 0); assert.match(text(), /먼저 저장해 주세요/); await press(btn("관심 조건 설정")); assert.deepEqual(log, ["settings"]); });
  test("저장 조건 그대로 첫 페이지 조회(같은 분류는 같은 이름 반복), 날짜·시간·검색어 없음", async () => { stored = saved(1, fields(["11", "41500"], [CROP, "VC02"], [GROUP, "FACILITY_HARVEST"])); await draw(); assert.equal(lists().length, 1); const q = lists()[0]; assert.deepEqual([q.get("page"), q.get("size")], ["0", "20"]); assert.deepEqual(q.getAll("regions"), ["11", "41500"]); assert.deepEqual(q.getAll("cropCodes"), [CROP, "VC02"]); assert.deepEqual(q.getAll("workGroupIds"), ["FACILITY_HARVEST", GROUP]); for (const k of ["dates", "startTime", "endTime", "q", "cursor"]) assert.equal(q.has(k), false, k); });
  test("카드 열기·찜 연결", async () => { stored = saved(); await draw(); await press(container.querySelectorAll(".farm-job-card")[0]); await press(container.querySelectorAll(".farm-list-favorite")[1]); assert.deepEqual(log, ["open1", "fav2"]); });
  test("다음 페이지는 같은 조건의 page=1, 실패해도 앞 목록 유지", async () => { stored = saved(); listReply = q => q.get("page") === "0" ? ok(page(range(1, 20), { hasNext: true })) : json(500, {}); await draw(); await press(btn("다음 공고 불러오기")); assert.equal(container.querySelectorAll(".farm-job-card").length, 20); listReply = () => ok(page([posting(21)], { page: 1 })); await press(btn("다음 공고 다시 조회")); assert.equal(container.querySelectorAll(".farm-job-card").length, 21); const q = lists().at(-1); assert.equal(q.get("page"), "1"); assert.deepEqual(q.getAll("regions"), ["41"]); });
  test("조건이 바뀌면 첫 페이지부터, 이전 카드 제거", async () => { stored = saved(); listReply = q => ok(q.get("page") === "0" ? page(range(1, 20), { hasNext: true }) : page([posting(21)], { page: 1 })); await draw(); await press(btn("다음 공고 불러오기")); stored = saved(2, fields(["11"])); const d = deferred(); listReply = () => d.promise; await fire("focus"); assert.equal(container.querySelectorAll(".farm-job-card").length, 0); assert.equal(lists().at(-1).get("page"), "0"); assert.deepEqual(lists().at(-1).getAll("regions"), ["11"]); d.resolve(ok(page([posting(50)]))); await settle(); assert.equal(container.querySelectorAll(".farm-job-card").length, 1); });
  test("빈 결과와 조회 실패를 구분, 다시 조회", async () => { stored = saved(); listReply = () => json(500, {}); await draw(); assert.doesNotMatch(text(), /맞는 모집 공고가 없어요/); listReply = () => ok(page([])); await press(btn("다시 조회")); assert.match(text(), /맞는 모집 공고가 없어요/); });
  test("관심 조건 조회 실패 → 공고 조회 0회, 다시 조회로 복구", async () => { stored = saved(); fx.on("GET", URL_, json(500, {})); await draw(); assert.equal(lists().length, 0); assert.ok(!/먼저 저장/.test(text())); await press(btn("관심 조건 다시 조회")); assert.equal(lists().length, 1); });
  test("공고 조회 401 → 로그인 확인 연결", async () => { stored = saved(); listReply = () => json(401, {}); await draw(); await press(btn("로그인 상태 다시 확인")); assert.deepEqual(log, ["check"]); });
  test("숨김·계정 변경에서 공고를 숨기고 늦은 응답을 버림", async () => { stored = saved(); const d = deferred(); listReply = () => d.promise; await draw(); await fire("pagehide"); d.resolve(ok(page([posting(1)]))); await settle(); assert.equal(container.querySelector(".farm-job-card"), null); session = { ...WORKER, id: 9 }; await fire("pageshow"); assert.equal(container.querySelector(".farm-job-card"), null); const n = lists().length; await press(btn("관심 조건 로그인 상태 확인")); assert.deepEqual(log, ["check"]); assert.equal(lists().length, n); });
});


// 재검증 보완(d1-d4-recheck): 첫 키보드 진입의 초점 예약 수명
// 첫 진입처럼: 편집을 열어야 훅이 켜진다(App의 preferencesEnabled와 같은 모양).
function Entry() {
  const [edit, setEdit] = React.useState(false), actions = useFarmPreferences(WORKER.id, edit);
  return h("div", { className: "farm-screen" }, h(FarmPreferencesEditor, { memberId: WORKER.id, actions, editing: edit, onEdit: () => setEdit(true), onClose: () => setEdit(false), onSaved: () => setEdit(false), onCheckSession: () => log.push("check") }));
}
let gate;
const enter = async () => { gate = deferred(); fx.always("GET", URL_, () => gate.promise.then(() => ok(stored))); await act(async () => root.render(h(Entry))); await settle(); const b = btn("맞춤 설정"); b.focus(); await press(b); };
const finish = async () => { await act(async () => { gate.resolve(); }); await settle(); };
const inside = () => !!container.querySelector(".farm-server-preferences")?.contains(document.activeElement) && document.activeElement !== document.body;
test("[회귀] 조회가 늦게 끝나도 첫 키보드 진입 초점은 폼 안으로", async () => { await enter(); assert.match(text(), /불러오고 있어요/, "아직 조회 중"); assert.ok(!inside(), "조회 중에는 아직 이동하지 않음"); await finish(); assert.ok(form()); assert.ok(inside(), "초점: " + document.activeElement.tagName); });
test("[회귀] 조회 중 사용자가 밖으로 옮긴 초점은 빼앗지 않음", async () => { const o = document.createElement("button"); document.body.append(o); try { await enter(); o.focus(); await finish(); assert.ok(form()); assert.ok(document.activeElement === o); } finally { o.remove(); } });
test("[회귀] 조회 중 창 blur → 예약 폐기", async () => { await enter(); await fire("blur"); await fire("focus"); await finish(); assert.ok(form()); assert.ok(!inside(), "예약이 남아 초점이 이동함"); });
test("[회귀] 조회 중 pagehide → 예약 폐기", async () => { await enter(); await fire("pagehide"); await fire("pageshow"); await finish(); assert.ok(form()); assert.ok(!inside(), "예약이 남아 초점이 이동함"); });

// d1-d4-recheck의 K5 재현을 정식 회귀 검사로 옮긴다. 원래 재현 기록은 보존한다.
test("[회귀 D-5] 조회 중 visibilitychange만으로 숨겨졌다 돌아와도 초점 예약을 복원하지 않음",async()=>{
 await enter();
 try{
  Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});await fire("visibilitychange",document);
  Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});await fire("visibilitychange",document);
  await finish();assert.ok(form());assert.ok(!inside(),"숨김 뒤 이전 예약으로 초점이 이동함");
 }finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}
});

test("[회귀 D-5] 숨긴 동안 늦은 조회가 끝나도 복귀 뒤 사용자가 옮긴 초점을 빼앗지 않음",async()=>{
 const outside=document.createElement("button");document.body.append(outside);
 try{
  await enter();Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});await fire("visibilitychange",document);
  await finish();assert.ok(!inside());
  Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});outside.focus();await fire("visibilitychange",document);
  await settle();assert.ok(form());assert.equal(document.activeElement,outside);
 }finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});outside.remove();}
});

// PR #140: 같은 개수의 다른 값도 최신 기록과 초안을 구분해서 비교한다.
test("[회귀 PR140] 409 뒤 최신 지역·품목·작업군과 초안이 모두 보이고 재확인 후에만 저장",async()=>{
 stored=saved(1,fields(["41"]));await draw();await pickGroups(["FACILITY_HARVEST"]);await press(check());
 fx.on("PUT",URL_,json(409,{code:"PREFERENCES_VERSION_CONFLICT"}));await press(saveBtn());
 const next=fields(["11"],["VC02100100100102"],["FACILITY_TRANSPLANTING"]);stored=saved(4,next);
 if(btn("기존 맞춤 설정 확인하기").getAttribute("aria-expanded")==="true")await press(btn("기존 맞춤 설정 확인하기"));await press(btn("기존 맞춤 설정 확인하기"));
 const latest=container.querySelector('[aria-label="최신 서버 관심 조건"]'),draft=container.querySelector('[aria-label="작성 초안"]');
 assert.match(latest.textContent,/서울특별시/);assert.match(latest.textContent,/딸기/);assert.match(latest.textContent,/시설 정식/);
 assert.match(draft.textContent,/경기도/);assert.match(draft.textContent,/사과/);assert.match(draft.textContent,/시설 수확/);
 assert.equal(saveBtn().disabled,true);assert.equal(check().checked,false);assert.equal(puts(fx).length,1);
 fx.on("PUT",URL_,accept);await press(check());await press(saveBtn());
 assert.deepEqual(bodyOf(puts(fx)[1]),{expectedVersion:4,...fields(["41"],[CROP],["FACILITY_HARVEST"])});
});
test("[회귀 PR140] blur 뒤 지연된 세션 응답으로 맞춤 조회가 시작되지 않음",async()=>{
 matched=true;stored=saved(1);const old=deferred();fx.on("GET",ME,()=>old.promise);await draw();
 await fire("blur");old.resolve(json(200,WORKER));await settle();
 assert.equal(lists().length,0);assert.equal(container.textContent,"");assert.equal(container.querySelector('[aria-label="서버 맞춤 일자리"]'),null);
 const fresh=deferred();fx.on("GET",ME,()=>fresh.promise);await fire("focus");assert.equal(lists().length,0);
 fresh.resolve(json(200,WORKER));await settle();assert.ok(lists().length>0);
});

// pr140-recheck/repro/recheck-while-away.test.mjs의 Q1을 정식 회귀로 전환한다.
for(const mode of ["맞춤 목록","설정 편집기"])test("[회귀 P140-1] "+mode+"의 로그인 확인 버튼은 focus 이벤트 없이 복구",async()=>{
 matched=mode==="맞춤 목록";stored=saved(2);await draw();await fire("blur");
 const n=fx.calls.filter(c=>c.url===ME).length,b=[...container.querySelectorAll("button")].find(x=>/관심 조건 로그인 상태 확인/.test(x.textContent));
 if(matched&&!b){await fire("focus");assert.ok(lists().length>0);return;}assert.ok(b);const d=deferred();fx.on("GET",ME,()=>d.promise);await press(b);
 assert.ok(fx.calls.filter(c=>c.url===ME).length>n,"버튼이 세션 확인을 시작해야 함");assert.equal(form(),null);
 const count=lists().length;d.resolve(json(200,WORKER));await settle();
 if(matched){assert.ok(container.querySelector('[aria-label="서버 맞춤 일자리"]'));assert.ok(lists().length>count);}else{assert.ok(form());await press(btn("기존 맞춤 설정 확인하기"));assert.match(container.querySelector('[aria-label="최신 서버 관심 조건"]').textContent,/버전 2/);}
 assert.equal(puts(fx).length,0,"복구만으로 저장하지 않음");
});

async function pickCrops(codes){
 for(const code of codes){
  const crop=(options().crops).find(c=>c.code===code);assert.ok(crop,"known crop");
  const search=form().querySelector('input[placeholder*="품목 검색"]');
  await act(async()=>{const setter=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;setter.call(search,crop.name);search.dispatchEvent(new window.Event('input',{bubbles:true}));});await settle();
  const label=[...form().querySelectorAll('.farm-crop-detail-options label')].find(l=>l.textContent===crop.name);assert.ok(label);
  if(!label.querySelector('input').checked)await press(label.querySelector('input'));
 }
}
async function pickGroups(codes){
 const select=form().querySelector('select option[value="OPEN_FIELD_HARVEST"]').parentElement;
 const field=select.closest('fieldset');
 const reset=field.querySelector('legend button');if(reset&&!reset.disabled)await press(reset);
 for(const code of codes){await choose(select,code);await press(btn('작업군 추가'));}
}
