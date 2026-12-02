import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { applyFarmJob, createFarmApplyKey, FarmApplyError } from "../api/farmApplyApi";
import type { FarmApplyRequest, FarmApplyResult, FarmApplySchedule } from "../api/farmApplyApi";

type Owner = { memberId: number; postingId: number };
type Phase = "idle" | "submitting" | "success" | "rejected" | "uncertain";
type State = {
  owner: Owner; phase: Phase; result: FarmApplyResult | null; error: FarmApplyError | null; sessionBlocked: boolean;
};
type Task = {
  owner: Owner; controller: AbortController | null; phase: Phase;
  snapshot: FarmApplyRequest | null; result: FarmApplyResult | null;
  unresolved: boolean; sessionBlocked: boolean;
};

export function useFarmApplication(memberId: number, postingId: number) {
  const owner = useMemo(() => ({ memberId, postingId }), [memberId, postingId]);
  const [state, setState] = useState<State | null>(null);
  const task = useRef<Task | null>(null);
  useEffect(() => {
    const current: Task = {
      owner, controller: null, phase: "idle", snapshot: null, result: null, unresolved: false, sessionBlocked: false,
    };
    task.current = current;
    return () => {
      current.controller?.abort();
      if (task.current === current) task.current = null;
    };
  }, [owner]);

  async function send(current: Task, snapshot: FarmApplyRequest) {
    if (current.controller || task.current !== current || current.owner !== owner) return null;
    const controller = new AbortController();
    current.controller = controller;
    current.snapshot = snapshot;
    current.phase = "submitting";
    setState({ owner, phase: "submitting", result: current.result, error: null, sessionBlocked: current.sessionBlocked });
    try {
      const result = await applyFarmJob(owner.memberId, snapshot, controller.signal);
      if (controller.signal.aborted || task.current !== current) return null;
      current.phase = "success";
      current.result = result;
      current.unresolved = false;
      current.sessionBlocked = false;
      setState({ owner, phase: "success", result, error: null, sessionBlocked: false });
      return result;
    } catch (error) {
      if (!controller.signal.aborted && task.current === current) {
        const failure = error instanceof FarmApplyError ? error :
          new FarmApplyError("지원 접수 여부를 확인하지 못했어요. 같은 요청으로 접수를 확인해 주세요.", null, null, true);
        // 이번 전처리 실패는 이전 POST의 접수 여부를 확정하지 않는다.
        if (current.result) current.unresolved = false;
        else if (failure.outcomeUnknown) current.unresolved = true;
        else if (failure.requestSent && !failure.sessionChanged) current.unresolved = false;
        // 계정 변경을 감지한 뒤에는 다음 호출 시작/일시적 실패만으로 표시 제한을 풀지 않는다.
        if (failure.sessionChanged) current.sessionBlocked = true;
        else if (failure.requestSent && !failure.outcomeUnknown) current.sessionBlocked = false;
        current.phase = current.result ? "success" : current.unresolved ? "uncertain" : "rejected";
        setState({
          owner, phase: current.phase, result: current.result, error: failure, sessionBlocked: current.sessionBlocked,
        });
      }
      return null;
    } finally {
      if (current.controller === controller) current.controller = null;
    }
  }
  async function submit(schedules: readonly FarmApplySchedule[]) {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || current.sessionBlocked ||
        current.unresolved || !["idle", "success"].includes(current.phase)) return null;
    try {
      const snapshot = Object.freeze({
        jobPostingId: owner.postingId, requestKey: createFarmApplyKey(),
        schedules: Object.freeze(schedules.map(row => Object.freeze({ ...row })).sort((a, b) => a.workScheduleId - b.workScheduleId)),
      });
      current.result = null;
      return await send(current, snapshot);
    } catch (error) {
      const failure = error instanceof FarmApplyError ? error : new FarmApplyError("접수 확인 정보를 만들지 못했어요. 다시 시도해 주세요.");
      current.phase = "rejected";
      setState({ owner, phase: "rejected", result: null, error: failure, sessionBlocked: current.sessionBlocked });
      return null;
    }
  }
  async function retry() {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || !current.snapshot ||
        (!current.sessionBlocked && !["uncertain", "success"].includes(current.phase))) return null;
    // 세션을 확인하며 최초 키·본문으로만 재확인한다. 다른 회원 세션이면 API가 POST 전에 차단한다.
    return send(current, current.snapshot);
  }
  const reset = useCallback(() => {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || current.unresolved || current.sessionBlocked) return;
    current.snapshot = null;
    current.result = null;
    current.phase = "idle";
    setState({ owner, phase: "idle", result: null, error: null, sessionBlocked: false });
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  return {
    phase: visible?.phase ?? "idle",
    result: visible?.sessionBlocked ? null : visible?.result ?? null,
    error: visible?.error ?? null, sessionBlocked: visible?.sessionBlocked ?? false,
    submit, retry, reset,
  };
}
