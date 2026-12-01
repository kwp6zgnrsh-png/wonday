// farm-selection(고용주 선정) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-01). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmSelectionApi.ts와 user-web/docs/farm-selection-api.md를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버 WorkSelectionApi의 실제 동작은 이 테스트로 검증하지 않는다.
import { POSTING, SCHEDULE } from "./farm-applicants-support.mjs";

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const SELECT_TIMEOUT = 20000;
export const SELECT_URL = (applicationId = 101, p = POSTING, s = SCHEDULE) =>
  `/api/farm/job-postings/${p}/schedules/${s}/applications/${applicationId}/selection`;
// 목록 항목 n(지원 ID 100+n, 근로자 ID 500+n)에 대응하는 선정 요청
export const REQUEST = (n = 1, extra = {}) => ({ postingId: POSTING, scheduleId: SCHEDULE, applicationId: 100 + n, workerId: 500 + n, termsVersion: 1, ...extra });
// 신규 선정(201) 응답 본문. 기본값은 프런트 201 검증 규칙을 만족한다.
export function receiptBody(n = 1, extra = {}) {
  return { applicationId: 100 + n, workScheduleId: SCHEDULE, workerId: 500 + n, status: "SELECTED", assignmentId: 7000 + n,
    agreedTermsVersion: 1, confirmedAt: "2026-12-01T09:00:00+09:00", workStatus: "CONFIRMED", completedAt: null,
    agreedWorkGroupId: "OPEN_FIELD_HARVEST", ...extra };
}
export const selectCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/selection"));
export const writes = fx => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
// 선정 흐름에 관여하는 호출만 순서대로(/me, /csrf, POST selection)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.endsWith("/selection"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : "POST");
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
