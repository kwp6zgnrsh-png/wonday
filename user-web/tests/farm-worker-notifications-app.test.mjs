// App 전체에서 근로자 지원·근무 알림 진입·읽음·내 지원 상세 이동을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
// 실제 서버 세션·CSRF 필터·브라우저 포커스는 검증하지 않는다. 상세 화면의 지원 취소·조건 재확인·변경 사유 동작은 기존 해당 App 테스트 담당이며, 여기서는 연결과 "조회만으로 쓰기 없음"만 본다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CAL_PREFIX, LIST_PREFIX, OPTIONS, PREFS, calendar, options, page as homePage, prefs, route } from "./farm-home-tabs-support.mjs";
import { DETAIL_URL as POSTING_DETAIL, detail as postingDetail } from "./farm-job-support.mjs";
import { DETAIL as APP_DETAIL, HISTORY, LIST as APP_LIST, SUMMARY_URL as APP_SUMMARY, detail as appDetail, history, item as appItem, page as appPage } from "./farm-app-history-support.mjs";
import { BASE, CSRF_URL, FIRST_READ_AT, LIST, ME, READ, READ_AT, SUMMARY, T, lists, note, ok, page, puts, readOk } from "./farm-worker-notifications-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, member, items, allowPut;
const settle = async (n = 30) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const fire = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
const $ = s => container.querySelector(s), btn = (l, scope = container) => byText(scope, "button", l);
const box = () => $('[aria-label="근로자 알림"]'), rows = () => [...(box()?.querySelectorAll(".farm-management-applicant") ?? [])];
const bell = () => $('.farm-header-actions [aria-label="알림"]');
const writes = () => fx.calls.filter(c => c.method && c.method !== "GET");
const appCalls = id => fx.calls.filter(c => c.url === APP_DETAIL(id) || c.url.startsWith(`/api/farm/me/applications/${id}/history`));
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); await press(btn(agriworkName, $(".studio-links"))); }
async function toAlerts() { await start(); await press(bell()); assert.ok(box(), "근로자 알림 화면"); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); member = WORKER; allowPut = false;
  items = [note(2, { applicationId: 501, kind: "TERMS_CHANGED" }), note(1, { applicationId: 502, kind: "NOT_SELECTED", readAt: FIRST_READ_AT })];
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
  fx.always("GET", ME, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", PREFS, () => ok(prefs())).always("GET", OPTIONS, () => ok(options()))
    .always("GET", APP_LIST(), () => ok(appPage([appItem(501), appItem(502)]))).always("GET", APP_SUMMARY, () => ok({ totalCount: 2 })).always("GET", "/api/farm/me/favorites/summary", () => ok({ totalCount: 0 }))
    .always("GET", LIST(), () => ok(page(items))).always("GET", SUMMARY, () => ok({ unreadCount: items.filter(n => !n.readAt).length }));
  for (const id of [501, 502]) fx.always("GET", APP_DETAIL(id), () => ok(appDetail(id))).always("GET", HISTORY(id), () => ok(history([], id)));
  route(fx, [
    ["/api/farm/me/favorites/status?", c => ok({ items: c.query.postingIds[0].split(",").map(Number).map(jobPostingId => ({ jobPostingId, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) })],
    [CAL_PREFIX, c => ok(calendar(c.query.month[0]))],
    [LIST_PREFIX, c => ok(homePage([1, 2], { page: Number(c.query.page[0]) }))],
  ]);
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); await settle(4); clock.restore(); delete document.hasFocus;
  assert.deepEqual(fx.unexpected.filter(u => /\/api\/farm\/me\/(notifications|applications)/.test(u)), [], "알림·지원 경로 예상 밖 요청 없음");
  assert.deepEqual(writes().filter(c => !(allowPut && c.method === "PUT" && c.url.startsWith(BASE + "/"))).map(c => c.method + " " + c.url), [], "읽음 외 쓰기 없음(지원 취소·재확인·선정 없음)");
});

test("헤더 알림 진입 전에는 알림 조회 없음, 진입하면 목록·건수만 조회(읽음 PUT 없음)", async () => {
  await start(); assert.equal(lists(fx).length, 0, "진입 전 조회 없음");
  await press(bell()); assert.equal(rows().length, 2); assert.match(box().textContent, /읽지 않은 알림 1건/);
  assert.match(box().textContent, /모집 조건 변경/); assert.match(box().textContent, /모집 마감 · 미선정/);
  assert.equal(lists(fx).length, 1); assert.equal(puts(fx).length, 0);
});
test("읽지 않은 알림을 열면 PUT 1회 성공 뒤 그 지원 ID의 내 지원 상세로 이동, 상세 조회만", async () => {
  allowPut = true; fx.on("PUT", READ(2), () => { items = [{ ...items[0], readAt: READ_AT }, items[1]]; return ok(readOk(2)); });
  await toAlerts(); await press(rows()[0]);
  assert.equal(puts(fx).length, 1); assert.equal(box(), null, "알림 닫힘");
  assert.ok(appCalls(501).some(c => c.url === APP_DETAIL(501)), "지원 501 상세 조회"); assert.equal(appCalls(502).length, 0);
  assert.ok(btn("← 알림으로"), "알림으로 돌아가기");
  await press(btn("← 알림으로")); assert.ok(box(), "다시 알림"); assert.equal(puts(fx).length, 1, "복귀에 자동 PUT 없음");
});
test("이미 읽은 알림은 PUT 없이 바로 상세(조회만으로 쓰기 없음)", async () => {
  await toAlerts(); await press(rows()[1]); assert.equal(puts(fx).length, 0); assert.ok(appCalls(502).length > 0);
});
test("읽음 실패(500)면 상세로 가지 않고 미확정 안내, 재진입·재조회에 자동 PUT 없음", async () => {
  allowPut = true; fx.on("PUT", READ(2), json(500, {}));
  await toAlerts(); await press(rows()[0]); assert.ok(box()); assert.equal(appCalls(501).length, 0);
  assert.match(box().textContent, /알림 2의 읽음 처리 결과가 미확정이에요/);
  await press(btn("← 돌아가기")); await press(bell()); assert.match(box().textContent, /알림 2의 읽음 처리 결과가 미확정이에요/);
  assert.equal(puts(fx).length, 1, "자동 재전송 없음");
});
test("읽음 진행 중 pagehide → PUT 중단, 늦은 응답으로 상세 이동 없음", async () => {
  allowPut = true; const d = deferred(); fx.on("PUT", READ(2), () => d.promise);
  await toAlerts(); await press(rows()[0]); await fire("pagehide"); assert.ok(puts(fx)[0].signal.aborted);
  d.resolve(ok(readOk(2))); await settle(); assert.equal(appCalls(501).length, 0, "늦은 성공으로 상세 이동 없음");
});
test("읽음 진행 중 일반 blur → PUT 유지, 늦은 성공이어도 자동 상세 이동 없음", async () => {
  allowPut = true; const d = deferred(); fx.on("PUT", READ(2), () => d.promise);
  await toAlerts(); await press(rows()[0]); await fire("blur"); assert.equal(puts(fx)[0].signal.aborted, false);
  d.resolve(ok(readOk(2))); await settle(); assert.equal(appCalls(501).length, 0);
});
for (const [l, who] of [["로그아웃", null], ["다른 근로자", { ...WORKER, id: WORKER.id + 1 }], ["고용주 역할", { ...WORKER, role: "EMPLOYER" }]])
  test("blur 뒤 " + l + " 복귀 → 근로자 알림 목록 숨김, 쓰기 없음", async () => {
    await toAlerts(); await fire("blur"); member = who; await fire("focus");
    assert.equal(rows().length, 0, "이전 근로자 알림 비노출");
  });

for(const read of [false,true])test("[회귀 PR142-1] "+(read?"읽은":"미읽음")+" 알림 → 지원 상세 → 원래 공고 상세 표시",async()=>{
 const appId=read?502:501;
 allowPut=!read;
 if(!read)fx.on("PUT",READ(2),()=>ok(readOk(2)));
 fx.always("GET",POSTING_DETAIL(10),()=>ok(postingDetail(10,{title:"[가상] 알림에서 연 원래 공고"})));
 await toAlerts();await press(rows()[read?1:0]);
 assert.ok($(".farm-application-detail"));assert.ok(appCalls(appId).length>0);
 await press(btn("원래 공고 보기"));
 assert.ok(fx.calls.some(c=>c.url===POSTING_DETAIL(10)));
 assert.ok($(".farm-job-detail"),"알림 지원 상세보다 공고 상세를 표시");
 assert.match($(".farm-job-detail").textContent,/알림에서 연 원래 공고/);
 assert.equal($(".farm-application-detail"),null);assert.equal(box(),null);
 assert.equal(puts(fx).length,read?0:1,"공고 열기로 추가 읽음 PUT 없음");
});
