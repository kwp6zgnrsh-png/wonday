// farmJobPresentation.ts·FarmPostingDetail.tsx·FarmCursorList.tsx(remote)·FarmDiscovery/FarmHomeJobs 서버 모드 단위 테스트.
// jsdom + 모의 fetch. 날씨 등 공고 외 요청은 모의 함수가 599로 응답하고 기록만 한다(외부로 나가지 않음).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, detail, detailSchedule, jobCalls, meAlways, nonGet, posting, recruitingSchedule } from "./farm-job-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const P = await vite.ssrLoadModule("/src/farmJobPresentation.ts");
const { default: FarmPostingDetail } = await vite.ssrLoadModule("/src/FarmPostingDetail.tsx");
const { default: FarmCursorList } = await vite.ssrLoadModule("/src/FarmCursorList.tsx");
const { FarmJobCard, FarmJobList } = await vite.ssrLoadModule("/src/FarmDiscovery.tsx");
const { default: FarmHomeJobs } = await vite.ssrLoadModule("/src/FarmHomeJobs.tsx");
const { emptyFarmFilters, emptyFarmSearchFilters } = await vite.ssrLoadModule("/src/farmSearch.ts");

let fx, clock, root, container;
const settle = async (n = 10) => { await act(async () => { await flush(n); }); };
async function render(element) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(element); });
  await settle();
}
const button = text => byText(container, "button", text);
const press = async el => { await act(async () => { click(el); }); await settle(); };
const dateRows = () => [...container.querySelectorAll(".farm-server-date")];

beforeEach(() => { localStorage.clear(); fx = installFetch(); clock = installTimers(); });
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
});

describe("farmJobPresentation 변환", () => {
  test("postingCard: 제목·주소·일급·정원·작목·작업 유형은 서버 값, 시간은 비움(목록은 '상세에서 확인'), serverPosting", () => {
    const card = P.postingCard(posting(3));
    assert.deepEqual({ id: card.id, title: card.title, place: card.place, wage: card.wage, count: card.count, crop: card.crop, type: card.type },
      { id: 3, title: "[가상] 공고 3", place: "경기도 이천시 가상 농장 3", wage: 120003, count: 3, crop: "가상 작목", type: "가상 작업" });
    assert.deepEqual([card.start, card.end, card.rest], ["", "", ""]);
    assert.equal(card.serverPosting, true);
    assert.deepEqual(card.workplacePin, { latitude: 37.28, longitude: 127.44 });
    assert.equal(card.workGroupId, "OPEN_FIELD_HARVEST");
  });
  test("이름이 없으면 코드 보존, 좌표 없으면 지도 핀 없음", () => {
    const card = P.postingCard(posting(1, { cropName: null, workTypeName: null, latitude: null, longitude: null }));
    assert.equal(card.crop, "FC03030100030103");
    assert.equal(card.type, "0003");
    assert.equal(card.workplacePin, undefined);
  });
  test("정원 충족·본인 지원 날짜도 모집 날짜에 유지(목록 공고를 숨기지 않음)", () => {
    const full = posting(1, { recruitingSchedules: [
      recruitingSchedule(11, "2026-12-07", { confirmedCount: 3, remainingSlots: 0, canApply: false, unavailableReason: "CAPACITY_FULL" }),
      recruitingSchedule(12, "2026-12-09", { canApply: false, unavailableReason: "ALREADY_APPLIED" })] });
    assert.deepEqual(P.recruitingDates(full), ["2026-12-07", "2026-12-09"]);
    assert.deepEqual(P.postingCard(full).dates, ["2026-12-07", "2026-12-09"]);
  });
  test("detailCard: 날짜별 시간·휴게가 다르면 공통 시간을 만들지 않음", () => {
    const card = P.detailCard(detail(7));
    assert.equal(card.scheduleSummary, "날짜별 일정 확인");
    assert.equal(card.rest, "날짜별 일정 확인");
    assert.equal(card.description, "가상 작업 설명 7");
    assert.deepEqual(card.dates, ["2026-12-07", "2026-12-09"]);
  });
  test("detailCard: 모든 날짜가 같으면 그 시간·휴게 표시, 모두 휴게 없음이면 '휴게 없음'", () => {
    const same = detail(7, { schedules: [detailSchedule(71, "2026-12-07"), detailSchedule(72, "2026-12-08")] });
    assert.equal(P.detailCard(same).scheduleSummary, "09:00–17:00");
    assert.equal(P.detailCard(same).rest, "12:00–13:00");
    const noBreak = detail(7, { schedules: [detailSchedule(71, "2026-12-07", { breakStartAt: null, breakEndAt: null })] });
    assert.equal(P.detailCard(noBreak).rest, "휴게 없음");
  });
  test("timeRange: 당일·자정·연말·윤년 경계와 24시간 초과의 상대 날짜 보존", () => {
    const cases = [
      ["2026-12-07T09:00:00", "2026-12-07T17:00:00", "09:00–17:00"],
      ["2026-12-07T22:00:00", "2026-12-08T06:00:00", "22:00–다음 날 06:00"],
      ["2026-12-07T09:00:00", "2026-12-08T17:00:00", "09:00–다음 날 17:00"],
      ["2026-12-07T09:00:00", "2026-12-09T17:00:00", "09:00–2일 뒤 17:00"],
      ["2026-12-31T22:00:00", "2027-01-01T06:00:00", "22:00–다음 날 06:00"],
      ["2028-02-28T22:00:00", "2028-03-01T06:00:00", "22:00–2일 뒤 06:00"],
    ];
    for (const [start, end, expected] of cases) assert.equal(P.timeRange(start, end), expected);
  });
  test("breakTime: 자정을 넘는 휴게는 근무일을 기준으로 종료 날짜 표시", () => {
    const row = detailSchedule(71, "2026-12-07", {
      plannedStartAt: "2026-12-07T22:00:00", plannedEndAt: "2026-12-08T06:00:00",
      breakStartAt: "2026-12-07T23:30:00", breakEndAt: "2026-12-08T00:30:00",
    });
    assert.equal(P.breakTime(row), "23:30–다음 날 00:30");
  });
  test("breakTime: 휴게 양끝이 다음 날 또는 2일 뒤여도 근무일 대비 날짜 표시", () => {
    const row = detailSchedule(71, "2026-12-07", {
      plannedEndAt: "2026-12-09T17:00:00",
      breakStartAt: "2026-12-08T12:00:00", breakEndAt: "2026-12-08T13:00:00",
    });
    assert.equal(P.breakTime(row), "다음 날 12:00–다음 날 13:00");
    assert.equal(P.breakTime({ ...row, breakStartAt: "2026-12-09T12:00:00", breakEndAt: "2026-12-09T13:00:00" }),
      "2일 뒤 12:00–2일 뒤 13:00");
  });
  test("detailCard: HH:mm이 같아도 당일 근무와 32시간 근무를 공통 시간으로 합치지 않음", () => {
    const value = detail(7, { schedules: [
      detailSchedule(71, "2026-12-07"),
      detailSchedule(72, "2026-12-09", { plannedEndAt: "2026-12-10T17:00:00" }),
    ] });
    assert.equal(P.detailCard(value).scheduleSummary, "날짜별 일정 확인");
    assert.equal(P.detailCard(value).rest, "12:00–13:00");
  });
  test("detailCard: 근무일 대비 휴게 날짜가 다르면 같은 HH:mm 휴게를 합치지 않음", () => {
    const value = detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { plannedEndAt: "2026-12-08T17:00:00" }),
      detailSchedule(72, "2026-12-09", { plannedEndAt: "2026-12-10T17:00:00",
        breakStartAt: "2026-12-10T12:00:00", breakEndAt: "2026-12-10T13:00:00" }),
    ] });
    assert.equal(P.detailCard(value).scheduleSummary, "09:00–다음 날 17:00");
    assert.equal(P.detailCard(value).rest, "날짜별 일정 확인");
  });
  test("detailCard: 절대 날짜가 달라도 상대 근무·휴게 조건이 같으면 공통 요약 유지", () => {
    const value = detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { plannedStartAt: "2026-12-07T22:00:00", plannedEndAt: "2026-12-08T06:00:00",
        breakStartAt: "2026-12-08T00:00:00", breakEndAt: "2026-12-08T00:30:00" }),
      detailSchedule(72, "2026-12-31", { plannedStartAt: "2026-12-31T22:00:00", plannedEndAt: "2027-01-01T06:00:00",
        breakStartAt: "2027-01-01T00:00:00", breakEndAt: "2027-01-01T00:30:00" }),
    ] });
    assert.equal(P.detailCard(value).scheduleSummary, "22:00–다음 날 06:00");
    assert.equal(P.detailCard(value).rest, "다음 날 00:00–다음 날 00:30");
  });
  test("detailCard: 다음 날과 2일 뒤의 동일한 종료 시각을 다른 조건으로 구분", () => {
    const value = detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { plannedEndAt: "2026-12-08T17:00:00" }),
      detailSchedule(72, "2026-12-09", { plannedEndAt: "2026-12-11T17:00:00" }),
    ] });
    assert.equal(P.detailCard(value).scheduleSummary, "날짜별 일정 확인");
  });
  test("사유·상태·작업군 이름: 알려진 값은 이름, 알 수 없는 사유·null은 일반 안내, 미등록 작업군", () => {
    assert.equal(P.unavailableMessage("CAPACITY_FULL"), "정원 충족");
    assert.equal(P.unavailableMessage("ALREADY_APPLIED"), "이미 지원한 날짜");
    assert.equal(P.unavailableMessage("ALREADY_CONFIRMED"), "이미 확정된 날짜");
    for (const value of ["SCHEDULE_STATUS_UNAVAILABLE", "APPLICATION_STATUS_UNAVAILABLE", "<script>", null])
      assert.equal(P.unavailableMessage(value), "현재 지원할 수 없어요.");
    assert.deepEqual(["OPEN", "PAUSED", "CLOSED", "REMOVED"].map(P.recruitmentName), ["모집 중", "일시중단", "마감", "모집 취소"]);
    assert.equal(P.workGroupName(null), "미등록");
    assert.equal(P.workGroupName("FACILITY_HARVEST"), "시설 수확");
    assert.equal(P.workGroupName("NEW_GROUP"), "NEW_GROUP");
  });
});

describe("FarmPostingDetail 상세 화면", () => {
  const mountDetail = (props = {}) => render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {}, ...props }));

  test("마운트 시 상세 API를 새로 요청(GET), 로딩 안내 → 날짜별 시작·종료·휴게·상태·확정·남은 자리", async () => {
    const reply = deferred();
    meAlways(fx).on("GET", DETAIL_URL(7), reply.promise);
    await mountDetail();
    assert.match(container.textContent, /공고 상세를 불러오고 있어요/);
    reply.resolve(json(200, detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { confirmedCount: 1, remainingSlots: 2 }),
      detailSchedule(72, "2026-12-09", { plannedStartAt: "2026-12-09T10:00:00", plannedEndAt: "2026-12-09T15:00:00", breakStartAt: null, breakEndAt: null }),
    ] })));
    await settle();
    assert.deepEqual(jobCalls(fx).map(c => c.url), [DETAIL_URL(7)]);
    const rows = dateRows().map(r => r.textContent);
    assert.match(rows[0], /2026-12-07 · 모집 중/);
    assert.match(rows[0], /근무 09:00–17:00 · 12:00–13:00/);
    assert.match(rows[0], /확정 1명 · 남은 자리 2명/);
    assert.match(rows[1], /근무 10:00–15:00 · 휴게 없음/);
    assert.match(container.textContent, /시간대: GMT\+9/);
    assert.match(container.textContent, /작업군 · 노지 수확/);
    assert.deepEqual(nonGet(fx), []);
  });

  test("자정을 넘는 근무·휴게의 종료 날짜를 일정 행과 상세 요약에 표시", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [
      detailSchedule(71, "2026-12-31", {
        plannedStartAt: "2026-12-31T22:00:00", plannedEndAt: "2027-01-01T06:00:00",
        breakStartAt: "2026-12-31T23:30:00", breakEndAt: "2027-01-01T00:30:00",
      }),
    ] })));
    await mountDetail();
    assert.match(dateRows()[0].textContent, /2026-12-31 · 모집 중/);
    assert.match(dateRows()[0].textContent, /근무 22:00–다음 날 06:00 · 23:30–다음 날 00:30/);
    const summary = container.querySelector(".farm-condition-grid");
    assert.ok(summary, "상세 조건 요약");
    assert.match(summary.textContent, /22:00–다음 날 06:00/);
    assert.match(summary.textContent, /23:30–다음 날 00:30/);
  });

  test("32시간·2일 초과 근무와 다음 날 휴게를 구분하고 상이한 조건의 공통 요약을 막음", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { plannedEndAt: "2026-12-08T17:00:00",
        breakStartAt: "2026-12-08T12:00:00", breakEndAt: "2026-12-08T13:00:00" }),
      detailSchedule(72, "2026-12-09", { plannedEndAt: "2026-12-11T17:00:00",
        breakStartAt: "2026-12-11T12:00:00", breakEndAt: "2026-12-11T13:00:00" }),
    ] })));
    await mountDetail();
    const rows = dateRows().map(row => row.textContent);
    assert.match(rows[0], /근무 09:00–다음 날 17:00 · 다음 날 12:00–다음 날 13:00/);
    assert.match(rows[1], /근무 09:00–2일 뒤 17:00 · 2일 뒤 12:00–2일 뒤 13:00/);
    const summary = container.querySelector(".farm-condition-grid");
    assert.ok(summary, "상세 조건 요약");
    assert.equal((summary.textContent.match(/날짜별 일정 확인/g) ?? []).length, 2);
    assert.deepEqual(nonGet(fx), []);
  });

  test("OPEN·PAUSED·CLOSED·REMOVED·시작 경과·정원 충족·이미 지원·이미 확정·알 수 없는 사유: canApply=false 날짜는 선택 불가", async () => {
    const off = (id, date, status, reason, extra = {}) => detailSchedule(id, date, { status, canApply: false, unavailableReason: reason, ...extra });
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7, { workGroupId: null, schedules: [
      detailSchedule(71, "2026-12-01"),
      off(72, "2026-12-02", "PAUSED", "RECRUITMENT_PAUSED"), off(73, "2026-12-03", "CLOSED", "RECRUITMENT_CLOSED"),
      off(74, "2026-12-04", "REMOVED", "RECRUITMENT_CANCELLED"), off(75, "2026-12-05", "OPEN", "SCHEDULE_STARTED"),
      off(76, "2026-12-06", "OPEN", "CAPACITY_FULL", { confirmedCount: 3, remainingSlots: 0 }),
      off(77, "2026-12-07", "OPEN", "ALREADY_APPLIED"), off(78, "2026-12-08", "OPEN", "ALREADY_CONFIRMED"),
      off(79, "2026-12-09", "OPEN", "SOMETHING_NEW"),
    ] })));
    await mountDetail();
    const rows = dateRows();
    assert.deepEqual(rows.map(r => r.disabled), [false, true, true, true, true, true, true, true, true]);
    const texts = rows.map(r => r.textContent);
    for (const [i, word] of [[0, "지원 가능한 날짜"], [1, "일시중단"], [1, "모집 일시중단"], [2, "마감"], [3, "모집 취소"], [4, "근무 시작"],
      [5, "정원 충족"], [5, "확정 3명 · 남은 자리 0명"], [6, "이미 지원한 날짜"], [7, "이미 확정된 날짜"], [8, "현재 지원할 수 없어요."]])
      assert.ok(texts[i].includes(word), `${i}: ${word} / ${texts[i]}`);
    assert.ok(!texts[8].includes("SOMETHING_NEW"), "알 수 없는 코드 원문 미노출");
    assert.match(container.textContent, /작업군 · 미등록/);
    await press(rows[1]);
    assert.equal(rows[1].getAttribute("aria-pressed"), "false");
  });

  test("날짜 선택은 선택 표시만: 지원 완료·접수 성공 문구 없음, 쓰기 요청 없음, 브라우저 근무 내역 저장 없음", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)));
    await mountDetail();
    await press(dateRows()[0]);
    assert.equal(dateRows()[0].getAttribute("aria-pressed"), "true");
    const status = container.querySelector(".farm-detail-dates [role=status]").textContent;
    assert.match(status, /1개 날짜 선택/);
    assert.match(status, /온라인 지원은 준비 중이에요/);
    assert.ok(!/지원 완료|접수 완료|지원했어요|지원되었/.test(container.textContent));
    assert.equal(button("지원하기"), undefined);
    assert.deepEqual(nonGet(fx), []);
    assert.equal(localStorage.getItem("onday-works-v2"), null);
  });

  test("'최신 일정 다시 조회'는 실제 재요청, 조건 버전이 바뀌면 이전 선택은 유효하지 않음", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)))
      .on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [detailSchedule(71, "2026-12-07", { termsVersion: 2 }), detail(7).schedules[1]] })));
    await mountDetail();
    await press(dateRows()[0]);
    assert.match(container.textContent, /1개 날짜 선택/);
    await press(button("최신 일정 다시 조회"));
    assert.equal(jobCalls(fx).length, 2);
    assert.equal(dateRows()[0].getAttribute("aria-pressed"), "false");
    assert.ok(!container.textContent.includes("개 날짜 선택"));
  });

  test("재조회에서 선택 날짜가 지원 불가로 바뀌면 선택 수에서 제외", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)))
      .on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [detailSchedule(71, "2026-12-07", { canApply: false, unavailableReason: "CAPACITY_FULL", remainingSlots: 0, confirmedCount: 3 }), detail(7).schedules[1]] })));
    await mountDetail();
    await press(dateRows()[0]);
    await press(button("최신 일정 다시 조회"));
    assert.equal(dateRows()[0].disabled, true);
    assert.ok(!container.textContent.includes("개 날짜 선택"));
  });

  test("404 → 안내와 '공고 다시 조회'(재요청), 성공 시 상세 표시", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(404, {})).on("GET", DETAIL_URL(7), json(200, detail(7)));
    await mountDetail();
    assert.match(container.querySelector("[role=alert]").textContent, /공고를 찾을 수 없어요/);
    await press(button("공고 다시 조회"));
    assert.equal(jobCalls(fx).length, 2);
    assert.equal(dateRows().length, 2);
  });

  test("서버 오류·형식 오류 → '공고 다시 조회', 401 → '로그인 상태 다시 확인'(세션 확인 콜백)", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(500, {}));
    await mountDetail();
    assert.ok(button("공고 다시 조회"));
    await act(async () => { root.unmount(); }); root = null; container.remove();
    let checks = 0;
    fx.on("GET", DETAIL_URL(7), empty(401));
    await mountDetail({ onCheckSession: () => { checks++; } });
    await press(button("로그인 상태 다시 확인"));
    assert.equal(checks, 1);
    assert.equal(jobCalls(fx).length, 2, "세션 오류 버튼은 재조회하지 않음");
  });

  test("공고 변경(7→8) 후 7의 늦은 응답은 표시하지 않음", async () => {
    const late7 = lateIgnoringAbort();
    meAlways(fx).on("GET", DETAIL_URL(7), late7.promise).on("GET", DETAIL_URL(8), json(200, detail(8, { title: "공고 8" })));
    await mountDetail();
    await mountDetail({ postingId: 8 });
    assert.equal(jobCalls(fx)[0].signal.aborted, true);
    late7.resolve(json(200, detail(7, { title: "공고 7" })));
    await settle();
    assert.ok(container.textContent.includes("공고 8"));
    assert.ok(!container.textContent.includes("공고 7"));
  });

  test("계정 변경(1001→1002) 후 이전 계정 상세 미표시, 새 계정으로 재요청", async () => {
    let member = WORKER;
    fx.always("GET", "/api/farm/auth/me", () => json(200, member));
    const late = lateIgnoringAbort();
    fx.on("GET", DETAIL_URL(7), late.promise).on("GET", DETAIL_URL(7), json(200, detail(7, { title: "B가 본 공고" })));
    await mountDetail();
    member = { ...WORKER, id: 1002 };
    await mountDetail({ memberId: 1002 });
    late.resolve(json(200, detail(7, { title: "A가 본 공고" })));
    await settle();
    assert.ok(container.textContent.includes("B가 본 공고"));
    assert.ok(!container.textContent.includes("A가 본 공고"));
  });

  test("찜 버튼 유지: favorite 표시와 onFavoriteChange 호출", async () => {
    let toggles = 0;
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)));
    await mountDetail({ favorite: true, onFavoriteChange: () => { toggles++; } });
    const fav = container.querySelector(".farm-detail-topline .farm-favorite-button");
    assert.ok(fav, "찜 버튼");
    assert.equal(fav.getAttribute("aria-pressed"), "true");
    await press(fav);
    assert.equal(toggles, 1);
  });
});

describe("목록 화면 서버 모드", () => {
  const cards = [P.postingCard(posting(1)), P.postingCard(posting(2, {
    title: "정원 찬 공고", recruitingSchedules: [recruitingSchedule(21, "2026-12-07", { confirmedCount: 3, remainingSlots: 0, canApply: false, unavailableReason: "CAPACITY_FULL" }), recruitingSchedule(22, "2026-12-09")] }))];

  test("FarmJobCard 서버 공고: '작목 · 작업 유형', 시간은 '상세에서 확인'", async () => {
    await render(h(FarmJobCard, { job: cards[0], openDays: 2, onOpen: () => {} }));
    assert.match(container.querySelector(".farm-job-type").textContent, /^가상 작목 · 가상 작업/);
    assert.match(container.querySelector(".farm-job-schedule").textContent, /^상세에서 확인 · 하루 3명/);
  });

  test("FarmCursorList remote: 받은 항목 30개를 모두 표시(로컬 8개 커서로 자르지 않음), 로컬 모드는 기존대로 8개+더보기", async () => {
    const items = Array.from({ length: 30 }, (_, i) => ({ id: i + 1 }));
    const renderItem = item => h("p", { key: item.id, className: "row" }, String(item.id));
    await render(h(FarmCursorList, { remote: true, items, queryKey: "q", renderItem }));
    assert.equal(container.querySelectorAll(".row").length, 30);
    assert.equal(button("다음 내역 불러오기"), undefined);
    await render(h(FarmCursorList, { items, queryKey: "q", renderItem }));
    assert.equal(container.querySelectorAll(".row").length, 8);
    assert.ok(button("다음 내역 불러오기"));
  });

  const listProps = extra => ({
    employer: false, jobs: cards, mode: "일자리 상세검색", onModeChange: () => {}, filters: emptyFarmFilters, onFilterChange: () => {},
    searchFilters: emptyFarmSearchFilters, onSearchFilterChange: () => {}, preferences: emptyFarmFilters, onSettings: () => {},
    onOpen: () => {}, openDays: job => job.dates.length, availableDates: job => job.dates, ...extra,
  });

  test("FarmJobList serverMode: 검색 메뉴·상세검색 비활성+준비 안내, '조회한 공고 N건', 필터가 있어도 받은 공고 전부 표시(정원 찬 공고 포함)", async () => {
    await render(h(FarmJobList, listProps({ serverMode: true, filters: { ...emptyFarmFilters, query: "없는검색어" },
      searchFilters: { ...emptyFarmSearchFilters, query: "없는검색어" } })));
    const modes = [...container.querySelectorAll(".farm-browse-modes button")];
    assert.equal(modes.length, 3);
    assert.ok(modes.every(b => b.disabled));
    assert.match(container.textContent, /상세검색과 맞춤·지역별 검색은 준비 중이에요/);
    assert.equal(container.querySelector("fieldset.farm-server-search-fields").disabled, true);
    assert.match(container.querySelector(".farm-list-toolbar").textContent, /조회한 공고 2건/);
    assert.deepEqual([...container.querySelectorAll(".farm-job-card strong")].map(s => s.textContent), ["[가상] 공고 1", "정원 찬 공고"]);
  });

  test("FarmJobList serverMode '맞춤·지역별' 모드여도 지역 지도·맞춤 설정 대신 받은 목록", async () => {
    for (const mode of ["맞춤 일자리", "지역별 일자리"]) {
      await render(h(FarmJobList, listProps({ serverMode: true, mode })));
      assert.equal(container.querySelector(".farm-search-note"), null, mode);
      assert.equal(container.querySelectorAll(".farm-job-card").length, 2, mode);
    }
  });

  test("FarmJobList serverPending: 로딩 중 빈 결과 안내를 띄우지 않음", async () => {
    await render(h(FarmJobList, listProps({ serverMode: true, serverPending: true, jobs: [] })));
    assert.equal(container.querySelector(".farm-empty"), null);
  });

  test("FarmJobList 로컬 모드(고용주·기존): 검색어 필터 유지, 메뉴 활성, 서버 안내 없음", async () => {
    await render(h(FarmJobList, listProps({ searchFilters: { ...emptyFarmSearchFilters, query: "없는검색어" } })));
    assert.ok([...container.querySelectorAll(".farm-browse-modes button")].every(b => !b.disabled));
    assert.ok(!container.textContent.includes("준비 중이에요"));
    assert.equal(container.querySelectorAll(".farm-job-card").length, 0);
    assert.match(container.querySelector(".farm-list-toolbar").textContent, /^공고 0건/);
  });

  const homeProps = extra => ({ jobs: cards, preferences: emptyFarmFilters, availableDates: job => job.dates, onSettings: () => {}, onOpen: () => {}, ...extra });

  test("FarmHomeJobs serverMode: '전체 일자리' 외 분류 비활성, 현재 조회 기준 안내, '조회한 모집 공고 N건', 시간 '상세에서 확인'", async () => {
    await render(h(FarmHomeJobs, homeProps({ serverMode: true })));
    const tabs = [...container.querySelectorAll(".farm-home-job-tabs button")];
    assert.deepEqual(tabs.map(b => [b.textContent, b.disabled]), [["전체 일자리", false], ["맞춤 일자리", true], ["지역별 일자리", true]]);
    assert.match(container.textContent, /현재 조회한 공고 기준으로 표시해요/);
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고 2건/);
    assert.ok([...container.querySelectorAll(".farm-home-job-facts")].some(f => f.textContent.includes("상세에서 확인")));
    assert.equal(container.querySelectorAll(".farm-home-job-item").length, 2, "정원 찬 공고도 표시");
  });

  test("FarmHomeJobs 캘린더형(서버 모드)도 조회 기준 안내 유지", async () => {
    await render(h(FarmHomeJobs, homeProps({ serverMode: true })));
    const calendar = byText(container, ".farm-home-job-controls button", "캘린더형");
    assert.ok(calendar, "캘린더형 버튼");
    await press(calendar);
    assert.match(container.textContent, /현재 조회한 공고 기준으로 표시해요/);
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고/);
  });

  test("FarmHomeJobs serverPending → 빈 결과 안내 없음 / 로컬 모드는 기존 '모집 공고' 문구·분류 활성", async () => {
    await render(h(FarmHomeJobs, homeProps({ serverMode: true, serverPending: true, jobs: [] })));
    assert.equal(container.querySelector(".farm-empty"), null);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    await render(h(FarmHomeJobs, homeProps({})));
    assert.ok([...container.querySelectorAll(".farm-home-job-tabs button")].every(b => !b.disabled));
    assert.match(container.querySelector(".farm-home-results").textContent, /^모집 공고/);
    assert.ok(!container.textContent.includes("현재 조회한 공고 기준"));
  });
});
