import {useFarmBackAction} from "../hooks/useFarmBackAction";
import {useFarmScrollMemory} from "../hooks/useFarmScrollMemory";
import FarmPostingRegionPanel from "./FarmPostingRegionPanel";
import FarmIcon from "./FarmIcon";
import { useState } from "react";
import FarmRecruitmentClosePanel from "./FarmRecruitmentClosePanel";
import FarmWorkCancelAllPanel from "./FarmWorkCancelAllPanel";
import type { FarmWorkCancelAll } from "../hooks/useFarmWorkCancelAll";
import type { FarmRecruitmentClose } from "../hooks/useFarmRecruitmentClose";
import type { FarmEarlyEnd } from "../hooks/useFarmEarlyEnd";
import type { FarmWorkCompletion } from "../hooks/useFarmWorkCompletion";
import type { FarmWorkCancellation } from "../hooks/useFarmWorkCancellation";
import type { FarmSelection } from "../hooks/useFarmSelection";
import type { FarmChangeReason } from "../hooks/useFarmChangeReason";
import type { FarmScheduleUpdate } from "../hooks/useFarmScheduleUpdate";
import FarmScheduleUpdatePanel from "./FarmScheduleUpdatePanel";
import FarmWorkGroupUpdatePanel from "./FarmWorkGroupUpdatePanel";
import FarmScheduleCancellationPanel from "./FarmScheduleCancellationPanel";
import type { FarmScheduleCancellation } from "../hooks/useFarmScheduleCancellation";

import type { FarmPostingRegion } from "../hooks/useFarmPostingRegion";
import type { FarmWorkGroupUpdate } from "../hooks/useFarmWorkGroupUpdate";
import FarmApplicants from "./FarmApplicants";
import FarmPostingApplicants from "./FarmPostingApplicants";
import type {PostingApplicantView} from "./FarmPostingApplicants";
import { FarmJobOverview } from "./FarmDiscovery";
import FarmWorkplaceMap from "./FarmWorkplaceMap";
import { WorkplaceWeather } from "../../weather/TodayWeather";
import { employerPostingCard } from "../model/farmEmployerJobPresentation";
import { timeRange, workGroupName } from "../model/farmJobPresentation";
import type { FarmEmployerJobsQuery } from "../hooks/useFarmEmployerJobs";

export function FarmEmployerQueryNotice({ query, onCheckSession, compact = false }: { query: FarmEmployerJobsQuery; onCheckSession: () => void; compact?: boolean }) {
  const session = query.error?.sessionChanged || query.error?.status === 401 || query.error?.status === 403;
  return <div className="farm-employer-query">
    {query.loading && <p className="farm-query-notice" role="status">내 공고와 모집 현황을 불러오고 있어요.</p>}
    {query.error && <div className="farm-auth-error" role="alert"><p>{query.error.message}</p>
      <button type="button" className="secondary" onClick={session ? onCheckSession : query.refresh}>{session ? "로그인 상태 다시 확인" : "다시 조회"}</button></div>}
    {!compact && query.data && <p className="fine">조회 기준: {new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" }).format(new Date(query.data.asOf))} (한국 시간)</p>}
    {!compact && !query.error && <button type="button" className="secondary" disabled={query.loading} onClick={query.refresh}>내 공고 새로고침</button>}
  </div>;
}
const names = { OPEN: "모집 열림", PAUSED: "일시중단", CLOSED: "마감", REMOVED: "모집 취소" };
export default function FarmEmployerPostingDetail({ query, postingId, memberId, onBack, onCheckSession, selectionActions, recruitmentCloseActions, earlyEndActions, scheduleUpdateActions, workGroupUpdateActions, scheduleCancellationActions, postingRegionActions, completionActions, workCancellationActions, workCancelAllActions, changeReasonActions, initialApplicant }: {
  initialApplicant?: { scheduleId:number;workDate:string;title:string;applicationId:number };
  scheduleUpdateActions?: FarmScheduleUpdate;
  scheduleCancellationActions?: FarmScheduleCancellation;
  workGroupUpdateActions?: FarmWorkGroupUpdate;
  postingRegionActions?: FarmPostingRegion;
  completionActions?: FarmWorkCompletion;
  changeReasonActions?: FarmChangeReason;
  selectionActions?: FarmSelection;
  recruitmentCloseActions?: FarmRecruitmentClose;
  earlyEndActions?: FarmEarlyEnd;
  workCancellationActions?: FarmWorkCancellation;
  workCancelAllActions?: FarmWorkCancelAll;
  query: FarmEmployerJobsQuery; postingId: number; memberId: number; onBack: () => void; onCheckSession: () => void;
}) {
  const [selection, setSelection] = useState<{ postingId: number; scheduleId: number; workDate: string; title: string; applicationId?:number } | null>(()=>initialApplicant?{postingId,...initialApplicant}:null);
  const [grouped,setGrouped]=useState(false);
  useFarmBackAction(selection?()=>setSelection(null):grouped?()=>setGrouped(false):null,10);
  useFarmScrollMemory(`${memberId}:${postingId}`,selection?`date:${selection.scheduleId}:${selection.applicationId??"list"}`:grouped?"grouped":"posting");
  const [groupView,setGroupView]=useState<PostingApplicantView>({status:"ALL",limit:20,cursor:null});
  const posting = query.data?.jobPostings.find(x => x.jobPostingId === postingId);
  const actionSessionError = [
    scheduleUpdateActions?.sessionError,
    scheduleCancellationActions?.sessionError,
    workGroupUpdateActions?.sessionError,
    postingRegionActions?.sessionError,
    completionActions?.sessionError,
    earlyEndActions?.sessionError,
    workCancellationActions?.sessionError,
    workCancelAllActions?.sessionError,
    recruitmentCloseActions?.sessionError,
  ].find(error => error?.sessionChanged) ?? recruitmentCloseActions?.sessionError;

  const actionBusy = !!(
    recruitmentCloseActions?.busy ||
    scheduleUpdateActions?.busy ||
    scheduleCancellationActions?.busy ||
    workGroupUpdateActions?.busy ||
    postingRegionActions?.busy ||
    completionActions?.busy ||
    earlyEndActions?.busy ||
    workCancellationActions?.busy ||
    workCancelAllActions?.busy
  );
  const closeSessionNotice = <section className="farm-auth-error" aria-label="모집 현황 로그인 확인">
    <p role={actionSessionError ? "alert" : "status"}>{actionSessionError?.message ?? "로그인 상태를 확인하고 있어요."}</p>
    {actionSessionError && <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>}
  </section>;
  // 실제 인증·회원 변경은 전체를 가린다. 포커스 복귀 확인만으로 선정 화면을 언마운트하지 않는다.
  if (actionSessionError?.sessionChanged) return closeSessionNotice;
  if (query.error?.sessionChanged) return <FarmEmployerQueryNotice compact query={query} onCheckSession={onCheckSession} />;
  const selectedDate = selection?.postingId===postingId && (!query.data || posting) ? selection : null;
  if (selectedDate) return <article className="farm-job-detail farm-employer-job-detail farm-date-applicant-page">
    <FarmEmployerQueryNotice compact query={query} onCheckSession={onCheckSession} />
    <h2>{posting?.title??selectedDate.title}</h2>
    <FarmApplicants key={memberId + ":" + postingId + ":" + selectedDate.scheduleId} memberId={memberId} postingId={postingId}
      onRefresh={query.refresh} backLabel={grouped?"← 지원자별 보기로":"← 날짜별 모집 현황으로"} scheduleId={selectedDate.scheduleId} initialApplicationId={selectedDate.applicationId} workDate={selectedDate.workDate} selectionActions={selectionActions} changeReasonActions={changeReasonActions} earlyEndActions={earlyEndActions} completionActions={completionActions} workCancellationActions={workCancellationActions} onSelectionChanged={query.refresh} onBack={() => setSelection(null)} onCheckSession={onCheckSession} />
  </article>;
  if(grouped&&posting)return <FarmPostingApplicants key={memberId+":"+postingId} memberId={memberId} postingId={postingId} title={posting.title} viewState={groupView} onViewStateChange={setGroupView} onBack={()=>setGrouped(false)} onCheckSession={onCheckSession} onOpen={date=>setSelection({postingId,scheduleId:date.workScheduleId,workDate:date.workDate,title:posting.title,applicationId:date.applicationId})}/>;
  return <article className="farm-job-detail farm-employer-job-detail">
    <FarmEmployerQueryNotice compact query={query} onCheckSession={onCheckSession} />
    {query.data && !posting && <div className="farm-query-notice" role="alert"><p>내 공고에서 이 공고를 찾을 수 없어요. 목록을 다시 확인해 주세요.</p>
      <button type="button" className="secondary" onClick={onBack}>내 공고로 돌아가기</button></div>}
    {posting && <>
      <FarmJobOverview job={employerPostingCard(posting, String(memberId))} openDays={posting.schedules.filter(x => x.recruiting).length} collapsible />

      {!posting.districtCode && postingRegionActions && <FarmPostingRegionPanel key={memberId + ":" + postingId} memberId={memberId} postingId={postingId} sourceLoading={query.loading} sourceToken={posting} actions={{ ...postingRegionActions, busy: actionBusy }} onChanged={query.refresh} />}
      <section className="farm-detail-dates" aria-label="날짜별 모집 현황">
        <div className="farm-employer-dates-heading"><h3>날짜별 모집 현황</h3><button type="button" className="farm-results-refresh" aria-label="내 공고 새로고침" title="내 공고 새로고침" disabled={query.loading || !!query.error} onClick={query.refresh}><FarmIcon name="refresh" /></button></div>
        {posting.schedules.map(row => <section className="farm-employer-schedule" key={row.workScheduleId} aria-label={row.workDate + " 모집 현황"}>
          <h4>{row.workDate.replaceAll("-", ".")} <span className="badge">{row.recruiting ? "모집 중" : names[row.status]}</span></h4>

          <div className="farm-employer-time-info"><p>근무 {row.plannedStartAt && row.plannedEndAt ? timeRange(row.plannedStartAt, row.plannedEndAt, row.workDate) : "시각 확인 필요"} ({posting.timeZone || "시간대 확인 필요"})</p>
          <p>무급 휴게 {row.breakStartAt && row.breakEndAt ? timeRange(row.breakStartAt, row.breakEndAt, row.workDate) : "없음"}</p></div>
          <dl className="farm-employer-counts"><div><dt>지원자</dt><dd>{row.applicantCount}명</dd></div><div><dt>지원 대기</dt><dd>{row.pendingCount}명</dd></div>
            <div><dt>확정 인원</dt><dd>{row.confirmedCount}명</dd></div><div><dt>남은 정원</dt><dd>{row.remainingSlots}명</dd></div></dl>
          {scheduleUpdateActions && query.data && <FarmScheduleUpdatePanel key={"schedule-edit:" + memberId + ":" + postingId + ":" + row.workScheduleId} memberId={memberId} postingId={postingId} scheduleId={row.workScheduleId}
            snapshot={{ postingId, timeZone: posting.timeZone, asOf: query.data.asOf, schedule: row }} actions={{...scheduleUpdateActions, busy:actionBusy}} onChanged={query.refresh} onCheckSession={onCheckSession} />}
          <button type="button" className="secondary" onClick={() => setSelection({ postingId, scheduleId: row.workScheduleId, workDate: row.workDate, title: posting.title })}>이 날짜 지원자 조회</button>
          {recruitmentCloseActions && <FarmRecruitmentClosePanel key={memberId + ":" + postingId + ":" + row.workScheduleId} memberId={memberId} postingId={postingId} scheduleId={row.workScheduleId} title={posting.title} status={row.status} actions={{...recruitmentCloseActions, busy:actionBusy}} onChanged={query.refresh} onCheckSession={onCheckSession} />}
          {scheduleCancellationActions && query.data && <FarmScheduleCancellationPanel key={"schedule-cancel:" + memberId + ":" + postingId + ":" + row.workScheduleId}
            memberId={memberId} postingId={postingId} scheduleId={row.workScheduleId} snapshot={{ posting, schedule: row, asOf: query.data.asOf }}
            sourceLoading={query.loading} actions={{ ...scheduleCancellationActions, busy: actionBusy }} onChanged={query.refresh} />}
          {workCancelAllActions && <FarmWorkCancelAllPanel key={"cancel-all:" + memberId + ":" + postingId + ":" + row.workScheduleId} memberId={memberId} postingId={postingId} scheduleId={row.workScheduleId} title={posting.title} status={row.status} actions={{...workCancelAllActions, busy:actionBusy}} onChanged={query.refresh} onCheckSession={onCheckSession} />}
        </section>)}

        <button type="button" className="secondary" disabled={actionBusy} onClick={()=>setGrouped(true)}>공고 지원자별 보기</button>
        <dl className="farm-posting-stats"><div><dt>지원자</dt><dd>{posting.applicantCount}명</dd></div><div><dt>지원 대기</dt><dd>{posting.pendingCount}명</dd></div></dl>

        {workGroupUpdateActions && query.data ? <FarmWorkGroupUpdatePanel hideStartedControl key={"work-group:" + memberId + ":" + postingId} memberId={memberId} postingId={postingId}
          snapshot={{ posting, asOf: query.data.asOf }} sourceLoading={query.loading} actions={{ ...workGroupUpdateActions, busy:actionBusy }} onChanged={query.refresh} />
          : <p className="farm-posting-workgroup"><span>작업군</span><strong>{workGroupName(posting.workGroupId)}</strong></p>}
        {!posting.schedules.length && <p className="farm-empty">등록된 근무일이 없어요.</p>}

      </section>
      <FarmWorkplaceMap address={posting.workLocation} registeredPin={posting.latitude !== null && posting.longitude !== null ? { latitude: posting.latitude, longitude: posting.longitude } : undefined} />
      <WorkplaceWeather address={posting.workLocation} />
    </>}
  </article>;
}
