import {useEffect,useRef,useState} from "react";
import {farmEmployerModalOwners as modalOwners} from "../model/farmEmployerModalOwners";
import {FarmWorkCancelAllError,getWorkCancelAllPreview,prepareWorkCancelAll,normalizeCancelDetail} from "../api/farmWorkCancelAllApi";
import type {CancelAllPreview,CancelAllStatus,CancelReason,WeatherReason} from "../api/farmWorkCancelAllApi";
import {workCancelAllKey} from "../hooks/useFarmWorkCancelAll";
import type {FarmWorkCancelAll} from "../hooks/useFarmWorkCancelAll";

const at=(value:string|null)=>value?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(value)):"기존 기록 없음";

export default function FarmWorkCancelAllPanel({memberId,postingId,scheduleId,title,status,actions,onChanged,onCheckSession}:{
 memberId:number;postingId:number;scheduleId:number;title:string;status:CancelAllStatus;actions:FarmWorkCancelAll;onChanged:()=>void;onCheckSession:()=>void;
}){
 const key=workCancelAllKey(memberId,postingId,scheduleId),entry=actions.states[key];
 const [confirmation,setConfirmation]=useState<CancelAllPreview|null>(null);
 const [reasonCode,setReasonCode]=useState<CancelReason|"">(""),[weatherReasonCode,setWeatherReasonCode]=useState<WeatherReason|"">(""),[reasonDetail,setReasonDetail]=useState("");
 const [loading,setLoading]=useState(false),[error,setError]=useState<FarmWorkCancelAllError|null>(null);
 const lookup=useRef<AbortController|null>(null),live=useRef(true),cancel=actions.cancel;
 const panelRef=useRef<HTMLElement|null>(null),dialogRef=useRef<HTMLElement|null>(null),triggerRef=useRef<HTMLButtonElement|null>(null);
 const modalOwner=useRef({});
 useEffect(()=>{
   if(!confirmation||!actions.ready)return;
   const dialog=dialogRef.current;if(!dialog)return;
   const owner=modalOwner.current,trigger=triggerRef.current,panel=panelRef.current;
   modalOwners.set(document,owner);
   // 모달 밖의 형제 가지를 inert로 만들어 날짜·내비게이션의 상호작용을 막는다.
   const background:Array<{element:HTMLElement;inert:boolean}>=[];
   let branch:HTMLElement|null=dialog.parentElement;
   while(branch&&branch!==document.body){
     for(const sibling of Array.from(branch.parentElement?.children??[])){
       if(sibling!==branch&&sibling instanceof HTMLElement){background.push({element:sibling,inert:sibling.hasAttribute("inert")});sibling.setAttribute("inert","");}
     }
     branch=branch.parentElement;
   }
   const buttons=()=>Array.from(dialog.querySelectorAll<HTMLElement>("button:not(:disabled),select:not(:disabled),textarea:not(:disabled),input:not(:disabled),[tabindex=\"0\"]"));
   const focusFirst=()=>buttons()[0]?.focus();
   const focus=(event:FocusEvent)=>{if(event.target instanceof window.Node&&!dialog.contains(event.target))focusFirst();};
   const keyboard=(event:KeyboardEvent)=>{
     if(event.key==="Escape"){event.preventDefault();event.stopPropagation();setConfirmation(null);}
     if(event.key==="Tab"){
       const choices=buttons();if(!choices.length)return;
       const index=choices.indexOf(document.activeElement as HTMLElement);
       event.preventDefault();choices[(index+(event.shiftKey?-1:1)+choices.length)%choices.length].focus();
     }
   };
   document.addEventListener("keydown",keyboard,true);document.addEventListener("focusin",focus,true);focusFirst();
   return()=>{
     document.removeEventListener("keydown",keyboard,true);document.removeEventListener("focusin",focus,true);
     for(const item of background)if(!item.inert)item.element.removeAttribute("inert");
     if(modalOwners.get(document)===owner)modalOwners.delete(document);
     if(trigger?.isConnected&&!trigger.disabled)trigger.focus();
     else if(panel?.isConnected)panel.focus();
   };
 },[confirmation,actions.ready]);
 useEffect(()=>{
   live.current=true;
   const hide=()=>{lookup.current?.abort();lookup.current=null;setConfirmation(null);setError(null);setLoading(false);cancel(key);if(modalOwners.get(document)===modalOwner.current)modalOwners.delete(document);};
   const visibility=()=>{if(document.visibilityState==="hidden")hide();};
   window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
   const owner=modalOwner.current;
   return()=>{live.current=false;lookup.current?.abort();lookup.current=null;cancel(key);if(modalOwners.get(document)===owner)modalOwners.delete(document);window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[cancel,key]);
 async function begin(trigger:HTMLButtonElement){
   if(modalOwners.has(document))return;
   triggerRef.current=trigger;
   if(!actions.ready||actions.busy||lookup.current||document.visibilityState==="hidden"||entry?.unresolved||status==="REMOVED")return;
   modalOwners.set(document,modalOwner.current);let opened=false;
   const controller=new AbortController();lookup.current=controller;setLoading(true);setError(null);setConfirmation(null);setReasonCode("");setWeatherReasonCode("");setReasonDetail("");
   try{
     const preview=await getWorkCancelAllPreview(memberId,postingId,scheduleId,controller.signal);
     if(!live.current||controller.signal.aborted||lookup.current!==controller)return;

     if(document.querySelector('[data-farm-close-modal="true"]'))return;
     opened=true;
     setConfirmation(preview);
   }catch(e){
     if(live.current&&!controller.signal.aborted&&lookup.current===controller){
       const next=e instanceof FarmWorkCancelAllError?e:new FarmWorkCancelAllError("최신 명단을 확인하지 못했어요. 다시 조회해 주세요.");
       setError(next);if(next.sessionChanged)actions.blockSession(next);
     }
   }finally{if(!opened&&modalOwners.get(document)===modalOwner.current)modalOwners.delete(document);if(lookup.current===controller){lookup.current=null;if(live.current)setLoading(false);}}
 }
 async function submit(){
   if(!confirmation||!actions.ready||actions.busy||lookup.current)return;
   try{
     const request=prepareWorkCancelAll(confirmation,{reasonCode:reasonCode as CancelReason,weatherReasonCode:weatherReasonCode||null,reasonDetail});
     setConfirmation(null);setError(null);
     const result=await actions.submit(request);
     if(result&&live.current)onChanged();
   }catch(e){if(live.current)setError(e instanceof FarmWorkCancelAllError?e:new FarmWorkCancelAllError("사유를 확인한 뒤 다시 진행해 주세요."));}
 }
 async function retry(){const result=await actions.retry(postingId,scheduleId);if(result&&live.current)onChanged();}
 const receipt=entry?.lastSuccess??entry?.result;
 const checking=entry?.phase==="submitting";
 const detailLength=Array.from(normalizeCancelDetail(reasonDetail)??"").length;
 const finished=confirmation?.items.some(x=>["EARLY_ENDED","COMPLETED"].includes(x.workStatus));
 const valid=!!reasonCode&&(reasonCode!=="WEATHER"||!!weatherReasonCode)&&detailLength<=500&&!finished;
 return <section ref={panelRef} tabIndex={-1} className="farm-work-cancel-all" aria-label="날짜 전체 작업 취소">
   <p className="fine">확정 근무까지 취소하고, 현재 회차의 지원 대기자는 미선정 처리해요. 기존 취소 기록은 유지해요.</p>
   {!actions.ready?<><p role="status">로그인 상태를 확인한 뒤 전체 취소를 진행해 주세요.</p><button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></>:<>
     {receipt&&<div className="farm-query-notice" role="status"><p>요청 당시 작업 전체 취소 결과</p>
       <p>새 취소 {receipt.newlyCancelledCount}명 · 기존 취소 {receipt.alreadyCancelledCount}명 유지 · 미선정 처리 {receipt.notSelectedCount}명</p>
       <p className="fine">모집을 마감했어요. 같은 요청의 재확인은 최초 결과를 반환해요. 현재 모집 상태는 날짜 제목을 확인해 주세요.</p>
       {receipt.items.length>0?<details><summary>개별 취소 기록 {receipt.items.length}건 확인</summary><ul>{receipt.items.map(item=><li key={item.assignmentId}>근무 {item.assignmentId} · 변경 {item.changeId} · 버전 {item.sourceVersion} · 취소일시 {at(item.effectiveAt)}</li>)}</ul></details>:<p className="fine">새로 생성한 개별 취소 기록은 없어요.</p>}
     </div>}
     {entry?.error&&<div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status!==null&&<p>HTTP {entry.error.status}</p>}</div>}
     {error&&!confirmation&&<div className="farm-auth-error" role="alert"><p>{error.message}</p><button type="button" className="secondary" onClick={onChanged}>최신 모집 현황 조회</button></div>}
     {loading&&<p role="status">최신 전체 취소 명단을 확인하고 있어요.</p>}
     {checking?<p role="status">작업 전체 취소 결과를 확인하고 있어요.</p>:<>
       {entry?.unresolved&&<p role="alert">전체 취소 여부가 아직 확정되지 않았어요. 사유를 바꾸거나 새 요청을 보내지 말고 같은 요청으로 확인해 주세요.</p>}
       {entry&&(entry.unresolved||entry.phase==="success")&&<button type="button" className="secondary" disabled={loading||actions.busy} onClick={()=>{void retry();}}>같은 요청으로 전체 취소 결과 확인</button>}
       {!entry?.unresolved&&(!entry||entry.phase!=="success"||status==="OPEN"||status==="PAUSED")&&<button type="button" className="secondary farm-work-cancel-all-trigger" disabled={loading||actions.busy||status==="REMOVED"} onClick={event=>{void begin(event.currentTarget);}}>{entry?.phase==="rejected"?"최신 명단으로 전체 취소 다시 준비":"이 날짜 작업 전체 취소"}</button>}
       {status==="REMOVED"&&<p className="fine">모집 취소된 날짜는 새 전체 취소를 요청할 수 없어요. 보관된 요청의 결과 확인은 가능해요.</p>}
     </>}
   </>}
   {confirmation&&actions.ready&&<div className="modal-shade" data-farm-close-modal="true" onClick={()=>setConfirmation(null)}><section ref={dialogRef} className="sheet" role="dialog" aria-modal="true" aria-label="날짜 전체 작업 취소 확인" onClick={event=>event.stopPropagation()}>
     <h3>{confirmation.workDate} 작업을 전체 취소할까요?</h3><p>{title}</p>
     <p>새로 취소할 확정 근무 {confirmation.confirmedCount}명</p>
     <p>이미 취소된 근무 {confirmation.alreadyCancelledCount}명 — 기존 기록 유지</p>
     <p>미선정 처리할 지원 대기 {confirmation.pendingCount}명</p>
     <p>이 날짜의 확정 근무가 취소되고 모집은 마감됩니다. 시작·조기 종료·완료된 근무가 있으면 전체가 거절돼요.</p>
     {finished&&<p className="farm-auth-error" role="alert">조기 종료·완료된 근무가 있어 전체 취소할 수 없어요. 최신 모집 현황을 확인해 주세요.</p>}
     <form onSubmit={event=>{event.preventDefault();if(valid)void submit();}}>
       <label>취소 사유<select required value={reasonCode} onChange={event=>{setReasonCode(event.target.value as CancelReason|"");setWeatherReasonCode("");setError(null);}}><option value="">사유 선택</option><option value="WEATHER">기상</option><option value="FARM_CIRCUMSTANCES">농장 사정</option><option value="OTHER">기타</option></select></label>
       {reasonCode==="WEATHER"&&<label>기상 세부 사유<select required value={weatherReasonCode} onChange={event=>{setWeatherReasonCode(event.target.value as WeatherReason|"");setError(null);}}><option value="">세부 사유 선택</option><option value="RAIN">비</option><option value="WIND">강풍</option><option value="HEAT">폭염</option><option value="OTHER">기타</option></select></label>}
       <label>상세 설명 (선택)<textarea value={reasonDetail} onChange={event=>{setReasonDetail(event.target.value);setError(null);}} aria-invalid={detailLength>500} /></label>
       <p className="fine">앞뒤 공백 정리 후 {detailLength}/500자</p>
       {detailLength>500&&<p role="alert">상세 설명을 500자 이하로 줄여 주세요.</p>}
       {error&&<p className="farm-auth-error" role="alert">{error.message}</p>}
       <button type="button" className="secondary" onClick={()=>setConfirmation(null)}>돌아가기</button>
       <button type="submit" className="primary farm-work-cancel-all-confirm" disabled={actions.busy||!actions.ready||!valid}>작업 전체 취소 확정</button>
     </form>
   </section></div>}
 </section>;
}
