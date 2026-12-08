import { AdminApiError, adminRequest } from "./adminApi";

// 보험금 지급(은행 이체) 상태. 청구 심사 상태(APPROVED·PAID)와 별개로 지급 API 응답만 기준으로 판정한다.
export type PayoutStatus = "READY" | "CONFIRMING" | "PAID";
// 거래참조값(transactionRef)은 화면에 쓰지 않으므로 파싱 결과에 담지 않는다.
export type AdminPayout = { payoutId: number; claimCaseId: number; amount: number; currency: string; status: PayoutStatus;
  requestedAt: string | null; paidAt: string | null };

const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const time = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const optionalTime = (value: unknown): value is string | null => value === null || time(value);
const statuses: readonly PayoutStatus[] = ["READY", "CONFIRMING", "PAID"];
const invalid = () => new AdminApiError("지급 정보 응답을 확인하지 못했어요. 새로고침해 주세요.");

export const payoutMessages: Record<string, string> = {
  INVALID_CLAIM_ID: "접수 번호를 확인해 주세요.",
  PAYOUT_NOT_FOUND: "지급 정보를 찾을 수 없어요.",
  PAYOUT_QUERY_UNAVAILABLE: "지금은 지급 정보를 조회할 수 없어요. 잠시 후 새로고침해 주세요.",
};

export function parsePayout(value: unknown, claimId: number): AdminPayout {
  if (!object(value) || !id(value.payoutId) || value.claimCaseId !== claimId || !id(value.amount) ||
      typeof value.currency !== "string" || !/^[A-Z]{3}$/.test(value.currency) ||
      !statuses.includes(value.status as PayoutStatus) || !optionalTime(value.requestedAt) || !optionalTime(value.paidAt)) throw invalid();
  const status = value.status as PayoutStatus;
  // 지급 완료는 완료 시각이 있어야 하고, 완료 전에는 완료 시각이 없어야 한다.
  if ((status === "PAID") !== (value.paidAt !== null)) throw invalid();
  return { payoutId: value.payoutId, claimCaseId: value.claimCaseId, amount: value.amount, currency: value.currency, status,
    requestedAt: value.requestedAt, paidAt: value.paidAt };
}

// 404는 "지급 건 없음"으로 null을 돌려준다. 지급 완료나 0원으로 바꾸지 않고 호출부가 접수 상태에 맞게 안내한다.
// 401·403·503·형식 오류는 AdminApiError로 그대로 전달한다.
export async function getAdminClaimPayout(claimId: number, signal?: AbortSignal): Promise<AdminPayout | null> {
  if (!id(claimId)) throw new AdminApiError(payoutMessages.INVALID_CLAIM_ID, 400, "INVALID_CLAIM_ID");
  try {
    return await adminRequest(`admin/claims/${claimId}/payout`, value => parsePayout(value, claimId), signal, payoutMessages);
  } catch (error) {
    if (error instanceof AdminApiError && error.status === 404 && !signal?.aborted) return null;
    throw error;
  }
}
