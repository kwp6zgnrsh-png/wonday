import { useCallback, useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { changeInstant, FarmChangeReasonError, getWorkChange, prepareChangeReason, sameChangeReason, updateWorkChangeReason } from "../api/farmChangeReasonApi";
import type { ChangeReasonBody, WorkChangeResult } from "../api/farmChangeReasonApi";
import type { FarmRole } from "../api/farmAuthApi";

export type ChangeReasonEntry = {
  current: WorkChangeResult | null; lastSuccess: WorkChangeResult | null; request: ChangeReasonBody | null;
  draft: ChangeReasonBody | null; needsComparison: boolean;
  loading: boolean; saving: boolean; unresolved: boolean; blocked: boolean; error: FarmChangeReasonError | null; notice: string | null;
};
const empty = (): ChangeReasonEntry => ({ current: null, lastSuccess: null, request: null, draft: null, needsComparison: false, loading: false, saving: false, unresolved: false, blocked: false, error: null, notice: null });
type Task = { key: string; controller: AbortController; sent: boolean; before: ChangeReasonEntry };
export const changeReasonKey = (memberId: number, assignmentId: number, role: FarmRole) => `${memberId}:${role}:${assignmentId}`;
// App에서 보관해 상세 재마운트 후에도 마지막 성공과 미확정 요청을 분리해 유지한다.
export function useFarmChangeReason(memberId: number | null, role: FarmRole | null) {
  const ledger = useRef<Record<string, ChangeReasonEntry>>({}), tasks = useRef(new Map<string, Task>());
  const hidden = useRef(false);
  const [states, setStates] = useState<Record<string, ChangeReasonEntry>>({});
  const publish = useCallback((key: string, value: ChangeReasonEntry) => {
    ledger.current = { ...ledger.current, [key]: value }; setStates(ledger.current);
  }, []);
  const cancel = useCallback((key?: string) => {
    for (const [id, task] of tasks.current) {
      if (key && id !== key) continue;
      tasks.current.delete(id); task.controller.abort();
      const now = ledger.current[id] ?? task.before;
      publish(id, { ...now, loading: false, saving: false, unresolved: now.unresolved || task.sent,
        notice: task.sent ? "저장 요청이 전송됐을 수 있어요. 최신 기록으로 결과를 확인해 주세요." : now.notice });
    }
  }, [publish]);
  const hide = useCallback(() => {
    hidden.current = true; cancel();
    const next = Object.fromEntries(Object.entries(ledger.current).map(([key, entry]) => [key, { ...entry, blocked: true }]));
    ledger.current = next; flushSync(() => setStates(next));
  }, [cancel]);
  useEffect(() => {
    const visibility = () => { if (document.visibilityState === "hidden") hide(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide); document.addEventListener("visibilitychange", visibility);
    return () => { cancel(); window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide); document.removeEventListener("visibilitychange", visibility); };
  }, [memberId, role, cancel, hide]);
  const block = useCallback((key: string, error: FarmChangeReasonError) => {
    cancel(key); publish(key, { ...(ledger.current[key] ?? empty()), blocked: true, error });
  }, [cancel, publish]);
  async function load(assignmentId: number) {
    if (memberId === null || role === null || document.visibilityState === "hidden") return null;
    const key = changeReasonKey(memberId, assignmentId, role);
    if (tasks.current.has(key)) return null;
    const before = ledger.current[key] ?? empty();
    const task: Task = { key, before, controller: new AbortController(), sent: false }; tasks.current.set(key, task);
    publish(key, { ...before, loading: true, error: null });
    try {
      const current = await getWorkChange(memberId, role, assignmentId, task.controller.signal);
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      hidden.current = false;
      const reflected = before.unresolved && before.request && sameChangeReason(current, before.request);
      // 현재 버전이 이미 증가했다면 지연된 최초 PUT도 이전 버전으로 새 저장을 할 수 없다.
      const moved = before.unresolved && before.request && BigInt(current.sourceVersion) > BigInt(before.request.expectedSourceVersion);
      publish(key, { ...before, current, loading: false, saving: false, blocked: false, error: null,
        needsComparison: false, draft: reflected ? null : before.draft,
        unresolved: before.unresolved && !reflected && !moved,
        notice: reflected ? "최신 기록에 입력 내용이 반영되어 있어요." : moved ? "최신 기록이 변경됐어요. 현재 내용과 작성 내용을 비교한 뒤 다시 저장해 주세요." : null });
      return current;
    } catch (e) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const error = e instanceof FarmChangeReasonError ? e : new FarmChangeReasonError();
        publish(key, { ...before, current: error.status === 404 ? null : before.current, loading: false, blocked: before.blocked || error.sessionChanged, error });
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  async function save(assignmentId: number, input: ChangeReasonBody, retry = false) {
    if (memberId === null || role !== "EMPLOYER" || hidden.current || document.visibilityState === "hidden") return null;
    const key = changeReasonKey(memberId, assignmentId, role), before = ledger.current[key] ?? empty();
    if (tasks.current.has(key) || before.blocked || !before.current || !retry && (before.unresolved || before.needsComparison)) return null;
    if (retry && (!before.unresolved || !before.request)) return null;
    const request = prepareChangeReason(retry && before.request ? before.request : input);
    // 신규 저장은 직전에 조회한 현재 버전으로만 시작한다.
    if (!retry && request.expectedSourceVersion !== before.current.sourceVersion) return null;
    const task: Task = { key, before, controller: new AbortController(), sent: false }; tasks.current.set(key, task);
    publish(key, { ...before, request, draft: request, saving: true, error: null, notice: null });
    try {
      const result = await updateWorkChangeReason(memberId, assignmentId, request, task.controller.signal, () => { task.sent = true; });
      if (tasks.current.get(key) !== task || task.controller.signal.aborted) return null;
      // 기존 사건 정보는 수정되지 않아야 한다. 성공 응답이 이를 바꾸면 조회로 확인한다.
      const old = before.current;
      const noChange = sameChangeReason(old, request), expected = BigInt(request.expectedSourceVersion);
      if (result.changeId !== old.changeId || result.changeType !== old.changeType || changeInstant(result.effectiveAt) !== changeInstant(old.effectiveAt)
        || changeInstant(result.recordedAt) !== changeInstant(old.recordedAt) || result.agreedTimeZone !== old.agreedTimeZone
        || ["agreedStartAt", "agreedEndAt", "agreedBreakStartAt", "agreedBreakEndAt"].some(field => changeInstant(result[field as keyof WorkChangeResult]) !== changeInstant(old[field as keyof WorkChangeResult]))
        || BigInt(result.sourceVersion) !== expected + (noChange ? 0n : 1n)
        || noChange && changeInstant(result.updatedAt) !== changeInstant(old.updatedAt)) throw new FarmChangeReasonError("저장 결과의 버전·최초 기록을 확인하지 못했어요. 최신 기록을 확인해 주세요.", null, null, true);
      publish(key, { ...before, current: result, lastSuccess: result, request, saving: false, unresolved: false, blocked: false, error: null,
        draft: null, needsComparison: false,
        notice: result.sourceVersion === request.expectedSourceVersion ? "변경된 내용이 없어 기존 기록을 유지했어요." : "사유를 보완했어요. 발생일시와 최초 기록일시는 유지했어요." });
      return result;
    } catch (e) {
      if (tasks.current.get(key) === task && !task.controller.signal.aborted) {
        const error = e instanceof FarmChangeReasonError ? e : new FarmChangeReasonError("저장 결과를 확인하지 못했어요.", null, null, task.sent);
        const conflict = error.requestSent && error.code === "WORK_CHANGE_VERSION_CONFLICT";
        publish(key, { ...before, request, saving: false, unresolved: error.outcomeUnknown || before.unresolved && !conflict,
          draft: request, needsComparison: before.needsComparison || error.status === 409 || error.status === 403,
          blocked: before.blocked || error.sessionChanged, error, notice: null });
      }
      return null;
    } finally { if (tasks.current.get(key) === task) tasks.current.delete(key); }
  }
  // 다른 회원의 항목은 반환하지 않으며, 차단 중에는 결과·본문도 UI에 노출하지 않는다.
  const visible = Object.fromEntries(Object.entries(states).filter(([key]) => memberId !== null && role !== null && key.startsWith(`${memberId}:${role}:`)).map(([key, entry]) => [key,
    entry.blocked ? { ...entry, current: null, lastSuccess: null, request: null, draft: null } : entry]));
  const errorFor = (key: string) => ledger.current[key]?.error ?? null;
  // 최신 GET으로 같은 회원·역할을 확인한 편집기만 보관 초안을 복구한다.
  const draftFor = (key: string) => memberId !== null && role !== null && key.startsWith(`${memberId}:${role}:`) && !ledger.current[key]?.blocked ? ledger.current[key]?.draft ?? null : null;
  return { states: visible, role, load, save, cancel, block, errorFor, draftFor };
}
export type FarmChangeReason = ReturnType<typeof useFarmChangeReason>;
