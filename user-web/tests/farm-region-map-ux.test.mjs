import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { page, posting, range } from "./farm-job-support.mjs";
import { options } from "./farm-job-server-search-support.mjs";

installDom();
const React = await import("react"), { act, createElement: h } = React, { createRoot } = await import("react-dom/client");
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, listReply;
const settle = async () => { await act(async () => { await flush(30); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => click(el)); await settle(); };
const btn = label => byText(container, "button", label);
const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?")).map(c => new URL("http://local" + c.url).searchParams);

beforeEach(async () => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([20000, 15000]); listReply = null;
  fx.always("GET", "/api/farm/auth/me", () => json(200, WORKER))
    .always("GET", "/api/farm/auth/csrf", () => json(200, CSRF))
    .always("GET", "/api/farm/job-search/options", () => json(200, options()))
    .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }));
  const delegate = globalThis.fetch;
  globalThis.fetch = (input, init = {}) => {
    const url = String(input);
    if (url.startsWith("/api/farm/job-postings?")) fx.always("GET", url, call => listReply ? listReply(new URL("http://local" + url).searchParams, call) : json(200, page([posting(1)])));
    if (url.startsWith("/api/farm/me/favorites/status?")) fx.always("GET", url, () => json(200, { items: new URL("http://local" + url).searchParams.get("postingIds").split(",").map(Number).map(jobPostingId => ({ jobPostingId, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) }));
    return delegate(input, init);
  };
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await press(byText(container, ".studio-links button", agriworkName));
  await press(byText(container, ".bottom-nav button", "일자리"));
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/api/farm/")), []);
});

test("지역 탭은 경기도 지도를 표시하고 선택한 실제 코드로 첫 페이지 조회", async () => {
  await press(btn("지역별 일자리"));
  assert.ok(container.querySelector('svg[aria-label="경기도 시·군 선택 지도"]'));
  assert.equal(container.querySelector('[aria-label="공고 서버 상세검색"]'), null);
  assert.equal(lists().at(-1).get("regions"), "41");
  await press(container.querySelector('path[aria-label="이천시 선택"]'));
  assert.equal(lists().at(-1).get("regions"), "41500");
  assert.equal(lists().at(-1).get("page"), "0");
  assert.doesNotMatch(container.querySelector(".farm-region-map").textContent, /모집 공고 \d+건/);
  await press(btn("경기도 전체")); assert.equal(lists().at(-1).get("regions"), "41");
});

test("지도 지역 검색이 저장된 상세검색어를 덮어쓰지 않음", async () => {
  const input = container.querySelector('input[aria-label="공고 검색어"]');
  await act(async () => setInput(input, "사과")); await press(btn("적용"));
  assert.equal(lists().at(-1).get("q"), "사과");
  await press(btn("지역별 일자리")); await press(container.querySelector('path[aria-label="수원시 선택"]'));
  assert.equal(lists().at(-1).get("regions"), "41110"); assert.equal(lists().at(-1).get("q"), null);
  await press(btn("일자리 상세검색")); assert.equal(lists().at(-1).get("q"), "사과");
});

test("선택지에 없는 지도 지역은 임의 코드로 검색하지 않음", async () => {
  await press(btn("지역별 일자리")); const n = lists().length;
  await press(container.querySelector('path[aria-label="가평군 선택"]'));
  assert.equal(lists().length, n); assert.match(container.textContent, /선택한 지역 정보를 확인하지 못했어요/);
});

// ── 검증자 보완(2026-12-04): 중점 검증 항목 중 위 3개 테스트가 다루지 않는 경계. 기존 테스트·기대값은 바꾸지 않았다. 모든 fetch는 모의다. ──
const ME = "/api/farm/auth/me", OPTIONS = "/api/farm/job-search/options";
const mapEl = () => container.querySelector('svg[aria-label="경기도 시·군 선택 지도"]');
const region = name => container.querySelector(`path[aria-label="${name} 선택"]`);
const cards = () => [...container.querySelectorAll(".farm-job-card")];
const keys = s => [...new Set(s.keys())].sort();
const fire = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
async function choose(el, v) { await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); }

test("[보완] 2페이지까지 본 뒤 지도 지역을 바꾸면 page=0부터 다시 조회하고 이전 카드는 남지 않음", async () => {
  listReply = s => json(200, s.get("page") === "1" ? page([posting(21)], { page: 1 }) : s.get("regions") === "41500" ? page([posting(77, { title: "[가상] 이천 공고" })]) : page(range(1, 20), { hasNext: true }));
  await press(btn("지역별 일자리")); await press(btn("다음 공고 불러오기"));
  assert.equal(lists().at(-1).get("page"), "1"); assert.equal(lists().at(-1).get("regions"), "41");
  const d = deferred(); listReply = () => d.promise; await press(region("이천시"));
  assert.equal(lists().at(-1).get("regions"), "41500"); assert.equal(lists().at(-1).get("page"), "0");
  assert.equal(cards().length, 0, "새 지역 응답 전 이전 지역 카드 숨김");
  d.resolve(json(200, page([posting(77, { title: "[가상] 이천 공고" })]))); await settle(); assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["[가상] 이천 공고"]);
});

test("[보완] 상세검색의 검색어·날짜를 적용한 뒤에도 지도 요청은 regions·page·size만, 상세검색으로 돌아오면 조건 보존", async () => {
  const form = () => container.querySelector('form[aria-label="공고 서버 상세검색"]');
  await act(async () => setInput(container.querySelector('input[aria-label="공고 검색어"]'), "배")); await settle();
  await act(async () => setInput(form().querySelector("input[type=date]"), "2026-12-20")); await settle(); await press(byText(form(), "button", "날짜 추가"));
  await press(btn("적용")); assert.equal(lists().at(-1).get("q"), "배"); assert.deepEqual(lists().at(-1).getAll("dates"), ["2026-12-20"]);
  const n = lists().length; await press(btn("지역별 일자리")); await press(region("이천시"));
  for (const s of lists().slice(n)) assert.deepEqual(keys(s), ["page", "regions", "size"], "지도 요청에 상세검색 조건 없음");
  await press(btn("일자리 상세검색")); const back = lists().at(-1);
  assert.equal(back.get("q"), "배"); assert.deepEqual(back.getAll("dates"), ["2026-12-20"]); assert.notEqual(back.get("regions"), "41500", "상세검색에 지도 지역이 섞이지 않음");
});

test("[보완] 키보드 Enter·Space로 지도 지역 선택, 선택 상태 표시", async () => {
  await press(btn("지역별 일자리"));
  await act(async () => { region("이천시").dispatchEvent(new window.KeyboardEvent("keydown", { key: "Enter", bubbles: true })); }); await settle();
  assert.equal(lists().at(-1).get("regions"), "41500"); assert.equal(region("이천시").getAttribute("aria-pressed"), "true");
  await act(async () => { region("수원시").dispatchEvent(new window.KeyboardEvent("keydown", { key: " ", bubbles: true })); }); await settle();
  assert.equal(lists().at(-1).get("regions"), "41110"); assert.equal(region("이천시").getAttribute("aria-pressed"), "false");
});

test("[보완] 목록형 선택(근무지역 선택)에도 건수 없이 실제 코드로 조회, 선택지에 없는 지역은 요청 없음", async () => {
  await press(btn("지역별 일자리")); await press(btn("근무지역 선택"));
  const select = container.querySelector(".farm-region-select select");
  assert.ok(select); for (const o of select.options) assert.doesNotMatch(o.textContent, /건\)/, "선택지에 페이지 기준 건수 없음");
  await choose(select, "수원시"); assert.equal(lists().at(-1).get("regions"), "41110"); assert.equal(lists().at(-1).get("page"), "0");
  const n = lists().length; await choose(container.querySelector(".farm-region-select select"), "가평군"); assert.equal(lists().length, n);
  assert.ok(lists().every(s => ["41", "41110", "41500", null].includes(s.get("regions"))), "임의 코드 요청 없음");
});

test("[보완] 지도 영역 안내·선택 문구에 현재 페이지 건수를 지역 전체 건수처럼 표시하지 않음(목록 20건이어도)", async () => {
  listReply = () => json(200, page(range(1, 20), { hasNext: true }));
  await press(btn("지역별 일자리")); await press(region("이천시"));
  const box = container.querySelector('[aria-label="시·군별 모집 현황"]');
  assert.doesNotMatch(box.textContent, /\d+\s*건/); assert.ok(![...box.querySelectorAll("path")].some(p => /\d+건/.test(p.getAttribute("aria-label"))));
  assert.equal(box.querySelectorAll("path.has-jobs").length, 0);
});

test("[보완] 지역 선택지 조회 실패 시 지도·임의 코드 검색 없음, 다시 조회 버튼 제공", async () => {
  fx.always("GET", OPTIONS, () => json(500, {})); listReply = null;
  await root.unmount(); container.remove(); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle(); await press(byText(container, ".studio-links button", agriworkName)); await press(byText(container, ".bottom-nav button", "일자리"));
  await press(btn("지역별 일자리"));
  assert.equal(mapEl(), null); assert.ok(byText(container, '[aria-label="시·군별 모집 현황"] button', "지역 목록 다시 조회"));
  assert.ok(lists().every(s => [null, "41"].includes(s.get("regions"))), "경기도 전체 외 지역 코드 요청 없음");
});


test("[보완] 찜 세션 확인 대기는 상태 문구만(오류·버튼 없음), 실제 실패에만 오류·재확인, 재확인 중 중복 호출 없음", async () => {
  const notice = () => container.querySelector('aside[aria-label="찜 처리 안내"]'), waiting = () => container.querySelector(".farm-favorite-session-status");
  const gate = deferred(); fx.always("GET", ME, () => gate.promise.then(r => json(r, r === 200 ? WORKER : {})));
  await fire("blur"); await fire("focus");
  assert.ok(waiting(), "대기 상태 문구"); assert.match(waiting().textContent, /찜 상태를 확인하고 있어요/); assert.equal(notice(), null, "대기 중 오류 카드·로그인 확인 버튼 없음");
  gate.resolve(500); await settle();
  assert.ok(notice(), "실제 실패 안내"); assert.ok(notice().querySelector('[role="alert"]')); const b = byText(notice(), "button", "찜 로그인 상태 확인"); assert.ok(b); assert.equal(b.disabled, false);
  const gate2 = deferred(); let meCalls = 0; fx.always("GET", ME, () => { meCalls++; return gate2.promise.then(r => json(r, WORKER)); });
  await act(async () => { click(b); click(b); }); await settle();
  const lock = notice() && byText(notice(), "button", "찜 로그인 상태 확인");
  assert.ok(lock && lock.getAttribute("aria-disabled") === "true", "재확인 중 복구 버튼과 초점 유지, 동작은 잠금");
  const first = meCalls; if (lock) { await act(async () => { click(lock); }); await settle(); } assert.equal(meCalls, first, "재확인 중 추가 조작으로 세션 조회 늘지 않음");
  gate2.resolve(200); await settle();
  assert.equal(notice(), null); assert.equal(waiting(), null, "복구 뒤 안내 없음");
});

test("[보완] 지도 선택 뒤 다른 근로자로 바뀐 것이 확인되면 지도·이전 선택을 숨기고 이전 지역(41500)으로 다시 조회하지 않음", async () => {
  // 새 회원으로 다시 로그인한 뒤 경기도 전체(41)부터 시작하는지는 App의 회원별 상태(mapRegion.memberId 비교·key=farmMemberId)를 정적으로만 확인했다.
  await press(btn("지역별 일자리")); await press(region("이천시")); assert.equal(lists().at(-1).get("regions"), "41500");
  const n = lists().length; fx.always("GET", ME, () => json(200, { ...WORKER, id: WORKER.id + 1, name: "가상 근로자2" }));
  await fire("blur"); await fire("focus");
  assert.equal(mapEl(), null, "계정 변경 확인 뒤 지도 숨김"); assert.equal(container.querySelector('path[aria-pressed="true"]'), null);
  assert.ok([...container.querySelectorAll('[role="alert"]')].some(a => /로그인 계정이 변경/.test(a.textContent)), "계정 변경 안내");
  const b = btn("로그인 상태 확인"); if (b) await press(b);
  assert.ok(lists().slice(n).every(s => s.get("regions") !== "41500"), "이전 회원 지역으로 재조회 없음"); assert.equal(cards().length, 0, "이전 목록 카드 숨김");
});

test("[회귀 O-4] 지역 오류 후 목록 재조회는 이전 오류를 지우고 실패 안내·정상 복구를 구분", async () => {
  await press(btn("지역별 일자리"));
  await press(region("가평군"));
  const box = () => container.querySelector('[aria-label="시·군별 모집 현황"]');
  assert.match(box().textContent, /선택한 지역 정보를 확인하지 못했어요/);
  const n = lists().length;
  const gate = deferred();
  fx.always("GET", OPTIONS, () => gate.promise);
  await press(byText(box(), "button", "지역 목록 다시 조회"));
  assert.doesNotMatch(box().textContent, /선택한 지역 정보를 확인하지 못했어요/);
  assert.equal(box().querySelector('[role="alert"]'), null, "재조회 대기는 과거 오류로 표시하지 않음");
  assert.match(box().textContent, /지도 지역을 확인하고 있어요/);
  gate.resolve(json(500, {})); await settle();
  assert.ok(box().querySelector('[role="alert"]'), "현재 조회 실패는 숨기지 않음");
  assert.equal(mapEl(), null);
  assert.doesNotMatch(box().textContent, /선택한 지역 정보를 확인하지 못했어요/);
  fx.always("GET", OPTIONS, () => json(200, options()));
  await press(byText(box(), "button", "지역 목록 다시 조회"));
  assert.ok(mapEl());
  assert.equal(box().querySelector('[role="alert"]'), null, "새 선택 없이 정상 조회만으로 오류 안내 해제");
  assert.equal(lists().length, n, "선택지 재조회만으로 임의 지역 검색하지 않음");
  await press(region("이천시"));
  assert.equal(lists().at(-1).get("regions"), "41500");
});

for (const mode of ["탭 재진입", "지역 목록 재조회"]) test("[회귀 PR141-1] " + mode + "에서 선택한 시·군이 빠지면 표시·검색 모두 경기도 전체로 전환", async () => {
  await press(btn("지역별 일자리")); await press(region("이천시"));
  assert.equal(lists().at(-1).get("regions"), "41500");
  if (mode === "지역 목록 재조회") await press(region("가평군"));
  else await press(btn("일자리 상세검색"));
  const catalog = options();
  fx.always("GET", OPTIONS, () => json(200, { ...catalog, districts: catalog.districts.filter(d => d.code !== "41500") }));
  listReply = q => q.get("regions") === "41500" ? json(400, { code: "INVALID_SEARCH" }) : json(200, page([posting(1)]));
  if (mode === "지역 목록 재조회") await press(btn("지역 목록 다시 조회"));
  else await press(btn("지역별 일자리"));
  assert.ok(mapEl());
  assert.equal(container.querySelector('path[aria-pressed="true"]'), null);
  assert.equal(container.querySelector(".farm-region-map-selection"),null);
  assert.equal(lists().at(-1).get("regions"), "41");
  assert.equal(lists().at(-1).get("page"), "0");
  assert.ok(cards().length > 0, "제거된 코드의 400을 반복하지 않고 전체 검색 복구");
  const n = lists().length;
  await press(btn("경기도 전체"));
  assert.ok(lists().slice(n).every(q => q.get("regions") === "41"), "이후에도 제거된 코드 재사용 없음");
});

for (const moveFocus of [false, true]) test("[회귀 PR141-2] 찜 재확인 재실패 후 " + (moveFocus ? "사용자가 옮긴 초점 유지" : "복구 버튼 초점 유지"), async () => {
  const notice = () => container.querySelector('aside[aria-label="찜 처리 안내"]');
  fx.always("GET", ME, () => json(500, {})); await fire("blur"); await fire("focus");
  const button = byText(notice(), "button", "찜 로그인 상태 확인");
  assert.ok(button); button.focus();
  const gate = deferred(); let calls = 0;
  fx.always("GET", ME, () => { calls++; return gate.promise.then(() => json(500, {})); });
  await press(button);
  assert.equal(byText(notice(), "button", "찜 로그인 상태 확인"), button, "재확인 중 같은 컨트롤 유지");
  assert.equal(document.activeElement, button);
  assert.equal(button.getAttribute("aria-disabled"), "true");
  assert.equal(notice().querySelector('[role="alert"]'), null);
  assert.ok(notice().querySelector('[role="status"]'));
  const n = calls; await press(button); assert.equal(calls, n, "잠긴 컨트롤의 중복 요청 없음");
  const target = moveFocus ? btn("지역별 일자리") : button;
  if (moveFocus) target.focus();
  gate.resolve(); await settle();
  assert.equal(document.activeElement, target);
  assert.equal(byText(notice(), "button", "찜 로그인 상태 확인"), button);
  assert.equal(button.getAttribute("aria-disabled"), null);
  assert.ok(notice().querySelector('[role="alert"]'));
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
