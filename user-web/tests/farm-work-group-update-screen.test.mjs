// FarmWorkGroupUpdatePanel.tsx(작업군 수정 버튼·입력창·확인창·결과) 화면 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 모집 마감 패널을 함께 그리고 busy를 합친다. 실제 브라우저 포커스·select 동작, 실제 서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import * as closing from "./farm-recruitment-close-support.mjs";
import { AS_OF, CSRF_URL, DATE, FROM, ME_URL, MINE_URL, POSTING, PUT_URL, TO, TO2, UPDATE_TIMEOUT, body, bodyOf, flow, mine, noop, posting, putCalls, receipt, removed, s1, s2, saved, snapshot } from "./farm-work-group-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: Panel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmWorkGroupUpdatePanel.tsx");
const { useFarmWorkGroupUpdate } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkGroupUpdate.ts");
const { default: ClosePanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmRecruitmentClosePanel.tsx");
const { useFarmRecruitmentClose } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmRecruitmentClose.ts");
const { farmEmployerModalOwners } = await vite.ssrLoadModule("/src/domains/farm/model/farmEmployerModalOwners.ts");
const { workGroupName } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const { postingWorkGroups } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobCreateModel.ts");
const ID = EMPLOYER.id, LABEL = "공고 작업군 수정", TRIGGER = "작업군 수정";
const NAME = g => workGroupName(g);
let fx, clock, logs, root, container, session, visibility, changed, snap, loading, extraBusy, onRefresh;
function Harness({ memberId, view, sourceLoading, otherBusy }) {
  const update = useFarmWorkGroupUpdate(memberId), close = useFarmRecruitmentClose(memberId);
  if (memberId === null) return null;
  const busy = !!(update.busy || close.busy || otherBusy);
  return h("main", null, h("button", { id: "outside" }, "바깥"),
    h("div", { id: "wg" }, h(Panel, { memberId, postingId: POSTING, snapshot: view, sourceLoading, actions: { ...update, busy }, onChanged: () => { changed++; onRefresh?.(); } })),
    h("div", { id: "close" }, h(ClosePanel, { memberId, postingId: POSTING, scheduleId: 11, title: "[가상] 사과 수확", status: "OPEN", actions: { ...close, busy }, onChanged: () => {}, onCheckSession: () => {} })));
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, view: snap, sourceLoading: loading, otherBusy: extraBusy })); }); await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const panel = () => container.querySelector(".farm-work-group-update");
const text = () => panel()?.textContent ?? "";
const button = label => byText(panel(), "button", label);
const dialog = () => container.querySelector("[role=dialog]");
const editor = () => container.querySelector(`[role=dialog][aria-label="${LABEL}"]`);
const confirming = () => container.querySelector('[role=dialog][aria-label="작업군 변경 내용 확인"]');
const select = () => editor().querySelector("select[name=workGroupId]");
async function choose(value) { await act(async () => { const el = select(); Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, value); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(3); }
const submit = () => byText(editor(), "button", "변경 내용 확인");
const finalButton = () => byText(confirming(), "button", "작업군 변경 확정");
const serve = v => fx.on("GET", MINE_URL, v?.jobPostings ? json(200, v) : v);
async function open(v = mine()) { serve(v); await press(button(TRIGGER)); }
async function toConfirm(v, g = TO) { await open(v); assert.ok(editor(), text()); await choose(g); await press(submit()); assert.ok(confirming(), dialog()?.textContent); }
const confirm = () => press(finalButton());
const onPut = r => fx.on("PUT", PUT_URL(), r);
async function key(k, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: k, shiftKey, bubbles: true, cancelable: true })); }); await settle(3); }
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
// 부모의 공고 재조회: 조회 중 표시 → 완료
async function refreshStart() { loading = true; await render(); }
async function refreshEnd(p = snap.posting, asOf = "2026-12-10T00:01:00Z") { loading = false; snap = snapshot(p, asOf); await render(); }
beforeEach(() => { window.confirm=()=>true;
  fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]); logs = captureConsole(); session = () => json(200, EMPLOYER); visibility = "visible";
  changed = 0; snap = snapshot(); loading = false; extraBusy = false; onRefresh = null; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session()).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.equal(localStorage.length + sessionStorage.length, 0); assert.equal(location.href, "http://localhost:5173/");
  assert.ok(!document.querySelector("[inert]"), "inert 잔존 없음"); assert.ok(!farmEmployerModalOwners.has(document), "모달 소유권 잔존 없음");
});

describe("진입과 선택", () => {
  test("화면 진입만으로 요청 없음", async () => { await render(); assert.equal(fx.calls.length, 0); assert.ok(text().includes(NAME(FROM))); });
  test("버튼 → 준비 조회가 끝나기 전에는 입력창 없음, 끝나면 최신 값 표시, CSRF·PUT 없음", async () => { await render(); const d = deferred(); serve(d.promise); await press(button(TRIGGER)); assert.ok(!dialog()); assert.match(text(), /확인하고 있어요/); d.resolve(json(200, mine(saved(TO2)))); await settle(); assert.ok(editor()); assert.equal(select().value, TO2); assert.ok(editor().textContent.includes(NAME(TO2))); assert.deepEqual(flow(fx), ["me", "mine", "me"]); });
  test("선택지는 빈 선택 + 등록 화면과 같은 6개", async () => { await render(); await open(); assert.deepEqual([...select().options].map(o => [o.value, o.textContent]), [["", "작업군 선택"], ...postingWorkGroups.map(([c, l]) => [c, l])]); });
  test("현재 값 그대로면 저장 불가, 바꾸면 가능, 되돌리면 다시 불가", async () => { await render(); await open(); assert.equal(select().value, FROM); assert.ok(submit().disabled); assert.match(editor().textContent, /기존 작업군과 같아요/); await choose(TO); assert.ok(!submit().disabled); await choose(FROM); assert.ok(submit().disabled); await choose(""); assert.ok(submit().disabled); });
  test("null은 미등록, 직접 골라야 저장 가능", async () => { const p = posting({ workGroupId: null }); snap = snapshot(p); await render(); assert.match(text(), /미등록/); await open(mine(p)); assert.equal(select().value, ""); assert.ok(submit().disabled); await choose(TO); assert.ok(!submit().disabled); await press(submit()); assert.match(confirming().textContent, /변경 전: .*미등록/); });
  test("form 직접 제출로 잠금을 우회할 수 없음", async () => { await render(); await open(); await act(async () => { editor().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); assert.ok(!confirming()); });
  test("확인창: 변경 전·후, 대상 일정 수(REMOVED 제외), 유지되는 것 안내, PUT 없음", async () => { await render(); await toConfirm(); const t = confirming().textContent; assert.ok(t.includes("변경 전: " + NAME(FROM)) && t.includes("변경 후: " + NAME(TO))); assert.match(t, /일정 2개/); assert.match(t, /일급·정원·근무시간·모집 상태는 바뀌지 않/); assert.match(t, /다시 확인/); assert.equal(putCalls(fx).length, 0); });
  test("확인창 → 입력 내용 수정 → 선택 유지", async () => { await render(); await toConfirm(); await press(byText(confirming(), "button", "입력 내용 수정")); assert.equal(select().value, TO); assert.ok(!submit().disabled); });
  for (const [l, p, asOf, re] of [["확정 근무", posting({ schedules: [s1({ confirmedCount: 1 })] }), AS_OF, /확정 근무/], ["시작", posting(), "2026-12-19T23:00:00Z", /이미 시작/], ["전체 취소", posting({ schedules: [removed()] }), AS_OF, /모집 일정이 없/], ["시작 시각 누락", posting({ schedules: [s1({ plannedStartAt: null })] }), AS_OF, /시작 시각/], ["시간대 없음", posting({ timeZone: null }), AS_OF, /시간대/], ["버전 상한", posting({ schedules: [s1({ termsVersion: 2147483647 })] }), AS_OF, /버전을 더/]]) test("수정 불가 " + l + " → 버튼 비활성·이유", async () => { snap = snapshot(p, asOf); await render(); assert.ok(button(TRIGGER).disabled); const reason=panel().querySelector(".farm-edit-blocked-reason"); assert.match(reason.textContent, re); assert.equal(reason.hidden, false); });
  test("최신 조회에서 시작됨 → 저장 불가, 이유 표시", async () => { await render(); await open(mine(posting(), "2026-12-19T23:00:00Z")); if (editor()) { await choose(TO); assert.ok(submit().disabled); } assert.match(text(), /이미 시작/); });
  test("단말 시각과 무관", async () => { const real = Date.now; try { Date.now = () => Date.parse("2030-01-01T00:00:00Z"); await render(); assert.ok(!button(TRIGGER).disabled); } finally { Date.now = real; } });
  test("준비 조회 실패 → 입력창 없음, 오류, 다시 시도 가능", async () => { await render(); await open(json(500, {})); assert.ok(!dialog()); assert.match(text(), /HTTP 500/); await open(); assert.ok(editor()); });
  for (const how of ["sourceLoading", "busy"]) test(how + " 중 버튼 비활성", async () => { if (how === "busy") extraBusy = true; else loading = true; await render(); assert.ok(button(TRIGGER).disabled); });
});

describe("저장과 결과", () => {
  test("최종 확인 → PUT 1회, 창 닫힘, 부모 재조회, 결과·새 작업군, 포커스 복귀", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); assert.equal(putCalls(fx).length, 1); assert.deepEqual(bodyOf(putCalls(fx)[0]), body()); assert.ok(!dialog()); assert.equal(changed, 1); assert.match(text(), /마지막으로 확인한 저장 결과/); assert.match(text(), /변경 일정 2개/); assert.ok(text().includes("작업군: " + NAME(TO))); assert.ok(document.activeElement === button(TRIGGER)); assert.doesNotMatch(text(), /초안을 보관/); });
  test("이중 클릭 → PUT 1회", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await act(async () => { const b = finalButton(); click(b); click(b); }); await waitPut(1); d.resolve(json(200, receipt())); await settle(); assert.equal(putCalls(fx).length, 1); });
  test("재시도 응답의 changed가 일정과 어긋나면 성공으로 표시하지 않고 미확정 유지", async () => { await render(); await toConfirm(); onPut(json(503, {})); await confirm(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(200, receipt({ changed: false }))); await press(button("같은 내용으로 작업군 결과 확인")); assert.match(text(), /미확정/); assert.doesNotMatch(text(), /마지막으로 확인한/); });
  test("성공 뒤 재조회해도 같은 패널, 결과 유지, 옮긴 포커스를 뺏지 않음", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); const same = panel(); await act(async () => document.getElementById("outside").focus()); await refreshStart(); await refreshEnd(saved()); assert.ok(panel() === same); assert.match(text(), /마지막으로 확인한/); assert.ok(document.activeElement.id === "outside"); assert.ok(!dialog()); });
  test("성공 뒤 더 최신 공고가 오면 작업군 표시는 최신 값", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); await refreshEnd(saved(TO2, 2)); assert.ok(panel().querySelector(".farm-work-group-heading").textContent.includes(NAME(TO2))); });
  test("저장 중 창을 닫아도 요청 유지, 결과 표시", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(button(TRIGGER).disabled); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /마지막으로 확인한/); assert.equal(changed, 1); });
  test("저장 중 부모 재조회(창 닫힘) → 요청·패널 유지, 성공 표시", async () => { await render(); await toConfirm(); const d = deferred(), same = panel(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); await refreshStart(); assert.ok(!putCalls(fx)[0].signal.aborted); await refreshEnd(); d.resolve(json(200, receipt())); await settle(); assert.ok(panel() === same); assert.match(text(), /마지막으로 확인한/); });
  // D-1 일반 회귀: 조회 세대와 진행 중 쓰기의 편집기 수명을 구분한다.
  test("저장 중 부모 재조회(창 열림) → 요청 유지, 성공 뒤 입력창이 남지 않음", async () => {
    await render(); await toConfirm(); const d = deferred(), same = panel(); onPut(d.promise); await confirm(); await waitPut(1);
    const request = putCalls(fx)[0]; await refreshStart(); await refreshEnd();
    assert.ok(!request.signal.aborted); assert.strictEqual(panel(), same);
    d.resolve(json(200, receipt())); await settle();
    assert.match(text(), /마지막으로 확인한/); assert.ok(!dialog(), "성공 뒤 입력창은 닫힘");
    assert.equal(putCalls(fx).length, 1); assert.ok(!request.signal.aborted); assert.strictEqual(panel(), same);
  });
  test("확인창에서 부모 재조회 → 확인 무효, 다시 비교해야 저장 가능, 선택 유지", async () => { await render(); await toConfirm(); await refreshStart(); await refreshEnd(); assert.ok(!confirming()); assert.equal(select().value, TO); assert.ok(submit().disabled); assert.equal(putCalls(fx).length, 0); serve(mine()); await press(byText(editor(), "button", "최신 공고와 비교")); assert.ok(!submit().disabled); });
});

describe("충돌·초안", () => {
  for (const [st, code] of [[409, "SCHEDULE_VERSION_CONFLICT"], [403, null]]) for (const [l, bad] of [["500", () => json(500, {})], ["통신 오류", () => new TypeError("x")]]) test(`${st} → 비교 ${l} → 성공: 선택·비교 버튼 유지, 재확인 뒤에만 PUT`, async () => {
    await render(); await toConfirm(); onPut(json(st, code ? { code } : {})); await confirm(); assert.equal(select().value, TO); assert.ok(submit().disabled);
    serve(bad()); await press(byText(editor(), "button", "최신 공고와 비교")); assert.equal(select().value, TO); assert.ok(submit().disabled); assert.ok(byText(editor(), "button", "최신 공고와 비교")); assert.equal(putCalls(fx).length, 1);
    serve(mine(saved(TO2))); await press(byText(editor(), "button", "최신 공고와 비교")); assert.equal(select().value, TO); assert.ok(editor().textContent.includes(NAME(TO2))); assert.ok(!submit().disabled); assert.equal(putCalls(fx).length, 1);
    await press(submit()); assert.ok(confirming().textContent.includes("변경 전: " + NAME(TO2))); onPut(json(200, receipt({ schedules: receipt().schedules.map(x => x.changed ? { ...x, termsVersion: x.termsVersion + 1 } : x) }))); await confirm(); assert.deepEqual(bodyOf(putCalls(fx)[1]).expectedSchedules.map(x => x.termsVersion), [4, 2, 5]);
  });
  test("선택 후 닫기에서 변경 폐기를 확인하면 최신 저장값으로 재진입", async () => { await render(); await open(); await choose(TO); await press(byText(editor(), "button", "돌아가기")); assert.doesNotMatch(text(), /초안을 보관/); await open(mine(saved(TO2))); assert.equal(select().value, TO2); assert.ok(editor().textContent.includes(NAME(TO2))); });
  test("선택을 비우고 닫은 뒤 다시 열면 저장 불가 상태", async () => { await render(); await open(); await choose(""); await press(byText(editor(), "button", "돌아가기")); await open(); assert.ok(submit().disabled); });
  test("이전 성공 → 다른 작업군 실패 → 이전 성공 표시 유지", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); await toConfirm(mine(saved()), TO2); onPut(json(409, { code: "WORK_ALREADY_STARTED" })); await confirm(); assert.match(text(), new RegExp("마지막으로 확인한 저장 결과작업군: " + NAME(TO).replace(/[()]/g, "\\$&"))); });
});

describe("미확정", () => {
  async function unknown() { await render(); await toConfirm(); onPut(new TypeError("x")); await confirm(); await press(byText(dialog(), "button", "돌아가기")); assert.match(text(), /미확정/); }
  test("미확정이면 새 수정 잠금, 자동 PUT 없음", async () => { await unknown(); assert.ok(button(TRIGGER).disabled); assert.equal(putCalls(fx).length, 1); });
  test("재시도 전처리 실패 → 잠금 유지, 다음 재시도는 최초 본문, 성공 표시", async () => { await unknown(); fx.on("GET", CSRF_URL, json(500, {})); await press(button("같은 내용으로 작업군 결과 확인")); assert.match(text(), /미확정/); assert.equal(putCalls(fx).length, 1); onPut(json(200, receipt())); await press(button("같은 내용으로 작업군 결과 확인")); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); assert.match(text(), /마지막으로 확인한/); assert.ok(!button(TRIGGER).disabled); });
  test("최신 조회 반영 → '현재 반영'만, 성공 영수증 없음, 부모 재조회", async () => { await unknown(); serve(mine(saved())); await press(button("최신 작업군 확인")); assert.match(text(), /현재 작업군에 선택한 내용이 반영/); assert.doesNotMatch(text(), /마지막으로 확인한|작업군을 변경했어요|미확정/); assert.equal(putCalls(fx).length, 1); assert.equal(changed, 1); });
  test("현재 반영을 확인한 뒤 '초안 보관·다시 확인' 안내가 남지 않음", async () => {
    await unknown(); serve(mine(saved())); await press(button("최신 작업군 확인"));
    assert.match(text(), /현재 작업군에 선택한 내용이 반영/); assert.doesNotMatch(text(), /초안을 보관하고 있어요|마지막으로 확인한/);
    assert.equal(putCalls(fx).length, 1); await open(mine(saved()));
    assert.equal(select().value, TO); assert.ok(submit().disabled); assert.equal(putCalls(fx).length, 1);
  });
  test("버전이 바뀜 → 비교 안내, 다시 열면 선택 유지, 재확인 뒤 저장", async () => { await unknown(); serve(mine(saved(TO2))); await press(button("최신 작업군 확인")); assert.match(text(), /비교/); await open(mine(saved(TO2))); assert.equal(select().value, TO); assert.equal(putCalls(fx).length, 1); });
  test("같은 버전·기존 작업군 → 미확정 유지", async () => { await unknown(); serve(mine()); await press(button("최신 작업군 확인")); assert.match(text(), /미확정/); });
  test("재시도 404 뒤 다시 열면 최신 조회부터 하고 바로 저장되지 않음", async () => { await unknown(); onPut(json(404, { code: "JOB_POSTING_NOT_FOUND" })); await press(button("같은 내용으로 작업군 결과 확인")); assert.doesNotMatch(text(), /미확정이에요/); const n = fx.calls.filter(c => c.url === MINE_URL).length; await open(); assert.equal(fx.calls.filter(c => c.url === MINE_URL).length, n + 1); assert.equal(putCalls(fx).length, 2); });
  test("최신 조회 500 → 미확정 유지", async () => { await unknown(); serve(json(500, {})); await press(button("최신 작업군 확인")); assert.match(text(), /미확정/); assert.match(text(), /HTTP 500/); });
  // D-3 일반 회귀: 실제 저장의 높은 버전을 늦게 도착한 과거 조회보다 우선한다.
  test("재시도 성공 뒤(재조회 전에도) 화면의 작업군은 저장된 값", async () => {
    await unknown(); serve(mine()); await press(button("최신 작업군 확인"));
    await refreshEnd(posting(), "2026-12-10T00:05:00Z"); onPut(json(200, receipt()));
    await press(button("같은 내용으로 작업군 결과 확인"));
    assert.ok(panel().querySelector(".farm-work-group-heading").textContent.includes(NAME(TO)));
    assert.equal(putCalls(fx).length, 2);
    await refreshEnd(posting(), "2026-12-10T00:06:00Z");
    assert.ok(panel().querySelector(".farm-work-group-heading").textContent.includes(NAME(TO)), "늦은 옛 버전으로 되돌리지 않음");
    await refreshEnd(saved(TO2, 2), AS_OF);
    assert.ok(panel().querySelector(".farm-work-group-heading").textContent.includes(NAME(TO2)), "더 높은 버전은 조회 시각과 무관하게 우선");
  });
});

describe("준비 조회와 공고 재조회 순서", () => {
  async function prepare(late = false) { await render(); const d = late ? lateIgnoringAbort() : deferred(); serve(d.promise); await press(button(TRIGGER)); return d; }
  test("준비 중 재조회 시작 → 늦은 준비 응답은 창을 열지 않음, 소유권 해제", async () => { const d = await prepare(true); await refreshStart(); assert.ok(!farmEmployerModalOwners.has(document)); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); await refreshEnd(); assert.ok(!dialog()); await open(); assert.ok(editor()); });
  test("재조회가 먼저 끝나고 준비가 늦게 끝남 → 창 없음, 다시 누르면 열림", async () => { const d = await prepare(true); await refreshStart(); await refreshEnd(); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); assert.ok(!button(TRIGGER).disabled); await open(); assert.ok(editor()); });
  test("재조회 완료 값이 같은 시각이어도 늦은 준비는 무시", async () => { const d = await prepare(true); await refreshEnd(posting(), AS_OF); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); });
  test("준비 무효화 뒤 새 준비를 시작 → 옛 응답이 새 소유권을 지우거나 창을 열지 않음", async () => { const d1 = await prepare(true); await refreshEnd(); const d2 = deferred(); serve(d2.promise); await press(button(TRIGGER)); assert.ok(farmEmployerModalOwners.has(document)); d1.resolve(json(200, mine(saved(TO2)))); await settle(); assert.ok(farmEmployerModalOwners.has(document), "새 소유권 유지"); assert.ok(!dialog()); d2.resolve(json(200, mine())); await settle(); assert.equal(select().value, FROM); });
  test("준비 무효화 뒤 다른 작업의 창이 열림 → 옛 응답이 소유권·창을 건드리지 않음", async () => { const d1 = await prepare(true); await refreshEnd(); const token = {}; farmEmployerModalOwners.set(document, token); d1.resolve(json(200, mine())); await settle(); assert.ok(farmEmployerModalOwners.get(document) === token); assert.ok(!dialog()); farmEmployerModalOwners.delete(document); });
  test("다른 작업이 소유권을 가진 동안 준비 조회도 시작하지 않음", async () => { await render(); farmEmployerModalOwners.set(document, {}); await press(button(TRIGGER)); assert.equal(fx.calls.length, 0); farmEmployerModalOwners.delete(document); });
  test("작업군 준비 중 모집 마감 창을 열 수 없음", async () => { const d = await prepare(); const n = fx.calls.length; const b = byText(container.querySelector("#close"), "button", "모집 마감"); if (!b.disabled) await press(b); assert.equal(fx.calls.length, n); d.resolve(json(200, mine())); await settle(); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); });
  test("모집 마감 창이 열려 있으면 작업군 준비 없음", async () => { await render(); fx.on("GET", closing.PREVIEW_URL(), json(200, closing.previewBody())); await press(byText(container.querySelector("#close"), "button", "모집 마감")); assert.ok(dialog(), "마감 창"); const n = fx.calls.length; await press(button(TRIGGER)); assert.equal(fx.calls.length, n); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); });
});

describe("창 접근성과 세션", () => {
  test("배경 inert, Tab·Shift+Tab 순환, 바깥 포커스 차단, Escape 닫기·포커스 복귀", async () => {
    await render(); await open(); await choose(TO); assert.ok(document.getElementById("outside").hasAttribute("inert")); assert.ok(dialog().getAttribute("aria-modal") === "true");
    const list = [...dialog().querySelectorAll("button:not(:disabled),select:not(:disabled)")]; await act(async () => list.at(-1).focus()); await key("Tab"); assert.ok(document.activeElement === list[0]); await key("Tab", true); assert.ok(document.activeElement === list.at(-1));
    await act(async () => document.getElementById("outside").focus()); assert.ok(dialog().contains(document.activeElement));
    await key("Escape"); assert.ok(!dialog()); assert.ok(!document.querySelector("[inert]")); assert.ok(document.activeElement === button(TRIGGER)); assert.equal(putCalls(fx).length, 0);
  });
  test("배경 클릭으로 닫기, 창 내부 클릭은 유지", async () => { await render(); await open(); await press(dialog().querySelector("h3")); assert.ok(dialog()); await press(container.querySelector(".modal-shade")); assert.ok(!dialog()); });
  test("Escape로 저장 중 닫아도 중단 없음", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await key("Escape"); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /마지막으로 확인한/); });
  for (const ev of ["blur", "focus", "pagehide"]) test(ev + " → 입력창 닫힘, 복귀 뒤 자동으로 열리지 않음, 초안 유지", async () => { await render(); await open(); await choose(TO); await windowEvent(ev); assert.ok(!dialog()); await windowEvent("focus"); assert.ok(!dialog()); assert.match(text(), /초안을 보관/); assert.equal(putCalls(fx).length, 0); });
  test("pageshow만 발생 → 세션 확인 뒤 예전 확인창이 다시 나타나지 않음", async () => { await render(); await toConfirm(); const d = deferred(); session = () => d.promise; await windowEvent("pageshow"); assert.ok(!dialog(), "확인 중 창 없음"); session = () => json(200, EMPLOYER); d.resolve(json(200, EMPLOYER)); await settle(); assert.equal(putCalls(fx).length, 0); assert.ok(!dialog(), "재인증만으로 이전 창이 다시 나타남: " + dialog()?.getAttribute("aria-label")); });
  test("준비 중 blur → 늦은 응답이 창을 열지 않음", async () => { await render(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(TRIGGER)); await windowEvent("blur"); await windowEvent("focus"); d.resolve(json(200, mine())); await settle(); assert.ok(!dialog()); await open(); assert.ok(editor()); });
  test("저장 중 focus 확인 → PUT 유지, 확인 중 숨김, 뒤에 성공 표시", async () => { await render(); await toConfirm(); const d = deferred(), g = deferred(); onPut(d.promise); await confirm(); await waitPut(1); session = () => g.promise; await windowEvent("focus"); assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(!dialog()); assert.ok(!text().includes(NAME(TO))); session = () => json(200, EMPLOYER); g.resolve(json(200, EMPLOYER)); await settle(); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /마지막으로 확인한/); });
  for (const [l, r] of [["500", () => json(500, {})], ["로그아웃", () => json(401, {})], ["근로자", () => json(200, { ...WORKER, id: ID })]]) test("세션 확인 " + l + " → 숨김, '로그인 상태 확인' 버튼으로 복구, 자동 PUT·창 없음", async () => { await render(); await open(); await choose(TO); session = r; await windowEvent("focus"); assert.ok(!text().includes(NAME(TO))); assert.ok(!dialog()); session = () => json(200, EMPLOYER); await press(button("로그인 상태 확인")); assert.ok(!dialog()); assert.match(text(), /초안을 보관/); assert.equal(putCalls(fx).length, 0); });
  for (const st of [401, 403]) test(`PUT ${st} 인증 실패 → 숨김, 복구 뒤 초안·비교 필요`, async () => { await render(); await toConfirm(); onPut(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await confirm(); assert.ok(!dialog()); assert.ok(!text().includes(NAME(TO))); await press(button("로그인 상태 확인")); assert.ok(!dialog()); assert.match(text(), /초안을 보관/); await open(); assert.equal(select().value, TO); assert.equal(putCalls(fx).length, 1); });
  test("저장 중 언마운트 → 중단", async () => { await render(); await toConfirm(); onPut(lateIgnoringAbort().promise); await confirm(); await waitPut(1); await act(async () => root.unmount()); root = null; container.remove(); assert.ok(putCalls(fx)[0].signal.aborted); });
  test("저장 중 모집 마감 버튼 잠금", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); assert.ok(byText(container.querySelector("#close"), "button", "모집 마감").disabled); d.resolve(json(200, receipt())); await settle(); assert.ok(!byText(container.querySelector("#close"), "button", "모집 마감").disabled); });
});

describe("O-1 일반 회귀: 페이지 표시 재검증은 이전 확인창을 복원하지 않음", () => {
  test("열린 저장 중 pageshow → 확인 중 창 폐기·PUT 유지 → 같은 회원과 최초 성공 확인, 창 재등장 없음", async () => {
    await render(); await toConfirm();
    const post = deferred(); onPut(post.promise); await confirm(); await waitPut(1);
    const original = panel(), request = putCalls(fx)[0], me = deferred();
    session = () => me.promise; await windowEvent("pageshow");
    assert.strictEqual(panel(), original); assert.ok(!dialog()); assert.ok(!request.signal.aborted);
    session = () => json(200, EMPLOYER); me.resolve(json(200, EMPLOYER)); await settle();
    assert.ok(!dialog()); assert.ok(!request.signal.aborted);
    post.resolve(json(200, receipt())); await settle();
    assert.match(text(), /마지막으로 확인한/); assert.ok(!dialog()); assert.strictEqual(panel(), original);
    assert.ok(!request.signal.aborted); assert.equal(putCalls(fx).length, 1);
  });
});

// 2026-12-03 D-1~D-4·O-1 재검증에서 추가한 경계 검사
describe("재검증 보강", () => {
  test("저장 중 창을 연 채 재조회 → 409: 창·선택 유지, 비교 전 저장 차단", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await refreshStart(); await refreshEnd(); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.ok(editor()); assert.equal(select().value, TO); assert.ok(submit().disabled); serve(mine(saved(TO2))); await press(byText(editor(), "button", "최신 공고와 비교")); assert.ok(!submit().disabled); assert.equal(putCalls(fx).length, 1); });
  for (const [l, r] of [["성공", () => json(200, receipt())], ["409", () => json(409, { code: "SCHEDULE_VERSION_CONFLICT" })], ["503", () => json(503, {})]]) test("저장 중 닫고 재조회까지 끝난 뒤 늦은 " + l + " → 창 재등장 없음", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); await refreshStart(); await refreshEnd(); d.resolve(r()); await settle(); assert.ok(!dialog()); assert.equal(putCalls(fx).length, 1); });
  test("저장 중 pageshow로 폐기된 뒤 409 → 창 재등장 없음, 초안·비교 필요", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await windowEvent("pageshow"); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.ok(!dialog()); assert.match(text(), /초안을 보관/); assert.ok(button("최신 작업군 확인")); });
  test("재시도 404 → 비교 500 → 성공: 성공 전까지 초안·비교 버튼 유지, PUT 없음", async () => { await render(); await toConfirm(); onPut(new TypeError("x")); await confirm(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(404, { code: "JOB_POSTING_NOT_FOUND" })); await press(button("같은 내용으로 작업군 결과 확인")); assert.match(text(), /초안을 보관/); serve(json(500, {})); await press(button("최신 작업군 확인")); assert.match(text(), /초안을 보관/); assert.ok(button("최신 작업군 확인")); serve(mine()); await press(button("최신 작업군 확인")); assert.ok(!button("최신 작업군 확인")); await open(); assert.equal(select().value, TO); assert.ok(!submit().disabled); assert.equal(putCalls(fx).length, 2); });
  test("현재 반영 뒤 다시 열면 옛 초안이 아니라 현재 값", async () => { await render(); await toConfirm(); onPut(new TypeError("x")); await confirm(); await press(byText(dialog(), "button", "돌아가기")); serve(mine(saved())); await press(button("최신 작업군 확인")); await open(mine(saved())); assert.equal(select().value, TO); assert.ok(submit().disabled); });
  async function prepare() { await render(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(TRIGGER)); assert.ok(farmEmployerModalOwners.has(document)); return d; }
  const usable = async () => { assert.ok(!dialog()); assert.ok(!farmEmployerModalOwners.has(document), "창 소유권이 남아 다른 창까지 잠김"); await open(); assert.ok(editor()); };
  test("준비 중 pageshow → 늦은 응답 무시, 다시 열 수 있음", async () => { const d = await prepare(); await windowEvent("pageshow"); d.resolve(json(200, mine())); await settle(); await usable(); });
  // D-5 일반 회귀: 화면에 뜨기 전 예약도 세션 준비가 끊기면 정리한다.
  test("준비 중 탭 표시 이벤트(visible)만 발생 → 늦은 응답 무시, 소유권 해제, 다시 열 수 있음", async () => {
    const d = await prepare(), same = panel();
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    assert.ok(!farmEmployerModalOwners.has(document), "늦은 준비 응답 전에도 자기 예약은 해제");
    assert.ok(!dialog()); assert.strictEqual(panel(), same);
    d.resolve(json(200, mine())); await settle();
    assert.equal(putCalls(fx).length, 0); await usable();
  });
  for (const st of [401, 403]) test("준비 조회 " + st + " → 창 없음, 로그인 확인 뒤 다시 열 수 있음", async () => { const d = await prepare(); d.resolve(json(st, {})); await settle(); await press(button("로그인 상태 확인")); await usable(); });
});

describe("D-5 회귀: 소유권 정리 범위와 진행 중 요청", () => {
  test("세션 확인 중 다른 소유자가 예약하면 늦은 준비 응답·정리는 그 예약을 지우지 않음", async () => {
    await render(); const prep = lateIgnoringAbort(); serve(prep.promise); await press(button(TRIGGER));
    const me = deferred(); session = () => me.promise;
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    assert.ok(!farmEmployerModalOwners.has(document));
    const other = {}; farmEmployerModalOwners.set(document, other);
    try {
      session = () => json(200, EMPLOYER); me.resolve(json(200, EMPLOYER)); await settle();
      prep.resolve(json(200, mine())); await settle();
      assert.strictEqual(farmEmployerModalOwners.get(document), other);
      assert.ok(!dialog()); assert.equal(putCalls(fx).length, 0);
    } finally { if (farmEmployerModalOwners.get(document) === other) farmEmployerModalOwners.delete(document); }
    await open(); assert.ok(editor());
  });
  test("PUT 대기 중 visible 확인 → 창·예약 폐기, 같은 패널·최초 신호 유지 후 성공 표시", async () => {
    await render(); await toConfirm(); const post = deferred(); onPut(post.promise); await confirm(); await waitPut(1);
    const request = putCalls(fx)[0], same = panel(), me = deferred(); session = () => me.promise;
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    assert.ok(!dialog()); assert.ok(!farmEmployerModalOwners.has(document));
    assert.ok(!request.signal.aborted); assert.strictEqual(panel(), same);
    session = () => json(200, EMPLOYER); me.resolve(json(200, EMPLOYER)); await settle();
    post.resolve(json(200, receipt())); await settle();
    assert.match(text(), /마지막으로 확인한/); assert.ok(!dialog());
    assert.ok(!request.signal.aborted); assert.equal(putCalls(fx).length, 1);
    assert.strictEqual(panel(), same);
  });
});

// 2026-12-03 D-5 재검증에서 추가
describe("D-5 재검증 보강", () => {
  test("visible 뒤 옛 준비 응답이 끝내 오지 않음 → 시간 초과 뒤 다시 열 수 있고 PUT 없음", async () => { await render(); serve(deferred().promise); await press(button(TRIGGER)); await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); assert.ok(!farmEmployerModalOwners.has(document)); for (const ms of [UPDATE_TIMEOUT, 15000]) { try { await act(async () => clock.fire(ms)); } catch { /* 해당 타이머 없음 */ } await settle(); } assert.ok(!dialog()); assert.ok(!button(TRIGGER).disabled, "시간 초과 뒤에도 버튼이 잠김: " + text()); await open(); assert.ok(editor()); assert.equal(putCalls(fx).length, 0); });
});
