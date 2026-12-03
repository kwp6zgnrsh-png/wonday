// FarmApplicantCancellation.tsx(지원자 상세의 개인별 근무 취소 버튼·사유 확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 실제 연결과 같이 FarmApplicants(명단 → 지원자 상세)에 선정 훅과 개인별 취소 훅을 넘겨 그린다.
// 실제 브라우저의 포커스·inert·탭 전환, 실제 서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { DETAIL_URL, LIST_URL, POSTING, SCHEDULE, WORK_DATE, detail, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { ASSIGNMENT, CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, ME_URL, bodyOf, cancelCalls, cancelledChange, flow, receiptBody, selectedDetail } from "./farm-work-cancellation-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicants } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicants.tsx");
const { useFarmWorkCancellation } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCancellation.ts");
const { useFarmSelection } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSelection.ts");

let fx, clock, logs, root, container, session, visibility, checks, changed, detailBody, generation;
function Harness({ memberId, generation }) {
  const selection = useFarmSelection(memberId), cancellation = useFarmWorkCancellation(memberId);
  if (memberId === null) return null;
  return h(FarmApplicants, { key: generation, memberId, postingId: POSTING, scheduleId: SCHEDULE, workDate: WORK_DATE, onBack: () => {}, onCheckSession: () => checks++,
    selectionActions: selection, workCancellationActions: cancellation, onSelectionChanged: () => changed++ });
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const panel = () => $('[aria-label="개인별 확정 근무 취소"]');
const text = () => panel()?.textContent ?? "";
const dialog = () => $('[role=dialog][aria-label="개인별 근무 취소 확인"]');
const TRIGGER = "이 근로자 근무 취소";
const button = label => panel() && byText(panel(), "button", label);
const confirmButton = () => dialog()?.querySelector("button.primary");
const reasonSelect = () => dialog()?.querySelectorAll("select")[0];
const weatherSelect = () => dialog()?.querySelectorAll("select")[1];
const textarea = () => dialog()?.querySelector("textarea");
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function typeDetail(value) { await act(async () => { setInput(textarea(), value); }); await settle(2); }
async function fillWeather(detailText = "강수로 작업 불가") { await choose(reasonSelect(), "WEATHER"); await choose(weatherSelect(), "RAIN"); if (detailText !== null) await typeDetail(detailText); }
async function openApplicant() { await render(); await press(byText(container, ".farm-management-applicant", "가상 지원자 1")); assert.ok($(".farm-applicant-detail"), "지원자 상세"); }
async function openDialog() { await press(button(TRIGGER)); assert.ok(dialog(), "확인창: " + text().slice(0, 200)); }
async function confirmNow() { await openDialog(); await fillWeather(); await press(confirmButton()); }
async function key(value, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: value, shiftKey, bubbles: true, cancelable: true })); }); await settle(); }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const csrfCalls = () => fx.calls.filter(c => c.url === CSRF_URL);
const where = el => el === document.body ? "body" : (el?.tagName ?? "null") + " " + (el?.textContent ?? "").slice(0, 30);

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole();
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
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 사유·결과·토큰 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  assert.equal(document.querySelector("[inert]"), null, "inert 잔존 없음");
});

describe("PR #93: 상세 재조회와 취소 요청 수명", () => {
  test("취소 POST 대기 중 같은 상세 재조회 → GET이 먼저 끝나도 요청·패널 유지", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    const original = panel(), call = cancelCalls(fx)[0], get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === original, "조회 중 같은 패널 DOM 유지");
    assert.equal($(".farm-applicant-detail"), null, "조회 대기 중 실제 상세 영역 없음");
    assert.ok($(".farm-applicant-detail-host"), "요청 수명용 바깥 컨테이너는 유지");
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === original, "조회 완료 뒤 같은 패널 DOM 유지");
    assert.equal(call.signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /취소를 완료했어요/); assert.equal(cancelCalls(fx).length, 1);
  });
  test("미확정 → 상세 GET 대기 중 재확인 → GET 먼저 완료 → POST 응답 반영", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(503, {})); await confirmNow();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button("최신 근무 상세 다시 조회"));
    const original = panel(), post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await press(button("같은 내용으로 취소 결과 확인"));
    await waitFor(() => cancelCalls(fx).length === 2);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === original); assert.equal(cancelCalls(fx)[1].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /취소를 완료했어요/);
    assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
  });
  test("성공 후 자동 상세 갱신 중 재확인 → GET 완료가 후속 POST를 취소하지 않음", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const first = deferred(); fx.on("POST", CANCEL_URL(), first.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => cancelCalls(fx).length === 1);
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    first.resolve(json(200, receiptBody())); await settle();
    assert.ok(button("같은 내용으로 취소 결과 확인"));
    const retry = deferred(); fx.on("POST", CANCEL_URL(), retry.promise);
    await press(button("같은 내용으로 취소 결과 확인")); await waitFor(() => cancelCalls(fx).length === 2);
    get.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle();
    assert.equal(cancelCalls(fx)[1].signal.aborted, false);
    retry.resolve(json(200, receiptBody())); await settle(); assert.match(text(), /변경 8001/);
  });
  test("실제 지원자 상세 이탈은 진행 중 POST를 중단하고 늦은 결과를 표시하지 않음", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => cancelCalls(fx).length === 1);
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(cancelCalls(fx)[0].signal.aborted, true); assert.equal(panel(), null);
    post.resolve(json(200, receiptBody())); await settle(); assert.equal(panel(), null);
  });
  test("선행 미확정의 재확인 403·같은 고용주 → 상세·최초 본문 보존, 명시적 재확인 성공", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(503, {})); await confirmNow();
    fx.on("POST", CANCEL_URL(), json(403, {})); await press(button("같은 내용으로 취소 결과 확인"));
    assert.ok($(".farm-applicant-detail")); assert.ok(button("같은 내용으로 취소 결과 확인")); assert.ok(!button(TRIGGER));
    assert.match(text(), /취소 여부가 아직 확정되지 않았어요/); assert.equal(checks, 0);
    await settle(30); assert.equal(cancelCalls(fx).length, 2);
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await press(button("같은 내용으로 취소 결과 확인"));
    assert.match(text(), /취소를 완료했어요/);
    assert.equal(cancelCalls(fx)[2].init.body, cancelCalls(fx)[0].init.body);
  });
  test("POST 403 뒤 같은 고용주면 상세·선택 유지, 확인창에 사유 복구·자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(403, {})); await confirmNow();
    assert.ok($(".farm-applicant-detail")); assert.match(container.textContent, /가상 지원자 1/);
    assert.match(text(), /보안 확인 또는 요청 권한/); assert.equal(checks, 0);
    await settle(30); assert.equal(cancelCalls(fx).length, 1);
    await openDialog();
    assert.equal(reasonSelect().value, "WEATHER"); assert.equal(weatherSelect().value, "RAIN"); assert.equal(textarea().value, "강수로 작업 불가");
    assert.equal(cancelCalls(fx).length, 1, "확인창 복구만으로 전송하지 않음");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await press(confirmButton());
    assert.match(text(), /취소를 완료했어요/);
  });
});

describe("버튼·최신 상세·확인창", () => {
  test("선정·확정 근무 지원자 상세에 '개인별 근무 취소'와 버튼, 대기 지원자에게는 패널 없음, 진입만으로 CSRF·POST 없음", async () => {
    await openApplicant();
    assert.ok(button(TRIGGER)); assert.equal(csrfCalls().length, 0); assert.equal(cancelCalls(fx).length, 0);
    await press(byText(container, "button", "지원자 목록으로"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 2"));
    assert.ok(!panel(), "대기 지원자는 취소 패널 없음");
  });

  test("버튼 → 최신 상세 GET(/me 전후) → 확인창: 이름·근무일·약정 시각·약정 일급 150,000원(최신 모집 일급 120,000원 아님), CSRF·POST 없음", async () => {
    await openApplicant();
    const before = detailCalls(fx).length;
    await openDialog();
    assert.equal(detailCalls(fx).length, before + 1, "클릭 때 최신 상세 다시 조회");
    const t = dialog().textContent;
    assert.match(t, /가상 지원자 1님의 2026-12-20 근무를 취소할까요/);
    assert.match(t, /약정 일급: 150,000원/); assert.ok(!t.includes("120,000원"), "최신 모집 조건 일급 표시 안 함");
    assert.match(t, /약정 근무: .*7:00.*~.*4:00/);
    assert.match(t, /다른 근로자와 모집 상태는 변경하지 않아요/);
    assert.equal(reasonSelect().value, ""); assert.equal(weatherSelect(), undefined); assert.equal(confirmButton().disabled, true);
    assert.equal(csrfCalls().length, 0); assert.equal(cancelCalls(fx).length, 0);
  });

  test("최신 상세 조회 중 같은 호출 버튼 유지·비활성, 다른 근무로 바뀌었거나 이미 취소·완료·조기 종료면 확인창 없이 안내·재조회", async () => {
    await openApplicant();
    const trigger = button(TRIGGER);
    const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    await press(trigger);
    assert.ok(button(TRIGGER) === trigger); assert.equal(trigger.disabled, true);
    // 실제처럼 이후 재조회도 바뀐 상태를 돌려준다. 패널은 onChanged로 상세를 다시 불러오며 다시 마운트되므로
    // '근무 상태가 변경됐어요' 문구는 재조회가 끝나면 사라지고, 화면은 최신 상세 상태를 보여 준다(OBSERVATIONS O-2).
    const cases = [
      [selectedDetail(1, { change: cancelledChange() }), /현재 저장된 취소 기록/],
      [selectedDetail(1, { completedAt: "2026-12-20T09:00:00Z" }), /완료된 근무는 취소할 수 없어요/],
      [selectedDetail(1, { assignmentId: 7999 }), "other"],
    ];
    let first = true;
    for (const [latest, shown] of cases) {
      if (!first) {
        detailBody = () => selectedDetail(); await press(byText(container, "button", "상세 새로 조회"));
        assert.ok(button(TRIGGER), "정상 확정 근무로 돌아온 상세");
      }
      const changedBefore = changed;
      detailBody = () => latest; // 클릭 뒤 재조회도 바뀐 상태
      if (first) reply.resolve(json(200, latest)); else await press(button(TRIGGER));
      await settle(30);
      assert.ok(!dialog(), "확인창 없음");
      assert.ok(changed > changedBefore, "명단·공고 집계 재조회 요청");
      if (shown === "other") {
        // 다른 확정 근무(7999)로 바뀐 경우: 이전 근무(7001)로는 아무것도 보내지 않았고, 새 근무는 다시 확인창을 거쳐야 한다.
        assert.ok(!dialog(), "확인창 없음");
      } else {
        if (shown) assert.match(text(), shown, "최신 상세 상태 표시");
        assert.ok(!button(TRIGGER), "바뀐 근무에는 새 취소 버튼 없음");
      }
      first = false;
    }
    assert.equal(cancelCalls(fx).length, 0);
  });

  for (const [name, assignmentExtra, message] of [["완료", { completedAt: "2026-12-20T09:00:00Z" }, /완료된 근무는 취소할 수 없어요/],
    ["조기 종료", { change: cancelledChange({ changeType: "EARLY_ENDED" }) }, /조기 종료된 근무는 시작 전 취소할 수 없어요/]]) {
    test(name + " 근무는 새 취소 버튼 없음·안내", async () => {
      detailBody = () => selectedDetail(1, assignmentExtra); await openApplicant();
      assert.ok(!button(TRIGGER)); assert.match(text(), message);
    });
  }

  test("이미 취소된 근무: 현재 저장된 취소 기록만 표시, 새 POST 버튼 없음(조회용 POST 없음)", async () => {
    detailBody = () => selectedDetail(1, { change: cancelledChange({ reasonDetail: "기존 설명" }) }); await openApplicant();
    assert.match(text(), /현재 저장된 취소 기록/); assert.match(text(), /기존 설명/);
    assert.ok(!button(TRIGGER)); assert.ok(!button("같은 내용으로 취소 결과 확인"));
    assert.equal(cancelCalls(fx).length, 0);
  });

  test("사유: WEATHER는 세부 필수, 사유 변경 시 세부 초기화, 설명은 정리 후 코드 포인트 500(이모지) 허용·501 차단, maxlength 없음", async () => {
    await openApplicant(); await openDialog();
    await choose(reasonSelect(), "WEATHER"); assert.equal(confirmButton().disabled, true);
    await choose(weatherSelect(), "HEAT"); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "FARM_CIRCUMSTANCES"); assert.equal(weatherSelect(), undefined); assert.equal(confirmButton().disabled, false);
    await choose(reasonSelect(), "WEATHER"); assert.equal(weatherSelect().value, ""); assert.equal(confirmButton().disabled, true);
    await choose(reasonSelect(), "OTHER");
    assert.equal(textarea().hasAttribute("maxlength"), false);
    await typeDetail(" 　" + "🌧".repeat(500) + "\n"); assert.match(dialog().textContent, /500\/500자/); assert.equal(confirmButton().disabled, false);
    await typeDetail("🌧".repeat(501)); assert.match(dialog().textContent, /501\/500자/); assert.equal(confirmButton().disabled, true);
    assert.equal(textarea().getAttribute("aria-invalid"), "true");
  });
});

describe("확정·결과·재조회", () => {
  test("확정 → /me·CSRF·/me·POST·/me, 사유 3필드만 → 같은 상세에 결과, 상세·명단·공고 집계 재조회, 다른 근로자·모집 상태 유지 문구", async () => {
    await openApplicant(); await openDialog(); await fillWeather("  강수로 작업 불가 ");
    const mark = fx.calls.length, details = detailCalls(fx).length, lists = listCalls(fx).length;
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(confirmButton());
    assert.deepEqual(flow({ calls: fx.calls.slice(mark) }).slice(0, 5), ["me", "csrf", "me", "POST", "me"]);
    assert.deepEqual(bodyOf(cancelCalls(fx)[0]), { reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가" });
    assert.ok($(".farm-applicant-detail") || panel(), "같은 지원자 화면");
    assert.match(text(), /취소를 완료했어요. 근무 7001 · 변경 8001 · 버전 41/); assert.match(text(), /취소 사유: 기상 · 비/);
    assert.match(text(), /다른 근로자와 모집 상태는 유지돼요/);
    assert.ok(detailCalls(fx).length > details, "상세 재조회"); assert.ok(listCalls(fx).length > lists, "명단 재조회"); assert.equal(changed, 1, "공고 집계 재조회");
    assert.ok(!button(TRIGGER)); assert.ok(button("같은 내용으로 취소 결과 확인"));
  });

  test("확정 버튼 같은 틱 두 번 → POST 1회", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    const b = confirmButton(); await act(async () => { click(b); click(b); }); await settle();
    assert.equal(cancelCalls(fx).length, 1);
  });

  test("성공 뒤 상세 재조회 중·실패(500)에도 해당 요청 성공 결과 확인 가능, 같은 내용 재확인 경로 유지", async () => {
    await openApplicant();
    const refetch = deferred();
    fx.on("POST", CANCEL_URL(), () => { fx.on("GET", DETAIL_URL(101), refetch.promise); return json(200, receiptBody()); });
    await confirmNow();
    assert.ok($('[role=status]')?.textContent.includes("지원자 상세를 불러오고 있어요") || text(), "재조회 중");
    assert.match(text(), /취소를 완료했어요/, "재조회 중 결과 표시");
    refetch.resolve(json(500, {})); await settle();
    assert.ok(byText(container, "button", "다시 조회"), "상세 조회 실패 안내");
    assert.match(text(), /취소를 완료했어요. 근무 7001/, "조회 실패에도 결과 표시");
    assert.ok(button("같은 내용으로 취소 결과 확인"));
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(button("같은 내용으로 취소 결과 확인"));
    assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
  });

  test("취소 POST 진행 중 선정 조작 영역 비활성(fieldset disabled), 끝나면 해제", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    const fieldset = $(".farm-selection-controls");
    assert.ok(fieldset); assert.equal(fieldset.disabled, true, "취소 중 선정 비활성");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal($(".farm-selection-controls").disabled, false);
  });

  test("지원자 목록으로 나갔다 같은 지원자 재진입 → 성공 이력 복구, POST 없음", async () => {
    await openApplicant();
    fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await confirmNow();
    await press(byText(container, "button", "지원자 목록으로"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /취소를 완료했어요. 근무 7001/); assert.equal(cancelCalls(fx).length, 1);
  });
});

describe("미확정·409", () => {
  test("POST 503 → 미확정 안내·'같은 내용으로 취소 결과 확인'만(새 버튼 없음), 재진입에도 유지 → 같은 본문 재확인 200", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(503, {})); await confirmNow();
    assert.match(text(), /취소 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER));
    await press(byText(container, "button", "지원자 목록으로")); await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /취소 여부가 아직 확정되지 않았어요/, "재진입 뒤 미확정 복구");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(button("같은 내용으로 취소 결과 확인"));
    assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
    assert.match(text(), /취소를 완료했어요/);
  });

  test("CANCELLATION_REASON_CONFLICT → 최신 취소 기록 확인·사유 보완 안내, '최신 근무 상세 다시 조회'", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(409, { code: "CANCELLATION_REASON_CONFLICT" })); await confirmNow();
    assert.match(text(), /최신 취소 기록을 확인해 주세요/); assert.match(text(), /HTTP 409/);
    const before = detailCalls(fx).length;
    await press(button("최신 근무 상세 다시 조회"));
    assert.ok(detailCalls(fx).length > before);
  });

  test("WORK_ALREADY_STARTED(단말 시계 2099년이어도 버튼 사용 가능) → 서버 안내, 다시 시도는 최신 상세·새 확인창으로만", async () => {
    const realNow = Date.now; Date.now = () => Date.parse("2099-01-01T00:00:00Z");
    try {
      await openApplicant(); assert.equal(button(TRIGGER).disabled, false);
      fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_ALREADY_STARTED" })); await confirmNow();
      assert.match(text(), /약정 시작 시각에 도달해 새로 취소할 수 없어요/);
      await settle(30); assert.equal(cancelCalls(fx).length, 1, "자동 재전송 없음");
      const before = detailCalls(fx).length;
      await openDialog();
      assert.equal(detailCalls(fx).length, before + 1, "새 확인창 전에 최신 상세");
      assert.equal(reasonSelect().value, "", "사유 초기화");
    } finally { Date.now = realNow; }
  });
});

describe("확인창 포커스·이탈", () => {
  test("열리면 사유 select에 포커스, Tab·Shift+Tab 순환에 select·textarea 포함(비활성 확정 제외), 배경 inert·배경 포커스 되돌림", async () => {
    await openApplicant(); await openDialog();
    assert.ok(document.activeElement === reasonSelect(), "첫 포커스: " + where(document.activeElement));
    const seen = []; for (let i = 0; i < 3; i++) { await key("Tab"); seen.push(document.activeElement); }
    assert.deepEqual(seen, [textarea(), byText(dialog(), "button", "돌아가기"), reasonSelect()]);
    await choose(reasonSelect(), "WEATHER"); await choose(weatherSelect(), "WIND");
    reasonSelect().focus(); await key("Tab", true);
    assert.ok(document.activeElement === confirmButton(), "Shift+Tab 첫→마지막(활성 확정)");
    const other = byText(container, "button", "지원자 목록으로");
    assert.ok(other.closest("[inert]"), "배경 inert");
    await act(async () => { other.focus(); }); assert.ok(dialog().contains(document.activeElement));
  });

  for (const method of ["Escape", "돌아가기", "배경 클릭"]) {
    test(method + " → POST·CSRF 없이 닫힘, 호출 버튼으로 포커스, 다시 열 수 있음(잠금 해제)", async () => {
      await openApplicant(); const trigger = button(TRIGGER); trigger.focus();
      await openDialog(); await fillWeather();
      if (method === "Escape") { textarea().focus(); await key("Escape"); }
      else if (method === "돌아가기") await press(byText(dialog(), "button", "돌아가기"));
      else await press(dialog().closest(".modal-shade"));
      assert.ok(!dialog());
      assert.ok(document.activeElement === trigger, "호출 버튼 복원. 실제: " + where(document.activeElement));
      assert.equal(cancelCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
      await openDialog();
    });
  }

  test("확정 뒤 호출 버튼이 사라지면 같은 취소 패널로 포커스", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await act(async () => { click(confirmButton()); });
    await waitFor(() => cancelCalls(fx).length === 1);
    assert.ok(document.activeElement === panel(), "취소 패널. 실제: " + where(document.activeElement));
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
    await openApplicant(); await openDialog(); await fillWeather();
    await windowEvent("blur"); assert.ok(!dialog());
    await windowEvent("focus"); await settle(30);
    assert.equal(cancelCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
  });

  test("POST 전송 뒤 pagehide → 복귀 시 미확정·같은 내용 재확인만", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => cancelCalls(fx).length === 1);
    await windowEvent("pagehide"); await windowEvent("pageshow");
    assert.match(text(), /취소 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER)); assert.ok(button("같은 내용으로 취소 결과 확인"));
  });

  test("CSRF 조회 중 목록으로 나감(언마운트) → POST 없음, 재진입은 미확정 아님", async () => {
    await openApplicant(); await openDialog(); await fillWeather();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await act(async () => { click(confirmButton()); }); await settle(4);
    await press(byText(container, "button", "지원자 목록으로"));
    csrf.resolve(json(200, CSRF)); await settle(30);
    assert.equal(cancelCalls(fx).length, 0);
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
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await confirmNow();
    session = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }; await windowEvent("focus");
    assert.ok(!container.textContent.includes("가상 지원자 1")); assert.ok(!container.textContent.includes("변경 8001"));
    await windowEvent("blur"); session = EMPLOYER; fx.on("GET", ME_URL, json(500, {})); await windowEvent("focus");
    assert.ok(!container.textContent.includes("변경 8001"), "500으로 해제 안 됨");
  });

  test("POST 401 → 지원자 명단 전체가 로그인 확인 안내로 바뀜, 자동 재전송 없음", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(401, {})); await confirmNow();
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!container.textContent.includes("가상 지원자 1"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await settle(30); assert.equal(cancelCalls(fx).length, 1);
  });
});

// 검증자 보강(PR #93 피드백 재검증, 2026-12-02): 완료 순서 반대, 조회 중·오류 시 개인정보 숨김, 상세 인증 차단 시 중단,
// 403 뒤 보안 정보 재조회·선택 유지, /me 500·403 분기.
describe("PR #93 재검증 보강", () => {
  const personal = () => container.textContent.includes("가상 지원자 1") || container.textContent.includes("010-****-5671");
  async function postPending() {
    await openApplicant(); await openDialog(); await fillWeather();
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => cancelCalls(fx).length === 1);
    return post;
  }
  test("POST 대기 중 상세 재조회 → POST 먼저 완료 → GET 완료: 신호 유지·성공 표시·같은 패널 DOM", async () => {
    const post = await postPending(); const original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(cancelCalls(fx)[0].signal.aborted, false); assert.match(text(), /취소를 완료했어요/);
    get.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle();
    assert.ok(panel() === original, "같은 패널 DOM"); assert.match(text(), /취소를 완료했어요|변경 8001/);
    assert.equal(cancelCalls(fx).length, 1);
  });
  test("재조회 대기 중: 이름·마스킹 번호·선택·연락처 숨김, 새 확인창은 열 수 없음", async () => {
    await openApplicant(); assert.ok(personal(), "조회 완료 시 표시");
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(!personal(), "조회 중 이전 개인정보 숨김");
    assert.equal($(".farm-applicant-detail"), null, "진행 요청 없는 조회에서도 상세 영역 없음");
    assert.equal($(".farm-selection-controls"), null, "선정 영역 숨김"); // 진행 요청이 없으면 패널 컴포넌트는 자료 없이 아무것도 그리지 않는다
    const trigger = button(TRIGGER); if (trigger && !trigger.disabled) { await press(trigger); }
    assert.equal(dialog(), null, "자료 없는 상태에서 확인창 열지 않음");
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(personal());
  });
  test("재조회 500: 오류 안내·개인정보 숨김, 패널과 이전 성공 결과 유지", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await confirmNow();
    assert.match(text(), /취소를 완료했어요/); const original = panel();
    fx.on("GET", DETAIL_URL(101), json(500, {})); await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(!personal()); assert.equal($(".farm-applicant-detail"), null, "조회 실패에도 상세 영역 없음");
    assert.ok(panel() === original); assert.match(text(), /취소를 완료했어요|변경 8001/);
  });
  test("POST 대기 중 상세 재조회가 401(세션 변경) → 패널 내림·POST 중단, 늦은 응답 미표시", async () => {
    const post = await postPending();
    fx.on("GET", DETAIL_URL(101), json(401, {})); await press(byText(container, "button", "상세 새로 조회"));
    assert.equal(panel(), null); assert.equal(cancelCalls(fx)[0].signal.aborted, true);
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(panel(), null); assert.ok(!container.textContent.includes("취소를 완료했어요"));
  });
  test("403·같은 고용주 → 선택 영역 유지, 다시 확인 시 CSRF 새로 조회 후 전송", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(403, {})); await confirmNow();
    assert.ok($(".farm-selection-controls"), "선정 영역 유지"); assert.ok(personal());
    const before = csrfCalls().length;
    await openDialog(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await press(confirmButton());
    assert.ok(csrfCalls().length > before, "새 CSRF 조회"); assert.equal(cancelCalls(fx).length, 2);
    assert.deepEqual(bodyOf(cancelCalls(fx)[1]), bodyOf(cancelCalls(fx)[0]), "복구된 사유·설명으로 전송");
  });
  test("403 뒤 /me 500 → 회원 변경으로 단정하지 않음: 상세 유지, 재인증 요청 없음, 자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), () => { fx.on("GET", ME_URL, json(500, {})); return json(403, {}); }); await confirmNow();
    assert.ok($(".farm-applicant-detail")); assert.ok(personal()); assert.match(text(), /로그인 상태를 확인하지 못했어요/);
    assert.equal(checks, 0); await settle(30); assert.equal(cancelCalls(fx).length, 1);
  });
  for (const [name, who] of [["근로자", { id: 1001, name: "가상 근로자", role: "WORKER", nationalityType: "DOMESTIC" }], ["같은 ID 근로자 역할", { ...EMPLOYER, role: "WORKER", nationalityType: "DOMESTIC" }]]) {
    test("403 뒤 /me " + name + " → 지원자 상세·패널 숨김", async () => {
      await openApplicant(); fx.on("POST", CANCEL_URL(), () => { session = who; return json(403, {}); }); await confirmNow();
      assert.equal($(".farm-applicant-detail"), null); assert.equal(panel(), null); assert.ok(!personal());
      await settle(30); assert.equal(cancelCalls(fx).length, 1);
    });
  }
  test("403 뒤 /me 403(회원 조회 권한 거절) → 정보 숨김", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), () => { fx.on("GET", ME_URL, json(403, {})); return json(403, {}); }); await confirmNow();
    assert.equal($(".farm-applicant-detail"), null); assert.ok(!personal());
  });
});

// R-1·R-2 재검증 보강(검증자, 2026-12-02): 바깥 컨테이너·실제 상세 영역 분리 뒤 요청 수명과 정보 보호를 한 흐름에서 동시에 단언한다.
describe("PR #93 R-1·R-2 재검증 보강", () => {
  const personal = () => container.textContent.includes("가상 지원자 1") || container.textContent.includes("010-****-5671");
  const host = () => $(".farm-applicant-detail-host");
  // 조회·실패 대기 중 실제 상세와 조작 영역(선정·연락처·새로 조회)이 모두 없는지
  function hidden(label) {
    // DOM 객체 비교 실패 시 차이 계산이 메모리를 소모하므로 불리언으로 단언한다(기대값 동일).
    assert.ok($(".farm-applicant-detail") === null, label + ": 실제 상세 영역 없음");
    assert.ok($(".farm-applicant-detail-controls") === null, label + ": 조작 영역 없음");
    assert.ok($(".farm-selection-controls") === null, label + ": 선정 영역 없음");
    assert.ok($(".farm-applicant-contact") === null, label + ": 연락처 영역 없음");
    assert.ok(!personal(), label + ": 이름·마스킹 번호 없음");
  }
  async function postPending() {
    await openApplicant(); await openDialog(); await fillWeather();
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await act(async () => { click(confirmButton()); }); await waitFor(() => cancelCalls(fx).length === 1);
    return post;
  }
  test("POST 대기 + 재조회(GET 먼저): 대기 중 실제 상세·조작 영역 없음, 바깥 컨테이너·패널 같은 DOM, 완료 뒤 복구·성공", async () => {
    const post = await postPending(); const outer = host(), original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    hidden("GET 대기"); assert.ok(host() === outer, "바깥 컨테이너 같은 DOM"); assert.ok(panel() === original, "패널 같은 DOM");
    assert.equal(cancelCalls(fx)[0].signal.aborted, false);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok($(".farm-applicant-detail") && personal(), "새 조회 뒤 상세 복구"); assert.ok($(".farm-applicant-contact"), "연락처 영역 복구");
    assert.ok(host() === outer && panel() === original);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /취소를 완료했어요/); assert.equal(cancelCalls(fx).length, 1);
  });
  test("POST 대기 + 재조회(POST 먼저 완료): GET 대기 중에도 실제 상세 없음·성공 결과 표시", async () => {
    const post = await postPending(); const original = panel(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    // 성공은 상세 자동 갱신을 새로 시작해 앞선 수동 GET을 대체한다. 그 GET도 대기시켜 대기 구간을 관찰한다.
    const auto = deferred(); fx.on("GET", DETAIL_URL(101), auto.promise);
    post.resolve(json(200, receiptBody())); await settle();
    hidden("POST 완료 뒤 GET 대기"); assert.match(text(), /취소를 완료했어요/); assert.ok(panel() === original);
    assert.equal(detailCalls(fx).at(-2).signal.aborted, true, "대체된 수동 GET 중단");
    get.resolve(json(200, selectedDetail())); await settle();
    hidden("대체된 수동 GET의 늦은 응답 무시");
    auto.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle();
    assert.ok($(".farm-applicant-detail") && personal()); assert.equal(cancelCalls(fx).length, 1);
  });
  test("POST 대기 + 재조회 500: 오류 안내·정보 숨김·요청 유지 → '다시 조회' 성공 뒤 상세 복구, 같은 POST 결과 반영", async () => {
    const post = await postPending(); const original = panel();
    fx.on("GET", DETAIL_URL(101), json(500, {}));
    await press(byText(container, "button", "상세 새로 조회"));
    hidden("조회 실패"); assert.ok(byText(container, "button", "다시 조회"), "일시 오류 안내");
    assert.ok(panel() === original); assert.equal(cancelCalls(fx)[0].signal.aborted, false);
    await press(byText(container, "button", "다시 조회"));
    assert.ok($(".farm-applicant-detail") && personal(), "재조회 성공 뒤 복구"); assert.ok(panel() === original);
    post.resolve(json(200, receiptBody())); await settle();
    assert.match(text(), /취소를 완료했어요/); assert.equal(cancelCalls(fx).length, 1);
  });
  test("미확정 → 재조회 대기 중 실제 상세 없음·재확인 경로 유지 → 재확인 본문 = 최초 본문, 자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", CANCEL_URL(), json(503, {})); await confirmNow();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button("최신 근무 상세 다시 조회"));
    hidden("미확정 재조회 대기"); assert.match(text(), /아직 확정되지 않았어요/); assert.ok(button("같은 내용으로 취소 결과 확인"));
    await settle(30); assert.equal(cancelCalls(fx).length, 1, "자동 POST 없음");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(button("같은 내용으로 취소 결과 확인"));
    assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
    get.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle();
    assert.ok($(".farm-applicant-detail")); assert.match(text(), /취소를 완료했어요|변경 8001/);
  });
  test("성공 뒤 자동 상세 갱신 대기 중 실제 상세 없음·정보 숨김, 결과는 같은 패널에 유지", async () => {
    await openApplicant(); const outer = host(), original = panel(), refetch = deferred();
    fx.on("POST", CANCEL_URL(), () => { fx.on("GET", DETAIL_URL(101), refetch.promise); return json(200, receiptBody()); });
    await confirmNow();
    hidden("자동 갱신 대기"); assert.ok(host() === outer && panel() === original); assert.match(text(), /취소를 완료했어요/);
    refetch.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle();
    assert.ok($(".farm-applicant-detail") && personal());
  });
  test("재조회 대기 중 실제 상세 이탈 → POST 중단, 늦은 POST·GET 응답 미표시, 재진입 시 미확정", async () => {
    const post = await postPending(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(cancelCalls(fx)[0].signal.aborted, true); assert.equal(panel(), null); assert.equal(host(), null);
    post.resolve(json(200, receiptBody())); get.resolve(json(200, selectedDetail())); await settle();
    assert.equal(panel(), null); assert.ok(!container.textContent.includes("취소를 완료했어요"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(text(), /아직 확정되지 않았어요/); assert.ok(!/취소를 완료했어요/.test(text())); assert.equal(cancelCalls(fx).length, 1);
  });
  test("재조회 대기 중 pagehide → POST 중단, 늦은 성공 미표시, 복귀 시 미확정·같은 내용 재확인만", async () => {
    const post = await postPending(), get = deferred();
    fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    await windowEvent("pagehide");
    assert.equal(cancelCalls(fx)[0].signal.aborted, true);
    post.resolve(json(200, receiptBody())); await settle();
    await windowEvent("pageshow");
    assert.ok(!/취소를 완료했어요/.test(text())); assert.match(text(), /아직 확정되지 않았어요/);
    assert.ok(button("같은 내용으로 취소 결과 확인")); assert.ok(!button(TRIGGER)); assert.equal(cancelCalls(fx).length, 1);
    get.resolve(json(200, selectedDetail())); await settle();
  });
});
