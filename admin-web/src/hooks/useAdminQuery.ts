import { useEffect, useRef, useState } from "react";
import { AdminClaimError } from "../api/adminClaimApi";
import type { CursorPage } from "../api/adminClaimApi";

type Denied = (error: AdminClaimError) => void;
type State<T> = { status: "loading"; data: null; error: null } | { status: "ready"; data: T; error: null } |
  { status: "error"; data: null; error: AdminClaimError };
const loading = { status: "loading", data: null, error: null } as const;
const failure = (error: unknown) => error instanceof AdminClaimError ? error : new AdminClaimError("자료를 확인하지 못했어요. 다시 조회해 주세요.");
function denied(error: AdminClaimError, onDenied?: Denied) { if (error.status === 401 || error.status === 403) onDenied?.(error); }

export function useAdminQuery<T>(load: (signal: AbortSignal) => Promise<T>, onDenied?: Denied) {
  const [state, setState] = useState<State<T>>(loading);
  const [attempt, setAttempt] = useState(0);
  const [loadedBy, setLoadedBy] = useState<{ load: typeof load } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal).then(data => {
      if (!controller.signal.aborted) { setLoadedBy({ load }); setState({ status: "ready", data, error: null }); }
    }).catch(error => {
      if (controller.signal.aborted) return;
      const result = failure(error); denied(result, onDenied); setLoadedBy({ load }); setState({ status: "error", data: null, error: result });
    });
    return () => controller.abort();
  }, [load, onDenied, attempt]);
  return { ...(loadedBy?.load === load ? state : loading), refresh: () => { setState(loading); setAttempt(value => value + 1); } };
}

type CursorState<T> = State<CursorPage<T>> & { loadingMore: boolean; moreError: AdminClaimError | null };
export function useAdminCursorQuery<T>(load: (beforeId: number | undefined, signal: AbortSignal) => Promise<CursorPage<T>>, onDenied: Denied) {
  const [state, setState] = useState<CursorState<T>>({ ...loading, loadingMore: false, moreError: null });
  const [attempt, setAttempt] = useState(0);
  const [loadedBy, setLoadedBy] = useState<{ load: typeof load } | null>(null);
  const active = useRef(false); const pending = useRef<AbortController | null>(null);
  useEffect(() => {
    active.current = true;
    const controller = new AbortController(); pending.current = controller;
    void load(undefined, controller.signal).then(data => {
      if (!controller.signal.aborted) { setLoadedBy({ load }); setState({ status: "ready", data, error: null, loadingMore: false, moreError: null }); }
    }).catch(error => {
      if (controller.signal.aborted) return;
      const result = failure(error); denied(result, onDenied); setLoadedBy({ load });
      setState({ status: "error", data: null, error: result, loadingMore: false, moreError: null });
    }).finally(() => { if (pending.current === controller) pending.current = null; });
    return () => { active.current = false; pending.current?.abort(); pending.current = null; };
  }, [load, onDenied, attempt]);
  async function more() {
    if (loadedBy?.load !== load || !active.current || pending.current || state.status !== "ready" || !state.data.hasMore || state.data.nextBeforeId === null) return;
    const controller = new AbortController(); pending.current = controller;
    const beforeId = state.data.nextBeforeId;
    setState(previous => ({ ...previous, loadingMore: true, moreError: null }));
    try {
      const next = await load(beforeId, controller.signal);
      if (controller.signal.aborted || !active.current) return;
      setState(previous => previous.status !== "ready" ? previous : { status: "ready", data: { ...next, items: [...previous.data.items, ...next.items] },
        error: null, loadingMore: false, moreError: null });
    } catch (error) {
      if (controller.signal.aborted || !active.current) return;
      const result = failure(error); denied(result, onDenied);
      // 다음 페이지 실패 시 기존 행과 마지막 성공 커서를 유지해 같은 페이지를 다시 조회한다.
      setState(previous => ({ ...previous, loadingMore: false, moreError: result }));
    } finally { if (pending.current === controller) pending.current = null; }
  }
  function refresh() {
    pending.current?.abort();
    setState({ ...loading, loadingMore: false, moreError: null }); setAttempt(value => value + 1);
  }
  return { ...(loadedBy?.load === load ? state : { ...loading, loadingMore: false, moreError: null }), refresh, more };
}
