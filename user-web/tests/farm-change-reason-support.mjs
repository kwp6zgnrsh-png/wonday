// CHANGE-04 변경 결과 조회·사유 보완 테스트 공용 도우미(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 응답 구조는 farm-api의 WorkChangeResultResponse·WorkChangeReasonService·WorkChangeReasonErrorHandler를 판독해 맞췄다.
// 모든 값은 가상 자료다. 실제 서버·DB로 요청하지 않는다.
export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const CHANGE_TIMEOUT = 20000;
export const ASSIGNMENT = 9;
export const GET_URL = (id = ASSIGNMENT) => `/api/farm/work-assignments/${id}/change`;
export const PUT_URL = (id = ASSIGNMENT) => `/api/farm/work-assignments/${id}/change/reason`;

// 서버 응답(약정 시간대 오프셋, 마이크로초 포함).
export function result(extra = {}) {
  return { assignmentId: ASSIGNMENT, agreedTimeZone: "Asia/Seoul",
    agreedStartAt: "2026-12-20T08:00:00+09:00", agreedEndAt: "2026-12-20T17:00:00+09:00",
    agreedBreakStartAt: "2026-12-20T12:00:00+09:00", agreedBreakEndAt: "2026-12-20T13:00:00+09:00",
    changeId: 8001, changeType: "CANCELLED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가",
    effectiveAt: "2026-12-19T09:00:00.123456+09:00", recordedAt: "2026-12-19T09:00:01.654321+09:00",
    updatedAt: "2026-12-19T09:00:01.654321+09:00", sourceVersion: "3", ...extra };
}
// 화면·훅이 보내는 전체 교체 본문.
export const body = (extra = {}) => ({ expectedSourceVersion: "3", reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 중단", ...extra });
// 서버의 실제 변경 응답: 사유·설명 교체, 버전 +1, updatedAt 새 시각. 사건 정보(발생·최초 기록·약정)는 유지.
export function saved(b = body(), extra = {}, base = result()) {
  return { ...base, reasonCode: b.reasonCode, weatherReasonCode: b.weatherReasonCode, reasonDetail: b.reasonDetail,
    sourceVersion: String(BigInt(b.expectedSourceVersion) + 1n), updatedAt: "2026-12-21T10:00:00.000001+09:00", ...extra };
}
export const putCalls = fx => fx.calls.filter(c => c.method === "PUT" && c.url.endsWith("/change/reason"));
export const getCalls = fx => fx.calls.filter(c => c.method === "GET" && /\/work-assignments\/\d+\/change$/.test(c.url));
export const meCalls = fx => fx.calls.filter(c => c.url === ME_URL);
export const flow = fx => fx.calls.filter(c => c.url === ME_URL || c.url === CSRF_URL || c.url.includes("/work-assignments/"))
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.method + (c.url.endsWith("/reason") ? " reason" : " change"));
export const bodyOf = call => JSON.parse(call.init.body);
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
