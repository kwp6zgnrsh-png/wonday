import { getInsuranceCsrfHeaders, InsuranceAuthError } from "./insuranceAuthApi";
import type { PlatformLinkInput } from "./insurancePlatformLinkApi";

export type InsuranceContract = Readonly<{
  id: number; productVersionId: number; productName: string; versionNo: number;
  acceptedAt: string; coverageFrom: string; coverageTo: string; status: string; termsText: string;
}>;
export type ContractEnrollmentInput = {
  productVersionId: number; termsAccepted: boolean; platformConsentAccepted: boolean; consentVersion: string;
  // 생략하면 서버가 회원가입 때 저장한 본인정보로 농업 근로자를 확인한다.
  identity?: PlatformLinkInput["identity"];
};
export class InsuranceContractError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  readonly outcomeUnknown: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, outcomeUnknown = false) {
    super(message); this.name = "InsuranceContractError"; this.status = status; this.code = code; this.outcomeUnknown = outcomeUnknown;
  }
}
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const positiveId = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown): value is string => typeof value === "string" && !!value.trim();
const instant = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));

function parseContract(value: unknown): InsuranceContract {
  if (!object(value) || !positiveId(value.id) || !positiveId(value.productVersionId) || !positiveId(value.versionNo) || !text(value.productName) ||
      !instant(value.acceptedAt) || !instant(value.coverageFrom) || !instant(value.coverageTo) || !text(value.status) || typeof value.termsText !== "string" ||
      Date.parse(value.coverageFrom) >= Date.parse(value.coverageTo) || Date.parse(value.acceptedAt) >= Date.parse(value.coverageTo)) {
    throw new InsuranceContractError("계약 응답을 확인할 수 없어요. 내 계약을 다시 조회해 주세요.");
  }
  return { id: value.id, productVersionId: value.productVersionId, productName: value.productName, versionNo: value.versionNo,
    acceptedAt: value.acceptedAt, coverageFrom: value.coverageFrom, coverageTo: value.coverageTo, status: value.status, termsText: value.termsText };
}
const errorMessages: Record<string, string> = {
  CONSENT_VERSION_MISMATCH: "농업 정보 동의 버전이 변경됐어요. 최신 내용을 확인하고 다시 동의해 주세요.",
  WORKER_IDENTITY_NOT_MATCHED: "회원가입 때 입력한 본인정보가 농업 플랫폼에 등록한 정보와 일치하지 않아요.",
  IDENTITY_REQUIRED: "회원가입 때 저장된 본인정보가 없어 가입할 수 없어요. 농업 계정 연동에서 본인 확인을 먼저 해 주세요.",
  WORKER_IDENTITY_AMBIGUOUS: "농업 근로자 계정을 하나로 확인할 수 없어요. 등록 정보를 확인해 주세요.",
  NATIONALITY_TYPE_MISMATCH: "보험 회원의 내·외국인 구분과 입력 정보가 달라요.",
  FOREIGN_VERIFICATION_NOT_READY: "외국인 본인 확인 연결이 아직 준비되지 않았어요.",
  FARM_SERVICE_UNAVAILABLE: "농업 플랫폼에서 본인정보를 확인하지 못했어요. 잠시 후 다시 시도해 주세요.",
  INVALID_PLATFORM_RESPONSE: "농업 플랫폼의 본인 확인 응답을 처리하지 못했어요.",
};
async function request<T>(path: string, parse: (value: unknown) => T, init: RequestInit, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000); const mutation = init.method === "POST";
  try {
    const response = await fetch("/api/insurance/contracts" + path, { ...init, credentials: "same-origin", cache: "no-store", redirect: "error",
      headers: { Accept: "application/json", ...init.headers }, signal: controller.signal });
    if (response.status !== (mutation ? 201 : 200)) {
      // 만료 상태는 오류 본문 수신을 기다리지 않고 앱 인증에 전달한다.
      if (response.status === 401) throw new InsuranceContractError("보험 로그인이 만료됐어요. 다시 로그인해 주세요.", 401);
      let code: string | null = null;
      if (response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        try { const value: unknown = await response.json(); if (object(value) && typeof value.code === "string" && Object.hasOwn(errorMessages, value.code)) code = value.code; }
        catch { /* 오류 본문이 잘못되어도 HTTP 상태를 보존한다. */ }
      }
      if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
      const message = response.status === 401 ? "보험 로그인이 만료됐어요. 다시 로그인해 주세요." :
        response.status === 403 ? "가입 권한이나 요청 확인 정보가 유효하지 않아요. 로그인 상태를 다시 확인해 주세요." :
        code ? errorMessages[code] : response.status === 409 ? "이미 가입한 상품이 있거나 상품 조건이 변경됐어요. 내 계약과 상품 정보를 확인해 주세요." :
        response.status === 400 ? "약관 동의와 본인 확인 정보의 입력 형식을 확인해 주세요." :
        response.status === 404 ? "상품 또는 계약 정보를 찾을 수 없어요. 상품 목록과 내 계약을 다시 확인해 주세요." :
        "계약 요청을 확인하지 못했어요. 내 계약을 조회해 주세요.";
      throw new InsuranceContractError(message, response.status, code, mutation && ![400, 401, 403, 404, 409].includes(response.status));
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw new Error("Invalid content type");
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted) throw error;
    if (error instanceof InsuranceContractError && (error.status !== null || !mutation)) throw error;
    throw new InsuranceContractError(mutation ? "가입 결과를 확인하지 못했어요. 다시 가입하기 전에 내 계약을 확인해 주세요." :
      "계약을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.", null, null, mutation);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export function getInsuranceContracts(signal?: AbortSignal): Promise<InsuranceContract[]> {
  return request("", value => {
    if (!Array.isArray(value)) throw new InsuranceContractError("계약 목록을 확인할 수 없어요.");
    const contracts = value.map(parseContract);
    if (new Set(contracts.map(contract => contract.id)).size !== contracts.length) throw new InsuranceContractError("계약 목록을 확인할 수 없어요.");
    return contracts;
  }, { method: "GET" }, signal);
}
export async function enrollInsuranceContract(input: ContractEnrollmentInput, signal?: AbortSignal): Promise<InsuranceContract> {
  const { identity } = input;
  if (!positiveId(input.productVersionId) || input.termsAccepted !== true || input.platformConsentAccepted !== true || !text(input.consentVersion) || input.consentVersion.length > 64) {
    throw new InsuranceContractError("약관 동의와 본인 확인 정보의 입력 형식을 확인해 주세요.", 400);
  }
  let checkedIdentity: { name: string; phone: string; identityNumber: string; nationalityType: string } | undefined;
  if (identity) {
    const name = identity.name.trim(); const phone = identity.phone.replace(/[\s-]/g, ""); const identityNumber = identity.identityNumber.replace(/[\s-]/g, "");
    const controls = Array.from(name).some(character => { const code = character.codePointAt(0)!; return code < 32 || code >= 127 && code <= 159; });
    if (!name || name.length > 100 || controls || !/^\d{10,11}$/.test(phone) || !/^\d{13}$/.test(identityNumber) || !["DOMESTIC", "FOREIGN"].includes(identity.nationalityType)) {
      throw new InsuranceContractError("약관 동의와 본인 확인 정보의 입력 형식을 확인해 주세요.", 400);
    }
    checkedIdentity = { name, phone, identityNumber, nationalityType: identity.nationalityType };
  }
  let headers: Record<string, string>;
  try { headers = await getInsuranceCsrfHeaders(signal); }
  catch (error) {
    if (signal?.aborted) throw error;
    throw new InsuranceContractError("가입 요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.", error instanceof InsuranceAuthError ? error.status : null);
  }
  return request("", value => {
    const contract = parseContract(value);
    if (contract.productVersionId !== input.productVersionId || !["ACTIVE", "PENDING"].includes(contract.status)) throw new Error("Unexpected created contract");
    return contract;
  }, { method: "POST", headers: { ...headers, "Content-Type": "application/json" }, body: JSON.stringify({
    productVersionId: input.productVersionId, termsAccepted: true, platformConsentAccepted: true, consentVersion: input.consentVersion,
    ...(checkedIdentity ? { identity: checkedIdentity } : {}),
  }) }, signal);
}
