import { getInsuranceContracts } from "../api/insuranceContractApi";
import type { InsuranceContract } from "../api/insuranceContractApi";
import { useInsuranceContractQuery } from "../hooks/useInsuranceContractQuery";
import { contractTime } from "../model/insuranceContractPresentation";
import "../styles/InsuranceContractList.css";

const labels: Record<string, string> = { ACTIVE: "보장 중", PENDING: "보장 시작 예정", EXPIRED: "보장 종료", CANCELLED: "취소", TERMINATED: "해지" };
function InsuranceContractCard({ contract }: { contract: InsuranceContract }) {
  return <article className="card insurance-contract-card" aria-label={`계약 ${contract.id}`}>
    <span className="badge">{Object.hasOwn(labels, contract.status) ? labels[contract.status] : "상태 확인 필요"}</span>
    <h3>{contract.productName}</h3>
    <dl><dt>계약 번호</dt><dd>{contract.id}</dd><dt>보장 시작</dt><dd>{contractTime(contract.coverageFrom)}</dd>
      <dt>보장 종료</dt><dd>{contractTime(contract.coverageTo)} 직전까지</dd><dt>가입 시각</dt><dd>{contractTime(contract.acceptedAt)}</dd></dl>
    <details><summary>가입 당시 약관 · 버전 {contract.versionNo}</summary><p className="insurance-product-terms">{contract.termsText}</p></details>
  </article>;
}
export default function InsuranceContractList({ onSessionCheck, onSessionExpired }: { onSessionCheck: () => void; onSessionExpired?: () => void }) {
  const query = useInsuranceContractQuery(getInsuranceContracts, onSessionExpired);
  return <section className="insurance-contract-list card" aria-label="내 보험 계약">
    <header className="insurance-contract-heading">
      <h3>계약 현황</h3>
      <div className="insurance-contract-heading-actions">
        {query.status === "ready" && <span className="insurance-contract-count">계약 {query.data.length}건</span>}
        {query.status === "ready" && !query.data.length && <button type="button" className="insurance-contract-refresh" aria-label="내 계약 다시 조회" onClick={query.refresh}>↻</button>}
      </div>
    </header>
    {query.status === "loading" ? <p role="status">내 계약을 불러오는 중이에요.</p> : query.status === "error" ? <>
      <p role="alert" className="farm-auth-error">{query.error}</p>
      <button className="secondary" onClick={query.refresh}>내 계약 다시 조회</button>
      <button className="text-button" onClick={onSessionCheck}>보험 로그인 다시 확인</button>
    </> : <>
      {!query.data.length && <div className="insurance-contract-empty insurance-notice"><p role="status">서버에 등록된 보험 계약이 없어요.</p></div>}
      {query.data.map(contract => <InsuranceContractCard key={contract.id} contract={contract} />)}
      {query.data.length > 0 && <button className="text-button" onClick={query.refresh}>내 계약 다시 조회</button>}
    </>}
  </section>;
}
