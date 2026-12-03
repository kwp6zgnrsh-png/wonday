// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 작업군 수정 연결을 확인한다(검증자 작성, 2026-12-03).
// 모든 fetch는 모의 함수다. 여러 훅이 focus 때 각각 /me를 부르므로 meMode로 '그 시점 서버 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { mineCalls } from "./farm-employer-support.mjs";
import { CSRF_URL, DATE, FROM, ME_URL, MINE_URL, PUT_URL, TO, TO2, UPDATE_TIMEOUT, bodyOf, body, mine as mineOf, posting, putCalls, receipt, removed, s1, s2, saved } from "./farm-work-group-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const { workGroupName: NAME } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }, AS_WORKER = { ...WORKER, id: EMPLOYER.id };
let fx, clock, root, container, member, mine, meMode, meGate;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent;
const section = () => $(`[aria-label="${DATE} 모집 현황"]`);
const panel = () => $(".farm-work-group-update");
const ptext = () => panel()?.textContent ?? "";
const trigger = () => panel() && byText(panel(), "button", "작업군 수정");
const dialog = () => $("[role=dialog]");
const select = () => dialog().querySelector("select[name=workGroupId]");
async function choose(v) { await act(async () => { const el = select(); Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(3); }
async function toDetail(start = true) {
  if (start) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => { root.render(h(App)); }); await settle(); await press(byText(container, ".studio-links button", agriworkName)); }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section(), text().slice(0, 300));
}
async function toConfirm(g = TO) { await press(trigger()); assert.ok(dialog(), ptext()); await choose(g); await press(byText(dialog(), "button", "변경 내용 확인")); assert.equal(dialog().getAttribute("aria-label"), "작업군 변경 내용 확인"); }
const confirm = () => press(byText(dialog(), "button", "작업군 변경 확정"));
const onPut = r => fx.on("PUT", PUT_URL(), r);
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return typeof meMode === "number" ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
async function releaseMe(next = "member") { const g = meGate; meMode = next; g?.resolve(); await settle(); }
async function inflight(late = false) { await toDetail(); await toConfirm(); const d = late ? lateIgnoringAbort() : deferred(); onPut(d.promise); await confirm(); await waitPut(1); return d; }
const okPut = () => onPut(() => { mine = () => json(200, mineOf(saved(), "2026-12-10T00:02:00Z")); return json(200, receipt()); });
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]);
  member = EMPLOYER; mine = () => json(200, mineOf()); meMode = "member"; meGate = null;
  fx.always("GET", ME_URL, () => { if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); } return meReply(); })
    .always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", MINE_URL, () => mine());
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/work-group") || u.includes("/api/farm/auth/")), []);
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) { const v = store.getItem(store.key(i)) ?? ""; assert.ok(!v.includes(CSRF.token) && !v.includes(TO) && !v.includes("expectedSchedules"), "저장소에 토큰·초안 없음: " + store.key(i)); }
  assert.ok(!/HARVEST|expected/.test(location.href));
});

describe("상세 연결", () => {
  test("공고당 패널 하나, 진입만으로 CSRF·PUT 없음, 기존 날짜별 동작 유지", async () => { await toDetail(); assert.equal(container.querySelectorAll(".farm-work-group-update").length, 1); assert.ok(ptext().includes(NAME(FROM))); for (const t of ["이 날짜 지원자 조회", "날짜·시간 수정", "모집 마감", "이 날짜 작업 전체 취소"]) assert.ok(byText(section(), "button", t), t); assert.equal(putCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL)); });
  test("확정 → PUT 1회(REMOVED 포함 본문) → 재조회, 같은 상세·패널, 결과·포커스", async () => { await toDetail(); await toConfirm(); const same = panel(), before = mineCalls(fx).length; okPut(); await confirm(); assert.equal(putCalls(fx).length, 1); assert.deepEqual(bodyOf(putCalls(fx)[0]), body()); assert.ok(mineCalls(fx).length > before); assert.ok(panel() === same); assert.match(ptext(), /마지막으로 확인한 저장 결과/); assert.ok(!dialog()); assert.ok(panel().contains(document.activeElement), "포커스가 패널에 있음"); });
  test("성공 뒤 재조회 동안 옮긴 포커스를 뺏지 않음", async () => { await toDetail(); await toConfirm(); const post = deferred(), refresh = deferred(); onPut(post.promise); await confirm(); await waitPut(1); await press(byText(dialog(), "button", "입력창 닫기")); const target = byText(section(), "button", "이 날짜 지원자 조회"); await act(async () => target.focus()); mine = () => refresh.promise; post.resolve(json(200, receipt())); await settle(); refresh.resolve(json(200, mineOf(saved()))); await settle(); assert.ok(document.activeElement === target); assert.match(ptext(), /마지막으로 확인한/); });
  test("성공 뒤 재조회 500 → 결과 유지, PUT 추가 없음", async () => { await toDetail(); await toConfirm(); onPut(() => { mine = () => json(500, {}); return json(200, receipt()); }); await confirm(); assert.match(ptext(), /마지막으로 확인한/); assert.equal(putCalls(fx).length, 1); });
  test("충돌 → 비교 500 → 성공 → 재확정", async () => { await toDetail(); await toConfirm(); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); mine = () => json(500, {}); await press(byText(dialog(), "button", "최신 공고와 비교")); assert.equal(select().value, TO); mine = () => json(200, mineOf(posting({ schedules: [removed(), s2(), s1({ termsVersion: 6 })] }))); await press(byText(dialog(), "button", "최신 공고와 비교")); assert.equal(select().value, TO); assert.equal(putCalls(fx).length, 1); await press(byText(dialog(), "button", "변경 내용 확인")); onPut(json(200, receipt({ schedules: receipt().schedules.map(x => x.workScheduleId === 11 ? { ...x, termsVersion: 7 } : x) }))); await confirm(); assert.equal(bodyOf(putCalls(fx)[1]).expectedSchedules[0].termsVersion, 6); });
  test("준비 조회 대기 중 공고 새로고침 → 늦은 준비 응답은 창을 열지 않고 다시 열 수 있음", async () => { await toDetail(); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger()); mine = () => json(200, mineOf()); await press(byText(container, "button", "내 공고 새로고침")); prep.resolve(json(200, mineOf())); await settle(); assert.ok(!dialog()); await press(trigger()); assert.ok(dialog()); });
  test("작업군 준비 중 → 일정 수정·모집 마감·전체 취소 창이 함께 열리지 않음", async () => { await toDetail(); const prep = deferred(); mine = () => prep.promise; await press(trigger()); for (const t of ["날짜·시간 수정", "모집 마감", "이 날짜 작업 전체 취소"]) { const b = byText(section(), "button", t); if (!b.disabled) await press(b); } assert.ok(!dialog()); mine = () => json(200, mineOf()); prep.resolve(json(200, mineOf())); await settle(); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); });
  test("일정 수정 창이 열려 있으면 작업군 창이 열리지 않음", async () => { await toDetail(); await press(byText(section(), "button", "날짜·시간 수정")); assert.ok(dialog(), "일정 수정 창"); const n = fx.calls.length; await press(trigger()); assert.equal(fx.calls.length, n); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); });
  test("작업군 저장 중 → 일정 수정·모집 마감·전체 취소 잠금, 끝나면 해제", async () => { const d = await inflight(); await press(byText(dialog(), "button", "입력창 닫기")); const names = ["날짜·시간 수정", "모집 마감", "이 날짜 작업 전체 취소"]; for (const t of names) assert.ok(byText(section(), "button", t).disabled, t); d.resolve(json(200, receipt())); await settle(); for (const t of names) assert.ok(!byText(section(), "button", t).disabled, t); });
  test("저장 전송 중 창을 연 채 세션 확인이 끝나면 예전 창이 남지 않음", async () => { const d = await inflight(); await windowEvent("focus"); d.resolve(json(200, receipt())); await settle(); assert.ok(!dialog()); assert.match(ptext(), /마지막으로 확인한/); });
  // D-1 App 일반 회귀: 공고 재조회가 저장 성공 뒤 창 닫기를 무효화하지 않는다.
  test("저장 중 창을 연 채 공고 재조회가 끝나도 성공 뒤 입력창이 남지 않음", async () => {
    const d = await inflight(), same = panel(), request = putCalls(fx)[0];
    mine = () => json(200, mineOf(posting(), "2026-12-10T00:01:00Z"));
    await press(byText(container, "button", "내 공고 새로고침"));
    assert.strictEqual(panel(), same); assert.ok(!request.signal.aborted);
    d.resolve(json(200, receipt())); await settle();
    assert.match(ptext(), /마지막으로 확인한/); assert.ok(!dialog());
    assert.strictEqual(panel(), same); assert.ok(!request.signal.aborted); assert.equal(putCalls(fx).length, 1);
  });
});

describe("진행 요청 수명", () => {
  test("PUT 대기 + 재조회 대기 + focus + /me 대기 → 요청·패널 유지, 같은 요청 성공", async () => { const d = await inflight(), same = panel(), refresh = deferred(); await press(byText(dialog(), "button", "입력창 닫기")); mine = () => refresh.promise; await press(byText(container, "button", "내 공고 새로고침")); await focusPending(); assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(panel() === same); assert.ok(!/마지막으로 확인한|미확정|초안을/.test(ptext())); refresh.resolve(json(200, mineOf())); await releaseMe(); assert.ok(!putCalls(fx)[0].signal.aborted); mine = () => json(200, mineOf(saved())); d.resolve(json(200, receipt())); await settle(30); assert.ok(panel() === same); assert.match(ptext(), /마지막으로 확인한/); assert.equal(putCalls(fx).length, 1); });
  for (const mode of [500, "timeout"]) test("PUT 대기 + 세션 확인 일시 실패(" + mode + ") → 중단 없음, '로그인 상태 확인'으로 복구", async () => { const d = await inflight(); if (mode === 500) { meMode = 500; await windowEvent("focus"); } else { await focusPending(); await act(async () => clock.fire(15000)); await settle(); } assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(panel()); meMode = "member"; d.resolve(json(200, receipt())); await settle(); await press(byText(panel(), "button", "로그인 상태 확인")); assert.ok(!dialog()); await windowEvent("focus"); assert.match(ptext(), /마지막으로 확인한/); assert.equal(putCalls(fx).length, 1); });
  for (const ev of ["blur", "pagehide"]) test(ev + " → 중단, 늦은 성공 무시, 복귀 뒤 미확정만", async () => { const d = await inflight(true); await windowEvent(ev); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); if (ev === "pagehide") { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); await act(async () => window.dispatchEvent(e)); await settle(); } await windowEvent("focus"); assert.match(ptext(), /미확정/); assert.ok(!ptext().includes("마지막으로 확인한")); assert.ok(!dialog()); });
  test("다른 화면으로 이탈 → 중단, 돌아오면 미확정", async () => { const d = await inflight(true); await press(byText(dialog(), "button", "입력창 닫기")); await press(byText(container, ".bottom-nav button", "내 공고")); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); await toDetail(false); assert.match(ptext(), /미확정/); assert.equal(putCalls(fx).length, 1); });
  test("성공 → 이탈 → 복귀해도 이전 성공 유지, 다른 작업군 이탈 중단은 미확정으로 구분", async () => { await toDetail(); await toConfirm(); okPut(); await confirm(); await toConfirm(TO2); onPut(lateIgnoringAbort().promise); await confirm(); await waitPut(2); await press(byText(dialog(), "button", "입력창 닫기")); await press(byText(container, ".bottom-nav button", "내 공고")); await toDetail(false); assert.match(ptext(), /마지막으로 확인한 저장 결과/); assert.match(ptext(), /미확정/); });
});

describe("계정 변경과 복구", () => {
  const hiddenNow = () => assert.ok(!/미확정|초안을|마지막으로 확인한/.test(text()), text().slice(0, 300));
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("PUT 대기 중 " + l + " → 중단·미노출, 일시 실패로 풀리지 않음, 같은 고용주 로그인 확인으로 복구·PUT·창 없음", async () => { const d = await inflight(true); member = who; await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); hiddenNow(); assert.ok(!dialog()); meMode = 500; await windowEvent("focus"); hiddenNow(); meMode = "member"; member = EMPLOYER; await press(byText(container, "button", "로그인 상태 확인")); if (!section()) await toDetail(false); assert.match(ptext(), /미확정/); assert.ok(!dialog()); assert.equal(putCalls(fx).length, 1); });
  for (const st of [401, 403]) for (const who of ["같은 고용주", "다른 고용주", "같은 ID 근로자", "확인 실패"]) test(`이전 성공 뒤 PUT ${st} → 로그인 확인 → ${who}`, async () => { await toDetail(); await toConfirm(); okPut(); await confirm(); await toConfirm(TO2); onPut(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await confirm(); hiddenNow(); assert.ok(!dialog()); member = who === "다른 고용주" ? OTHER : who === "같은 ID 근로자" ? AS_WORKER : EMPLOYER; if (who === "확인 실패") meMode = 500; await press(byText(container, "button", "로그인 상태 확인")); if (who === "같은 고용주") { if (!section()) await toDetail(false); assert.ok(!dialog(), "재인증만으로 창이 생기지 않음"); assert.match(ptext(), /마지막으로 확인한/); assert.match(ptext(), /초안을 보관/); assert.ok(!ptext().includes("HTTP")); await press(trigger()); assert.equal(select().value, TO2); } else hiddenNow(); assert.equal(putCalls(fx).length, 2); });
  test("같은 고용주의 기본 403 → 상세·선택 유지, 비교 필요", async () => { await toDetail(); await toConfirm(); onPut(json(403, {})); await confirm(); assert.equal(select().value, TO); assert.ok(byText(dialog(), "button", "최신 공고와 비교")); });
  test("입력 중 다른 고용주로 바뀌면 이전 사람의 선택값이 보이지 않음", async () => { await toDetail(); await press(trigger()); await choose(TO); member = OTHER; await windowEvent("focus"); hiddenNow(); assert.ok(!dialog()); });
});

// 2026-12-03 D-1~D-4·O-1 재검증에서 추가한 경계 검사
describe("재검증 보강", () => {
  test("입력창이 열린 채 pageshow만 발생 → 재인증 뒤 창 없음, 초안 유지, PUT 없음", async () => { await toDetail(); await toConfirm(); await windowEvent("pageshow"); assert.ok(!dialog()); assert.match(ptext(), /초안을 보관/); assert.equal(putCalls(fx).length, 0); });
  test("저장 중 pageshow만 발생 → 창 폐기, PUT 유지, 성공 표시", async () => { const d = await inflight(); await windowEvent("pageshow"); assert.ok(!dialog()); assert.ok(!putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.ok(!dialog()); assert.match(ptext(), /마지막으로 확인한/); assert.equal(putCalls(fx).length, 1); });
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("저장 중 pageshow에서 " + l + " 확인 → 중단·숨김", async () => { const d = await inflight(true); member = who; await windowEvent("pageshow"); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); assert.ok(!dialog()); assert.ok(!/미확정|초안을|마지막으로 확인한/.test(text())); });
  // D-5 App 일반 회귀: 다른 기능의 새 확인창을 늦은 작업군 응답이 침범하지 않는다.
  test("준비 중 탭 표시 이벤트(visible)만 발생 → 작업군·일정 수정 창을 다시 열 수 있음", async () => {
    await toDetail(); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger());
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    mine = () => json(200, mineOf());
    await press(byText(section(), "button", "날짜·시간 수정"));
    const scheduleDialog = dialog(); assert.ok(scheduleDialog, "이전 준비 응답을 기다리지 않고 일정 수정 창 열림");
    assert.match(scheduleDialog.getAttribute("aria-label"), /날짜·근무시간·휴게 수정/);
    prep.resolve(json(200, mineOf())); await settle();
    assert.strictEqual(dialog(), scheduleDialog, "늦은 응답이 다른 창을 닫거나 교체하지 않음");
    assert.equal(putCalls(fx).length, 0);
    await press(byText(scheduleDialog, "button", "돌아가기")); assert.ok(!dialog());
    await press(trigger()); assert.ok(dialog());
    assert.equal(dialog().getAttribute("aria-label"), "공고 작업군 수정");
    assert.equal(putCalls(fx).length, 0);
  });
});

describe("D-5 App 회귀: visible 확인과 저장 수명·정보 보호", () => {
  test("저장 중 visible만 발생 → 같은 PUT 유지·과거 창 미복원·성공 표시", async () => {
    const post = await inflight(), request = putCalls(fx)[0], same = panel();
    meMode = "pending"; meGate = null;
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    assert.ok(!dialog()); assert.strictEqual(panel(), same); assert.ok(!request.signal.aborted);
    await releaseMe(); post.resolve(json(200, receipt())); await settle();
    assert.match(ptext(), /마지막으로 확인한/); assert.ok(!dialog());
    assert.strictEqual(panel(), same); assert.ok(!request.signal.aborted); assert.equal(putCalls(fx).length, 1);
  });
  for (const [label, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) {
    test("저장 중 visible에서 " + label + " 확인 → 실제 요청 중단·초안·성공 숨김", async () => {
      const post = await inflight(true), request = putCalls(fx)[0]; member = who;
      await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
      assert.ok(request.signal.aborted); assert.ok(!dialog());
      post.resolve(json(200, receipt())); await settle();
      assert.ok(!/미확정|초안을|마지막으로 확인한/.test(text())); assert.ok(!dialog());
      assert.equal(putCalls(fx).length, 1);
    });
  }
});

// 2026-12-03 D-5 재검증에서 추가
describe("D-5 재검증 보강", () => {
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("이전 성공 뒤 다른 작업군 준비 중 visible에서 " + l + " 확인 → 이전 성공·초안 숨김, 늦은 응답이 창을 열지 않음", async () => { await toDetail(); await toConfirm(); okPut(); await confirm(); assert.match(ptext(), /마지막으로 확인한/); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger()); member = who; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); prep.resolve(json(200, mineOf(saved()))); await settle(); assert.ok(!dialog()); assert.ok(!/미확정|초안을|마지막으로 확인한/.test(text())); assert.equal(putCalls(fx).length, 1); });
});

describe("PR 리뷰: 모집 취소 경합과 편집기 안 반영 확인", () => {
  test("준비 뒤 한 날짜가같은 버전으로 모집 취소 → PUT 1회 성공·부모 자동 재조회", async () => {
    await toDetail(); await toConfirm();
    const before = mineCalls(fx).length;
    const latest = posting({ workGroupId: TO, schedules: [removed(),
      s2({ status: "REMOVED", recruiting: false }), s1({ termsVersion: 4 })] });
    onPut(() => {
      mine = () => json(200, mineOf(latest, "2026-12-10T00:03:00Z"));
      return json(200, receipt({ schedules: receipt().schedules.map(row => row.workScheduleId === 12
        ? { ...row, termsVersion: 1, changed: false } : row) }));
    });
    await confirm(); await settle(30);
    assert.match(ptext(), /마지막으로 확인한 저장 결과/);
    assert.match(ptext(), /변경 일정 1개/);
    assert.ok(!/미확정/.test(ptext()));
    assert.ok(!dialog());
    assert.ok(mineCalls(fx).length > before, "성공 후 부모 조회");
    assert.match($('[aria-label="2026-12-21 모집 현황"]').textContent, /모집 취소/);
    assert.equal(putCalls(fx).length, 1);
  });
  test("PUT 응답 유실 → 열린 편집기에서 반영 비교 → 날짜별 상태·인원 갱신, 추가 PUT 없음", async () => {
    await toDetail(); await toConfirm();
    onPut(new TypeError("response lost"));
    await confirm();
    assert.ok(dialog()); assert.match(ptext(), /미확정/);
    const latest = posting({ workGroupId: TO, schedules: [removed(),
      s2({ termsVersion: 2, status: "PAUSED", recruiting: false, applicantCount: 2, pendingCount: 2 }),
      s1({ termsVersion: 4 })] });
    mine = () => json(200, mineOf(latest, "2026-12-10T00:04:00Z"));
    const before = mineCalls(fx).length;
    await press(byText(dialog(), "button", "최신 공고와 비교")); await settle(30);
    assert.ok(mineCalls(fx).length >= before + 2, "비교 GET과 부모 재조회 GET");
    const date = $('[aria-label="2026-12-21 모집 현황"]');
    assert.match(date.textContent, /일시중단/);
    const counts = [...date.querySelectorAll("dl div")];
    assert.equal(counts.find(row => row.querySelector("dt").textContent === "지원자").querySelector("dd").textContent, "2명");
    assert.equal(counts.find(row => row.querySelector("dt").textContent === "지원 대기").querySelector("dd").textContent, "2명");
    assert.match(ptext(), /현재 작업군에 선택한 내용이 반영/);
    assert.ok(!ptext().includes("마지막으로 확인한 저장 결과"), "GET으로 성공 영수증을 만들지 않음");
    if (dialog()) await press(byText(dialog(), "button", "돌아가기"));
    assert.match($('[aria-label="2026-12-21 모집 현황"]').textContent, /일시중단/);
    assert.equal(putCalls(fx).length, 1);
  });
});

// 2026-12-03 PR 피드백 재검증에서 추가
describe("PR 피드백 재검증 보강", () => {
  const compare = () => press(byText(dialog(), "button", "최신 공고와 비교"));
  const cancelledReceipt = () => receipt({ schedules: receipt().schedules.map(r => r.workScheduleId === 12 ? { ...r, termsVersion: 1, changed: false } : r) });
  test("응답 유실 → 같은 내용 재확인에서 일부 날짜 취소 응답도 성공, 최초 본문 그대로", async () => { await toDetail(); await toConfirm(); onPut(new TypeError("lost")); await confirm(); await press(byText(dialog(), "button", "돌아가기")); onPut(json(200, cancelledReceipt())); await press(byText(panel(), "button", "같은 내용으로 작업군 결과 확인")); assert.match(ptext(), /변경 일정 1개/); assert.ok(!/미확정/.test(ptext())); assert.equal(putCalls(fx)[1].init.body, putCalls(fx)[0].init.body); });
  test("이전 성공 → 다른 작업군 응답 유실 → 편집기 안 반영 확인: 이전 성공만 유지, 상세 갱신, 추가 PUT 없음", async () => {
    await toDetail(); await toConfirm(); okPut(); await confirm(); await toConfirm(TO2); onPut(new TypeError("lost")); await confirm();
    mine = () => json(200, mineOf(posting({ workGroupId: TO2, schedules: [removed(), s2({ termsVersion: 3, status: "PAUSED", recruiting: false }), s1({ termsVersion: 5 })] }), "2026-12-10T00:09:00Z")); await compare(); await settle(30);
    assert.ok(panel().querySelector(".farm-query-notice").textContent.includes("작업군: " + NAME(TO) + " ")); assert.match($('[aria-label="2026-12-21 모집 현황"]').textContent, /일시중단/); assert.equal(putCalls(fx).length, 2); await press(byText(dialog(), "button", "돌아가기")); assert.match($('[aria-label="2026-12-21 모집 현황"]').textContent, /일시중단/);
  });
  test("반영 확인 뒤 부모 재조회 500 → 반영 안내·상세 유지, 자동 PUT 없음", async () => { await toDetail(); await toConfirm(); onPut(new TypeError("lost")); await confirm(); let n = 0; mine = () => n++ ? json(500, {}) : json(200, mineOf(saved(), "2026-12-10T00:09:00Z")); await compare(); await settle(30); assert.ok(n >= 2); assert.ok(panel()); assert.match(ptext(), /반영되어 있어요/); assert.ok(ptext().includes(NAME(TO))); assert.ok(!ptext().includes("마지막으로 확인한")); assert.equal(putCalls(fx).length, 1); });
  test("미반영(같은 버전) 비교 → 미확정 유지, 추가 PUT 없음", async () => { await toDetail(); await toConfirm(); onPut(new TypeError("lost")); await confirm(); await compare(); assert.match(ptext(), /미확정/); assert.ok(!/반영되어 있어요/.test(ptext())); assert.equal(putCalls(fx).length, 1); });
  test("일반 충돌 비교는 편집기·선택을 유지(부모 재조회로 비교가 무효화되지 않음)", async () => { await toDetail(); await toConfirm(); onPut(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); mine = () => json(200, mineOf(saved(TO2))); await compare(); assert.equal(select().value, TO); assert.ok(!byText(dialog(), "button", "변경 내용 확인").disabled); });
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("반영 확인 뒤 부모 재조회 대기 중 " + l + " → 정보 숨김, 늦은 응답 미노출", async () => { await toDetail(); await toConfirm(); onPut(new TypeError("lost")); await confirm(); const late = lateIgnoringAbort(); let n = 0; mine = () => n++ ? late.promise : json(200, mineOf(saved(), "2026-12-10T00:09:00Z")); await compare(); assert.ok(n >= 2, "부모 재조회 시작"); member = who; await windowEvent("focus"); late.resolve(json(200, mineOf(saved()))); await settle(); assert.ok(!dialog()); assert.ok(!/반영되어 있어요|초안을|미확정|마지막으로 확인한/.test(text())); assert.equal(putCalls(fx).length, 1); });
});
