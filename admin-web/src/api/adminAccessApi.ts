import { AdminApiError, adminRequest } from "./adminApi";
import type { AdminIdentity } from "./adminClaimApi";

const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const unknown = () => new AdminApiError("접속 결과를 확인하지 못했어요. 접속 상태를 다시 확인해 주세요.");
function identity(value: unknown): AdminIdentity {
  if (!object(value) || value.role !== "ADMIN") throw new AdminApiError("실제 관리자 계정으로 접속해 주세요. 일반 회원·시연 계정은 사용할 수 없어요.", 403, "ADMIN_ROLE_REQUIRED");
  if (!Number.isSafeInteger(value.id) || (value.id as number) <= 0 || typeof value.name !== "string" || !value.name.trim()) throw unknown();
  return { id: value.id as number, name: value.name, role: "ADMIN" };
}
export function checkAdminSession(signal?: AbortSignal) {
  // 실제 접속 확인은 공개 시연 세션 준비를 호출하지 않는다.
  return adminRequest("auth/me", identity, signal);
}
async function csrf(signal?: AbortSignal) {
  const read = () => adminRequest("auth/csrf", value => {
    if (!object(value) || value.headerName !== "X-CSRF-TOKEN" || typeof value.token !== "string" || !value.token || value.token.length > 2048 || /[\r\n]/.test(value.token)) throw unknown();
    return { [value.headerName]: value.token };
  }, signal);
  try { return await read(); }
  catch (error) {
    // 비활성화된 이전 시연 세션은 첫 요청에서 폐기된다. 공개 CSRF 조회만 한 번 새로 확인한다.
    if (signal?.aborted || !(error instanceof AdminApiError) || error.status !== 401) throw error;
    return read();
  }
}
export async function connectAdmin(loginId: string, password: string, signal?: AbortSignal) {
  const normalized = loginId.trim();
  if (!normalized || normalized.length > 100 || [...normalized].some(char => char.charCodeAt(0) < 32 || char.charCodeAt(0) === 127) || !password || new TextEncoder().encode(password).length > 72)
    throw new AdminApiError("아이디와 비밀번호를 확인해 주세요.", 400);
  const headers = await csrf(signal);
  let authenticated: AdminIdentity;
  try {
    authenticated = await adminRequest("auth/admin-login", identity, signal, {}, { method: "POST", headers: { ...headers, "Content-Type": "application/json" }, body: JSON.stringify({ loginId: normalized, password }) });
  } catch (error) {
    if (signal?.aborted) throw error;
    if (error instanceof AdminApiError && error.status === 401) throw new AdminApiError("아이디·비밀번호와 관리자 계정 여부를 확인해 주세요.", 401);
    if (error instanceof AdminApiError && error.status === 403 && error.code !== "ADMIN_ROLE_REQUIRED") throw new AdminApiError("접속 확인 정보가 만료됐어요. 다시 접속해 주세요.", 403);
    if (error instanceof AdminApiError && error.status === 400) throw new AdminApiError("아이디와 비밀번호의 입력 형식을 확인해 주세요.", 400);
    throw error;
  }
  const confirmed = await checkAdminSession(signal);
  if (confirmed.id !== authenticated.id) throw new AdminApiError("접속 중 계정이 변경됐어요. 접속 상태를 다시 확인해 주세요.", 403);
  return confirmed;
}
export async function disconnectAdmin(signal?: AbortSignal) {
  const headers = await csrf(signal);
  await adminRequest("auth/logout", () => undefined, signal, {}, { method: "POST", headers, successStatus: 204 });
  try { await checkAdminSession(signal); }
  catch (error) { if (!signal?.aborted && error instanceof AdminApiError && error.status === 401) return; throw error; }
  throw unknown();
}
