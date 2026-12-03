import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { FarmEmployerJobError, getEmployerPostings } from "./farmEmployerJobApi";
import { localMicros, prepareScheduleUpdate, sameSchedule } from "../model/farmScheduleUpdateModel";
import type { ScheduleSnapshot, ScheduleUpdateBody, ScheduleUpdateResult } from "../model/farmScheduleUpdateModel";

export class FarmScheduleUpdateError extends Error {
  readonly status: number | null; readonly code: string | null; readonly field: string | null;
  readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, field: string | null = null,
    outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmScheduleUpdateError"; this.status = status; this.code = code; this.field = field;
    this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const id = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const messages: Record<string, string> = {
  SCHEDULE_VERSION_CONFLICT: "조건 버전이 변경됐어요. 최신 일정과 작성 내용을 비교한 뒤 다시 저장해 주세요.",
  SCHEDULE_UPDATE_CONFLICT: "다른 작업과 저장이 충돌했어요. 최신 일정과 작성 내용을 비교해 주세요.",
  SCHEDULE_ALREADY_CONFIRMED: "확정 근무가 남아 있어 일정을 수정할 수 없어요.",
  SCHEDULE_NOT_EDITABLE: "모집 취소된 일정은 수정할 수 없어요.",
  WORK_ALREADY_STARTED: "서버 기준 이미 시작한 일정은 수정할 수 없어요.",
  SCHEDULE_START_NOT_FUTURE: "변경 후 시작 시각은 서버 현재보다 미래여야 해요.",
  SCHEDULE_START_TIME_UNAVAILABLE: "기존 일정의 시작 시각을 확인할 수 없어요.",
  TIME_ZONE_UNAVAILABLE: "공고의 작업지 시간대를 확인해야 해요.",
  DUPLICATE_WORK_DATE: "같은 공고의 다른 일정과 근무일이 겹쳐요.",
  INVALID_WORK_TIME: "근무일·시작·종료 일시를 확인해 주세요.",
  INVALID_BREAK_TIME: "휴게 시작·종료를 근무 구간 안에 함께 입력해 주세요.",
  INVALID_LOCAL_TIME: "작업지 시간대에서 해석 가능한 날짜·시간을 입력해 주세요.",
  SCHEDULE_VERSION_EXHAUSTED: "조건 버전을 더 변경할 수 없어요. 담당자에게 문의해 주세요.",
};
export async function requireScheduleEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER") throw new FarmScheduleUpdateError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, null, false, true);
}
export async function getScheduleForUpdate(memberId: number, postingId: number, scheduleId: number, signal?: AbortSignal): Promise<ScheduleSnapshot> {
  if (![memberId, postingId, scheduleId].every(id)) throw new FarmScheduleUpdateError("일정 번호를 확인해 주세요.", 400);
  try {
    const data = await getEmployerPostings(memberId, signal);
    const posting = data.jobPostings.find(row => row.jobPostingId === postingId), schedule = posting?.schedules.find(row => row.workScheduleId === scheduleId);
    if (!posting || !schedule) throw new FarmScheduleUpdateError("본인 공고의 해당 일정을 찾을 수 없어요.", 404, "WORK_SCHEDULE_NOT_FOUND");
    return { postingId, timeZone: posting.timeZone, asOf: data.asOf, schedule };
  } catch (error) {
    if (error instanceof FarmScheduleUpdateError) throw error;
    throw new FarmScheduleUpdateError(error instanceof FarmEmployerJobError ? error.message : "최신 일정을 확인하지 못했어요.",
      error instanceof FarmEmployerJobError ? error.status : null, null, null, false, error instanceof FarmEmployerJobError && error.sessionChanged);
  }
}
export async function updateFarmSchedule(memberId: number, postingId: number, scheduleId: number, zone: string, input: ScheduleUpdateBody,
  signal?: AbortSignal, onSent?: () => void): Promise<ScheduleUpdateResult> {
  if (![memberId, postingId, scheduleId].every(id)) throw new FarmScheduleUpdateError("일정 번호를 확인해 주세요.", 400);
  let body: ScheduleUpdateBody;
  try { body = prepareScheduleUpdate(input, zone); } catch (error) { throw new FarmScheduleUpdateError(error instanceof Error ? error.message : "입력값을 확인해 주세요.", 400); }
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000); let sent = false, rejection: number | null = null;
  let rejectionCode: string | null = null, rejectionField: string | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireScheduleEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal), headers = Object.entries(csrf); active();
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) || !headers[0][1].trim() || /[\r\n]/.test(headers[0][1])) throw new FarmScheduleUpdateError("보안 확인 정보를 받지 못했어요. 다시 진행해 주세요.");
    await requireScheduleEmployer(memberId, controller.signal); active(); sent = true; onSent?.();
    const response = await fetch(`/api/farm/job-postings/${postingId}/schedules/${scheduleId}`, {
      method: "PUT", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf }, body: JSON.stringify(body),
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401) throw new FarmScheduleUpdateError("로그인 상태를 다시 확인해 주세요.", 401, null, null, false, true, true);
    let value: unknown = null;
    try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); } catch { /* 받은 HTTP 거절 상태는 유지한다. */ }
    const code = object(value) && typeof value.code === "string" ? value.code : null, field = object(value) && typeof value.field === "string" ? value.field : null;
    if (rejection !== null) { rejectionCode = code; rejectionField = field; }
    if (response.status === 403) {
      let changed = code === "EMPLOYER_ROLE_REQUIRED";
      try { await requireScheduleEmployer(memberId, controller.signal); active(); } catch (error) {
        changed ||= error instanceof FarmScheduleUpdateError && error.sessionChanged || error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
      }
      throw new FarmScheduleUpdateError(changed ? "고용주 로그인 상태를 다시 확인해 주세요." : "보안 확인에서 저장이 거절됐어요. 최신 일정과 초안을 비교한 뒤 다시 저장해 주세요.", 403, code, field, false, changed, true);
    }
    if (rejection !== null) {
      await requireScheduleEmployer(memberId, controller.signal); active();
      throw new FarmScheduleUpdateError(code && messages[code] || "저장이 거절됐어요. 최신 일정과 입력값을 확인해 주세요.", rejection, code, field, false, false, true);
    }
    if (controller.signal.aborted) throw new Error("aborted");
    if (response.status !== 200 || !object(value) || value.jobPostingId !== postingId || value.workScheduleId !== scheduleId ||
      ![body.expectedTermsVersion, body.expectedTermsVersion + 1].includes(Number(value.termsVersion)) || !id(value.termsVersion) || value.termsVersion > 2147483647 ||
      !["OPEN", "PAUSED", "CLOSED"].includes(String(value.status)) || typeof value.workDate !== "string" ||
      localMicros(value.plannedStartAt) === null || localMicros(value.plannedEndAt) === null ||
      !sameSchedule(value as unknown as ScheduleUpdateResult, body)) throw new FarmScheduleUpdateError("저장 결과를 확인하지 못했어요. 최신 일정으로 반영 여부를 확인해 주세요.", response.status, null, null, true);
    const result: ScheduleUpdateResult = Object.freeze({ jobPostingId: postingId, workScheduleId: scheduleId, workDate: value.workDate,
      plannedStartAt: value.plannedStartAt as string, plannedEndAt: value.plannedEndAt as string, breakStartAt: value.breakStartAt as string | null,
      breakEndAt: value.breakEndAt as string | null, termsVersion: value.termsVersion as number, status: value.status as ScheduleUpdateResult["status"] });
    await requireScheduleEmployer(memberId, controller.signal); active(); return result;
  } catch (error) {
    // 받은 거절 상태·코드·필드는 본문 읽기나 후속 세션 확인 실패로 지우지 않는다.
    if (rejection !== null) {
      const known = error instanceof FarmScheduleUpdateError ? error : null;
      const code = rejectionCode ?? known?.code ?? null, field = rejectionField ?? known?.field ?? null;
      const changed = known?.sessionChanged ?? (error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
      // 내부의 거절 정보는 보존하되 계정 변경 화면에는 이전 회원의 충돌 안내를 노출하지 않는다.
      const message = changed ? "로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요."
        : known?.status === rejection ? known.message : code && messages[code] || "저장이 거절됐어요. 최신 일정과 입력값을 확인해 주세요.";
      throw new FarmScheduleUpdateError(message, rejection, code, field, false, changed, sent);
    }
    if (error instanceof FarmScheduleUpdateError) throw new FarmScheduleUpdateError(error.message, rejection ?? error.status, error.code, error.field,
      error.outcomeUnknown || sent && rejection === null, error.sessionChanged, sent);
    throw new FarmScheduleUpdateError(sent ? "저장 결과가 미확정이에요. 최신 일정으로 확인해 주세요." : "로그인·보안 확인을 완료하지 못했어요. 수정 요청은 전송되지 않았어요.",
      rejection ?? (error instanceof FarmAuthError ? error.status : null), null, null, sent && rejection === null,
      error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0), sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
