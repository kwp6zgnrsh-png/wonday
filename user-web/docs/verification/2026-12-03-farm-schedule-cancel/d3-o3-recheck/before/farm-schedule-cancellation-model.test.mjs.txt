// farmScheduleCancellationModel.ts(취소 가능 판정, 같은 결과 비교) 단위 테스트(검증자 작성, 2026-12-03). 네트워크·DOM 없음.
import assert from "node:assert/strict";
import { after, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
import { gone, preview, receipt, row } from "./farm-schedule-cancellation-support.mjs";
const vite = await viteServer();
after(() => vite.close());
const m = await vite.ssrLoadModule("/src/domains/farm/model/farmScheduleCancellationModel.ts");
const blocked = (r, asOf, extra) => m.scheduleCancellationBlocked(preview(r, asOf, extra));

describe("취소 가능 판정", () => {
  for (const status of ["OPEN", "PAUSED", "CLOSED"]) test(status + " 허용", () => assert.equal(blocked(row({ status, recruiting: status === "OPEN" })), null));
  test("지원자·대기자가 있어도 허용", () => assert.equal(blocked(row({ applicantCount: 9, pendingCount: 9 })), null));
  test("이미 취소는 시작·시간대 누락보다 먼저 안내", () => { assert.match(blocked(gone()), /이미 모집 취소/); assert.match(blocked(gone({ plannedStartAt: null }), "2030-01-01T00:00:00Z", { timeZone: null }), /이미 모집 취소/); });
  test("남은 확정 근무", () => assert.match(blocked(row({ confirmedCount: 1 })), /확정 근무/));
  for (const [l, r, extra] of [["시작 시각 누락", { plannedStartAt: null }, {}], ["시간대 누락", {}, { timeZone: null }], ["시간대 해석 불가", {}, { timeZone: "Mars/Base" }], ["DST 중복 시각", { plannedStartAt: "2026-11-01T01:30:00" }, { timeZone: "America/New_York" }], ["DST 없는 시각", { plannedStartAt: "2027-03-14T02:30:00" }, { timeZone: "America/New_York" }]]) test(l + " → 차단", () => assert.match(blocked(row(r), undefined, extra), /시작 시각과 작업지 시간대/));
  for (const bad of ["", "2026-12-10", "x", null]) test("서버 조회 시각 오류 " + bad + " → 차단", () => assert.match(m.scheduleCancellationBlocked({ ...preview(), asOf: bad }), /확인한 뒤/));
  test("시작 1나노초 전 허용, 같거나 지나면 차단", () => { assert.equal(blocked(row(), "2026-12-19T22:59:59.999999999Z"), null); for (const t of ["2026-12-19T23:00:00Z", "2026-12-19T23:00:00.000000001Z"]) assert.match(blocked(row(), t), /이미 시작/); });
  test("작업지 시간대로 판정", () => { assert.equal(blocked(row(), "2026-12-20T07:59:59Z", { timeZone: "UTC" }), null); assert.match(blocked(row(), "2026-12-20T08:00:00Z", { timeZone: "UTC" }), /이미 시작/); });
  test("단말 시계와 무관", () => { const real = Date.now; try { for (const t of [0, 4102444800000]) { Date.now = () => t; assert.equal(blocked(row()), null); assert.match(blocked(row(), "2026-12-19T23:00:00Z"), /이미 시작/); } } finally { Date.now = real; } });
  test("입력을 바꾸지 않음", () => { const p = preview(), copy = structuredClone(p); m.scheduleCancellationBlocked(p); assert.deepEqual(p, copy); });
});

describe("같은 결과 비교", () => {
  const same = (a, b) => m.sameScheduleCancellation(receipt(a), receipt(b));
  test("같은 시각의 다른 표기", () => { assert.ok(same({}, {})); assert.ok(same({ cancelledAt: "2026-12-03T00:00:00Z" }, { cancelledAt: "2026-12-03T00:00Z" })); assert.ok(same({ cancelledAt: "2026-12-03T00:00:00.100Z" }, { cancelledAt: "2026-12-03T00:00:00.1+00:00" })); });
  test("null끼리만 같음", () => { assert.ok(same({ cancelledAt: null }, { cancelledAt: null })); assert.ok(!same({ cancelledAt: null }, {})); assert.ok(!same({}, { cancelledAt: null })); });
  for (const d of [{ jobPostingId: 2 }, { workScheduleId: 12 }, { workDate: "2026-12-21" }, { termsVersion: 4 }, { cancelledAt: "2026-12-03T00:00:00.123457Z" }]) test("다름 " + JSON.stringify(d), () => assert.ok(!same({}, d)));
});

describe("D-3 회귀: 안내와 신규 취소 가능 여부의 일치", () => {
  const cases = [
    ["확정 근무", preview(row({ confirmedCount: 1 })), undefined],
    ["시작 경계", preview(row(), "2026-12-19T23:00:00Z"), undefined],
    ["이전 성공", preview(), { result: receipt() }],
    ["미확정", preview(), { unresolved: true }],
    ["조회로 취소 확인", preview(), { observedRemoved: true }],
    ["최신 REMOVED", preview(gone()), { unresolved: true }],
  ];
  for (const [label, value, state] of cases) test(label + "이면 새 취소를 안내하지 않음", () => {
    const next = m.scheduleCancellationGuidance(value, state);
    assert.equal(next.canStart, false); assert.doesNotMatch(next.notice, /버튼을 눌러|모집 취소가 가능한 상태/);
  });
  test("신규 취소 가능 상태에서만 준비 가능 안내", () => {
    const next = m.scheduleCancellationGuidance(preview()); assert.equal(next.canStart, true);
    assert.match(next.notice, /확인창에서 직접 확정/);
  });
});
