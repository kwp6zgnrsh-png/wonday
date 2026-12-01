import PeriodSelect from "../components/PeriodSelect";
import { useState } from "react";
import Icon from "../components/Icon";
import StationSelect from "../components/StationSelect";
import { canApprove, stageLabels } from "../demo/workflow";
import type { CaseAction, ReviewCase } from "../demo/workflow";
import type { CollectionJob, Page } from "../demo/types";
import { preparationLabels, reasonLabels } from "../demo/fixtures";
import { dateTime, money, stationName } from "../lib/presentation";
import { collectionHours, collectionTrend } from "../demo/collectionTrend";

type Filter = "all" | "review" | "pending" | "payment";

export default function OperationsDashboard({ cases, jobs, navigate, act }: {
  cases: ReviewCase[];
  jobs: CollectionJob[];
  navigate: (page: Page, id?: number) => void;
  act: (item: ReviewCase, action: CaseAction) => void;
}) {
  const [filter, setFilter] = useState<Filter>("all");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [query, setQuery] = useState("");
  const [days, setDays] = useState(7);
  const [station, setStation] = useState("all");
  const ready = cases.filter(canApprove);
  const reviewing = cases.filter((item) => item.stage === "REVIEWING");
  const waiting = cases.filter((item) => item.stage === "APPROVED");
  const pending = cases.filter((item) => item.stage === "REVIEWING" && !canApprove(item));
  const completed = cases.filter((item) => ["APPROVED", "PAID", "REJECTED"].includes(item.stage));
  const progress = cases.length ? Math.round(completed.length / cases.length * 100) : 0;
  const successful = jobs.filter((job) => job.state === "SUCCEEDED").length;
  const collectionRate = jobs.length ? Math.round(successful / jobs.length * 100) : 0;
  const stationCodes = Array.from(new Set(jobs.map((job) => job.stationCode)));
  const trendCodes = station === "all" ? stationCodes : stationCodes.filter((code) => code === station);
  const hourlyRates = collectionHours.map((_, index) => {
    const values = trendCodes.flatMap((code) => collectionTrend[code] ? [collectionTrend[code][index]] : []);
    return values.length ? Math.round(values.reduce((sum, value) => sum + value, 0) / values.length) : null;
  });
  const trendPoints = hourlyRates.flatMap((rate, index) => rate === null ? [] : [{ x: 38 + index * 65.2, y: 106 - rate * .75, rate, hour: collectionHours[index] }]);
  const trendPath = trendPoints.map((point, index) => `${index === 0 ? "M" : "L"}${point.x},${point.y}`).join(" ");
  const shown = cases.filter((item) =>
    (filter === "all" || (filter === "review" && item.stage === "REVIEWING") || (filter === "pending" && pending.includes(item)) || (filter === "payment" && item.stage === "APPROVED")) &&
    `${item.claim.memberName} ${item.claim.id}`.includes(query.trim()),
  );
  const selected = shown.find((item) => item.claim.id === selectedId);
  const counts = Array.from({ length: days }, (_, index) => {
    const date = new Date(Date.UTC(2026, 10, 29 - days + 1 + index)).toISOString().slice(0, 10);
    return { date, count: cases.filter((item) => item.claim.openedAt.slice(0, 10) === date).length };
  });
  const maxCount = Math.max(1, ...counts.map((item) => item.count));
  return (
    <div className="overview">
      <div className="overview-cards">
        <section className="overview-card review-summary overview-navigation-card" role="link" tabIndex={0} aria-label="보상 심사로 이동" onClick={() => navigate("claims")} onKeyDown={(event) => { if (event.target === event.currentTarget && (event.key === "Enter" || event.key === " ")) { event.preventDefault(); navigate("claims"); } }}>
          <div className="overview-card-heading"><h2>보상 심사 현황</h2><span>전체 {cases.length}건</span></div>
          <div className="overview-number">{progress}<span>%</span><small>심사 처리율</small></div>
          <div className="review-progress" role="img" aria-label={`심사 처리율 ${progress}%`}>
            {[ready.length, pending.length, waiting.length, completed.length - waiting.length].map((count, index) => <span key={index} style={{ flex: count }} />)}
          </div>
          <div className="summary-actions">
            <button onClick={(event) => { event.stopPropagation(); setFilter("review"); setQuery(""); setSelectedId(null); }}><span className="summary-icon violet"><Icon name="clock" /></span><strong>{reviewing.length}</strong><small>심사 대기</small></button>
            <button onClick={(event) => { event.stopPropagation(); setFilter("pending"); setQuery(""); setSelectedId(null); }}><span className="summary-icon orange"><Icon name="file" /></span><strong>{pending.length}</strong><small>자료 확인 필요</small></button>
            <button onClick={(event) => { event.stopPropagation(); setFilter("payment"); setQuery(""); setSelectedId(null); }}><span className="summary-icon mint"><Icon name="check" /></span><strong>{waiting.length}</strong><small>지급 대기</small></button>
          </div>
        </section>
        <section className="overview-card occurrence-card overview-navigation-card" role="link" tabIndex={0} aria-label="지급 관리로 이동" onClick={(event) => { if (!(event.target as Element).closest(".station-picker")) navigate("payments"); }} onKeyDown={(event) => { if (event.target === event.currentTarget && (event.key === "Enter" || event.key === " ")) { event.preventDefault(); navigate("payments"); } }}>
          <div className="overview-card-heading"><h2>보험금 발생</h2><PeriodSelect value={days} onChange={setDays} /></div>
          <div className="collection-metric-row"><div className="overview-number">{counts.reduce((sum, item) => sum + item.count, 0)}<span>건</span><small>보상 접수</small></div><button className="icon-button" aria-label="지급 관리로 이동" onClick={() => navigate("payments")}><Icon name="arrow" size={18} /></button></div>
          <div className="occurrence-chart" aria-label="일자별 보상 접수 건수">
            {counts.map((item) => <div className="occurrence-column" key={item.date}><div className="occurrence-track"><div className={`occurrence-bar ${item.count === maxCount ? "peak" : ""}`} style={{ height: `${item.count / maxCount * 100}%` }} title={`${item.date} · ${item.count}건`}>{item.count > 0 && <span>{item.count}</span>}</div></div><small>{item.date.slice(5).replace("-", ".")}</small></div>)}
          </div>
        </section>
        <section className="overview-card collection-card overview-navigation-card" role="link" tabIndex={0} aria-label="운영 관리로 이동" onClick={(event) => { if (!(event.target as Element).closest(".station-picker")) navigate("weather"); }} onKeyDown={(event) => { if (event.target === event.currentTarget && (event.key === "Enter" || event.key === " ")) { event.preventDefault(); navigate("weather"); } }}>
          <div className="overview-card-heading"><h2>관측소별 데이터 수집</h2><StationSelect value={station} onChange={setStation} /></div>
          <div className="collection-metric-row">
            <div className="overview-number">{station === "all" ? collectionRate : hourlyRates.at(-1) ?? "—"}<span>%</span></div>
            <button className="icon-button" aria-label="운영 관리로 이동" onClick={() => navigate("weather")}><Icon name="arrow" size={18} /></button>
          </div>
          {trendPoints.length ? <svg className="collection-line-chart" viewBox="0 0 376 130" role="img" aria-label={`${station === "all" ? "전체 관측소 평균" : stationName(station)} 시간대별 예시 수집률. ${trendPoints.map((point) => `${point.hour} ${point.rate}%`).join(", ")}`}>
            <defs><linearGradient id="collection-area" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#2196e0" stopOpacity=".2" /><stop offset="100%" stopColor="#2196e0" stopOpacity=".02" /></linearGradient></defs>
            {[0, 50, 100].map((rate) => <g key={rate}><line x1="38" x2="364" y1={106 - rate * .75} y2={106 - rate * .75} className="collection-grid-line" /><text x="28" y={110 - rate * .75} textAnchor="end" className="collection-axis-label">{rate}%</text></g>)}
            <path d={`${trendPath} L364,106 L38,106 Z`} fill="url(#collection-area)" />
            <path d={trendPath} className="collection-trend-line" />
            {trendPoints.map((point) => (
              <g key={point.hour}>
                <g className="collection-data-point" tabIndex={0} aria-label={`${point.hour} 수집률 ${point.rate}%`}>
                  <circle cx={point.x} cy={point.y} r="13" className="collection-point-target" />
                  <circle cx={point.x} cy={point.y} r="4" className="collection-trend-dot" />
                  <text x={point.x} y={point.y - 15} textAnchor="middle" className="collection-rate-label">{point.rate}%</text>
                </g>
                <text x={point.x} y="128" textAnchor="middle" className="collection-axis-label">{point.hour}</text>
              </g>
            ))}
          </svg> : <p className="dashboard-empty">시간대별 수집 자료가 없습니다.</p>}
        </section>
      </div>

      <section className="customer-workspace" aria-label="고객 접수 관리">
        <header className="customer-workspace-header">
          <div className="customer-list-heading">
            <div className="customer-list-title"><h2>고객 리스트</h2><span>{shown.length}건</span></div>
            <button className="workspace-link" onClick={() => navigate("customers")}>전체 계약 <Icon name="arrow" size={16} /></button>
          </div>
          <div className="customer-filters" aria-label="접수 상태 필터">{([
          ["all", "전체 접수", cases.length], ["review", "심사 대기", reviewing.length], ["pending", "자료 확인 필요", pending.length], ["payment", "지급 대기", waiting.length],
        ] as const).map(([value, label, count]) => <button key={value} className={filter === value ? "active" : ""} aria-pressed={filter === value} onClick={() => setFilter(value)}>{label}<span>{count}</span></button>)}</div></header>
        <div className="customer-workspace-body">
          <div className="dashboard-customers"><label className="dashboard-search"><Icon name="search" size={18} /><input aria-label="고객 또는 접수번호 검색" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="고객 이름, 접수번호 검색" /></label><div className="dashboard-customer-list" role="region" aria-label="고객 접수 목록" tabIndex={0}>
            {shown.map((item) => <button key={item.claim.id} className={`dashboard-customer ${selected?.claim.id === item.claim.id ? "selected" : ""}`} aria-pressed={selected?.claim.id === item.claim.id} onClick={() => setSelectedId(item.claim.id)}><span className="customer-row-name"><strong>{item.claim.memberName}<small>#{item.claim.id}</small></strong><small>{item.claim.workDate.replaceAll("-", ".")} · {reasonLabels[item.claim.reason]}</small></span><span className="customer-row-status" data-stage={item.stage}>{item.stage === "APPROVED" ? "지급 대기" : stageLabels[item.stage].label}</span><Icon name="chevron" size={15} /></button>)}
            {!shown.length && <p className="dashboard-empty">검색 조건에 맞는 고객이 없습니다.</p>}
          </div></div>
          {selected ? <article key={selected.claim.id} className="dashboard-detail" aria-label={`${selected.claim.memberName} 고객 상세`}>
            <aside className="customer-profile-summary" aria-label="고객 상세 정보">
              <span className="customer-profile-label">고객 상세 정보</span>
              <div className="customer-profile-identity">
                
                <div><h3>{selected.claim.memberName}</h3><span className="customer-profile-id">회원 #{selected.claim.memberId}</span></div>
              </div>
              <dl>
                <div><dt>가입 계약</dt><dd>{new Set(cases.filter((item) => item.claim.memberId === selected.claim.memberId).map((item) => item.claim.contractId)).size}건</dd></div>
                <div><dt>보상 접수</dt><dd>{cases.filter((item) => item.claim.memberId === selected.claim.memberId).length}건</dd></div>
                <div><dt>지급 누계</dt><dd>{money(cases.filter((item) => item.claim.memberId === selected.claim.memberId && item.stage === "PAID").reduce((sum, item) => sum + (item.assessment?.amount ?? 0), 0))}</dd></div>
              </dl>
              <button onClick={() => navigate("customers", selected.claim.memberId)}>고객·계약 상세 <Icon name="arrow" size={16} /></button>
            </aside>
            <div className="customer-case-summary">
            <div className="detail-topline"><span>CUSTOMER OVERVIEW</span></div>
            <div className="dashboard-detail-heading"><div><span className="detail-caption">보상 접수</span><h3>#{selected.claim.id}<span className="detail-stage" data-stage={selected.stage}>{stageLabels[selected.stage].label}</span></h3></div><div className="detail-history-preview"><span className="history-indicator" /><p><strong>{selected.history.at(-1)?.action}</strong><span>{dateTime(selected.history.at(-1)!.at)}</span></p></div><div className="detail-person"><div><strong>{selected.claim.memberName}</strong><small>회원 #{selected.claim.memberId}</small></div></div></div>
            <div className="detail-facts-grid">
              <button onClick={() => navigate("contracts", selected.claim.contractId)}>
                <Icon name="file" /><small>가입 계약</small>
                <strong>우리 WON데이 보험</strong>
                <span>계약 #{selected.claim.contractId} <Icon name="arrow" size={15} /></span>
              </button>
              <button onClick={() => navigate("claims", selected.claim.id)}>
                <Icon name="pin" /><small>근무 정보</small>
                <strong>{selected.claim.crop} · {selected.claim.workType}</strong>
                <span>{selected.claim.location.split(" · ")[0]} <Icon name="arrow" size={15} /></span>
              </button>
              <button onClick={() => {
                const job = jobs.find((item) => item.stationCode === selected.claim.stationCode);
                if (job) navigate("weather", job.id);
                else navigate("claims", selected.claim.id);
              }}>
                <Icon name="cloud" /><small>자료 준비 상태</small>
                <strong>{canApprove(selected) || selected.stage === "APPROVED" || selected.stage === "PAID" ? "심사 자료 준비 완료" : preparationLabels[selected.claim.preparation].label}</strong>
                <span>{selected.claim.stationCode ? stationName(selected.claim.stationCode) : "관측소 확인 필요"} <Icon name="arrow" size={15} /></span>
              </button>
            </div>

            <div className="detail-payment"><div><small>예시 산정액</small><strong>{selected.assessment ? money(selected.assessment.amount) : "산정 대기"}</strong></div><div className="detail-payment-actions"><button className="detail-review-link" onClick={() => navigate("claims", selected.claim.id)}>심사 상세 <Icon name="arrow" size={16} /></button>{selected.stage === "APPROVED" ? <button className="payment-action-button" onClick={() => act(selected, "PAY")}>모의 지급 진행 <Icon name="arrow" size={18} /></button> : <button className="payment-action-button" onClick={() => navigate("claims", selected.claim.id)}>{canApprove(selected) ? "승인 검토" : "접수 확인"}<Icon name="arrow" size={18} /></button>}</div></div>
            </div>
          </article> : (
            <div className="dashboard-detail dashboard-selection-empty" role="status">
              <span className="selection-empty-icon"><Icon name="folder" size={28} /></span>
              <p>{shown.length ? "좌측 고객 리스트에서 고객을 선택하세요" : "검색 조건에 맞는 고객이 없습니다"}</p>
              {shown.length > 0 && <span>선택한 고객의 계약과 보상 진행 현황을 확인할 수 있습니다.</span>}
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
