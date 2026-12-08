import { useState } from "react";
import type { InsuranceClaimsQuery } from "../hooks/useInsuranceClaims";
import { claimFilters, claimGroup, claimSource, claimStatus, claimTone } from "../model/insuranceClaimPresentation";
import { contractTime } from "../model/insuranceContractPresentation";
import InsuranceClaimDetail from "./InsuranceClaimDetail";
import "../styles/InsuranceClaims.css";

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
    <div className="claim-status-toolbar">
    <div className="chips claim-filters" aria-label="청구 상태 필터">
      {claimFilters.map(status => <button key={status} aria-pressed={filter === status} className={filter === status ? "active" : ""}
        onClick={() => { setSelectedId(null); onFilter(status); }}>{status}</button>)}
    </div>
    <button type="button" className="claim-refresh-button" aria-label="청구 목록 새로고침" title="새로고침" onClick={() => { setSelectedId(null); query.refresh(); }}>
      <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
        <path d="M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8S7.58 20 12 20c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z" />
      </svg>
    </button>
    </div>
    <p className={query.data.length ? "fine" : "insurance-notice claim-empty-message"}>{query.data.length ? `접수된 보상 ${query.data.length}건` : "접수된 청구가 없어요."}</p>
    </section>
    {!query.data.length ? null :
      !claims.length ? <p className="insurance-notice" role="status">이 상태의 보상 내역이 없어요.</p> : claims.map(claim => <article className={`claim-record tone-${claimTone(claim.status)}`} key={claim.id}>
        <button className="claim-record-summary" aria-expanded={selectedId === claim.id} aria-controls={`claim-detail-${claim.id}`}
          onClick={() => setSelectedId(selectedId === claim.id ? null : claim.id)}>
          <span className="claim-record-copy"><span className="claim-record-status">{claimStatus(claim.status)}</span>
            <strong>{claim.productName}</strong><small>접수 #{claim.id} · {claimSource(claim.openedVia)}</small>
            <small className="claim-record-time">{contractTime(claim.openedAt)}</small></span>
          <svg className="claim-record-chevron" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg>
        </button>
        {(selectedId === claim.id || filter === "미지급") && <div id={`claim-detail-${claim.id}`}><InsuranceClaimDetail key={claim.id} claimId={claim.id} reasonOnly={selectedId !== claim.id}
          onSessionCheck={onSessionCheck} onRefreshList={query.refresh} /></div>}
      </article>)}
  </section>;
}
