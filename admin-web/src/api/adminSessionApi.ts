import { AdminApiError, adminRequest } from "./adminApi";

type PreparationResult = "SESSION" | "PREVIEW" | "UNAVAILABLE";
type Preparation = { controller: AbortController; promise: Promise<PreparationResult>; waiters: number };
const pending = new Map<boolean, Preparation>();
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);

async function prepare(signal: AbortSignal, publicOnly: boolean) {
  // 서버가 명시한 모드에 맞는 세션을 자동 준비한다. 공개 ADMIN과 합성 DEMO_ADMIN을 구분한다.
  let settings: { enabled: boolean; publicPreview: boolean; publicAdmin: boolean };
  try {
    settings = await adminRequest("auth/admin-demo-session", value => {
      if (!object(value) || typeof value.enabled !== "boolean") throw new AdminApiError("관리자 시연 설정을 확인하지 못했어요.");
      return { enabled: value.enabled, publicPreview: value.publicPreview === true, publicAdmin: value.publicAdmin === true };
    }, signal);
  } catch (error) { if (signal.aborted) throw error; return "UNAVAILABLE" as const; }
  if (publicOnly && !settings.publicAdmin) return "UNAVAILABLE" as const;
  if (!settings.publicAdmin && !settings.enabled) return settings.publicPreview ? "PREVIEW" as const : "UNAVAILABLE" as const;
  const csrf = await adminRequest("auth/csrf", value => {
    if (!object(value) || value.headerName !== "X-CSRF-TOKEN" || typeof value.token !== "string" || !value.token || value.token.length > 2048 || /[\r\n]/.test(value.token)) throw new AdminApiError("관리자 세션 준비 정보를 확인하지 못했어요.");
    return { headerName: value.headerName, token: value.token };
  }, signal);
  await adminRequest("auth/admin-demo-session", value => {
    if (!object(value) || value.role !== (settings.publicAdmin ? "ADMIN" : "DEMO_ADMIN") || !Number.isSafeInteger(value.id) || (value.id as number) < 1) throw new AdminApiError("관리자 세션을 확인하지 못했어요.");
    return true;
  }, signal, {
    ADMIN_DEMO_DISABLED: "관리자 시연 접속이 비활성화되어 있어요.",
    ADMIN_DEMO_UNAVAILABLE: "관리자 세션을 준비하지 못했어요. 잠시 후 다시 확인해 주세요.",
  }, { method: "POST", headers: { [csrf.headerName]: csrf.token } });
  return "SESSION" as const;
}

export function showPublicAdminPreview(signal?: AbortSignal) {
  if (!signal?.aborted && typeof window !== "undefined") window.dispatchEvent(new window.Event("wonday-admin-public-preview"));
}

export function prepareAdminDemoSession(signal?: AbortSignal, publicOnly = false): Promise<PreparationResult> {
  if (signal?.aborted) return Promise.reject(new DOMException("Aborted", "AbortError"));
  if (!pending.get(publicOnly) || pending.get(publicOnly)!.controller.signal.aborted) {
    const state: Preparation = { controller: new AbortController(), promise: Promise.resolve("UNAVAILABLE"), waiters: 0 };
    state.promise = prepare(state.controller.signal, publicOnly).finally(() => { if (pending.get(publicOnly) === state) pending.delete(publicOnly); });
    pending.set(publicOnly, state);
  }
  const state = pending.get(publicOnly)!; state.waiters++;
  // 여러 화면의 동시 확인은 한 번의 로그인으로 합친다. 마지막 호출자가 떠나면 전송도 취소한다.
  return new Promise((resolve, reject) => {
    let done = false;
    const release = () => {
      done = true; signal?.removeEventListener("abort", abort);
      if (--state.waiters === 0) state.controller.abort();
    };
    const abort = () => { if (!done) { release(); reject(new DOMException("Aborted", "AbortError")); } };
    signal?.addEventListener("abort", abort, { once: true });
    state.promise.then(value => { if (!done) { release(); resolve(value); } }, error => { if (!done) { release(); reject(error); } });
  });
}
