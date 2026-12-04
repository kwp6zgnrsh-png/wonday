import {FarmAuthError,getFarmCsrfHeaders,getFarmMe} from "./farmAuthApi";
import {isWorkDate} from "./farmApplicationHistoryApi";

export type WithdrawalRequest=Readonly<{applicationId:number;jobPostingId:number;workScheduleId:number;applicationRound:number}>;
export type WithdrawalReceipt=WithdrawalRequest & Readonly<{status:"WITHDRAWN";withdrawnAt:string}>;
export type WithdrawalPreview=WithdrawalRequest & Readonly<{title:string;workDate:string;plannedStartAt:string;plannedEndAt:string;timeZone:string|null;canWithdraw:boolean;unavailableReason:string|null;asOf:string;receipt:WithdrawalReceipt|null}>;
export class FarmWithdrawalError extends Error {
 readonly status:number|null; readonly code:string|null; readonly outcomeUnknown:boolean; readonly sessionChanged:boolean; readonly requestSent:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,outcomeUnknown=false,sessionChanged=false,requestSent=false){
  super(message);this.name="FarmWithdrawalError";this.status=status;this.code=code;this.outcomeUnknown=outcomeUnknown;this.sessionChanged=sessionChanged;this.requestSent=requestSent;
 }
}
const object=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const positive=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>0;
const instant=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(v)&&isWorkDate(v.slice(0,10))&&Number.isFinite(Date.parse(v));
const local=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?$/.test(v)&&isWorkDate(v.slice(0,10));
export const withdrawalReasons:Record<string,string>={
 ALREADY_WITHDRAWN:"이미 이 회차의 지원을 취소했어요.",APPLICATION_ALREADY_SELECTED:"이미 확정된 근무예요. 선정 전 지원 취소를 할 수 없어요.",
 APPLICATION_NOT_CURRENT:"과거 지원 회차예요.",APPLICATION_NOT_PENDING:"지원 대기 상태가 아니에요.",SCHEDULE_REMOVED:"모집이 취소된 날짜예요.",
 SCHEDULE_STARTED:"근무 시작 전까지만 지원을 취소할 수 있어요.",WORK_TERMS_UNAVAILABLE:"서버에서 시작 시각을 확인할 수 없어요.",
};
export function prepareWithdrawal(r:WithdrawalRequest):WithdrawalRequest {
 if(!r||![r.applicationId,r.jobPostingId,r.workScheduleId,r.applicationRound].every(positive))throw new FarmWithdrawalError("지원 내역을 확인해 주세요.",400);
 return Object.freeze({...r});
}
function scope(v:Record<string,unknown>,r:WithdrawalRequest){
 return v.applicationId===r.applicationId&&v.jobPostingId===r.jobPostingId&&v.workScheduleId===r.workScheduleId&&v.applicationRound===r.applicationRound;
}
export function parseWithdrawalReceipt(v:unknown,r:WithdrawalRequest):WithdrawalReceipt{
 if(!object(v)||!scope(v,r)||v.status!=="WITHDRAWN"||!instant(v.withdrawnAt))throw new FarmWithdrawalError("지원 취소 결과를 확인하지 못했어요. 같은 지원으로 다시 확인해 주세요.",200,null,true);
 return Object.freeze({...r,status:"WITHDRAWN",withdrawnAt:v.withdrawnAt});
}
export async function requireWithdrawalWorker(memberId:number,signal?:AbortSignal){
 const member=await getFarmMe(signal);
 if(!member||member.id!==memberId||member.role!=="WORKER")throw new FarmWithdrawalError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.",401,null,false,true);
 return member;
}
async function request(memberId:number,input:WithdrawalRequest,write:boolean,signal?:AbortSignal,onSent?:()=>void):Promise<WithdrawalReceipt|WithdrawalPreview>{
 const r=prepareWithdrawal(input);
 if(!positive(memberId))throw new FarmWithdrawalError("로그인 상태를 확인해 주세요.",401,null,false,true);
 const controller=new AbortController(),abort=()=>controller.abort();
 if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=globalThis.setTimeout(abort,20000);let sent=false,postRejected=false;
 try{
  await requireWithdrawalWorker(memberId,controller.signal);
  const headers:Record<string,string>={Accept:"application/json"};
  if(write){
   const csrf=await getFarmCsrfHeaders(controller.signal),entries=Object.entries(csrf);
   if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase()))throw new FarmWithdrawalError("보안 확인 정보를 받지 못했어요.");
   Object.assign(headers,csrf);await requireWithdrawalWorker(memberId,controller.signal);
  }
  if(controller.signal.aborted)throw new FarmWithdrawalError("요청 전에 연결이 중단됐어요.");
  if(write){sent=true;onSent?.();}
  const response=await fetch("/api/farm/me/applications/"+r.applicationId+"/withdrawal",{method:write?"POST":"GET",headers,credentials:"same-origin",cache:"no-store",redirect:"error",signal:controller.signal});
  // 본문 지연으로 이미 확인한 인증 거절을 미확정으로 바꾸지 않는다.
  if([401,403].includes(response.status)){postRejected=write;throw new FarmWithdrawalError("로그인 상태와 권한을 확인한 뒤 다시 진행해 주세요.",response.status,null,false,true,sent);}
  let body:unknown=null;
  if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json"){try{body=await response.json();}catch{/* 안전하게 미확정/조회 실패로 처리 */}}
  await requireWithdrawalWorker(memberId,controller.signal);
  if(controller.signal.aborted)throw new FarmWithdrawalError("요청 결과를 확인하지 못했어요.",null,null,sent);
  if(response.status!==200){
   const code=object(body)&&typeof body.code==="string"?body.code:null;
   const rejected=[400,404,415].includes(response.status)||response.status===409&&!!code&&!!withdrawalReasons[code];
   throw new FarmWithdrawalError(code&&withdrawalReasons[code]||"처리 결과를 확인하지 못했어요. 최신 상세를 확인해 주세요.",response.status,code,write&&!rejected);
  }
  if(write)return parseWithdrawalReceipt(body,r);
  if(!object(body)||!scope(body,r)||typeof body.title!=="string"||!(body.timeZone===null||typeof body.timeZone==="string")||
    typeof body.canWithdraw!=="boolean"||!(body.unavailableReason===null||typeof body.unavailableReason==="string")||!instant(body.asOf)||
    !isWorkDate(body.workDate)||!local(body.plannedStartAt)||!local(body.plannedEndAt)||
    body.canWithdraw!==(body.unavailableReason===null)||body.canWithdraw&&body.timeZone===null||body.receipt!==null&&body.canWithdraw)throw new FarmWithdrawalError("지원 취소 가능 여부를 확인하지 못했어요.",200);
  const receipt=body.receipt===null?null:parseWithdrawalReceipt(body.receipt,r);
  return Object.freeze({...r,title:body.title,workDate:body.workDate,plannedStartAt:body.plannedStartAt,plannedEndAt:body.plannedEndAt,
    timeZone:body.timeZone,canWithdraw:body.canWithdraw,unavailableReason:body.unavailableReason as string|null,asOf:body.asOf,receipt});
 }catch(e){
  if(e instanceof FarmWithdrawalError)throw new FarmWithdrawalError(e.message,e.status,e.code,e.outcomeUnknown||sent&&e.sessionChanged&&!postRejected,e.sessionChanged,sent);
  throw new FarmWithdrawalError(sent?"지원 취소됐을 수 있어요. 같은 지원으로 결과를 다시 확인해 주세요.":"서버에 연결하지 못했어요. 다시 확인해 주세요.",
    e instanceof FarmAuthError?e.status:null,null,sent,e instanceof FarmAuthError&&[401,403].includes(e.status??0),sent);
 }finally{globalThis.clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export const getWithdrawalPreview=(memberId:number,r:WithdrawalRequest,signal?:AbortSignal)=>request(memberId,r,false,signal) as Promise<WithdrawalPreview>;
export const withdrawFarmApplication=(memberId:number,r:WithdrawalRequest,signal?:AbortSignal,onSent?:()=>void)=>request(memberId,r,true,signal,onSent) as Promise<WithdrawalReceipt>;
