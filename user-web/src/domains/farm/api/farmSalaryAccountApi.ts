import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";

export type SalaryAccountState = {
  registered: boolean; bankCode: string | null; maskedAccountNumber: string | null;
  accountHolderName: string | null; version: number;
};
export type SalaryAccountInput = { bankCode: string; accountNumber: string; accountHolderName: string };
export class FarmSalaryAccountError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  readonly outcomeUnknown: boolean;
  readonly sessionChanged: boolean;
  readonly operationCompleted: boolean;
  constructor(message: string, options: { status?: number | null; code?: string | null; outcomeUnknown?: boolean; sessionChanged?: boolean; operationCompleted?: boolean } = {}) {
    super(message); this.name = "FarmSalaryAccountError"; this.status = options.status ?? null; this.code = options.code ?? null;
    this.outcomeUnknown = options.outcomeUnknown ?? false; this.sessionChanged = options.sessionChanged ?? false;
    this.operationCompleted = options.operationCompleted ?? false;
  }
}
const object = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const versionValid = (value: unknown): value is number => Number.isSafeInteger(value) && Number(value) >= 0;
const unavailable = () => new FarmSalaryAccountError("계좌 정보를 확인하지 못했어요. 최신 계좌를 다시 조회해 주세요.");
// 기존 저장값은 Java Character.isWhitespace/strip 계약으로 읽고 새 입력은 normalize에서 검증한다.
const storedHolderWhitespace = new Set([
  0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x1c, 0x1d, 0x1e, 0x1f, 0x20, 0x1680,
  0x2000, 0x2001, 0x2002, 0x2003, 0x2004, 0x2005, 0x2006, 0x2008, 0x2009, 0x200a,
  0x2028, 0x2029, 0x205f, 0x3000,
]);
const blankStoredHolder = (value: string) => [...value].every(character => storedHolderWhitespace.has(character.codePointAt(0)!));
function readState(value: unknown): SalaryAccountState {
  if (!object(value) || typeof value.registered !== "boolean" || !versionValid(value.version)) throw unavailable();
  if (value.registered) {
    if (typeof value.bankCode !== "string" || !/^[0-9]{3}$/.test(value.bankCode) ||
        typeof value.maskedAccountNumber !== "string" || !/^(?:\*{1,4}|\*{1,26}[0-9]{4})$/.test(value.maskedAccountNumber) ||
        typeof value.accountHolderName !== "string" || blankStoredHolder(value.accountHolderName) || value.accountHolderName.length > 100) throw unavailable();
  } else if (value.bankCode !== null || value.maskedAccountNumber !== null || value.accountHolderName !== null) throw unavailable();
  // 허용한 마스킹 필드만 복사한다. 원격의 추가 필드를 상태·저장소로 가져오지 않는다.
  return { registered: value.registered, bankCode: value.bankCode as string | null, maskedAccountNumber: value.maskedAccountNumber as string | null,
    accountHolderName: value.accountHolderName as string | null, version: value.version };
}
export function normalizeSalaryAccount(input: SalaryAccountInput): SalaryAccountInput {
  if (!/^[0-9]{3}$/.test(input.bankCode)) throw new FarmSalaryAccountError("은행을 선택하거나 숫자 3자리 은행 코드를 입력해 주세요.", { status: 400 });
  const digits = input.accountNumber.replace(/-/g, "");
  if (input.accountNumber.length > 100 || !/^[0-9-]+$/.test(input.accountNumber) || !/^[0-9]{1,30}$/.test(digits))
    throw new FarmSalaryAccountError("계좌번호는 하이픈을 제외한 숫자 1~30자리로 입력해 주세요.", { status: 400 });
  const holder = input.accountHolderName.trim();
  if (!holder || holder.length > 100) throw new FarmSalaryAccountError("예금주는 앞뒤 공백을 제외하고 1~100자로 입력해 주세요.", { status: 400 });
  return { bankCode: input.bankCode, accountNumber: digits, accountHolderName: holder };
}
function httpError(status: number, code: string | null) {
  const message = status === 409 ? "다른 화면에서 계좌가 변경됐어요. 최신 계좌를 조회하고 확인한 뒤 다시 진행해 주세요."
    : status === 401 || status === 403 ? "근로자 로그인과 보안 정보를 확인해 주세요."
      : status === 400 ? "은행·계좌번호·예금주 입력을 확인해 주세요."
        : status === 503 ? "현재 계좌 요청을 처리할 수 없어요. 최신 계좌를 조회한 뒤 다시 진행해 주세요."
          : "계좌 요청을 처리하지 못했어요. 최신 정보를 확인해 주세요.";
  return new FarmSalaryAccountError(message, { status, code, sessionChanged: status === 401 || status === 403 });
}
async function request(memberId: number, method: "GET" | "PUT" | "DELETE", expectedVersion: number | null,
    input: SalaryAccountInput | null, signal?: AbortSignal, beforeSend?: () => void): Promise<SalaryAccountState | null> {
  if (!Number.isSafeInteger(memberId) || memberId <= 0) throw new FarmSalaryAccountError("근로자 로그인이 필요해요.", { status: 401, sessionChanged: true });
  if (method !== "GET" && (!versionValid(expectedVersion) || expectedVersion >= Number.MAX_SAFE_INTEGER))
    throw new FarmSalaryAccountError("계좌 버전을 확인할 수 없어요. 최신 계좌를 조회해 주세요.", { status: 400 });
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15000);
  let sent = false, completed = false;
  async function sameMember() {
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== "WORKER")
      throw new FarmSalaryAccountError("로그인 계정이 바뀌었어요. 다시 확인해 주세요.", { status: 401, sessionChanged: true });
  }
  try {
    await sameMember();
    let csrf: Record<string, string> = {};
    if (method !== "GET") {
      csrf = await getFarmCsrfHeaders(controller.signal);
      const names = Object.keys(csrf);
      if (names.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(names[0].toLowerCase()) ||
          typeof csrf[names[0]] !== "string" || !csrf[names[0]].trim() || /[\r\n]/.test(csrf[names[0]]))
        throw new FarmSalaryAccountError("보안 요청 정보를 확인하지 못했어요. 다시 조회해 주세요.");
      await sameMember();
    }
    if (controller.signal.aborted) throw unavailable();
    const path = "/api/farm/me/salary-account" + (method === "DELETE" ? "?version=" + expectedVersion : "");
    // 세션·CSRF 확인이 끝난 뒤, 실제 쓰기 요청을 보내기 직전에 호출한다.
    beforeSend?.();
    if (controller.signal.aborted) throw unavailable();
    sent = method !== "GET";
    const response = await fetch(path, { method, credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", ...csrf, ...(method === "PUT" ? { "Content-Type": "application/json" } : {}) },
      ...(method === "PUT" ? { body: JSON.stringify({ ...input, version: expectedVersion }) } : {}) });
    const success = method === "DELETE" ? response.status === 204 : response.status === 200;
    if (!success) {
      let code: string | null = null;
      if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") {
        try { const value: unknown = await response.json(); if (object(value) && typeof value.code === "string") code = value.code; } catch { /* 고정된 HTTP 상태만 사용한다. */ }
      }
      const failure = httpError(response.status, code);
      throw new FarmSalaryAccountError(failure.message, { status: failure.status, code: failure.code, sessionChanged: failure.sessionChanged,
        outcomeUnknown: sent && (response.status >= 500 || response.status < 400) });
    }
    completed = method !== "GET";
    let state: SalaryAccountState | null = null;
    if (method !== "DELETE") {
      if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") throw unavailable();
      state = readState(await response.json());
      if (method === "PUT") {
        const digits = input!.accountNumber;
        const masked = digits.length <= 4 ? "*".repeat(digits.length) : "*".repeat(digits.length - 4) + digits.slice(-4);
        if (!state.registered || state.bankCode !== input!.bankCode || state.accountHolderName !== input!.accountHolderName ||
            state.maskedAccountNumber !== masked || state.version !== expectedVersion! + 1) throw unavailable();
      }
    }
    await sameMember();
    if (controller.signal.aborted) throw unavailable();
    return state;
  } catch (error) {
    if (error instanceof FarmSalaryAccountError) throw new FarmSalaryAccountError(error.message, {
      status: error.status, code: error.code, sessionChanged: error.sessionChanged,
      outcomeUnknown: error.outcomeUnknown || sent && error.status === null, operationCompleted: completed,
    });
    throw new FarmSalaryAccountError(sent
      ? "계좌 처리 결과를 확인하지 못했어요. 최신 계좌를 조회한 뒤 다시 진행해 주세요."
      : "계좌 정보를 확인하지 못했어요. 다시 조회해 주세요.", {
      status: error instanceof FarmAuthError ? error.status : null, outcomeUnknown: sent,
      sessionChanged: error instanceof FarmAuthError && (error.status === 401 || error.status === 403), operationCompleted: completed,
    });
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export async function getSalaryAccount(memberId: number, signal?: AbortSignal): Promise<SalaryAccountState> {
  return (await request(memberId, "GET", null, null, signal))!;
}
export async function replaceSalaryAccount(memberId: number, input: SalaryAccountInput, version: number, signal?: AbortSignal, beforeSend?: () => void): Promise<SalaryAccountState> {
  const normalized = normalizeSalaryAccount(input);
  return (await request(memberId, "PUT", version, normalized, signal, beforeSend))!;
}
export async function removeSalaryAccount(memberId: number, version: number, signal?: AbortSignal): Promise<void> {
  await request(memberId, "DELETE", version, null, signal);
}
