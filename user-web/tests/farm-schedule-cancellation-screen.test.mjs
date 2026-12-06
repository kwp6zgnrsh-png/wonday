// FarmScheduleCancellationPanel.tsx(이 날짜 모집 취소 버튼·확인창·결과) 화면 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 날짜 두 개의 취소 패널과 모집 마감 패널을 함께 그리고 busy를 합친다. 실제 브라우저·서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import * as closing from "./farm-recruitment-close-support.mjs";
import { AS_OF, CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, DATE, ME_URL, MINE_URL, POSTING, S1, S2, TITLE, flow, gone, mine, posting, posts, receipt, row, row2 } from "./farm-schedule-cancellation-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: Panel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmScheduleCancellationPanel.tsx");
const { useFarmScheduleCancellation } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmScheduleCancellation.ts");
const { default: ClosePanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmRecruitmentClosePanel.tsx");
const { useFarmRecruitmentClose } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmRecruitmentClose.ts");
const { farmEmployerModalOwners: owners } = await vite.ssrLoadModule("/src/domains/farm/model/farmEmployerModalOwners.ts");
const ID = EMPLOYER.id, TRIGGER = "이 날짜 모집 취소", RETRY = "같은 요청으로 모집 취소 결과 확인", LATEST = "최신 모집 상태 확인";
let fx, clock, logs, root, container, session, visibility, changed, view, loading, extraBusy;
function Harness({ memberId, data, sourceLoading, otherBusy }) {
  const cancel = useFarmScheduleCancellation(memberId), close = useFarmRecruitmentClose(memberId);
  if (memberId === null) return null;
  const busy = !!(cancel.busy || close.busy || otherBusy);
  return h("main", null, h("button", { id: "outside" }, "바깥"), data.posting.schedules.map(r => h("div", { key: r.workScheduleId, "data-s": r.workScheduleId },
    h("div", { className: "cancel" }, h(Panel, { memberId, postingId: POSTING, scheduleId: r.workScheduleId, snapshot: { posting: data.posting, schedule: r, asOf: data.asOf }, sourceLoading, actions: { ...cancel, busy }, onChanged: () => { changed++; } })),
    h("div", { className: "close" }, h(ClosePanel, { memberId, postingId: POSTING, scheduleId: r.workScheduleId, title: TITLE, status: r.status, actions: { ...close, busy }, onChanged: () => {}, onCheckSession: () => {} })))));
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) { if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); } await act(async () => { root.render(h(Harness, { memberId, data: view, sourceLoading: loading, otherBusy: extraBusy })); }); await settle(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const cell = (s = S1) => container.querySelector(`[data-s="${s}"]`);
const panel = (s = S1) => cell(s)?.querySelector(".farm-schedule-cancellation");
const text = (s = S1) => panel(s)?.textContent ?? "";
const button = (label, s = S1) => panel(s) && byText(panel(s), "button", label);
const closeButton = (s = S1) => byText(cell(s).querySelector(".close"), "button", "모집 마감");
const dialog = () => container.querySelector("[role=dialog]");
const serve = v => fx.on("GET", MINE_URL, v?.jobPostings ? json(200, v) : v);
async function open(v = mine(), s = S1) { serve(v); await press(button(TRIGGER, s)); }
async function opened() { await render(); await open(); assert.ok(dialog(), text()); }
const confirm = () => press(byText(dialog(), "button", "모집 취소 확정"));
const onPost = (r, s = S1) => fx.on("POST", CANCEL_URL(s), r);
async function key(k, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: k, shiftKey, bubbles: true, cancelable: true })); }); await settle(3); }
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function visible(v = "visible") { visibility = v; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitPost = async n => { for (let i = 0; i < 30 && posts(fx).length < n; i++) await settle(2); assert.equal(posts(fx).length, n); };
async function refreshStart() { loading = true; await render(); }
async function refreshEnd(rows, asOf = "2026-12-10T00:01:00Z") { loading = false; view = { posting: posting(rows), asOf }; await render(); }
async function inflight(late = false) { await opened(); const d = late ? lateIgnoringAbort() : deferred(); onPost(d.promise); await confirm(); await waitPost(1); return d; }
async function unknown() { await opened(); onPost(new TypeError("x")); await confirm(); assert.match(text(), /미확정/); }
async function succeed() { await opened(); onPost(json(200, receipt())); await confirm(); }
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole(); session = () => json(200, EMPLOYER); visibility = "visible";
  changed = 0; view = { posting: posting(), asOf: AS_OF }; loading = false; extraBusy = false; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session()).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.equal(localStorage.length + sessionStorage.length, 0); assert.equal(location.href, "http://localhost:5173/");
  assert.ok(!document.querySelector("[inert]"), "inert 잔존 없음"); assert.ok(!owners.has(document), "모달 소유권 잔존 없음");
});

describe("진입과 확인창", () => {
  test("진입만으로 요청 없음, 날짜마다 버튼", async () => { await render(); assert.equal(fx.calls.length, 0); assert.ok(button(TRIGGER) && button(TRIGGER, S2)); });
  test("최신 조회가 끝나야 확인창, 날짜·시간·시간대·인원, 조회만으로 CSRF·POST 없음", async () => { await render(); const d = deferred(); serve(d.promise); await press(button(TRIGGER)); assert.ok(!dialog()); assert.match(text(), /확인하고 있어요/); d.resolve(json(200, mine([row({ applicantCount: 5, pendingCount: 4 }), row2()]))); await settle(); const t = dialog().textContent; for (const x of [TITLE, DATE, "08:00", "17:00", "Asia/Seoul", "지원자 5명", "지원 대기 4명", "확정 근무 0명"]) assert.ok(t.includes(x), x + " / " + t); assert.deepEqual(flow(fx), ["me", "mine", "me"]); });
  for (const [l, r, asOf, re] of [["시작", {}, "2026-12-19T23:00:00Z", /이미 시작/], ["확정 근무", { confirmedCount: 1 }, AS_OF, /확정 근무/], ["이미 취소", { status: "REMOVED", recruiting: false }, AS_OF, /이미 모집 취소/], ["시작 시각 누락", { plannedStartAt: null }, AS_OF, /시작 시각/]]) test(l + " → 버튼 잠금·이유", async () => { view = { posting: posting([row(r), row2()]), asOf }; await render(); if(l==="시작"){assert.equal(button(TRIGGER).disabled,false);const alerts=[];const previous=window.alert;window.alert=value=>alerts.push(value);try{await press(button(TRIGGER));}finally{window.alert=previous;}assert.match(alerts[0],re);assert.doesNotMatch(text(),re);assert.equal(fx.calls.length,0);}else{assertBlockedAction(); assert.match(text(), re);} });
  for (const [l, v, re] of [["시작", mine(undefined, "2026-12-19T23:00:00Z"), /이미 시작/], ["확정 근무", mine([row({ confirmedCount: 1 }), row2()]), /확정 근무/]]) test("최신 조회에서 " + l + " → 확인창 없음, 부모 재조회, POST 없음", async () => { await render(); await open(v); assert.ok(!dialog()); assert.match(text(), re); assert.equal(changed, 1); assert.equal(posts(fx).length, 0); });
  test("최신 조회에서 이미 취소 → 현재 상태만 안내, 성공 영수증 없음", async () => { await render(); await open(mine([gone(), row2()])); assert.ok(!dialog()); assert.match(text(), /현재 모집 취소 상태/); assert.doesNotMatch(text(), /마지막으로 확인한/); assert.equal(changed, 1); });
  test("조회 500 → 오류·다시 시도 가능, 소유권 해제", async () => { await render(); await open(json(500, {})); assert.ok(!dialog()); assert.match(text(), /HTTP 500/); await open(); assert.ok(dialog()); });
  test("단말 시계와 무관", async () => { const real = Date.now; try { Date.now = () => Date.parse("2030-01-01T00:00:00Z"); await render(); assert.ok(!button(TRIGGER).disabled); } finally { Date.now = real; } });
  for (const how of ["재조회 중", "다른 작업 중"]) test(how + " 버튼 잠금", async () => { if (how === "재조회 중") loading = true; else extraBusy = true; await render(); assertBlockedAction(); });
  test("돌아가기 → POST 없음", async () => { await opened(); await press(byText(dialog(), "button", "돌아가기")); assert.ok(!dialog()); assert.equal(posts(fx).length, 0); });
  test("이중 클릭 → 조회 1회, 확정 이중 클릭 → POST 1회", async () => { await render(); serve(mine()); await act(async () => { const b = button(TRIGGER); click(b); click(b); }); await settle(); assert.equal(fx.calls.filter(c => c.url === MINE_URL).length, 1); const d = deferred(); onPost(d.promise); await act(async () => { const b = byText(dialog(), "button", "모집 취소 확정"); click(b); click(b); }); await waitPost(1); d.resolve(json(200, receipt())); await settle(); assert.equal(posts(fx).length, 1); });
});

describe("결과", () => {
  test("성공 → 창 닫힘, 해당 날짜에만 결과, 부모 재조회, 최신 조회의 버전 전송, 포커스 복원", async () => { await render(); await open(mine([row({ termsVersion: 7 }), row2()])); onPost(json(200, receipt({ termsVersion: 7 }))); await confirm(); assert.equal(posts(fx)[0].init.body, '{"expectedTermsVersion":7}'); assert.ok(!dialog()); assert.match(text(), /마지막으로 확인한 모집 취소 결과/); assert.match(text(), /한국 시간/); assert.doesNotMatch(text(S2), /마지막으로/); assert.equal(changed, 1); assert.ok(panel().contains(document.activeElement)); });
  test("cancelledAt null 안내", async () => { await opened(); onPost(json(200, receipt({ cancelledAt: null }))); await confirm(); assert.match(text(), /시각이 없어요/); });
  test("성공 뒤 재조회 → 같은 패널·결과 유지, 옮긴 포커스를 뺏지 않음", async () => { await succeed(); const same = panel(); await act(async () => document.getElementById("outside").focus()); await refreshStart(); await refreshEnd([gone(), row2()]); assert.ok(panel() === same); assert.match(text(), /마지막으로 확인한/); assert.ok(document.activeElement.id === "outside"); assertBlockedAction(); });
  test("성공 뒤 다시 확인 실패 → 성공 유지", async () => { await succeed(); onPost(json(503, {})); await press(button("모집 취소 결과 다시 확인")); assert.match(text(), /마지막으로 확인한/); assert.ok(!button(RETRY), "미확정 잠금 없음"); assert.ok(button("모집 취소 결과 다시 확인")); });
  test("409 → 이유 표시, 다시 최신 조회·확인 뒤 새 버전으로만 전송", async () => { await opened(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); assert.ok(!dialog()); assert.match(text(), /조건이 변경/); assert.equal(posts(fx).length, 1); await open(mine([row({ termsVersion: 4 }), row2()])); assert.equal(posts(fx).length, 1); onPost(json(200, receipt({ termsVersion: 4 }))); await confirm(); assert.equal(posts(fx)[1].init.body, '{"expectedTermsVersion":4}'); });
  test("다른 날짜 저장 중 이 날짜와 모집 마감 잠금, 끝나면 해제", async () => { const d = await inflight(); await press(byText(dialog(), "button", "확인창 닫기")); assert.ok(button(TRIGGER, S2).disabled && closeButton(S2).disabled); d.resolve(json(200, receipt())); await settle(); assert.ok(!button(TRIGGER, S2).disabled && !closeButton(S2).disabled); });
});

describe("미확정", () => {
  test("새 취소 잠금, 재확인 전처리 실패 → 유지 → 성공, 본문 동일", async () => { await unknown(); assertBlockedAction(); fx.on("GET", CSRF_URL, json(500, {})); await press(button(RETRY)); assert.match(text(), /미확정이에요/); assert.equal(posts(fx).length, 1); onPost(json(200, receipt())); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.match(text(), /마지막으로 확인한/); assert.doesNotMatch(text(), /미확정이에요/); });
  test("최신 조회 REMOVED → 현재 상태만, 부모 재조회, 영수증·POST 없음", async () => { await unknown(); serve(mine([gone(), row2()])); await press(button(LATEST)); assert.match(text(), /현재 모집 취소 상태/); assert.doesNotMatch(text(), /미확정이에요|마지막으로 확인한/); assert.equal(changed, 1); assert.equal(posts(fx).length, 1); assertBlockedAction(); });
  for (const [l, v] of [["OPEN", () => mine()], ["500", () => json(500, {})]]) test("최신 조회 " + l + " → 미확정 유지, POST 없음", async () => { await unknown(); serve(v()); await press(button(LATEST)); assert.match(text(), /미확정이에요/); assert.equal(posts(fx).length, 1); });
  test("[회귀 D-1·D-2] 미확정인데 잠긴 버튼을 누르라고 안내하지 않음", async () => { await unknown(); serve(mine()); await press(button(LATEST)); assertBlockedAction(); assert.doesNotMatch(text(), /버튼을 눌러 확인창에서 다시 확정/); });
  test("[회귀 D-1·D-2] 최신 조회 뒤 재확인이 성공하면 '진행하려면 버튼을 눌러' 안내가 남지 않음", async () => { await unknown(); serve(mine()); await press(button(LATEST)); onPost(json(200, receipt())); await press(button(RETRY)); assert.match(text(), /마지막으로 확인한/); assert.doesNotMatch(text(), /모집 취소를 진행하려면/); });
  for (const [st, code] of [[404, "WORK_SCHEDULE_NOT_FOUND"], [409, "SCHEDULE_ALREADY_CONFIRMED"]]) test("재확인 " + st + " → 해제, 최신 조회·새 확인창으로 복구", async () => { await unknown(); onPost(json(st, { code })); await press(button(RETRY)); assert.doesNotMatch(text(), /미확정이에요/); await open(); assert.ok(dialog()); assert.equal(posts(fx).length, 2); onPost(json(200, receipt())); await confirm(); assert.match(text(), /마지막으로 확인한/); });
  test("[회귀 D-1·D-2] 409 뒤 최신 일정을 확인하면 이전 409 오류가 계속 남지 않음", async () => { await opened(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); serve(mine([row({ termsVersion: 4 }), row2()])); await press(button(LATEST)); assert.match(text(), /최신 일정을 확인했어요/); assert.doesNotMatch(text(), /HTTP 409/); });
});

describe("준비 조회·부모 재조회·소유권", () => {
  async function prepare() { await render(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(TRIGGER)); assert.ok(owners.has(document)); return d; }
  const usable = async () => { assert.ok(!dialog()); assert.ok(!owners.has(document)); await open(); assert.ok(dialog()); };
  test("준비 중 재조회 시작 → 즉시 소유권 해제, 늦은 응답 무시", async () => { const d = await prepare(); await refreshStart(); assert.ok(!owners.has(document)); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); await refreshEnd(); await usable(); });
  test("재조회가 먼저 끝나고 준비가 늦음 → 창 없음", async () => { const d = await prepare(); await refreshEnd(); d.resolve(json(200, mine())); await settle(); await usable(); });
  test("부모에서 이미 취소됨으로 바뀜 → 늦은 준비가 창을 열지 않음", async () => { const d = await prepare(); await refreshEnd([gone(), row2()]); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); assertBlockedAction(); });
  test("새 준비를 시작한 뒤 옛 응답 → 새 소유권 유지", async () => { const d1 = await prepare(); await refreshEnd(); const d2 = deferred(); serve(d2.promise); await press(button(TRIGGER)); d1.resolve(json(200, mine())); await settle(); assert.ok(owners.has(document)); assert.ok(!dialog()); d2.resolve(json(200, mine())); await settle(); assert.ok(dialog()); });
  test("무효화 뒤 다른 창이 소유 → 옛 응답이 지우지 않음", async () => { const d = await prepare(); await refreshEnd(); const token = {}; owners.set(document, token); d.resolve(json(200, mine())); await settle(); assert.ok(owners.get(document) === token); assert.ok(!dialog()); owners.delete(document); });
  for (const ev of ["visible", "pageshow", "focus", "blur"]) test("준비 중 " + ev + " → 소유권 해제, 늦은 응답 무시, 다시 열림", async () => { const d = await prepare(); if (ev === "visible") await visible(); else await windowEvent(ev); assert.ok(!owners.has(document)); if (ev === "blur") await windowEvent("focus"); d.resolve(json(200, mine())); await settle(); await usable(); });
  for (const st of [401, 403]) test("준비 조회 " + st + " → 창 없음, 로그인 확인 뒤 다시 열림", async () => { const d = await prepare(); d.resolve(json(st, {})); await settle(); await press(button("로그인 상태 확인")); await usable(); });
  test("준비 중 다른 날짜·모집 마감 창을 열 수 없음", async () => { const d = await prepare(); const n = fx.calls.length; for (const b of [button(TRIGGER, S2), closeButton(S2)]) if (!b.disabled) await press(b); assert.equal(fx.calls.length, n); d.resolve(json(200, mine())); await settle(); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); });
  test("모집 마감 창이 열려 있으면 준비 없음", async () => { await render(); fx.on("GET", closing.PREVIEW_URL(), json(200, closing.previewBody())); await press(closeButton()); assert.ok(dialog()); const n = fx.calls.length; await press(button(TRIGGER)); assert.equal(fx.calls.length, n); });
  test("확인창에서 재조회 → 창 닫힘, POST 없음, 다시 확인해야 함", async () => { await opened(); await refreshStart(); assert.ok(!dialog()); await refreshEnd(); assert.equal(posts(fx).length, 0); await open(); assert.ok(dialog()); });
  for (const [l, r, re] of [["성공", () => json(200, receipt()), /마지막으로 확인한/], ["409", () => json(409, { code: "SCHEDULE_ALREADY_STARTED" }), /시작/], ["503", () => json(503, {}), /미확정이에요/]]) test("저장 중 재조회 → POST·패널 유지, 늦은 " + l + " 표시, 창 재등장 없음", async () => { const d = await inflight(), same = panel(); await refreshStart(); await refreshEnd(); assert.ok(!posts(fx)[0].signal.aborted); d.resolve(r()); await settle(); assert.ok(panel() === same); assert.match(text(), re); assert.ok(!dialog()); assert.equal(posts(fx).length, 1); });
});

describe("창 접근성과 세션", () => {
  test("배경 inert, Tab·Shift+Tab 순환, 바깥 포커스 차단, Escape·포커스 복원", async () => { await opened(); assert.ok(document.getElementById("outside").hasAttribute("inert")); const list = [...dialog().querySelectorAll("button:not(:disabled)")]; assert.ok(document.activeElement === list[0]); await key("Tab", true); assert.ok(document.activeElement === list.at(-1)); await key("Tab"); assert.ok(document.activeElement === list[0]); await act(async () => document.getElementById("outside").focus()); assert.ok(dialog().contains(document.activeElement)); await key("Escape"); assert.ok(!dialog()); assert.ok(!document.querySelector("[inert]")); assert.ok(document.activeElement === button(TRIGGER)); assert.equal(posts(fx).length, 0); });
  test("배경 클릭으로 닫기, 안쪽 클릭은 유지", async () => { await opened(); await press(dialog().querySelector("h3")); assert.ok(dialog()); await press(container.querySelector(".modal-shade")); assert.ok(!dialog()); });
  for (const how of ["닫기 버튼", "Escape"]) test("저장 중 " + how + " → POST 유지, 성공 표시", async () => { const d = await inflight(); if (how === "Escape") await key("Escape"); else await press(byText(dialog(), "button", "확인창 닫기")); assert.ok(!dialog()); assert.ok(!posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /마지막으로 확인한/); assert.equal(changed, 1); });
  for (const ev of ["focus", "pageshow", "visible"]) test("저장 중 " + ev + " 확인 → POST·패널 유지, 확인 중 숨김, 뒤에 성공", async () => { const d = await inflight(), same = panel(), g = deferred(); session = () => g.promise; if (ev === "visible") await visible(); else await windowEvent(ev); assert.ok(!dialog()); assert.ok(!posts(fx)[0].signal.aborted); session = () => json(200, EMPLOYER); g.resolve(json(200, EMPLOYER)); await settle(); d.resolve(json(200, receipt())); await settle(); assert.ok(panel() === same); assert.match(text(), /마지막으로 확인한/); assert.ok(!dialog()); assert.equal(posts(fx).length, 1); });
  for (const ev of ["focus", "blur", "pageshow", "visible"]) test("확인창이 열린 채 " + ev + " → 복귀 뒤 창·POST 없음", async () => { await opened(); if (ev === "visible") await visible(); else await windowEvent(ev); if (ev === "blur") await windowEvent("focus"); assert.ok(!dialog()); assert.equal(posts(fx).length, 0); });
  for (const ev of ["blur", "pagehide", "hidden"]) test("저장 중 " + ev + " → 중단, 늦은 성공 무시, 복귀 뒤 미확정", async () => { const d = await inflight(true); if (ev === "hidden") await visible("hidden"); else await windowEvent(ev); assert.ok(posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); if (ev === "hidden") await visible(); else await windowEvent(ev === "pagehide" ? "pageshow" : "focus"); assert.match(text(), /미확정이에요/); assert.doesNotMatch(text(), /마지막으로 확인한/); assert.ok(!dialog()); });
  for (const [l, r] of [["500", () => json(500, {})], ["로그아웃", () => json(401, {})], ["근로자", () => json(200, { ...WORKER, id: ID })]]) test("이전 성공 뒤 세션 확인 " + l + " → 숨김, 로그인 확인으로 복구, POST 없음", async () => { await succeed(); session = r; await windowEvent("focus"); assert.doesNotMatch(text(), /마지막으로 확인한/); session = () => json(200, EMPLOYER); await press(button("로그인 상태 확인")); assert.match(text(), /마지막으로 확인한/); assert.ok(!dialog()); assert.equal(posts(fx).length, 1); });
  for (const st of [401, 403]) test(`POST ${st} 인증 실패 → 숨김, 복구 뒤 창·POST 없음`, async () => { await opened(); onPost(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await confirm(); assert.ok(!dialog()); await press(button("로그인 상태 확인")); assert.ok(!dialog()); assert.equal(posts(fx).length, 1); assert.ok(!button(TRIGGER).disabled); });
  test("저장 중 언마운트 → 중단", async () => { await inflight(true); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(posts(fx)[0].signal.aborted); });
});

// 2026-12-03 D-1·D-2 재검증에서 추가
describe("D-1·D-2 재검증 보강", () => {
  const PROCEED = /버튼을 눌러 확인창에서 다시 확정/, ASK_RETRY = /같은 요청으로 모집 취소 결과를 확인/;
  async function conflict(code = "SCHEDULE_VERSION_CONFLICT") { await opened(); onPost(json(409, { code })); await confirm(); assert.match(text(), /HTTP 409/); }
  test("미확정 → OPEN 조회 → 재확인 안내, 새 취소 차단 → 재확인 성공 뒤 안내 정리, 본문 동일", async () => { await unknown(); serve(mine([row({ termsVersion: 9 }), row2()])); await press(button(LATEST)); assert.match(text(), ASK_RETRY); assertBlockedAction(); assert.equal(posts(fx).length, 1); onPost(json(200, receipt())); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.match(text(), /마지막으로 확인한/); assert.doesNotMatch(text(), /아직 모집 취소 상태가 아니/); });
  test("재확인을 시작하는 순간 이전 조회 안내가 사라지고, 실패해도 미확정 유지", async () => { await unknown(); serve(mine()); await press(button(LATEST)); const d = deferred(); onPost(d.promise); await press(button(RETRY)); await waitPost(2); assert.doesNotMatch(text(), /아직 모집 취소 상태가 아니/); d.resolve(json(503, {})); await settle(); assert.match(text(), /미확정이에요/); assert.ok(button(RETRY)); });
  for (const [l, bad] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test("409 → 최신 조회 " + l + " → 거절 정보 유지 → 조회 성공 뒤 정리, 새 확인창을 거쳐서만 POST", async () => { await conflict(); serve(bad()); await press(button(LATEST)); assert.match(text(), /HTTP 409/); assert.match(text(), /조건이 변경/); serve(mine([row({ termsVersion: 4 }), row2()])); await press(button(LATEST)); assert.doesNotMatch(text(), /HTTP 409/); assert.equal(posts(fx).length, 1); assert.ok(!dialog()); await open(mine([row({ termsVersion: 4 }), row2()])); assert.equal(posts(fx).length, 1); onPost(json(200, receipt({ termsVersion: 4 }))); await confirm(); assert.equal(posts(fx)[1].init.body, '{"expectedTermsVersion":4}'); });
  for (const [l, code, r, asOf] of [["확정 근무", "SCHEDULE_ALREADY_CONFIRMED", { confirmedCount: 1 }, "2026-12-10T00:02:00Z"], ["시작", "SCHEDULE_ALREADY_STARTED", {}, "2026-12-19T23:00:00Z"]]) test("[회귀 D-3] 409 뒤 최신 조회에서도 " + l + " → 잠긴 버튼을 누르라고 안내하지 않음", async () => { await conflict(code); serve(mine([row(r), row2()], asOf)); await press(button(LATEST)); await refreshEnd([row(r), row2()], asOf); assertBlockedAction(); assert.doesNotMatch(text(), PROCEED); });
  test("[회귀 D-3] 이전 성공 → 재확인 409 → 최신 조회 OPEN: 성공 유지, 잠긴 버튼을 누르라고 안내하지 않음", async () => { await succeed(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button("모집 취소 결과 다시 확인")); serve(mine()); await press(button(LATEST)); assert.match(text(), /마지막으로 확인한/); assertBlockedAction(); assert.equal(posts(fx).length, 2); assert.doesNotMatch(text(), PROCEED); });
  test("새 확인창을 위한 준비 조회도 이전 409를 정리하되 자동 POST 없음", async () => { await conflict(); await open(mine([row({ termsVersion: 4 }), row2()])); assert.ok(dialog()); assert.doesNotMatch(text(), /HTTP 409/); assert.equal(posts(fx).length, 1); await press(byText(dialog(), "button", "돌아가기")); assert.equal(posts(fx).length, 1); });
});

test("O-3 회귀: 404 뒤 최신 조회 성공은 이전 오류를 정리하고 자동 POST하지 않음", async () => {
  await opened(); onPost(json(404, { code: "WORK_SCHEDULE_NOT_FOUND" })); await confirm();
  assert.match(text(), /HTTP 404/); serve(mine()); await press(button(LATEST));
  assert.doesNotMatch(text(), /HTTP 404/); assert.match(text(), /최신 일정을 확인했어요/);
  assert.ok(!dialog()); assert.equal(posts(fx).length, 1);
});

// 2026-12-03 D-3·O-3 재검증에서 추가
describe("D-3·O-3 재검증 보강", () => {
  const CAN = /모집 취소가 가능한 상태/, KEEP = /새 취소 대신 기존 결과를 다시 확인/;
  async function reject(status, code) { await opened(); onPost(json(status, { code })); await confirm(); assert.match(text(), new RegExp("HTTP " + status)); }
  const latest = async (rows, asOf) => { serve(mine(rows, asOf)); await press(button(LATEST)); };
  for (const [l, code, r, asOf, re] of [["확정 근무", "SCHEDULE_ALREADY_CONFIRMED", { confirmedCount: 1 }, "2026-12-10T00:02:00Z", /최신 일정을 확인했어요\. 확정 근무가 남아/], ["시작", "SCHEDULE_ALREADY_STARTED", {}, "2026-12-19T23:00:00Z", /최신 일정을 확인했어요\. 서버 조회 기준 이미 시작/], ["시작 시각 누락", "SCHEDULE_START_TIME_UNAVAILABLE", { plannedStartAt: null, recruiting: false }, "2026-12-10T00:02:00Z", /최신 일정을 확인했어요\. 시작 시각과 작업지/]])
    test("409 → 최신 조회 " + l + " → 이유 표시, 진행 안내·409·POST 없음", async () => { await reject(409, code); await latest([row(r), row2()], asOf); assert.match(text(), re); assert.doesNotMatch(text(), CAN); assert.doesNotMatch(text(), /HTTP 409/); await refreshEnd([row(r), row2()], asOf); assertBlockedAction(); assert.match(text(), re); assert.equal(posts(fx).length, 1); });
  test("이전 성공 → 재확인 409 → 최신 OPEN → 기존 결과 확인 안내, 재확인은 최초 본문", async () => { await succeed(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button("모집 취소 결과 다시 확인")); await latest([row({ termsVersion: 9 }), row2()]); assert.match(text(), KEEP); assert.doesNotMatch(text(), CAN); assertBlockedAction(); onPost(json(200, receipt())); await press(button("모집 취소 결과 다시 확인")); assert.equal(posts(fx)[2].init.body, posts(fx)[0].init.body); });
  test("미확정 → 최신 조회에서 확정 근무 → 이유와 재확인 안내, 미확정·본문 유지", async () => { await unknown(); await latest([row({ confirmedCount: 1 }), row2()]); assert.match(text(), /확정 근무가 남아/); assert.match(text(), /같은 요청으로 모집 취소 결과를 확인/); assert.match(text(), /미확정이에요/); assert.doesNotMatch(text(), CAN); onPost(json(200, receipt())); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); });
  for (const [st, code] of [[404, "WORK_SCHEDULE_NOT_FOUND"], [409, "SCHEDULE_VERSION_CONFLICT"]]) {
    for (const [l, bad] of [["500", () => json(500, {})], ["404", () => json(404, {})], ["통신 오류", () => new TypeError("x")]]) test(st + " → 최신 조회 실패(" + l + ") → 기존 거절 유지, POST·창 없음", async () => { await reject(st, code); serve(bad()); await press(button(LATEST)); assert.match(panel().querySelector("[role=alert]").textContent, new RegExp("HTTP " + st)); assert.equal(posts(fx).length, 1); assert.ok(!dialog()); });
    test(st + " → 최신 REMOVED → 현재 취소 상태만, 영수증·거절 표시 없음", async () => { await reject(st, code); await latest([gone(), row2()]); assert.match(text(), /현재 모집 취소 상태/); assert.doesNotMatch(text(), /마지막으로 확인한|HTTP/); assertBlockedAction(); assert.equal(posts(fx).length, 1); });
    test(st + " → 최신 OPEN → 가능 안내, 새 요청은 새 조회와 확인창 뒤에만 최신 버전으로", async () => { await reject(st, code); await latest([row({ termsVersion: 4 }), row2()]); assert.match(text(), CAN); assert.equal(posts(fx).length, 1); await open(mine([row({ termsVersion: 5 }), row2()])); assert.equal(posts(fx).length, 1); onPost(json(200, receipt({ termsVersion: 5 }))); await confirm(); assert.equal(posts(fx)[1].init.body, '{"expectedTermsVersion":5}'); assert.doesNotMatch(text(), CAN); });
  }
  // 안내와 버튼은 같은 판정을 써야 하므로, 안내 뒤 공고 재조회로 상태가 바뀌면 안내도 따라가야 한다.
  for (const [l, r, asOf] of [["확정 근무", { confirmedCount: 1 }, "2026-12-10T00:03:00Z"], ["시작", {}, "2026-12-19T23:00:00Z"], ["모집 취소", { status: "REMOVED", recruiting: false }, "2026-12-10T00:03:00Z"]])
    test("[회귀 D-4] '취소 가능' 안내 뒤 공고 재조회에서 " + l + " → 버튼이 잠기면 '가능' 안내가 남지 않음", async () => { await reject(409, "SCHEDULE_VERSION_CONFLICT"); await latest([row({ termsVersion: 4 }), row2()]); assert.match(text(), CAN); await refreshStart(); await refreshEnd([row(r), row2()], asOf); assertBlockedAction(); assert.doesNotMatch(text(), CAN); });
  test("[회귀 D-4] '확정 근무' 안내 뒤 공고 재조회에서 확정이 사라짐 → 버튼이 열리면 '취소할 수 없어요'가 남지 않음", async () => { await reject(409, "SCHEDULE_ALREADY_CONFIRMED"); await latest([row({ confirmedCount: 1 }), row2()]); await refreshStart(); await refreshEnd([row(), row2()], "2026-12-10T00:03:00Z"); assert.ok(!button(TRIGGER).disabled); assert.doesNotMatch(text(), /취소할 수 없어요/); });
});

// D-4: 공고 내용이 같아도 서버 조회 시각이 바뀌면 시작 여부를 다시 판단한다.
test("[회귀 D-4] 같은 공고에서 서버 조회 시각만 시작 이후로 바뀌어도 안내와 버튼 동기화", async () => {
  await opened(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm();
  serve(mine()); await press(button(LATEST)); assert.match(text(), /모집 취소가 가능한 상태/);
  view = { ...view, asOf: "2026-12-19T23:00:00Z" }; await render();
  assertBlockedAction(); assert.doesNotMatch(text(), /모집 취소가 가능한 상태/);
  assert.match(text(), /이미 시작/); assert.equal(posts(fx).length, 1);
});

// D-4 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("D-4 재검증 보강", () => {
  const CAN = /모집 취소가 가능한 상태/, NO = /취소할 수 없어요|이미 시작|이미 모집 취소/, STARTED = "2026-12-19T23:00:00Z", LATER = "2026-12-10T00:03:00Z";
  async function reject(code = "SCHEDULE_VERSION_CONFLICT") { await opened(); onPost(json(409, { code })); await confirm(); }
  const latest = async (rows, asOf) => { serve(mine(rows, asOf)); await press(button(LATEST)); };
  const refresh = async (rows, asOf = LATER) => { await refreshStart(); await refreshEnd(rows, asOf); };
  const states = [["확정 근무", { confirmedCount: 1 }, LATER, /확정 근무가 남아/], ["시작", {}, STARTED, /이미 시작/], ["REMOVED", { status: "REMOVED", recruiting: false }, LATER, /현재 모집 취소 상태/]];
  for (const [l, r, asOf, re] of states) {
    test("가능 → " + l + ": 차단 이유와 안내가 실제로 바뀌고 POST 없음", async () => { await reject(); await latest([row({ termsVersion: 4 }), row2()]); await refresh([row(r), row2()], asOf); assertBlockedAction(); assert.match(text(), re); assert.doesNotMatch(text(), CAN); assert.equal(posts(fx).length, 1); });
    test(l + " 직접 조회 → 부모가 아직 옛 상태인 동안에도 버튼 잠금·이유 표시", async () => { await reject(); await latest([row(r), row2()], asOf); assertBlockedAction(); assert.match(text(), re); assert.doesNotMatch(text(), CAN); });
    test("가능 → 같은 posting·asOf로 다시 그려도 직접 조회한 " + l + " 유지", async () => { await reject(); await latest([row(r), row2()], asOf); view = { ...view }; await render(); assertBlockedAction(); assert.match(text(), re); });
    test("미확정 + 가능 안내 → 재조회 " + l + ": 미확정·최초 본문 유지, 자동 POST 없음", async () => { await unknown(); await latest([row({ termsVersion: 4 }), row2()]); await refresh([row(r), row2()], asOf); assert.doesNotMatch(text(), CAN); assertBlockedAction(); assert.equal(posts(fx).length, 1); if (button(RETRY)) { assert.match(text(), /미확정이에요/); onPost(json(200, receipt())); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); } else assert.fail("부모 재조회만으로 미확정이 사라짐"); });
    test("이전 성공 + 재확인 409 + 최신 조회 → 재조회 " + l + ": 이전 성공 유지", async () => { await succeed(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button("모집 취소 결과 다시 확인")); await latest(); await refresh([row(r), row2()], asOf); assert.match(text(), /마지막으로 확인한/); assert.doesNotMatch(text(), CAN); assertBlockedAction(); });
  }
  test("가능 → 확정 → 다시 없음 → 시작: 재조회마다 버튼과 안내가 함께 바뀜", async () => { await reject(); await latest([row({ termsVersion: 4 }), row2()]); for (const [r, asOf, can] of [[{ confirmedCount: 1 }, "2026-12-10T00:03:00Z", false], [{}, "2026-12-10T00:04:00Z", true], [{}, STARTED, false]]) { await refresh([row(r), row2()], asOf); if(can)assert.equal(button(TRIGGER).disabled,false);else assertBlockedAction(); if (can) { assert.doesNotMatch(text(), NO); } else { assert.match(text(), NO); assert.doesNotMatch(text(), CAN); } } });
  test("재조회 진행 중(옛 스냅샷)에는 버튼이 잠기고, 실패로 같은 스냅샷이 돌아와도 직접 조회 결과 유지", async () => { await reject(); await latest([row({ confirmedCount: 1 }), row2()]); loading = true; await render(); assertBlockedAction(); loading = false; await render(); assertBlockedAction(); assert.match(text(), /확정 근무가 남아/); });
  test("다른 날짜의 안내에는 영향 없음", async () => { await reject(); const before = text(S2); await latest([row({ confirmedCount: 1 }), row2()]); assert.equal(text(S2), before); assert.ok(!button(TRIGGER, S2).disabled); });
  // 준비 조회(버튼)에서 막힌 이유도 같은 안내다. 버튼이 다시 열리면 남으면 안 되고, 시작처럼 다른 이유로 바뀌면 옛 이유가 남으면 안 된다.
  test("[회귀 D-5 준비 조회] 확정 근무로 막힘 → 재조회에서 확정이 사라짐: 버튼이 열리면 '취소할 수 없어요'가 남지 않음", async () => { await render(); await open(mine([row({ confirmedCount: 1 }), row2()])); assert.match(text(), /취소할 수 없어요/); await refresh([row({ confirmedCount: 1 }), row2()]); await refresh([row(), row2()], "2026-12-10T00:05:00Z"); assert.ok(!button(TRIGGER).disabled); assert.doesNotMatch(text(), /취소할 수 없어요/); });
  test("[회귀 D-5 준비 조회] 확정 근무로 막힘 → 재조회에서 바로 확정이 없음: 이전 이유가 남지 않음", async () => { await render(); await open(mine([row({ confirmedCount: 1 }), row2()])); await refresh([row(), row2()]); assert.ok(!button(TRIGGER).disabled); assert.doesNotMatch(text(), /취소할 수 없어요/); });
  test("[회귀 D-5 준비 조회] 확정 근무로 막힘 → 재조회에서 시작: 현재 이유만 표시", async () => { await render(); await open(mine([row({ confirmedCount: 1 }), row2()])); await refresh([row(), row2()], STARTED); assertBlockedAction(); assert.match(text(), /이미 시작/); assert.doesNotMatch(text(), /확정 근무가 남아/); });
  test("이탈 뒤 복귀하면 이전 관찰 안내가 남지 않고 거절·미확정 기록 기준은 유지", async () => { await unknown(); await latest([row({ confirmedCount: 1 }), row2()]); await windowEvent("blur"); await windowEvent("focus"); assert.doesNotMatch(text(), /확정 근무가 남아/); assert.match(text(), /미확정이에요/); assert.equal(posts(fx).length, 1); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("최신 안내 뒤 " + l + " → 안내·거절 숨김", async () => { await reject(); await latest([row({ termsVersion: 4 }), row2()]); session = () => who ? json(200, who) : json(401, {}); await windowEvent("focus"); assert.doesNotMatch(text(), CAN); assert.doesNotMatch(text(), /409|미확정/); });
  test("전송 중 asOf만 바뀐 재조회 → POST 유지·성공 반영", async () => { const d = await inflight(); view = { ...view, asOf: LATER }; await render(); assert.ok(!posts(fx)[0].init.signal.aborted); assert.ok(!dialog()); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /마지막으로 확인한/); });
  test("확인창이 열린 뒤 asOf만 시작 이후로 바뀜 → 창 닫힘·소유권 정리·POST 없음", async () => { await opened(); view = { ...view, asOf: STARTED }; await render(); assert.ok(!dialog()); assert.ok(!owners.has(document)); assertBlockedAction(); assert.equal(posts(fx).length, 0); });
  test("최신 조회 중 asOf 변경 → 늦은 응답이 안내를 만들지 않음", async () => { await reject(); const late = lateIgnoringAbort(); serve(late.promise); await press(button(LATEST)); view = { ...view, asOf: STARTED }; await render(); late.resolve(json(200, mine())); await settle(); assert.doesNotMatch(text(), CAN); assertBlockedAction(); });
});

// D-5 재검증 보강(검증자 작성, 2026-12-03). 준비 조회(GET)에서 막힌 뒤의 안내·버튼을 본다. 기존 검사는 그대로 두고 뒤에만 더했다.
describe("D-5 재검증 보강", () => {
  const NO = /확정 근무가 남아/, ANY_NO = /취소할 수 없어요|이미 시작/, LATER = "2026-12-10T00:03:00Z", LATER2 = "2026-12-10T00:04:00Z", STARTED = "2026-12-19T23:00:00Z";
  const held = () => mine([row({ confirmedCount: 1, termsVersion: 4 }), row2()]);
  const refresh = async (rows, asOf = LATER) => { await refreshStart(); await refreshEnd(rows, asOf); };
  async function blocked() { await render(); await open(held()); assert.match(text(), NO); assertBlockedAction(); assert.ok(!dialog()); assert.ok(!owners.has(document)); assert.equal(changed, 1); }
  const noWrite = () => { assert.equal(posts(fx).length, 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0); assert.ok(!dialog()); };
  const alerts = () => [...panel().querySelectorAll("[role=alert]")].map(e => e.textContent).join(" / ");
  test("막힘은 오류(alert)가 아니라 상태 안내이고 최신 조회 버튼이 있음", async () => { await blocked(); assert.equal(alerts(), ""); assert.ok(button(LATEST) && !button(LATEST).disabled); noWrite(); });
  test("재조회 0명 → 안내 제거·버튼 사용 가능 → 새 조회와 확인창 뒤에만 최신 버전으로 전송", async () => { await blocked(); await refresh([row({ termsVersion: 5 }), row2()]); assert.doesNotMatch(text(), ANY_NO); assert.ok(!button(TRIGGER).disabled); noWrite(); await open(mine([row({ termsVersion: 6 }), row2()])); assert.equal(posts(fx).length, 0); onPost(json(200, receipt({ termsVersion: 6 }))); await confirm(); assert.equal(posts(fx).length, 1); assert.equal(posts(fx)[0].init.body, '{"expectedTermsVersion":6}'); });
  test("재조회에서도 확정자 존재 → 인원이 바뀌어도 차단·이유 유지, 최신 조회 가능", async () => { await blocked(); for (const [n, asOf] of [[1, LATER], [2, LATER2]]) { await refresh([row({ confirmedCount: n }), row2()], asOf); assertBlockedAction(); assert.match(text(), NO); assert.ok(button(LATEST)); } noWrite(); });
  test("재조회가 새 자료 없이 끝나면(실패) 차단 유지, 다시 성공하면 풀림", async () => { await blocked(); await refreshStart(); loading = false; await render(); assertBlockedAction(); assert.match(text(), NO); await refresh([row(), row2()]); assert.ok(!button(TRIGGER).disabled); assert.doesNotMatch(text(), NO); noWrite(); });
  test("최신 조회 버튼으로 0명 확인 → 부모가 옛 자료여도 안내·버튼이 함께 풀리고 POST 없음", async () => { await blocked(); serve(mine()); await press(button(LATEST)); assert.doesNotMatch(text(), ANY_NO); assert.ok(!button(TRIGGER).disabled); assert.equal(changed, 2); noWrite(); });
  test("최신 조회에서도 확정자 → 차단 유지, 반복해도 POST 없음", async () => { await blocked(); for (let i = 0; i < 2; i++) { serve(held()); await press(button(LATEST)); assertBlockedAction(); assert.match(text(), NO); } noWrite(); });
  test("확정 → 0명 → 다시 확정 → 시작 → REMOVED: 매번 현재 이유만", async () => { await blocked(); await refresh([row(), row2()]); assert.ok(!button(TRIGGER).disabled); await refresh([row({ confirmedCount: 1 }), row2()], LATER2); assertBlockedAction(); assert.match(text(), NO); await refresh([row(), row2()], STARTED); assert.match(text(), /이미 시작/); assert.doesNotMatch(text(), NO); await refresh([gone(), row2()], STARTED); assert.match(text(), /모집 취소/); assert.doesNotMatch(text(), /이미 시작|확정 근무가 남아/); assertBlockedAction(); noWrite(); });
  test("다른 날짜의 버튼·안내에는 영향 없음", async () => { await render(); const before = text(S2); await open(held()); assert.equal(text(S2), before); assert.ok(!button(TRIGGER, S2).disabled); noWrite(); });
  for (const [l, bad, re] of [["500", () => json(500, {}), /HTTP 500/], ["404", () => json(404, {}), /HTTP 404/], ["통신 오류", () => new TypeError("x"), /./]]) {
    test("준비 조회 " + l + " → 확정자 안내와 섞이지 않고, 부모 재조회로 오류가 멋대로 사라지지 않으며 다음 조회 성공 때 정리", async () => { await render(); await open(bad()); assert.match(alerts(), re); const shown = alerts(); assert.ok(shown); assert.doesNotMatch(text(), NO); await refresh([row(), row2()]); assert.equal(alerts(), shown); assert.doesNotMatch(text(), NO); await open(); assert.equal(alerts(), ""); assert.equal(posts(fx).length, 0); });
    test("준비 조회 " + l + " 뒤 부모 재조회에서 확정자 → 오류와 차단 이유를 따로 표시", async () => { await render(); await open(bad()); const shown = alerts(); await refresh([row({ confirmedCount: 1 }), row2()]); assert.equal(alerts(), shown); assert.match(text(), NO); assertBlockedAction(); noWrite(); });
    test("부모도 확정자를 아는 상태에서 최신 조회 " + l + " → 차단 유지 + 오류 별도", async () => { await blocked(); await refresh([row({ confirmedCount: 1 }), row2()]); serve(bad()); await press(button(LATEST)); assertBlockedAction(); assert.match(text(), NO); assert.ok(alerts()); noWrite(); });
    // 부모 재조회가 아직 안 됐거나 실패했을 때: 방금 확인한 '확정자 있음'을 실패한 조회가 지우면 안 된다.
    test("[회귀 D-6] 확정자 확인 → 부모는 옛 자료(0명) → 최신 조회 " + l + ": 실패한 조회가 차단을 풀지 않음", async () => { await blocked(); serve(bad()); await press(button(LATEST)); assert.ok(alerts()); noWrite(); assert.match(text(), NO, "이유 유지"); assert.ok(button(TRIGGER).disabled, "버튼 잠금 유지"); });
  }
  test("막힘 뒤 풀려 전송 → 미확정: 최초 본문 유지, 재조회 확정자에도 미확정·자동 전송 없음", async () => { await blocked(); await refresh([row(), row2()]); await open(mine([row({ termsVersion: 6 }), row2()])); onPost(json(503, {})); await confirm(); await refresh([row({ confirmedCount: 1, termsVersion: 8 }), row2()], LATER2); assert.match(text(), /미확정이에요/); assert.equal(posts(fx).length, 1); onPost(json(200, receipt({ termsVersion: 6 }))); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.match(text(), /마지막으로 확인한/); });
  test("막힘을 확인하는 동안 부모 재조회 시작 → 늦은 확정자 응답은 안내를 만들지 않음", async () => { await render(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(TRIGGER)); await refreshStart(); d.resolve(json(200, held())); await settle(); await refreshEnd([row(), row2()], LATER); assert.doesNotMatch(text(), NO); assert.ok(!button(TRIGGER).disabled); assert.equal(changed, 0); noWrite(); });
  test("막힘 → 이탈·복귀 → 관찰 안내가 남지 않고 POST 없음", async () => { await blocked(); await windowEvent("blur"); await windowEvent("focus"); assert.doesNotMatch(text(), NO); noWrite(); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("막힘 뒤 " + l + " → 안내 숨김, 준비 중이었다면 늦은 응답도 무시", async () => { await blocked(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(LATEST)); session = () => who ? json(200, who) : json(401, {}); await windowEvent("focus"); d.resolve(json(200, held())); await settle(); assert.doesNotMatch(text(), NO); assert.ok(!button(TRIGGER)); noWrite(); });
});

// D-6 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("D-6 재검증 보강", () => {
  const NO = /확정 근무가 남아/, LATER = "2026-12-10T00:03:00Z";
  const held = () => mine([row({ confirmedCount: 1, termsVersion: 4 }), row2()]);
  const alerts = () => [...panel().querySelectorAll("[role=alert]")].map(e => e.textContent).join(" / ");
  const locked = () => { assert.match(text(), NO); assertBlockedAction(); };
  const noWrite = () => { assert.equal(posts(fx).length, 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0); assert.ok(!dialog()); assert.ok(!owners.has(document)); };
  async function blocked() { await render(); await open(held()); locked(); }
  for (const [l, bad] of [["500", () => json(500, {})], ["404", () => json(404, {})], ["통신 오류", () => new TypeError("x")], ["HTML 200", () => new Response("<html>", { status: 200, headers: { "Content-Type": "text/html" } })], ["공고 누락", () => json(200, { ...mine(), jobPostings: [] })], ["시간 초과", null]]) {
    const fail = async () => { if (bad) { serve(bad()); await press(button(LATEST)); } else { serve(deferred().promise); await press(button(LATEST)); await act(async () => { clock.fire(CANCEL_TIMEOUT); clock.fire(15000); }); await settle(); } };
    test("[D-6 보강] " + l + " 두 번 실패 → 차단·오류 함께 유지 → 최신 0명 확인이면 오류·차단 모두 해제, POST 없음", async () => { await blocked(); for (let i = 0; i < 2; i++) { await fail(); locked(); assert.ok(alerts()); assert.doesNotMatch(alerts(), NO); } serve(mine()); await press(button(LATEST)); assert.doesNotMatch(text(), NO); assert.equal(alerts(), ""); assert.ok(!button(TRIGGER).disabled); noWrite(); });
    test("[D-6 보강] " + l + " 실패 뒤 부모 재조회 0명 → 차단 해제, 확정자 → 차단 유지, POST 없음", async () => { await blocked(); await fail(); await refreshStart(); await refreshEnd([row({ confirmedCount: 2 }), row2()], LATER); locked(); await refreshStart(); await refreshEnd([row(), row2()], "2026-12-10T00:04:00Z"); assert.doesNotMatch(text(), NO); assert.ok(!button(TRIGGER).disabled); noWrite(); });
  }
  test("[D-6 보강] 조회 중에도 이전 차단 유지", async () => { await blocked(); const d = deferred(); serve(d.promise); await press(button(LATEST)); locked(); d.resolve(json(200, held())); await settle(); locked(); noWrite(); });
  test("[D-6 보강] 실패 뒤 최신 조회에서 이미 취소·시작 → 현재 이유로 교체", async () => { await blocked(); serve(json(500, {})); await press(button(LATEST)); serve(mine(undefined, "2026-12-19T23:00:00Z")); await press(button(LATEST)); assert.match(text(), /이미 시작/); assert.doesNotMatch(text(), NO); assertBlockedAction(); serve(mine([gone(), row2()])); await press(button(LATEST)); assert.match(text(), /현재 모집 취소 상태/); noWrite(); });
  for (const st of [401, 403]) test("[D-6 보강] 막힘 뒤 최신 조회 " + st + " → 안내 숨김, POST 없음", async () => { await blocked(); serve(json(st, {})); await press(button(LATEST)); assert.doesNotMatch(text(), NO); assert.ok(!button(TRIGGER)); noWrite(); });
  test("[D-6 보강] 실패 뒤 이탈·복귀 → 이전 관찰·오류가 남지 않음", async () => { await blocked(); serve(json(500, {})); await press(button(LATEST)); await windowEvent("blur"); await windowEvent("focus"); assert.doesNotMatch(text(), NO); assert.equal(alerts(), ""); noWrite(); });
  test("[D-6 보강] 다른 날짜의 실패는 서로 영향 없음", async () => { await blocked(); await open(json(500, {}), S2); assert.match(text(S2), /HTTP 500/); assert.doesNotMatch(text(S2), NO); locked(); assert.doesNotMatch(text(), /HTTP 500/); noWrite(); });
  test("[D-6 보강] 미확정에서 확정자 확인 → 최신 조회 실패 → 미확정·최초 본문 유지, 자동 전송 없음", async () => { await unknown(); serve(held()); await press(button(LATEST)); serve(json(500, {})); await press(button(LATEST)); assert.match(text(), /미확정이에요/); assert.equal(posts(fx).length, 1); onPost(json(200, receipt())); await press(button(RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.match(text(), /마지막으로 확인한/); });
  test("[D-6 보강] 이전 성공 뒤 최신 조회 실패 → 성공 기록 유지, POST 추가 없음", async () => { await succeed(); const b = button(LATEST); if (b) { serve(json(500, {})); await press(b); } assert.match(text(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
  test("[D-6 보강] 실패한 조회 뒤 포커스는 패널 밖으로 옮겨지지 않음", async () => { await blocked(); button(LATEST).focus(); serve(json(500, {})); await press(button(LATEST)); assert.ok(panel().contains(document.activeElement)); });
});

for(const kind of ["통신 실패","503","버전 충돌"])test("[PR131 P2] 미확정→최신 확정자 차단→부모 실패→재확인 "+kind+"에도 차단 유지",async()=>{
 await unknown();serve(mine([row({confirmedCount:1}),row2()],"2026-12-10T00:02:00Z"));await press(button(LATEST));
 await refreshStart();loading=false;await render();assert.match(text(),/확정 근무가 남아/);assertBlockedAction();
 const d=deferred();onPost(d.promise);await press(button(RETRY));assert.match(text(),/확정 근무가 남아/);assertBlockedAction();
 if(kind==="통신 실패")d.reject(new TypeError("network"));else d.resolve(json(kind==="503"?503:409,{code:kind==="503"?"FAILED":"SCHEDULE_VERSION_CONFLICT"}));await settle();
 assert.match(text(),/확정 근무가 남아/);assertBlockedAction();assert.equal(posts(fx).length,2);assert.equal(posts(fx)[0].init.body,posts(fx)[1].init.body);
 serve(mine([row(),row2()],"2026-12-10T00:05:00Z"));await press(button(LATEST));assert.doesNotMatch(text(),/확정 근무가 남아/);
 assert.equal(button(TRIGGER).disabled,kind!=="버전 충돌","다른 미확정 보호는 유지");assert.equal(posts(fx).length,2);
});

// PR131 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("PR131 P2 재검증 보강", () => {
  const NO = /확정 근무가 남아/, CAN = /모집 취소가 가능한 상태예요/, MAYBE = /아직 모집 취소 상태가 아니에요/;
  const at = n => "2026-12-10T00:0" + n + ":00Z", held = (n = 2) => mine([row({ confirmedCount: 1, termsVersion: 9 }), row2()], at(n));
  const FAILS = [["통신 실패", () => new TypeError("x"), true], ["503", () => json(503, {}), true], ["HTML 200", () => new Response("<html>", { status: 200, headers: { "Content-Type": "text/html" } }), true], ["버전 충돌", () => json(409, { code: "SCHEDULE_VERSION_CONFLICT" }), false], ["확정자 거절", () => json(409, { code: "SCHEDULE_ALREADY_CONFIRMED" }), false]];
  const locked = () => { assert.match(text(), NO); assertBlockedAction(); assert.ok(!dialog()); };
  const sameBody = n => { assert.equal(posts(fx).length, n); assert.equal(new Set(posts(fx).map(c => c.init.body)).size, 1); };
  async function heldUnknown() { await unknown(); serve(held()); await press(button(LATEST)); await refreshStart(); loading = false; await render(); locked(); }
  for (const [l, reply, stays] of FAILS) {
    test("[P2 보강] " + l + " → 부모 재조회 0명으로도 차단 해제, 미확정 보호만 남음", async () => { await heldUnknown(); onPost(reply()); await press(button(RETRY)); locked(); assert.equal(/결과가 미확정이에요/.test(text()), stays); await refreshStart(); await refreshEnd([row(), row2()], at(5)); assert.ok(![...panel().querySelectorAll("p.fine,p[role=status]")].some(p => NO.test(p.textContent)), "차단 안내 해제(서버 거절 이유는 별도 alert)"); assert.equal(button(TRIGGER).disabled, stays); sameBody(2); });
    test("[P2 보강] " + l + " → 이후 조회 실패·다시 확정자면 차단 유지", async () => { await heldUnknown(); onPost(reply()); await press(button(RETRY)); serve(json(500, {})); await press(button(LATEST)); locked(); serve(held(4)); await press(button(LATEST)); locked(); sameBody(2); });
  }
  test("[P2 보강] 재확인을 반복 실패해도 차단·최초 본문 유지, 자동 전송 없음", async () => { await heldUnknown(); for (let i = 0; i < 3; i++) { onPost(json(503, {})); await press(button(RETRY)); locked(); } sameBody(4); });
  test("[P2 보강] 이미 시작 차단도 재확인 실패 뒤 유지", async () => { await unknown(); serve(mine(undefined, "2026-12-19T23:00:00Z")); await press(button(LATEST)); onPost(json(503, {})); await press(button(RETRY)); assert.match(text(), /이미 시작/); assertBlockedAction(); sameBody(2); });
  test("[P2 보강] 차단이 아닌 이전 최신 안내는 재확인 시작 때 정리", async () => { await unknown(); serve(mine()); await press(button(LATEST)); assert.match(text(), MAYBE); const d = deferred(); onPost(d.promise); await press(button(RETRY)); assert.doesNotMatch(text(), MAYBE); assert.doesNotMatch(text(), CAN); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.doesNotMatch(text(), CAN, "버전 충돌 뒤 옛 '취소 가능' 안내를 되살리지 않음"); sameBody(2); });
  for (const [label, reply, unresolved] of FAILS.filter(([label]) => ["통신 실패", "503", "버전 충돌"].includes(label))) {
    test("[P2-2 회귀] 부모 0명 조회로 대체된 안내는 재확인 " + label + "에도 복원하지 않음", async () => {
      await unknown();
      serve(held()); await press(button(LATEST));
      assert.match(text(), NO);
      await refreshStart(); await refreshEnd([row(), row2()], at(4));
      assert.doesNotMatch(text(), NO);
      const d = deferred(); onPost(d.promise); await press(button(RETRY));
      assert.doesNotMatch(text(), MAYBE, "재확인 대기 중 이전 안내 정리");
      assert.doesNotMatch(text(), CAN, "재확인 대기 중 취소 가능 안내 없음");
      assert.ok(button(TRIGGER).disabled, "진행 중에는 신규 취소 차단");
      d.resolve(reply()); await settle();
      assert.doesNotMatch(text(), CAN, "실패 뒤 이전 취소 가능 안내를 되살리지 않음");
      assert.doesNotMatch(text(), MAYBE);
      assert.doesNotMatch(text(), NO, "새 부모 조회에서 해제한 차단을 되살리지 않음");
      assert.equal(/결과가 미확정이에요/.test(text()), unresolved);
      assert.equal(button(TRIGGER).disabled, unresolved);
      assert.ok(button(LATEST), "실패 뒤 최신 조회 경로 유지");
      assert.ok(!dialog(), "새 확인창을 자동으로 열지 않음");
      sameBody(2);
    });
  }
  test("[P2 보강] 재확인 성공 → 부모가 취소 상태를 반환하면 확정자 안내 없음", async () => { await heldUnknown(); onPost(json(200, receipt())); await press(button(RETRY)); await refreshStart(); await refreshEnd([gone(), row2()], at(6)); assert.doesNotMatch(text(), NO); assert.match(text(), /마지막으로 확인한/); sameBody(2); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("[P2 보강] 차단 유지 재확인 중 " + l + " → 중단·숨김, 늦은 거절이 되살리지 않음", async () => { await heldUnknown(); const d = lateIgnoringAbort(); onPost(d.promise); await press(button(RETRY)); session = () => who ? json(200, who) : json(401, {}); await windowEvent("focus"); assert.ok(posts(fx)[1].init.signal.aborted); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.doesNotMatch(text(), NO); assert.ok(!button(TRIGGER)); session = () => json(200, EMPLOYER); await press(button("로그인 상태 확인")); assert.match(text(), /결과가 미확정이에요/); sameBody(2); });
  test("[P2 보강] 다른 날짜 안내·버튼에 영향 없음", async () => { await heldUnknown(); const s2 = text(S2); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button(RETRY)); assert.equal(text(S2), s2); assert.ok(!button(TRIGGER, S2).disabled); });
});

// PR131 P2-2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("PR131 P2-2 재검증 보강", () => {
  const NO = /확정 근무가 남아/, CAN = /모집 취소가 가능한 상태예요/, MAYBE = /아직 모집 취소 상태가 아니에요/, OPEN = /결과가 미확정이에요/;
  const at = n => "2026-12-10T00:0" + n + ":00Z", held = (n = 2) => mine([row({ confirmedCount: 1, termsVersion: 9 }), row2()], at(n));
  const FAILS = [["통신 실패", () => new TypeError("x"), true], ["503", () => json(503, {}), true], ["버전 충돌", () => json(409, { code: "SCHEDULE_VERSION_CONFLICT" }), false]];
  const sameBody = n => { assert.equal(posts(fx).length, n); assert.equal(new Set(posts(fx).map(c => c.init.body)).size, 1); };
  async function direct() { await unknown(); serve(held()); await press(button(LATEST)); assert.match(text(), NO); }
  async function parent(rows, n) { await refreshStart(); await refreshEnd(rows, at(n)); }
  async function replaced() { await direct(); await parent([row(), row2()], 4); assert.doesNotMatch(text(), NO); }
  for (const [l, reply, stays] of FAILS) {
    test("[P2-2 보강] 부모가 다시 확정자 1명을 주면 재확인 " + l + " 중·뒤에도 차단 유지", async () => { await direct(); await parent([row({ confirmedCount: 1 }), row2()], 4); const d = deferred(); onPost(d.promise); await press(button(RETRY)); assert.match(text(), NO); assertBlockedAction(); d.resolve(reply()); await settle(); assert.match(text(), NO); assertBlockedAction(); assert.equal(OPEN.test(text()), stays); assert.ok(!dialog()); sameBody(2); });
    test("[P2-2 보강] 부모 0명 뒤 직접 조회로 다시 1명이면 재확인 " + l + " 중·뒤에도 차단 유지", async () => { await replaced(); serve(held(5)); await press(button(LATEST)); assert.match(text(), NO); const d = deferred(); onPost(d.promise); await press(button(RETRY)); assert.match(text(), NO); d.resolve(reply()); await settle(); assert.match(text(), NO); assertBlockedAction(); assert.equal(OPEN.test(text()), stays); sameBody(2); });
    test("[P2-2 보강] 부모 0명 → 다음 부모 조회 실패 → 재확인 " + l + "에도 옛 안내 없음", async () => { await replaced(); await refreshStart(); loading = false; await render(); onPost(reply()); await press(button(RETRY)); for (const p of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), p); assert.equal(button(TRIGGER).disabled, stays); sameBody(2); });
    test("[P2-2 보강] 재확인 대기 중 부모 조회 실패 → " + l + " 뒤에도 현재 차단 유지", async () => { await direct(); const d = deferred(); onPost(d.promise); await press(button(RETRY)); await refreshStart(); loading = false; await render(); assert.match(text(), NO); d.resolve(reply()); await settle(); assert.match(text(), NO); assertBlockedAction(); assert.ok(!posts(fx)[1].init.signal.aborted); sameBody(2); });
    test("[P2-2 보강] 재확인 대기 중 부모가 0명으로 대체 → " + l + " 뒤 차단·미확정·본문 처리", async () => { await direct(); const d = deferred(); onPost(d.promise); await press(button(RETRY)); assert.match(text(), NO); await parent([row(), row2()], 4); assert.doesNotMatch(text(), NO); assert.doesNotMatch(text(), CAN); assertBlockedAction(); d.resolve(reply()); await settle(); assert.doesNotMatch(text(), NO); assert.equal(OPEN.test(text()), stays); assert.equal(button(TRIGGER).disabled, stays); assert.ok(!dialog()); sameBody(2); });
    test("[P2-3 회귀] 재확인 대기 중 부모가 0명으로 대체 → " + l + " 뒤 옛 안내 없음", async () => {
      await direct();
      const d = deferred(); onPost(d.promise); await press(button(RETRY));
      assert.match(text(), NO);
      await parent([row(), row2()], 4);
      for (const stale of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), stale, "새 부모 자료 반영 즉시 이전 관찰 안내 제외");
      assert.ok(button(TRIGGER).disabled, "재확인 대기 중 새 취소 차단");
      assert.ok(!posts(fx)[1].init.signal.aborted, "부모 재조회가 진행 중 POST를 중단하지 않음");
      d.resolve(reply()); await settle();
      for (const stale of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), stale, "실패 뒤에도 이전 안내를 되살리지 않음");
      assert.equal(OPEN.test(text()), stays);
      assert.equal(button(TRIGGER).disabled, stays);
      assert.ok(button(LATEST), "최신 상태 확인 경로 유지");
      assert.ok(!dialog(), "자동 확인창 없음");
      sameBody(2);
    });
    test("[P2-4 회귀] 재확인 " + l + " 뒤 새 차단 조회와 부모 갱신은 안내·조회 버튼 복구", async () => {
      await direct();
      const d = deferred(); onPost(d.promise); await press(button(RETRY));
      await parent([row(), row2()], 4);
      d.resolve(reply()); await settle();
      assert.doesNotMatch(text(), CAN);
      serve(held(5)); await press(button(LATEST));
      await parent([row({ confirmedCount: 1 }), row2()], 6);
      assert.match(text(), NO);
      assert.match(text(), stays ? /아직 모집 취소 상태가 아니에요/ : /최신 일정을 확인했어요/);
      assert.ok(button(LATEST), "후속 부모 조회가 정상 안내와 재조회 경로를 제거하지 않음");
      assert.ok(!button(LATEST).disabled);
      assertBlockedAction();
      assert.ok(!dialog());
      assert.equal(OPEN.test(text()), stays);
      sameBody(2);
      serve(json(500, {})); await press(button(LATEST));
      assert.match(text(), NO);
      assert.ok(button(LATEST));
      assertBlockedAction();
      sameBody(2);
    });
    test("[P2-2 보강] 차단 유지 재확인 " + l + " 끝난 뒤 부모가 0명 → 차단 해제, 자동 전송·확인창 없음", async () => { await direct(); onPost(reply()); await press(button(RETRY)); await parent([row(), row2()], 4); assert.ok(![...panel().querySelectorAll("p.fine")].some(p => NO.test(p.textContent))); assert.equal(button(TRIGGER).disabled, stays); assert.ok(!dialog()); sameBody(2); });
  }
  test("[P2-2 보강] 대체 뒤 재확인을 반복 실패해도 옛 안내 없음, 본문 유지", async () => { await replaced(); for (let i = 0; i < 3; i++) { onPost(json(503, {})); await press(button(RETRY)); for (const p of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), p); assert.match(text(), OPEN); } sameBody(4); });
  test("[P2-2 보강] 버전 충돌 뒤 새 취소는 최신 조회와 확인창을 거침, 자동 전송 없음", async () => { await replaced(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button(RETRY)); sameBody(2); await open(mine([row({ termsVersion: 9 }), row2()], at(5))); assert.ok(dialog()); sameBody(2); });
  test("[P2-2 보강] 이미 시작: 부모 조회 실패 뒤에도 재확인 시작·버전 충돌에 유지", async () => { await unknown(); serve(mine(undefined, "2026-12-19T23:00:00Z")); await press(button(LATEST)); await refreshStart(); loading = false; await render(); const d = deferred(); onPost(d.promise); await press(button(RETRY)); assert.match(text(), /이미 시작/); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.match(text(), /이미 시작/); assertBlockedAction(); sameBody(2); });
  test("[P2-2 보강] 대체 뒤 재확인 성공 → 결과만 표시, 옛 안내 없음", async () => { await replaced(); onPost(json(200, receipt())); await press(button(RETRY)); for (const p of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), p); assert.match(text(), /마지막으로 확인한/); sameBody(2); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 9 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("[P2-2 보강] 대체 뒤 재확인 중 " + l + " → 숨김, 늦은 응답이 옛 안내를 되살리지 않고 복구 시 미확정 유지", async () => { await replaced(); const d = lateIgnoringAbort(); onPost(d.promise); await press(button(RETRY)); session = () => who ? json(200, who) : json(401, {}); await windowEvent("focus"); assert.ok(posts(fx)[1].init.signal.aborted); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); for (const p of [NO, CAN, MAYBE, OPEN]) assert.doesNotMatch(text(), p); assert.ok(!button(TRIGGER)); session = () => json(200, EMPLOYER); await press(button("로그인 상태 확인")); assert.match(text(), OPEN); assertBlockedAction(); for (const p of [NO, CAN, MAYBE]) assert.doesNotMatch(text(), p); sameBody(2); });
});

function assertBlockedAction(){
 const b=button(TRIGGER);assert.ok(b);if(b.disabled)return;
 const messages=[],before=fx.calls.length,previous=window.alert;window.alert=value=>messages.push(value);
 try{click(b);}finally{window.alert=previous;}
 assert.match(messages[0],/이미 시작/);assert.equal(fx.calls.length,before,"안내만 표시하고 조회·취소 요청 없음");
}

test("시작 경계의 확정 근무 1명: 모집 취소는 클릭 안내만, API 요청 없음",async()=>{
 view={posting:posting([row({confirmedCount:1})]),asOf:"2026-12-19T23:00:00Z"};await render();assert.equal(button(TRIGGER).disabled,false);
 const messages=[],previous=window.alert;window.alert=value=>messages.push(value);try{await press(button(TRIGGER));}finally{window.alert=previous;}
 assert.match(messages[0],/이미 시작/);assert.equal(fx.calls.length,0);assert.equal(dialog(),null);
});
