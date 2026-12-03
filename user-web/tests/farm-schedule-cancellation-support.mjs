// 날짜별 모집 취소(farm-schedule-cancellation) 단위 테스트 공용 픽스처(검증자 작성, 2026-12-03). 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 계약은 docs/farm-schedule-cancellation-api.md와 farm-api WorkScheduleCancelService(소스 판독)를 따른다.
import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";
export { MINE_URL };
export const ME_URL = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", CANCEL_TIMEOUT = 20000;
export const POSTING = 1, S1 = 11, S2 = 12, DATE = "2026-12-20", DATE2 = "2026-12-21";
export const AS_OF = "2026-12-10T00:00:00.123456789Z", TITLE = "[가상] 사과 수확";
export const CANCEL_URL = (s = S1, p = POSTING) => `/api/farm/job-postings/${p}/schedules/${s}/cancel`;
export const row = (extra = {}) => empSchedule(S1, DATE, { termsVersion: 3, applicantCount: 2, pendingCount: 2, ...extra });
export const row2 = (extra = {}) => empSchedule(S2, DATE2, { termsVersion: 1, ...extra });
export const gone = (extra = {}) => row({ status: "REMOVED", recruiting: false, ...extra });
export const posting = (rows = [row(), row2()], extra = {}) => empPosting(POSTING, { title: TITLE, schedules: rows, ...extra });
export const mine = (rows, asOf = AS_OF, extra = {}) => mineBody([posting(rows, extra)], {}, asOf);
export const preview = (r = row(), asOf = AS_OF, extra = {}) => { const p = posting([r, row2()], extra); return { posting: p, schedule: r, asOf }; };
export const request = (extra = {}) => ({ postingId: POSTING, scheduleId: S1, expectedTermsVersion: 3, ...extra });
export const receipt = (extra = {}) => ({ jobPostingId: POSTING, workScheduleId: S1, workDate: DATE, status: "REMOVED", termsVersion: 3, cancelledAt: "2026-12-03T00:00:00.123456Z", ...extra });
export const posts = fx => fx.calls.filter(c => c.method === "POST" && c.url.endsWith("/cancel"));
export const flow = fx => fx.calls.map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url === MINE_URL ? "mine" : c.method);
export const RESOLVED_409 = ["SCHEDULE_VERSION_CONFLICT", "SCHEDULE_ALREADY_CONFIRMED", "SCHEDULE_ALREADY_STARTED", "SCHEDULE_NOT_CANCELLABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_START_TIME_UNAVAILABLE"];
