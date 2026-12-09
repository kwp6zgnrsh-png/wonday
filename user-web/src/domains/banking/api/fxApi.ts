import { bankingRequest, getBankCsrf, BankingApiError } from './bankingApi';
import type { FxPending, FxQuote, FxResult, FxOpenResult, FxKind } from '../fxModel';
import { fxUuid, fxMinor, validFxPending } from '../fxModel';
const object = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const instant = (v: unknown): v is string => typeof v === 'string' && /T.*(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
const invalid = () => new BankingApiError('USD 거래 응답을 확인하지 못했어요. 기존 요청 결과를 다시 확인해 주세요.');
async function json(response: Response): Promise<unknown> {
  if (!response.headers.get('Content-Type')?.includes('application/json')) throw invalid();
  return response.json();
}
export function readFxResult(value: unknown, kind: FxKind, requestRef: string): FxResult | FxOpenResult {
  if (!object(value) || value.requestRef !== requestRef) throw invalid();
  if (kind === 'OPEN') {
    if (!fxUuid(value.accountRef) || value.currency !== 'USD' || typeof value.bankCode !== 'string' || !/^\d{3}$/.test(value.bankCode) || typeof value.maskedAccountNumber !== 'string' || !value.maskedAccountNumber) throw invalid();
    return value as FxOpenResult;
  }
  if (!fxUuid(value.transactionRef) || !fxUuid(value.sourceAccountRef) || value.kind !== (kind === 'TRANSFER' ? 'USD_TRANSFER' : 'EXCHANGE') ||
    typeof value.destinationLastFour !== 'string' || !/^\d{4}$/.test(value.destinationLastFour) ||
    !['KRW','USD'].includes(String(value.sourceCurrency)) || !['KRW','USD'].includes(String(value.destinationCurrency)) ||
    typeof value.debitAmount !== 'string' || typeof value.creditAmount !== 'string' ||
    fxMinor(value.debitAmount, value.sourceCurrency as 'KRW' | 'USD') === null || fxMinor(value.creditAmount, value.destinationCurrency as 'KRW' | 'USD') === null || !instant(value.completedAt)) throw invalid();
  if (kind === 'TRANSFER' && value.quoteRef !== null || kind === 'EXCHANGE' && !fxUuid(value.quoteRef)) throw invalid();
  if (kind === 'TRANSFER' && (value.sourceCurrency !== 'USD' || value.destinationCurrency !== 'USD' || value.debitAmount !== value.creditAmount) ||
      kind === 'EXCHANGE' && value.sourceCurrency === value.destinationCurrency) throw invalid();
  return value as FxResult;
}
function correlate(result: FxResult | FxOpenResult, pending: FxPending) {
  if (pending.kind === 'EXCHANGE' && ('accountRef' in result || result.quoteRef !== pending.request.quoteRef)) throw invalid();
  if (pending.kind === 'TRANSFER' && ('accountRef' in result || result.sourceAccountRef !== pending.request.sourceAccountRef ||
      result.destinationLastFour !== pending.request.destinationAccountNumber?.slice(-4) || fxMinor(result.debitAmount, 'USD') !== fxMinor(pending.request.amount!, 'USD'))) throw invalid();
  return result;
}
export async function postFxOperation(pending: FxPending, signal: AbortSignal): Promise<FxOpenResult | FxResult> {
  if (!validFxPending(pending)) throw invalid();
  const path = pending.kind === 'OPEN' ? '/fx/accounts' : pending.kind === 'EXCHANGE' ? '/fx/exchanges' : '/fx/transfers';
  const csrf = await getBankCsrf(signal);
  return bankingRequest(path, async response => correlate(readFxResult(await json(response), pending.kind, pending.request.requestRef), pending), signal, {
    method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token }, body: JSON.stringify(pending.request),
  });
}
export function lookupFxOperation(pending: FxPending, signal: AbortSignal): Promise<FxOpenResult | FxResult> {
  if (!validFxPending(pending)) throw invalid();
  return bankingRequest(`/fx/operations/${pending.request.requestRef}?kind=${pending.kind}`, async response => correlate(readFxResult(await json(response), pending.kind, pending.request.requestRef), pending), signal);
}
export async function createFxQuote(sourceAccountRef: string, destinationAccountRef: string, amount: string, signal: AbortSignal): Promise<FxQuote> {
  if (!fxUuid(sourceAccountRef) || !fxUuid(destinationAccountRef) || sourceAccountRef === destinationAccountRef) throw invalid();
  const csrf = await getBankCsrf(signal);
  return bankingRequest('/fx/quotes', async response => {
    const value = await json(response);
    if (!object(value) || !fxUuid(value.quoteRef) || value.sourceAccountRef !== sourceAccountRef || value.destinationAccountRef !== destinationAccountRef ||
        !['KRW','USD'].includes(String(value.sourceCurrency)) || !['KRW','USD'].includes(String(value.destinationCurrency)) || value.sourceCurrency === value.destinationCurrency ||
        typeof value.debitAmount !== 'string' || typeof value.creditAmount !== 'string' ||
        fxMinor(value.debitAmount, value.sourceCurrency as 'KRW' | 'USD') === null || fxMinor(value.debitAmount, value.sourceCurrency as 'KRW' | 'USD') !== fxMinor(amount, value.sourceCurrency as 'KRW' | 'USD') || fxMinor(value.creditAmount, value.destinationCurrency as 'KRW' | 'USD') === null ||
        typeof value.krwPerUsd !== 'string' || !/^\d+(?:\.\d{1,8})?$/.test(value.krwPerUsd) || Number(value.krwPerUsd) <= 0 || !Number.isFinite(Number(value.krwPerUsd)) ||
        typeof value.rateDate !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value.rateDate) || !instant(value.expiresAt) || value.fee !== '0') throw invalid();
    return value as FxQuote;
  }, signal, { method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token }, body: JSON.stringify({ sourceAccountRef, destinationAccountRef, amount }) });
}
export function getUsdAccountNumber(accountRef: string, signal: AbortSignal): Promise<string> {
  if (!fxUuid(accountRef)) throw invalid();
  return bankingRequest(`/fx/accounts/${accountRef}/number`, async response => {
    const value = await json(response);
    if (!object(value) || value.accountRef !== accountRef || typeof value.accountNumber !== 'string' || !/^\d{13}$/.test(value.accountNumber)) throw invalid();
    return value.accountNumber;
  }, signal);
}
