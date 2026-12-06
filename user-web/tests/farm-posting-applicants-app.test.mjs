// App 전체에서 공고별 지원자별 보기와 기존 상세 연결을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detail, detailCalls, item, page } from "./farm-applicants-support.mjs";
import { CSRF_URL, SELECT_URL, receiptBody, selectCalls } from "./farm-selection-support.mjs";
import { ME, URL_, date, gpage, groupCalls, person, withdrawn } from "./farm-posting-applicants-support.mjs";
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
test("진입은 버튼을 눌러야 조회, 사람은 한 번·날짜는 모두, 전체 인원으로 표시하지 않음", async () => {
  await toPosting(); assert.equal(groupCalls(fx).length, 0); assert.equal([...container.querySelectorAll("button")].filter(b => b.textContent === "이 날짜 지원자 조회").length, 2, "기존 날짜 카드 유지");
  await press(btn("공고 지원자별 보기")); assert.equal(box().querySelectorAll(".farm-posting-applicant").length, 1); assert.equal(box().querySelectorAll("li button").length, 2); assert.equal(box().querySelector(".farm-posting-applicant h4").textContent,"가상 지원자 1"); assert.doesNotMatch(box().textContent, /지원자 \d+명|총 \d+명|01012345671/); assert.match(box().textContent, /010-\*\*\*\*-5671/);
});
test("상태 9가지 표시와 지원 취소·미선정 구분", async () => {
  const rows = [["PENDING", "PENDING", "지원 대기"], ["SELECTED", "CONFIRMED", "근무 확정"], ["NOT_SELECTED", "NOT_SELECTED", "미선정"], ["NOT_SELECTED", "WITHDRAWN", "지원 취소"], ["CANCELLED", "CANCELLED", "근무·모집 취소"], ["SELECTED", "EARLY_ENDED", "조기 종료"], ["SELECTED", "COMPLETED", "완료"], ["SELECTED", "UNKNOWN", "확인 필요"]];
  fx.on("GET", URL_(), json(200, gpage([person(1, rows.map(([status, workStatus], i) => date(i + 1, { workScheduleId: 11 + i, status, workStatus, notSelectedReasonCode: workStatus === "WITHDRAWN" ? "WORKER_WITHDRAWN" : null })))]))); await open();
  assert.deepEqual([...box().querySelectorAll("li button")].map(b => b.querySelector("small").textContent.split(" · ")[0]), rows.map(r => r[2])); assert.deepEqual([...box().querySelectorAll(".farm-applicant-filters button")].map(b => b.textContent), ["전체", ...rows.map(r => r[2]).filter(label=>label!=="확인 필요")]);
});
test("필터·개수 변경은 커서 없이 처음부터, 빈 결과 안내", async () => {
  fx.on("GET", URL_(), json(200, gpage([person(1)], { hasMore: true, nextCursor: "c1" }))).on("GET", URL_({ cursor: "c1" }), json(200, gpage([person(2)]))); await open(); await press(btn("다음 페이지")); assert.equal(lastQuery().cursor, "c1"); assert.match(box().textContent, /가상 지원자 2/); assert.equal(btn("다음 페이지"), undefined, "마지막 페이지");
  await filter("지원 취소"); assert.deepEqual(lastQuery(), { status: "WITHDRAWN", limit: "20" }); assert.match(box().textContent, /조건에 맞는 지원자가 없어요/); await choose("50"); assert.deepEqual(lastQuery(), { status: "WITHDRAWN", limit: "50" });
});
test("커서 거절 → 다시 조회는 처음부터", async () => { fx.on("GET", URL_(), json(200, gpage([person(1)], { hasMore: true, nextCursor: "c1" }))).on("GET", URL_({ cursor: "c1" }), json(400, { code: "INVALID_CURSOR" })); await open(); await press(btn("다음 페이지")); assert.equal(box().querySelector(".farm-posting-applicant"), null); await press(btn("다시 조회", box())); assert.equal(lastQuery().cursor, undefined); assert.ok(box().querySelector(".farm-posting-applicant")); });
test("조회 실패와 빈 결과를 구분, 다시 조회", async () => { fx.on("GET", URL_(), json(500, {})); await open(); assert.doesNotMatch(box().textContent, /조건에 맞는 지원자가 없어요/); await press(btn("다시 조회", box())); assert.ok(box().querySelector(".farm-posting-applicant")); });
for (const [i, url] of [[0, DETAIL_URL(101)], [1, DETAIL_URL(102, 1, 12)]]) test("날짜 버튼 " + (i + 1) + " → 정확한 일정·지원 ID의 기존 상세, 뒤로 가면 지원자별 보기", async () => { await open(); await press(box().querySelectorAll("li button")[i]); assert.deepEqual(detailCalls(fx).map(c => c.url), [url]); assert.match($(".farm-applicant-detail").textContent, new RegExp("지원 번호 " + (101 + i))); await press(btn("← ")); assert.ok(box()); });
test("[회귀 G-1] 상세에서 돌아오면 고른 필터가 유지되어야 함", async () => { await open(); await filter("지원 대기"); await press(box().querySelector("li button")); await press(btn("← ")); assert.equal([...box().querySelectorAll(".farm-applicant-filters button")].find(b => b.getAttribute("aria-pressed") === "true").textContent, "지원 대기"); });
test("[회귀 G-1] 화면을 떠났다 복귀(pagehide→pageshow)하면 고른 필터가 유지되어야 함", async () => { await open(); await filter("지원 대기"); await fire("pagehide"); assert.equal(text().includes("가상 지원자 1"), false); await fire("pageshow", { persisted: true }); await settle(); assert.ok(box()); assert.equal([...box().querySelectorAll(".farm-applicant-filters button")].find(b => b.getAttribute("aria-pressed") === "true").textContent, "지원 대기"); });
test("[회귀 G-3] 지원자별 보기에서 연 상세의 뒤로 버튼은 실제로 가는 곳을 안내해야 함", async () => { await open(); await press(box().querySelector("li button")); const label = btn("← ").textContent; await press(btn("← ")); assert.ok(box()); assert.doesNotMatch(label, /날짜별 모집 현황으로/); });
test("blur 즉시 숨김, 같은 회원 복귀는 필터 유지하고 재조회", async () => { await open(); await filter("지원 대기"); await fire("blur"); assert.equal(text().includes("가상 지원자 1"), false); await fire("focus"); await settle(); assert.match(box().textContent, /가상 지원자 1/); assert.equal(lastQuery().status, "PENDING"); });
for (const [l, m] of [["로그아웃", null], ["다른 고용주", { ...EMPLOYER, id: 2003 }], ["근로자", { ...WORKER, id: EMPLOYER.id }]]) test("복귀에서 " + l + " → 이름·번호·상세 버튼이 남지 않음", async () => { await open(); await fire("blur"); member = m; await fire("focus"); await settle(); assert.doesNotMatch(text(), /가상 지원자 1|\*\*\*\*-5671/); assert.ok(btn("로그인 상태 확인")); });
test("조회 403 → 로그인 확인, 이전 자료 없음", async () => { await open(); fx.on("GET", URL_({ status: "PENDING" }), json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); await filter("지원 대기"); assert.equal(box().querySelector(".farm-posting-applicant"), null); assert.ok(btn("로그인 상태 확인", box())); });
test("뒤로 → 기존 날짜별 화면", async () => { await open(); await press(btn("← 날짜별 모집 현황으로")); assert.equal(box(), null); assert.ok(btn("이 날짜 지원자 조회")); });
test("상세를 떠난 뒤 늦은 상세 응답은 표시하지 않음", async () => { const late = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), () => late.promise); await open(); await press(box().querySelector("li button")); await press(btn("← ")); late.resolve(json(200, detail(1))); await settle(); assert.equal($(".farm-applicant-detail"), null); assert.ok(box()); });
test("지원자별 보기로 연 상세의 선정: 공고 재조회 중 요청·상세 유지, 본문은 조건 버전만", async () => {
  allowWrites = true; await open(); await press(box().querySelector("li button")); const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), () => late.promise); await press(btn("이 근로자 선정", $(".farm-applicant-selection"))); await press(byText($("[role=dialog]"), "button", "선정 확정")); assert.equal(selectCalls(fx).length, 1);
  await press(btn("내 공고 새로고침")); assert.equal(selectCalls(fx)[0].signal.aborted, false); assert.match(text(), /지원 번호 101/); late.resolve(json(201, receiptBody())); await settle(); assert.match($('[aria-label="지원자 선정"]').textContent, /선정을 완료했어요/); assert.equal(selectCalls(fx).length, 1);
});
test("지원자별 보기로 연 상세의 선정: 전송 중 실제 이탈 → 중단·미확정 보존, 자동 재전송 없음", async () => {
  allowWrites = true; await open(); await press(box().querySelector("li button")); const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), () => late.promise); await press(btn("이 근로자 선정", $(".farm-applicant-selection"))); await press(byText($("[role=dialog]"), "button", "선정 확정")); await press(btn("← "));
  assert.equal(selectCalls(fx)[0].signal.aborted, true); late.resolve(json(201, receiptBody())); await settle(); assert.doesNotMatch(text(), /선정을 완료했어요/); await press(box().querySelector("li button")); assert.match(text(), /선정 요청이 전송됐을 수 있어요/); assert.equal(selectCalls(fx).length, 1);
  fx.on("POST", SELECT_URL(), json(200, receiptBody())); await press(btn("선정 결과 다시 확인")); assert.equal(selectCalls(fx)[0].init.body, selectCalls(fx)[1].init.body);
});

// 재검증 보완(g1-g3-recheck): 조회 인원·페이지 유지, 뒤로 버튼 문구 양쪽
test("[회귀] 조회 인원·다음 페이지가 상세 왕복 뒤에도 유지", async () => {
  fx.on("GET", URL_({ limit: 50 }), json(200, gpage([person(1)], { hasMore: true, nextCursor: "c50" }))).on("GET", URL_({ limit: 50, cursor: "c50" }), json(200, gpage([person(2, [date(1)])])));
  await open(); await choose("50"); await press(btn("다음 페이지")); assert.match(box().textContent, /가상 지원자 2/);
  fx.on("GET", URL_({ limit: 50, cursor: "c50" }), json(200, gpage([person(2, [date(1)])])));
  await press(box().querySelector("li button")); await press(btn("← 지원자별 보기로"));
  assert.equal(box().querySelector("select").value, "50"); assert.deepEqual(lastQuery(), { status: "ALL", limit: "50", cursor: "c50" }); assert.match(box().textContent, /가상 지원자 2/);
});
test("[회귀] 지원자별 보기에서 연 상세의 뒤로 버튼 문구는 '지원자별 보기로'", async () => { await open(); await press(box().querySelector("li button")); assert.equal(btn("← 지원자별 보기로")?.getAttribute("aria-label"), "← 지원자별 보기로"); assert.equal(btn("← 날짜별 모집 현황으로"), undefined); });
test("[회귀] 날짜별로 연 상세는 기존 문구·동작 유지 (지원자별 보기를 다녀온 뒤에도)", async () => {
  await open(); await press(btn("← 날짜별 모집 현황으로")); assert.equal(box(), null);
  await press(btn("이 날짜 지원자 조회")); const back = btn("← 날짜별 모집 현황으로"); assert.ok(back, "날짜별 진입 문구"); assert.equal(btn("← 지원자별 보기로"), undefined);
  await press(back); assert.equal(box(), null); assert.ok(btn("이 날짜 지원자 조회"));
});
