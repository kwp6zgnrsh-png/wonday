import {useDayCollection,useDayAccessFailure} from "../hooks/dayCollectionContext";
import {loadClaimIds} from "../api/adminWorkspaceApi";
import { useCallback, useEffect, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminClaim, getAdminIdentity } from "../api/adminClaimApi";
import type { ClaimSummary } from "../api/adminClaimApi";
import { getAdminDashboard } from "../api/adminDashboardApi";
import type { Dashboard, DashboardCounts } from "../api/adminDashboardApi";
import { useAdminQuery } from "../hooks/useAdminQuery";
import DashboardLayout, { DashboardSelectionEmpty } from "../components/DashboardLayout";
import PeriodSelect from "../components/PeriodSelect";
import Icon from "../components/Icon";
import DashboardWeatherCard from "../components/DashboardWeatherCard";
import { claimStatus, claimTime, reasonLabel, groupLabel } from "../lib/claimPresentation";
import type { Page } from "../demo/types";

const statusCount = (data: DashboardCounts, status: string) => data.byStatus.find(row => row.status === status)?.count ?? 0;
type Props = { onNavigate: (page: Page, id?: number) => void };
type Denied = (error: AdminApiError) => void;
function StatusCounts({ data, label }: { data: DashboardCounts; label: (value: string) => string }) {
  return <dl className="live-status-counts">{data.byStatus.length ? data.byStatus.map(row => <div key={row.status}><dt>{label(row.status)}</dt><dd>{row.count.toLocaleString("ko-KR")}건</dd></div>) : <div><dt>등록된 자료</dt><dd>0건</dd></div>}</dl>;
}
function SelectedClaim({ claim, onDenied, onNavigate }: Props & { claim: ClaimSummary; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getAdminClaim(claim.id, signal), [claim.id]);
  const query = useAdminQuery(load, onDenied);
  return <article className="dashboard-detail" aria-label={`${claim.memberName} 고객 상세`}>
    <aside className="customer-profile-summary" aria-label="고객 상세 정보">
      <span className="customer-profile-label">고객 상세 정보</span>
      <div className="customer-profile-identity"><div><h3>{claim.memberName}</h3><span className="customer-profile-id">회원 #{claim.memberId}</span></div></div>
      <dl><div><dt>선택한 접수</dt><dd>#{claim.id}</dd></div><div><dt>가입 계약</dt><dd>#{claim.contractId}</dd></div><div><dt>접수 상태</dt><dd>{claimStatus(claim.status)}</dd></div></dl>
      <button onClick={() => onNavigate("customers", claim.memberId)}>회원 #{claim.memberId} 상세 <Icon name="arrow" size={16} /></button>
    </aside>
    <div className="customer-case-summary">
      <div className="detail-topline"><span>CUSTOMER OVERVIEW</span></div>
      <div className="dashboard-detail-heading"><div><span className="detail-caption">보상 접수</span><h3>#{claim.id}<span className="detail-stage" data-stage={claim.status}>{claimStatus(claim.status)}</span></h3></div>
        <div className="detail-history-preview"><span className="history-indicator" /><p><strong>최근 변경</strong><span>{claimTime(claim.updatedAt)}</span></p></div></div>
      <div className="detail-facts-grid">
        <button onClick={() => onNavigate("contracts", claim.contractId)}><Icon name="file" /><small>가입 계약</small><strong>{claim.productName}</strong><span>계약 #{claim.contractId} · 버전 {claim.productVersionNo} <Icon name="arrow" size={15} /></span></button>
        <button onClick={() => onNavigate("claims", claim.id)}><Icon name="pin" /><small>근무 정보</small><strong>{query.status === "ready" ? groupLabel(query.data.work.agreedWorkGroupId) : `근무 #${claim.assignmentId}`}</strong><span>{query.status === "ready" ? query.data.work.agreedWorkLocation : "접수 상세에서 근무 약정을 확인하세요."}</span></button>
        <button onClick={() => onNavigate("weather")}><Icon name="cloud" /><small>선정 관측소</small><strong>{query.status === "ready" ? query.data.weatherStation?.name ?? "선정된 관측소 없음" : query.status === "error" ? "관측소 조회 실패" : "관측소 확인 중"}</strong><span>기상자료 관리 <Icon name="arrow" size={15} /></span></button>
      </div>
      {query.status === "loading" ? <p className="live-detail-note" role="status">접수 상세를 불러오는 중이에요.</p> : query.status === "error" ? <div className="live-detail-note" role="alert"><p>{query.error.message}</p><button className="text-button" onClick={query.refresh}>상세 다시 조회</button></div> :
        <p className="live-detail-note">{query.data.work.agreedWorkDate} · {reasonLabel(query.data.intakeSource.reasonCode)} · {query.data.intakeSource.reasonDetail || "등록된 상세 사유 없음"}</p>}
      <div className="detail-payment"><div><small>접수 시각</small><strong className="live-intake-time">{claimTime(claim.openedAt)}</strong></div><button className="payment-action-button" onClick={() => onNavigate("claims", claim.id)}>접수 #{claim.id} 상세 <Icon name="arrow" size={16} /></button></div>
    </div>
  </article>;
}
function DashboardReady({ data, days, onDays, refresh, onDenied, onNavigate, adminId, refreshing, refreshError }: Props & {
  data: Dashboard; days: number; onDays: (days: number) => void; refresh: () => void; onDenied: Denied; adminId: number; refreshing: boolean; refreshError: AdminApiError | null;
}) {
  const day=useDayCollection()?.value;
  const freshKey=day?.showNew&&day.intake.result?day.intake.result.newClaimIds.join(","):null;
  const loadFresh=useCallback(async(signal:AbortSignal)=>freshKey===null?[]:(await loadClaimIds(freshKey?freshKey.split(",").map(Number):[],undefined,signal)).items.flatMap(row=>row.item?.source?[row.item.source.claim]:[]),[freshKey]);
  const fresh=useAdminQuery(loadFresh,onDenied);
  const recent=freshKey===null?data.recentClaims:fresh.status==="ready"?fresh.data:[];
  const newIds=day?.intake.result?.newClaimIds??[];
  const [filter, setFilter] = useState("all");
  const [search, setSearch] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const reviewing = statusCount(data.claims, "REVIEWING"), approved = statusCount(data.claims, "APPROVED"), paid = statusCount(data.claims, "PAID"), rejected = statusCount(data.claims, "REJECTED");
  const processed = approved + paid + rejected;
  const progress = data.claims.total ? Math.round(processed / data.claims.total * 100) : 0;
  const shown = recent.filter(claim => (filter === "all" || claim.status === filter) && `${claim.memberName} ${claim.id}`.includes(search.trim()));
  const selected = shown.find(claim => claim.id === selectedId);
  const max = Math.max(1, ...data.dailyClaims.map(row => row.count));
  function changeFilter(value: string) { setFilter(value); setSelectedId(null); }
  const cards = <>
    <section className="overview-card review-summary">
      <div className="overview-card-heading"><h2>보상 심사 현황</h2><button className="workspace-link" onClick={() => onNavigate("claims")}>전체 {data.claims.total.toLocaleString("ko-KR")}건 <Icon name="arrow" size={16} /></button></div>
      <div className="overview-number">{progress}<span>%</span><small>심사 처리율</small></div>
      <div className="review-progress" role="img" aria-label={`심사 처리율 ${progress}%`}>{[reviewing, approved, paid, rejected, data.claims.total - reviewing - approved - paid - rejected].map((count, i) => <span key={i} style={{ flex: count }} />)}</div>
      <div className="summary-actions">{([
        ["REVIEWING", "심사 중", reviewing, "clock", "violet"], ["APPROVED", "지급 대기", approved, "file", "orange"], ["PAID", "지급 완료", paid, "check", "mint"],
      ] as const).map(([status, label, count, icon, tone]) => <button key={status} onClick={() => { changeFilter(status); setSearch(""); }}><span className={`summary-icon ${tone}`}><Icon name={icon} /></span><strong>{count.toLocaleString("ko-KR")}</strong><small>{label}</small></button>)}</div>
      <details className="live-status-details"><summary>전체 접수 상태별 건수</summary><StatusCounts data={data.claims} label={claimStatus} /></details>
    </section>
    <section className="overview-card occurrence-card live-daily-claims">
      <div className="overview-card-heading"><h2>보험금 발생</h2><PeriodSelect value={days} onChange={onDays} options={[7, 14]} label="접수 추이 조회 기간" /></div>
      <div className="overview-number">{data.dailyClaims.reduce((sum, row) => sum + row.count, 0).toLocaleString("ko-KR")}<span>건</span><small>보상 접수</small></div>
      <div className="occurrence-chart" aria-label="일자별 보상 접수 건수">{data.dailyClaims.map(row => <div className="occurrence-column" key={row.date}>
        <div className="occurrence-track"><div className={`occurrence-bar ${row.count > 0 && row.count === max ? "peak" : ""}`} style={{ height: `${row.count / max * 100}%` }} title={`${row.date} · ${row.count}건`}>{row.count > 0 && <span>{row.count}</span>}</div></div><small>{row.date.slice(5).replace("-", ".")}</small>
      </div>)}</div>
      <details className="live-period-table"><summary>일자별 건수 표로 보기</summary><p>{data.fromDate} ~ {data.toDate} · GMT+9 접수일 기준</p><div className="table-scroll"><table><thead><tr><th scope="col">접수일 (GMT+9)</th><th scope="col">접수 건수</th></tr></thead><tbody>{data.dailyClaims.map(row => <tr key={row.date}><td>{row.date}</td><td>{row.count}건</td></tr>)}</tbody></table></div></details>
    </section>
    <DashboardWeatherCard adminId={adminId} onDenied={onDenied} onOpenJobs={() => onNavigate("weather")}/>
  </>;
  return <DashboardLayout className="admin-live-dashboard" cards={cards}
    toolbar={<div className="live-dashboard-toolbar"><div><p>조회 시각: {claimTime(data.generatedAt)}{refreshing && <span role="status"> · 집계 갱신 중 · 기존 {data.days}일 자료 표시</span>}</p>{refreshError && <p role="alert">최근 {days}일 집계를 갱신하지 못했어요. 표시된 자료는 마지막 확인 결과입니다. {refreshError.message}</p>}</div><button className="secondary small dashboard-heading-refresh" disabled={refreshing} onClick={refresh}><Icon name="refresh" size={15}/> 대시보드 새로고침</button></div>}

    heading={<div className="customer-list-heading"><div className="customer-list-title"><h2>{freshKey!==null?"이번 수집 보상 접수":"최근 보상 접수"}</h2><span>{shown.length}건</span></div><button className="workspace-link" onClick={()=>freshKey!==null?day?.showAll():onNavigate("claims")}>전체 접수 보기 <Icon name="arrow" size={16} /></button></div>}
    filters={<div className="customer-filters" aria-label="최근 접수 상태 필터">{[["all", "전체 접수"], ["REVIEWING", "심사 중"], ["ON_HOLD", "심사 보류"], ["APPROVED", "지급 대기"], ["PAID", "지급 완료"], ["REJECTED", "미지급"]].map(([status, label]) => <button key={status} className={filter === status ? "active" : ""} aria-pressed={filter === status} onClick={() => changeFilter(status)}>{label}<span>{recent.filter(claim => status === "all" || claim.status === status).length}</span></button>)}</div>}
    list={<div className="dashboard-customers live-recent-claims">{day&&(day.intake.phase!=="idle")&&<div className="combined-intake-result" role={day.intake.error?"alert":"status"}>{day.intake.error??(day.intake.phase==="running"?"도농의 취소 기록을 확인하고 있어요.":newIds.length?`새 보상 접수 ${newIds.length}건이 들어왔어요.`:"새로 생성된 보상 접수가 없어요.")}</div>}{freshKey!==null&&fresh.status!=="ready"&&<p role={fresh.status==="error"?"alert":"status"}>{fresh.status==="error"?<>{fresh.error.message}<button className="text-button" onClick={fresh.refresh}>새 접수 다시 조회</button></>:"새 접수를 불러오는 중이에요."}</p>}<label className="dashboard-search"><Icon name="search" size={18} /><input aria-label="고객 또는 접수번호 검색" placeholder="고객 이름, 접수번호 검색" value={search} onChange={event => { setSearch(event.target.value); setSelectedId(null); }} /></label>
      <div className="dashboard-customer-list" role="region" aria-label="고객 접수 목록" tabIndex={0}>{shown.map(claim => <button key={claim.id} className={`dashboard-customer ${selectedId === claim.id ? "selected" : ""}`} aria-pressed={selectedId === claim.id} onClick={() => setSelectedId(claim.id)}><span className="customer-row-name"><strong>{claim.memberName}{newIds.includes(claim.id)&&<em className="new-claim-badge">NEW</em>}<small>접수 #{claim.id}</small></strong><small>{claimTime(claim.openedAt)}</small></span><span className="customer-row-status" data-stage={claim.status}>{claimStatus(claim.status)}</span><Icon name="chevron" size={15} /></button>)}
        {!shown.length && <p className="dashboard-empty">{freshKey!==null ? "표시할 새 접수가 없어요." : data.recentClaims.length ? "검색 조건에 맞는 고객이 없습니다." : "등록된 보상 접수가 없어요"}</p>}</div>
      <p className="customer-list-footer">{freshKey!==null?`이번 실행 신규 ${newIds.length}건 · 최대 20건 표시`:"최근 등록 ID 순 최대 10건 · 목록 내 검색·필터"}</p></div>}
    detail={selected ? <SelectedClaim key={selected.id} claim={selected} onNavigate={onNavigate} onDenied={onDenied} /> : <DashboardSelectionEmpty hasItems={shown.length > 0} />} />;
}
function DashboardResults({ days, onDays, onDenied, onNavigate, adminId }: Props & { days: number; onDays: (days: number) => void; onDenied: Denied; adminId: number }) {
  const load = useCallback((signal: AbortSignal) => getAdminDashboard(days, signal), [days]);
  const query = useAdminQuery(load, onDenied);
  const day=useDayCollection()?.value;
  const received=day?.intake.result;
  const refreshed=useRef(received);
  useEffect(()=>{if(received&&received!==refreshed.current){refreshed.current=received;query.refresh();}},[received,query]);
  const [previous, setPrevious] = useState<Dashboard | null>(null);
  if (query.status === "ready" && previous !== query.data) setPrevious(query.data);
  // 집계 갱신으로 카드를 재생성하면 진행 중인 접수 POST가 끊긴다. 권한 상실만 기존 자료를 제거한다.
  if (query.status === "error" && (query.error.status === 401 || query.error.status === 403)) return <section className="panel admin-query-error"><p role="alert">{query.error.message}</p></section>;
  const data = query.status === "ready" ? query.data : previous;
  if (!data) {
    if (query.status === "error") return <section className="panel admin-query-error"><p role="alert">{query.error.message}</p><button className="secondary" onClick={query.refresh}>다시 조회</button></section>;
    return <section className="panel"><p role="status">대시보드 집계를 불러오는 중이에요.</p><PeriodSelect value={days} onChange={onDays} options={[7, 14]} label="접수 추이 조회 기간" /></section>;
  }
  return <DashboardReady key={day?.runId??0} data={data} days={days} onDays={onDays} refresh={query.refresh} onDenied={onDenied} onNavigate={onNavigate} adminId={adminId} refreshing={query.status === "loading"} refreshError={query.status === "error" ? query.error : null} />;
}
function DashboardWorkspace(props: Props & { onDenied: Denied; adminId: number }) {
  const [days, setDays] = useState(7);
  return <DashboardResults days={days} onDays={setDays} {...props} />;
}
export default function AdminDashboard(props: Props) {
  const access = useAdminQuery(getAdminIdentity);
  const [accessError, setAccessError] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError) => setAccessError(error), []);
  useDayAccessFailure(accessError??access.error);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error"><p role="alert">{accessError?.message ?? access.error?.message}</p>
    <button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button></section>;
  return <DashboardWorkspace key={access.data.id} {...props} onDenied={onDenied} adminId={access.data.id} />;
}
