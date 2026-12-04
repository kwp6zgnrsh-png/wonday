import type { ScheduleCancellationPreview, ScheduleCancellationReceipt } from "../api/farmScheduleCancellationApi";
import { earlyEndMicros } from "./farmEarlyEndTime";
import { scheduleInstant, scheduleServerNanos } from "./farmScheduleUpdateModel";

export function scheduleCancellationBlocked(preview: ScheduleCancellationPreview): string | null {
  const row = preview.schedule;
  if (row.status === "REMOVED") return "이미 모집 취소된 날짜예요.";
  if (row.confirmedCount > 0) return "확정 근무가 남아 있어 모집을 취소할 수 없어요.";
  try {
    const now = scheduleServerNanos(preview.asOf);
    if (now === null || !preview.posting.timeZone || !row.plannedStartAt) throw new Error();
    if (scheduleInstant(row.plannedStartAt, preview.posting.timeZone) * 1000n <= now)
      return "서버 조회 기준 이미 시작한 날짜는 모집을 취소할 수 없어요.";
  } catch { return "시작 시각과 작업지 시간대를 확인한 뒤 모집을 취소해 주세요."; }
  return null;
}
export function sameScheduleCancellation(a: ScheduleCancellationReceipt, b: ScheduleCancellationReceipt): boolean {
  return a.jobPostingId === b.jobPostingId && a.workScheduleId === b.workScheduleId && a.workDate === b.workDate &&
    a.termsVersion === b.termsVersion && (a.cancelledAt === null || b.cancelledAt === null
      ? a.cancelledAt === b.cancelledAt : earlyEndMicros(a.cancelledAt) === earlyEndMicros(b.cancelledAt));
}

export function scheduleCancellationGuidance(preview: ScheduleCancellationPreview, state?: {
  unresolved?: boolean; result?: ScheduleCancellationReceipt | null; observedRemoved?: boolean;
}): { canStart: boolean; notice: string } {
  const blocked = scheduleCancellationBlocked(preview);
  if (preview.schedule.status === "REMOVED") return { canStart: false, notice: "현재 모집 취소 상태입니다. 최초 요청의 성공 여부와 별도로 최신 상태를 확인했어요." };
  if (state?.result) return { canStart: false, notice: "이전에 확인한 모집 취소 결과를 보존했어요. 새 취소 대신 기존 결과를 다시 확인할 수 있어요." };
  if (state?.unresolved) return { canStart: false, notice: "아직 모집 취소 상태가 아니에요. " + (blocked ? blocked + " " : "") +
    "최초 요청의 결과는 미확정이므로 같은 요청으로 모집 취소 결과를 확인해 주세요." };
  if (state?.observedRemoved) return { canStart: false, notice: "이전에 모집 취소 상태를 확인한 날짜예요. 최신 상태와 기존 기록을 다시 확인해 주세요." };
  if (blocked) return { canStart: false, notice: "최신 일정을 확인했어요. " + blocked };
  return { canStart: true, notice: "최신 일정을 확인했어요. 모집 취소가 가능한 상태예요. 새 요청은 확인창에서 직접 확정해야 해요." };
}
