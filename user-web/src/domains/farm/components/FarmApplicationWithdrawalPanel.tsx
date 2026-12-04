import {useEffect,useLayoutEffect,useMemo,useRef,useState} from "react";
import type {RefObject} from "react";
import {createPortal} from "react-dom";
import type {ApplicationDetail} from "../api/farmApplicationHistoryApi";
import {FarmWithdrawalError,getWithdrawalPreview,withdrawalReasons} from "../api/farmApplicationWithdrawalApi";
import type {WithdrawalPreview} from "../api/farmApplicationWithdrawalApi";
import type {FarmApplicationWithdrawal} from "../hooks/useFarmApplicationWithdrawal";
import {withdrawalKey} from "../hooks/useFarmApplicationWithdrawal";

const at=(v:string)=>new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"medium"}).format(new Date(v));
export default function FarmApplicationWithdrawalPanel({memberId,data,refreshing,actions,onChanged,focusReturn}:{
 memberId:number;data:ApplicationDetail;refreshing:boolean;actions:FarmApplicationWithdrawal;onChanged:()=>void;focusReturn?:RefObject<HTMLElement|null>;
}){
 const request=useMemo(()=>Object.freeze({applicationId:data.applicationId,jobPostingId:data.jobPostingId,workScheduleId:data.workScheduleId,applicationRound:data.applicationRound}),
   [data.applicationId,data.jobPostingId,data.workScheduleId,data.applicationRound]);
 const key=withdrawalKey(memberId,request.applicationId),entry=actions.states[key],busy=entry?.phase==="submitting";
 const [preview,setPreview]=useState<WithdrawalPreview|null>(null),[error,setError]=useState<FarmWithdrawalError|null>(null),[preparing,setPreparing]=useState(false),[dialog,setDialog]=useState<WithdrawalPreview|null>(null);
 const pending=useRef<AbortController|null>(null),live=useRef(false),root=useRef<HTMLElement|null>(null),trigger=useRef<HTMLButtonElement|null>(null);
 const reloadFocus=useRef<{element:HTMLElement;fallback:HTMLElement|null;key:string}|null>(null);
 useLayoutEffect(()=>{
  const plan=reloadFocus.current;if(!plan)return;
  if(plan.key!==key||document.visibilityState==="hidden"||!actions.ready||entry?.sessionBlocked){reloadFocus.current=null;return;}
  if(document.activeElement!==plan.element&&document.activeElement!==document.body){reloadFocus.current=null;return;}
  if(!plan.element.isConnected){
   const target=root.current??plan.fallback;
   if(document.activeElement===document.body&&target?.isConnected){plan.element=target;target.focus();}
   else {reloadFocus.current=null;return;}
  }
  // The button can disappear when refresh starts; retain ownership while its panel may also disappear.
  if(!refreshing)reloadFocus.current=null;
 });
 const latest=useRef({actions,onChanged});useLayoutEffect(()=>{latest.current={actions,onChanged};},[actions,onChanged]);
 const cancel=actions.cancel;
 useEffect(()=>{
  live.current=true;
  const hide=()=>{reloadFocus.current=null;pending.current?.abort();pending.current=null;setPreparing(false);setDialog(null);setPreview(null);setError(null);};
  const visibility=()=>{if(document.visibilityState==="hidden")hide();};
  const focus=(event:FocusEvent)=>{if(reloadFocus.current&&event.target!==reloadFocus.current.element)reloadFocus.current=null;};
  window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);document.addEventListener("focusin",focus);
  return()=>{live.current=false;hide();cancel(key);window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);document.removeEventListener("focusin",focus);};
 },[cancel,key]);
 // 같은 상세의 새 조회는 준비·확인창만 폐기한다. 이미 전송한 POST는 같은 지원 번호로 유지한다.
 const [source,setSource]=useState({data,refreshing});
 if(source.data!==data||source.refreshing!==refreshing){setSource({data,refreshing});setPreparing(false);setDialog(null);setPreview(null);if(!refreshing&&(source.refreshing||source.data!==data))setError(null);}
 useLayoutEffect(()=>{pending.current?.abort();pending.current=null;},[data,refreshing]);
 async function read(confirm:boolean){
  if(pending.current||busy||!actions.ready||refreshing||document.visibilityState==="hidden")return;
  if(confirm&&document.querySelector('[role="dialog"][aria-modal="true"]'))return;
  const controller=new AbortController();pending.current=controller;setPreparing(true);setError(null);
  try{
   const value=await getWithdrawalPreview(memberId,request,controller.signal);
   if(controller.signal.aborted||pending.current!==controller||!live.current)return;
   setPreview(value);
   if(value.receipt){latest.current.actions.acceptReceipt(request,value.receipt);latest.current.onChanged();}
   else if(confirm&&value.canWithdraw&&!entry?.unresolved&&!document.querySelector('[role="dialog"][aria-modal="true"]'))setDialog(value);
  }catch(e){
   if(!controller.signal.aborted&&live.current){
    const failure=e instanceof FarmWithdrawalError?e:new FarmWithdrawalError("지원 상태를 확인하지 못했어요.");
    setError(failure);if(failure.sessionChanged)latest.current.actions.blockSession(failure);
   }
  }finally{if(pending.current===controller){pending.current=null;setPreparing(false);}}
 }
 async function send(retry:boolean){
  const snapshot=dialog;setDialog(null);if(!retry&&!snapshot)return;
  const result=retry?await actions.retry(request.applicationId):await actions.submit(request);
  if(live.current){
   if(result)latest.current.onChanged();
   const panel=root.current;
   if(document.visibilityState!=="hidden"&&panel?.isConnected&&(document.activeElement===document.body||panel.contains(document.activeElement)))panel.focus();
  }
 }
 const blocked=!actions.ready||entry?.sessionBlocked;
 const eligible=data.current&&data.applicationStatus==="PENDING"&&!data.assignment;
 const show=eligible||data.notSelectedReasonCode==="WORKER_WITHDRAWN"||!!entry;
 if(!show)return null;
 return <section ref={root} tabIndex={-1} className="farm-application-withdrawal" aria-label="선정 전 지원 취소">
  <h3>선정 전 지원 취소</h3>
  <p className="fine">이 날짜의 지원만 취소해요. 다른 날짜의 지원은 유지돼요. 다시 지원할 수 있는지는 최신 모집 조건에서 확인해 주세요.</p>
  {blocked?<><p role="status">{actions.sessionError?.message??"로그인 상태를 확인하고 있어요."}</p><button type="button" className="secondary" onClick={actions.recheckSession}>로그인 상태 확인</button></>:<>
   {entry?.result&&<p role="status">지원 취소 완료 · 지원 번호 {entry.result.applicationId} · {entry.result.applicationRound}회차 · {at(entry.result.withdrawnAt)} (한국 시간)</p>}
   {entry?.error&&<p role="alert">{entry.error.message}{entry.error.status!==null?" · HTTP "+entry.error.status:""}</p>}
   {error&&<p role="alert">{error.message}</p>}
   {(error||entry?.error||preview&&!preview.canWithdraw&&!preview.receipt)&&<button type="button" className="secondary" disabled={busy||preparing} onClick={event=>{reloadFocus.current=document.activeElement===event.currentTarget?{element:event.currentTarget,fallback:focusReturn?.current??null,key}:null;onChanged();}}>최신 지원 상세 다시 조회</button>}
   {preview&&!preview.canWithdraw&&!preview.receipt&&<p role="status">{withdrawalReasons[preview.unavailableReason??""]??"현재는 지원을 취소할 수 없어요. 최신 상세를 확인해 주세요."}</p>}
   {busy?<p role="status">지원 취소 결과를 확인하고 있어요.</p>:entry?.unresolved||entry?.result?
    <button type="button" className="secondary" disabled={preparing} onClick={()=>{void send(true);}}>같은 지원으로 취소 결과 확인</button>:
    eligible?<button ref={trigger} type="button" className="secondary farm-withdrawal-trigger" disabled={preparing||refreshing||actions.busy} onClick={()=>{void read(true);}}>{preparing?"최신 지원 상태 확인 중…":"이 날짜 지원 취소"}</button>:
    <button type="button" className="secondary" disabled={preparing||refreshing} onClick={()=>{void read(false);}}>지원 취소 기록 조회</button>}
  </>}
  {dialog&&!blocked&&<WithdrawalDialog preview={dialog} onClose={()=>setDialog(null)} onConfirm={()=>{void send(false);}} trigger={trigger}/>}
 </section>;
}
function WithdrawalDialog({preview,onClose,onConfirm,trigger}:{preview:WithdrawalPreview;onClose:()=>void;onConfirm:()=>void;trigger:RefObject<HTMLButtonElement|null>}){
 const modal=useRef<HTMLElement|null>(null),close=useRef(onClose);useLayoutEffect(()=>{close.current=onClose;},[onClose]);
 useLayoutEffect(()=>{
  const element=modal.current,invoker=trigger.current;if(!element)return;
  const restore:Array<[HTMLElement,boolean]>=[];
  // 휴대폰 프레임 안의 기존 시트를 유지하면서 배경 경로의 형제만 비활성화한다.
  let branch=element.parentElement;
  while(branch&&branch!==document.body){
   const parent=branch.parentElement;if(!parent)break;
   for(const child of Array.from(parent.children)){if(child instanceof HTMLElement&&child!==branch){restore.push([child,child.inert===true]);child.inert=true;}}
   branch=parent;
  }
  element.querySelector<HTMLButtonElement>("button")?.focus();
  const keyboard=(e:KeyboardEvent)=>{
   if(e.key==="Escape"){e.preventDefault();e.stopPropagation();close.current();return;}
   if(e.key!=="Tab")return;
   const buttons=Array.from(element.querySelectorAll<HTMLButtonElement>("button:not(:disabled)")),first=buttons[0],last=buttons[buttons.length-1];
   if(e.shiftKey&&(document.activeElement===first||!element.contains(document.activeElement))){e.preventDefault();last?.focus();}
   else if(!e.shiftKey&&(document.activeElement===last||!element.contains(document.activeElement))){e.preventDefault();first?.focus();}
  };
  document.addEventListener("keydown",keyboard,true);
  return()=>{document.removeEventListener("keydown",keyboard,true);for(const [el,inert]of restore)el.inert=inert;
   if(invoker?.isConnected&&(element.contains(document.activeElement)||document.activeElement===document.body))invoker.focus();};
 },[trigger]);
 return createPortal(<div className="modal-shade"><section ref={modal} className="sheet" role="dialog" aria-modal="true" aria-label="이 날짜 지원 취소 확인">
  <h3>이 날짜의 지원을 취소할까요?</h3><p>{preview.title}</p><p>{preview.workDate} · {preview.plannedStartAt.replace("T"," ")} ~ {preview.plannedEndAt.replace("T"," ")} ({preview.timeZone??"시간대 확인 필요"})</p>
  <p>지원 번호 {preview.applicationId} · {preview.applicationRound}회차</p><p>아직 선정되지 않은 이 지원만 취소해요. 다른 날짜에는 영향이 없어요. 재지원은 모집 중·시작 전·남은 정원 등 최신 조건을 만족할 때 가능해요.</p>
  <button type="button" className="secondary" onClick={onClose}>돌아가기</button><button type="button" className="primary" onClick={onConfirm}>이 날짜 지원 취소 확정</button>
 </section></div>,document.querySelector(".farm-ui .phone")??document.body);
}
