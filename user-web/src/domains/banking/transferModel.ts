export type BankTransferRequest = Readonly<{
  transferRef: string; sourceAccountRef: string; destinationBankCode: string; destinationAccountNumber: string; amount: number;
}>;
export type BankTransferResult = Readonly<{
  transferRef: string; transactionRef: string; sourceAccountRef: string; destinationBankCode: string;
  destinationLastFour: string; amount: number; currency: 'KRW';
  status: 'REQUESTED' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED';
  requestedAt: string | null; completedAt: string | null; failureCode: string | null;
}>;
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export function validTransferRequest(value: unknown): value is BankTransferRequest {
  if (typeof value !== 'object' || value === null) return false;
  const input = value as Record<string, unknown>;
  return typeof input.transferRef === 'string' && uuidPattern.test(input.transferRef) &&
    typeof input.sourceAccountRef === 'string' && uuidPattern.test(input.sourceAccountRef) &&
    typeof input.destinationBankCode === 'string' && /^[0-9]{3}$/.test(input.destinationBankCode) &&
    typeof input.destinationAccountNumber === 'string' && /^[0-9]{13}$/.test(input.destinationAccountNumber) &&
    typeof input.amount === 'number' && Number.isSafeInteger(input.amount) && input.amount > 0;
}
export function transferResultMatches(result: BankTransferResult, request: BankTransferRequest): boolean {
  return result.transferRef.toLowerCase() === request.transferRef.toLowerCase() &&
    result.sourceAccountRef.toLowerCase() === request.sourceAccountRef.toLowerCase() && result.amount === request.amount &&
    result.destinationBankCode === request.destinationBankCode && result.destinationLastFour === request.destinationAccountNumber.slice(-4);
}
export function parseTransferAmount(value: string): number | null {
  if (!/^[0-9]{1,16}$/.test(value)) return null;
  const amount = Number(value);
  return Number.isSafeInteger(amount) && amount > 0 ? amount : null;
}
export function formatTransferAccount(value: string): string {
  if (value.length <= 4) return value;
  if (value.length <= 7) return `${value.slice(0, 4)}-${value.slice(4)}`;
  return `${value.slice(0, 4)}-${value.slice(4, 7)}-${value.slice(7)}`;
}
