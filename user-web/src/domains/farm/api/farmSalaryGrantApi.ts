import { BankingApiError, createBankSalaryGrant, getBankAccountGrants, getBankAccounts, getBankCustomer } from '../../banking/api/bankingApi';
import type { BankAccount, BankAccountGrant, BankCustomer } from '../../banking/api/bankingApi';
import { getFarmCsrfHeaders, getFarmMe } from './farmAuthApi';
import type { FarmRole } from './farmAuthApi';
import { getFarmBankingConnection } from './farmBankingConnectionApi';
import type { FarmBankMemberLink } from './farmBankingConnectionApi';

export class FarmSalaryGrantError extends Error {
  readonly bankLoginRequired: boolean;
  constructor(message: string, bankLoginRequired = false) { super(message); this.name = 'FarmSalaryGrantError'; this.bankLoginRequired = bankLoginRequired; }
}
export type SalaryGrantContext = { customer: BankCustomer; account: BankAccount; grant: BankAccountGrant | null };
export type SalaryGrantTarget = { memberId: number; role: FarmRole; link: FarmBankMemberLink; version: number };
const fail = (message = '계좌 연결 상태가 변경됐어요. 상태를 다시 조회한 뒤 진행해 주세요.') => new FarmSalaryGrantError(message);
const purpose = (role: FarmRole) => role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE';
async function sameFarm(target: SalaryGrantTarget, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== target.memberId || member.role !== target.role) throw fail('농업 로그인 상태가 변경됐어요. 다시 확인해 주세요.');
  return member;
}
async function currentTarget(target: SalaryGrantTarget, signal?: AbortSignal) {
  const state = await getFarmBankingConnection(target.memberId, target.role, signal);
  const link = state.memberLink.data, account = state.salaryAccount.data;
  if (!link?.linked || !account || link.linkId !== target.link.linkId || link.verifiedAccountRef !== target.link.verifiedAccountRef ||
      link.lastVerifiedAt !== target.link.lastVerifiedAt || account.version !== target.version) throw fail();
}
export async function loadSalaryGrantContext(target: SalaryGrantTarget, signal?: AbortSignal): Promise<SalaryGrantContext> {
  await currentTarget(target, signal);
  try {
    const customer = await getBankCustomer(signal);
    const accounts = await getBankAccounts(signal);
    const account = accounts.find(row => row.accountRef === target.link.verifiedAccountRef && row.status === 'ACTIVE' && row.accountType === 'CUSTOMER' && row.currency === 'KRW');
    if (!account || customer.customerType !== 'INDIVIDUAL') throw fail('1원 인증한 계좌의 원뱅킹 회원으로 로그인해 주세요.');
    const grants = await getBankAccountGrants(signal);
    const matches = grants.filter(row => row.linkId === target.link.linkId && row.accountRef === account.accountRef && row.serviceCode === 'FARM' && row.scope === purpose(target.role) && row.revokedAt === null);
    if (matches.length > 1) throw fail('기존 급여 동의를 확인하지 못했어요. 원뱅킹의 동의 상태를 확인해 주세요.');
    const grant = matches[0] ?? null;
    if (grant && (grant.consentVersion !== 'v1' || grant.expiresAt !== null && Date.parse(grant.expiresAt) <= Date.now()))
      throw fail('기존 급여 동의가 만료됐거나 버전이 달라요. 원뱅킹에서 기존 동의를 철회한 뒤 다시 연결해 주세요.');
    const after = await getBankCustomer(signal); await sameFarm(target, signal);
    if (customer.customerRef !== after.customerRef) throw fail('원뱅킹 로그인 계정이 변경됐어요. 다시 조회해 주세요.');
    return { customer, account, grant };
  } catch (error) {
    if (error instanceof BankingApiError && error.status === 401) throw new FarmSalaryGrantError('급여 동의를 연결하려면 원뱅킹에 로그인해 주세요.', true);
    throw error;
  }
}

// 원문 계좌번호는 이 호출과 화면 메모리에만 둔다. 재시도 시에는 은행 동의를 먼저 조회한다.
export async function connectSalaryGrant(target: SalaryGrantTarget, expectedCustomerRef: string, accountNumber: string, signal?: AbortSignal): Promise<void> {
  if (!/^[0-9]{13}$/.test(accountNumber)) throw fail('1원 인증한 계좌번호 13자리를 입력해 주세요.');
  const context = await loadSalaryGrantContext(target, signal);
  if (context.customer.customerRef !== expectedCustomerRef) throw fail('원뱅킹 로그인 계정이 변경됐어요. 다시 조회해 주세요.');
  const member = await sameFarm(target, signal);
  if (member.name.trim() !== context.customer.name.trim()) throw fail('농업과 원뱅킹의 예금주 정보를 확인해 주세요.');
  const suffix = context.account.maskedAccountNumber.replace(/\D/g, '').slice(-4);
  if (!suffix || !accountNumber.endsWith(suffix)) throw fail('1원 인증한 계좌번호인지 확인해 주세요.');
  if (signal?.aborted) throw fail();
  const grant = context.grant ?? await createBankSalaryGrant(target.link.linkId!, context.account.accountRef, purpose(target.role), signal);
  const customer = await getBankCustomer(signal);
  if (customer.customerRef !== expectedCustomerRef) throw fail('원뱅킹 로그인 계정이 변경됐어요. 다시 조회해 주세요.');
  await currentTarget(target, signal);
  const csrf = await getFarmCsrfHeaders(signal); await sameFarm(target, signal);
  if (signal?.aborted) throw fail();
  const controller = new AbortController(); const abort = () => controller.abort();
  signal?.addEventListener('abort', abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15000);
  try {
    const response = await fetch('/api/farm/me/salary-account', { method: 'PUT', credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal,
      headers: { Accept: 'application/json', 'Content-Type': 'application/json', ...csrf },
      body: JSON.stringify({ bankCode: context.account.bankCode, accountNumber, accountHolderName: member.name.trim(), version: target.version,
        accountRef: context.account.accountRef, grantRef: grant.grantRef }) });
    if (response.status !== 200) throw fail(response.status === 409 ? '계좌 설정이 변경됐거나 1원 인증 정보와 달라요. 최신 상태와 입력한 계좌번호를 확인해 주세요.' :
      response.status === 401 || response.status === 403 ? '농업 로그인 상태와 급여 동의 권한을 확인해 주세요.' :
      '계좌 연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
    // PUT 본문보다 별도 연결 조회를 기준으로 완료를 표시한다.
    const state = await getFarmBankingConnection(target.memberId, target.role, controller.signal);
    const account = state.salaryAccount.data;
    if (!account?.configured || account.expired || account.accountRef !== context.account.accountRef || account.grantRef !== grant.grantRef || account.version !== target.version + 1)
      throw fail('계좌 연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
  } catch (error) {
    if (error instanceof FarmSalaryGrantError) throw error;
    throw fail('계좌 연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
