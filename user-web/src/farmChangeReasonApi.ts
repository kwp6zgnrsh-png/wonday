import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import type { FarmRole } from "./farmAuthApi";

export type ChangeReason = "WEATHER" | "FARM_CIRCUMSTANCES" | "OTHER";
export type ChangeWeather = "RAIN" | "WIND" | "HEAT" | "OTHER";
export type ChangeReasonBody = Readonly<{ expectedSourceVersion: string; reasonCode: ChangeReason; weatherReasonCode: ChangeWeather | null; reasonDetail: string | null }>;
export type WorkChangeResult = Readonly<{
  assignmentId: number; agreedTimeZone: string; agreedStartAt: string; agreedEndAt: string;
  agreedBreakStartAt: string | null; agreedBreakEndAt: string | null;
  changeId: number; changeType: "CANCELLED" | "EARLY_ENDED"; reasonCode: ChangeReason;
  weatherReasonCode: ChangeWeather | null; reasonDetail: string | null;
  effectiveAt: string; recordedAt: string; updatedAt: string; sourceVersion: string;
}>;
export class FarmChangeReasonError extends Error {
  readonly status: number | null; readonly code: string | null; readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message = "변경 기록을 확인하지 못했어요.", status: number | null = null, code: string | null = null,
    outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmChangeReasonError"; this.status = status; this.code = code;
    this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const positive = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v > 0;
export const isChangeVersion = (v: unknown): v is string => typeof v === "string" && /^[1-9][0-9]{0,18}$/.test(v) && BigInt(v) <= 9223372036854775807n;
const reasons: readonly string[] = ["WEATHER", "FARM_CIRCUMSTANCES", "OTHER"];
const weather: readonly string[] = ["RAIN", "WIND", "HEAT", "OTHER"];
// CancellationInput의 Character.isWhitespace || isSpaceChar와 동일하다. FEFF는 지우지 않는다.
// eslint-disable-next-line no-control-regex -- 서버가 제거하는 탭·줄바꿈·제어 공백을 정확히 맞춘다.
export const normalizeChangeDetail = (v: string) => v.replace(/^[\u0009-\u000d\u001c-\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+|[\u0009-\u000d\u001c-\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+$/g, "") || null;
export function prepareChangeReason(value: ChangeReasonBody): ChangeReasonBody {
  if (!value || !isChangeVersion(value.expectedSourceVersion) || !reasons.includes(value.reasonCode)
    || (value.reasonCode === "WEATHER" ? !weather.includes(value.weatherReasonCode ?? "") : value.weatherReasonCode !== null)
    || value.reasonDetail !== null && typeof value.reasonDetail !== "string") throw new FarmChangeReasonError("사유·기상 세부 사유·변경 버전을 확인해 주세요.", 400);
  const detail = value.reasonDetail === null ? null : normalizeChangeDetail(value.reasonDetail);
  if (detail !== null && Array.from(detail).length > 500) throw new FarmChangeReasonError("상세 설명은 500자까지 입력해 주세요.", 400);
  return Object.freeze({ expectedSourceVersion: value.expectedSourceVersion, reasonCode: value.reasonCode, weatherReasonCode: value.weatherReasonCode, reasonDetail: detail });
}
export const sameChangeReason = (r: WorkChangeResult, b: ChangeReasonBody) => r.reasonCode === b.reasonCode && r.weatherReasonCode === b.weatherReasonCode && normalizeChangeDetail(r.reasonDetail ?? "") === b.reasonDetail;

// JS 밀리초 변환으로 서버의 마이크로초나 잘못된 날짜를 잃지 않는다.
export function changeInstant(value: unknown): bigint | null {
  if (typeof value !== "string") return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,6}))?)?(Z|[+-]\d{2}:\d{2})$/.exec(value);
  if (!m) return null;
  const [year, month, day, hour, minute, second] = [m[1], m[2], m[3], m[4], m[5], m[6] ?? "0"].map(Number);
  const d = new Date(0); d.setUTCFullYear(year, month - 1, day); d.setUTCHours(hour, minute, second, 0);
  if (d.getUTCFullYear() !== year || d.getUTCMonth() !== month - 1 || d.getUTCDate() !== day || hour > 23 || minute > 59 || second > 59) return null;
  const zone = m[8], h = zone === "Z" ? 0 : Number(zone.slice(1, 3)), min = zone === "Z" ? 0 : Number(zone.slice(4));
  if (h > 18 || min > 59 || h === 18 && min !== 0) return null;
  const offset = (zone[0] === "-" ? -1 : 1) * (h * 60 + min);
  return BigInt(d.getTime() - offset * 60000) * 1000n + BigInt((m[7] ?? "").padEnd(6, "0"));
}
function parse(value: unknown, assignmentId: number): WorkChangeResult {
  const invalid = () => new FarmChangeReasonError("변경 기록 응답을 확인하지 못했어요. 최신 기록을 다시 조회해 주세요.");
  if (!object(value) || value.assignmentId !== assignmentId || !positive(value.changeId) || typeof value.changeType !== "string" || !["CANCELLED", "EARLY_ENDED"].includes(value.changeType)
    || typeof value.agreedTimeZone !== "string" || !value.agreedTimeZone.trim() || !isChangeVersion(value.sourceVersion)
    || typeof value.reasonCode !== "string" || !reasons.includes(value.reasonCode) || value.reasonDetail !== null && typeof value.reasonDetail !== "string"
    || (value.reasonCode === "WEATHER" ? typeof value.weatherReasonCode !== "string" || !weather.includes(value.weatherReasonCode) : value.weatherReasonCode !== null)) throw invalid();
  const start = changeInstant(value.agreedStartAt), end = changeInstant(value.agreedEndAt);
  if (start === null || end === null || end <= start || [value.effectiveAt, value.recordedAt, value.updatedAt].some(x => changeInstant(x) === null)) throw invalid();
  if ((value.agreedBreakStartAt === null) !== (value.agreedBreakEndAt === null)) throw invalid();
  if (value.agreedBreakStartAt !== null) {
    const a = changeInstant(value.agreedBreakStartAt), b = changeInstant(value.agreedBreakEndAt);
    if (a === null || b === null) throw invalid();
  }
  return Object.freeze({ assignmentId, agreedTimeZone: value.agreedTimeZone, agreedStartAt: value.agreedStartAt as string, agreedEndAt: value.agreedEndAt as string,
    agreedBreakStartAt: value.agreedBreakStartAt as string | null, agreedBreakEndAt: value.agreedBreakEndAt as string | null,
    changeId: value.changeId, changeType: value.changeType as WorkChangeResult["changeType"], reasonCode: value.reasonCode as ChangeReason,
    weatherReasonCode: value.weatherReasonCode as ChangeWeather | null, reasonDetail: value.reasonDetail as string | null,
    effectiveAt: value.effectiveAt as string, recordedAt: value.recordedAt as string, updatedAt: value.updatedAt as string, sourceVersion: value.sourceVersion });
}
const messages: Record<string, string> = {
  WORK_CHANGE_VERSION_CONFLICT: "다른 창에서 변경 기록을 수정했어요. 최신 기록과 작성 내용을 비교한 뒤 다시 저장해 주세요.",
  WORK_STATE_CONFLICT: "다른 변경과 충돌했어요. 최신 기록을 조회하고 다시 확인해 주세요.",
  WORK_CHANGE_VERSION_EXHAUSTED: "변경 버전의 처리 범위를 초과했어요. 담당자에게 문의해 주세요.",
  WORK_CHANGE_NOT_FOUND: "이 근무에는 취소·조기 종료 기록이 없어요. 최신 상세를 확인해 주세요.",
  WORK_ASSIGNMENT_NOT_FOUND: "조회할 수 있는 근무를 찾지 못했어요. 목록을 확인해 주세요.",
};
async function request(memberId: number, role: FarmRole, assignmentId: number, body: ChangeReasonBody | null, signal?: AbortSignal, onSent?: () => void): Promise<WorkChangeResult> {
  if (!positive(memberId) || !positive(assignmentId) || body && role !== "EMPLOYER") throw new FarmChangeReasonError("근무와 로그인 계정을 확인해 주세요.", 400);
  const input = body ? prepareChangeReason(body) : null;
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000); let sent = false;
  async function same() {
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== role) throw new FarmChangeReasonError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, sent, true, sent);
  }
  try {
    await same(); let headers: Record<string, string> = {};
    if (input) {
      headers = await getFarmCsrfHeaders(controller.signal);
      const entries = Object.entries(headers);
      if (entries.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(entries[0][0].toLowerCase()) || !entries[0][1].trim() || /[\r\n]/.test(entries[0][1])) throw new FarmChangeReasonError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
      await same();
    }
    if (controller.signal.aborted) throw new FarmChangeReasonError("요청 전 연결이 중단됐어요.");
    if (input) { sent = true; onSent?.(); }
    const response = await fetch(`/api/farm/work-assignments/${assignmentId}/change${input ? "/reason" : ""}`, {
      method: input ? "PUT" : "GET", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", ...(input ? { "Content-Type": "application/json" } : {}), ...headers }, ...(input ? { body: JSON.stringify(input) } : {}),
    });
    let value: unknown = null;
    if (input && response.status === 403) {
      // CSRF의 기본 403과 실제 역할 거절을 구분하되, 받은 거절 상태는 보존한다.
      try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); } catch { /* 본문 실패로 403을 미확정으로 바꾸지 않는다. */ }
      const code = object(value) && typeof value.code === "string" ? value.code : null;
      let changed = code === "EMPLOYER_ROLE_REQUIRED";
      let verified = false;
      try { await same(); if (!controller.signal.aborted) verified = true; } catch (error) {
        changed ||= error instanceof FarmChangeReasonError && error.sessionChanged || error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
      }
      throw new FarmChangeReasonError(changed ? "로그인 상태와 변경 기록 권한을 다시 확인해 주세요."
        : verified ? "보안 확인 또는 요청 권한 검사에서 저장이 거절됐어요. 작성 내용을 유지했어요. 최신 기록을 확인한 뒤 다시 저장해 주세요."
        : "저장은 거절됐지만 현재 로그인 상태를 확인하지 못했어요. 최신 기록을 다시 확인해 주세요.", 403,
        code ?? "CHANGE_REASON_REQUEST_FORBIDDEN", false, changed, sent);
    }
    if ([401, 403].includes(response.status)) throw new FarmChangeReasonError("로그인 상태와 변경 기록 권한을 다시 확인해 주세요.", response.status, null, false, true, sent);
    const known = [400, 404, 409, 415].includes(response.status);
    try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); } catch { /* 받은 거절 HTTP 상태는 보존한다. */ }
    if (known) {
      const code = object(value) && typeof value.code === "string" ? value.code : null;
      throw new FarmChangeReasonError(code && messages[code] || "요청이 거절됐어요. 최신 기록과 입력 내용을 확인해 주세요.", response.status, code, false, false, sent);
    }
    if (controller.signal.aborted) throw new Error("aborted");
    if (response.status !== 200) throw new FarmChangeReasonError(input ? "저장 결과가 미확정이에요. 최신 기록을 확인해 주세요." : "변경 기록을 조회하지 못했어요. 다시 조회해 주세요.", response.status, null, sent, false, sent);
    const result = parse(value, assignmentId);
    if (input && (!sameChangeReason(result, input) || BigInt(result.sourceVersion) < BigInt(input.expectedSourceVersion))) throw new Error("invalid result");
    await same(); if (controller.signal.aborted) throw new Error("aborted");
    return result;
  } catch (error) {
    if (error instanceof FarmChangeReasonError) throw new FarmChangeReasonError(error.message, error.status, error.code, error.outcomeUnknown || sent && error.status === null, error.sessionChanged, sent);
    const auth = error instanceof FarmAuthError;
    throw new FarmChangeReasonError(sent ? "저장 결과가 미확정이에요. 최신 기록을 확인해 주세요." : "변경 기록 요청을 완료하지 못했어요. 다시 시도해 주세요.", auth ? error.status : null, null, sent, auth && [401, 403].includes(error.status ?? 0), sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export const getWorkChange = (memberId: number, role: FarmRole, assignmentId: number, signal?: AbortSignal) => request(memberId, role, assignmentId, null, signal);
export const updateWorkChangeReason = (memberId: number, assignmentId: number, body: ChangeReasonBody, signal?: AbortSignal, onSent?: () => void) => request(memberId, "EMPLOYER", assignmentId, body, signal, onSent);
