import Icon from "./Icon";
import { Badge } from "./ui";
import { preparationLabels, reasonLabels } from "../demo/fixtures";
import { stageLabels } from "../demo/workflow";
import type { ReviewCase } from "../demo/workflow";
import { dateTime, money } from "../lib/presentation";

export default function ReviewProgress({ item, open }: { item: ReviewCase; open: () => void }) {
  const { claim, stage, assessment } = item;
  const prepared = claim.preparation === "READY" && claim.stationCode !== null;
  const decided = stage !== "REVIEWING";
  const rejected = stage === "REJECTED";
  const active = decided ? (rejected ? 3 : 4) : !prepared ? 1 : !assessment ? 2 : 3;
  const decision = item.history.findLast((event) => event.action === "승인" || event.action === "반려");
  const steps = [
    { label: "접수", detail: dateTime(claim.openedAt), done: true },
    { label: "자료 확인", detail: prepared ? "근무·기상 자료 준비" : preparationLabels[claim.preparation].label, done: prepared },
    { label: "분석 결과", detail: assessment ? `예시 산정액 ${money(assessment.amount)}` : "분석 결과 대기", done: assessment !== null },
    { label: "심사 결정", detail: decision ? `${rejected ? "반려" : "승인"} · ${dateTime(decision.at)}` : "담당자 검토 대기", done: decided },
    { label: "지급", detail: item.paidAt ? dateTime(item.paidAt) : rejected ? "반려로 종료" : stage === "APPROVED" ? "승인 금액 지급 대기" : "승인 후 진행", done: stage === "PAID" },
  ];
  return (
    <article className={`review-tracking-row ${rejected ? "review-tracking-rejected" : ""}`}>
      <header className="review-tracking-customer">
        <span className="review-tracking-icon"><Icon name="file" size={21} /></span>
        <button onClick={open}><strong>#{claim.id} · {claim.memberName}</strong><span>{claim.workDate} · {reasonLabels[claim.reason]}</span></button>
        <Badge tone={stageLabels[stage].tone}>{stageLabels[stage].label}</Badge>
      </header>
      <ol className="review-tracking-steps" aria-label="보상 처리 단계">
        {steps.map((step, index) => (
          <li key={step.label} className={`${step.done ? "step-done" : ""} ${index === active && stage !== "PAID" ? "step-current" : ""}`} aria-current={index === active && stage !== "PAID" ? "step" : undefined}>
            <span className="review-step-point">{step.done ? <Icon name="check" size={13} /> : <span />}</span>
            <strong>{step.label}</strong>
            <span>{step.detail}</span>
          </li>
        ))}
      </ol>
      <button className="review-tracking-open" onClick={open} aria-label={`${claim.memberName} 접수 ${claim.id} 심사 상세`}>심사 상세 <Icon name="arrow" size={17} /></button>
    </article>
  );
}
