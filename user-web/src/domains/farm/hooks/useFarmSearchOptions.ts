import { useEffect, useMemo, useState } from "react";
import { getJobSearchOptions, FarmJobSearchError } from "../api/farmJobSearchApi";
import type { SearchOptions } from "../api/farmJobSearchApi";
export function useFarmSearchOptions(memberId: number, enabled = true) {
  const [attempt, setAttempt] = useState(0), owner = useMemo(() => ({ memberId, attempt, enabled }), [memberId, attempt, enabled]);
  const [state, setState] = useState<{ owner: typeof owner; data: SearchOptions | null; error: FarmJobSearchError | null } | null>(null);
  useEffect(() => {
    if (!enabled) return;
    const c = new AbortController();
    void getJobSearchOptions(memberId, c.signal).then(data => { if (!c.signal.aborted) setState({ owner, data, error: null }); })
      .catch(e => { if (!c.signal.aborted) setState({ owner, data: null, error: e instanceof FarmJobSearchError ? e : new FarmJobSearchError("검색 선택지를 확인하지 못했어요.") }); });
    return () => c.abort();
  }, [owner, memberId, enabled]);
  const visible = state?.owner === owner ? state : null;
  return { data: visible?.data ?? null, error: visible?.error ?? null, loading: enabled && visible === null, retry: () => setAttempt(n => n + 1) };
}
