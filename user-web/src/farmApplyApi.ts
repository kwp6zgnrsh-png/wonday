import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";

export type FarmApplySchedule = Readonly<{ workScheduleId: number; termsVersion: number }>;
export type FarmApplyRequest = Readonly<{
  jobPostingId: number; requestKey: string; schedules: readonly FarmApplySchedule[];
}>;
export type FarmApplicationReceipt = Readonly<{
  applicationId: number; workScheduleId: number; applicationRound: number;
  status: "PENDING"; appliedTermsVersion: number; appliedAt: string;
}>;
export type FarmApplyResult = Readonly<{
  status: 200 | 201; jobPostingId: number; applications: readonly FarmApplicationReceipt[];
}>;

export class FarmApplyError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  readonly outcomeUnknown: boolean;
  readonly sessionChanged: boolean;
  // POST fetch를 시작했는지다. 서버 수신·저장 성공을 의미하지 않는다.
  readonly requestSent: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null,
      outcomeUnknown = false, sessionChanged = false, requestSent = false) {
    super(message);
    this.name = "FarmApplyError";
    this.status = status;
    this.code = code;
    this.outcomeUnknown = outcomeUnknown;
    this.sessionChanged = sessionChanged;
    this.requestSent = requestSent;
  }
}
const uuidV4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const positive = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const uncertainMessage = "지원 접수 여부를 확인하지 못했어요. 선택 내용을 바꾸지 말고 ‘같은 요청으로 접수 확인’을 눌러 주세요.";
const rejectionMessages: Record<string, string> = {
  INVALID_REQUEST: "선택한 날짜와 입력 내용을 다시 확인해 주세요.",
  WORKER_ROLE_REQUIRED: "근로자 계정으로 로그인 상태를 다시 확인해 주세요.",
  JOB_POSTING_NOT_FOUND: "공고를 찾을 수 없어요. 목록에서 다시 확인해 주세요.",
  WORK_SCHEDULE_NOT_FOUND: "공고의 일정이 달라졌어요. 최신 일정을 확인해 주세요.",
  SCHEDULE_TERMS_CHANGED: "근무 조건이 변경됐어요. 최신 조건을 읽고 날짜를 다시 선택해 주세요.",
  IDEMPOTENCY_KEY_CONFLICT: "접수 확인 정보가 다른 요청과 겹쳤어요. 최신 조건을 확인한 뒤 새로 지원해 주세요.",
  CAPACITY_FULL: "선택한 날짜의 정원이 찼어요. 최신 일정을 확인해 주세요.",
  ALREADY_APPLIED: "이미 지원 대기 중인 날짜가 포함돼 있어요. 이번 요청은 전체 접수되지 않았어요.",
  ALREADY_CONFIRMED: "이미 확정된 날짜가 포함돼 있어요. 이번 요청은 전체 접수되지 않았어요.",
  RECRUITMENT_PAUSED: "일시중단된 날짜가 포함돼 있어요. 최신 일정을 확인해 주세요.",
  RECRUITMENT_CLOSED: "마감된 날짜가 포함돼 있어요. 최신 일정을 확인해 주세요.",
  RECRUITMENT_CANCELLED: "모집 취소된 날짜가 포함돼 있어요. 최신 일정을 확인해 주세요.",
  SCHEDULE_STARTED: "근무가 시작된 날짜가 포함돼 있어요. 최신 일정을 확인해 주세요.",
  TIME_ZONE_UNAVAILABLE: "작업지 시간대를 확인할 수 없어 지원하지 못했어요.",
  SCHEDULE_START_TIME_UNAVAILABLE: "근무 시작 시각을 확인할 수 없어 지원하지 못했어요.",
  SCHEDULE_STATUS_UNAVAILABLE: "모집 상태를 확인할 수 없어 지원하지 못했어요.",
  APPLICATION_STATUS_UNAVAILABLE: "이전 지원 상태를 확인한 뒤 다시 지원해 주세요.",
  APPLICATION_ROUND_EXHAUSTED: "이 날짜에는 지원 회차를 더 추가할 수 없어요.",
};

export function createFarmApplyKey(): string {
  if (typeof globalThis.crypto?.randomUUID === "function") return globalThis.crypto.randomUUID();
  if (typeof globalThis.crypto?.getRandomValues !== "function")
    throw new FarmApplyError("안전한 접수 확인 정보를 만들 수 없어요. HTTPS 연결 상태를 확인해 주세요.");
  const bytes = globalThis.crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map(value => value.toString(16).padStart(2, "0")).join("");
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
}

function validOffsetTime(value: unknown): value is string {
  if (typeof value !== "string" ||
      !/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(value)) return false;
  const date = value.slice(0, 10);
  const midnight = Date.parse(date + "T00:00:00Z");
  return Number.isFinite(midnight) && new Date(midnight).toISOString().slice(0, 10) === date && Number.isFinite(Date.parse(value));
}
function parseReceipt(body: unknown, request: FarmApplyRequest, status: 200 | 201): FarmApplyResult {
  if (!object(body) || body.jobPostingId !== request.jobPostingId || !Array.isArray(body.applications) ||
      body.applications.length !== request.schedules.length) throw new FarmApplyError(uncertainMessage, status, null, true);
  const expected = new Map(request.schedules.map(row => [row.workScheduleId, row.termsVersion]));
  const ids = new Set<number>();
  const scheduleIds = new Set<number>();
  const applications = body.applications.map(value => {
    if (!object(value) || !positive(value.applicationId) || !positive(value.workScheduleId) ||
        !positive(value.applicationRound) || value.status !== "PENDING" ||
        !expected.has(value.workScheduleId) || !positive(value.appliedTermsVersion) || value.appliedTermsVersion !== expected.get(value.workScheduleId) || !validOffsetTime(value.appliedAt) ||
        ids.has(value.applicationId) || scheduleIds.has(value.workScheduleId))
      throw new FarmApplyError(uncertainMessage, status, null, true);
    ids.add(value.applicationId);
    scheduleIds.add(value.workScheduleId);
    return Object.freeze({
      applicationId: value.applicationId, workScheduleId: value.workScheduleId,
      applicationRound: value.applicationRound, status: "PENDING" as const,
      appliedTermsVersion: value.appliedTermsVersion as number, appliedAt: value.appliedAt,
    });
  });
  return Object.freeze({ status, jobPostingId: request.jobPostingId, applications: Object.freeze(applications) });
}
async function requireWorker(memberId: number, signal: AbortSignal, postStarted: boolean) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== memberId || member.role !== "WORKER")
    throw new FarmApplyError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 다시 확인해 주세요.",
      member ? 409 : 401, null, postStarted, true);
}
async function readJson(response: Response): Promise<unknown> {
  if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) return null;
  try { return await response.json(); } catch { return null; }
}

export async function applyFarmJob(memberId: number, request: FarmApplyRequest, signal?: AbortSignal): Promise<FarmApplyResult> {
  if (!object(request) || !positive(memberId) || !positive(request.jobPostingId) || !uuidV4.test(request.requestKey) ||
      !Array.isArray(request.schedules) || request.schedules.length < 1 || request.schedules.length > 100 ||
      request.schedules.some(row => !row || !positive(row.workScheduleId) || !positive(row.termsVersion)) ||
      new Set(request.schedules.map(row => row.workScheduleId)).size !== request.schedules.length)
    throw new FarmApplyError("지원할 날짜를 1~100개 선택해 주세요.", 400, "INVALID_REQUEST");

  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20_000);
  let postStarted = false;
  try {
    await requireWorker(memberId, controller.signal, false);
    const csrf = await getFarmCsrfHeaders(controller.signal);
    const csrfEntries = Object.entries(csrf);
    if (csrfEntries.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(csrfEntries[0][0].toLowerCase()))
      throw new FarmApplyError("지원 요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    // CSRF를 받는 동안에도 계정이 바뀔 수 있어 POST 직전 다시 확인한다.
    await requireWorker(memberId, controller.signal, false);
    if (controller.signal.aborted) throw new FarmApplyError("지원 요청 전에 연결이 중단됐어요. 다시 시도해 주세요.");
    postStarted = true;
    const response = await fetch("/api/farm/job-postings/" + request.jobPostingId + "/applications", {
      method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", ...csrf, "Content-Type": "application/json", "Idempotency-Key": request.requestKey },
      body: JSON.stringify({ schedules: request.schedules.map(row => ({ workScheduleId: row.workScheduleId, termsVersion: row.termsVersion })) }),
    });
    const body = await readJson(response);
    await requireWorker(memberId, controller.signal, true);
    if (controller.signal.aborted) throw new FarmApplyError(uncertainMessage, null, null, true);
    if (response.status === 200 || response.status === 201) return parseReceipt(body, request, response.status);
    const code = object(body) && typeof body.code === "string" ? body.code : null;
    if (response.status === 401 || response.status === 403)
      throw new FarmApplyError(response.status === 401 ? "로그인이 만료됐어요. 로그인 상태를 다시 확인해 주세요." :
        "요청 권한이나 보안 확인이 만료됐어요. 로그인 상태를 확인한 뒤 다시 시도해 주세요.",
        response.status, code, false, true);
    // APPLICATION_CONFLICT와 5xx는 서버 계약상 같은 키로 확인한다. 알 수 없는 응답도 새 키를 만들지 않는다.
    if ([400, 404, 409, 415].includes(response.status) && code && rejectionMessages[code])
      throw new FarmApplyError(rejectionMessages[code], response.status, code);
    throw new FarmApplyError(uncertainMessage, response.status, code, true);
  } catch (error) {
    if (error instanceof FarmApplyError)
      throw new FarmApplyError(error.message, error.status, error.code, error.outcomeUnknown, error.sessionChanged, postStarted);
    if (error instanceof FarmAuthError)
      throw new FarmApplyError(postStarted ? uncertainMessage : error.message, error.status, null, postStarted,
        error.status === 401 || error.status === 403, postStarted);
    throw new FarmApplyError(postStarted ? uncertainMessage : "지원 요청을 보내지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.",
      null, null, postStarted, false, postStarted);
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}
