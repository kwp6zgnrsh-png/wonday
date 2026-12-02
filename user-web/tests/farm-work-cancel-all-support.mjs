// CHANGE-05 날짜 전체 작업 취소(farm-work-cancel-all) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmWorkCancelAllApi.ts, user-web/docs/farm-cancel-all-api.md와
// farm-api WorkCancellationAllApi·WorkCancellationAllService·WorkCancellationAllTargets·DTO(소스 판독 대조)를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버의 실제 취소 처리·DB 잠금은 이 테스트로 검증하지 않는다.

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const CANCEL_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11, SCHEDULE2 = 12, WORK_DATE = "2026-12-20", WORK_DATE2 = "2026-12-21";
export const HASH = "d4".repeat(32), HASH2 = "e5".repeat(32);
export const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const PREVIEW_URL = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}/work-cancellations/preview`;
export const CANCEL_URL = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}/work-cancellations`;

// 서버 WorkCancellationAllPreviewResponse.Target 형태
export const confirmed = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "SELECTED", assignmentId: 7000 + n, workStatus: "CONFIRMED", ...extra });
export const cancelled = (n, extra = {}) => confirmed(n, { workStatus: "CANCELLED", ...extra });
export const pending = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "PENDING", assignmentId: null, workStatus: "PENDING", ...extra });
export const notSelected = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "NOT_SELECTED", assignmentId: null, workStatus: "NOT_SELECTED", ...extra });

// 기본: 확정 2명(7001·7002), 기존 취소 1명(7003), 대기 1명
export function previewBody(extra = {}) {
  const items = extra.items ?? [confirmed(1), confirmed(2), cancelled(3), pending(4)];
  const by = s => Array.isArray(items) ? items.filter(x => x.workStatus === s).length : 0;
  return { jobPostingId: POSTING, workScheduleId: SCHEDULE, workDate: WORK_DATE, recruitmentStatus: "OPEN", targetsVersion: HASH,
    confirmedCount: by("CONFIRMED"), alreadyCancelledCount: by("CANCELLED"), pendingCount: by("PENDING"), ...extra, items };
}
// 서버 WorkCancellationAllResponse.Item 형태(UTC 마이크로초, 세 시각 동일)
export const changeItem = (assignmentId, n = 1, extra = {}) => ({ assignmentId, changeId: 8000 + n, changeType: "CANCELLED", sourceVersion: String(n),
  effectiveAt: "2026-12-02T00:30:00.123456Z", recordedAt: "2026-12-02T00:30:00.123456Z", updatedAt: "2026-12-02T00:30:00.123456Z", ...extra });
export function receiptBody(extra = {}) {
  const items = extra.items ?? [changeItem(7001, 1), changeItem(7002, 2)];
  return { jobPostingId: POSTING, workScheduleId: SCHEDULE, recruitmentStatus: "CLOSED", newlyCancelledCount: items.length,
    alreadyCancelledCount: 1, notSelectedCount: 1, ...extra, items };
}
export const WEATHER = { reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "강수로 작업 불가" };

export const cancelCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/work-cancellations"));
export const previewCalls = fx => fx.calls.filter(c => c.url.endsWith("/work-cancellations/preview"));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
export const keyOf = call => headerOf(call, "Idempotency-Key");
export const bodyOf = call => JSON.parse(call.init.body);
// 전체 취소 흐름에 관여하는 호출만 순서대로(/me, /csrf, preview, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.includes("/work-cancellations"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url.endsWith("/preview") ? "preview" : c.method);
