import Icon from "./Icon";
import { Badge } from "./ui";
import { preparationLabels } from "../demo/fixtures";
import { calculatedScore, stageLabels, receiptNumber } from "../demo/workflow";
import type { ReviewCase } from "../demo/workflow";
import { dateTime, money } from "../lib/presentation";
import type { PayoutState } from "../hooks/useClaimPayout";
import { payoutStatusLabels } from "../lib/payoutPresentation";

// 서버 접수의 지급 단계는 청구 심사 상태가 아니라 지급 조회 응답으로 판정한다.
function serverPayoutStep(item: ReviewCase, payout?: PayoutState) {
  if (payout?.kind === "ready") {
    const { status, amount, paidAt, requestedAt } = payout.payout;
    return { at: paidAt ?? requestedAt ?? undefined, detail: payoutStatusLabels[status].label + (status === "PAID" ? " · " + money(amount) : ""), done: status === "PAID" };
  }
  if (item.stage === "PAID") return { at: undefined, detail: "지급 완료 · 금액·시각은 지급 상태에서 확인", done: true };
  if (item.stage !== "APPROVED") return { at: undefined, detail: "최종 승인 후 지급 건 생성", done: false };
  if (payout?.kind === "missing") return { at: undefined, detail: "지급 정보 확인 필요", done: false };
  if (payout?.kind === "error") return { at: undefined, detail: "지급 상태 조회 실패", done: false };
  return { at: undefined, detail: "승인 완료 · 지급 상태 확인 중", done: false };
}

export default function ReviewProgress({ item, open, payout }: { item: ReviewCase; open: () => void; payout?: PayoutState }) {
  const { claim, stage, assessment } = item;
  const prepared = claim.preparation === "READY" && claim.stationCode !== null;
  const decided = stage !== "REVIEWING" && stage !== "ON_HOLD" && stage !== "UNKNOWN";
  const rejected = stage === "REJECTED";
  const scored = calculatedScore(item);
  // 반려되면 마지막 단계가 '반려'로 끝나므로 진행 중인 단계가 없다.
  const held = stage === "ON_HOLD";
  const active = rejected ? -1 : decided ? 4 : held ? 3 : !prepared ? 1 : !assessment && !scored ? 2 : 3;
  const cycleStart = item.history.findLastIndex(event => event.action === "서류 보완 재접수");
  const cycle = item.history.slice(cycleStart < 0 ? 0 : cycleStart);
  const decision = cycle.findLast((event) => event.action === "승인" || event.action === "반려");
  // 보류는 최종 결정이 아니다. 심사 결정 단계에 멈춰 있음을 보류 시각과 함께 보여 준다.
  const holdEvent = cycle.findLast(event => event.action === "보류");
  const preparationEvent = cycle.findLast(event => event.action.includes("자료") && !event.action.includes("결과"));
  const analysisEvent = cycle.findLast(event => event.action.includes("분석") || event.action.includes("결과"));
  const steps = [
    { label: "접수", at: item.resubmittedAt ?? claim.openedAt, detail: "보상 접수 등록", done: true },
    // 서버 접수는 별도 자료 확인 이력이 없으므로 서버가 저장한 관측소 선정 시각을 사용한다.
    { label: "자료 확인", at: preparationEvent?.at ?? (prepared ? item.source?.weatherStation?.selectedAt : undefined), detail: prepared ? "근무·기상 자료 준비" : preparationLabels[claim.preparation].label, done: prepared },
    { label: "분석 결과", at: analysisEvent?.at ?? (assessment ? undefined : item.source?.assessment?.latest?.completedAt ?? undefined),
      detail: assessment ? (item.serverRecord ? "지급표 기준 금액 " : "예시 산정액 ") + money(assessment.amount) : scored ? `${scored.model} 위험지수 ${scored.score}점` : "분석 결과 대기",
      done: assessment !== null || scored !== null },
    held ? { label: "심사 결정", at: holdEvent?.at, detail: "보류 중 · 심사 재개 대기", done: false, held: true }
    : { label: "심사 결정", at: decision?.at, detail: decision ? rejected ? "심사 완료" : "승인 처리" : "담당자 검토 대기", done: decided },
    // 반려는 지급 단계 대신 마지막 단계에 '반려'로 끝난다.
    rejected ? { label: "반려", at: decision?.at, detail: "반려 처리 · 지급 없음", done: true, rejectedEnd: true }
    : item.serverRecord ? { label: "지급", ...serverPayoutStep(item, payout) }
      : { label: "지급", at: item.paidAt, detail: item.paidAt ? "모의 지급 완료" : stage === "APPROVED" ? "승인 금액 지급 대기" : "승인 후 진행", done: stage === "PAID" },
  ] as { label: string; at?: string | null; detail: string; done: boolean; rejectedEnd?: boolean; held?: boolean }[];
  return (
    <article className={`review-tracking-row ${rejected ? "review-tracking-rejected" : ""}`}>
      <header className="review-tracking-customer">
        <span className="review-tracking-icon"><Icon name="file" size={21} /></span>
        <button onClick={open}><strong className="review-progress-identity"><span>{claim.memberName}</span><i aria-hidden="true" /><span>접수 #{receiptNumber(item)}</span></strong></button>
        <Badge tone={stageLabels[stage].tone}>{stageLabels[stage].label}</Badge>
      </header>
      <ol className="review-tracking-steps" aria-label="보상 처리 단계">
        {steps.map((step, index) => (
          <li key={step.label} className={`${step.done ? "step-done" : ""} ${step.rejectedEnd ? "step-rejected" : ""} ${step.held ? "step-held" : ""} ${index === active && stage !== "PAID" ? "step-current" : ""}`} aria-current={index === active && stage !== "PAID" ? "step" : undefined}>
            <span className="review-step-point">{step.rejectedEnd ? <Icon name="close" size={13} /> : step.done ? <Icon name="check" size={13} /> : <span />}</span>
            <strong>{step.label}</strong>
            <time className="review-step-time" dateTime={step.at ?? undefined}>{step.at ? dateTime(step.at) : step.done || step.held ? "처리 일시 미기록" : "대기 중"}</time>
            <span className="review-step-description">{step.detail}</span>
          </li>
        ))}
      </ol>
      <button className="review-tracking-open" onClick={open} aria-label={`${claim.memberName} 접수 ${claim.id} 심사 상세`}>심사 상세 <Icon name="arrow" size={17} /></button>
    </article>
  );
}
