import {FarmAuthError,getFarmCsrfHeaders,getFarmMe} from "./farmAuthApi";
import type {ConditionConfirmation} from "./farmApplicationHistoryApi";

export type ConfirmationRequest=Readonly<{applicationId:number;applicationRound:number;termsVersion:number}>;
export type ConfirmationReceipt=Readonly<{applicationId:number;applicationRound:number;status:"PENDING";conditionConfirmation:ConditionConfirmation}>;
export class FarmConfirmationError extends Error{
 readonly status:number|null;readonly code:string|null;readonly outcomeUnknown:boolean;readonly sessionChanged:boolean;readonly requestSent:boolean;readonly postRejected:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,outcomeUnknown=false,sessionChanged=false,requestSent=false,postRejected=false){
  super(message);this.name="FarmConfirmationError";this.status=status;this.code=code;this.outcomeUnknown=outcomeUnknown;this.sessionChanged=sessionChanged;this.requestSent=requestSent;this.postRejected=postRejected;
 }
}
const positive=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>0;
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const instant=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(v)&&Number.isFinite(Date.parse(v))&&new Date(Date.parse(v.slice(0,10)+"T00:00:00Z")).toISOString().slice(0,10)===v.slice(0,10);
const unknown="조건 재확인 결과를 확인하지 못했어요. 최초 버전으로 결과를 다시 확인해 주세요.";
const messages:Record<string,string>={
 TERMS_VERSION_CONFLICT:"근무 조건이 변경됐어요. 최신 상세를 읽은 뒤 다시 확인해 주세요.",
 APPLICATION_NOT_PENDING:"본인의 현재 회차 지원 대기 건만 재확인할 수 있어요.",
 SELECTION_NOT_ALLOWED:"모집 중·일시중단인 날짜에서만 재확인할 수 있어요.",
 WORK_ALREADY_STARTED:"근무 시작 전까지만 재확인할 수 있어요.",
 WORK_STATE_CONFLICT:"다른 변경과 충돌했어요. 최신 상세를 조회하고 조건을 다시 확인해 주세요.",
 WORK_TERMS_UNAVAILABLE:"근무 조건을 확인할 수 없어요. 최신 상세를 확인해 주세요.",
};
function parse(v:unknown,r:ConfirmationRequest):ConfirmationReceipt{
 const invalid=()=>new FarmConfirmationError(unknown,200,null,true);
 if(!obj(v)||v.applicationId!==r.applicationId||v.applicationRound!==r.applicationRound||v.status!=="PENDING"||!obj(v.conditionConfirmation))throw invalid();
 const c=v.conditionConfirmation;
 if(c.confirmedTermsVersion!==r.termsVersion||c.latestTermsConfirmed!==true)throw invalid();
 if(c.source==="INITIAL_APPLICATION"){
   if(c.acknowledgementId!==null||c.acknowledgedTermsVersion!==null||c.acknowledgedAt!==null)throw invalid();
 }else if(c.source==="RECONFIRMATION"){
   if(!positive(c.acknowledgementId)||c.acknowledgedTermsVersion!==r.termsVersion||!instant(c.acknowledgedAt))throw invalid();
 }else throw invalid();
 const confirmation:ConditionConfirmation={source:c.source,confirmedTermsVersion:r.termsVersion,latestTermsConfirmed:true,
   acknowledgementId:c.acknowledgementId as number|null,acknowledgedTermsVersion:c.acknowledgedTermsVersion as number|null,acknowledgedAt:c.acknowledgedAt as string|null};
 return Object.freeze({applicationId:r.applicationId,applicationRound:r.applicationRound,status:"PENDING",conditionConfirmation:Object.freeze(confirmation)});
}
export async function confirmFarmConditions(memberId:number,r:ConfirmationRequest,signal?:AbortSignal,onSent?:()=>void):Promise<ConfirmationReceipt>{
 if(!positive(memberId)||!r||![r.applicationId,r.applicationRound,r.termsVersion].every(positive)||r.termsVersion>2147483647)throw new FarmConfirmationError("지원 내역과 조건 버전을 확인해 주세요.",400);
 const controller=new AbortController(),abort=()=>controller.abort();
 if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=globalThis.setTimeout(abort,20000);let sent=false;
 async function same(){
   const member=await getFarmMe(controller.signal);
   if(!member||member.id!==memberId||member.role!=="WORKER")throw new FarmConfirmationError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.",401,null,sent,true);
 }
 try{
   await same();const csrf=await getFarmCsrfHeaders(controller.signal),entries=Object.entries(csrf);
   if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase()))throw new FarmConfirmationError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
   await same();if(controller.signal.aborted)throw new FarmConfirmationError("조건 재확인 요청 전에 연결이 중단됐어요.");
   sent=true;onSent?.();
   const response=await fetch("/api/farm/me/applications/"+r.applicationId+"/condition-confirmation",{
     method:"POST",credentials:"same-origin",cache:"no-store",redirect:"error",signal:controller.signal,
     headers:{Accept:"application/json","Content-Type":"application/json",...csrf},body:JSON.stringify({termsVersion:r.termsVersion})});
   // POST 자체의 인증 거절은 헤더로 확정한다. 본문·후속 세션 실패와 구분한다.
   if(response.status===401||response.status===403)throw new FarmConfirmationError("조건 재확인 요청이 인증·권한 검사에서 거절됐어요. 재인증 후 최신 조건을 다시 확인해 주세요.",response.status,null,false,true,sent,true);
   let body:unknown=null;
   if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json"){try{body=await response.json();}catch{/* 본문이 불명확하면 성공으로 표시하지 않는다. */}}
   await same();if(controller.signal.aborted)throw new FarmConfirmationError(unknown,null,null,true);
   if(response.status===200)return parse(body,r);
   const code=obj(body)&&typeof body.code==="string"?body.code:null;
   if([400,404,415].includes(response.status))throw new FarmConfirmationError(response.status===404?"본인의 지원 내역을 찾을 수 없어요. 목록을 다시 확인해 주세요.":"요청을 처리하지 못했어요. 최신 상세를 확인해 주세요.",response.status,code);
   if(response.status===409&&code&&messages[code])throw new FarmConfirmationError(messages[code],409,code);
   throw new FarmConfirmationError(unknown,response.status,code,true);
 }catch(e){
   if(e instanceof FarmConfirmationError)throw new FarmConfirmationError(e.message,e.status,e.code,e.outcomeUnknown,e.sessionChanged,sent,e.postRejected);
   throw new FarmConfirmationError(sent?unknown:"조건 재확인 요청을 보내지 못했어요. 연결 상태를 확인해 주세요.",e instanceof FarmAuthError?e.status:null,null,sent,e instanceof FarmAuthError&&[401,403].includes(e.status??0),sent);
 }finally{globalThis.clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
