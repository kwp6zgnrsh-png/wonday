import { Badge, Facts, Notice } from "./ui";
import type { PayoutState } from "../hooks/useClaimPayout";
import { PAYOUT_POLL_MS } from "../hooks/useClaimPayout";
import { payoutStatusLabels } from "../lib/payoutPresentation";
import { dateTime, money } from "../lib/presentation";


const amount = (value: number, currency: string) => currency === "KRW" ? money(value) : `${value.toLocaleString("ko-KR")} ${currency}`;

export default function PayoutStatus({ state }: { state: PayoutState }) {
  if (state.kind === "none") return null;
  const canRefresh = !["before-approval", "rejected"].includes(state.kind);
  const busy = state.kind === "loading" || state.refreshing;
  return <section className="review-section payout-status" aria-label="보험금 지급 상태" aria-busy={busy}>
    <header className="payout-status-head">
      <h4>보험금 지급 상태</h4>
      {state.kind === "ready" && <Badge tone={payoutStatusLabels[state.payout.status].tone}>{payoutStatusLabels[state.payout.status].label}</Badge>}
      {canRefresh && <button className="text-button" disabled={busy} onClick={state.refresh}>{busy ? "확인 중…" : "지급 상태 새로고침"}</button>}
    </header>
    {state.kind === "before-approval" && <Notice tone="neutral">최종 승인 전이라 지급 건이 아직 없어요. 최종 승인하면 서버가 보험금 이체를 시작해요.</Notice>}
    {state.kind === "rejected" && <Notice tone="neutral">반려된 접수라 보험금을 지급하지 않아요.</Notice>}
    {state.kind === "loading" && <p role="status">지급 상태를 확인하고 있어요.</p>}
    {state.kind === "missing" && <p role="alert">{state.claimPaid
      ? "지급 완료로 기록된 접수지만 지급 정보를 찾지 못했어요. 지급 기록을 확인해 주세요."
      : "승인은 저장됐지만 지급 정보를 찾지 못했어요. 지급 준비가 늦어지고 있을 수 있으니 잠시 후 새로고침하고, 계속 없으면 지급 누락 여부를 확인해 주세요."}</p>}
    {state.kind === "error" && <p role="alert">{state.status === 401 || state.status === 403 ? "지급 정보를 조회할 권한을 확인하지 못했어요. 접근 상태를 다시 확인해 주세요." : state.message} 자동 확인을 멈췄어요.</p>}
    {state.kind === "ready" && <>
      <Facts items={[
        ["지급 상태", payoutStatusLabels[state.payout.status].label],
        ["실제 지급 금액", amount(state.payout.amount, state.payout.currency)],
        ["지급 요청 시각", state.payout.requestedAt ? dateTime(state.payout.requestedAt) : "기록 없음"],
        ["지급 완료 시각", state.payout.paidAt ? dateTime(state.payout.paidAt) : "지급 완료 전"],
      ]}/>
      {state.payout.status === "READY" && <Notice tone="amber">지급 건이 만들어졌고 은행 이체 요청을 기다리고 있어요. 아직 지급되지 않았어요.</Notice>}
      {state.payout.status === "CONFIRMING" && <Notice tone="blue">은행에 이체를 요청했고 결과를 확인하고 있어요. 지급 완료로 바뀌기 전까지는 지급이 끝난 것이 아니에요.</Notice>}
      {state.auto === "polling" && <p className="supporting-copy" role="status">은행 처리 결과를 {PAYOUT_POLL_MS / 1000}초마다 자동으로 확인하고 있어요.</p>}
      {state.auto === "paused" && <p className="supporting-copy" role="status">처리가 길어져 자동 확인을 멈췄어요. 지급 상태 새로고침으로 다시 확인해 주세요.</p>}
    </>}
  </section>;
}
