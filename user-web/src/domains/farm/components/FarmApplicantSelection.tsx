import {useEffect,useLayoutEffect,useState} from "react";
import type {ApplicantDetail} from "../api/farmApplicantApi";
import {FarmApplicantError} from "../api/farmApplicantApi";
import {selectionKey} from "../hooks/useFarmSelection";
import type {FarmSelection} from "../hooks/useFarmSelection";
import type {SelectionRequest} from "../api/farmSelectionApi";

const time=(v:string|null)=>v?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(v)):"기록 확인 불가";
const statusNames={CONFIRMED:"근무 확정",EARLY_ENDED:"조기 종료",COMPLETED:"완료"};
export default function FarmApplicantSelection({memberId,postingId,scheduleId,applicant,actions,recruitmentStatus,remainingSlots,onChanged,onSessionBlocked,onCheckSession}:{
 memberId:number;postingId:number;scheduleId:number;applicant:ApplicantDetail;actions:FarmSelection;recruitmentStatus?:string;remainingSlots?:number;
 onChanged:()=>void;onSessionBlocked:(e:FarmApplicantError)=>void;onCheckSession:()=>void;
}){
 const request:SelectionRequest={postingId,scheduleId,applicationId:applicant.applicationId,workerId:applicant.workerId,termsVersion:applicant.latestTermsVersion};
 const key=selectionKey(memberId,request),state=actions.states[key],busy=state?.phase==="submitting";
 const [confirmation,setConfirmation]=useState<SelectionRequest|null>(null);
 // 상세 조회가 세션을 다시 확인한 뒤 마운트된다. 이전 오류는 재차 명단 전체를 차단하지 않는다.
 const [errorAtMount]=useState(()=>state?.error??null);
 const [viewOpenedAt]=useState(()=>Date.now());
 const cancel=actions.cancel;
 useEffect(()=>()=>cancel(key),[cancel,key]);
 useEffect(()=>{
   const hide=()=>setConfirmation(null);
   const visibility=()=>{if(document.visibilityState==="hidden")hide();};
   window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
   return()=>{window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[]);
 useLayoutEffect(()=>{if(state?.error?.sessionChanged&&state.error!==errorAtMount)onSessionBlocked(new FarmApplicantError(state.error.message,state.error.status,state.error.code,true));},[state?.error,errorAtMount,onSessionBlocked]);
 const existingOnServer=applicant.assignment!==null||applicant.status==="SELECTED";
 const cancelledAssignment=applicant.assignment?.change?.changeType==="CANCELLED";
 const c=applicant.latestConditions;
 const beforeStart=c.plannedStartAt!==null&&Date.parse(c.plannedStartAt)>viewOpenedAt;
 const reason=applicant.assignment||applicant.status==="SELECTED"?"이미 확정된 근무예요.":
   applicant.status!=="PENDING"?"현재 회차의 지원 대기자만 선정할 수 있어요.":
   !applicant.conditionConfirmation.latestTermsConfirmed?"근로자가 최신 조건을 재확인한 뒤 선정할 수 있어요.":
   !["OPEN","PAUSED"].includes(recruitmentStatus??"")?"모집 중·일시중단인 날짜에서만 새로 선정할 수 있어요.":
   !beforeStart?"근무 시작 시각 또는 시간대를 확인해 주세요. 시작 전까지만 선정할 수 있어요.":
   remainingSlots===undefined?"최신 명단과 정원을 먼저 조회해 주세요.":remainingSlots<=0?"정원이 찼어요. 최신 명단을 확인해 주세요.":
   !c.workGroupId||typeof c.latitude!=="number"||typeof c.longitude!=="number"||!c.timeZone||c.dailyWage===null?"작업군·좌표·시간대·일급 등 공고 조건을 먼저 보완해 주세요.":null;
 async function send(retry=false){
   const snapshot=confirmation;
   setConfirmation(null);
   const result=retry?await actions.retry(request):snapshot?await actions.submit(snapshot):null;
   if(result)onChanged();
 }
 async function checkExisting(){
   setConfirmation(null);
   const result=await actions.confirmExisting(request);
   if(result)onChanged();
 }
 if(state?.sessionBlocked)return <section aria-label="지원자 선정">
   <p role="alert">{state.intent==="existing"?"로그인 상태를 확인한 뒤 기존 확정 결과를 다시 확인해 주세요.":state.freshConfirmationRequired?"선정 요청이 인증·권한 검사에서 거절됐어요. 최신 조건의 확인창을 다시 거쳐 선정해 주세요.":state.everSent||state.unresolved?"로그인 상태를 확인한 뒤 같은 지원 건으로 결과를 확인해 주세요.":"선정 요청은 전송되지 않았어요. 최신 조건의 확인창을 다시 거쳐 선정해 주세요."}</p>
   <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>
   {state.intent==="existing"?existingOnServer&&!cancelledAssignment?
     <button type="button" className="secondary" disabled={busy} onClick={()=>{void checkExisting();}}>같은 지원 건의 선정 결과 다시 확인</button>:
     <p className="fine">{cancelledAssignment?"취소된 확정 근무는 다시 선정할 수 없어요.":"최신 상세에서 유효한 확정 근무를 확인해 주세요."}</p>:
     !state.freshConfirmationRequired&&(state.everSent||state.unresolved)?<button type="button" className="secondary" disabled={busy} onClick={()=>{void send(true);}}>같은 지원 건의 선정 결과 다시 확인</button>:
     <><button type="button" className="primary" disabled={busy||!!reason} onClick={()=>{if(actions.prepareNew(request))setConfirmation(Object.freeze({...request}));}}>최신 조건으로 다시 선정</button>{reason&&<p className="fine">{reason}</p>}</>}
 </section>;
 return <section className="farm-applicant-selection" aria-label="지원자 선정">
   <h3>지원자 선정</h3><p className="farm-stage-label">{applicant.status==="PENDING"?"지원 대기":"선정 상태 확인"}</p>
   {state?.result&&<div role="status" className="farm-query-notice"><p>{state.result.httpStatus===201?"선정을 완료했어요.":"기존 확정 결과를 확인했어요."}</p>
     <p>확정 번호 {state.result.assignmentId} · 처리 당시 상태 {statusNames[state.result.workStatus]}</p>
     <p>확정일시: {time(state.result.confirmedAt)} · 약정 버전 {state.result.agreedTermsVersion??"기록 확인 불가"}</p>
     {state.result.completedAt&&<p>완료일자: {time(state.result.completedAt)}</p>}
   </div>}
   {state?.error&&<div className="farm-auth-error" role="alert"><p>{state.error.message}</p>{state.error.status!==null&&<p>HTTP {state.error.status}</p>}</div>}
   {busy?<p role="status">로그인·선정 결과를 확인하고 있어요.</p>:state?.unresolved?
     <button type="button" className="primary" onClick={()=>{void send(true);}}>선정 결과 다시 확인</button>:
     existingOnServer?cancelledAssignment?<p>취소된 확정 근무는 다시 선정할 수 없어요.</p>:<button type="button" className="secondary" onClick={()=>{void checkExisting();}}>기존 확정 결과 확인</button>:
     state?.phase==="rejected"?<button type="button" className="secondary" onClick={()=>{actions.reset(request);onChanged();}}>최신 상세·명단 다시 확인</button>:
     state?.result?<button type="button" className="secondary" onClick={()=>{void actions.retry(request).then(result=>{if(result)onChanged();});}}>기존 확정 결과 확인</button>:
     <><button type="button" className="primary" disabled={!!reason} onClick={()=>setConfirmation(Object.freeze({...request}))}>이 근로자 선정</button>{reason&&<p className="fine">{reason}</p>}</>}
   <p className="fine">한 번에 이 날짜의 한 명만 선정해요. 조건 재확인은 근로자가 직접 해야 하며, 최종 가능 여부는 서버가 확인해요.</p>
   {confirmation&&<div className="modal-shade" onClick={()=>setConfirmation(null)}><section role="dialog" aria-modal="true" aria-label="근로자 선정 확인" className="sheet" onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==="Escape")setConfirmation(null);}}>
     <h4>이 근로자를 선정할까요?</h4>
     <p>{applicant.name||"이름 미등록"} · {c.workDate??"근무일 확인 필요"}</p>
     <p>근무 {time(c.plannedStartAt)} ~ {time(c.plannedEndAt)}</p><p>일급 {c.dailyWage?.toLocaleString("ko-KR")}원 · 조건 버전 {confirmation.termsVersion}</p>
     <p>위 조건으로 이 날짜의 근무를 확정해요.</p>
     <button type="button" className="secondary" autoFocus onClick={()=>setConfirmation(null)}>돌아가기</button>
     <button type="button" className="primary" disabled={busy||!!reason||confirmation.termsVersion!==applicant.latestTermsVersion} onClick={()=>{void send();}}>선정 확정</button>
   </section></div>}
 </section>;
}
