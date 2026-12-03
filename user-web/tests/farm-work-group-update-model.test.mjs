// farmWorkGroupUpdateModel.ts(작업군 코드, 전체 일정 버전, 수정 가능 판정) 단위 테스트(검증자 작성, 2026-12-03). 네트워크·DOM 없음.
import assert from "node:assert/strict";
import { after, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
import { AS_OF, DATE, FROM, TO, body, posting, removed, s1, s2, saved, snapshot } from "./farm-work-group-update-support.mjs";
const vite = await viteServer();
after(() => vite.close());
const m = await vite.ssrLoadModule("/src/domains/farm/model/farmWorkGroupUpdateModel.ts");
const { postingWorkGroups } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobCreateModel.ts");
const { workGroupName } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const MAX = 2147483647;
const prep = (p, g = TO) => m.prepareWorkGroup(snapshot(p), g);
const withRows = rows => posting({ schedules: rows });

describe("작업군 코드", () => {
  const CODES = ["OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING", "FACILITY_HARVEST"];
  test("등록 화면 목록은 서로 다른 6개이고 모두 허용", () => { const codes = postingWorkGroups.map(([c]) => c); assert.equal(codes.length, 6); assert.equal(new Set(codes).size, 6); for (const c of CODES) assert.ok(codes.includes(c)); for (const c of codes) assert.ok(m.validWorkGroup(c), c); });
  for (const bad of ["", " ", "facility_harvest", " FACILITY_HARVEST", "FACILITY_HARVEST ", "노지 수확", "UNKNOWN", null, undefined, 0, {}, ["FACILITY_HARVEST"]]) test("거절 " + JSON.stringify(bad), () => { assert.equal(m.validWorkGroup(bad), false); assert.throws(() => m.prepareWorkGroup(snapshot(), bad)); });
  test("null은 미등록으로 표시, 각 코드는 등록 목록과 같은 이름", () => { assert.match(workGroupName(null), /미등록/); for (const [c, label] of postingWorkGroups) assert.equal(workGroupName(c), label); });
  test("기존 작업군이 null이어도 선택한 값으로 준비 가능", () => assert.equal(prep(posting({ workGroupId: null })).workGroupId, TO));
});

describe("전체 일정 버전", () => {
  test("REMOVED 포함, ID 순 정렬, 정해진 필드만", () => assert.deepEqual(prep(posting()), body()));
  test("본문·목록·각 항목 모두 변경 불가, 원본 순서도 그대로", () => { const p = posting(), before = p.schedules.map(x => x.workScheduleId), b = prep(p); assert.ok(Object.isFrozen(b) && Object.isFrozen(b.expectedSchedules) && b.expectedSchedules.every(Object.isFrozen)); assert.deepEqual(p.schedules.map(x => x.workScheduleId), before); });
  test("숫자 크기로 정렬(9 < 100)", () => assert.deepEqual(prep(withRows([s1({ workScheduleId: 100 }), s2({ workScheduleId: 9 })])).expectedSchedules.map(x => x.workScheduleId), [9, 100]));
  test("최대 버전도 본문에는 담을 수 있음", () => assert.equal(prep(withRows([s1({ termsVersion: MAX })])).expectedSchedules[0].termsVersion, MAX));
  for (const [l, rows] of [["빈 목록", []], ["중복 ID", [s1(), s2({ workScheduleId: 11 })]], ["ID 0", [s1({ workScheduleId: 0 })]], ["음수 ID", [s1({ workScheduleId: -1 })]], ["소수 ID", [s1({ workScheduleId: 1.5 })]], ["문자열 ID", [s1({ workScheduleId: "11" })]], ["안전 범위 밖 ID", [s1({ workScheduleId: 2 ** 53 })]], ["버전 0", [s1({ termsVersion: 0 })]], ["소수 버전", [s1({ termsVersion: 1.5 })]], ["버전 초과", [s1({ termsVersion: MAX + 1 })]], ["버전 누락", [s1({ termsVersion: undefined })]], ["REMOVED의 잘못된 버전", [s1(), removed({ termsVersion: 0 })]]]) test("거절: " + l, () => assert.throws(() => prep(withRows(rows))));
  for (const id of [0, -1, 1.5, "1", null]) test("공고 ID 거절 " + id, () => assert.throws(() => prep(posting({ jobPostingId: id }))));
});

describe("버전 비교", () => {
  const same = (a, b) => m.sameWorkGroupVersions(snapshot(a), snapshot(b));
  test("순서·작업군·집계가 달라도 ID·버전이 같으면 같음", () => assert.ok(same(posting(), posting({ workGroupId: TO, schedules: [s1({ applicantCount: 2 }), s2(), removed()] }))));
  test("버전 증가", () => assert.ok(!same(posting(), saved())));
  test("REMOVED 버전 차이", () => assert.ok(!same(posting(), withRows([removed({ termsVersion: 6 }), s2(), s1()]))));
  test("일정 추가·삭제·교체", () => { assert.ok(!same(posting(), withRows([s2(), s1()]))); assert.ok(!same(withRows([s1()]), posting())); assert.ok(!same(withRows([s1()]), withRows([s1({ workScheduleId: 99 })]))); });
  test("다른 공고", () => assert.ok(!same(posting(), posting({ jobPostingId: 2 }))));
});

describe("수정 가능 판정", () => {
  const blocked = (rows, extra = {}, asOf = AS_OF) => m.workGroupBlocked(snapshot(posting({ schedules: rows, ...extra }), asOf));
  for (const status of ["OPEN", "PAUSED", "CLOSED"]) test(status + " 허용", () => assert.equal(blocked([s1({ status, recruiting: status === "OPEN" })]), null));
  test("작업군 null도 수정 가능", () => assert.equal(m.workGroupBlocked(snapshot(posting({ workGroupId: null }))), null));
  test("확정 근무가 하나라도 남음", () => assert.match(blocked([s1(), s2({ confirmedCount: 1 })]), /확정 근무/));
  test("취소 일정에 남은 확정 근무도 서버와 같이 차단", () => assert.match(blocked([s1(), removed({ confirmedCount: 1 })]), /확정 근무/));
  test("전체 모집 취소", () => assert.match(blocked([removed()]), /변경할 모집 일정이 없/));
  test("일정 없음", () => assert.match(blocked([]), /변경할 모집 일정이 없/));
  test("취소된 일정의 과거 시작·시각 누락·버전 상한은 막지 않음", () => { for (const r of [removed({ workDate: "2020-01-01", plannedStartAt: "2020-01-01T08:00" }), removed({ plannedStartAt: null }), removed({ termsVersion: MAX })]) assert.equal(blocked([s1(), r]), null); });
  for (const [l, rows, extra, re] of [["시각 누락", [s1(), s2({ plannedStartAt: null })], {}, /시작 시각/], ["시간대 누락", [s1()], { timeZone: null }, /시간대/], ["시간대 해석 불가", [s1()], { timeZone: "Mars/Base" }, /시간대/], ["DST 중복", [s1({ workDate: "2026-11-01", plannedStartAt: "2026-11-01T01:30" })], { timeZone: "America/New_York" }, /시작 시각/], ["버전 상한", [s1(), s2({ termsVersion: MAX })], {}, /버전을 더/]]) test(l, () => assert.match(blocked(rows, extra), re));
  test("버전 상한 바로 아래는 허용", () => assert.equal(blocked([s1({ termsVersion: MAX - 1 })]), null));
  test("시작 1나노초 전 허용, 같거나 지나면 차단", () => { assert.equal(blocked([s1()], {}, "2026-12-19T22:59:59.999999999Z"), null); for (const t of ["2026-12-19T23:00:00Z", "2026-12-19T23:00:00.000000001Z"]) assert.match(blocked([s1()], {}, t), /이미 시작/); });
  test("일정 중 하나만 시작해도 차단", () => assert.match(blocked([s1(), s2()], {}, "2026-12-19T23:00:00Z"), /이미 시작/));
  test("단말 Date.now가 달라도 같은 판정", () => { const real = Date.now; try { for (const t of [0, 4102444800000]) { Date.now = () => t; assert.equal(blocked([s1()]), null); assert.match(blocked([s1()], {}, "2026-12-19T23:00:00Z"), /이미 시작/); } } finally { Date.now = real; } });
  test("판정이 원본을 바꾸지 않음", () => { const p = posting(), copy = structuredClone(p); m.workGroupBlocked(snapshot(p)); prep(p); assert.deepEqual(p, copy); assert.equal(p.workGroupId, FROM); assert.equal(p.schedules[2].workDate, DATE); });
});
