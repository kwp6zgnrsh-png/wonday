import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { earlyEndMicros } from "../model/farmEarlyEndTime";

export type CompletionRequest = Readonly<{
  postingId: number; scheduleId: number; applicationId: number; assignmentId: number; timeZone: string;
}>;
export type CompletionReceipt = Readonly<{ assignmentId: number; completedAt: string }>;
export class FarmWorkCompletionError extends Error {
  readonly status: number | null; readonly code: string | null;
  readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null,
    outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmWorkCompletionError";
    this.status = status; this.code = code; this.outcomeUnknown = outcomeUnknown;
    this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const id = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const unknownMessage = "완료 결과가 아직 확정되지 않았어요. 같은 근무로 완료 결과를 다시 확인해 주세요.";
const messages: Record<string, string> = {
  INVALID_REQUEST: "확정 근무 번호를 확인해 주세요.",
  WORK_ASSIGNMENT_NOT_FOUND: "본인 공고의 확정 근무를 찾을 수 없어요. 최신 상세를 확인해 주세요.",
  WORK_NOT_FINISHED: "약정 종료 시각 전에는 완료할 수 없어요. 서버 기준 종료 시각 이후에 다시 확인해 주세요.",
  WORK_ALREADY_CANCELLED: "취소된 근무는 완료할 수 없어요. 최신 취소 기록을 확인해 주세요.",
  WORK_ALREADY_EARLY_ENDED: "조기 종료된 근무는 정상 완료로 변경할 수 없어요. 최신 기록을 확인해 주세요.",
};
export function prepareCompletion(input: CompletionRequest): CompletionRequest {
  if (!input || ![input.postingId, input.scheduleId, input.applicationId, input.assignmentId].every(id) ||
    typeof input.timeZone !== "string" || !input.timeZone.trim()) {
    throw new FarmWorkCompletionError("확정 근무와 약정 시간대를 확인해 주세요.", 400, "INVALID_REQUEST");
  }
  return Object.freeze({ postingId: input.postingId, scheduleId: input.scheduleId, applicationId: input.applicationId,
    assignmentId: input.assignmentId, timeZone: input.timeZone });
}
export async function requireCompletionEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER") {
    throw new FarmWorkCompletionError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, false, true);
  }
}
export async function completeFarmWork(memberId: number, input: CompletionRequest, signal?: AbortSignal,
  onSent?: () => void): Promise<CompletionReceipt> {
  const request = prepareCompletion(input);
  if (!id(memberId)) throw new FarmWorkCompletionError("고용주 로그인을 확인해 주세요.", 401, null, false, true);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, rejection: number | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireCompletionEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal); active();
    const headers = Object.entries(csrf);
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) ||
      !headers[0][1].trim() || /[\r\n]/.test(headers[0][1])) throw new FarmWorkCompletionError("보안 확인 정보를 받지 못했어요. 확인창에서 다시 진행해 주세요.");
    await requireCompletionEmployer(memberId, controller.signal); active();
    sent = true; onSent?.();
    // 완료 시각·처리자·요청 키·본문은 보내지 않는다. 서버가 근무 ID별 최초 완료 결과를 보존한다.
    const response = await fetch(`/api/farm/work-assignments/${request.assignmentId}/completion`, {
      method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", ...csrf },
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401) throw new FarmWorkCompletionError("로그인 상태를 확인한 뒤 다시 진행해 주세요.", 401, null, false, true, true);
    let body: unknown = null;
    if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") {
      try { body = await response.json(); } catch { if (rejection === null) throw new FarmWorkCompletionError(unknownMessage, response.status, null, true); }
    }
    const code = object(body) && typeof body.code === "string" ? body.code : null;
    if (response.status === 403) {
      // 기본 403(CSRF 거절)과 실제 회원·역할 변경을 구분한다. 최신 확인 없이 자동 재전송하지 않는다.
      if (code === "EMPLOYER_ROLE_REQUIRED") throw new FarmWorkCompletionError("고용주 로그인 상태를 확인해 주세요.", 403, code, false, true, true);
      await requireCompletionEmployer(memberId, controller.signal); active();
      throw new FarmWorkCompletionError("보안 확인으로 요청이 거절됐어요. 최신 약정을 확인하고 다시 진행해 주세요.", 403, code, false, false, true);
    }
    if (rejection !== null) {
      await requireCompletionEmployer(memberId, controller.signal); active();
      throw new FarmWorkCompletionError(code && messages[code] ? messages[code] : "완료 요청이 거절됐어요. 최신 근무 상세를 확인해 주세요.", rejection, code, false, false, true);
    }
    if (response.status !== 200 || !object(body) || body.assignmentId !== request.assignmentId || earlyEndMicros(body.completedAt) === null) {
      throw new FarmWorkCompletionError(unknownMessage, response.status, null, true);
    }
    const result = Object.freeze({ assignmentId: request.assignmentId, completedAt: body.completedAt as string });
    await requireCompletionEmployer(memberId, controller.signal); active(); return result;
  } catch (error) {
    if (error instanceof FarmWorkCompletionError) throw new FarmWorkCompletionError(error.message, rejection ?? error.status, error.code,
      error.outcomeUnknown || sent && rejection === null, error.sessionChanged, sent);
    const status = rejection ?? (error instanceof FarmAuthError ? error.status : null);
    const session = error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
    throw new FarmWorkCompletionError(rejection !== null ? "완료 요청이 거절됐어요. 로그인 상태와 최신 상세를 확인해 주세요." : sent ? unknownMessage : "로그인·보안 확인을 완료하지 못했어요. 완료 요청은 전송되지 않았어요.",
      status, null, sent && rejection === null, session, sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
