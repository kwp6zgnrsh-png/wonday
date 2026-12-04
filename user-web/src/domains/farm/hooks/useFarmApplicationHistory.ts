import { useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmApplicationQueryError, getApplicationCount, getApplicationDetail, getApplicationHistory, getMyApplications, isApplicationSessionError } from "../api/farmApplicationHistoryApi";
import type { ApplicationDetail, ApplicationFilter, ApplicationPage } from "../api/farmApplicationHistoryApi";

export type HistoryQuery = { kind: "list"; status: ApplicationFilter; from: string | null; to: string | null; limit: number } | { kind: "history"; applicationId: number };
const failure = (error: unknown) => error instanceof FarmApplicationQueryError ? error : new FarmApplicationQueryError();
export function useFarmApplicationPage(memberId: number | null, query: HistoryQuery) {
  const key = JSON.stringify(query);
  const [attempt, setAttempt] = useState(0);
  const owner = useMemo(() => ({ memberId, key, attempt }), [memberId, key, attempt]);
  type State = ApplicationPage & { owner: typeof owner; error: FarmApplicationQueryError | null; moreError: FarmApplicationQueryError | null; loadingMore: boolean };
  const [state, setState] = useState<State | null>(null);
  const task = useRef<{ owner: typeof owner; controller: AbortController; next: AbortController | null; busy: boolean } | null>(null);
  useEffect(() => {
    if (owner.memberId === null) return;
    const controller = new AbortController();
    const current = { owner, controller, next: null as AbortController | null, busy: false };
    task.current = current;
    const spec = JSON.parse(owner.key) as HistoryQuery;
    void readPage(owner.memberId, spec, null, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ ...data, owner, error: null, moreError: null, loadingMore: false });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ owner, items: [], nextCursor: null, hasMore: false, error: failure(error), moreError: null, loadingMore: false });
    });
    return () => { controller.abort(); current.next?.abort(); if (task.current === current) task.current = null; };
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  async function loadMore() {
    const current = task.current;
    if (!current || current.owner !== owner || current.busy || owner.memberId === null || !visible || visible.error || !visible.hasMore || !visible.nextCursor) return;
    current.busy = true;
    const controller = new AbortController();
    current.next = controller;
    setState(previous => previous?.owner === owner ? { ...previous, loadingMore: true, moreError: null } : previous);
    try {
      const data = await readPage(owner.memberId, JSON.parse(owner.key) as HistoryQuery, visible.nextCursor, controller.signal);
      if (data.nextCursor === visible.nextCursor) throw new FarmApplicationQueryError("페이지 위치를 확인하지 못했어요.");
      if (!controller.signal.aborted) setState(previous => {
        if (previous?.owner !== owner) return previous;
        const items = new Map(previous.items.map(x => [x.applicationId, x]));
        for (const x of data.items) items.set(x.applicationId, x);
        return { ...previous, ...data, items: [...items.values()], loadingMore: false, moreError: null };
      });
    } catch (error) {
      if (!controller.signal.aborted) setState(previous => {
        if (previous?.owner !== owner) return previous;
        const problem = failure(error);
        return isApplicationSessionError(problem) ? { ...previous, items: [], hasMore: false, loadingMore: false, error: problem, moreError: null }
          : { ...previous, loadingMore: false, moreError: problem };
      });
    } finally { current.busy = false; if (current.next === controller) current.next = null; }
  }
  return { items: visible?.items ?? [], loading: owner.memberId !== null && visible === null,
    error: visible?.error ?? null, moreError: visible?.moreError ?? null, hasMore: visible?.hasMore ?? false,
    currentApplicationId: visible?.currentApplicationId ?? null,
    loadingMore: visible?.loadingMore ?? false, loadMore, refresh: () => setAttempt(value => value + 1) };
}
function readPage(memberId: number, spec: HistoryQuery, cursor: string | null, signal: AbortSignal) {
  return spec.kind === "list" ? getMyApplications(memberId, spec.status, spec.from, spec.to, cursor, signal, spec.limit)
    : getApplicationHistory(memberId, spec.applicationId, cursor, signal);
}
export function useFarmApplicationDetail(memberId: number, applicationId: number) {
  const hidden = useRef(document.visibilityState==="hidden");
  const [attempt, setAttempt] = useState(0);
  const owner = useMemo(() => ({ memberId, applicationId, attempt }), [memberId, applicationId, attempt]);
  const [state, setState] = useState<{ owner: typeof owner; data: ApplicationDetail | null; error: FarmApplicationQueryError | null } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    const hide=()=>{hidden.current=true;controller.abort();flushSync(()=>setState(null));};
    const restore=()=>{if(hidden.current&&document.visibilityState!=="hidden"){hidden.current=false;setAttempt(n=>n+1);}};
    const visibility=()=>{if(document.visibilityState==="hidden")hide();else restore();};
    const pageshow=(e:PageTransitionEvent)=>{if(e.persisted)restore();};
    window.addEventListener("pagehide",hide);window.addEventListener("pageshow",pageshow);window.addEventListener("focus",restore);document.addEventListener("visibilitychange",visibility);
    if(!hidden.current)void getApplicationDetail(owner.memberId, owner.applicationId, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ owner, data, error: null });
    }).catch(error => { if (!controller.signal.aborted) setState(previous => { const problem=failure(error); return { owner, data: !isApplicationSessionError(problem) && previous?.owner.memberId===owner.memberId && previous.owner.applicationId===owner.applicationId ? previous.data : null, error: problem }; }); });
    return () => {controller.abort();window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",pageshow);window.removeEventListener("focus",restore);document.removeEventListener("visibilitychange",visibility);};
  }, [owner]);
  // 같은 회원·지원의 재조회에서는 패널의 수명과 포커스를 유지한다. 이탈·인증 거절은 자료를 지운다.
  const visible = state?.owner.memberId === owner.memberId && state.owner.applicationId === owner.applicationId ? state : null;
  return { data: visible?.data ?? null, error: visible?.owner === owner ? visible.error : null, loading: state?.owner !== owner, refresh: () => {if(!hidden.current)setAttempt(value => value + 1);} };
}
export function useFarmApplicationCount(memberId: number | null, location: string) {
  const [attempt, setAttempt] = useState(0);
  const owner = useMemo(() => ({ memberId, location, attempt }), [memberId, location, attempt]);
  const [state, setState] = useState<{ owner: typeof owner; count: number | null; error: FarmApplicationQueryError | null } | null>(null);
  useEffect(() => {
    if (owner.memberId === null) return;
    const controller = new AbortController();
    void getApplicationCount(owner.memberId, controller.signal).then(count => {
      if (!controller.signal.aborted) setState({ owner, count, error: null });
    }).catch(error => { if (!controller.signal.aborted) setState({ owner, count: null, error: failure(error) }); });
    return () => controller.abort();
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  return { count: visible?.count ?? null, error: visible?.error ?? null, loading: memberId !== null && visible === null,
    refresh: () => setAttempt(value => value + 1) };
}
