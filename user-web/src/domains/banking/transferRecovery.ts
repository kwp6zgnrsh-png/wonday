import { BankingApiError, getBankTransfer, sendBankTransfer } from './api/bankingApi';
import { transferResultMatches } from './transferModel';
import type { BankTransferRequest, BankTransferResult } from './transferModel';

export type TransferOutcome =
  | { kind: 'success'; result: BankTransferResult }
  | { kind: 'failed'; message: string }
  | { kind: 'pending'; message: string; canRetry: boolean };

export async function lookupTransfer(request: BankTransferRequest, signal: AbortSignal): Promise<TransferOutcome> {
  try {
    const result = await getBankTransfer(request.transferRef, signal);
    if (!transferResultMatches(result, request)) return { kind: 'pending', canRetry: false,
      message: '조회 결과와 요청 정보가 일치하지 않아요. 새 이체를 요청하지 말고 서비스 담당자에게 확인해 주세요.' };
    if (result.status === 'SUCCEEDED') return { kind: 'success', result };
    if (result.status === 'FAILED') return { kind: 'failed', message: '이체가 완료되지 않았어요. 계좌 정보와 잔액을 확인해 주세요.' };
    return { kind: 'pending', canRetry: false, message: '은행에서 이체를 처리하고 있어요. 잠시 후 결과를 다시 확인해 주세요.' };
  } catch (error) {
    if (signal.aborted || error instanceof BankingApiError && error.status === 401) throw error;
    return { kind: 'pending', canRetry: error instanceof BankingApiError && error.status === 404 && error.code === 'TRANSFER_NOT_FOUND',
      message: error instanceof BankingApiError && error.status === 404 && error.code === 'TRANSFER_NOT_FOUND' ?
        '아직 조회 가능한 이체 기록이 없어요. 같은 요청으로 다시 전송하거나 결과를 다시 확인할 수 있어요.' :
        '이체 결과를 확인하지 못했어요. 새 이체를 만들지 않고 기존 결과를 다시 확인해 주세요.' };
  }
}

export async function submitTransfer(request: BankTransferRequest, signal: AbortSignal, firstAttempt: boolean): Promise<TransferOutcome> {
  try {
    const result = await sendBankTransfer(request, signal);
    if (transferResultMatches(result, request)) return { kind: 'success', result };
  } catch (error) {
    if (signal.aborted || error instanceof BankingApiError && error.status === 401) throw error;
    // 첫 요청의 명확한 거절만 확정 실패로 처리한다. 이전 응답이 불명확했다면 항상 조회한다.
    const rejected = error instanceof BankingApiError && (
      error.status === 400 && error.code === 'INVALID_REQUEST' ||
      error.status === 403 && error.code === 'ACCESS_DENIED' ||
      error.status === 404 && error.code === 'RESOURCE_NOT_FOUND' ||
      error.status === 409 && error.code === 'TRANSFER_REJECTED');
    if (firstAttempt && rejected) return { kind: 'failed', message: '이체를 처리할 수 없어요. 계좌 정보와 출금 가능 잔액을 확인해 주세요.' };
  }
  return lookupTransfer(request, signal);
}

export async function retryTransfer(request: BankTransferRequest, signal: AbortSignal): Promise<TransferOutcome> {
  const outcome = await lookupTransfer(request, signal);
  // 미발견은 이전 요청의 실패를 뜻하지 않는다. 재전송해도 동일한 참조값과 본문을 유지한다.
  return outcome.kind === 'pending' && outcome.canRetry ? submitTransfer(request, signal, false) : outcome;
}
