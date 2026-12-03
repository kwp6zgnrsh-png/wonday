// PR #91 피드백 2건(로그인 확인 후 보관 결과 복구, 성공 후 재조회 포커스 유지) App 수준 보강 검증(검증자 작성, 2026-12-02).
// App.tsx 전체를 jsdom에서 렌더링하고 모든 fetch는 모의한다. 실제 브라우저의 포커스·창 이벤트, 실제 서버·DB는 검증하지 않는다.
// App의 여러 훅이 /me를 호출하므로 meMode·member로 '그 시점 서버의 /me 상태'를 모든 /me 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, ME_URL, PREVIEW_URL, SCHEDULE, SCHEDULE2, bodyOf, cancelCalls, keyOf, previewBody, receiptBody } from "./farm-work-cancel-all-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const P1 = (status = "OPEN", pendingCount = 1, confirmedCount = 2) => empPosting(1, { title: "[가상] 사과 수확", schedules: [
  empSchedule(SCHEDULE, "2026-12-20", { applicantCount: 4, pendingCount, confirmedCount, status, recruiting: status === "OPEN" }),
  empSchedule(SCHEDULE2, "2026-12-21")] });
const RESULT = /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/;
let fx, clock, root, container, member, mine, meMode, meGate, windowEvents, restoreSpy;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const section = (date = "2026-12-20") => $(`[aria-label="${date} 모집 현황"]`);
const cancelPanel = date => section(date)?.querySelector('[aria-label="날짜 전체 작업 취소"]');
const dialog = () => $('[role=dialog][aria-label="날짜 전체 작업 취소 확인"]');
const cancelButton = (label = "이 날짜 작업 전체 취소", date) => cancelPanel(date) && byText(cancelPanel(date), "button", label);
const RETRY = "같은 요청으로 전체 취소 결과 확인";
async function toDetail(start = true) {
  if (start) {
    container = document.createElement("div"); document.body.append(container); root = createRoot(container);
    await act(async () => { root.render(h(App)); }); await settle();
    await press(byText(container, ".studio-links button", agriworkName));
  }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section(), "날짜별 모집 현황: " + text().slice(0, 300));
}
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function cancelNow() {
  fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
  await press(cancelButton()); assert.ok(dialog(), "확인창");
  await choose(dialog().querySelectorAll("select")[0], "FARM_CIRCUMSTANCES");
  await act(async () => { setInput(dialog().querySelector("textarea"), "농장 사정으로 취소"); }); await settle(2);
  await press(dialog().querySelector("button.primary"));
}
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return meMode === 500 || meMode === 403 ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
const loginCheck = () => byText(container, "button", "로그인 상태 확인");
// 창·문서 이벤트를 테스트가 보내지 않았는지 기록한다(App 내부가 보낸 것도 포함).
const trackedEvents = ["focus", "blur", "pageshow", "pagehide", "visibilitychange"];

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); member = EMPLOYER; mine = () => mineBody([P1()]); meMode = "member"; meGate = null;
  fx.always("GET", ME_URL, () => { if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); } return meReply(); })
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => typeof mine === "function" ? json(200, mine()) : mine);
  windowEvents = [];
  for (const target of [window, document]) {
    const original = target.dispatchEvent.bind(target);
    target.dispatchEvent = event => { if (trackedEvents.includes(event.type)) windowEvents.push(event.type); return original(event); };
    target.__restoreDispatch = () => { delete target.dispatchEvent; };
  }
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); window.__restoreDispatch(); document.__restoreDispatch();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/work-cancellations") || u.includes("/api/farm/auth/") || u.includes("/job-postings/mine")), [], "전체 취소·인증·내 공고 경로 모두 모의");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!/[0-9a-f]{8}-[0-9a-f]{4}-4/i.test(value) && !value.includes(CSRF.token) && !value.includes("농장 사정으로 취소"), "브라우저 저장소에 키·토큰·사유 없음");
  }
});

describe("로그인 확인 후 보관 결과 복구(창 이벤트 없음)", () => {
  for (const status of [401, 403]) {
    test("성공 → 재확인 " + status + " → '로그인 상태 확인'만 누름 → 같은 고용주: 성공 인원·개별 기록 복구, focus/pageshow/visibility 이벤트 0, 추가 POST 0, 키·본문 동일", async () => {
      await toDetail(); fx.on("POST", CANCEL_URL(), () => { mine = () => mineBody([P1("CLOSED", 0, 0)]); return json(200, receiptBody()); });
      await cancelNow();
      assert.match(cancelPanel().textContent, RESULT);
      fx.on("POST", CANCEL_URL(), json(status, {}));
      await press(cancelButton(RETRY));
      assert.ok(!text().includes("새 취소 2명"), "인증 거절 직후 결과 숨김");
      windowEvents.length = 0; const posts = cancelCalls(fx).length;
      await press(loginCheck());
      if (!section()) await toDetail(false); // 인증 재확인으로 화면이 바뀌면 사용자가 다시 들어온다(클릭만, 창 이벤트 없음)
      assert.match(cancelPanel().textContent, RESULT, "같은 고용주 결과 복구");
      const details = cancelPanel().querySelector("details");
      assert.ok(details, "개별 취소 기록 복구"); assert.match(details.textContent, /개별 취소 기록 2건 확인/); assert.match(details.textContent, /근무 7001/);
      assert.ok(cancelButton(RETRY), "같은 요청 재확인 경로 복구");
      assert.deepEqual(windowEvents, [], "창·문서 focus/blur/pageshow/pagehide/visibilitychange 이벤트 없음");
      assert.equal(cancelCalls(fx).length, posts, "복구만으로 POST 없음");
      fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
      await press(cancelButton(RETRY));
      const calls = cancelCalls(fx);
      assert.equal(keyOf(calls.at(-1)), keyOf(calls[0])); assert.equal(calls.at(-1).init.body, calls[0].init.body, "최초 키·본문 보존");
    });
  }

  test("로그인 확인 결과가 근로자(같은 ID 포함) → 이전 고용주 결과·개별 기록 미노출, POST 없음", async () => {
    await toDetail(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await cancelNow();
    fx.on("POST", CANCEL_URL(), json(401, {})); await press(cancelButton(RETRY));
    for (const who of [WORKER, { ...EMPLOYER, role: "WORKER" }]) {
      member = who; const b = loginCheck(); if (b) await press(b);
      assert.ok(!text().includes("새 취소 2명") && !text().includes("개별 취소 기록"), "근로자 확인으로 이전 고용주 자료 미노출: " + who.id);
    }
    assert.equal(cancelCalls(fx).length, 2);
    assert.deepEqual(windowEvents, []);
  });

  test("미확정(503) → 재확인 401 → 로그인 확인(같은 고용주) → 미확정·같은 요청 확인만 유지, 키·본문 동일", async () => {
    await toDetail(); fx.on("POST", CANCEL_URL(), json(503, {})); await cancelNow();
    assert.match(cancelPanel().textContent, /아직 확정되지 않았어요/);
    fx.on("POST", CANCEL_URL(), json(401, {})); await press(cancelButton(RETRY));
    await press(loginCheck());
    if (!section()) await toDetail(false);
    assert.match(cancelPanel().textContent, /아직 확정되지 않았어요/, "미확정 유지");
    assert.ok(!cancelButton(), "미확정 중 새 요청 버튼 없음");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(cancelButton(RETRY));
    const calls = cancelCalls(fx);
    assert.equal(calls.length, 3); assert.equal(keyOf(calls[2]), keyOf(calls[0])); assert.equal(calls[2].init.body, calls[0].init.body);
    assert.match(cancelPanel().textContent, RESULT);
    assert.deepEqual(windowEvents, []);
  });
});

describe("성공 후 재조회의 자료·포커스 유지", () => {
  test("재조회 일시적 500 → 같은 패널 DOM·사용자 포커스 유지, 오류 안내와 기존 결과 함께 표시", async () => {
    await toDetail(); const original = cancelPanel();
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await cancelNow();
    for (let i = 0; i < 20 && cancelCalls(fx).length === 0; i++) await settle(2);
    const target = byText(section("2026-12-21"), "button", "이 날짜 지원자 조회");
    await act(async () => { target.focus(); });
    const refetch = deferred(); mine = refetch.promise;
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(cancelPanel() === original && document.activeElement === target, "재조회 대기 중 DOM·포커스 유지");
    refetch.resolve(json(500, {})); await settle();
    assert.ok(cancelPanel() === original, "500 뒤에도 같은 패널 DOM");
    assert.ok(document.activeElement === target, "500 뒤에도 사용자 포커스 유지");
    assert.match(cancelPanel().textContent, RESULT);
    assert.ok(byText(container, ".farm-employer-query button", "다시 조회"), "오류 안내");
  });

  for (const status of [401, 403]) {
    test("성공 뒤 재조회 " + status + " → 이전 공고·날짜·결과 숨김(보관 결과 노출 없음)", async () => {
      await toDetail(); fx.on("POST", CANCEL_URL(), () => { mine = json(status, {}); return json(200, receiptBody()); });
      await cancelNow(); await settle(30);
      assert.ok(!section(), "인증 오류에는 날짜 패널 숨김"); assert.ok(!text().includes("새 취소 2명"));
      assert.ok(!text().includes("[가상] 사과 수확") || !section(), "이전 공고 자료 숨김");
    });
  }

  test("재조회 응답이 다른 고용주로 확인(/me 다른 회원) → 이전 자료 숨김", async () => {
    await toDetail();
    fx.on("POST", CANCEL_URL(), () => { mine = () => { member = OTHER; return mineBody([P1("CLOSED", 0, 0)]); }; return json(200, receiptBody()); });
    await cancelNow(); await settle(30);
    assert.ok(!text().includes("새 취소 2명"), "다른 회원 확인 뒤 이전 고용주 결과 없음");
    assert.ok(!section(), "이전 고용주 날짜 패널 없음");
  });

  test("성공 뒤 재조회 대기 중 pagehide → 이전 공고·결과 즉시 숨김, 늦은 응답으로 다시 나타나지 않음", async () => {
    await toDetail();
    const refetch = deferred();
    fx.on("POST", CANCEL_URL(), () => { mine = refetch.promise; return json(200, receiptBody()); });
    await cancelNow();
    assert.match(cancelPanel().textContent, RESULT);
    const e = new window.Event("pagehide"); Object.defineProperty(e, "persisted", { value: true });
    await act(async () => { window.dispatchEvent(e); }); await settle();
    assert.ok(!section(), "pagehide 즉시 날짜 패널 숨김"); assert.ok(!text().includes("새 취소 2명"));
    refetch.resolve(json(200, mineBody([P1("CLOSED", 0, 0)]))); await settle();
    assert.ok(!section(), "중단된 늦은 응답으로 다시 표시하지 않음");
  });
});

describe("관찰: 로그인 확인 응답 전 창 blur", () => {
  test("로그인 확인 /me 대기 중 blur → /me 200(같은 고용주) 도착 → 창이 blur인 동안 보관 결과 표시 여부 기록", async () => {
    await toDetail(); fx.on("POST", CANCEL_URL(), json(200, receiptBody())); await cancelNow();
    fx.on("POST", CANCEL_URL(), json(401, {})); await press(cancelButton(RETRY));
    meMode = "pending"; meGate = null;
    await act(async () => { click(loginCheck()); }); await settle(4);
    await windowEvent("blur");
    const gate = meGate; meMode = "member"; gate?.resolve(); await settle(30);
    if (!section()) await toDetail(false);
    // 다른 패널 훅(모집 마감 등)은 blur 동안 차단한다. 전체 취소 결과가 blur 동안에도 보이는지만 기록한다(OBSERVATIONS 참고).
    const visibleWhileBlurred = !!cancelPanel()?.textContent.match(RESULT);
    console.log("PR91-OBSERVE blur-restore visibleWhileBlurred=" + visibleWhileBlurred + " closePanelBlocked=" + /로그인 상태/.test(section()?.querySelector('[aria-label="날짜별 모집 마감"]')?.textContent ?? ""));
    assert.equal(cancelCalls(fx).length, 2, "어떤 경우에도 자동 POST 없음");
  });
});
