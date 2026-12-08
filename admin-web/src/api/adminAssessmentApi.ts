import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminIdentity } from "./adminClaimApi";

// 위험지수 계산 요청(관리자 재요청)과 상태 조회. 계산 자체는 서버와 워커가 담당한다.
export type AssessmentJob = { jobId: number; requestId: string; claimCaseId: number; targetIndex: "R1" | "R2"; status: string;
  assessmentId: number | null; errorCode: string | null; requestedAt: string; completedAt: string | null };

const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const time = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const code = (value: unknown): value is string => typeof value === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(value);
const uuid = (value: unknown): value is string => typeof value === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const invalid = () => new AdminApiError("계산 요청 응답을 확인하지 못했어요. 새로고침해 주세요.");

export const assessmentMessages: Record<string, string> = {
  ASSESSMENT_ALREADY_REQUESTED: "이미 계산 중인 요청이 있어요. 결과를 기다려 주세요.",
  CLAIM_NOT_REVIEWING: "심사 대기 중인 접수만 다시 계산할 수 있어요.",
  CLAIM_STATION_REQUIRED: "관측소가 선정돼야 계산할 수 있어요.",
  INVALID_ASSESSMENT_INPUT: "저장된 기상 자료로 계산 요청을 만들 수 없어요. 기상 자료를 확인해 주세요.",
  WEATHER_OBSERVATION_CONFLICT: "같은 시각의 관측값이 서로 달라 계산 요청을 만들 수 없어요.",
  INVALID_WEATHER_OBSERVATION_SOURCE: "관측 원본을 확인해야 계산할 수 있어요.",
  UNSUPPORTED_WEATHER_REASON: "기상 사유가 아닌 접수는 계산할 수 없어요.",
  UNSUPPORTED_WORK_WINDOW: "근무 시간 정보로 계산 구간을 만들 수 없어요.",
  UNSUPPORTED_WORK_TIMEZONE: "근무 시간대를 확인해야 계산할 수 있어요.",
  WORK_GROUP_REQUIRED: "약정 작업군이 있어야 계산할 수 있어요.",
  ASSESSMENT_SOURCE_CHANGED: "계산 준비 중 접수 자료가 바뀌었어요. 다시 요청해 주세요.",
  ASSESSMENT_REQUEST_NOT_FOUND: "계산 요청을 찾을 수 없어요. 새로고침해 주세요.",
  CLAIM_NOT_FOUND: "접수 건을 찾을 수 없어요.",
};

export function parseAssessmentJob(value: unknown, claimId?: number): AssessmentJob {
  if (!object(value) || !id(value.jobId) || !uuid(value.requestId) || !id(value.claimCaseId) || claimId !== undefined && value.claimCaseId !== claimId ||
      value.targetIndex !== "R1" && value.targetIndex !== "R2" || !code(value.status) ||
      value.assessmentId !== null && !id(value.assessmentId) || value.errorCode !== null && !code(value.errorCode) ||
      !time(value.requestedAt) || value.completedAt !== null && !time(value.completedAt)) throw invalid();
  return { jobId: value.jobId, requestId: value.requestId, claimCaseId: value.claimCaseId, targetIndex: value.targetIndex, status: value.status,
    assessmentId: value.assessmentId as number | null, errorCode: value.errorCode as string | null, requestedAt: value.requestedAt,
    completedAt: value.completedAt as string | null };
}

// 같은 요청 키는 서버가 같은 요청으로 처리한다(재처리 200). 새 재요청은 호출부가 새 키를 만든다.
export async function requestAssessment(claimId: number, adminId: number, requestKey: string, signal: AbortSignal): Promise<AssessmentJob> {
  if (!id(claimId) || !uuid(requestKey)) throw new AdminApiError("접수 번호와 요청 키를 확인해 주세요.", 400);
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요.", 403);
  const csrf = await adminRequest("auth/csrf", value => {
    if (!object(value) || value.headerName !== "X-CSRF-TOKEN" || typeof value.token !== "string" || !value.token || value.token.length > 2048 || /[\r\n]/.test(value.token)) throw new AdminApiError("접속 정보를 다시 확인해 주세요.");
    return { "X-CSRF-TOKEN": value.token };
  }, signal);
  return adminRequest(`admin/claims/${claimId}/assessment-requests`, value => parseAssessmentJob(value, claimId), signal, assessmentMessages,
    { method: "POST", headers: { ...csrf, "Idempotency-Key": requestKey }, successStatus: [202, 200] });
}

export function getAssessmentJob(requestId: string, claimId: number, signal: AbortSignal): Promise<AssessmentJob> {
  if (!uuid(requestId)) return Promise.reject(new AdminApiError(assessmentMessages.ASSESSMENT_REQUEST_NOT_FOUND, 400));
  return adminRequest(`admin/assessment-requests/${requestId}`, value => parseAssessmentJob(value, claimId), signal, assessmentMessages);
}
