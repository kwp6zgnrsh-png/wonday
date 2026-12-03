import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { FarmEmployerJobError, getEmployerPostings } from "./farmEmployerJobApi";
import type { EmployerPosting, EmployerSchedule } from "./farmEmployerJobApi";
import { earlyEndMicros } from "../model/farmEarlyEndTime";

export type ScheduleCancellationRequest = Readonly<{ postingId: number; scheduleId: number; expectedTermsVersion: number }>;
export type ScheduleCancellationReceipt = Readonly<{ jobPostingId: number; workScheduleId: number; workDate: string;
  status: "REMOVED"; termsVersion: number; cancelledAt: string | null }>;
export type ScheduleCancellationPreview = Readonly<{ posting: EmployerPosting; schedule: EmployerSchedule; asOf: string }>;
export class FarmScheduleCancellationError extends Error {
  readonly status: number | null; readonly code: string | null;
  readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null,
    outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmScheduleCancellationError"; this.status = status; this.code = code;
    this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const id = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
const version = (value: unknown): value is number => id(value) && value <= 2147483647;
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const day = (value: unknown): value is string => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) &&
  Number.isFinite(Date.parse(value + "T00:00:00Z")) && new Date(value + "T00:00:00Z").toISOString().slice(0, 10) === value;
export const scheduleCancellationMessages: Record<string, string> = {
  SCHEDULE_VERSION_CONFLICT: "조건이 변경됐어요. 최신 일정을 다시 확인한 뒤 모집 취소를 확정해 주세요.",
  SCHEDULE_ALREADY_CONFIRMED: "확정 근무가 남아 있어 모집을 취소할 수 없어요. 최신 지원자·약정을 확인해 주세요.",
  SCHEDULE_ALREADY_STARTED: "서버 기준 예정 시작 시각이 되어 모집을 취소할 수 없어요.",
  SCHEDULE_NOT_CANCELLABLE: "현재 상태에서는 모집을 취소할 수 없어요. 최신 일정을 확인해 주세요.",
  TIME_ZONE_UNAVAILABLE: "작업지 시간대를 확인해야 해요.",
  SCHEDULE_START_TIME_UNAVAILABLE: "일정 시작 시각을 확인해야 해요.",
  JOB_POSTING_NOT_FOUND: "본인 공고를 찾을 수 없어요.",
  WORK_SCHEDULE_NOT_FOUND: "해당 공고의 일정을 찾을 수 없어요.",
};
export function prepareScheduleCancellation(input: ScheduleCancellationRequest): ScheduleCancellationRequest {
  if (!input || !id(input.postingId) || !id(input.scheduleId) || !version(input.expectedTermsVersion))
    throw new FarmScheduleCancellationError("공고·일정 번호와 조건 버전을 확인해 주세요.", 400, "INVALID_REQUEST");
  return Object.freeze({ postingId: input.postingId, scheduleId: input.scheduleId, expectedTermsVersion: input.expectedTermsVersion });
}
export async function requireScheduleCancelEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER")
    throw new FarmScheduleCancellationError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, false, true);
}
export async function getScheduleCancellationPreview(memberId: number, postingId: number, scheduleId: number,
  signal?: AbortSignal): Promise<ScheduleCancellationPreview> {
  if (![memberId, postingId, scheduleId].every(id)) throw new FarmScheduleCancellationError("공고·일정 번호를 확인해 주세요.", 400);
  try {
    const data = await getEmployerPostings(memberId, signal), posting = data.jobPostings.find(row => row.jobPostingId === postingId);
    if (!posting) throw new FarmScheduleCancellationError(scheduleCancellationMessages.JOB_POSTING_NOT_FOUND, 404, "JOB_POSTING_NOT_FOUND");
    const schedule = posting.schedules.find(row => row.workScheduleId === scheduleId);
    if (!schedule) throw new FarmScheduleCancellationError(scheduleCancellationMessages.WORK_SCHEDULE_NOT_FOUND, 404, "WORK_SCHEDULE_NOT_FOUND");
    return { posting, schedule, asOf: data.asOf };
  } catch (error) {
    if (error instanceof FarmScheduleCancellationError) throw error;
    throw new FarmScheduleCancellationError(error instanceof Error ? error.message : "최신 일정을 확인하지 못했어요.",
      error instanceof FarmEmployerJobError ? error.status : null, null, false,
      error instanceof FarmEmployerJobError && error.sessionChanged);
  }
}
function receipt(value: unknown, request: ScheduleCancellationRequest): ScheduleCancellationReceipt {
  // REMOVED는 버전 검사보다 먼저 반환된다. 다른 세션이 더 최신 버전에서 취소했을 수도 있다.
  if (!object(value) || value.jobPostingId !== request.postingId || value.workScheduleId !== request.scheduleId ||
    !day(value.workDate) || value.status !== "REMOVED" || !version(value.termsVersion) || value.termsVersion < request.expectedTermsVersion ||
    !(value.cancelledAt === null || typeof value.cancelledAt === "string" && /(?:Z|\+00:00)$/.test(value.cancelledAt) &&
      earlyEndMicros(value.cancelledAt) !== null))
    throw new FarmScheduleCancellationError("모집 취소 결과를 확인하지 못했어요. 최신 일정 또는 같은 요청으로 확인해 주세요.", 200, null, true);
  return Object.freeze({ jobPostingId: request.postingId, workScheduleId: request.scheduleId, workDate: value.workDate,
    status: "REMOVED", termsVersion: value.termsVersion, cancelledAt: value.cancelledAt as string | null });
}
export async function cancelFarmSchedule(memberId: number, input: ScheduleCancellationRequest, signal?: AbortSignal,
  onSent?: () => void): Promise<ScheduleCancellationReceipt> {
  const request = prepareScheduleCancellation(input);
  if (!id(memberId)) throw new FarmScheduleCancellationError("고용주 로그인을 확인해 주세요.", 401, null, false, true);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, rejection: number | null = null, code: string | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireScheduleCancelEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal), headers = Object.entries(csrf); active();
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) ||
      !headers[0][1].trim() || /[\r\n]/.test(headers[0][1]))
      throw new FarmScheduleCancellationError("보안 확인 정보를 받지 못했어요. 최신 일정을 확인한 뒤 다시 진행해 주세요.");
    await requireScheduleCancelEmployer(memberId, controller.signal); active(); sent = true; onSent?.();
    const response = await fetch("/api/farm/job-postings/" + request.postingId + "/schedules/" + request.scheduleId + "/cancel", {
      method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf },
      body: JSON.stringify({ expectedTermsVersion: request.expectedTermsVersion }),
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401) throw new FarmScheduleCancellationError("로그인 상태를 확인해 주세요.", 401, null, false, true, sent);
    let value: unknown = null;
    try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); }
    catch { /* 수신한 거절 상태는 본문 읽기 실패·시간 초과 뒤에도 유지한다. */ }
    code = object(value) && typeof value.code === "string" ? value.code : null;
    if (rejection !== null) {
      let sessionChanged = rejection === 401 || code === "EMPLOYER_ROLE_REQUIRED";
      try { await requireScheduleCancelEmployer(memberId, controller.signal); active(); }
      catch (error) {
        sessionChanged ||= error instanceof FarmScheduleCancellationError && error.sessionChanged ||
          error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
      }
      throw new FarmScheduleCancellationError(sessionChanged ? "로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요."
        : rejection === 403 ? "보안 확인에서 거절됐어요. 최신 일정을 다시 확인하고 모집 취소를 확정해 주세요."
          : code && scheduleCancellationMessages[code] || "모집 취소가 거절됐어요. 최신 일정을 확인해 주세요.", rejection, code, false, sessionChanged, sent);
    }
    active();
    if (response.status !== 200) throw new FarmScheduleCancellationError("모집 취소 결과가 미확정이에요. 최신 일정 또는 같은 요청으로 확인해 주세요.", response.status, null, true);
    const result = receipt(value, request);
    await requireScheduleCancelEmployer(memberId, controller.signal); active(); return result;
  } catch (error) {
    const known = error instanceof FarmScheduleCancellationError ? error : null;
    const sessionChanged = known?.sessionChanged ?? (error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
    throw new FarmScheduleCancellationError(known?.message ?? (sent ? "모집 취소 결과가 미확정이에요. 최신 일정 또는 같은 요청으로 확인해 주세요."
      : "로그인·보안 확인을 완료하지 못했어요. 모집 취소 요청은 전송되지 않았어요."),
    rejection ?? known?.status ?? (error instanceof FarmAuthError ? error.status : null), code ?? known?.code ?? null,
    rejection === null && (sent || !!known?.outcomeUnknown), sessionChanged, sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
