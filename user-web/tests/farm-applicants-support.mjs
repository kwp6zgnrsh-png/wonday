// farm-applicants(WORK-01 날짜별 지원자) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-01). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 farm-api WorkApplicantResponses·MyApplicationResponses(소스)와
// user-web/docs/farm-applicants-api.md를 따른다. 실제 서버 응답을 녹화한 값이 아니며 전화번호도 가상 번호다.

export const POSTING = 1, SCHEDULE = 11, WORK_DATE = "2026-12-20";
export const BASE = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}/applications`;
export function LIST_URL({ status = "PENDING", limit = 20, cursor = null, posting = POSTING, schedule = SCHEDULE } = {}) {
  const q = new URLSearchParams({ status, limit: String(limit) }); if (cursor !== null) q.set("cursor", cursor);
  return BASE(posting, schedule) + "?" + q;
}
export const DETAIL_URL = (id, p = POSTING, s = SCHEDULE) => BASE(p, s) + "/" + id;
export const CONTACT_URL = (id, p = POSTING, s = SCHEDULE) => DETAIL_URL(id, p, s) + "/contact";
export const PHONE = n => "0101234" + String(5670 + n).padStart(4, "0"); // 가상 전체 번호(숫자 11자리)
export const MASKED = n => "010-****-" + String(5670 + n).padStart(4, "0");

export const confirmationOf = (extra = {}) => ({ source: "APPLICATION", confirmedTermsVersion: 1, latestTermsConfirmed: true,
  acknowledgementId: null, acknowledgedTermsVersion: null, acknowledgedAt: null, ...extra });

// 목록 항목 n: 지원 ID 100+n, 근로자 ID 500+n
export function item(n, extra = {}) {
  return { applicationId: 100 + n, workerId: 500 + n, name: "가상 지원자 " + n, maskedPhone: MASKED(n), phoneState: "AVAILABLE",
    applicationRound: 1, status: "PENDING", appliedAt: `2026-12-01T0${n % 10}:00:00Z`, legacyAppliedAt: null, appliedTimeBasis: "UTC",
    appliedTermsVersion: 1, latestTermsVersion: 1, conditionComparisonStatus: "UNCHANGED", canViewContact: true,
    assignmentId: null, workStatus: "PENDING", conditionConfirmation: confirmationOf(), notSelectedReasonCode: null, ...extra };
}
export function page(items, extra = {}) {
  return { jobPostingId: POSTING, workScheduleId: SCHEDULE, workDate: WORK_DATE, recruitmentStatus: "OPEN",
    headcount: 3, confirmedCount: 1, remainingSlots: 2, items, nextCursor: null, hasMore: false, ...extra };
}
export function conditions(extra = {}) {
  return { availability: "AVAILABLE", termsVersion: 1, workDate: WORK_DATE, timeZone: "Asia/Seoul", workLocation: "경기도 이천시 가상 농장 1",
    latitude: 37.28, longitude: 127.44, cropCode: "FC03030100030103", cropName: "가상 작목", workTypeCode: "0003", workTypeName: "가상 작업",
    description: "가상 작업 설명", headcount: 3, dailyWage: 120000,
    plannedStartAt: WORK_DATE + "T08:00:00+09:00", plannedEndAt: WORK_DATE + "T17:00:00+09:00",
    breakStartAt: WORK_DATE + "T12:00:00+09:00", breakEndAt: WORK_DATE + "T13:00:00+09:00", unavailableFields: [], workGroupId: "OPEN_FIELD_HARVEST", ...extra };
}
// 상세 n(목록 항목 n과 같은 ID). 목록 전용 assignmentId·workStatus는 넣지 않는다.
export function detail(n, extra = {}) {
  const { assignmentId, workStatus, ...base } = item(n);
  void assignmentId; void workStatus;
  return { ...base, appliedConditions: conditions(), latestConditions: conditions(), changedFields: [], unavailableComparisonFields: [],
    comparisonComplete: true, assignment: null, ...extra };
}
export const contact = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, name: "가상 지원자 " + n, phone: PHONE(n), phoneState: "AVAILABLE", ...extra });
export const applicantCalls = fx => fx.calls.filter(c => c.url.includes("/applications"));
export const listCalls = fx => fx.calls.filter(c => /\/applications\?/.test(c.url));
export const detailCalls = fx => fx.calls.filter(c => /\/applications\/\d+$/.test(c.url));
export const contactCalls = fx => fx.calls.filter(c => c.url.endsWith("/contact"));
export const queryOf = call => Object.fromEntries(new URL(call.url, "http://x").searchParams);
