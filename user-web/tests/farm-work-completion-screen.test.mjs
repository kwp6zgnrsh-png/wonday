// FarmApplicantCompletion.tsx(지원자 상세의 근무 완료 버튼·확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 실제 연결과 같이 FarmApplicants(명단 → 지원자 상세)에 선정·완료·취소·조기 종료 훅을 넘겨 그린다.
// App 인증 훅의 재인증은 restoreVerifiedSession 직접 호출로 대신한다(App 경로는 farm-work-completion-app에서 확인).
// 실제 브라우저의 포커스·inert·탭 전환, 실제 서버·DB는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { DETAIL_URL, LIST_URL, POSTING, SCHEDULE, WORK_DATE, detail, detailCalls, item, page } from "./farm-applicants-support.mjs";
import { COMPLETED_AT, COMPLETION_TIMEOUT, COMPLETION_URL, CSRF_URL, ME_URL, agreed, cancelledChange, completedDetail, completionCalls, earlyEndedChange, receiptBody, selectedDetail } from "./farm-work-completion-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicants } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicants.tsx");
const { useFarmWorkCompletion } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCompletion.ts");
const { useFarmWorkCancellation } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmWorkCancellation.ts");
const { useFarmEarlyEnd } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmEarlyEnd.ts");
const { useFarmSelection } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSelection.ts");

let fx, clock, logs, root, container, session, visibility, checks, changed, detailBody, completion;
function Harness({ memberId }) {
  const selection = useFarmSelection(memberId), done = useFarmWorkCompletion(memberId), cancellation = useFarmWorkCancellation(memberId), earlyEnd = useFarmEarlyEnd(memberId);
  completion = done;
  if (memberId === null) return null;
  return h(FarmApplicants, { memberId, postingId: POSTING, scheduleId: SCHEDULE, workDate: WORK_DATE, onBack: () => {}, onCheckSession: () => checks++,
    selectionActions: selection, completionActions: done, workCancellationActions: cancellation, earlyEndActions: earlyEnd, onSelectionChanged: () => changed++ });
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const panel = () => $('[aria-label="개인별 근무 완료"]');
const text = () => panel()?.textContent ?? "";
const dialog = () => $('[role=dialog][aria-label="근무 완료 확인"]');
const dialogs = () => container.querySelectorAll('[role=dialog][aria-modal="true"]');
const TRIGGER = "근무 완료 처리", RECORDED = "기존 완료 결과 확인", RETRY = "같은 근무로 완료 결과 확인", RELOAD = "최신 근무 상세 다시 조회";
const buttonIn = (root, label) => root && [...root.querySelectorAll("button")].find(b => b.textContent.trim() === label && !b.closest("[role=dialog]"));
const button = label => buttonIn(panel(), label);
const confirmButton = () => dialog() && byText(dialog(), "button", "근무 완료 확정");
const backButton = () => dialog() && byText(dialog(), "button", "돌아가기");
const cancellationTrigger = () => buttonIn($('[aria-label="개인별 확정 근무 취소"]'), "이 근로자 근무 취소");
const earlyEndTrigger = () => buttonIn($('[aria-label="개인별 조기 종료 기록"]'), "조기 종료 기록");
async function openApplicant() { await render(); await press(byText(container, ".farm-management-applicant", "가상 지원자 1")); assert.ok($(".farm-applicant-detail"), "지원자 상세"); }
async function openDialog() { await press(button(TRIGGER)); assert.ok(dialog(), "확인창: " + text().slice(0, 300)); }
async function confirmNow() { await openDialog(); await press(confirmButton()); }
async function key(value, shiftKey = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: value, shiftKey, bubbles: true, cancelable: true })); }); await settle(); }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const csrfCalls = () => fx.calls.filter(c => c.url === CSRF_URL);
const where = el => el === document.body ? "body" : (el?.tagName ?? "null") + " " + (el?.textContent ?? "").slice(0, 30);
// App 인증 훅이 같은 고용주 로그인을 확인한 것과 같은 효과
async function reauth(member = EMPLOYER) { await act(async () => { completion.restoreVerifiedSession(member); }); await settle(); }
async function postPending() {
  await openApplicant(); await openDialog();
  const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
  await act(async () => { click(confirmButton()); }); await waitFor(() => completionCalls(fx).length === 1);
  return post;
}

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([COMPLETION_TIMEOUT, 15000]); logs = captureConsole();
  session = EMPLOYER; visibility = "visible"; checks = 0; changed = 0; detailBody = () => selectedDetail();
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
    .always("GET", DETAIL_URL(101), () => typeof detailBody === "function" ? json(200, detailBody()) : detailBody)
    .always("GET", DETAIL_URL(102), () => json(200, detail(2)));
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/completion")), [], "완료 외 POST(취소·조기 종료·급여) 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 결과·토큰 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
  assert.ok(document.querySelector("[inert]") === null, "inert 잔존 없음");
  assert.ok(!document.body.innerHTML.includes(CSRF.token), "화면에 CSRF 값 없음");
});

describe("버튼·최신 상세·확인창", () => {
  for (const outcome of ["cancelled", "unchanged", "failed"]) {
    test("준비 GET 대기 중 새 상세 조회(" + outcome + ") → 이전 응답은 확인창·POST를 만들지 않음", async () => {
      await openApplicant();
      const stale = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), stale.promise);
      await press(button(TRIGGER));
      const preparation = detailCalls(fx).at(-1), refresh = deferred();
      fx.on("GET", DETAIL_URL(101), refresh.promise);
      await press(byText(container, "button", "상세 새로 조회"));
      assert.equal(preparation.signal.aborted, true, "새 상세 조회가 시작되면 준비 GET 무효화");
      assert.ok(!dialog());
      const latest = outcome === "cancelled" ? selectedDetail(1, { change: cancelledChange() }) : selectedDetail();
      refresh.resolve(outcome === "failed" ? json(500, {}) : json(200, latest)); await settle();
      stale.resolve(json(200, selectedDetail())); await settle(30);
      assert.ok(!dialog(), "뒤늦은 정상 상세로 확인창을 열지 않음");
      assert.equal(completionCalls(fx).length, 0);
      assert.equal(csrfCalls().length, 0);
      if (outcome === "cancelled") {
        assert.match(container.textContent, /근무 취소/);
        assert.ok(!button(TRIGGER), "같은 근무 ID의 취소 상태 유지");
      }
      if (outcome === "unchanged") {
        await openDialog();
        await press(backButton());
      }
    });
  }
  test("일시적인 세션 확인 실패 후 패널 로그인 확인은 App 인증을 비우지 않고 같은 화면에서 복구", async () => {
    await openApplicant(); const original = panel();
    fx.on("GET", ME_URL, json(500, {}));
    // 완료 훅만 재검증해 다른 훅의 focus 조회와 응답 순서를 분리한다.
    await act(async () => { completion.recheckSession(); }); await settle();
    assert.equal(completion.ready, false); assert.ok(button("로그인 상태 확인"));
    await press(button("로그인 상태 확인"));
    assert.equal(checks, 0, "App의 인증 초기화 콜백을 호출하지 않음");
    assert.strictEqual(panel(), original); assert.equal(completion.ready, true);
    assert.ok(button(TRIGGER)); assert.equal(completionCalls(fx).length, 0);
  });
  test("선정·확정 근무에 '근무 완료 처리' 버튼, 대기 지원자에게는 패널 없음, 진입만으로 CSRF·POST 없음, 급여 지급 아님 안내", async () => {
    await openApplicant();
    assert.ok(button(TRIGGER)); assert.equal(csrfCalls().length, 0); assert.equal(completionCalls(fx).length, 0);
    assert.match(text(), /완료 처리는 급여 지급·이체가 아니며/);
    await press(byText(container, "button", "지원자 목록으로"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 2"));
    assert.ok(panel() === null, "대기 지원자는 완료 패널 없음");
  });
  test("버튼 → 최신 상세 GET → 확인창: 이름·근무일·약정 시각·시간대·약정 일급 150,000원(최신 모집 120,000원·08:00 아님)·급여 이체 아님, CSRF·POST 없음", async () => {
    await openApplicant();
    const before = detailCalls(fx).length;
    await openDialog();
    assert.equal(detailCalls(fx).length, before + 1, "클릭 때 최신 상세 다시 조회");
    const t = dialog().textContent;
    assert.match(t, /가상 지원자 1님의 근무를 완료할까요/);
    assert.match(t, /근무일: 2026-12-20/);
    assert.match(t, /약정 근무: 2026-12-20 07:00:00 \(Asia\/Seoul\) ~ 2026-12-20 16:00:00 \(Asia\/Seoul\)/);
    assert.match(t, /약정 일급: 150,000원/); assert.ok(!t.includes("120,000원") && !t.includes("08:00:00"), "최신 모집 조건 표시 안 함");
    assert.match(t, /이 날짜의 한 사람만 완료해요/); assert.match(t, /실제 급여 지급·이체는 진행하지 않아요/);
    assert.equal(csrfCalls().length, 0); assert.equal(completionCalls(fx).length, 0);
  });
  test("확인창은 최신 GET 완료 뒤에만 열림: 조회 중 호출 버튼 비활성·같은 버튼 유지, 재클릭으로 GET 추가 없음", async () => {
    await openApplicant(); const trigger = button(TRIGGER);
    const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    const before = detailCalls(fx).length;
    await press(trigger);
    assert.ok(!dialog(), "GET 전 확인창 없음"); assert.ok(button(TRIGGER) === trigger); assert.equal(trigger.disabled, true);
    assert.match(text(), /최신 확정 근무와 약정을 확인하고 있어요/);
    await act(async () => { trigger.disabled = false; click(trigger); trigger.disabled = true; }); await settle();
    assert.equal(detailCalls(fx).length, before + 1, "조회 중 재클릭은 GET 추가 없음");
    reply.resolve(json(200, selectedDetail())); await settle();
    assert.ok(dialog()); assert.equal(completionCalls(fx).length, 0);
  });
  test("최신 GET에서 취소·조기 종료·미선정·다른 근무로 바뀌었으면 확인창 없이 안내·상세/명단 재조회", async () => {
    for (const latest of [selectedDetail(1, { change: cancelledChange() }), selectedDetail(1, { change: earlyEndedChange() }),
      detail(1, { status: "NOT_SELECTED", canViewContact: false }), selectedDetail(1, { assignmentId: 7999 })]) {
      detailBody = () => selectedDetail();
      if (!root) await openApplicant(); else { await press(byText(container, "button", "상세 새로 조회")); }
      assert.ok(button(TRIGGER), "정상 확정 근무 상세");
      const before = changed, calls = detailCalls(fx).length;
      fx.on("GET", DETAIL_URL(101), json(200, latest));
      await press(button(TRIGGER)); await settle(30);
      assert.ok(!dialog(), "확인창 없음");
      assert.ok(changed > before, "명단·공고 집계 재조회 요청: " + latest.status + "/" + latest.assignment?.change?.changeType + " " + text().slice(0, 200)); assert.ok(detailCalls(fx).length >= calls + 2, "상세 재조회");
    }
    assert.equal(completionCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
  });
  test("최신 GET의 약정 종료 시각을 해석할 수 없으면(오프셋 +19:00: 상세 파서는 통과) 확인창 없이 안내", async () => {
    await openApplicant();
    fx.on("GET", DETAIL_URL(101), json(200, selectedDetail(1, { agreedConditions: agreed({ plannedEndAt: "2026-12-20T16:00:00+19:00" }) })));
    await press(button(TRIGGER));
    assert.ok(!dialog()); assert.match(text(), /약정 종료 시각을 확인할 수 없어요/); assert.equal(completionCalls(fx).length, 0);
  });
  test("최신 GET 실패(500) → 안내·잠금 해제, 다시 열 수 있음", async () => {
    await openApplicant(); fx.on("GET", DETAIL_URL(101), json(500, {}));
    await press(button(TRIGGER)); assert.ok(!dialog()); assert.ok(button(RELOAD));
    await openDialog();
  });
  test("단말 시계가 약정 종료 전(과거)·먼 미래여도 버튼·확인창 동일(서버가 판단)", async () => {
    const realNow = Date.now;
    try {
      for (const at of ["2026-12-01T00:00:00Z", "2099-01-01T00:00:00Z"]) {
        Date.now = () => Date.parse(at);
        if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
        await openApplicant(); assert.ok(button(TRIGGER), at); await openDialog(); await press(backButton());
      }
    } finally { Date.now = realNow; }
  });
  test("취소·조기 종료·미선정 상세에는 완료 버튼 없음(취소·조기 종료는 안내)", async () => {
    for (const [body, note] of [[selectedDetail(1, { change: cancelledChange() }), true], [selectedDetail(1, { change: earlyEndedChange() }), true],
      [detail(1, { status: "NOT_SELECTED", canViewContact: false }), false], [detail(1), false]]) {
      detailBody = () => body;
      if (!root) await openApplicant(); else await press(byText(container, "button", "상세 새로 조회"));
      assert.ok(!button(TRIGGER) && !button(RECORDED), "완료 버튼 없음"); assert.ok(byText(container, "button", "상세 새로 조회"), "상세 표시: " + container.textContent.slice(-300));
      if (note) assert.match(text(), /취소·조기 종료된 근무는 정상 완료로 변경하지 않아요/); else assert.ok(panel() === null, "확정 근무 없으면 패널 없음");
    }
  });
});

describe("완료 성공·기존 완료", () => {
  test("확정 → 본문 없는 POST 1회 → 서버 완료 시각 표시(약정 시간대), 상세·명단 재조회, 새 완료 버튼 없음", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    const before = changed, calls = detailCalls(fx).length;
    await confirmNow();
    assert.equal(completionCalls(fx).length, 1); assert.equal(completionCalls(fx)[0].init.body, undefined);
    assert.match(text(), /서버에서 완료를 확인했어요. 확정 근무 7001/);
    assert.match(text(), /최초 완료 일시: 2026-12-20 17:00:00 \(Asia\/Seoul\)/);
    assert.ok(changed > before); assert.ok(detailCalls(fx).length > calls + 1, "성공 뒤 상세 자동 재조회");
    assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
  });
  test("중복 클릭: 확정 버튼 두 번 → POST 1회", async () => {
    await openApplicant(); await openDialog();
    const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    const confirm = confirmButton();
    await act(async () => { click(confirm); click(confirm); }); await settle();
    post.resolve(json(200, receiptBody())); await settle();
    assert.equal(completionCalls(fx).length, 1);
  });
  test("새로고침(재마운트) 뒤 서버 completedAt 표시, '기존 완료 결과 확인' → 최신 GET → 확인창 없이 같은 POST → 성공", async () => {
    detailBody = () => completedDetail();
    await openApplicant();
    assert.match(text(), /저장된 완료 일시: 2026-12-20 17:00:00 \(Asia\/Seoul\)/);
    assert.ok(!button(TRIGGER)); assert.ok(button(RECORDED));
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    const calls = detailCalls(fx).length;
    await press(button(RECORDED));
    assert.ok(detailCalls(fx).length >= calls + 1); assert.ok(!dialog(), "새 완료 확인창 없음");
    assert.equal(completionCalls(fx).length, 1); assert.match(text(), /서버에서 완료를 확인했어요/);
  });
  test("기존 완료 결과 확인이 다른 completedAt을 받아도 화면은 받은 결과(메모리 이력 없음)를 표시", async () => {
    detailBody = () => completedDetail();
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody({ completedAt: "2026-12-20T09:00:00Z" })));
    await press(button(RECORDED));
    assert.match(text(), /최초 완료 일시: 2026-12-20 18:00:00 \(Asia\/Seoul\)/);
  });
  for (const [name, reply] of [["401", json(401, {})], ["403 역할", json(403, { code: "EMPLOYER_ROLE_REQUIRED" })]]) {
    test("메모리 이력 없는 완료 상세 → 첫 확인 POST " + name + " → 차단 → 같은 고용주 재인증으로 복구(저장된 완료 일시·확인 버튼), 추가 POST 없음", async () => {
      detailBody = () => completedDetail();
      await openApplicant(); fx.on("POST", COMPLETION_URL(), reply);
      await press(button(RECORDED));
      assert.ok(panel() === null, "차단 중 패널 없음"); assert.ok(!container.textContent.includes("가상 지원자 1"), "개인정보 숨김");
      await press(byText(container, "button", "로그인 상태 확인")); assert.equal(checks, 1);
      await reauth();
      await waitFor(() => !!panel());
      assert.match(text(), /저장된 완료 일시: 2026-12-20 17:00:00/); assert.ok(button(RECORDED)); assert.ok(!button(RETRY));
      assert.equal(completionCalls(fx).length, 1, "복구만으로 POST 없음");
    });
  }
  test("메모리 이력 없는 완료 상세 → 첫 확인 전처리 실패(CSRF 500) → 안내, 확인 버튼으로 다시 시도 가능", async () => {
    detailBody = () => completedDetail();
    await openApplicant(); fx.on("GET", CSRF_URL, json(500, {}));
    await press(button(RECORDED));
    assert.match(text(), /전송되지 않았어요/); assert.ok(button(RECORDED)); assert.equal(completionCalls(fx).length, 0);
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await press(button(RECORDED));
    assert.match(text(), /서버에서 완료를 확인했어요/);
  });
});

describe("미확정·거절", () => {
  test("503 → 미확정 안내·같은 근무 재확인 버튼만(새 완료 버튼 없음), 재확인은 같은 URL·본문 없음 → 성공", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(503, {})); await confirmNow();
    assert.match(text(), /완료 여부가 미확정이에요/); assert.match(text(), /HTTP 503/);
    assert.ok(button(RETRY)); assert.ok(!button(TRIGGER)); assert.ok(button(RELOAD));
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await press(button(RETRY));
    const [a, b] = completionCalls(fx); assert.equal(b.url, a.url); assert.equal(b.init.body, undefined);
    assert.match(text(), /서버에서 완료를 확인했어요/);
  });
  test("미확정 → 상세 재조회·focus 복귀만으로 자동 POST 없음", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), new TypeError("Failed to fetch")); await confirmNow();
    await press(button(RELOAD)); await windowEvent("blur"); await windowEvent("focus"); await settle(30);
    assert.equal(completionCalls(fx).length, 1); assert.ok(button(RETRY));
  });
  test("409 WORK_NOT_FINISHED → 코드별 안내·HTTP 409, 다음 완료는 최신 GET + 새 확인창으로만", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(409, { code: "WORK_NOT_FINISHED", message: "서버 원문" })); await confirmNow();
    assert.match(text(), /약정 종료 시각 전에는 완료할 수 없어요/); assert.match(text(), /HTTP 409/); assert.ok(!text().includes("서버 원문"));
    assert.ok(!button(RETRY)); assert.ok(button(TRIGGER));
    const calls = detailCalls(fx).length;
    await press(button(TRIGGER)); assert.ok(dialog(), "새 확인창"); assert.equal(detailCalls(fx).length, calls + 1, "최신 GET 뒤");
    assert.equal(completionCalls(fx).length, 1, "확인 전 POST 없음");
    await press(backButton());
  });
  test("미확정 → 재확인 409 WORK_ALREADY_CANCELLED → 미확정 해제, 최신 상세(취소)에서는 완료 버튼 없음", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(503, {})); await confirmNow();
    fx.on("POST", COMPLETION_URL(), json(409, { code: "WORK_ALREADY_CANCELLED" })); await press(button(RETRY));
    assert.match(text(), /취소된 근무는 완료할 수 없어요/); assert.ok(!button(RETRY));
    detailBody = () => selectedDetail(1, { change: cancelledChange() }); await press(button(RELOAD));
    assert.ok(!button(TRIGGER) && !button(RETRY));
  });
  test("미확정 → 재확인 알 수 없는 409 → 미확정 유지(재확인 버튼 유지)", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(503, {})); await confirmNow();
    fx.on("POST", COMPLETION_URL(), json(409, { code: "SOMETHING_NEW" })); await press(button(RETRY));
    assert.ok(button(RETRY)); assert.ok(!button(TRIGGER)); assert.match(text(), /완료 여부가 미확정이에요/);
  });
  test("새 완료 첫 POST 401 → 차단(정보 숨김) → 재인증 뒤 자동 POST 없음, 새 확인창으로만 다시 진행", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(401, {})); await confirmNow();
    assert.ok(panel() === null); assert.ok(!container.textContent.includes("가상 지원자 1"));
    await reauth(); await waitFor(() => !!panel());
    assert.ok(button(TRIGGER)); assert.ok(!dialog()); assert.equal(completionCalls(fx).length, 1);
    await openDialog(); assert.equal(completionCalls(fx).length, 1);
    await press(backButton());
  });
});

describe("상세 재조회 중 요청 유지", () => {
  test("POST 대기 중 상세 재조회 성공·실패 → 같은 패널 DOM·신호 유지, 성공 표시", async () => {
    const post = await postPending(); const original = panel();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    assert.ok(panel() === original); get.resolve(json(500, {})); await settle();
    assert.ok(panel() === original); assert.equal(completionCalls(fx)[0].signal.aborted, false);
    await press(byText(container, "button", "다시 조회"));
    assert.ok(panel() === original); assert.equal(completionCalls(fx)[0].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(panel() === original); assert.match(text(), /서버에서 완료를 확인했어요/);
  });
  test("미확정 → 재조회 대기 중 재확인 → GET 먼저 완료해도 재확인 POST 신호 유지", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(503, {})); await confirmNow();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(button(RELOAD));
    const original = panel(), post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    assert.ok(button(RETRY), "재조회 대기 중에도 재확인 버튼(저장된 요청)");
    await press(button(RETRY)); await waitFor(() => completionCalls(fx).length === 2);
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(panel() === original); assert.equal(completionCalls(fx)[1].signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle(); assert.match(text(), /서버에서 완료를 확인했어요/);
  });
  test("POST 대기 중 다른 변경(취소·조기 종료) 버튼 비활성, 선정 영역 비활성", async () => {
    const post = await postPending();
    assert.equal(cancellationTrigger()?.disabled, true); assert.equal(earlyEndTrigger()?.disabled, true);
    assert.equal($(".farm-selection-controls")?.disabled, true);
    post.resolve(json(200, receiptBody())); await settle();
  });
  test("실제 상세 이탈은 POST 중단·늦은 성공 표시 차단", async () => {
    const post = await postPending();
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(completionCalls(fx)[0].signal.aborted, true); assert.ok(panel() === null);
    post.resolve(json(200, receiptBody())); await settle(); assert.ok(panel() === null);
  });
});

describe("확인창 포커스·이탈·다른 확인창과 배타", () => {
  test("열리면 '돌아가기'에 포커스, Tab·Shift+Tab 순환, 배경 inert·배경 포커스 되돌림", async () => {
    await openApplicant(); await openDialog();
    assert.ok(document.activeElement === backButton(), "첫 포커스: " + where(document.activeElement));
    await key("Tab"); assert.ok(document.activeElement === confirmButton());
    await key("Tab"); assert.ok(document.activeElement === backButton());
    await key("Tab", true); assert.ok(document.activeElement === confirmButton(), "Shift+Tab 순환");
    const other = byText(container, "button", "지원자 목록으로");
    assert.ok(other.closest("[inert]"), "배경 inert"); assert.ok(cancellationTrigger().closest("[inert]"), "다른 변경 패널 inert");
    await act(async () => { other.focus(); }); assert.ok(dialog().contains(document.activeElement));
  });
  for (const method of ["Escape", "돌아가기", "배경 클릭"]) {
    test(method + " → POST·CSRF 없이 닫힘, 호출 버튼으로 포커스, 다시 열 수 있음", async () => {
      await openApplicant(); const trigger = button(TRIGGER);
      await openDialog();
      if (method === "Escape") await key("Escape");
      else if (method === "돌아가기") await press(backButton());
      else await press(dialog().closest(".modal-shade"));
      assert.ok(!dialog());
      assert.ok(document.activeElement === trigger, "호출 버튼 복원. 실제: " + where(document.activeElement));
      assert.equal(completionCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
      await openDialog();
    });
  }
  test("확정 뒤 호출 버튼이 사라지면 완료 패널로 포커스, 성공 뒤 자동 재조회 후에도 유지", async () => {
    const post = await postPending();
    assert.ok(document.activeElement === panel(), "완료 패널. 실제: " + where(document.activeElement));
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    post.resolve(json(200, receiptBody())); await settle();
    get.resolve(json(200, completedDetail())); await settle();
    assert.ok(document.activeElement === panel(), "자동 재조회 뒤 패널 포커스: " + where(document.activeElement));
  });
  test("성공 뒤 자동 재조회 중 사용자가 옮긴 포커스는 빼앗지 않음", async () => {
    const post = await postPending();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    post.resolve(json(200, receiptBody())); await settle();
    const other = byText(container, "button", "지원자 목록으로"); other.focus();
    get.resolve(json(200, completedDetail())); await settle();
    assert.ok(document.activeElement === other, "사용자 포커스 유지: " + where(document.activeElement));
  });
  test("완료 확인창이 열린 동안 취소·조기 종료 확인창은 열리지 않음(GET도 없음)", async () => {
    await openApplicant(); await openDialog();
    const calls = detailCalls(fx).length;
    await act(async () => { click(cancellationTrigger()); click(earlyEndTrigger()); }); await settle();
    assert.equal(dialogs().length, 1); assert.ok(dialog()); assert.equal(detailCalls(fx).length, calls);
    await press(backButton());
  });
  test("취소 확인창이 열린 동안 완료 확인창은 열리지 않음, 조기 종료 확인창이 열린 동안에도 동일", async () => {
    await openApplicant();
    await press(cancellationTrigger()); assert.ok($('[role=dialog][aria-label="개인별 근무 취소 확인"]'), "취소 확인창");
    const calls = detailCalls(fx).length;
    await act(async () => { click(button(TRIGGER)); }); await settle();
    assert.equal(dialogs().length, 1); assert.ok(!dialog()); assert.equal(detailCalls(fx).length, calls);
    await key("Escape"); assert.equal(dialogs().length, 0);
    await press(earlyEndTrigger()); assert.ok($('[role=dialog][aria-label="조기 종료 기록 확인"]'), "조기 종료 확인창");
    await act(async () => { click(button(TRIGGER)); }); await settle();
    assert.equal(dialogs().length, 1); assert.ok(!dialog());
    await key("Escape");
  });
  test("완료 최신 GET 대기 중에는 취소 확인 시작 안 됨(소유권), 완료 확인창이 열림", async () => {
    await openApplicant(); const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    await press(button(TRIGGER)); const calls = detailCalls(fx).length;
    await act(async () => { click(cancellationTrigger()); }); await settle();
    assert.equal(detailCalls(fx).length, calls, "취소 쪽 GET 없음");
    reply.resolve(json(200, selectedDetail())); await settle();
    assert.equal(dialogs().length, 1); assert.ok(dialog());
    await press(backButton());
  });
  test("최신 상세 조회 중 blur → 늦은 상세가 확인창을 열지 않음, 복귀 뒤 다시 열 수 있음", async () => {
    await openApplicant(); const reply = deferred(); fx.on("GET", DETAIL_URL(101), reply.promise);
    await press(button(TRIGGER)); await windowEvent("blur");
    reply.resolve(json(200, selectedDetail())); await settle();
    assert.ok(!dialog());
    await windowEvent("focus"); await openDialog();
  });
  for (const leave of ["blur", "pagehide", "visibilitychange"]) {
    test("확인창 열린 채 " + leave + " → 닫힘·POST 없음, 복귀만으로 POST 없음", async () => {
      await openApplicant(); await openDialog();
      if (leave === "visibilitychange") { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
      else await windowEvent(leave);
      assert.ok(!dialog());
      if (leave === "visibilitychange") { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
      else if (leave === "blur") await windowEvent("focus");
      else { await act(async () => { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); window.dispatchEvent(e); }); await settle(); } // bfcache 복귀(persisted)
      await settle(30);
      assert.equal(completionCalls(fx).length, 0); assert.equal(csrfCalls().length, 0);
      assert.ok(button(TRIGGER), "복귀 뒤 버튼: " + container.textContent.slice(-400));
    });
  }
  test("떠난 동안(/me 확인 대기) 패널은 로그인 확인 안내만, 결과·버튼 없음", async () => {
    await openApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await confirmNow();
    await windowEvent("blur"); const me = deferred(); fx.on("GET", ME_URL, me.promise); await windowEvent("focus");
    assert.ok(!/서버에서 완료를 확인했어요/.test(container.textContent)); assert.ok(!button(RETRY));
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.match(text(), /서버에서 완료를 확인했어요/);
  });
});

describe("D-1 회귀: 상세·세션 확인 중 완료 요청 수명", () => {
  // 표시 자료가 없어도 같은 상세의 근무 식별자와 패널을 유지한다.
  // 세션 확인 중에는 자료를 숨기되, 실제 이탈 없이 진행 중인 POST를 중단하지 않는다.
  test("POST 대기 + 상세 재조회 대기 중 blur 없는 focus → 같은 패널·전송 신호 유지, 같은 POST 성공 표시", async () => {
    const post = await postPending();
    const original = panel(), request = completionCalls(fx)[0];
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await windowEvent("focus");
    assert.strictEqual(panel(), original, "자료를 가려도 같은 완료 패널 DOM 유지");
    assert.match(text(), /로그인 상태를 확인한 뒤/);
    assert.ok(!button(RETRY), "세션 확인 대기 중 결과 재확인 조작 숨김");
    assert.equal(request.signal.aborted, false, "focus 세션 확인 대기만으로 전송된 완료 POST를 중단하지 않아야 함");
    me.resolve(json(200, EMPLOYER)); get.resolve(json(200, selectedDetail())); post.resolve(json(200, receiptBody())); await settle(30);
    assert.strictEqual(panel(), original, "재조회와 완료 응답 이후에도 같은 패널 유지");
    assert.strictEqual(completionCalls(fx)[0], request, "최초 요청 유지");
    assert.equal(request.signal.aborted, false);
    assert.equal(completionCalls(fx).length, 1, "자동 재전송 없음");
    assert.match(text(), /서버에서 완료를 확인했어요/, "같은 POST의 성공 결과 표시(미확정으로 바뀌지 않음)");
  });
});

describe("D-1 재검증 보강(검증자): 식별자 보존의 경계", () => {
  // 보강 이유: 수정이 근무 ID를 표시 자료와 분리해 보존하므로, 보존이 실제 대상 변경·실패 재조회·개인정보 노출에서
  // 이전 동작을 바꾸지 않는지 확인한다. 기존 테스트와 기대값은 수정하지 않았다.
  for (const [name, latest] of [["다른 근무 ID", () => selectedDetail(1, { assignmentId: 7999 })], ["근무 없음(대기 지원자)", () => detail(1)]]) {
    test("POST 대기 + 최신 상세가 " + name + " → 이전 대상 요청 중단, 늦은 성공·이전 버튼 미복원", async () => {
      const post = await postPending(); const request = completionCalls(fx)[0];
      detailBody = latest;
      await press(byText(container, "button", "상세 새로 조회"));
      assert.equal(request.signal.aborted, true, "대상 변경 확인 시 이전 대상 요청 중단");
      post.resolve(json(200, receiptBody())); await settle(30);
      assert.ok(!/서버에서 완료를 확인했어요/.test(container.textContent), "늦은 성공 미표시");
      assert.ok(!button(RETRY), "이전 대상 재확인 버튼 미복원");
      if (name === "근무 없음(대기 지원자)") assert.ok(panel() === null, "근무 없으면 완료 패널 없음");
      else assert.ok(button(TRIGGER), "새 대상은 새 완료 버튼만");
      assert.equal(completionCalls(fx).length, 1, "자동 재전송 없음");
    });
  }
  test("POST 대기 + 상세 재조회 500 + blur 없는 focus(/me 대기) → 같은 패널·신호 유지, 확인 뒤 같은 POST 성공", async () => {
    const post = await postPending(); const original = panel(), request = completionCalls(fx)[0];
    fx.on("GET", DETAIL_URL(101), json(500, {}));
    await press(byText(container, "button", "상세 새로 조회"));
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await windowEvent("focus");
    assert.strictEqual(panel(), original); assert.equal(request.signal.aborted, false);
    me.resolve(json(200, EMPLOYER)); post.resolve(json(200, receiptBody())); await settle(30);
    assert.strictEqual(panel(), original); assert.equal(request.signal.aborted, false);
    assert.match(text(), /서버에서 완료를 확인했어요/); assert.equal(completionCalls(fx).length, 1);
  });
  test("완료 이력 없이 상세 재조회 대기 중 보존된 패널에는 이름·약정·일급·완료 버튼 없음", async () => {
    await openApplicant();
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    const t = text();
    assert.ok(!t.includes("가상 지원자 1") && !t.includes("150,000") && !t.includes("07:00") && !t.includes("010-"), "개인정보·약정 없음: " + t.slice(0, 200));
    assert.ok(!button(TRIGGER) && !button(RECORDED) && !button(RETRY), "자료 없을 때 조작 없음");
    get.resolve(json(200, selectedDetail())); await settle();
    assert.ok(button(TRIGGER));
  });
  test("POST 대기 + 상세 재조회 대기 + focus 중 실제 이탈 → 요청 중단, 늦은 성공 미표시", async () => {
    const post = await postPending(); const request = completionCalls(fx)[0];
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    const me = deferred(); fx.on("GET", ME_URL, me.promise); await windowEvent("focus");
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal(request.signal.aborted, true, "실제 이탈 중단");
    me.resolve(json(200, EMPLOYER)); get.resolve(json(200, selectedDetail())); post.resolve(json(200, receiptBody())); await settle(30);
    assert.ok(panel() === null); assert.ok(!/서버에서 완료를 확인했어요/.test(container.textContent));
  });
});

describe("PR 피드백 재검증 보강(검증자): 오래된 준비의 폐기", () => {
  const reload = async () => press(byText(container, "button", "상세 새로 조회"));
  test("저장된 완료 확인 준비 중 취소로 바뀜 → 늦은 '완료됨' 응답이 확인창 없는 POST를 보내지 않음", async () => {
    detailBody = () => completedDetail(); await openApplicant(); const stale = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), stale.promise); await press(button(RECORDED));
    detailBody = () => selectedDetail(1, { change: cancelledChange() }); await reload(); stale.resolve(json(200, completedDetail())); await settle(30);
    assert.equal(completionCalls(fx).length, 0); assert.equal(csrfCalls().length, 0); assert.ok(!dialog() && !button(RECORDED));
  });
  test("이미 열린 확인창도 새 상세 조회가 시작되면 닫히고 inert가 풀림", async () => {
    await openApplicant(); await openDialog(); const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise); await reload();
    assert.ok(!dialog()); assert.equal(document.querySelector("[inert]"), null); get.resolve(json(200, selectedDetail(1, { change: cancelledChange() }))); await settle(); assert.ok(!dialog() && !button(TRIGGER)); assert.equal(completionCalls(fx).length, 0);
  });
  test("폐기된 준비의 늦은 실패는 오류를 표시하지 않음", async () => {
    await openApplicant(); const stale = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), stale.promise); await press(button(TRIGGER)); await reload(); const before = text(); stale.resolve(json(500, {})); await settle(30); assert.equal(text(), before); assert.ok(button(TRIGGER) && !button(TRIGGER).disabled);
  });
  test("폐기된 준비가 늦게 끝나도 새 준비의 창 소유권을 빼앗지 않음(다른 창 함께 안 열림), 새 준비는 정상 진행", async () => {
    await openApplicant(); const stale = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), stale.promise); await press(button(TRIGGER)); await reload();
    const next = deferred(); fx.on("GET", DETAIL_URL(101), next.promise); await press(button(TRIGGER)); stale.resolve(json(200, selectedDetail())); await settle(30); assert.ok(!dialog());
    const n = detailCalls(fx).length; for (const b of [cancellationTrigger(), earlyEndTrigger()]) if (b && !b.disabled) await press(b);
    assert.equal(dialogs().length, 0); assert.equal(detailCalls(fx).length, n, "다른 패널이 준비를 시작하지 않음");
    next.resolve(json(200, selectedDetail())); await settle(); assert.ok(dialog()); assert.equal(dialogs().length, 1);
  });
  test("저장된 완료 확인 POST가 이미 전송됐으면 상세 재조회로 중단하지 않고 결과 표시", async () => {
    detailBody = () => completedDetail(); await openApplicant(); const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise); await press(button(RECORDED)); await waitFor(() => completionCalls(fx).length === 1); const same = panel();
    await reload(); assert.equal(completionCalls(fx)[0].signal.aborted, false); post.resolve(json(200, receiptBody())); await settle(30); assert.strictEqual(panel(), same); assert.match(text(), /서버에서 완료를 확인했어요/); assert.equal(completionCalls(fx).length, 1);
  });
});
