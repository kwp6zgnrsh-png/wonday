// App 전체에서 맞춤 설정·맞춤 일자리 연결을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { DETAIL_URL, detail, page, posting, range } from "./farm-job-support.mjs";
import { options } from "./farm-job-server-search-support.mjs";
import { noBankLink, noVerification, noBankAccount } from "./farm-banking-support.mjs";
import { CROP, CSRF_URL, GROUP, ME, OPTIONS, T, URL_, accept, bodyOf, fields, gets, none, ok, puts, saved } from "./farm-preferences-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, session, stored, listReply, realFetch;
const settle = async () => { await act(async () => { await flush(30); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), btn = (l, scope = container) => byText(scope, "button", l), text = () => container.textContent;
const nav = l => press(byText(container, ".bottom-nav button", l)), mode = l => press(byText(container, ".farm-browse-modes button", l));
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?")).map(c => new URL("http://x" + c.url).searchParams);
const isMatched = q => q.has("regions") || q.has("cropCodes") || q.has("workGroupIds");
const form = () => $('form[aria-label="서버 관심 조건 편집"]'), matchedBox = () => $('[aria-label="서버 맞춤 일자리"]');
async function multi(el, vs) {
  const isGroup = [...el.options].some(o=>o.value==="OPEN_FIELD_HARVEST");
  for (const v of vs) { await choose(el,v); await press(btn(isGroup?"작업군 추가":"품목 추가")); }
 }
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); await press(btn(agriworkName, $(".studio-links"))); }
async function openSettings() { await start(); await nav("MY"); await press(byText(container, ".farm-profile-menu-grid button", "맞춤 설정")); assert.ok(form()); }
async function openMatched() { await start(); await nav("일자리"); await mode("맞춤 일자리"); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); session = WORKER; stored = none(); listReply = q => ok(page(isMatched(q) ? [posting(7, { title: "[가상] 맞춤 공고" })] : [posting(1, { title: "[가상] 전체 공고" })])); realFetch = globalThis.fetch;
  globalThis.fetch = (i, init = {}) => { const u = String(i);
    if (u.startsWith("/api/farm/me/favorites/status?")) fx.always("GET", u, () => ok({ items: new URL("http://l" + u).searchParams.get("postingIds").split(",").map(Number).map(jobPostingId => ({ jobPostingId, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) }));
    if (u.startsWith("/api/farm/job-postings?")) fx.always("GET", u, () => listReply(new URL("http://x" + u).searchParams)); return realFetch(i, init); };
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", URL_, () => ok(stored)).always("GET", OPTIONS, () => ok(options()))
    // I-1: MY가 함께 조회하는 서버 이력서를 명시적으로 모의한다. 예상 밖 요청 검사는 유지한다.
    .always("GET", "/api/farm/me/resume", () => ok({ registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }))
    .always("GET", "/api/farm/me/favorites/summary", () => ok({ totalCount: 0 })).always("GET", "/api/farm/me/applications/summary", () => ok({ totalCount: 0 })).always("GET", "/api/farm/me/salary-account", () => ok({ registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }));
});
afterEach(async () => { await act(async () => root.unmount()); container.remove(); await settle(); clock.restore(); assert.deepEqual(fx.unexpected.filter(u => /\/api\/farm\/(?!job-postings\/mine)/.test(u)), []); });

test("브라우저 관심 조건은 읽어 보내거나 바꾸지 않음(자동 이관 없음)", async () => {
  const old = JSON.stringify({ region: "이천시", crop: "사과" }); localStorage.setItem("onday-farm-preferences", old); await openSettings(); await nav("일자리"); await mode("맞춤 일자리");
  assert.equal(puts(fx).length, 0); assert.match(text(), /먼저 저장해 주세요/); assert.ok(!lists().some(isMatched)); const now = JSON.parse(localStorage.getItem("onday-farm-preferences")); assert.equal(now.region, "이천시"); assert.equal(now.crop, "사과");
});
test("홈·상세검색·MY 첫 화면에서는 관심 조건을 조회하지 않음", async () => { await start(); await nav("일자리"); await nav("MY"); assert.equal(gets(fx).length, 0); });
test("MY에서 저장 → 맞춤 일자리로 이동, 저장 조건으로 공고 조회", async () => {
  await openSettings(); await pickGroups( [GROUP]); await press(form().querySelector(".farm-preferences-confirm input")); fx.on("PUT", URL_, accept); await press(btn("관심 조건 저장", form()));
  assert.equal(puts(fx).length, 1); assert.deepEqual(bodyOf(puts(fx)[0]), { expectedVersion: 0, ...fields([], [], [GROUP]) }); assert.equal(form(), null); assert.match(matchedBox().textContent, /맞춤 공고/); assert.deepEqual(lists().filter(isMatched).at(-1).getAll("workGroupIds"), [GROUP]); assert.equal(localStorage.getItem("onday-farm-preferences")?.includes(GROUP) ?? false, false);
});
test("일자리 탭 맞춤: 저장 조건으로 조회, 상세 열고 돌아와도 유지", async () => { stored = saved(); fx.always("GET", DETAIL_URL(7), () => ok(detail(7))); await openMatched(); assert.match(matchedBox().textContent, /맞춤 공고/); assert.doesNotMatch(text(), /전체 공고/); await press($(".farm-job-card")); assert.ok(fx.calls.some(c => c.url === DETAIL_URL(7))); await press(btn("뒤로") ?? $('button[aria-label*="뒤로"]') ?? $('button[aria-label*="이전"]')); assert.ok(matchedBox()); assert.equal(puts(fx).length, 0); });
test("[회귀 D-1] 맞춤 일자리에는 전체 공고 목록의 '다음 공고' 버튼이 없어야 함", async () => {
  stored = saved(); listReply = q => ok(isMatched(q) ? page([posting(7)]) : page(range(1, 20), { hasNext: true })); await openMatched();
  assert.equal([...container.querySelectorAll("button")].filter(b => b.textContent.includes("다음 공고 불러오기")).length, 0, "맞춤 목록은 다음 페이지가 없음");
});
test("[회귀 D-1] 빈 설정의 맞춤 일자리에서는 전체 공고를 더 조회할 수 없어야 함", async () => {
  listReply = q => ok(q.get("page") === "0" ? page(range(1, 20), { hasNext: true }) : page([posting(21)], { page: 1 })); await openMatched(); assert.match(text(), /먼저 저장해 주세요/); const n = lists().length;
  for (const b of [...container.querySelectorAll("button")].filter(b => /다음 공고 불러오기|목록 새로고침/.test(b.textContent))) await press(b); assert.equal(lists().length, n, "전체 공고 추가 조회");
});
test("[회귀 D-1] 전체 공고 조회 실패 안내가 맞춤 일자리에 섞이지 않아야 함", async () => { stored = saved(); listReply = q => isMatched(q) ? ok(page([posting(7)])) : json(500, {}); await openMatched(); assert.ok(matchedBox()); assert.equal([...container.querySelectorAll("[role=alert]")].filter(e => /공고를 불러오지 못했어요/.test(e.textContent)).length, 0); });
test("MY 맞춤 일자리: 빈 설정 → 설정 안내, 조건부 공고 조회 0회", async () => { await start(); await nav("MY"); await press(byText(container, ".farm-profile-metrics button", "맞춤 일자리")); assert.match(text(), /먼저 저장해 주세요/); assert.ok(!lists().some(isMatched)); await press(btn("관심 조건 설정")); assert.ok(form()); });
test("[회귀 D-2] MY에서 키보드로 맞춤 설정을 열면 키보드 위치가 편집기 안에 있어야 함", async () => { await start(); await nav("MY"); const b = byText(container, ".farm-profile-editor-section button", "맞춤 설정"); b.focus(); await press(b); assert.ok(form()); assert.ok($(".farm-server-preferences").contains(document.activeElement), "현재 위치: " + document.activeElement.tagName); });
test("편집기를 키보드로 닫았다 다시 열어도 같은 위치여야 함", async () => { await start(); await nav("MY"); for (let i = 0; i < 2; i++) { const b = byText(container, ".farm-profile-editor-section button", "맞춤 설정"); b.focus(); await press(b); if (i === 0) { const c = btn("입력창 닫기"); c.focus(); await press(c); } } assert.ok($(".farm-server-preferences").contains(document.activeElement), "현재 위치: " + document.activeElement.tagName); });
test("저장 중 다른 탭 이동 → 중단·미확정, 돌아와도 자동 PUT 없이 안내", async () => { await openSettings(); await press(form().querySelector(".farm-preferences-confirm input")); fx.on("PUT", URL_, () => deferred().promise); await press(btn("관심 조건 저장", form())); await nav("홈"); assert.equal(puts(fx)[0].signal.aborted, true); await nav("MY"); await press(byText(container, ".farm-profile-editor-section button", "맞춤 설정")); assert.match(text(), /저장 결과가 미확정/); assert.equal(puts(fx).length, 1); });
for (const [l, next] of [["로그아웃", null], ["다른 회원", { ...WORKER, id: 9, name: "다른 회원" }], ["고용주", { ...EMPLOYER, id: WORKER.id }]])
  test("복귀에서 " + l + " 확인 → 맞춤 공고 숨김, 로그인 확인 버튼이 실제 세션으로 전환, 쓰기 없음", async () => {
    stored = saved(); await openMatched(); assert.ok($(".farm-job-card")); session = next; await fire("blur"); assert.equal(matchedBox(), null); await fire("focus"); assert.doesNotMatch(text(), /맞춤 공고/);
    const b = btn("관심 조건 로그인 상태 확인") ?? btn("로그인 상태 확인"); stored = none(); fx.always("GET", "/api/farm/job-postings/mine", () => json(500, {})); await press(b); assert.equal(matchedBox()?.querySelector(".farm-job-card") ?? null, null); assert.equal(puts(fx).length, 0);
  });
test("같은 회원의 일시 401 뒤 로그인 확인 버튼으로 복구, 자동 PUT 없음", async () => { stored = saved(); fx.on("GET", URL_, json(401, {})); await openMatched(); assert.equal(matchedBox(), null); await press(btn("관심 조건 로그인 상태 확인")); assert.ok(matchedBox()); assert.equal(puts(fx).length, 0); });
test("찜 상태는 맞춤 공고에도 조회", async () => { stored = saved(); await openMatched(); assert.ok(fx.calls.some(c => c.url.startsWith("/api/farm/me/favorites/status?") && /(=|,|%2C)7(,|%2C|$)/.test(c.url))); });
test("상세검색·지도 지역 검색은 저장한 관심 조건의 영향을 받지 않음", async () => {
  // 응답마다 고유 제목을 붙여, 새 GET 여부 대신 실제 표시된 카드의 출처를 확인한다.
  const responses = [];
  listReply = q => {
    const matched = isMatched(q);
    const title = "[가상] " + (matched ? "맞춤 공고" : "전체 공고") + " 응답 " + (responses.length + 1);
    responses.push({ title, request: new URLSearchParams(q) });
    return ok(page([posting(matched ? 7 : 1, { title })]));
  };
  stored = saved(1, fields(["41500"])); await openMatched();
  await mode("일자리 상세검색");
  assert.ok($('form[aria-label="공고 서버 상세검색"]'));
  assert.match(text(), /전체 공고/); assert.equal(matchedBox(), null);
  const titles = [...container.querySelectorAll(".farm-job-card strong")].map(el => el.textContent);
  assert.equal(titles.length, 1, "상세검색에 전체 공고 카드 1개 표시");
  const source = responses.find(response => response.title === titles[0]);
  assert.ok(source, "현재 카드의 고유 제목에 대응하는 모의 응답과 요청이 존재");
  assert.deepEqual([...new Set(source.request.keys())].sort(), ["page", "size"], "상세검색에 표시된 목록의 실제 요청에는 저장한 관심 조건이 없음");
  assert.equal(source.request.get("page"), "0");
  const mapStart = lists().length;
  await mode("지역별 일자리");
  assert.ok($('svg[aria-label="경기도 시·군 선택 지도"]'));
  assert.equal($('form[aria-label="공고 서버 상세검색"]'), null);
  assert.equal(matchedBox(), null);
  assert.equal(lists().at(-1).get("regions"), "41");
  await press($('path[aria-label="수원시 선택"]'));
  assert.equal(lists().at(-1).get("regions"), "41110");
  assert.equal(lists().at(-1).get("page"), "0");
  const mapReads = lists().slice(mapStart);
  assert.ok(mapReads.length >= 2);
  for (const q of mapReads) {
    assert.deepEqual([...new Set(q.keys())].sort(), ["page", "regions", "size"], "지도 선택 외 관심 품목·작업군 등을 전송하지 않음");
    assert.ok(["41", "41110"].includes(q.get("regions")), "저장한 관심 지역 대신 지도에서 선택한 지역만 조회");
  }
  assert.equal(puts(fx).length, 0, "검색 전환으로 관심 조건을 저장하지 않음");
});
test("고용주는 관심 조건 API를 호출하지 않음", async () => { session = EMPLOYER; fx.always("GET", "/api/farm/job-postings/mine", () => json(500, {})); await start(); await nav("MY"); assert.equal(gets(fx).length, 0); assert.equal($(".farm-server-preferences"), null); });
test("이력서 편집은 기존대로 열림(팀원 화면 유지)", async () => { await start(); await nav("MY"); await press(btn("이력서 수정")); assert.ok($('form[aria-label="이력서·경력"]')); assert.equal(gets(fx).length, 0); });
test("[회귀 D-3] 다른 화면에 있다 돌아올 때 세션 확인 전에 이전 저장 조건이 화면(DOM)에 나타나지 않아야 함", async () => {
  stored = saved(); await openSettings(); await press(btn("기존 맞춤 설정 확인하기"));assert.ok(container.querySelector('[aria-label="최신 서버 관심 조건"]')); await nav("홈"); await nav("MY"); const seen = [];
  const gate = deferred(); fx.on("GET", ME, () => gate.promise).always("GET", ME, () => gate.promise.then(() => json(200, WORKER)));
  const watch = new window.MutationObserver(list => { for (const m of list) for (const n of m.addedNodes) if (/지역 1개 · 품목 1개/.test(n.textContent)) seen.push(n.textContent); }); watch.observe(container, { childList: true, subtree: true });
  await press(byText(container, ".farm-profile-editor-section button", "맞춤 설정")); watch.disconnect(); gate.resolve(json(200, WORKER)); await settle();
  assert.equal(seen.length, 0, "세션 확인 전에 이전 조건이 DOM에 추가됨");
});

test("일자리 맞춤 목록에서 연 관심 조건 설정의 뒤로가기는 원래 목록으로 복귀",async()=>{
 await openMatched();
 await press(btn("관심 조건 설정",matchedBox()));
 assert.ok(container.querySelector('.farm-profile'));
 await press(container.querySelector('.farm-header-back'));
 assert.equal(container.querySelector('.farm-profile'),null);
 assert.ok(matchedBox());
 const selected=container.querySelector('.farm-list-tabs button[aria-pressed="true"]');
 if(selected)assert.equal(selected.textContent,"맞춤 일자리");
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

async function choose(el,value){await act(async()=>{Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype,'value').set.call(el,value);el.dispatchEvent(new window.Event('change',{bubbles:true}));});await settle();}

test("[PR147] 관심 조건 저장 중 계좌 카드로 이동하면 늦은 저장 성공이 계좌 입력을 가리지 않음",async()=>{
 fx.always('GET','/api/farm/me/banking/member-link',()=>ok(noBankLink()))
   .always('GET','/api/farm/me/banking/one-won-verifications/current',()=>ok(noVerification()))
   .always('GET','/api/farm/me/banking/salary-account',()=>ok(noBankAccount()));
 await openSettings();await press(form().querySelector('.farm-preferences-confirm input'));
 const response=deferred();fx.on("PUT",URL_,()=>response.promise);await press(btn("관심 조건 저장",form()));
 await press(byText(container,'.farm-profile-menu-grid button','급여 수령 계좌'));
 await press(btn('은행과 연동하기'));
 const account=container.querySelector('input[name="oneWonAccountNumber"]');
 await act(async()=>setInput(account,"1002000123456"));await settle();
 assert.equal(puts(fx)[0].signal.aborted,false,"카드 전환은 전송 중인 저장을 취소하지 않음");
 response.resolve(ok(saved(1,fields([],[],[]))));await settle();
 assert.equal(container.querySelector('.farm-profile'),null);
 assert.ok(container.querySelector('.farm-banking-card'));
 assert.equal(container.querySelector('input[name="oneWonAccountNumber"]').value,"1002-000-123456");
 assert.equal(puts(fx).length,1);
});
