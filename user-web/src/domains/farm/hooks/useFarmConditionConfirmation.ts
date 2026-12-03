import {useCallback,useEffect,useRef,useState} from "react";
import {FarmConfirmationError,confirmFarmConditions} from "../api/farmConditionConfirmationApi";
import type {ConfirmationRequest,ConfirmationReceipt} from "../api/farmConditionConfirmationApi";

type Entry={request:ConfirmationRequest;memberId:number;phase:"idle"|"submitting"|"uncertain"|"success"|"rejected";result:ConfirmationReceipt|null;lastSuccess:ConfirmationReceipt|null;error:FarmConfirmationError|null;unresolved:boolean;sessionBlocked:boolean;everSent:boolean;freshConfirmationRequired:boolean};
type Task={key:string;controller:AbortController;sent:boolean;entry:Entry};
// 내부 성공 이력과 화면용 자료를 분리해 세션 차단 중 결과를 숨긴다.
const visibleStates=(entries:Record<string,Entry>)=>Object.fromEntries(Object.entries(entries).map(([key,entry])=>[key,entry.sessionBlocked?{...entry,result:null,lastSuccess:null}:entry]));
export const confirmationKey=(memberId:number,r:Pick<ConfirmationRequest,"applicationId">)=>[memberId,r.applicationId].join(":");
export function useFarmConditionConfirmation(memberId:number|null){
 const ledger=useRef<Record<string,Entry>>({}),pending=useRef<Task|null>(null),hidden=useRef(false);
 const [states,setStates]=useState<Record<string,Entry>>({});
 const publish=useCallback((key:string,value:Entry)=>{ledger.current={...ledger.current,[key]:value};setStates(visibleStates(ledger.current));},[]);
 const cancel=useCallback((key?:string)=>{
   const task=pending.current;if(!task||key&&task.key!==key)return;
   task.controller.abort();pending.current=null;
   const unresolved=!task.entry.result&&(task.entry.unresolved||task.sent);
   publish(task.key,{...task.entry,unresolved,everSent:task.entry.everSent||task.sent,phase:task.entry.result?"success":unresolved?"uncertain":"rejected",result:task.entry.result,
     error:new FarmConfirmationError(unresolved?"조건 재확인 요청이 전송됐을 수 있어요. 같은 지원 건으로 결과를 확인해 주세요.":"조건 재확인 요청 전처리가 중단됐어요.",null,null,unresolved)});
 },[publish]);
 useEffect(()=>{
   const hide=()=>{hidden.current=true;cancel();};
   const show=()=>{hidden.current=false;};
   const visibility=()=>{if(document.visibilityState==="hidden")hide();else show();};
   window.addEventListener("pagehide",hide);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visibility);
   return()=>{cancel();window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visibility);};
 },[memberId,cancel]);
 async function send(r:ConfirmationRequest,retry:boolean){
   if(memberId===null||hidden.current||document.visibilityState==="hidden"||pending.current)return null;
   const key=confirmationKey(memberId,r),previous=ledger.current[key];
   if(retry?!previous:previous?.unresolved||previous?.phase==="success"&&previous.request.termsVersion===r.termsVersion||previous?.sessionBlocked)return null;
   // 아직 한 번도 보내지 않은 요청을 '결과 확인'이라는 이름으로 전송하지 않는다.
   if(retry&&previous&&(previous.freshConfirmationRequired||!previous.everSent&&!previous.unresolved&&!previous.result))return null;
   const request=retry&&previous?previous.request:Object.freeze({...r});
   const entry:Entry={memberId,request,phase:"submitting",result:retry?previous?.result??null:null,lastSuccess:previous?.lastSuccess??null,error:null,
     unresolved:previous?.unresolved??false,sessionBlocked:previous?.sessionBlocked??false,everSent:retry?previous?.everSent??false:false,freshConfirmationRequired:retry?previous?.freshConfirmationRequired??false:false};
   const task:Task={key,entry,controller:new AbortController(),sent:false};pending.current=task;publish(key,entry);
   try{
     const result=await confirmFarmConditions(memberId,request,task.controller.signal,()=>{task.sent=true;});
     if(pending.current!==task||task.controller.signal.aborted)return null;
     publish(key,{...entry,phase:"success",result,lastSuccess:result,error:null,unresolved:false,sessionBlocked:false,everSent:true,freshConfirmationRequired:false});return result;
   }catch(e){
     if(pending.current===task&&!task.controller.signal.aborted){
       const error=e instanceof FarmConfirmationError?e:new FarmConfirmationError("조건 재확인 결과를 확인하지 못했어요.",null,null,true);
       const unresolved=entry.result?false:error.outcomeUnknown||entry.unresolved&&(!error.requestSent||error.sessionChanged||error.code==="WORK_STATE_CONFLICT");
       const sessionBlocked=error.sessionChanged||entry.sessionBlocked&&(!error.requestSent||error.outcomeUnknown);
       // 이번 거절은 이번 POST만 설명한다. 이전 미확정·성공 이력은 뒤집지 않는다.
       const freshConfirmationRequired=entry.freshConfirmationRequired||error.postRejected&&!entry.unresolved&&!entry.result;
       publish(key,{...entry,freshConfirmationRequired,phase:unresolved?"uncertain":entry.result?"success":"rejected",result:entry.result,error,unresolved,sessionBlocked,everSent:entry.everSent||task.sent});
     }
     return null;
   }finally{if(pending.current===task)pending.current=null;}
 }
 // 마지막 성공 응답은 새 요청의 정리·재인증 준비와 독립적으로 보존한다.
 function clearCurrent(key:string,entry:Entry){
   if(entry.lastSuccess){
     publish(key,{...entry,phase:"idle",result:null,error:null,unresolved:false,sessionBlocked:false,everSent:false,freshConfirmationRequired:false});
   }else{
     const next={...ledger.current};delete next[key];ledger.current=next;setStates(visibleStates(next));
   }
 }
 function reset(r:ConfirmationRequest){
   if(memberId===null||pending.current)return;
   const key=confirmationKey(memberId,r),entry=ledger.current[key];
   if(entry&&!entry.unresolved&&!entry.sessionBlocked)clearCurrent(key,entry);
 }
 function prepareNew(r:ConfirmationRequest){
   if(memberId===null||hidden.current||document.visibilityState==="hidden"||pending.current)return false;
   const key=confirmationKey(memberId,r),entry=ledger.current[key];
   if(!entry||entry.unresolved||entry.everSent&&!entry.freshConfirmationRequired||entry.result||!entry.sessionBlocked)return false;
   // 세션을 재검증한 상세에서 확인창을 다시 여는 명시적 조작에만 사용한다.
   clearCurrent(key,entry);return true;
 }
 return {states,submit:(r:ConfirmationRequest)=>send(r,false),retry:(r:ConfirmationRequest)=>send(r,true),cancel,reset,prepareNew};
}
export type FarmConditionConfirmation=ReturnType<typeof useFarmConditionConfirmation>;
