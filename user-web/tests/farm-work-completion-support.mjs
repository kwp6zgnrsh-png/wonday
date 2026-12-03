// 개인별 근무 완료(farm-work-completion) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmWorkCompletionApi.ts, user-web/docs/farm-work-completion-api.md,
// farm-api/docs/work-completion-api.md를 따른다. 실제 서버 응답을 녹화한 값이 아니며, 서버의 실제 기록·DB 잠금·서버 시각 판단은 검증하지 않는다.
import { conditions, detail } from "./farm-applicants-support.mjs";

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const COMPLETION_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11;
export const ASSIGNMENT = n => 7000 + n;
export const COMPLETION_URL = (assignmentId = ASSIGNMENT(1)) => `/api/farm/work-assignments/${assignmentId}/completion`;
// 약정: 2026-12-20 07:00~16:00(Asia/Seoul), 150,000원. 최신 모집 조건(08:00~17:00, 120,000원)과 일부러 다르게 둔다.
export const AGREED_START = "2026-12-20T07:00:00+09:00", AGREED_END = "2026-12-20T16:00:00+09:00";
// 서버 최초 완료 시각(UTC 표기, 마이크로초)
export const COMPLETED_AT = "2026-12-20T08:00:00.123456Z";
export const scope = (n = 1, extra = {}) => ({ postingId: POSTING, scheduleId: SCHEDULE, applicationId: 100 + n, assignmentId: ASSIGNMENT(n), timeZone: "Asia/Seoul", ...extra });

export const agreed = (extra = {}) => conditions({ dailyWage: 150000, plannedStartAt: AGREED_START, plannedEndAt: AGREED_END, ...extra });
// 선정·확정 근무가 있는 지원자 상세 n
export function selectedDetail(n = 1, assignmentExtra = {}, extra = {}) {
  return detail(n, { status: "SELECTED", assignment: { assignmentId: ASSIGNMENT(n), confirmedAt: "2026-12-01T03:00:00Z", completedAt: null,
    agreedConditions: agreed(), change: null, ...assignmentExtra }, ...extra });
}
export const completedDetail = (n = 1, completedAt = COMPLETED_AT) => selectedDetail(n, { completedAt });
export const cancelledChange = (extra = {}) => ({ changeType: "CANCELLED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: null,
  effectiveAt: "2026-12-19T05:00:00Z", recordedAt: "2026-12-19T05:00:00Z", updatedAt: "2026-12-19T05:00:00Z", ...extra });
export const earlyEndedChange = (extra = {}) => cancelledChange({ changeType: "EARLY_ENDED", effectiveAt: "2026-12-20T05:00:00Z", ...extra });
// 서버 완료 응답 형태
export const receiptBody = (extra = {}, n = 1) => ({ assignmentId: ASSIGNMENT(n), completedAt: COMPLETED_AT, ...extra });

export const completionCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/completion"));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
// 완료 흐름에 관여하는 호출만 순서대로(/me, /csrf, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.endsWith("/completion"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : "POST");
