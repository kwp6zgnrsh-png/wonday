import { getInsuranceCsrfHeaders, InsuranceAuthError } from "./insuranceAuthApi";

export type PlatformLinkStatus = Readonly<{
  consentDocument?: { version: string; status: "FINAL"; title: string; text: string };
  linked: boolean;
  consentRequired: boolean;
  requiredConsentVersion: string;
  consentVersion: string | null;
  consentedAt: string | null;
}>;
export type PlatformLinkInput = {
  platformConsentAccepted: boolean;
  consentVersion: string;
  identity: { name: string; phone: string; nationalityType: "DOMESTIC" | "FOREIGN"; identityNumber: string };
};
export class PlatformLinkError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  constructor(message: string, status: number | null = null, code: string | null = null) {
    super(message); this.name = "PlatformLinkError"; this.status = status; this.code = code;
  }
}
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const version = (value: unknown): value is string => typeof value === "string" && !!value.trim() && value.length <= 64;
const invalid = () => new PlatformLinkError("연동 정보를 확인할 수 없어요. 연동 상태를 다시 확인해 주세요.");
function parseStatus(value: unknown): PlatformLinkStatus {
  if (!object(value) || typeof value.linked !== "boolean" || typeof value.consentRequired !== "boolean" ||
      !version(value.requiredConsentVersion)) throw invalid();
  if (value.linked) {
    if (!version(value.consentVersion) || typeof value.consentedAt !== "string" ||
      !/(Z|[+-]\d{2}:\d{2})$/.test(value.consentedAt) || !Number.isFinite(Date.parse(value.consentedAt)) ||
      value.consentRequired !== (value.consentVersion !== value.requiredConsentVersion)) throw invalid();
  } else if (!value.consentRequired || value.consentVersion !== null || value.consentedAt !== null) throw invalid();
  const document = value.consentDocument;
  const consentDocument = object(document) && document.status === "FINAL" && document.version === value.requiredConsentVersion &&
    typeof document.title === "string" && !!document.title.trim() && typeof document.text === "string" && !!document.text.trim()
    ? { version: document.version as string, status: "FINAL" as const, title: document.title, text: document.text } : undefined;
  return { ...(consentDocument ? { consentDocument } : {}), linked: value.linked, consentRequired: value.consentRequired, requiredConsentVersion: value.requiredConsentVersion,
    consentVersion: value.consentVersion as string | null, consentedAt: value.consentedAt as string | null };
}
const errors: Record<string, string> = {
  CONSENT_VERSION_MISMATCH: "동의 내용이 변경됐어요. 연동 상태를 다시 확인하고 새 동의 내용에 동의해 주세요.",
  NATIONALITY_TYPE_MISMATCH: "보험 회원의 내·외국인 구분과 입력 정보가 달라요. 회원 정보를 확인해 주세요.",
  PLATFORM_LINK_CONFLICT: "다른 보험 계정에 연결된 농업 계정이거나 기존 연결과 달라요. 계정을 확인해 주세요.",
  WORKER_IDENTITY_NOT_MATCHED: "입력한 정보와 일치하는 농업 근로자 계정을 찾지 못했어요. 이름·전화번호·등록번호를 확인해 주세요.",
  WORKER_IDENTITY_AMBIGUOUS: "농업 근로자 계정을 하나로 확인할 수 없어요. 농업 플랫폼에 등록한 정보를 확인해 주세요.",
  INVALID_REQUEST: "본인 확인 정보의 입력 형식을 확인해 주세요.",
  INVALID_PLATFORM_RESPONSE: "농업 플랫폼의 확인 응답을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.",
  FOREIGN_VERIFICATION_NOT_READY: "외국인 근로자 확인 연결이 아직 준비되지 않았어요. 잠시 후 다시 시도해 주세요.",
  FARM_SERVICE_UNAVAILABLE: "농업 플랫폼에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.",
};
async function request(init: RequestInit, signal?: AbortSignal): Promise<PlatformLinkStatus> {
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/platform/link", { ...init, credentials: "same-origin", cache: "no-store",
      redirect: "error", signal: controller.signal, headers: { Accept: "application/json", ...init.headers } });
    if (response.status !== 200) {
      if (response.status === 401) throw new PlatformLinkError("보험 로그인이 만료됐어요. 다시 로그인해 주세요.", 401);
      let code: string | null = null;
      if (response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        try {
          const error: unknown = await response.json();
          if (object(error) && typeof error.code === "string" && Object.hasOwn(errors, error.code)) code = error.code;
        } catch { /* 오류 본문이 깨져도 HTTP 401/403 등의 상태는 유지한다. */ }
      }
      if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
      // 원격 message에는 식별정보가 섞일 수 있어 화면·로그에 전달하지 않는다.
      const message = response.status === 401 ? "보험 로그인이 만료됐어요. 다시 로그인해 주세요." :
        response.status === 403 ? "요청 권한이나 확인 정보가 유효하지 않아요. 다시 로그인한 뒤 시도해 주세요." :
        code ? errors[code] : response.status === 400 ? "동의 여부와 본인 확인 정보를 확인해 주세요." :
        "연동을 확인하지 못했어요. 잠시 후 다시 시도해 주세요.";
      throw new PlatformLinkError(message, response.status, code);
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalid();
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parseStatus(value);
  } catch (error) {
    if (signal?.aborted || error instanceof PlatformLinkError) throw error;
    throw new PlatformLinkError("보험 서버에 연결하지 못했어요. 연동 상태를 다시 확인해 주세요.");
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export function getPlatformLink(signal?: AbortSignal): Promise<PlatformLinkStatus> { return request({ method: "GET" }, signal); }

export async function registerPlatformLink(input: PlatformLinkInput, signal?: AbortSignal): Promise<PlatformLinkStatus> {
  const identity = input.identity;
  const name = identity.name.trim();
  const phone = identity.phone.replace(/[\s-]/g, "");
  const identityNumber = identity.identityNumber.replace(/[\s-]/g, "");
  const controlCharacter = Array.from(name).some(character => { const code = character.codePointAt(0)!; return code < 32 || code >= 127 && code <= 159; });
  if (input.platformConsentAccepted !== true || !version(input.consentVersion) || !name || name.length > 100 || controlCharacter ||
      !/^\d{10,11}$/.test(phone) || !/^\d{13}$/.test(identityNumber) || !["DOMESTIC", "FOREIGN"].includes(identity.nationalityType)) {
    throw new PlatformLinkError("동의 여부와 이름·전화번호·등록번호의 입력 형식을 확인해 주세요.", 400);
  }
  let headers: Record<string, string>;
  try { headers = await getInsuranceCsrfHeaders(signal); }
  catch (error) {
    if (signal?.aborted) throw error;
    throw new PlatformLinkError("요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.", error instanceof InsuranceAuthError ? error.status : null);
  }
  const status = await request({ method: "POST", headers: { ...headers, "Content-Type": "application/json" },
    body: JSON.stringify({ platformConsentAccepted: true, consentVersion: input.consentVersion,
      identity: { name, phone, nationalityType: identity.nationalityType, identityNumber } }) }, signal);
  if (!status.linked || status.consentRequired || status.consentVersion !== input.consentVersion) throw invalid();
  return status;
}
