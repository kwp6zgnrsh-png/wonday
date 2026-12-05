import { useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { validBatchDate } from "../api/adminWeatherBatchApi";
import { weatherToday } from "../api/adminWeatherApi";
import { useWeatherBatch } from "../hooks/useWeatherBatch";
import WeatherBatchDatePicker from "./WeatherBatchDatePicker";
import { weatherScenarioDates } from "../lib/weatherScenarioDates";
import Icon from "./Icon";
import "./dashboardWeather.css";

export default function DashboardWeatherCard({ adminId, onDenied, onOpenJobs }: { adminId: number; onDenied: (error: AdminApiError) => void; onOpenJobs: () => void }) {
  const [date, setDate] = useState(() => {
    const saved = new URLSearchParams(window.location.search).get("weatherRunDate");
    return saved && validBatchDate(saved) && saved <= weatherToday() ? saved : weatherScenarioDates[0].date;
  });
  const query = useWeatherBatch(date, adminId, onDenied), data = query.data;
  function chooseDate(value: string) {
    const url = new URL(window.location.href); url.searchParams.set("weatherRunDate", value);
    window.history.replaceState(window.history.state, "", url.pathname + url.search + url.hash); setDate(value);
  }
  function jobs() {
    const url = new URL(window.location.href); url.searchParams.set("weatherDate", date);
    for (const key of ["weatherStation", "weatherState", "weatherSearch"]) url.searchParams.delete(key);
    window.history.replaceState(window.history.state, "", url.pathname + url.search + url.hash); onOpenJobs();
  }
  const running = data?.state === "RUNNING", retry = data?.state === "COMPLETED_WITH_FAILURES";
  return <section className="overview-card live-contract-summary weather-preview-card" aria-label="기상자료 수집 현황">
    <div className="overview-card-heading"><h2>기상자료 수집 현황</h2><WeatherBatchDatePicker value={date} onChange={chooseDate}/></div>
    <div className="overview-number"><b>{data ? data.successRate : "—"}</b><span>%</span><small>수집 완료율</small></div>
    <div className="review-progress preview-weather-progress" role="progressbar" aria-label="기상자료 수집 완료율" aria-valuemin={0} aria-valuemax={100} aria-valuenow={data?.successRate}><span style={{ width: `${data?.successRate ?? 0}%` }}/></div>
    <p className="preview-weather-caption"><span>{data ? `${data.succeeded} / ${data.total}건 수집 완료` : "수집 상태 확인 중"}</span><span>18:00 기준</span></p>
    <dl className="live-status-counts preview-weather-counts">{[["성공", data?.succeeded], ["실패", data?.failed], ["대기", data ? data.pending + data.waiting + data.running : undefined]].map(([label, count]) => <div key={label}><dt>{label}</dt><dd>{count === undefined ? "—" : `${count}건`}</dd></div>)}</dl>
    <div className="live-customer-total preview-collection-actions"><button className="primary" type="button" disabled={!data || query.loading || query.posting || !!query.error || running || data.state === "SUCCEEDED"} onClick={() => query.start(retry)}><Icon name="cloud" size={16}/><span>{query.posting ? "수집 등록 중…" : running ? "수집 중…" : retry ? "실패 건 재시도" : data?.state === "SUCCEEDED" ? "수집 완료" : "기상자료 수집"}</span></button><button className="workspace-link" type="button" onClick={jobs}>작업 보기 <Icon name="arrow" size={16}/></button>
      <small role="status">{query.posting ? "수집 작업을 등록하고 있어요." : query.error ? "표시된 수치는 마지막 확인 결과입니다." : running ? "전날·당일 자료 수집 중 · 자동 갱신" : data?.state === "SUCCEEDED" ? "전날·당일 자료 수집 완료" : retry ? "실패한 작업의 이력을 확인해 주세요." : "전날·당일 관측자료를 수집합니다."}</small></div>
    {query.error && <div className="weather-batch-error" role="alert"><p>{query.error}</p><button className="text-button" type="button" disabled={query.loading || query.posting} onClick={query.reload}>수집 상태 다시 확인</button></div>}
    <p className="weather-batch-note">원본 요청 성공률 · 관측값의 완전성·위험지수 계산과 별개</p>
  </section>;
}
