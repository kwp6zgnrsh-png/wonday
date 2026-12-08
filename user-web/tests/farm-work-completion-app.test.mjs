// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 이 날짜 지원자 조회 → 지원자 상세 → 근무 완료 연결을 확인한다(검증자 작성, 2026-12-02).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록만 한다). 실제 브라우저·Security 체인은 검증하지 않는다.
// App에는 focus 때 /me를 확인하는 훅이 여럿 있으므로 meMode로 '그 시점 서버의 /me 상태'를 모든 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { COMPLETED_AT, COMPLETION_TIMEOUT, COMPLETION_URL, CSRF_URL, ME_URL, cancelledChange, completedDetail, completionCalls, flow, receiptBody, selectedDetail } from "./farm-work-completion-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const SAME_ID_WORKER = { ...EMPLOYER, role: "WORKER" };
const P1 = () => empPosting(1, { title: "[가상] 사과 수확", schedules: [empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 1, confirmedCount: 1 })] });
let fx, clock, root, container, member, meMode, meGate, detailBody;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const panel = () => $('[aria-label="개인별 근무 완료"]');
const dialog = () => $('[role=dialog][aria-label="근무 완료 확인"]');
const TRIGGER = "근무 완료 처리", RECORDED = "기존 완료 결과 확인", RETRY = "같은 근무로 완료 결과 확인";
const SUCCESS = /서버에서 완료를 확인했어요. 확정 근무 7001/;
const button = label => panel() && [...panel().querySelectorAll("button")].find(b => b.textContent.trim() === label && !b.closest("[role=dialog]"));
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
function meReply() { return meMode === 500 || meMode === 403 ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
const DATE_LIST = () => $('[aria-label="2026-12-20 모집 현황"]');
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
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
async function completeNow() { await press(button(TRIGGER)); assert.ok(dialog(), "확인창"); await press(byText(dialog(), "button", "근무 완료 확정")); }
// App의 '로그인 상태 확인'(farmAuth.refresh)을 실제 경로로 누르고, 필요하면 같은 지원자 상세로 다시 들어간다.
async function checkLogin() {
  for (const label of ["로그인 상태 확인", "로그인 상태 다시 확인"]) { const b = byText(container, "button", label); if (b && !panel()) await press(b); }
  if (!panel() && byText(container, ".bottom-nav button", "내 공고")) await toApplicant(false);
}
const completionPosts = () => completionCalls(fx).length;

test('완료 확정 후 실제 지급 내역을 표시하고 지급 조회를 위해 완료 POST를 반복하지 않는다', async () => {
  const salaryUrl = '/api/farm/work-assignments/7001/salary-payment';
  fx.always('GET', salaryUrl, () => json(200, { paymentId: 1, workAssignmentId: 7001, amount: 150000, currency: 'KRW', status: 'PAID',
    workCompletedAt: COMPLETED_AT, requestedAt: '2026-12-20T08:00:01Z', paidAt: '2026-12-20T08:00:02Z' }));
  fx.on('POST', COMPLETION_URL(), () => { detailBody = () => completedDetail(); return json(200, receiptBody()); });
  await toApplicant(); assert.equal(fx.calls.some(c => c.url === salaryUrl), false);
  await completeNow();
  const salary = $('[aria-label="급여 지급 내역"]'); assert.ok(salary); assert.match(salary.textContent, /지급 완료/); assert.match(salary.textContent, /150,000원/);
  await press(byText(salary, 'button', '새로고침')); assert.equal(completionPosts(), 1);
});

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([COMPLETION_TIMEOUT, 15000]); member = EMPLOYER; meMode = "member"; meGate = null; detailBody = () => selectedDetail();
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
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/completion") || u.includes("/applications") || u.includes("/api/farm/auth/") || u.includes("/work-assignments")), [], "완료·지원자·농업 인증 경로는 모두 모의");
  assert.deepEqual(fx.calls.filter(c => c.method === "POST" && !c.url.endsWith("/completion")), [], "완료 외 POST(급여 지급·취소·조기 종료) 없음");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!value.includes(CSRF.token) && !value.includes(COMPLETED_AT) && !value.includes("7001") && !value.includes("010-"), "브라우저 저장소에 토큰·결과·번호 없음: " + store.key(i));
  }
  assert.ok(!/completion|7001/.test(location.href), "URL에 근무·결과 없음");
  assert.ok(!document.body.innerHTML.includes(CSRF.token), "화면에 CSRF 값 없음");
});

describe("연결·성공", () => {
  test("지원자 상세 진입만으로 POST·CSRF 없음, 확정 → 본문 없는 POST 1회 → 같은 상세에 결과, 상세·명단·내 공고 재조회", async () => {
    await toApplicant();
    assert.ok(button(TRIGGER)); assert.equal(completionPosts(), 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0);
    const d = detailCalls(fx).length, l = listCalls(fx).length, m = mineCalls(fx).length;
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody()));
    const mark = fx.calls.length;
    await completeNow();
    assert.equal(completionPosts(), 1); assert.equal(completionCalls(fx)[0].init.body, undefined);
    const steps = flow({ calls: fx.calls.slice(mark) }); const post = steps.indexOf("POST");
    assert.deepEqual(steps.slice(post - 3, post + 2), ["me", "csrf", "me", "POST", "me"], "전송 직전 /me·CSRF·/me, 전송 뒤 /me: " + steps.join(","));
    assert.match(panel().textContent, SUCCESS); assert.match(panel().textContent, /최초 완료 일시: 2026-12-20 17:00:00 \(Asia\/Seoul\)/);
    assert.ok(detailCalls(fx).length > d + 1, "확인 GET + 성공 뒤 상세 재조회");
    assert.ok(listCalls(fx).length > l, "명단 재조회"); assert.ok(mineCalls(fx).length > m, "공고 집계 재조회");
  });
  test("성공 직후 상세·공고 재조회 지연 중 같은 패널·결과·포커스 유지", async () => {
    await toApplicant(); await press(button(TRIGGER));
    const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    await act(async () => { click(byText(dialog(), "button", "근무 완료 확정")); }); await waitFor(() => completionPosts() === 1);
    const original = panel(); assert.ok(document.activeElement === original, "전송 중 패널 포커스");
    const get = deferred(), mine = deferred(); fx.on("GET", DETAIL_URL(101), get.promise).on("GET", MINE_URL, mine.promise);
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(panel() === original); assert.match(panel().textContent, SUCCESS); assert.ok(document.activeElement === original);
    mine.resolve(json(200, mineBody([P1()]))); await settle();
    assert.ok(panel() === original, "공고 재조회 완료 뒤 같은 패널");
    get.resolve(json(200, completedDetail())); await settle();
    assert.ok(panel() === original); assert.match(panel().textContent, SUCCESS); assert.ok(document.activeElement === original);
    assert.equal(completionPosts(), 1);
  });
  test("성공 뒤 날짜 목록으로 나갔다 재진입 → 결과 유지, 새 완료 버튼 없음, POST 없음", async () => {
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await completeNow();
    detailBody = () => completedDetail();
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    await press(byText(DATE_LIST(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, SUCCESS); assert.ok(!button(TRIGGER) && !button(RECORDED)); assert.equal(completionPosts(), 1);
  });
  test("POST 전송 중 날짜 목록으로 나가면 요청 중단 → 재진입 시 미확정·같은 근무 재확인만 → 재확인 200", async () => {
    await toApplicant(); await press(button(TRIGGER));
    const reply = deferred(); fx.on("POST", COMPLETION_URL(), reply.promise);
    await act(async () => { click(byText(dialog(), "button", "근무 완료 확정")); }); await waitFor(() => completionPosts() === 1);
    await press(byText(container, "button", "← 날짜별 모집 현황으로"));
    assert.equal(completionCalls(fx)[0].signal.aborted, true, "상세 이탈로 전송 요청 중단");
    await press(byText(DATE_LIST(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.match(panel().textContent, /완료 여부가 미확정이에요/); assert.ok(!button(TRIGGER)); assert.ok(button(RETRY));
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await press(button(RETRY));
    assert.equal(completionCalls(fx)[1].url, completionCalls(fx)[0].url); assert.match(panel().textContent, SUCCESS);
  });
  test("새로고침(App 재마운트) 뒤 서버 completedAt 표시, 기존 완료 결과 확인은 확인창 없이 POST 1회", async () => {
    detailBody = () => completedDetail();
    await toApplicant();
    assert.match(panel().textContent, /저장된 완료 일시: 2026-12-20 17:00:00 \(Asia\/Seoul\)/); assert.ok(!button(TRIGGER));
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await press(button(RECORDED));
    assert.ok(!dialog()); assert.equal(completionPosts(), 1); assert.match(panel().textContent, SUCCESS);
  });
});

describe("재인증 복구(App 인증 훅 경로)", () => {
  for (const [name, reply] of [["401", json(401, {})], ["403 역할", json(403, { code: "EMPLOYER_ROLE_REQUIRED" })]]) {
    test("이전 성공 → 재확인 POST " + name + " → 공고 상세 숨김 → '로그인 상태 확인'(같은 고용주)만으로 결과 복구, 추가 POST·focus 없음", async () => {
      await toApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await completeNow();
      fx.on("POST", COMPLETION_URL(), reply); await press(button(RETRY));
      assert.ok(!$(".farm-applicant-detail")); assert.ok(!SUCCESS.test(text())); assert.ok(!text().includes("가상 지원자 1"));
      await checkLogin();
      assert.ok(panel(), "패널 복구: " + text().slice(0, 300));
      assert.match(panel().textContent, SUCCESS, "결과 복구"); assert.ok(button(RETRY)); assert.ok(!button(TRIGGER));
      assert.equal(completionPosts(), 2, "복구만으로 POST 없음");
    });
  }
  test("메모리 이력 없는 완료 상세 → 첫 확인 POST 401 → '로그인 상태 확인' → 저장된 완료 일시·확인 버튼 복구, 추가 POST 없음", async () => {
    detailBody = () => completedDetail();
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(401, {})); await press(button(RECORDED));
    assert.ok(!$(".farm-applicant-detail"));
    await checkLogin();
    assert.ok(panel(), "패널 복구: " + text().slice(0, 300));
    assert.match(panel().textContent, /저장된 완료 일시/); assert.ok(button(RECORDED)); assert.equal(completionPosts(), 1);
    fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await press(button(RECORDED));
    assert.match(panel().textContent, SUCCESS);
  });
  test("새 완료 첫 POST 401 → 재인증 뒤 자동 재전송 없음, 새 확인창으로만 다시 진행", async () => {
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(401, {})); await completeNow();
    assert.ok(!$(".farm-applicant-detail")); assert.ok(!$(".farm-employer-job-detail"));
    await checkLogin();
    assert.ok(button(TRIGGER), "새 확인창으로 다시 준비: " + (panel()?.textContent ?? text()).slice(0, 200));
    assert.ok(!dialog()); await settle(30); assert.equal(completionPosts(), 1, "자동 재전송 없음");
    await press(button(TRIGGER)); assert.ok(dialog(), "새 확인창");
  });
});

describe("계정·역할·focus", () => {
  test("focus 한 번에 /me만(훅별), 완료 POST·CSRF 없음", async () => {
    await toApplicant(); const mark = fx.calls.length;
    await windowEvent("focus");
    const later = flow({ calls: fx.calls.slice(mark) });
    assert.ok(later.length >= 1 && later.every(x => x === "me"), "본인 확인만: " + later.join(","));
  });
  test("미확정 상태에서 focus /me 500 → 완료 패널만 차단(기록 숨김), 지원자 상세·선정 경로 유지, 다음 200 뒤 미확정 그대로·자동 POST 없음", async () => {
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(503, {})); await completeNow();
    assert.match(panel().textContent, /완료 여부가 미확정이에요/);
    meMode = 500; await windowEvent("focus");
    assert.ok($(".farm-applicant-detail"), "지원자 상세 유지"); assert.ok($(".farm-applicant-detail-controls"), "선정·연락처 조작 영역 유지");
    assert.ok(!panel().textContent.includes("미확정")); assert.ok(button("로그인 상태 확인"));
    meMode = "member"; await windowEvent("focus");
    assert.match(panel().textContent, /완료 여부가 미확정이에요/); assert.equal(completionPosts(), 1);
  });
  test("focus 세션 확인 대기 중 완료 패널만 숨김, 지원자 상세 유지 → 200 뒤 결과 복구", async () => {
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await completeNow();
    meMode = "pending"; meGate = null; await windowEvent("focus");
    assert.ok($(".farm-applicant-detail")); assert.ok(!SUCCESS.test(panel().textContent), "대기 중 결과 숨김");
    const gate = meGate; meMode = "member"; gate?.resolve(); await settle();
    assert.match(panel().textContent, SUCCESS); assert.equal(completionPosts(), 1);
  });
  for (const result of ["other", "worker", "logout", 403]) {
    test("성공 뒤 focus " + result + " → 지원자 개인정보·결과 숨김, 다음 blur·500으로 해제 안 됨, 같은 고용주 확인 뒤에만 복구", async () => {
      await toApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await completeNow();
      await windowEvent("blur");
      if (result === 403) meMode = 403; else member = result === "other" ? OTHER : result === "worker" ? SAME_ID_WORKER : null;
      await windowEvent("focus");
      assert.ok(!$(".farm-applicant-detail")); assert.ok(!text().includes("가상 지원자 1")); assert.ok(!SUCCESS.test(text()));
      await windowEvent("blur"); meMode = 500; member = EMPLOYER; await windowEvent("focus");
      assert.ok(!SUCCESS.test(text()) && !text().includes("가상 지원자 1"), "일시 오류로 해제 안 됨");
      meMode = "member"; await windowEvent("focus");
      await checkLogin();
      assert.ok(panel(), "복구: " + text().slice(0, 300));
      assert.match(panel().textContent, SUCCESS, "같은 고용주 확인 뒤 자기 결과 복구");
      assert.equal(completionPosts(), 1, "복구만으로 POST 없음");
    });
  }
  test("다른 고용주로 '로그인 상태 확인' → 원래 고용주의 결과·지원자 정보 없음", async () => {
    await toApplicant(); fx.on("POST", COMPLETION_URL(), json(200, receiptBody())); await completeNow();
    fx.on("POST", COMPLETION_URL(), json(401, {})); await press(button(RETRY));
    member = OTHER;
    for (const label of ["로그인 상태 확인", "로그인 상태 다시 확인"]) { const b = byText(container, "button", label); if (b) await press(b); }
    assert.ok(!SUCCESS.test(text())); assert.ok(!text().includes("가상 지원자 1")); assert.equal(completionPosts(), 2);
  });
});

describe("D-1 회귀(App): 상세·세션 확인 중 완료 요청 수명", () => {
  // App의 여러 훅이 세션을 확인해도 완료 요청과 패널의 수명은 표시 자료와 분리한다.
  test("POST·상세·focus 세션 확인 대기 중 로그인 확인 클릭 → 같은 패널·전송 신호 유지, 같은 POST 성공 표시", async () => {
    await toApplicant(); await press(button(TRIGGER));
    const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
    await act(async () => { click(byText(dialog(), "button", "근무 완료 확정")); }); await waitFor(() => completionPosts() === 1);
    const original = panel(), request = completionCalls(fx)[0];
    const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
    await press(byText(container, "button", "상세 새로 조회"));
    meMode = "pending"; meGate = null; await windowEvent("focus");
    assert.strictEqual(panel(), original, "자료를 가려도 같은 완료 패널 DOM 유지");
    assert.match(panel().textContent, /로그인 상태를 확인한 뒤/);
    assert.ok(!SUCCESS.test(panel().textContent) && !button(RETRY), "세션 확인 대기 중 결과와 재확인 조작 숨김");
    assert.equal(request.signal.aborted, false, "focus 세션 확인 대기만으로 전송된 완료 POST를 중단하지 않아야 함");
    const meCount = fx.calls.filter(c => c.url === ME_URL).length;
    await press(button("로그인 상태 확인"));
    await press(button("로그인 상태 확인"));
    assert.equal(fx.calls.filter(c => c.url === ME_URL).length, meCount, "진행 중 세션 확인을 공유하며 추가 인증 조회 없음");
    assert.strictEqual(panel(), original, "App 인증 초기화 없이 같은 패널 유지");
    assert.equal(request.signal.aborted, false, "로그인 확인 클릭으로 최초 POST를 끊지 않음");
    const gate = meGate; meMode = "member"; gate?.resolve(); get.resolve(json(200, selectedDetail())); post.resolve(json(200, receiptBody())); await settle(30);
    assert.strictEqual(panel(), original, "재조회와 완료 응답 이후에도 같은 패널 유지");
    assert.strictEqual(completionCalls(fx)[0], request, "최초 요청 유지");
    assert.equal(request.signal.aborted, false);
    assert.equal(completionPosts(), 1, "자동 재전송 없음");
    assert.match(panel().textContent, SUCCESS, "같은 POST의 성공 결과 표시(미확정으로 바뀌지 않음)");
  });
});

describe("D-1 재검증 보강(App, 검증자): 세션 확인 결과에 따른 정보 보호", () => {
  // 보강 이유: D-1 조합(POST·상세 재조회·focus 확인 대기)에서 확인 결과가 다른 계정이면 식별자 보존이 정보를 노출하지 않는지 확인한다.
  for (const who of ["other", "worker", "logout"]) {
    test("D-1 조합 중 /me가 " + who + " → 지원자 정보·완료 결과 숨김, 같은 고용주 재검증 전 숨김 유지, 복구만으로 POST 없음", async () => {
      await toApplicant(); await press(button(TRIGGER));
      const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise);
      await act(async () => { click(byText(dialog(), "button", "근무 완료 확정")); }); await waitFor(() => completionPosts() === 1);
      const get = deferred(); fx.on("GET", DETAIL_URL(101), get.promise);
      await press(byText(container, "button", "상세 새로 조회"));
      meMode = "pending"; meGate = null; await windowEvent("focus");
      const gate = meGate; member = who === "other" ? OTHER : who === "worker" ? SAME_ID_WORKER : null; meMode = "member"; gate?.resolve();
      get.resolve(json(200, selectedDetail())); post.resolve(json(200, receiptBody())); await settle(30);
      assert.ok(!text().includes("가상 지원자 1"), "지원자 정보 숨김"); assert.ok(!SUCCESS.test(text()), "완료 결과 숨김");
      await windowEvent("blur"); meMode = 500; member = EMPLOYER; await windowEvent("focus");
      assert.ok(!text().includes("가상 지원자 1") && !SUCCESS.test(text()), "일시 오류로 해제 안 됨");
      meMode = "member"; await windowEvent("focus"); await checkLogin();
      assert.equal(completionPosts(), 1, "복구만으로 POST 없음");
      assert.ok(panel(), "같은 고용주 복구 뒤 패널: " + text().slice(0, 200));
      assert.match(panel().textContent, /완료 여부가 미확정이에요/, "다른 계정 확인 뒤 받은 200은 성공으로 보지 않고 미확정");
      assert.ok(button(RETRY) && !button(TRIGGER), "같은 근무 재확인만");
    });
  }
});

describe("PR 피드백 재검증 보강(App, 검증자): 패널 로그인 확인", () => {
  const meCount = () => fx.calls.filter(c => c.url === ME_URL).length;
  async function submitting() { await toApplicant(); await press(button(TRIGGER)); const post = deferred(); fx.on("POST", COMPLETION_URL(), post.promise); await act(async () => { click(byText(dialog(), "button", "근무 완료 확정")); }); await waitFor(() => completionPosts() === 1); return post; }
  test("POST 대기 + 세션 확인 일시 실패 → 패널 버튼(반복 실패 포함)만으로 복구, 같은 패널·신호·결과", async () => {
    const post = await submitting(), same = panel(), request = completionCalls(fx)[0]; meMode = 500; await windowEvent("focus"); await press(button("로그인 상태 확인"));
    assert.strictEqual(panel(), same); assert.equal(request.signal.aborted, false); assert.ok(!SUCCESS.test(panel().textContent));
    meMode = "member"; const n = meCount(); await press(button("로그인 상태 확인")); assert.equal(meCount(), n + 1, "완료 훅의 확인 한 번만"); assert.strictEqual(panel(), same); assert.equal(request.signal.aborted, false);
    post.resolve(json(200, receiptBody())); await settle(30); assert.strictEqual(panel(), same); assert.match(panel().textContent, SUCCESS); assert.equal(completionPosts(), 1);
  });
  for (const who of ["other", "worker", "logout"]) test("일시 실패 뒤 패널 버튼이 " + who + " 확인 → POST 중단, 지원자 정보·결과 숨김, 같은 고용주 확인 뒤 미확정만", async () => {
    const post = await submitting(); meMode = 500; await windowEvent("focus"); member = who === "other" ? OTHER : who === "worker" ? SAME_ID_WORKER : null; meMode = "member"; await press(button("로그인 상태 확인"));
    assert.equal(completionCalls(fx)[0].signal.aborted, true); post.resolve(json(200, receiptBody())); await settle(30); assert.ok(!text().includes("가상 지원자 1")); assert.ok(!SUCCESS.test(text()));
    assert.ok(byText(container, "button", "로그인 상태"), "로그인 확인 경로 제공"); member = EMPLOYER; await checkLogin(); assert.match(panel().textContent, /완료 여부가 미확정이에요/); assert.equal(completionPosts(), 1);
  });
  test("준비 GET 대기 중 새 상세가 취소 → 늦은 정상 응답에도 확인창·CSRF·POST 없음", async () => {
    // 취소된 근무의 변경 사유 패널이 원래 하는 조회다. 이 검사의 대상이 아니므로 실패 응답으로만 모의한다.
    fx.always("GET", "/api/farm/work-assignments/7001/change", () => json(500, {}));
    await toApplicant(); const stale = deferred(); stale.promise.ignoreAbort = true; fx.on("GET", DETAIL_URL(101), stale.promise); await press(button(TRIGGER)); detailBody = () => selectedDetail(1, { change: { ...cancelledChange() } });
    await press(byText(container, "button", "상세 새로 조회")); stale.resolve(json(200, selectedDetail())); await settle(30); assert.ok(!dialog() && !button(TRIGGER)); assert.equal(completionPosts(), 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
  });
});
