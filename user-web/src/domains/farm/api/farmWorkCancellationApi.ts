import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";

export type CancellationReason = "WEATHER" | "FARM_CIRCUMSTANCES" | "OTHER";
export type CancellationWeather = "RAIN" | "WIND" | "HEAT" | "OTHER";
export type CancellationScope = Readonly<{ postingId: number; scheduleId: number; applicationId: number; assignmentId: number }>;
export type WorkCancellationRequest = CancellationScope & Readonly<{
  reasonCode: CancellationReason; weatherReasonCode: CancellationWeather | null; reasonDetail: string | null;
}>;
export type WorkCancellationReceipt = Readonly<{
  assignmentId: number; changeId: number; changeType: "CANCELLED";
  reasonCode: CancellationReason; weatherReasonCode: CancellationWeather | null; reasonDetail: string | null;
  effectiveAt: string; recordedAt: string; updatedAt: string; sourceVersion: string;
}>;

export class FarmWorkCancellationError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  readonly outcomeUnknown: boolean;
  readonly sessionChanged: boolean;
  readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmWorkCancellationError";
    this.status = status; this.code = code; this.outcomeUnknown = outcomeUnknown;
    this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}

const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === "object" && !Array.isArray(v);
const id = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v > 0;
const unknownMessage = "취소 결과가 아직 확정되지 않았어요. 같은 사유·설명으로 결과를 다시 확인해 주세요.";
const messages: Record<string, string> = {
  INVALID_REQUEST: "사유·기상 세부 사유와 설명 길이를 확인해 주세요.",
  WORK_ASSIGNMENT_NOT_FOUND: "본인 공고의 확정 근무를 찾을 수 없어요. 상세를 다시 확인해 주세요.",
  WORK_ALREADY_STARTED: "약정 시작 시각에 도달해 새로 취소할 수 없어요.",
  WORK_ALREADY_EARLY_ENDED: "조기 종료된 근무는 시작 전 취소로 바꿀 수 없어요.",
  WORK_ALREADY_COMPLETED: "완료된 근무는 취소할 수 없어요.",
  CANCELLATION_REASON_CONFLICT: "이미 저장된 취소 내용과 달라요. 최신 취소 기록을 확인해 주세요. 사유 수정은 사유 보완 기능에서 진행해야 해요.",
  WORK_STATE_CONFLICT: "근무 상태가 변경됐어요. 최신 상세를 확인해 주세요.",
};

// 서버의 Character.isWhitespace || Character.isSpaceChar와 일치한다. FEFF는 유지한다.
export function normalizeCancellationDetail(value: string | null): string | null {
  if (value === null) return null;
  const space = (point: number) => point >= 0x09 && point <= 0x0d || point >= 0x1c && point <= 0x20 ||
    point === 0xa0 || point === 0x1680 || point >= 0x2000 && point <= 0x200a ||
    [0x2028, 0x2029, 0x202f, 0x205f, 0x3000].includes(point);
  let start = 0, end = value.length;
  while (start < end && space(value.charCodeAt(start))) start++;
  while (end > start && space(value.charCodeAt(end - 1))) end--;
  return value.slice(start, end) || null;
}

export function prepareWorkCancellation(input: WorkCancellationRequest): WorkCancellationRequest {
  if (!input || ![input.postingId, input.scheduleId, input.applicationId, input.assignmentId].every(id) ||
      !["WEATHER", "FARM_CIRCUMSTANCES", "OTHER"].includes(input.reasonCode) ||
      (input.reasonCode === "WEATHER" ? !["RAIN", "WIND", "HEAT", "OTHER"].includes(input.weatherReasonCode ?? "") : input.weatherReasonCode !== null) ||
      !(input.reasonDetail === null || typeof input.reasonDetail === "string")) {
    throw new FarmWorkCancellationError(messages.INVALID_REQUEST, 400, "INVALID_REQUEST");
  }
  const detail = normalizeCancellationDetail(input.reasonDetail);
  if (detail !== null && Array.from(detail).length > 500) throw new FarmWorkCancellationError("상세 설명은 앞뒤 공백 정리 후 최대 500자로 입력해 주세요.", 400, "INVALID_REQUEST");
  return Object.freeze({ postingId: input.postingId, scheduleId: input.scheduleId, applicationId: input.applicationId, assignmentId: input.assignmentId,
    reasonCode: input.reasonCode, weatherReasonCode: input.weatherReasonCode, reasonDetail: detail });
}

function instant(value: unknown): value is string {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(value)) return false;
  const day = value.slice(0, 10), at = Date.parse(day + "T00:00:00Z");
  return Number.isFinite(at) && new Date(at).toISOString().slice(0, 10) === day && Number.isFinite(Date.parse(value));
}

function receipt(value: unknown, request: WorkCancellationRequest): WorkCancellationReceipt {
  if (!object(value) || value.assignmentId !== request.assignmentId || !id(value.changeId) || value.changeType !== "CANCELLED" ||
      value.reasonCode !== request.reasonCode || value.weatherReasonCode !== request.weatherReasonCode ||
      !(value.reasonDetail === null || typeof value.reasonDetail === "string") || normalizeCancellationDetail(value.reasonDetail) !== request.reasonDetail ||
      !instant(value.effectiveAt) || !instant(value.recordedAt) || !instant(value.updatedAt) || typeof value.sourceVersion !== "string" ||
      !/^[1-9][0-9]{0,18}$/.test(value.sourceVersion) || BigInt(value.sourceVersion) > 9223372036854775807n) {
    throw new FarmWorkCancellationError(unknownMessage, 200, null, true, false, true);
  }
  // 사유 보완 후 동일 재요청도 가능하므로 updatedAt과 최초 시각이 같다고 가정하지 않는다.
  return Object.freeze({ assignmentId: request.assignmentId, changeId: value.changeId, changeType: "CANCELLED",
    reasonCode: request.reasonCode, weatherReasonCode: request.weatherReasonCode, reasonDetail: value.reasonDetail,
    effectiveAt: value.effectiveAt, recordedAt: value.recordedAt, updatedAt: value.updatedAt, sourceVersion: value.sourceVersion });
}

export async function requireCancellationEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER") {
    throw new FarmWorkCancellationError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, false, true);
  }
}

export async function cancelFarmWork(memberId: number, input: WorkCancellationRequest, signal?: AbortSignal, onSent?: () => void): Promise<WorkCancellationReceipt> {
  const request = prepareWorkCancellation(input);
  if (!id(memberId)) throw new FarmWorkCancellationError("고용주 로그인을 확인해 주세요.", 401, null, false, true);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, rejection: number | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireCancellationEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal); active();
    const headers = Object.entries(csrf);
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) || !headers[0][1].trim()) {
      throw new FarmWorkCancellationError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    }
    await requireCancellationEmployer(memberId, controller.signal); active();
    sent = true; onSent?.();
    const response = await fetch("/api/farm/work-assignments/" + request.assignmentId + "/cancellation", {
      method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf },
      body: JSON.stringify({ reasonCode: request.reasonCode, weatherReasonCode: request.weatherReasonCode, reasonDetail: request.reasonDetail }),
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401) throw new FarmWorkCancellationError("로그인 상태를 확인한 뒤 다시 진행해 주세요.", response.status, null, false, true, true);
    if (response.status === 403) {
      // 기본 403은 CSRF 거절일 수 있다. 자동 재전송 없이 현재 회원으로 화면 차단을 결정한다.
      try {
        await requireCancellationEmployer(memberId, controller.signal); active();
      } catch (failure) {
        const changed = failure instanceof FarmWorkCancellationError && failure.sessionChanged
          || failure instanceof FarmAuthError && [401, 403].includes(failure.status ?? 0);
        throw new FarmWorkCancellationError(changed ? "로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요."
          : "취소 요청이 거절됐지만 현재 로그인 상태를 확인하지 못했어요. 최신 로그인 상태를 다시 확인해 주세요.", 403, null, false, changed, true);
      }
      throw new FarmWorkCancellationError("보안 확인 또는 요청 권한 검사에서 취소 요청이 거절됐어요. 현재 상세를 유지하며, 다시 확인창에서 보안 정보를 새로 받아 진행해 주세요.", 403, "CANCELLATION_REQUEST_FORBIDDEN", false, false, true);
    }
    let body: unknown = null;
    if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") {
      try { body = await response.json(); } catch { if (rejection === null) throw new FarmWorkCancellationError(unknownMessage, response.status, null, true); }
    }
    if (rejection !== null) {
      const code = object(body) && typeof body.code === "string" ? body.code : null;
      throw new FarmWorkCancellationError(code && messages[code] ? messages[code] : "요청이 거절됐어요. 최신 근무 상세와 입력 내용을 확인해 주세요.", rejection, code, false, false, true);
    }
    if (response.status !== 200) throw new FarmWorkCancellationError(unknownMessage, response.status, null, true);
    const result = receipt(body, request);
    await requireCancellationEmployer(memberId, controller.signal); active();
    return result;
  } catch (error) {
    if (error instanceof FarmWorkCancellationError) throw new FarmWorkCancellationError(error.message, error.status, error.code,
      error.outcomeUnknown || sent && rejection === null, error.sessionChanged, sent);
    const status = rejection ?? (error instanceof FarmAuthError ? error.status : null);
    const session = error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
    throw new FarmWorkCancellationError(rejection !== null ? "요청이 거절됐어요. 최신 상세를 확인해 주세요." : sent ? unknownMessage : "로그인·보안 확인을 완료하지 못했어요. 취소 요청은 전송되지 않았어요.", status, null, sent && rejection === null, session, sent);
  } finally {
    globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort);
  }
}
