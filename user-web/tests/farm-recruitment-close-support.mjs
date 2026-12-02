// WORK-05 일반 모집 마감(farm-recruitment-close) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmRecruitmentCloseApi.ts, user-web/docs/farm-recruitment-close-api.md와
// farm-api RecruitmentCloseApi·RecruitmentClosePreviewResponse·RecruitmentCloseResponse·RecruitmentCloseTargets(소스 대조)를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버의 실제 마감 처리·DB 잠금은 이 테스트로 검증하지 않는다.

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const CLOSE_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11, SCHEDULE2 = 12, WORK_DATE = "2026-12-20", WORK_DATE2 = "2026-12-21";
export const HASH = "a1".repeat(32), HASH2 = "b2".repeat(32), HASH3 = "c3".repeat(32);
export const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const PREVIEW_URL = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}/recruitment-close/preview`;
export const CLOSE_URL = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}/recruitment-close`;

// 서버 RecruitmentClosePreviewResponse.Target 형태
export const confirmed = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "SELECTED", assignmentId: 7000 + n, workStatus: "CONFIRMED", ...extra });
export const pending = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "PENDING", assignmentId: null, workStatus: "PENDING", ...extra });
export const notSelected = (n, extra = {}) => ({ applicationId: 100 + n, workerId: 500 + n, applicationRound: 1, applicationStatus: "NOT_SELECTED", assignmentId: null, workStatus: "NOT_SELECTED", ...extra });

// 기본: 확정 2명 유지, 대기 1명(NORMAL 사례)
export function previewBody(extra = {}) {
  const items = extra.items ?? [confirmed(1), confirmed(2), pending(3)];
  const confirmedCount = items.filter(x => x.assignmentId !== null && x.workStatus !== "CANCELLED").length;
  const pendingCount = items.filter(x => x.workStatus === "PENDING").length;
  return { jobPostingId: POSTING, workScheduleId: SCHEDULE, workDate: WORK_DATE, recruitmentStatus: "OPEN", targetsVersion: HASH,
    confirmedCount, pendingCount, ...extra, items };
}
// 서버 RecruitmentCloseResponse 형태(+09:00, 마이크로초까지)
export function receiptBody(extra = {}) {
  return { jobPostingId: POSTING, workScheduleId: SCHEDULE, recruitmentStatus: "CLOSED", closureId: 9001,
    closedAt: "2026-12-02T09:30:00.123456+09:00", confirmedCount: 2, notSelectedCount: 1, ...extra };
}

export const closeCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/recruitment-close"));
export const previewCalls = fx => fx.calls.filter(c => c.url.endsWith("/recruitment-close/preview"));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
export const keyOf = call => headerOf(call, "Idempotency-Key");
export const bodyOf = call => JSON.parse(call.init.body);
// 마감 흐름에 관여하는 호출만 순서대로(/me, /csrf, preview, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.includes("/recruitment-close"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url.endsWith("/preview") ? "preview" : c.method);
