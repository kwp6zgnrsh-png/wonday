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
  APPROVED: { label: "승인 · 지급 대기", tone: "amber" },
  REJECTED: { label: "반려", tone: "neutral" },
  PAID: { label: "모의 지급 완료", tone: "green" },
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

export const reviewBlockedMessage = (code?: string | null) => ({
  MODEL_RESULT_MISSING: "워커 점수가 아직 도착하지 않았어요.", MODEL_RESULT_NOT_READY: "선택 지수의 계산 완료 결과를 확인해야 해요.",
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
