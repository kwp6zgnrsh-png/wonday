export type InsuranceRole = "WORKER" | "ADMIN";
export type InsuranceNationalityType = "DOMESTIC" | "FOREIGN" | null;
export type InsuranceSessionMember = Readonly<{
  id: number;
  name: string;
  role: InsuranceRole;
  nationalityType: InsuranceNationalityType;
}>;

export class InsuranceAuthError extends Error {
  readonly status: number | null;
  constructor(message: string, status: number | null = null) {
    super(message);
    this.name = "InsuranceAuthError";
    this.status = status;
  }
}

const authBase = "/api/insurance/auth";

// 응답 본문을 읽을 때까지 중단 신호·시간 제한을 유지한다. 토큰·비밀번호는 메모리에서만 사용한다.
async function request<T>(path: string, read: (response: Response) => Promise<T>,
    init: RequestInit = {}, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) controller.abort();
  else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch(authBase + path, {
      ...init,
      credentials: "same-origin",
      cache: "no-store",
      redirect: "error",
      signal: controller.signal,
      headers: { Accept: "application/json", ...init.headers },
    });
    return await read(response);
  } catch (error) {
    if (signal?.aborted || error instanceof InsuranceAuthError) throw error;
    throw new InsuranceAuthError("보험 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}

function object(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

async function json(response: Response): Promise<unknown> {
  if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
    throw new InsuranceAuthError("보험 서버 응답을 확인할 수 없어요. API 연결 설정을 확인해 주세요.", response.status);
  }
  try {
    return await response.json();
  } catch {
    throw new InsuranceAuthError("보험 서버 응답을 읽지 못했어요. 다시 시도해 주세요.", response.status);
  }
}

function failed(status: number, action: "login" | "logout" | "session" | "signup"): InsuranceAuthError {
  if (action === "signup" && status === 409) return new InsuranceAuthError("이미 사용 중인 아이디예요.", status);
  if (action === "signup" && status === 400) return new InsuranceAuthError("가입 정보를 확인해 주세요. 비밀번호는 8~72자이며 UTF-8 기준 72바이트 이하여야 해요.", status);
  if (status === 401 && action === "login") return new InsuranceAuthError("아이디와 비밀번호를 확인해 주세요.", status);
  if (status === 403) return new InsuranceAuthError("요청 확인에 실패했어요. 다시 시도해 주세요.", status);
  if (status === 404) return new InsuranceAuthError("보험 API에 연결하지 못했어요. 연결 경로를 확인해 주세요.", status);
  if (status >= 500) return new InsuranceAuthError("보험 서버가 일시적으로 응답하지 못했어요. 잠시 후 다시 시도해 주세요.", status);
  return new InsuranceAuthError(action === "logout" ? "로그아웃을 완료하지 못했어요. 다시 시도해 주세요." :
    "보험 로그인 상태를 확인하지 못했어요. 다시 시도해 주세요.", status);
}

export async function getInsuranceMe(signal?: AbortSignal): Promise<InsuranceSessionMember | null> {
  return request("/me", async response => {
    if (response.status === 401) return null;
    if (response.status !== 200) throw failed(response.status, "session");
    const value = await json(response);
    if (!object(value) || !Number.isSafeInteger(value.id) || (value.id as number) <= 0 ||
        typeof value.name !== "string" || !value.name.trim() ||
        (value.role !== "WORKER" && value.role !== "ADMIN") ||
        (value.nationalityType != null && value.nationalityType !== "DOMESTIC" && value.nationalityType !== "FOREIGN")) {
      throw new InsuranceAuthError("보험 회원 정보를 확인할 수 없어요. 다시 로그인해 주세요.");
    }
    return {
      id: value.id as number,
      name: value.name,
      role: value.role,
      nationalityType: value.nationalityType == null ? null : value.nationalityType as InsuranceNationalityType,
    };
  }, {}, signal);
}

// CSRF 응답이 브라우저 금지 헤더나 기존 요청 헤더를 덮어쓰지 않도록 차단한다.
const blockedCsrfHeaderNames = new Set([
  "accept", "accept-charset", "accept-encoding",
  "access-control-request-headers", "access-control-request-method",
  "authorization", "connection", "content-length", "content-type",
  "cookie", "cookie2", "date", "dnt", "expect", "host", "keep-alive",
  "origin", "referer", "set-cookie", "te", "trailer", "transfer-encoding", "upgrade", "via",
]);
function isBlockedCsrfHeader(name: string): boolean {
  const normalized = name.toLowerCase();
  return blockedCsrfHeaderNames.has(normalized) || normalized.startsWith("proxy-") || normalized.startsWith("sec-");
}

export async function getInsuranceCsrfHeaders(signal?: AbortSignal): Promise<Record<string, string>> {
  return request("/csrf", async response => {
    if (response.status !== 200) throw failed(response.status, "session");
    const value = await json(response);
    if (!object(value) || typeof value.headerName !== "string" ||
        !/^[A-Za-z][A-Za-z0-9-]*$/.test(value.headerName) || typeof value.token !== "string" || !value.token ||
        isBlockedCsrfHeader(value.headerName)) {
      throw new InsuranceAuthError("로그인 요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    }
    return { [value.headerName]: value.token };
  }, {}, signal);
}

export async function loginInsurance(loginId: string, password: string, signal?: AbortSignal): Promise<InsuranceSessionMember> {
  const headers = await getInsuranceCsrfHeaders(signal);
  await request("/login", async response => {
    if (response.status !== 204) throw failed(response.status, "login");
  }, {
    method: "POST",
    headers: { ...headers, "Content-Type": "application/json" },
    body: JSON.stringify({ loginId: loginId.trim(), password }),
  }, signal);
  // 204만으로 화면을 인증하지 않는다. 세션이 연결된 /me 응답으로 회원·역할을 확정한다.
  const member = await getInsuranceMe(signal);
  if (!member) throw new InsuranceAuthError("로그인 세션을 확인하지 못했어요. 다시 로그인해 주세요.", 401);
  return member;
}

export async function logoutInsurance(signal?: AbortSignal): Promise<void> {
  const headers = await getInsuranceCsrfHeaders(signal);
  await request("/logout", async response => {
    if (response.status !== 204) throw failed(response.status, "logout");
  }, { method: "POST", headers }, signal);
}

export type InsuranceSignupRequest = { loginId: string; name: string; password: string; nationalityType: "DOMESTIC" | "FOREIGN"; phone?: string; identityNumber?: string; platformConsentAccepted?: boolean; consentVersion?: string; platformConsentDraft?: import("../model/platformConsentDraft").PlatformConsentDraft };

export async function signupInsurance(input: InsuranceSignupRequest, signal?: AbortSignal): Promise<void> {
  if (input.phone !== undefined || input.identityNumber !== undefined) {
    if (!/^[0-9]{10,11}$/.test(input.phone ?? '') || !/^[0-9]{13}$/.test(input.identityNumber ?? '')) {
      throw new InsuranceAuthError("전화번호와 식별번호 13자리를 확인해 주세요.", 400);
    }
  }
  const headers = await getInsuranceCsrfHeaders(signal);
  await request("/signup", async response => {
    if (response.status !== 201) {
      let code = '';
      try { const value: unknown = await response.json(); if (object(value) && typeof value.code === 'string') code = value.code; } catch { /* HTTP 상태는 유지한다. */ }
      const messages: Record<string, string> = {
        WORKER_IDENTITY_NOT_MATCHED: '인증정보가 다릅니다. 도농인력중개플랫폼에 등록된 본인정보를 확인해 주세요.',
        WORKER_IDENTITY_AMBIGUOUS: '일치하는 도농 계정을 하나로 확인하지 못했어요. 등록 정보를 확인해 주세요.',
        PLATFORM_LINK_CONFLICT: '이미 다른 보험 계정과 연결된 도농 계정이에요.',
        CONSENT_VERSION_MISMATCH: '연동 약관이 변경됐어요. 새로고침 후 약관을 다시 확인해 주세요.',
        FARM_SERVICE_UNAVAILABLE: '도농 서버에 연결하지 못했어요. 회원가입은 완료되지 않았으니 잠시 후 다시 시도해 주세요.',
        FOREIGN_VERIFICATION_NOT_READY: '외국인 본인 확인 연결이 준비되지 않았어요. 관리자에게 문의해 주세요.',
        INVALID_PLATFORM_RESPONSE: '도농 본인 확인 응답을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.',
      };
      if (Object.hasOwn(messages, code)) throw new InsuranceAuthError(messages[code], response.status);
      throw failed(response.status, "signup");
    }
    // 회원 생성과 로그인은 별개다. 가입 응답만으로 인증 상태를 만들지 않는다.
  }, { method: "POST", headers: { ...headers, "Content-Type": "application/json" },
    body: JSON.stringify({ ...input, loginId: input.loginId.trim(), name: input.name.trim() }) }, signal);
}
