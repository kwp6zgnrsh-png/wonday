import { useEffect, useMemo, useRef, useState } from "react";
import { FarmJobApiError, getFarmPosting, getFarmPostings, isFarmJobSessionError } from "../api/farmJobApi";
import type { FarmPosting, FarmPostingDetail } from "../api/farmJobApi";

import { emptyServerSearch, normalizeServerSearch } from "../model/farmServerSearch";
import type { FarmServerSearch } from "../model/farmServerSearch";

type Owner = { memberId: number | null; attempt: number };
type ListState = {
  owner: Owner; status: "success" | "error"; items: FarmPosting[]; page: number; hasNext: boolean;
  error: FarmJobApiError | null; loadingMore: boolean; moreError: FarmJobApiError | null;
};
function errorValue(error: unknown) {
  return error instanceof FarmJobApiError ? error : new FarmJobApiError("공고를 불러오지 못했어요. 다시 조회해 주세요.");
}
export function useFarmPostingList(memberId: number | null, search: FarmServerSearch = emptyServerSearch) {
  const [attempt, setAttempt] = useState(0);
  const searchKey = JSON.stringify(normalizeServerSearch(search));
  const owner = useMemo(() => ({ memberId, attempt, search: JSON.parse(searchKey) as FarmServerSearch }), [memberId, attempt, searchKey]);
  const [state, setState] = useState<ListState | null>(null);
  const task = useRef<{ owner: Owner; controller: AbortController; next: AbortController | null; busy: boolean } | null>(null);
  useEffect(() => {
    if (owner.memberId === null) return;
    const controller = new AbortController();
    const current = { owner, controller, next: null as AbortController | null, busy: false };
    task.current = current;
    void getFarmPostings(owner.memberId, 0, 20, controller.signal, owner.search).then(page => {
      if (!controller.signal.aborted) setState({ owner, status: "success", items: page.jobPostings,
        page: page.page, hasNext: page.hasNext, error: null, loadingMore: false, moreError: null });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ owner, status: "error", items: [], page: 0, hasNext: false,
        error: errorValue(error), loadingMore: false, moreError: null });
    });
    return () => {
      controller.abort();
      current.next?.abort();
      if (task.current === current) task.current = null;
    };
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  async function loadMore() {
    const current = task.current;
    if (!current || current.owner !== owner || current.busy || owner.memberId === null ||
        !visible || visible.status !== "success" || !visible.hasNext) return;
    current.busy = true;
    const controller = new AbortController();
    current.next = controller;
    setState(previous => previous?.owner === owner ? { ...previous, loadingMore: true, moreError: null } : previous);
    try {
      const page = await getFarmPostings(owner.memberId, visible.page + 1, 20, controller.signal, owner.search);
      if (!controller.signal.aborted) setState(previous => {
        if (previous?.owner !== owner) return previous;
        const items = new Map(previous.items.map(item => [item.jobPostingId, item]));
        for (const item of page.jobPostings) items.set(item.jobPostingId, item);
        return { ...previous, items: [...items.values()], page: page.page, hasNext: page.hasNext, loadingMore: false, moreError: null };
      });
    } catch (error) {
      if (!controller.signal.aborted) setState(previous => {
        if (previous?.owner !== owner) return previous;
        const failure = errorValue(error);
        return isFarmJobSessionError(failure)
          ? { ...previous, status: "error", items: [], hasNext: false, error: failure, loadingMore: false, moreError: null }
          : { ...previous, loadingMore: false, moreError: failure };
      });
    } finally {
      current.busy = false;
      if (current.next === controller) current.next = null;
    }
  }
  return {
    items: visible?.items ?? [], status: owner.memberId === null ? "idle" as const : visible?.status ?? "loading" as const,
    error: visible?.error ?? null, hasNext: visible?.hasNext ?? false,
    loadingMore: visible?.loadingMore ?? false, moreError: visible?.moreError ?? null,
    refresh: () => setAttempt(value => value + 1), loadMore,
  };
}
export type FarmPostingListQuery = ReturnType<typeof useFarmPostingList>;

export function useFarmPostingDetail(memberId: number, postingId: number) {
  const [attempt, setAttempt] = useState(0);
  // 동일 회원·공고를 연속 조회할 때만 보관한다. 다른 범위를 거쳐 돌아온 경우도 새 범위다.
  const scope = useMemo(() => ({ memberId, postingId }), [memberId, postingId]);
  const owner = useMemo(() => ({ ...scope, scope, attempt }), [scope, attempt]);
  const [state, setState] = useState<{ owner: typeof owner; data: FarmPostingDetail | null; error: FarmJobApiError | null } | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    void getFarmPosting(owner.memberId, owner.postingId, controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ owner, data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ owner, data: null, error: errorValue(error) });
    });
    return () => controller.abort();
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  // 재조회 중 공개 내용은 유지하되 loading으로 조작·개인 결과 표시는 계속 차단한다.
  // 현재 조회가 오류로 끝나면 visible.data(null)를 사용해 이전 자료를 복원하지 않는다.
  const retained = state?.owner.scope === scope ? state.data : null;
  return { data: visible ? visible.data : retained, error: visible?.error ?? null, loading: visible === null,
    retry: () => setAttempt(value => value + 1) };
}
