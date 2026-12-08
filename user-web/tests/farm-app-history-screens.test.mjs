// FarmApplicationHistory.tsx 화면 단위 테스트(jsdom + 모의 fetch). 실제 농업 서버·브라우저는 사용하지 않는다.
// 조회 기간의 "오늘"은 화면과 같은 방식(Asia/Seoul)으로 계산한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { ME_URL, detail as postingDetail } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { BASE, DETAIL, HISTORY, LIST, STATUSES, agreed, assignmentOf, conditions, detail, history, item, page } from "./farm-app-history-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicationHistory } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicationHistory.tsx");

const today = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(new Date());
const shift = (date, days) => { const d = new Date(date + "T00:00:00Z"); d.setUTCDate(d.getUTCDate() + days); return d.toISOString().slice(0, 10); };
const POSTING_URL = id => `/api/farm/job-postings/${id}`;
let fx, root, container, logs, checks, opened, session;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(FarmApplicationHistory, { memberId: WORKER.id, onCheckSession: () => { checks++; }, onOpenPosting: job => { opened.push(job); } })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const $$ = s => [...container.querySelectorAll(s)];
const button = text => byText(container, "button", text);
async function selectPeriod(value) { const select = $('[aria-label="근무 기간 선택"]'); await act(async () => { select.value = value; select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); }
const statusButton = text => byText(container, ".farm-work-status-filter button", text);
const cards = () => $$(".farm-server-application-card");
const apiUrls = () => fx.calls.filter(c => c.url.startsWith(BASE)).map(c => c.url);
const nonGet = () => fx.calls.filter(c => c.method !== "GET");
test('완료된 확정 근무 상세에 근로자 급여 수령 내역을 서버 금액으로 표시한다', async () => {
  const completedAt = '2026-12-10T17:00:00+09:00';
  fx.always('GET', LIST(), () => json(200, page([agreed(7, { displayStatus: 'COMPLETED', completedAt })])));
  fx.always('GET', DETAIL(7), () => json(200, detail(7, { applicationStatus: 'SELECTED', displayStatus: 'COMPLETED', assignment: assignmentOf({ completedAt }) })));
  fx.always('GET', '/api/farm/work-assignments/900/salary-payment', () => json(200, { paymentId: 1, workAssignmentId: 900,
    amount: 105000, currency: 'KRW', status: 'PAID', workCompletedAt: completedAt, requestedAt: completedAt, paidAt: completedAt }));
  await mount(); await press($('.farm-server-application-card button'));
  const salary = $('[aria-label="급여 지급 내역"]'); assert.ok(salary); assert.match(salary.textContent, /급여 수령 내역/);
  assert.match(salary.textContent, /105,000원/); assert.match(salary.textContent, /지급 완료/);
  assert.equal(salary.querySelectorAll('button').length, 1); assert.equal(nonGet().length, 0);
});
async function selectLimit(value) {
  const select = $('[aria-label="조회 개수"]');
  await act(async () => { select.value = String(value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle();
}

beforeEach(() => {
  localStorage.clear(); fx = installFetch(); logs = captureConsole(); checks = 0; opened = []; session = WORKER;
  fx.always("GET", ME_URL, () => json(200, session));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  assert.deepEqual(nonGet(), [], "조회 화면은 POST·PUT·DELETE를 보내지 않음");
});

describe("기본 진입과 필터", () => {
  test("기본: 전체 기간·전체 상태·20건, 날짜 파라미터 없이 조회, 현재 회차 안내", async () => {
    fx.on("GET", LIST(), json(200, page([item(1)])));
    await mount();
    assert.deepEqual(apiUrls(), [LIST()]);
    assert.equal($('[aria-label="근무 기간 선택"]').value, "전체 기간");
    assert.equal(statusButton("전체").getAttribute("aria-pressed"), "true");
    assert.equal($('[aria-label="조회 개수"]').value, "20");
    assert.match(container.textContent, /날짜별 현재 회차만 표시해요/);
    assert.match(container.textContent, /근무일 미확인 내역은 전체 기간에서/);
    assert.match($(".farm-work-result-count").textContent, /불러온 내역 1건/);
  });

  test("상태 필터 8종 (지원 취소 포함): 전체·지원 중·근무 확정·미선정·취소·조기 종료·완료 → status 파라미터", async () => {
    fx.always("GET", LIST(), () => json(200, page([])));
    for (const status of STATUSES.slice(1)) fx.always("GET", LIST({ status }), () => json(200, page([])));
    await mount();
    for (const [label, status] of [["지원 중", "PENDING"], ["근무 확정", "CONFIRMED"], ["미선정", "NOT_SELECTED"], ["지원 취소", "WITHDRAWN"], ["근무 취소", "CANCELLED"],
      ["조기 종료", "EARLY_ENDED"], ["완료", "COMPLETED"], ["전체", "ALL"]]) {
      await press(statusButton(label));
      assert.equal(apiUrls().at(-1), LIST({ status }));
      assert.equal(statusButton(label).getAttribute("aria-pressed"), "true");
    }
  });

  test("기간: 지난 근무 1일·7일·30일(오늘 포함), 예정 근무 7일, 전체 기간 복귀 시 날짜 없음", async () => {
    fx.always("GET", LIST(), () => json(200, page([])));
    const expect = [[1, "past"], [7, "past"], [30, "past"], [7, "upcoming"]].map(([days, dir]) =>
      dir === "past" ? { from: shift(today, 1 - days), to: today } : { from: today, to: shift(today, days - 1) });
    for (const range of expect) fx.always("GET", LIST(range), () => json(200, page([])));
    await mount();
    await selectPeriod("1일");
    assert.equal(apiUrls().at(-1), LIST(expect[0]));
    await selectPeriod("7일");
    assert.equal(apiUrls().at(-1), LIST(expect[1]));
    await selectPeriod("30일");
    assert.equal(apiUrls().at(-1), LIST(expect[2]));
    await press(byText(container, ".farm-work-direction button", "예정 근무"));
    await selectPeriod("7일");
    assert.equal(apiUrls().at(-1), LIST(expect[3]));
    await selectPeriod("전체 기간");
    assert.equal(apiUrls().at(-1), LIST());
  });

  test("전체 기간에서 지난/예정 근무를 누르면 30일로 전환", async () => {
    const range = { from: shift(today, -29), to: today };
    fx.always("GET", LIST(), () => json(200, page([]))).always("GET", LIST(range), () => json(200, page([])));
    await mount();
    await press(byText(container, ".farm-work-direction button", "지난 근무"));
    assert.equal($('[aria-label="근무 기간 선택"]').value, "30일");
    assert.equal(apiUrls().at(-1), LIST(range));
  });

  test("직접 설정: 입력한 범위로 조회, 역전 범위는 오류 안내·요청 없음", async () => {
    fx.always("GET", LIST(), () => json(200, page([])));
    fx.always("GET", LIST({ from: today, to: today }), () => json(200, page([])));
    fx.always("GET", LIST({ from: "2026-11-01", to: today }), () => json(200, page([])));
    await mount();
    await selectPeriod("직접 설정");
    assert.equal(apiUrls().at(-1), LIST({ from: today, to: today }));
    const [start, end] = $$(".farm-work-custom-range input");
    await act(async () => { start.value = "2026-11-01"; start.dispatchEvent(new window.Event("input", { bubbles: true })); start.dispatchEvent(new window.Event("change", { bubbles: true })); });
    await settle();
    assert.equal(apiUrls().at(-1), LIST({ from: "2026-11-01", to: today }));
    const count = apiUrls().length;
    await act(async () => { end.value = "2026-10-01"; end.dispatchEvent(new window.Event("input", { bubbles: true })); end.dispatchEvent(new window.Event("change", { bubbles: true })); });
    await settle();
    assert.ok($("[role=alert]"), "역전 범위 오류 안내");
    assert.equal(apiUrls().length, count, "오류 범위로 요청하지 않음");
  });

  test("조회 개수 변경 → limit 파라미터·첫 페이지부터", async () => {
    fx.on("GET", LIST(), json(200, page([item(1)], "c1"))).on("GET", LIST({ limit: 50 }), json(200, page([item(1)])));
    await mount();
    await selectLimit(50);
    assert.equal(apiUrls().at(-1), LIST({ limit: 50 }));
  });

  test("다음 지원 내역 불러오기 → 커서 요청·이어 붙임, 실패 시 기존 목록 유지·다시 조회", async () => {
    fx.on("GET", LIST(), json(200, page([item(3), item(2)], "c1")))
      .on("GET", LIST({ cursor: "c1" }), json(503, {})).on("GET", LIST({ cursor: "c1" }), json(200, page([item(1)])));
    await mount();
    await press(button("다음 지원 내역 불러오기"));
    assert.equal(cards().length, 2, "기존 목록 유지");
    assert.ok(byText(container, "[role=alert] button", "다시 조회"));
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.equal(cards().length, 3);
    assert.equal(button("다음 지원 내역 불러오기"), undefined);
  });

  test("목록 오류: 503 → 다시 조회로 재요청, 401 → 로그인 상태 확인 버튼(세션 확인 콜백)", async () => {
    fx.on("GET", LIST(), json(503, {})).on("GET", LIST(), json(401, {}));
    await mount();
    assert.equal(cards().length, 0);
    await press(byText(container, "[role=alert] button", "다시 조회"));
    await press(byText(container, "[role=alert] button", "로그인 상태 확인"));
    assert.equal(checks, 1);
  });
});

describe("목록 카드", () => {
  test("확정 전 LATEST 카드: 근무일·제목·작업지 2단어·시간·작목·작업·작업군·일급", async () => {
    fx.on("GET", LIST(), json(200, page([item(1)])));
    await mount();
    const text = cards()[0].textContent;
    for (const value of ["2026.12.10", "[가상] 사과 수확 1", "경기 가평군", "09:00–17:00", "사과 · 수확", "노지 수확", "일급 120,000원", "지원 중 · 1회차"])
      assert.ok(text.includes(value), value);
    assert.ok(!text.includes("약정 일급"));
  });

  test("확정 후 AGREED 카드: 약정 작업지·약정 일급·약정 시간, 기존 item.workDate가 아닌 카드 근무일", async () => {
    fx.on("GET", LIST(), json(200, page([agreed(1, { workDate: "2026-12-10" }, { workDate: "2026-12-11",
      plannedStartAt: "2026-12-11T08:00:00+09:00", plannedEndAt: "2026-12-11T16:00:00+09:00" })])));
    await mount();
    const text = cards()[0].textContent;
    for (const value of ["2026.12.11", "약정 당시", "08:00–16:00", "약정 일급 110,000원", "근무 확정"]) assert.ok(text.includes(value), value);
    assert.ok(!text.includes("2026.12.10"));
  });

  test("자정 통과·24시간 초과 근무: 종료 날짜 차이 표시", async () => {
    fx.on("GET", LIST(), json(200, page([
      item(1, {}, { plannedStartAt: "2026-12-10T22:00:00+09:00", plannedEndAt: "2026-12-11T06:00:00+09:00" }),
      item(2, {}, { plannedStartAt: "2026-12-10T08:00:00+09:00", plannedEndAt: "2026-12-12T09:00:00+09:00" })])));
    await mount();
    assert.match(cards()[0].textContent, /22:00–다음 날 06:00/);
    assert.match(cards()[1].textContent, /08:00–2일 뒤 09:00/);
  });

  test("근무일·일급·시간·작업군 미확인 카드도 전체 기간에서 표시, 다른 값으로 채우지 않음", async () => {
    fx.on("GET", LIST(), json(200, page([item(1, { workDate: "2026-12-10" }, { workDate: null, dailyWage: null, plannedStartAt: null, plannedEndAt: null,
      workGroupId: null, workLocation: null, cropName: null, cropCode: null, availability: "PARTIAL",
      unavailableFields: ["workDate", "dailyWage", "plannedStartAt", "plannedEndAt", "workGroupId", "workLocation", "cropCode"] })])));
    await mount();
    const text = cards()[0].textContent;
    for (const value of ["근무일 확인 필요", "일급 확인 필요", "근무시간 확인 필요", "작업군 확인 필요", "작업지 확인 필요", "작목 확인 필요"])
      assert.ok(text.includes(value), value);
    assert.ok(!text.includes("2026.12.10"), "기존 item.workDate로 채우지 않음");
  });

  test("상태별 부가 정보: 완료일자·취소 사유·조기 종료 시각·미선정 사유·UNKNOWN 확인 필요", async () => {
    fx.on("GET", LIST(), json(200, page([
      agreed(1, { displayStatus: "COMPLETED", completedAt: "2026-12-10T08:00:00Z" }),
      item(2, { displayStatus: "CANCELLED", cancellationType: "SCHEDULE_CANCELLED" }, { reasonCode: "RECRUITMENT_CLOSED" }),
      agreed(3, { displayStatus: "EARLY_ENDED" }, { changeType: "EARLY_ENDED", reasonCode: "WEATHER", effectiveAt: "2026-12-10T03:30:00Z" }),
      item(4, { displayStatus: "NOT_SELECTED", notSelectedReasonCode: "RECRUITMENT_CLOSED" }),
      item(5, { displayStatus: "UNKNOWN" })])));
    await mount();
    const [done, cancelled, early, notSelected, unknown] = cards().map(c => c.textContent);
    assert.match(done, /완료일자: 2026\. 12\. 10\. 오후 5:00 \(한국 시간\)/);
    assert.match(cancelled, /모집 날짜 취소 · 모집 마감/);
    assert.match(early, /실제 종료: .*12:30.* · 기상 사유/);
    assert.match(notSelected, /미선정 사유: 모집 마감/);
    assert.match(unknown, /확인 필요 · 1회차/);
  });

  test("조건 변경 사실과 최신 조건 재확인 완료를 구분, 비교 불가는 확인 필요", async () => {
    fx.on("GET", LIST(), json(200, page([
      item(1, { conditionComparisonStatus: "CHANGED", conditionConfirmation: { source: "APPLICATION", confirmedTermsVersion: 1, latestTermsConfirmed: false,
        acknowledgementId: null, acknowledgedTermsVersion: null, acknowledgedAt: null } }),
      item(2, { conditionComparisonStatus: "CHANGED", conditionConfirmation: { source: "ACKNOWLEDGEMENT", confirmedTermsVersion: 2, latestTermsConfirmed: true,
        acknowledgementId: 5, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-02T01:00:00Z" } }),
      item(3, { conditionComparisonStatus: "UNKNOWN" }), item(4)])));
    await mount();
    const notes = $$(".farm-application-condition-note").map(n => n.textContent);
    assert.deepEqual(notes, ["조건 변경 · 최신 조건 재확인 필요", "조건 변경 · 최신 조건 재확인 완료", "지원 조건 확인 필요", "지원 당시 최신 조건 확인"]);
  });
});

describe("상세·과거 회차·원래 공고", () => {
  async function openDetail(body, listItems = [item(7)]) {
    fx.on("GET", LIST(), json(200, page(listItems))).on("GET", DETAIL(7), json(200, body));
    await mount();
    await press(cards()[0].querySelector(".farm-work-summary"));
  }

  test("카드 클릭 → 상세: 지원 당시·최신 모집·확정 약정 조건 구분, 변경 항목 표시, 조회만으로 동의 아님 안내", async () => {
    await openDetail(detail(7, { conditionComparisonStatus: "CHANGED", appliedTermsVersion: 1, latestTermsVersion: 2, changedFields: ["dailyWage"],
      conditionConfirmation: { source: "APPLICATION", confirmedTermsVersion: 1, latestTermsConfirmed: false, acknowledgementId: null,
        acknowledgedTermsVersion: null, acknowledgedAt: null },
      appliedConditions: conditions({ dailyWage: 100000 }), latestConditions: conditions({ dailyWage: 120000 }),
      assignment: assignmentOf() }));
    const detailEl = $(".farm-application-detail");
    const panels = $$(".farm-application-conditions").map(p => p.querySelector("h3").textContent);
    assert.deepEqual(panels, ["지원 당시 조건", "최신 모집 조건", "확정 당시 약정 조건"]);
    assert.match(detailEl.textContent, /변경 항목: 일급/);
    assert.match(detailEl.textContent, /지원 당시 조건 버전 1 · 최신 조건 버전 2/);
    assert.match(detailEl.textContent, /조건 변경 · 최신 조건 재확인 필요/);
    assert.match(detailEl.textContent, /상세 조회만으로 조건에 동의하거나 지원을 취소하지 않아요/);
    assert.ok(detailEl.textContent.includes("100,000원") && detailEl.textContent.includes("120,000원") && detailEl.textContent.includes("110,000원"));
    assert.equal(byText(detailEl, "button", "지원 취소"), undefined);
    assert.equal(button("조건 재확인"), undefined);
  });

  test("기록 누락은 '조건 동일'·'휴게 없음'으로 표시하지 않음", async () => {
    await openDetail(detail(7, { conditionComparisonStatus: "UNKNOWN", comparisonComplete: false, unavailableComparisonFields: ["breakStartAt", "breakEndAt", "dailyWage"],
      appliedConditions: conditions({ availability: "PARTIAL", breakStartAt: null, breakEndAt: null, dailyWage: null,
        unavailableFields: ["breakStartAt", "breakEndAt", "dailyWage"] }) }));
    const applied = $$(".farm-application-conditions")[0].textContent;
    assert.ok(applied.includes("기록 확인 불가"));
    assert.ok(!applied.includes("휴게 없음"), "누락 휴게를 휴게 없음으로 표시하지 않음");
    assert.match(applied, /최신 조건으로 보완하지 않아요/);
    const text = $(".farm-application-detail").textContent;
    assert.match(text, /조건이 모두 같다고 판단할 수 없어요/);
    assert.match(text, /변경 확인이 제한돼요/);
    assert.ok(!text.includes("비교 가능한 항목의 변경 없음"));
    assert.match(text, /비교 불가: 휴게 시작, 휴게 종료, 일급/);
  });

  test("실제 휴게 없음(기록 있음·null)은 휴게 없음으로 표시", async () => {
    await openDetail(detail(7, { latestConditions: conditions({ breakStartAt: null, breakEndAt: null }) }));
    assert.match($$(".farm-application-conditions")[1].textContent, /휴게 없음/);
  });

  test("과거 회차는 펼칠 때만 조회, 과거 카드 클릭 시 그 지원 ID 상세, 현재 회차 상세 보기", async () => {
    await openDetail(detail(7));
    assert.ok(!apiUrls().some(u => u.includes("/history")), "펼치기 전 조회 없음");
    fx.on("GET", HISTORY(7), json(200, history([item(3, { current: false, applicationRound: 1, title: "[가상] 이전 회차" })], 7)))
      .on("GET", DETAIL(3), json(200, detail(3, { current: false, applicationRound: 1 })))
      .on("GET", HISTORY(3), json(200, history([], 7))).on("GET", DETAIL(7), json(200, detail(7)));
    await press(button("과거 지원 회차 보기"));
    assert.ok(apiUrls().includes(HISTORY(7)));
    const pastCard = $(".farm-application-past .farm-server-application-card");
    assert.match(pastCard.textContent, /이전 회차/);
    await press(pastCard.querySelector(".farm-work-summary"));
    assert.equal(apiUrls().filter(u => u === DETAIL(3)).length, 1);
    assert.match($(".farm-application-detail").textContent, /과거 회차/);
    await press(button("과거 지원 회차 보기"));
    await press(button("현재 회차 상세 보기"));
    assert.match($(".farm-application-detail").textContent, /지원 번호 7/);
  });

  for (const [label, prepare] of [
    ["상세 401", () => fx.on("GET", LIST(), json(200, page([item(7)]))).on("GET", DETAIL(7), json(401, {}))],
    ["상세 조회 후 계정 변경", () => fx.on("GET", LIST(), json(200, page([item(7)]))).on("GET", DETAIL(7), () => { session = { ...WORKER, id: 1002 }; return json(200, detail(7)); })],
  ]) {
    test(label + " → 목록·상세 모두 숨기고 로그인 확인만 표시", async () => {
      prepare();
      await mount();
      await press(cards()[0].querySelector(".farm-work-summary"));
      assert.equal(cards().length, 0, "이전 목록 숨김");
      assert.equal($(".farm-application-detail"), null);
      await press(byText(container, "[role=alert] button", "로그인 상태 확인"));
      assert.equal(checks, 1);
    });
  }

  test("과거 회차 401 → 상세·목록 숨김", async () => {
    await openDetail(detail(7));
    fx.on("GET", HISTORY(7), json(401, {}));
    await press(button("과거 지원 회차 보기"));
    assert.equal($(".farm-application-detail"), null);
    assert.equal(cards().length, 0);
    assert.ok(byText(container, "[role=alert] button", "로그인 상태 확인"));
  });

  test("원래 공고 보기: 서버 공고 상세를 읽은 뒤 기존 공고 화면 콜백(서버 공고 카드)", async () => {
    await openDetail(detail(7));
    const reply = deferred();
    fx.on("GET", POSTING_URL(10), reply.promise);
    await press(button("원래 공고 보기"));
    assert.equal(button("공고 조회 중…").disabled, true);
    assert.deepEqual(opened, [], "응답 전 이동 없음");
    reply.resolve(json(200, postingDetail(10, { title: "[가상] 원래 공고" }))); await settle();
    assert.equal(opened.length, 1);
    assert.equal(opened[0].id, 10);
    assert.equal(opened[0].title, "[가상] 원래 공고");
    assert.equal(opened[0].serverPosting, true);
  });

  test("원래 공고 조회 401 → 이전 자료 숨김·로그인 확인, 이동 없음", async () => {
    await openDetail(detail(7));
    fx.on("GET", POSTING_URL(10), json(401, {}));
    await press(button("원래 공고 보기"));
    assert.deepEqual(opened, []);
    assert.equal($(".farm-application-detail"), null);
    assert.equal(cards().length, 0);
  });

  test("조회 화면 이용 중 모의 works 저장소를 바꾸지 않음", async () => {
    localStorage.setItem("onday-works-v2", "[]");
    await openDetail(detail(7));
    assert.equal(localStorage.getItem("onday-works-v2"), "[]");
    assert.equal(localStorage.length, 1);
  });
});
