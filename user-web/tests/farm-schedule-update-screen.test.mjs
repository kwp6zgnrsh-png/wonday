// FarmScheduleUpdatePanel.tsx(날짜·시간 수정 버튼·입력창·확인창·결과) 화면 단위 테스트(검증자 작성, 2026-12-03).
// React/jsdom + 모의 fetch. 공고 상세처럼 날짜마다 수정·모집 마감 패널을 함께 그리고 busy를 합친다. 실제 브라우저 포커스·입력칸 동작, 실제 서버는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import * as close from "./farm-recruitment-close-support.mjs";
import { CSRF_URL, DATE, DATE2, ME_URL, MINE_URL, POSTING, PUT_URL, SCHEDULE, SCHEDULE2, UPDATE_TIMEOUT, body, bodyOf, flow, mine, putCalls, receipt, row, row2, savedRow, snapshot } from "./farm-schedule-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: Panel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmScheduleUpdatePanel.tsx");
const { useFarmScheduleUpdate } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmScheduleUpdate.ts");
const { default: ClosePanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmRecruitmentClosePanel.tsx");
const { useFarmRecruitmentClose } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmRecruitmentClose.ts");
// datetime-local 입력칸은 HTML 규격대로 사용자가 넣은 :00 초를 줄인다(같은 시각). 사용자가 입력한 값의 기대 본문이다.
const TYPED = body({ plannedEndAt: DATE2 + "T06:00", breakStartAt: DATE2 + "T01:00", breakEndAt: DATE2 + "T02:00" });
const ID = EMPLOYER.id, LABEL = "날짜·근무시간·휴게 수정", TRIGGER = "날짜·시간 수정";
let fx, clock, logs, root, container, session, visibility, changed, checks, rows, asOf, shown, refreshRows;
function Harness({ memberId, list }) {
  const update = useFarmScheduleUpdate(memberId), closing = useFarmRecruitmentClose(memberId);
  if (memberId === null) return null;
  const busy = !!(update.busy || closing.busy);
  return h("main", null, h("button", { id: "outside" }, "바깥"), list.map(r => h("div", { key: r.workScheduleId, "data-s": r.workScheduleId },
    h(Panel, { memberId, postingId: POSTING, scheduleId: r.workScheduleId, snapshot: snapshot(r, { asOf }), actions: { ...update, busy }, onChanged: () => { changed++; refreshRows?.(); }, onCheckSession: () => checks++ }),
    h(ClosePanel, { memberId, postingId: POSTING, scheduleId: r.workScheduleId, title: "[가상] 사과 수확", status: r.status, actions: { ...closing, busy }, onChanged: () => {}, onCheckSession: () => checks++ }))));
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = ID) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, list: rows })); }); await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const panel = (s = SCHEDULE) => container.querySelector(`[data-s="${s}"] .farm-schedule-update`);
const text = (s = SCHEDULE) => panel(s)?.textContent ?? "";
const button = (label, s = SCHEDULE) => panel(s) && byText(panel(s), "button", label);
const editor = () => container.querySelector(`[role=dialog][aria-label="${LABEL}"]`);
const confirming = () => container.querySelector('[role=dialog][aria-label="일정 변경 내용 확인"]');
const dialog = () => container.querySelector("[role=dialog]");
const input = label => [...editor().querySelectorAll("label")].find(l => l.textContent.includes(label))?.querySelector("input");
async function fill(label, value) { await act(async () => setInput(input(label), value)); await settle(3); }
const submitBtn = () => byText(editor(), "button", "변경 내용 확인");
const directSubmit = async () => { await act(async () => { editor().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle(); };
const serve = v => fx.on("GET", MINE_URL, v?.jobPostings ? json(200, v) : v);
async function open(v = mine(), s = SCHEDULE) { serve(v); await press(button(TRIGGER, s)); }
async function fillChange() { await fill("시작 시각", "22:00:00"); await fill("종료 일시", DATE2 + "T06:00:00"); await fill("휴게 시작 일시", DATE2 + "T01:00:00"); await fill("휴게 종료 일시", DATE2 + "T02:00:00"); }
async function toConfirm() { await open(); assert.ok(editor(), text()); await fillChange(); await press(submitBtn()); assert.ok(confirming(), editor()?.textContent); }
async function confirm() { await press(byText(confirming(), "button", "일정 수정 확정")); }
async function key(k, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: k, shiftKey, bubbles: true, cancelable: true })); }); await settle(3); }
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
const onPut = r => fx.on("PUT", PUT_URL(), r);
beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]); logs = captureConsole(); session = () => json(200, EMPLOYER); visibility = "visible";
  changed = 0; checks = 0; rows = [row(), row2()]; asOf = "2026-12-10T00:00:00.123456789Z"; refreshRows = null; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session()).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, []); assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), []);
  assert.equal(localStorage.length + sessionStorage.length, 0); assert.equal(location.href, "http://localhost:5173/"); assert.equal(document.querySelector("[inert]"), null, "inert 잔존 없음");
});

describe("진입과 입력", () => {
  test("버튼 → /me·내 공고·/me 뒤 입력창, 최신 값·버전·시간대, CSRF·PUT 없음", async () => { await render(); await open(mine(row({ termsVersion: 5 }))); assert.deepEqual(flow(fx), ["me", "mine", "me"]); assert.match(editor().textContent, /Asia\/Seoul · 기준 조건 버전 5/); assert.equal(input("근무일").value, DATE); assert.equal(submitBtn().disabled, true, "변경 없음"); assert.match(editor().textContent, /변경된 내용이 없어요/); assert.equal(changed, 1, "목록과 버전이 다르면 재조회"); });
  for (const [l, r] of [["REMOVED", { status: "REMOVED", recruiting: false }], ["확정 근무", { confirmedCount: 1 }], ["이미 시작", { plannedStartAt: "2026-12-01T08:00:00" }], ["시작 누락", { plannedStartAt: null, recruiting: false }]]) test(l + " → 버튼 비활성과 이유", async () => { rows = [row(r)]; await render(); if(l==="이미 시작"){assert.equal(button(TRIGGER).disabled,false);const alerts=[];const previous=window.alert;window.alert=value=>alerts.push(value);try{await press(button(TRIGGER));}finally{window.alert=previous;}assert.match(alerts[0],/이미 시작/);assert.equal(panel().querySelector(".farm-edit-blocked-reason"),null);assert.equal(fx.calls.length,0);return;}assert.ok(button(TRIGGER).disabled); const reason=panel().querySelector(".farm-edit-blocked-reason"); assert.ok(reason?.textContent, "버튼 조작 없이 이유 표시"); assert.equal(reason.hidden, false); assert.equal(reason.textContent, button(TRIGGER).title); });
  test("단말 시각이 달라도 서버 asOf로만 판정", async () => { const real = Date.now; try { Date.now = () => Date.parse("2030-01-01T00:00:00Z"); await render(); assert.ok(!button(TRIGGER).disabled); } finally { Date.now = real; } asOf = "2026-12-19T23:00:00Z"; rows = [row()]; await render(); assert.equal(button(TRIGGER).disabled,false); });
  test("최신 조회에서 시작·확정이 생겼으면 입력창을 열지 않고 재조회", async () => { await render(); await open(mine(row(), { asOf: "2026-12-19T23:00:00Z" })); assert.equal(dialog(), null); assert.match(text(), /이미 시작한 일정/); assert.equal(changed, 1); });
  test("조회 실패 → 입력창 없음, 오류 표시, 재시도 가능", async () => { await render(); await open(json(500, {})); assert.equal(dialog(), null); assert.match(text(), /HTTP 500/); await open(); assert.ok(editor()); });
  test("근무일 변경: 시작 날짜만 같이 바뀌고 종료·휴게는 그대로, 직접 고치기 전 저장 불가", async () => { await render(); await open(); await fill("근무일", "2026-12-22"); assert.equal(input("시작 시각").value, "08:00:00"); assert.match(input("종료 일시").value, /^2026-12-20T17:00/); assert.match(input("휴게 시작 일시").value, /^2026-12-20T12:00/); assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); });
  test("휴게 해제는 null/null로, 다시 켜면 빈칸이라 입력 전 저장 불가", async () => { await render(); await open(); await press(input("무급 휴게 있음")); assert.ok(!submitBtn().disabled); await press(input("무급 휴게 있음")); assert.equal(input("휴게 시작 일시").value, ""); assert.ok(submitBtn().disabled); await press(input("무급 휴게 있음")); await press(submitBtn()); onPut(json(200, receipt({ ...row(), workScheduleId: SCHEDULE, breakStartAt: null, breakEndAt: null, termsVersion: 4 }))); await confirm(); assert.deepEqual(bodyOf(putCalls(fx)[0]), { expectedTermsVersion: 3, workDate: DATE, plannedStartAt: row().plannedStartAt, plannedEndAt: row().plannedEndAt, breakStartAt: null, breakEndAt: null }); });
  test("변경 후 시작이 서버 조회 기준 이하면 저장 불가", async () => { await render(); await open(); await fill("근무일", "2026-12-10"); await fill("시작 시각", "09:00:00"); await fill("종료 일시", "2026-12-10T18:00"); await press(input("무급 휴게 있음")); assert.match(editor().textContent, /서버 조회 기준보다 미래/); assert.ok(submitBtn().disabled); await fill("시작 시각", "09:00:01"); assert.ok(!submitBtn().disabled); });
  test("고치지 않은 초와 3자리 소수초는 그대로 전송", async () => { const r = row({ plannedStartAt: DATE + "T08:00:01.123" }); rows = [r, row2()]; await render(); await open(mine(r)); await fill("종료 일시", DATE + "T18:00"); await press(submitBtn()); assert.ok(confirming()); onPut(deferred().promise); await confirm(); assert.equal(bodyOf(putCalls(fx)[0]).plannedStartAt, DATE + "T08:00:01.123"); });
  // D-1 일반 회귀: HTML 기본 입력이 보존하지 못하는 4~6자리도 값·유효성·전송 정밀도를 유지한다.
  for (const fraction of ["1234", "12345", "123456"]) {
    test(fraction.length + "자리 소수초 일정: 원래 시작 시각을 표시하고 필수 입력 검사를 통과", async () => {
      const r = row({ plannedStartAt: DATE + "T08:00:01." + fraction }); rows = [r, row2()];
      await render(); await open(mine(r));
      assert.equal(input("시작 시각").value, "08:00:01." + fraction);
      assert.equal(input("시작 시각").validity.valid, true);
    });
    test(fraction.length + "자리 소수초 일정: 휴게만 수정해도 확인·전송 시 시작 시각 보존", async () => {
      const r = row({ plannedStartAt: DATE + "T08:00:01." + fraction }); rows = [r, row2()];
      await render(); await open(mine(r)); await press(input("무급 휴게 있음"));
      assert.ok(!submitBtn().disabled); await press(submitBtn()); assert.ok(confirming());
      onPut(deferred().promise); await confirm();
      assert.equal(bodyOf(putCalls(fx)[0]).plannedStartAt, r.plannedStartAt);
    });
  }
  test("종료·휴게 일시의 6자리 소수초도 표시·수정·전송에서 보존", async () => {
    const r = row({ plannedStartAt: DATE + "T08:00:01.123456", plannedEndAt: DATE + "T17:00:02.234567",
      breakStartAt: DATE + "T12:00:03.345678", breakEndAt: DATE + "T13:00:04.456789" });
    rows = [r, row2()]; await render(); await open(mine(r));
    for (const [label, value] of [["종료 일시", r.plannedEndAt], ["휴게 시작 일시", r.breakStartAt], ["휴게 종료 일시", r.breakEndAt]]) {
      assert.equal(input(label).value, value); assert.equal(input(label).validity.valid, true);
    }
    await fill("종료 일시", DATE + "T18:00:02.234567");
    await press(submitBtn()); assert.ok(confirming()); onPut(deferred().promise); await confirm();
    const sent = bodyOf(putCalls(fx)[0]);
    assert.equal(sent.plannedEndAt, DATE + "T18:00:02.234567");
    for (const key of ["plannedStartAt", "breakStartAt", "breakEndAt"]) assert.equal(sent[key], r[key]);
  });
});

describe("확인과 저장", () => {
  test("확인창에 변경 전·후, 지원자 재확인·상태 유지 안내, 최종 버튼 전 PUT 없음", async () => { await render(); await toConfirm(); const t = confirming().textContent; assert.ok(t.includes("시작 일시: 2026-12-20 08:00:00") && t.includes("시작 일시: 2026-12-20 22:00:00")); assert.ok(t.includes("휴게 종료: 2026-12-20 13:00:00") && t.includes("휴게 종료: 2026-12-21 02:00")); assert.match(t, /최신 조건을 다시 확인/); assert.match(t, /일급·정원·모집 상태는 유지/); assert.equal(putCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL)); });
  test("입력 내용 수정으로 돌아가도 값 유지", async () => { await render(); await toConfirm(); await press(byText(confirming(), "button", "입력 내용 수정")); assert.equal(input("시작 시각").value, "22:00:00"); });
  test("확정 → PUT 1회, 성공 결과, 입력창 닫힘, 재조회, 같은 카드·버튼 포커스", async () => { await render(); const same = panel(); onPut(json(200, receipt())); await toConfirm(); await confirm(); assert.equal(putCalls(fx).length, 1); assert.deepEqual(bodyOf(putCalls(fx)[0]), TYPED); assert.equal(dialog(), null); assert.match(text(), /마지막으로 저장한 결과 · 버전 4/); assert.equal(changed, 1); rows = [row2(), savedRow()]; await render(); assert.ok(panel() === same); assert.ok(document.activeElement === button(TRIGGER)); });
  test("연속 클릭에도 PUT 1회", async () => { await render(); await toConfirm(); onPut(deferred().promise); const b = byText(confirming(), "button", "일정 수정 확정"); await act(async () => { click(b); click(b); }); await waitPut(1); await settle(); assert.equal(putCalls(fx).length, 1); });
  test("저장 중 입력창을 닫아도 요청 유지, 늦은 실패가 다시 열지 않음", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); assert.equal(dialog(), null); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await settle(); assert.equal(dialog(), null); assert.match(text(), /조건 버전이 변경/); assert.match(text(), /초안을 보관/); });
  test("저장 중 입력창을 닫고 옮긴 포커스를 늦은 성공·재조회가 빼앗지 않음", async () => { await render(); await toConfirm(); const d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); const out = document.getElementById("outside"); await act(async () => out.focus()); d.resolve(json(200, receipt())); await settle(); rows = [row2(), savedRow()]; await render(); assert.ok(document.activeElement === out); assert.equal(dialog(), null); });
  test("PUT 중 재조회·날짜 순서 변경에도 같은 패널·신호, 성공 표시", async () => { await render(); await toConfirm(); const same = panel(), d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); rows = [row2(), row({ applicantCount: 2, termsVersion: 3 })]; await render(); assert.ok(panel() === same); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.match(text(), /버전 4/); });
  test("저장 중에는 다른 날짜 수정·마감 시작 불가", async () => { await render(); await toConfirm(); onPut(deferred().promise); await confirm(); await waitPut(1); assert.ok(button(TRIGGER, SCHEDULE2).disabled); });
});

describe("충돌·미확정 화면", () => {
  for (const st of [409, 403]) for (const bad of ["500", "통신 실패"]) test(`PUT ${st} → 비교 ${bad} → 성공 전 버튼·직접 submit 차단, 초안 유지`, async () => {
    await render(); await toConfirm(); onPut(json(st, st === 409 ? { code: "SCHEDULE_VERSION_CONFLICT" } : {})); await confirm();
    assert.ok(editor(), "입력 단계로 복귀"); assert.equal(input("시작 시각").value, "22:00:00"); assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null);
    assert.match(editor().textContent, /최신 비교 필요/); serve(bad === "500" ? json(500, {}) : new TypeError("x")); await press(byText(editor(), "button", "최신 일정과 비교"));
    assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); assert.equal(input("시작 시각").value, "22:00:00"); assert.ok(byText(editor(), "button", "최신 일정과 비교"), "비교 경로 유지");
    await fill("종료 일시", DATE2 + "T07:00"); assert.ok(submitBtn().disabled, "입력을 바꿔도 풀리지 않음"); await fill("종료 일시", DATE2 + "T06:00:00");
    serve(mine(row({ termsVersion: 7, plannedStartAt: DATE + "T09:00:00" }))); await press(byText(editor(), "button", "최신 일정과 비교"));
    assert.match(editor().textContent, /기준 조건 버전 7/); assert.match(editor().textContent, /시작 일시: 2026-12-20 09:00:00/); assert.equal(input("시작 시각").value, "22:00:00"); assert.equal(putCalls(fx).length, 1, "자동 PUT 없음");
    await press(submitBtn()); onPut(json(200, receipt({ termsVersion: 8 }))); await confirm(); assert.equal(bodyOf(putCalls(fx)[1]).expectedTermsVersion, 7); assert.match(text(), /버전 8/);
  });
  test("입력창을 닫아도 초안 보관, 다시 열면 최신 버전 기준으로 초안 복구", async () => { await render(); await open(); await fill("종료 일시", DATE + "T18:30"); await press(byText(editor(), "button", "돌아가기")); assert.match(text(), /초안을 보관/); await open(mine(row({ termsVersion: 4 }))); assert.match(input("종료 일시").value, /18:30/); assert.match(editor().textContent, /버전 4/); });
  test("미확정: 안내·같은 내용 확인만, 수정 버튼 비활성, 확인은 최초 본문", async () => { await render(); await toConfirm(); onPut(json(503, {})); await confirm(); assert.match(text(), /미확정/); assert.ok(button(TRIGGER).disabled); assert.ok(submitBtn().disabled); await press(byText(editor(), "button", "돌아가기")); assert.equal(dialog(), null); onPut(json(200, receipt())); await press(button("같은 내용으로 수정 결과 확인")); assert.deepEqual(bodyOf(putCalls(fx)[1]), TYPED); assert.match(text(), /버전 4/); });
  test("미확정 재확인 409 → 초안 복구 뒤 최신과 비교, 사용자가 다시 확정해야 PUT", async () => { await render(); await toConfirm(); onPut(json(503, {})); await confirm(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button("같은 내용으로 수정 결과 확인")); assert.ok(!text().includes("미확정")); await open(mine(row({ termsVersion: 5 }))); assert.equal(input("시작 시각").value, "22:00:00"); assert.equal(putCalls(fx).length, 2); await press(submitBtn()); onPut(json(200, receipt({ termsVersion: 6 }))); await confirm(); assert.equal(bodyOf(putCalls(fx)[2]).expectedTermsVersion, 5); });
  test("미확정 → 최신 확인에서 이미 반영 → '현재 반영' 안내, 저장 성공으로 표시하지 않음", async () => { await render(); await toConfirm(); onPut(json(503, {})); await confirm(); await press(byText(dialog(), "button", "돌아가기")); serve(mine(savedRow())); await press(button("최신 일정 확인")); assert.match(text(), /현재 일정에 입력 내용이 반영/); assert.ok(!text().includes("마지막으로 저장한 결과")); });
  test("이전 성공 뒤 새 요청 실패 → 이전 성공 결과 유지", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); rows = [savedRow(), row2()]; await render(); await open(mine(savedRow())); await fill("종료 일시", DATE2 + "T07:00"); await press(submitBtn()); onPut(json(503, {})); await confirm(); assert.match(text(), /마지막으로 저장한 결과 · 버전 4/); assert.match(text(), /미확정/); });
});

describe("세션과 창 이탈", () => {
  for (const name of ["blur", "pagehide"]) test(name + " → 입력창 닫힘·초안 숨김, 복귀 뒤 초안 보관", async () => { await render(); await open(); await fill("종료 일시", DATE + "T18:30"); await windowEvent(name); assert.equal(dialog(), null); assert.ok(!text().includes("초안")); await windowEvent("focus"); assert.match(text(), /초안을 보관/); await open(); assert.match(input("종료 일시").value, /18:30/); });
  test("PUT 중 blur 없는 focus → 신호 유지, 입력창 닫힘, 확인 뒤 성공 표시·다시 열지 않음", async () => { await render(); await toConfirm(); const same = panel(), d = deferred(); onPut(d.promise); await confirm(); await waitPut(1); const g = deferred(); session = () => g.promise.then(() => json(200, EMPLOYER)); await windowEvent("focus"); assert.ok(!putCalls(fx)[0].signal.aborted); assert.match(text(), /로그인 상태를 확인한 뒤/); session = () => json(200, EMPLOYER); g.resolve(); d.resolve(json(200, receipt())); await settle(30); assert.ok(panel() === same); assert.equal(dialog(), null); assert.match(text(), /버전 4/); });
  test("focus 일시 실패 → 로그인 확인 버튼, 결과 숨김, 복구 뒤 표시", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); session = () => json(500, {}); await windowEvent("focus"); assert.ok(!text().includes("버전 4")); await press(button("로그인 상태 확인")); assert.equal(checks, 1); session = () => json(200, EMPLOYER); await windowEvent("focus"); assert.match(text(), /버전 4/); });
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 2003 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test(l + " → 초안·성공 미노출, PUT 중단·추가 없음", async () => { await render(); await toConfirm(); onPut(deferred().promise); await confirm(); await waitPut(1); session = () => who ? json(200, who) : json(401, {}); await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); assert.ok(!/22:00|초안|미확정|버전/.test(text())); session = () => json(200, EMPLOYER); await windowEvent("focus"); assert.match(text(), /미확정/); assert.equal(putCalls(fx).length, 1); });
  test("패널 제거(실제 이탈) → 중단, 늦은 성공 무시", async () => { await render(); await toConfirm(); const d = lateIgnoringAbort(); onPut(d.promise); await confirm(); await waitPut(1); rows = [row2()]; await render(); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); rows = [row(), row2()]; await render(); assert.match(text(), /미확정/); assert.ok(!text().includes("마지막으로 저장한 결과")); assert.equal(changed, 0); });
  test("조회 대기 중 이탈 → 늦은 조회가 입력창을 열지 않음, 다른 날짜는 열 수 있음", async () => { await render(); const d = lateIgnoringAbort(); serve(d.promise); await press(button(TRIGGER)); await windowEvent("blur"); await windowEvent("focus"); d.resolve(json(200, mine())); await settle(); assert.equal(dialog(), null); await open(mine(), SCHEDULE2); assert.ok(editor()); });
});

describe("모달과 포커스", () => {
  test("열면 첫 입력에 포커스·배경 inert, Tab·Shift+Tab 순환, Escape로 닫고 버튼 복원", async () => { await render(); await open(); const list = [...editor().querySelectorAll("button:not(:disabled),input:not(:disabled)")]; assert.ok(document.activeElement === list[0]); assert.ok(panel(SCHEDULE2).closest("[inert]")); assert.ok(document.getElementById("outside").closest("[inert]")); await key("Tab", true); assert.ok(document.activeElement === list.at(-1)); await key("Tab"); assert.ok(document.activeElement === list[0]); await act(async () => document.getElementById("outside").focus()); assert.ok(editor().contains(document.activeElement), "바깥 포커스 차단"); await key("Escape"); assert.equal(dialog(), null); assert.ok(document.activeElement === button(TRIGGER)); });
  test("확인 단계에서도 inert·Tab·Escape 유지", async () => { await render(); await toConfirm(); assert.ok(confirming().contains(document.activeElement)); assert.ok(panel(SCHEDULE2).closest("[inert]")); await key("Tab", true); assert.ok(confirming().contains(document.activeElement)); await key("Escape"); assert.equal(dialog(), null); });
  test("입력·확인 단계 모두 다른 날짜 수정과 모집 마감을 함께 열 수 없음", async () => { await render(); await open(); for (const step of [0, 1]) { if (step) { await fillChange(); await press(submitBtn()); assert.ok(confirming()); } await press(button(TRIGGER, SCHEDULE2)); await press(byText(container.querySelector(`[data-s="${SCHEDULE2}"] .farm-recruitment-close`), "button", "모집 마감")); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); assert.equal(close.previewCalls(fx).length, 0); } });
  test("조회 준비 중에도 다른 창을 함께 준비하지 않음, 실패하면 소유권 반납", async () => { await render(); const d = deferred(); serve(d.promise); await press(button(TRIGGER)); await press(button(TRIGGER, SCHEDULE2)); assert.equal(fx.calls.filter(c => c.url === MINE_URL).length, 1); d.resolve(json(500, {})); await settle(); await open(mine(), SCHEDULE2); assert.ok(editor()); });
  test("닫은 뒤 다른 날짜를 열 수 있음", async () => { await render(); await open(); await key("Escape"); await open(mine(), SCHEDULE2); assert.ok(editor()); });
  test("배경 클릭으로 닫고 초안 없음이면 안내도 없음", async () => { await render(); await open(); await press(container.querySelector(".modal-shade")); assert.equal(dialog(), null); assert.ok(!text().includes("초안")); });
});

describe("D-1 재검증 보강(검증자): 텍스트 입력 칸의 경계", () => {
  const P = DATE + "T08:00:01.123456", precise = () => row({ plannedStartAt: P });
  async function openPrecise(r = precise()) { rows = [r, row2()]; await render(); await open(mine(r)); }
  test("일반·3자리 시각은 기존 선택기, 6자리인 칸만 텍스트", async () => { await openPrecise(row({ plannedStartAt: P, plannedEndAt: DATE + "T17:00:00.123" })); assert.equal(input("시작 시각").type, "text"); assert.equal(input("종료 일시").type, "datetime-local"); assert.equal(input("휴게 시작 일시").type, "datetime-local"); assert.equal(input("근무일").type, "date"); });
  for (const bad of ["", "8:00", "08:00:01.1234567", "24:00:00", "08:60", "08:00:01.123456Z", "08:00:01+09:00", " 08:00", "abc"]) test("시작 시각 텍스트 " + JSON.stringify(bad) + " → 버튼·직접 submit 차단, PUT 없음", async () => { await openPrecise(); await fill("시작 시각", bad); assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); assert.equal(putCalls(fx).length, 0); });
  for (const bad of ["2026-02-30T17:00:00.123456", "2026-12-20 17:00", "2026-12-20T07:00:00.123456", "2026-12-20T17:00:00.123456+09:00"]) test("종료 일시 텍스트 " + bad + " → 차단", async () => { await openPrecise(row({ plannedEndAt: DATE + "T17:00:00.654321" })); await fill("종료 일시", bad); assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); });
  test("1마이크로초만 고쳐도 변경으로 보고 그대로 전송", async () => { await openPrecise(); await fill("시작 시각", "08:00:01.123457"); assert.ok(!submitBtn().disabled); await press(submitBtn()); assert.match(confirming().textContent, /08:00:01\.123456[\s\S]*08:00:01\.123457/); onPut(deferred().promise); await confirm(); assert.equal(bodyOf(putCalls(fx)[0]).plannedStartAt, DATE + "T08:00:01.123457"); });
  test("소수초를 지웠다 다시 넣는 동안 칸 종류·같은 DOM 유지, 값 유실 없음", async () => { await openPrecise(); const el = input("시작 시각"); for (const v of ["08:00:01.12", "08:00:01.", "08:00:01", "08:00:01.654321"]) { await fill("시작 시각", v); assert.ok(input("시작 시각") === el); assert.equal(el.type, "text"); assert.equal(el.value, v); } await press(submitBtn()); onPut(deferred().promise); await confirm(); assert.equal(bodyOf(putCalls(fx)[0]).plannedStartAt, DATE + "T08:00:01.654321"); });
  test("근무일만 바꿔도 시작의 6자리 소수초 유지", async () => { await openPrecise(); await fill("근무일", "2026-12-22"); assert.equal(input("시작 시각").value, "08:00:01.123456"); await fill("종료 일시", "2026-12-22T17:00"); await press(input("무급 휴게 있음")); await press(submitBtn()); onPut(deferred().promise); await confirm(); assert.equal(bodyOf(putCalls(fx)[0]).plannedStartAt, "2026-12-22T08:00:01.123456"); });
  test("고치지 않으면 변경 없음으로 저장 불가", async () => { await openPrecise(); assert.match(editor().textContent, /변경된 내용이 없어요/); assert.ok(submitBtn().disabled); });
  test("확인 단계에서 돌아와도 6자리 값 유지", async () => { await openPrecise(); await press(input("무급 휴게 있음")); await press(submitBtn()); await press(byText(confirming(), "button", "입력 내용 수정")); assert.equal(input("시작 시각").value, "08:00:01.123456"); });
  test("충돌 뒤 최신 기준이 일반 시각이어도 초안의 6자리 값 표시·전송", async () => { await openPrecise(); await press(input("무급 휴게 있음")); await press(submitBtn()); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); serve(mine(row({ termsVersion: 5 }))); await press(byText(editor(), "button", "최신 일정과 비교")); assert.equal(input("시작 시각").value, "08:00:01.123456"); await press(submitBtn()); assert.ok(confirming()); onPut(deferred().promise); await confirm(); assert.deepEqual([bodyOf(putCalls(fx)[1]).plannedStartAt, bodyOf(putCalls(fx)[1]).expectedTermsVersion], [P, 5]); });
  // 초안만 정밀하고 기준은 일반 시각일 때, 소수초만 골라 지우는 중간 값에서 칸이 비어 보이면 안 된다.
  // D-4 일반 회귀: 비교 기준의 정밀도가 낮아져도 편집기에서 선택한 텍스트 타입은 유지한다.
  test("충돌 뒤 초안만 정밀할 때 소수초를 지우는 중간 값도 칸에 그대로 보임", async () => {
    await openPrecise(); await press(input("무급 휴게 있음")); await press(submitBtn());
    onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm();
    serve(mine(row({ termsVersion: 5 }))); await press(byText(editor(), "button", "최신 일정과 비교"));
    const el = input("시작 시각");
    for (const value of ["08:00:01.", "08:00:01.12", "08:00:01", "08:00:01.654321"]) {
      await fill("시작 시각", value); assert.strictEqual(input("시작 시각"), el); assert.equal(el.type, "text"); assert.equal(el.value, value);
      if (value.endsWith(".")) { assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); }
    }
    assert.equal(putCalls(fx).length, 1, "편집 중 추가 PUT 없음");
    await press(submitBtn()); assert.ok(confirming());
    await press(byText(confirming(), "button", "입력 내용 수정"));
    assert.equal(input("시작 시각").type, "text"); assert.equal(input("시작 시각").value, "08:00:01.654321");
    await fill("시작 시각", "08:00:01"); await key("Escape");
    await open(mine(row({ termsVersion: 5 })));
    assert.equal(input("시작 시각").type, "time", "닫은 뒤 새 편집기에서는 일반 선택기로 초기화");
    assert.equal(input("시작 시각").value, "08:00:01");
  });
  for (const [field, label, prefix] of [["plannedEndAt", "종료 일시", DATE + "T18:00:02"], ["breakStartAt", "휴게 시작 일시", DATE + "T12:00:03"], ["breakEndAt", "휴게 종료 일시", DATE + "T13:00:04"]]) {
    test("D-4: " + label + " 비교 후 소수초 편집 중 타입·값 유지 및 전송 정밀도 보존", async () => {
      const preciseValues = { plannedStartAt: P, plannedEndAt: DATE + "T17:00:02.234567", breakStartAt: DATE + "T12:00:03.345678", breakEndAt: DATE + "T13:00:04.456789" };
      await openPrecise(row(preciseValues)); await fill("종료 일시", DATE + "T18:00:02.234567");
      await press(submitBtn()); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm();
      serve(mine(row({ termsVersion: 5 }))); await press(byText(editor(), "button", "최신 일정과 비교"));
      const el = input(label);
      for (const value of [prefix + ".", prefix + ".12", prefix, prefix + ".654321"]) {
        await fill(label, value); assert.strictEqual(input(label), el); assert.equal(el.type, "text"); assert.equal(el.value, value);
        if (value.endsWith(".")) { assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); }
      }
      assert.equal(putCalls(fx).length, 1); await press(submitBtn()); assert.ok(confirming());
      onPut(deferred().promise); await confirm();
      const sent = bodyOf(putCalls(fx)[1]);
      assert.equal(sent[field], prefix + ".654321"); assert.equal(sent.expectedTermsVersion, 5);
      for (const key of Object.keys(preciseValues)) if (key !== field) assert.equal(sent[key], key === "plannedEndAt" ? DATE + "T18:00:02.234567" : preciseValues[key]);
    });
  }
  test("미확정 재확인 409 + /me 500 → 화면에 '미확정' 없음, 초안으로 비교 뒤 사용자 저장만", async () => { await render(); await toConfirm(); onPut(json(503, {})); await confirm(); await press(byText(dialog(), "button", "돌아가기")); fx.on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(200, EMPLOYER)).on("GET", ME_URL, json(500, {})); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await press(button("같은 내용으로 수정 결과 확인")); assert.ok(!text().includes("미확정")); assert.match(text(), /조건 버전이 변경/); assert.match(text(), /초안을 보관/); await open(mine(row({ termsVersion: 5 }))); assert.equal(input("시작 시각").value, "22:00:00"); assert.equal(putCalls(fx).length, 2); });
});

describe("D-3·D-4 재검증 보강(검증자): 화면 문구와 입력 칸 종류", () => {
  const P = DATE + "T08:00:01.123456";
  for (const [l, who] of [["다른 고용주", { ...EMPLOYER, id: 2003 }], ["같은 ID 근로자", { ...WORKER, id: ID }], ["로그아웃", null]]) test("저장 409 직후 " + l + " → 화면에 로그인 안내만, 충돌·초안·이전 성공 없음, 같은 고용주 확인 뒤 복구·자동 PUT 없음", async () => {
    await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); rows = [savedRow(), row2()]; await render(); await open(mine(savedRow())); await fill("종료 일시", DATE2 + "T07:00"); await press(submitBtn());
    onPut(() => { session = () => who ? json(200, who) : json(401, {}); return json(409, { code: "SCHEDULE_VERSION_CONFLICT" }); }); await confirm();
    assert.equal(dialog(), null); assert.match(text(), /로그인/); assert.ok(!/조건 버전|초안|마지막으로 저장|07:00|HTTP 409/.test(text()), text());
    session = () => json(200, EMPLOYER); await windowEvent("focus"); assert.match(text(), /마지막으로 저장한 결과 · 버전 4/); assert.match(text(), /초안을 보관/); await settle(); assert.equal(putCalls(fx).length, 2);
    await open(mine(savedRow({ termsVersion: 6 }))); assert.match(input("종료 일시").value, /07:00/); assert.match(editor().textContent, /버전 6/); assert.equal(putCalls(fx).length, 2);
  });
  test("비교 결과 최신 기준이 6자리로 바뀌면 선택기가 텍스트로 바뀌고 같은 DOM·입력값 유지", async () => { await render(); await toConfirm(); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); const el = input("시작 시각"); assert.equal(el.type, "time"); serve(mine(row({ termsVersion: 5, plannedStartAt: P }))); await press(byText(editor(), "button", "최신 일정과 비교")); assert.ok(input("시작 시각") === el); assert.equal(el.type, "text"); assert.equal(el.value, "22:00:00"); await press(submitBtn()); assert.ok(confirming()); });
  test("휴게를 껐다 켜도 텍스트 칸 유지, 빈칸은 저장 차단, 다시 넣은 6자리 전송", async () => { const r = row({ breakStartAt: DATE + "T12:00:03.345678" }); rows = [r, row2()]; await render(); await open(mine(r)); await press(input("무급 휴게 있음")); await press(input("무급 휴게 있음")); assert.equal(input("휴게 시작 일시").type, "text"); assert.equal(input("휴게 시작 일시").value, ""); assert.ok(submitBtn().disabled); await fill("휴게 시작 일시", DATE + "T12:00:03.999999"); await fill("휴게 종료 일시", DATE + "T13:00"); await press(submitBtn()); onPut(deferred().promise); await confirm(); assert.equal(bodyOf(putCalls(fx)[0]).breakStartAt, DATE + "T12:00:03.999999"); });
  for (const how of ["돌아가기", "배경", "blur"]) test(how + "로 닫고 다시 열면 칸 종류를 새로 계산(6자리 초안은 텍스트, 일반 일정은 선택기)", async () => { const r = row({ plannedStartAt: P }); rows = [r, row2()]; await render(); await open(mine(r)); await fill("시작 시각", "08:00:01.654321"); const shut = async () => { if (how === "돌아가기") await press(byText(editor(), "button", "돌아가기")); else if (how === "배경") await press(container.querySelector(".modal-shade")); else { await windowEvent("blur"); await windowEvent("focus"); } assert.equal(dialog(), null); }; await shut(); await open(mine(row({ termsVersion: 5 }))); assert.equal(input("시작 시각").type, "text"); assert.equal(input("시작 시각").value, "08:00:01.654321"); await fill("시작 시각", "09:00"); await shut(); await open(mine(row({ termsVersion: 5 }))); assert.equal(input("시작 시각").type, "time"); assert.equal(input("시작 시각").value, "09:00"); });
  test("날짜별 편집기 칸 종류가 서로 섞이지 않음", async () => { const r = row({ plannedStartAt: P }); rows = [r, row2()]; await render(); await open(mine(r)); assert.equal(input("시작 시각").type, "text"); await key("Escape"); await open(mine(r), SCHEDULE2); assert.equal(input("시작 시각").type, "time"); });
  test("잘못된 중간값을 남기고 닫았다 다시 열어도 저장은 차단되고 사용자가 고쳐 넣을 수 있음", async () => { const r = row({ plannedStartAt: P }); rows = [r, row2()]; await render(); await open(mine(r)); await press(input("무급 휴게 있음")); await fill("시작 시각", "08:00:01."); await key("Escape"); await open(mine(row({ termsVersion: 5 }))); assert.ok(submitBtn().disabled); await directSubmit(); assert.equal(confirming(), null); await fill("시작 시각", "08:30:00"); await press(submitBtn()); assert.ok(confirming()); assert.equal(putCalls(fx).length, 0); });
});

describe("PR 회귀: 중복 날짜 미확정에서 초안 수정 복구", () => {
  async function duplicateDraft() {
    await render(); await open(); await fill("근무일", DATE2); await fill("시작 시각", "08:00:00");
    await fill("종료 일시", DATE2 + "T17:00:00"); await fill("휴게 시작 일시", DATE2 + "T12:00:00"); await fill("휴게 종료 일시", DATE2 + "T13:00:00");
    await press(submitBtn()); assert.ok(confirming()); onPut(new TypeError("lost response")); await confirm();
    const request = bodyOf(putCalls(fx)[0]);
    assert.match(text(), /미확정/); assert.ok(submitBtn().disabled);
    await press(byText(dialog(), "button", "돌아가기"));
    onPut(json(400, { code: "DUPLICATE_WORK_DATE", field: "workDate" }));
    await press(button("같은 내용으로 수정 결과 확인"));
    assert.deepEqual(bodyOf(putCalls(fx)[1]), request); assert.ok(button(TRIGGER).disabled);
    assert.match(text(), /미확정/); assert.equal(putCalls(fx).length, 2); return request;
  }
  for (const failure of [null, "500", "통신 실패"]) {
    test("유실 → 중복 거절 → " + (failure ? "GET " + failure + " 뒤 " : "") + "동일 버전 조회 → 초안 수정·최종 확인 뒤에만 새 PUT", async () => {
      const first = await duplicateDraft();
      if (failure) {
        serve(failure === "500" ? json(500, {}) : new TypeError("offline")); await press(button("최신 일정 확인"));
        assert.ok(button(TRIGGER).disabled); assert.match(text(), /미확정/); assert.equal(putCalls(fx).length, 2);
      }
      serve(mine()); await press(button("최신 일정 확인"));
      assert.ok(!button(TRIGGER).disabled); assert.match(text(), /기존 일정이 유지/); assert.equal(putCalls(fx).length, 2);
      await open();
      assert.equal(input("근무일").value, first.workDate); assert.equal(input("시작 시각").value, first.plannedStartAt.split("T")[1]);
      assert.equal(input("종료 일시").value, first.plannedEndAt);
      assert.equal(input("휴게 시작 일시").value, first.breakStartAt); assert.equal(input("휴게 종료 일시").value, first.breakEndAt);
      const newDate = "2026-12-22"; await fill("근무일", newDate);
      await fill("종료 일시", newDate + "T" + first.plannedEndAt.split("T")[1]);
      await fill("휴게 시작 일시", newDate + "T" + first.breakStartAt.split("T")[1]);
      await fill("휴게 종료 일시", newDate + "T" + first.breakEndAt.split("T")[1]);
      const next = { expectedTermsVersion: 3, workDate: newDate, plannedStartAt: newDate + "T" + input("시작 시각").value,
        plannedEndAt: input("종료 일시").value, breakStartAt: input("휴게 시작 일시").value, breakEndAt: input("휴게 종료 일시").value };
      assert.equal(putCalls(fx).length, 2); await press(submitBtn()); assert.ok(confirming());
      assert.equal(putCalls(fx).length, 2, "확인창만으로 전송하지 않음");
      onPut(json(200, receipt({ ...next, termsVersion: 4 }))); await confirm();
      assert.equal(putCalls(fx).length, 3); assert.deepEqual(bodyOf(putCalls(fx)[2]), next);
      assert.match(text(), /마지막으로 저장한 결과 · 버전 4/); assert.equal(dialog(), null);
    });
  }
  for (const [label, who] of [["다른 고용주", { ...EMPLOYER, id: 2003 }], ["같은 ID 근로자", { ...EMPLOYER, role: "WORKER" }], ["로그아웃", null]]) {
    test("중복 거절 뒤 최신 조회에서 " + label + "면 초안·결과를 숨기고 편집 차단", async () => {
      await duplicateDraft(); session = () => who ? json(200, who) : json(401, {});
      serve(mine()); await press(button("최신 일정 확인"));
      assert.equal(dialog(), null); assert.match(text(), /로그인/);
      assert.ok(!text().includes("미확정") && !text().includes("마지막으로 저장한 결과") && !text().includes("초안을 보관"));
      assert.ok(!button(TRIGGER)); assert.equal(putCalls(fx).length, 2);
    });
  }
});

describe("중복 날짜 재검증 보강(검증자): 화면 잠금과 복구", () => {
  async function rejected() { await render(); await open(); await fill("근무일", DATE2); await fill("종료 일시", DATE2 + "T17:00"); await press(input("무급 휴게 있음")); await press(submitBtn()); onPut(new TypeError("lost")); await confirm(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(400, { code: "DUPLICATE_WORK_DATE", field: "workDate" })); await press(button("같은 내용으로 수정 결과 확인")); }
  test("거절 직후: 수정 버튼 잠금, 이유와 최신 조회 경로 표시, focus만으로 풀리지 않음", async () => { await rejected(); assert.match(text(), /근무일이 겹쳐요/); assert.ok(button(TRIGGER).disabled); assert.ok(button("최신 일정 확인")); await windowEvent("focus"); assert.ok(button(TRIGGER).disabled); assert.ok(button("최신 일정 확인")); assert.equal(putCalls(fx).length, 2); });
  for (const [l, v] of [["다른 기존 값", () => mine(row({ plannedEndAt: DATE + "T18:00:00" }))], ["다른 시간대", () => mine(row(), { timeZone: "Asia/Tokyo" })]]) test("조회가 " + l + "이면 수정 버튼 잠금 유지, 다음 정상 조회로 복구", async () => { await rejected(); serve(v()); await press(button("최신 일정 확인")); assert.ok(button(TRIGGER).disabled); assert.match(text(), /미확정/); serve(mine()); await press(button("최신 일정 확인")); assert.ok(!button(TRIGGER).disabled); assert.ok(!text().includes("미확정")); assert.equal(putCalls(fx).length, 2); });
  test("복구 뒤 같은 날짜 초안을 그대로 확정하면 다시 거절되어도 초안이 남고 편집 가능", async () => { await rejected(); serve(mine()); await press(button("최신 일정 확인")); await open(); assert.equal(input("근무일").value, DATE2); await press(submitBtn()); onPut(json(400, { code: "DUPLICATE_WORK_DATE", field: "workDate" })); await confirm(); assert.ok(editor()); assert.equal(input("근무일").value, DATE2); assert.ok(!input("근무일").closest("fieldset").disabled); assert.ok(!text().includes("미확정")); assert.equal(putCalls(fx).length, 3); });
  test("이전 성공 → 새 요청 유실 → 중복 거절 → 조회 복구 동안 이전 성공 계속 표시", async () => { await render(); await toConfirm(); onPut(json(200, receipt())); await confirm(); rows = [savedRow(), row2()]; await render(); await open(mine(savedRow())); await fill("근무일", DATE2); await fill("종료 일시", "2026-12-22T06:00"); await press(input("무급 휴게 있음")); await press(submitBtn()); onPut(new TypeError("lost")); await confirm(); const seen = () => assert.match(text(), /마지막으로 저장한 결과 · 버전 4/); seen(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(400, { code: "DUPLICATE_WORK_DATE" })); await press(button("같은 내용으로 수정 결과 확인")); seen(); serve(mine(savedRow())); await press(button("최신 일정 확인")); seen(); assert.ok(!button(TRIGGER).disabled); await open(mine(savedRow())); assert.equal(input("근무일").value, DATE2); });
});

test("시작 경계의 확정 근무 1명: 수정은 클릭 안내만, API 요청 없음",async()=>{
 rows=[row({confirmedCount:1})];asOf="2026-12-19T23:00:00Z";await render();assert.equal(button(TRIGGER).disabled,false);
 const messages=[],previous=window.alert;window.alert=value=>messages.push(value);try{await press(button(TRIGGER));}finally{window.alert=previous;}
 assert.match(messages[0],/이미 시작/);assert.equal(fx.calls.length,0);assert.equal(dialog(),null);assert.equal(panel().querySelector('.farm-edit-blocked-reason'),null);
});
