import type { Claim, Tone } from "./types";
import type { ClaimDetail } from "../api/adminClaimApi";

export type CaseStage = "REVIEWING" | "ON_HOLD" | "APPROVED" | "REJECTED" | "PAID" | "UNKNOWN";
export type CaseAction = "APPROVE" | "REJECT" | "HOLD" | "RESUME" | "PAY" | "RESUBMIT" | "ANALYZE";
export interface CaseHistory {
  revision?: number;
  action: string;
  at: string;
  reason: string;
  actor: string;
}
export interface ReviewCase {
  serverRecord?: boolean;
  serverStatus?: string;
  historyError?: string;
  detailError?: string;
  source?: ClaimDetail;
  review?: ClaimDetail["review"];
  claim: Claim;
  stage: CaseStage;
  assessment: { score: number; model: "R1" | "R2"; amount: number } | null;
  history: CaseHistory[];
  paidAt: string | null;
  revision?: number;
  resubmittedAt?: string;
}
export const stageLabels: Record<CaseStage, { label: string; tone: Tone }> = {
  UNKNOWN: { label: "상태 확인 필요", tone: "neutral" },
  REVIEWING: { label: "심사 대기", tone: "blue" },
  ON_HOLD: { label: "보류", tone: "amber" },
  // 청구 심사 상태다. APPROVED는 승인 완료일 뿐 지급 완료가 아니며, 실제 지급 결과는 지급 조회 API로 따로 표시한다.
  APPROVED: { label: "승인 완료 · 지급 진행", tone: "amber" },
  REJECTED: { label: "반려", tone: "neutral" },
  // 서버는 은행 지급 완료를 확인한 뒤에만 접수를 PAID로 바꾼다.
  PAID: { label: "지급 완료", tone: "green" },
};
export const receiptNumber = (item: ReviewCase) => String(item.claim.id) + (item.revision ? "-" + item.revision : "");

// 실제 모델 실행·재접수 API가 준비되기 전에는 서버 접수의 임의 분석을 허용하지 않는다.
export const canAnalyze = (item: ReviewCase) => !item.serverRecord && item.stage === "REVIEWING" && !!item.revision &&
  item.assessment === null && item.claim.preparation === "READY" && item.claim.stationCode !== null;

export function rejectionHistory(item: ReviewCase) {
  let cycle = 0;
  return item.history.flatMap(event => {
    if (event.action === "서류 보완 재접수") cycle += 1;
    return event.action === "반려" || event.action === "REJECT"
      ? [{ ...event, revision: event.revision ?? cycle }] : [];
  });

}

export const canApprove = (item: ReviewCase) =>
  item.serverRecord ? item.stage === "REVIEWING" && item.review?.ready === true && !item.historyError && !item.detailError :
  item.stage === "REVIEWING" &&
  item.assessment !== null &&
  item.claim.preparation === "READY" &&
  item.claim.stationCode !== null;

// 계산은 끝났지만 승인할 수 없을 때 산정액 자리에 보여 줄 짧은 상태. 지급 여부가 확정되지 않은 사유는 "확인 필요"로 둔다.
// 서버가 계산을 끝낸 최근 요청의 점수. 승인·반려 여부와 무관하게 표시만 하고 금액이나 승인 판단에는 쓰지 않는다.
export const calculatedScore = (item: ReviewCase) => {
  const latest = item.serverRecord ? item.source?.assessment?.latest : undefined;
  return latest?.status === "CALCULATED" && latest.score !== null ? { score: latest.score, model: latest.targetIndex ?? "R1/R2" } : null;
};
export const unpayableAmountLabel = (code?: string | null) => ({
  NO_PAYABLE_AMOUNT: "지급 대상 아님", MODEL_RESULT_NOT_PAYABLE: "지급 대상 아님",
  ANNUAL_LIMIT_EXHAUSTED: "한도 소진", DAILY_ALREADY_APPROVED: "당일 지급 완료",
  PAYOUT_TABLE_MISSING: "지급표 확인 필요", PAYOUT_TABLE_AMBIGUOUS: "지급표 확인 필요",
}[code ?? ""] ?? "확인 필요");
export const reviewBlockedMessage = (code?: string | null) => ({
  MODEL_RESULT_MISSING: "워커 점수가 아직 도착하지 않았어요.", MODEL_CALCULATION_IN_PROGRESS: "위험지수를 계산하고 있어요. 완료되면 승인할 수 있어요.",
  MODEL_RESULT_SUPERSEDED: "더 최근 계산 요청이 있어 그 결과를 기다려야 해요.", MODEL_RESULT_REQUEST_MISMATCH: "최근 계산 요청과 결과가 일치하지 않아요. 재요청해 주세요.",
  MODEL_RESULT_TARGET_MISMATCH: "접수 사유와 계산 지수가 일치하지 않아요. 재요청해 주세요.", MODEL_RESULT_NOT_READY: "선택 지수의 계산 완료 결과를 확인해야 해요.",
  MODEL_RESULT_NOT_PAYABLE: "계산 결과가 지급 가능 상태가 아니에요.", MODEL_QUALITY_PENDING: "기상 자료 품질을 확인해야 해요.",
  PAYOUT_TABLE_MISSING: "이 상품·작업군·점수에 적용할 지급표가 아직 등록되지 않았어요.",
  PAYOUT_TABLE_AMBIGUOUS: "지급표 구간이 겹쳐 확인이 필요해요.", NO_PAYABLE_AMOUNT: "지급표상 지급 금액이 없는 구간이에요.",
  CLAIM_DATA_UNAVAILABLE: "접수의 취소 사유와 작업군을 확인해야 해요.",
  ANNUAL_LIMIT_EXHAUSTED: "이 계약의 연간 누적 보험금 한도를 모두 사용했어요.",
  ANNUAL_LIMIT_UNAVAILABLE: "계약의 연간 보험금 한도를 확인해야 해요.",
  DAILY_ALREADY_APPROVED: "같은 계약의 해당 작업일에는 이미 승인된 대표 배정이 있어요.",
  DAILY_WORK_UNCONFIRMED: "확정 배정의 한국시간 작업일을 확인해야 해요.",
  DAILY_LIMIT_UNAVAILABLE: "계약의 하루 승인 기준을 확인해야 해요.",
  CONTRACT_APPROVAL_AMOUNT_UNKNOWN: "과거 승인 금액이 미확인이라 연간 잔여 한도를 확인해야 해요.",
}[code ?? ""] ?? "승인에 필요한 점수와 지급표를 확인하고 있어요.");
