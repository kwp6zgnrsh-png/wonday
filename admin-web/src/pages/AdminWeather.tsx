import { OperationsWorkspace, OperationsSummary, OperationsPlaceholder } from "../components/OperationsPresentation";
import Icon from "../components/Icon";
import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getStoredRetryResult, getWeatherAttempts, getWeatherCollection, getWeatherJob, getWeatherJobs, getWeatherStations, retryResultIsKnown, retryWeatherJob, validateWeatherFilters, weatherMessages } from "../api/adminWeatherApi";
import type { PendingWeatherCollection, PendingWeatherRetry, WeatherAttempt, WeatherCollectionTarget, WeatherFilters, WeatherJob, WeatherStation } from "../api/adminWeatherApi";
import AdminWeatherCollection from "./AdminWeatherCollection";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, DetailHeader, Empty, Facts, Notice, SectionHead } from "../components/ui";
import { claimTime } from "../lib/claimPresentation";

type Denied = (error: AdminApiError) => void;
type Props = { selectedId: number | null; invalidId: boolean; catalogOnly: boolean; requestKeys: Map<string, PendingWeatherRetry>; collectionRequests: Map<number, PendingWeatherCollection>;
  onSelect: (id: number) => void; onBack: () => void; onCatalog: () => void };
const labels = { RUNNING: "수집 중", SUCCEEDED: "원본 수집 성공", FAILED: "수집 실패" };
const reason = (code: string | null) => code === null ? "없음" : weatherMessages[code] ?? `원인 확인 필요 (${code})`;
const stationName = (stations: WeatherStation[], code: string) => stations.find(station => station.stationCode === code)?.name ?? code;
function QueryError({ error, retry }: { error: AdminApiError; retry: () => void }) {
  return <div className="admin-query-error" role="alert"><p>{error.message}</p><button className="secondary" onClick={retry}>다시 조회</button></div>;
}
function JobResults({ filters, stations, onSelect, onDenied, onLoaded }: { filters: WeatherFilters; stations: WeatherStation[]; onSelect: (id: number) => void; onDenied: Denied; onLoaded: (jobs: WeatherJob[]) => void }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getWeatherJobs(filters, beforeId, signal), [filters]);
  const query = useAdminCursorQuery(load, onDenied);
  useEffect(() => { if (query.status === "ready") onLoaded(query.data.items); }, [query.status, query.data, onLoaded]);
  if (query.status === "loading") return <section className="panel"><p role="status">수집 작업을 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  return <section className="panel review-selection-list-panel admin-weather-results"><SectionHead title={`조회된 수집 작업 ${query.data.items.length}건`} action={<button className="secondary small" onClick={query.refresh}>목록 새로고침</button>} />
    {!query.data.items.length ? <Empty title="조건에 맞는 수집 작업이 없어요" /> : <div className="table-scroll"><table className="live-selectable-table live-weather-table">
      <thead><tr><th scope="col">작업</th><th scope="col">관측소</th><th scope="col">관측일</th><th scope="col">상태</th><th scope="col">시도</th><th scope="col">최근 갱신</th></tr></thead>
      <tbody>{query.data.items.map(job => <tr key={job.id}><td><button className="table-link" onClick={() => onSelect(job.id)}>작업 #{job.id}</button></td>
        <td>{stationName(stations, job.stationCode)}<small className="admin-cell-note">{job.stationCode}</small></td><td>{job.observationDate}</td>
        <td><Badge tone={job.state === "FAILED" ? "red" : job.state === "RUNNING" ? "blue" : "green"}>{labels[job.state]}</Badge>{job.state === "RUNNING" && job.retryable && <small className="admin-cell-note">실행 기한 만료 · 재시도 가능</small>}</td>
        <td>{job.attemptCount}회</td><td>{claimTime(job.updatedAt)}</td></tr>)}</tbody>
    </table></div>}
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <div className="admin-query-actions"><button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "작업 다음 페이지 다시 조회" : "작업 더 불러오기"}</button></div>}
  </section>;
}
function Attempts({ jobId, onDenied }: { jobId: number; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getWeatherAttempts(jobId, beforeId, signal), [jobId]);
  const query = useAdminCursorQuery(load, onDenied);
  return <section className="panel operations-job-history admin-weather-attempts"><SectionHead title="수집 시도 이력" action={<button className="secondary small" onClick={query.refresh}>이력 새로고침</button>} />
    {query.status === "loading" ? <p role="status">시도 이력을 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <>
      {!query.data.items.length ? <Empty title="저장된 시도 이력이 없어요" /> : <ol className="timeline">{query.data.items.map(item => <li key={item.id}><span className="timeline-point" /><div>
        <strong>{item.attemptNumber}차 · {item.systemRequest ? "자동 수집" : item.triggerType === "RETRY" ? "재시도" : "수집 요청"} · {labels[item.state]}</strong><time>{claimTime(item.startedAt)}</time>
        <p>종료: {item.finishedAt === null ? "진행 중" : claimTime(item.finishedAt)} · 요청자: {item.systemRequest ? "시스템 배치" : `회원 #${item.requestedByMemberId}`}</p>
        {item.errorCode && <p>{reason(item.errorCode)} <code>{item.errorCode}</code></p>}{item.collectionId !== null && <p>저장 원본 #{item.collectionId}</p>}
      </div></li>)}</ol>}
      {query.moreError && <p role="alert">{query.moreError.message}</p>}
      {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "시도 다음 페이지 다시 조회" : "시도 더 불러오기"}</button>}
    </>}
  </section>;
}
function StoredCollection({ job, onDenied }: { job: WeatherJob; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getWeatherCollection(job.lastCollectionId!, job, signal), [job]);
  const query = useAdminQuery(load, onDenied);
  return <section className="panel admin-weather-original"><SectionHead title={`마지막 저장 원본 #${job.lastCollectionId}`} />
    {query.status === "loading" ? <p role="status">저장 원본 정보를 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <Facts items={[
      ["관측일", query.data.observationDate], ["수신 상태", query.data.state === "EMPTY" ? "빈 응답 수신" : "원본 수신"], ["원본 관측 건수", `${query.data.observationCount}건`], ["저장 시각", claimTime(query.data.collectedAt)],
    ]} />}
    <p className="muted">마지막 저장 원본은 이전 성공 시도의 자료일 수 있어요. 이번 시도 결과는 수집 시도 이력에서 확인해 주세요.</p>
  </section>;
}
function RetryAction({ job, adminId, requestKeys, onDenied, onStarted, onSettled }: { job: WeatherJob; adminId: number; requestKeys: Map<string, PendingWeatherRetry>; onDenied: Denied; onStarted: () => void; onSettled: (message: string) => void }) {
  const keyScope = `${adminId}:${job.id}`;
  const [confirm, setConfirm] = useState(false), [busy, setBusy] = useState(false), [message, setMessage] = useState<string | null>(null);
  const active = useRef(true), running = useRef(false), pending = useRef<AbortController | null>(null);
  useEffect(() => { active.current = true; return () => { active.current = false; pending.current?.abort(); }; }, []);
  async function run() {
    if (running.current) return;
    const controller = new AbortController(); pending.current = controller; running.current = true; setBusy(true); setMessage(null); onStarted();
    try {
      const request = requestKeys.get(keyScope) ?? { jobId: job.id, stationCode: job.stationCode, date: job.observationDate, requestKey: crypto.randomUUID(), postStarted: false };
      requestKeys.set(keyScope, request);
      const result = await retryWeatherJob(job, request.requestKey, adminId, controller.signal, () => { request.postStarted = true; });
      if (!active.current || controller.signal.aborted) return;
      requestKeys.delete(keyScope); onSettled(`수집 결과를 확인했어요. 저장 원본 #${result.id} · ${result.observationCount}건`);
    } catch (error) {
      if (!active.current || controller.signal.aborted) return; // 이동해도 불명확한 요청 키는 앱 메모리에 남긴다.
      let failed = error instanceof AdminApiError ? error : new AdminApiError("요청 결과를 확인하지 못했어요.");
      let stored: WeatherAttempt | null = null;
      try { stored = await getStoredRetryResult(error, job.id, controller.signal); }
      catch (lookupError) { failed = lookupError instanceof AdminApiError ? lookupError : new AdminApiError("시도 이력을 확인하지 못했어요."); }
      if (!active.current || controller.signal.aborted) return;
      if (failed.status === 401 || failed.status === 403) {
        // POST가 한 번이라도 시작된 미확인 요청은 인증 복구 후 같은 관리자만 이어서 확인한다.
        if (!requestKeys.get(keyScope)?.postStarted) requestKeys.delete(keyScope);
        onDenied(failed); return;
      }
      if (stored || retryResultIsKnown(error, job.id)) {
        requestKeys.delete(keyScope);
        onSettled(stored ? `시도 #${stored.id} 종료 확인 · ${labels[stored.state]}${stored.errorCode ? ` · ${reason(stored.errorCode)}` : ""}` : failed.message);
      }
      else { setMessage(failed.message); setConfirm(false); }
    } finally { running.current = false; pending.current = null; if (active.current) setBusy(false); }
  }
  const unresolved = requestKeys.has(keyScope);
  return <section className="panel admin-weather-retry"><SectionHead title="수집 재시도" />
    {unresolved ? <><p role="status">이 요청의 최종 결과를 확인해야 해요. 같은 요청 키로 다시 보내며, 서버에 도착하지 않았다면 수집이 시작될 수 있어요.</p>
      <button className="primary" disabled={busy} onClick={() => { void run(); }}>{busy ? "요청 처리 중…" : "동일 요청 다시 보내기"}</button></> : confirm ? <>
      <p>{job.stationCode} · {job.observationDate} 자료를 다시 수집할까요? 외부 기상 API를 호출하고 새 시도 이력을 저장합니다.</p>
      <div className="admin-query-actions"><button className="primary" disabled={busy} onClick={() => { void run(); }}>재시도 실행</button><button className="secondary" onClick={() => setConfirm(false)}>취소</button></div>
    </> : job.retryable ? <><p>{job.state === "RUNNING" ? "실행 기한이 만료된 작업을 복구할 수 있어요." : "실패 원인을 확인한 뒤 새 시도를 요청할 수 있어요."}</p><button className="primary" onClick={() => setConfirm(true)}>재시도 준비</button></> : <p>현재 작업은 재시도할 수 없어요. 수집 중이라면 상태를 새로 조회해 주세요.</p>}
    {message && <p role="alert">{message}</p>}
  </section>;
}
function JobEvidence({ jobId, adminId, stations, requestKeys, collectionRequests, onBack, onDenied, onStarted, onSettled }: { jobId: number; adminId: number; stations: WeatherStation[]; requestKeys: Map<string, PendingWeatherRetry>; collectionRequests: Map<number, PendingWeatherCollection>; onBack: () => void; onDenied: Denied; onStarted: () => void; onSettled: (message: string) => void }) {
  const load = useCallback((signal: AbortSignal) => getWeatherJob(jobId, signal), [jobId]); const query = useAdminQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">수집 작업 상세를 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  const job = query.data;
  const pendingCollection = collectionRequests.get(adminId);
  const collecting = pendingCollection?.stationCode === job.stationCode && pendingCollection.date === job.observationDate;
  return <div className="admin-weather-evidence operations-job-information"><section className="panel"><SectionHead title={stationName(stations, job.stationCode)} action={<button className="secondary small" onClick={query.refresh}>상세 새로고침</button>} />
    <Facts items={[["수집 작업", `#${job.id}`], ["관측소 코드", job.stationCode], ["관측일", job.observationDate], ["상태", labels[job.state]], ["누적 시도", `${job.attemptCount}회`],
      ["최근 오류", reason(job.lastErrorCode)], ["실행 기한", job.leaseExpiresAt === null ? "해당 없음" : claimTime(job.leaseExpiresAt)], ["최근 갱신", claimTime(job.updatedAt)]]} />
    {job.lastErrorCode && <code>{job.lastErrorCode}</code>}
  </section>
    {collecting ? <section className="panel"><Notice>이 관측소·관측일의 수집 요청 결과가 아직 확인되지 않았어요. 목록에서 같은 수집 요청으로 결과를 확인해 주세요.</Notice>
      <button className="secondary" onClick={onBack}>수집 요청 확인으로</button></section> :
      <RetryAction job={job} adminId={adminId} requestKeys={requestKeys} onDenied={onDenied} onStarted={onStarted} onSettled={onSettled} />}
    {job.lastCollectionId !== null ? <StoredCollection job={job} onDenied={onDenied} /> : <section className="panel"><p>저장된 원본이 없어요.</p></section>}
  </div>;
}
function StationCatalog({ stations }: { stations: WeatherStation[] }) {
  const [search, setSearch] = useState("");
  const [sort, setSort] = useState("name");
  const items = stations.filter(row => `${row.stationCode} ${row.name} ${row.address ?? ""}`.includes(search.trim()))
    .sort((a, b) => sort === "code" ? a.stationCode.localeCompare(b.stationCode) : a.name.localeCompare(b.name, "ko"));
  return <section className="panel contract-sheet station-sheet admin-weather-stations"><SectionHead title={`관측소 기준정보 ${stations.length}개`} description="보험 서버에 등록된 고정 기준정보를 조회합니다." />
    <div className="table-toolbar"><label className="live-station-search">관측소 검색<input value={search} onChange={event => setSearch(event.target.value)} placeholder="이름·코드·주소" /></label>
      <label className="select-field"><span className="sr-only">관측소 정렬</span><select value={sort} onChange={event => setSort(event.target.value)}><option value="name">관측소 이름순</option><option value="code">관측소 코드순</option></select></label><span className="result-count">{items.length} / {stations.length}개</span></div>
    {!items.length ? <Empty title="조건에 맞는 관측소가 없어요" /> : <div className="table-scroll contract-sheet-scroll"><table><thead><tr><th scope="col">관측소 코드</th><th scope="col">관측소 이름</th><th scope="col">주소</th><th scope="col">위도</th><th scope="col">경도</th></tr></thead>
      <tbody>{items.map(row => <tr key={row.stationCode}><td className="mono">{row.stationCode}</td><td><strong>{row.name}</strong></td><td>{row.address || "미확보"}</td>
        <td>{row.latitude ?? "미확보"}</td><td>{row.longitude ?? "미확보"}</td></tr>)}</tbody></table></div>}
  </section>;
}
function WeatherWorkspace({ adminId, onDenied, ...props }: Props & { adminId: number; onDenied: Denied }) {
  const [loadedJobs, setLoadedJobs] = useState<WeatherJob[]>([]);
  const stations = useAdminQuery(getWeatherStations, onDenied);
  const catalog = stations.status === "ready" ? stations.data : [];
  const [filters, setFilters] = useState<WeatherFilters>(() => { const params = new URLSearchParams(window.location.search); return { state: "", stationCode: params.get("weatherStation") ?? "", date: params.get("weatherDate") ?? "", limit: 20 }; });
  const [revision, setRevision] = useState(0), [formError, setFormError] = useState<string | null>(null);
  const queryGeneration = useRef(0);
  const [filterFormRevision, setFilterFormRevision] = useState(0);
  const [notice, setNotice] = useState<{ jobId: number; message: string } | null>(null);
  function submit(event: FormEvent<HTMLFormElement>) {
    queryGeneration.current++;
    event.preventDefault(); const form = new FormData(event.currentTarget);
    const next = { state: String(form.get("state") ?? ""), stationCode: String(form.get("stationCode") ?? "").trim(), date: String(form.get("date") ?? ""), limit: Number(form.get("limit")) };
    try { validateWeatherFilters(next); setFormError(null); setFilters(next); setRevision(value => value + 1); } catch { setFormError(weatherMessages.INVALID_WEATHER_JOB_QUERY); }
  }
  function showCollectionTarget(target: WeatherCollectionTarget) {
    queryGeneration.current++;
    setFormError(null); setFilters(previous => ({ ...previous, state: "", stationCode: target.stationCode, date: target.date }));
    setFilterFormRevision(value => value + 1); setRevision(value => value + 1);
  }
  const status = stations.status === "loading" ? <p role="status">관측소 기준정보를 불러오는 중이에요.</p> : stations.status === "error" ? <QueryError error={stations.error} retry={stations.refresh} /> : null;
  if (props.catalogOnly) return <div className="admin-live-claims"><button className="secondary" onClick={props.onBack}>수집 작업으로</button>{status}{stations.status === "ready" && <StationCatalog stations={catalog} />}</div>;
  if (props.invalidId) return <section className="panel"><p role="alert">수집 작업 번호를 확인해 주세요.</p><button className="secondary" onClick={props.onBack}>목록으로</button></section>;
  if (props.selectedId !== null) return <OperationsWorkspace className="operations-workspace admin-live-claims live-weather-workspace" left={<><OperationsSummary title="수집 작업"><p className="live-selected-id">작업 #{props.selectedId}</p><p className="supporting-copy">선택한 작업의 상태와 원본·시도 이력을 확인하세요.</p><button className="text-button" onClick={props.onCatalog}><Icon name="pin" size={16} /> 관측소 기준정보 보기</button></OperationsSummary>{loadedJobs.length > 0 && <section className="panel review-selection-list-panel"><h3>원본 수집 작업</h3><div className="review-selection-list">{loadedJobs.map(job => <button key={job.id} className={job.id === props.selectedId ? "active" : ""} aria-pressed={job.id === props.selectedId} onClick={() => props.onSelect(job.id)}><span><strong>{stationName(catalog, job.stationCode)}</strong><small>작업 #{job.id} · {job.observationDate}</small></span><Badge>{labels[job.state]}</Badge></button>)}</div></section>}</>}><DetailHeader eyebrow="기상 원본 수집" title={`작업 #${props.selectedId}`} onClose={props.onBack} />{status}
    {notice?.jobId === props.selectedId && <Notice>{notice.message}</Notice>}
    <div className="operations-detail-columns live-weather-detail-grid"><JobEvidence key={`detail:${props.selectedId}:${revision}`} jobId={props.selectedId} adminId={adminId} stations={catalog} requestKeys={props.requestKeys} collectionRequests={props.collectionRequests} onBack={props.onBack} onDenied={onDenied}
      onStarted={() => setNotice(previous => previous?.jobId === props.selectedId ? null : previous)}
      onSettled={message => { setNotice({ jobId: props.selectedId!, message }); setRevision(value => value + 1); }} />
    <Attempts key={`attempts:${props.selectedId}:${revision}`} jobId={props.selectedId} onDenied={onDenied} /></div>
    <Notice tone="neutral">원본 수집 성공은 전체 관측 구간 확보나 모델 입력 적격성·분석 완료를 뜻하지 않습니다.</Notice>
  </OperationsWorkspace>;
  return <OperationsWorkspace className="operations-workspace admin-live-claims live-weather-workspace" left={<><OperationsSummary title="기상 원본 수집"><p className="supporting-copy">관측소·관측일별 작업과 수집 상태를 확인하세요.</p></OperationsSummary><div><button className="secondary" onClick={props.onCatalog}>관측소 기준정보 보기</button></div>{status}
    <form key={`${filterFormRevision}:${filters.state}:${filters.stationCode}:${filters.date}:${filters.limit}`} className="panel admin-claim-filters" aria-label="기상 수집 조회 조건" onSubmit={submit}
      onInput={() => { queryGeneration.current++; }} onChange={() => { queryGeneration.current++; }}>
      <label>수집 상태<select name="state" defaultValue={filters.state}><option value="">전체</option><option value="FAILED">수집 실패</option><option value="RUNNING">수집 중</option><option value="SUCCEEDED">원본 수집 성공</option></select></label>
      <label>관측소 코드<input name="stationCode" list="live-weather-stations" defaultValue={filters.stationCode} placeholder="전체 관측소" maxLength={10} /><datalist id="live-weather-stations">{catalog.map(row => <option key={row.stationCode} value={row.stationCode}>{row.name}</option>)}</datalist></label>
      <label>관측일 (GMT+9)<input type="date" name="date" defaultValue={filters.date} /></label>
      <label>표시 개수<select name="limit" defaultValue={filters.limit}><option value="20">20건</option><option value="50">50건</option><option value="100">100건</option></select></label>
      <button className="primary" type="submit">수집 작업 조회</button>{formError && <p role="alert">{formError}</p>}
    </form><p className="muted">표시 건수는 불러온 작업 수입니다. 전체 수집률이나 결측률이 아닙니다.</p>
    <JobResults key={revision} filters={filters} stations={catalog} onSelect={props.onSelect} onDenied={onDenied} onLoaded={setLoadedJobs} /></>}>
    <AdminWeatherCollection adminId={adminId} stations={catalog} catalogReady={stations.status === "ready"}
      initial={{ stationCode: filters.stationCode, date: filters.date }} requests={props.collectionRequests} retryRequests={props.requestKeys} onDenied={onDenied} onSelect={props.onSelect}
      onStarted={() => queryGeneration.current} onShowTarget={showCollectionTarget}
      onSettled={(target, startedGeneration) => { if (queryGeneration.current === startedGeneration) showCollectionTarget(target); }} />
    <OperationsPlaceholder title="좌측 리스트에서 수집 작업을 선택하세요" description="선택한 작업의 수집 상태와 시도 이력을 확인할 수 있습니다." />
  </OperationsWorkspace>;
}
export default function AdminWeather(props: Props) {
  const access = useAdminQuery(getAdminIdentity), [accessError, setAccessError] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError) => setAccessError(error), []);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error"><p role="alert">{accessError?.message ?? access.error?.message}</p><button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button></section>;
  return <WeatherWorkspace key={access.data.id} {...props} adminId={access.data.id} onDenied={onDenied} />;
}
