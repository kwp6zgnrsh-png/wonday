import { isFarmJobSessionError } from "../api/farmJobApi";
import type { FarmPostingListQuery } from "../hooks/useFarmJobQuery";

export function FarmPostingQueryNotice({ query, onCheckSession }: { query: FarmPostingListQuery; onCheckSession: () => void }) {
  if (query.status === "loading") return <p className="farm-query-notice" role="status">모집 공고를 불러오고 있어요.</p>;
  if (query.error) return <div className="farm-auth-error" role="alert">
    <p>{query.error.message}</p>
    <button type="button" className="secondary" onClick={isFarmJobSessionError(query.error) ? onCheckSession : query.refresh}>
      {isFarmJobSessionError(query.error) ? "로그인 상태 다시 확인" : "다시 조회"}
    </button>
  </div>;
  return null;
}
export function FarmPostingQueryPages({ query, hideRefresh = false }: { query: FarmPostingListQuery; hideRefresh?: boolean }) {
  if (query.status !== "success") return null;
  return <div className="farm-query-pages">
    {query.moreError && <p className="farm-auth-error" role="alert">{query.moreError.message} 이미 조회한 공고는 유지돼요.</p>}
    {query.hasNext ? <button type="button" className="secondary" disabled={query.loadingMore} onClick={() => { void query.loadMore(); }}>
      {query.loadingMore ? "다음 공고 조회 중…" : query.moreError ? "다음 공고 다시 조회" : "다음 공고 불러오기"}
    </button> : query.items.length > 0 ? <p role="status">현재 모집 공고를 모두 확인했어요.</p> : null}
    {!hideRefresh && <button type="button" className="secondary" disabled={query.loadingMore} onClick={query.refresh}>목록 새로고침</button>}
  </div>;
}
