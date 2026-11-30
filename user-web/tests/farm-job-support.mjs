// farm-job-list 단위 테스트 공용 픽스처. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 모든 값은 가상 공고 응답이며 실제 서버·DB 응답을 녹화한 것이 아니다. 계약은 farm-api의
// WorkerJobPostingsResponse·WorkerJobPostingResponse(소스) 및 user-web/docs/farm-job-list-api.md를 따른다.
import { WORKER, json } from "./farm-login-support.mjs";

export const LIST_URL = (page = 0, size = 20) => `/api/farm/job-postings?page=${page}&size=${size}`;
export const DETAIL_URL = id => `/api/farm/job-postings/${id}`;
export const ME_URL = "/api/farm/auth/me";

export function recruitingSchedule(id, workDate, extra = {}) {
  return { workScheduleId: id, workDate, confirmedCount: 0, remainingSlots: 3, canApply: true, unavailableReason: null, ...extra };
}

// 목록 항목: 공고 ID n, 일정 ID n*10+1, n*10+2
export function posting(n, extra = {}) {
  return {
    jobPostingId: n, title: `[가상] 공고 ${n}`, workLocation: "경기도 이천시 가상 농장 " + n,
    cropCode: "FC03030100030103", cropName: "가상 작목", workTypeCode: "0003", workTypeName: "가상 작업",
    headcount: 3, dailyWage: 120000 + n, recruitingWorkDates: ["2026-12-07", "2026-12-09"],
    recruitingSchedules: [recruitingSchedule(n * 10 + 1, "2026-12-07"), recruitingSchedule(n * 10 + 2, "2026-12-09")],
    latitude: 37.28, longitude: 127.44, workGroupId: "OPEN_FIELD_HARVEST", ...extra,
  };
}
export const page = (items, { page: p = 0, size = 20, hasNext = false } = {}) => ({ jobPostings: items, page: p, size, hasNext });
export const range = (from, to) => Array.from({ length: to - from + 1 }, (_, i) => posting(from + i));

export function detailSchedule(id, workDate, extra = {}) {
  return {
    workScheduleId: id, workDate, plannedStartAt: workDate + "T09:00:00", plannedEndAt: workDate + "T17:00:00",
    breakStartAt: workDate + "T12:00:00", breakEndAt: workDate + "T13:00:00", status: "OPEN", termsVersion: 1,
    confirmedCount: 0, remainingSlots: 3, canApply: true, unavailableReason: null, ...extra,
  };
}
// 상세: 7일 뒤 09~17(12~13 휴게), 9일 뒤 10~15(휴게 없음) — demo 준비 데이터와 같은 모양
export function detail(n, extra = {}) {
  const { recruitingWorkDates, recruitingSchedules, ...common } = posting(n);
  void recruitingWorkDates; void recruitingSchedules;
  return {
    ...common, description: "가상 작업 설명 " + n, timeZone: "GMT+9",
    schedules: [
      detailSchedule(n * 10 + 1, "2026-12-07"),
      detailSchedule(n * 10 + 2, "2026-12-09", { plannedStartAt: "2026-12-09T10:00:00", plannedEndAt: "2026-12-09T15:00:00", breakStartAt: null, breakEndAt: null }),
    ],
    ...extra,
  };
}

// 요청 전후 /me를 항상 같은 근로자로 응답한다.
export function meAlways(fx, member = WORKER) { fx.always("GET", ME_URL, () => json(200, member)); return fx; }

// 기록된 호출 중 공고 API만
export const jobCalls = fx => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings"));
export const nonGet = fx => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
