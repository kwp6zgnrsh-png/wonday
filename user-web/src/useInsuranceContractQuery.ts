import { useEffect, useRef, useState } from "react";

type State<T> = { status: "loading"; data: null; error: null } | { status: "ready"; data: T; error: null } |
  { status: "error"; data: null; error: string };
export function useInsuranceContractQuery<T>(load: (signal: AbortSignal) => Promise<T>, onSessionExpired?: () => void) {
  const expired = useRef(onSessionExpired);
  useEffect(() => { expired.current = onSessionExpired; }, [onSessionExpired]);
  const [state, setState] = useState<State<T>>({ status: "loading", data: null, error: null });
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ status: "ready", data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) {
        if (error instanceof Error && "status" in error && error.status === 401) expired.current?.();
        setState({ status: "error", data: null, error: error instanceof Error ? error.message : "계약을 확인하지 못했어요." });
      }
      controller.abort();
    });
    return () => controller.abort();
  }, [load, attempt]);
  function refresh() { setState({ status: "loading", data: null, error: null }); setAttempt(value => value + 1); }
  return { ...state, refresh };
}
