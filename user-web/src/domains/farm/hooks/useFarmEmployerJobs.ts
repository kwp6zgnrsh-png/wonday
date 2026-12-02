import { useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmEmployerJobError, getEmployerPostings } from "../api/farmEmployerJobApi";
import type { EmployerPostings } from "../api/farmEmployerJobApi";

export function useFarmEmployerJobs(memberId: number | null, contextKey: string) {
  const [attempt, setAttempt] = useState(0);
  const scope = useMemo(() => ({ memberId, contextKey }), [memberId, contextKey]);
  const owner = useMemo(() => ({ memberId, contextKey, attempt, scope }), [memberId, contextKey, attempt, scope]);
  const hidden = useRef(false);
  const [state, setState] = useState<{ owner: typeof owner; data: EmployerPostings | null; error: FarmEmployerJobError | null } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    const hide = () => { hidden.current = true; controller.abort(); flushSync(() => setState(null)); };
    const restore = (event: PageTransitionEvent) => { if (event.persisted) { hidden.current = false; controller.abort(); setAttempt(x => x + 1); } };
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", restore);
    if (owner.memberId !== null && !hidden.current) void getEmployerPostings(owner.memberId, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ owner, data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) {
        const failure = error instanceof FarmEmployerJobError ? error : new FarmEmployerJobError();
        setState(previous => ({ owner, data: !failure.sessionChanged && ![401,403].includes(failure.status ?? 0) && previous?.owner.scope === scope ? previous.data : null, error: failure }));
      }
    });
    return () => { controller.abort(); window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", restore); };
  }, [owner, scope]);
  const visible = state?.owner === owner ? state : null;
  // 같은 회원·화면의 재조회만 기존 패널을 유지한다. 다른 문맥·인증 실패·이탈은 숨긴다.
  const retained = state?.owner.scope === scope && !state.error?.sessionChanged && ![401,403].includes(state.error?.status ?? 0) ? state.data : null;
  return { data: visible?.data ?? retained, error: visible?.error ?? null, loading: memberId !== null && visible === null,
    refresh: () => { if (!hidden.current) setAttempt(x => x + 1); } };
}
export type FarmEmployerJobsQuery = ReturnType<typeof useFarmEmployerJobs>;
