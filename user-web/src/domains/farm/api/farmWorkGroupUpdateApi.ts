import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { FarmEmployerJobError, getEmployerPostings } from "./farmEmployerJobApi";
import { prepareWorkGroup, validPostingId, validWorkGroup } from "../model/farmWorkGroupUpdateModel";
import type { WorkGroupBody, WorkGroupResult, WorkGroupSnapshot } from "../model/farmWorkGroupUpdateModel";

export class FarmWorkGroupError extends Error {
  readonly status: number | null; readonly code: string | null;
  readonly outcomeUnknown: boolean; readonly sessionChanged: boolean; readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null,
    outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message); this.name = "FarmWorkGroupError"; this.status = status; this.code = code;
    this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged; this.requestSent = requestSent;
  }
}
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const messages: Record<string, string> = {
  SCHEDULE_VERSION_CONFLICT: "일정 또는 조건이 변경됐어요. 최신 공고와 선택한 작업군을 비교해 주세요.",
  JOB_POSTING_ALREADY_CONFIRMED: "확정 근무가 남아 있어 작업군을 변경할 수 없어요.",
  WORK_ALREADY_STARTED: "이미 시작한 일정이 있어 작업군을 변경할 수 없어요.",
  WORK_GROUP_NOT_EDITABLE: "변경할 모집 일정이 없어요.",
  TIME_ZONE_UNAVAILABLE: "작업지 시간대를 확인해야 해요.",
  SCHEDULE_VERSION_EXHAUSTED: "조건 버전을 더 변경할 수 없어요. 담당자에게 문의해 주세요.",
};
export async function requireWorkGroupEmployer(memberId: number, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "EMPLOYER") throw new FarmWorkGroupError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", 401, null, false, true);
}
export async function getWorkGroupPosting(memberId: number, postingId: number, signal?: AbortSignal): Promise<WorkGroupSnapshot> {
  if (![memberId, postingId].every(validPostingId)) throw new FarmWorkGroupError("공고 번호를 확인해 주세요.", 400);
  try {
    const data = await getEmployerPostings(memberId, signal), posting = data.jobPostings.find(row => row.jobPostingId === postingId);
    if (!posting) throw new FarmWorkGroupError("내 공고에서 해당 공고를 찾을 수 없어요.", 404, "JOB_POSTING_NOT_FOUND");
    return { posting, asOf: data.asOf };
  } catch (error) {
    if (error instanceof FarmWorkGroupError) throw error;
    throw new FarmWorkGroupError(error instanceof Error ? error.message : "최신 공고를 확인하지 못했어요.",
      error instanceof FarmEmployerJobError ? error.status : null, null, false, error instanceof FarmEmployerJobError && error.sessionChanged);
  }
}
function validateResult(value: unknown, snapshot: WorkGroupSnapshot, body: WorkGroupBody): WorkGroupResult {
  const invalid = () => { throw new FarmWorkGroupError("저장 결과를 확인하지 못했어요. 최신 공고에서 반영 여부를 확인해 주세요.", 200, null, true); };
  if (!object(value) || value.jobPostingId !== snapshot.posting.jobPostingId || !validWorkGroup(value.workGroupId) ||
    value.workGroupId !== body.workGroupId || typeof value.changed !== "boolean" || !Array.isArray(value.schedules) ||
    value.schedules.length !== body.expectedSchedules.length) return invalid();
  const changed = snapshot.posting.workGroupId !== body.workGroupId;
  if (value.changed !== changed) return invalid();
  const seen = new Set<number>(), rows: Array<{ workScheduleId: number; termsVersion: number; changed: boolean }> = [];
  for (const item of value.schedules) {
    if (!object(item) || !validPostingId(item.workScheduleId) || seen.has(item.workScheduleId) ||
      typeof item.termsVersion !== "number" || !Number.isInteger(item.termsVersion) || item.termsVersion < 1 || item.termsVersion > 2147483647 ||
      typeof item.changed !== "boolean") return invalid();
    const expected = body.expectedSchedules.find(row => row.workScheduleId === item.workScheduleId);
    const base = snapshot.posting.schedules.find(row => row.workScheduleId === item.workScheduleId);
    // 준비 뒤 모집 취소된 날짜는 같은 버전의 미변경 결과로 돌아올 수 있다.
    // 이미 취소된 날짜와 no-op은 변경을 금지하며 변경 여부와 버전 증분을 함께 검증한다.
    if (!expected || !base || (item.changed && (!changed || base.status === "REMOVED")) ||
      item.termsVersion !== expected.termsVersion + (item.changed ? 1 : 0)) return invalid();
    seen.add(item.workScheduleId); rows.push(Object.freeze({ workScheduleId: item.workScheduleId, termsVersion: item.termsVersion, changed: item.changed }));
  }
  if (changed !== rows.some(row => row.changed)) return invalid();
  return Object.freeze({ jobPostingId: value.jobPostingId as number, workGroupId: value.workGroupId, changed, schedules: Object.freeze(rows) });
}
export async function updateWorkGroup(memberId: number, snapshot: WorkGroupSnapshot, input: WorkGroupBody,
  signal?: AbortSignal, onSent?: () => void): Promise<WorkGroupResult> {
  if (!validPostingId(memberId)) throw new FarmWorkGroupError("고용주 로그인이 필요해요.", 401, null, false, true);
  let body: WorkGroupBody;
  try { body = prepareWorkGroup(snapshot, input.workGroupId); }
  catch (error) { throw new FarmWorkGroupError(error instanceof Error ? error.message : "작업군과 공고를 확인해 주세요.", 400); }
  if (!Array.isArray(input.expectedSchedules) || input.expectedSchedules.some(row => !object(row) || !validPostingId(row.workScheduleId) || !Number.isInteger(row.termsVersion)) || input.expectedSchedules.length !== body.expectedSchedules.length ||
    body.expectedSchedules.some(row => !input.expectedSchedules.some(other => other.workScheduleId === row.workScheduleId && other.termsVersion === row.termsVersion)) ||
    new Set(input.expectedSchedules.map(row => row.workScheduleId)).size !== input.expectedSchedules.length) throw new FarmWorkGroupError("전체 일정의 조회 버전을 확인해 주세요.", 400);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, rejection: number | null = null, rejectionCode: string | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireWorkGroupEmployer(memberId, controller.signal); active();
    const csrf = await getFarmCsrfHeaders(controller.signal), headers = Object.entries(csrf); active();
    if (headers.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(headers[0][0].toLowerCase()) ||
      !headers[0][1].trim() || /[\r\n]/.test(headers[0][1])) throw new FarmWorkGroupError("보안 확인 정보를 받지 못했어요. 다시 진행해 주세요.");
    await requireWorkGroupEmployer(memberId, controller.signal); active(); sent = true; onSent?.();
    const response = await fetch("/api/farm/job-postings/" + snapshot.posting.jobPostingId + "/work-group", {
      method: "PUT", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf }, body: JSON.stringify(body),
    });
    if ([400, 401, 403, 404, 409, 415].includes(response.status)) rejection = response.status;
    if (response.status === 401) throw new FarmWorkGroupError("로그인 상태를 다시 확인해 주세요.", 401, null, false, true);
    let value: unknown = null;
    try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); } catch { /* 받은 거절 상태는 유지한다. */ }
    const code = object(value) && typeof value.code === "string" ? value.code : null; rejectionCode = code;
    if (rejection !== null) {
      let changed = code === "EMPLOYER_ROLE_REQUIRED";
      try { await requireWorkGroupEmployer(memberId, controller.signal); active(); } catch (error) {
        changed ||= error instanceof FarmWorkGroupError && error.sessionChanged || error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0);
      }
      throw new FarmWorkGroupError(changed ? "로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요."
        : rejection === 403 ? "보안 확인에서 거절됐어요. 최신 공고와 초안을 비교한 뒤 다시 확인해 주세요."
          : code && messages[code] || "저장이 거절됐어요. 최신 공고와 선택값을 확인해 주세요.", rejection, code, false, changed);
    }
    active();
    if (response.status !== 200) throw new FarmWorkGroupError("작업군 저장 결과가 미확정이에요. 최신 공고로 확인해 주세요.", response.status, null, true);
    const result = validateResult(value, snapshot, body);
    await requireWorkGroupEmployer(memberId, controller.signal); active(); return result;
  } catch (error) {
    const known = error instanceof FarmWorkGroupError ? error : null;
    const changed = known?.sessionChanged ?? (error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
    const message = changed ? "로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요."
      : rejection !== null ? known?.status === rejection ? known.message : rejectionCode && messages[rejectionCode] || "저장이 거절됐어요. 최신 공고와 선택값을 확인해 주세요."
        : known?.message ?? (sent ? "작업군 저장 결과가 미확정이에요. 최신 공고로 확인해 주세요." : "로그인·보안 확인을 완료하지 못했어요. 요청은 전송되지 않았어요.");
    throw new FarmWorkGroupError(message, rejection ?? known?.status ?? (error instanceof FarmAuthError ? error.status : null), rejectionCode ?? known?.code ?? null,
      rejection === null && (known?.outcomeUnknown || sent), changed, sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
