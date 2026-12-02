import type { FarmJob } from "../components/FarmDiscovery";
import type { FarmPosting, FarmPostingDetail, FarmPostingSchedule } from "../api/farmJobApi";

const groupNames: Record<string, string> = {
  OPEN_FIELD_HARVEST: "노지 수확", OPEN_FIELD_TRANSPLANTING: "노지 정식",
  OPEN_FIELD_PESTICIDE_SPRAYING: "노지 농약 살포", FACILITY_HARVEST: "시설 수확",
  FACILITY_TRANSPLANTING: "시설 정식", FACILITY_PESTICIDE_SPRAYING: "시설 농약 살포",
};
export function workGroupName(value: string | null) { return value ? groupNames[value] ?? value : "미등록"; }
export function recruitingDates(posting: FarmPosting) {
  // 정원 충족·본인 지원 여부로 목록 공고를 숨기지 않는다.
  return posting.recruitingWorkDates;
}
export function postingCard(posting: FarmPosting): FarmJob {
  return {
    id: posting.jobPostingId, title: posting.title, crop: posting.cropName || posting.cropCode,
    type: posting.workTypeName || posting.workTypeCode || workGroupName(posting.workGroupId), place: posting.workLocation,
    workplacePin: posting.latitude !== null && posting.longitude !== null
      ? { latitude: posting.latitude, longitude: posting.longitude } : undefined,
    wage: posting.dailyWage, count: posting.headcount, dates: recruitingDates(posting),
    start: "", end: "", rest: "", description: "", serverPosting: true, workGroupId: posting.workGroupId,
  };
}
function relativeTime(value: string, workDate: string) {
  // 현지 일시의 날짜 부분만 UTC 자정으로 비교해 브라우저 시간대·서머타임에 영향받지 않는다.
  const days = (Date.parse(value.slice(0, 10) + "T00:00:00Z") - Date.parse(workDate + "T00:00:00Z")) / 86_400_000;
  const prefix = days === 0 ? "" : days === 1 ? "다음 날 " : days > 1 ? days + "일 뒤 " : value.slice(0, 10) + " ";
  return prefix + value.slice(11, 16);
}
export function timeRange(start: string, end: string, workDate = start.slice(0, 10)) {
  return relativeTime(start, workDate) + "–" + relativeTime(end, workDate);
}
export function breakTime(schedule: FarmPostingSchedule) {
  return schedule.breakStartAt && schedule.breakEndAt
    ? timeRange(schedule.breakStartAt, schedule.breakEndAt, schedule.workDate) : "휴게 없음";
}
export function detailCard(posting: FarmPostingDetail): FarmJob {
  // 표시값에 근무일 대비 날짜 차이가 포함되므로 같은 시각의 당일·다일 근무를 합치지 않는다.
  const times = new Set(posting.schedules.map(row => timeRange(row.plannedStartAt, row.plannedEndAt, row.workDate)));
  const breaks = new Set(posting.schedules.map(breakTime));
  return {
    ...postingCard({ ...posting, recruitingWorkDates: posting.schedules.map(row => row.workDate), recruitingSchedules: [] }),
    description: posting.description,
    scheduleSummary: times.size === 1 ? [...times][0] : "날짜별 일정 확인",
    rest: breaks.size === 1 ? [...breaks][0] : "날짜별 일정 확인",
  };
}
const reasons: Record<string, string> = {
  RECRUITMENT_PAUSED: "모집 일시중단", RECRUITMENT_CLOSED: "모집 마감", RECRUITMENT_CANCELLED: "모집 취소",
  CAPACITY_FULL: "정원 충족", ALREADY_APPLIED: "이미 지원한 날짜", ALREADY_CONFIRMED: "이미 확정된 날짜",
  SCHEDULE_STARTED: "근무 시작", TIME_ZONE_UNAVAILABLE: "시간대 확인 필요",
  SCHEDULE_START_TIME_UNAVAILABLE: "시작 시간 확인 필요",
};
export function unavailableMessage(reason: string | null) {
  return reason ? reasons[reason] ?? "현재 지원할 수 없어요." : "현재 지원할 수 없어요.";
}
export function recruitmentName(status: FarmPostingSchedule["status"]) {
  return { OPEN: "모집 중", PAUSED: "일시중단", CLOSED: "마감", REMOVED: "모집 취소" }[status];
}
