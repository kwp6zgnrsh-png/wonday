import { useEffect, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getStoredRetryResult, retryResultIsKnown, retryWeatherJob, weatherMessages } from "../api/adminWeatherApi";
import type { PendingWeatherRetry, WeatherAttempt, WeatherJob } from "../api/adminWeatherApi";
import { SectionHead } from "./ui";
import { jobLabels } from "../lib/presentation";
type Denied=(error:AdminApiError)=>void;
const labels=Object.fromEntries(Object.entries(jobLabels).map(([key,value])=>[key,value.label]));
const reason=(code:string|null)=>code ? weatherMessages[code] ?? code : "등록된 오류 없음";

export default function WeatherRetryAction({ job, adminId, requestKeys, onDenied, onStarted, onSettled }: { job: WeatherJob; adminId: number; requestKeys: Map<string, PendingWeatherRetry>; onDenied: Denied; onStarted: () => void; onSettled: (message: string) => void }) {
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
