import {useCallback,useEffect,useRef,useState} from "react";
import {FarmSelectionError,selectFarmApplicant} from "../api/farmSelectionApi";
import type {SelectionRequest,SelectionReceipt} from "../api/farmSelectionApi";

type Entry={intent:"select"|"existing";request:SelectionRequest;memberId:number;phase:"submitting"|"uncertain"|"success"|"rejected";result:SelectionReceipt|null;error:FarmSelectionError|null;unresolved:boolean;sessionBlocked:boolean;everSent:boolean;freshConfirmationRequired:boolean};
type Task={key:string;controller:AbortController;sent:boolean;entry:Entry};
const visibleStates=(entries:Record<string,Entry>)=>Object.fromEntries(Object.entries(entries).map(([key,entry])=>[key,entry.sessionBlocked?{...entry,result:null}:entry]));
export const selectionKey=(memberId:number,r:Pick<SelectionRequest,"postingId"|"scheduleId"|"applicationId">)=>[memberId,r.postingId,r.scheduleId,r.applicationId].join(":");
export function useFarmSelection(memberId:number|null){
 const ledger=useRef<Record<string,Entry>>({}),pending=useRef<Task|null>(null),hidden=useRef(false);
 const [states,setStates]=useState<Record<string,Entry>>({});
 // 성공 이력은 내부에 보존하고, 세션 차단 중에는 화면에 결과를 전달하지 않는다.
 const publish=useCallback((key:string,value:Entry)=>{ledger.current={...ledger.current,[key]:value};setStates(visibleStates(ledger.current));},[]);
 const cancel=useCallback((key?:string)=>{
   const task=pending.current;if(!task||key&&task.key!==key)return;
   task.controller.abort();pending.current=null;
   const unresolved=!task.entry.result&&(task.entry.unresolved||task.sent);
   publish(task.key,{...task.entry,unresolved,everSent:task.entry.everSent||task.sent,phase:task.entry.result?"success":unresolved?"uncertain":"rejected",result:task.entry.result,
     error:new FarmSelectionError(unresolved?"선정 요청이 전송됐을 수 있어요. 같은 지원 건으로 결과를 확인해 주세요.":"선정 요청 전처리가 중단됐어요.",null,null,unresolved)});
 },[publish]);
 useEffect(()=>{
   const hide=()=>{hidden.current=true;cancel();};
   const show=()=>{hidden.current=false;};
   const visibility=()=>{if(document.visibilityState==="hidden")hide();else show();};
   window.addEventListener("pagehide",hide);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visibility);
   return()=>{cancel();window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visibility);};
 },[memberId,cancel]);
 async function send(r:SelectionRequest,retry:boolean,existing=false){
   if(memberId===null||hidden.current||document.visibilityState==="hidden"||pending.current)return null;
   const key=selectionKey(memberId,r),previous=ledger.current[key];
   if(!existing&&(retry?!previous:previous?.unresolved||previous?.phase==="success"||previous?.sessionBlocked))return null;
   // 아직 한 번도 보내지 않은 요청을 '결과 확인'이라는 이름으로 전송하지 않는다.
   if(retry&&previous&&(previous.freshConfirmationRequired||previous.intent!=="existing"&&!previous.everSent&&!previous.unresolved&&!previous.result))return null;
   // 다시 조회한 상세에서 확정 건임을 확인한 명시적 조작만 existing으로 진입한다.
   const saved=(retry||existing)?previous:undefined;
   const request=saved?saved.request:Object.freeze({...r});
   const entry:Entry={intent:existing?"existing":retry&&previous?previous.intent:"select",memberId,request,phase:"submitting",result:saved?.result??null,error:null,
     unresolved:previous?.unresolved??false,sessionBlocked:previous?.sessionBlocked??false,everSent:previous?.everSent??false,freshConfirmationRequired:existing?false:previous?.freshConfirmationRequired??false};
   const task:Task={key,entry,controller:new AbortController(),sent:false};pending.current=task;publish(key,entry);
   try{
     const result=await selectFarmApplicant(memberId,request,task.controller.signal,()=>{task.sent=true;});
     if(pending.current!==task||task.controller.signal.aborted)return null;
     publish(key,{...entry,phase:"success",result,error:null,unresolved:false,sessionBlocked:false,everSent:true,freshConfirmationRequired:false});return result;
   }catch(e){
     if(pending.current===task&&!task.controller.signal.aborted){
       const error=e instanceof FarmSelectionError?e:new FarmSelectionError("선정 결과를 확인하지 못했어요.",null,null,true);
       const unresolved=entry.result?false:error.outcomeUnknown||entry.unresolved&&(!error.requestSent||error.sessionChanged);
       const sessionBlocked=error.sessionChanged||entry.sessionBlocked&&(!error.requestSent||error.outcomeUnknown);
       // 이번 인증 거절은 그 POST만 설명한다. 이전 미확정과 성공 이력은 유지한다.
       const freshConfirmationRequired=entry.freshConfirmationRequired||error.postRejected&&entry.intent!=="existing"&&!entry.unresolved&&!entry.result;
       publish(key,{...entry,freshConfirmationRequired,phase:unresolved?"uncertain":entry.result?"success":"rejected",result:entry.result,error,unresolved,sessionBlocked,everSent:entry.everSent||task.sent});
     }
     return null;
   }finally{if(pending.current===task)pending.current=null;}
 }
 function reset(r:SelectionRequest){
   if(memberId===null||pending.current)return;
   const key=selectionKey(memberId,r),entry=ledger.current[key];
   if(entry&&!entry.unresolved&&!entry.sessionBlocked){const next={...ledger.current};delete next[key];ledger.current=next;setStates(visibleStates(next));}
 }
 function prepareNew(r:SelectionRequest){
   if(memberId===null||hidden.current||document.visibilityState==="hidden"||pending.current)return false;
   const key=selectionKey(memberId,r),entry=ledger.current[key];
   if(!entry||entry.intent==="existing"||entry.unresolved||entry.everSent&&!entry.freshConfirmationRequired||entry.result||!entry.sessionBlocked)return false;
   // 세션을 재검증한 상세에서 확인창을 다시 여는 명시적 조작에만 사용한다.
   const next={...ledger.current};delete next[key];ledger.current=next;setStates(visibleStates(next));return true;
 }
 return {states,submit:(r:SelectionRequest)=>send(r,false),retry:(r:SelectionRequest)=>send(r,true),confirmExisting:(r:SelectionRequest)=>send(r,false,true),cancel,reset,prepareNew};
}
export type FarmSelection=ReturnType<typeof useFarmSelection>;
