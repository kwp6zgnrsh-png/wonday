import { earlyEndMicros, localEarlyEndAt } from "./farmEarlyEndTime";
import type { EmployerSchedule } from "../api/farmEmployerJobApi";

export type ScheduleValues = Readonly<{ workDate: string; plannedStartAt: string; plannedEndAt: string; breakStartAt: string | null; breakEndAt: string | null }>;
export type ScheduleUpdateBody = ScheduleValues & Readonly<{ expectedTermsVersion: number }>;
export type ScheduleSnapshot = Readonly<{ postingId: number; timeZone: string | null; asOf: string; schedule: EmployerSchedule }>;
export type ScheduleUpdateResult = ScheduleValues & Readonly<{ jobPostingId: number; workScheduleId: number; status: EmployerSchedule["status"]; termsVersion: number }>;
export const scheduleFields = ["workDate", "plannedStartAt", "plannedEndAt", "breakStartAt", "breakEndAt"] as const;
// 서버 조회 기준은 Instant의 최대 나노초 정밀도를 유지한다. 브라우저 현재 시각은 사용하지 않는다.
export function scheduleServerNanos(value: string): bigint | null {
  const match = /\.(\d{7,9})(Z|[+-]\d{2}:\d{2})$/.exec(value);
  const micros = earlyEndMicros(match ? value.slice(0, match.index) + "." + match[1].slice(0, 6) + match[2] : value);
  return micros === null ? null : micros * 1000n + BigInt(match ? match[1].slice(6).padEnd(3, "0") : 0);
}
export function localMicros(value: unknown): bigint | null {
  if (typeof value !== "string") return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,6}))?)?$/.exec(value);
  if (!m || +m[1] < 1000 || +m[4] > 23 || +m[5] > 59 || +(m[6] ?? 0) > 59) return null;
  const date = new Date(Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +(m[6] ?? 0)));
  if (date.getUTCFullYear() !== +m[1] || date.getUTCMonth() !== +m[2] - 1 || date.getUTCDate() !== +m[3]) return null;
  return BigInt(date.getTime()) * 1000n + BigInt((m[7] ?? "").padEnd(6, "0"));
}
export function scheduleInstant(value: string, zone: string): bigint {
  if (localMicros(value) === null) throw new Error("날짜·시간 형식을 확인해 주세요.");
  const [date, time] = value.split("T"), [seconds, fraction] = time.split(".");
  let zoned: string;
  try { zoned = localEarlyEndAt(date, seconds, zone); }
  catch { throw new Error("작업지 시간대에서 시각을 하나로 해석할 수 없어요. 날짜·시간을 확인해 주세요."); }
  const result = earlyEndMicros(zoned.slice(0, 19) + (fraction ? "." + fraction : "") + zoned.slice(19));
  if (result === null) throw new Error("작업지 시간대에서 시각을 해석할 수 없어요.");
  return result;
}
export function scheduleDraft(row: EmployerSchedule): ScheduleUpdateBody {
  return { expectedTermsVersion: row.termsVersion, workDate: row.workDate, plannedStartAt: row.plannedStartAt ?? "",
    plannedEndAt: row.plannedEndAt ?? "", breakStartAt: row.breakStartAt, breakEndAt: row.breakEndAt };
}
export function prepareScheduleUpdate(body: ScheduleUpdateBody, zone: string): ScheduleUpdateBody {
  if (!body || !Number.isSafeInteger(body.expectedTermsVersion) || body.expectedTermsVersion < 1 || body.expectedTermsVersion > 2147483647 ||
    typeof body.workDate !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(body.workDate) || !zone) throw new Error("일정과 조건 버전·시간대를 확인해 주세요.");
  if (localMicros(body.plannedStartAt) === null || localMicros(body.plannedEndAt) === null || body.plannedStartAt.slice(0, 10) !== body.workDate) {
    throw new Error("근무일과 시작 날짜를 맞추고 시작·종료 일시를 입력해 주세요.");
  }
  const start = scheduleInstant(body.plannedStartAt, zone), end = scheduleInstant(body.plannedEndAt, zone);
  if (end <= start) throw new Error("종료 일시는 시작 일시 이후여야 해요.");
  if ((body.breakStartAt === null) !== (body.breakEndAt === null)) throw new Error("휴게 시작과 종료를 함께 입력해 주세요.");
  if (body.breakStartAt !== null && body.breakEndAt !== null) {
    const a = scheduleInstant(body.breakStartAt, zone), b = scheduleInstant(body.breakEndAt, zone);
    if (b <= a || a < start || b > end) throw new Error("휴게는 근무 구간 안에서 시작보다 늦게 종료해야 해요.");
  }
  return Object.freeze({ expectedTermsVersion: body.expectedTermsVersion, workDate: body.workDate, plannedStartAt: body.plannedStartAt,
    plannedEndAt: body.plannedEndAt, breakStartAt: body.breakStartAt, breakEndAt: body.breakEndAt });
}
export function sameSchedule(a: Pick<EmployerSchedule, typeof scheduleFields[number]>, b: ScheduleValues): boolean {
  return a.workDate === b.workDate && scheduleFields.slice(1).every(field => {
    const x = a[field], y = b[field];
    return x === null || y === null ? x === y : localMicros(x) !== null && localMicros(x) === localMicros(y);
  });
}
// 화면 표시용 시작 판정은 확정 인원 등 쓰기 차단 사유의 우선순위와 분리한다.
export function scheduleHasStarted(snapshot: Pick<ScheduleSnapshot, "schedule" | "timeZone" | "asOf">): boolean {
  try {
    const now = scheduleServerNanos(snapshot.asOf);
    return now !== null && !!snapshot.timeZone && !!snapshot.schedule.plannedStartAt &&
      scheduleInstant(snapshot.schedule.plannedStartAt, snapshot.timeZone) * 1000n <= now;
  } catch { return false; }
}
export function scheduleEditBlocked(snapshot: ScheduleSnapshot): string | null {
  const row = snapshot.schedule;
  if (row.status === "REMOVED") return "모집 취소된 일정은 수정할 수 없어요.";
  if (row.confirmedCount > 0) return "확정 근무가 남아 있어 날짜·시간을 수정할 수 없어요.";
  try {
    const now = scheduleServerNanos(snapshot.asOf);
    if (now === null || !snapshot.timeZone || !row.plannedStartAt) throw new Error();
    if (scheduleInstant(row.plannedStartAt, snapshot.timeZone) * 1000n <= now) return "서버 조회 기준 이미 시작한 일정은 수정할 수 없어요.";
  } catch { return "기존 시작 시각·작업지 시간대를 확인해야 수정할 수 있어요."; }
  return null;
}
