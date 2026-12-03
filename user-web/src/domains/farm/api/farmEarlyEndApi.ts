import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { earlyEndMicros } from "../model/farmEarlyEndTime";

export type EarlyEndReason = "WEATHER" | "FARM_CIRCUMSTANCES" | "OTHER";
export type EarlyEndWeather = "RAIN" | "WIND" | "HEAT" | "OTHER";
export type EarlyEndRequest = Readonly<{ postingId: number; scheduleId: number; applicationId: number; assignmentId: number; timeZone: string;
  actualEndAt: string; reasonCode: EarlyEndReason; weatherReasonCode: EarlyEndWeather | null; reasonDetail: string | null }>;
export type EarlyEndReceipt = Readonly<{ assignmentId: number; changeId: number; changeType: "EARLY_ENDED"; reasonCode: EarlyEndReason;
  weatherReasonCode: EarlyEndWeather | null; reasonDetail: string | null; effectiveAt: string; recordedAt: string; updatedAt: string; sourceVersion: string }>;
export class FarmEarlyEndError extends Error {
  readonly status: number | null; readonly code: string | null; readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmEarlyEndError"; this.status = status; this.code = code; this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const obj = (v: unknown): v is Record<string, unknown> => !!v && typeof v === "object" && !Array.isArray(v);
const id = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v > 0;
const unknownMessage = "조기 종료 결과가 아직 확정되지 않았어요. 최초 종료 시각·사유·설명으로 결과를 확인해 주세요.";
const messages: Record<string, string> = {
  INVALID_REQUEST: "종료 시각은 약정 시작 이상·종료 미만이며 서버 현재보다 미래일 수 없어요. 사유·설명도 확인해 주세요.",
  WORK_ASSIGNMENT_NOT_FOUND: "본인 공고의 확정 근무를 찾을 수 없어요. 최신 상세를 확인해 주세요.",
  WORK_NOT_STARTED: "약정 근무 시작 시각부터 조기 종료를 기록할 수 있어요.",
  WORK_ALREADY_CANCELLED: "취소된 근무에는 조기 종료를 기록할 수 없어요.",
  WORK_ALREADY_COMPLETED: "완료된 근무에는 조기 종료를 기록할 수 없어요.",
  EARLY_END_CONTENT_CONFLICT: "이미 저장된 조기 종료 내용과 달라요. 기존 기록을 덮어쓰지 않고 최신 상세를 확인해 주세요.",
  EARLY_END_DEADLINE_PASSED: "약정 종료 후 24시간의 직접 입력 기한이 지났어요. 실제 조기 종료 사실의 확인이 필요하면 담당자에게 문의해 주세요. 정상 완료로 자동 변경하지 않아요.",
  WORK_STATE_CONFLICT: "근무 상태가 변경됐어요. 최신 상세를 확인해 주세요.",
};
export function normalizeEarlyEndDetail(value: string | null): string | null {
  if (value === null) return null;
  const space = (p: number) => p >= 9 && p <= 13 || p >= 0x1c && p <= 0x20 || p === 0xa0 || p === 0x1680 || p >= 0x2000 && p <= 0x200a || [0x2028, 0x2029, 0x202f, 0x205f, 0x3000].includes(p);
  let start = 0, end = value.length;
  while (start < end && space(value.charCodeAt(start))) start++;
  while (end > start && space(value.charCodeAt(end - 1))) end--;
  return value.slice(start, end) || null;
}
export function prepareEarlyEnd(input: EarlyEndRequest): EarlyEndRequest {
  if (!input || ![input.postingId, input.scheduleId, input.applicationId, input.assignmentId].every(id) || typeof input.timeZone !== "string" || !input.timeZone.trim() ||
    earlyEndMicros(input.actualEndAt) === null || !["WEATHER", "FARM_CIRCUMSTANCES", "OTHER"].includes(input.reasonCode) ||
    (input.reasonCode === "WEATHER" ? !["RAIN", "WIND", "HEAT", "OTHER"].includes(input.weatherReasonCode ?? "") : input.weatherReasonCode !== null) ||
    !(input.reasonDetail === null || typeof input.reasonDetail === "string")) throw new FarmEarlyEndError("실제 종료 시각·사유·설명을 확인해 주세요.", 400, "INVALID_REQUEST");
  const detail = normalizeEarlyEndDetail(input.reasonDetail);
  if (detail !== null && Array.from(detail).length > 500) throw new FarmEarlyEndError("상세 설명은 앞뒤 공백 정리 후 최대 500자로 입력해 주세요.", 400, "INVALID_REQUEST");
  return Object.freeze({ postingId: input.postingId, scheduleId: input.scheduleId, applicationId: input.applicationId, assignmentId: input.assignmentId, timeZone: input.timeZone,
    actualEndAt: input.actualEndAt, reasonCode: input.reasonCode, weatherReasonCode: input.weatherReasonCode, reasonDetail: detail });
}
function receipt(v: unknown, r: EarlyEndRequest): EarlyEndReceipt {
  if (!obj(v) || v.assignmentId !== r.assignmentId || !id(v.changeId) || v.changeType !== "EARLY_ENDED" || v.reasonCode !== r.reasonCode || v.weatherReasonCode !== r.weatherReasonCode ||
    !(v.reasonDetail === null || typeof v.reasonDetail === "string") || normalizeEarlyEndDetail(v.reasonDetail) !== r.reasonDetail ||
    earlyEndMicros(v.effectiveAt) === null || earlyEndMicros(v.effectiveAt) !== earlyEndMicros(r.actualEndAt) || earlyEndMicros(v.recordedAt) === null || earlyEndMicros(v.updatedAt) === null ||
    typeof v.sourceVersion !== "string" || !/^[1-9][0-9]{0,18}$/.test(v.sourceVersion) || BigInt(v.sourceVersion) > 9223372036854775807n) throw new FarmEarlyEndError(unknownMessage, 200, null, true, false, true);
  return Object.freeze({ assignmentId: r.assignmentId, changeId: v.changeId, changeType: "EARLY_ENDED", reasonCode: r.reasonCode, weatherReasonCode: r.weatherReasonCode, reasonDetail: v.reasonDetail,
    effectiveAt: v.effectiveAt as string, recordedAt: v.recordedAt as string, updatedAt: v.updatedAt as string, sourceVersion: v.sourceVersion });
}
export async function requireEarlyEndEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER") throw new FarmEarlyEndError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, false, true);
}
export async function recordFarmEarlyEnd(memberId: number, input: EarlyEndRequest, signal?: AbortSignal, onSent?: () => void): Promise<EarlyEndReceipt> {
  const r = prepareEarlyEnd(input);
  if (!id(memberId)) throw new FarmEarlyEndError("고용주 로그인을 확인해 주세요.", 401, null, false, true);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000); let sent = false, rejection: number | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireEarlyEndEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal); active(); const headers = Object.entries(csrf);
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) || !headers[0][1].trim()) throw new FarmEarlyEndError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    await requireEarlyEndEmployer(memberId, controller.signal); active(); sent = true; onSent?.();
    const response = await fetch("/api/farm/work-assignments/" + r.assignmentId + "/early-end", {
      method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf },
      body: JSON.stringify({ actualEndAt: r.actualEndAt, reasonCode: r.reasonCode, weatherReasonCode: r.weatherReasonCode, reasonDetail: r.reasonDetail }),
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401 || response.status === 403) throw new FarmEarlyEndError("로그인 상태를 확인한 뒤 다시 진행해 주세요.", response.status, null, false, true, true);
    let body: unknown = null;
    if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") {
      try { body = await response.json(); } catch { if (rejection === null) throw new FarmEarlyEndError(unknownMessage, response.status, null, true); }
    }
    if (rejection !== null) {
      const code = obj(body) && typeof body.code === "string" ? body.code : null;
      throw new FarmEarlyEndError(code && messages[code] ? messages[code] : "요청이 거절됐어요. 최신 상세와 입력 내용을 확인해 주세요.", rejection, code, false, false, true);
    }
    if (response.status !== 200) throw new FarmEarlyEndError(unknownMessage, response.status, null, true);
    const result = receipt(body, r); await requireEarlyEndEmployer(memberId, controller.signal); active(); return result;
  } catch (e) {
    if (e instanceof FarmEarlyEndError) throw new FarmEarlyEndError(e.message, e.status, e.code, e.outcomeUnknown || sent && rejection === null, e.sessionChanged, sent);
    const status = rejection ?? (e instanceof FarmAuthError ? e.status : null), session = e instanceof FarmAuthError && [401, 403].includes(e.status ?? 0);
    throw new FarmEarlyEndError(rejection !== null ? "요청이 거절됐어요. 최신 상세를 확인해 주세요." : sent ? unknownMessage : "로그인·보안 확인을 완료하지 못했어요. 조기 종료 요청은 전송되지 않았어요.", status, null, sent && rejection === null, session, sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
