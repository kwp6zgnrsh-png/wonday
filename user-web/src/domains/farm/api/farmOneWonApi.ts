import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from './farmAuthApi';
import type { FarmRole } from './farmAuthApi';

export type OneWonStartRequest = { requestRef: string; bankCode: string; accountNumber: string };
export type OneWonStartResult = { verificationRef: string; status: 'PENDING'; createdAt: string; expiresAt: string };
export type OneWonConfirmResult = { verificationRef: string; status: 'VERIFIED'; linkId: number; accountRef: string; verifiedAt: string };
export class FarmOneWonError extends Error {
  readonly status: number | null; readonly code: string | null; readonly unknown: boolean; readonly remaining: number | null;
  constructor(message: string, status: number | null = null, code: string | null = null, unknown = false, remaining: number | null = null) {
    super(message); this.name = 'FarmOneWonError'; this.status = status; this.code = code; this.unknown = unknown; this.remaining = remaining;
  }
}
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(v);
const time = (v: unknown): v is string => typeof v === 'string' && /(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
const unknown = () => new FarmOneWonError('처리 결과를 확인하지 못했어요. 상태를 조회하거나 같은 요청으로 다시 확인해 주세요.', null, null, true);
const messages: Record<string, string> = {
  ONE_WON_INVALID_CODE: '인증번호가 일치하지 않아요. 입금자명에 표시된 숫자 6자리를 확인해 주세요.',
  ONE_WON_EXPIRED: '인증 시간이 만료됐어요. 최신 상태를 조회한 뒤 다시 시작해 주세요.',
  ONE_WON_LOCKED: '인증번호 입력 가능 횟수를 초과했어요. 최신 상태를 확인해 주세요.',
  ONE_WON_NOT_AUTHORIZED: '농업 회원의 본인 계좌인지 확인해 주세요.',
  ONE_WON_NOT_FOUND: '입력한 계좌와 인증 요청을 확인해 주세요.',
  ONE_WON_CONFLICT: '처음 입력한 계좌·인증번호와 같은 정보인지 확인해 주세요.',
  REQUEST_CONFLICT: '진행 중인 인증이 있어요. 최신 연결 상태를 확인해 주세요.',
  INVALID_REQUEST: '계좌번호와 인증번호의 입력 형식을 확인해 주세요.',
};
async function write<T>(memberId: number, role: FarmRole, path: string, body: unknown, status: number, parse: (v: unknown) => T, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000); let sent = false;
  const sameMember = async () => {
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== role) throw new FarmOneWonError('로그인한 회원이 변경됐어요. 로그인 상태를 확인해 주세요.', 401);
  };
  try {
    await sameMember(); const csrf = await getFarmCsrfHeaders(controller.signal); await sameMember();
    if (controller.signal.aborted) throw unknown();
    sent = true;
    const response = await fetch('/api/farm/me/banking/one-won-verifications' + path, {
      method: 'POST', credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal,
      headers: { Accept: 'application/json', 'Content-Type': 'application/json', ...csrf }, body: JSON.stringify(body),
    });
    const json = response.headers.get('Content-Type')?.toLowerCase().includes('application/json');
    const value: unknown = json ? await response.json().catch(() => null) : null;
    if (response.status !== status) {
      const code = object(value) && typeof value.code === 'string' ? value.code : null;
      throw new FarmOneWonError(code && messages[code] ? messages[code] : response.status === 401 ? '농업 로그인이 필요해요.' :
        response.status === 403 ? '회원 정보와 보안 토큰을 다시 확인해 주세요.' : unknown().message,
      response.status, code, response.status >= 500 || response.status < 400 || !code,
      object(value) && Number.isSafeInteger(value.remainingAttempts) && Number(value.remainingAttempts) >= 0 ? Number(value.remainingAttempts) : null);
    }
    if (!json) throw unknown();
    const result = parse(value); await sameMember();
    if (controller.signal.aborted) throw unknown();
    return result;
  } catch (error) {
    if (error instanceof FarmOneWonError) throw error;
    if (error instanceof FarmAuthError) throw new FarmOneWonError('로그인 상태를 확인해 주세요.', error.status, null, sent);
    throw new FarmOneWonError(unknown().message, null, null, sent);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
export function startFarmOneWon(memberId: number, role: FarmRole, request: OneWonStartRequest, signal?: AbortSignal): Promise<OneWonStartResult> {
  if (!uuid(request.requestRef) || !/^[0-9]{3}$/.test(request.bankCode) || !/^[0-9]{13}$/.test(request.accountNumber)) return Promise.reject(new FarmOneWonError('계좌번호 13자리를 확인해 주세요.', 400));
  return write(memberId, role, '', { requestRef: request.requestRef, bankCode: request.bankCode, accountNumber: request.accountNumber }, 201, v => {
    if (!object(v) || !uuid(v.verificationRef) || v.status !== 'PENDING' || !time(v.createdAt) || !time(v.expiresAt) || Date.parse(v.expiresAt) <= Date.parse(v.createdAt)) throw unknown();
    return v as OneWonStartResult;
  }, signal);
}
export function confirmFarmOneWon(memberId: number, role: FarmRole, requestRef: string, verificationRef: string, confirmationRef: string, code: string, signal?: AbortSignal): Promise<OneWonConfirmResult> {
  if (!uuid(requestRef) || !uuid(verificationRef) || !uuid(confirmationRef) || !/^[0-9]{6}$/.test(code)) return Promise.reject(new FarmOneWonError('인증번호 6자리를 입력해 주세요.', 400));
  return write(memberId, role, `/${encodeURIComponent(requestRef)}/confirm`, { confirmationRef, code }, 200, v => {
    if (!object(v) || v.verificationRef !== verificationRef || v.status !== 'VERIFIED' || !Number.isSafeInteger(v.linkId) || Number(v.linkId) <= 0 || !uuid(v.accountRef) || !time(v.verifiedAt)) throw unknown();
    return v as OneWonConfirmResult;
  }, signal);
}
