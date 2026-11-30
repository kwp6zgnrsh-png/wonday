import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { applyFarmJob, createFarmApplyKey, FarmApplyError } from "./farmApplyApi";
import type { FarmApplyRequest, FarmApplyResult, FarmApplySchedule } from "./farmApplyApi";

type Owner = { memberId: number; postingId: number };
type Phase = "idle" | "submitting" | "success" | "rejected" | "uncertain";
type State = { owner: Owner; phase: Phase; result: FarmApplyResult | null; error: FarmApplyError | null };
type Task = {
  owner: Owner; controller: AbortController | null; phase: Phase;
  snapshot: FarmApplyRequest | null; result: FarmApplyResult | null;
};

export function useFarmApplication(memberId: number, postingId: number) {
  const owner = useMemo(() => ({ memberId, postingId }), [memberId, postingId]);
  const [state, setState] = useState<State | null>(null);
  const task = useRef<Task | null>(null);
  useEffect(() => {
    const current: Task = { owner, controller: null, phase: "idle", snapshot: null, result: null };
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
    setState({ owner, phase: "submitting", result: current.result, error: null });
    try {
      const result = await applyFarmJob(owner.memberId, snapshot, controller.signal);
      if (controller.signal.aborted || task.current !== current) return null;
      current.phase = "success";
      current.result = result;
      setState({ owner, phase: "success", result, error: null });
      return result;
    } catch (error) {
      if (!controller.signal.aborted && task.current === current) {
        const failure = error instanceof FarmApplyError ? error :
          new FarmApplyError("지원 접수 여부를 확인하지 못했어요. 같은 요청으로 접수를 확인해 주세요.", null, null, true);
        // 이미 성공을 확인한 접수는 재조회가 실패해도 성공 사실을 지우지 않는다.
        current.phase = current.result ? "success" : failure.outcomeUnknown ? "uncertain" : "rejected";
        setState({ owner, phase: current.phase, result: current.result, error: failure });
      }
      return null;
    } finally {
      if (current.controller === controller) current.controller = null;
    }
  }
  async function submit(schedules: readonly FarmApplySchedule[]) {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || !["idle", "success"].includes(current.phase)) return null;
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
      setState({ owner, phase: "rejected", result: null, error: failure });
      return null;
    }
  }
  async function retry() {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || !current.snapshot ||
        !["uncertain", "success"].includes(current.phase)) return null;
    // 새 키·새 조건을 만들지 않고 최초 선택과 버전 그대로 보낸다.
    return send(current, current.snapshot);
  }
  const reset = useCallback(() => {
    const current = task.current;
    if (!current || current.owner !== owner || current.controller || current.phase === "uncertain") return;
    current.snapshot = null;
    current.result = null;
    current.phase = "idle";
    setState({ owner, phase: "idle", result: null, error: null });
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  return { phase: visible?.phase ?? "idle", result: visible?.result ?? null, error: visible?.error ?? null, submit, retry, reset };
}
