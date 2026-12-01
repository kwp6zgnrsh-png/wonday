import { useCallback, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getAdminDashboard } from "../api/adminDashboardApi";
import type { DashboardCounts } from "../api/adminDashboardApi";
import { useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, Empty, SectionHead } from "../components/ui";
import { claimStatus, claimTime } from "../lib/claimPresentation";
import type { Page } from "../demo/types";

const contractStatus = (value: string) => ({ ACTIVE: "보장 중", PENDING: "보장 시작 예정", EXPIRED: "만료", CANCELLED: "해지", WITHDRAWN: "철회" }[value] ?? value);
type Props = { onNavigate: (page: Page, id?: number) => void };
type Denied = (error: AdminApiError) => void;
function StatusCounts({ data, label }: { data: DashboardCounts; label: (value: string) => string }) {
  return <dl className="live-status-counts">{data.byStatus.length ? data.byStatus.map(row => <div key={row.status}><dt>{label(row.status)}</dt><dd>{row.count.toLocaleString("ko-KR")}건</dd></div>) : <div><dt>등록된 자료</dt><dd>0건</dd></div>}</dl>;
}
function DashboardResults({ days, onDenied, onNavigate }: Props & { days: number; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getAdminDashboard(days, signal), [days]);
  const query = useAdminQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">대시보드 집계를 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel admin-query-error"><p role="alert">{query.error.message}</p><button className="secondary" onClick={query.refresh}>다시 조회</button></section>;
  const data = query.data, max = Math.max(1, ...data.dailyClaims.map(row => row.count));
  return <div className="overview admin-live-dashboard">
    <div className="live-dashboard-toolbar"><p>조회 시각: {claimTime(data.generatedAt)}</p><button className="secondary small" onClick={query.refresh}>대시보드 새로고침</button></div>
    <div className="overview-cards">
      <section className="overview-card"><div className="overview-card-heading"><h2>보험 고객</h2></div><div className="overview-number">{data.customerCount.toLocaleString("ko-KR")}<span>명</span></div>
        <p className="muted">내·외국인 근로자 회원 전체</p><button className="secondary" onClick={() => onNavigate("customers")}>고객 목록 보기</button></section>
      <section className="overview-card"><div className="overview-card-heading"><h2>가입 계약</h2></div><div className="overview-number">{data.contracts.total.toLocaleString("ko-KR")}<span>건</span></div>
        <StatusCounts data={data.contracts} label={contractStatus} /><button className="secondary" onClick={() => onNavigate("contracts")}>계약 목록 보기</button></section>
      <section className="overview-card"><div className="overview-card-heading"><h2>보상 접수</h2></div><div className="overview-number">{data.claims.total.toLocaleString("ko-KR")}<span>건</span></div>
        <StatusCounts data={data.claims} label={claimStatus} /><button className="secondary" onClick={() => onNavigate("claims")}>접수 목록 보기</button></section>
    </div>
    <section className="panel live-daily-claims"><SectionHead title="일자별 보상 접수" description={`${data.fromDate} ~ ${data.toDate} · GMT+9 접수일 기준`} />
      <p className="live-period-total">기간 내 접수 {data.dailyClaims.reduce((sum, row) => sum + row.count, 0).toLocaleString("ko-KR")}건</p>
      <div className="occurrence-chart" aria-label="일자별 보상 접수 건수">{data.dailyClaims.map(row => <div className="occurrence-column" key={row.date}>
        <div className="occurrence-track"><div className={`occurrence-bar ${row.count === max ? "peak" : ""}`} style={{ height: `${row.count / max * 100}%` }} title={`${row.date} · ${row.count}건`}>{row.count > 0 && <span>{row.count}</span>}</div></div><small>{row.date.slice(5).replace("-", ".")}</small>
      </div>)}</div>
      <details><summary>일자별 건수 표로 보기</summary><div className="table-scroll"><table><thead><tr><th scope="col">접수일 (GMT+9)</th><th scope="col">접수 건수</th></tr></thead>
        <tbody>{data.dailyClaims.map(row => <tr key={row.date}><td>{row.date}</td><td>{row.count}건</td></tr>)}</tbody></table></div></details>
    </section>
    <section className="panel live-recent-claims"><SectionHead title="최근 등록 접수" description="최근 등록 ID 순으로 최대 10건을 표시합니다. 전체 접수 수와 구분합니다." action={<button className="secondary small" onClick={() => onNavigate("claims")}>전체 접수 보기</button>} />
      {!data.recentClaims.length ? <Empty title="등록된 보상 접수가 없어요" /> : <div className="table-scroll"><table>
        <thead><tr><th scope="col">접수</th><th scope="col">고객</th><th scope="col">계약·상품</th><th scope="col">상태</th><th scope="col">접수 시각</th></tr></thead>
        <tbody>{data.recentClaims.map(claim => <tr key={claim.id}><td><button className="table-link" onClick={() => onNavigate("claims", claim.id)}>접수 #{claim.id}</button></td>
          <td><button className="table-link" onClick={() => onNavigate("customers", claim.memberId)}>{claim.memberName} · 회원 #{claim.memberId}</button></td>
          <td><button className="table-link" onClick={() => onNavigate("contracts", claim.contractId)}>계약 #{claim.contractId}</button><small className="admin-cell-note">{claim.productName} · 버전 {claim.productVersionNo}</small></td>
          <td><Badge>{claimStatus(claim.status)}</Badge></td><td>{claimTime(claim.openedAt)}</td></tr>)}</tbody>
      </table></div>}
    </section>
  </div>;
}
function DashboardWorkspace(props: Props & { onDenied: Denied }) {
  const [days, setDays] = useState(7);
  return <div className="admin-live-claims"><label className="live-dashboard-period">접수 추이 조회 기간<select aria-label="접수 추이 조회 기간" value={days} onChange={event => setDays(Number(event.target.value))}>
    <option value={7}>최근 7일</option><option value={14}>최근 14일</option></select></label><DashboardResults key={days} days={days} {...props} /></div>;
}
export default function AdminDashboard(props: Props) {
  const access = useAdminQuery(getAdminIdentity);
  const [accessError, setAccessError] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError) => setAccessError(error), []);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error"><p role="alert">{accessError?.message ?? access.error?.message}</p>
    <button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button></section>;
  return <DashboardWorkspace key={access.data.id} {...props} onDenied={onDenied} />;
}
