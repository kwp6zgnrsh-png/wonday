import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { FarmAuthError } from "../api/farmAuthApi";
import { cancelFarmWork, FarmWorkCancellationError, prepareWorkCancellation, requireCancellationEmployer } from "../api/farmWorkCancellationApi";
import type { WorkCancellationReceipt, WorkCancellationRequest } from "../api/farmWorkCancellationApi";

type Entry = {
  memberId: number; request: WorkCancellationRequest;
  phase: "submitting" | "uncertain" | "success" | "rejected";
  result: WorkCancellationReceipt | null; error: FarmWorkCancellationError | null;
  unresolved: boolean; sessionBlocked: boolean;
};
type Task = { key: string; controller: AbortController; sent: boolean; entry: Entry };
export const workCancellationKey = (memberId: number, assignmentId: number) => memberId + ":" + assignmentId;

export function useFarmWorkCancellation(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), pending = useRef<Task | null>(null), hidden = useRef(false);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmWorkCancellationError | null } | null>(null);
  const publish = useCallback((key: string, entry: Entry) => {
    ledger.current = { ...ledger.current, [key]: entry }; setEntries(ledger.current);
  }, []);
  const cancel = useCallback((key?: string) => {
    const task = pending.current; if (!task || key && task.key !== key) return;
    task.controller.abort(); pending.current = null;
    const unresolved = !task.entry.result && (task.entry.unresolved || task.sent);
    publish(task.key, { ...task.entry, unresolved, phase: task.entry.result ? "success" : unresolved ? "uncertain" : "rejected",
      error: new FarmWorkCancellationError(unresolved ? "취소가 처리됐을 수 있어요. 같은 사유·설명으로 결과를 확인해 주세요." : "취소 요청 전처리가 중단됐어요. 최신 상세에서 확인창을 다시 열어 주세요.", null, null, unresolved) });
  }, [publish]);

  useEffect(() => {
    let live = true, restore: AbortController | null = null;
    const block = () => setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; restore?.abort(); cancel(); block(); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden") return;
      restore?.abort(); const controller = new AbortController(); restore = controller; block();
      void requireCancellationEmployer(owner.memberId, controller.signal).then(() => {
        if (!live || controller.signal.aborted) return;
        // 같은 고용주임을 확인한 뒤에만 과거 결과를 다시 노출한다. 요청과 미확정은 유지한다.
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) => [key,
          entry.memberId === owner.memberId ? { ...entry, sessionBlocked: false } : entry]));
        setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
      }).catch(error => {
        if (!live || controller.signal.aborted) return;
        const failure = error instanceof FarmWorkCancellationError ? error : new FarmWorkCancellationError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
      });
    };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", hide); window.addEventListener("focus", show);
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show);
    document.addEventListener("visibilitychange", visibility);
    hidden.current = document.visibilityState === "hidden"; show();
    return () => {
      live = false; restore?.abort(); cancel();
      window.removeEventListener("blur", hide); window.removeEventListener("focus", show);
      window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [owner, cancel]);

  const ready = memberId !== null && view?.owner === owner && !view.blocked;
  async function send(input: WorkCancellationRequest, retry: boolean) {
    if (memberId === null || !ready || hidden.current || document.visibilityState === "hidden" || pending.current) return null;
    const key = workCancellationKey(memberId, input.assignmentId), previous = ledger.current[key];
    if (retry ? !previous || !previous.unresolved && !previous.result : previous?.unresolved || previous?.result || previous?.sessionBlocked) return null;
    const request = retry && previous ? previous.request : prepareWorkCancellation(input);
    const entry: Entry = { memberId, request, phase: "submitting", result: previous?.result ?? null, error: null,
      unresolved: previous?.unresolved ?? false, sessionBlocked: previous?.sessionBlocked ?? false };
    const task: Task = { key, entry, sent: false, controller: new AbortController() };
    pending.current = task; publish(key, entry);
    try {
      const result = await cancelFarmWork(memberId, request, task.controller.signal, () => { task.sent = true; });
      if (pending.current !== task || task.controller.signal.aborted) return null;
      publish(key, { ...entry, phase: "success", result, error: null, unresolved: false, sessionBlocked: false });
      return result;
    } catch (error) {
      if (pending.current === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmWorkCancellationError ? error : new FarmWorkCancellationError("취소 결과를 확인하지 못했어요.", null, null, task.sent);
        // 이 코드들은 저장된 근무·변경을 잠가 확인한 결과다. CSRF·권한·무결성 오류와 구분한다.
        const resolved = failure.requestSent && failure.status === 409 && !failure.outcomeUnknown && !failure.sessionChanged &&
          ["CANCELLATION_REASON_CONFLICT", "WORK_ALREADY_STARTED", "WORK_ALREADY_EARLY_ENDED", "WORK_ALREADY_COMPLETED"].includes(failure.code ?? "");
        const unresolved = !entry.result && !resolved && (entry.unresolved || failure.outcomeUnknown);
        publish(key, { ...entry, phase: entry.result ? "success" : unresolved ? "uncertain" : "rejected", error: failure, unresolved,
          sessionBlocked: entry.sessionBlocked || failure.sessionChanged });
        if (failure.sessionChanged) { hidden.current = true; setView({ owner, blocked: true, error: failure }); }
      }
      return null;
    } finally { if (pending.current === task) pending.current = null; }
  }
  const states: Record<string, Entry> = ready ? Object.fromEntries(Object.entries(entries).filter(([, entry]) => entry.memberId === memberId)
    .map(([key, entry]) => [key, entry.sessionBlocked ? { ...entry, result: null } : entry])) : {};
  return {
    states, ready, sessionError: view?.owner === owner ? view.error : null,
    busy: Object.values(entries).some(entry => entry.memberId === memberId && entry.phase === "submitting"), cancel,
    blockSession: (error: FarmWorkCancellationError) => { cancel(); hidden.current = true; setView({ owner, blocked: true, error }); },
    submit: (request: WorkCancellationRequest) => send(request, false),
    retry: (assignmentId: number) => {
      if (memberId === null) return Promise.resolve(null);
      const entry = ledger.current[workCancellationKey(memberId, assignmentId)];
      return entry ? send(entry.request, true) : Promise.resolve(null);
    },
  };
}
export type FarmWorkCancellation = ReturnType<typeof useFarmWorkCancellation>;
