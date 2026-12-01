import type { Claim, Tone } from "./types";
import type { ClaimDetail } from "../api/adminClaimApi";

export type CaseStage = "REVIEWING" | "APPROVED" | "REJECTED" | "PAID" | "UNKNOWN";
export type CaseAction = "APPROVE" | "REJECT" | "PAY" | "RESUBMIT" | "ANALYZE";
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
  item.stage === "REVIEWING" &&
  item.assessment !== null &&
  item.claim.preparation === "READY" &&
  item.claim.stationCode !== null;
