import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { FarmAuthError } from "../api/farmAuthApi";
import { FarmEarlyEndError, prepareEarlyEnd, recordFarmEarlyEnd, requireEarlyEndEmployer } from "../api/farmEarlyEndApi";
import type { EarlyEndReceipt, EarlyEndRequest } from "../api/farmEarlyEndApi";

type Entry = { memberId: number; request: EarlyEndRequest; phase: "submitting" | "uncertain" | "success" | "rejected";
  result: EarlyEndReceipt | null; error: FarmEarlyEndError | null; unresolved: boolean; sessionBlocked: boolean };
type Task = { key: string; entry: Entry; controller: AbortController; sent: boolean };
export const earlyEndKey = (memberId: number, assignmentId: number) => memberId + ":" + assignmentId;

export function useFarmEarlyEnd(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), pending = useRef<Task | null>(null), hidden = useRef(false);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmEarlyEndError | null } | null>(null);
  const publish = useCallback((key: string, value: Entry) => { ledger.current = { ...ledger.current, [key]: value }; setEntries(ledger.current); }, []);
  const cancel = useCallback((key?: string) => {
    const task = pending.current; if (!task || key && key !== task.key) return;
    task.controller.abort(); pending.current = null;
    const unresolved = !task.entry.result && (task.entry.unresolved || task.sent);
    publish(task.key, { ...task.entry, unresolved, phase: task.entry.result ? "success" : unresolved ? "uncertain" : "rejected",
      error: new FarmEarlyEndError(unresolved ? "조기 종료가 기록됐을 수 있어요. 최초 종료 시각·사유·설명으로 결과를 확인해 주세요." : "조기 종료 요청 전처리가 중단됐어요. 최신 상세에서 확인창을 다시 열어 주세요.", null, null, unresolved) });
  }, [publish]);
  useEffect(() => {
    let live = true, restore: AbortController | null = null;
    const block = () => setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; restore?.abort(); cancel(); block(); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden") return;
      restore?.abort(); const controller = new AbortController(); restore = controller; block();
      void requireEarlyEndEmployer(owner.memberId, controller.signal).then(() => {
        if (!live || controller.signal.aborted) return;
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) => [key, entry.memberId === owner.memberId ? { ...entry, sessionBlocked: false } : entry]));
        setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
      }).catch(error => {
        if (!live || controller.signal.aborted) return;
        const failure = error instanceof FarmEarlyEndError ? error : new FarmEarlyEndError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
      });
    };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", hide); window.addEventListener("focus", show); window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show);
    document.addEventListener("visibilitychange", visibility); hidden.current = document.visibilityState === "hidden"; show();
    return () => {
      live = false; restore?.abort(); cancel(); window.removeEventListener("blur", hide); window.removeEventListener("focus", show);
      window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); document.removeEventListener("visibilitychange", visibility);
    };
  }, [owner, cancel]);
  const ready = memberId !== null && view?.owner === owner && !view.blocked;
  async function send(input: EarlyEndRequest, retry: boolean) {
    if (memberId === null || !ready || hidden.current || document.visibilityState === "hidden" || pending.current) return null;
    const key = earlyEndKey(memberId, input.assignmentId), previous = ledger.current[key];
    if (retry ? !previous || !previous.unresolved && !previous.result : previous?.unresolved || previous?.result || previous?.sessionBlocked) return null;
    const request = retry && previous ? previous.request : prepareEarlyEnd(input);
    const entry: Entry = { memberId, request, phase: "submitting", result: previous?.result ?? null, error: null, unresolved: previous?.unresolved ?? false, sessionBlocked: previous?.sessionBlocked ?? false };
    const task: Task = { key, entry, controller: new AbortController(), sent: false }; pending.current = task; publish(key, entry);
    try {
      const result = await recordFarmEarlyEnd(memberId, request, task.controller.signal, () => { task.sent = true; });
      if (pending.current !== task || task.controller.signal.aborted) return null;
      publish(key, { ...entry, phase: "success", result, error: null, unresolved: false, sessionBlocked: false }); return result;
    } catch (error) {
      if (pending.current === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmEarlyEndError ? error : new FarmEarlyEndError("조기 종료 결과를 확인하지 못했어요.", null, null, task.sent);
        // 기존 변경을 먼저 조회한 뒤에만 나오는 확정 상태와, 전처리·무결성 실패를 구분한다.
        const resolved = failure.requestSent && failure.status === 409 && !failure.outcomeUnknown && !failure.sessionChanged &&
          ["EARLY_END_CONTENT_CONFLICT", "EARLY_END_DEADLINE_PASSED", "WORK_ALREADY_CANCELLED", "WORK_ALREADY_COMPLETED"].includes(failure.code ?? "");
        const unresolved = !entry.result && !resolved && (entry.unresolved || failure.outcomeUnknown);
        publish(key, { ...entry, phase: entry.result ? "success" : unresolved ? "uncertain" : "rejected", error: failure, unresolved, sessionBlocked: entry.sessionBlocked || failure.sessionChanged });
        if (failure.sessionChanged) { hidden.current = true; setView({ owner, blocked: true, error: failure }); }
      }
      return null;
    } finally { if (pending.current === task) pending.current = null; }
  }
  const states: Record<string, Entry> = ready ? Object.fromEntries(Object.entries(entries).filter(([, entry]) => entry.memberId === memberId)
    .map(([key, entry]) => [key, entry.sessionBlocked ? { ...entry, result: null } : entry])) : {};
  return { states, ready, sessionError: view?.owner === owner ? view.error : null,
    busy: Object.values(entries).some(entry => entry.memberId === memberId && entry.phase === "submitting"), cancel,
    blockSession: (error: FarmEarlyEndError) => { cancel(); hidden.current = true; setView({ owner, blocked: true, error }); },
    submit: (request: EarlyEndRequest) => send(request, false),
    retry: (assignmentId: number) => {
      if (memberId === null) return Promise.resolve(null);
      const entry = ledger.current[earlyEndKey(memberId, assignmentId)]; return entry ? send(entry.request, true) : Promise.resolve(null);
    } };
}
export type FarmEarlyEnd = ReturnType<typeof useFarmEarlyEnd>;
