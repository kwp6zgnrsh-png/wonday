// JOB-06 날짜·근무시간·휴게 수정(farm-schedule-update) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-03). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 user-web/docs/farm-schedule-update-api.md, farm-api/docs/job-06-schedule-update-api.md와
// farm-api UpdatedWorkScheduleResponse·WorkScheduleUpdateService(소스 판독)를 따른다. 실제 서버 응답을 녹화한 값이 아니다.
import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";
export { MINE_URL };
export const ME_URL = "/api/farm/auth/me";
export const CSRF_URL = "/api/farm/auth/csrf";
export const UPDATE_TIMEOUT = 20000;
export const POSTING = 1, SCHEDULE = 11, SCHEDULE2 = 12, DATE = "2026-12-20", DATE2 = "2026-12-21";
export const AS_OF = "2026-12-10T00:00:00.123456789Z";
export const PUT_URL = (p = POSTING, s = SCHEDULE) => `/api/farm/job-postings/${p}/schedules/${s}`;
// 기본 일정: 2026-12-20 08:00~17:00, 휴게 12~13시, 버전 3
export const row = (extra = {}) => empSchedule(SCHEDULE, DATE, { termsVersion: 3, ...extra });
export const row2 = (extra = {}) => empSchedule(SCHEDULE2, DATE2, { termsVersion: 1, ...extra });
export const mine = (first = row(), { timeZone = "Asia/Seoul", asOf = AS_OF, second = row2() } = {}) =>
  mineBody([empPosting(POSTING, { title: "[가상] 사과 수확", timeZone, schedules: second ? [first, second] : [first] })], {}, asOf);
export const values = (extra = {}) => ({ workDate: DATE, plannedStartAt: DATE + "T08:00:00", plannedEndAt: DATE + "T17:00:00",
  breakStartAt: DATE + "T12:00:00", breakEndAt: DATE + "T13:00:00", ...extra });
// 자정을 넘는 변경 예시
export const CHANGE = { workDate: DATE, plannedStartAt: DATE + "T22:00:00", plannedEndAt: DATE2 + "T06:00:00", breakStartAt: DATE2 + "T01:00:00", breakEndAt: DATE2 + "T02:00:00" };
export const body = (extra = {}) => ({ expectedTermsVersion: 3, ...CHANGE, ...extra });
export const savedRow = (extra = {}) => row({ ...CHANGE, termsVersion: 4, ...extra });
export const receipt = (extra = {}) => ({ jobPostingId: POSTING, workScheduleId: SCHEDULE, ...CHANGE, status: "OPEN", termsVersion: 4, ...extra });
export const snapshot = (schedule = row(), extra = {}) => ({ postingId: POSTING, timeZone: "Asia/Seoul", asOf: AS_OF, schedule, ...extra });
export const putCalls = fx => fx.calls.filter(c => c.method === "PUT");
export const bodyOf = call => JSON.parse(call.init.body);
export const flow = fx => fx.calls.filter(c => [ME_URL, CSRF_URL, MINE_URL].includes(c.url) || c.method === "PUT")
  .map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url === MINE_URL ? "mine" : "PUT");
