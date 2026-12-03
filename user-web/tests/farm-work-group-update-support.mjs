// 기존 공고 작업군 수정(farm-work-group-update) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-03). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/docs/farm-work-group-update-api.md와 farm-api WorkGroupUpdateService·응답 DTO(소스 판독)를 따른다.
import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";
export { MINE_URL };
export const ME_URL = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", UPDATE_TIMEOUT = 20000;
export const POSTING = 1, DATE = "2026-12-20", DATE2 = "2026-12-21", DATE3 = "2026-12-22";
export const AS_OF = "2026-12-10T00:00:00.123456789Z";
export const FROM = "OPEN_FIELD_HARVEST", TO = "FACILITY_HARVEST", TO2 = "OPEN_FIELD_TRANSPLANTING";
export const PUT_URL = (p = POSTING) => `/api/farm/job-postings/${p}/work-group`;
export const s1 = (extra = {}) => empSchedule(11, DATE, { termsVersion: 3, ...extra });
export const s2 = (extra = {}) => empSchedule(12, DATE2, { termsVersion: 1, ...extra });
export const removed = (extra = {}) => empSchedule(13, DATE3, { termsVersion: 5, status: "REMOVED", recruiting: false, ...extra });
// 서버 응답 순서와 무관하게 정렬되는지 보려고 일부러 섞어 둔다.
export const posting = (extra = {}) => empPosting(POSTING, { title: "[가상] 사과 수확", workGroupId: FROM, schedules: [removed(), s2(), s1()], ...extra });
export const mine = (p = posting(), asOf = AS_OF) => mineBody([p], {}, asOf);
export const snapshot = (p = posting(), asOf = AS_OF) => ({ posting: p, asOf });
export const VERSIONS = [{ workScheduleId: 11, termsVersion: 3 }, { workScheduleId: 12, termsVersion: 1 }, { workScheduleId: 13, termsVersion: 5 }];
export const body = (group = TO, versions = VERSIONS) => ({ workGroupId: group, expectedSchedules: versions });
export const receipt = (extra = {}) => ({ jobPostingId: POSTING, workGroupId: TO, changed: true, schedules: [
  { workScheduleId: 11, termsVersion: 4, changed: true }, { workScheduleId: 12, termsVersion: 2, changed: true }, { workScheduleId: 13, termsVersion: 5, changed: false }], ...extra });
export const noop = (group = FROM) => ({ jobPostingId: POSTING, workGroupId: group, changed: false, schedules: VERSIONS.map(v => ({ ...v, changed: false })) });
// 저장이 반영된 뒤의 공고
export const saved = (group = TO, bump = 1) => posting({ workGroupId: group, schedules: [removed(), s2({ termsVersion: 1 + bump }), s1({ termsVersion: 3 + bump })] });
export const putCalls = fx => fx.calls.filter(c => c.method === "PUT");
export const bodyOf = call => JSON.parse(call.init.body);
export const flow = fx => fx.calls.filter(c => [ME_URL, CSRF_URL, MINE_URL].includes(c.url) || c.method === "PUT")
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url === MINE_URL ? "mine" : "PUT");
