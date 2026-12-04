import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { FarmAuthError } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";
import { withdrawFarmApplication, FarmWithdrawalError, prepareWithdrawal, requireWithdrawalWorker } from "../api/farmApplicationWithdrawalApi";
import type { WithdrawalReceipt, WithdrawalRequest } from "../api/farmApplicationWithdrawalApi";

type Entry = { memberId: number; request: WithdrawalRequest; phase: "submitting" | "uncertain" | "success" | "rejected";
  result: WithdrawalReceipt | null; error: FarmWithdrawalError | null; unresolved: boolean; sessionBlocked: boolean };
type Task = { key: string; entry: Entry; controller: AbortController; sent: boolean };
export const withdrawalKey = (memberId: number, applicationId: number) => `${memberId}:${applicationId}`;

export function useFarmApplicationWithdrawal(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), pending = useRef<Task | null>(null);
  const hidden = useRef(false), checking = useRef<AbortController | null>(null);
  const sessionCheck = useRef<(() => void) | null>(null);
  const recheckSession = useCallback(() => { sessionCheck.current?.(); }, []);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmWithdrawalError | null } | null>(null);
  const publish = useCallback((key: string, entry: Entry) => {
    ledger.current = { ...ledger.current, [key]: entry }; setEntries(ledger.current);
  }, []);
  const cancel = useCallback((key?: string) => {
    const task = pending.current;
    if (!task || key && task.key !== key) return;
    pending.current = null; task.controller.abort();
    const unresolved = !task.entry.result && (task.entry.unresolved || task.sent);
    publish(task.key, { ...task.entry, unresolved, phase: task.entry.result ? "success" : unresolved ? "uncertain" : "rejected",
      error: new FarmWithdrawalError(task.sent ? "지원 취소 처리됐을 수 있어요. 같은 지원으로 결과를 확인해 주세요." : "지원 취소 요청 전처리가 중단됐어요. 최신 지원 상태를 확인하고 다시 진행해 주세요.", null, null, unresolved, false, task.sent) });
  }, [publish]);
  // App 인증 훅이 실제 /me 또는 로그인으로 확인한 회원만 전달한다. 복원만으로 POST하지 않는다.
  const restoreVerifiedSession = useCallback((member: FarmSessionMember | null) => {
    if (!member || member.role !== "WORKER" || member.id !== owner.memberId || document.visibilityState === "hidden") return;
    checking.current?.abort(); checking.current = null; hidden.current = false;
    ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
      [key, entry.memberId === member.id ? { ...entry, sessionBlocked: false, error: entry.error?.sessionChanged ? null : entry.error } : entry]));
    setEntries(ledger.current); setView({ owner, blocked: false, error: null });
  }, [owner]);
  const blockSession = useCallback((error: FarmWithdrawalError) => {
    checking.current?.abort(); checking.current = null; cancel(); hidden.current = true;
    setView({ owner, blocked: true, error });
  }, [owner, cancel]);
  useEffect(() => {
    let live = true;
    const mask = () => setView(previous => ({ owner, blocked: true,
      error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); mask(); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden") return;
      // 이미 진행 중인 확인을 기다린다. App 인증 상태를 비우거나 지원 취소 POST를 재시작하지 않는다.
      if (checking.current) return;
      const controller = new AbortController(); checking.current = controller;
      mask();
      // 세션 조회 대기 중에는 지원 취소 패널만 가린다. 다른 상세 조작은 중단하지 않는다.
      const timer = globalThis.setTimeout(() => controller.abort(), 20000);
      void requireWithdrawalWorker(owner.memberId, controller.signal).then(() => {
        if (!live || controller.signal.aborted || checking.current !== controller) return;
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
          [key, entry.memberId === owner.memberId ? { ...entry, sessionBlocked: false, error: entry.error?.sessionChanged ? null : entry.error } : entry]));
        setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
      }).catch(error => {
        if (!live || checking.current !== controller) return;
        const failure = error instanceof FarmWithdrawalError ? error : new FarmWithdrawalError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        if (failure.sessionChanged) cancel();
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
      }).finally(() => { globalThis.clearTimeout(timer); if (checking.current === controller) checking.current = null; });
    };
    sessionCheck.current = show;
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", mask); window.addEventListener("focus", show);
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show); document.addEventListener("visibilitychange", visibility);
    // 최초 진입은 App의 검증된 회원을 사용한다. 탭 복귀·쓰기 전후에는 세션을 다시 확인한다.
    return () => {
      live = false; checking.current?.abort(); checking.current = null; cancel();
      if (sessionCheck.current === show) sessionCheck.current = null;
      window.removeEventListener("blur", mask); window.removeEventListener("focus", show);
      window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); document.removeEventListener("visibilitychange", visibility);
    };
  }, [owner, cancel]);
  const ready = memberId !== null && (view?.owner !== owner || !view.blocked);
  async function send(input: WithdrawalRequest, retry: boolean) {
    if (memberId === null || !ready || hidden.current || document.visibilityState === "hidden" || pending.current) return null;
    const key = withdrawalKey(memberId, input.applicationId), previous = ledger.current[key];
    if (retry ? !previous || !previous.unresolved && !previous.result : previous?.unresolved || previous?.result || previous?.sessionBlocked) return null;
    const request = retry && previous ? previous.request : prepareWithdrawal(input);
    const entry: Entry = { memberId, request, phase: "submitting", result: previous?.result ?? null, error: null,
      unresolved: previous?.unresolved ?? false, sessionBlocked: false };
    const task: Task = { key, entry, controller: new AbortController(), sent: false };
    pending.current = task; publish(key, entry);
    try {
      const result = await withdrawFarmApplication(memberId, request, task.controller.signal, () => { task.sent = true; });
      if (pending.current !== task || task.controller.signal.aborted) return null;
      if (entry.result && entry.result.withdrawnAt !== result.withdrawnAt) {
        throw new FarmWithdrawalError("최초 지원 취소 시각과 재확인 결과가 달라요. 기존 결과를 보존했으니 최신 상세를 확인해 주세요.", 200, null, true, false, true);
      }
      publish(key, { ...entry, phase: "success", result, error: null, unresolved: false, sessionBlocked: false }); return result;
    } catch (error) {
      if (pending.current === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmWithdrawalError ? error : new FarmWithdrawalError("지원 취소 결과를 확인하지 못했어요.", null, null, task.sent);
        // 서버는 기존 지원 취소 결과를 먼저 반환한다. 아래 확정 거절만 선행 미확정을 해제한다.
        const resolved = failure.requestSent && !failure.outcomeUnknown && !failure.sessionChanged &&
          (failure.status === 404 || failure.status === 409 && ["APPLICATION_ALREADY_SELECTED", "APPLICATION_NOT_CURRENT", "APPLICATION_NOT_PENDING", "SCHEDULE_REMOVED", "SCHEDULE_STARTED", "WORK_TERMS_UNAVAILABLE"].includes(failure.code ?? ""));
        const unresolved = !entry.result && !resolved && (entry.unresolved || failure.outcomeUnknown);
        publish(key, { ...entry, phase: entry.result ? "success" : unresolved ? "uncertain" : "rejected",
          error: failure, unresolved, sessionBlocked: failure.sessionChanged });
        if (failure.sessionChanged) { pending.current = null; blockSession(failure); }
      }
      return null;
    } finally { if (pending.current === task) pending.current = null; }
  }
  // 저장된 영수증을 GET으로 확인한 경우에만 성공을 복원한다.
  function acceptReceipt(request: WithdrawalRequest, result: WithdrawalReceipt) {
    if (!ready || memberId === null || pending.current) return;
    const key = withdrawalKey(memberId, request.applicationId), previous = ledger.current[key];
    if (previous?.result && previous.result.withdrawnAt !== result.withdrawnAt) return;
    publish(key, { memberId, request: prepareWithdrawal(request), phase: "success", result,
      error: null, unresolved: false, sessionBlocked: false });
  }
  const states: Record<string, Entry> = ready ? Object.fromEntries(Object.entries(entries).filter(([, entry]) => entry.memberId === memberId)
    .map(([key, entry]) => [key, entry.sessionBlocked ? { ...entry, result: null } : entry])) : {};
  return { states, ready, sessionError: view?.owner === owner ? view.error : null,
    busy: Object.values(entries).some(entry => entry.memberId === memberId && entry.phase === "submitting"),
    cancel, blockSession, restoreVerifiedSession, recheckSession, acceptReceipt,
    submit: (request: WithdrawalRequest) => send(request, false),
    retry: (applicationId: number) => {
      if (memberId === null) return Promise.resolve(null);
      const entry = ledger.current[withdrawalKey(memberId, applicationId)];
      return entry ? send(entry.request, true) : Promise.resolve(null);
    } };
}
export type FarmApplicationWithdrawal = ReturnType<typeof useFarmApplicationWithdrawal>;
