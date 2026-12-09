import type { BankAccount } from './api/bankingApi';
export type FxCurrency = 'KRW' | 'USD';
export type FxKind = 'OPEN' | 'EXCHANGE' | 'TRANSFER';
export type FxPending = Readonly<{ kind: FxKind; request: Readonly<{ requestRef: string; quoteRef?: string; sourceAccountRef?: string; destinationAccountNumber?: string; amount?: string }> }>;
export type FxOpenResult = Readonly<{ requestRef: string; accountRef: string; bankCode: string; maskedAccountNumber: string; currency: 'USD' }>;
export type FxQuote = Readonly<{ quoteRef: string; sourceAccountRef: string; destinationAccountRef: string; sourceCurrency: FxCurrency; destinationCurrency: FxCurrency; debitAmount: string; creditAmount: string; krwPerUsd: string; rateDate: string; expiresAt: string; fee: string }>;
export type FxResult = Readonly<{ requestRef: string; transactionRef: string; kind: 'EXCHANGE' | 'USD_TRANSFER'; sourceAccountRef: string; destinationLastFour: string; sourceCurrency: FxCurrency; destinationCurrency: FxCurrency; debitAmount: string; creditAmount: string; quoteRef: string | null; completedAt: string }>;
export const fxUuid = (value: unknown): value is string => typeof value === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
export function fxMinor(value: string, currency: FxCurrency, allowZero = false): number | null {
  if (!(currency === 'KRW' ? /^\d{1,16}$/ : /^\d{1,14}(?:\.\d{1,2})?$/).test(value)) return null;
  const [whole, decimal = ''] = value.split('.');
  const minor = currency === 'USD' ? BigInt(whole) * 100n + BigInt(decimal.padEnd(2, '0')) : BigInt(whole);
  return minor < (allowZero ? 0n : 1n) || minor > BigInt(Number.MAX_SAFE_INTEGER) ? null : Number(minor);
}
export function formatMinorMoney(value: number | bigint, currency: string, english = false): string {
  const amount = typeof value === 'bigint' ? value : BigInt(value);
  const absolute = amount < 0n ? -amount : amount;
  if (currency === 'USD') return `${(absolute / 100n).toLocaleString(english ? 'en-US' : 'ko-KR')}.${String(absolute % 100n).padStart(2, '0')} USD`;
  return `${absolute.toLocaleString(english ? 'en-US' : 'ko-KR')}${english ? ' KRW' : '원'}`;
}
export const usableFxAccount = (a: BankAccount) => a.accountType === 'CUSTOMER' && a.status === 'ACTIVE' && (a.currency === 'USD' || a.currency === 'KRW');
export function validFxPending(value: unknown): value is FxPending {
  if (!value || typeof value !== 'object') return false;
  const v = value as FxPending; const r = v.request;
  if (!r || !fxUuid(r.requestRef)) return false;
  if (v.kind === 'OPEN') return Object.keys(r).length === 1;
  if (v.kind === 'EXCHANGE') return fxUuid(r.quoteRef) && Object.keys(r).length === 2;
  return v.kind === 'TRANSFER' && Object.keys(r).length === 4 && fxUuid(r.sourceAccountRef) &&
    typeof r.destinationAccountNumber === 'string' && /^\d{13}$/.test(r.destinationAccountNumber) &&
    typeof r.amount === 'string' && fxMinor(r.amount, 'USD') !== null;
}
const pendingKey = (owner: string) => `wonday.banking.pending-fx.v1.${owner}`;
export function readFxPending(owner: string): FxPending | null {
  const raw = sessionStorage.getItem(pendingKey(owner));
  if (!raw) return null;
  const value: unknown = JSON.parse(raw);
  if (!validFxPending(value)) throw new Error('저장된 USD 거래 요청을 확인하지 못했어요. 거래 내역을 먼저 확인해 주세요.');
  return Object.freeze({ kind: value.kind, request: Object.freeze({ ...value.request }) });
}
export function saveFxPending(owner: string, value: FxPending) {
  if (!validFxPending(value)) throw new Error('거래 요청을 확인해 주세요.');
  const previous = readFxPending(owner);
  if (previous && JSON.stringify(previous) !== JSON.stringify(value)) throw new Error('이전 USD 거래 결과를 먼저 확인해 주세요.');
  sessionStorage.setItem(pendingKey(owner), JSON.stringify(value));
}
export function clearFxPending(owner: string, ref: string) {
  if (readFxPending(owner)?.request.requestRef === ref) sessionStorage.removeItem(pendingKey(owner));
}
