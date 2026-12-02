import {useEffect,useRef,useState} from "react";
import {FarmRecruitmentCloseError,getRecruitmentClosePreview,prepareRecruitmentClose} from "./farmRecruitmentCloseApi";
import type {ClosePreview,CloseRequest,CloseStatus} from "./farmRecruitmentCloseApi";
import {recruitmentCloseKey} from "./useFarmRecruitmentClose";
import type {FarmRecruitmentClose} from "./useFarmRecruitmentClose";

const at=(value:string|null)=>value?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(value)):"기존 기록 없음";
export default function FarmRecruitmentClosePanel({memberId,postingId,scheduleId,title,status,actions,onChanged,onCheckSession}:{
 memberId:number;postingId:number;scheduleId:number;title:string;status:CloseStatus;actions:FarmRecruitmentClose;onChanged:()=>void;onCheckSession:()=>void;
}){
 const key=recruitmentCloseKey(memberId,postingId,scheduleId),entry=actions.states[key];
 const [confirmation,setConfirmation]=useState<{preview:ClosePreview;request:CloseRequest}|null>(null);
 const [loading,setLoading]=useState(false),[error,setError]=useState<FarmRecruitmentCloseError|null>(null);
 const lookup=useRef<AbortController|null>(null),live=useRef(true),cancel=actions.cancel;
 useEffect(()=>{
   live.current=true;
   const hide=()=>{lookup.current?.abort();lookup.current=null;setConfirmation(null);setError(null);setLoading(false);cancel(key);};
   const visibility=()=>{if(document.visibilityState==="hidden")hide();};
   window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
   return()=>{live.current=false;lookup.current?.abort();lookup.current=null;cancel(key);window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[cancel,key]);
 async function begin(){
   if(!actions.ready||actions.busy||lookup.current||document.visibilityState==="hidden"||entry?.unresolved||status==="REMOVED")return;
   const controller=new AbortController();lookup.current=controller;setLoading(true);setError(null);setConfirmation(null);
   try{
     const preview=await getRecruitmentClosePreview(memberId,postingId,scheduleId,controller.signal);
     if(!live.current||controller.signal.aborted||lookup.current!==controller)return;
     const request=prepareRecruitmentClose(preview);
     setConfirmation({preview,request});
   }catch(e){
     if(live.current&&!controller.signal.aborted&&lookup.current===controller){
       const next=e instanceof FarmRecruitmentCloseError?e:new FarmRecruitmentCloseError("최신 명단을 확인하지 못했어요. 다시 조회해 주세요.");
       setError(next);if(next.sessionChanged)actions.blockSession(next);
     }
   }finally{if(lookup.current===controller){lookup.current=null;if(live.current)setLoading(false);}}
 }
 async function submit(){
   const snapshot=confirmation;setConfirmation(null);
   if(!snapshot)return;
   const result=await actions.submit(snapshot.request);
   if(result&&live.current)onChanged();
 }
 async function retry(){const result=await actions.retry(postingId,scheduleId);if(result&&live.current)onChanged();}
 const receipt=entry?.lastSuccess??entry?.result;
 const checking=entry?.phase==="submitting";
 return <section className="farm-recruitment-close" aria-label="날짜별 모집 마감">
   <p className="fine">모집 마감은 확정 근무를 유지하고 현재 회차의 지원 대기자만 미선정으로 정리해요. 근무 취소와는 별개예요.</p>
   {!actions.ready?<><p role="status">로그인 상태를 확인한 뒤 마감을 진행해 주세요.</p><button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></>:<>
     {receipt&&<div className="farm-query-notice" role="status"><p>요청 당시 모집 마감 결과</p>
       <p>마감 이력 {receipt.closureId??"없음"} · 마감일시 {at(receipt.closedAt)}</p>
       <p>확정 근무 유지 {receipt.confirmedCount}명 · 이번 요청의 미선정 처리 {receipt.notSelectedCount}명</p>
       <p className="fine">같은 요청의 재확인은 최초 결과를 반환해요. 현재 모집 상태는 날짜 제목의 상태를 확인해 주세요.</p>
     </div>}
     {entry?.error&&<div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status!==null&&<p>HTTP {entry.error.status}</p>}</div>}
     {error&&<div className="farm-auth-error" role="alert"><p>{error.message}</p><button type="button" className="secondary" onClick={onChanged}>최신 모집 현황 조회</button></div>}
     {loading||checking?<p role="status">{loading?"최신 명단을 확인하고 있어요.":"모집 마감 결과를 확인하고 있어요."}</p>:<>
       {entry?.unresolved&&<p role="alert">마감 여부가 아직 확정되지 않았어요. 새 요청 대신 같은 요청으로 결과를 확인해 주세요.</p>}
       {entry&&(entry.unresolved||entry.phase==="success")&&<button type="button" className="secondary" disabled={actions.busy} onClick={()=>{void retry();}}>같은 요청으로 마감 결과 확인</button>}
       {!entry?.unresolved&&(!entry||entry.phase!=="success"||status==="OPEN"||status==="PAUSED")&&<button type="button" className="secondary" disabled={actions.busy||status==="REMOVED"} onClick={()=>{void begin();}}>
         {entry?.phase==="rejected"?"최신 명단으로 다시 준비":status==="CLOSED"?"마감 상태 확인":"모집 마감"}</button>}
       {status==="REMOVED"&&<p className="fine">모집 취소된 날짜는 새로 마감할 수 없어요. 보관된 요청의 결과 확인은 가능해요.</p>}
     </>}
   </>}
   {confirmation&&actions.ready&&<div className="modal-shade" onClick={()=>setConfirmation(null)}><section className="sheet" role="dialog" aria-modal="true" aria-label="모집 마감 확인" onClick={event=>event.stopPropagation()} onKeyDown={event=>{if(event.key==="Escape")setConfirmation(null);}}>
     <h3>{confirmation.preview.recruitmentStatus==="CLOSED"?"기존 마감 상태를 확인할까요?":"이 날짜의 모집을 마감할까요?"}</h3>
     <p>{title} · {confirmation.preview.workDate}</p>
     <p>확정 근무 {confirmation.preview.confirmedCount}명은 유지해요.</p>
     <p>{confirmation.preview.recruitmentStatus==="CLOSED"?"이미 마감된 날짜라 새 미선정 처리나 마감 이력을 만들지 않아요.":"지원 대기 "+confirmation.preview.pendingCount+"명을 미선정으로 처리해요."}</p>
     <p>정원 미달·지원자 0명·근무 시작 이후에도 마감할 수 있어요. 확인 후 명단이 바뀌면 다시 확인해야 해요.</p>
     <button type="button" className="secondary" autoFocus onClick={()=>setConfirmation(null)}>돌아가기</button>
     <button type="button" className="primary" disabled={actions.busy||!actions.ready} onClick={()=>{void submit();}}>{confirmation.preview.recruitmentStatus==="CLOSED"?"기존 마감 결과 확인":"모집 마감 확정"}</button>
   </section></div>}
 </section>;
}
