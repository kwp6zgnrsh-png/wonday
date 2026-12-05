import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmAuthError } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";
import { FarmJobSearchError, getPostingSearchRegion, putPostingSearchRegion, requireSearchMember } from "../api/farmJobSearchApi";
import type { PostingSearchRegion, RegionRequest } from "../api/farmJobSearchApi";
type Choice = { provinceCode: string; districtCode: string };
type Entry = { current: PostingSearchRegion | null; success: PostingSearchRegion | null; request: RegionRequest | null;
  draft: Choice | null; loading: boolean; saving: boolean; unresolved: boolean; needsComparison: boolean;
  error: FarmJobSearchError | null; readError: FarmJobSearchError | null; notice: string | null };
const empty = (): Entry => ({ current: null, success: null, request: null, draft: null, loading: false, saving: false,
  unresolved: false, needsComparison: false, error: null, readError: null, notice: null });
export function useFarmPostingRegion(memberId: number | null) {
  const owner = useMemo(() => ({ memberId }), [memberId]), hidden = useRef(false);
  const foreground = useRef(document.visibilityState !== "hidden");
  const ledger = useRef<Record<string, Entry>>({}), tasks = useRef(new Map<string, { controller: AbortController; sent: boolean; write: boolean }>());
  const checking = useRef<AbortController | null>(null), check = useRef<(() => void) | null>(null);
  const [records, setRecords] = useState<Record<string, Entry>>({});
  const [view, setView] = useState<{ owner: typeof owner; blocked: boolean; error: FarmJobSearchError | null } | null>(null);
  const key = (posting: number) => memberId + ":" + posting;
  const publish = useCallback((id: string, entry: Entry) => { ledger.current = { ...ledger.current, [id]: entry }; setRecords(ledger.current); }, []);
  const cancel = useCallback((id?: string, readOnly = false) => {
    for (const [name, task] of tasks.current) if ((!id || id === name) && (!readOnly || !task.write)) {
      tasks.current.delete(name); task.controller.abort(); const before = ledger.current[name] ?? empty();
      publish(name, { ...before, loading: false, saving: false, unresolved: before.unresolved || task.sent });
    }
  }, [publish]);
  const restoreVerifiedSession = useCallback((member: FarmSessionMember | null) => {
    if (!member || member.id !== owner.memberId || member.role !== "EMPLOYER" || !foreground.current || document.visibilityState === "hidden") return;
    checking.current?.abort(); checking.current = null; hidden.current = false;
    ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([id, entry]) => [id, id.startsWith(member.id + ":")
      ? { ...entry, error: entry.error?.sessionChanged ? null : entry.error, readError: entry.readError?.sessionChanged ? null : entry.readError } : entry]));
    setRecords(ledger.current); setView({ owner, blocked: false, error: null });
  }, [owner]);
  const block = useCallback((error: FarmJobSearchError) => {
    hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); setView({ owner, blocked: true, error });
  }, [owner, cancel]);
  const recheckSession = useCallback(() => { check.current?.(); }, []);
  useEffect(() => {
    let live = true;
    const mask = () => setView(p => ({ owner, blocked: true, error: p?.owner === owner && p.error?.sessionChanged ? p.error : null }));
    const pause = () => { foreground.current = false; hidden.current = true; checking.current?.abort(); checking.current = null; cancel(undefined, true); flushSync(mask); };
    // 일반 blur는 승인된 저장을 유지하고 실제 페이지 이탈·탭 숨김은 기존대로 요청을 정리한다.
    const hide = () => { foreground.current = false; hidden.current = true; checking.current?.abort(); checking.current = null; cancel(); flushSync(mask); };
    const show = () => {
      if (memberId === null || document.visibilityState === "hidden" || !foreground.current || checking.current) return;
      const c = new AbortController(); checking.current = c; mask();
      const timer = globalThis.setTimeout(() => c.abort(), 20000);
      void requireSearchMember(memberId, "EMPLOYER", c.signal).then(() => {
        if (!live || c.signal.aborted || checking.current !== c) return;
        hidden.current = false;
        ledger.current = Object.fromEntries(Object.entries(ledger.current).map(([id, entry]) => [id, id.startsWith(memberId + ":")
          ? { ...entry, error: entry.error?.sessionChanged ? null : entry.error, readError: entry.readError?.sessionChanged ? null : entry.readError } : entry]));
        setRecords(ledger.current); setView({ owner, blocked: false, error: null });
      }).catch(e => {
        if (!live || checking.current !== c) return;
        const failure = e instanceof FarmJobSearchError ? e : new FarmJobSearchError("로그인 상태를 확인하지 못했어요.",
          e instanceof FarmAuthError ? e.status : null, null, e instanceof FarmAuthError && [401, 403].includes(e.status ?? 0));
        hidden.current = true; if (failure.sessionChanged) cancel();
        setView(p => ({ owner, blocked: true, error: p?.owner === owner && p.error?.sessionChanged ? p.error : failure }));
      }).finally(() => { globalThis.clearTimeout(timer); if (checking.current === c) checking.current = null; });
    };
    check.current = show;
    const resume = () => { if (document.visibilityState === "hidden") return; foreground.current = true; show(); };
    const visible = () => { if (document.visibilityState === "hidden") hide(); else resume(); };
    window.addEventListener("blur", pause); window.addEventListener("pagehide", hide); window.addEventListener("focus", resume); window.addEventListener("pageshow", resume);
    document.addEventListener("visibilitychange", visible);
    return () => { live = false; checking.current?.abort(); checking.current = null; cancel(); if (check.current === show) check.current = null;
      window.removeEventListener("blur", pause); window.removeEventListener("pagehide", hide); window.removeEventListener("focus", resume); window.removeEventListener("pageshow", resume);
      document.removeEventListener("visibilitychange", visible); };
  }, [memberId, owner, cancel]);
  const ready = memberId !== null && (view?.owner !== owner || !view.blocked);
  const active = () => ready && foreground.current && !hidden.current && document.visibilityState !== "hidden";
  async function load(posting: number) {
    if (!active() || memberId === null || tasks.current.has(key(posting))) return null;
    const id = key(posting), before = ledger.current[id] ?? empty(), task = { controller: new AbortController(), sent: false, write: false };
    tasks.current.set(id, task); publish(id, { ...before, loading: true, readError: null });
    try {
      const current = await getPostingSearchRegion(memberId, posting, task.controller.signal);
      if (tasks.current.get(id) !== task || task.controller.signal.aborted) return null;
      // 조회 중 remember()로 바뀐 초안을 시작 시점의 사본으로 덮어쓰지 않는다.
      const latest = ledger.current[id] ?? before;
      const reflected = !!(latest.unresolved && latest.request && current.version >= latest.request.expectedVersion &&
        current.provinceCode === latest.request.provinceCode && current.districtCode === latest.request.districtCode);
      const moved = !!(latest.unresolved && latest.request && current.version > latest.request.expectedVersion);
      const sameDraft = !latest.draft || !!latest.request && latest.draft.provinceCode === latest.request.provinceCode && latest.draft.districtCode === latest.request.districtCode;
      publish(id, { ...latest, current, loading: false, readError: null, error: null, needsComparison: false,
        unresolved: latest.unresolved && !reflected && !moved, draft: reflected && sameDraft ? null : latest.draft,
        notice: reflected ? "현재 선택한 검색 지역이 반영되어 있어요. 최초 요청의 성공 여부와 별도로 확인했어요."
          : moved ? "검색 지역이 변경됐어요. 보관한 선택값과 최신 기록을 비교해 주세요." : null });
      return current;
    } catch (e) {
      if (tasks.current.get(id) !== task || task.controller.signal.aborted) return null;
      const failure = e instanceof FarmJobSearchError ? e : new FarmJobSearchError("검색 지역을 조회하지 못했어요.");
      publish(id, { ...(ledger.current[id] ?? before), loading: false, readError: failure, needsComparison: true });
      if (failure.sessionChanged) { tasks.current.delete(id); block(failure); } return null;
    } finally { if (tasks.current.get(id) === task) tasks.current.delete(id); }
  }
  async function save(posting: number, choice: Choice, retry = false) {
    if (!active() || memberId === null || tasks.current.has(key(posting))) return null;
    const id = key(posting), before = ledger.current[id] ?? empty();
    if (retry ? !before.request || !before.unresolved && !before.success : !before.current || before.unresolved || before.needsComparison) return null;
    const body: RegionRequest = retry ? before.request! : Object.freeze({ ...choice, expectedVersion: before.current!.version, confirmed: true });
    const task = { controller: new AbortController(), sent: false, write: true };
    tasks.current.set(id, task); publish(id, { ...before, saving: true, request: body, draft: choice, error: null, notice: null });
    try {
      const current = await putPostingSearchRegion(memberId, posting, body, task.controller.signal, () => { task.sent = true; });
      if (tasks.current.get(id) !== task || task.controller.signal.aborted) return null;
      publish(id, { ...before, current, success: current, request: body, draft: null, saving: false, unresolved: false,
        needsComparison: false, error: null, readError: null, notice: "검색 지역을 저장했어요. 주소·좌표·약정 조건은 유지돼요." }); return current;
    } catch (e) {
      if (tasks.current.get(id) !== task || task.controller.signal.aborted) return null;
      const failure = e instanceof FarmJobSearchError ? e : new FarmJobSearchError("저장 결과를 확인하지 못했어요.", null, null, false, task.sent);
      const resolved = task.sent && !failure.outcomeUnknown && !failure.sessionChanged && [404, 409].includes(failure.status ?? 0);
      publish(id, { ...before, request: body, draft: choice, saving: false, unresolved: failure.outcomeUnknown || before.unresolved && !resolved,
        needsComparison: true, error: failure });
      if (failure.sessionChanged) { tasks.current.delete(id); block(failure); } return null;
    } finally { if (tasks.current.get(id) === task) tasks.current.delete(id); }
  }
  return { ready, sessionError: view?.owner === owner ? view.error : null, restoreVerifiedSession, recheckSession,
    busy: Object.entries(records).some(([id, entry]) => id.startsWith(memberId + ":") && entry.saving),
    states: ready ? Object.fromEntries(Object.entries(records).filter(([id]) => id.startsWith(memberId + ":"))) : {},
    load, save, blockSession: block, cancel: (posting: number) => cancel(key(posting)), cancelRead: (posting: number) => cancel(key(posting), true),
    draftFor: (posting: number) => ledger.current[key(posting)]?.draft ?? null,
    remember: (posting: number, draft: Choice) => { if (active()) publish(key(posting), { ...(ledger.current[key(posting)] ?? empty()), draft }); },
  };
}
export type FarmPostingRegion = ReturnType<typeof useFarmPostingRegion>;
