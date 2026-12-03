// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 날짜별 일정 수정 연결을 확인한다(검증자 작성, 2026-12-03).
// 모든 fetch는 모의 함수다. 여러 훅이 focus 때 각각 /me를 부르므로 meMode로 '그 시점 서버 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detail, item, page } from "./farm-applicants-support.mjs";
import { CSRF_URL, DATE, DATE2, ME_URL, MINE_URL, PUT_URL, UPDATE_TIMEOUT, bodyOf, mine as mineOf, putCalls, receipt, row, row2, savedRow } from "./farm-schedule-update-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }, AS_WORKER = { ...WORKER, id: EMPLOYER.id };
const LABEL = "날짜·근무시간·휴게 수정", TRIGGER = "날짜·시간 수정";
let fx, clock, root, container, member, mine, meMode, meGate;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s), text = () => container.textContent;
const section = (date = DATE) => $(`[aria-label="${date} 모집 현황"]`);
const panel = date => section(date)?.querySelector(".farm-schedule-update");
const trigger = date => panel(date) && byText(panel(date), "button", TRIGGER);
const dialog = () => $("[role=dialog]");
const input = label => [...dialog().querySelectorAll("label")].find(l => l.textContent.includes(label))?.querySelector("input");
async function fill(label, v) { await act(async () => setInput(input(label), v)); await settle(3); }
async function toDetail(start = true) {
  if (start) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => { root.render(h(App)); }); await settle(); await press(byText(container, ".studio-links button", agriworkName)); }
  await press(byText(container, ".bottom-nav button", "내 공고"));
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section() || section("2026-12-25"), text().slice(0, 300));
}
async function toConfirm() {
  await press(trigger()); assert.ok(dialog(), panel()?.textContent);
  await fill("시작 시각", "22:00:00"); await fill("종료 일시", DATE2 + "T06:00"); await fill("휴게 시작 일시", DATE2 + "T01:00"); await fill("휴게 종료 일시", DATE2 + "T02:00");
  await press(byText(dialog(), "button", "변경 내용 확인")); assert.equal(dialog().getAttribute("aria-label"), "일정 변경 내용 확인");
}
const confirm = () => press(byText(dialog(), "button", "일정 수정 확정"));
const waitPut = async n => { for (let i = 0; i < 30 && putCalls(fx).length < n; i++) await settle(2); assert.equal(putCalls(fx).length, n); };
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return typeof meMode === "number" ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
async function releaseMe(next = "member") { const g = meGate; meMode = next; g?.resolve(); await settle(); }
async function inflight(late = false) { await toDetail(); await toConfirm(); const d = late ? lateIgnoringAbort() : deferred(); fx.on("PUT", PUT_URL(), d.promise); await confirm(); await waitPut(1); return d; }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([UPDATE_TIMEOUT, 15000]);
  member = EMPLOYER; mine = () => json(200, mineOf()); meMode = "member"; meGate = null;
  fx.always("GET", ME_URL, () => { if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); } return meReply(); })
    .always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", MINE_URL, () => mine());
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
  clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/schedules/") || u.includes("/api/farm/auth/")), []);
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) { const v = store.getItem(store.key(i)) ?? ""; assert.ok(!v.includes(CSRF.token) && !v.includes("T22:00") && !v.includes("expectedTermsVersion"), "저장소에 토큰·초안 없음: " + store.key(i)); }
  assert.ok(!/T22|termsVersion/.test(location.href));
});

describe("상세 연결", () => {
  test("날짜마다 수정 버튼, 진입만으로 CSRF·PUT 없음, 기존 지원자 조회·모집 마감·전체 취소 유지", async () => {
    await toDetail(); for (const d of [DATE, DATE2]) { assert.ok(trigger(d)); for (const t of ["이 날짜 지원자 조회", "모집 마감", "이 날짜 작업 전체 취소"]) assert.ok(byText(section(d), "button", t), t); }
    assert.equal(putCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
  });
  test("확정 → PUT 1회 → 재조회, 같은 카드·포커스, 결과는 해당 날짜에만", async () => {
    await toDetail(); await toConfirm(); const same = panel(), before = mineCalls(fx).length;
    fx.on("PUT", PUT_URL(), () => { mine = () => json(200, mineOf(savedRow())); return json(200, receipt()); }); await confirm();
    assert.equal(putCalls(fx).length, 1); assert.equal(bodyOf(putCalls(fx)[0]).expectedTermsVersion, 3); assert.ok(mineCalls(fx).length > before);
    assert.ok(panel() === same); assert.match(panel().textContent, /버전 4/); assert.ok(!panel(DATE2).textContent.includes("마지막으로")); assert.ok(document.activeElement === trigger());
  });
  for (const moved of [false, true]) test("성공 뒤 재조회 대기·완료, 근무일이 바뀌어 카드 순서가 달라져도 " + (moved ? "옮긴 포커스 유지" : "같은 일정 카드 포커스 유지"), async () => {
    await toDetail(); await press(trigger()); await fill("근무일", "2026-12-25"); await fill("종료 일시", "2026-12-25T17:00"); await press(input("무급 휴게 있음")); await press(byText(dialog(), "button", "변경 내용 확인"));
    const same = panel(), next = { workDate: "2026-12-25", plannedStartAt: "2026-12-25T08:00:00", plannedEndAt: "2026-12-25T17:00", breakStartAt: null, breakEndAt: null };
    const post = deferred(), refresh = deferred(); fx.on("PUT", PUT_URL(), post.promise); await confirm(); await waitPut(1);
    const target = moved ? byText(section(DATE2), "button", "이 날짜 지원자 조회") : null;
    if (moved) { await press(byText(dialog(), "button", "입력창 닫기")); await act(async () => target.focus()); }
    mine = () => refresh.promise; post.resolve(json(200, receipt(next))); await settle();
    const b = mineOf(); b.jobPostings[0].schedules = [row2(), row({ ...next, termsVersion: 4 })];
    refresh.resolve(json(200, b)); await settle();
    assert.ok(panel("2026-12-25") === same, "같은 패널"); assert.match(same.textContent, /버전 4/); assert.ok(document.activeElement === (target ?? trigger("2026-12-25")));
  });
  test("성공 뒤 재조회 500 → 결과 유지, PUT 추가 없음", async () => { await toDetail(); await toConfirm(); fx.on("PUT", PUT_URL(), () => { mine = () => json(500, {}); return json(200, receipt()); }); await confirm(); assert.match(panel().textContent, /버전 4/); assert.equal(putCalls(fx).length, 1); });
  test("충돌 → 비교 실패 → 성공 → 사용자 재확정", async () => {
    await toDetail(); await toConfirm(); fx.on("PUT", PUT_URL(), json(409, { code: "SCHEDULE_VERSION_CONFLICT" })); await confirm(); mine = () => json(500, {});
    await press(byText(dialog(), "button", "최신 일정과 비교")); assert.ok(byText(dialog(), "button", "변경 내용 확인").disabled); mine = () => json(200, mineOf(row({ termsVersion: 6 })));
    await press(byText(dialog(), "button", "최신 일정과 비교")); assert.equal(input("시작 시각").value, "22:00:00"); assert.equal(putCalls(fx).length, 1);
    await press(byText(dialog(), "button", "변경 내용 확인")); fx.on("PUT", PUT_URL(), json(200, receipt({ termsVersion: 7 }))); await confirm(); assert.equal(bodyOf(putCalls(fx)[1]).expectedTermsVersion, 6);
  });
});

describe("진행 요청 수명", () => {
  test("PUT 대기 + 공고 재조회 대기 + blur 없는 focus + /me 대기 → 신호·패널 유지, 같은 요청 성공", async () => {
    const d = await inflight(), same = panel(), refresh = deferred(); await press(byText(dialog(), "button", "입력창 닫기"));
    mine = () => refresh.promise; await press(byText(container, "button", "내 공고 새로고침")); await focusPending();
    assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(panel() === same); assert.ok(!/버전 4|미확정|초안/.test(same.textContent), "확인 중 결과 숨김");
    const b = mineOf(); b.jobPostings[0].schedules.reverse(); refresh.resolve(json(200, b)); await releaseMe(); assert.ok(panel() === same); assert.ok(!putCalls(fx)[0].signal.aborted);
    mine = () => json(200, mineOf(savedRow())); d.resolve(json(200, receipt())); await settle(30); assert.match(same.textContent, /버전 4/); assert.equal(putCalls(fx).length, 1);
  });
  test("PUT 대기 + 공고 재조회 500 → 패널·신호 유지, 성공 표시", async () => { const d = await inflight(), same = panel(); await press(byText(dialog(), "button", "입력창 닫기")); mine = () => json(500, {}); await press(byText(container, "button", "내 공고 새로고침")); assert.ok(panel() === same); assert.ok(!putCalls(fx)[0].signal.aborted); mine = () => json(200, mineOf(savedRow())); d.resolve(json(200, receipt())); await settle(30); assert.match(panel().textContent, /버전 4/); });
  for (const mode of [500, "timeout"]) test("PUT 대기 + 세션 확인 일시 실패(" + mode + ") → 중단 없음, 복구 뒤 성공", async () => { const d = await inflight(); if (mode === 500) { meMode = 500; await windowEvent("focus"); } else { await focusPending(); await act(async () => clock.fire(15000)); await settle(); } assert.ok(!putCalls(fx)[0].signal.aborted); assert.ok(panel()); meMode = "member"; mine = () => json(200, mineOf(savedRow())); d.resolve(json(200, receipt())); await settle(); await windowEvent("focus"); assert.match(panel().textContent, /버전 4/); assert.equal(putCalls(fx).length, 1); });
  for (const name of ["blur", "pagehide"]) test(name + " → 중단, 늦은 성공 무시, 복귀 뒤 미확정만", async () => { const d = await inflight(true); await windowEvent(name); assert.ok(putCalls(fx)[0].signal.aborted); assert.ok(!text().includes("버전 4")); d.resolve(json(200, receipt())); await settle(); if (name === "pagehide") { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); await act(async () => window.dispatchEvent(e)); await settle(); } await windowEvent("focus"); assert.match(panel().textContent, /미확정/); assert.ok(!text().includes("마지막으로 저장한 결과")); assert.equal(putCalls(fx).length, 1); });
  test("다른 탭으로 실제 이탈 → 중단, 늦은 성공 무시, 돌아오면 미확정", async () => { const d = await inflight(true); await press(byText(dialog(), "button", "입력창 닫기")); await press(byText(container, ".bottom-nav button", "내 공고")); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle(); await toDetail(false); assert.match(panel().textContent, /미확정/); assert.equal(putCalls(fx).length, 1); });
  test("지원자 상세를 보는 중 세션 확인 일시 실패 → 지원자 조회 경로 유지", async () => {
    fx.always("GET", LIST_URL(), () => json(200, page([item(1)]))).always("GET", DETAIL_URL(101), () => json(200, detail(1)));
    await toDetail(); await press(byText(section(), "button", "이 날짜 지원자 조회")); assert.match(text(), /가상 지원자 1/); meMode = 500; await windowEvent("focus"); assert.equal(section(), null, "날짜 목록으로 되돌아가지 않음"); assert.ok($(".farm-employer-job-detail")); assert.ok(byText(container, "button", "돌아가기") || byText(container, "button", "날짜별"), "지원자 화면 유지: " + text().slice(-300)); meMode = "member"; await windowEvent("focus"); assert.match(text(), /가상 지원자 1/);
  });
});

describe("계정 변경과 복구", () => {
  for (const [l, who] of [["다른 고용주", OTHER], ["같은 ID 근로자", AS_WORKER], ["로그아웃", null]]) test("PUT 대기 중 " + l + " → 중단, 초안·결과 미노출, 일시 실패로 풀리지 않음, 같은 고용주 로그인 확인으로만 복구·PUT 없음", async () => {
    const d = await inflight(true); member = who; await windowEvent("focus"); assert.ok(putCalls(fx)[0].signal.aborted); d.resolve(json(200, receipt())); await settle();
    const hidden = () => assert.ok(!/22:00:00|미확정|초안을|마지막으로 저장/.test(text()), text().slice(0, 300)); hidden(); assert.equal(dialog(), null);
    meMode = 500; await windowEvent("focus"); hidden(); meMode = "member"; member = EMPLOYER;
    await press(byText(container, "button", "로그인 상태 확인")); if (!section()) await toDetail(false);
    assert.match(panel().textContent, /미확정/); assert.equal(putCalls(fx).length, 1);
  });
  for (const st of [401, 403]) for (const who of ["같은 고용주", "다른 고용주", "같은 ID 근로자", "확인 실패"]) test(`이전 성공 뒤 PUT ${st} → 로그인 확인 버튼 → ${who}`, async () => {
    await toDetail(); await toConfirm(); fx.on("PUT", PUT_URL(), () => { mine = () => json(200, mineOf(savedRow())); return json(200, receipt()); }); await confirm();
    await press(trigger()); await fill("종료 일시", DATE2 + "T07:00"); await press(byText(dialog(), "button", "변경 내용 확인"));
    fx.on("PUT", PUT_URL(), json(st, st === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {})); await confirm(); assert.equal(panel(), undefined); assert.ok(!text().includes("마지막으로 저장"));
    member = who === "다른 고용주" ? OTHER : who === "같은 ID 근로자" ? AS_WORKER : EMPLOYER; if (who === "확인 실패") meMode = 500;
    await press(byText(container, "button", "로그인 상태 확인"));
    if (who === "같은 고용주") { if (!section()) await toDetail(false); assert.match(panel().textContent, /마지막으로 저장한 결과 · 버전 4/); assert.match(panel().textContent, /초안을 보관/); assert.ok(!panel().textContent.includes("HTTP")); } else assert.ok(!/마지막으로 저장|초안을/.test(text()));
    assert.equal(putCalls(fx).length, 2);
  });
  test("같은 고용주의 기본 403 → 상세 유지, 비교 필요", async () => { await toDetail(); await toConfirm(); fx.on("PUT", PUT_URL(), json(403, {})); await confirm(); assert.ok(panel()); assert.ok(byText(dialog(), "button", "최신 일정과 비교")); });
});
