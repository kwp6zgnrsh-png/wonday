import { signupCredentialErrors, validSignupIdentity } from '../signupValidation';
import type { BankSignupRequest } from '../signupValidation';
import { validTransferRequest } from '../transferModel';
import type { BankTransferRequest, BankTransferResult } from '../transferModel';

export type BankCustomer = Readonly<{
  customerRef: string; loginId: string; name: string; phone: string | null;
  customerType: string; nationalityType: string | null; identityType: string | null;
}>;
export type BankLoginCredentials = Readonly<{ loginId: string; password: string }>;
// Balances are integer minor units: KRW won, USD cents.
export type BankAccount = Readonly<{
  accountRef: string; bankCode: string; maskedAccountNumber: string;
  accountType: string; currency: string; balance: number; status: string;
}>;
export type BankOpenedAccount = Readonly<{
  accountRef: string; bankCode: string; accountNumber: string; accountType: string;
  currency: string; balance: number; status: string;
}>;
export type BankTransaction = Readonly<{
  entryId: number; transactionRef: string; transactionType: string;
  amountSigned: number; currency: string; depositorName: string | null; recordedAt: string;
}>;
export type BankTransactionPage = Readonly<{
  transactions: readonly BankTransaction[]; nextCursor: number | null; hasNext: boolean;
}>;

export type BankAccountGrant = Readonly<{
  grantRef: string; linkId: number; accountRef: string; serviceCode: string; scope: string;
  consentVersion: string; grantedAt: string; expiresAt: string | null; revokedAt: string | null;
}>;
function readGrant(value: unknown): BankAccountGrant {
  if (!object(value) || !uuid(value.grantRef) || !Number.isSafeInteger(value.linkId) || Number(value.linkId) <= 0 ||
      !uuid(value.accountRef) || !text(value.serviceCode) || !text(value.scope) || !text(value.consentVersion) ||
      !instant(value.grantedAt) || !(value.expiresAt === null || instant(value.expiresAt)) ||
      !(value.revokedAt === null || instant(value.revokedAt))) throw invalid();
  return value as BankAccountGrant;
}
export function getBankAccountGrants(signal?: AbortSignal): Promise<readonly BankAccountGrant[]> {
  return request('/account-grants', async response => {
    const value = await json(response);
    if (response.status !== 200 || !Array.isArray(value)) throw invalid();
    return value.map(readGrant);
  }, signal);
}
export async function createBankSalaryGrant(linkId: number, accountRef: string, scope: 'SALARY_PAYMENT' | 'SALARY_RECEIVE', signal?: AbortSignal): Promise<BankAccountGrant> {
  if (!Number.isSafeInteger(linkId) || linkId <= 0 || !uuid(accountRef) || !['SALARY_PAYMENT', 'SALARY_RECEIVE'].includes(scope)) throw invalid();
  const csrf = await getBankCsrf(signal);
  return request('/account-grants', async response => {
    if (response.status !== 201) throw invalid();
    const grant = readGrant(await json(response));
    if (grant.linkId !== linkId || grant.accountRef !== accountRef || grant.serviceCode !== 'FARM' || grant.scope !== scope ||
        grant.consentVersion !== 'v1' || grant.revokedAt !== null || grant.expiresAt !== null) throw invalid();
    return grant;
  }, signal, { method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify({ linkId, accountRef, scope, consentVersion: 'v1', expiresAt: null }) });
}

export async function createBankInsuranceGrant(linkId: number, accountRef: string, scope: 'PREMIUM_PAYMENT' | 'PAYOUT_RECEIVE', signal?: AbortSignal): Promise<BankAccountGrant> {
  if (!Number.isSafeInteger(linkId) || linkId <= 0 || !uuid(accountRef) || !['PREMIUM_PAYMENT', 'PAYOUT_RECEIVE'].includes(scope)) throw invalid();
  const csrf = await getBankCsrf(signal);
  return request('/account-grants', async response => {
    if (response.status !== 201) throw invalid();
    const grant = readGrant(await json(response));
    if (grant.linkId !== linkId || grant.accountRef !== accountRef || grant.serviceCode !== 'INSURANCE' || grant.scope !== scope ||
        grant.consentVersion !== 'v1' || grant.revokedAt !== null || grant.expiresAt !== null) throw invalid();
    return grant;
  }, signal, { method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify({ linkId, accountRef, scope, consentVersion: 'v1', expiresAt: null }) });
}
export async function revokeBankAccountGrant(grantRef: string, signal?: AbortSignal): Promise<void> {
  if (!uuid(grantRef)) throw invalid();
  const csrf = await getBankCsrf(signal);
  return request('/account-grants/' + encodeURIComponent(grantRef), async response => {
    if (response.status !== 204) throw invalid();
  }, signal, { method: 'DELETE', headers: { [csrf.headerName]: csrf.token } });
}

export class BankingApiError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  constructor(message: string, status: number | null = null, code: string | null = null) {
    super(message);
    this.name = 'BankingApiError';
    this.status = status;
    this.code = code;
  }
}

const request = bankingRequest;
const base = '/api/wonbank';
const object = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);
const uuid = (value: unknown): value is string => typeof value === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
const text = (value: unknown): value is string => typeof value === 'string' && value.length > 0;
const invalid = () => new BankingApiError('원뱅킹 응답을 확인할 수 없어요. 다시 시도해 주세요.');

// 시간 제한은 응답 본문을 모두 읽을 때까지 유지한다. 인증 정보는 저장소에 기록하지 않는다.
export async function bankingRequest<T>(path: string, read: (response: Response) => Promise<T>,
  signal?: AbortSignal, init: RequestInit = {}): Promise<T> {
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) controller.abort();
  else signal?.addEventListener('abort', abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch(base + path, {
      ...init, credentials: 'same-origin', cache: 'no-store', redirect: 'error',
      headers: { Accept: 'application/json', ...init.headers }, signal: controller.signal,
    });
    if (!response.ok) {
      if (path.startsWith('/fx/')) {
        const error: unknown = await json(response).catch(() => null);
        throw new BankingApiError(object(error) && typeof error.message === 'string' ? error.message : 'USD 거래 결과를 확인하지 못했어요.', response.status,
          object(error) && typeof error.code === 'string' ? error.code : null);
      }

      if (/^\/transfers(?:\/|$)/.test(path)) {
        const error: unknown = await json(response).catch(() => null);
        const code = object(error) && typeof error.code === 'string' ? error.code : null;
        throw new BankingApiError(
          code === 'TRANSFER_REJECTED' ? '이체를 처리할 수 없어요. 계좌 정보와 출금 가능 잔액을 확인해 주세요.' :
          code === 'TRANSFER_NOT_FOUND' ? '아직 조회 가능한 이체 결과가 없어요.' :
          response.status === 401 ? '원뱅킹 로그인이 필요해요.' :
          response.status === 403 ? '이체 권한과 로그인 상태를 확인해 주세요.' :
          '이체 결과를 확인하지 못했어요. 결과 조회를 진행해 주세요.', response.status, code);
      }
      if (path === '/auth/signup') {
        const error: unknown = await json(response).catch(() => null);
        const code = object(error) && typeof error.code === 'string' ? error.code : null;
        throw new BankingApiError(
          response.status === 409 && code === 'LOGIN_ID_ALREADY_EXISTS' ? '이미 사용 중인 아이디예요. 다른 아이디를 입력해 주세요.' :
          response.status === 409 && code === 'IDENTITY_ALREADY_REGISTERED' ? '이미 가입된 식별번호예요. 기존 계정으로 로그인해 주세요.' :
          response.status === 400 ? '가입 정보의 필수 항목과 입력 형식을 확인해 주세요.' :
          response.status === 403 ? '보안 토큰이 만료되었어요. 다시 가입을 요청해 주세요.' :
          '가입 결과를 확인하지 못했어요. 로그인으로 가입 여부를 먼저 확인해 주세요.', response.status, code);
      }
      throw new BankingApiError(response.status === 401 ? '원뱅킹 로그인이 필요해요.' :
        response.status === 403 ? '요청 권한 또는 보안 토큰을 확인해 주세요.' :
        '원뱅킹 요청을 처리하지 못했어요. 다시 시도해 주세요.', response.status);
    }
    return await read(response);
  } catch (error) {
    if (signal?.aborted) throw new DOMException('요청이 취소되었습니다.', 'AbortError');
    if (error instanceof BankingApiError) throw error;
    throw new BankingApiError('원뱅킹 서버에 연결하지 못했어요. 다시 시도해 주세요.');
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener('abort', abort);
  }
}

export type BankSignupResponse = Readonly<{
  customerRef: string; loginId: string; name: string; nationalityType: 'DOMESTIC' | 'FOREIGN';
}>;

export async function signupBankCustomer(input: BankSignupRequest, signal?: AbortSignal): Promise<BankSignupResponse> {
  if (!validSignupIdentity(input) || Object.values(signupCredentialErrors(input.loginId, input.password, input.password)).some(Boolean)) {
    throw new BankingApiError('가입 정보의 필수 항목과 입력 형식을 확인해 주세요.', 400);
  }
  const csrf = await getBankCsrf(signal);
  return request('/auth/signup', async response => {
    const value = await json(response);
    if (response.status !== 201 || !object(value) || !uuid(value.customerRef) || value.loginId !== input.loginId ||
      !text(value.name) || value.nationalityType !== input.nationalityType) throw invalid();
    return value as BankSignupResponse;
  }, signal, {
    method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify({ loginId: input.loginId, password: input.password, name: input.name,
      phone: input.phone, nationalityType: input.nationalityType, identityNumber: input.identityNumber }),
  });
}

async function json(response: Response): Promise<unknown> {
  if (!response.headers.get('Content-Type')?.toLowerCase().includes('application/json')) throw invalid();
  return response.json();
}

export type BankNotification = Readonly<{
  notificationRef: string; accountRef: string; transactionRef: string; transactionType: string;
  amountSigned: number; currency: string; recordedAt: string; createdAt: string; readAt: string | null;
}>;
export type BankNotificationPage = Readonly<{
  notifications: readonly BankNotification[]; nextCursor: number | null; hasNext: boolean;
}>;
const instant = (value: unknown): value is string => typeof value === 'string' &&
  /(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
export function getBankNotifications(cursor: number | null = null, signal?: AbortSignal,
  options: { size?: number; unreadOnly?: boolean } = {}): Promise<BankNotificationPage> {
  if (cursor !== null && (!Number.isSafeInteger(cursor) || cursor <= 0)) return Promise.reject(invalid());
  const size = options.size ?? 100;
  if (!Number.isInteger(size) || size < 1 || size > 100) return Promise.reject(invalid());
  const query = new URLSearchParams({ size: String(size) });
  if (options.unreadOnly) query.set('unreadOnly', 'true');
  if (cursor !== null) query.set('cursor', String(cursor));
  return request(`/notifications?${query}`, async response => {
    const value = await json(response);
    if (!object(value) || !Array.isArray(value.notifications) || typeof value.hasNext !== 'boolean' ||
      !(value.nextCursor === null || (Number.isSafeInteger(value.nextCursor) && Number(value.nextCursor) > 0)) ||
      (value.hasNext && (value.nextCursor === null || value.nextCursor === cursor)) ||
      !value.notifications.every(row => object(row) && uuid(row.notificationRef) && uuid(row.accountRef) &&
        uuid(row.transactionRef) && text(row.transactionType) && Number.isSafeInteger(row.amountSigned) &&
        row.amountSigned !== 0 && (row.currency === 'KRW' || row.currency === 'USD') && instant(row.recordedAt) && instant(row.createdAt) &&
        (row.readAt === null || instant(row.readAt)))) throw invalid();
    if (new Set(value.notifications.map(row => row.notificationRef)).size !== value.notifications.length) throw invalid();
    return value as BankNotificationPage;
  }, signal);
}

export function getBankNotificationUnreadCount(signal?: AbortSignal): Promise<number> {
  return request('/notifications/unread-count', async response => {
    const value = await json(response);
    if (!object(value) || !Number.isSafeInteger(value.unreadCount) || Number(value.unreadCount) < 0) throw invalid();
    return Number(value.unreadCount);
  }, signal);
}
export async function readBankNotification(notificationRef: string, signal?: AbortSignal): Promise<{ notificationRef: string; readAt: string }> {
  if (!uuid(notificationRef)) throw invalid();
  const csrf = await getBankCsrf(signal);
  return request(`/notifications/${encodeURIComponent(notificationRef)}/read`, async response => {
    const value = await json(response);
    if (response.status !== 200 || !object(value) || !uuid(value.notificationRef) ||
      value.notificationRef.toLowerCase() !== notificationRef.toLowerCase() || !instant(value.readAt)) throw invalid();
    return { notificationRef: value.notificationRef, readAt: value.readAt };
  }, signal, { method: 'POST', headers: { [csrf.headerName]: csrf.token } });
}

export function getBankCustomer(signal?: AbortSignal): Promise<BankCustomer> {
  return request('/auth/me', async response => {
    const value = await json(response);
    if (!object(value) || !uuid(value.customerRef) ||
      !['loginId', 'name', 'customerType'].every(key => text(value[key])) ||
      !['phone', 'nationalityType', 'identityType'].every(key => value[key] === null || text(value[key]))) throw invalid();
    return value as BankCustomer;
  }, signal);
}

export function getBankAccounts(signal?: AbortSignal): Promise<readonly BankAccount[]> {
  return request('/accounts', async response => {
    const value = await json(response);
    if (!Array.isArray(value) || !value.every(account => object(account) && uuid(account.accountRef) &&
      ['bankCode', 'maskedAccountNumber', 'accountType', 'currency', 'status'].every(key => text(account[key])) &&
      typeof account.balance === 'number' && Number.isSafeInteger(account.balance) && account.balance >= 0)) throw invalid();
    if (new Set(value.map(account => account.accountRef)).size !== value.length) throw invalid();
    return value as BankAccount[];
  }, signal);
}

export function getBankTransactions(accountRef: string, cursor: number | null, signal?: AbortSignal): Promise<BankTransactionPage> {
  if (!uuid(accountRef) || (cursor !== null && (!Number.isSafeInteger(cursor) || cursor <= 0))) return Promise.reject(invalid());
  const query = new URLSearchParams({ size: '20' });
  if (cursor !== null) query.set('cursor', String(cursor));
  return request(`/accounts/${encodeURIComponent(accountRef)}/transactions?${query}`, async response => {
    const value = await json(response);
    if (!object(value) || !Array.isArray(value.transactions) || typeof value.hasNext !== 'boolean' ||
      !(value.nextCursor === null || (Number.isSafeInteger(value.nextCursor) && Number(value.nextCursor) > 0)) ||
      (value.hasNext && value.nextCursor === null) ||
      !value.transactions.every(entry => object(entry) && typeof entry.entryId === 'number' && Number.isSafeInteger(entry.entryId) && entry.entryId > 0 &&
        uuid(entry.transactionRef) && text(entry.transactionType) && Number.isSafeInteger(entry.amountSigned) &&
        text(entry.currency) && (entry.depositorName === null || typeof entry.depositorName === 'string') &&
        text(entry.recordedAt) && /(?:Z|[+-]\d{2}:\d{2})$/.test(entry.recordedAt) && Number.isFinite(Date.parse(entry.recordedAt)))) throw invalid();
    if (value.hasNext && value.nextCursor === cursor) throw invalid();
    return value as BankTransactionPage;
  }, signal);
}

export function getBankCsrf(signal?: AbortSignal): Promise<{ headerName: string; token: string }> {
  return request('/auth/csrf', async response => {
    const csrf = await json(response);
    if (!object(csrf) || csrf.headerName !== 'X-CSRF-TOKEN' || !text(csrf.token)) throw invalid();
    return { headerName: csrf.headerName, token: csrf.token };
  }, signal);
}

export async function openBankAccount(signal?: AbortSignal): Promise<BankOpenedAccount> {
  const csrf = await getBankCsrf(signal);
  return request('/accounts', async response => {
    const value = await json(response);
    if (response.status !== 201 || !object(value) || !uuid(value.accountRef) ||
      typeof value.bankCode !== 'string' || !/^[0-9]{3}$/.test(value.bankCode) ||
      typeof value.accountNumber !== 'string' || !/^[0-9]{4}-[0-9]{3}-[0-9]{6}$/.test(value.accountNumber) ||
      value.accountType !== 'CUSTOMER' || value.currency !== 'KRW' || value.balance !== 0 || value.status !== 'ACTIVE') throw invalid();
    return value as BankOpenedAccount;
  }, signal, { method: 'POST', headers: { [csrf.headerName]: csrf.token } });
}

function transferResponse(value: unknown, query: boolean): BankTransferResult {
  const timestamp = (time: unknown): time is string => typeof time === 'string' &&
    /(?:Z|[+-]\d{2}:\d{2})$/.test(time) && Number.isFinite(Date.parse(time));
  if (!object(value) || !uuid(value.transferRef) || !uuid(value.transactionRef) || !uuid(value.sourceAccountRef) ||
    typeof value.destinationBankCode !== 'string' || !/^[0-9]{3}$/.test(value.destinationBankCode) ||
    typeof value.destinationLastFour !== 'string' || !/^[0-9]{4}$/.test(value.destinationLastFour) ||
    typeof value.amount !== 'number' || !Number.isSafeInteger(value.amount) || value.amount <= 0 || value.currency !== 'KRW') throw invalid();
  if (query) {
    if (!['REQUESTED', 'PROCESSING', 'SUCCEEDED', 'FAILED'].includes(String(value.status)) ||
      !timestamp(value.requestedAt) || !(value.completedAt === null || timestamp(value.completedAt)) ||
      !(value.failureCode === null || text(value.failureCode)) ||
      (value.status === 'SUCCEEDED' && (!timestamp(value.completedAt) || value.failureCode !== null))) throw invalid();
    return value as BankTransferResult;
  }
  if (!timestamp(value.completedAt)) throw invalid();
  return { ...value, status: 'SUCCEEDED', requestedAt: null, failureCode: null } as BankTransferResult;
}

export async function sendBankTransfer(input: BankTransferRequest, signal?: AbortSignal): Promise<BankTransferResult> {
  if (!validTransferRequest(input)) throw new BankingApiError('계좌 정보와 양수인 정수 금액을 확인해 주세요.', 400, 'INVALID_REQUEST');
  const csrf = await getBankCsrf(signal);
  return request('/transfers', async response => {
    if (response.status !== 200) throw invalid();
    return transferResponse(await json(response), false);
  }, signal, {
    method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: JSON.stringify({ transferRef: input.transferRef, sourceAccountRef: input.sourceAccountRef,
      destinationBankCode: input.destinationBankCode, destinationAccountNumber: input.destinationAccountNumber, amount: input.amount }),
  });
}

export function getBankTransfer(transferRef: string, signal?: AbortSignal): Promise<BankTransferResult> {
  if (!uuid(transferRef)) return Promise.reject(invalid());
  return request(`/transfers/${encodeURIComponent(transferRef)}`, async response => {
    if (response.status !== 200) throw invalid();
    const value = transferResponse(await json(response), true);
    if (value.transferRef.toLowerCase() !== transferRef.toLowerCase()) throw invalid();
    return value;
  }, signal);
}

export async function loginBankCustomer(credentials: BankLoginCredentials, signal?: AbortSignal): Promise<void> {
  // LoginRequest와 BCrypt 검증 기준. ID와 비밀번호 원문은 임의로 trim하지 않는다.
  if (!credentials.loginId.trim() || credentials.loginId.length > 100 || !credentials.password.trim() ||
    credentials.password.length > 72 || new TextEncoder().encode(credentials.password).length > 72) {
    throw new BankingApiError('아이디와 비밀번호의 입력 길이를 확인해 주세요.', 400);
  }
  const csrf = await getBankCsrf(signal);
  try {
    await request('/auth/login', async response => {
      if (response.status !== 204) throw invalid();
    }, signal, { method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
      body: JSON.stringify({ loginId: credentials.loginId, password: credentials.password }) });
  } catch (error) {
    if (error instanceof BankingApiError && error.status === 401) {
      throw new BankingApiError('아이디 또는 비밀번호를 확인해 주세요.', 401);
    }
    throw error;
  }
  // 로그인 시 서버가 이전 CSRF 토큰을 폐기한다. 새 세션의 토큰을 다시 확인한다.
  await getBankCsrf(signal);
}

export async function logoutBankCustomer(signal?: AbortSignal): Promise<void> {
  const csrf = await getBankCsrf(signal);
  await request('/auth/logout', async result => {
    if (result.status !== 204) throw invalid();
  }, signal, { method: 'POST', headers: { [csrf.headerName]: csrf.token } });
}

export async function getBankHoneyBalance(expectedCustomerRef: string, signal?: AbortSignal): Promise<number> {
  if (!uuid(expectedCustomerRef)) throw invalid();
  return request('/honey/balance', async response => {
    const value = await json(response);
    if (response.status !== 200 || !object(value) || !uuid(value.customerRef) ||
        !Number.isSafeInteger(value.balance) || Number(value.balance) < 0) throw invalid();
    if (value.customerRef !== expectedCustomerRef) throw new BankingApiError('원뱅킹 로그인 계정이 변경됐어요. 다시 확인해 주세요.', 409, 'BANK_CUSTOMER_CHANGED');
    return Number(value.balance);
  }, signal);
}

export type BankExchangeRates = Readonly<{
  baseCurrency: 'KRW'; source: string;
  rates: readonly Readonly<{ currency: 'USD' | 'IDR' | 'PHP'; krwPerUnit: number; asOf: string }>[];
}>;
export function getBankExchangeRates(signal?: AbortSignal): Promise<BankExchangeRates> {
  return request('/exchange-rates', async response => {
    if (response.status !== 200) throw invalid();
    const value: unknown = await json(response);
    if (!object(value) || value.baseCurrency !== 'KRW' || value.source !== 'Frankfurter' || !Array.isArray(value.rates) || value.rates.length !== 3) throw invalid();
    const currencies = new Set<string>();
    for (const rate of value.rates) {
      if (!object(rate) || typeof rate.currency !== 'string' || !['USD', 'IDR', 'PHP'].includes(rate.currency) || currencies.has(rate.currency) ||
          typeof rate.krwPerUnit !== 'number' || !Number.isFinite(rate.krwPerUnit) || rate.krwPerUnit <= 0 ||
          typeof rate.asOf !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(rate.asOf) || !Number.isFinite(Date.parse(rate.asOf))) throw invalid();
      currencies.add(rate.currency);
    }
    return value as BankExchangeRates;
  }, signal);
}
