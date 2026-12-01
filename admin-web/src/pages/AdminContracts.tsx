import { useCallback, useState } from "react";
import type { FormEvent } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getAdminContract, getAdminContractClaims, getAdminContracts, validateContractFilters } from "../api/adminContractApi";
import type { ContractFilters } from "../api/adminContractApi";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, DetailHeader, Empty, Facts, SectionHead } from "../components/ui";
import { claimStatus, claimTime } from "../lib/claimPresentation";

type Denied = (error: AdminApiError) => void;
const statusLabel = (value: string) => ({ ACTIVE: "보장 중", PENDING: "보장 시작 예정", EXPIRED: "만료", CANCELLED: "해지", WITHDRAWN: "철회" }[value] ?? value);
function QueryError({ error, retry }: { error: AdminApiError; retry: () => void }) {
  return <div className="admin-query-error" role="alert"><p>{error.message}</p><button className="secondary" onClick={retry}>다시 조회</button></div>;
}
function ContractResults({ filters, onSelect, onDenied }: { filters: ContractFilters; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminContracts(filters, beforeId, signal), [filters]);
  const query = useAdminCursorQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">계약 목록을 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  return <section className="panel contract-sheet contract-claims-sheet admin-contract-results" aria-label="계약 목록">
    <SectionHead title={`조회된 계약 ${query.data.items.length}건`} action={<button className="secondary small" onClick={query.refresh}>목록 새로고침</button>} />
    {!query.data.items.length ? <Empty title="조건에 맞는 계약이 없어요" /> : <div className="table-scroll contract-sheet-scroll"><table>
      <thead><tr><th scope="col">고객</th><th scope="col">계약·상품</th><th scope="col">상태</th><th scope="col">가입 시각</th><th scope="col">보장 기간</th></tr></thead>
      <tbody>{query.data.items.map(contract => <tr key={contract.id}><td><span className="customer-identity-link"><span className="customer-initial">{contract.memberName[0]}</span><span><strong>{contract.memberName}</strong><small className="admin-cell-note">회원 #{contract.memberId}</small></span></span></td><td><button className="table-link" onClick={() => onSelect(contract.id)}>계약 #{contract.id}</button>
        <small className="admin-cell-note">{contract.productName} · 버전 {contract.productVersionNo}</small></td>
        <td><Badge>{statusLabel(contract.status)}</Badge></td><td>{claimTime(contract.acceptedAt)}</td>
        <td>{claimTime(contract.coverageFrom)}<small className="admin-cell-note">~ {claimTime(contract.coverageTo)} 직전까지</small></td></tr>)}</tbody>
    </table></div>}
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <div className="admin-query-actions"><button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>
      {query.loadingMore ? "불러오는 중…" : query.moreError ? "계약 다음 페이지 다시 조회" : "계약 더 불러오기"}</button></div>}
  </section>;
}
function ContractClaims({ contractId, memberId, onSelect, onDenied }: { contractId: number; memberId: number; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminContractClaims(contractId, memberId, beforeId, signal), [contractId, memberId]);
  const query = useAdminCursorQuery(load, onDenied);
  return <section className="panel admin-contract-claims" aria-label="계약 보상 접수">
    <SectionHead title="이 계약의 보상 접수" action={<button className="secondary small" onClick={query.refresh}>접수 새로고침</button>} />
    {query.status === "loading" ? <p role="status">접수를 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <>
      {!query.data.items.length ? <Empty title="이 계약의 보상 접수가 없어요" /> : <div className="table-scroll"><table>
        <thead><tr><th scope="col">접수</th><th scope="col">근무</th><th scope="col">상태</th><th scope="col">접수 시각</th></tr></thead>
        <tbody>{query.data.items.map(claim => <tr key={claim.id}><td><button className="table-link" onClick={() => onSelect(claim.id)}>접수 #{claim.id}</button></td>
          <td>#{claim.assignmentId}</td><td><Badge>{claimStatus(claim.status)}</Badge></td><td>{claimTime(claim.openedAt)}</td></tr>)}</tbody>
      </table></div>}
      {query.moreError && <p role="alert">{query.moreError.message}</p>}
      {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "접수 다음 페이지 다시 조회" : "접수 더 불러오기"}</button>}
    </>}
  </section>;
}
function ContractEvidence({ contractId, onCustomerSelect, onClaimSelect, onDenied }: { contractId: number; onCustomerSelect: (id: number) => void; onClaimSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getAdminContract(contractId, signal), [contractId]);
  const query = useAdminQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">계약 상세를 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  const { contract, termsText } = query.data;
  return <div className="admin-contract-detail live-contract-detail">
    <section className="panel live-detail-overview"><SectionHead title={contract.productName} action={<button className="secondary small" onClick={query.refresh}>상세 새로고침</button>} />
      <Facts items={[["계약 ID", `#${contract.id}`], ["고객", <button className="table-link" onClick={() => onCustomerSelect(contract.memberId)}>{contract.memberName} · 회원 #{contract.memberId}</button>],
        ["상태", statusLabel(contract.status)], ["가입 시각", claimTime(contract.acceptedAt)], ["보장 시작", claimTime(contract.coverageFrom)],
        ["보장 종료", `${claimTime(contract.coverageTo)} 직전까지`], ["상품 코드", contract.productCode], ["가입 상품 버전", `${contract.productVersionNo} · 버전 ID #${contract.productVersionId}`]]} />
    </section>
    <section className="panel"><SectionHead title="가입 당시 약관" /><p className="admin-prewrap">{termsText || "등록된 약관 없음"}</p></section>
    <ContractClaims contractId={contract.id} memberId={contract.memberId} onSelect={onClaimSelect} onDenied={onDenied} />
  </div>;
}
type Props = { selectedId: number | null; invalidId: boolean; onSelect: (id: number) => void; onBack: () => void; onCustomerSelect: (id: number) => void; onClaimSelect: (id: number) => void };
function ContractWorkspace({ selectedId, invalidId, onSelect, onBack, onCustomerSelect, onClaimSelect, onDenied }: Props & { onDenied: Denied }) {
  const [filters, setFilters] = useState<ContractFilters>({ name: "", memberId: "", contractId: "", status: "", limit: 20 });
  const [revision, setRevision] = useState(0); const [formError, setFormError] = useState<string | null>(null);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const form = new FormData(event.currentTarget);
    const next = { name: String(form.get("name") ?? "").trim(), memberId: String(form.get("memberId") ?? "").trim(), contractId: String(form.get("contractId") ?? "").trim(), status: String(form.get("status") ?? "").trim(), limit: Number(form.get("limit")) };
    try { validateContractFilters(next); setFormError(null); setFilters(next); setRevision(value => value + 1); }
    catch { setFormError("이름·회원 ID·계약 ID·상태·표시 개수를 확인해 주세요."); }
  }
  if (invalidId) return <section className="panel"><p role="alert">계약 번호를 확인해 주세요.</p><button className="secondary" onClick={onBack}>목록으로</button></section>;
  if (selectedId !== null) return <div className="admin-live-claims"><DetailHeader eyebrow="계약 상세" title={`계약 #${selectedId}`} onClose={onBack} />
    <ContractEvidence key={selectedId} contractId={selectedId} onCustomerSelect={onCustomerSelect} onClaimSelect={onClaimSelect} onDenied={onDenied} />
  </div>;
  return <div className="admin-live-claims">
    <form className="panel admin-claim-filters" aria-label="계약 조회 조건" onSubmit={submit}>
      <label>고객 이름<input name="name" maxLength={100} defaultValue={filters.name} placeholder="이름 일부" /></label>
      <label>회원 ID<input name="memberId" inputMode="numeric" defaultValue={filters.memberId} placeholder="전체 회원" /></label>
      <label>계약 ID<input name="contractId" inputMode="numeric" defaultValue={filters.contractId} placeholder="전체 계약" /></label>
      <label>상태 코드<input name="status" maxLength={32} defaultValue={filters.status} placeholder="전체 또는 ACTIVE" /></label>
      <label>표시 개수<select name="limit" defaultValue={filters.limit}><option value="20">20건</option><option value="50">50건</option><option value="100">100건</option></select></label>
      <button className="primary" type="submit">계약 조회</button>{formError && <p role="alert">{formError}</p>}
    </form>
    <p className="muted">{filters.name || "전체 이름"} · {filters.memberId ? `회원 #${filters.memberId}` : "전체 회원"} · {filters.contractId ? `계약 #${filters.contractId}` : "전체 계약"} · {filters.status || "전체 상태"}</p>
    <ContractResults key={revision} filters={filters} onSelect={onSelect} onDenied={onDenied} />
  </div>;
}
export default function AdminContracts(props: Props) {
  const access = useAdminQuery(getAdminIdentity);
  const [accessError, setAccessError] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError) => setAccessError(error), []);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error"><p role="alert">{accessError?.message ?? access.error?.message}</p>
    <button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button></section>;
  return <ContractWorkspace key={access.data.id} {...props} onDenied={onDenied} />;
}
