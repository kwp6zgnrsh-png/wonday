// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 날짜별 모집 취소 연결을 확인한다(검증자 작성, 2026-12-03).
// 모든 fetch는 모의 함수다. 여러 훅이 focus 때 각각 /me를 부르므로 meMode로 '그 시점 서버 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detail, item, page } from "./farm-applicants-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, DATE, DATE2, ME_URL, MINE_URL, gone, mine as mineOf, posts, receipt, row, row2 } from "./farm-schedule-cancellation-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }, AS_WORKER = { ...WORKER, id: EMPLOYER.id };
const PEOPLE = [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]], TRIGGER = "이 날짜 모집 취소", RETRY = "같은 요청으로 모집 취소 결과 확인";
let fx, clock, logs, root, container, member, mine, meMode, meGate;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent;
const section = (date = DATE) => $(`[aria-label="${date} 모집 현황"]`);
const panel = (date = DATE) => section(date)?.querySelector(".farm-schedule-cancellation");
const ptext = () => panel()?.textContent ?? "";
const trigger = (date = DATE) => panel(date) && byText(panel(date), "button", TRIGGER);
const dialog = () => $("[role=dialog]");
async function toDetail(start = true) {
  if (start) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => { root.render(h(App)); }); await settle(); await press(byText(container, ".studio-links button", agriworkName)); }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section(), text().slice(0, 300));
}
async function toConfirm() { await press(trigger()); assert.equal(dialog()?.getAttribute("aria-label"), "날짜 모집 취소 확인", ptext()); }
const confirm = () => press(byText(dialog(), "button", "모집 취소 확정"));
const onPost = r => fx.on("POST", CANCEL_URL(), r);
const okPost = () => onPost(() => { mine = () => json(200, mineOf([gone({ applicantCount: 4, pendingCount: 1 }), row2()], "2026-12-10T00:02:00Z")); return json(200, receipt()); });
const waitPost = async n => { for (let i = 0; i < 30 && posts(fx).length < n; i++) await settle(2); assert.equal(posts(fx).length, n); };
async function windowEvent(n) { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); }
async function visibleEvent() { await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
function meReply() { return typeof meMode === "number" ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
async function releaseMe() { const g = meGate; meMode = "member"; g?.resolve(); await settle(); }
async function inflight(late = false) { await toDetail(); await toConfirm(); const d = late ? lateIgnoringAbort() : deferred(); onPost(d.promise); await confirm(); await waitPost(1); return d; }
const hiddenNow = () => { assert.ok(!/미확정이에요|마지막으로 확인한 모집 취소/.test(text()), text().slice(0, 300)); assert.ok(!dialog()); };
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); logs = captureConsole();
  member = EMPLOYER; mine = () => json(200, mineOf()); meMode = "member"; meGate = null;
  fx.always("GET", ME_URL, () => { if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); } return meReply(); })
    .always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", MINE_URL, () => mine());
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore(); logs.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/cancel") || u.includes("/api/farm/auth/")), []);
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) { const v = store.getItem(store.key(i)) ?? ""; assert.ok(!v.includes(CSRF.token) && !v.includes("expectedTermsVersion") && !v.includes("cancelledAt"), "저장소: " + store.key(i)); }
  for (const l of logs.lines) assert.ok(!l.includes(CSRF.token) && !l.includes("expectedTermsVersion") && !l.includes("cancelledAt"));
  assert.ok(!document.querySelector("[inert]"));
});

describe("상세 연결", () => {
  test("모집 마감 아래·작업 전체 취소 위, 날짜마다 하나, 진입만으로 CSRF·POST 없음", async () => { await toDetail(); for (const d of [DATE, DATE2]) { const labels = [...section(d).querySelectorAll("button")].map(b => b.textContent); const at = t => labels.findIndex(x => x === t); assert.ok(at("모집 마감") >= 0 && at("모집 마감") < at(TRIGGER) && at(TRIGGER) < at("이 날짜 작업 전체 취소"), labels.join(" / ")); assert.equal(section(d).querySelectorAll(".farm-schedule-cancellation").length, 1); } assert.ok(byText(section(), "button", "날짜·시간 수정") && byText(section(), "button", "이 날짜 지원자 조회")); assert.equal(posts(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL)); });
  test("확정 → POST 1회 → 재조회, 같은 카드·패널, 상태·집계 갱신, 다른 날짜 유지", async () => { await toDetail(); await toConfirm(); const card = section(), same = panel(), before = mineCalls(fx).length; okPost(); await confirm(); await settle(30); assert.equal(posts(fx).length, 1); assert.equal(posts(fx)[0].init.body, '{"expectedTermsVersion":3}'); assert.ok(mineCalls(fx).length > before); assert.ok(section() === card && panel() === same); assert.match(card.querySelector("h4").textContent, /모집 취소/); assert.match(card.querySelector("dl").textContent, /4명/); assert.match(ptext(), /마지막으로 확인한 모집 취소 결과/); assert.ok(panel().contains(document.activeElement)); assert.ok(trigger().disabled && !trigger(DATE2).disabled); });
  test("성공 뒤에도 그 날짜 지원자 조회 가능", async () => { fx.always("GET", LIST_URL(), () => json(200, page([item(1)]))).always("GET", DETAIL_URL(101), () => json(200, detail(1))); await toDetail(); await toConfirm(); okPost(); await confirm(); await press(byText(section(), "button", "이 날짜 지원자 조회")); assert.match(text(), /가상 지원자 1/); });
  test("성공 뒤 재조회 대기 동안 옮긴 포커스를 뺏지 않음", async () => { const d = await inflight(); await press(byText(dialog(), "button", "확인창 닫기")); const target = byText(section(DATE2), "button", "이 날짜 지원자 조회"), refresh = deferred(); await act(async () => target.focus()); mine = () => refresh.promise; d.resolve(json(200, receipt())); await settle(); refresh.resolve(json(200, mineOf([gone(), row2()]))); await settle(); assert.ok(document.activeElement === target); assert.match(ptext(), /마지막으로 확인한/); });
  test("성공 뒤 재조회 500 → 결과 유지, POST 추가 없음", async () => { await toDetail(); await toConfirm(); onPost(() => { mine = () => json(500, {}); return json(200, receipt()); }); await confirm(); assert.match(ptext(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
  test("미확정 → 최신 조회 REMOVED → 카드 갱신, 영수증·POST 없음", async () => { await toDetail(); await toConfirm(); onPost(new TypeError("lost")); await confirm(); mine = () => json(200, mineOf([gone(), row2()], "2026-12-10T00:03:00Z")); await press(byText(panel(), "button", "최신 모집 상태 확인")); await settle(30); assert.match(section().querySelector("h4").textContent, /모집 취소/); assert.match(ptext(), /현재 모집 취소 상태/); hiddenNow(); assert.equal(posts(fx).length, 1); });
  test("409 → 다시 최신 조회·확인 → 새 버전", async () => { await toDetail(); await toConfirm(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); mine = () => json(200, mineOf([row({ termsVersion: 6 }), row2()])); await toConfirm(); assert.equal(posts(fx).length, 1); onPost(json(200, receipt({ termsVersion: 6 }))); await confirm(); assert.equal(posts(fx)[1].init.body, '{"expectedTermsVersion":6}'); });
  test("준비 대기 중 새로고침 → 늦은 응답은 창을 열지 않고 다시 열 수 있음", async () => { await toDetail(); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger()); mine = () => json(200, mineOf()); await press(byText(container, "button", "내 공고 새로고침")); prep.resolve(json(200, mineOf())); await settle(); assert.ok(!dialog()); await toConfirm(); });
  test("준비 중 visible 뒤 일정 수정 창 → 늦은 응답이 그 창을 바꾸지 않음", async () => { await toDetail(); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger()); await visibleEvent(); mine = () => json(200, mineOf()); await press(byText(section(), "button", "날짜·시간 수정")); const d = dialog(); assert.ok(d); prep.resolve(json(200, mineOf())); await settle(); assert.ok(dialog() === d); });
  test("준비 중 다른 기능 창이 함께 열리지 않음, 반대도 같음", async () => { await toDetail(); const prep = deferred(); mine = () => prep.promise; await press(trigger()); for (const t of ["날짜·시간 수정", "모집 마감", "이 날짜 작업 전체 취소"]) { const b = byText(section(), "button", t); if (!b.disabled) await press(b); } const wg = byText(container, "button", "작업군 수정"); if (!wg.disabled) await press(wg); assert.ok(!dialog()); mine = () => json(200, mineOf()); prep.resolve(json(200, mineOf())); await settle(); assert.equal(container.querySelectorAll("[role=dialog]").length, 1); await press(byText(dialog(), "button", "돌아가기")); await press(byText(container, "button", "작업군 수정")); assert.ok(dialog()); const n = fx.calls.length; await press(trigger()); assert.equal(fx.calls.length, n); });
  test("저장 중 다른 기능 잠금, 끝나면 해제", async () => { const d = await inflight(); await press(byText(dialog(), "button", "확인창 닫기")); const list = () => [byText(section(DATE2), "button", "날짜·시간 수정"), byText(section(DATE2), "button", "모집 마감"), byText(section(DATE2), "button", "이 날짜 작업 전체 취소"), byText(container, "button", "작업군 수정"), trigger(DATE2)]; for (const b of list()) assert.ok(b.disabled, b.textContent); d.resolve(json(200, receipt())); await settle(); for (const b of list()) assert.ok(!b.disabled, b.textContent); });
});

describe("진행 요청 수명", () => {
  test("POST 대기 + 재조회 대기 + focus + /me 대기 → 요청·패널 유지, 같은 요청 성공", async () => { const d = await inflight(), same = panel(), refresh = deferred(); await press(byText(dialog(), "button", "확인창 닫기")); mine = () => refresh.promise; await press(byText(container, "button", "내 공고 새로고침")); await focusPending(); assert.ok(!posts(fx)[0].signal.aborted); assert.ok(panel() === same); hiddenNow(); refresh.resolve(json(200, mineOf())); await releaseMe(); mine = () => json(200, mineOf([gone(), row2()])); d.resolve(json(200, receipt())); await settle(30); assert.ok(panel() === same); assert.match(ptext(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
  for (const mode of [500, "timeout"]) test("POST 대기 + 세션 확인 일시 실패(" + mode + ") → 중단 없음, '로그인 상태 확인'도 끊지 않고 복구", async () => { const d = await inflight(); if (mode === 500) { meMode = 500; await windowEvent("focus"); } else { await focusPending(); await act(async () => clock.fire(15000)); await settle(); } assert.ok(panel()); meMode = "member"; await press(byText(panel(), "button", "로그인 상태 확인")); assert.ok(!posts(fx)[0].signal.aborted, "로그인 확인이 POST를 끊지 않음"); mine = () => json(200, mineOf([gone(), row2()])); d.resolve(json(200, receipt())); await settle(30); assert.match(ptext(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
  for (const ev of ["blur", "pagehide"]) test(ev + " → 중단, 늦은 성공 무시, 복귀 뒤 미확정만", async () => { const d = await inflight(true); await windowEvent(ev); assert.ok(posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); if (ev === "pagehide") { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); await act(async () => window.dispatchEvent(e)); await settle(); } await windowEvent("focus"); assert.match(ptext(), /미확정이에요/); assert.ok(!ptext().includes("마지막으로 확인한")); assert.ok(!dialog()); });
  for (const how of ["다른 화면", "지원자 조회"]) test(how + "으로 이탈 → 중단, 돌아오면 미확정, 재확인 본문 동일", async () => { fx.always("GET", LIST_URL(), () => json(200, page([item(1)]))).always("GET", DETAIL_URL(101), () => json(200, detail(1))); const d = await inflight(true); await press(byText(dialog(), "button", "확인창 닫기")); if (how === "다른 화면") await press(byText(container, ".bottom-nav button", "내 공고")); else await press(byText(section(), "button", "이 날짜 지원자 조회")); assert.ok(posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); await toDetail(false); assert.match(ptext(), /미확정이에요/); assert.equal(posts(fx).length, 1); okPost(); await press(byText(panel(), "button", RETRY)); assert.equal(posts(fx)[1].init.body, posts(fx)[0].init.body); assert.match(ptext(), /마지막으로 확인한/); });
  test("성공 → 이탈 → 복귀해도 결과 유지, POST 없음", async () => { await toDetail(); await toConfirm(); okPost(); await confirm(); await press(byText(container, ".bottom-nav button", "내 공고")); await toDetail(false); assert.match(ptext(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
});

describe("정보 보호", () => {
  for (const ev of ["focus", "pageshow", "visible"]) for (const [l, who] of PEOPLE) test(`POST 중 ${ev}에서 ${l} → 중단·숨김·늦은 응답 무시, 같은 회원 확인으로만 복구`, async () => { const d = await inflight(true); member = who; if (ev === "visible") await visibleEvent(); else await windowEvent(ev); assert.ok(posts(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); hiddenNow(); assert.ok(!section(), "공고 상세도 숨김"); meMode = 500; await windowEvent("focus"); hiddenNow(); meMode = "member"; member = EMPLOYER; await press(byText(container, "button", "로그인 상태 확인")); if (!section()) await toDetail(false); assert.match(ptext(), /미확정이에요/); assert.ok(!dialog()); assert.equal(posts(fx).length, 1); });
  for (const st of [401, 403]) for (const who of ["같은 고용주", "다른 고용주", "같은 ID 근로자", "확인 실패"]) test(`이전 성공 뒤 재확인 ${st} → 로그인 확인 → ${who}`, async () => { await toDetail(); await toConfirm(); okPost(); await confirm(); onPost(json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await press(byText(panel(), "button", "모집 취소 결과 다시 확인")); hiddenNow(); member = who === "다른 고용주" ? OTHER : who === "같은 ID 근로자" ? AS_WORKER : EMPLOYER; if (who === "확인 실패") meMode = 500; await press(byText(container, "button", "로그인 상태 확인")); if (who === "같은 고용주") { if (!section()) await toDetail(false); assert.match(ptext(), /마지막으로 확인한/); assert.ok(!ptext().includes("HTTP")); assert.ok(!dialog()); } else hiddenNow(); assert.equal(posts(fx).length, 2); });
  for (const [l, who] of PEOPLE) test("이전 성공 뒤 다른 날짜 준비 중 " + l + " → 숨김, 늦은 준비가 창을 열지 않음", async () => { await toDetail(); await toConfirm(); okPost(); await confirm(); const prep = lateIgnoringAbort(); mine = () => prep.promise; await press(trigger(DATE2)); member = who; await windowEvent("focus"); prep.resolve(json(200, mineOf())); await settle(); hiddenNow(); assert.equal(posts(fx).length, 1); });
  test("같은 고용주의 기본 403 → 상세 유지", async () => { await toDetail(); await toConfirm(); onPost(json(403, {})); await confirm(); assert.ok(section()); assert.match(ptext(), /보안/); });
  test("성공 뒤 세션 확인 일시 실패 → 취소 패널만 가리고 상세 유지", async () => { await toDetail(); await toConfirm(); okPost(); await confirm(); meMode = 500; await windowEvent("focus"); assert.ok(section()); assert.ok(!ptext().includes("마지막으로 확인한")); meMode = "member"; await windowEvent("focus"); assert.match(ptext(), /마지막으로 확인한/); });

  // D-4 재검증 보강(검증자 작성, 2026-12-03). 실제 App의 재조회로 버튼과 안내가 함께 바뀌는지 본다.
  for (const [l, r, asOf, can] of [["확정 근무", { confirmedCount: 1 }, "2026-12-10T00:05:00Z", false], ["시작", {}, "2026-12-19T23:00:00Z", false], ["모집 취소", { status: "REMOVED", recruiting: false }, "2026-12-10T00:05:00Z", false], ["변화 없음", {}, "2026-12-10T00:05:00Z", true]])
    test("[D-4 보강] 409 → 최신 확인 '가능' → 공고 새로고침에서 " + l, async () => { await toDetail(); await toConfirm(); onPost(json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); await press(byText(panel(), "button", "최신 모집 상태 확인")); assert.match(ptext(), /모집 취소가 가능한 상태/); mine = () => json(200, mineOf([row({ ...r }), row2()], asOf)); await press(byText(container, "button", "내 공고 새로고침")); assert.ok(panel()); if(l==="시작"){assert.equal(trigger().disabled,false);const alerts=[],previous=window.alert,before=fx.calls.length;window.alert=value=>alerts.push(value);try{await press(trigger());}finally{window.alert=previous;}assert.match(alerts[0],/이미 시작/);assert.equal(fx.calls.length,before);}else assert.equal(trigger().disabled, !can); if (!can) assert.doesNotMatch(ptext(), /모집 취소가 가능한 상태/); assert.equal(posts(fx).length, 1); });
  test("[D-4 보강] 확정 근무 안내 → 새로고침에서 사라짐 → 버튼이 열리고 이전 안내 없음", async () => { await toDetail(); await toConfirm(); onPost(json(409, { code: "SCHEDULE_ALREADY_CONFIRMED" })); await confirm(); mine = () => json(200, mineOf([row({ confirmedCount: 1 }), row2()], "2026-12-10T00:02:00Z")); await press(byText(panel(), "button", "최신 모집 상태 확인")); assert.match(ptext(), /취소할 수 없어요/); assert.ok(trigger().disabled); mine = () => json(200, mineOf([row(), row2()], "2026-12-10T00:05:00Z")); await press(byText(container, "button", "내 공고 새로고침")); assert.ok(!trigger().disabled); assert.doesNotMatch(ptext(), /취소할 수 없어요/); });
});

// D-5 재검증 보강(검증자 작성, 2026-12-03). 준비 조회에서 막히면 App이 실제로 공고를 다시 불러온다.
describe("D-5 재검증 보강", () => {
  const NO = /확정 근무가 남아/, held = () => json(200, mineOf([row({ confirmedCount: 1 }), row2()], "2026-12-10T00:02:00Z"));
  const refresh = () => press(byText(container, "button", "내 공고 새로고침"));
  async function blocked() { await toDetail(); mine = held; const n = mineCalls(fx).length; await press(trigger()); await settle(30); assert.ok(mineCalls(fx).length >= n + 2, "준비 조회 + 상세 재조회"); assert.ok(!dialog()); assert.ok(trigger().disabled); assert.match(ptext(), NO); assert.equal(posts(fx).length, 0); }
  test("[D-5 보강] 확정자로 막힘 → 새로고침에서도 확정자 유지 → 0명이면 안내 제거·버튼 사용 → 확인창 뒤에만 전송", async () => { await blocked(); await refresh(); assert.ok(trigger().disabled); assert.match(ptext(), NO); mine = () => json(200, mineOf([row({ termsVersion: 6 }), row2()], "2026-12-10T00:05:00Z")); await refresh(); assert.ok(!trigger().disabled); assert.doesNotMatch(ptext(), NO); assert.equal(posts(fx).length, 0); await toConfirm(); assert.equal(posts(fx).length, 0); onPost(json(200, receipt({ termsVersion: 6 }))); await confirm(); assert.equal(posts(fx)[0].init.body, '{"expectedTermsVersion":6}'); });
  test("[D-5 보강] 준비 때만 확정자, 뒤따른 자동 재조회는 0명 → 안내와 버튼이 함께 풀리고 전송 없음", async () => { await toDetail(); let n = 0; mine = () => n++ === 0 ? held() : json(200, mineOf([row(), row2()], "2026-12-10T00:03:00Z")); await press(trigger()); await settle(30); assert.ok(n >= 2); assert.ok(!trigger().disabled); assert.doesNotMatch(ptext(), NO); assert.ok(!dialog()); assert.equal(posts(fx).length, 0); });
  test("[D-5 보강] 확정자로 막힘 → 자동 재조회 500 → 차단 유지, '다시 조회' 0명에서 풀림", async () => { await toDetail(); let n = 0; mine = () => n++ === 0 ? held() : json(500, {}); await press(trigger()); await settle(30); assert.ok(n >= 2); assert.match(ptext(), NO); assert.ok(trigger().disabled); mine = () => json(200, mineOf([row(), row2()], "2026-12-10T00:05:00Z")); await press(byText(container, ".farm-employer-query button", "다시 조회")); assert.ok(!trigger().disabled); assert.doesNotMatch(ptext(), NO); assert.equal(posts(fx).length, 0); });
  test("[회귀 D-6] 확정자로 막힘 → 자동 재조회 500 → 최신 모집 상태 확인도 500: 차단이 풀리지 않음", async () => { await toDetail(); let n = 0; mine = () => n++ === 0 ? held() : json(500, {}); await press(trigger()); await settle(30); assert.ok(trigger().disabled); await press(byText(panel(), "button", "최신 모집 상태 확인")); assert.match(ptext(), /HTTP 500/); assert.equal(posts(fx).length, 0); assert.match(ptext(), NO, "이유 유지"); assert.ok(trigger().disabled, "버튼 잠금 유지"); });
  test("[D-5 보강] 최신 모집 상태 확인 버튼으로도 풀림, 전송 없음", async () => { await blocked(); mine = () => json(200, mineOf([row(), row2()], "2026-12-10T00:05:00Z")); await press(byText(panel(), "button", "최신 모집 상태 확인")); await settle(30); assert.ok(!trigger().disabled); assert.doesNotMatch(ptext(), NO); assert.equal(posts(fx).length, 0); });
  test("[D-5 보강] 다른 날짜 저장 중 확정자 재조회 → 전송 중 요청 유지·성공 반영", async () => { const d = await inflight(); await press(byText(dialog(), "button", "확인창 닫기")); mine = () => json(200, mineOf([row(), row2({ confirmedCount: 1 })], "2026-12-10T00:02:00Z")); await refresh(); assert.ok(!posts(fx)[0].signal.aborted); assert.ok(trigger(DATE2).disabled); d.resolve(json(200, receipt())); await settle(); assert.match(ptext(), /마지막으로 확인한/); assert.equal(posts(fx).length, 1); });
  for (const [l, who] of PEOPLE) test("[D-5 보강] 막힘 뒤 최신 조회 중 " + l + " → 상세·안내 숨김, 늦은 응답 무시", async () => { await blocked(); const late = lateIgnoringAbort(); mine = () => late.promise; await press(byText(panel(), "button", "최신 모집 상태 확인")); member = who; await windowEvent("focus"); late.resolve(held()); await settle(); hiddenNow(); assert.doesNotMatch(text(), NO); assert.equal(posts(fx).length, 0); });
});

// D-6 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
describe("D-6 재검증 보강", () => {
  const NO = /확정 근무가 남아/, held = () => json(200, mineOf([row({ confirmedCount: 1 }), row2()], "2026-12-10T00:02:00Z"));
  const latest = () => press(byText(panel(), "button", "최신 모집 상태 확인"));
  async function blockedStale(bad) { await toDetail(); let n = 0; mine = () => n++ === 0 ? held() : bad(); await press(trigger()); await settle(30); assert.ok(trigger().disabled); assert.match(ptext(), NO); }
  for (const [l, bad] of [["500", () => json(500, {})], ["404", () => json(404, {})], ["통신 오류", () => new TypeError("x")]])
    test("[D-6 보강] 확정자 → 자동 재조회·최신 조회 모두 " + l + " 반복 → 차단 유지 → 0명 확인이면 풀리고 POST 없음", async () => { await blockedStale(bad); for (let i = 0; i < 2; i++) { await latest(); assert.match(ptext(), NO); assert.ok(trigger().disabled); assert.ok(panel().querySelector("[role=alert]")); } mine = () => json(200, mineOf([row(), row2()], "2026-12-10T00:05:00Z")); await latest(); await settle(30); assert.doesNotMatch(ptext(), NO); assert.ok(!trigger().disabled); assert.equal(posts(fx).length, 0); });
  for (const [l, who] of PEOPLE) test("[D-6 보강] 실패로 차단 유지 중 " + l + " → 안내 숨김, POST 없음", async () => { await blockedStale(() => json(500, {})); await latest(); member = who; await windowEvent("focus"); assert.doesNotMatch(text(), NO); assert.equal(posts(fx).length, 0); });
});

for(const kind of ["통신 실패","버전 충돌"])test("[PR131 P2 App] 부모 조회 실패 뒤 재확인 "+kind+"는 최신 확정자 차단을 지우지 않음",async()=>{
 await toDetail();await toConfirm();onPost(json(503,{}));await confirm();let reads=0;
 mine=()=>reads++===0?json(200,mineOf([row({confirmedCount:1}),row2()],"2026-12-10T00:02:00Z")):json(500,{});
 await press(byText(panel(),"button","최신 모집 상태 확인"));await settle(30);assert.ok(reads>=2);assert.match(ptext(),/확정 근무가 남아/);
 const d=deferred();onPost(d.promise);await press(byText(panel(),"button",RETRY));assert.match(ptext(),/확정 근무가 남아/);assert.ok(trigger().disabled);
 if(kind==="통신 실패")d.reject(new TypeError("network"));else d.resolve(json(409,{code:"SCHEDULE_VERSION_CONFLICT"}));await settle();
 assert.match(ptext(),/확정 근무가 남아/);assert.ok(trigger().disabled);assert.equal(posts(fx).length,2);assert.equal(posts(fx)[0].init.body,posts(fx)[1].init.body);
 mine=()=>json(200,mineOf([row(),row2()],"2026-12-10T00:05:00Z"));await press(byText(panel(),"button","최신 모집 상태 확인"));await settle(30);
 assert.doesNotMatch(ptext(),/확정 근무가 남아/);assert.equal(trigger().disabled,kind!=="버전 충돌");assert.equal(posts(fx).length,2);
});
// 검색 지역 편집 UI는 제거되었으므로 패널 간 공존 테스트를 종료한다. 모집 취소 미확정/세션 보호 테스트는 유지한다.
describe("모집 취소 미확정 보호",()=>{
 const NO=/확정 근무가 남아/;
  for (const kind of ["503", "HTML 200"]) test("[P2 보강 App] 부모 실패 뒤 재확인 " + kind + " → 차단 유지, 0명 확인 뒤 미확정 보호만 남음", async () => { await toDetail(); await toConfirm(); onPost(json(503, {})); await confirm(); let reads = 0; mine = () => reads++ === 0 ? json(200, mineOf([row({ confirmedCount: 1 }), row2()], "2026-12-10T00:02:00Z")) : json(500, {}); await press(byText(panel(), "button", "최신 모집 상태 확인")); await settle(30); assert.match(ptext(), NO); const d = deferred(); onPost(d.promise); await press(byText(panel(), "button", RETRY)); assert.match(ptext(), NO); assert.ok(trigger().disabled);  d.resolve(kind === "503" ? json(503, {}) : new Response("<html>", { status: 200, headers: { "Content-Type": "text/html" } })); await settle(); assert.match(ptext(), NO); assert.ok(trigger().disabled); mine = () => json(200, mineOf([row(), row2()], "2026-12-10T00:05:00Z")); await press(byText(panel(), "button", "최신 모집 상태 확인")); await settle(30); assert.doesNotMatch(ptext(), NO); assert.ok(trigger().disabled); assert.equal(posts(fx).length, 2); assert.equal(posts(fx)[0].init.body, posts(fx)[1].init.body); });
});
