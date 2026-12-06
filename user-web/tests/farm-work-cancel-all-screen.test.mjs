// FarmWorkCancelAllPanel.tsx(날짜 전체 작업 취소 버튼·사유 확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 공고 상세(FarmEmployerPostingDetail)와 같은 방식으로 날짜마다 모집 마감 패널과 전체 취소 패널을 함께 그리고
// 두 훅의 busy를 합쳐 넘긴다(공유 준비 잠금·busy 확인). 실제 브라우저의 포커스·inert·탭 전환, 실제 서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, HASH2, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, SCHEDULE2, WORK_DATE2,
  bodyOf, cancelCalls, cancelled, confirmed, flow, keyOf, pending, previewBody, previewCalls, receiptBody } from "./farm-work-cancel-all-support.mjs";
import * as close from "./farm-recruitment-close-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmWorkCancelAllPanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmWorkCancelAllPanel.tsx");
const { default: FarmRecruitmentClosePanel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmRecruitmentClosePanel.tsx");
const { useFarmWorkCancelAll } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCancelAll.ts");
const { useFarmRecruitmentClose } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmRecruitmentClose.ts");

let fx, clock, logs, root, container, session, visibility, checks, changed, statuses, generation;
function Harness({ memberId, statuses, generation }) {
  const closeActions = useFarmRecruitmentClose(memberId), cancelActions = useFarmWorkCancelAll(memberId);
  if (memberId === null) return null;
  const busy = !!(closeActions.busy || cancelActions.busy);
  return h("div", null, [SCHEDULE, SCHEDULE2].map(s => h("div", { key: s + ":" + generation, "data-schedule": s },
    h(FarmRecruitmentClosePanel, { memberId, postingId: POSTING, scheduleId: s, title: "[가상] 사과 수확", status: statuses[s], actions: { ...closeActions, busy },
      onChanged: () => changed++, onCheckSession: () => checks++ }),
    h(FarmWorkCancelAllPanel, { memberId, postingId: POSTING, scheduleId: s, title: "[가상] 사과 수확", status: statuses[s], actions: { ...cancelActions, busy },
      onChanged: () => changed++, onCheckSession: () => checks++ }))));
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, statuses: { ...statuses }, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const day = (s = SCHEDULE) => container.querySelector(`[data-schedule="${s}"]`);
const panel = (s = SCHEDULE) => day(s)?.querySelector('[aria-label="날짜 전체 작업 취소"]');
const closePanel = (s = SCHEDULE) => day(s)?.querySelector('[aria-label="날짜별 모집 마감"]');
const text = (s = SCHEDULE) => panel(s)?.textContent ?? "";
const dialog = () => container.querySelector('[role=dialog][aria-label="날짜 전체 작업 취소 확인"]');
const closeDialog = () => container.querySelector('[role=dialog][aria-label="모집 마감 확인"]');
const button = (label, s = SCHEDULE) => panel(s) && byText(panel(s), "button", label);
const closeButton = (label = "모집 마감", s = SCHEDULE) => closePanel(s) && byText(closePanel(s), "button", label);
const TRIGGER = "이 날짜 작업 전체 취소";
const confirmButton = () => dialog()?.querySelector("button.primary");
const reasonSelect = () => dialog()?.querySelectorAll("select")[0];
const weatherSelect = () => dialog()?.querySelectorAll("select")[1];
const textarea = () => dialog()?.querySelector("textarea");
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function typeDetail(value) { await act(async () => { setInput(textarea(), value); }); await settle(2); }
const previewOk = (body = previewBody(), s = SCHEDULE) => fx.on("GET", PREVIEW_URL(POSTING, s), json(200, body));
const openDialog = async (label = TRIGGER, s = SCHEDULE) => { await press(button(label, s)); assert.ok(dialog(), "확인창: " + text(s)); };
async function fillWeather(detail = "강수로 작업 불가") { await choose(reasonSelect(), "WEATHER"); await choose(weatherSelect(), "RAIN"); if (detail !== null) await typeDetail(detail); }
async function confirmNow(s = SCHEDULE) { await openDialog(TRIGGER, s); await fillWeather(); await press(confirmButton()); }
async function key(value, shiftKey = false) {
  await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: value, shiftKey, bubbles: true, cancelable: true })); }); await settle();
}
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const csrfCalls = () => fx.calls.filter(c => c.url === CSRF_URL);
const where = el => el === document.body ? "body" : (el?.tagName ?? "null") + " " + (el?.textContent ?? "").slice(0, 30);

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole();
  session = EMPLOYER; checks = 0; changed = 0; generation = 0; visibility = "visible"; statuses = { [SCHEDULE]: "OPEN", [SCHEDULE2]: "OPEN" };
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 요청 키·명단·사유 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  assert.equal(document.querySelector("[inert]"), null, "inert 잔존 없음");
});

describe("사전 조회와 사유 확인", () => {
  test("버튼 → /me·preview·/me 뒤 확인창(근무일·제목·새 취소 2·기존 취소 1·대기 1), 확인창만으로 CSRF·POST 없음, 사유 미선택이면 확정 비활성", async () => {
    await render(); previewOk();
    assert.ok(closeButton(), "모집 마감 버튼과 함께 표시"); assert.ok(button(TRIGGER));
    await openDialog();
    assert.deepEqual(flow(fx), ["me", "preview", "me"]);
    const t = dialog().textContent;
    assert.match(t, /2026-12-20 작업을 전체 취소할까요/); assert.match(t, /\[가상\] 사과 수확/);
    assert.match(t, /새로 취소할 확정 근무 2명/); assert.match(t, /이미 취소된 근무 1명/); assert.match(t, /미선정 처리할 지원 대기 1명/);
    assert.equal(reasonSelect().value, "", "기본 사유 선택 없음");
    assert.equal(weatherSelect(), undefined, "기상 세부는 WEATHER 선택 때만");
    assert.equal(confirmButton().disabled, true);
    assert.equal(csrfCalls().length, 0); assert.equal(cancelCalls(fx).length, 0);
  });

  test("WEATHER는 세부 사유를 골라야 확정 활성, 사유를 바꾸면 세부 초기화, 농장 사정·기타는 바로 활성", async () => {
    await render(); previewOk(); await openDialog();
    await choose(reasonSelect(), "WEATHER");
    assert.ok(weatherSelect()); assert.equal(confirmButton().disabled, true, "세부 없이 비활성");
    await choose(weatherSelect(), "HEAT"); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "FARM_CIRCUMSTANCES");
    assert.equal(weatherSelect(), undefined); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "WEATHER"); assert.equal(weatherSelect().value, "", "세부 초기화"); assert.equal(confirmButton().disabled, true);
    await choose(reasonSelect(), "OTHER"); assert.equal(confirmButton().disabled, false);
    assert.equal(cancelCalls(fx).length, 0);
  });

  test("설명: 앞뒤 공백 정리 뒤 코드 포인트로 계산(이모지 500 허용·501 차단), HTML maxlength 없음", async () => {
    await render(); previewOk(); await openDialog();
    await choose(reasonSelect(), "OTHER");
    assert.equal(textarea().hasAttribute("maxlength"), false);
    await typeDetail("  　" + "🌧".repeat(500) + "\n ");
    assert.match(dialog().textContent, /500\/500자/); assert.equal(confirmButton().disabled, false);
    await typeDetail("🌧".repeat(501));
    assert.match(dialog().textContent, /501\/500자/); assert.match(dialog().textContent, /500자 이하로 줄여/);
    assert.equal(textarea().getAttribute("aria-invalid"), "true"); assert.equal(confirmButton().disabled, true);
  });

  test("확정 → /me·CSRF·/me·POST·/me, 본문은 확인값·사유·정리된 설명만 → 결과(새 2·기존 1·미선정 1, 개별 변경 번호·버전)·onChanged 1회", async () => {
    await render(); previewOk(); await openDialog();
    await fillWeather("  강수로 작업 불가 \n");
    const mark = fx.calls.length;
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(confirmButton());
    assert.deepEqual(flow({ calls: fx.calls.slice(mark) }), ["me", "csrf", "me", "POST", "me"]);
    assert.deepEqual(bodyOf(cancelCalls(fx)[0]), { expectedTargetsVersion: previewBody().targetsVersion, reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가" });
    assert.match(keyOf(cancelCalls(fx)[0]), close.UUID_V4);
    assert.equal(dialog(), null);
    assert.match(text(), /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/);
    assert.match(text(), /근무 7001 · 변경 8001 · 버전 1/); assert.match(text(), /근무 7002 · 변경 8002 · 버전 2/);
    assert.equal(changed, 1);
    assert.ok(button("같은 요청으로 전체 취소 결과 확인"));
  });

  test("확정 버튼 같은 틱 두 번 클릭 → POST 1회", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    const b = confirmButton();
    await act(async () => { click(b); click(b); }); await settle();
    assert.equal(cancelCalls(fx).length, 1);
  });

  test("0명(기존 취소자만) 전체 취소도 성공·'새로 생성한 개별 취소 기록은 없어요'", async () => {
    await render(); previewOk(previewBody({ items: [cancelled(1), cancelled(2)] }));
    await openDialog(); assert.match(dialog().textContent, /새로 취소할 확정 근무 0명/);
    await fillWeather();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody({ items: [], alreadyCancelledCount: 2, notSelectedCount: 0 })));
    await press(confirmButton());
    assert.match(text(), /새 취소 0명 · 기존 취소 2명 유지 · 미선정 처리 0명/); assert.match(text(), /새로 생성한 개별 취소 기록은 없어요/);
  });

  for (const workStatus of ["EARLY_ENDED", "COMPLETED"]) {
    test("preview에 " + workStatus + " → 확인창 안내, 사유를 골라도 확정 비활성·POST 없음", async () => {
      await render(); previewOk(previewBody({ items: [confirmed(1), confirmed(2, { workStatus })] }));
      await openDialog();
      assert.match(dialog().textContent, /조기 종료·완료된 근무가 있어 전체 취소할 수 없어요/);
      await fillWeather();
      assert.equal(confirmButton().disabled, true);
      await act(async () => { dialog().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle();
      assert.equal(cancelCalls(fx).length, 0);
    });
  }

  test("PAUSED·CLOSED 날짜도 전체 취소 버튼 사용 가능, REMOVED는 비활성·안내·눌러도 요청 없음", async () => {
    statuses = { [SCHEDULE]: "PAUSED", [SCHEDULE2]: "REMOVED" }; await render();
    assert.equal(button(TRIGGER).disabled, false);
    assert.equal(button(TRIGGER, SCHEDULE2).disabled, true);
    assert.match(text(SCHEDULE2), /모집 취소된 날짜는 새 전체 취소를 요청할 수 없어요/);
    await act(async () => { button(TRIGGER, SCHEDULE2).disabled = false; click(button(TRIGGER, SCHEDULE2)); }); await settle();
    assert.equal(previewCalls(fx).length, 0);
    statuses = { [SCHEDULE]: "CLOSED", [SCHEDULE2]: "OPEN" }; await render();
    previewOk(previewBody({ recruitmentStatus: "CLOSED" })); await openDialog();
  });

  test("시작 여부는 단말 시계로 막지 않고 서버 WORK_ALREADY_STARTED 409를 안내", async () => {
    const realNow = Date.now; Date.now = () => Date.parse("2099-01-01T00:00:00Z");
    try {
      await render(); previewOk(); await openDialog(); await fillWeather();
      assert.equal(confirmButton().disabled, false, "단말 시계로 차단하지 않음");
      fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_ALREADY_STARTED" }));
      await press(confirmButton());
      assert.match(text(), /시작한 확정 근무가 있어 전체 취소할 수 없어요/); assert.match(text(), /HTTP 409/);
      assert.ok(button("최신 명단으로 전체 취소 다시 준비"));
    } finally { Date.now = realNow; }
  });

  test("preview 응답 이상 → 오류·'최신 모집 현황 조회', 확인창 없음", async () => {
    await render(); previewOk(previewBody({ confirmedCount: 9 }));
    await press(button(TRIGGER));
    assert.equal(dialog(), null); assert.match(text(), /모집 명단 응답을 확인할 수 없어요/);
    await press(button("최신 모집 현황 조회")); assert.equal(changed, 1);
  });

  test("다시 열면 이전 사유·설명 초기화", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather("이전 설명");
    await press(byText(dialog(), "button", "돌아가기"));
    previewOk(); await openDialog();
    assert.equal(reasonSelect().value, ""); assert.equal(textarea().value, "");
  });
});

describe("명단 변경 409·결과 미확정", () => {
  test("WORK_CANCELLATION_TARGETS_CHANGED → 안내·'최신 명단으로 전체 취소 다시 준비', 자동 POST 없음 → 새 preview·새 확인창·새 키", async () => {
    await render(); previewOk();
    fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_CANCELLATION_TARGETS_CHANGED" }));
    await confirmNow();
    assert.match(text(), /명단이 변경됐어요/); assert.equal(dialog(), null);
    await settle(30); assert.equal(cancelCalls(fx).length, 1, "자동 POST 없음");
    previewOk(previewBody({ targetsVersion: HASH2, items: [confirmed(1), confirmed(2), cancelled(3), pending(4), pending(5)] }));
    await openDialog("최신 명단으로 전체 취소 다시 준비");
    assert.match(dialog().textContent, /미선정 처리할 지원 대기 2명/);
    await fillWeather();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody({ notSelectedCount: 2 })));
    await press(confirmButton());
    const [first, second] = cancelCalls(fx);
    assert.notEqual(keyOf(second), keyOf(first)); assert.equal(bodyOf(second).expectedTargetsVersion, HASH2);
    assert.match(text(), /미선정 처리 2명/);
  });

  test("POST 503 → 미확정 안내·'같은 요청으로 전체 취소 결과 확인'만(새 버튼 없음) → 같은 키·본문 재확인 200 → 결과", async () => {
    await render(); previewOk();
    fx.on("POST", CANCEL_URL(), json(503, {}));
    await confirmNow();
    assert.match(text(), /전체 취소 여부가 아직 확정되지 않았어요/);
    assert.equal(button(TRIGGER), undefined); assert.equal(button("최신 명단으로 전체 취소 다시 준비"), undefined);
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(button("같은 요청으로 전체 취소 결과 확인"));
    const [a, b] = cancelCalls(fx);
    assert.equal(keyOf(b), keyOf(a)); assert.equal(b.init.body, a.init.body);
    assert.match(text(), /새 취소 2명/); assert.equal(changed, 1);
  });

  test("미확정 → 재확인 409 TARGETS_CHANGED → 미확정 해제·'다시 준비' → 새 확인창·새 키로 성공", async () => {
    await render(); previewOk();
    fx.on("POST", CANCEL_URL(), json(503, {})); await confirmNow();
    fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_CANCELLATION_TARGETS_CHANGED" }));
    await press(button("같은 요청으로 전체 취소 결과 확인"));
    assert.ok(!/아직 확정되지 않았어요/.test(text()));
    previewOk(previewBody({ targetsVersion: HASH2 })); await openDialog("최신 명단으로 전체 취소 다시 준비"); await fillWeather();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await press(confirmButton());
    assert.notEqual(keyOf(cancelCalls(fx)[2]), keyOf(cancelCalls(fx)[0]));
    assert.match(text(), /새 취소 2명/);
  });

  test("성공 결과는 날짜 상태가 REMOVED로 바뀌어도 '요청 당시' 결과로 유지, 같은 키 재확인 가능", async () => {
    await render(); previewOk();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await confirmNow();
    statuses = { [SCHEDULE]: "REMOVED", [SCHEDULE2]: "OPEN" }; await render();
    assert.match(text(), /요청 당시 작업 전체 취소 결과/); assert.match(text(), /새 취소 2명/);
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(button("같은 요청으로 전체 취소 결과 확인"));
    assert.equal(keyOf(cancelCalls(fx)[1]), keyOf(cancelCalls(fx)[0]));
  });

  test("preview 401 → 패널이 로그인 확인 안내로 바뀌고 '로그인 상태 확인'은 onCheckSession만", async () => {
    await render(); fx.on("GET", PREVIEW_URL(), json(401, {}));
    await press(button(TRIGGER));
    assert.match(text(), /로그인 상태를 확인한 뒤 전체 취소를 진행해 주세요/);
    const mark = fx.calls.length;
    await press(button("로그인 상태 확인"));
    assert.equal(checks, 1); assert.equal(fx.calls.length, mark);
  });
});

describe("모집 마감과 공유하는 준비 잠금·busy", () => {
  test("모집 마감 확인창이 열린 동안 전체 취소(같은 날짜·다른 날짜)는 preview 없음, 확인창 하나", async () => {
    await render(); fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
    await press(closeButton()); assert.ok(closeDialog());
    await press(button(TRIGGER)); await press(button(TRIGGER, SCHEDULE2));
    assert.equal(previewCalls(fx).length, 0); assert.equal(dialog(), null);
    assert.equal(container.querySelectorAll('[role="dialog"]').length, 1);
    assert.ok(panel().closest("[inert]") || panel().hasAttribute("inert") || button(TRIGGER).closest("[inert]"), "같은 날짜 전체 취소 영역도 배경 inert");
    await key("Escape");
    assert.equal(closeDialog(), null);
    previewOk(); await openDialog();
  });

  test("전체 취소 확인창이 열린 동안 모집 마감(같은 날짜·다른 날짜)은 preview 없음", async () => {
    await render(); previewOk(); await openDialog();
    await press(closeButton()); await press(closeButton("모집 마감", SCHEDULE2));
    assert.equal(close.previewCalls(fx).length, 0); assert.equal(closeDialog(), null);
    assert.ok(closePanel().closest("[inert]") || closeButton().closest("[inert]"), "모집 마감 영역은 배경 inert");
    await press(byText(dialog(), "button", "돌아가기"));
    fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
    await press(closeButton()); assert.ok(closeDialog(), "닫은 뒤 모집 마감 준비 가능");
  });

  test("전체 취소 preview 조회 중 모집 마감 클릭 → 모집 마감 preview 없음(한 번에 하나만 준비)", async () => {
    await render(); const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    await press(button(TRIGGER));
    await press(closeButton());
    assert.equal(close.previewCalls(fx).length, 0);
    reply.resolve(json(200, previewBody())); await settle();
    assert.ok(dialog()); assert.equal(closeDialog(), null);
  });

  for (const [name, release] of [
    ["조회 실패(500)", async () => { }],
    ["돌아가기", async () => { await press(byText(dialog(), "button", "돌아가기")); }],
    ["blur 이탈", async () => { await act(async () => { window.dispatchEvent(new window.Event("blur")); }); await settle(); await act(async () => { window.dispatchEvent(new window.Event("focus")); }); await settle(); }],
    ["문서 숨김", async () => { await hide(); visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }],
    ["패널 언마운트(재진입)", async () => { generation++; await render(); }],
  ]) {
    test("전체 취소 " + name + " 뒤 준비 잠금 해제 → 모집 마감 준비 가능", async () => {
      await render();
      if (name.startsWith("조회 실패")) { fx.on("GET", PREVIEW_URL(), json(500, {})); await press(button(TRIGGER)); assert.equal(dialog(), null); }
      else { previewOk(); await openDialog(); }
      await release();
      assert.equal(dialog(), null);
      fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
      await press(closeButton());
      assert.ok(closeDialog(), "모집 마감 확인창 열림: " + (closePanel()?.textContent ?? "").slice(0, 120));
    });
  }

  test("전체 취소 POST 진행 중 모든 날짜의 모집 마감·전체 취소 버튼 비활성, 끝나면 해제", async () => {
    await render(); previewOk();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await openDialog(); await fillWeather();
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    for (const s of [SCHEDULE, SCHEDULE2]) assert.equal(closeButton("모집 마감", s).disabled, true, "모집 마감 비활성 " + s);
    assert.equal(button(TRIGGER, SCHEDULE2).disabled, true);
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal(closeButton("모집 마감", SCHEDULE2).disabled, false);
  });

  test("모집 마감 POST 진행 중 전체 취소 버튼 비활성(공유 busy)", async () => {
    await render(); fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
    const reply = deferred(); fx.on("POST", close.CLOSE_URL(), reply.promise);
    await press(closeButton()); await act(async () => { click(closeDialog().querySelector("button.primary")); });
    await waitFor(() => close.closeCalls(fx).length === 1);
    for (const s of [SCHEDULE, SCHEDULE2]) assert.equal(button(TRIGGER, s).disabled, true, "전체 취소 비활성 " + s);
    reply.resolve(json(200, close.receiptBody())); await settle();
    assert.equal(button(TRIGGER, SCHEDULE2).disabled, false);
  });
});

describe("확인창 포커스", () => {
  test("조회 중 호출 버튼 유지·비활성, 열리면 첫 입력(사유 select)에 포커스", async () => {
    await render(); const trigger = button(TRIGGER); trigger.focus();
    const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    await press(trigger);
    assert.ok(button(TRIGGER) === trigger, "같은 호출 버튼 유지"); assert.equal(trigger.disabled, true);
    reply.resolve(json(200, previewBody())); await settle();
    assert.ok(document.activeElement === reasonSelect(), "첫 포커스: " + where(document.activeElement));
  });

  test("Tab·Shift+Tab 순환에 사유 select·세부 select·설명 textarea·버튼 포함, 비활성 확정 버튼 제외", async () => {
    await render(); previewOk(); await openDialog();
    // 사유 미선택: select → textarea → 돌아가기 → (확정 비활성 제외) → select
    const order1 = [];
    for (let i = 0; i < 4; i++) { order1.push(document.activeElement.tagName + (document.activeElement.textContent?.includes("돌아가기") ? ":back" : "")); await key("Tab"); }
    assert.deepEqual(order1, ["SELECT", "TEXTAREA", "BUTTON:back", "SELECT"]);
    await choose(reasonSelect(), "WEATHER"); await choose(weatherSelect(), "WIND");
    reasonSelect().focus();
    const seen = [];
    for (let i = 0; i < 5; i++) { await key("Tab"); seen.push(document.activeElement); }
    assert.deepEqual(seen, [weatherSelect(), textarea(), byText(dialog(), "button", "돌아가기"), confirmButton(), reasonSelect()]);
    await key("Tab", true); assert.ok(document.activeElement === confirmButton(), "Shift+Tab 첫→마지막");
  });

  test("배경으로 포커스가 가면 확인창 안으로 되돌림, 배경 inert", async () => {
    await render(); previewOk(); await openDialog();
    const other = button(TRIGGER, SCHEDULE2);
    assert.ok(other.closest("[inert]"));
    await act(async () => { other.focus(); });
    assert.ok(dialog().contains(document.activeElement));
  });

  for (const status of ["OPEN", "CLOSED"]) {
    for (const method of ["Escape", "돌아가기", "배경 클릭"]) {
      test(status + " " + method + " → 전송 없이 닫힘, 원래 호출 버튼으로 포커스, inert 해제", async () => {
        statuses[SCHEDULE] = status; await render();
        const trigger = button(TRIGGER); trigger.focus();
        previewOk(previewBody({ recruitmentStatus: status })); await press(trigger); assert.ok(dialog());
        await fillWeather();
        if (method === "Escape") { textarea().focus(); await key("Escape"); }
        else if (method === "돌아가기") await press(byText(dialog(), "button", "돌아가기"));
        else await press(dialog().closest(".modal-shade"));
        assert.equal(dialog(), null);
        assert.ok(document.activeElement === trigger, "호출 버튼 복원. 실제: " + where(document.activeElement));
        assert.equal(container.querySelector("[inert]"), null);
        assert.equal(cancelCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
      });
    }
  }

  test("확인창 안 클릭(설명 입력 등)은 닫지 않음", async () => {
    await render(); previewOk(); await openDialog();
    await press(textarea()); await press(dialog().querySelector("h3"));
    assert.ok(dialog());
  });

  test("확정 뒤 호출 버튼이 사라지면 같은 날짜 전체 취소 패널로 포커스", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    assert.equal(dialog(), null);
    assert.ok(document.activeElement === panel(), "같은 날짜 전체 취소 패널. 실제: " + where(document.activeElement));
    reply.resolve(json(200, receiptBody())); await settle();
  });

  test("두 번째 날짜에서 열고 닫으면 두 번째 날짜 호출 버튼으로", async () => {
    await render(); previewOk(previewBody({ workScheduleId: SCHEDULE2, workDate: WORK_DATE2 }), SCHEDULE2);
    const trigger = button(TRIGGER, SCHEDULE2); trigger.focus();
    await openDialog(TRIGGER, SCHEDULE2); await key("Escape");
    assert.ok(document.activeElement === trigger, "실제: " + where(document.activeElement));
  });
});

describe("이탈·계정 변경", () => {
  test("preview 조회 중 탭 숨김 → 늦은 preview가 확인창을 열지 않음", async () => {
    await render(); const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    await press(button(TRIGGER)); await hide();
    reply.resolve(json(200, previewBody())); await settle();
    assert.equal(dialog(), null); assert.equal(cancelCalls(fx).length, 0);
  });

  test("확인창 열린 채 blur → 닫힘·POST 없음, 복귀 후 자동 POST 없음", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather();
    await act(async () => { window.dispatchEvent(new window.Event("blur")); }); await settle();
    assert.equal(dialog(), null);
    await act(async () => { window.dispatchEvent(new window.Event("focus")); }); await settle(30);
    assert.equal(cancelCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
  });

  test("POST 전송 뒤 pagehide → 복귀 시 미확정·같은 요청 재확인만", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); }); await settle();
    await act(async () => { window.dispatchEvent(new window.Event("pageshow")); }); await settle();
    assert.match(text(), /전체 취소 여부가 아직 확정되지 않았어요/);
    assert.equal(button(TRIGGER), undefined); assert.ok(button("같은 요청으로 전체 취소 결과 확인"));
    assert.equal(cancelCalls(fx).length, 1);
  });

  test("성공 뒤 다른 고용주로 복귀 → 이전 결과·변경 번호 미노출, 로그아웃은 빈 화면", async () => {
    await render(); previewOk(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await confirmNow();
    assert.match(text(), /변경 8001/);
    session = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }; await render(2003);
    assert.ok(!container.textContent.includes("8001")); assert.ok(!container.textContent.includes("새 취소 2명"));
    await render(null); assert.equal(container.textContent, "");
  });

  test("상세 이탈(패널 언마운트) 중 전처리 → POST 없음, 재진입은 같은 요청을 다시 보내지 않음", async () => {
    await render(); previewOk(); await openDialog(); await fillWeather();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await act(async () => { click(confirmButton()); }); await settle(4);
    generation++; await render();
    csrf.resolve(json(200, CSRF)); await settle(30);
    assert.equal(cancelCalls(fx).length, 0);
    assert.ok(button("최신 명단으로 전체 취소 다시 준비"), "재진입 뒤 새로 준비하는 버튼(전송 전 중단이므로 미확정 아님)");
    assert.ok(!/아직 확정되지 않았어요/.test(text()));
    assert.equal(button("같은 요청으로 전체 취소 결과 확인"), undefined);
  });
});

test("전체 취소 설명은 클릭 후 확인창 안에서만 표시",async()=>{
 await render();assert.doesNotMatch(text(),/확정 근무까지 취소하고/);previewOk();await openDialog();assert.match(dialog().textContent,/확정 근무까지 취소하고/);assert.match(dialog().textContent,/기존 취소 기록은 유지/);await press(byText(dialog(),"button","돌아가기"));assert.doesNotMatch(text(),/확정 근무까지 취소하고/);
});
