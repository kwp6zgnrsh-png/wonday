import {useCallback,useEffect,useMemo,useRef,useState} from "react";
import {FarmAuthError} from "../api/farmAuthApi";
import type {FarmSessionMember} from "../api/farmAuthApi";
import {FarmWorkCancelAllError,cancelAllFarmWork,requireCancelAllEmployer} from "../api/farmWorkCancelAllApi";
import type {CancelAllReceipt,CancelAllRequest} from "../api/farmWorkCancelAllApi";

type Entry={memberId:number;request:CancelAllRequest;phase:"submitting"|"uncertain"|"success"|"rejected";result:CancelAllReceipt|null;lastSuccess:CancelAllReceipt|null;error:FarmWorkCancelAllError|null;unresolved:boolean;sessionBlocked:boolean;everSent:boolean};
type Task={key:string;controller:AbortController;sent:boolean;entry:Entry};
export const workCancelAllKey=(memberId:number,postingId:number,scheduleId:number)=>[memberId,postingId,scheduleId].join(":");
export function useFarmWorkCancelAll(memberId:number|null){
 const owner=useMemo(()=>({memberId}),[memberId]);
 const ledger=useRef<Record<string,Entry>>({}),pending=useRef<Task|null>(null),hidden=useRef(false);
 const [states,setStates]=useState<Record<string,Entry>>({});
 const [view,setView]=useState<{owner:typeof owner;blocked:boolean;error:FarmWorkCancelAllError|null}|null>(null);
 const publish=useCallback((key:string,entry:Entry)=>{ledger.current={...ledger.current,[key]:entry};setStates(ledger.current);},[]);
 // farmAuth.refresh가 실제로 확인한 회원만 전달한다. 이전 owner를 캡처하지 않는다.
 const restoreVerifiedSession=useCallback((member:FarmSessionMember|null)=>{
   if(!member||member.role!=="EMPLOYER"||!Number.isSafeInteger(member.id)||member.id<=0||document.visibilityState==="hidden")return;
   ledger.current=Object.fromEntries(Object.entries(ledger.current).map(([key,entry])=>[key,entry.memberId===member.id?{...entry,sessionBlocked:false}:entry]));
   setStates(ledger.current);hidden.current=false;
   setView(previous=>previous?.owner.memberId===member.id?{...previous,blocked:false,error:null}:previous);
 },[]);
 const cancel=useCallback((key?:string)=>{
   const task=pending.current;if(!task||key&&task.key!==key)return;
   task.controller.abort();pending.current=null;
   const unresolved=!task.entry.result&&(task.entry.unresolved||task.sent);
   publish(task.key,{...task.entry,unresolved,everSent:task.entry.everSent||task.sent,phase:task.entry.result?"success":unresolved?"uncertain":"rejected",
     error:new FarmWorkCancelAllError(unresolved?"전체 취소이 처리됐을 수 있어요. 같은 요청으로 결과를 확인해 주세요.":"전체 취소 요청 전처리가 중단됐어요.",null,null,unresolved)});
 },[publish]);
 useEffect(()=>{
   let live=true;let restore:AbortController|null=null;hidden.current=false;
   // 확인된 세션 변경은 같은 회원 확인이 성공할 때까지 유지한다.
   const blockView=()=>setView(previous=>({owner,blocked:true,error:previous?.owner===owner&&previous.error?.sessionChanged?previous.error:null}));
   const hide=()=>{hidden.current=true;restore?.abort();cancel();blockView();};
   const show=()=>{
     if(document.visibilityState==="hidden"||owner.memberId===null)return;
     restore?.abort();const controller=new AbortController();restore=controller;
     blockView();
     void requireCancelAllEmployer(owner.memberId,controller.signal).then(()=>{
       if(live&&!controller.signal.aborted){
         // 같은 회원 확인이 성공했을 때만 해당 회원의 보관 결과를 다시 표시한다.
         ledger.current=Object.fromEntries(Object.entries(ledger.current).map(([key,entry])=>[key,entry.memberId===owner.memberId?{...entry,sessionBlocked:false}:entry]));
         setStates(ledger.current);hidden.current=false;setView({owner,blocked:false,error:null});
       }
     }).catch(error=>{
       if(live&&!controller.signal.aborted){
         hidden.current=true;
         const failure=error instanceof FarmWorkCancelAllError?error:new FarmWorkCancelAllError("로그인 상태를 확인하지 못했어요. 다시 확인해 주세요.",error instanceof FarmAuthError?error.status:null,null,false,error instanceof FarmAuthError&&[401,403].includes(error.status??0));
         setView(previous=>({owner,blocked:true,error:previous?.owner===owner&&previous.error?.sessionChanged?previous.error:failure}));
       }
     });
   };
   const visibility=()=>{if(document.visibilityState==="hidden")hide();else show();};
   window.addEventListener("blur",hide);window.addEventListener("focus",show);window.addEventListener("pagehide",hide);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visibility);
   return()=>{live=false;restore?.abort();cancel();window.removeEventListener("blur",hide);window.removeEventListener("focus",show);window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visibility);};
 },[owner,cancel]);
 const ready=memberId!==null&&(view?.owner!==owner||!view.blocked);
 async function send(request:CancelAllRequest,retry:boolean){
   if(memberId===null||!ready||hidden.current||document.visibilityState==="hidden"||pending.current)return null;
   const key=workCancelAllKey(memberId,request.jobPostingId,request.workScheduleId),previous=ledger.current[key];
   if(retry?(!previous||!previous.unresolved&&!previous.result):(previous?.unresolved||previous?.phase==="submitting"||previous?.sessionBlocked&&!!previous.result))return null;
   if(!retry&&previous?.everSent&&previous.request.idempotencyKey===request.idempotencyKey)return null;
   const snapshot=retry&&previous?previous.request:Object.freeze({...request});
   const entry:Entry={memberId,request:snapshot,phase:"submitting",result:retry?previous?.result??null:null,lastSuccess:previous?.lastSuccess??null,error:null,
     unresolved:previous?.unresolved??false,sessionBlocked:previous?.sessionBlocked??false,everSent:retry?previous?.everSent??false:false};
   const task:Task={key,entry,controller:new AbortController(),sent:false};pending.current=task;publish(key,entry);
   try{
     const result=await cancelAllFarmWork(memberId,snapshot,task.controller.signal,()=>{task.sent=true;});
     if(pending.current!==task||task.controller.signal.aborted)return null;
     publish(key,{...entry,phase:"success",result,lastSuccess:result,error:null,unresolved:false,sessionBlocked:false,everSent:true});return result;
   }catch(e){
     if(pending.current===task&&!task.controller.signal.aborted){
       const error=e instanceof FarmWorkCancelAllError?e:new FarmWorkCancelAllError("전체 취소 결과를 확인하지 못했어요.",null,null,task.sent);
       // 영수증 재처리가 해시 검사보다 먼저이므로 이 응답은 해당 키의 미성공을 확정한다.
       const targetsRejected=error.status===409&&["WORK_CANCELLATION_TARGETS_CHANGED","RECRUITMENT_CANCELLED","SCHEDULE_NOT_CANCELLABLE","WORK_ALREADY_STARTED","WORK_ALREADY_FINISHED"].includes(error.code??"")&&!error.outcomeUnknown&&!error.sessionChanged;
       const unresolved=!entry.result&&!targetsRejected&&(entry.unresolved||error.outcomeUnknown);
       const sessionBlocked=entry.sessionBlocked||error.sessionChanged;
       publish(key,{...entry,phase:unresolved?"uncertain":entry.result?"success":"rejected",error,unresolved,sessionBlocked,everSent:entry.everSent||task.sent});
       if(error.sessionChanged){hidden.current=true;setView({owner,blocked:true,error});}
     }
     return null;
   }finally{if(pending.current===task)pending.current=null;}
 }
 const visible:Record<string,Entry>=ready?Object.fromEntries(Object.entries(states).filter(([,entry])=>entry.memberId===memberId).map(([key,entry])=>[key,entry.sessionBlocked?{...entry,result:null,lastSuccess:null}:entry])):{};
 return {states:visible,ready,busy:Object.values(states).some(entry=>entry.memberId===memberId&&entry.phase==="submitting"),sessionError:view?.owner===owner?view.error:null,
   submit:(request:CancelAllRequest)=>send(request,false),retry:(postingId:number,scheduleId:number)=>{
     if(memberId===null)return Promise.resolve(null);
     const entry=ledger.current[workCancelAllKey(memberId,postingId,scheduleId)];return entry?send(entry.request,true):Promise.resolve(null);
   },blockSession:(error:FarmWorkCancelAllError)=>{cancel();hidden.current=true;setView({owner,blocked:true,error});},cancel,restoreVerifiedSession};
}
export type FarmWorkCancelAll=ReturnType<typeof useFarmWorkCancelAll>;
