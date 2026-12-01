import { useCallback, useState } from "react";
import type { FormEvent } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getAdminCustomer, getAdminCustomerClaims, getAdminCustomerContracts, getAdminCustomers, validateCustomerFilters } from "../api/adminCustomerApi";
import type { CustomerFilters } from "../api/adminCustomerApi";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, DetailHeader, Empty, Facts, SectionHead } from "../components/ui";
import { claimStatus, claimTime } from "../lib/claimPresentation";

type Denied = (error: AdminApiError) => void;
const nationality = (value: string | null) => value === "DOMESTIC" ? "내국인" : value === "FOREIGN" ? "외국인" : "미확보";
const contractStatus = (value: string) => ({ ACTIVE: "보장 중", PENDING: "보장 시작 예정", EXPIRED: "만료", CANCELLED: "해지", WITHDRAWN: "철회" }[value] ?? value);
function QueryError({ error, retry }: { error: AdminApiError; retry: () => void }) {
  return <div className="admin-query-error" role="alert"><p>{error.message}</p><button className="secondary" onClick={retry}>다시 조회</button></div>;
}
function CustomerResults({ filters, onSelect, onDenied }: { filters: CustomerFilters; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminCustomers(filters, beforeId, signal), [filters]);
  const query = useAdminCursorQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">고객 목록을 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  return <section className="panel contract-sheet admin-customer-results" aria-label="고객 목록">
    <SectionHead title={`조회된 고객 ${query.data.items.length}명`} action={<button className="secondary small" onClick={query.refresh}>목록 새로고침</button>} />
    {!query.data.items.length ? <Empty title="조건에 맞는 고객이 없어요" /> : <div className="table-scroll"><table>
      <thead><tr><th scope="col">고객</th><th scope="col">회원 ID</th><th scope="col">내·외국인</th><th scope="col">연락처</th></tr></thead>
      <tbody>{query.data.items.map(customer => <tr key={customer.id}><td><button className="table-link customer-identity-link" onClick={() => onSelect(customer.id)}><span className="customer-initial">{customer.name[0]}</span><span><strong>{customer.name}</strong><small className="admin-cell-note">회원 #{customer.id}</small></span></button></td>
        <td>#{customer.id}</td><td>{nationality(customer.nationalityType)}</td><td>{customer.phoneMasked ?? "미등록"}</td></tr>)}</tbody>
    </table></div>}
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <div className="admin-query-actions"><button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>
      {query.loadingMore ? "불러오는 중…" : query.moreError ? "고객 다음 페이지 다시 조회" : "고객 더 불러오기"}
    </button></div>}
  </section>;
}
function CustomerContracts({ memberId, onSelect, onDenied }: { memberId: number; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminCustomerContracts(memberId, beforeId, signal), [memberId]);
  const query = useAdminCursorQuery(load, onDenied);
  return <section className="panel customer-detail-column admin-customer-contracts" aria-label="고객 가입 계약">
    <SectionHead title="가입 계약" description="현재 보장 상태와 과거 계약을 함께 확인합니다." action={<button className="secondary small" onClick={query.refresh}>계약 새로고침</button>} />
    {query.status === "loading" ? <p role="status">계약을 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <>
      {!query.data.items.length ? <Empty title="가입 계약이 없어요" /> : <div className="live-customer-records">{query.data.items.map(contract => <article className="customer-record" key={contract.id}>
        <div><strong>{contract.productName}</strong><Badge>{contractStatus(contract.status)}</Badge></div>
        <button className="table-link" onClick={() => onSelect(contract.id)}>계약 #{contract.id}</button><small>가입 상품 버전 {contract.productVersionNo}</small>
        <small>가입 {claimTime(contract.acceptedAt)}</small><small>보장 시작 {claimTime(contract.coverageFrom)}</small><small>보장 종료 {claimTime(contract.coverageTo)} 직전까지</small>
      </article>)}</div>}

      {query.moreError && <p role="alert">{query.moreError.message}</p>}
      {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "계약 다음 페이지 다시 조회" : "계약 더 불러오기"}</button>}
    </>}
  </section>;
}
function CustomerClaims({ memberId, onSelect, onDenied }: { memberId: number; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminCustomerClaims(memberId, beforeId, signal), [memberId]);
  const query = useAdminCursorQuery(load, onDenied);
  return <section className="panel customer-detail-column admin-customer-claims" aria-label="고객 보상 접수">
    <SectionHead title="보상 접수" description="접수 번호를 선택하면 실제 보상 상세로 이동합니다." action={<button className="secondary small" onClick={query.refresh}>접수 새로고침</button>} />
    {query.status === "loading" ? <p role="status">접수를 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <>
      {!query.data.items.length ? <Empty title="보상 접수가 없어요" /> : <div className="live-customer-records">{query.data.items.map(claim => <article className="customer-record" key={claim.id}>
        <div><button className="table-link" onClick={() => onSelect(claim.id)}>접수 #{claim.id}</button><Badge>{claimStatus(claim.status)}</Badge></div>
        <strong>{claim.productName}</strong><small>계약 #{claim.contractId}</small><small>{claimTime(claim.openedAt)}</small>
      </article>)}</div>}

      {query.moreError && <p role="alert">{query.moreError.message}</p>}
      {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "접수 다음 페이지 다시 조회" : "접수 더 불러오기"}</button>}
    </>}
  </section>;
}
function CustomerEvidence({ memberId, onContractSelect, onClaimSelect, onDenied }: { memberId: number; onContractSelect: (id: number) => void; onClaimSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getAdminCustomer(memberId, signal), [memberId]);
  const query = useAdminQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">고객 상세를 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  const { customer, platformLink: link } = query.data;
  return <div className="admin-customer-detail detail-content customer-detail-columns">
    <section className="panel customer-detail-column live-detail-overview"><SectionHead title={customer.name} action={<button className="secondary small" onClick={query.refresh}>상세 새로고침</button>} />
      <Facts items={[["회원 ID", `#${customer.id}`], ["내·외국인", nationality(customer.nationalityType)], ["연락처", customer.phoneMasked ?? "미등록"],
        ["농업 계정", link.linked ? "연결됨" : "미연결"], ["연동 동의", !link.linked ? "미등록" : link.consentRequired ? "최신 동의 확인 필요" : "현재 동의 유효"],
        ["동의 시각", claimTime(link.consentedAt)]]} />
    </section>
    <CustomerContracts memberId={memberId} onSelect={onContractSelect} onDenied={onDenied} />
    <CustomerClaims memberId={memberId} onSelect={onClaimSelect} onDenied={onDenied} />
  </div>;
}
function CustomerWorkspace({ selectedId, invalidId, onSelect, onBack, onContractSelect, onClaimSelect, onDenied }: Props & { onDenied: Denied }) {
  const [filters, setFilters] = useState<CustomerFilters>({ name: "", memberId: "", limit: 20 });
  const [revision, setRevision] = useState(0); const [formError, setFormError] = useState<string | null>(null);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const form = new FormData(event.currentTarget);
    const next = { name: String(form.get("name") ?? "").trim(), memberId: String(form.get("memberId") ?? "").trim(), limit: Number(form.get("limit")) };
    try { validateCustomerFilters(next); setFormError(null); setFilters(next); setRevision(value => value + 1); }
    catch { setFormError("이름·회원 ID·표시 개수를 확인해 주세요."); }
  }
  if (invalidId) return <section className="panel"><p role="alert">고객 번호를 확인해 주세요.</p><button className="secondary" onClick={onBack}>목록으로</button></section>;
  if (selectedId !== null) return <div className="admin-live-claims"><DetailHeader eyebrow="고객 상세" title={`회원 #${selectedId}`} onClose={onBack} />
    <CustomerEvidence key={selectedId} memberId={selectedId} onContractSelect={onContractSelect} onClaimSelect={onClaimSelect} onDenied={onDenied} />
  </div>;
  return <div className="admin-live-claims">
    <form className="panel admin-claim-filters" aria-label="고객 조회 조건" onSubmit={submit}>
      <label>이름<input name="name" maxLength={100} defaultValue={filters.name} placeholder="이름 일부" /></label>
      <label>보험 회원 ID<input name="memberId" inputMode="numeric" defaultValue={filters.memberId} placeholder="전체 회원" /></label>
      <label>표시 개수<select name="limit" defaultValue={filters.limit}><option value="20">20명</option><option value="50">50명</option><option value="100">100명</option></select></label>
      <button className="primary" type="submit">고객 조회</button>{formError && <p role="alert">{formError}</p>}
    </form>
    <p className="muted">보험 근로자 회원 · {filters.name || "전체 이름"} · {filters.memberId ? `회원 #${filters.memberId}` : "전체 회원"}</p>
    <CustomerResults key={revision} filters={filters} onSelect={onSelect} onDenied={onDenied} />
  </div>;
}
type Props = { selectedId: number | null; invalidId: boolean; onSelect: (id: number) => void; onBack: () => void; onContractSelect: (id: number) => void; onClaimSelect: (id: number) => void };
export default function AdminCustomers(props: Props) {
  const access = useAdminQuery(getAdminIdentity);
  const [accessError, setAccessError] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError) => setAccessError(error), []);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error"><p role="alert">{accessError?.message ?? access.error?.message}</p>
    <button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button></section>;
  return <CustomerWorkspace key={access.data.id} {...props} onDenied={onDenied} />;
}
