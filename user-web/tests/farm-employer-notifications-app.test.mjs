// App 전체에서 고용주 지원 알림 진입·읽음·상세 이동을 확인한다(검증자 작성, 2026-12-04). 모든 fetch는 모의 함수다.
// 실제 서버 세션·CSRF 필터·브라우저 포커스는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detail, detailCalls, item, page as apage } from "./farm-applicants-support.mjs";
import { CSRF_URL, FIRST_READ_AT, LIST, ME, READ, READ_AT, SUMMARY, T, lists, note, ok, page, puts, readOk } from "./farm-employer-notifications-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, clock, root, container, member, items, allowPut;
const settle = async (n = 24) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const fire = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent, btn = (l, scope = container) => byText(scope, "button", l);
const box = () => $('[aria-label="고용주 지원 알림"]'), rows = () => [...(box()?.querySelectorAll(".farm-management-applicant") ?? [])];
const writes = () => fx.calls.filter(c => c.method !== "GET");
async function start() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); await press(btn(agriworkName, $(".studio-links"))); }
async function toAlerts() { await start(); await press(byText(container, ".bottom-nav button", "이력서 알림")); assert.ok(box(), "고용주 알림 화면"); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); member = EMPLOYER; allowPut = false;
  items = [note(2, { applicationId: 101 }), note(1, { applicationId: 102, readAt: FIRST_READ_AT })];
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
  fx.always("GET", ME, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => json(200, mineBody([empPosting(1, { title: "[가상] 사과 수확", schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 2 })] })])))
    .always("GET", LIST_URL(), () => json(200, apage([item(1), item(2)]))).always("GET", DETAIL_URL(101), () => json(200, detail(1))).always("GET", DETAIL_URL(102), () => json(200, detail(2)))
    .always("GET", LIST(), () => ok(page(items))).always("GET", SUMMARY, () => ok({ unreadCount: items.filter(n => !n.readAt).length }));
});
afterEach(async () => {
  await act(async () => root.unmount()); container.remove(); await settle(4); clock.restore(); delete document.hasFocus;
  assert.deepEqual(fx.unexpected.filter(u => /\/api\/farm\//.test(u)), []);
  assert.deepEqual(writes().filter(c => !(allowPut && c.method === "PUT" && c.url.startsWith("/api/farm/me/notifications/"))).map(c => c.method + " " + c.url), [], "선정·추가 쓰기 없음");
});

test("하단 이력서 알림 진입: 목록·건수 조회만, 읽음·선정 쓰기 없음", async () => {
  await start(); assert.equal(lists(fx).length, 0, "탭 진입 전 조회 없음");
  await press(byText(container, ".bottom-nav button", "이력서 알림"));
  assert.equal(rows().length, 2); assert.match(box().textContent, /읽지 않은 알림 1건/); assert.match(box().textContent, /가상 지원자/);
  assert.equal(lists(fx).length, 1); assert.equal(puts(fx).length, 0);
});
test("재진입(다른 탭 → 이력서 알림)은 다시 조회만, 읽음 PUT 없음", async () => {
  await toAlerts(); await press(byText(container, ".bottom-nav button", "내 공고")); assert.equal(box(), null);
  await press(byText(container, ".bottom-nav button", "이력서 알림")); assert.ok(box()); assert.equal(lists(fx).length, 2); assert.equal(puts(fx).length, 0);
});
test("읽지 않은 알림을 열면 읽음 성공 확인 뒤 정확한 공고·날짜·지원 ID의 기존 상세로 이동", async () => {
  allowPut = true; fx.on("PUT", READ(2), () => { items = [{ ...items[0], readAt: READ_AT }, items[1]]; return ok(readOk(2)); });
  await toAlerts(); await press(rows()[0]);
  assert.equal(puts(fx).length, 1); assert.equal(puts(fx)[0].url, READ(2));
  assert.deepEqual(detailCalls(fx).map(c => c.url), [DETAIL_URL(101)]); assert.match($(".farm-applicant-detail").textContent, /지원 번호 101/);
  assert.equal(box(), null, "알림 목록에서 상세로 전환");
});
test("이미 읽은 알림은 PUT 없이 기존 상세로 이동", async () => {
  await toAlerts(); await press(rows()[1]); assert.equal(puts(fx).length, 0); assert.deepEqual(detailCalls(fx).map(c => c.url), [DETAIL_URL(102)]);
});
test("상세의 기존 뒤로(날짜별 현황) → 하단 이력서 알림 재진입은 목록 재조회만, 읽음 재전송 없음", async () => {
  allowPut = true; fx.on("PUT", READ(2), ok(readOk(2))); await toAlerts(); await press(rows()[0]); const n = lists(fx).length;
  await press(btn("← 날짜별 모집 현황으로")); assert.equal(box(), null); assert.ok(btn("이 날짜 지원자 조회"), "기존 날짜별 현황");
  await press(byText(container, ".bottom-nav button", "이력서 알림")); assert.ok(box()); assert.equal(lists(fx).length, n + 1); assert.equal(puts(fx).length, 1);
});
test("읽음 500 → 이동하지 않고 미확정 안내, 자동 PUT 없음", async () => {
  allowPut = true; fx.on("PUT", READ(2), json(500, {})); await toAlerts(); await press(rows()[0]);
  assert.equal(detailCalls(fx).length, 0); assert.ok(box()); assert.match(box().textContent, /알림 2의 읽음 처리 결과가 미확정이에요/);
  await fire("blur"); await fire("focus"); assert.equal(puts(fx).length, 1, "자동 PUT 없음");
});
test("읽음 전 CSRF 실패 → PUT·이동 없음", async () => {
  fx.on("GET", CSRF_URL, json(500, {})); await toAlerts(); await press(rows()[0]); assert.equal(puts(fx).length, 0); assert.equal(detailCalls(fx).length, 0);
});
test("읽음 진행 중 blur → 정보 숨김, PUT 유지, 늦은 성공으로 자동 이동하지 않음", async () => {
  allowPut = true; const d = deferred(); fx.on("PUT", READ(2), () => d.promise); await toAlerts(); await press(rows()[0]);
  await fire("blur"); assert.equal(rows().length, 0, "blur 즉시 숨김"); assert.equal(puts(fx)[0].signal.aborted, false);
  await act(async () => { d.resolve(ok(readOk(2))); }); await settle(); assert.equal(detailCalls(fx).length, 0, "늦은 자동 이동 없음");
});
test("읽음 진행 중 blur → 늦은 성공 → focus 복귀 시 알림을 다시 확인해 보여야 함", async () => {
  allowPut = true; const d = deferred(); fx.on("PUT", READ(2), () => d.promise); await toAlerts(); await press(rows()[0]);
  await fire("blur"); await act(async () => { d.resolve(ok(readOk(2))); }); await settle(); const n = lists(fx).length;
  items = [{ ...items[0], readAt: READ_AT }, items[1]]; await fire("focus");
  assert.equal(lists(fx).length, n + 1, "복귀 재조회"); assert.equal(rows().length, 2, "알림 다시 표시");
});
test("읽음 진행 중 pagehide → PUT 중단, 이동 없음, 복귀 뒤 미확정 안내", async () => {
  allowPut = true; const d = deferred(); fx.on("PUT", READ(2), () => d.promise); await toAlerts(); await press(rows()[0]);
  await fire("pagehide"); assert.ok(puts(fx)[0].signal.aborted); await fire("pageshow");
  assert.equal(detailCalls(fx).length, 0); assert.match(box().textContent, /알림 2의 읽음 처리 결과가 미확정이에요/); assert.equal(puts(fx).length, 1);
});
for (const [l, m] of [["로그아웃", null], ["다른 고용주", { ...EMPLOYER, id: EMPLOYER.id + 1 }], ["근로자 역할", { ...EMPLOYER, role: "WORKER" }]])
  test("복귀에서 " + l + " 확인 → 이전 알림 숨김, 로그인 상태 확인, 쓰기 없음", async () => {
    await toAlerts(); await fire("blur"); member = m; await fire("focus");
    assert.doesNotMatch(text(), /가상 지원자/); assert.equal(rows().length, 0); assert.ok(btn("로그인 상태 확인"));
  });
test("상단 종 모양 진입: 같은 고용주 알림, 읽음 성공 뒤 모달 닫고 정확한 상세로 이동", async () => {
  allowPut = true; fx.on("PUT", READ(2), ok(readOk(2))); await start(); await press($('button[aria-label="알림"]'));
  assert.ok(box(), "종 모양 고용주 알림"); assert.equal(rows().length, 2); await press(rows()[0]);
  assert.equal(puts(fx).length, 1); assert.deepEqual(detailCalls(fx).map(c => c.url), [DETAIL_URL(101)]); assert.equal(box(), null);
});
test("MY 이력서 관리 진입: 하단 이력서 알림과 같은 목록, 쓰기 없음", async () => {
  await start(); await press(byText(container, ".bottom-nav button", "MY")); await press(btn("이력서 관리"));
  assert.ok(box()); assert.equal(rows().length, 2); assert.equal(puts(fx).length, 0);
});
