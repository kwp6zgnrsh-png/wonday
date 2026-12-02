import { getInsuranceCsrfHeaders, InsuranceAuthError } from "./insuranceAuthApi";

export type SalaryRewardCheck = Readonly<{
  id: number; result: "ELIGIBLE" | "INELIGIBLE" | "UNAVAILABLE";
  reasonCode: "WOORI_SALARY_ACCOUNT" | "OTHER_BANK" | "NO_SALARY_ACCOUNT" | "QUERY_FAILED";
  registered: boolean | null; bankCode: string | null; sourceErrorCode: string | null;
  ruleVersion: string; checkedAt: string; recordedAt: string;
}>;
export class SalaryRewardError extends Error {
  readonly status: number | null; readonly code: string | null; readonly outcomeUnknown: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, outcomeUnknown = false) {
    super(message); this.name = "SalaryRewardError"; this.status = status; this.code = code; this.outcomeUnknown = outcomeUnknown;
  }
}
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const instant = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const sourceErrors = ["FARM_SERVICE_UNAVAILABLE", "WORKER_NOT_FOUND", "INVALID_PLATFORM_RESPONSE", "SALARY_ACCOUNT_QUERY_NOT_READY"];
const messages: Record<string, string> = {
  PLATFORM_LINK_REQUIRED: "농업 계정을 먼저 연동해 주세요.",
  PLATFORM_LINK_CHANGED: "확인 중 농업 계정 연결이 변경됐어요. 연동 상태를 다시 확인해 주세요.",
  WORKER_ACCOUNT_REQUIRED: "근로자 보험 계정으로 로그인 상태를 확인해 주세요.",
};
function parseCheck(value: unknown): SalaryRewardCheck {
  const invalid = () => new SalaryRewardError("확인 결과를 처리하지 못했어요. 요청 결과를 다시 확인해 주세요.", null, null, true);
  if (!object(value) || !Number.isSafeInteger(value.id) || (value.id as number) <= 0 || value.ruleVersion !== "salary-woori-v1" ||
      !instant(value.checkedAt) || !instant(value.recordedAt) || Date.parse(value.recordedAt) < Date.parse(value.checkedAt)) throw invalid();
  // 조회 실패를 미등록으로 바꾸거나, 모순된 은행·판정을 대상 결과로 표시하지 않는다.
  const eligible = value.result === "ELIGIBLE" && value.reasonCode === "WOORI_SALARY_ACCOUNT" && value.registered === true && value.bankCode === "020" && value.sourceErrorCode === null;
  const otherBank = value.result === "INELIGIBLE" && value.reasonCode === "OTHER_BANK" && value.registered === true &&
    typeof value.bankCode === "string" && /^\d{3}$/.test(value.bankCode) && value.bankCode !== "020" && value.sourceErrorCode === null;
  const unregistered = value.result === "INELIGIBLE" && value.reasonCode === "NO_SALARY_ACCOUNT" && value.registered === false && value.bankCode === null && value.sourceErrorCode === null;
  const unavailable = value.result === "UNAVAILABLE" && value.reasonCode === "QUERY_FAILED" && value.registered === null && value.bankCode === null &&
    typeof value.sourceErrorCode === "string" && sourceErrors.includes(value.sourceErrorCode);
  if (!eligible && !otherBank && !unregistered && !unavailable) throw invalid();
  return { id: value.id as number, result: value.result as SalaryRewardCheck["result"], reasonCode: value.reasonCode as SalaryRewardCheck["reasonCode"],
    registered: value.registered as boolean | null, bankCode: value.bankCode as string | null, sourceErrorCode: value.sourceErrorCode as string | null,
    ruleVersion: value.ruleVersion, checkedAt: value.checkedAt, recordedAt: value.recordedAt };
}
export async function checkSalaryReward(requestKey: string, signal?: AbortSignal): Promise<SalaryRewardCheck> {
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(requestKey)) {
    throw new SalaryRewardError("요청 확인 정보를 생성하지 못했어요. 다시 시도해 주세요.", 400);
  }
  let csrf: Record<string, string>;
  try { csrf = await getInsuranceCsrfHeaders(signal); }
  catch (error) {
    if (signal?.aborted) throw error;
    throw new SalaryRewardError("요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.", error instanceof InsuranceAuthError ? error.status : null);
  }
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/rewards/salary-account/checks", { method: "POST", credentials: "same-origin", cache: "no-store",
      redirect: "error", signal: controller.signal, headers: { Accept: "application/json", ...csrf, "Idempotency-Key": requestKey.toLowerCase() } });
    if (response.status !== 200) {
      if (response.status === 401) throw new SalaryRewardError("보험 로그인이 만료됐어요. 다시 로그인해 주세요.", 401);
      let code: string | null = null;
      if (response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        try { const error: unknown = await response.json(); if (object(error) && typeof error.code === "string" && Object.hasOwn(messages, error.code)) code = error.code; }
        catch { /* 오류 본문이 깨져도 인증·권한 등의 HTTP 상태는 유지한다. */ }
      }
      if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
      const message = response.status === 401 ? "보험 로그인이 만료됐어요. 로그인 상태를 다시 확인해 주세요." :
        response.status === 403 ? "확인 권한이나 요청 정보가 유효하지 않아요. 보험 로그인 상태를 확인해 주세요." :
        code ? messages[code] : response.status === 409 ? "농업 계정 연결을 다시 확인해 주세요." :
        "리워드 대상 여부를 확인하지 못했어요. 요청 결과를 다시 확인해 주세요.";
      throw new SalaryRewardError(message, response.status, code, ![400, 401, 403, 409].includes(response.status));
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw new Error("Invalid response type");
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parseCheck(value);
  } catch (error) {
    if (signal?.aborted || error instanceof SalaryRewardError) throw error;
    throw new SalaryRewardError("확인 요청의 결과를 받지 못했어요. 요청 결과를 다시 확인해 주세요.", null, null, true);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
