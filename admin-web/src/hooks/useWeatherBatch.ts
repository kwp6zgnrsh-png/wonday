import { useEffect, useMemo, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getWeatherBatch, startWeatherBatch } from "../api/adminWeatherBatchApi";
import type { WeatherBatch } from "../api/adminWeatherBatchApi";

type View = { owner: object; date: string; data?: WeatherBatch; error?: string; loading: boolean; posting: boolean; queued: boolean };
export function useWeatherBatch(date: string, adminId: number, onDenied: (error: AdminApiError) => void, disabled = false) {
  // A → B → A도 새 조회 범위다. 날짜 문자열만으로 이전 A의 등록 플래그·오류를 재사용하지 않는다.
  const owner = useMemo(() => ({ date, adminId, onDenied }), [date, adminId, onDenied]);
  const [view, setView] = useState<View>({ owner, date, loading: true, posting: false, queued: false });
  const refreshKeys = useRef(new Map<string,string>());
  const actions = useRef<{ reload: () => void; start: (retry: boolean, force?: boolean) => void; startWhenReady: () => void } | null>(null);
  useEffect(() => {
    if(disabled)return;
    const scope = new AbortController(); let read: AbortController | undefined;
    let timer: ReturnType<typeof setTimeout> | undefined, posting = false, queued = false, sequence = 0;
    let pendingRead: Promise<WeatherBatch> | undefined, latest: WeatherBatch | undefined, readFailed = false;
    const update = (patch: Partial<View>) => { if (!scope.signal.aborted) setView(v => ({ ...(v.owner === owner ? v : { owner, date, loading: true, posting: false, queued: false }), ...patch })); };
    function fail(error: unknown) {
      if (scope.signal.aborted) return;
      if (error instanceof AdminApiError && (error.status === 401 || error.status === 403)) onDenied(error);
      else update({ error: error instanceof AdminApiError ? error.message : "수집 상태를 확인하지 못했어요. 다시 조회해 주세요." });
    }
    function schedule(data: WeatherBatch) { if (data.state === "RUNNING") timer = setTimeout(() => { void load(); }, 1500); }
    async function load(initial = false) {
      if (posting || queued || scope.signal.aborted) return;
      clearTimeout(timer); read?.abort(); read = new AbortController(); const current = ++sequence, request = read;
      if (!initial) update({ loading: true, error: undefined });
      const pending = getWeatherBatch(date, request.signal); pendingRead = pending;
      try { const data = await pending;
        if (!scope.signal.aborted && current === sequence) { latest = data; readFailed = false; update({ data }); schedule(data); }
      } catch (error) { if (!request.signal.aborted && current === sequence) { readFailed = true; fail(error); } }
      finally { if (current === sequence) { pendingRead = undefined; update({ loading: false }); } }
    }
    async function start(retry: boolean, force = false) {
      if (posting || scope.signal.aborted) return;
      posting = true; ++sequence; clearTimeout(timer); read?.abort(); update({ posting: true, loading: false, error: undefined });
      try { const identity=adminId+":"+date;
        if(force&&!refreshKeys.current.has(identity))refreshKeys.current.set(identity,crypto.randomUUID());
        const data = await startWeatherBatch(date, retry, adminId, scope.signal, force, force?refreshKeys.current.get(identity):undefined);
        if(force)refreshKeys.current.delete(identity);
        if (!scope.signal.aborted) { latest = data; readFailed = false; update({ data }); schedule(data); }
      } catch (error) { fail(error); }
      finally { posting = false; update({ posting: false }); }
    }
    async function startWhenReady() {
      if (queued || posting || scope.signal.aborted || (!pendingRead && readFailed)) return;
      queued = true; update({ queued: true });
      try {
        // Keep the intent inside this date/account scope. Intake does not wait for this GET.
        const data = pendingRead ? await pendingRead : latest;
        if (!scope.signal.aborted && data && data.state !== "RUNNING")
          await start(data.state === "COMPLETED_WITH_FAILURES");
      } catch { /* The original GET reports its own error; never retry or suppress intake. */ }
      finally { queued = false; update({ queued: false }); }
    }
    actions.current = { reload: () => { void load(); }, start: (retry,force) => { void start(retry,force); }, startWhenReady: () => { void startWhenReady(); } }; void load(true);
    return () => { scope.abort(); read?.abort(); clearTimeout(timer); actions.current = null; };
  }, [date, adminId, onDenied, owner,disabled]);
  const current: View = view.owner === owner ? view : { owner, date, loading: true, posting: false, queued: false };
  return { ...current, startWhenReady: () => actions.current?.startWhenReady(), reload: () => actions.current?.reload(), start: (retry: boolean, force = false) => actions.current?.start(retry,force) };
}
