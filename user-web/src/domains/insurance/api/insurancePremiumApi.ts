import { signalBankHoney } from '../../banking/bankSessionEvents';
import { getInsuranceCsrfHeaders } from './insuranceAuthApi';
import { requireInsuranceOwner } from './insuranceBankingApi';
export type PremiumBill = Readonly<{ billId: number; contractId: number; installmentNumber: number; amount: number; currency: 'KRW'; dueAt: string; status: 'READY' | 'CONFIRMING' | 'PAID' | 'CANCELLED'; completedAt: string | null; honeyAmount: number; cashAmount: number; paymentErrorCode: string | null }>;
export type PremiumAutoPayment = Readonly<{ contractId: number; enabled: boolean; enabledAt: string | null; disabledAt: string | null }>;
export type PremiumOverview = { bills: PremiumBill[]; auto: PremiumAutoPayment };
export class InsurancePremiumError extends Error {
  readonly status: number | null; readonly unknown: boolean; readonly accountRequired: boolean;
  constructor(message: string, status: number | null = null, unknown = false, accountRequired = false) { super(message); this.name = 'InsurancePremiumError'; this.status = status; this.unknown = unknown; this.accountRequired = accountRequired; }
}
const messages: Record<string, string> = {
  PREMIUM_PAYMENT_SELECTION_CONFLICT: '이미 시작한 납부의 꿀머니 사용액은 바꿀 수 없어요. 최신 내역을 확인해 주세요.',
  INVALID_PREMIUM_HONEY_AMOUNT: '꿀머니 사용액은 보험료 이내의 정수로 입력해 주세요.',
  PREMIUM_PAYMENT_NOT_DUE: '아직 납부 예정일이 되지 않았어요.',
  PREMIUM_PAYMENT_NOT_ALLOWED: '현재 계약이나 청구 상태에서는 납부할 수 없어요. 최신 상태를 조회해 주세요.',
  PREMIUM_AUTO_PAYMENT_NOT_ALLOWED: '보장 기간이 종료됐거나 자동출금을 신청할 수 없는 계약이에요.',
  PREMIUM_BILL_SCHEDULE_REQUIRED: '자동출금 전에 보험료 청구 일정을 준비해 주세요.',
  PREMIUM_BILLING_TERMS_UNAVAILABLE: '가입 당시 약관의 보험료 조건을 확인할 수 없어요. 관리자에게 문의해 주세요.',
  WONBANK_MEMBER_LINK_REQUIRED: 'MY 계좌에서 원뱅킹 회원을 먼저 연결해 주세요.',
  WONBANK_PREMIUM_ACCOUNT_REQUIRED: 'MY 계좌에서 보험료 출금 계좌를 연결해 주세요.',
  WONBANK_ACCOUNT_SETTING_INVALID: '출금 계좌 설정을 확인해 주세요.',
  WONBANK_ACCOUNT_GRANT_EXPIRED: '출금 동의가 만료됐어요. MY 계좌에서 다시 연결해 주세요.',
  WONBANK_NEW_GRANT_REQUIRED: '새로운 출금 동의가 필요해요. MY 계좌에서 다시 연결해 주세요.',
};
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === 'object' && !Array.isArray(v);
const id = (v: unknown): v is number => Number.isSafeInteger(v) && Number(v) > 0;
const instant = (v: unknown): v is string => typeof v === 'string' && /(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
const invalid = () => new InsurancePremiumError('보험료 응답을 확인하지 못했어요. 최신 상태를 다시 조회해 주세요.');
function bill(v: unknown, contractId: number): PremiumBill {
  if (!object(v) || !id(v.billId) || v.contractId !== contractId || !id(v.installmentNumber) || v.installmentNumber > 12 || !id(v.amount) || v.currency !== 'KRW' || !instant(v.dueAt) ||
      !['READY', 'CONFIRMING', 'PAID', 'CANCELLED'].includes(String(v.status)) || !(v.completedAt === null || instant(v.completedAt)) || (v.status === 'PAID' ? v.completedAt === null : v.completedAt !== null)) throw invalid();
  const honey = v.honeyAmount === undefined && v.cashAmount === undefined ? 0 : v.honeyAmount;
  const cash = v.honeyAmount === undefined && v.cashAmount === undefined ? v.amount : v.cashAmount;
  if (!Number.isSafeInteger(honey) || Number(honey) < 0 || Number(honey) > v.amount || !Number.isSafeInteger(cash) || cash !== v.amount - Number(honey)) throw invalid();
  const paymentErrorCode = v.paymentErrorCode ?? null;
  if (paymentErrorCode !== null && !['WONBANK_PREMIUM_INSUFFICIENT_CASH', 'WONBANK_PREMIUM_INSUFFICIENT_HONEY', 'WONBANK_PREMIUM_INSUFFICIENT_FUNDING'].includes(String(paymentErrorCode))) throw invalid();
  return { paymentErrorCode: paymentErrorCode as string | null, honeyAmount: Number(honey), cashAmount: Number(cash), billId: v.billId, contractId, installmentNumber: v.installmentNumber, amount: v.amount, currency: 'KRW', dueAt: v.dueAt, status: v.status as PremiumBill['status'], completedAt: v.completedAt as string | null };
}
function bills(v: unknown, contractId: number): PremiumBill[] {
  if (!Array.isArray(v) || v.length > 12) throw invalid();
  const result = v.map(row => bill(row, contractId)).sort((a, b) => a.installmentNumber - b.installmentNumber);
  if (new Set(result.map(b => b.billId)).size !== result.length || new Set(result.map(b => b.installmentNumber)).size !== result.length) throw invalid();
  return result;
}
function auto(v: unknown, contractId: number): PremiumAutoPayment {
  if (!object(v) || v.contractId !== contractId || typeof v.enabled !== 'boolean' || !(v.enabledAt === null || instant(v.enabledAt)) || !(v.disabledAt === null || instant(v.disabledAt)) || v.enabled && v.enabledAt === null) throw invalid();
  return { contractId, enabled: v.enabled, enabledAt: v.enabledAt as string | null, disabledAt: v.disabledAt as string | null };
}
async function request(memberId: number, contractId: number, path: string, method = 'GET', signal?: AbortSignal, body?: unknown): Promise<unknown> {
  if (!id(memberId) || !id(contractId)) throw invalid();
  const mutation = method !== 'GET';
  const csrf = mutation ? await getInsuranceCsrfHeaders(signal) : {};
  if (mutation) await requireInsuranceOwner(memberId, signal);
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = setTimeout(abort, 15000);
  try {
    const response = await fetch(`/api/insurance/contracts/${contractId}/${path}`, { method, credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal, headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...csrf }, ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
    if (!response.ok) {
      let code = ''; try { const v: unknown = await response.json(); if (object(v) && typeof v.code === 'string') code = v.code; } catch { /* HTTP 상태를 유지한다. */ }
      throw new InsurancePremiumError(messages[code] ?? (response.status === 401 || response.status === 403 ? '보험 로그인 상태와 납부 권한을 다시 확인해 주세요.' : response.status === 409 ? '계약·계좌·청구 상태가 변경됐어요. 최신 상태를 조회해 주세요.' : response.status === 404 ? '본인의 보험 계약과 청구 정보를 확인해 주세요.' : '보험료 처리 결과를 확인하지 못했어요. 다시 조회해 주세요.'), response.status, mutation && response.status >= 500, code.startsWith('WONBANK_') && Object.hasOwn(messages, code));
    }
    if (method === 'DELETE') { if (response.status !== 204) throw invalid(); return null; }
    if (!response.headers.get('content-type')?.includes('application/json') || ![200, 202].includes(response.status)) throw invalid();
    const value: unknown = await response.json();
    if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
    return value;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (error instanceof InsurancePremiumError && error.status !== null) throw error;
    throw new InsurancePremiumError(mutation ? '처리 결과가 아직 확인되지 않았어요. 다시 요청하기 전에 납부 결과를 조회해 주세요.' : '보험료 정보를 불러오지 못했어요. 다시 조회해 주세요.', null, mutation);
  } finally { clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
export async function getPremiumOverview(memberId: number, contractId: number, signal?: AbortSignal): Promise<PremiumOverview> {
  await requireInsuranceOwner(memberId, signal);
  const [rows, setting] = await Promise.all([request(memberId, contractId, 'premium-bills', 'GET', signal), request(memberId, contractId, 'auto-payment', 'GET', signal)]);
  await requireInsuranceOwner(memberId, signal);
  return { bills: bills(rows, contractId), auto: auto(setting, contractId) };
}
export async function payInsurancePremium(memberId: number, contractId: number, installment: number, signal?: AbortSignal, honeyAmount?: number): Promise<PremiumBill> {
  if (!id(installment) || installment > 12 || honeyAmount !== undefined && (!Number.isSafeInteger(honeyAmount) || honeyAmount < 0)) throw invalid();
  const value = await request(memberId, contractId, `premium-payments/${installment}`, 'POST', signal, honeyAmount === undefined ? undefined : { honeyAmount });
  try {
    await requireInsuranceOwner(memberId, signal);
    const result = bill(value, contractId);
    if (result.installmentNumber !== installment || !['PAID', 'CONFIRMING'].includes(result.status) || honeyAmount !== undefined && result.honeyAmount !== honeyAmount) throw invalid();
    signalBankHoney();
    return result;
  } catch (error) {
    if (signal?.aborted) throw error;
    throw new InsurancePremiumError('납부 결과를 확인하지 못했어요. 다시 요청하기 전에 최신 내역을 조회해 주세요.', null, true);
  }
}
export async function setPremiumAutomatic(memberId: number, contractId: number, enabled: boolean, signal?: AbortSignal) {
  const value = await request(memberId, contractId, 'auto-payment', enabled ? 'PUT' : 'DELETE', signal);
  await requireInsuranceOwner(memberId, signal);
  if (enabled && !auto(value, contractId).enabled) throw invalid();
  const result = await getPremiumOverview(memberId, contractId, signal);
  if (result.auto.enabled !== enabled) throw new InsurancePremiumError('자동출금 설정 결과를 다시 조회해 주세요.', null, true);
  return result;
}
export async function preparePremiumBills(memberId: number, contractId: number, signal?: AbortSignal) {
  bills(await request(memberId, contractId, 'premium-bills', 'POST', signal), contractId);
  return getPremiumOverview(memberId, contractId, signal);
}

export async function getPremiumHoneyBalance(memberId: number, signal?: AbortSignal): Promise<number> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = setTimeout(abort, 15000);
  try {
    await requireInsuranceOwner(memberId, controller.signal);
    const response = await fetch('/api/insurance/banking/honey/balance', { credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal, headers: { Accept: 'application/json' } });
    if (!response.ok) throw new InsurancePremiumError(response.status === 409 ? '보험료 출금 계좌와 동의를 먼저 확인해 주세요.' : '보유 꿀머니를 조회하지 못했어요. 다시 조회하거나 현금으로 납부해 주세요.', response.status);
    if (!response.headers.get('content-type')?.includes('application/json')) throw invalid();
    const value: unknown = await response.json();
    if (!object(value) || !Number.isSafeInteger(value.balance) || Number(value.balance) < 0) throw invalid();
    await requireInsuranceOwner(memberId, controller.signal);
    return Number(value.balance);
  } catch (error) {
    if (signal?.aborted || error instanceof InsurancePremiumError) throw error;
    throw new InsurancePremiumError('보유 꿀머니를 조회하지 못했어요. 다시 조회하거나 현금으로 납부해 주세요.');
  } finally { clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
