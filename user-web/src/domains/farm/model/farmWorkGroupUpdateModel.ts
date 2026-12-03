import { postingWorkGroups } from "./farmJobCreateModel";
import type { EmployerPosting } from "../api/farmEmployerJobApi";
import { scheduleEditBlocked } from "./farmScheduleUpdateModel";

export type WorkGroupSnapshot = Readonly<{ posting: EmployerPosting; asOf: string }>;
export type WorkGroupBody = Readonly<{ workGroupId: string; expectedSchedules: readonly Readonly<{ workScheduleId: number; termsVersion: number }>[] }>;
export type WorkGroupResult = Readonly<{ jobPostingId: number; workGroupId: string; changed: boolean;
  schedules: readonly Readonly<{ workScheduleId: number; termsVersion: number; changed: boolean }>[] }>;
export const validWorkGroup = (value: unknown): value is string => typeof value === "string" && postingWorkGroups.some(([code]) => code === value);
export const validPostingId = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
export function prepareWorkGroup(snapshot: WorkGroupSnapshot, group: string): WorkGroupBody {
  if (!validPostingId(snapshot.posting.jobPostingId) || !validWorkGroup(group) || !snapshot.posting.schedules.length) throw new Error("공고와 작업군·전체 일정을 확인해 주세요.");
  const rows = [...snapshot.posting.schedules].sort((a, b) => a.workScheduleId - b.workScheduleId);
  if (new Set(rows.map(row => row.workScheduleId)).size !== rows.length || rows.some(row =>
    !validPostingId(row.workScheduleId) || !Number.isInteger(row.termsVersion) || row.termsVersion < 1 || row.termsVersion > 2147483647)) throw new Error("전체 일정의 조건 버전을 확인해 주세요.");
  return Object.freeze({ workGroupId: group, expectedSchedules: Object.freeze(rows.map(row =>
    Object.freeze({ workScheduleId: row.workScheduleId, termsVersion: row.termsVersion }))) });
}
export function sameWorkGroupVersions(a: WorkGroupSnapshot, b: WorkGroupSnapshot) {
  const rows = b.posting.schedules;
  return a.posting.jobPostingId === b.posting.jobPostingId && a.posting.schedules.length === rows.length &&
    a.posting.schedules.every(row => rows.some(other => row.workScheduleId === other.workScheduleId && row.termsVersion === other.termsVersion));
}
export function workGroupBlocked(snapshot: WorkGroupSnapshot): string | null {
  const posting = snapshot.posting, targets = posting.schedules.filter(row => row.status !== "REMOVED");
  if (posting.schedules.some(row => row.confirmedCount > 0)) return "확정 근무가 남아 있어 작업군을 변경할 수 없어요.";
  if (!targets.length) return "변경할 모집 일정이 없어요.";
  for (const schedule of targets) {
    const reason = scheduleEditBlocked({ postingId: posting.jobPostingId, timeZone: posting.timeZone, asOf: snapshot.asOf, schedule });
    if (reason) return reason;
    if (schedule.termsVersion === 2147483647) return "조건 버전을 더 변경할 수 없어요. 담당자에게 문의해 주세요.";
  }
  return null;
}
