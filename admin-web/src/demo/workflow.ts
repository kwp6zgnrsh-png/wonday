import { demoClaims } from "./fixtures";
import type { Claim, Tone } from "./types";

export type CaseStage = "REVIEWING" | "APPROVED" | "REJECTED" | "PAID";
export type CaseAction = "APPROVE" | "REJECT" | "PAY" | "RESUBMIT" | "ANALYZE";
export interface CaseHistory {
  revision?: number;
  action: string;
  at: string;
  reason: string;
  actor: string;
}
export interface ReviewCase {
  claim: Claim;
  stage: CaseStage;
  assessment: { score: number; model: "R1" | "R2"; amount: number } | null;
  history: CaseHistory[];
  paidAt: string | null;
  revision?: number;
  resubmittedAt?: string;
}
export const stageLabels: Record<CaseStage, { label: string; tone: Tone }> = {
  REVIEWING: { label: "심사 대기", tone: "blue" },
  APPROVED: { label: "승인 · 지급 대기", tone: "amber" },
  REJECTED: { label: "반려", tone: "neutral" },
  PAID: { label: "모의 지급 완료", tone: "green" },
};
// 예시 모델 결과와 금액은 화면 검토용 고정 값이다. 점수 → 지급률 계산 규칙은 정의하지 않는다.
export function initialCases(multipleClaims = false): ReviewCase[] {
  const cases: ReviewCase[] = demoClaims.map((claim) => {
    const assessment =
      claim.id === 108
        ? { score: 82.4, model: "R1" as const, amount: 72000 }
        : claim.id === 104
          ? { score: 77.2, model: "R1" as const, amount: 60000 }
          : null;
    return {
      claim,
      assessment,
      stage: claim.id === 104 ? "APPROVED" : "REVIEWING",
      paidAt: null,
      history: [
        {
          action: "자동 접수",
          at: claim.openedAt,
          reason: "기상 사유 근무 취소 접수 · 예시",
          actor: "시스템 · 예시",
        },
        ...(assessment
          ? [
              {
                action: "예시 분석 결과 준비",
                at: "2026-11-29T09:00:00+09:00",
                reason: "모델 결과와 산정 금액을 가정한 시연 데이터",
                actor: "시스템 · 예시",
              },
            ]
          : []),
        ...(claim.id === 104
          ? [
              {
                action: "승인",
                at: "2026-11-29T09:10:00+09:00",
                reason: "근무·계약 및 예시 산정 결과 확인",
                actor: "시연 관리자",
              },
            ]
          : []),
      ],
    };
  });
  if (!multipleClaims) return cases;
  const source = cases.find(item => item.claim.id === 108)!;
  const additional: ReviewCase[] = [27,25].map((day,index) => {
    const workDate = "2026-11-"+day;
    const before = "2026-11-"+(day-1);
    const approved = index === 0;
    return {...source, claim:{...source.claim,id:109+index,assignmentId:7109+index,workDate,startAt:workDate+"T08:00:00+09:00",endAt:workDate+"T17:00:00+09:00",openedAt:before+"T18:00:00+09:00",cancelledAt:before+"T16:00:00+09:00"},stage:approved?"APPROVED":"REJECTED",assessment:approved?{score:77.2,model:"R1",amount:60000}:null,history:[{action:"자동 접수",at:before+"T18:00:00+09:00",reason:"다중 청구 화면 확인용 가상 데이터",actor:"시스템 · 예시"},{action:approved?"승인":"반려",at:workDate+"T09:00:00+09:00",reason:approved?"근무·취소 근거 확인 · 예시":"약정된 근무 조건과 취소 근거 불일치 · 예시",actor:"시연 관리자"}]};
  });
  return [...cases,...additional];
}
export const receiptNumber = (item: ReviewCase) => String(item.claim.id) + (item.revision ? "-" + item.revision : "");

// A resubmission waits for an explicit new-cycle simulated result.
export const canAnalyze = (item: ReviewCase) => item.stage === "REVIEWING" && !!item.revision &&
  item.assessment === null && item.claim.preparation === "READY" && item.claim.stationCode !== null &&
  initialCases().some(sample => sample.claim.id === item.claim.id && sample.assessment !== null);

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

// 버튼 상태와 별개로 전이를 검증한다. 빠른 중복 클릭도 승인·지급 이력을 중복 생성하지 않는다.
export function transitionCases(
  items: ReviewCase[],
  id: number,
  action: CaseAction,
  reason: string,
  at: string,
): ReviewCase[] {
  if (!reason.trim()) return items;
  return items.map((item) => {
    if (item.claim.id !== id) return item;
    if (action === "ANALYZE") {
      if (!canAnalyze(item)) return item;
      const assessment = initialCases().find(sample => sample.claim.id === id)!.assessment!;
      return { ...item, assessment: { ...assessment }, history: [...item.history, {
        action: "예시 분석 결과 준비", at, revision: item.revision,
        reason: "접수 #" + receiptNumber(item) + " 보완 자료 확인 후 새 차수의 예시 산정 결과 준비",
        actor: "시스템 · 예시",
      }] };
    }
    if (action === "RESUBMIT") {
      if (item.stage !== "REJECTED") return item;
      const revision = (item.revision ?? 0) + 1;
      return {...item, stage:"REVIEWING", revision, resubmittedAt:at, assessment:null, paidAt:null, history:[...item.history,{action:"서류 보완 재접수",at,reason:"접수 #"+item.claim.id+"-"+revision+" · "+reason.trim(),actor:"시연 관리자"}]};
    }
    if (action === "APPROVE" && !canApprove(item)) return item;
    if (action === "REJECT" && item.stage !== "REVIEWING") return item;
    if (
      action === "PAY" &&
      (item.stage !== "APPROVED" || !item.assessment || item.paidAt !== null)
    )
      return item;
    const stage =
      action === "APPROVE"
        ? "APPROVED"
        : action === "REJECT"
          ? "REJECTED"
          : "PAID";
    return {
      ...item,
      stage,
      paidAt: action === "PAY" ? at : item.paidAt,
      history: [
        ...item.history,
        {
          action:
            action === "APPROVE"
              ? "승인"
              : action === "REJECT"
                ? "반려"
                : "모의 지급 완료",
          at,
          reason: reason.trim(),
          revision: item.revision ?? 0,
          actor: "시연 관리자",
        },
      ],
    };
  });
}
