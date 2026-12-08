import FarmApplicantResume from "./FarmApplicantResume";
import {useFarmBackAction} from "../hooks/useFarmBackAction";
import FarmIcon from "./FarmIcon";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { FarmApplicantError, getApplicantContact, getApplicantDetail, getApplicants } from "../api/farmApplicantApi";
import type { Applicant, ApplicantContact, ApplicantDetail, ApplicantFilter } from "../api/farmApplicantApi";
import { useApplicantResource } from "../hooks/useFarmApplicants";
import FarmApplicantSelection from "./FarmApplicantSelection";
import type { FarmSelection } from "../hooks/useFarmSelection";
import FarmApplicantEarlyEnd from "./FarmApplicantEarlyEnd";
import type { FarmEarlyEnd } from "../hooks/useFarmEarlyEnd";
import FarmApplicantCompletion from "./FarmApplicantCompletion";
import type { FarmWorkCompletion } from "../hooks/useFarmWorkCompletion";
import FarmApplicantCancellation from "./FarmApplicantCancellation";
import type { FarmWorkCancellation } from "../hooks/useFarmWorkCancellation";
import { ConditionPanel } from "./FarmApplicationHistory";
import FarmChangeReasonPanel from "./FarmChangeReasonPanel";
import type { FarmChangeReason } from "../hooks/useFarmChangeReason";

const labels:Record<string,string>={PENDING:"지원 대기",ALL:"전체",SELECTED:"선정",WITHDRAWN:"지원 취소",NOT_SELECTED:"미선정",CONFIRMED:"근무 확정",CANCELLED:"취소",EARLY_ENDED:"조기 종료",COMPLETED:"완료",UNKNOWN:"확인 필요"};
const reasons:Record<string,string>={WORKER_WITHDRAWN:"근로자 지원 취소",RECRUITMENT_CLOSED:"모집 마감",WORK_CANCELLED:"날짜 전체 작업 취소",WORK_CANCELLED_ALL:"날짜 전체 작업 취소"};
const fieldNames:Record<string,string>={workDate:"근무일",timeZone:"시간대",workLocation:"작업지",latitude:"위도",longitude:"경도",cropCode:"작목",workTypeCode:"작업 유형",workGroupId:"작업군",description:"작업 내용",headcount:"모집 인원",dailyWage:"일급",plannedStartAt:"시작",plannedEndAt:"종료",breakStartAt:"휴게 시작",breakEndAt:"휴게 종료"};
const at=(value:string|null)=>value?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(value)):"기록 없음";
function applied(a:Applicant){return a.appliedAt?at(a.appliedAt): (a.legacyAppliedAt?.replace("T"," ")??"기록 없음")+" (기존 기록 · 시간대 미확인)";}
function confirmation(a:Applicant){return a.conditionComparisonStatus==="UNKNOWN"?"일부 조건 비교 불가":a.conditionComparisonStatus==="UNCHANGED"?"지원 당시 조건과 동일":a.conditionConfirmation.latestTermsConfirmed?"조건 변경 · 최신 조건 확인됨":"조건 변경 · 근로자 재확인 필요";}
export function ApplicantError({error,onRetry,onCheckSession}:{error:FarmApplicantError;onRetry:()=>void;onCheckSession:()=>void}){
 return <div className="farm-auth-error" role="alert"><p>{error.message}</p><button type="button" className="secondary" onClick={error.sessionChanged?onCheckSession:onRetry}>{error.sessionChanged?"로그인 상태 확인":"다시 조회"}</button></div>;
}
type Scope={memberId:number;postingId:number;scheduleId:number;onCheckSession:()=>void};
export default function FarmApplicants({memberId,postingId,scheduleId,workDate,onBack,onCheckSession,selectionActions,changeReasonActions,onSelectionChanged,earlyEndActions,completionActions,workCancellationActions,initialApplicationId,backLabel,onRefresh}:Scope&{workDate:string;onRefresh?:()=>void;initialApplicationId?:number;backLabel?:string;onBack:()=>void;selectionActions?:FarmSelection;changeReasonActions?:FarmChangeReason;onSelectionChanged?:()=>void;earlyEndActions?:FarmEarlyEnd;completionActions?:FarmWorkCompletion;workCancellationActions?:FarmWorkCancellation}){
 const [status,setStatus]=useState<ApplicantFilter>("ALL"),[limit,setLimit]=useState(20),[cursor,setCursor]=useState<string|null>(null);
 const [selected,setSelected]=useState<number|null>(initialApplicationId??null),[blocked,setBlocked]=useState<FarmApplicantError|null>(null);
 useFarmBackAction(selected!==null?()=>{if(initialApplicationId!==undefined)onBack();else setSelected(null);}:null,20);
 const read=useCallback((signal:AbortSignal)=>getApplicants(memberId,postingId,scheduleId,status,limit,cursor,signal),[memberId,postingId,scheduleId,status,limit,cursor]);
 const query=useApplicantResource(read);
 const session=blocked??(query.error?.sessionChanged?query.error:null);
 function reset(){setSelected(null);if(cursor===null)query.refresh();else setCursor(null);}
 if(session)return <ApplicantError error={session} onRetry={reset} onCheckSession={onCheckSession}/>;
 const changeSessionError = [
   completionActions?.sessionError,
   earlyEndActions?.sessionError,
   workCancellationActions?.sessionError,
 ].find(error => error?.sessionChanged);

 if(changeSessionError)return <ApplicantError error={new FarmApplicantError(changeSessionError.message,changeSessionError.status,changeSessionError.code,true)} onRetry={reset} onCheckSession={onCheckSession}/>;
 return <section className="farm-server-applicants" aria-label="날짜별 지원자 명단">
  <div className="farm-date-applicant-heading"><button type="button" className="farm-date-applicant-back" aria-label={backLabel??"← 날짜별 모집 현황으로"} onClick={onBack}><span aria-hidden="true">‹</span></button><h3>{(query.data?.workDate??workDate).replaceAll("-",".")} 지원자</h3><button type="button" className="farm-results-refresh" aria-label={onRefresh?"내 공고 새로고침":"지원자 새로고침"} disabled={query.loading} onClick={()=>{if(selected===null)reset();else query.refresh();onRefresh?.();}}><FarmIcon name="refresh" /></button></div>
  {selected!==null?<><button type="button" className="secondary" onClick={()=>{setSelected(null);query.refresh();}}>지원자 목록으로</button>
   <ApplicantDetailView key={memberId+":"+postingId+":"+scheduleId+":"+selected} memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicationId={selected} onCheckSession={onCheckSession} onSessionBlocked={setBlocked} selectionActions={selectionActions} changeReasonActions={changeReasonActions} earlyEndActions={earlyEndActions} completionActions={completionActions} workCancellationActions={workCancellationActions} recruitmentStatus={query.data?.recruitmentStatus} remainingSlots={query.data?.remainingSlots} onChanged={()=>{query.refresh();onSelectionChanged?.();}}/></>:<>
   <div className="farm-segmented farm-applicant-filters" role="group" aria-label="지원 상태 필터">{(["ALL","PENDING","NOT_SELECTED","SELECTED"] as const).map(value=><button type="button" key={value} aria-pressed={status===value} onClick={()=>{setStatus(value);setCursor(null);}}>{labels[value]}</button>)}</div>
   <label className="farm-query-caption">조회 인원<select value={limit} onChange={e=>{setLimit(Number(e.currentTarget.value));setCursor(null);}}>{[20,50,100].map(n=><option value={n} key={n}>{n}명</option>)}</select></label>
   {query.loading&&<p role="status">지원자 명단을 불러오고 있어요.</p>}
   {query.error&&<ApplicantError error={query.error} onRetry={query.error.code==="INVALID_CURSOR"?reset:query.refresh} onCheckSession={onCheckSession}/>}
   {query.data&&<>
    <dl className="farm-date-applicant-counts">{[["정원",query.data.headcount],["확정",query.data.confirmedCount],["남은 자리",query.data.remainingSlots]].map(([label,count])=><div key={label}><dt>{label}</dt><dd>{count}명</dd></div>)}</dl>
    {!query.data.items.length&&<p className="farm-empty" role="status">선택한 상태의 지원자가 없어요.</p>}
    {query.data.items.map(a=><button type="button" className="farm-management-applicant" key={a.applicationId} onClick={()=>setSelected(a.applicationId)}>
      <span><strong>{a.name||"이름 미등록"}</strong><small>{a.maskedPhone??(a.phoneState==="NOT_REGISTERED"?"연락처 미등록":"연락처 형식 확인 필요")}</small><small>지원일시: {applied(a)} · {a.applicationRound}회차</small><small>{confirmation(a)}</small></span>
      <span className="badge">{a.notSelectedReasonCode==="WORKER_WITHDRAWN"?"지원 취소":labels[a.workStatus??a.status]??"상태 확인 필요"}</span>
    </button>)}
    {query.data.hasMore&&<button type="button" className="secondary" onClick={()=>setCursor(query.data!.nextCursor)}>다음 페이지</button>}
   </>}
  </>}
 </section>;
}
function ApplicantDetailView({memberId,postingId,scheduleId,applicationId,onCheckSession,onSessionBlocked,selectionActions,changeReasonActions,recruitmentStatus,remainingSlots,onChanged,earlyEndActions,completionActions,workCancellationActions}:Scope&{applicationId:number;onSessionBlocked:(e:FarmApplicantError)=>void;selectionActions?:FarmSelection;changeReasonActions?:FarmChangeReason;recruitmentStatus?:string;remainingSlots?:number;onChanged:()=>void;earlyEndActions?:FarmEarlyEnd;completionActions?:FarmWorkCompletion;workCancellationActions?:FarmWorkCancellation}){
 const read=useCallback((signal:AbortSignal)=>getApplicantDetail(memberId,postingId,scheduleId,applicationId,signal),[memberId,postingId,scheduleId,applicationId]);
 const query=useApplicantResource(read);
 const [changeTarget,setChangeTarget]=useState<number|null>(null);
 // 식별자만 보관한다. 조회 중 이전 이름·연락처·약정을 되살리지 않는다.
 const latestTarget=query.data?.assignment?.change?query.data.assignment.assignmentId:null;
 if(query.data&&latestTarget!==changeTarget)setChangeTarget(latestTarget);
 useLayoutEffect(()=>{if(query.error?.sessionChanged)onSessionBlocked(query.error);},[query.error,onSessionBlocked]);

 const changeBusy=!!(earlyEndActions?.busy||workCancellationActions?.busy||completionActions?.busy);

 const earlyEnd=(data:ApplicantDetail|null)=>earlyEndActions&&<FarmApplicantEarlyEnd memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicationId={applicationId} applicant={data} actions={{...earlyEndActions,busy:changeBusy}} onChanged={()=>{query.refresh();onChanged();}} onCheckSession={onCheckSession}/>;

 const cancellation=(data:ApplicantDetail|null)=>workCancellationActions&&<FarmApplicantCancellation memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicationId={applicationId} applicant={data} actions={{...workCancellationActions,busy:changeBusy}} onChanged={()=>{query.refresh();onChanged();}} onCheckSession={onCheckSession}/>;
 const a=query.data,target=a?latestTarget:changeTarget;
 // 같은 상세의 조회 세대가 바뀌어도 쓰기 패널은 같은 위치·키로 유지한다.
 // 이름·연락처·약정은 조회 중 제거하고, 인증 차단과 실제 이탈에서만 패널을 내린다.
 return <div className="farm-applicant-detail-host">
  {query.loading&&<p role="status">지원자 상세를 불러오고 있어요.</p>}
  {query.error&&<ApplicantError error={query.error} onRetry={query.refresh} onCheckSession={onCheckSession}/>}
  {a&&<article key="detail-information" className="farm-applicant-detail" aria-label="지원자 상세">
  <h3>{a.name||"이름 미등록"}</h3><p>{a.notSelectedReasonCode==="WORKER_WITHDRAWN"?"지원 취소":labels[a.status]??"상태 확인 필요"} · {a.applicationRound}회차 · 지원 번호 {a.applicationId}</p>
  <p>연락처: {a.maskedPhone??(a.phoneState==="NOT_REGISTERED"?"미등록":"형식 확인 필요")}</p><p>지원일시: {applied(a)}</p>
  {a.canViewContact?<FarmApplicantResume memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicationId={applicationId} workerId={a.workerId} onCheckSession={onCheckSession} onSessionBlocked={onSessionBlocked}/>:<section aria-label="지원자 이력서"><h4>이력서·경력</h4><p>현재 지원 상태에서는 이력서를 조회할 수 없어요.</p></section>}
  <p role="status">{confirmation(a)}</p><p>지원 당시 조건 버전 {a.appliedTermsVersion??"미확인"} · 최신 버전 {a.latestTermsVersion}</p>
  {a.conditionConfirmation.acknowledgedAt&&<p>{a.conditionConfirmation.acknowledgedTermsVersion===a.latestTermsVersion?"최신 조건 확인일시":a.conditionConfirmation.acknowledgedTermsVersion!==null?"버전 "+a.conditionConfirmation.acknowledgedTermsVersion+" 조건 확인일시":"과거 조건 확인일시 (버전 미확인)"}: {at(a.conditionConfirmation.acknowledgedAt)}</p>}
  {a.notSelectedReasonCode&&<p>미선정 사유: {reasons[a.notSelectedReasonCode]??"사유 정보 확인 필요"}</p>}
  {!a.comparisonComplete&&<p className="farm-query-caption">확인할 수 없는 기록이 있어 조건이 모두 같다고 판단할 수 없어요.</p>}
  <p>변경 항목: {a.changedFields.length?a.changedFields.map(x=>fieldNames[x]??"기타 조건").join(", "):a.comparisonComplete?"비교 가능한 항목의 변경 없음":"변경 확인이 제한돼요."}</p>
  {a.unavailableComparisonFields.length>0&&<p>비교 불가: {a.unavailableComparisonFields.map(x=>fieldNames[x]??"기타 조건").join(", ")}</p>}
  <div className="farm-application-comparison"><ConditionPanel title="지원 당시 조건" values={a.appliedConditions} changed={a.changedFields}/><ConditionPanel title="최신 모집 조건" values={a.latestConditions} changed={a.changedFields}/></div>
  {a.assignment&&<section><h3>확정 근무</h3><p>확정일시: {at(a.assignment.confirmedAt)}</p>{a.assignment.completedAt&&<p>완료일자: {at(a.assignment.completedAt)}</p>}
    <ConditionPanel title="확정 당시 약정 조건" values={a.assignment.agreedConditions}/>
    {a.assignment.change&&<p>{a.assignment.change.changeType==="CANCELLED"?"근무 취소":"조기 종료"} · 발생일시 {at(a.assignment.change.effectiveAt)}</p>}</section>}
  </article>}
  {!query.error?.sessionChanged&&<div key="work-change-panel">
    {completionActions&&<FarmApplicantCompletion memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicationId={applicationId} applicant={a} detailGeneration={query.generation} actions={{...completionActions,busy:changeBusy}} onChanged={()=>{query.refresh();onChanged();}} onCheckSession={onCheckSession}/>}
    {cancellation(a)}
    {earlyEnd(a)}
  </div>}
  <div key="change-reason-panel">{!query.error?.sessionChanged&&target!==null&&changeReasonActions&&<FarmChangeReasonPanel key={memberId+":EMPLOYER:"+target} memberId={memberId} assignmentId={target} editable actions={changeReasonActions} onCheckSession={onCheckSession} onSessionBlocked={e=>onSessionBlocked(new FarmApplicantError(e.message,e.status,e.code,true))} onChanged={()=>{query.refresh();onChanged();}}/>}</div>
  {a&&<section key="detail-controls" className="farm-applicant-detail-controls" aria-label="지원자 상세 조작">
  {selectionActions&&<fieldset className="farm-selection-controls" disabled={changeBusy}><FarmApplicantSelection memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicant={a} actions={selectionActions} recruitmentStatus={recruitmentStatus} remainingSlots={remainingSlots} onChanged={()=>{query.refresh();onChanged();}} onSessionBlocked={onSessionBlocked} onCheckSession={onCheckSession}/></fieldset>}
  <ApplicantContactView key={a.applicationId} memberId={memberId} postingId={postingId} scheduleId={scheduleId} applicant={a} onCheckSession={onCheckSession} onSessionBlocked={onSessionBlocked} onReload={query.refresh}/>
  <button type="button" className="secondary" onClick={query.refresh}>상세 새로 조회</button>
  <p className="fine">{completionActions||earlyEndActions||workCancellationActions?"선정·근무 완료·개인별 취소·조기 종료는 이 날짜의 한 사람씩 처리해요. 조건 재확인은 근로자가 직접 진행해요.":selectionActions?"선정은 한 명씩 처리해요. 조건 재확인은 근로자가 내 지원 상세에서 직접 진행해요.":"이 화면은 조회만 제공해요. 조건 재확인은 근로자가 내 지원 상세에서 직접 진행해요."}</p>
  </section>}
 </div>;
}
function ApplicantContactView({memberId,postingId,scheduleId,applicant,onCheckSession,onSessionBlocked,onReload}:Scope&{applicant:Applicant;onSessionBlocked:(e:FarmApplicantError)=>void;onReload:()=>void}){
 const [contact,setContact]=useState<ApplicantContact|null>(null),[error,setError]=useState<FarmApplicantError|null>(null),[busy,setBusy]=useState(false);
 const task=useRef<AbortController|null>(null),sequence=useRef(0),output=useRef<HTMLSpanElement>(null);
 const active=()=>document.visibilityState!=="hidden"&&document.hasFocus();
 useEffect(()=>{
  function erase(update=true){sequence.current++;task.current?.abort();task.current=null;if(output.current)output.current.textContent="";if(update){setContact(null);setBusy(false);setError(null);}}
  const hide=()=>erase();const visibility=()=>{if(document.visibilityState==="hidden")erase();};
  window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
  return()=>{erase(false);window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[]);
 async function show(){
  if(task.current||!applicant.canViewContact)return;
  if(!active()){setError(new FarmApplicantError("이 창으로 돌아온 뒤 연락처 조회를 다시 눌러 주세요."));return;}
  const version=++sequence.current,controller=new AbortController();task.current=controller;setBusy(true);setError(null);setContact(null);
  try{const value=await getApplicantContact(memberId,postingId,scheduleId,applicant.applicationId,applicant.workerId,controller.signal);
   if(!controller.signal.aborted&&sequence.current===version&&active())setContact(value);
  }catch(e){if(!controller.signal.aborted&&sequence.current===version){const p=e instanceof FarmApplicantError?e:new FarmApplicantError();setError(p);if(p.sessionChanged)onSessionBlocked(p);}}
  finally{if(task.current===controller){task.current=null;setBusy(false);}}
 }
 function erase(){sequence.current++;task.current?.abort();task.current=null;if(output.current)output.current.textContent="";setContact(null);setBusy(false);setError(null);}
 return <section className="farm-applicant-contact" aria-label="전체 연락처 확인"><h4>연락처 확인</h4>
  {!applicant.canViewContact?<p>현재 상태에서는 전체 연락처를 확인할 수 없어요.</p>:<button type="button" className="secondary" disabled={busy} onClick={()=>{void show();}}>{busy?"로그인·연락처 확인 중…":"전체 연락처 조회"}</button>}
  {error&&<ApplicantError error={error} onRetry={error.code==="CONTACT_ACCESS_DENIED"?()=>{erase();onReload();}:()=>{void show();}} onCheckSession={onCheckSession}/>}
  {contact&&<><p><span ref={output}>{contact.phone??(contact.phoneState==="NOT_REGISTERED"?"등록된 연락처가 없어요.":"연락처 형식을 확인해 주세요.")}</span></p><button type="button" className="text-button" onClick={erase}>연락처 숨기기</button></>}
  <p className="fine">창·탭을 벗어나면 전체 번호를 숨겨요. 목록의 권한 표시는 참고이며 조회 시 서버가 다시 확인해요.</p>
 </section>;
}
