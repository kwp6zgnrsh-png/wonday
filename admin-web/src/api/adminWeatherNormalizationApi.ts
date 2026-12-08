import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminIdentity } from "./adminClaimApi";

// 저장된 기상 원본을 10분 관측값으로 정리(정규화)한 결과. 위험지수 계산은 정리된 관측값만 사용한다.
export type WeatherNormalization = { collectionId: number; state: "SUCCEEDED" | "FAILED" | "PENDING"; rowCount: number; errorCode: string | null;
  normalizedAt: string | null; storageFailureCount: number; nextAttemptAt: string | null; lastStorageErrorCode: string | null };

const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const count = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) >= 0;
const time = (value: unknown) => value === null || typeof value === "string" && /^\d{4}-\d{2}-\d{2}T.+(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const code = (value: unknown) => value === null || typeof value === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(value);
const invalid = () => new AdminApiError("관측값 정리 상태를 확인하지 못했어요. 다시 조회해 주세요.");

// 실패 사유별 안내. 원본 자체를 읽지 못한 경우는 다시 정리해도 같은 결과라 재수집을 안내한다.
export const normalizationReasons: Record<string, string> = {
  INVALID_WEATHER_OBSERVATION_SOURCE: "저장된 원본을 관측값으로 읽지 못했어요. 같은 원본을 다시 정리해도 결과가 같으니 원본을 다시 수집해 주세요.",
  WEATHER_OBSERVATION_STATION_NOT_FOUND: "관측소 기준정보에 없는 관측소예요. 관측소를 등록한 뒤 다시 정리해 주세요.",
};
export const normalizationRetryable = (errorCode: string | null) => errorCode !== "INVALID_WEATHER_OBSERVATION_SOURCE";
const messages = { WEATHER_COLLECTION_NOT_FOUND: "저장된 기상 원본을 찾을 수 없어요.",
  WEATHER_OBSERVATION_LOCK_TIMEOUT: "다른 작업이 같은 원본을 정리하고 있어요. 잠시 뒤 다시 시도해 주세요." };

function parse(value: unknown, collectionId: number): WeatherNormalization {
  if (!object(value) || value.collectionId !== collectionId || !["SUCCEEDED", "FAILED", "PENDING"].includes(value.state as string) ||
      !count(value.rowCount) || value.rowCount > 144 || !code(value.errorCode) || !time(value.normalizedAt) || !count(value.storageFailureCount) ||
      !time(value.nextAttemptAt) || !code(value.lastStorageErrorCode) || value.state === "FAILED" && value.errorCode === null) throw invalid();
  return { collectionId, state: value.state as WeatherNormalization["state"], rowCount: value.rowCount, errorCode: value.errorCode as string | null,
    normalizedAt: value.normalizedAt as string | null, storageFailureCount: value.storageFailureCount, nextAttemptAt: value.nextAttemptAt as string | null,
    lastStorageErrorCode: value.lastStorageErrorCode as string | null };
}

export function getWeatherNormalization(collectionId: number, signal?: AbortSignal) {
  if (!id(collectionId)) return Promise.reject(invalid());
  return adminRequest(`admin/weather/collections/${collectionId}/normalization`, value => parse(value, collectionId), signal, messages);
}

// 서버는 실패한 원본만 다시 정리하고, 이미 성공한 원본은 그대로 돌려준다. 같은 원본은 서버가 잠가 순서대로 처리한다.
export async function retryWeatherNormalization(collectionId: number, adminId: number, signal?: AbortSignal) {
  if (!id(collectionId)) throw invalid();
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요. 접근 상태를 다시 확인해 주세요.", 403);
  const csrf = await adminRequest("auth/csrf", value => {
    if (!object(value) || value.headerName !== "X-CSRF-TOKEN" || typeof value.token !== "string" || !value.token || value.token.length > 2048 || /[\r\n]/.test(value.token)) throw invalid();
    return value.token;
  }, signal);
  return adminRequest(`admin/weather/collections/${collectionId}/normalization`, value => parse(value, collectionId), signal, messages,
    { method: "POST", headers: { "X-CSRF-TOKEN": csrf } });
}
