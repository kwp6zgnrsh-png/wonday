// farmEarlyEndTime.ts(CHANGE-03 실제 종료 시각 변환·비교) 단위 테스트(검증자 작성, 2026-12-02).
// Node의 ICU 시간대 데이터로 확인한다. 실제 브라우저의 Intl 구현·input[type=date|time] 동작은 검증하지 않는다.
// 서버 대조: EarlyEndTimeDeserializer(오프셋 필수, 초 생략 가능, 소수초 1~6자리, ISO_OFFSET_DATE_TIME STRICT), EarlyEndInput(마이크로초 정밀도).
import assert from "node:assert/strict";
import { after, afterEach, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { earlyEndMicros, earlyEndDateInZone, localEarlyEndAt, formatEarlyEndAt } = await vite.ssrLoadModule("/src/domains/farm/model/farmEarlyEndTime.ts");

const originalTZ = process.env.TZ, realNow = Date.now;
afterEach(() => { if (originalTZ === undefined) delete process.env.TZ; else process.env.TZ = originalTZ; Date.now = realNow; });
const throwsMessage = (fn, pattern) => { let caught; try { fn(); } catch (e) { caught = e; } assert.ok(caught instanceof Error, "오류여야 함"); if (pattern) assert.match(caught.message, pattern); return caught; };
const PC_ZONES = ["Asia/Seoul", "UTC", "America/Los_Angeles", "Pacific/Kiritimati", "Pacific/Pago_Pago", "Europe/London"];
// 2026-12-20 기준 Date#getTimezoneOffset(분, UTC-현지)
const PC_OFFSETS = { "Asia/Seoul": -540, UTC: 0, "America/Los_Angeles": 480, "Pacific/Kiritimati": -840, "Pacific/Pago_Pago": 660, "Europe/London": 0 };

describe("PC 기본 시간대·단말 시계와 무관", () => {
  test("PC 시간대를 바꿔도 약정 시간대 변환·날짜·표시 결과가 같음", () => {
    const expected = [];
    for (const tz of PC_ZONES) {
      process.env.TZ = tz;
      assert.equal(new Date("2026-12-20T05:00:00Z").getTimezoneOffset(), PC_OFFSETS[tz], "PC 시간대가 실제로 " + tz + "로 바뀌어야 함");
      expected.push(JSON.stringify([
        localEarlyEndAt("2026-12-20", "14:00", "Asia/Seoul"), localEarlyEndAt("2026-12-20", "14:00", "GMT+9"), localEarlyEndAt("2026-12-20", "05:00", "UTC"),
        earlyEndDateInZone("2026-12-20T07:00:00+09:00", "Asia/Seoul"), earlyEndDateInZone("2026-12-20T07:00:00+09:00", "UTC"),
        formatEarlyEndAt("2026-12-20T05:00:00Z", "Asia/Seoul"), String(earlyEndMicros("2026-12-20T14:00:00+09:00")),
      ]));
    }
    assert.equal(new Set(expected).size, 1, "PC 시간대별 결과가 모두 같아야 함: " + expected.join(" | "));
    assert.deepEqual(JSON.parse(expected[0]).slice(0, 6), ["2026-12-20T14:00:00+09:00", "2026-12-20T14:00:00+09:00", "2026-12-20T05:00:00+00:00",
      "2026-12-20", "2026-12-19", "2026-12-20 14:00:00 (Asia/Seoul)"]);
  });
  test("Date.now를 과거·미래로 바꿔도 변환 결과 동일(시작·기한·미래 여부를 단말 시계로 판단하지 않음)", () => {
    const results = [];
    for (const at of ["1970-01-01T00:00:00Z", "2026-12-20T06:59:59Z", "2099-01-01T00:00:00Z"]) {
      Date.now = () => Date.parse(at);
      results.push(localEarlyEndAt("2026-12-20", "23:59:59", "Asia/Seoul") + "|" + earlyEndDateInZone("2026-12-20T07:00:00+09:00", "Asia/Seoul"));
    }
    assert.deepEqual(new Set(results), new Set(["2026-12-20T23:59:59+09:00|2026-12-20"]));
  });
});

describe("고정 오프셋·IANA 시간대 변환(localEarlyEndAt)", () => {
  const cases = [
    ["Asia/Seoul", "2026-12-20", "14:00", "2026-12-20T14:00:00+09:00"],
    ["GMT+9", "2026-12-20", "14:00", "2026-12-20T14:00:00+09:00"],
    ["GMT+09:00", "2026-12-20", "14:00", "2026-12-20T14:00:00+09:00"],
    ["UTC+0930", "2026-12-20", "14:00", "2026-12-20T14:00:00+09:30"],
    ["+05:30", "2026-12-20", "14:00", "2026-12-20T14:00:00+05:30"],
    ["UTC-03:30", "2026-12-20", "14:00", "2026-12-20T14:00:00-03:30"],
    ["UTC", "2026-12-20", "14:00", "2026-12-20T14:00:00+00:00"],
    ["Z", "2026-12-20", "14:00", "2026-12-20T14:00:00+00:00"],
    ["GMT", "2026-12-20", "14:00", "2026-12-20T14:00:00+00:00"],
    ["Etc/GMT-9", "2026-12-20", "14:00", "2026-12-20T14:00:00+09:00"],
    ["Etc/GMT+9", "2026-12-20", "14:00", "2026-12-20T14:00:00-09:00"],
    ["Asia/Kathmandu", "2026-12-20", "14:00", "2026-12-20T14:00:00+05:45"],
    ["America/St_Johns", "2026-12-20", "14:00", "2026-12-20T14:00:00-03:30"],
    ["Pacific/Kiritimati", "2026-12-20", "14:00", "2026-12-20T14:00:00+14:00"],
    ["Pacific/Chatham", "2026-12-20", "14:00", "2026-12-20T14:00:00+13:45"],
    ["America/New_York", "2026-07-01", "14:00", "2026-07-01T14:00:00-04:00"],
    ["America/New_York", "2026-12-20", "14:00", "2026-12-20T14:00:00-05:00"],
    ["+18:00", "2026-12-20", "00:00", "2026-12-20T00:00:00+18:00"],
    ["-18:00", "2026-12-20", "00:00", "2026-12-20T00:00:00-18:00"],
  ];
  for (const [zone, date, time, expected] of cases) {
    test(zone + " " + date + " " + time + " → " + expected, () => { assert.equal(localEarlyEndAt(date, time, zone), expected); });
  }
  test("시·분 입력은 초 00, 초 입력은 그대로(소수초를 만들지 않음)", () => {
    assert.equal(localEarlyEndAt("2026-12-20", "14:05", "Asia/Seoul"), "2026-12-20T14:05:00+09:00");
    assert.equal(localEarlyEndAt("2026-12-20", "14:05:07", "Asia/Seoul"), "2026-12-20T14:05:07+09:00");
    assert.equal(localEarlyEndAt("2026-12-20", "00:00:00", "Asia/Seoul"), "2026-12-20T00:00:00+09:00");
    assert.equal(localEarlyEndAt("2026-12-20", "23:59:59", "Asia/Seoul"), "2026-12-20T23:59:59+09:00");
  });
  test("자정 통과 약정: 다음 날짜 입력을 그 날짜로 변환(약정 시작 날짜로 되돌리지 않음)", () => {
    assert.equal(localEarlyEndAt("2026-12-03", "02:00", "GMT+9"), "2026-12-03T02:00:00+09:00");
    assert.equal(earlyEndMicros(localEarlyEndAt("2026-12-03", "02:00", "GMT+9")), earlyEndMicros("2026-12-02T17:00:00Z"));
    assert.equal(localEarlyEndAt("2026-12-04", "06:59:59", "Asia/Seoul"), "2026-12-04T06:59:59+09:00", "24시간 초과 약정의 이틀 뒤 날짜");
    assert.equal(localEarlyEndAt("2027-01-01", "00:30", "Asia/Seoul"), "2027-01-01T00:30:00+09:00", "연도 경계");
    assert.equal(localEarlyEndAt("2028-02-29", "10:00", "Asia/Seoul"), "2028-02-29T10:00:00+09:00", "윤년");
  });
});

describe("거절: 달력·시각·오프셋·시간대", () => {
  const badInputs = [
    ["2026-02-29", "10:00", "Asia/Seoul"], ["2026-02-30", "10:00", "Asia/Seoul"], ["2026-13-01", "10:00", "Asia/Seoul"], ["2026-00-10", "10:00", "Asia/Seoul"],
    ["2026-04-31", "10:00", "Asia/Seoul"], ["2026-12-20", "24:00", "Asia/Seoul"], ["2026-12-20", "12:60", "Asia/Seoul"], ["2026-12-20", "12:00:60", "Asia/Seoul"],
    ["2026-12-20", "1:00", "Asia/Seoul"], ["2026-12-20", "", "Asia/Seoul"], ["", "10:00", "Asia/Seoul"], ["2026-12-20", "10:00:00.5", "Asia/Seoul"],
    ["2026/12/20", "10:00", "Asia/Seoul"], ["2026-12-20", "10:00 ", "Asia/Seoul"], ["2026-12-20", "10:00+09:00", "Asia/Seoul"],
  ];
  for (const [date, time, zone] of badInputs) {
    test("잘못된 날짜·시각 " + JSON.stringify([date, time]) + " → 오류", () => { throwsMessage(() => localEarlyEndAt(date, time, zone)); });
  }
  for (const zone of ["GMT+19", "UTC-18:30", "+18:01", "GMT+09:60"]) {
    test("범위 밖 고정 오프셋 " + zone + " → 오류(자르거나 +09:00으로 보완하지 않음)", () => { throwsMessage(() => localEarlyEndAt("2026-12-20", "10:00", zone), /오프셋|시간대/); });
  }
  for (const zone of ["Mars/Olympus", "Asia/Seul", "KST+9", ""]) {
    test("알 수 없는 시간대 " + JSON.stringify(zone) + " → 오류, +09:00 보완 없음", () => {
      throwsMessage(() => localEarlyEndAt("2026-12-20", "10:00", zone), /시간대/);
      if (zone) throwsMessage(() => earlyEndDateInZone("2026-12-20T07:00:00+09:00", zone), /시간대/);
      assert.match(formatEarlyEndAt("2026-12-20T05:00:00Z", zone || null), /시간대 확인 필요/);
    });
  }
});

describe("일광 절약 시간: 없거나 두 번 존재하는 현지 시각", () => {
  const gaps = [["America/New_York", "2026-03-08", "02:30"], ["America/New_York", "2026-03-08", "02:00"], ["Europe/London", "2026-03-29", "01:30"], ["Australia/Lord_Howe", "2026-10-04", "02:15"]];
  for (const [zone, date, time] of gaps) {
    test("없는 시각 " + zone + " " + date + " " + time + " → 오류(앞뒤 시각으로 옮기지 않음)", () => { throwsMessage(() => localEarlyEndAt(date, time, zone), /없거나 두 번/); });
  }
  const overlaps = [["America/New_York", "2026-11-01", "01:30"], ["Europe/London", "2026-10-25", "01:30"], ["Australia/Lord_Howe", "2026-04-05", "01:45"]];
  for (const [zone, date, time] of overlaps) {
    test("두 번 존재하는 시각 " + zone + " " + date + " " + time + " → 오류(어느 한쪽을 고르지 않음)", () => { throwsMessage(() => localEarlyEndAt(date, time, zone), /없거나 두 번/); });
  }
  test("전환 직전·직후의 유일한 시각은 올바른 오프셋으로 변환", () => {
    assert.equal(localEarlyEndAt("2026-03-08", "01:59:59", "America/New_York"), "2026-03-08T01:59:59-05:00");
    assert.equal(localEarlyEndAt("2026-03-08", "03:00", "America/New_York"), "2026-03-08T03:00:00-04:00");
    assert.equal(localEarlyEndAt("2026-11-01", "00:59:59", "America/New_York"), "2026-11-01T00:59:59-04:00");
    assert.equal(localEarlyEndAt("2026-11-01", "02:00", "America/New_York"), "2026-11-01T02:00:00-05:00");
    assert.equal(localEarlyEndAt("2026-10-04", "02:30", "Australia/Lord_Howe"), "2026-10-04T02:30:00+11:00");
  });
  test("분 단위로 표현할 수 없는 역사적 오프셋(LMT)은 오류", () => {
    throwsMessage(() => localEarlyEndAt("1900-01-01", "12:00", "Asia/Seoul"));
  });
});

describe("API 시각 파싱·비교(earlyEndMicros)", () => {
  test("같은 Instant의 Z·+09:00·-05:00 표기는 같은 값", () => {
    const z = earlyEndMicros("2026-12-20T05:00:00Z");
    assert.equal(typeof z, "bigint");
    assert.equal(earlyEndMicros("2026-12-20T14:00:00+09:00"), z);
    assert.equal(earlyEndMicros("2026-12-20T00:00:00-05:00"), z);
    assert.equal(earlyEndMicros("2026-12-20T05:00Z"), z, "초 생략(서버 형식 허용)");
    assert.equal(earlyEndMicros("2026-12-20T05:00:00.000000Z"), z);
    assert.equal(earlyEndMicros("2026-12-20T05:00:00-00:00"), z);
  });
  test("마이크로초 차이를 밀리초로 잘라 같다고 판단하지 않음, 소수초 1~6자리", () => {
    assert.notEqual(earlyEndMicros("2026-12-20T05:00:00.000001Z"), earlyEndMicros("2026-12-20T05:00:00Z"));
    assert.notEqual(earlyEndMicros("2026-12-20T05:00:00.123456Z"), earlyEndMicros("2026-12-20T05:00:00.123Z"));
    assert.equal(earlyEndMicros("2026-12-20T05:00:00.123456Z") - earlyEndMicros("2026-12-20T05:00:00.123Z"), 456n);
    assert.equal(earlyEndMicros("2026-12-20T05:00:00.5Z") - earlyEndMicros("2026-12-20T05:00:00Z"), 500000n);
    assert.equal(earlyEndMicros("2026-12-20T14:00:00.000001+09:00"), earlyEndMicros("2026-12-20T05:00:00.000001Z"));
    assert.equal(earlyEndMicros("1969-12-31T23:59:59.999999Z"), -1n, "1970 이전도 내림 없이 정확");
  });
  const bad = ["2026-12-20T05:00:00", "2026-12-20T05:00:00.1234567Z", "2026-12-20T05:00:00.Z", "2026-12-20 05:00:00Z", "2026-12-20t05:00:00z",
    "2026-12-20T05:00:00+0900", "2026-12-20T05:00:00+09", "2026-12-20T05:00:00+18:01", "2026-12-20T05:00:00+19:00", "2026-12-20T24:00:00Z",
    "2026-02-29T05:00:00Z", "2026-12-20T05:60:00Z", "2026-12-20T05:00:60Z", "2026-12-20T05:00:00+09:60", "2026-12-20T5:00:00Z", "", null, 1766206800000];
  for (const value of bad) test("서버가 거절할 형식 " + JSON.stringify(value) + " → null", () => { assert.equal(earlyEndMicros(value), null); });
  test("±18:00 경계 오프셋은 허용", () => {
    assert.equal(earlyEndMicros("2026-12-20T23:00:00+18:00"), earlyEndMicros("2026-12-20T05:00:00Z"));
    assert.equal(earlyEndMicros("2026-12-19T11:00:00-18:00"), earlyEndMicros("2026-12-20T05:00:00Z"));
  });
});

describe("약정 시작 날짜(earlyEndDateInZone)·표시(formatEarlyEndAt)", () => {
  test("날짜 초기값은 약정 시간대 기준 약정 시작 날짜", () => {
    assert.equal(earlyEndDateInZone("2026-12-20T07:00:00+09:00", "Asia/Seoul"), "2026-12-20");
    assert.equal(earlyEndDateInZone("2026-12-19T22:00:00Z", "Asia/Seoul"), "2026-12-20", "UTC 표기여도 약정 시간대 날짜");
    assert.equal(earlyEndDateInZone("2026-12-02T22:00:00+09:00", "GMT+9"), "2026-12-02");
    assert.equal(earlyEndDateInZone("2026-12-20T07:00:00+09:00", "America/Los_Angeles"), "2026-12-19");
    throwsMessage(() => earlyEndDateInZone("2026-12-20T07:00:00", "Asia/Seoul"));
    throwsMessage(() => earlyEndDateInZone("2026-12-20T07:00:00+09:00", ""));
  });
  test("표시는 약정 시간대 기준이며 시간대 이름을 함께 보임", () => {
    assert.equal(formatEarlyEndAt("2026-12-20T05:00:00Z", "Asia/Seoul"), "2026-12-20 14:00:00 (Asia/Seoul)");
    assert.equal(formatEarlyEndAt("2026-12-20T05:00:00Z", "GMT+9"), "2026-12-20 14:00:00 (GMT+9)");
    assert.equal(formatEarlyEndAt("2026-12-20T05:00:00Z", "UTC"), "2026-12-20 05:00:00 (UTC)");
    assert.equal(formatEarlyEndAt(null, "Asia/Seoul"), "기록 확인 필요");
    assert.equal(formatEarlyEndAt("2026-12-20T05:00:00Z", null), "2026-12-20T05:00:00Z (시간대 확인 필요)");
    assert.equal(formatEarlyEndAt("잘못된 값", "Asia/Seoul"), "잘못된 값 (시간대 확인 필요)");
  });
});
