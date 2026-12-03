import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmAuthError } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";
import { cancelFarmSchedule, FarmScheduleCancellationError, prepareScheduleCancellation, requireScheduleCancelEmployer } from "../api/farmScheduleCancellationApi";
import type { ScheduleCancellationReceipt, ScheduleCancellationRequest } from "../api/farmScheduleCancellationApi";
import { sameScheduleCancellation } from "../model/farmScheduleCancellationModel";
import type { ScheduleCancellationPreview } from "../api/farmScheduleCancellationApi";

type Entry = { memberId: number; request: ScheduleCancellationRequest; phase: "submitting" | "uncertain" | "success" | "rejected";
  result: ScheduleCancellationReceipt | null; error: FarmScheduleCancellationError | null; unresolved: boolean; sessionBlocked: boolean; observedRemoved: boolean };
type Task = { key: string; entry: Entry; controller: AbortController; sent: boolean };
export const scheduleCancellationKey = (memberId: number, postingId: number, scheduleId: number) => memberId + ":" + postingId + ":" + scheduleId;

export function useFarmScheduleCancellation(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), pending = useRef<Task | null>(null);
  const hidden = useRef(false), checking = useRef<AbortController | null>(null);
  const sessionCheck = useRef<(() => void) | null>(null);
  const recheckSession = useCallback(() => { sessionCheck.current?.(); }, []);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmScheduleCancellationError | null } | null>(null);
  const publish = useCallback((key: string, entry: Entry) => {
    ledger.current = { ...ledger.current, [key]: entry }; setEntries(ledger.current);
  }, []);
  const cancel = useCallback((key?: string) => {
    const task = pending.current;
    if (!task || key && task.key !== key) return;
    pending.current = null; task.controller.abort();
    const unresolved = !task.entry.result && (task.entry.unresolved || task.sent);
    publish(task.key, { ...task.entry, unresolved, phase: task.entry.result ? "success" : unresolved ? "uncertain" : "rejected",
      error: new FarmScheduleCancellationError(task.sent ? "모집 취소 처리됐을 수 있어요. 같은 날짜로 결과를 확인해 주세요." : "모집 취소 요청 전처리가 중단됐어요. 최신 일정을 확인하고 다시 진행해 주세요.", null, null, unresolved, false, task.sent) });
  }, [publish]);
  // App 인증 훅이 실제 /me 또는 로그인으로 확인한 회원만 전달한다. 복원만으로 POST하지 않는다.
  const restoreVerifiedSession = useCallback((member: FarmSessionMember | null) => {
    if (!member || member.role !== "EMPLOYER" || member.id !== owner.memberId || document.visibilityState === "hidden") return;
    checking.current?.abort(); checking.current = null; hidden.current = false;
    ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
      [key, entry.memberId === member.id ? { ...entry, sessionBlocked: false, error: entry.error?.sessionChanged ? null : entry.error } : entry]));
    setEntries(ledger.current); setView({ owner, blocked: false, error: null });
  }, [owner]);
  const blockSession = useCallback((error: FarmScheduleCancellationError) => {
    checking.current?.abort(); checking.current = null; cancel(); hidden.current = true;
    setView({ owner, blocked: true, error });
  }, [owner, cancel]);
  useEffect(() => {
    let live = true;
    const mask = () => setView(previous => ({ owner, blocked: true,
      error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); flushSync(mask); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden") return;
      // 이미 진행 중인 확인을 기다린다. App 인증 상태를 비우거나 모집 취소 POST를 재시작하지 않는다.
      if (checking.current) return;
      const controller = new AbortController(); checking.current = controller;
      mask();
      // 세션 조회 대기 중에는 모집 취소 패널만 가린다. 다른 상세 조작은 중단하지 않는다.
      const timer = globalThis.setTimeout(() => controller.abort(), 20000);
      void requireScheduleCancelEmployer(owner.memberId, controller.signal).then(() => {
        if (!live || controller.signal.aborted || checking.current !== controller) return;
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
          [key, entry.memberId === owner.memberId ? { ...entry, sessionBlocked: false, error: entry.error?.sessionChanged ? null : entry.error } : entry]));
        setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
      }).catch(error => {
        if (!live || checking.current !== controller) return;
        const failure = error instanceof FarmScheduleCancellationError ? error : new FarmScheduleCancellationError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        if (failure.sessionChanged) cancel();
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
      }).finally(() => { globalThis.clearTimeout(timer); if (checking.current === controller) checking.current = null; });
    };
    sessionCheck.current = show;
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", hide); window.addEventListener("focus", show);
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show); document.addEventListener("visibilitychange", visibility);
    // 최초 진입은 App의 검증된 회원을 사용한다. 탭 복귀·쓰기 전후에는 세션을 다시 확인한다.
    return () => {
      live = false; checking.current?.abort(); checking.current = null; cancel();
      if (sessionCheck.current === show) sessionCheck.current = null;
      window.removeEventListener("blur", hide); window.removeEventListener("focus", show);
      window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); document.removeEventListener("visibilitychange", visibility);
    };
  }, [owner, cancel]);
  const ready = memberId !== null && (view?.owner !== owner || !view.blocked);
  async function send(input: ScheduleCancellationRequest, retry: boolean) {
    if (memberId === null || !ready || hidden.current || document.visibilityState === "hidden" || pending.current) return null;
    const key = scheduleCancellationKey(memberId, input.postingId, input.scheduleId), previous = ledger.current[key];
    if (retry ? !previous || !previous.unresolved && !previous.result : previous?.unresolved || previous?.result || previous?.sessionBlocked || previous?.observedRemoved) return null;
    const request = retry && previous ? previous.request : prepareScheduleCancellation(input);
    const entry: Entry = { memberId, request, phase: "submitting", result: previous?.result ?? null, error: null,
      unresolved: previous?.unresolved ?? false, sessionBlocked: false, observedRemoved: previous?.observedRemoved ?? false };
    const task: Task = { key, entry, controller: new AbortController(), sent: false };
    pending.current = task; publish(key, entry);
    try {
      const result = await cancelFarmSchedule(memberId, request, task.controller.signal, () => { task.sent = true; });
      if (pending.current !== task || task.controller.signal.aborted) return null;
      if (entry.result && !sameScheduleCancellation(entry.result, result)) {
        throw new FarmScheduleCancellationError("최초 모집 취소 결과와 재확인 결과가 달라요. 기존 결과를 보존했으니 최신 상세를 확인해 주세요.", 200, null, true, false, true);
      }
      publish(key, { ...entry, phase: "success", result, error: null, unresolved: false, sessionBlocked: false, observedRemoved: false }); return result;
    } catch (error) {
      if (pending.current === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmScheduleCancellationError ? error : new FarmScheduleCancellationError("모집 취소 결과를 확인하지 못했어요.", null, null, task.sent);
        // 서버는 기존 모집 취소 결과를 먼저 반환한다. 아래 확정 거절만 선행 미확정을 해제한다.
        const resolved = failure.requestSent && !failure.outcomeUnknown && !failure.sessionChanged &&
          (failure.status === 404 || failure.status === 409 && ["SCHEDULE_VERSION_CONFLICT", "SCHEDULE_ALREADY_CONFIRMED", "SCHEDULE_ALREADY_STARTED", "SCHEDULE_NOT_CANCELLABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_START_TIME_UNAVAILABLE"].includes(failure.code ?? ""));
        const unresolved = !entry.result && !resolved && (entry.unresolved || failure.outcomeUnknown);
        publish(key, { ...entry, phase: entry.result ? "success" : unresolved ? "uncertain" : "rejected",
          error: failure, unresolved, sessionBlocked: failure.sessionChanged });
        if (failure.sessionChanged) { pending.current = null; blockSession(failure); }
      }
      return null;
    } finally { if (pending.current === task) pending.current = null; }
  }
  // 성공 응답이 아닌 현재 모집 취소 상태만 확인한다. 이전 영수증과 최초 본문은 보존한다.
  function observe(preview: ScheduleCancellationPreview) {
    if (memberId === null || !ready || hidden.current || pending.current) return;
    const key = scheduleCancellationKey(memberId, preview.posting.jobPostingId, preview.schedule.workScheduleId);
    const previous = ledger.current[key];
    if (!previous) return;
    if (preview.schedule.status === "REMOVED") publish(key, { ...previous, unresolved: false, observedRemoved: true,
      phase: previous.result ? "success" : "rejected", error: null });
    // 최신 조회가 성공한 확정 거절만 정리한다. 선행 미확정·성공·최초 요청은 유지한다.
    else if (!previous.unresolved && [404, 409].includes(previous.error?.status ?? 0)) publish(key, { ...previous, error: null });
  }
  const states: Record<string, Entry> = ready ? Object.fromEntries(Object.entries(entries).filter(([, entry]) => entry.memberId === memberId)
    .map(([key, entry]) => [key, entry.sessionBlocked ? { ...entry, result: null } : entry])) : {};
  return { states, ready, sessionError: view?.owner === owner ? view.error : null,
    busy: Object.values(entries).some(entry => entry.memberId === memberId && entry.phase === "submitting"),
    cancel, blockSession, restoreVerifiedSession, recheckSession, observe,
    submit: (request: ScheduleCancellationRequest) => send(request, false),
    retry: (postingId: number, scheduleId: number) => {
      if (memberId === null) return Promise.resolve(null);
      const entry = ledger.current[scheduleCancellationKey(memberId, postingId, scheduleId)];
      return entry ? send(entry.request, true) : Promise.resolve(null);
    } };
}
export type FarmScheduleCancellation = ReturnType<typeof useFarmScheduleCancellation>;
