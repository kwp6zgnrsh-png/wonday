// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 이 날짜 지원자 조회 → 지원자 상세 → 조기 종료 기록 연결을 확인한다(검증자 작성, 2026-12-02).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록만 한다). 실제 브라우저·Security 체인은 검증하지 않는다.
// App에는 focus 때 /me를 확인하는 훅이 여럿 있으므로 일회성 /me 응답 대신 meMode로 '그 시점 서버의 /me 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, contact, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { SELECT_URL, selectCalls } from "./farm-selection-support.mjs";
import { ACTUAL, CSRF_URL, EARLY_END_TIMEOUT, EARLY_END_URL, ME_URL, bodyOf, earlyEndCalls, flow, receiptBody, selectedDetail } from "./farm-early-end-support.mjs";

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
const panel = () => $('[aria-label="개인별 조기 종료 기록"]');
const dialog = () => $('[role=dialog][aria-label="조기 종료 기록 확인"]');
const TRIGGER = "조기 종료 기록", RETRY = "같은 내용으로 조기 종료 결과 확인";
const button = label => panel() && [...panel().querySelectorAll("button")].find(b => b.textContent.trim() === label && !b.closest("[role=dialog]"));
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return meMode === 500 || meMode === 403 ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
async function releaseMe(next) { const gate = meGate; meMode = next; gate?.resolve(); await settle(); }
const DATE_LIST = () => $('[aria-label="2026-12-20 모집 현황"]');
async function toApplicant(start = true) {
  if (start) {
    container = document.createElement("div"); document.body.append(container); root = createRoot(container);
    await act(async () => { root.render(h(App)); }); await settle();
    await press(byText(container, ".studio-links button", agriworkName));
  }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  await press(byText(DATE_LIST(), "button", "이 날짜 지원자 조회"));
  await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
  assert.ok($(".farm-applicant-detail"), "지원자 상세: " + text().slice(0, 300));
}
async function fill(time = "14:00", reason = "FARM_CIRCUMSTANCES", detail = "농장 사정으로 중단") {
  await act(async () => { setInput(dialog().querySelector('input[type="time"]'), time); }); await settle(2);
  const select = dialog().querySelector("select");
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, reason); select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(2);
  if (detail !== null) { await act(async () => { setInput(dialog().querySelector("textarea"), detail); }); await settle(2); }
}
async function recordNow() { await press(button(TRIGGER)); assert.ok(dialog(), "확인창"); await fill(); await press(dialog().querySelector("button.primary")); }
const FARM = { reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 중단" };

describe("PR #94: App의 성공 후 상세·집계 재조회와 포커스", () => {
  for (const moveFocus of [false, true]) {
    test("상세 응답 지연 중에도 패널을 보존하고 " + (moveFocus ? "외부 포커스를 유지" : "결과 포커스를 유지"), async () => {
      await toApplicant(); await press(button(TRIGGER)); await fill();
      const post = deferred(); fx.on("POST", EARLY_END_URL(), post.promise);
      await act(async () => { click(dialog().querySelector("button.primary")); });
      for (let i = 0; i < 30 && earlyEndCalls(fx).length === 0; i++) await settle(2);
      assert.equal(earlyEndCalls(fx).length, 1);
      const original = panel(); assert.ok(document.activeElement === original);
      const d = detailCalls(fx).length, l = listCalls(fx).length, m = mineCalls(fx).length;
      const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
      post.resolve(json(200, receiptBody({}, FARM))); await settle();
      assert.ok(panel() === original); assert.ok(document.activeElement === original);
      assert.ok(detailCalls(fx).length > d); assert.ok(listCalls(fx).length > l); assert.ok(mineCalls(fx).length > m);
      const other = byText(container, "button", "지원자 목록으로");
      if (moveFocus) other.focus();
      get.resolve(json(200, selectedDetail())); await settle();
      assert.ok(panel() === original); assert.match(panel().textContent, /조기 종료를 기록했어요/);
      assert.ok(document.activeElement === (moveFocus ? other : original));
      assert.equal(earlyEndCalls(fx).length, 1);
    });
  }
});

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([EARLY_END_TIMEOUT, 15000]); member = EMPLOYER; meMode = "member"; meGate = null; detailBody = () => selectedDetail();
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
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/early-end") || u.includes("/applications") || u.includes("/api/farm/auth/") || u.includes("/complet")), [], "조기 종료·지원자·농업 인증·완료 경로는 모두 모의");
  assert.deepEqual(fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/early-end") && !c.url.endsWith("/selection")), [], "조기 종료·선정 외 POST(정상 완료 등) 없음");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!value.includes(CSRF.token) && !value.includes("농장 사정으로 중단") && !value.includes("8001") && !value.includes("010-"), "브라우저 저장소에 토큰·사유·결과·번호 없음: " + store.key(i));
  }
  assert.ok(!/early-end|7001|8001/.test(location.href), "URL에 근무·결과 없음");
});

describe("연결·성공", () => {
  test("지원자 상세 진입만으로 POST·CSRF 없음, 확정 → POST 1회 → 같은 상세에 결과, 상세·명단·내 공고 재조회", async () => {
    await toApplicant();
    assert.ok(button(TRIGGER)); assert.equal(earlyEndCalls(fx).length, 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0);
    const d = detailCalls(fx).length, l = listCalls(fx).length, m = mineCalls(fx).length;
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({}, FARM)));
    await recordNow();
    assert.equal(earlyEndCalls(fx).length, 1);
    assert.deepEqual(bodyOf(earlyEndCalls(fx)[0]), { actualEndAt: ACTUAL, ...FARM });
    assert.match(panel().textContent, /조기 종료를 기록했어요. 근무 7001 · 변경 8001/);
    assert.match(panel().textContent, /실제 종료: 2026-12-20 14:00:00 \(Asia\/Seoul\)/); assert.match(panel().textContent, /최초 기록: 2026-12-20 14:10:00/);
    assert.ok(detailCalls(fx).length > d + 1, "확인 GET + 성공 뒤 상세 재조회");
    assert.ok(listCalls(fx).length > l, "명단 재조회"); assert.ok(mineCalls(fx).length > m, "공고 집계 재조회");
  });

  test("성공 뒤 날짜 목록으로 나갔다 같은 지원자 재진입 → 결과 유지, POST 없음", async () => {
    await toApplicant(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody({}, FARM))); await recordNow();
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    await press(byText(DATE_LIST(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, /변경 8001/); assert.equal(earlyEndCalls(fx).length, 1);
  });

  test("POST 전송 중 날짜 목록으로 나가면 요청 중단 → 모집 마감 사용 가능, 재진입 시 미확정·같은 내용 재확인만", async () => {
    await toApplicant(); const reply = deferred(); fx.on("POST", EARLY_END_URL(), reply.promise);
    await press(button(TRIGGER)); await fill("15:30:15", "OTHER", null);
    await act(async () => { click(dialog().querySelector("button.primary")); });
    for (let i = 0; i < 20 && earlyEndCalls(fx).length === 0; i++) await settle(2);
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    assert.equal(earlyEndCalls(fx)[0].signal.aborted, true, "상세 이탈로 전송 요청 중단");
    const close = byText(DATE_LIST(), "button", "모집 마감");
    assert.ok(close && !close.disabled, "진행 중 조기 종료가 없으므로 모집 마감 사용 가능");
    await press(byText(DATE_LIST(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, /조기 종료 여부가 아직 확정되지 않았어요/);
    assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({ effectiveAt: "2026-12-20T06:30:15Z" }, { reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null })));
    await press(button(RETRY));
    assert.equal(earlyEndCalls(fx)[1].init.body, earlyEndCalls(fx)[0].init.body);
    assert.equal(bodyOf(earlyEndCalls(fx)[1]).actualEndAt, "2026-12-20T15:30:15+09:00");
  });

  test("기한 초과(EARLY_END_DEADLINE_PASSED) → 문의 안내, 정상 완료 요청·자동 재전송 없음", async () => {
    await toApplicant(); fx.on("POST", EARLY_END_URL(), json(409, { code: "EARLY_END_DEADLINE_PASSED" })); await recordNow();
    assert.match(panel().textContent, /담당자에게 문의/); assert.match(panel().textContent, /정상 완료로 자동 변경하지 않아요/);
    await settle(30); assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  });

  test("기존 연락처 조회 권한 유지: 조기 종료 전 전체 번호 조회 가능, 기록 뒤 번호는 다시 숨겨지고 상세 이탈 뒤에도 남지 않음", async () => {
    fx.always("GET", DETAIL_URL(101) + "/contact", () => json(200, contact(1)));
    await toApplicant();
    await press(byText(container, ".farm-applicant-contact button", "전체 연락처 조회"));
    assert.ok(text().includes(contact(1).phone), "조기 종료 연결 뒤에도 기존 연락처 조회 동작");
    fx.on("POST", EARLY_END_URL(), json(200, receiptBody({}, FARM))); await recordNow();
    assert.ok(!text().includes(contact(1).phone), "기록 뒤 상세 재조회로 번호 숨김(자동 재조회 없음)");
    assert.equal(fx.calls.filter(c => c.url.endsWith("/contact")).length, 1, "연락처 자동 재조회 없음");
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    assert.ok(!text().includes(contact(1).phone), "이탈 뒤 번호 없음");
  });
});

describe("focus 확인: 모든 훅의 /me에 같은 서버 상태 적용", () => {
  test("focus 한 번에 /me만 여러 번(훅별), 조기 종료 POST·CSRF 없음", async () => {
    await toApplicant(); const mark = fx.calls.length;
    await windowEvent("focus");
    const later = flow({ calls: fx.calls.slice(mark) });
    assert.ok(later.length >= 2 && later.every(x => x === "me"), "본인 확인만: " + later.join(","));
  });

  for (const status of ["member", 500]) {
    test("선정 POST 진행 중 모든 /me 확인 대기·" + (status === "member" ? 200 : 500) + " → 선정 요청 유지·같은 상세 DOM", async () => {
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
      assert.equal(earlyEndCalls(fx).length, 0);
    });
  }

  test("미확정 상태에서 focus /me 500 → 조기 종료 패널만 차단(기록 숨김), 지원자 상세 유지, 다음 200 뒤 미확정 그대로", async () => {
    await toApplicant(); fx.on("POST", EARLY_END_URL(), json(503, {})); await recordNow();
    assert.match(panel().textContent, /아직 확정되지 않았어요/);
    meMode = 500; await windowEvent("focus");
    assert.ok($(".farm-applicant-detail"), "지원자 상세 유지");
    assert.ok(!panel().textContent.includes("아직 확정되지 않았어요")); assert.ok(button("로그인 상태 확인"));
    meMode = "member"; await windowEvent("focus");
    assert.match(panel().textContent, /아직 확정되지 않았어요/); assert.equal(earlyEndCalls(fx).length, 1);
  });

  for (const result of [403, "other", "logout"]) {
    test("성공 뒤 focus " + result + " → 지원자 개인정보·결과 숨김, 다음 blur·500으로 해제 안 됨, 같은 고용주 확인 뒤에만 복구", async () => {
      await toApplicant(); fx.on("POST", EARLY_END_URL(), json(200, receiptBody({}, FARM))); await recordNow();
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
      assert.equal(earlyEndCalls(fx).length, 1, "복구만으로 POST 없음");
    });
  }

  test("POST 401 → 공고 상세 전체 숨김, 로그인 확인 뒤 같은 고용주면 다시 준비 가능(자동 재전송 없음)", async () => {
    await toApplicant(); fx.on("POST", EARLY_END_URL(), json(401, {})); await recordNow();
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!$(".farm-employer-job-detail")); assert.ok(!text().includes("가상 지원자 1"));
    await windowEvent("focus");
    for (const label of ["로그인 상태 확인", "로그인 상태 다시 확인"]) { const b = byText(container, "button", label); if (b && !panel()) await press(b); }
    if (!panel()) await toApplicant(false);
    assert.ok(button(TRIGGER), "새 확인창으로 다시 준비: " + (panel()?.textContent ?? "").slice(0, 200));
    await settle(30); assert.equal(earlyEndCalls(fx).length, 1, "자동 재전송 없음");
  });
});
