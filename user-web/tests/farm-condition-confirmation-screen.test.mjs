// FarmApplicationHistory.tsx 지원 상세 + FarmConditionConfirmationPanel.tsx(재확인 확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 탭 전환·bfcache·포커스, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { DETAIL, LIST, assignmentOf, conditions, confirmation, item, page } from "./farm-app-history-support.mjs";
import { CONFIRM_TIMEOUT, CONFIRM_URL, CSRF_URL, ME_URL, confirmCalls, confirmedDetail, flow, initialBody, needDetail, postingCalls, postingFor,
  POSTING_URL, reconfirmBody } from "./farm-condition-confirmation-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicationHistory } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicationHistory.tsx");
const { useFarmConditionConfirmation } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmConditionConfirmation.ts");

const OTHER = { ...WORKER, id: 1002, name: "다른 가상 근로자" };
let fx, clock, logs, root, container, session, visibility, checks, generation;
// App처럼 재확인 기록 훅은 FarmApplicationHistory 바깥(수명이 더 긴 곳)에 둔다. generation을 바꾸면 지원 내역 화면만 다시 만든다.
function Harness({ memberId, generation }) {
  const actions = useFarmConditionConfirmation(memberId);
  return memberId === null ? null : h(FarmApplicationHistory, { key: memberId + ":" + generation, memberId, confirmationActions: actions,
    onCheckSession: () => checks++, onOpenPosting: () => {} });
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = WORKER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const panel = () => $('[aria-label="근로자 조건 재확인"]');
const panelText = () => panel()?.textContent ?? "";
const panelButton = label => panel() && byText(panel(), "button", label);
const dialog = () => $('[role=dialog][aria-label="근무 조건 재확인"]');
const confirmButton = () => dialog() && byText(dialog(), "button", "이 조건을 확인했어요");
const detailCalls = (id = 1) => fx.calls.filter(c => c.url === DETAIL(id)).length;
const listCalls = () => fx.calls.filter(c => c.url === LIST()).length;
const flowSince = mark => flow({ calls: fx.calls.slice(mark) });
const detailOk = (id = 1, body = needDetail(id)) => fx.always("GET", DETAIL(id), () => json(200, body));
const postingOk = (schedule = {}, id = 1) => fx.always("GET", POSTING_URL(), () => json(200, postingFor(id, schedule)));
async function openDetail(id = 1) {
  await press([...container.querySelectorAll(".farm-server-application-card")].find(c => c.textContent.includes("[가상] 사과 수확 " + id)).querySelector(".farm-work-summary"));
  assert.ok($(".farm-application-detail"), "상세 표시: " + text().slice(0, 300));
}
async function ready(body, schedule) { detailOk(1, body); postingOk(schedule); await render(); await openDetail(1); }
async function openDialog() { await press(panelButton("최신 조건 재확인")); assert.ok(dialog(), "확인창: " + panelText()); }
async function reenter() { await render(null); generation++; await render(WORKER.id); await openDetail(1); }
async function hide() { let snapshot; visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); snapshot = text(); }); await settle(); return snapshot; }
async function returnVisible() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const sessionBlockedScreen = () => !!byText(container, "button", "로그인 상태 확인") && !$(".farm-application-detail");

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CONFIRM_TIMEOUT, 15000]); logs = captureConsole();
  session = WORKER; checks = 0; generation = 0; visibility = "visible"; localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
  fx.always("GET", LIST(), () => json(200, page([item(1, { latestTermsVersion: 2, conditionComparisonStatus: "CHANGED", conditionConfirmation: confirmation({ latestTermsConfirmed: false }) }), item(2)])));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 재확인 기록 없음");
});

describe("비교·확인창", () => {
  test("상세에 지원 당시·최신 조건 비교와 '선정·자리 확보 아님' 안내, 조회만으로 POST 없음", async () => {
    await ready();
    assert.ok(text().includes("지원 당시 조건") && text().includes("최신 모집 조건"));
    assert.match(text(), /조건 변경 · 최신 조건 재확인 필요/);
    assert.match(panelText(), /재확인은 선정이나 자리 확보를 의미하지 않아요/);
    assert.ok(panelButton("최신 조건 재확인"));
    assert.deepEqual(confirmCalls(fx), []); assert.equal(postingCalls(fx).length, 0, "버튼 전에는 공고 조회도 없음");
  });
  test("'최신 조건 재확인' → 공고 GET만 하고 확인창(근무일·시간·일급·작업지·버전·안내), CSRF·POST 없음", async () => {
    await ready();
    const mark = fx.calls.length;
    await openDialog();
    assert.equal(postingCalls(fx).length, 1);
    assert.ok(!fx.calls.slice(mark).some(c => c.url === CSRF_URL || c.method !== "GET"), "확인창 열기만으로 CSRF·POST 없음");
    const d = dialog().textContent;
    for (const part of ["[가상] 사과 수확 1", "2026-12-10", "일급 130,000원", "작업지 경기 가평군 가상면 사과길 1", "조건 버전 2", "재확인은 선정이나 자리 확보를 의미하지 않아요"]) assert.ok(d.includes(part), part + " in " + d);
    assert.match(d, /근무 .*~/);
  });
  test("돌아가기·바깥 클릭·Escape는 요청 없이 닫힘", async () => {
    await ready();
    await openDialog(); await press(byText(dialog(), "button", "돌아가기")); assert.equal(dialog(), null);
    await openDialog(); await press($(".modal-shade")); assert.equal(dialog(), null);
    await openDialog();
    await act(async () => { dialog().dispatchEvent(new window.KeyboardEvent("keydown", { key: "Escape", bubbles: true })); }); await settle();
    assert.equal(dialog(), null);
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("PAUSED·정원 충족·신규 지원 불가 일정이어도 재확인 확인창은 열림(신규 지원 가능 여부와 혼동하지 않음)", async () => {
    await ready(undefined, { status: "PAUSED", remainingSlots: 0, confirmedCount: 3, canApply: false, unavailableReason: "FULL" });
    await openDialog();
  });
});

describe("확정·성공", () => {
  test("명시적 확정 → /me·CSRF·/me·POST·/me, 본문 버전 2, 상세 유지·상세·목록 재조회·확인 상태 갱신", async () => {
    await ready();
    await openDialog();
    const mark = fx.calls.length, details = detailCalls(), lists = listCalls();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(1, confirmedDetail());
    await press(confirmButton());
    assert.deepEqual(flowSince(mark).slice(0, 5), ["me", "csrf", "me", "POST", "me"]);
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }]);
    await waitFor(() => detailCalls() > details && listCalls() > lists);
    assert.ok($(".farm-application-detail"), "상세 위치 유지");
    assert.equal(dialog(), null);
    assert.match(text(), /조건 변경 · 최신 조건 재확인 완료/);
    assert.match(text(), /최신 조건 확인일시: /);
    assert.match(panelText(), /요청 버전 2 확인 결과: /);
    assert.match(panelText(), /이미 최신 조건을 확인했어요/);
    assert.equal(panelButton("최신 조건 재확인").disabled, true);
  });
  test("INITIAL_APPLICATION 결과는 새 확인 시각 없이 '최초 지원으로 이미 확인한 조건'으로 표시", async () => {
    await ready();
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(200, initialBody()));
    detailOk(1, needDetail(1, { conditionConfirmation: confirmation({ source: "INITIAL_APPLICATION", confirmedTermsVersion: 2, latestTermsConfirmed: true }) }));
    await press(confirmButton());
    assert.match(panelText(), /요청 버전 2 확인 결과: 최초 지원으로 이미 확인한 조건이에요/);
    assert.ok(!/조건 확인일시/.test(text()), "새 확인 시각 표시 없음");
  });
  test("과거 버전 확인 시각은 '버전 1 조건 확인일시', 버전 미상은 '과거 조건 확인일시 (버전 미확인)'로 표시(최신으로 표시하지 않음)", async () => {
    await ready(needDetail(1, { conditionConfirmation: confirmation({ source: "RECONFIRMATION", confirmedTermsVersion: 1, latestTermsConfirmed: false,
      acknowledgementId: 40, acknowledgedTermsVersion: 1, acknowledgedAt: "2026-11-30T10:00:00+09:00" }) }));
    assert.match(text(), /버전 1 조건 확인일시: /);
    assert.ok(!text().includes("최신 조건 확인일시"));
    await press(byText(container, "button", "← 지원 목록으로"));
    detailOk(1, needDetail(1, { conditionConfirmation: confirmation({ source: "RECONFIRMATION", confirmedTermsVersion: 1, latestTermsConfirmed: false,
      acknowledgementId: 40, acknowledgedTermsVersion: null, acknowledgedAt: "2026-11-30T10:00:00+09:00" }) }));
    await openDetail(1);
    assert.match(text(), /과거 조건 확인일시 \(버전 미확인\): /);
    assert.ok(!text().includes("최신 조건 확인일시"));
  });
  test("성공 뒤 새 조건 버전 3이 생기면 새 확인창(버전 3)을 거쳐 다시 확인", async () => {
    await ready();
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(1, confirmedDetail());
    await press(confirmButton());
    await press(byText(container, "button", "← 지원 목록으로"));
    detailOk(1, needDetail(1, { latestTermsVersion: 3, conditionConfirmation: confirmation({ source: "RECONFIRMATION", confirmedTermsVersion: 2, latestTermsConfirmed: false,
      acknowledgementId: 55, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00+09:00" }) }));
    postingOk({ termsVersion: 3 });
    await openDetail(1);
    await openDialog();
    assert.ok(dialog().textContent.includes("조건 버전 3"));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3, acknowledgementId: 56 })));
    await press(confirmButton());
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 3]);
  });
});

describe("처리 제한(최종 판단은 서버)", () => {
  for (const [name, body] of [
    ["과거 회차", needDetail(1, { current: false })],
    ["선정된 건", needDetail(1, { applicationStatus: "SELECTED", displayStatus: "CONFIRMED", assignment: assignmentOf() })],
    ["지원 취소 건", needDetail(1, { applicationStatus: "CANCELLED", displayStatus: "CANCELLED" })],
  ]) {
    test(name + " → 버튼 비활성·현재 회차 대기 안내, 눌러도 공고 조회·POST 없음", async () => {
      await ready(body);
      const b = panelButton("최신 조건 재확인");
      assert.equal(b.disabled, true);
      assert.match(panelText(), /본인의 현재 회차 지원 대기 건만 재확인할 수 있어요/);
      await act(async () => { click(b); }); await settle();
      assert.equal(postingCalls(fx).length, 0); assert.equal(dialog(), null);
    });
  }
  test("최신 조건 확인 불가(availability) → 비활성", async () => {
    await ready(needDetail(1, { latestConditions: conditions({ availability: "UNAVAILABLE", dailyWage: null }) }));
    assert.equal(panelButton("최신 조건 재확인").disabled, true);
    assert.match(panelText(), /최신 조건을 모두 확인할 수 없어/);
  });
  for (const [name, schedule, message] of [
    // 공고 파서 규칙: OPEN이 아닌 일정은 canApply:false와 사유 문자열이 있어야 한다.
    ["마감(CLOSED)", { status: "CLOSED", canApply: false, unavailableReason: "CLOSED" }, /모집 중·일시중단인 날짜에서만 재확인할 수 있어요/],
    ["모집 취소(REMOVED)", { status: "REMOVED", canApply: false, unavailableReason: "REMOVED" }, /모집 중·일시중단인 날짜에서만 재확인할 수 있어요/],
    ["공고 버전 변경", { termsVersion: 3 }, /근무 조건이 변경됐어요. 최신 상세를 다시 조회하고 읽어 주세요/],
  ]) {
    test("확인창 전 조회에서 " + name + " → 확인창 없이 안내, POST 없음, '최신 상세 다시 조회'는 상세 재조회만", async () => {
      await ready(undefined, schedule);
      await press(panelButton("최신 조건 재확인"));
      assert.equal(dialog(), null);
      assert.match(panelText(), message);
      const before = detailCalls();
      await press(panelButton("최신 상세 다시 조회"));
      assert.ok(detailCalls() > before);
      assert.deepEqual(confirmCalls(fx), []);
    });
  }
  test("공고에 해당 일정이 없으면 버전 변경으로 보고 확인창 없음", async () => {
    detailOk(1); fx.always("GET", POSTING_URL(), () => json(200, postingFor(9)));
    await render(); await openDetail(1);
    await press(panelButton("최신 조건 재확인"));
    assert.equal(dialog(), null); assert.match(panelText(), /근무 조건이 변경됐어요/);
  });
  test("서버가 근무 시작을 판단하면 확인창 없이 시작 전까지만 안내", async () => {
    // 이전에는 단말 시각과 비교했다. 현재는 서버 beforeStart=false를 기준으로 같은 차단 목적을 검증한다.
    await ready(undefined, { beforeStart: false });
    await press(panelButton("최신 조건 재확인"));
    assert.equal(dialog(), null); assert.match(panelText(), /근무 시작 전까지만 재확인할 수 있어요/);
  });
  test("확인창 전 공고 조회 401 → 내 지원 내역 전체를 로그인 확인으로 전환, POST 없음", async () => {
    detailOk(1); fx.always("GET", POSTING_URL(), () => json(401, {}));
    await render(); await openDetail(1);
    await press(panelButton("최신 조건 재확인"));
    assert.ok(sessionBlockedScreen(), text().slice(0, 200));
    assert.deepEqual(confirmCalls(fx), []);
  });
});

describe("409·미확정", () => {
  test("POST 409 TERMS_VERSION_CONFLICT → 안내, 자동 재전송 없음, 최신 상세 재조회 뒤 새 확인창(버전 3)에서만 새 POST", async () => {
    await ready();
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "TERMS_VERSION_CONFLICT" }));
    await press(confirmButton());
    assert.match(panelText(), /근무 조건이 변경됐어요. 최신 상세를 읽은 뒤 다시 확인해 주세요/);
    await settle(20);
    assert.equal(confirmCalls(fx).length, 1, "자동 재전송 없음");
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 });
    await press(panelButton("최신 상세 다시 조회"));
    assert.equal(confirmCalls(fx).length, 1, "재조회만으로 POST 없음");
    await openDialog();
    assert.ok(dialog().textContent.includes("조건 버전 3"));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
    await press(confirmButton());
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 3]);
  });
  for (const [name, reply] of [["500", () => json(500, {})], ["통신 실패", () => new TypeError("lost")], ["잘못된 성공 응답", () => json(200, reconfirmBody(1, { applicationRound: 2 }))]]) {
    test("POST " + name + " → 미확정 안내·'최초 버전으로 재확인 결과 확인', 상세 버전이 3으로 바뀌어도 재확인 본문은 버전 2", async () => {
      await ready();
      await openDialog();
      fx.on("POST", CONFIRM_URL(), reply);
      await press(confirmButton());
      assert.match(panelText(), /조건 재확인 결과를 확인하지 못했어요/);
      assert.ok(!/요청 버전 2 확인 결과/.test(panelText()), "완료로 표시하지 않음");
      assert.equal(panelButton("최신 조건 재확인"), undefined, "미확정 건은 새 확인 불가");
      await press(byText(container, "button", "← 지원 목록으로"));
      detailOk(1, needDetail(1, { latestTermsVersion: 3 }));
      await openDetail(1);
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
      detailOk(1, confirmedDetail());
      await press(panelButton("최초 버전으로 재확인 결과 확인"));
      assert.deepEqual(confirmCalls(fx).map(c => [c.url, JSON.parse(c.init.body).termsVersion]), [[CONFIRM_URL(1), 2], [CONFIRM_URL(1), 2]]);
      assert.match(panelText(), /요청 버전 2 확인 결과/);
    });
  }
  test("확인 버튼 연속 클릭 → POST 1회", async () => {
    await ready();
    await openDialog();
    const gate = deferred(); fx.on("POST", CONFIRM_URL(), () => gate.promise);
    const b = confirmButton();
    await act(async () => { click(b); click(b); }); await settle();
    assert.match(panelText(), /로그인·조건 재확인 결과를 확인하고 있어요/);
    detailOk(1, confirmedDetail());
    gate.resolve(json(200, reconfirmBody())); await settle();
    assert.equal(confirmCalls(fx).length, 1);
  });
});

describe("재인증 후 복구(F01과 같은 경로)", () => {
  test("POST 200 뒤 마지막 /me 401 → 내역 전체 차단 → 같은 회원 재인증·재진입 뒤 다시 차단되지 않고 최초 버전으로 결과 확인", async () => {
    await ready();
    await openDialog();
    fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(401, {}));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await press(confirmButton());
    assert.ok(sessionBlockedScreen(), "새 세션 오류는 즉시 차단: " + text().slice(0, 200));
    assert.ok(!text().includes("[가상] 사과 수확 1"), "이전 지원 정보 비노출");
    detailOk(1, needDetail(1, { latestTermsVersion: 3 }));
    await reenter();
    assert.ok($(".farm-application-detail"), "재진입 상세가 다시 차단되지 않음");
    assert.match(panelText(), /로그인 상태를 확인한 뒤 다시 진행해 주세요/);
    assert.equal(panelButton("최신 조건으로 다시 확인"), undefined, "전송 이력 건은 새 확인 불가");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(1, confirmedDetail());
    await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 2], "상세 버전 3이어도 최초 버전 2");
    assert.match(panelText(), /요청 버전 2 확인 결과/);
  });
  test("전송 전 /me 401 → 재인증·재진입 뒤 '요청은 전송되지 않았어요', 결과 확인 버튼 없음, 새 확인창에서 확정해야 첫 POST", async () => {
    await ready();
    await openDialog();
    fx.on("GET", ME_URL, json(401, {}));
    await press(confirmButton());
    assert.ok(sessionBlockedScreen());
    await reenter();
    assert.ok($(".farm-application-detail"));
    assert.match(panelText(), /요청은 전송되지 않았어요. 최신 조건의 확인창을 다시 거쳐 주세요/);
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined, "결과 확인으로 첫 POST 금지");
    const mark = fx.calls.length;
    await press(panelButton("최신 조건으로 다시 확인"));
    assert.ok(dialog(), "새 확인창");
    assert.ok(!fx.calls.slice(mark).some(c => c.url === CSRF_URL || c.method !== "GET"), "확인창 준비는 공고 GET만");
    assert.deepEqual(confirmCalls(fx), []);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(1, confirmedDetail());
    await press(confirmButton());
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }]);
  });
  test("재진입 뒤 결과 확인에서 새로 세션 오류 → 내역 전체 즉시 재차단, 다시 재진입하면 결과 확인 경로 유지", async () => {
    await ready();
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(503, {}));
    fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(401, {}));
    await press(confirmButton());
    await reenter();
    fx.on("GET", ME_URL, json(401, {}));
    await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.ok(sessionBlockedScreen(), "새 세션 오류 재차단");
    assert.ok(!text().includes("[가상] 사과 수확 1"));
    assert.equal(confirmCalls(fx).length, 1, "재확인 POST 미전송");
    await reenter();
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
  });
  test("다른 회원으로 바뀌면 이전 회원의 결과·미확정 안내를 보이지 않음", async () => {
    await ready();
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await press(confirmButton());
    assert.match(panelText(), /결과를 확인하지 못했어요/);
    await render(null); session = OTHER; generation++; await render(OTHER.id); await openDetail(1);
    assert.ok(!/결과를 확인하지 못했어요|최초 버전으로|요청 버전/.test(panelText()), panelText());
    assert.ok(panelButton("최신 조건 재확인"));
  });
});

describe("이탈·탭 숨김·늦은 응답", () => {
  test("확인창 전 공고 조회 대기 중 목록으로 이탈 → 늦은 응답 뒤에도 확인창·POST 없음", async () => {
    detailOk(1);
    const gate = deferred(); fx.on("GET", POSTING_URL(), () => gate.promise);
    await render(); await openDetail(1);
    await press(panelButton("최신 조건 재확인"));
    await press(byText(container, "button", "← 지원 목록으로"));
    gate.resolve(json(200, postingFor(1))); await settle();
    assert.equal(dialog(), null); assert.deepEqual(confirmCalls(fx), []);
  });
  test("전처리(CSRF) 대기 중 상세 이탈 → POST 없음, 재진입하면 일반 재확인 버튼", async () => {
    await ready();
    await openDialog();
    const gate = deferred(); fx.on("GET", CSRF_URL, () => gate.promise);
    await press(confirmButton());
    await press(byText(container, "button", "← 지원 목록으로"));
    gate.resolve(json(200, CSRF)); await settle();
    assert.deepEqual(confirmCalls(fx), []);
    await openDetail(1);
    assert.ok(!/최초 버전으로/.test(panelText()));
  });
  test("POST 대기 중 상세 이탈 → 롤백으로 보지 않음, 중단 무시한 늦은 200도 무시, 재진입하면 미확정 결과 확인", async () => {
    await ready();
    await openDialog();
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise);
    await press(confirmButton());
    await waitFor(() => confirmCalls(fx).length === 1);
    await press(byText(container, "button", "← 지원 목록으로"));
    late.resolve(json(200, reconfirmBody())); await settle();
    await openDetail(1);
    assert.match(panelText(), /전송됐을 수 있어요/);
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.ok(!/요청 버전 2 확인 결과/.test(panelText()), "늦은 응답이 성공으로 덮지 않음");
  });
  test("상세 표시 중 탭 숨김 → 숨김 이벤트 안에서 상세·확인창 즉시 제거, 복귀 뒤 세션 확인과 새 상세 조회가 끝나야 표시", async () => {
    await ready();
    await openDialog();
    const snapshot = await hide();
    // 상세(비교 조건·버전·재확인 영역)만 대상이다. 숨겨진 목록 카드는 기존 목록 조회 방식대로 남는다(관찰 O-2).
    for (const part of ["최신 모집 조건", "지원 당시 조건 버전", "조건 버전 2", "130,000", "최신 근무 조건 재확인"]) assert.ok(!snapshot.includes(part), "숨김 즉시 제거: " + part);
    assert.equal(dialog(), null);
    const gate = deferred(); fx.on("GET", DETAIL(1), () => gate.promise);
    const before = fx.calls.length;
    await returnVisible();
    assert.ok(!$(".farm-application-detail"), "새 조회 전 비노출");
    assert.ok(fx.calls.slice(before).some(c => c.url === ME_URL), "복귀 뒤 세션 확인");
    gate.resolve(json(200, needDetail(1))); await settle();
    assert.ok($(".farm-application-detail"));
    assert.equal(dialog(), null, "확인창은 자동으로 다시 열리지 않음");
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("공고 조회 중 pagehide → 확인창 열지 않음, POST 없음", async () => {
    detailOk(1);
    const gate = deferred(); fx.on("GET", POSTING_URL(), () => gate.promise);
    await render(); await openDetail(1);
    await press(panelButton("최신 조건 재확인"));
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); }); await settle();
    gate.resolve(json(200, postingFor(1))); await settle();
    assert.equal(dialog(), null); assert.deepEqual(confirmCalls(fx), []);
  });
  test("탭 숨김 중 늦게 도착한 상세 응답은 표시하지 않음", async () => {
    detailOk(1); postingOk();
    await render();
    const late = lateIgnoringAbort(); fx.on("GET", DETAIL(1), () => late.promise);
    await press([...container.querySelectorAll(".farm-server-application-card")][0].querySelector(".farm-work-summary"));
    await hide();
    late.resolve(json(200, needDetail(1))); await settle();
    assert.ok(!text().includes("최신 모집 조건"), "숨김 중 상세 비노출");
  });
});

describe("기존 조회 유지", () => {
  test("기간·상태 필터·목록·과거 회차 보기·지원 취소 준비 중 안내 유지", async () => {
    await ready();
    assert.ok(byText(container, ".farm-work-status-filter button", "전체"));
    assert.ok(byText(container, "button", "과거 지원 회차 보기"));
    assert.match(text(), /지원 취소·근무 취소 연결은 준비 중이에요. 상세 조회만으로 조건에 동의한 것으로 처리하지 않아요/);
    assert.ok(!text().includes("조건 재확인 요청 연결은 준비 중"));
  });
  test("확정 근무 상세는 약정 조건을 계속 표시하고 재확인은 비활성", async () => {
    await ready(needDetail(1, { applicationStatus: "SELECTED", displayStatus: "CONFIRMED", assignment: assignmentOf() }));
    assert.match(text(), /확정 당시 약정 조건/);
    assert.equal(panelButton("최신 조건 재확인").disabled, true);
  });
});

describe("POST 인증 거절 뒤 최신 조건 확인창", () => {
  for (const status of [401, 403]) {
    test("최초 POST " + status + " 뒤 같은 회원 복구는 최신 확인창과 명시적 동의 후 버전 3 전송", async () => {
      await ready(); await openDialog();
      fx.on("POST", CONFIRM_URL(), json(status, {})); await press(confirmButton());
      assert.equal($(".farm-application-detail"), null);
      detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 });
      await reenter();
      assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
      assert.match(panelText(), /인증·권한 검사에서 거절/);
      assert.equal(confirmCalls(fx).length, 1);
      await press(panelButton("최신 조건으로 다시 확인"));
      assert.ok(dialog()); assert.match(dialog().textContent, /조건 버전 3/);
      assert.equal(confirmCalls(fx).length, 1, "최신 조회·확인창 열기는 POST하지 않음");
      await press(byText(dialog(), "button", "돌아가기"));
      assert.equal(confirmCalls(fx).length, 1);
      await openDialog();
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
      await press(confirmButton());
      assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 3]);
      assert.match(panelText(), /요청 버전 3 확인 결과/);
    });
    test("이전 미확정의 재확인 POST " + status + "는 최신 확인창 대신 최초 버전 확인 유지", async () => {
      await ready(); await openDialog();
      fx.on("POST", CONFIRM_URL(), json(503, {})); await press(confirmButton());
      fx.on("POST", CONFIRM_URL(), json(status, {})); await press(panelButton("최초 버전으로 재확인 결과 확인"));
      detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter();
      assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
      assert.equal(panelButton("최신 조건으로 다시 확인"), undefined);
      assert.equal(confirmCalls(fx).length, 2);
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(panelButton("최초 버전으로 재확인 결과 확인"));
      assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 2, 2]);
    });
  }
});

// POST 401/403 재검증 보완(검증자 추가, 2026-12-01): 계정 변경·로그아웃 숨김과 복구 뒤 새 오류 재차단.
describe("POST 인증 거절 재검증 보완(검증자)", () => {
  test("최초 POST 401 → 상세·조건 즉시 숨김, 로그아웃 중 표시 없음, 다른 회원에게 거절 안내·이전 자료 비노출", async () => {
    await ready(); await openDialog();
    fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    assert.ok(sessionBlockedScreen());
    // 내역 차단 화면의 세션 안내 문구(거절 사유)는 지원 자료가 아니므로 숨김 대상에서 뺀다.
    for (const part of ["[가상] 사과 수확 1", "130,000", "최신 모집 조건", "근무 조건 재확인"]) assert.ok(!text().includes(part), "숨김: " + part);
    await render(null);
    assert.equal(container.textContent, "", "로그아웃 상태 표시 없음");
    session = OTHER; generation++; await render(OTHER.id); await openDetail(1);
    assert.ok(!/인증·권한 검사에서 거절|최초 버전으로|요청 버전|로그인 상태를 확인한 뒤/.test(panelText()), panelText());
    assert.ok(panelButton("최신 조건 재확인"));
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("최초 POST 403 → 재진입 뒤 '최신 조건으로 다시 확인'의 공고 조회가 401이면 내역 전체 재차단, POST 없음", async () => {
    await ready(); await openDialog();
    fx.on("POST", CONFIRM_URL(), json(403, {})); await press(confirmButton());
    await reenter();
    fx.always("GET", POSTING_URL(), () => json(401, {}));
    await press(panelButton("최신 조건으로 다시 확인"));
    assert.ok(sessionBlockedScreen());
    assert.equal(dialog(), null); assert.equal(confirmCalls(fx).length, 1);
  });
  test("최초 POST 401 → 새 확인창 동의 → 다시 POST 401이면 즉시 재차단, 재진입 뒤에도 결과 확인 없이 최신 확인 경로", async () => {
    await ready(); await openDialog();
    fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    await reenter();
    await press(panelButton("최신 조건으로 다시 확인"));
    fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    assert.ok(sessionBlockedScreen(), "복구 뒤 새 오류 재차단");
    await reenter();
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    assert.match(panelText(), /인증·권한 검사에서 거절/);
    assert.ok(panelButton("최신 조건으로 다시 확인"));
    assert.equal(confirmCalls(fx).length, 2);
  });
  test("최초 POST 401 → 재진입만으로는 POST·CSRF 없음", async () => {
    await ready(); await openDialog();
    fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    const mark = fx.calls.length;
    await reenter();
    assert.ok(!fx.calls.slice(mark).some(c => c.url === CSRF_URL || c.method !== "GET"));
  });
});

describe("PR #85: 성공 버전·충돌·서버 시각", () => {
  test("이전 성공 버전 2와 실패한 새 요청 버전 3을 구분하고 최신 조회에도 성공 유지", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter();
    await openDialog(); fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await press(confirmButton());
    assert.match(panelText(), /확인 완료 버전 2/); assert.match(panelText(), /현재 요청 버전 3/);
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    const count = confirmCalls(fx).length;
    await press(panelButton("최신 상세 다시 조회"));
    assert.equal(confirmCalls(fx).length, count); assert.match(panelText(), /확인 완료 버전 2/);
    await openDialog(); assert.match(dialog().textContent, /조건 버전 3/);
    assert.equal(confirmCalls(fx).length, count, "최신 조회와 확인창은 자동 POST하지 않음");
  });
  test("새 버전 401 차단 중 이전 성공 숨김, 복구 후 최신 확인창 준비에도 성공 보존", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter();
    await openDialog(); fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    assert.equal($(".farm-application-detail"), null); assert.ok(!text().includes("확인 완료 버전 2"));
    await reenter(); assert.ok(!panelText().includes("확인 완료 버전 2"));
    await press(panelButton("최신 조건으로 다시 확인"));
    assert.ok(dialog()); assert.match(panelText(), /확인 완료 버전 2/);
    assert.equal(confirmCalls(fx).length, 2);
  });
  test("새 버전 전송 중 이탈 후에도 이전 성공과 새 미확정을 함께 표시", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter(); await openDialog();
    const late = lateIgnoringAbort(); fx.on("POST", CONFIRM_URL(), () => late.promise); await press(confirmButton());
    await press(byText(container, "button", "← 지원 목록으로"));
    late.resolve(json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
    await settle(); await openDetail(1);
    assert.match(panelText(), /확인 완료 버전 2/); assert.match(panelText(), /현재 요청 버전 3 · 결과 미확정/);
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
  });
  test("최초 WORK_STATE_CONFLICT는 최신 상세 조회 후 새 동의만 허용", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await press(confirmButton());
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    const details = detailCalls(); await press(panelButton("최신 상세 다시 조회"));
    assert.ok(detailCalls() > details); assert.equal(confirmCalls(fx).length, 1);
    await openDialog(); assert.equal(confirmCalls(fx).length, 1);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    assert.equal(confirmCalls(fx).length, 2);
  });
  test("단말 시계만 빨라도 서버 beforeStart=true면 확인창 허용", async () => {
    await ready(); const original = Date.now;
    try {
      Date.now = () => Date.parse("2036-01-01T00:00:00Z");
      await openDialog(); assert.ok(dialog()); assert.equal(confirmCalls(fx).length, 0);
    } finally { Date.now = original; }
  });
  test("서버 시작 상태 미제공은 단말 시계로 추측하지 않음", async () => {
    await ready(undefined, { beforeStart: undefined }); await press(panelButton("최신 조건 재확인"));
    assert.equal(dialog(), null); assert.match(panelText(), /서버의 근무 시작 상태를 확인할 수 없어요/);
  });
  test("조회 뒤 서버 시각이 시작에 도달하면 WORK_ALREADY_STARTED 안내", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_ALREADY_STARTED" })); await press(confirmButton());
    assert.match(panelText(), /근무 시작 전까지만/); assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    assert.equal(confirmCalls(fx).length, 1);
  });
});

// PR #85 재검증 보완(검증자 추가, 2026-12-02): 다른 회원 숨김, 선행 미확정 뒤 충돌, 단말 시계가 느린 경우, 재진입만으로 POST 없음.
describe("PR #85 재검증 보완(검증자)", () => {
  test("버전 2 성공 뒤 버전 3 미확정 → 다른 회원에게 확인 완료·미확정 안내 비노출, 로그아웃 중 표시 없음", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter();
    await openDialog(); fx.on("POST", CONFIRM_URL(), json(500, {})); await press(confirmButton());
    assert.match(panelText(), /확인 완료 버전 2/); assert.match(panelText(), /현재 요청 버전 3 · 결과 미확정/);
    await render(null);
    assert.equal(container.textContent, "");
    session = OTHER; generation++; await render(OTHER.id); await openDetail(1);
    assert.ok(!/확인 완료 버전|현재 요청 버전|결과 미확정|최초 버전으로/.test(panelText()), panelText());
    assert.ok(panelButton("최신 조건 재확인"));
  });
  test("버전 2 성공 뒤 버전 3 POST 401 → 같은 회원 재진입만으로는 POST·CSRF 없고 이전 성공도 숨김 유지", async () => {
    await ready(); await openDialog(); fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    detailOk(1, needDetail(1, { latestTermsVersion: 3 })); postingOk({ termsVersion: 3 }); await reenter();
    await openDialog(); fx.on("POST", CONFIRM_URL(), json(401, {})); await press(confirmButton());
    const mark = fx.calls.length;
    await reenter(); await reenter();
    assert.ok(!fx.calls.slice(mark).some(c => c.url === CSRF_URL || c.method !== "GET"), "재진입만으로 POST·CSRF 없음");
    assert.ok(!panelText().includes("확인 완료 버전"));
    assert.equal(confirmCalls(fx).length, 2);
  });
  test("선행 미확정 뒤 재확인 WORK_STATE_CONFLICT → 최초 버전 결과 확인 유지, '최신 상세 다시 조회'는 조회만, 다시 확인은 버전 2", async () => {
    await ready(); await openDialog();
    fx.on("POST", CONFIRM_URL(), json(503, {})); await press(confirmButton());
    fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" })); await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.match(panelText(), /현재 요청 버전 2 · 결과 미확정/);
    detailOk(1, needDetail(1, { latestTermsVersion: 3 }));
    const details = fx.calls.filter(c => c.url === DETAIL(1)).length;
    await press(panelButton("최신 상세 다시 조회"));
    assert.ok(fx.calls.filter(c => c.url === DETAIL(1)).length > details);
    assert.equal(confirmCalls(fx).length, 2, "조회만으로 POST 없음");
    assert.equal(panelButton("최신 조건 재확인"), undefined, "미확정 중 새 확인창 없음");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 2, 2]);
  });
  test("단말 시계가 느려도 서버 beforeStart=false면 확인창 차단", async () => {
    await ready(undefined, { beforeStart: false }); const original = Date.now;
    try {
      Date.now = () => Date.parse("2020-01-01T00:00:00Z");
      await press(panelButton("최신 조건 재확인"));
      assert.equal(dialog(), null); assert.match(panelText(), /근무 시작 전까지만 재확인할 수 있어요/);
    } finally { Date.now = original; }
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("PAUSED·정원 충족·이미 지원(canApply false)이어도 서버 beforeStart=true면 확인창 허용", async () => {
    await ready(undefined, { status: "PAUSED", remainingSlots: 0, confirmedCount: 3, canApply: false, unavailableReason: "ALREADY_APPLIED", beforeStart: true });
    await openDialog();
    assert.deepEqual(confirmCalls(fx), []);
  });
});

// main 통합 재검증 보완(검증자 추가, 2026-12-02): 작업군 전용(workTypeCode null) 공고와 버전 2 조회 계약에서도 재확인 확인창이 서버 beforeStart로 판단.
describe("main 통합 재검증 보완(검증자)", () => {
  const contractHeader = call => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === "x-farm-posting-contract")?.[1];
  const workGroupOnly = (schedule = {}) => fx.always("GET", POSTING_URL(), () => json(200, { ...postingFor(1, schedule), workTypeCode: null, workTypeName: null }));
  test("workTypeCode·workTypeName null 공고 + 서버 beforeStart=true → 버전 2 헤더로 조회, 확인창 열기만으로 POST 없음, 동의 뒤 POST 1회", async () => {
    detailOk(1); workGroupOnly(); await render(); await openDetail(1);
    await openDialog();
    assert.equal(postingCalls(fx).length, 1);
    assert.equal(contractHeader(postingCalls(fx)[0]), "2");
    assert.deepEqual(confirmCalls(fx), [], "확인창 열기만으로는 POST 없음");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody())); await press(confirmButton());
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2]);
  });
  test("workTypeCode null 공고 + 서버 beforeStart=false → 확인창 없이 시작 전 안내, POST 없음", async () => {
    detailOk(1); workGroupOnly({ beforeStart: false }); await render(); await openDetail(1);
    await press(panelButton("최신 조건 재확인"));
    assert.equal(dialog(), null); assert.match(panelText(), /근무 시작 전까지만 재확인할 수 있어요/);
    assert.equal(contractHeader(postingCalls(fx)[0]), "2");
    assert.deepEqual(confirmCalls(fx), []);
  });
});
