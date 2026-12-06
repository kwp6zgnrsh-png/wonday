import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminIdentity } from "./adminClaimApi";
import { weatherMessages, weatherToday } from "./adminWeatherApi";

export type WeatherBatchTarget = { stationCode: string; observationDate: string; state: "PENDING" | "WAITING" | "RUNNING" | "SUCCEEDED" | "FAILED";
  waitReason: string | null; errorCode: string | null; jobId: number | null; attemptId: number | null; collectionId?: number | null; sourceReused?: boolean };
export type WeatherBatch = { date: string; asOf: string; state: "NOT_STARTED" | "RUNNING" | "SUCCEEDED" | "COMPLETED_WITH_FAILURES";
  total: number; succeeded: number; failed: number; pending: number; waiting: number; running: number; successRate: number; targets: WeatherBatchTarget[] };
const invalid = () => new AdminApiError("수집 진행 응답을 확인하지 못했어요. 다시 조회해 주세요.");
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const count = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) >= 0;
export const validBatchDate = (v: string) => /^\d{4}-\d{2}-\d{2}$/.test(v) && v > "0001-01-01" && Number.isFinite(Date.parse(v)) && new Date(v).toISOString().slice(0, 10) === v;
function validateDate(date: string) {
  if (!validBatchDate(date) || date > weatherToday()) throw new AdminApiError(weatherMessages.INVALID_WEATHER_DATE, 400);
}
export function parseWeatherBatch(value: unknown, date: string): WeatherBatch {
  if (!object(value) || value.date !== date || value.asOf !== date + "T18:00:00+09:00" || !Array.isArray(value.targets)) throw invalid();
  for (const key of ["total", "succeeded", "failed", "pending", "waiting", "running", "successRate"]) if (!count(value[key])) throw invalid();
  const v = value as unknown as WeatherBatch;
  if (!v.total || v.succeeded + v.failed + v.pending + v.waiting + v.running !== v.total || v.successRate !== Math.round(v.succeeded * 100 / v.total) || v.targets.length > v.total) throw invalid();
  const previous = new Date(Date.parse(date) - 86400000).toISOString().slice(0, 10);
  const seen = new Set<string>();
  for (const target of v.targets) {
    if (!object(target) || typeof target.stationCode !== "string" || !/^[A-Z0-9]{1,10}$/.test(target.stationCode)
      || ![date, previous].includes(target.observationDate) || !["PENDING", "WAITING", "RUNNING", "SUCCEEDED", "FAILED"].includes(target.state)
      || ![target.waitReason, target.errorCode].every(v => v === null || typeof v === "string")
      || ![target.jobId, target.attemptId].every(v => v === null || count(v) && v > 0)
      || target.collectionId !== undefined && !(target.collectionId === null || count(target.collectionId) && target.collectionId > 0)) throw invalid();
    const key = target.stationCode + ":" + target.observationDate;
    if(target.sourceReused!==undefined&&typeof target.sourceReused!=="boolean")throw invalid();
    if (seen.has(key)) throw invalid(); seen.add(key);
  }
  for (const [field, state] of [["succeeded", "SUCCEEDED"], ["failed", "FAILED"], ["waiting", "WAITING"], ["running", "RUNNING"]] as const)
    if (v[field] !== v.targets.filter(t => t.state === state).length) throw invalid();
  const expected = v.targets.length === 0 ? "NOT_STARTED" : v.succeeded + v.failed === v.total ? v.failed ? "COMPLETED_WITH_FAILURES" : "SUCCEEDED" : "RUNNING";
  if (v.state !== expected) throw invalid();
  return v;
}
const messages = { ...weatherMessages, WEATHER_BATCH_IN_PROGRESS: "선택한 날짜의 수집이 진행 중이에요. 상태를 확인해 주세요.", WEATHER_SERVICE_NOT_CONFIGURED: "서버에 기상 API 인증키가 설정되지 않았어요." };
export function getWeatherBatch(date: string, signal?: AbortSignal) {
  validateDate(date);
  return adminRequest("admin/weather/batches?date=" + encodeURIComponent(date), v => parseWeatherBatch(v, date), signal, messages);
}
export async function startWeatherBatch(date: string, retryFailed: boolean, adminId: number, signal?: AbortSignal, forceRefresh = false, refreshKey?: string) {
  validateDate(date);
  const checkIdentity = async () => { if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요. 접근 상태를 다시 확인해 주세요.", 403); };
  await checkIdentity();
  const csrf = await adminRequest("auth/csrf", v => {
    if (!object(v) || v.headerName !== "X-CSRF-TOKEN" || typeof v.token !== "string" || !v.token || v.token.length > 2048 || /[\r\n]/.test(v.token)) throw invalid();
    return v.token;
  }, signal);
  await checkIdentity();
  if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
  return adminRequest("admin/weather/batches", v => parseWeatherBatch(v, date), signal, messages, {
    method: "POST", successStatus: 202, headers: { "X-CSRF-TOKEN": csrf, "Content-Type": "application/json" }, body: JSON.stringify(forceRefresh ? { date, retryFailed: false, forceRefresh: true, refreshKey } : { date, retryFailed }),
  });
}
