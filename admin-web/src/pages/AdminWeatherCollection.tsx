import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { AdminApiError } from "../api/adminApi";
import { collectWeather, getCollectionRequestResult, validateCollectionTarget, weatherMessages, weatherToday } from "../api/adminWeatherApi";
import type { PendingWeatherCollection, PendingWeatherRetry, WeatherCollectionTarget, WeatherStation } from "../api/adminWeatherApi";
import { Notice, SectionHead } from "../components/ui";

type Props = { adminId: number; stations: WeatherStation[]; catalogReady: boolean; initial: WeatherCollectionTarget;
  requests: Map<number, PendingWeatherCollection>; retryRequests: Map<string, PendingWeatherRetry>; onDenied: (error: AdminApiError) => void;
  onStarted: () => number; onSettled: (target: WeatherCollectionTarget, startedGeneration: number) => void;
  onShowTarget: (target: WeatherCollectionTarget) => void; onSelect: (jobId: number) => void };
type Result = { message: string; failed: boolean; jobId: number | null; target: WeatherCollectionTarget };

export default function AdminWeatherCollection({ adminId, stations, catalogReady, initial, requests, retryRequests, onDenied, onStarted, onSettled, onShowTarget, onSelect }: Props) {
  const [pending, setPending] = useState<PendingWeatherCollection | null>(() => requests.get(adminId) ?? null);
  const [prepared, setPrepared] = useState<WeatherCollectionTarget | null>(null);
  const [blockedRetry, setBlockedRetry] = useState<PendingWeatherRetry | null>(null);
  const [busy, setBusy] = useState(false), [error, setError] = useState<string | null>(null), [result, setResult] = useState<Result | null>(null);
  const active = useRef(false), running = useRef(false), controller = useRef<AbortController | null>(null);
  useEffect(() => { active.current = true; return () => { active.current = false; controller.current?.abort(); }; }, []);
  const findRetry = (target: WeatherCollectionTarget) => [...retryRequests].find(([scope, request]) =>
    scope.startsWith(`${adminId}:`) && request.stationCode === target.stationCode && request.date === target.date)?.[1];
  function prepare(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const form = new FormData(event.currentTarget);
    const target = { stationCode: String(form.get("stationCode") ?? ""), date: String(form.get("date") ?? "") };
    try {
      validateCollectionTarget(target);
      if (!catalogReady || !stations.some(station => station.stationCode === target.stationCode)) throw new AdminApiError(weatherMessages.UNSUPPORTED_WEATHER_STATION);
      const retry = findRetry(target);
      if (retry) { setBlockedRetry(retry); setPrepared(null); setError(null); setResult(null); return; }
      setBlockedRetry(null);
      setPrepared(target); setError(null); setResult(null);
    } catch (reason) { setError(reason instanceof AdminApiError ? reason.message : "관측소와 관측일을 확인해 주세요."); }
  }
  function finish(target: WeatherCollectionTarget, outcome: Omit<Result, "target">, startedGeneration: number) {
    requests.delete(adminId); setPending(null); setPrepared(null);
    setResult({ ...outcome, target: { stationCode: target.stationCode, date: target.date } }); onSettled(target, startedGeneration);
  }
  async function run() {
    if (running.current || !pending && !prepared) return;
    const target = pending ?? prepared!;
    const retry = findRetry(target);
    if (!pending && retry) { setBlockedRetry(retry); setPrepared(null); return; }
    const startedGeneration = onStarted();
    const abort = new AbortController(); controller.current = abort; running.current = true;
    setBusy(true); setError(null); setResult(null);
    try {
      // 대상과 키를 한 묶음으로 앱 메모리에 보존한다. 미확인 요청은 다른 대상으로 바꿔 보내지 않는다.
      const request = pending ?? { ...target, requestKey: crypto.randomUUID(), postStarted: false };
      requests.set(adminId, request); setPending(request);
      const saved = await collectWeather(request, request.requestKey, adminId, abort.signal, () => { request.postStarted = true; });
      if (!active.current || abort.signal.aborted) return;
      finish(target, { message: `${target.stationCode} · ${target.date} 수집 결과 확인 · 저장 원본 #${saved.id} · ${saved.observationCount}건${saved.state === "EMPTY" ? " (빈 응답)" : ""}`, failed: false, jobId: null }, startedGeneration);
    } catch (reason) {
      if (!active.current || abort.signal.aborted) return;
      let failure = reason instanceof AdminApiError ? reason : new AdminApiError("수집 요청 결과를 확인하지 못했어요.");
      let outcome: Awaited<ReturnType<typeof getCollectionRequestResult>> | null = null;
      try { outcome = await getCollectionRequestResult(reason, target, abort.signal); }
      catch (lookupError) { failure = lookupError instanceof AdminApiError ? lookupError : new AdminApiError("수집 이력을 확인하지 못했어요."); }
      if (!active.current || abort.signal.aborted) return;
      if (failure.status === 401 || failure.status === 403) {
        // 이번 인증 확인이 실패해도 이전 POST의 결과는 미확인일 수 있다. 한 번도 POST하지 않은 요청만 폐기한다.
        if (!requests.get(adminId)?.postStarted) requests.delete(adminId);
        onDenied(failure); return;
      }
      if (outcome?.known) {
        const attempt = outcome.attempt;
        finish(target, { message: attempt ? `시도 #${attempt.id} 종료 확인 · ${attempt.state === "SUCCEEDED" ? "원본 수집 성공" : weatherMessages[attempt.errorCode ?? ""] ?? "수집 실패"}` : failure.message,
          failed: attempt?.state !== "SUCCEEDED", jobId: outcome.jobId }, startedGeneration);
      } else setError(failure.message);
    } finally { running.current = false; controller.current = null; if (active.current) setBusy(false); }
  }
  const target = pending ?? prepared;
  return <section className="panel admin-weather-collection"><SectionHead title="기상자료 수집" description="관측소 1곳의 하루 원본을 수집합니다." />
    {result && <div className="weather-collection-result"><Notice tone={result.failed ? "amber" : "green"}>{result.message}</Notice>
      <button className="secondary small" onClick={() => onShowTarget(result.target)}>수집 대상 목록 보기</button>
      {result.jobId !== null && <button className="secondary small" onClick={() => onSelect(result.jobId!)}>수집 작업 #{result.jobId} 보기</button>}</div>}
    {blockedRetry && <div className="weather-collection-blocked"><Notice tone="amber">같은 관측소·관측일에 결과 미확인 재시도가 있어요. 기존 작업에서 같은 요청 키로 결과를 먼저 확인해 주세요.</Notice>
      <button className="secondary" onClick={() => onSelect(blockedRetry.jobId)}>미확인 재시도 작업 #{blockedRetry.jobId} 확인</button></div>}
    {target ? <>
      <p><strong>{stations.find(station => station.stationCode === target.stationCode)?.name ?? target.stationCode}</strong> · {target.stationCode} · {target.date} (GMT+9)</p>
      {pending ? <><p role="status">이 요청의 최종 결과를 확인해야 해요. 같은 관측소·관측일·요청 키로 다시 보냅니다. 서버에 도착하지 않았다면 수집이 시작될 수 있어요.</p>
        <button className="primary" disabled={busy} onClick={() => { void run(); }}>{busy ? "수집 요청 처리 중…" : "같은 수집 요청 다시 보내기"}</button></> : <>
        <p>외부 기상 API를 호출하고 수집 이력을 저장할까요? 같은 날짜의 작업이 있어도 새 수집 시도가 기록될 수 있어요.</p>
        <div className="admin-query-actions"><button className="primary" onClick={() => { void run(); }}>수집 실행</button><button className="secondary" onClick={() => setPrepared(null)}>수집 취소</button></div></>}
    </> : catalogReady && stations.length ? <form className="admin-claim-filters" aria-label="기상자료 수집 요청" onSubmit={prepare}>
      <label>수집 관측소<select name="stationCode" defaultValue={initial.stationCode}><option value="">관측소 선택</option>{stations.map(station => <option key={station.stationCode} value={station.stationCode}>{station.name} · {station.stationCode}</option>)}</select></label>
      <label>수집 관측일 (GMT+9)<input name="date" type="date" max={weatherToday()} defaultValue={initial.date || weatherToday()} /></label>
      <button className="primary" type="submit">수집 준비</button>
    </form> : <p className="muted">관측소 기준정보를 불러온 뒤 수집을 준비할 수 있어요.</p>}
    {error && <p role="alert">{error}</p>}
    <p className="muted">선택한 관측일의 원본 수집이며 분석 시간 구간·결측 보완·위험지수 계산은 수행하지 않습니다.</p>
  </section>;
}
