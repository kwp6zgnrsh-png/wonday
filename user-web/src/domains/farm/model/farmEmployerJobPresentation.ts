import { workGroupName } from "./farmJobPresentation";
import type { EmployerPosting } from "../api/farmEmployerJobApi";
import type { FarmJob } from "../components/FarmDiscovery";
import { timeRange } from "./farmJobPresentation";

export function employerPostingCard(p: EmployerPosting, employerId: string): FarmJob {
  const times = new Set(p.schedules.map(x => x.plannedStartAt && x.plannedEndAt ? timeRange(x.plannedStartAt, x.plannedEndAt, x.workDate) : "시각 확인 필요"));
  const breaks = new Set(p.schedules.map(x => x.breakStartAt && x.breakEndAt ? timeRange(x.breakStartAt, x.breakEndAt, x.workDate) : "휴게 없음"));
  return { id: p.jobPostingId, employerId, serverPosting: true, serverEmployerPosting: true,
    title: p.title, crop: p.cropName || p.cropCode, type: p.workTypeName || p.workTypeCode || workGroupName(p.workGroupId),
    place: p.workLocation, description: p.description, wage: p.dailyWage, count: p.headcount,
    dates: p.schedules.map(x => x.workDate), start: "", end: "", rest: breaks.size === 1 ? [...breaks][0] : "날짜별 일정 확인",
    scheduleSummary: times.size === 1 ? [...times][0] : "날짜별 일정 확인", workGroupId: p.workGroupId,
    applicantCount: p.applicantCount, pendingCount: p.pendingCount,
    workplacePin: p.latitude !== null && p.longitude !== null ? { latitude: p.latitude, longitude: p.longitude } : undefined };
}
