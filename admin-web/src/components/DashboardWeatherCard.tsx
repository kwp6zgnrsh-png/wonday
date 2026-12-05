import { useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { validBatchDate } from "../api/adminWeatherBatchApi";
import { weatherToday } from "../api/adminWeatherApi";
import { useWeatherBatch } from "../hooks/useWeatherBatch";
import { useCancellationBatch } from "../hooks/useCancellationBatch";
import { canRunCancellationBatch } from "../api/adminCancellationBatchApi";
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
  const intake = useCancellationBatch(date, adminId, onDenied), result = intake.result;
  const received = result?.outcomes.RECEIVED ?? 0;
  const collectionIssues = result ? result.collection.remainingLinkIds.length + result.collection.failures.length : 0;
  const canRunNow = collectionIssues > 0 || !!result && result.remainingEvents > result.retryWaitingEvents;
  const retryAt = result?.nextRetryAt ? new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hour12: false }).format(new Date(result.nextRetryAt)) : null;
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
    <div className="live-customer-total preview-collection-actions">
      <div className="preview-action-buttons"><button className="primary" type="button" disabled={!data || query.loading || query.posting || !!query.error || running || data.state === "SUCCEEDED"} onClick={() => query.start(retry)}><Icon name="cloud" size={16}/><span>{query.posting ? "수집 등록 중…" : running ? "수집 중…" : retry ? "실패 건 재시도" : data?.state === "SUCCEEDED" ? "수집 완료" : "기상자료 수집"}</span></button><button className="preview-intake-button" type="button" disabled={intake.phase === "running"} onClick={intake.run}><Icon name="file" size={16}/><span>{intake.phase === "running" ? "취소 확인 중…" : "취소 수집·접수"}</span></button></div>
      <small role="status">{query.posting ? "수집 작업을 등록하고 있어요." : query.error ? "표시된 수치는 마지막 확인 결과입니다." : running ? "전날·당일 자료 수집 중 · 자동 갱신" : data?.state === "SUCCEEDED" ? "전날·당일 자료 수집 완료" : retry ? "실패한 작업의 이력을 확인해 주세요." : "전날·당일 관측자료를 수집합니다."}</small><button className="workspace-link" type="button" onClick={jobs}>작업 보기 <Icon name="arrow" size={16}/></button>
      <div className="preview-intake-status" data-state={result?.state === "PARTIAL" ? "partial" : intake.phase} role={intake.error ? "alert" : "status"} aria-live="polite">
        {intake.error ?? (intake.phase === "running" ? "선택한 날짜의 취소 기록을 확인하고 있어요." : result ? <>
          <span>{received ? `취소 ${received}건 접수 처리` : result.state === "PARTIAL" ? "접수 처리 0건" : "추가 접수 없음"} · {result.state === "PARTIAL" ? "일부 미완료" : "처리 완료"}</span>
          {result.state === "PARTIAL" && <small>{collectionIssues > 0 && `미완료 연동 ${collectionIssues}건 · `}{result.failedEventIds.length > 0 && `처리 실패 ${result.failedEventIds.length}건 · `}미처리 {result.remainingEvents}건{result.retryWaitingEvents > 0 && ` (재시도 대기 ${result.retryWaitingEvents}건)`}{canRunNow ? " · 지금 다시 실행해 남은 수집·접수를 진행할 수 있어요." : !retryAt ? " · 다시 실행해 남은 기록을 확인해 주세요." : ""}{retryAt && ` · 재시도 대기 건은 ${retryAt} 이후 다시 확인해 주세요.`}</small>}
        </> : canRunCancellationBatch(date) ? "선택한 날짜의 취소 기록을 확인하고 접수합니다." : "선택한 근무일의 한국시간 18시 이후에 실행할 수 있어요.")}
      </div>
    </div>
    {query.error && <div className="weather-batch-error" role="alert"><p>{query.error}</p><button className="text-button" type="button" disabled={query.loading || query.posting} onClick={query.reload}>수집 상태 다시 확인</button></div>}
    <p className="weather-batch-note">원본 요청 성공률 · 관측값의 완전성·위험지수 계산과 별개</p>
  </section>;
}
