// farmScheduleUpdateModel.ts(날짜·시간 해석, 검증, 비교, 시작 전 판정) 단위 테스트(검증자 작성, 2026-12-03). 네트워크·DOM 없음.
import assert from "node:assert/strict";
import { after, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
import { AS_OF, DATE, DATE2, body, row, snapshot, values } from "./farm-schedule-update-support.mjs";
const vite = await viteServer();
after(() => vite.close());
const m = await vite.ssrLoadModule("/src/domains/farm/model/farmScheduleUpdateModel.ts");
const prep = (extra = {}, zone = "Asia/Seoul") => m.prepareScheduleUpdate({ expectedTermsVersion: 3, ...values(), ...extra }, zone);
const utc = text => BigInt(Date.parse(text)) * 1000n;

describe("서버 조회 기준 시각(asOf)", () => {
  for (const [text, tail] of [["2026-12-10T00:00:00Z", 0n], ["2026-12-10T00:00:00.1Z", 100000000n], ["2026-12-10T00:00:00.123456Z", 123456000n],
    ["2026-12-10T00:00:00.1234567Z", 123456700n], ["2026-12-10T00:00:00.12345678Z", 123456780n], ["2026-12-10T00:00:00.123456789Z", 123456789n]])
    test(text + " → 나노초까지 보존", () => assert.equal(m.scheduleServerNanos(text), utc("2026-12-10T00:00:00Z") * 1000n + tail));
  test("오프셋이 달라도 같은 순간이면 같은 값", () => assert.equal(m.scheduleServerNanos("2026-12-10T09:00:00.123456789+09:00"), m.scheduleServerNanos(AS_OF)));
  for (const bad of ["", "2026-12-10T00:00:00", "2026-12-10T00:00:00.1234567890Z", "2026-02-30T00:00:00Z", "2026-12-10T00:00:00+19:00", "now"])
    test("해석 불가 " + JSON.stringify(bad) + " → null", () => assert.equal(m.scheduleServerNanos(bad), null));
});

describe("현지 일시 형식", () => {
  for (const ok of ["2026-12-20T08:00", "2026-12-20T08:00:59", "2026-12-20T08:00:00.1", "2026-12-20T08:00:00.123456", "2028-02-29T00:00", "1000-01-01T00:00", "9999-12-31T23:59:59.999999"])
    test("허용 " + ok, () => assert.equal(typeof m.localMicros(ok), "bigint"));
  for (const bad of [null, undefined, 1, "", "2026-12-20", "2026-12-20 08:00", "2026-12-20T24:00", "2026-12-20T08:60", "2026-12-20T08:00:60", "2026-12-20T08:00:00.1234567",
    "2026-02-29T08:00", "2026-13-01T08:00", "0999-12-31T08:00", "2026-12-20T08:00Z", "2026-12-20T08:00:00+09:00", "2026-12-20T"])
    test("거절 " + JSON.stringify(bad), () => assert.equal(m.localMicros(bad), null));
  test("분·초·소수초 표기가 달라도 같은 값", () => assert.equal(m.localMicros("2026-12-20T08:00"), m.localMicros("2026-12-20T08:00:00.000000")));
  test("마이크로초 1 차이를 구분", () => assert.equal(m.localMicros("2026-12-20T08:00:00.000002") - m.localMicros("2026-12-20T08:00:00.000001"), 1n));
});

describe("작업지 시간대 해석", () => {
  test("서울 08:00은 전날 23:00Z, 소수초 유지", () => assert.equal(m.scheduleInstant("2026-12-20T08:00:00.000001", "Asia/Seoul"), utc("2026-12-19T23:00:00Z") + 1n));
  test("GMT+9·+09:00도 같은 순간", () => { for (const z of ["GMT+9", "+09:00", "UTC+09:00"]) assert.equal(m.scheduleInstant("2026-12-20T08:00", z), utc("2026-12-19T23:00:00Z")); });
  test("뉴욕 DST 앞뒤 오프셋 구분", () => {
    assert.equal(m.scheduleInstant("2026-11-01T00:30", "America/New_York"), utc("2026-11-01T04:30:00Z"));
    assert.equal(m.scheduleInstant("2026-11-01T02:30", "America/New_York"), utc("2026-11-01T07:30:00Z"));
  });
  for (const [label, at] of [["두 번 존재", "2026-11-01T01:30"], ["존재하지 않음", "2027-03-14T02:30"]])
    test("뉴욕 " + label + " → 오류", () => assert.throws(() => m.scheduleInstant(at, "America/New_York"), /하나로 해석할 수 없/));
  test("알 수 없는 시간대 → 오류", () => assert.throws(() => m.scheduleInstant("2026-12-20T08:00", "Mars/Base")));
  for (const field of ["plannedEndAt", "breakStartAt", "breakEndAt"]) test("DST로 없는 " + field + " 거절", () => {
    const ok = { workDate: "2027-03-14", plannedStartAt: "2027-03-14T00:30", plannedEndAt: "2027-03-14T08:00", breakStartAt: "2027-03-14T01:00", breakEndAt: "2027-03-14T04:00" };
    assert.doesNotThrow(() => prep(ok, "America/New_York"));
    assert.throws(() => prep({ ...ok, [field]: "2027-03-14T02:30" }, "America/New_York"), /하나로 해석할 수 없/);
  });
});

describe("저장 전 검증", () => {
  test("오프셋 없는 현지 값을 그대로, 정해진 6개 필드만, 변경 불가로 반환", () => {
    const out = prep({ extra: "x", plannedStartAt: DATE + "T08:00:00.123456" });
    assert.deepEqual(out, { expectedTermsVersion: 3, ...values({ plannedStartAt: DATE + "T08:00:00.123456" }) }); assert.ok(Object.isFrozen(out));
  });
  test("자정 통과 + 다음 날 휴게", () => assert.deepEqual(m.prepareScheduleUpdate(body(), "Asia/Seoul"), body()));
  test("24시간 초과(50시간) 종료 허용", () => assert.equal(prep({ plannedEndAt: "2026-12-22T10:00:00" }).plannedEndAt, "2026-12-22T10:00:00"));
  test("휴게 없음은 null/null", () => { const o = prep({ breakStartAt: null, breakEndAt: null }); assert.equal(o.breakStartAt, null); assert.equal(o.breakEndAt, null); });
  test("휴게가 근무 전체와 같아도 허용", () => assert.doesNotThrow(() => prep({ breakStartAt: DATE + "T08:00", breakEndAt: DATE + "T17:00" })));
  test("근무일만 바꾸면 종료·휴게를 대신 옮기지 않고 거절", () => assert.throws(() => prep({ workDate: DATE2, plannedStartAt: DATE2 + "T08:00" }), /종료 일시는 시작/));
  const bad = [
    ["근무일≠시작 날짜", { plannedStartAt: DATE2 + "T08:00", plannedEndAt: DATE2 + "T17:00" }, /근무일과 시작 날짜/],
    ["종료=시작", { plannedEndAt: DATE + "T08:00" }, /종료 일시는 시작/], ["종료<시작 1마이크로초", { plannedStartAt: DATE + "T08:00:00.000001", plannedEndAt: DATE + "T08:00" }, /종료 일시는 시작/],
    ["휴게 시작만", { breakEndAt: null }, /함께 입력/], ["휴게 종료만", { breakStartAt: null }, /함께 입력/],
    ["휴게 빈칸", { breakStartAt: "", breakEndAt: "" }, /형식/], ["휴게 길이 0", { breakEndAt: DATE + "T12:00" }, /휴게는 근무 구간/],
    ["휴게가 근무 전", { breakStartAt: DATE + "T07:59:59.999999" }, /휴게는 근무 구간/], ["휴게가 근무 뒤", { breakEndAt: DATE + "T17:00:00.000001" }, /휴게는 근무 구간/],
    ["시작 빈칸", { plannedStartAt: "" }, /근무일과 시작/], ["종료 빈칸", { plannedEndAt: "" }, /근무일과 시작/], ["시작 시각만 빈칸", { plannedStartAt: DATE + "T" }, /근무일과 시작/],
    ["근무일 형식", { workDate: "2026/12/20" }, /일정과 조건 버전/], ["시작에 오프셋", { plannedStartAt: DATE + "T08:00+09:00" }, /근무일과 시작/],
    ["7자리 소수초", { plannedEndAt: DATE + "T17:00:00.1234567" }, /근무일과 시작/],
  ];
  for (const [label, patch, re] of bad) test("거절: " + label, () => assert.throws(() => prep(patch), re));
  for (const v of [0, -1, 1.5, "3", null, 2147483648, NaN]) test("조건 버전 거절 " + String(v), () => assert.throws(() => prep({ expectedTermsVersion: v }), /조건 버전/));
  test("최대 버전 허용", () => assert.doesNotThrow(() => prep({ expectedTermsVersion: 2147483647 })));
  for (const z of ["", null, undefined]) test("시간대 없음 " + String(z) + " 거절", () => assert.throws(() => m.prepareScheduleUpdate(body(), z), /시간대/));
});

describe("초안과 비교", () => {
  test("초안은 조회값(초·소수초 포함)을 그대로 복사", () => {
    const r = row({ plannedStartAt: DATE + "T08:00:01.000002" });
    assert.deepEqual(m.scheduleDraft(r), { expectedTermsVersion: 3, ...values({ plannedStartAt: DATE + "T08:00:01.000002" }) });
  });
  test("누락된 시작·종료는 빈칸으로(추측하지 않음)", () => { const d = m.scheduleDraft(row({ plannedStartAt: null, plannedEndAt: null })); assert.equal(d.plannedStartAt, ""); assert.equal(d.plannedEndAt, ""); });
  test("표기만 다르면 같은 조건", () => assert.ok(m.sameSchedule(row(), values({ plannedStartAt: DATE + "T08:00", breakEndAt: DATE + "T13:00:00.0" }))));
  for (const [f, v] of [["workDate", DATE2], ["plannedStartAt", DATE + "T08:00:00.000001"], ["plannedEndAt", DATE2 + "T17:00"], ["breakStartAt", null], ["breakEndAt", DATE + "T13:01"]])
    test(f + "가 다르면 다른 조건", () => assert.ok(!m.sameSchedule(row(), values({ [f]: v }))));
  test("휴게 null/null끼리 같고, 빠진 값(undefined)은 같지 않음", () => {
    assert.ok(m.sameSchedule(row({ breakStartAt: null, breakEndAt: null }), values({ breakStartAt: null, breakEndAt: null })));
    assert.ok(!m.sameSchedule({ ...row(), breakStartAt: undefined, breakEndAt: undefined }, values({ breakStartAt: null, breakEndAt: null })));
  });
});

describe("수정 가능 판정(서버 조회 기준)", () => {
  const at = (start, asOf, zone = "Asia/Seoul") => m.scheduleEditBlocked(snapshot(row({ plannedStartAt: start }), { asOf, timeZone: zone }));
  const S = DATE + "T08:00:00";
  for (const status of ["OPEN", "PAUSED", "CLOSED"]) test(status + " 허용", () => assert.equal(m.scheduleEditBlocked(snapshot(row({ status, recruiting: false }))), null));
  test("REMOVED 차단", () => assert.match(m.scheduleEditBlocked(snapshot(row({ status: "REMOVED", recruiting: false }))), /모집 취소/));
  test("확정 근무가 있으면 차단", () => assert.match(m.scheduleEditBlocked(snapshot(row({ confirmedCount: 1 }))), /확정 근무/));
  test("시작 1나노초 전 허용", () => assert.equal(at(S, "2026-12-19T22:59:59.999999999Z"), null));
  for (const now of ["2026-12-19T23:00:00Z", "2026-12-19T23:00:00.000000001Z"]) test("시작과 같거나 지남 차단 " + now, () => assert.match(at(S, now), /이미 시작/));
  test("마이크로초 시작도 나노초와 비교", () => { assert.match(at(DATE + "T08:00:00.000001", "2026-12-19T23:00:00.000001001Z"), /이미 시작/); assert.equal(at(DATE + "T08:00:00.000002", "2026-12-19T23:00:00.000001999Z"), null); });
  for (const [label, s, asOf, z] of [["시작 누락", null, AS_OF, "Asia/Seoul"], ["시간대 누락", S, AS_OF, null], ["시간대 해석 불가", S, AS_OF, "Mars/Base"], ["asOf 해석 불가", S, "bad", "Asia/Seoul"], ["DST 중복", "2026-11-01T01:30", AS_OF, "America/New_York"]])
    test(label + " → 확인 필요로 차단", () => assert.match(at(s, asOf, z), /확인해야 수정/));
  test("단말 Date.now가 크게 달라도 판정 동일", () => {
    const real = Date.now;
    try { for (const fake of [0, 4102444800000]) { Date.now = () => fake; assert.equal(at(S, AS_OF), null); assert.match(at(S, "2026-12-19T23:00:00Z"), /이미 시작/); } }
    finally { Date.now = real; }
  });
  test("단말 기본 시간대가 달라도 판정 동일", () => {
    const old = process.env.TZ;
    try { for (const z of ["UTC", "Pacific/Kiritimati", "America/Los_Angeles"]) { process.env.TZ = z; assert.equal(at(S, "2026-12-19T22:59:59.999999999Z"), null); assert.match(at(S, "2026-12-19T23:00:00Z"), /이미 시작/); } }
    finally { if (old === undefined) delete process.env.TZ; else process.env.TZ = old; }
  });
});

test("화면용 시작 판정은 확정 인원과 무관하고 서버 경계·시간대를 따른다",()=>{
 const current=snapshot(row({confirmedCount:1}));
 assert.equal(m.scheduleHasStarted({...current,asOf:"2026-12-19T22:59:59.999999999Z"}),false);
 assert.equal(m.scheduleHasStarted({...current,asOf:"2026-12-19T23:00:00Z"}),true);
 assert.equal(m.scheduleHasStarted({...current,asOf:"2026-12-19T23:00:00Z",timeZone:null}),false);
 assert.equal(m.scheduleHasStarted({...current,asOf:"invalid"}),false);
 assert.equal(m.scheduleHasStarted({...current,asOf:"2026-12-19T23:00:00Z",schedule:row({plannedStartAt:null})}),false);
 assert.match(m.scheduleEditBlocked({...current,asOf:"2026-12-19T23:00:00Z"}),/확정 근무/);
});
