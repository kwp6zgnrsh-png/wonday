// CHANGE-03 개인별 조기 종료(farm-early-end) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmEarlyEndApi.ts·farmEarlyEndTime.ts, user-web/docs/farm-early-end-api.md와
// farm-api WorkEarlyEndApi·EarlyEndInput·EarlyEndTimeDeserializer·WorkChangeRecorder.endWork·WorkEarlyEndResponse(소스 판독 대조)를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버의 실제 기록·DB 잠금·서버 시각 판단은 이 테스트로 검증하지 않는다.
import { conditions, detail } from "./farm-applicants-support.mjs";

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const EARLY_END_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11;
export const ASSIGNMENT = n => 7000 + n;
export const EARLY_END_URL = (assignmentId = ASSIGNMENT(1)) => `/api/farm/work-assignments/${assignmentId}/early-end`;
// 약정: 2026-12-20 07:00~16:00(Asia/Seoul). 최신 모집 조건(08:00~17:00, 120,000원)과 일부러 다르게 둔다.
export const AGREED_START = "2026-12-20T07:00:00+09:00", AGREED_END = "2026-12-20T16:00:00+09:00";
export const ACTUAL = "2026-12-20T14:00:00+09:00";
export const WEATHER = { reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 중단" };
export const scope = (n = 1, extra = {}) => ({ postingId: POSTING, scheduleId: SCHEDULE, applicationId: 100 + n, assignmentId: ASSIGNMENT(n), timeZone: "Asia/Seoul", ...extra });

export const agreed = (extra = {}) => conditions({ dailyWage: 150000, plannedStartAt: AGREED_START, plannedEndAt: AGREED_END, ...extra });
export const earlyEndedChange = (extra = {}) => ({ changeType: "EARLY_ENDED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 중단",
  effectiveAt: "2026-12-20T05:00:00Z", recordedAt: "2026-12-20T05:10:00.123456Z", updatedAt: "2026-12-20T05:10:00.123456Z", ...extra });
// 선정·확정 근무가 있는 지원자 상세 n
export function selectedDetail(n = 1, assignmentExtra = {}, extra = {}) {
  return detail(n, { status: "SELECTED", assignment: { assignmentId: ASSIGNMENT(n), confirmedAt: "2026-12-01T03:00:00Z", completedAt: null,
    agreedConditions: agreed(), change: null, ...assignmentExtra }, ...extra });
}
// 서버 WorkEarlyEndResponse 형태. effectiveAt은 실제 종료(요청 시점과 같은 Instant, UTC 표기), recordedAt은 최초 저장 시각(다름).
export function receiptBody(extra = {}, input = WEATHER, n = 1) {
  return { assignmentId: ASSIGNMENT(n), changeId: 8000 + n, changeType: "EARLY_ENDED", reasonCode: input.reasonCode, weatherReasonCode: input.weatherReasonCode,
    reasonDetail: input.reasonDetail, effectiveAt: "2026-12-20T05:00:00Z", recordedAt: "2026-12-20T05:10:00.123456Z",
    updatedAt: "2026-12-20T05:10:00.123456Z", sourceVersion: "41", ...extra };
}

export const earlyEndCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/early-end"));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
export const bodyOf = call => JSON.parse(call.init.body);
// 조기 종료 흐름에 관여하는 호출만 순서대로(/me, /csrf, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.endsWith("/early-end"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : "POST");
