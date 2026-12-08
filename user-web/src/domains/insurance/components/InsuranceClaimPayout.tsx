import { useEffect, useRef, useState } from "react";
import { getInsuranceClaimPayout, InsuranceClaimError } from "../api/insuranceClaimApi";
import type { InsuranceClaimPayout as Payout } from "../api/insuranceClaimApi";
import { contractTime } from "../model/insuranceContractPresentation";

type State = { kind: "loading" } | { kind: "missing" } | { kind: "error"; message: string } |
  { kind: "ready"; payout: Payout; paused: boolean };
const labels = { READY: "지급 준비 중", CONFIRMING: "지급 결과 확인 중", PAID: "지급 완료" };

export default function InsuranceClaimPayout({ claimId, onSessionCheck }: {
  claimId: number; onSessionCheck: () => void;
}) {
  const [state, setState] = useState<{ claimId: number; value: State } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const callbacks = useRef({ onSessionCheck });
  useEffect(() => { callbacks.current = { onSessionCheck }; }, [onSessionCheck]);
  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let polls = 0;
    async function load() {
      try {
        const payout = await getInsuranceClaimPayout(claimId, controller.signal);
        if (controller.signal.aborted) return;
        if (payout === null) { setState({ claimId, value: { kind: "missing" } }); return; }
        const pending = payout.status !== "PAID";
        const paused = pending && polls >= 12;
        setState({ claimId, value: { kind: "ready", payout, paused } });
        if (pending && !paused) { polls++; timer = globalThis.setTimeout(() => { void load(); }, 10_000); }
      } catch (error) {
        if (controller.signal.aborted) return;
        setState({ claimId, value: { kind: "error", message: "보험금 지급 정보를 불러오지 못했어요. 다시 조회해 주세요." } });
        if (error instanceof InsuranceClaimError && (error.status === 401 || error.status === 403)) callbacks.current.onSessionCheck();
      }
    }
    void load();
    return () => { controller.abort(); globalThis.clearTimeout(timer); };
  }, [claimId, attempt]);
  const current: State = state?.claimId === claimId ? state.value : { kind: "loading" };
  function refresh() { setState(null); setAttempt(value => value + 1); }
  return <section className="claim-decision" aria-label="보험금 지급 내역">
    <h4>보험금 지급 내역</h4>
    {current.kind === "loading" ? <p role="status">보험금 지급 정보를 불러오는 중이에요.</p> :
      current.kind === "missing" ? <p role="status">등록된 지급 정보를 찾지 못했어요. 잠시 후 다시 조회해 주세요.</p> :
      current.kind === "error" ? <p role="alert">{current.message}</p> : <>
        <strong role="status">{labels[current.payout.status]}</strong>
        <dl><dt>지급 금액</dt><dd>{current.payout.amount.toLocaleString("ko-KR")}원</dd>
          {current.payout.requestedAt && <><dt>지급 요청 시각</dt><dd>{contractTime(current.payout.requestedAt)}</dd></>}
          {current.payout.paidAt && <><dt>지급 완료 시각</dt><dd>{contractTime(current.payout.paidAt)}</dd></>}
        </dl>
        {current.payout.status !== "PAID" && <p className="fine">{current.paused ? "자동 확인을 잠시 멈췄어요. 다시 조회해 최신 지급 상태를 확인해 주세요." : "아직 지급이 완료되지 않았어요. 지급 상태를 자동으로 확인하고 있어요."}</p>}
      </>}
    <button type="button" className="text-button" disabled={current.kind === "loading"} onClick={refresh}>지급 내역 다시 조회</button>
  </section>;
}
