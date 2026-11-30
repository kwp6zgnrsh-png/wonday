import { useCallback, useState } from "react";
import type { FormEvent } from "react";
import { AdminClaimError, getAdminClaim, getAdminClaimHistory, getAdminClaims, getAdminIdentity, validateClaimFilters } from "../api/adminClaimApi";
import type { ClaimFilters } from "../api/adminClaimApi";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, DetailHeader, Empty, Facts, Notice, SectionHead } from "../components/ui";
import { claimStatus, claimTime, groupLabel, reasonLabel, sourceLabel } from "../lib/claimPresentation";
import { money } from "../lib/presentation";

type Denied = (error: AdminClaimError) => void;
function QueryError({ error, retry }: { error: AdminClaimError; retry: () => void }) {
  return <div className="admin-query-error" role="alert"><p>{error.message}</p><button className="secondary" onClick={retry}>다시 조회</button></div>;
}
function ClaimResults({ filters, onSelect, onDenied }: { filters: ClaimFilters; onSelect: (id: number) => void; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminClaims(filters, beforeId, signal), [filters]);
  const query = useAdminCursorQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">보상 접수 목록을 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel"><QueryError error={query.error} retry={query.refresh} /></section>;
  return <section className="panel admin-claim-results" aria-label="보상 접수 목록">
    <SectionHead title={`조회된 접수 ${query.data.items.length}건`} action={<button className="secondary small" onClick={query.refresh}>목록 새로고침</button>} />
    {!query.data.items.length ? <Empty title="조건에 맞는 접수가 없어요" description="상태 또는 보험 회원 ID를 바꿔 다시 조회해 주세요." /> :
      <div className="table-scroll"><table><thead><tr><th scope="col">접수</th><th scope="col">고객</th><th scope="col">상품·계약</th><th scope="col">상태</th><th scope="col">접수 시각</th></tr></thead>
        <tbody>{query.data.items.map(claim => <tr key={claim.id}>
          <td><button className="table-link" onClick={() => onSelect(claim.id)}>접수 #{claim.id}</button><small className="admin-cell-note">근무 #{claim.assignmentId} · {sourceLabel(claim.openedVia)}</small></td>
          <td>{claim.memberName}<small className="admin-cell-note">회원 #{claim.memberId}</small></td>
          <td>{claim.productName}<small className="admin-cell-note">계약 #{claim.contractId} · 버전 {claim.productVersionNo}</small></td>
          <td><Badge tone={claim.status === "REVIEWING" ? "blue" : "neutral"}>{claimStatus(claim.status)}</Badge></td>
          <td>{claimTime(claim.openedAt)}</td>
        </tr>)}</tbody></table></div>}
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <div className="admin-query-actions"><button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>
      {query.loadingMore ? "불러오는 중…" : query.moreError ? "접수 다음 페이지 다시 조회" : "접수 더 불러오기"}
    </button></div>}
  </section>;
}
function ClaimHistoryPanel({ claimId, onDenied }: { claimId: number; onDenied: Denied }) {
  const load = useCallback((beforeId: number | undefined, signal: AbortSignal) => getAdminClaimHistory(claimId, beforeId, signal), [claimId]);
  const query = useAdminCursorQuery(load, onDenied);
  return <section className="panel admin-claim-history" aria-label="접수 처리 이력">
    <SectionHead title="처리 이력" description="최신 저장 순으로 표시합니다." action={<button className="secondary small" onClick={query.refresh}>이력 새로고침</button>} />
    {query.status === "loading" ? <p role="status">처리 이력을 불러오는 중이에요.</p> : query.status === "error" ? <QueryError error={query.error} retry={query.refresh} /> : <>
      {!query.data.items.length ? <Empty title="저장된 처리 이력이 없어요" description="이력이 추가되면 이 화면에서 확인할 수 있어요." /> :
        <ol className="timeline">{query.data.items.map(item => <li key={item.id}>
          <span className="timeline-point" /><div><strong>{item.action === "AUTO_RECEIVED" ? "자동 접수" : item.action} · 이력 #{item.id}</strong>
            <time dateTime={item.createdAt}>{claimTime(item.createdAt)}</time>
            <p>{item.fromStatus === null ? "최초 접수" : claimStatus(item.fromStatus)} → {claimStatus(item.toStatus)}</p>
            <p>{item.reason?.trim() || "등록된 사유 없음"}</p>
            <p className="muted">처리자: {item.actorId === null ? "시스템" : `회원 #${item.actorId}`}{item.assessmentId !== null && ` · 심사 #${item.assessmentId}`}</p>
          </div>
        </li>)}</ol>}
      {query.moreError && <p role="alert">{query.moreError.message}</p>}
      {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={() => { void query.more(); }}>
        {query.loadingMore ? "불러오는 중…" : query.moreError ? "이력 다음 페이지 다시 조회" : "이력 더 불러오기"}
      </button>}
    </>}
  </section>;
}
function ClaimEvidence({ claimId, onDenied }: { claimId: number; onDenied: Denied }) {
  const load = useCallback((signal: AbortSignal) => getAdminClaim(claimId, signal), [claimId]);
  const query = useAdminQuery(load, onDenied);
  if (query.status === "loading") return <section className="panel"><p role="status">접수 상세를 불러오는 중이에요.</p></section>;
  if (query.status === "error") return <section className="panel admin-claim-evidence"><QueryError error={query.error} retry={query.refresh} /></section>;
  const { claim, contract, intakeSource: source, work, weatherStation: station } = query.data;
  return <div className="admin-claim-evidence">
    <section className="panel"><SectionHead title="고객·계약" action={<button className="secondary small" onClick={query.refresh}>상세 새로고침</button>} />
      <Facts items={[["고객", `${claim.memberName} · 회원 #${claim.memberId}`], ["접수 상태", claimStatus(claim.status)],
        ["상품", `${contract.productName} · 버전 ${contract.productVersionNo}`], ["계약", `#${contract.id} · ${contract.status}`],
        ["보장 시작", claimTime(contract.coverageFrom)], ["보장 종료", `${claimTime(contract.coverageTo)} 직전까지`],
        ["접수 시각", claimTime(claim.openedAt)], ["최근 변경", claimTime(claim.updatedAt)]]} />
      <details><summary>가입 당시 약관</summary><p className="admin-prewrap">{contract.termsText || "등록된 약관 없음"}</p></details>
    </section>
    <section className="panel"><SectionHead title="접수 당시 근무 약정" />
      <Facts items={[["근무", `#${work.assignmentId}`], ["근무일", work.agreedWorkDate], ["시작", claimTime(work.agreedStartAt)], ["종료", claimTime(work.agreedEndAt)],
        ["휴게 시작", claimTime(work.agreedBreakStartAt)], ["휴게 종료", claimTime(work.agreedBreakEndAt)], ["근무지", work.agreedWorkLocation],
        ["작업군", groupLabel(work.agreedWorkGroupId)], ["작물·작업 코드", `${work.agreedCropCode} · ${work.agreedWorkTypeCode}`],
        ["약정 일급", money(work.agreedDailyWage)], ["근무 좌표", work.agreedLatitude === null ? "미확보" : `${work.agreedLatitude}, ${work.agreedLongitude}`]]} />
    </section>
    <section className="panel"><SectionHead title="접수 근거" />
      <Facts items={[["접수 경로", sourceLabel(claim.openedVia)], ["변경", `#${source.changeId} · 버전 ${source.sourceVersion}`], ["변경 유형", source.changeType],
        ["취소 사유", reasonLabel(source.reasonCode)], ["기상 사유", reasonLabel(source.weatherReasonCode)], ["상세 사유", source.reasonDetail],
        ["취소 시각", claimTime(source.occurredAt)], ["원본 수정", claimTime(source.sourceUpdatedAt)], ["수신 시각", claimTime(source.receivedAt)]]} />
    </section>
    <section className="panel"><SectionHead title="저장된 선정 관측소" />
      {station ? <Facts items={[["관측소", `${station.name} · ${station.stationCode}`], ["주소", station.address],
        ["근무지와 거리", `${(station.distanceMeters / 1000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}km`],
        ["선정 규칙", station.selectionRule], ["선정 시각", claimTime(station.selectedAt)]]} /> : <p role="status">선정된 관측소가 없어요.</p>}
    </section>
    <Notice>위험지수·산정액은 확인 대기 중입니다. 이 화면에서는 조회만 제공하며 승인·반려·지급은 처리하지 않습니다.</Notice>
  </div>;
}
function ClaimsWorkspace({ selectedId, invalidId, onSelect, onBack, onDenied }: {
  selectedId: number | null; invalidId: boolean; onSelect: (id: number) => void; onBack: () => void; onDenied: Denied;
}) {
  const [filters, setFilters] = useState<ClaimFilters>({ status: "", memberId: "", limit: 20 });
  const [revision, setRevision] = useState(0); const [formError, setFormError] = useState<string | null>(null);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const values = new FormData(event.currentTarget);
    const next = { status: String(values.get("status") ?? "").trim(), memberId: String(values.get("memberId") ?? "").trim(), limit: Number(values.get("limit")) };
    try { validateClaimFilters(next); setFormError(null); setFilters(next); setRevision(value => value + 1); }
    catch { setFormError("상태 코드·보험 회원 ID·표시 개수를 확인해 주세요."); }
  }
  if (invalidId) return <section className="panel"><p role="alert">접수 번호를 확인해 주세요.</p><button className="secondary" onClick={onBack}>목록으로</button></section>;
  if (selectedId !== null) return <div className="admin-live-claims">
    <DetailHeader eyebrow="보상 접수 상세" title={`접수 #${selectedId}`} onClose={onBack} />
    <ClaimEvidence key={`detail:${selectedId}`} claimId={selectedId} onDenied={onDenied} />
    <ClaimHistoryPanel key={`history:${selectedId}`} claimId={selectedId} onDenied={onDenied} />
  </div>;
  return <div className="admin-live-claims">
    <form className="panel admin-claim-filters" aria-label="접수 조회 조건" onSubmit={submit}>
      <label>상태 코드<input name="status" defaultValue={filters.status} maxLength={40} placeholder="전체 또는 REVIEWING" /></label>
      <label>보험 회원 ID<input name="memberId" defaultValue={filters.memberId} inputMode="numeric" placeholder="전체 회원" /></label>
      <label>표시 개수<select name="limit" defaultValue={filters.limit}><option value="20">20건</option><option value="50">50건</option><option value="100">100건</option></select></label>
      <button className="primary" type="submit">접수 조회</button>
      {formError && <p role="alert">{formError}</p>}
    </form>
    <p className="muted">조회 조건: {filters.status || "전체 상태"} · {filters.memberId ? `회원 #${filters.memberId}` : "전체 회원"}</p>
    <ClaimResults key={revision} filters={filters} onSelect={onSelect} onDenied={onDenied} />
  </div>;
}
export default function AdminClaims({ selectedId, invalidId, onSelect, onBack }: {
  selectedId: number | null; invalidId: boolean; onSelect: (id: number) => void; onBack: () => void;
}) {
  const access = useAdminQuery(getAdminIdentity);
  const [accessError, setAccessError] = useState<AdminClaimError | null>(null);
  const onDenied = useCallback((error: AdminClaimError) => setAccessError(error), []);
  if (access.status === "loading") return <section className="panel"><p role="status">관리자 접근 상태를 확인하고 있어요.</p></section>;
  if (access.status === "error" || accessError) return <section className="panel admin-access-error">
    <p role="alert">{accessError?.message ?? access.error?.message}</p>
    <button className="secondary" onClick={() => { setAccessError(null); access.refresh(); }}>접근 상태 다시 확인</button>
  </section>;
  return <ClaimsWorkspace key={access.data.id} selectedId={selectedId} invalidId={invalidId} onSelect={onSelect} onBack={onBack} onDenied={onDenied} />;
}
