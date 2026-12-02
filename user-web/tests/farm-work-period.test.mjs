import assert from "node:assert/strict";
import { after, test } from "node:test";
import { createServer } from "vite";

const vite = await createServer({ server: { middlewareMode: true, ws: false } });
after(() => vite.close());
const { workDateRange, workDateRangeError, filterWorkDates } = await vite.ssrLoadModule("/src/domains/farm/model/farmWorkPeriod.ts");
const custom = { from: "2026-11-01", to: "2026-12-15" };

test("1일은 오늘 하루이고 7일·30일은 오늘을 포함한다", () => {
  assert.deepEqual(workDateRange("1일", custom, "2026-11-24", "upcoming"), { from: "2026-11-24", to: "2026-11-24" });
  assert.deepEqual(workDateRange("7일", custom, "2026-11-24", "upcoming"), { from: "2026-11-24", to: "2026-11-30" });
  assert.deepEqual(workDateRange("30일", custom, "2026-11-24", "upcoming"), { from: "2026-11-24", to: "2026-12-23" });
});

test("지난 근무 기준도 오늘을 포함한 정확한 기간을 계산한다", () => {
  assert.deepEqual(workDateRange("7일", custom, "2026-11-24", "past"), { from: "2026-11-18", to: "2026-11-24" });
  assert.deepEqual(workDateRange("30일", custom, "2026-11-24", "past"), { from: "2026-10-26", to: "2026-11-24" });
});

test("월말·연말·윤년 경계를 정확히 처리한다", () => {
  assert.deepEqual(workDateRange("7일", custom, "2026-12-30", "upcoming"), { from: "2026-12-30", to: "2027-01-05" });
  assert.deepEqual(workDateRange("7일", custom, "2028-02-28", "upcoming"), { from: "2028-02-28", to: "2028-03-05" });
});

test("직접 설정은 지정한 과거·미래 날짜를 유지한다", () => {
  assert.deepEqual(workDateRange("직접 설정", custom, "2026-11-24", "upcoming"), custom);
});

test("기간의 양 끝 날짜를 포함하고 상태 필터를 함께 적용한다", () => {
  const works = [
    { id: 1, date: "2026-11-23", status: "지원 중" },
    { id: 2, date: "2026-11-24", status: "지원 중" },
    { id: 3, date: "2026-11-27", status: "근무 취소" },
    { id: 4, date: "2026-11-30", status: "지원 중" },
    { id: 5, date: "2026-12-01", status: "지원 중" },
  ];
  const range = workDateRange("7일", custom, "2026-11-24", "upcoming");
  assert.deepEqual(filterWorkDates(works, range, "전체").map(({ id }) => id), [2, 3, 4]);
  assert.deepEqual(filterWorkDates(works, range, "지원 중").map(({ id }) => id), [2, 4]);
  assert.deepEqual(filterWorkDates(works, range, "근무 취소").map(({ id }) => id), [3]);
  assert.equal(works.length, 5);
});

test("날짜 누락·역전·존재하지 않는 날짜는 전체 조회로 바뀌지 않는다", () => {
  for (const range of [{ from: "", to: "2026-11-24" }, { from: "2026-11-30", to: "2026-11-24" }, { from: "2026-02-30", to: "2026-03-10" }]) {
    assert.ok(workDateRangeError(range));
    assert.deepEqual(filterWorkDates([{ date: "2026-11-24", status: "지원 중" }], range, "전체"), []);
  }
  assert.equal(workDateRangeError({ from: "2026-11-24", to: "2026-11-24" }), "");
});

// 2026-12-01 APP-04 갱신(검증자 추가): 조회 기간에 "전체 기간"이 추가됐다. 기존 1일·7일·30일·직접 설정 단언은 그대로 둔다.
const { workPeriods } = await vite.ssrLoadModule("/src/domains/farm/model/farmWorkPeriod.ts");

test("기간 선택지는 전체 기간·1일·7일·30일·직접 설정 순서", () => {
  assert.deepEqual([...workPeriods], ["전체 기간", "1일", "7일", "30일", "직접 설정"]);
});

test("전체 기간은 방향·직접 설정 값과 무관하게 날짜 조건 없음(빈 범위)", () => {
  for (const direction of ["past", "upcoming"]) {
    assert.deepEqual(workDateRange("전체 기간", custom, "2026-11-24", direction), { from: "", to: "" });
  }
});

test("전체 기간(빈 범위)은 날짜와 무관하게 상태만 적용, 한쪽만 빈 범위는 여전히 빈 결과", () => {
  const works = [
    { id: 1, date: "2020-01-01", status: "지원 중" },
    { id: 2, date: "2026-11-24", status: "근무 취소" },
    { id: 3, date: "2030-12-31", status: "지원 중" },
  ];
  const all = workDateRange("전체 기간", custom, "2026-11-24", "past");
  assert.deepEqual(filterWorkDates(works, all, "전체").map(({ id }) => id), [1, 2, 3]);
  assert.deepEqual(filterWorkDates(works, all, "지원 중").map(({ id }) => id), [1, 3]);
  assert.deepEqual(filterWorkDates(works, { from: "", to: "2026-11-24" }, "전체"), []);
  assert.deepEqual(filterWorkDates(works, { from: "2026-11-24", to: "" }, "전체"), []);
});
