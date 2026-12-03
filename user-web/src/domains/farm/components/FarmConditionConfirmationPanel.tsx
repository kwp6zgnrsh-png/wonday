import {useEffect,useLayoutEffect,useRef,useState} from "react";
import type {ApplicationDetail} from "../api/farmApplicationHistoryApi";
import {FarmApplicationQueryError} from "../api/farmApplicationHistoryApi";
import {getFarmPosting,FarmJobApiError} from "../api/farmJobApi";
import {confirmationKey} from "../hooks/useFarmConditionConfirmation";
import type {FarmConditionConfirmation} from "../hooks/useFarmConditionConfirmation";
import type {ConfirmationRequest} from "../api/farmConditionConfirmationApi";

const at=(v:string|null)=>v?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(v)):"기록 없음";
export default function FarmConditionConfirmationPanel({memberId,data,actions,onChanged,onCheckSession,onSessionBlocked}:{
 memberId:number;data:ApplicationDetail;actions:FarmConditionConfirmation;onChanged:()=>void;onCheckSession:()=>void;onSessionBlocked:(e:FarmApplicationQueryError)=>void;
}){
 const request:ConfirmationRequest={applicationId:data.applicationId,applicationRound:data.applicationRound,termsVersion:data.latestTermsVersion};
 const key=confirmationKey(memberId,request),entry=actions.states[key],busy=entry?.phase==="submitting";
 const [errorAtMount]=useState(()=>entry?.error??null);
 const [confirmation,setConfirmation]=useState<ConfirmationRequest|null>(null),[prepareError,setPrepareError]=useState<string|null>(null),[preparing,setPreparing]=useState(false);
 const lookup=useRef<AbortController|null>(null),mounted=useRef(true),cancel=actions.cancel;
 useEffect(()=>{
   mounted.current=true;
   const hide=()=>{lookup.current?.abort();lookup.current=null;setPreparing(false);setConfirmation(null);setPrepareError(null);};
   const visibility=()=>{if(document.visibilityState==="hidden")hide();};
   window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
   return()=>{mounted.current=false;lookup.current?.abort();cancel(key);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[cancel,key]);
 useLayoutEffect(()=>{
   if(entry?.error?.sessionChanged&&entry.error!==errorAtMount)onSessionBlocked(new FarmApplicationQueryError(entry.error.message,401,entry.error.code));
 },[entry?.error,errorAtMount,onSessionBlocked]);
 const c=data.latestConditions;
 const reason=!data.current||data.applicationStatus!=="PENDING"||data.assignment?"본인의 현재 회차 지원 대기 건만 재확인할 수 있어요.":
   data.conditionConfirmation.latestTermsConfirmed?"이미 최신 조건을 확인했어요.":c.availability!=="AVAILABLE"?"최신 조건을 모두 확인할 수 없어 재확인할 수 없어요.":null;
 async function begin(){
   if(reason||lookup.current||busy||document.visibilityState==="hidden")return;
   const controller=new AbortController();lookup.current=controller;setPreparing(true);setPrepareError(null);
   try{
     const posting=await getFarmPosting(memberId,data.jobPostingId,controller.signal);
     if(controller.signal.aborted||lookup.current!==controller)return;
     const schedule=posting.schedules.find(x=>x.workScheduleId===data.workScheduleId);
     if(!schedule||schedule.termsVersion!==data.latestTermsVersion)throw new Error("근무 조건이 변경됐어요. 최신 상세를 다시 조회하고 읽어 주세요.");
     if(!["OPEN","PAUSED"].includes(schedule.status))throw new Error("모집 중·일시중단인 날짜에서만 재확인할 수 있어요.");
     if(schedule.beforeStart===undefined)throw new Error("서버의 근무 시작 상태를 확인할 수 없어요. 최신 상세를 다시 조회해 주세요.");
     if(!schedule.beforeStart)throw new Error("근무 시작 전까지만 재확인할 수 있어요.");
     if(entry?.sessionBlocked&&!actions.prepareNew(request))return;
     setConfirmation(Object.freeze({...request}));
   }catch(error){
     if(!controller.signal.aborted){
       if(error instanceof FarmJobApiError&&(error.sessionChanged||[401,403].includes(error.status??0)))onSessionBlocked(new FarmApplicationQueryError(error.message,401));
       else setPrepareError(error instanceof Error?error.message:"최신 조건을 확인해 주세요.");
     }
   }finally{if(lookup.current===controller){lookup.current=null;setPreparing(false);}}
 }
 async function send(retry=false){
   const snapshot=confirmation;setConfirmation(null);
   const result=retry?await actions.retry(request):snapshot?await actions.submit(snapshot):null;
   if(result&&mounted.current)onChanged();
 }
 const stored=(entry?.lastSuccess??entry?.result)?.conditionConfirmation;
 const blocked=!!entry?.sessionBlocked;
 return <section className="farm-condition-confirmation" aria-label="근로자 조건 재확인">
   <h3>최신 근무 조건 재확인</h3>
   <p className="fine">위의 지원 당시 조건과 최신 조건을 비교해 주세요. 재확인은 선정이나 자리 확보를 의미하지 않아요.</p>
   {blocked?<p role="alert">로그인 상태를 확인한 뒤 다시 진행해 주세요.</p>:<>
     {stored&&<p role="status">확인 완료 버전 {stored.confirmedTermsVersion} · 요청 버전 {stored.confirmedTermsVersion} 확인 결과: {stored.source==="INITIAL_APPLICATION"?"최초 지원으로 이미 확인한 조건이에요.":at(stored.acknowledgedAt)}</p>}
     {entry&&entry.phase!=="idle"&&<p role="status">현재 요청 버전 {entry.request.termsVersion} · {entry.phase==="submitting"?"처리 중":entry.unresolved?"결과 미확정":entry.phase==="success"?"확인 완료":"요청 실패"}</p>}
     {entry?.error&&<div role="alert" className="farm-auth-error"><p>{entry.error.message}</p>{entry.error.status!==null&&<p>HTTP {entry.error.status}</p>}</div>}
   </>}
   {blocked&&<button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>}
   {prepareError&&<div role="alert" className="farm-auth-error"><p>{prepareError}</p><button type="button" className="secondary" onClick={onChanged}>최신 상세 다시 조회</button></div>}
   {entry?.unresolved&&entry.error?.code==="WORK_STATE_CONFLICT"&&<button type="button" className="secondary" disabled={busy} onClick={onChanged}>최신 상세 다시 조회</button>}
   {busy?<p role="status">로그인·조건 재확인 결과를 확인하고 있어요.</p>:
     entry?.unresolved||blocked&&entry?.everSent&&!entry.freshConfirmationRequired?<button type="button" className="primary" onClick={()=>{void send(true);}}>최초 버전으로 재확인 결과 확인</button>:
     blocked?<><p>{entry?.freshConfirmationRequired?"조건 재확인 요청이 인증·권한 검사에서 거절됐어요. 최신 조건의 확인창을 다시 거쳐 주세요.":"요청은 전송되지 않았어요. 최신 조건의 확인창을 다시 거쳐 주세요."}</p><button type="button" className="primary" disabled={!!reason||preparing} onClick={()=>{void begin();}}>최신 조건으로 다시 확인</button>{reason&&<p className="fine">{reason}</p>}</>:
     entry?.phase==="rejected"?<button type="button" className="secondary" onClick={()=>{actions.reset(request);onChanged();}}>최신 상세 다시 조회</button>:
     <><button type="button" className="primary" disabled={!!reason||preparing} onClick={()=>{void begin();}}>{preparing?"최신 조건 확인 중…":"최신 조건 재확인"}</button>{reason&&<p className="fine">{reason}</p>}</>}
   {confirmation&&<div className="modal-shade" onClick={()=>setConfirmation(null)}><section className="sheet" role="dialog" aria-modal="true" aria-label="근무 조건 재확인" onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==="Escape")setConfirmation(null);}}>
     <h3>최신 조건을 확인했나요?</h3>
     <p>{data.title} · {c.workDate??"근무일 확인 필요"}</p><p>근무 {at(c.plannedStartAt)} ~ {at(c.plannedEndAt)}</p>
     <p>일급 {c.dailyWage?.toLocaleString("ko-KR")}원 · 작업지 {c.workLocation??"확인 필요"}</p><p>조건 버전 {confirmation.termsVersion}</p>
     <p>재확인은 선정이나 자리 확보를 의미하지 않아요.</p>
     <button type="button" className="secondary" autoFocus onClick={()=>setConfirmation(null)}>돌아가기</button>
     <button type="button" className="primary" disabled={busy||confirmation.termsVersion!==data.latestTermsVersion} onClick={()=>{void send();}}>이 조건을 확인했어요</button>
   </section></div>}
 </section>;
}
