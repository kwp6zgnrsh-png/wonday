import { FarmAuthError, getFarmMe } from './farmAuthApi';
import type { FarmRole } from './farmAuthApi';

export type FarmBankMemberLink = { linked: boolean; linkId: number | null; verifiedAccountRef: string | null; linkedAt: string | null; lastVerifiedAt: string | null };
export type FarmBankVerification = { exists: boolean; requestRef: string | null; status: 'STARTING' | 'PENDING' | null; verificationRef: string | null; requestedAt: string | null; expiresAt: string | null };
export type FarmBankSalaryAccount = { configured: boolean; expired: boolean; purpose: 'SALARY_PAYMENT' | 'SALARY_RECEIVE'; version: number;
  accountRef: string | null; grantRef: string | null; consentVersion: string | null; expiresAt: string | null; verifiedAt: string | null };
export class FarmBankingConnectionError extends Error {
  readonly status: number | null;
  constructor(status: number | null = null) {
    super(status === 401 || status === 403 ? '로그인한 회원과 권한을 다시 확인해 주세요.' : '은행 연결 상태를 확인하지 못했어요. 다시 조회해 주세요.');
    this.name = 'FarmBankingConnectionError'; this.status = status;
  }
}
export type ConnectionPart<T> = { data: T; error: null } | { data: null; error: FarmBankingConnectionError };
export type FarmBankingConnection = { memberLink: ConnectionPart<FarmBankMemberLink>; verification: ConnectionPart<FarmBankVerification>; salaryAccount: ConnectionPart<FarmBankSalaryAccount> };
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(v);
const time = (v: unknown): v is string => typeof v === 'string' && /(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
const text = (v: unknown): v is string => typeof v === 'string' && !!v.trim();
const invalid = () => new FarmBankingConnectionError();
function memberLink(v: unknown): FarmBankMemberLink {
  if (!object(v) || typeof v.linked !== 'boolean') throw invalid();
  if (v.linked ? !Number.isSafeInteger(v.linkId) || Number(v.linkId) <= 0 || !uuid(v.verifiedAccountRef) || !time(v.linkedAt) || !time(v.lastVerifiedAt) :
    [v.linkId, v.verifiedAccountRef, v.linkedAt, v.lastVerifiedAt].some(value => value !== null)) throw invalid();
  return v as FarmBankMemberLink;
}
function verification(v: unknown): FarmBankVerification {
  if (!object(v) || typeof v.exists !== 'boolean') throw invalid();
  if (v.exists ? !uuid(v.requestRef) || !['STARTING', 'PENDING'].includes(String(v.status)) || !time(v.requestedAt) ||
    !(v.verificationRef === null || uuid(v.verificationRef)) || !(v.expiresAt === null || time(v.expiresAt)) ||
    v.status === 'PENDING' && (!uuid(v.verificationRef) || !time(v.expiresAt)) :
    [v.requestRef, v.status, v.verificationRef, v.requestedAt, v.expiresAt].some(value => value !== null)) throw invalid();
  return v as FarmBankVerification;
}
function salaryAccount(v: unknown, role: FarmRole): FarmBankSalaryAccount {
  if (!object(v) || typeof v.configured !== 'boolean' || typeof v.expired !== 'boolean' ||
    v.purpose !== (role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE') || !Number.isSafeInteger(v.version) || Number(v.version) < 0) throw invalid();
  if (v.configured ? !uuid(v.accountRef) || !uuid(v.grantRef) || !text(v.consentVersion) || !time(v.verifiedAt) ||
    !(v.expiresAt === null || time(v.expiresAt)) || v.expired && v.expiresAt === null :
    v.expired || [v.accountRef, v.grantRef, v.consentVersion, v.expiresAt, v.verifiedAt].some(value => value !== null)) throw invalid();
  return v as FarmBankSalaryAccount;
}
async function read<T>(path: string, parse: (v: unknown) => T, signal: AbortSignal): Promise<ConnectionPart<T>> {
  try {
    const response = await fetch('/api/farm/me/banking/' + path, {
      credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'application/json' }, signal,
    });
    if (response.status !== 200) throw new FarmBankingConnectionError(response.status);
    if (!response.headers.get('Content-Type')?.toLowerCase().includes('application/json')) throw invalid();
    return { data: parse(await response.json()), error: null };
  } catch (error) {
    return { data: null, error: error instanceof FarmBankingConnectionError ? error : invalid() };
  }
}
export async function getFarmBankingConnection(memberId: number, role: FarmRole, signal?: AbortSignal): Promise<FarmBankingConnection> {
  if (!Number.isSafeInteger(memberId) || memberId <= 0 || !['WORKER', 'EMPLOYER'].includes(role)) throw new FarmBankingConnectionError(401);
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  const requireMember = async () => {
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== role) throw new FarmBankingConnectionError(401);
  };
  try {
    await requireMember();
    if (controller.signal.aborted) throw invalid();
    const [link, current, account] = await Promise.all([
      read('member-link', memberLink, controller.signal), read('one-won-verifications/current', verification, controller.signal),
      read('salary-account', value => salaryAccount(value, role), controller.signal),
    ]);
    for (const part of [link, current, account]) if (part.error && [401, 403].includes(part.error.status ?? 0)) throw part.error;
    await requireMember();
    if (controller.signal.aborted) throw invalid();
    return { memberLink: link, verification: current, salaryAccount: account };
  } catch (error) {
    if (error instanceof FarmBankingConnectionError) throw error;
    throw new FarmBankingConnectionError(error instanceof FarmAuthError ? error.status : null);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
