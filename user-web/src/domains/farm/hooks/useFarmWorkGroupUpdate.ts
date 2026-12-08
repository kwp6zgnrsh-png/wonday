import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmAuthError } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";
import { FarmWorkGroupError, getWorkGroupPosting, requireWorkGroupEmployer, updateWorkGroup } from "../api/farmWorkGroupUpdateApi";
import { prepareWorkGroup, sameWorkGroupVersions, validWorkGroup, workGroupBlocked } from "../model/farmWorkGroupUpdateModel";
import type { WorkGroupBody, WorkGroupResult, WorkGroupSnapshot } from "../model/farmWorkGroupUpdateModel";

type Entry = { current: WorkGroupSnapshot | null; lastSuccess: WorkGroupResult | null; request: WorkGroupBody | null;
  requestBase: WorkGroupSnapshot | null; draft: string | null; loading: boolean; saving: boolean;
  unresolved: boolean; needsComparison: boolean; error: FarmWorkGroupError | null; notice: string | null };
const empty = (): Entry => ({ current: null, lastSuccess: null, request: null, requestBase: null, draft: null,
  loading: false, saving: false, unresolved: false, needsComparison: false, error: null, notice: null });
type Task = { key: string; controller: AbortController; sent: boolean };
export const workGroupUpdateKey = (memberId: number, postingId: number) => memberId + ":" + postingId;
export function useFarmWorkGroupUpdate(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), tasks = useRef(new Map<string, Task>());
  const hidden = useRef(false), checking = useRef<AbortController | null>(null), sessionCheck = useRef<(() => void) | null>(null);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmWorkGroupError | null } | null>(null);
  const publish = useCallback((key: string, entry: Entry) => { ledger.current = { ...ledger.current, [key]: entry }; setEntries(ledger.current); }, []);
  const cancel = useCallback((key?: string) => {
    for (const [id, task] of tasks.current) {
      if (key && id !== key) continue;
      tasks.current.delete(id); task.controller.abort(); const entry = ledger.current[id] ?? empty();
      publish(id, { ...entry, loading: false, saving: false, unresolved: entry.unresolved || task.sent,
        notice: task.sent ? "작업군이 저장됐을 수 있어요. 최신 공고로 결과를 확인해 주세요." : entry.notice });
    }
  }, [publish]);
  const restoreVerifiedSession = useCallback((member: FarmSessionMember | null) => {
    if (!member || member.id !== owner.memberId || member.role !== "EMPLOYER" || document.visibilityState === "hidden") return;
    checking.current?.abort(); checking.current = null; hidden.current = false;
    ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
      [key, key.startsWith(member.id + ":") && entry.error?.sessionChanged ? { ...entry, error: null } : entry]));
    setEntries(ledger.current); setView({ owner, blocked: false, error: null });
  }, [owner]);
  const blockSession = useCallback((error: FarmWorkGroupError) => {
    checking.current?.abort(); checking.current = null; hidden.current = true; cancel(); setView({ owner, blocked: true, error });
  }, [owner, cancel]);
  const cancelRead = useCallback((postingId: number) => {
    if (memberId === null) return;
    const key = workGroupUpdateKey(memberId, postingId);
    if (ledger.current[key]?.loading && !ledger.current[key]?.saving) cancel(key);
  }, [memberId, cancel]);
  const recheckSession = useCallback(() => { sessionCheck.current?.(); }, []);
  useEffect(() => {
    let live = true;
    const mask = () => setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); flushSync(mask); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden" || checking.current) return;
      const controller = new AbortController(); checking.current = controller; mask();
      const timer = globalThis.setTimeout(() => controller.abort(), 20000);
      void requireWorkGroupEmployer(owner.memberId, controller.signal).then(() => {
        if (!live || controller.signal.aborted || checking.current !== controller) return;
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
          [key, key.startsWith(owner.memberId + ":") && entry.error?.sessionChanged ? { ...entry, error: null } : entry]));
        setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
      }).catch(error => {
        if (!live || checking.current !== controller) return;
        const failure = error instanceof FarmWorkGroupError ? error : new FarmWorkGroupError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        if (failure.sessionChanged) cancel();
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
      }).finally(() => { globalThis.clearTimeout(timer); if (checking.current === controller) checking.current = null; });
    };
    sessionCheck.current = show;
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide); window.addEventListener("focus", show);
    window.addEventListener("pageshow", show); document.addEventListener("visibilitychange", visibility);
    return () => {
      live = false; checking.current?.abort(); checking.current = null; cancel();
      if (sessionCheck.current === show) sessionCheck.current = null;
      window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide); window.removeEventListener("focus", show);
      window.removeEventListener("pageshow", show); document.removeEventListener("visibilitychange", visibility);
    };
  }, [owner, cancel]);
  const ready = memberId !== null && (view?.owner !== owner || !view.blocked);
  const writable = () => memberId !== null && ready && !hidden.current && document.visibilityState !== "hidden";
  async function load(postingId: number) {
    if (!writable() || memberId === null) return null;
    const key = workGroupUpdateKey(memberId, postingId), before = ledger.current[key] ?? empty();
    if (tasks.current.has(key)) return null;
    const task: Task = { key, controller: new AbortController(), sent: false };
    tasks.current.set(key, task); publish(key, { ...before, loading: true, error: null });
    try {
      const current = await getWorkGroupPosting(memberId, postingId, task.controller.signal);
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      const reflected = !!(before.unresolved && before.request && current.posting.workGroupId === before.request.workGroupId &&
        before.request.expectedSchedules.every(row => current.posting.schedules.some(now => now.workScheduleId === row.workScheduleId && now.termsVersion >= row.termsVersion)));
      const moved = !!(before.unresolved && before.requestBase && !sameWorkGroupVersions(current, before.requestBase) &&
        current.posting.schedules.every(row => {
          const old = before.requestBase!.posting.schedules.find(item => item.workScheduleId === row.workScheduleId);
          return !old || row.termsVersion >= old.termsVersion;
        }));
      publish(key, { ...before, current, loading: false, error: null, needsComparison: false,
        unresolved: before.unresolved && !reflected && !moved, draft: reflected ? null : before.draft,
        notice: reflected ? "현재 작업군에 선택한 내용이 반영되어 있어요. 최초 요청의 성공 여부와 별도로 최신 저장값을 확인했어요."
          : moved ? "공고의 일정·조건이 변경됐어요. 보관한 선택값과 비교한 뒤 다시 확인해 주세요." : null });
      return current;
    } catch (error) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmWorkGroupError ? error : new FarmWorkGroupError("최신 공고를 확인하지 못했어요.");
        publish(key, { ...before, loading: false, needsComparison: true, error: failure });
        if (failure.sessionChanged) { tasks.current.delete(key); blockSession(failure); }
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  function rememberDraft(postingId: number, value: string) {
    if (!writable() || memberId === null || value !== "" && !validWorkGroup(value)) return;
    const key = workGroupUpdateKey(memberId, postingId), before = ledger.current[key] ?? empty();
    if (!before.saving && !before.unresolved) publish(key, { ...before, draft: value });
  }
  async function save(postingId: number, group: string, retry = false) {
    if (!writable() || memberId === null) return null;
    const key = workGroupUpdateKey(memberId, postingId), before = ledger.current[key] ?? empty();
    if (tasks.current.has(key) || !before.current || (retry ? !before.unresolved || !before.request || !before.requestBase : before.unresolved || before.needsComparison)) return null;
    const base = retry ? before.requestBase! : before.current;
    if (!retry && workGroupBlocked(base)) return null;
    let request: WorkGroupBody;
    try { request = retry ? before.request! : prepareWorkGroup(base, group); }
    catch (error) { publish(key, { ...before, error: new FarmWorkGroupError(error instanceof Error ? error.message : "작업군을 확인해 주세요.", 400) }); return null; }
    const saving: Entry = { ...before, request, requestBase: base, draft: request.workGroupId, saving: true, error: null, notice: null };
    const task: Task = { key, controller: new AbortController(), sent: false }; tasks.current.set(key, task); publish(key, saving);
    try {
      const result = await updateWorkGroup(memberId, base, request, task.controller.signal, () => { task.sent = true; });
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      const current: WorkGroupSnapshot = { ...base, posting: { ...base.posting, workGroupId: result.workGroupId,
        schedules: base.posting.schedules.map(row => ({ ...row, termsVersion: result.schedules.find(item => item.workScheduleId === row.workScheduleId)!.termsVersion })) } };
      publish(key, { ...saving, current, lastSuccess: result, draft: null, saving: false, unresolved: false, needsComparison: false,
        notice: result.changed ? "작업군을 변경했어요. 기존 지원자는 최신 조건을 다시 확인해야 해요." : "이미 같은 작업군으로 반영되어 있어요." });
      return result;
    } catch (error) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmWorkGroupError ? error : new FarmWorkGroupError("작업군 저장 결과를 확인하지 못했어요.", null, null, task.sent);
        const resolved = failure.requestSent && !failure.outcomeUnknown && !failure.sessionChanged &&
          (failure.status === 404 || failure.status === 409 && ["SCHEDULE_VERSION_CONFLICT", "JOB_POSTING_ALREADY_CONFIRMED", "WORK_ALREADY_STARTED",
            "WORK_GROUP_NOT_EDITABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_VERSION_EXHAUSTED"].includes(failure.code ?? ""));
        publish(key, { ...saving, saving: false, unresolved: failure.outcomeUnknown || before.unresolved && !resolved,
          needsComparison: before.needsComparison || resolved || failure.status === 409 || failure.status === 403 || failure.status === 401, error: failure });
        if (failure.sessionChanged) { tasks.current.delete(key); blockSession(failure); }
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  function discardDraft(postingId:number){
    if(memberId===null||!writable())return false;
    const key=workGroupUpdateKey(memberId,postingId),before=ledger.current[key];
    if(before?.saving||before?.unresolved)return false;
    if(before)publish(key,{...before,draft:null});return true;
  }
  const states = ready ? Object.fromEntries(Object.entries(entries).filter(([key]) => key.startsWith(memberId + ":"))) : {};
  return { states, ready, load, save, discardDraft, cancel, cancelRead, rememberDraft, restoreVerifiedSession, blockSession, recheckSession,
    sessionError: view?.owner === owner ? view.error : null,
    busy: Object.entries(entries).some(([key, entry]) => key.startsWith(memberId + ":") && entry.saving),
    draftFor: (postingId: number) => memberId !== null && writable() ? ledger.current[workGroupUpdateKey(memberId, postingId)]?.draft ?? null : null };
}
export type FarmWorkGroupUpdate = ReturnType<typeof useFarmWorkGroupUpdate>;
