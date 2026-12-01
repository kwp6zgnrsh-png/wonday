// farm-employer-jobs 단위 테스트 공용 픽스처(검증자 작성, 2026-12-01). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 응답이며 실제 서버·DB 응답을 녹화한 것이 아니다. 계약은 farm-api MyJobPostingsResponse(소스)와
// user-web/docs/farm-employer-jobs-api.md를 따른다. 기본값은 프런트 응답 검증의 관계 규칙을 만족하도록 만든다.
export const MINE_URL = "/api/farm/job-postings/mine";
export const AS_OF = "2026-12-10T00:00:00Z";

export function empSchedule(id, workDate, extra = {}) {
  const confirmedCount = extra.confirmedCount ?? 0;
  return {
    workScheduleId: id, workDate, plannedStartAt: workDate + "T08:00:00", plannedEndAt: workDate + "T17:00:00",
    breakStartAt: workDate + "T12:00:00", breakEndAt: workDate + "T13:00:00", status: "OPEN", termsVersion: 1,
    applicantCount: 0, pendingCount: 0, confirmedCount, remainingSlots: Math.max(3 - confirmedCount, 0), recruiting: true, ...extra,
  };
}

// 공고 n, 일정 n*10+1(2026-12-20), n*10+2(2026-12-21). 공고 인원 기본값은 날짜별 최댓값(같은 사람이 여러 날짜에 지원한 경우와 같음).
export function empPosting(n, extra = {}) {
  const schedules = extra.schedules ?? [empSchedule(n * 10 + 1, "2026-12-20"), empSchedule(n * 10 + 2, "2026-12-21")];
  const max = key => schedules.reduce((m, s) => Math.max(m, s[key]), 0);
  return {
    jobPostingId: n, title: `[가상] 고용주 공고 ${n}`, description: "가상 작업 설명 " + n,
    cropCode: "FC03030100030103", cropName: "가상 작목", workTypeCode: "0003", workTypeName: "가상 작업",
    workLocation: "경기도 이천시 가상 농장 " + n, timeZone: "Asia/Seoul", headcount: 3, dailyWage: 120000 + n,
    latitude: 37.28, longitude: 127.44, workGroupId: "OPEN_FIELD_HARVEST",
    applicantCount: max("applicantCount"), pendingCount: max("pendingCount"), recruiting: schedules.some(s => s.recruiting),
    ...extra, schedules,
  };
}

export function mineBody(postings, summary = {}, asOf = AS_OF) {
  const max = key => postings.reduce((m, p) => Math.max(m, p[key]), 0);
  return {
    jobPostings: postings,
    summary: { postingCount: postings.length, recruitingPostingCount: postings.filter(p => p.recruiting).length,
      applicantCount: max("applicantCount"), pendingCount: max("pendingCount"), ...summary },
    asOf,
  };
}
export const emptyMine = () => mineBody([]);
export const mineCalls = fx => fx.calls.filter(c => c.url === MINE_URL);
