// farm-condition-confirmation(근로자 조건 재확인) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-01). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/src/farmConditionConfirmationApi.ts와 user-web/docs/farm-condition-confirmation-api.md를 따른다.
// 실제 서버 응답을 녹화한 값이 아니며, 서버 ConditionConfirmationApi의 실제 동작은 이 테스트로 검증하지 않는다.
import { BASE, conditions, confirmation, detail } from "./farm-app-history-support.mjs";
import { detail as postingDetail, detailSchedule } from "./farm-job-support.mjs";

export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const CONFIRM_TIMEOUT = 20000;
export const POSTING_ID = 10;
export const CONFIRM_URL = (id = 1) => `${BASE}/${id}/condition-confirmation`;
export const POSTING_URL = (id = POSTING_ID) => `/api/farm/job-postings/${id}`;
// 지원 n(지원 ID n, 일정 ID 100+n)의 최신 버전 2 재확인 요청
export const REQUEST = (id = 1, extra = {}) => ({ applicationId: id, applicationRound: 1, termsVersion: 2, ...extra });

export const initialBody = (id = 1, extra = {}, c = {}) => ({ applicationId: id, applicationRound: 1, status: "PENDING",
  conditionConfirmation: { source: "INITIAL_APPLICATION", confirmedTermsVersion: 2, latestTermsConfirmed: true,
    acknowledgementId: null, acknowledgedTermsVersion: null, acknowledgedAt: null, ...c }, ...extra });
export const reconfirmBody = (id = 1, extra = {}, c = {}) => ({ applicationId: id, applicationRound: 1, status: "PENDING",
  conditionConfirmation: { source: "RECONFIRMATION", confirmedTermsVersion: 2, latestTermsConfirmed: true,
    acknowledgementId: 55, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00+09:00", ...c }, ...extra });

// 재확인이 필요한 현재 회차 지원 대기 상세(지원 당시 버전 1, 최신 버전 2, 일급 변경)
export const needDetail = (id = 1, extra = {}) => detail(id, {
  jobPostingId: POSTING_ID, workScheduleId: 100 + id, appliedTermsVersion: 1, latestTermsVersion: 2, conditionComparisonStatus: "CHANGED",
  changedFields: ["dailyWage"], latestConditions: conditions({ dailyWage: 130000 }),
  conditionConfirmation: confirmation({ confirmedTermsVersion: 1, latestTermsConfirmed: false }), ...extra });
// 재확인 완료 뒤 서버가 돌려줄 상세
export const confirmedDetail = (id = 1, extra = {}) => needDetail(id, {
  conditionConfirmation: confirmation({ source: "RECONFIRMATION", confirmedTermsVersion: 2, latestTermsConfirmed: true,
    acknowledgementId: 55, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00+09:00" }), ...extra });
// 확인창 전 공고 재조회 응답: 지원 n의 일정(100+n)의 상태·버전
export const postingFor = (id = 1, schedule = {}) => postingDetail(POSTING_ID, {
  schedules: [detailSchedule(100 + id, "2026-12-10", { status: "OPEN", termsVersion: 2, beforeStart: true, ...schedule })] });

export const confirmCalls = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/condition-confirmation"));
export const postingCalls = fx => fx.calls.filter(c => c.url === POSTING_URL());
// 재확인 흐름에 관여하는 호출만 순서대로(/me, /csrf, POST)
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.endsWith("/condition-confirmation"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : "POST");
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
