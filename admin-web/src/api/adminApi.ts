import { announceAdminDenied } from "./adminSessionEvents";

const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const invalid = () => new AdminApiError("응답 내용을 확인하지 못했어요. 다시 조회해 주세요.");
export class AdminApiError extends Error {
  readonly status: number | null; readonly code: string | null;
  constructor(message: string, status: number | null = null, code: string | null = null) {
    super(message); this.name = "AdminApiError"; this.status = status; this.code = code;
  }
}
// 관리자 요청은 같은 권한 오류·시간 초과·화면 이동 취소 규칙을 사용한다. POST는 호출부가 CSRF·요청 키를 제공한다.
type RequestOptions = { method?: "GET" | "POST"; headers?: Record<string, string>; body?: string;
  successStatus?: 200 | 204;
  error?: (message: string, status: number, code: string | null, body: unknown) => AdminApiError };
export async function adminRequest<T>(path: string, parse: (value: unknown) => T, signal?: AbortSignal, messages: Record<string, string> = {}, options: RequestOptions = {}): Promise<T> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/" + path, { method: options.method ?? "GET", credentials: "same-origin", cache: "no-store",
      redirect: "error", headers: { Accept: "application/json", ...options.headers }, body: options.body, signal: controller.signal });
    if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
    if (response.status === 401 || response.status === 403) {
      if (path.startsWith("admin/")) announceAdminDenied();
      // 권한 거부는 헤더만으로 확정한다. 본문 대기·시간 초과가 권한 상태를 덮어쓰지 않게 한다.
      controller.abort();
      throw new AdminApiError(response.status === 401
        ? "관리자 세션이 필요해요. 기존 관리자 세션을 준비한 뒤 접근 상태를 다시 확인해 주세요."
        : "관리자 조회 권한이 없어요. 계정 권한을 확인해 주세요.", response.status);
    }
    if (response.status !== (options.successStatus ?? 200)) {
      let code: string | null = null;
      let body: unknown = null;
      if (response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        try { body = await response.json(); if (object(body) && typeof body.code === "string" && Object.hasOwn(messages, body.code)) code = body.code; }
        catch { /* 오류 원문 대신 HTTP 상태와 허용한 코드만 사용한다. */ }
      }
      if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
      const message = code ? messages[code] : response.status === 404 && messages.NOT_FOUND ? messages.NOT_FOUND : "자료를 불러오지 못했어요. 다시 조회해 주세요.";
      throw options.error ? options.error(message, response.status, code, body) : new AdminApiError(message, response.status, code);
    }
    if (response.status === 204) return parse(undefined);
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalid();
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted || error instanceof AdminApiError) throw error;
    throw new AdminApiError("연결 상태를 확인하고 다시 조회해 주세요.");
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
