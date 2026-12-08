import { getInsuranceMe, getInsuranceCsrfHeaders } from './insuranceAuthApi';
import { getBankCustomer, getBankAccounts, getBankAccountGrants, createBankInsuranceGrant, revokeBankAccountGrant } from '../../banking/api/bankingApi';
import type { BankAccount, BankAccountGrant, BankCustomer } from '../../banking/api/bankingApi';

export type InsuranceAccountPurpose = 'PREMIUM_PAYMENT' | 'PAYOUT_RECEIVE';
export type InsuranceBankLink = { memberId: number; linked: boolean; linkId: number | null; customerRef: string | null };
export type InsuranceLinkedAccount = { purpose: InsuranceAccountPurpose; accountRef: string; grantRef: string; consentVersion: string; expiresAt: string | null; linkedAt: string; verifiedAt: string };
export type InsuranceBankingState = { link: InsuranceBankLink; accounts: InsuranceLinkedAccount[] };
export type InsuranceBankContext = { customer: BankCustomer; accounts: readonly BankAccount[]; grants: readonly BankAccountGrant[] };
export class InsuranceBankingError extends Error {
  constructor(message: string) { super(message); this.name = 'InsuranceBankingError'; }
}
const fail = (message = '계좌 연결 응답을 확인하지 못했어요. 상태를 다시 조회해 주세요.') => new InsuranceBankingError(message);
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === 'object' && !Array.isArray(v);
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const instant = (v: unknown): v is string => typeof v === 'string' && /(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
export async function requireInsuranceOwner(memberId: number, signal?: AbortSignal) {
  const me = await getInsuranceMe(signal);
  if (!me || me.id !== memberId || me.role !== 'WORKER') throw fail('보험 로그인 상태가 변경됐어요. 다시 로그인해 주세요.');
}
async function request(path: string, method = 'GET', body?: unknown, signal?: AbortSignal): Promise<unknown> {
  const csrf = method === 'GET' ? {} : await getInsuranceCsrfHeaders(signal);
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = setTimeout(abort, 15000);
  try {
    const response = await fetch('/api/insurance/banking/' + path, { method, credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal,
      headers: { Accept: 'application/json', ...csrf, ...(body === undefined ? {} : { 'Content-Type': 'application/json' }) },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
    if (!response.ok) throw fail(response.status === 401 || response.status === 403 ? '보험 로그인 상태와 계좌 연결 권한을 확인해 주세요.' :
      response.status === 404 ? '같은 본인 정보로 가입한 원뱅킹 회원이 있는지 확인해 주세요.' :
      response.status === 409 ? '계좌와 동의 상태가 변경됐어요. 최신 상태를 조회해 주세요.' : '은행 연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
    if (method === 'DELETE') { if (response.status !== 204) throw fail(); return null; }
    if (response.status !== 200 || !response.headers.get('content-type')?.includes('application/json')) throw fail();
    return await response.json();
  } catch (error) {
    if (error instanceof InsuranceBankingError || signal?.aborted) throw error;
    throw fail('은행 연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
  } finally { clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
function readLink(value: unknown, memberId: number): InsuranceBankLink {
  if (!object(value) || value.memberId !== memberId || typeof value.linked !== 'boolean' ||
      (value.linked ? !Number.isSafeInteger(value.linkId) || Number(value.linkId) <= 0 || !uuid(value.customerRef) : value.linkId !== null || value.customerRef !== null)) throw fail();
  return { memberId, linked: value.linked, linkId: value.linkId as number | null, customerRef: value.customerRef as string | null };
}
function readAccounts(value: unknown): InsuranceLinkedAccount[] {
  if (!Array.isArray(value)) throw fail();
  const rows = value.map(v => {
    if (!object(v) || !['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE'].includes(String(v.purpose)) || !uuid(v.accountRef) || !uuid(v.grantRef) ||
        typeof v.consentVersion !== 'string' || !(v.expiresAt === null || instant(v.expiresAt)) || !instant(v.linkedAt) || !instant(v.verifiedAt)) throw fail();
    return v as InsuranceLinkedAccount;
  });
  if (new Set(rows.map(v => v.purpose)).size !== rows.length) throw fail();
  return rows;
}
export async function getInsuranceBanking(memberId: number, signal?: AbortSignal): Promise<InsuranceBankingState> {
  await requireInsuranceOwner(memberId, signal);
  const [link, accounts] = await Promise.all([request('member-link', 'GET', undefined, signal), request('accounts', 'GET', undefined, signal)]);
  await requireInsuranceOwner(memberId, signal);
  return { link: readLink(link, memberId), accounts: readAccounts(accounts) };
}
export async function linkInsuranceBankMember(memberId: number, signal?: AbortSignal) {
  await requireInsuranceOwner(memberId, signal);
  const link = readLink(await request('member-link', 'POST', undefined, signal), memberId);
  await requireInsuranceOwner(memberId, signal);
  if (!link.linked) throw fail();
  return link;
}
export async function loadInsuranceBankContext(memberId: number, link: InsuranceBankLink, signal?: AbortSignal): Promise<InsuranceBankContext> {
  if (!link.linked) throw fail('은행 회원을 먼저 연결해 주세요.');
  const customer = await getBankCustomer(signal);
  if (customer.customerRef !== link.customerRef || customer.customerType !== 'INDIVIDUAL') throw fail('보험에 연결된 본인의 원뱅킹 계정으로 로그인해 주세요.');
  const accounts = await getBankAccounts(signal); const grants = await getBankAccountGrants(signal);
  const after = await getBankCustomer(signal); await requireInsuranceOwner(memberId, signal);
  if (after.customerRef !== customer.customerRef) throw fail('원뱅킹 로그인 계정이 변경됐어요. 다시 조회해 주세요.');
  return { customer, accounts: accounts.filter(a => a.status === 'ACTIVE' && a.accountType === 'CUSTOMER' && a.currency === 'KRW'), grants };
}
export async function connectInsuranceAccount(memberId: number, expected: InsuranceBankLink, purpose: InsuranceAccountPurpose, accountRef: string, signal?: AbortSignal) {
  const state = await getInsuranceBanking(memberId, signal);
  if (!state.link.linked || state.link.linkId !== expected.linkId || state.link.customerRef !== expected.customerRef) throw fail('은행 회원 연결이 변경됐어요. 다시 조회해 주세요.');
  const context = await loadInsuranceBankContext(memberId, state.link, signal);
  if (!context.accounts.some(a => a.accountRef === accountRef)) throw fail('본인 명의의 사용 가능한 원뱅킹 계좌를 선택해 주세요.');
  const matches = context.grants.filter(g => g.linkId === state.link.linkId && g.accountRef === accountRef && g.serviceCode === 'INSURANCE' && g.scope === purpose && g.revokedAt === null);
  if (matches.length > 1) throw fail();
  const old = matches[0];
  if (old && (old.consentVersion !== 'v1' || old.expiresAt !== null && Date.parse(old.expiresAt) <= Date.now())) throw fail('기존 동의가 만료됐어요. 기존 동의를 철회한 뒤 다시 연결해 주세요.');
  const grant = old ?? await createBankInsuranceGrant(state.link.linkId!, accountRef, purpose, signal);
  await loadInsuranceBankContext(memberId, state.link, signal);
  await request('accounts/' + purpose, 'PUT', { accountRef, grantRef: grant.grantRef }, signal);
  const saved = await getInsuranceBanking(memberId, signal);
  if (!saved.accounts.some(a => a.purpose === purpose && a.accountRef === accountRef && a.grantRef === grant.grantRef)) throw fail();
  return saved;
}
export async function unlinkInsuranceAccount(memberId: number, purpose: InsuranceAccountPurpose, signal?: AbortSignal) {
  await requireInsuranceOwner(memberId, signal);
  await request('accounts/' + purpose, 'DELETE', undefined, signal);
  const state = await getInsuranceBanking(memberId, signal);
  if (state.accounts.some(a => a.purpose === purpose)) throw fail();
  return state;
}
export async function revokeInsuranceGrant(memberId: number, link: InsuranceBankLink, grant: BankAccountGrant, signal?: AbortSignal) {
  const context = await loadInsuranceBankContext(memberId, link, signal);
  if (!context.grants.some(g => g.grantRef === grant.grantRef && g.linkId === link.linkId && g.serviceCode === 'INSURANCE' && g.revokedAt === null)) throw fail();
  await revokeBankAccountGrant(grant.grantRef, signal);
  const after = await loadInsuranceBankContext(memberId, link, signal);
  if (after.grants.some(g => g.grantRef === grant.grantRef && g.revokedAt === null)) throw fail();
}
