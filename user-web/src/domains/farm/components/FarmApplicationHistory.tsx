import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { FarmJob } from "./FarmDiscovery";
import FarmApplicationWithdrawalPanel from "./FarmApplicationWithdrawalPanel";
import FarmSalaryPaymentPanel from './FarmSalaryPaymentPanel';
import type { FarmApplicationWithdrawal } from "../hooks/useFarmApplicationWithdrawal";
import FarmConditionConfirmationPanel from "./FarmConditionConfirmationPanel";
import type { FarmConditionConfirmation } from "../hooks/useFarmConditionConfirmation";
import FarmChangeReasonPanel from "./FarmChangeReasonPanel";
import type { FarmChangeReason } from "../hooks/useFarmChangeReason";
import FarmIcon from "./FarmIcon";
import FarmWorkPeriodFilter from "./FarmWorkPeriodFilter";
import FarmWorkplaceMap from "./FarmWorkplaceMap";
import { getFarmPosting } from "../api/farmJobApi";
import { detailCard, timeRange, workGroupName } from "../model/farmJobPresentation";
import { workDateRange, workDateRangeError } from "../model/farmWorkPeriod";
import type { WorkDateRange, WorkPeriod, WorkPeriodDirection } from "../model/farmWorkPeriod";
import { FarmApplicationQueryError, applicationStatuses, isApplicationSessionError } from "../api/farmApplicationHistoryApi";
import type { ApplicationFilter, ApplicationItem, ConditionValues } from "../api/farmApplicationHistoryApi";
import { useFarmApplicationDetail, useFarmApplicationPage } from "../hooks/useFarmApplicationHistory";

const names: Record<string, string> = { ALL: "전체", PENDING: "지원 중", CONFIRMED: "근무 확정",
  WITHDRAWN: "지원 취소", NOT_SELECTED: "미선정", CANCELLED: "근무 취소", EARLY_ENDED: "조기 종료", COMPLETED: "근무 완료", UNKNOWN: "확인 필요" };
const fields: Record<string, string> = { workDate: "근무일", timeZone: "시간대", workLocation: "작업지",
  cropCode: "작목", workTypeCode: "작업 유형", workGroupId: "작업군", dailyWage: "일급", description: "작업 내용",
  headcount: "모집 인원", plannedStartAt: "시작", plannedEndAt: "종료", breakStartAt: "휴게 시작",
  breakEndAt: "휴게 종료", latitude: "위도", longitude: "경도" };
const reasonNames: Record<string, string> = { WEATHER: "기상 사유", RECRUITMENT_CLOSED: "모집 마감",
  WORKER_WITHDRAWN: "근로자 지원 취소", WORK_CANCELLED: "날짜 전체 작업 취소", WORK_CANCELLED_ALL: "날짜 전체 작업 취소",
  EMPLOYER: "고용주 사유", FARM_CIRCUMSTANCES: "농장 사정", PERSONAL: "개인 사유", OTHER: "기타 사유", RAIN: "비", WIND: "강풍", HEAT: "폭염" };
const reason = (value: string | null) => value ? reasonNames[value] ?? value : "사유 정보 없음";
const money = (value: number | null) => value === null ? "일급 확인 필요" : new Intl.NumberFormat("ko-KR").format(value) + "원";
const today = () => new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(new Date());
const day = (value: string | null) => value ? value.replaceAll("-", ".") : "근무일 확인 필요";
const at = (value: string | null | undefined) => value ? new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short",
}).format(new Date(value)) + " (한국 시간)" : "시각 확인 불가";
function confirmation(value: { conditionComparisonStatus: string; conditionConfirmation: { latestTermsConfirmed: boolean } }) {
  if (value.conditionComparisonStatus === "UNKNOWN") return "지원 조건 확인 필요";
  if (value.conditionComparisonStatus === "CHANGED") return value.conditionConfirmation.latestTermsConfirmed
    ? "조건 변경 · 최신 조건 재확인 완료" : "조건 변경 · 최신 조건 재확인 필요";
  return "지원 당시 최신 조건 확인";
}
export function ApplicationQueryError({ error, onRetry, onCheckSession }: {
  error: { message: string; status: number | null }; onRetry: () => void; onCheckSession: () => void;
}) {
  return <div className="farm-query-notice" role="alert"><p>{error.message}</p>
    {error.status === 401 || error.status === 403
      ? <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>
      : <button type="button" className="secondary" onClick={onRetry}>다시 조회</button>}</div>;
}
function ApplicationCard({ item, onOpen }: { item: ApplicationItem; onOpen: () => void }) {
  const c = item.cardSummary;
  return <article className="work-card farm-work-card farm-server-application-card">
    <button type="button" className="farm-work-summary" onClick={onOpen}>
      <span className="farm-work-topline"><span className="badge">{item.notSelectedReasonCode === "WORKER_WITHDRAWN" ? "지원 취소" : names[item.displayStatus]} · {item.applicationRound}회차</span><FarmIcon name="arrow" /></span>
      <h3>{day(c.workDate)}</h3><b>{item.title}</b>
      <p>{c.workLocation ? c.workLocation.split(/\s+/).slice(0, 2).join(" ") : "작업지 확인 필요"}</p>
      <p>{c.plannedStartAt && c.plannedEndAt && c.workDate ? timeRange(c.plannedStartAt, c.plannedEndAt, c.workDate) : "근무시간 확인 필요"}</p>
      <p>{c.cropName ?? c.cropCode ?? "작목 확인 필요"}{(c.workTypeName ?? c.workTypeCode) ? " · " + (c.workTypeName ?? c.workTypeCode) : ""}</p>
      <p>{c.workGroupId ? workGroupName(c.workGroupId) : "작업군 확인 필요"}</p>
      <strong>{c.source === "AGREED" ? "약정 일급 " : "일급 "}{money(c.dailyWage)}</strong>
      <span className="farm-application-condition-note">{confirmation(item)}</span>
    </button>
    <div className="farm-work-actions"><details><summary>작업지 확인</summary><p>{c.workLocation ?? "작업지 정보 없음"}</p></details></div>
    {item.displayStatus === "COMPLETED" && <p className="fine">완료일자: {at(item.completedAt)}</p>}
    {item.displayStatus === "CANCELLED" && <p className="fine">{item.cancellationType === "SCHEDULE_CANCELLED" ? "모집 날짜 취소" : "확정 근무 취소"} · {reason(c.reasonCode)}</p>}
    {item.displayStatus === "EARLY_ENDED" && <p className="fine">실제 종료: {at(c.effectiveAt)} · {reason(c.reasonCode)}</p>}
    {item.displayStatus === "NOT_SELECTED" && <p className="fine">{item.notSelectedReasonCode === "WORKER_WITHDRAWN" ? "지원 취소" : "미선정 사유"}: {reason(item.notSelectedReasonCode)}</p>}
  </article>;
}
type Props = { initialApplicationId?: number; withdrawalActions?: FarmApplicationWithdrawal; onWithdrawalChanged?: () => void; confirmationActions?: FarmConditionConfirmation; changeReasonActions?: FarmChangeReason; memberId: number; onCheckSession: () => void; onOpenPosting: (job: FarmJob) => void };
export default function FarmApplicationHistory({ memberId, onCheckSession, onOpenPosting, confirmationActions, changeReasonActions, withdrawalActions, onWithdrawalChanged, initialApplicationId }: Props) {
  const [period, setPeriod] = useState<WorkPeriod>("전체 기간");
  const [direction, setDirection] = useState<WorkPeriodDirection>("past");
  const [custom, setCustom] = useState<WorkDateRange>(() => ({ from: today(), to: today() }));
  const [status, setStatus] = useState<ApplicationFilter>("ALL");
  const [limit, setLimit] = useState(20);
  const [sessionError, setSessionError] = useState<FarmApplicationQueryError | null>(null);
  const [selectedId, setSelectedId] = useState<number | null>(initialApplicationId ?? null);
  const range = workDateRange(period, custom, today(), direction);
  const rangeError = period === "전체 기간" ? "" : workDateRangeError(range);
  const query = useFarmApplicationPage(rangeError ? null : memberId, {
    kind: "list", status, limit, from: period === "전체 기간" ? null : range.from, to: period === "전체 기간" ? null : range.to,
  });
  const withdrawalSession = withdrawalActions?.sessionError;
  if (withdrawalSession?.sessionChanged) return <ApplicationQueryError error={withdrawalSession} onRetry={() => withdrawalActions?.recheckSession()} onCheckSession={onCheckSession} />;
  const sessionBlocked = isApplicationSessionError(query.error);
  if (sessionError) return <ApplicationQueryError error={sessionError} onRetry={query.refresh} onCheckSession={onCheckSession} />;
  return <section className="farm-server-applications" aria-label="내 지원 내역">
    {selectedId !== null && !sessionBlocked && <><button className="text-button" type="button" onClick={() => setSelectedId(null)}>← 지원 목록으로</button>
      <ApplicationDetail key={memberId + ":" + selectedId} memberId={memberId} applicationId={selectedId}
        withdrawalActions={withdrawalActions} onWithdrawalChanged={onWithdrawalChanged} confirmationActions={confirmationActions} changeReasonActions={changeReasonActions} onConfirmationChanged={query.refresh} onSelect={setSelectedId} onSessionBlocked={setSessionError} onCheckSession={onCheckSession} onOpenPosting={onOpenPosting} /></>}
    <div hidden={selectedId !== null && !sessionBlocked}>
      <div className="farm-work-filters">
      <FarmWorkPeriodFilter period={period} range={range} direction={direction} onDirectionChange={setDirection}
        onPeriodChange={value => { if (value === "직접 설정" && period !== "직접 설정") setCustom(range.from ? range : { from: today(), to: today() }); setPeriod(value); }}
        onRangeChange={setCustom} />
      </div>
      <div className="farm-work-result-toolbar">
        <p className="farm-work-result-count">{!rangeError && !query.loading && !query.error ? <>불러온 내역 <strong>{query.items.length}건</strong></> : "지원 내역"}</p>
        <details className="farm-work-info">
          <summary><FarmIcon name="info" /><span>조회 기준 안내</span></summary>
          <p className="farm-query-caption">날짜별 현재 회차만 표시해요. 확정 전은 최신 모집 근무일, 확정 후는 약정 근무일 기준이에요. 근무일 미확인 내역은 전체 기간에서 확인할 수 있어요.</p>
        </details>
        <label className="farm-work-page-size"><select aria-label="조회 개수" value={limit} onChange={event => setLimit(Number(event.target.value))}>
          {[1, 20, 50, 100].map(size => <option key={size} value={size}>{size}건</option>)}</select></label>
      </div>
      <div className="farm-work-status-filter" role="group" aria-label="내 지원 상태 필터">
        {applicationStatuses.map(value => <button type="button" key={value} aria-pressed={status === value} onClick={() => setStatus(value)}>{names[value]}</button>)}
      </div>
      {rangeError ? <p role="alert">{rangeError}</p> : <>
        {query.loading && <p role="status">지원 내역을 불러오고 있어요.</p>}
        {query.error && <ApplicationQueryError error={query.error} onRetry={query.refresh} onCheckSession={onCheckSession} />}
        {!query.loading && !query.error && <>
          {!query.items.length && <p className="farm-empty" role="status">선택한 기간과 상태에 해당하는 지원 내역이 없어요.</p>}
          {query.items.map(item => <ApplicationCard key={item.applicationId} item={item} onOpen={() => setSelectedId(item.applicationId)} />)}
          {query.moreError && <ApplicationQueryError error={query.moreError} onRetry={query.moreError.code === "INVALID_CURSOR" ? query.refresh : () => { void query.loadMore(); }} onCheckSession={onCheckSession} />}
          {query.hasMore && <button type="button" className="secondary" disabled={query.loadingMore} onClick={() => { void query.loadMore(); }}>{query.loadingMore ? "불러오는 중…" : "다음 지원 내역 불러오기"}</button>}
        </>}
      </>}
    </div>
  </section>;
}
export function ConditionPanel({ title, values, changed = [] }: { title: string; values: ConditionValues; changed?: string[] }) {
  function text(field: keyof ConditionValues): string {
    if (values.availability === "UNAVAILABLE" || values.unavailableFields.includes(field)) return "기록 확인 불가";
    if (field === "workDate") return day(values.workDate);
    if (field === "dailyWage") return money(values.dailyWage);
    if (field === "cropCode") return values.cropName ?? values.cropCode ?? "확인 불가";
    if (field === "workTypeCode") return values.workTypeName ?? values.workTypeCode ?? "확인 불가";
    if (field === "workGroupId") return values.workGroupId ? workGroupName(values.workGroupId) : "확인 불가";
    if (field === "breakStartAt" || field === "breakEndAt") {
      if (values.unavailableFields.includes("breakStartAt") || values.unavailableFields.includes("breakEndAt")) return "기록 확인 불가";
      if (values.breakStartAt === null && values.breakEndAt === null) return "휴게 없음";
    }
    if (["plannedStartAt", "plannedEndAt", "breakStartAt", "breakEndAt"].includes(field)) {
      const v = values[field];
      return typeof v === "string" ? v.replace("T", " ") : "시각 확인 불가";
    }
    const value = values[field];
    return value === null || value === undefined ? "확인 불가" : String(value);
  }
  return <section className="farm-application-conditions"><h3>{title}</h3>
    {values.availability !== "AVAILABLE" && <p className="fine">일부 과거 기록을 확인할 수 없어요. 최신 조건으로 보완하지 않아요.</p>}
    <dl>{Object.entries(fields).filter(([field]) => field in values && !(field==="workTypeCode" && values.workTypeCode===null && values.workGroupId!==null && !values.unavailableFields.includes("workTypeCode"))).map(([field, label]) => <div key={field} className={changed.includes(field) ? "farm-condition-changed" : undefined}>
      <dt>{label}{changed.includes(field) ? " · 변경" : ""}</dt><dd>{text(field as keyof ConditionValues)}</dd>
    </div>)}</dl></section>;
}
function ApplicationDetail({ memberId, applicationId, onSelect, onCheckSession, onOpenPosting, onSessionBlocked, confirmationActions, changeReasonActions, onConfirmationChanged, withdrawalActions, onWithdrawalChanged }: Props & { onConfirmationChanged: () => void; applicationId: number; onSelect: (id: number) => void; onSessionBlocked: (error: FarmApplicationQueryError) => void }) {
  const query = useFarmApplicationDetail(memberId, applicationId);
  const detailHeading = useRef<HTMLHeadingElement|null>(null);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [postingBusy, setPostingBusy] = useState(false);
  const [postingError, setPostingError] = useState<{ message: string; status: number | null } | null>(null);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  const data = query.data;
  useLayoutEffect(() => {
    if (isApplicationSessionError(query.error)) onSessionBlocked(query.error!);
    else if (postingError?.status === 401 || postingError?.status === 403)
      onSessionBlocked(new FarmApplicationQueryError(postingError.message, postingError.status));
  }, [query.error, postingError, onSessionBlocked]);
  async function openPosting() {
    if (!data || pending.current) return;
    const controller = new AbortController(); pending.current = controller; setPostingBusy(true); setPostingError(null);
    try {
      const posting = await getFarmPosting(memberId, data.jobPostingId, controller.signal);
      if (!controller.signal.aborted) onOpenPosting(detailCard(posting));
    } catch (error) {
      if (!controller.signal.aborted) setPostingError({ message: error instanceof Error ? error.message : "공고를 불러오지 못했어요.",
        status: error && typeof error === "object" && "status" in error && typeof error.status === "number" ? error.status : null });
    } finally { if (!controller.signal.aborted) { pending.current = null; setPostingBusy(false); } }
  }
  if (query.loading && !data) return <p role="status">지원 상세를 불러오고 있어요.</p>;
  if (query.error && (!data || isApplicationSessionError(query.error))) return <ApplicationQueryError error={query.error} onRetry={query.refresh} onCheckSession={onCheckSession} />;
  if (postingError?.status === 401 || postingError?.status === 403) return <ApplicationQueryError error={postingError} onRetry={() => { void openPosting(); }} onCheckSession={onCheckSession} />;
  if (!data) return null;
  const assignment = data.assignment;
  const location = assignment ? assignment.agreedConditions : data.latestConditions;
  return <article className="farm-application-detail">
    {query.loading && <p role="status">최신 지원 상세를 확인하고 있어요.</p>}
    {query.error && <ApplicationQueryError error={query.error} onRetry={query.refresh} onCheckSession={onCheckSession} />}
    <h2 ref={detailHeading} tabIndex={-1}>{data.title}</h2><span className="badge">{data.notSelectedReasonCode === "WORKER_WITHDRAWN" ? "지원 취소" : names[data.displayStatus]} · {data.applicationRound}회차 · {data.current ? "현재 회차" : "과거 회차"}</span>
    <p>지원 번호 {data.applicationId}</p>
    <p>지원일시: {data.appliedAt ? at(data.appliedAt) : (data.legacyAppliedAt?.replace("T", " ") ?? "기록 없음") + " (기존 기록 · 시간대 미확인)"}</p>
    <p role="status">{confirmation(data)}</p>
    <p>지원 당시 조건 버전 {data.appliedTermsVersion ?? "미확인"} · 최신 조건 버전 {data.latestTermsVersion}</p>
    {data.conditionConfirmation.acknowledgedAt && <p>{data.conditionConfirmation.acknowledgedTermsVersion===data.latestTermsVersion?"최신 조건 확인일시":data.conditionConfirmation.acknowledgedTermsVersion!==null?"버전 "+data.conditionConfirmation.acknowledgedTermsVersion+" 조건 확인일시":"과거 조건 확인일시 (버전 미확인)"}: {at(data.conditionConfirmation.acknowledgedAt)}</p>}
    {!data.comparisonComplete && <p className="farm-query-caption">비교할 수 없는 기록이 있어 조건이 모두 같다고 판단할 수 없어요.</p>}
    <p>변경 항목: {data.changedFields.length ? data.changedFields.map(x => fields[x] ?? x).join(", ") : data.comparisonComplete ? "비교 가능한 항목의 변경 없음" : "변경 확인이 제한돼요."}</p>
    {data.unavailableComparisonFields.length > 0 && <p>비교 불가: {data.unavailableComparisonFields.map(x => fields[x] ?? x).join(", ")}</p>}
    <button type="button" className="secondary" disabled={postingBusy} onClick={() => { void openPosting(); }}>{postingBusy ? "공고 조회 중…" : "원래 공고 보기"}</button>
    {postingError && <ApplicationQueryError error={postingError} onRetry={() => { void openPosting(); }} onCheckSession={onCheckSession} />}
    <div className="farm-application-comparison"><ConditionPanel title="지원 당시 조건" values={data.appliedConditions} changed={data.changedFields} />
      <ConditionPanel title="최신 모집 조건" values={data.latestConditions} changed={data.changedFields} /></div>
    {confirmationActions&&<FarmConditionConfirmationPanel memberId={memberId} data={data} actions={confirmationActions} onChanged={()=>{query.refresh();onConfirmationChanged();}} onCheckSession={onCheckSession} onSessionBlocked={onSessionBlocked}/>}
    {assignment && <section><h3>확정 근무</h3><p>확정일시: {at(assignment.confirmedAt)}</p>
      {assignment.completedAt && <p>완료일자: {at(assignment.completedAt)}</p>}
      {assignment.completedAt && <FarmSalaryPaymentPanel key={memberId + ':' + assignment.assignmentId} memberId={memberId} role="WORKER" assignmentId={assignment.assignmentId} onCheckSession={onCheckSession} />}
      <ConditionPanel title="확정 당시 약정 조건" values={assignment.agreedConditions} />
      {assignment.change && !changeReasonActions && <section><h3>{assignment.change.changeType === "CANCELLED" ? "근무 취소" : "조기 종료"} 기록</h3>
        <p>사유: {reason(assignment.change.reasonCode)}{assignment.change.weatherReasonCode ? " · " + reason(assignment.change.weatherReasonCode) : ""}</p>
        <p>{assignment.change.reasonDetail ?? "상세 설명 없음"}</p>
        <p>실제 적용일시: {at(assignment.change.effectiveAt)}</p><p>최초 기록일시: {at(assignment.change.recordedAt)}</p><p>수정일시: {at(assignment.change.updatedAt)}</p>
      </section>}
      {assignment.change && changeReasonActions && <FarmChangeReasonPanel key={memberId+":"+assignment.assignmentId} memberId={memberId} assignmentId={assignment.assignmentId} editable={false} actions={changeReasonActions} onCheckSession={onCheckSession} onSessionBlocked={e=>onSessionBlocked(new FarmApplicationQueryError(e.message,e.status))} onChanged={query.refresh}/>}
    </section>}
    {data.displayStatus === "NOT_SELECTED" && <p>{data.notSelectedReasonCode === "WORKER_WITHDRAWN" ? "지원 취소" : "미선정 사유"}: {reason(data.notSelectedReasonCode)}</p>}
    {location.workLocation && <FarmWorkplaceMap address={location.workLocation} registeredPin={typeof location.latitude === "number" && typeof location.longitude === "number" ? { latitude: location.latitude, longitude: location.longitude } : undefined} />}
    {withdrawalActions && <FarmApplicationWithdrawalPanel focusReturn={detailHeading} memberId={memberId} data={data} refreshing={query.loading || !!query.error} actions={withdrawalActions} onChanged={() => { query.refresh(); onConfirmationChanged(); onWithdrawalChanged?.(); }} />}
    <p className="fine">상세 조회만으로 조건에 동의하거나 지원을 취소하지 않아요. 확정 후 근무 취소는 별도 절차예요.</p>
    <button type="button" className="secondary" onClick={() => setHistoryOpen(value => !value)}>{historyOpen ? "과거 회차 접기" : "과거 지원 회차 보기"}</button>
    {historyOpen && <PastApplications memberId={memberId} applicationId={applicationId} onSelect={onSelect} onSessionBlocked={onSessionBlocked} onCheckSession={onCheckSession} />}
  </article>;
}
function PastApplications({ memberId, applicationId, onSelect, onCheckSession, onSessionBlocked }: { memberId: number; applicationId: number; onSelect: (id: number) => void; onCheckSession: () => void; onSessionBlocked: (error: FarmApplicationQueryError) => void }) {
  const query = useFarmApplicationPage(memberId, { kind: "history", applicationId });
  useLayoutEffect(() => { if (isApplicationSessionError(query.error)) onSessionBlocked(query.error!); }, [query.error, onSessionBlocked]);
  return <section className="farm-application-past" aria-label="과거 지원 회차">
    <h3>같은 일정의 과거 지원 회차</h3>
    {query.loading && <p role="status">과거 회차를 불러오고 있어요.</p>}
    {query.error && <ApplicationQueryError error={query.error} onRetry={query.refresh} onCheckSession={onCheckSession} />}
    {!query.loading && !query.error && <>
      {query.currentApplicationId && query.currentApplicationId !== applicationId && <button type="button" className="secondary" onClick={() => onSelect(query.currentApplicationId!)}>현재 회차 상세 보기</button>}
      {!query.items.length && <p className="farm-empty">이전 지원 이력이 없어요.</p>}
      {query.items.map(item => <ApplicationCard key={item.applicationId} item={item} onOpen={() => onSelect(item.applicationId)} />)}
      {query.moreError && <ApplicationQueryError error={query.moreError} onRetry={query.moreError.code === "INVALID_CURSOR" ? query.refresh : () => { void query.loadMore(); }} onCheckSession={onCheckSession} />}
      {query.hasMore && <button type="button" className="secondary" disabled={query.loadingMore} onClick={() => { void query.loadMore(); }}>{query.loadingMore ? "불러오는 중…" : "과거 회차 더 보기"}</button>}
    </>}
  </section>;
}
