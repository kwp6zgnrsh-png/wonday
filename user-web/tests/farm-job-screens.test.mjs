// farmJobPresentation.ts·FarmPostingDetail.tsx·FarmCursorList.tsx(remote)·FarmDiscovery/FarmHomeJobs 서버 모드 단위 테스트.
// jsdom + 모의 fetch. 날씨 등 공고 외 요청은 모의 함수가 599로 응답하고 기록만 한다(외부로 나가지 않음).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, detail, detailSchedule, jobCalls, meAlways, nonGet, posting, recruitingSchedule } from "./farm-job-support.mjs";
import { CSRF } from "./farm-login-support.mjs";
import { APPLY_URL, CSRF_URL, SERVER_SECRET_MESSAGE, UUID_V4, bodyOf, headerOf, postCalls, receiptFor } from "./farm-apply-support.mjs";
import { storageDump } from "./farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const P = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const { default: FarmPostingDetail } = await vite.ssrLoadModule("/src/domains/farm/components/FarmPostingDetail.tsx");
const { FarmFavoriteContext } = await vite.ssrLoadModule("/src/domains/farm/model/farmFavoriteContext.ts");
const { useFarmFavorites } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmFavorites.ts");
const { default: FarmCursorList } = await vite.ssrLoadModule("/src/domains/farm/components/FarmCursorList.tsx");
const { FarmJobCard, FarmJobList } = await vite.ssrLoadModule("/src/domains/farm/components/FarmDiscovery.tsx");
const { default: FarmHomeJobs } = await vite.ssrLoadModule("/src/domains/farm/components/FarmHomeJobs.tsx");
const { emptyFarmFilters, emptyFarmSearchFilters } = await vite.ssrLoadModule("/src/domains/farm/model/farmSearch.ts");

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
const assertDisplayedDetailLocked = () => {
  assert.ok(container.textContent.includes(detail(7).title), "기존 공고 제목 유지");
  assert.equal(dateRows().length, detail(7).schedules.length, "실제 일정 행 유지");
  assert.ok(dateRows().every(row => row.disabled), "표시된 일정 선택 잠금");
  const submit = container.querySelector(".farm-server-apply button");
  assert.ok(submit, "실제 지원 버튼 유지");
  assert.equal(submit.disabled, true, "표시된 지원 버튼 잠금");
};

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
    assert.ok(!container.textContent.includes("시간대:"));
    assert.ok(!container.textContent.includes("작업군 ·"));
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
    assert.ok(!container.textContent.includes("작업군 ·"));
    await press(rows[1]);
    assert.equal(rows[1].getAttribute("aria-pressed"), "false");
  });

  // 2026-11-30 APP-02: 조회 전용 시절의 "온라인 지원은 준비 중·지원 버튼 없음·POST 없음" 기대를 실제 접수 계약으로 갱신
  // (user-web/docs/farm-apply-api.md). 날짜 선택만으로는 접수되지 않는다는 핵심 단언은 유지한다.
  test("날짜 선택만으로는 POST·접수 완료 없음: 선택 전 지원 버튼 비활성, 선택 후 'N개 날짜에 지원하기' 활성, 모의 근무 내역 저장 없음", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)));
    await mountDetail();
    const submit = () => container.querySelector(".farm-server-apply button");
    assert.equal(submit().disabled, true);
    assert.match(submit().textContent, /지원할 날짜를 선택해 주세요/);
    await press(dateRows()[0]);
    assert.equal(dateRows()[0].getAttribute("aria-pressed"), "true");
    const status = container.querySelector(".farm-detail-dates [role=status]").textContent;
    assert.match(status, /1개 날짜 선택/);
    assert.ok(!container.textContent.includes("선정을 기다려 주세요"));
    assert.equal(submit().disabled, false);
    assert.match(submit().textContent, /1개 날짜에 지원하기/);
    assert.ok(!/지원 완료|접수 완료|지원했어요|지원되었/.test(container.textContent));
    assert.deepEqual(nonGet(fx), [], "날짜 선택만으로 POST 없음");
    await press(dateRows()[0]);
    assert.equal(submit().disabled, true, "선택 해제 시 다시 비활성");
    assert.equal(localStorage.getItem("onday-works-v2"), null);
  });

  test("창 복귀 시 정원 충족 일정을 다시 조회해 빈자리 선택 가능, POST 없음", async () => {
    const full = detail(7, { schedules: [detailSchedule(71, "2026-12-07", {
      canApply: false, unavailableReason: "CAPACITY_FULL", confirmedCount: 3, remainingSlots: 0,
    })] });
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, full))
      .on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [detailSchedule(71, "2026-12-07")] })));
    await mountDetail();
    assert.equal(dateRows()[0].disabled, true);
    await act(async () => { window.dispatchEvent(new window.Event("focus")); });
    await settle();
    assert.equal(jobCalls(fx).length, 2);
    assert.equal(dateRows()[0].disabled, false);
    await press(dateRows()[0]);
    assert.equal(dateRows()[0].getAttribute("aria-pressed"), "true");
    assert.deepEqual(nonGet(fx), []);
  });

  test("일정이 없으면 안내를 표시하고 지원은 비활성", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [] })));
    await mountDetail();
    assert.equal(container.querySelector(".farm-posting-apply-panel .farm-empty").textContent, "등록된 근무일이 없어요.");
    assert.equal(container.querySelector(".farm-server-apply button").disabled, true);
    assert.deepEqual(nonGet(fx), []);
  });

  test("지원공고는 근무 조건·날짜 카드를 유지하고 불필요한 안내를 제거", async () => {
    meAlways(fx).on("GET", DETAIL_URL(7), json(200, detail(7)));
    await mountDetail();
    assert.equal(container.querySelector(".farm-task-card"), null);
    assert.ok(!container.textContent.includes("날짜별 근무시간을 확인해 주세요"));
    assert.equal(button("최신 일정 다시 조회"), undefined);
    assert.match(container.querySelector(".farm-condition-grid").textContent, /하루 모집.*필요 경력/s);
    assert.ok(!container.textContent.includes("작업군 ·"));
    const heading = container.querySelector("#farm-server-dates");
    assert.equal(heading.textContent, "근무일과 지원 가능 여부");
    assert.equal(heading.nextElementSibling, dateRows()[0]);
    assert.equal(dateRows().length, 2);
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

describe("FarmPostingDetail 지원 접수 (APP-02)", () => {
  let applied, member;
  const mountApply = (props = {}) => render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {},
    onApplied: result => { applied.push(result); }, ...props }));
  const submitButton = () => container.querySelector(".farm-server-apply button");
  const receipt = () => container.querySelector(".farm-application-receipt");
  const resultArea = () => container.querySelector(".farm-server-application");
  const detailGets = () => jobCalls(fx).filter(c => c.method === "GET" && c.url === DETAIL_URL(7)).length;
  const keyOf = call => headerOf(call, "Idempotency-Key");
  beforeEach(() => {
    applied = []; member = WORKER;
    fx.always("GET", "/api/farm/auth/me", () => json(200, member));
    fx.always("GET", CSRF_URL, () => json(200, CSRF));
  });
  const applyAt = async (rows = [0]) => {
    for (const i of rows) await press(dateRows()[i]);
    await press(submitButton());
  };

  test("선택 후 지원 버튼을 눌렀을 때만 POST(오름차순·조건 버전), 201 → 지원 접수 완료·지원 번호·회차·접수 시각, 상세 재조회·완료 콜백", async () => {
    fx.on("GET", DETAIL_URL(7), json(200, detail(7)))
      .on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: detail(7).schedules.map(s => ({ ...s, canApply: false, unavailableReason: "ALREADY_APPLIED" })) })))
      .on("POST", APPLY_URL(7), receiptFor(7));
    await mountApply();
    await press(dateRows()[1]); await press(dateRows()[0]);
    assert.equal(postCalls(fx).length, 0, "선택만으로는 POST 없음");
    await press(submitButton());
    assert.equal(postCalls(fx).length, 1);
    assert.deepEqual(bodyOf(postCalls(fx)[0]), { schedules: [{ workScheduleId: 71, termsVersion: 1 }, { workScheduleId: 72, termsVersion: 1 }] });
    assert.match(keyOf(postCalls(fx)[0]), UUID_V4);
    const text = receipt().textContent;
    assert.match(text, /지원 접수 완료/);
    assert.match(text, /지원 번호 9001 · 1회차/);
    assert.match(text, /지원 번호 9002 · 1회차/);
    assert.match(text, /2026-12-07 · 접수 당시 지원 대기/);
    assert.match(text, /접수 시각 .*2026.*\(한국 시간\)/);
    assert.match(text, /최초 접수 결과예요\. 이후 선정·취소 상태는 내 근무의 지원 상세에서 확인해 주세요\./);
    assert.ok(!/선정됐|선정 완료|확정됐|근무 확정/.test(text), "현재 선정 상태로 오해할 표시 없음");
    assert.equal(detailGets(), 2, "접수 후 상세 재조회");
    assert.equal(applied.length, 1);
    assert.equal(applied[0].status, 201);
    assert.ok(dateRows().every(r => r.getAttribute("aria-pressed") === "false"), "선택 해제");
    assert.match(dateRows()[0].textContent, /이미 지원한 날짜/);
    assert.equal(localStorage.getItem("onday-works-v2"), null, "모의 근무 내역 없음");
  });

  test("'접수 결과 다시 확인' → 같은 키·본문 POST, 200 → '기존 접수 결과 확인'(지원 번호 유지)", async () => {
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), receiptFor(7)).on("POST", APPLY_URL(7), receiptFor(7, 200));
    await mountApply();
    await applyAt([0]);
    await press(byText(container, ".farm-application-receipt button", "접수 결과 다시 확인"));
    const [first, second] = postCalls(fx);
    assert.equal(keyOf(second), keyOf(first));
    assert.equal(second.init.body, first.init.body);
    assert.match(receipt().textContent, /기존 접수 결과 확인/);
    assert.match(receipt().textContent, /지원 번호 9001 · 1회차/);
    assert.deepEqual(applied.map(r => r.status), [201, 200]);
  });

  test("결과 미확정(500): 날짜 변경·새 지원·일정 재조회 차단, '같은 요청으로 접수 확인' → 같은 키·본문, 201 표시", async () => {
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), json(500, { message: SERVER_SECRET_MESSAGE })).on("POST", APPLY_URL(7), receiptFor(7));
    await mountApply();
    await applyAt([0, 1]);
    assert.equal(applied.length, 0);
    assert.equal(receipt(), null);
    assert.ok(dateRows().every(r => r.disabled), "날짜 변경 차단");
    assert.equal(submitButton().disabled, true, "새 지원 차단");
    assert.equal(button("최신 일정 다시 조회"), undefined);
    assert.ok(!container.textContent.includes("SERVER-RAW-MESSAGE"));
    assert.equal(detailGets(), 1, "미확정에서 상세 재조회 없음");
    await act(async () => { window.dispatchEvent(new window.Event("focus")); });
    await settle();
    assert.equal(detailGets(), 1, "창 복귀도 미확정 요청을 유지하고 상세를 재조회하지 않음");
    assert.equal(postCalls(fx).length, 1, "창 복귀가 재접수하지 않음");
    await press(dateRows()[0]);
    assert.equal(postCalls(fx).length, 1, "자동 재전송 없음");
    await press(button("같은 요청으로 접수 확인"));
    const [first, second] = postCalls(fx);
    assert.equal(keyOf(second), keyOf(first));
    assert.equal(second.init.body, first.init.body);
    assert.match(receipt().textContent, /지원 접수 완료/);
    assert.equal(applied.length, 1);
  });

  test("조건 충돌 409 → '최신 조건 확인하고 다시 선택'(자동 재접수 없음), 선택 해제·최신 버전, 새 키로 재지원", async () => {
    fx.on("GET", DETAIL_URL(7), json(200, detail(7)))
      .on("GET", DETAIL_URL(7), json(200, detail(7, { schedules: [detailSchedule(71, "2026-12-07", { termsVersion: 2 }), detail(7).schedules[1]] })))
      .always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), json(409, { code: "SCHEDULE_TERMS_CHANGED", message: SERVER_SECRET_MESSAGE })).on("POST", APPLY_URL(7), receiptFor(7));
    await mountApply();
    await applyAt([0]);
    assert.match(resultArea().querySelector("[role=alert]").textContent, /근무 조건이 변경됐어요/);
    assert.ok(!container.textContent.includes("SERVER-RAW-MESSAGE"));
    assert.ok(dateRows().every(r => r.disabled));
    assert.equal(button("같은 요청으로 접수 확인"), undefined);
    await press(button("최신 조건 확인하고 다시 선택"));
    assert.equal(postCalls(fx).length, 1, "최신 조건 확인은 재접수하지 않음");
    assert.equal(detailGets(), 2);
    assert.ok(dateRows().every(r => r.getAttribute("aria-pressed") === "false"));
    assert.equal(resultArea(), null, "거절 안내 해제");
    await applyAt([0]);
    const [first, second] = postCalls(fx);
    assert.notEqual(keyOf(second), keyOf(first));
    assert.deepEqual(bodyOf(second).schedules, [{ workScheduleId: 71, termsVersion: 2 }]);
  });

  for (const [label, status, code, buttonText] of [
    ["이미 지원 409", 409, "ALREADY_APPLIED", "최신 조건 확인하고 다시 선택"],
    ["정원 충족 409", 409, "CAPACITY_FULL", "최신 조건 확인하고 다시 선택"],
    ["공고 없음 404", 404, "JOB_POSTING_NOT_FOUND", "최신 일정 확인하고 다시 선택"],
  ]) {
    test(`${label} → 확정된 거절 안내와 '${buttonText}'`, async () => {
      fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
      fx.on("POST", APPLY_URL(7), json(status, { code }));
      await mountApply();
      await applyAt([0]);
      assert.ok(button(buttonText));
      assert.equal(button("같은 요청으로 접수 확인"), undefined);
      assert.equal(receipt(), null);
    });
  }

  test("접수 성공 후 상세 재조회가 실패해도(500) 접수 성공 결과 유지", async () => {
    fx.on("GET", DETAIL_URL(7), json(200, detail(7))).on("GET", DETAIL_URL(7), json(500, {}));
    fx.on("POST", APPLY_URL(7), receiptFor(7));
    await mountApply();
    await applyAt([0]);
    assert.match(container.querySelector(".farm-auth-error").textContent, /불러오지 못했어요/);
    assert.match(receipt().textContent, /지원 접수 완료/);
    assert.match(receipt().textContent, /일정 번호 71|2026-12-07/);
  });

  test("지원 버튼 중복 클릭 → POST 1회, 진행 중 '지원 접수 확인 중…'", async () => {
    const reply = deferred();
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), reply.promise);
    await mountApply();
    await press(dateRows()[0]);
    await act(async () => { click(submitButton()); click(submitButton()); });
    await settle();
    await act(async () => { click(submitButton()); });
    await settle();
    assert.equal(postCalls(fx).length, 1);
    assert.match(submitButton().textContent, /지원 접수 확인 중/);
    assert.equal(submitButton().disabled, true);
    reply.resolve(receiptFor(7)({ init: postCalls(fx)[0].init }));
    await settle();
    assert.equal(postCalls(fx).length, 1);
    assert.match(receipt().textContent, /지원 접수 완료/);
  });

  test("지원 불가 날짜는 선택·전송 불가, 101개 중 최대 100개만 선택·전송", async () => {
    const day = i => new Date(Date.UTC(2027, 0, 1 + i)).toISOString().slice(0, 10);
    const schedules = Array.from({ length: 101 }, (_, i) => detailSchedule(1000 + i, day(i)));
    schedules.push(detailSchedule(2000, day(200), { canApply: false, unavailableReason: "CAPACITY_FULL", remainingSlots: 0, confirmedCount: 3 }));
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7, { schedules })));
    fx.on("POST", APPLY_URL(7), receiptFor(7));
    await mountApply();
    const rows = dateRows();
    await press(rows[101]);
    assert.equal(rows[101].getAttribute("aria-pressed"), "false");
    for (let i = 0; i < 101; i++) await act(async () => { click(dateRows()[i]); });
    await settle();
    assert.match(container.querySelector(".farm-detail-dates [role=status]").textContent, /^100개 날짜 선택/);
    assert.equal(dateRows()[100].getAttribute("aria-pressed"), "false", "101번째는 선택되지 않음");
    await press(submitButton());
    const body = bodyOf(postCalls(fx)[0]);
    assert.equal(body.schedules.length, 100);
    assert.ok(!body.schedules.some(s => s.workScheduleId === 2000 || s.workScheduleId === 1100));
  });

  test("응답 후 계정이 바뀌면 접수 성공을 표시하지 않고 로그인 확인 안내, 완료 콜백 없음", async () => {
    let checks = 0;
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), call => { member = { ...WORKER, id: 1002 }; return receiptFor(7)(call); });
    await mountApply({ onCheckSession: () => { checks++; } });
    await applyAt([0]);
    assert.equal(receipt(), null);
    assert.ok(!/지원 접수 완료|기존 접수 결과 확인/.test(container.textContent));
    assert.equal(applied.length, 0);
    await press(byText(container, ".farm-server-application button", "로그인 상태 다시 확인"));
    assert.equal(checks, 1);
  });

  for (const [label, url, reply] of [
    ["CSRF 500", CSRF_URL, () => json(500, {})],
    ["/me 통신 실패", "/api/farm/auth/me", () => new TypeError("Failed to fetch")],
  ]) {
    test("최초 POST 미확정 후 " + label + "에도 같은 키 확인·날짜 잠금 유지, 이후 200 복구", async () => {
      fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
      fx.on("POST", APPLY_URL(7), new TypeError("Failed to fetch"));
      await mountApply();
      await applyAt([0]);
      const first = postCalls(fx)[0];
      fx.on("GET", url, reply());
      await press(button("같은 요청으로 접수 확인"));
      assert.equal(postCalls(fx).length, 1);
      assert.ok(button("같은 요청으로 접수 확인"));
      assert.ok(dateRows().every(row => row.disabled));
      assert.equal(submitButton().disabled, true);
      assert.equal(button("최신 일정 다시 조회"), undefined);
      assert.equal(byText(resultArea(), "button", "최신 조건 확인하고 다시 선택"), undefined);
      fx.on("POST", APPLY_URL(7), receiptFor(7, 200));
      await press(button("같은 요청으로 접수 확인"));
      assert.match(receipt().textContent, /기존 접수 결과 확인/);
      assert.equal(keyOf(postCalls(fx)[1]), keyOf(first));
      assert.equal(postCalls(fx)[1].init.body, first.init.body);
      assert.deepEqual(applied.map(result => result.status), [200]);
    });
  }

  for (const label of ["다른 회원", "로그아웃"]) {
    test("성공·상세 조회 완료 후 " + label + " 감지 시 receipt 숨김·로그인 경로 유지·동일 회원 확인 뒤 복구", async () => {
      let checks = 0;
      let session = WORKER;
      fx.always("GET", "/api/farm/auth/me", () => session ? json(200, session) : json(401, {}));
      fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
      fx.on("POST", APPLY_URL(7), receiptFor(7));
      await mountApply({ onCheckSession: () => { checks++; } });
      await applyAt([0]);
      assert.ok(receipt());
      assert.equal(detailGets(), 2, "초기 성공 후 상세 조회도 완료");
      const first = postCalls(fx)[0];
      session = label === "다른 회원" ? { ...WORKER, id: 1002 } : null;
      await press(byText(receipt(), "button", "접수 결과 다시 확인"));
      assert.equal(receipt(), null);
      assert.ok(!resultArea().textContent.includes("지원 번호 9001"));
      assert.ok(!resultArea().textContent.includes("접수 시각"));
      assert.equal(postCalls(fx).length, 1);
      assert.equal(applied.length, 1, "기존 성공 외 완료 콜백 없음");
      assert.ok(dateRows().every(row => row.disabled));
      assert.equal(submitButton().disabled, true);
      await press(byText(resultArea(), "button", "로그인 상태 다시 확인"));
      assert.equal(checks, 1);
      assert.equal(receipt(), null, "확인 버튼 클릭만으로 결과를 다시 표시하지 않음");

      session = WORKER;
      fx.on("GET", CSRF_URL, json(500, {}));
      await press(button("같은 요청으로 접수 확인"));
      assert.equal(receipt(), null, "동일 회원으로 돌아와도 실패한 재확인만으로 노출하지 않음");
      assert.ok(byText(resultArea(), "button", "로그인 상태 다시 확인"));
      const reply = deferred();
      fx.on("POST", APPLY_URL(7), reply.promise);
      await press(button("같은 요청으로 접수 확인"));
      assert.equal(receipt(), null, "대기 중 error가 지워져도 이전 결과 미노출");
      const second = postCalls(fx)[1];
      assert.equal(keyOf(second), keyOf(first));
      assert.equal(second.init.body, first.init.body);
      reply.resolve(receiptFor(7, 200)(second));
      await settle();
      assert.match(receipt().textContent, /기존 접수 결과 확인.*지원 번호 9001/s);
      assert.deepEqual(applied.map(result => result.status), [201, 200]);
    });
  }

  test("POST 대기 중 unmount → 늦은 성공이 와도 완료 콜백 없음", async () => {
    const late = lateIgnoringAbort();
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), late.promise);
    await mountApply();
    await applyAt([0]);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(postCalls(fx)[0].signal.aborted, true);
    late.resolve(receiptFor(7)({ init: postCalls(fx)[0].init }));
    await flush(15);
    assert.equal(applied.length, 0);
  });

  test("요청 키를 브라우저 저장소에 남기지 않음", async () => {
    fx.always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    fx.on("POST", APPLY_URL(7), json(503, {}));
    await mountApply();
    await applyAt([0]);
    const key = keyOf(postCalls(fx)[0]);
    assert.ok(!storageDump().includes(key));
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

  test("FarmJobList serverMode: 맞춤 일자리 활성·검색 내용 없는 상세검색 비활성, '조회한 공고 N건', 필터가 있어도 받은 공고 전부 표시(정원 찬 공고 포함)", async () => {
    await render(h(FarmJobList, listProps({ serverMode: true, filters: { ...emptyFarmFilters, query: "없는검색어" },
      searchFilters: { ...emptyFarmSearchFilters, query: "없는검색어" } })));
    const modes = [...container.querySelectorAll(".farm-browse-modes button")];
    assert.equal(modes.length, 3);
    // 갱신(2026-12-04 맞춤 일자리 연결): 맞춤 일자리도 열렸다. 서버 검색 내용이 없으면 예전처럼 화면 안 검색은 쓸 수 없다.
    assert.deepEqual(modes.filter(b => b.disabled).map(b => b.textContent), []);
    assert.doesNotMatch(container.textContent, /서버에서 검색해요\. 맞춤 일자리는 저장한 지역·품목·작업군으로 검색해요/);
    assert.equal(container.querySelector("fieldset.farm-server-search-fields").disabled, true);
    assert.match(container.querySelector(".farm-list-toolbar").textContent, /조회한 공고 2건/);
    assert.deepEqual([...container.querySelectorAll(".farm-job-card strong")].map(s => s.textContent), ["[가상] 공고 1", "정원 찬 공고"]);
  });

  test("FarmJobList serverMode: 지역별은 전달된 지도와 받은 목록, 맞춤은 전달된 맞춤 내용만", async () => {
    // 갱신(2026-12-04 맞춤 일자리 연결): 맞춤 모드는 서버 맞춤 내용을 그린다.
    await render(h(FarmJobList, listProps({ serverMode: true, mode: "맞춤 일자리", serverMatchedContent: h("p", { id: "matched" }, "맞춤 내용") })));
    assert.ok(container.querySelector("#matched")); assert.equal(container.querySelector(".farm-search-note"), null); assert.equal(container.querySelectorAll(".farm-job-card").length, 0);
    assert.equal(container.querySelector('.farm-browse-modes [aria-pressed="true"]').textContent, "맞춤 일자리");
    for (const mode of ["지역별 일자리"]) {
      await render(h(FarmJobList, listProps({ serverMode: true, mode, serverRegionContent: h("p", { id: "server-region-map" }, "지역 지도") })));
      assert.ok(container.querySelector("#server-region-map"));
      assert.equal(container.querySelector("fieldset.farm-server-search-fields"), null, mode);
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
    assert.ok(!container.textContent.includes("현재 조회한 공고 기준으로 표시해요"), "불필요한 안내 문구 제거");
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고 2건/);
    assert.ok([...container.querySelectorAll(".farm-home-job-facts")].some(f => f.textContent.includes("상세에서 확인")));
    assert.equal(container.querySelectorAll(".farm-home-job-item").length, 2, "정원 찬 공고도 표시");
  });

  test("FarmHomeJobs 캘린더형(서버 모드)도 조회 기준 안내 유지", async () => {
    await render(h(FarmHomeJobs, homeProps({ serverMode: true })));
    const calendar = byText(container, ".farm-home-job-controls button", "캘린더형");
    assert.ok(calendar, "캘린더형 버튼");
    await press(calendar);
    assert.ok(!container.textContent.includes("현재 조회한 공고 기준으로 표시해요"), "불필요한 안내 문구 제거");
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

// ── 검증자 보완(2026-12-04): 기존 고용주·홈 지도(showCounts 기본값)의 건수 표시 유지와 서버 지도(showCounts=false)의 건수 숨김. 기존 테스트는 바꾸지 않았다. ──
describe("[보완] FarmRegionMap 건수 표시 기본값", () => {
  test("기본(고용주·홈 지도): 지역·전체 건수 표시 유지, showCounts=false: 건수 없음", async () => {
    const { default: FarmRegionMap } = await vite.ssrLoadModule("/src/domains/farm/components/FarmRegionMap.tsx");
    const jobs = [{ id: "a", place: "경기도 이천시 가상로 1" }, { id: "b", place: "경기도 이천시 가상로 2" }, { id: "c", place: "경기도 수원시 가상로 3" }];
    await render(h(FarmRegionMap, { jobs, selected: "이천시", onChoose: () => {} }));
    assert.equal(container.querySelector('path[aria-label="이천시 모집 공고 2건"]')?.getAttribute("aria-pressed"), "true");
    assert.ok(container.querySelector('path[aria-label="수원시 모집 공고 1건"]')?.classList.contains("has-jobs"));
    assert.match(container.querySelector(".farm-region-map-selection").textContent, /이천시 · 모집 공고 2건/);
    await render(h(FarmRegionMap, { jobs, selected: "이천시", onChoose: () => {}, showCounts: false }));
    assert.equal(container.querySelector(".farm-region-map-selection").textContent, "이천시");
    assert.ok(container.querySelector('path[aria-label="이천시 선택"]')); assert.equal(container.querySelectorAll("path.has-jobs").length, 0);
    assert.doesNotMatch(container.querySelector(".farm-region-map").textContent, /\d+\s*건/);
  });
});

test("Alt+Tab 중 공개 공고 상세 유지·지원 잠금, 복귀 조회 완료 뒤에만 지원 가능",async()=>{
 meAlways(fx).always("GET",DETAIL_URL(7),()=>json(200,detail(7)));
 await render(h(FarmPostingDetail,{memberId:WORKER.id,postingId:7,onCheckSession:()=>{}}));await press(dateRows()[0]);
 const submit=()=>container.querySelector(".farm-server-apply button");
 assert.equal(submit().disabled,false);
 await act(async()=>window.dispatchEvent(new window.Event("blur")));await settle();
 assert.ok(container.querySelector(".farm-job-detail"));assert.ok(dateRows().length>0);assert.equal(submit().disabled,true);
 const gate=deferred();fx.on("GET",DETAIL_URL(7),()=>gate.promise);
 await act(async()=>window.dispatchEvent(new window.Event("focus")));await settle();
 assertDisplayedDetailLocked();assert.deepEqual(nonGet(fx),[]);
 gate.resolve(json(200,detail(7)));await settle();assert.equal(submit().disabled,false);assert.deepEqual(nonGet(fx),[]);
});

test("지원 성공 결과는 창 이탈 중 숨기고 복귀 확인 뒤 복원, 자동 POST 없음",async()=>{
 meAlways(fx).always("GET",DETAIL_URL(7),()=>json(200,detail(7)))
  .always("GET",CSRF_URL,()=>json(200,CSRF)).on("POST",APPLY_URL(7),receiptFor(7));
 await render(h(FarmPostingDetail,{memberId:WORKER.id,postingId:7,onCheckSession:()=>{}}));
 await press(dateRows()[0]);await press(container.querySelector(".farm-server-apply button"));
 assert.ok(container.querySelector(".farm-application-receipt"));const n=postCalls(fx).length;
 await act(async()=>window.dispatchEvent(new window.Event("blur")));await settle();
 assert.equal(container.querySelector(".farm-application-receipt"),null);
 const gate=deferred();fx.on("GET",DETAIL_URL(7),()=>gate.promise);
 await act(async()=>window.dispatchEvent(new window.Event("focus")));await settle();
 assertDisplayedDetailLocked();assert.equal(container.querySelector(".farm-application-receipt"),null);
 assert.equal(postCalls(fx).length,n);
 gate.resolve(json(200,detail(7)));await settle();
 assert.ok(container.querySelector(".farm-application-receipt"));assert.equal(postCalls(fx).length,n);
});

test("[D-1] 미확정 지원은 찜 세션 복귀 확인 중에도 동일 키·본문을 보존하고 자동 재조회·재접수하지 않음", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .on("POST", APPLY_URL(7), json(500, {})).on("POST", APPLY_URL(7), receiptFor(7));
  const screen = ready => h(FarmFavoriteContext.Provider, { value: { ready } },
    h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  await render(screen(true)); await press(dateRows()[0]); await press(container.querySelector(".farm-server-apply button"));
  const first = postCalls(fx)[0];
  const gets = () => fx.calls.filter(c => c.url === DETAIL_URL(7)).length;
  assert.ok(button("같은 요청으로 접수 확인")); assert.equal(gets(), 1);
  await act(async () => window.dispatchEvent(new window.Event("blur"))); await render(screen(false));
  assert.equal(button("같은 요청으로 접수 확인"), undefined);
  await act(async () => {
    window.dispatchEvent(new window.Event("focus"));
    window.dispatchEvent(new window.Event("pageshow"));
    document.dispatchEvent(new window.Event("visibilitychange"));
  }); await settle();
  assert.equal(gets(), 1); assert.equal(postCalls(fx).length, 1);
  assert.equal(button("같은 요청으로 접수 확인"), undefined, "세션 확인 대기 중 개인정보·복구 조작 숨김");
  assertDisplayedDetailLocked();
  await render(screen(true));
  assert.ok(button("같은 요청으로 접수 확인")); assert.equal(gets(), 1);
  await press(button("같은 요청으로 접수 확인"));
  const second = postCalls(fx)[1];
  assert.equal(headerOf(second, "Idempotency-Key"), headerOf(first, "Idempotency-Key"));
  assert.equal(second.init.body, first.init.body);
  assert.match(container.querySelector(".farm-application-receipt").textContent, /지원 접수 완료/);
});

test("[D-1] focus·visible 연속 복귀와 상세 조회 대기 중 추가 복귀는 GET 한 번만 시작", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  await press(dateRows()[0]);
  const gate = deferred(); fx.on("GET", DETAIL_URL(7), () => gate.promise);
  const gets = () => fx.calls.filter(c => c.url === DETAIL_URL(7)).length;
  await act(async () => {
    window.dispatchEvent(new window.Event("focus"));
    document.dispatchEvent(new window.Event("visibilitychange"));
    window.dispatchEvent(new window.Event("pageshow"));
  }); await settle();
  assert.equal(gets(), 2, "초기 조회 1회 + 복귀 조회 1회");
  await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle();
  assert.equal(gets(), 2); assertDisplayedDetailLocked();
  gate.resolve(json(200, detail(7))); await settle();
  assert.equal(container.querySelector(".farm-server-apply button").disabled, false);
  assert.deepEqual(postCalls(fx), []);
});

for (const status of [401, 403])
  test("[O-1 개인정보] 복귀 조회 " + status + "는 보관 공고와 이전 지원 결과를 다시 표시하지 않음", async () => {
    meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)))
      .always("GET", CSRF_URL, () => json(200, CSRF)).on("POST", APPLY_URL(7), receiptFor(7));
    await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
    await press(dateRows()[0]); await press(container.querySelector(".farm-server-apply button"));
    assert.ok(container.querySelector(".farm-application-receipt"));
    await act(async () => window.dispatchEvent(new window.Event("blur"))); await settle();
    const gate = deferred(); fx.on("GET", DETAIL_URL(7), () => gate.promise);
    await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle();
    assertDisplayedDetailLocked();
    assert.equal(container.querySelector(".farm-application-receipt"), null);
    gate.resolve(empty(status)); await settle();
    assert.equal(dateRows().length, 0);
    assert.ok(!container.textContent.includes(detail(7).title));
    assert.equal(container.querySelector(".farm-application-receipt"), null);
    assert.ok(button("로그인 상태 다시 확인"));
    assert.equal(postCalls(fx).length, 1);
  });

for (const switchKind of ["member", "posting"])
  test("[O-1 소유권] 보관 상세는 " + switchKind + " 변경의 초기 조회나 늦은 응답에 재사용하지 않음", async () => {
    let member = WORKER;
    fx.always("GET", "/api/farm/auth/me", () => json(200, member))
      .always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    const screen = (memberId, postingId) => h(FarmPostingDetail, { memberId, postingId, onCheckSession: () => {} });
    await render(screen(WORKER.id, 7)); assert.equal(dateRows().length, 2);
    const old = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(7), old.promise);
    await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle();
    assertDisplayedDetailLocked();
    const next = deferred();
    const nextMemberId = switchKind === "member" ? WORKER.id + 1 : WORKER.id;
    const nextPostingId = switchKind === "posting" ? 8 : 7;
    member = { ...WORKER, id: nextMemberId };
    fx.on("GET", DETAIL_URL(nextPostingId), () => next.promise);
    await render(screen(nextMemberId, nextPostingId));
    assert.equal(dateRows().length, 0); assert.ok(!container.textContent.includes(detail(7).title));
    old.resolve(json(200, detail(7))); await settle();
    assert.equal(dateRows().length, 0); assert.ok(!container.textContent.includes(detail(7).title));
    next.resolve(json(200, detail(nextPostingId, { title: "새 소유 범위 공고" }))); await settle();
    assert.ok(container.textContent.includes("새 소유 범위 공고"));
    assert.equal(dateRows().length, 2); assert.deepEqual(postCalls(fx), []);
  });


for (const first of ["상세", "세션"])
  test("[PR151 P2-1] " + first + " 확인이 먼저 끝나도 두 확인 전에는 개인별 지원 사유·선택 숨김", async () => {
    const data = detail(7, { schedules: [
      detailSchedule(71, "2026-12-07", { canApply: false, unavailableReason: "ALREADY_APPLIED" }),
      detailSchedule(72, "2026-12-09", { canApply: false, unavailableReason: "ALREADY_CONFIRMED" }),
      detailSchedule(73, "2026-12-10"),
    ] });
    meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, data));
    const screen = ready => h(FarmFavoriteContext.Provider, { value: { ready } },
      h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
    await render(screen(true)); await press(dateRows()[2]);
    assert.match(container.textContent, /이미 지원한 날짜/); assert.match(container.textContent, /이미 확정된 날짜/);
    assert.equal(dateRows()[2].getAttribute("aria-pressed"), "true");
    const hidden = () => {
      assert.ok(container.textContent.includes(data.title)); assert.equal(dateRows().length, 3);
      assert.match(dateRows()[0].textContent, /2026-12-07.*09:00.*17:00/);
      assert.ok(dateRows().every(row => row.disabled && row.getAttribute("aria-pressed") === "false"));
      assert.doesNotMatch(container.textContent, /이미 지원한 날짜|이미 확정된 날짜|1개 날짜에 지원하기/);
      assert.equal(container.querySelector(".farm-query-caption[role=status]").hidden, true);
      assert.equal(container.querySelector(".farm-server-apply button").disabled, true);
    };
    await act(async () => window.dispatchEvent(new window.Event("blur"))); await render(screen(false)); hidden();
    const gate = deferred(); fx.on("GET", DETAIL_URL(7), gate.promise);
    await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle(); hidden();
    if (first === "상세") { gate.resolve(json(200, data)); await settle(); hidden(); await render(screen(true)); }
    else { await render(screen(true)); hidden(); gate.resolve(json(200, data)); await settle(); }
    assert.match(container.textContent, /이미 지원한 날짜/); assert.match(container.textContent, /이미 확정된 날짜/);
    assert.equal(dateRows()[2].getAttribute("aria-pressed"), "true");
    assert.deepEqual(postCalls(fx), []);
  });

for (const failure of ["500", "통신 오류"])
  test("[PR151 P2-2] 찜·상세 " + failure + " 뒤 공고 다시 조회가 세션과 GET을 시작하고 지원은 확인 완료까지 잠금", async () => {
    let failing = false, favorites;
    fx.always("GET", "/api/farm/auth/me", () => failing
      ? failure === "500" ? json(500, {}) : new TypeError("mock network failure")
      : json(200, WORKER))
      .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
      .always("GET", DETAIL_URL(7), () => json(200, detail(7)));
    function Screen() {
      favorites = useFarmFavorites(WORKER.id, [], false, "detail");
      return h(FarmFavoriteContext.Provider, { value: favorites },
        h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => assert.fail("전체 인증 교체 없이 화면 내 재확인") }));
    }
    await render(h(Screen)); await press(dateRows()[0]);
    await act(async () => window.dispatchEvent(new window.Event("blur"))); await settle(); failing = true;
    await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle();
    assert.equal(favorites.ready, false); assert.ok(favorites.sessionError);
    assert.ok(button("공고 다시 조회")); assert.equal(button("공고 다시 조회").disabled, false);
    const before = jobCalls(fx).length, authBefore = fx.auth().length;
    const session = deferred(), posting = deferred(); failing = false;
    fx.on("GET", "/api/farm/auth/me", session.promise).on("GET", DETAIL_URL(7), posting.promise);
    await press(button("공고 다시 조회"));
    assert.equal(favorites.sessionChecking, true); assert.ok(fx.auth().length > authBefore);
    assert.equal(jobCalls(fx).length, before + 1, "복구 버튼이 실제 상세 GET 시작");
    assert.deepEqual(postCalls(fx), []);
    posting.resolve(json(200, detail(7))); await settle();
    assert.equal(favorites.ready, false); assertDisplayedDetailLocked();
    await press(container.querySelector(".farm-server-apply button")); assert.deepEqual(postCalls(fx), []);
    session.resolve(json(200, WORKER)); await settle();
    assert.equal(favorites.ready, true); assert.equal(dateRows()[0].disabled, false);
    assert.deepEqual(postCalls(fx), []);
    assert.deepEqual(fx.unexpected.filter(request => request.includes("/api/farm/")), []);
  });
