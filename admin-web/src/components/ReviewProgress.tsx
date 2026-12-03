import Icon from "./Icon";
import { Badge } from "./ui";
import { preparationLabels } from "../demo/fixtures";
import { stageLabels, receiptNumber } from "../demo/workflow";
import type { ReviewCase } from "../demo/workflow";
import { dateTime, money } from "../lib/presentation";

export default function ReviewProgress({ item, open }: { item: ReviewCase; open: () => void }) {
  const { claim, stage, assessment } = item;
  const prepared = claim.preparation === "READY" && claim.stationCode !== null;
  const decided = stage !== "REVIEWING" && stage !== "ON_HOLD" && stage !== "UNKNOWN";
  const rejected = stage === "REJECTED";
  const active = decided ? (rejected ? 3 : 4) : !prepared ? 1 : !assessment ? 2 : 3;
  const cycleStart = item.history.findLastIndex(event => event.action === "서류 보완 재접수");
  const cycle = item.history.slice(cycleStart < 0 ? 0 : cycleStart);
  const decision = cycle.findLast((event) => event.action === "승인" || event.action === "반려");
  const preparationEvent = cycle.findLast(event => event.action.includes("자료") && !event.action.includes("결과"));
  const analysisEvent = cycle.findLast(event => event.action.includes("분석") || event.action.includes("결과"));
  const steps = [
    { label: "접수", at: item.resubmittedAt ?? claim.openedAt, detail: "보상 접수 등록", done: true },
    { label: "자료 확인", at: preparationEvent?.at, detail: prepared ? "근무·기상 자료 준비" : preparationLabels[claim.preparation].label, done: prepared },
    { label: "분석 결과", at: analysisEvent?.at, detail: assessment ? (item.serverRecord ? "지급표 기준 금액 " : "예시 산정액 ") + money(assessment.amount) : "분석 결과 대기", done: assessment !== null },
    { label: "심사 결정", at: decision?.at, detail: decision ? rejected ? "반려 처리" : "승인 처리" : "담당자 검토 대기", done: decided },
    { label: "지급", at: item.paidAt, detail: item.paidAt ? "모의 지급 완료" : rejected ? "반려로 종료" : stage === "APPROVED" ? "승인 금액 지급 대기" : "승인 후 진행", done: stage === "PAID" },
  ];
  return (
    <article className={`review-tracking-row ${rejected ? "review-tracking-rejected" : ""}`}>
      <header className="review-tracking-customer">
        <span className="review-tracking-icon"><Icon name="file" size={21} /></span>
        <button onClick={open}><strong className="review-progress-identity"><span>{claim.memberName}</span><i aria-hidden="true" /><span>접수 #{receiptNumber(item)}</span></strong></button>
        <Badge tone={stageLabels[stage].tone}>{stageLabels[stage].label}</Badge>
      </header>
      <ol className="review-tracking-steps" aria-label="보상 처리 단계">
        {steps.map((step, index) => (
          <li key={step.label} className={`${step.done ? "step-done" : ""} ${index === active && stage !== "PAID" ? "step-current" : ""}`} aria-current={index === active && stage !== "PAID" ? "step" : undefined}>
            <span className="review-step-point">{step.done ? <Icon name="check" size={13} /> : <span />}</span>
            <strong>{step.label}</strong>
            <time className="review-step-time" dateTime={step.at ?? undefined}>{step.at ? dateTime(step.at) : step.done ? "처리 일시 미기록" : "대기 중"}</time>
            <span className="review-step-description">{step.detail}</span>
          </li>
        ))}
      </ol>
      <button className="review-tracking-open" onClick={open} aria-label={`${claim.memberName} 접수 ${claim.id} 심사 상세`}>심사 상세 <Icon name="arrow" size={17} /></button>
    </article>
  );
}
