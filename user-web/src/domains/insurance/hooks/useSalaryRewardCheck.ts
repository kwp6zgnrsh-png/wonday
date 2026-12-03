import { useEffect, useRef, useState } from "react";
import { checkSalaryReward, SalaryRewardError } from "../api/insuranceSalaryRewardApi";
import type { SalaryRewardCheck } from "../api/insuranceSalaryRewardApi";

type State = { status: "idle" | "checking"; data: null; error: null } |
  { status: "ready"; data: SalaryRewardCheck; error: null } | { status: "error"; data: null; error: SalaryRewardError };
export function useSalaryRewardCheck(onSessionExpired?: () => void) {
  const expired = useRef(onSessionExpired);
  useEffect(() => { expired.current = onSessionExpired; }, [onSessionExpired]);
  const [state, setState] = useState<State>({ status: "idle", data: null, error: null });
  const active = useRef(false); const pending = useRef<AbortController | null>(null); const retryKey = useRef<string | null>(null);
  useEffect(() => { active.current = true; return () => { active.current = false; pending.current?.abort(); }; }, []);
  async function check() {
    if (!active.current || pending.current) return;
    const controller = new AbortController(); pending.current = controller;
    let key = retryKey.current;
    setState({ status: "checking", data: null, error: null });
    try {
      key ??= crypto.randomUUID();
      const data = await checkSalaryReward(key, controller.signal);
      if (!active.current || controller.signal.aborted) return;
      retryKey.current = null; setState({ status: "ready", data, error: null });
    } catch (error) {
      if (!active.current || controller.signal.aborted) return;
      const failure = error instanceof SalaryRewardError ? error : new SalaryRewardError("리워드 대상 여부를 확인하지 못했어요. 다시 시도해 주세요.");
      if (failure.status === 401) expired.current?.();
      // 결과가 불명확한 요청만 같은 키로 복구한다. 저장된 조회 실패(UNAVAILABLE)의 새 확인은 새 키를 쓴다.
      retryKey.current = failure.outcomeUnknown ? key : null;
      setState({ status: "error", data: null, error: failure });
    } finally { if (pending.current === controller) pending.current = null; }
  }
  return { ...state, check };
}
