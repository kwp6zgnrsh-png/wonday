// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 이 날짜 지원자 조회 → 지원자 상세 → 개인별 근무 취소 연결을 확인한다(검증자 작성, 2026-12-02).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록만 한다). 실제 브라우저·Security 체인은 검증하지 않는다.
// App에는 focus 때 /me를 확인하는 훅이 여럿 있으므로 일회성 /me 응답 대신 meMode로 '그 시점 서버의 /me 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { SELECT_URL, selectCalls } from "./farm-selection-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, ME_URL, cancelCalls, flow, receiptBody, selectedDetail } from "./farm-work-cancellation-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const P1 = () => empPosting(1, { title: "[가상] 사과 수확", schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 1, confirmedCount: 1 })] });
let fx, clock, root, container, member, meMode, meGate, detailBody;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const panel = () => $('[aria-label="개인별 확정 근무 취소"]');
const dialog = () => $('[role=dialog][aria-label="개인별 근무 취소 확인"]');
const TRIGGER = "이 근로자 근무 취소";
const button = label => panel() && byText(panel(), "button", label);
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return meMode === 500 || meMode === 403 ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
async function releaseMe(next) { const gate = meGate; meMode = next; gate?.resolve(); await settle(); }
async function toApplicant(start = true) {
  if (start) {
    container = document.createElement("div"); document.body.append(container); root = createRoot(container);
    await act(async () => { root.render(h(App)); }); await settle();
    await press(byText(container, ".studio-links button", agriworkName));
  }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  await press(byText($('[aria-label="2026-12-20 모집 현황"]'), "button", "이 날짜 지원자 조회"));
  await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
  assert.ok($(".farm-applicant-detail"), "지원자 상세: " + text().slice(0, 300));
}
async function cancelNow() {
  await press(button(TRIGGER)); assert.ok(dialog(), "확인창");
  const select = dialog().querySelector("select");
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, "FARM_CIRCUMSTANCES"); select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(2);
  await act(async () => { setInput(dialog().querySelector("textarea"), "농장 사정으로 취소"); }); await settle(2);
  await press(dialog().querySelector("button.primary"));
}
const FARM = { reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 취소" };

describe("PR #93: POST 403 뒤 현재 회원에 따른 차단 범위", () => {
  test("같은 고용주의 기본 403은 상세·선택을 유지하고 재인증·자동 재전송하지 않음", async () => {
    await toApplicant(); fx.on("POST", CANCEL_URL(), new Response("", { status: 403 })); await cancelNow();
    assert.ok(container.querySelector(".farm-applicant-detail"));
    assert.match(panel().textContent, /보안 확인 또는 요청 권한/);
    assert.ok(button(TRIGGER));
    await settle(30); assert.equal(cancelCalls(fx).length, 1);
    await press(button(TRIGGER));
    assert.ok(dialog()); assert.equal(dialog().querySelector("select").value, "FARM_CIRCUMSTANCES");
    assert.equal(dialog().querySelector("textarea").value, FARM.reasonDetail);
    assert.equal(cancelCalls(fx).length, 1);
  });
  for (const [name, who] of [["다른 고용주", OTHER], ["로그아웃", null]]) {
    test("POST 403 뒤 " + name + " 확인은 지원자 상세·기록을 숨기고 자동 POST하지 않음", async () => {
      await toApplicant();
      fx.on("POST", CANCEL_URL(), () => { member = who; return json(403, {}); }); await cancelNow();
      assert.equal(container.querySelector(".farm-applicant-detail"), null); assert.equal(panel(), null);
      assert.match(container.textContent, /로그인 상태/);
      await settle(30); assert.equal(cancelCalls(fx).length, 1);
    });
  }
});

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); member = EMPLOYER; meMode = "member"; meGate = null; detailBody = () => selectedDetail();
  fx.always("GET", ME_URL, () => { if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); } return meReply(); })
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => json(200, mineBody([P1()])))
    .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
    .always("GET", DETAIL_URL(101), () => json(200, detailBody()));
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); delete document.hasFocus;
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/cancellation") || u.includes("/applications") || u.includes("/api/farm/auth/")), [], "취소·지원자·농업 인증 경로는 모두 모의");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!value.includes(CSRF.token) && !value.includes("농장 사정으로 취소") && !value.includes("8001"), "브라우저 저장소에 토큰·사유·결과 없음: " + store.key(i));
  }
  assert.ok(!/cancellation|7001|8001/.test(location.href), "URL에 근무·결과 없음");
});

describe("연결·성공", () => {
  test("지원자 상세 진입만으로 취소 POST·CSRF 없음, 확정 → POST 1회 → 같은 상세에 결과, 상세·명단·내 공고 재조회", async () => {
    await toApplicant();
    assert.ok(button(TRIGGER)); assert.equal(cancelCalls(fx).length, 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0);
    const d = detailCalls(fx).length, l = listCalls(fx).length, m = mineCalls(fx).length;
    fx.on("POST", CANCEL_URL(), json(200, receiptBody({}, FARM)));
    await cancelNow();
    assert.equal(cancelCalls(fx).length, 1);
    assert.match(panel().textContent, /취소를 완료했어요. 근무 7001 · 변경 8001/);
    assert.ok(detailCalls(fx).length > d + 1, "확인 GET + 성공 뒤 상세 재조회");
    assert.ok(listCalls(fx).length > l, "명단 재조회"); assert.ok(mineCalls(fx).length > m, "공고 집계 재조회");
    assert.ok($(".farm-applicant-detail") || panel(), "같은 지원자 화면 유지");
  });

  test("성공 뒤 날짜 목록으로 나갔다 같은 지원자 재진입 → 결과 유지, POST 없음", async () => {
    await toApplicant(); fx.on("POST", CANCEL_URL(), json(200, receiptBody({}, FARM))); await cancelNow();
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    await press(byText($('[aria-label="2026-12-20 모집 현황"]'), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, /변경 8001/); assert.equal(cancelCalls(fx).length, 1);
  });

  test("POST 전송 중 날짜 목록으로 나가면 요청 중단 → 재진입 시 미확정·같은 내용 재확인만, 모집 마감 버튼은 사용 가능(진행 중 요청 없음)", async () => {
    await toApplicant(); const reply = deferred(); fx.on("POST", CANCEL_URL(), reply.promise);
    await press(button(TRIGGER));
    const select = dialog().querySelector("select");
    await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, "OTHER"); select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(2);
    await act(async () => { click(dialog().querySelector("button.primary")); });
    for (let i = 0; i < 20 && cancelCalls(fx).length === 0; i++) await settle(2);
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    assert.equal(cancelCalls(fx)[0].signal.aborted, true, "상세 이탈로 전송 요청 중단");
    const close = byText($('[aria-label="2026-12-20 모집 현황"]'), "button", "모집 마감");
    assert.ok(close && !close.disabled, "진행 중 취소가 없으므로 모집 마감 사용 가능");
    await press(byText($('[aria-label="2026-12-20 모집 현황"]'), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, /취소 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER)); assert.ok(button("같은 내용으로 취소 결과 확인"));
    fx.on("POST", CANCEL_URL(), json(200, receiptBody({}, { reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null })));
    await press(button("같은 내용으로 취소 결과 확인"));
    assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
  });
});

describe("focus 확인: 모든 훅의 /me에 같은 서버 상태 적용", () => {
  test("focus 한 번에 /me만 여러 번(훅별), 취소 POST·CSRF 없음", async () => {
    await toApplicant(); const mark = fx.calls.length;
    await windowEvent("focus");
    const after = flow({ calls: fx.calls.slice(mark) });
    assert.ok(after.length >= 2 && after.every(x => x === "me"), "본인 확인만: " + after.join(","));
  });

  for (const status of ["member", 500]) {
    test("선정 POST 진행 중 모든 /me 확인 대기·" + (status === "member" ? 200 : 500) + " → 선정 요청 유지·같은 상세 DOM, 취소 패널만 잠시 차단", async () => {
      detailBody = () => selectedDetail(1, {}, { status: "PENDING", assignment: null });
      await toApplicant();
      const original = $(".farm-applicant-detail");
      const selection = deferred(); fx.on("POST", SELECT_URL(), selection.promise);
      await press(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
      await act(async () => { click(byText($('[role=dialog]'), "button", "선정 확정")); });
      for (let i = 0; i < 20 && selectCalls(fx).length === 0; i++) await settle(2);
      assert.equal(selectCalls(fx).length, 1);
      await focusPending();
      assert.ok($(".farm-applicant-detail") === original, "확인 대기 중 같은 상세");
      assert.equal(selectCalls(fx)[0].signal.aborted, false);
      await releaseMe(status);
      assert.ok($(".farm-applicant-detail") === original, "확인 결과 뒤에도 같은 상세");
      assert.equal(selectCalls(fx)[0].signal.aborted, false);
      meMode = "member"; selection.resolve(json(201, { applicationId: 101, workerId: 501, status: "SELECTED", assignmentId: 7001, confirmedAt: "2026-12-02T00:00:00Z" })); await settle();
      assert.equal(cancelCalls(fx).length, 0);
    });
  }

  test("미확정 상태에서 focus /me 500 → 취소 패널만 차단(기록 숨김), 지원자 상세 유지, 다음 200 뒤 미확정 그대로", async () => {
    await toApplicant(); fx.on("POST", CANCEL_URL(), json(503, {})); await cancelNow();
    assert.match(panel().textContent, /아직 확정되지 않았어요/);
    meMode = 500; await windowEvent("focus");
    assert.ok($(".farm-applicant-detail"), "지원자 상세 유지");
    assert.ok(!panel().textContent.includes("아직 확정되지 않았어요")); assert.ok(button("로그인 상태 확인"));
    meMode = "member"; await windowEvent("focus");
    assert.match(panel().textContent, /아직 확정되지 않았어요/); assert.equal(cancelCalls(fx).length, 1);
  });

  for (const result of [403, "other", "logout"]) {
    test("성공 뒤 focus " + result + " → 지원자 개인정보·결과 숨김, 다음 blur·500으로 해제 안 됨, 같은 고용주 확인 뒤에만 복구", async () => {
      await toApplicant(); fx.on("POST", CANCEL_URL(), json(200, receiptBody({}, FARM))); await cancelNow();
      await windowEvent("blur");
      if (result === 403) meMode = 403; else member = result === "other" ? OTHER : null;
      await windowEvent("focus");
      assert.ok(!$(".farm-applicant-detail")); assert.ok(!text().includes("가상 지원자 1")); assert.ok(!text().includes("변경 8001"));
      assert.ok(byText(container, "button", "로그인 상태 확인"));
      await windowEvent("blur"); meMode = 500; member = EMPLOYER; await windowEvent("focus");
      assert.ok(!text().includes("변경 8001") && !text().includes("가상 지원자 1"), "일시 오류로 해제 안 됨");
      meMode = "member"; await windowEvent("focus");
      for (const label of ["로그인 상태 확인", "로그인 상태 다시 확인"]) { const b = byText(container, "button", label); if (b && !panel()) await press(b); }
      if (!panel()) await toApplicant(false);
      assert.match(panel().textContent, /변경 8001/, "같은 고용주 확인 뒤 자기 결과 복구");
      assert.equal(cancelCalls(fx).length, 1, "복구만으로 POST 없음");
    });
  }

  test("POST 401 → 공고 상세 전체 숨김, 로그인 확인 뒤 같은 고용주면 다시 준비 가능(자동 재전송 없음)", async () => {
    await toApplicant(); fx.on("POST", CANCEL_URL(), json(401, {})); await cancelNow();
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!$(".farm-employer-job-detail")); assert.ok(!text().includes("가상 지원자 1"));
    await windowEvent("focus");
    for (const label of ["로그인 상태 확인", "로그인 상태 다시 확인"]) { const b = byText(container, "button", label); if (b && !panel()) await press(b); }
    if (!panel()) await toApplicant(false);
    assert.ok(button(TRIGGER), "새 확인창으로 다시 준비: " + (panel()?.textContent ?? "").slice(0, 200));
    await settle(30); assert.equal(cancelCalls(fx).length, 1, "자동 재전송 없음");
  });
});

// 검증자 보강(PR #93 피드백 재검증, 2026-12-02): App 수준 POST 403 뒤 근로자 확인·/me 500 분기, 같은 고용주의 선택 위치 유지.
// App의 모든 /me 호출에 같은 서버 상태를 적용한다(meMode·member).
describe("PR #93 재검증 보강: App의 403 분기", () => {
  test("POST 403 뒤 /me 근로자 → 지원자 상세·취소 기록·개인정보 숨김, 자동 POST 없음", async () => {
    await toApplicant();
    fx.on("POST", CANCEL_URL(), () => { member = { id: 1001, name: "가상 근로자", role: "WORKER", nationalityType: "DOMESTIC" }; return json(403, {}); });
    await cancelNow();
    assert.equal($(".farm-applicant-detail"), null); assert.equal(panel(), null);
    assert.ok(!text().includes("가상 지원자 1") && !text().includes("농장 사정으로 취소"));
    await settle(30); assert.equal(cancelCalls(fx).length, 1);
  });
  test("POST 403 뒤 /me 500 → 회원 변경 단정 없음: 상세·선정 영역·지원자 정보 유지, 자동 POST 없음", async () => {
    await toApplicant();
    fx.on("POST", CANCEL_URL(), () => { meMode = 500; return json(403, {}); }); await cancelNow();
    assert.ok($(".farm-applicant-detail")); assert.ok(text().includes("가상 지원자 1"));
    assert.ok($(".farm-selection-controls"), "선정 영역 유지"); assert.match(panel().textContent, /로그인 상태를 확인하지 못했어요/);
    await settle(30); assert.equal(cancelCalls(fx).length, 1);
  });
  test("POST 403·같은 고용주 → 선택한 지원자 상세 위치·선정 영역 유지", async () => {
    await toApplicant(); fx.on("POST", CANCEL_URL(), json(403, {})); await cancelNow();
    assert.ok($(".farm-applicant-detail h3")?.textContent.includes("가상 지원자 1")); assert.ok($(".farm-selection-controls"));
    assert.ok(byText(container, "button", "지원자 목록으로"), "목록으로 돌아가지 않음");
  });
});
