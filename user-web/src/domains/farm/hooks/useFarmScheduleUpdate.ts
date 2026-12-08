import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmAuthError } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";
import { FarmScheduleUpdateError, getScheduleForUpdate, requireScheduleEmployer, updateFarmSchedule } from "../api/farmScheduleUpdateApi";
import { prepareScheduleUpdate, sameSchedule, scheduleDraft, scheduleEditBlocked } from "../model/farmScheduleUpdateModel";
import type { ScheduleSnapshot, ScheduleUpdateBody, ScheduleUpdateResult } from "../model/farmScheduleUpdateModel";

type Entry = { current: ScheduleSnapshot | null; lastSuccess: ScheduleUpdateResult | null; request: ScheduleUpdateBody | null;
  requestBase: ScheduleSnapshot | null; draft: ScheduleUpdateBody | null; loading: boolean; saving: boolean;
  unresolved: boolean; duplicateRejected: boolean; needsComparison: boolean; error: FarmScheduleUpdateError | null; notice: string | null };
const empty = (): Entry => ({ current: null, lastSuccess: null, request: null, requestBase: null, draft: null,
  loading: false, saving: false, unresolved: false, duplicateRejected: false, needsComparison: false, error: null, notice: null });
type Task = { key: string; controller: AbortController; sent: boolean };
export const scheduleUpdateKey = (memberId: number, postingId: number, scheduleId: number) => `${memberId}:${postingId}:${scheduleId}`;
export function useFarmScheduleUpdate(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const ledger = useRef<Record<string, Entry>>({}), tasks = useRef(new Map<string, Task>()), hidden = useRef(false);
  const checking = useRef<AbortController | null>(null);
  const [entries, setEntries] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmScheduleUpdateError | null } | null>(null);
  const publish = useCallback((key: string, entry: Entry) => { ledger.current = { ...ledger.current, [key]: entry }; setEntries(ledger.current); }, []);
  const cancel = useCallback((key?: string) => {
    for (const [id, task] of tasks.current) {
      if (key && id !== key) continue;
      tasks.current.delete(id); task.controller.abort(); const entry = ledger.current[id] ?? empty();
      publish(id, { ...entry, saving: false, loading: false, unresolved: entry.unresolved || task.sent,
        notice: task.sent ? "수정 요청이 저장됐을 수 있어요. 최신 일정으로 반영 여부를 확인해 주세요." : entry.notice });
    }
  }, [publish]);
  const restoreVerifiedSession = useCallback((member: FarmSessionMember | null) => {
    if (!member || member.id !== owner.memberId || member.role !== "EMPLOYER" || document.visibilityState === "hidden") return;
    checking.current?.abort(); checking.current = null; hidden.current = false;
    ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
      [key, key.startsWith(`${member.id}:`) && entry.error?.sessionChanged ? { ...entry, error: null } : entry]));
    setEntries(ledger.current);
    setView({ owner, blocked: false, error: null });
  }, [owner]);
  const blockSession = useCallback((error: FarmScheduleUpdateError) => {
    checking.current?.abort(); checking.current = null; hidden.current = true; cancel(); setView({ owner, blocked: true, error });
  }, [owner, cancel]);
  useEffect(() => {
    let live = true;
    const mask = () => setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : null }));
    const hide = () => { hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); flushSync(mask); };
    const show = () => {
      if (owner.memberId === null || document.visibilityState === "hidden") return;
      checking.current?.abort(); const controller = new AbortController(); checking.current = controller; mask();
      const timer = globalThis.setTimeout(() => controller.abort(), 20000);
      void requireScheduleEmployer(owner.memberId, controller.signal).then(() => {
        if (live && !controller.signal.aborted && checking.current === controller) {
          ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) =>
            [key, key.startsWith(`${owner.memberId}:`) && entry.error?.sessionChanged ? { ...entry, error: null } : entry]));
          setEntries(ledger.current); hidden.current = false; setView({ owner, blocked: false, error: null });
        }
      }).catch(error => {
        if (!live || checking.current !== controller) return;
        const failure = error instanceof FarmScheduleUpdateError ? error : new FarmScheduleUpdateError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",
          error instanceof FarmAuthError ? error.status : null, null, null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
        hidden.current = true;
        setView(previous => ({ owner, blocked: true, error: previous?.owner === owner && previous.error?.sessionChanged ? previous.error : failure }));
        if (failure.sessionChanged) cancel();
      }).finally(() => { globalThis.clearTimeout(timer); if (checking.current === controller) checking.current = null; });
    };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else show(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide); window.addEventListener("focus", show); window.addEventListener("pageshow", show);
    document.addEventListener("visibilitychange", visibility);
    return () => { live = false; checking.current?.abort(); checking.current = null; cancel();
      window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide); window.removeEventListener("focus", show); window.removeEventListener("pageshow", show);
      document.removeEventListener("visibilitychange", visibility); };
  }, [owner, cancel]);
  const ready = memberId !== null && (view?.owner !== owner || !view.blocked);
  const writable = () => memberId !== null && ready && !hidden.current && document.visibilityState !== "hidden";
  async function load(postingId: number, scheduleId: number) {
    if (!writable() || memberId === null) return null;
    const key = scheduleUpdateKey(memberId, postingId, scheduleId); if (tasks.current.has(key)) return null;
    const before = ledger.current[key] ?? empty(), task: Task = { key, controller: new AbortController(), sent: false };
    tasks.current.set(key, task); publish(key, { ...before, loading: true, error: null });
    try {
      const current = await getScheduleForUpdate(memberId, postingId, scheduleId, task.controller.signal);
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      const reflected = !!(before.unresolved && before.request && current.schedule.termsVersion >= before.request.expectedTermsVersion && sameSchedule(current.schedule, before.request));
      const moved = !!(before.unresolved && before.request && current.schedule.termsVersion > before.request.expectedTermsVersion);
      // 중복 거절만으로 선행 미확정을 해제하지 않는다. 최신 조회가 최초 버전·기존 값을 확인해야 한다.
      // 조회 오류나 재인증으로 error가 바뀌어도 거절 근거는 별도 상태로 유지한다.
      const duplicateNotSaved = !!(before.unresolved && before.duplicateRejected && before.request && before.requestBase &&
        current.schedule.termsVersion === before.request.expectedTermsVersion &&
        before.requestBase.schedule.termsVersion === before.request.expectedTermsVersion &&
        current.timeZone === before.requestBase.timeZone && sameSchedule(current.schedule, scheduleDraft(before.requestBase.schedule)));
      const resolved = reflected || moved || duplicateNotSaved;
      publish(key, { ...before, current, loading: false, error: null, needsComparison: false,
        unresolved: before.unresolved && !resolved, duplicateRejected: before.duplicateRejected && !resolved, draft: reflected ? null : before.draft,
        notice: reflected ? "현재 일정에 입력 내용이 반영되어 있어요. 최초 요청의 성공 여부와 별도로 현재 저장값을 확인했어요."
          : moved ? "최신 조건 버전이 변경됐어요. 보관한 초안과 비교한 뒤 다시 저장해 주세요."
            : duplicateNotSaved ? "중복 날짜로 저장이 거절됐고 기존 일정이 유지된 것을 확인했어요. 보관한 초안의 날짜를 고친 뒤 다시 확인해 주세요." : null });
      return current;
    } catch (error) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmScheduleUpdateError ? error : new FarmScheduleUpdateError("최신 일정을 확인하지 못했어요.");
        publish(key, { ...before, loading: false, needsComparison: true, error: failure });
        if (failure.sessionChanged) { tasks.current.delete(key); blockSession(failure); }
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  function rememberDraft(postingId: number, scheduleId: number, draft: ScheduleUpdateBody) {
    if (!writable() || memberId === null) return;
    const key = scheduleUpdateKey(memberId, postingId, scheduleId), before = ledger.current[key] ?? empty();
    if (!before.saving && !before.unresolved) publish(key, { ...before, draft: Object.freeze({ ...draft }) });
  }
  async function save(postingId: number, scheduleId: number, input: ScheduleUpdateBody, retry = false) {
    if (!writable() || memberId === null) return null;
    const key = scheduleUpdateKey(memberId, postingId, scheduleId), before = ledger.current[key] ?? empty();
    if (tasks.current.has(key) || !before.current || (retry ? !before.unresolved || !before.request || !before.requestBase : before.unresolved || before.needsComparison)) return null;
    const base = retry ? before.requestBase! : before.current;
    let request: ScheduleUpdateBody;
    try {
      request = prepareScheduleUpdate(retry ? before.request! : input, base.timeZone ?? "");
      if (!retry && (request.expectedTermsVersion !== base.schedule.termsVersion || scheduleEditBlocked(base))) return null;
    } catch (error) { publish(key, { ...before, error: new FarmScheduleUpdateError(error instanceof Error ? error.message : "입력값을 확인해 주세요.", 400) }); return null; }
    const task: Task = { key, controller: new AbortController(), sent: false }; tasks.current.set(key, task);
    // 새 전송 시도에는 과거 중복 거절의 근거를 재사용하지 않는다.
    const saving: Entry = { ...before, request, requestBase: base, draft: request, saving: true, duplicateRejected: false, error: null, notice: null }; publish(key, saving);
    try {
      const result = await updateFarmSchedule(memberId, postingId, scheduleId, base.timeZone!, request, task.controller.signal, () => { task.sent = true; });
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      const expected = request.expectedTermsVersion + (sameSchedule(base.schedule, request) ? 0 : 1);
      if (result.termsVersion !== expected) throw new FarmScheduleUpdateError("저장 결과의 조건 버전을 확인하지 못했어요. 최신 일정으로 확인해 주세요.", 200, null, null, true, false, true);
      publish(key, { ...saving, current: { ...base, schedule: { ...base.schedule, ...result } }, lastSuccess: result,
        saving: false, unresolved: false, needsComparison: false, draft: null, error: null, notice: "일정을 수정했어요. 모집 상태와 일급·정원은 유지돼요." });
      return result;
    } catch (error) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const failure = error instanceof FarmScheduleUpdateError ? error : new FarmScheduleUpdateError("저장 결과를 확인하지 못했어요.", null, null, null, task.sent);
        const duplicateRejected = failure.requestSent && !failure.outcomeUnknown && !failure.sessionChanged &&
          failure.status === 400 && failure.code === "DUPLICATE_WORK_DATE";
        const resolved = failure.requestSent && !failure.outcomeUnknown && !failure.sessionChanged && (failure.status === 404 || failure.status === 409 &&
          ["SCHEDULE_VERSION_CONFLICT", "SCHEDULE_ALREADY_CONFIRMED", "SCHEDULE_NOT_EDITABLE", "WORK_ALREADY_STARTED", "SCHEDULE_START_NOT_FUTURE", "SCHEDULE_START_TIME_UNAVAILABLE"].includes(failure.code ?? ""));
        publish(key, { ...saving, saving: false, unresolved: failure.outcomeUnknown || before.unresolved && !resolved,
          duplicateRejected,
          needsComparison: before.needsComparison || failure.status === 409 || failure.status === 403 || before.unresolved && duplicateRejected, error: failure });
        if (failure.sessionChanged) { tasks.current.delete(key); blockSession(failure); }
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  function discardDraft(key:string){
    if(!writable()||!key.startsWith(`${memberId}:`))return false;
    const before=ledger.current[key];if(before?.saving||before?.unresolved)return false;
    if(before)publish(key,{...before,draft:null});return true;
  }
  const states: Record<string, Entry> = ready ? Object.fromEntries(Object.entries(entries).filter(([key]) => key.startsWith(`${memberId}:`))) : {};
  return { states, ready, load, save, discardDraft, rememberDraft, cancel, restoreVerifiedSession, blockSession,
    sessionError: view?.owner === owner ? view.error : null,
    busy: Object.entries(entries).some(([key, entry]) => memberId !== null && key.startsWith(`${memberId}:`) && entry.saving),
    errorFor: (key: string) => ledger.current[key]?.error ?? null,
    draftFor: (key: string) => writable() && key.startsWith(`${memberId}:`) ? ledger.current[key]?.draft ?? null : null };
}
export type FarmScheduleUpdate = ReturnType<typeof useFarmScheduleUpdate>;
