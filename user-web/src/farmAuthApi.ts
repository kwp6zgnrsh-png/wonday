export type FarmRole = "WORKER" | "EMPLOYER";
export type FarmNationalityType = "DOMESTIC" | "FOREIGN" | null;
export type FarmSessionMember = Readonly<{
  id: number;
  name: string;
  role: FarmRole;
  nationalityType: FarmNationalityType;
}>;

export class FarmAuthError extends Error {
  readonly status: number | null;
  constructor(message: string, status: number | null = null) {
    super(message);
    this.name = "FarmAuthError";
    this.status = status;
  }
}

const authBase = "/api/farm/auth";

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
    if (signal?.aborted || error instanceof FarmAuthError) throw error;
    throw new FarmAuthError("농업 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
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
    throw new FarmAuthError("농업 서버 응답을 확인할 수 없어요. API 연결 설정을 확인해 주세요.", response.status);
  }
  try {
    return await response.json();
  } catch {
    throw new FarmAuthError("농업 서버 응답을 읽지 못했어요. 다시 시도해 주세요.", response.status);
  }
}

function failed(status: number, action: "login" | "logout" | "session"): FarmAuthError {
  if (status === 401 && action === "login") return new FarmAuthError("아이디와 비밀번호를 확인해 주세요.", status);
  if (status === 403) return new FarmAuthError("요청 확인에 실패했어요. 다시 시도해 주세요.", status);
  if (status === 404) return new FarmAuthError("농업 API에 연결하지 못했어요. 연결 경로를 확인해 주세요.", status);
  if (status >= 500) return new FarmAuthError("농업 서버가 일시적으로 응답하지 못했어요. 잠시 후 다시 시도해 주세요.", status);
  return new FarmAuthError(action === "logout" ? "로그아웃을 완료하지 못했어요. 다시 시도해 주세요." :
    "농업 로그인 상태를 확인하지 못했어요. 다시 시도해 주세요.", status);
}

export async function getFarmMe(signal?: AbortSignal): Promise<FarmSessionMember | null> {
  return request("/me", async response => {
    if (response.status === 401) return null;
    if (response.status !== 200) throw failed(response.status, "session");
    const value = await json(response);
    if (!object(value) || !Number.isSafeInteger(value.id) || (value.id as number) <= 0 ||
        typeof value.name !== "string" || !value.name.trim() ||
        (value.role !== "WORKER" && value.role !== "EMPLOYER") ||
        (value.nationalityType != null && value.nationalityType !== "DOMESTIC" && value.nationalityType !== "FOREIGN")) {
      throw new FarmAuthError("농업 회원 정보를 확인할 수 없어요. 다시 로그인해 주세요.");
    }
    return {
      id: value.id as number,
      name: value.name,
      role: value.role,
      nationalityType: value.nationalityType == null ? null : value.nationalityType as FarmNationalityType,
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

async function csrfHeaders(signal?: AbortSignal): Promise<Record<string, string>> {
  return request("/csrf", async response => {
    if (response.status !== 200) throw failed(response.status, "session");
    const value = await json(response);
    if (!object(value) || typeof value.headerName !== "string" ||
        !/^[A-Za-z][A-Za-z0-9-]*$/.test(value.headerName) || typeof value.token !== "string" || !value.token ||
        isBlockedCsrfHeader(value.headerName)) {
      throw new FarmAuthError("로그인 요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    }
    return { [value.headerName]: value.token };
  }, {}, signal);
}

export async function loginFarm(loginId: string, password: string, signal?: AbortSignal): Promise<FarmSessionMember> {
  const headers = await csrfHeaders(signal);
  await request("/login", async response => {
    if (response.status !== 204) throw failed(response.status, "login");
  }, {
    method: "POST",
    headers: { ...headers, "Content-Type": "application/x-www-form-urlencoded;charset=UTF-8" },
    body: new URLSearchParams({ loginId: loginId.trim(), password }),
  }, signal);
  // 204만으로 화면을 인증하지 않는다. 세션이 연결된 /me 응답으로 회원·역할을 확정한다.
  const member = await getFarmMe(signal);
  if (!member) throw new FarmAuthError("로그인 세션을 확인하지 못했어요. 다시 로그인해 주세요.", 401);
  return member;
}

export async function logoutFarm(signal?: AbortSignal): Promise<void> {
  const headers = await csrfHeaders(signal);
  await request("/logout", async response => {
    if (response.status !== 204) throw failed(response.status, "logout");
  }, { method: "POST", headers }, signal);
}
