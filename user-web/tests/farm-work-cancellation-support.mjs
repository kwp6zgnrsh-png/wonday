// CHANGE-01·02 개인별 시작 전 취소(farm-work-cancellation) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmWorkCancellationApi.ts, user-web/docs/farm-work-cancellation-api.md와
// farm-api WorkCancellationApi·WorkCancellationService·WorkChangeRecorder.cancelBeforeStart·CancellationInput·WorkCancellationResponse(소스 판독 대조)를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버의 실제 취소 처리·DB 잠금은 이 테스트로 검증하지 않는다.
import { conditions, detail } from "./farm-applicants-support.mjs";

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const CANCEL_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11;
export const ASSIGNMENT = n => 7000 + n;
export const CANCEL_URL = (assignmentId = ASSIGNMENT(1)) => `/api/farm/work-assignments/${assignmentId}/cancellation`;
export const WEATHER = { reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가" };
export const scope = (n = 1, extra = {}) => ({ postingId: POSTING, scheduleId: SCHEDULE, applicationId: 100 + n, assignmentId: ASSIGNMENT(n), ...extra });

// 약정 조건은 최신 모집 조건과 일부러 다르게 둔다(일급 150,000원, 07:00~16:00). 확인창은 약정 조건을 보여야 한다.
export const agreed = (extra = {}) => conditions({ dailyWage: 150000, plannedStartAt: "2026-12-20T07:00:00+09:00", plannedEndAt: "2026-12-20T16:00:00+09:00", ...extra });
export const cancelledChange = (extra = {}) => ({ changeType: "CANCELLED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가",
  effectiveAt: "2026-12-02T00:30:00.123456Z", recordedAt: "2026-12-02T00:30:00.123456Z", updatedAt: "2026-12-02T00:30:00.123456Z", ...extra });
// 선정·확정 근무가 있는 지원자 상세 n
export function selectedDetail(n = 1, assignmentExtra = {}, extra = {}) {
  return detail(n, { status: "SELECTED", assignment: { assignmentId: ASSIGNMENT(n), confirmedAt: "2026-12-01T03:00:00Z", completedAt: null,
    agreedConditions: agreed(), change: null, ...assignmentExtra }, ...extra });
}
// 서버 WorkCancellationResponse 형태(UTC, 마이크로초)
export function receiptBody(extra = {}, input = WEATHER, n = 1) {
  return { assignmentId: ASSIGNMENT(n), changeId: 8000 + n, changeType: "CANCELLED", reasonCode: input.reasonCode, weatherReasonCode: input.weatherReasonCode,
    reasonDetail: input.reasonDetail, effectiveAt: "2026-12-02T00:30:00.123456Z", recordedAt: "2026-12-02T00:30:00.123456Z",
    updatedAt: "2026-12-02T00:30:00.123456Z", sourceVersion: "41", ...extra };
}

export const cancelCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/cancellation"));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
export const bodyOf = call => JSON.parse(call.init.body);
// 개인별 취소 흐름에 관여하는 호출만 순서대로(/me, /csrf, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.endsWith("/cancellation"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : "POST");
