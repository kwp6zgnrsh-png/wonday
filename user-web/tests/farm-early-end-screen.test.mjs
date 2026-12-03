// FarmApplicantEarlyEnd.tsx(지원자 상세의 조기 종료 기록 버튼·종료 시각/사유 확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 실제 연결과 같이 FarmApplicants(명단 → 지원자 상세)에 선정 훅과 조기 종료 훅을 넘겨 그린다.
// input[type=date|time]은 jsdom 값 설정으로만 확인한다. 실제 브라우저의 날짜·시각 선택기, 포커스·inert·탭 전환, 실제 서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { DETAIL_URL, LIST_URL, POSTING, SCHEDULE, WORK_DATE, detail, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { ACTUAL, CSRF_URL, EARLY_END_TIMEOUT, EARLY_END_URL, ME_URL, agreed, bodyOf, earlyEndCalls, earlyEndedChange, flow, receiptBody, selectedDetail } from "./farm-early-end-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicants } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicants.tsx");
const { useFarmEarlyEnd } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmEarlyEnd.ts");
const { useFarmSelection } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSelection.ts");

let fx, clock, logs, root, container, session, visibility, checks, changed, detailBody, generation;
function Harness({ memberId, generation }) {
  const selection = useFarmSelection(memberId), earlyEnd = useFarmEarlyEnd(memberId);
  if (memberId === null) return null;
  return h(FarmApplicants, { key: generation, memberId, postingId: POSTING, scheduleId: SCHEDULE, workDate: WORK_DATE, onBack: () => {}, onCheckSession: () => checks++,
    selectionActions: selection, earlyEndActions: earlyEnd, onSelectionChanged: () => changed++ });
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const panel = () => $('[aria-label="개인별 조기 종료 기록"]');
const text = () => panel()?.textContent ?? "";
const dialog = () => $('[role=dialog][aria-label="조기 종료 기록 확인"]');
const TRIGGER = "조기 종료 기록", RETRY = "같은 내용으로 조기 종료 결과 확인";
const button = label => panel() && [...panel().querySelectorAll("button")].find(b => b.textContent.trim() === label && !b.closest("[role=dialog]"));
const confirmButton = () => dialog()?.querySelector("button.primary");
const dateInput = () => dialog()?.querySelector('input[type="date"]');
const timeInput = () => dialog()?.querySelector('input[type="time"]');
const reasonSelect = () => dialog()?.querySelectorAll("select")[0];
const weatherSelect = () => dialog()?.querySelectorAll("select")[1];
const textarea = () => dialog()?.querySelector("textarea");
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function type(el, value) { await act(async () => { setInput(el, value); }); await settle(2); }
async function fillWeather(detailText = "강수로 작업 중단") { await choose(reasonSelect(), "WEATHER"); await choose(weatherSelect(), "RAIN"); if (detailText !== null) await type(textarea(), detailText); }
async function fillAll(time = "14:00", date = null) { if (date !== null) await type(dateInput(), date); await type(timeInput(), time); await fillWeather(); }
async function openApplicant() { await render(); await press(byText(container, ".farm-management-applicant", "가상 지원자 1")); assert.ok($(".farm-applicant-detail"), "지원자 상세"); }
async function openDialog() { await press(button(TRIGGER)); assert.ok(dialog(), "확인창: " + text().slice(0, 300)); }
async function confirmNow(time = "14:00") { await openDialog(); await fillAll(time); await press(confirmButton()); }
async function key(value, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: value, shiftKey, bubbles: true, cancelable: true })); }); await settle(); }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const csrfCalls = () => fx.calls.filter(c => c.url === CSRF_URL);
const where = el => el === document.body ? "body" : (el?.tagName ?? "null") + " " + (el?.textContent ?? "").slice(0, 30);
const withAgreed = extra => () => selectedDetail(1, { agreedConditions: agreed(extra) });

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([EARLY_END_TIMEOUT, 15000]); logs = captureConsole();
  session = EMPLOYER; visibility = "visible"; checks = 0; changed = 0; generation = 0; detailBody = () => selectedDetail();
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    // 명단은 기본 필터(지원 대기) 응답만 쓴다(명단 파서는 필터와 다른 상태 항목을 거절). 선정·확정 여부는 상세 응답으로 정한다.
    .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
    .always("GET", DETAIL_URL(101), () => typeof detailBody === "function" ? json(200, detailBody()) : detailBody)
    .always("GET", DETAIL_URL(102), () => json(200, detail(2)));
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/early-end")), [], "조기 종료 외 POST(정상 완료 등) 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 사유·결과·토큰 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  assert.equal(document.querySelector("[inert]"), null, "inert 잔존 없음");
});

describe("버튼·최신 상세·확인창", () => {
  test("선정·확정 근무 상세에 '조기 종료 기록' 패널·버튼, 대기 지원자에게는 패널 없음, 진입만으로 CSRF·POST 없음", async () => {
    await openApplicant();
    assert.ok(button(TRIGGER)); assert.equal(csrfCalls().length, 0); assert.equal(earlyEndCalls(fx).length, 0);
    assert.match(text(), /약정 종료 후 24시간까지.*담당자에게 문의/);
    await press(byText(container, "button", "지원자 목록으로"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 2"));
    assert.ok(!panel(), "대기 지원자는 조기 종료 패널 없음");
  });

  test("버튼 → 최신 상세 GET → 확인창: 약정 시각·약정 일급 150,000원(최신 모집 120,000원·08:00 아님)·약정 시간대, 날짜 초기값은 약정 시작 날짜·시각은 비움, CSRF·POST 없음", async () => {
    await openApplicant();
    const before = detailCalls(fx).length;
    await openDialog();
    assert.equal(detailCalls(fx).length, before + 1, "클릭 때 최신 상세 다시 조회");
    const t = dialog().textContent;
    assert.match(t, /가상 지원자 1님의 조기 종료를 기록할까요/);
    assert.match(t, /약정 근무: 2026-12-20 07:00:00 \(Asia\/Seoul\) ~ 2026-12-20 16:00:00 \(Asia\/Seoul\)/);
    assert.match(t, /약정 일급: 150,000원/); assert.ok(!t.includes("120,000원") && !t.includes("08:00:00"), "최신 모집 조건 표시 안 함");
    assert.match(t, /약정 시간대 Asia\/Seoul. PC 시간대로 해석하지 않아요/);
    assert.equal(dateInput().value, "2026-12-20"); assert.equal(timeInput().value, ""); assert.equal(timeInput().getAttribute("step"), "1");
    assert.equal(reasonSelect().value, ""); assert.equal(weatherSelect(), undefined); assert.equal(confirmButton().disabled, true);
    assert.equal(csrfCalls().length, 0); assert.equal(earlyEndCalls(fx).length, 0);
  });

  test("최신 상세 조회 중 같은 호출 버튼 유지·비활성, 다른 근무·취소·완료·조기 종료로 바뀌었으면 확인창 없이 재조회·최신 상태 표시", async () => {
    await openApplicant();
    const trigger = button(TRIGGER);
    const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    await press(trigger);
    assert.ok(button(TRIGGER) === trigger); assert.equal(trigger.disabled, true);
    const cases = [
      [selectedDetail(1, { change: earlyEndedChange() }), /현재 저장된 조기 종료 기록/],
      [selectedDetail(1, { change: earlyEndedChange({ changeType: "CANCELLED" }) }), /취소된 근무에는 조기 종료를 기록할 수 없어요/],
      [selectedDetail(1, { completedAt: "2026-12-20T09:00:00Z" }), /완료된 근무에는 조기 종료를 기록할 수 없어요/],
      [selectedDetail(1, { assignmentId: 7999 }), null],
    ];
    let first = true;
    for (const [latest, shown] of cases) {
      if (!first) {
        detailBody = () => selectedDetail(); await press(byText(container, "button", "상세 새로 조회"));
        assert.ok(button(TRIGGER), "정상 확정 근무로 돌아온 상세");
      }
      const changedBefore = changed;
      detailBody = () => latest;
      if (first) reply.resolve(json(200, latest)); else await press(button(TRIGGER));
      await settle(30);
      assert.ok(!dialog(), "확인창 없음");
      assert.ok(changed > changedBefore, "명단·공고 집계 재조회 요청");
      if (shown) { assert.match(text(), shown, "최신 상세 상태 표시"); assert.ok(!button(TRIGGER), "바뀐 근무에는 새 기록 버튼 없음"); }
      first = false;
    }
    assert.equal(earlyEndCalls(fx).length, 0);
  });

  for (const [name, assignmentExtra, message] of [["완료", { completedAt: "2026-12-20T09:00:00Z" }, /완료된 근무에는 조기 종료를 기록할 수 없어요/],
    ["취소", { change: earlyEndedChange({ changeType: "CANCELLED" }) }, /취소된 근무에는 조기 종료를 기록할 수 없어요/]]) {
    test(name + " 근무는 새 기록 버튼 없음·안내", async () => {
      detailBody = () => selectedDetail(1, assignmentExtra); await openApplicant();
      assert.ok(!button(TRIGGER)); assert.match(text(), message);
    });
  }

  test("이미 조기 종료된 근무: 저장된 실제 종료·최초 기록 시각을 구분해 표시, 새 버튼·재확인 버튼 없음(조회용 POST 없음)", async () => {
    detailBody = () => selectedDetail(1, { change: earlyEndedChange({ reasonDetail: "기존 설명" }) }); await openApplicant();
    assert.match(text(), /현재 저장된 조기 종료 기록/);
    assert.match(text(), /실제 종료: 2026-12-20 14:00:00 \(Asia\/Seoul\)/); assert.match(text(), /최초 기록: 2026-12-20 14:10:00 \(Asia\/Seoul\)/);
    assert.match(text(), /기존 설명/);
    assert.ok(!button(TRIGGER)); assert.ok(!button(RETRY));
    assert.equal(earlyEndCalls(fx).length, 0);
  });

  test("사유: WEATHER는 세부 필수, 사유 변경 시 세부 초기화, 설명은 정리 후 코드 포인트 500(이모지) 허용·501 차단, maxlength 없음", async () => {
    await openApplicant(); await openDialog(); await type(timeInput(), "14:00");
    await choose(reasonSelect(), "WEATHER"); assert.equal(confirmButton().disabled, true);
    await choose(weatherSelect(), "HEAT"); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "FARM_CIRCUMSTANCES"); assert.equal(weatherSelect(), undefined); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "WEATHER"); assert.equal(weatherSelect().value, ""); assert.equal(confirmButton().disabled, true);
    await choose(reasonSelect(), "OTHER");
    assert.equal(textarea().hasAttribute("maxlength"), false);
    await type(textarea(), " 　" + "🌧".repeat(500) + "\n"); assert.match(dialog().textContent, /500\/500자/); assert.equal(confirmButton().disabled, false);
    await type(textarea(), "🌧".repeat(501)); assert.match(dialog().textContent, /501\/500자/); assert.equal(confirmButton().disabled, true);
    assert.equal(textarea().getAttribute("aria-invalid"), "true");
  });
});

describe("PR #94: 같은 상세의 조회 전환과 요청·포커스 유지", () => {
  test("POST 대기 중 상세 재조회 → GET 먼저 완료해도 동일 패널·신호 유지, 성공 표시", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
    const original = panel(), get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === original); get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === original); assert.equal(earlyEndCalls(fx)[0].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle(); assert.match(text(), /조기 종료를 기록했어요/);
  });
  test("미확정 → 상세 GET 대기 중 재확인 → GET 먼저 완료해도 최초 내용 POST 유지", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(503, {})); await confirmNow();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button("최신 근무 상세 다시 조회"));
    const original = panel(), post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await press(button(RETRY)); await waitFor(() => earlyEndCalls(fx).length === 2);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === original); assert.equal(earlyEndCalls(fx)[1].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /조기 종료를 기록했어요/); assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
  });
  for (const moveFocus of [false, true]) {
    test("성공 뒤 자동 상세 재조회 완료까지 " + (moveFocus ? "사용자가 옮긴 포커스 유지" : "결과 패널 포커스 유지"), async () => {
      await openApplicant(); await openDialog(); await fillAll();
      const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
      await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
      const original = panel(); assert.ok(document.activeElement === original);
      const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
      post.resolve(json(200, receiptBody())); await settle();
      assert.ok(panel() === original); assert.ok(document.activeElement === original);
      const other = byText(container, "button", "지원자 목록으로");
      if (moveFocus) other.focus();
      get.resolve(json(200, selectedDetail(1, { change: earlyEndedChange() }))); await settle();
      assert.ok(panel() === original); assert.match(text(), /조기 종료를 기록했어요/);
      assert.ok(document.activeElement === (moveFocus ? other : original), "자동 갱신 후 포커스 보존");
    });
  }
  test("실제 상세 이탈은 POST 중단·늦은 성공 표시 차단", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, true); assert.equal(panel(), null);
    post.resolve(json(200, receiptBody())); await settle(); assert.equal(panel(), null);
  });
});

describe("실제 종료 시각 입력", () => {
  test("약정 범위: 시작 정각·종료 1초 전 허용, 시작 1초 전·종료 정각·종료 이후 거절(확정 비활성)", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    for (const [time, ok] of [["07:00", true], ["15:59:59", true], ["06:59:59", false], ["16:00", false], ["23:00", false], ["00:00", false]]) {
      await type(timeInput(), time);
      if (ok) { assert.equal(confirmButton().disabled, false, time); assert.match(dialog().textContent, /확인할 실제 종료: 2026-12-20/); }
      else { assert.equal(confirmButton().disabled, true, time); assert.match(dialog().textContent, /약정 시작 이상·약정 종료 미만/); }
    }
    assert.equal(earlyEndCalls(fx).length, 0);
  });

  test("시·분 입력은 :00초, 초 입력은 그대로 전송(약정 시간대 오프셋 포함)", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ effectiveAt: "2026-12-20T05:05:07Z" })));
    await openDialog(); await fillAll("14:05:07"); await press(confirmButton());
    assert.equal(bodyOf(earlyEndCalls(fx)[0]).actualEndAt, "2026-12-20T14:05:07+09:00");
  });

  test("자정 통과 약정(GMT+9 22:00~다음 날 06:00): 날짜 초기값은 시작일, 다음 날짜 02:00 입력 → 그 날짜로 전송, 시작일 02:00은 범위 밖", async () => {
    detailBody = withAgreed({ timeZone: "GMT+9", plannedStartAt: "2026-12-20T22:00:00+09:00", plannedEndAt: "2026-12-21T06:00:00+09:00" });
    await openApplicant(); await openDialog();
    assert.equal(dateInput().value, "2026-12-20");
    await fillWeather(); await type(timeInput(), "02:00");
    assert.equal(confirmButton().disabled, true, "시작일 02:00은 시작 전");
    await type(dateInput(), "2026-12-21");
    assert.equal(confirmButton().disabled, false);
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ effectiveAt: "2026-12-20T17:00:00Z" })));
    await press(confirmButton());
    assert.equal(bodyOf(earlyEndCalls(fx)[0]).actualEndAt, "2026-12-21T02:00:00+09:00");
    assert.match(text(), /실제 종료: 2026-12-21 02:00:00 \(GMT\+9\)/);
  });

  test("24시간 초과 약정: 이틀 뒤 날짜 입력 가능", async () => {
    detailBody = withAgreed({ plannedStartAt: "2026-12-20T07:00:00+09:00", plannedEndAt: "2026-12-22T07:00:00+09:00" });
    await openApplicant(); await openDialog(); await fillAll("06:59:59", "2026-12-22");
    assert.equal(confirmButton().disabled, false);
    assert.match(dialog().textContent, /확인할 실제 종료: 2026-12-22 06:59:59 \(Asia\/Seoul\)/);
  });

  test("약정 시간대가 UTC면 시작 날짜·변환·표시가 UTC 기준(PC·+09:00으로 보정하지 않음)", async () => {
    detailBody = withAgreed({ timeZone: "UTC" });
    await openApplicant(); await openDialog();
    assert.equal(dateInput().value, "2026-12-19", "07:00+09:00 = 전날 22:00 UTC");
    await fillAll("23:00");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ effectiveAt: "2026-12-19T23:00:00Z" })));
    await press(confirmButton());
    assert.equal(bodyOf(earlyEndCalls(fx)[0]).actualEndAt, "2026-12-19T23:00:00+00:00");
  });

  test("일광 절약 전환으로 없는·두 번 있는 현지 시각은 오류·확정 비활성(임의 선택 없음)", async () => {
    detailBody = withAgreed({ timeZone: "America/New_York", workDate: "2026-03-08", plannedStartAt: "2026-03-08T00:00:00-05:00", plannedEndAt: "2026-03-08T12:00:00-04:00" });
    await openApplicant(); await openDialog(); await fillWeather();
    assert.equal(dateInput().value, "2026-03-08");
    await type(timeInput(), "02:30"); assert.match(dialog().textContent, /없거나 두 번 존재하는 시각/); assert.equal(confirmButton().disabled, true);
    await type(timeInput(), "03:30"); assert.equal(confirmButton().disabled, false); assert.match(dialog().textContent, /확인할 실제 종료: 2026-03-08 03:30:00/);
  });

  for (const [name, extra, pattern] of [["알 수 없는 시간대", { timeZone: "Mars/Olympus" }, /약정 시간대를 해석할 수 없어요/], ["시간대 없음", { timeZone: null }, /약정 시각·시간대를 확인할 수 없어/],
    ["범위 밖 오프셋", { timeZone: "GMT+19" }, /오프셋/], ["약정 시각 없음", { plannedEndAt: null }, /약정 시각·시간대를 확인할 수 없어/],
    ["종료가 시작 이전", { plannedEndAt: "2026-12-20T06:00:00+09:00" }, /약정 시각·시간대를 확인할 수 없어/]]) {
    test("약정 " + name + " → 확인창 없이 안내(+09:00 보완 없음), 잠금 해제", async () => {
      detailBody = withAgreed(extra); await openApplicant();
      await press(button(TRIGGER));
      assert.ok(!dialog()); assert.match(text(), pattern);
      detailBody = () => selectedDetail(); await openDialog();
    });
  }

  for (const at of ["2026-12-19T00:00:00Z", "2099-01-01T00:00:00Z"]) {
    test("단말 시계 " + at + "에서도 버튼·확정 가능(시작 도달·미래·기한은 서버 판단)", async () => {
      const realNow = Date.now; Date.now = () => Date.parse(at);
      try {
        await openApplicant(); assert.equal(button(TRIGGER).disabled, false);
        await openDialog(); await fillAll("15:59:59"); assert.equal(confirmButton().disabled, false);
        fx.on("POST", EARLY_END_URL(), json(409, { code: at.startsWith("2099") ? "EARLY_END_DEADLINE_PASSED" : "WORK_NOT_STARTED" }));
        await press(confirmButton()); assert.equal(earlyEndCalls(fx).length, 1);
      } finally { Date.now = realNow; }
    });
  }
});

describe("확정·결과·재조회", () => {
  test("확정 → /me·CSRF·/me·POST·/me, 본문 4필드만 → 같은 상세에 실제 종료·최초 기록 구분 표시, 상세·명단·공고 집계 재조회", async () => {
    await openApplicant(); await openDialog(); await type(timeInput(), "14:00"); await fillWeather("  강수로 작업 중단 ");
    const mark = fx.calls.length, details = detailCalls(fx).length, lists = listCalls(fx).length;
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    await press(confirmButton());
    assert.deepEqual(flow({ calls: fx.calls.slice(mark) }).slice(0, 5), ["me", "csrf", "me", "POST", "me"]);
    assert.deepEqual(bodyOf(earlyEndCalls(fx)[0]), { actualEndAt: ACTUAL, reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 중단" });
    assert.ok($(".farm-applicant-detail") || panel(), "같은 지원자 화면");
    assert.match(text(), /조기 종료를 기록했어요. 근무 7001 · 변경 8001 · 버전 41/);
    assert.match(text(), /실제 종료: 2026-12-20 14:00:00 \(Asia\/Seoul\)/); assert.match(text(), /최초 기록: 2026-12-20 14:10:00 \(Asia\/Seoul\)/);
    assert.match(text(), /사유: 기상 · 비/);
    assert.ok(detailCalls(fx).length > details, "상세 재조회"); assert.ok(listCalls(fx).length > lists, "명단 재조회"); assert.equal(changed, 1, "공고 집계 재조회");
    assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
  });

  test("확정 버튼 같은 틱 두 번 → POST 1회", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    const b = confirmButton(); await act(async () => { click(b); click(b); }); await settle();
    assert.equal(earlyEndCalls(fx).length, 1);
  });

  test("성공 뒤 상세 재조회 중·실패(500)에도 해당 요청 결과 확인 가능, 같은 내용 재확인은 최초 본문", async () => {
    await openApplicant();
    const refetch = deferred();
    fx.on("POST", EARLY_END_URL(), () => { fx.on("GET", DETAIL_URL(101), refetch.promise); return json(200, receiptBody()); });
    await confirmNow();
    assert.match(text(), /조기 종료를 기록했어요/, "재조회 중 결과 표시");
    refetch.resolve(json(500, {})); await settle();
    assert.ok(byText(container, "button", "다시 조회"), "상세 조회 실패 안내");
    assert.match(text(), /조기 종료를 기록했어요. 근무 7001/, "조회 실패에도 결과 표시");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    await press(button(RETRY));
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
  });

  test("기록 POST 진행 중 선정 조작 영역 비활성(fieldset disabled), 끝나면 해제", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const reply = deferred(); fx.on("POST", EARLY_END_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => earlyEndCalls(fx).length === 1);
    const fieldset = $(".farm-selection-controls");
    assert.ok(fieldset); assert.equal(fieldset.disabled, true, "기록 중 선정 비활성");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal($(".farm-selection-controls").disabled, false);
  });

  test("지원자 목록으로 나갔다 같은 지원자 재진입 → 성공 이력 복구, POST 없음", async () => {
    await openApplicant();
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await confirmNow();
    await press(byText(container, "button", "지원자 목록으로"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /조기 종료를 기록했어요. 근무 7001/); assert.equal(earlyEndCalls(fx).length, 1);
  });
});

describe("미확정·409", () => {
  test("POST 503 → 미확정 안내·재확인 버튼만(새 버튼 없음), 재진입에도 유지 → 최초 본문 재확인 200", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(503, {})); await confirmNow();
    assert.match(text(), /조기 종료 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
    await press(byText(container, "button", "지원자 목록으로")); await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /조기 종료 여부가 아직 확정되지 않았어요/, "재진입 뒤 미확정 복구");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    await press(button(RETRY));
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
    assert.match(text(), /조기 종료를 기록했어요/);
  });

  test("EARLY_END_CONTENT_CONFLICT → 덮어쓰지 않음·최신 상세 안내, '최신 근무 상세 다시 조회'", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(409, { code: "EARLY_END_CONTENT_CONFLICT" })); await confirmNow();
    assert.match(text(), /이미 저장된 조기 종료 내용과 달라요/); assert.match(text(), /HTTP 409/);
    const before = detailCalls(fx).length;
    await press(button("최신 근무 상세 다시 조회"));
    assert.ok(detailCalls(fx).length > before);
  });

  test("EARLY_END_DEADLINE_PASSED → 담당자 문의 안내, 정상 완료 등 다른 POST·자동 재전송 없음", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(409, { code: "EARLY_END_DEADLINE_PASSED" })); await confirmNow();
    assert.match(text(), /24시간의 직접 입력 기한이 지났어요.*담당자에게 문의.*정상 완료로 자동 변경하지 않아요/);
    await settle(30); assert.equal(earlyEndCalls(fx).length, 1);
    assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  });

  test("WORK_NOT_STARTED → 서버 안내, 다시 시도는 최신 상세·새 확인창으로만(입력 초기화)", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(409, { code: "WORK_NOT_STARTED" })); await confirmNow();
    assert.match(text(), /약정 근무 시작 시각부터 조기 종료를 기록할 수 있어요/);
    await settle(30); assert.equal(earlyEndCalls(fx).length, 1, "자동 재전송 없음");
    const before = detailCalls(fx).length;
    await openDialog();
    assert.equal(detailCalls(fx).length, before + 1, "새 확인창 전에 최신 상세");
    assert.equal(timeInput().value, "", "시각 초기화"); assert.equal(reasonSelect().value, "", "사유 초기화"); assert.equal(dateInput().value, "2026-12-20");
  });
});

describe("확인창 포커스·이탈", () => {
  test("열리면 날짜 입력에 포커스, Tab·Shift+Tab 순환에 input·select·textarea 포함(비활성 확정 제외), 배경 inert·배경 포커스 되돌림", async () => {
    await openApplicant(); await openDialog();
    assert.ok(document.activeElement === dateInput(), "첫 포커스: " + where(document.activeElement));
    const seen = []; for (let i = 0; i < 5; i++) { await key("Tab"); seen.push(document.activeElement); }
    assert.ok(seen[0] === timeInput() && seen[1] === reasonSelect() && seen[2] === textarea() && seen[3] === byText(dialog(), "button", "돌아가기") && seen[4] === dateInput(), "Tab 순환: " + seen.map(where).join(" / "));
    await fillAll();
    dateInput().focus(); await key("Tab", true);
    assert.ok(document.activeElement === confirmButton(), "Shift+Tab 첫→마지막(활성 확정)");
    const other = byText(container, "button", "지원자 목록으로");
    assert.ok(other.closest("[inert]"), "배경 inert");
    await act(async () => { other.focus(); }); assert.ok(dialog().contains(document.activeElement));
  });

  for (const method of ["Escape", "돌아가기", "배경 클릭"]) {
    test(method + " → POST·CSRF 없이 닫힘, 호출 버튼으로 포커스, 다시 열 수 있음(잠금 해제)", async () => {
      await openApplicant(); const trigger = button(TRIGGER); trigger.focus();
      await openDialog(); await fillAll();
      if (method === "Escape") { textarea().focus(); await key("Escape"); }
      else if (method === "돌아가기") await press(byText(dialog(), "button", "돌아가기"));
      else await press(dialog().closest(".modal-shade"));
      assert.ok(!dialog());
      assert.ok(document.activeElement === trigger, "호출 버튼 복원. 실제: " + where(document.activeElement));
      assert.equal(earlyEndCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
      await openDialog();
    });
  }

  test("확정 뒤 호출 버튼이 사라지면 같은 조기 종료 패널로 포커스", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const reply = deferred(); fx.on("POST", EARLY_END_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => earlyEndCalls(fx).length === 1);
    assert.ok(document.activeElement === panel(), "조기 종료 패널. 실제: " + where(document.activeElement));
    reply.resolve(json(200, receiptBody())); await settle();
  });

  test("최신 상세 조회 실패(500) → 안내, 잠금 해제되어 다시 준비 가능", async () => {
    await openApplicant(); fx.on("GET", DETAIL_URL(101), json(500, {}));
    await press(button(TRIGGER)); assert.ok(!dialog());
    assert.ok(text().length > 0);
    await openDialog();
  });

  test("최신 상세 조회 중 blur → 늦은 상세가 확인창을 열지 않음, 복귀 뒤 다시 준비 가능", async () => {
    await openApplicant(); const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    await press(button(TRIGGER)); await windowEvent("blur");
    reply.resolve(json(200, selectedDetail())); await settle();
    assert.ok(!dialog());
    await windowEvent("focus"); await openDialog();
  });

  test("확인창 열린 채 blur → 닫힘·POST 없음, 복귀만으로 POST 없음", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    await windowEvent("blur"); assert.ok(!dialog());
    await windowEvent("focus"); await settle(30);
    assert.equal(earlyEndCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
  });

  test("POST 전송 뒤 pagehide → 복귀 시 미확정·같은 내용 재확인만", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const reply = deferred(); fx.on("POST", EARLY_END_URL(), reply.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
    await windowEvent("pagehide"); await windowEvent("pageshow");
    assert.match(text(), /조기 종료 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
  });

  test("CSRF 조회 중 목록으로 나감(언마운트) → POST 없음, 재진입은 미확정 아님", async () => {
    await openApplicant(); await openDialog(); await fillAll();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await act(async () => { click(confirmButton()); }); await settle(4);
    await press(byText(container, "button", "지원자 목록으로"));
    csrf.resolve(json(200, CSRF)); await settle(30);
    assert.equal(earlyEndCalls(fx).length, 0);
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.ok(!/아직 확정되지 않았어요/.test(text())); assert.ok(button(TRIGGER), "새로 준비 가능");
  });
});

describe("계정 변경", () => {
  test("최신 상세 GET 401 → 지원자 정보 숨김·로그인 확인 안내", async () => {
    await openApplicant(); fx.on("GET", DETAIL_URL(101), json(401, {}));
    await press(button(TRIGGER));
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!container.textContent.includes("가상 지원자 1"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
  });

  test("성공 뒤 focus에서 다른 고용주 → 지원자 정보·결과 숨김, 다음 blur·일시 500으로 해제 안 됨", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody())); await confirmNow();
    session = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }; await windowEvent("focus");
    assert.ok(!container.textContent.includes("가상 지원자 1")); assert.ok(!container.textContent.includes("변경 8001"));
    await windowEvent("blur"); session = EMPLOYER; fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
    assert.ok(!container.textContent.includes("변경 8001") && !container.textContent.includes("가상 지원자 1"), "500으로 해제 안 됨");
  });

  test("POST 401 → 지원자 명단 전체가 로그인 확인 안내로 바뀜, 자동 재전송 없음", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(401, {})); await confirmNow();
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!container.textContent.includes("가상 지원자 1"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await settle(30); assert.equal(earlyEndCalls(fx).length, 1);
  });
});

// PR #94 피드백 재검증 보강(검증자, 2026-12-02): 같은 상세의 조회 전환에서 요청 수명·정보 숨김·재확인 본문을 함께 단언한다.
// DOM 객체 비교 실패 시 차이 계산이 메모리를 소모하므로 요소 부재는 불리언으로 단언한다(기대값 동일).
describe("PR #94 피드백 재검증 보강", () => {
  const personal = () => container.textContent.includes("가상 지원자 1") || container.textContent.includes("010-****-5671");
  // 조회·실패 대기 중 이전 개인정보와 선정·연락처 조작이 없는지
  function hiddenInfo(label) {
    assert.ok(!personal(), label + ": 이름·마스킹 번호 없음");
    assert.ok($(".farm-selection-controls") === null, label + ": 선정 영역 없음");
    assert.ok($(".farm-applicant-contact") === null, label + ": 연락처 영역 없음");
  }
  async function postPending() {
    await openApplicant(); await openDialog(); await fillAll();
    const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
    return post;
  }
  test("POST 대기 + 재조회(GET 먼저): 대기 중 개인정보·선정·연락처 숨김, 완료 뒤 복구, 신호·결과 유지", async () => {
    const post = await postPending(); const original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    hiddenInfo("GET 대기"); assert.ok(panel() === original); assert.equal(earlyEndCalls(fx)[0].signal.aborted, false);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(personal(), "새 조회 뒤 복구"); assert.ok(panel() === original);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /조기 종료를 기록했어요/); assert.equal(earlyEndCalls(fx).length, 1);
  });
  test("POST 대기 + 재조회(POST 먼저 완료): 신호 유지·성공 표시, 자동 갱신이 수동 GET을 대체, 늦은 수동 응답 무시", async () => {
    const post = await postPending(); const original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    const auto = deferred(); fx.on("GET", DETAIL_URL(101), auto.promise);
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, false); assert.match(text(), /조기 종료를 기록했어요/);
    hiddenInfo("POST 완료 뒤 GET 대기"); assert.ok(panel() === original);
    get.resolve(json(200, selectedDetail())); await settle();
    hiddenInfo("대체된 수동 GET의 늦은 응답 무시");
    auto.resolve(json(200, selectedDetail(1, { change: earlyEndedChange() }))); await settle();
    assert.ok(personal()); assert.ok(panel() === original); assert.match(text(), /조기 종료를 기록했어요/); assert.equal(earlyEndCalls(fx).length, 1);
  });
  test("POST 대기 + 재조회 500: 오류 안내·정보 숨김·요청 유지 → '다시 조회' 뒤 복구, 같은 POST 결과", async () => {
    const post = await postPending(); const original = panel();
    fx.on("GET", DETAIL_URL(101), json(500, {}));
    await press(byText(container, "button", "상세 새로 조회"));
    hiddenInfo("조회 실패"); assert.ok(byText(container, "button", "다시 조회")); assert.ok(panel() === original);
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, false);
    await press(byText(container, "button", "다시 조회"));
    assert.ok(personal()); assert.ok(panel() === original);
    post.resolve(json(200, receiptBody())); await settle(); assert.match(text(), /조기 종료를 기록했어요/);
  });
  test("미확정 → 재조회 대기 중 재확인 → POST 먼저 완료: 최초 시각·사유·본문 유지, 자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(503, {})); await confirmNow("14:00");
    const first = bodyOf(earlyEndCalls(fx)[0]);
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button("최신 근무 상세 다시 조회"));
    hiddenInfo("미확정 재조회 대기"); assert.ok(button(RETRY)); await settle(30); assert.equal(earlyEndCalls(fx).length, 1, "자동 POST 없음");
    const original = panel(), auto = deferred(); fx.on("GET", DETAIL_URL(101), auto.promise);
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody()));
    await press(button(RETRY));
    assert.deepEqual(bodyOf(earlyEndCalls(fx)[1]), first, "최초 본문 그대로");
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
    assert.match(JSON.stringify(first), /14:00:00\+09:00|05:00:00Z/, "최초 입력 시각(14:00)");
    assert.match(JSON.stringify(first), /WEATHER/, "최초 사유");
    get.resolve(json(200, selectedDetail())); auto.resolve(json(200, selectedDetail(1, { change: earlyEndedChange() }))); await settle();
    assert.ok(panel() === original); assert.match(text(), /조기 종료를 기록했어요/);
  });
  test("재조회 대기 중 실제 상세 이탈 → POST 중단, 늦은 POST·GET 응답 미표시, 재진입 시 미확정", async () => {
    const post = await postPending(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, true); assert.ok(panel() === null);
    post.resolve(json(200, receiptBody())); get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === null); assert.ok(!container.textContent.includes("조기 종료를 기록했어요"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /아직 확정되지 않았어요/); assert.ok(!/조기 종료를 기록했어요/.test(text())); assert.equal(earlyEndCalls(fx).length, 1);
  });
  test("POST 대기 중 재조회 401(세션 변경) → 패널 내림·POST 중단, 늦은 응답 미표시", async () => {
    const post = await postPending();
    fx.on("GET", DETAIL_URL(101), json(401, {})); await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === null); assert.equal(earlyEndCalls(fx)[0].signal.aborted, true); assert.ok(!personal());
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(panel() === null); assert.ok(!container.textContent.includes("조기 종료를 기록했어요"));
  });
  test("재조회 대기 중 pagehide → POST 중단, 늦은 성공 미표시, 복귀 시 미확정·같은 내용 재확인만", async () => {
    const post = await postPending(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    await windowEvent("pagehide");
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, true);
    post.resolve(json(200, receiptBody())); await settle(); await windowEvent("pageshow");
    assert.ok(!/조기 종료를 기록했어요/.test(text())); assert.match(text(), /아직 확정되지 않았어요/);
    assert.ok(button(RETRY)); assert.ok(!button(TRIGGER)); assert.equal(earlyEndCalls(fx).length, 1);
    get.resolve(json(200, selectedDetail())); await settle();
  });
  // 기존 지원자 화면 기대값("조회·세션 확인 대기 중 실제 상세 영역 없음")을 조기 종료 진행 중 흐름에서도 확인한다.
  test("POST 대기 중 재조회: 실제 상세 영역(.farm-applicant-detail)은 없고 패널만 같은 DOM으로 유지", async () => {
    const post = await postPending(); const original = panel(), host = $(".farm-applicant-detail-host"), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === original, "패널 같은 DOM");
    assert.ok(host && $(".farm-applicant-detail-host") === host, "요청 수명용 컨테이너 유지");
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, false, "상세 숨김이 POST를 중단하지 않음");
    const area = $(".farm-applicant-detail");
    assert.ok(area === null, "조회 대기 중 실제 상세 영역 없음: " + (area?.textContent ?? "").replace(panel()?.textContent ?? "", "").slice(0, 80));
    get.resolve(json(200, selectedDetail())); post.resolve(json(200, receiptBody())); await settle();
    assert.ok(panel() === original, "상세 복구 후에도 같은 패널 유지");
    assert.ok($(".farm-applicant-detail"), "새 조회 완료 후 실제 상세 복구");
    assert.match(text(), /조기 종료를 기록했어요/);
  });
});

// E-1·E-2 재검증 보강(검증자, 2026-12-02): 바깥 컨테이너 분리 뒤 실제 상세·조작 영역·약정 부재를 요청 수명·포커스와 함께 단언한다.
// 요소 부재는 불리언으로 단언한다(DOM 객체 비교 실패 시 메모리 오류 방지, 기대값 동일). 포커스·DOM은 jsdom 결과다.
describe("PR #94 E-1·E-2 재검증 보강", () => {
  const personal = () => container.textContent.includes("가상 지원자 1") || container.textContent.includes("010-****-5671");
  const host = () => $(".farm-applicant-detail-host");
  function noDetail(label) {
    assert.ok($(".farm-applicant-detail") === null, label + ": 실제 상세 영역 없음");
    assert.ok($(".farm-applicant-detail-controls") === null, label + ": 조작 영역 없음");
    assert.ok($(".farm-selection-controls") === null && $(".farm-applicant-contact") === null, label + ": 선정·연락처 없음");
    assert.ok(!personal(), label + ": 이름·마스킹 번호 없음");
    assert.ok(!container.textContent.includes("확정 당시 약정 조건"), label + ": 약정 없음");
  }
  async function postPending() {
    await openApplicant(); await openDialog(); await fillAll();
    const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => earlyEndCalls(fx).length === 1);
    return post;
  }
  test("POST 대기 + 재조회 대기·일시 500: 실제 상세·조작·약정 없음, 바깥 컨테이너·패널 같은 DOM, 신호 유지 → '다시 조회' 뒤 복구·성공", async () => {
    const post = await postPending(); const outer = host(), original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    noDetail("GET 대기"); assert.ok(host() === outer && panel() === original);
    get.resolve(json(500, {})); await settle();
    noDetail("GET 500"); assert.ok(byText(container, "button", "다시 조회")); assert.ok(host() === outer && panel() === original);
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, false);
    await press(byText(container, "button", "다시 조회"));
    assert.ok($(".farm-applicant-detail") && personal(), "새 조회 완료 뒤 복구");
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(panel() === original); assert.match(text(), /조기 종료를 기록했어요/); assert.equal(earlyEndCalls(fx).length, 1);
  });
  test("미확정 → 재조회 대기(GET 먼저 완료) 중 재확인: 대기 중 실제 상세 없음, 최초 본문 유지, 자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", EARLY_END_URL(), json(503, {})); await confirmNow("14:00");
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button("최신 근무 상세 다시 조회"));
    noDetail("미확정 재조회 대기"); const original = panel();
    const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
    await press(button(RETRY)); await waitFor(() => earlyEndCalls(fx).length === 2);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok($(".farm-applicant-detail") && panel() === original); assert.equal(earlyEndCalls(fx)[1].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body); assert.match(text(), /조기 종료를 기록했어요/);
    await settle(30); assert.equal(earlyEndCalls(fx).length, 2, "자동 POST 없음");
  });
  test("성공 뒤 자동 재조회 대기 중 실제 상세 없음·결과 패널 포커스 유지 → 완료 뒤 상세 복구, 포커스 유지", async () => {
    const post = await postPending(); const original = panel(), outer = host();
    assert.ok(document.activeElement === original, "전송 중 패널 포커스");
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    post.resolve(json(200, receiptBody())); await settle();
    noDetail("자동 재조회 대기"); assert.ok(panel() === original && host() === outer);
    assert.ok(document.activeElement === original, "대기 중 패널 포커스: " + where(document.activeElement));
    get.resolve(json(200, selectedDetail(1, { change: earlyEndedChange() }))); await settle();
    assert.ok($(".farm-applicant-detail") && personal()); assert.ok(document.activeElement === original, "완료 뒤 패널 포커스: " + where(document.activeElement));
  });
  test("상세 재조회 401(세션 변경) → 개인정보·실제 상세·패널 없음, 자동 상세 재조회로 되살아나지 않음", async () => {
    await openApplicant();
    fx.on("GET", DETAIL_URL(101), json(401, {})); await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === null); assert.ok($(".farm-applicant-detail") === null); assert.ok(!personal());
    const calls = detailCalls(fx).length; await settle(30);
    assert.equal(detailCalls(fx).length, calls, "세션 확인 전 자동 상세 GET 없음");
    assert.ok($(".farm-applicant-detail") === null && !personal(), "세션 확인 전 복구되지 않음");
  });
});
