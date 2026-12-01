import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminIdentity } from "./adminClaimApi";
import type { CursorPage } from "./adminClaimApi";

export type WeatherState = "RUNNING" | "SUCCEEDED" | "FAILED";
export type WeatherJob = { id: number; stationCode: string; observationDate: string; state: WeatherState; attemptCount: number;
  lastErrorCode: string | null; lastCollectionId: number | null; leaseExpiresAt: string | null; retryable: boolean; createdAt: string; updatedAt: string };
export type WeatherAttempt = { id: number; attemptNumber: number; requestedByMemberId: number; triggerType: "COLLECT" | "RETRY";
  state: WeatherState; startedAt: string; finishedAt: string | null; errorCode: string | null; collectionId: number | null; systemRequest?: boolean };
export type WeatherCollection = { id: number; stationCode: string; observationDate: string; state: "EMPTY" | "RECEIVED";
  observationCount: number; payloadSha256: string; collectedAt: string };
export type WeatherStation = { stationCode: string; name: string; coordinatesAvailable: boolean; address: string | null;
  latitude: number | null; longitude: number | null; metadataSyncedAt: string | null };
export type WeatherFilters = { state: string; stationCode: string; date: string; limit: number };
export type WeatherCollectionTarget = { stationCode: string; date: string };
export type PendingWeatherCollection = WeatherCollectionTarget & { requestKey: string; postStarted: boolean };
export type PendingWeatherRetry = PendingWeatherCollection & { jobId: number };
// 업무 날짜는 브라우저의 지역 설정과 무관하게 GMT+9로 판단한다.
export const weatherToday = (now = new Date()) => new Date(now.getTime() + 9 * 60 * 60 * 1000).toISOString().slice(0, 10);
export const weatherMessages: Record<string, string> = {
  INVALID_WEATHER_JOB_QUERY: "수집 상태·관측소·관측일·표시 개수를 확인해 주세요.", INVALID_WEATHER_DATE: "관측일은 GMT+9 기준 오늘 또는 과거 날짜로 선택해 주세요.",
  INVALID_WEATHER_REQUEST_KEY: "재시도 요청 정보를 확인하지 못했어요.", UNSUPPORTED_WEATHER_STATION: "대상 관측소 코드를 확인해 주세요.",
  WEATHER_COLLECTION_JOB_NOT_FOUND: "수집 작업을 찾을 수 없어요.", WEATHER_COLLECTION_NOT_FOUND: "저장된 원본을 찾을 수 없어요.",
  WEATHER_COLLECTION_IN_PROGRESS: "아직 수집 중이에요. 작업 상태와 시도 이력을 새로 조회해 주세요.", WEATHER_COLLECTION_NOT_RETRYABLE: "현재 작업은 재시도할 수 없어요. 상태를 새로 조회해 주세요.",
  WEATHER_IDEMPOTENCY_KEY_REUSED: "다른 작업에 사용된 요청 키예요. 상태를 확인한 뒤 새 재시도를 요청해 주세요.",
  WEATHER_SERVICE_UNAVAILABLE: "기상 제공 서버에 연결하지 못했어요.", WEATHER_PROVIDER_REJECTED: "기상 제공 서버가 요청을 거부했어요. API 설정을 확인해 주세요.",
  INVALID_WEATHER_RESPONSE: "기상 제공 서버 응답을 확인하지 못했어요.", WEATHER_API_NOT_CONFIGURED: "서버에 기상 API 인증키가 설정되지 않았어요.",
  WEATHER_COLLECTION_ACCESS_CHANGED: "수집 중 관리자 권한이 변경됐어요.", WEATHER_COLLECTION_STORAGE_UNAVAILABLE: "수집 이력을 저장하지 못했어요. 서버 상태를 확인해 주세요.",
  WEATHER_COLLECTION_RUN_EXPIRED: "수집 실행 기한이 만료됐어요.", WEATHER_COLLECTION_RUN_SUPERSEDED: "더 새로운 수집 시도가 진행됐어요.",
  WEATHER_COLLECTION_FAILED: "수집에 실패했어요. 시도 이력을 확인해 주세요.", NOT_FOUND: "수집 자료를 찾을 수 없어요.",
};
const completedCodes = new Set(["WEATHER_SERVICE_UNAVAILABLE", "WEATHER_PROVIDER_REJECTED", "INVALID_WEATHER_RESPONSE", "WEATHER_API_NOT_CONFIGURED",
  "WEATHER_COLLECTION_ACCESS_CHANGED", "WEATHER_COLLECTION_RUN_EXPIRED", "WEATHER_COLLECTION_RUN_SUPERSEDED", "WEATHER_COLLECTION_FAILED"]);
export class WeatherRequestError extends AdminApiError {
  readonly jobId: number | null; readonly attemptId: number | null;
  constructor(message: string, status: number, code: string | null, jobId: number | null, attemptId: number | null) { super(message, status, code); this.jobId = jobId; this.attemptId = attemptId; }
}
const invalid = () => new AdminApiError("수집 응답을 확인하지 못했어요. 다시 조회해 주세요.");
type Check = (value: unknown) => boolean;
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const count = (value: unknown) => Number.isSafeInteger(value) && (value as number) >= 0;
const text = (value: unknown) => typeof value === "string" && !!value.trim();
const time = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const date = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
const code = (value: unknown) => typeof value === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(value);
const stationCode = (value: unknown) => typeof value === "string" && /^[0-9A-Z]{1,10}$/.test(value);
const state = (value: unknown) => value === "RUNNING" || value === "SUCCEEDED" || value === "FAILED";
const nullable = (check: Check): Check => value => value === null || check(value);
function pick<T>(value: unknown, fields: { [K in keyof T]: Check }): T {
  if (!object(value)) throw invalid(); const result: Record<string, unknown> = {};
  for (const [key, check] of Object.entries<Check>(fields)) { if (!check(value[key])) throw invalid(); result[key] = value[key]; }
  return result as T;
}
function job(value: unknown): WeatherJob {
  const result = pick<WeatherJob>(value, { id, stationCode, observationDate: date, state, attemptCount: count, lastErrorCode: nullable(code), lastCollectionId: nullable(id),
    leaseExpiresAt: nullable(time), retryable: value => typeof value === "boolean", createdAt: time, updatedAt: time });
  if (result.state === "RUNNING" ? result.leaseExpiresAt === null : result.leaseExpiresAt !== null || result.retryable !== (result.state === "FAILED")) throw invalid();
  if (result.state === "SUCCEEDED" && result.lastCollectionId === null) throw invalid(); return result;
}
function attempt(value: unknown): WeatherAttempt {
  const result = pick<Omit<WeatherAttempt, "systemRequest">>(value, { id, attemptNumber: id, requestedByMemberId: id, triggerType: value => value === "COLLECT" || value === "RETRY",
    state, startedAt: time, finishedAt: nullable(time), errorCode: nullable(code), collectionId: nullable(id) });
  if (result.state === "RUNNING" ? result.finishedAt !== null : result.finishedAt === null) throw invalid();
  if (result.state === "SUCCEEDED" && result.collectionId === null) throw invalid();
  if (object(value) && value.systemRequest !== undefined) {
    if (typeof value.systemRequest !== "boolean") throw invalid();
    return { ...result, systemRequest: value.systemRequest };
  }
  return result;
}
function collection(value: unknown, expected: Pick<WeatherJob, "stationCode" | "observationDate">): WeatherCollection {
  const result = pick<WeatherCollection>(value, { id, stationCode, observationDate: date, state: value => value === "EMPTY" || value === "RECEIVED", observationCount: count,
    payloadSha256: value => typeof value === "string" && /^[0-9a-f]{64}$/.test(value), collectedAt: time });
  if (result.stationCode !== expected.stationCode || result.observationDate !== expected.observationDate || (result.state === "EMPTY") !== (result.observationCount === 0)) throw invalid();
  return result;
}
function page<T extends { id: number }>(value: unknown, parse: (value: unknown) => T, limit: number, beforeId?: number): CursorPage<T> {
  if (!object(value) || !Array.isArray(value.items) || value.items.length > limit || typeof value.hasMore !== "boolean") throw invalid();
  const items = value.items.map(parse);
  if (items.some((row, i) => i > 0 && row.id >= items[i - 1].id || beforeId !== undefined && row.id >= beforeId)) throw invalid();
  if (value.hasMore ? !items.length || value.nextBeforeId !== items.at(-1)?.id : value.nextBeforeId !== null) throw invalid();
  return { items, hasMore: value.hasMore, nextBeforeId: value.nextBeforeId as number | null };
}
function requireId(value: number) { if (!id(value)) throw new AdminApiError("수집 작업 번호를 확인해 주세요.", 400); }
function query(limit: number, beforeId?: number) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100 || beforeId !== undefined && !id(beforeId)) throw new AdminApiError(weatherMessages.INVALID_WEATHER_JOB_QUERY, 400, "INVALID_WEATHER_JOB_QUERY");
  const result = new URLSearchParams({ limit: String(limit) }); if (beforeId !== undefined) result.set("beforeId", String(beforeId)); return result;
}
export function validateWeatherFilters(filters: WeatherFilters) {
  query(filters.limit);
  if (filters.state && !state(filters.state) || filters.stationCode && !stationCode(filters.stationCode) || filters.date && !date(filters.date))
    throw new AdminApiError(weatherMessages.INVALID_WEATHER_JOB_QUERY, 400, "INVALID_WEATHER_JOB_QUERY");
}
export async function getWeatherJobs(filters: WeatherFilters, beforeId?: number, signal?: AbortSignal) {
  validateWeatherFilters(filters); const params = query(filters.limit, beforeId);
  if (filters.state) params.set("state", filters.state); if (filters.stationCode) params.set("stationCode", filters.stationCode); if (filters.date) params.set("date", filters.date);
  return adminRequest("admin/weather/collection-jobs?" + params, value => page(value, job, filters.limit, beforeId), signal, weatherMessages);
}
export async function getWeatherJob(jobId: number, signal?: AbortSignal) {
  requireId(jobId); return adminRequest("admin/weather/collection-jobs/" + jobId, value => { const result = job(value); if (result.id !== jobId) throw invalid(); return result; }, signal, weatherMessages);
}
export async function getWeatherAttempts(jobId: number, beforeId?: number, signal?: AbortSignal) {
  requireId(jobId); const params = query(20, beforeId);
  return adminRequest(`admin/weather/collection-jobs/${jobId}/attempts?${params}`, value => page(value, attempt, 20, beforeId), signal, weatherMessages);
}
export async function getWeatherCollection(collectionId: number, expected: Pick<WeatherJob, "stationCode" | "observationDate">, signal?: AbortSignal) {
  requireId(collectionId);
  return adminRequest("admin/weather/collections/" + collectionId, value => {
    if (!object(value)) throw invalid(); const result = collection(value.collection, expected); if (result.id !== collectionId) throw invalid();
    return result; // 원본 XML pages와 추가 응답 필드는 화면 상태에 보관하지 않는다.
  }, signal, weatherMessages);
}
export async function getWeatherStations(signal?: AbortSignal) {
  return adminRequest("weather/stations", value => {
    if (!Array.isArray(value)) throw invalid();
    const items = value.map(row => {
      const result = pick<WeatherStation>(row, { stationCode, name: text, coordinatesAvailable: value => typeof value === "boolean", address: nullable(value => typeof value === "string"),
        latitude: nullable(value => typeof value === "number" && Number.isFinite(value) && value >= -90 && value <= 90),
        longitude: nullable(value => typeof value === "number" && Number.isFinite(value) && value >= -180 && value <= 180), metadataSyncedAt: nullable(time) });
      if (result.coordinatesAvailable ? result.latitude === null || result.longitude === null : result.latitude !== null || result.longitude !== null) throw invalid(); return result;
    });
    if (new Set(items.map(row => row.stationCode)).size !== items.length) throw invalid(); return items;
  }, signal, weatherMessages);
}
async function weatherPost(path: string, expected: Pick<WeatherJob, "stationCode" | "observationDate">, requestKey: string, adminId: number, signal?: AbortSignal, body?: string, onPostStart?: () => void) {
  requireId(adminId);
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(requestKey)) throw new AdminApiError(weatherMessages.INVALID_WEATHER_REQUEST_KEY, 400);
  // CSRF 조회 전후에 현재 관리자 ID를 확인해 다른 계정으로 전송되지 않게 한다.
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요. 접근 상태를 다시 확인해 주세요.", 403);
  const csrf = await adminRequest("auth/csrf", value => {
    if (!object(value) || value.headerName !== "X-CSRF-TOKEN" || typeof value.token !== "string" || !value.token || value.token.length > 2048 || /[\r\n]/.test(value.token)) throw invalid();
    return { headerName: value.headerName, token: value.token };
  }, signal);
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요. 접근 상태를 다시 확인해 주세요.", 403);
  if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
  onPostStart?.(); // 사전 인증 확인과 실제 POST 이후의 결과 미확인을 구분한다.
  return adminRequest(path, value => collection(value, expected), signal, weatherMessages, {
    method: "POST", headers: { [csrf.headerName]: csrf.token, "Idempotency-Key": requestKey, ...(body === undefined ? {} : { "Content-Type": "application/json" }) }, body,
    error: (message, status, code, body) => new WeatherRequestError(message, status, code,
      object(body) && id(body.jobId) ? body.jobId : null, object(body) && id(body.attemptId) ? body.attemptId : null),
  });
}
export async function retryWeatherJob(expected: WeatherJob, requestKey: string, adminId: number, signal?: AbortSignal, onPostStart?: () => void) {
  requireId(expected.id); return weatherPost(`admin/weather/collection-jobs/${expected.id}/retry`, expected, requestKey, adminId, signal, undefined, onPostStart);
}
export function validateCollectionTarget(target: WeatherCollectionTarget) {
  if (!stationCode(target.stationCode)) throw new AdminApiError(weatherMessages.UNSUPPORTED_WEATHER_STATION, 400, "UNSUPPORTED_WEATHER_STATION");
  if (!date(target.date) || target.date > weatherToday()) throw new AdminApiError(weatherMessages.INVALID_WEATHER_DATE, 400, "INVALID_WEATHER_DATE");
}
export async function collectWeather(target: WeatherCollectionTarget, requestKey: string, adminId: number, signal?: AbortSignal, onPostStart?: () => void) {
  validateCollectionTarget(target);
  return weatherPost("admin/weather/collections", { stationCode: target.stationCode, observationDate: target.date }, requestKey, adminId, signal,
    JSON.stringify({ stationCode: target.stationCode, date: target.date }), onPostStart);
}
export function retryResultIsKnown(error: unknown, jobId: number) {
  if (!(error instanceof WeatherRequestError) || !error.code) return false;
  if (error.jobId !== null && error.jobId !== jobId) return false;
  if (["INVALID_WEATHER_REQUEST_KEY", "WEATHER_COLLECTION_JOB_NOT_FOUND", "WEATHER_COLLECTION_NOT_RETRYABLE", "WEATHER_IDEMPOTENCY_KEY_REUSED"].includes(error.code)) return true;
  if (error.code === "WEATHER_COLLECTION_IN_PROGRESS") return error.jobId === jobId && error.attemptId === null; // 다른 실행에 막혔고 이번 요청은 시작되지 않았다.
  return error.jobId === jobId && error.attemptId !== null && completedCodes.has(error.code);
}

export async function getStoredRetryResult(error: unknown, jobId: number, signal?: AbortSignal): Promise<WeatherAttempt | null> {
  // 저장 장애는 실패 기록까지 롤백되어 RUNNING으로 남을 수 있다. 응답 ID만으로 종료를 단정하지 않는다.
  if (!(error instanceof WeatherRequestError) || error.code !== "WEATHER_COLLECTION_STORAGE_UNAVAILABLE" || error.jobId !== jobId || error.attemptId === null) return null;
  let beforeId: number | undefined;
  do {
    const history = await getWeatherAttempts(jobId, beforeId, signal);
    const target = history.items.find(item => item.id === error.attemptId);
    if (target) return target.state === "RUNNING" ? null : target;
    // 다른 시도의 종료는 근거가 아니다. 해당 ID가 다음 페이지에 있을 때만 계속 조회한다.
    if (!history.hasMore || history.items.at(-1)!.id < error.attemptId) return null;
    beforeId = history.nextBeforeId ?? undefined;
  } while (beforeId !== undefined);
  return null;
}

export async function getCollectionRequestResult(error: unknown, target: WeatherCollectionTarget, signal?: AbortSignal): Promise<{ known: boolean; jobId: number | null; attempt: WeatherAttempt | null }> {
  const unknown = { known: false, jobId: null, attempt: null };
  if (!(error instanceof WeatherRequestError) || !error.code) return unknown;
  if (error.jobId === null && error.attemptId === null && ["INVALID_WEATHER_REQUEST_KEY", "INVALID_WEATHER_DATE", "UNSUPPORTED_WEATHER_STATION", "WEATHER_IDEMPOTENCY_KEY_REUSED"].includes(error.code)) return { ...unknown, known: true };
  if (error.jobId === null) return unknown;
  // 신규 수집은 작업 ID가 미정이므로 응답의 관측소·날짜가 요청 대상인지 먼저 확인한다.
  const job = await getWeatherJob(error.jobId, signal);
  if (job.stationCode !== target.stationCode || job.observationDate !== target.date) throw invalid();
  const stored = await getStoredRetryResult(error, job.id, signal);
  return { known: stored !== null || retryResultIsKnown(error, job.id), jobId: job.id, attempt: stored };
}
