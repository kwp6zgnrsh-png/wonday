import { useEffect, useMemo, useRef, useState } from "react";
import { FarmEmployerJobError, getEmployerPostings } from "../api/farmEmployerJobApi";
import type { EmployerPostings } from "../api/farmEmployerJobApi";

export function useFarmEmployerJobs(memberId: number | null, contextKey: string) {
  const [attempt, setAttempt] = useState(0);
  const owner = useMemo(() => ({ memberId, contextKey, attempt }), [memberId, contextKey, attempt]);
  const hidden = useRef(false);
  const [state, setState] = useState<{ owner: typeof owner; data: EmployerPostings | null; error: FarmEmployerJobError | null } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    const hide = () => { hidden.current = true; controller.abort(); };
    const restore = (event: PageTransitionEvent) => { if (event.persisted) { hidden.current = false; controller.abort(); setAttempt(x => x + 1); } };
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", restore);
    if (owner.memberId !== null && !hidden.current) void getEmployerPostings(owner.memberId, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ owner, data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ owner, data: null, error: error instanceof FarmEmployerJobError ? error : new FarmEmployerJobError() });
    });
    return () => { controller.abort(); window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", restore); };
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  return { data: visible?.data ?? null, error: visible?.error ?? null, loading: memberId !== null && visible === null,
    refresh: () => { if (!hidden.current) setAttempt(x => x + 1); } };
}
export type FarmEmployerJobsQuery = ReturnType<typeof useFarmEmployerJobs>;
