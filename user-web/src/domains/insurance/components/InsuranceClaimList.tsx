import { useState } from "react";
import type { InsuranceClaimsQuery } from "../hooks/useInsuranceClaims";
import { claimFilters, claimGroup, claimSource, claimStatus } from "../model/insuranceClaimPresentation";
import { contractTime } from "../model/insuranceContractPresentation";
import InsuranceClaimDetail from "./InsuranceClaimDetail";

export default function InsuranceClaimList({ query, filter, onFilter, onSessionCheck, initialSelectedId }: {
  query: InsuranceClaimsQuery; filter: string; onFilter: (filter: string) => void; onSessionCheck: () => void; initialSelectedId?: number;
}) {
  const [selectedId, setSelectedId] = useState<number | null>(initialSelectedId ?? null);
  if (query.status === "idle" || query.status === "loading") return <section className="insurance-claim-list"><p role="status">보상 목록을 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="insurance-claim-list">
    <p role="alert">{query.error.message}</p><button className="secondary" onClick={query.refresh}>보상 목록 다시 조회</button>
    <button className="text-button" onClick={onSessionCheck}>보험 로그인 다시 확인</button>
  </section>;
  const claims = filter === "전체" ? query.data : query.data.filter(claim => claimGroup(claim.status) === filter);
  return <section className="insurance-claim-list" aria-label="내 보상 내역">
    <section className="card claim-status-panel" aria-label="청구 현황">
    <h3>청구 현황</h3>
    <div className="chips claim-filters" aria-label="청구 상태 필터">
      {claimFilters.map(status => <button key={status} aria-pressed={filter === status} className={filter === status ? "active" : ""}
        onClick={() => { setSelectedId(null); onFilter(status); }}>{status}</button>)}
    </div>
    <button className="secondary" onClick={() => { setSelectedId(null); query.refresh(); }}>새로고침</button>
    <p className="fine">{query.data.length ? `접수된 보상 ${query.data.length}건` : "접수된 청구가 없어요."}</p>
    </section>
    {!query.data.length ? null :
      !claims.length ? <p role="status">이 상태의 보상 내역이 없어요.</p> : claims.map(claim => <article className="claim-record" key={claim.id}>
        <button className="claim-record-summary" aria-expanded={selectedId === claim.id} aria-controls={`claim-detail-${claim.id}`}
          onClick={() => setSelectedId(selectedId === claim.id ? null : claim.id)}>
          <span className="claim-record-copy"><span className="claim-record-status">{claimStatus(claim.status)}</span>
            <strong>{claim.productName}</strong><small>접수 {claim.id} · 근무 {claim.assignmentId} · {claimSource(claim.openedVia)}</small>
            <small>{contractTime(claim.openedAt)}</small></span><span aria-hidden="true">{selectedId === claim.id ? "⌃" : "⌄"}</span>
        </button>
        {selectedId === claim.id && <div id={`claim-detail-${claim.id}`}><InsuranceClaimDetail key={claim.id} claimId={claim.id}
          onSessionCheck={onSessionCheck} onRefreshList={query.refresh} /></div>}
      </article>)}
    <button className="text-button" onClick={() => { setSelectedId(null); query.refresh(); }}>보상 목록 다시 조회</button>
  </section>;
}
