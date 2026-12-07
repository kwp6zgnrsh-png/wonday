import { validTransferRequest } from './transferModel';
import type { BankTransferRequest } from './transferModel';

const prefix = 'wonday.banking.pending-transfer.v1.';
const copyRequest = (request: BankTransferRequest): BankTransferRequest => Object.freeze({
  transferRef: request.transferRef, sourceAccountRef: request.sourceAccountRef,
  destinationBankCode: request.destinationBankCode, destinationAccountNumber: request.destinationAccountNumber, amount: request.amount,
});
export function pendingTransferKey(customerRef: string): string { return prefix + customerRef; }

// 미확정 요청을 새 참조값으로 바꾸지 않는다. 인증 토큰과 계좌 비밀번호는 보관하지 않는다.
export function readPendingTransfer(customerRef: string): BankTransferRequest | null {
  try {
    const raw = sessionStorage.getItem(pendingTransferKey(customerRef));
    if (!raw) return null;
    const value: unknown = JSON.parse(raw);
    if (!value || typeof value !== 'object') return null;
    const record = value as Record<string, unknown>;
    if (record.customerRef !== customerRef || !validTransferRequest(record.request)) return null;
    return copyRequest(record.request);
  } catch { return null; }
}
export function savePendingTransfer(customerRef: string, request: BankTransferRequest): void {
  if (!validTransferRequest(request)) throw new Error('이체 요청 정보를 확인해 주세요.');
  const previous = readPendingTransfer(customerRef);
  const snapshot = copyRequest(request);
  if (previous && JSON.stringify(previous) !== JSON.stringify(snapshot)) throw new Error('진행 중인 이체 결과를 먼저 확인해 주세요.');
  try { sessionStorage.setItem(pendingTransferKey(customerRef), JSON.stringify({ customerRef, request: snapshot })); }
  catch { throw new Error('진행 중인 이체를 보관하지 못했어요. 브라우저 설정을 확인한 뒤 다시 시도해 주세요.'); }
}
export function clearPendingTransfer(customerRef: string, transferRef: string): void {
  const previous = readPendingTransfer(customerRef);
  if (previous?.transferRef === transferRef) {
    try { sessionStorage.removeItem(pendingTransferKey(customerRef)); } catch { /* 조회로 완료된 결과는 다시 대조할 수 있다. */ }
  }
}
