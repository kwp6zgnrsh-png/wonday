import { useState } from "react";
import type { ReactNode } from "react";
import Icon from "../components/Icon";
import {
  Badge,
  Notice,
  Empty,
  Search,
  Facts,
} from "../components/ui";
import type { CollectionJob, JobState, Page } from "../demo/types";
import { dateTime, jobLabels } from "../lib/presentation";

export type WeatherViewFilters = { query: string; date: string; state: "ALL" | JobState };

function JobDetail({
  job,
  retry,
  retryContent,
  reloadAttempts,
  reloadOriginal,
}: {
  job: CollectionJob;
  retry: () => void;
  retryContent?: ReactNode;
  reloadAttempts?: () => void;
  reloadOriginal?: () => void;
}) {
  return (
    <aside
      className="panel detail-panel"
      aria-label={`수집 작업 ${job.id} 상세`}
    >
      <div className="detail-content operations-detail-columns">
        <section className="operations-job-information"><h3>수집 작업 정보</h3>
      <div className="weather-detail-summary">
        <header className="operations-job-heading"><span className="eyebrow">COLLECTION #{job.id}</span><h2>{job.stationName ?? job.stationCode}</h2></header>
        <div className="detail-badges">
          <Badge tone={jobLabels[job.state].tone}>
            {jobLabels[job.state].label}
          </Badge>
          <span className="muted mono">{job.stationCode}</span>
        </div>
      </div>

        <Facts
          items={[
            ["관측일", job.date],
            ["최근 갱신", dateTime(job.updatedAt)],
            ["시도 횟수", `${job.attemptCount ?? job.attempts.length}회`],
            [
              "원본 관측 건수",
              job.collectionError ? "조회 실패" : job.collectionLoading ? "조회 중" : job.observationCount === null
                ? "미확보"
                : `${job.observationCount}건`,
            ],
          ]}
        />
        {job.collectionError && <div role="alert"><p>{job.collectionError}</p><button className="secondary small" onClick={reloadOriginal}>저장 원본 다시 조회</button></div>}
        </section>
        <section className="operations-job-history">
        <h3>수집 시도 이력</h3>
        {job.attemptsLoading && <p role="status">수집 근거를 불러오는 중이에요.</p>}
        {job.attemptsError && <div role="alert"><p>{job.attemptsError}</p><button className="secondary small" onClick={reloadAttempts}>시도 이력 다시 조회</button></div>}
        <ol className="timeline">
          {[...job.attempts].reverse().map((attempt) => (
            <li key={attempt.number}>
              <span
                className={`timeline-point ${attempt.state === "FAILED" ? "point-red" : ""}`}
              />
              <div>
                <strong>
                  {attempt.number}차 시도 ·{" "}
                  {attempt.systemRequest ? "자동 수집" : attempt.trigger === "RETRY" ? "재시도" : "수동 수집"}
                </strong>
                <time>{dateTime(attempt.startedAt)}</time>
                <Badge tone={jobLabels[attempt.state].tone}>
                  {jobLabels[attempt.state].label}
                </Badge>
                {attempt.errorCode && <code>{attempt.errorCode}</code>}
              </div>
            </li>
          ))}
        </ol>

        {job.errorCode && (
          <Notice tone="red">
            <strong>기상 API 연결 실패</strong>
            <p>
              외부 요청을 완료하지 못했습니다. 이전 시도 내역을 확인한 후
              재시도할 수 있습니다.
            </p>
            <code>{job.errorCode}</code>
          </Notice>
        )}
        {retryContent ?? (job.state === "FAILED" ? (
          <button className="primary full-width" onClick={retry}>
            <Icon name="refresh" size={17} /> 수집 재시도
          </button>
        ) : null)}
        </section>
      </div>
</aside>
  );
}

export default function Weather({
  jobs,
  selectedJob,
  selected,
  navigate,
  retry,
  retryContent,
  detailMessage,
  filters,
  onFiltersChange,
  reloadAttempts,
  reloadOriginal,
  listLoading = false,
}: {
  detailMessage?: ReactNode;
  filters?: WeatherViewFilters;
  onFiltersChange?: (filters: WeatherViewFilters) => void;
  reloadAttempts?: () => void;
  reloadOriginal?: () => void;
  listLoading?: boolean;
  jobs: CollectionJob[];
  selectedJob?: CollectionJob;
  selected: number | null;
  navigate: (page: Page, id?: number) => void;
  retry: (job: CollectionJob) => void;
  retryContent?: (job: CollectionJob) => ReactNode;
}) {
  const [localFilters, setLocalFilters] = useState<WeatherViewFilters>(() => {
    const params = new URLSearchParams(window.location.search);
    return { query: params.get("weatherStation") ?? "", date: params.get("weatherDate") ?? "", state: "ALL" };
  });
  const { state, query, date } = filters ?? localFilters;
  const change = (next: WeatherViewFilters) => onFiltersChange ? onFiltersChange(next) : setLocalFilters(next);
  const activeId = selected;
  const filtered=jobs.filter(job=>(state==="ALL" || job.state===state) && (job.stationCode+" "+(job.stationName ?? job.stationCode)).includes(query.trim()) && (!date || job.date===date));
  const current=selectedJob ?? jobs.find(job=>job.id===activeId);
  return <div className="review-selection-workspace operations-workspace">
    <div className="review-selection-left">
      <section className="panel review-selection-summary"><div><span className="management-total-icon"><Icon name="folder" size={22}/></span><h2>수집 작업</h2><strong>{jobs.length}<small>건</small></strong></div><p className="operations-completion">수집 완료율 <strong>{jobs.length ? Math.round(jobs.filter(job=>job.state==="SUCCEEDED").length / jobs.length * 100) : 0}%</strong></p><div className="management-distribution-bar">{(["SUCCEEDED","RUNNING","FAILED"] as const).map(value=><i key={value} className={value==="SUCCEEDED"?"distribution-green":value==="RUNNING"?"distribution-blue":"distribution-red"} style={{flex:jobs.filter(job=>job.state===value).length}}/>)}</div><div className="operations-job-counts">{(["SUCCEEDED","RUNNING","FAILED"] as const).map(value=><span key={value}>{jobLabels[value].label} <strong>{jobs.filter(job=>job.state===value).length}</strong></span>)}</div><button className="text-button" onClick={()=>navigate("stations")}>관측소 기준정보 보기 <Icon name="arrow" size={15}/></button></section>
      <section className="panel review-selection-list-panel"><h3>원본 수집 작업</h3><div className="table-toolbar"><Search label="수집 관측소 검색" value={query} onChange={query=>change({state,query,date})} placeholder="관측소 이름 또는 코드 검색"/><label className="date-filter"><span className="sr-only">관측일 필터</span><input type="date" value={date} onChange={event=>change({state,query,date:event.target.value})}/></label></div>
      <div className="review-selection-list">{filtered.map(job=><button key={job.id} className={activeId===job.id?"active":""} aria-pressed={activeId===job.id} onClick={()=>navigate("weather",job.id)}><span><strong>{(job.stationName ?? job.stationCode)}</strong><small>{job.stationCode}</small><small>{job.date} · {(job.attemptCount ?? job.attempts.length)}회 시도</small></span><Badge tone={jobLabels[job.state].tone}>{jobLabels[job.state].label}</Badge><Icon name="chevron" size={15}/></button>)}{listLoading && <p role="status">수집 작업을 불러오는 중이에요.</p>}{!listLoading && !filtered.length && <Empty title="표시할 수집 작업이 없어요" action={<button className="secondary" onClick={()=>change({query:"",date:"",state:"ALL"})}>필터 초기화</button>}/>}</div></section>
    </div>
    <div className="review-selection-right"><div className="customer-filters">{(["ALL","FAILED","RUNNING","SUCCEEDED"] as const).map(value=><button key={value} className={state===value?"active":""} aria-pressed={state===value} onClick={()=>change({query,date,state:value})}>{value==="ALL"?"전체 수집 작업":jobLabels[value].label}<span>{value==="ALL"?jobs.length:jobs.filter(job=>job.state===value).length}</span></button>)}</div>
      {detailMessage ?? (current ? <section className="review-selected-content operations-selected-content"><JobDetail key={current.id} job={current} retry={()=>retry(current)} retryContent={retryContent?.(current)} reloadAttempts={reloadAttempts} reloadOriginal={reloadOriginal}/></section> : <div className="review-selection-placeholder"><span className="selection-empty-icon"><Icon name="folder" size={28}/></span><h3>좌측 리스트에서 수집 작업을 선택하세요</h3><p>선택한 작업의 수집 상태와 시도 이력을 확인할 수 있습니다.</p></div>)}
    </div>
  </div>;
}
