// APP-04 내 지원 내역(farm-app-history) 단위 테스트 공용 픽스처. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 모든 값은 가상이며 계약은 farm-api MyApplicationResponses(소스)와 user-web/docs/farm-app-history-api.md를 따른다.
export const BASE = "/api/farm/me/applications";
export const SUMMARY_URL = BASE + "/summary";
export const DETAIL = id => `${BASE}/${id}`;
export const HISTORY = (id, cursor = null) => `${BASE}/${id}/history?` + new URLSearchParams(cursor === null ? { limit: "20" } : { limit: "20", cursor });
export function LIST({ status = "ALL", limit = 20, from = null, to = null, cursor = null } = {}) {
  const query = new URLSearchParams({ status, limit: String(limit) });
  if (from !== null) { query.set("fromDate", from); query.set("toDate", to); }
  if (cursor !== null) query.set("cursor", cursor);
  return BASE + "?" + query;
}
export const STATUSES = ["ALL", "PENDING", "CONFIRMED", "NOT_SELECTED", "WITHDRAWN", "CANCELLED", "EARLY_ENDED", "COMPLETED"];

export function card(extra = {}) {
  return {
    source: "LATEST", workDate: "2026-12-10", timeZone: "Asia/Seoul", workLocation: "경기 가평군 가상면 사과길 1",
    cropCode: "FC0101", cropName: "사과", workTypeCode: "0003", workTypeName: "수확", workGroupId: "OPEN_FIELD_HARVEST",
    dailyWage: 120000, plannedStartAt: "2026-12-10T09:00:00+09:00", plannedEndAt: "2026-12-10T17:00:00+09:00",
    availability: "AVAILABLE", unavailableFields: [], changeType: null, reasonCode: null, weatherReasonCode: null, effectiveAt: null,
    ...extra,
  };
}
export const confirmation = (extra = {}) => ({ source: "APPLICATION", confirmedTermsVersion: 1, latestTermsConfirmed: true,
  acknowledgementId: null, acknowledgedTermsVersion: null, acknowledgedAt: null, ...extra });

export function item(id, extra = {}, cardExtra = {}) {
  const value = {
    applicationId: id, applicationRound: 1, current: true, jobPostingId: 10, title: "[가상] 사과 수확 " + id,
    workScheduleId: 100 + id, workDate: "2026-12-10", appliedAt: "2026-12-01T15:00:00+09:00", legacyAppliedAt: null,
    appliedTimeBasis: "UTC", applicationStatus: "PENDING", displayStatus: "PENDING", cancellationType: null,
    assignmentId: null, completedAt: null, appliedTermsVersion: 1, latestTermsVersion: 1, conditionComparisonStatus: "UNCHANGED",
    conditionConfirmation: confirmation(), notSelectedReasonCode: null, ...extra,
  };
  value.cardSummary = card({ source: value.assignmentId === null ? "LATEST" : "AGREED", ...cardExtra });
  return value;
}
// 확정 근무(약정) 항목: 최신 모집과 다른 약정 값을 쓴다.
export const agreed = (id, extra = {}, cardExtra = {}) => item(id, { assignmentId: 700 + id, applicationStatus: "SELECTED", displayStatus: "CONFIRMED", ...extra },
  { workLocation: "약정 당시 작업지 1", dailyWage: 110000, plannedStartAt: "2026-12-10T08:00:00+09:00", plannedEndAt: "2026-12-10T16:00:00+09:00", ...cardExtra });
export const page = (items, nextCursor = null) => ({ items, nextCursor, hasMore: nextCursor !== null });
export const history = (items, currentApplicationId = null, nextCursor = null) => ({ ...page(items, nextCursor), currentApplicationId });

export function conditions(extra = {}) {
  return {
    availability: "AVAILABLE", workDate: "2026-12-10", timeZone: "Asia/Seoul", workLocation: "경기 가평군 가상면 사과길 1",
    cropCode: "FC0101", cropName: "사과", workTypeCode: "0003", workTypeName: "수확", workGroupId: "OPEN_FIELD_HARVEST",
    dailyWage: 120000, plannedStartAt: "2026-12-10T09:00:00+09:00", plannedEndAt: "2026-12-10T17:00:00+09:00",
    unavailableFields: [], breakStartAt: "2026-12-10T12:00:00+09:00", breakEndAt: "2026-12-10T13:00:00+09:00",
    description: "가상 작업 내용", headcount: 3, latitude: null, longitude: null, ...extra,
  };
}
export function detail(id, extra = {}) {
  const base = item(id);
  delete base.cardSummary; delete base.workDate; delete base.assignmentId; delete base.completedAt;
  return { ...base, appliedConditions: conditions(), latestConditions: conditions(), changedFields: [], unavailableComparisonFields: [],
    comparisonComplete: true, assignment: null, ...extra };
}
export const assignmentOf = (extra = {}) => ({ assignmentId: 900, confirmedAt: "2026-12-02T10:00:00+09:00", completedAt: null,
  agreedConditions: conditions({ workLocation: "약정 당시 작업지 1", dailyWage: 110000 }), change: null, ...extra });
