import {FarmAuthError,getFarmCsrfHeaders,getFarmMe} from "./farmAuthApi";

export type CancelAllStatus="OPEN"|"PAUSED"|"CLOSED"|"REMOVED";
export type CancelAllTarget=Readonly<{applicationId:number;workerId:number;applicationRound:number;applicationStatus:string;assignmentId:number|null;workStatus:string}>;
export type CancelAllPreview=Readonly<{jobPostingId:number;workScheduleId:number;workDate:string;recruitmentStatus:CancelAllStatus;targetsVersion:string;confirmedCount:number;alreadyCancelledCount:number;pendingCount:number;items:readonly CancelAllTarget[]}>;
export type CancelReason="WEATHER"|"FARM_CIRCUMSTANCES"|"OTHER";
export type WeatherReason="RAIN"|"WIND"|"HEAT"|"OTHER";
export type CancelReasonInput=Readonly<{reasonCode:CancelReason;weatherReasonCode:WeatherReason|null;reasonDetail:string|null}>;
export type CancelAllRequest=Readonly<{jobPostingId:number;workScheduleId:number;workDate:string;idempotencyKey:string;expectedTargetsVersion:string;confirmedCount:number;alreadyCancelledCount:number;pendingCount:number;assignmentIds:readonly number[];recruitmentStatus:CancelAllStatus}>&CancelReasonInput;
export type CancelledItem=Readonly<{assignmentId:number;changeId:number;changeType:"CANCELLED";sourceVersion:string;effectiveAt:string;recordedAt:string;updatedAt:string}>;
export type CancelAllReceipt=Readonly<{jobPostingId:number;workScheduleId:number;recruitmentStatus:"CLOSED";newlyCancelledCount:number;alreadyCancelledCount:number;notSelectedCount:number;items:readonly CancelledItem[]}>;
export class FarmWorkCancelAllError extends Error {
 readonly status:number|null;readonly code:string|null;readonly outcomeUnknown:boolean;readonly sessionChanged:boolean;readonly requestSent:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,outcomeUnknown=false,sessionChanged=false,requestSent=false){super(message);this.name="FarmWorkCancelAllError";this.status=status;this.code=code;this.outcomeUnknown=outcomeUnknown;this.sessionChanged=sessionChanged;this.requestSent=requestSent;}
}
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const count=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>=0;
const id=(v:unknown):v is number=>count(v)&&v>0;
const date=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}$/.test(v)&&Number.isFinite(Date.parse(v+"T00:00:00Z"))&&new Date(v+"T00:00:00Z").toISOString().slice(0,10)===v;
const instant=(v:unknown):v is string=>typeof v==="string"&&date(v.slice(0,10))&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(v)&&Number.isFinite(Date.parse(v));
const hash=(v:unknown):v is string=>typeof v==="string"&&/^[0-9a-f]{64}$/i.test(v);
const uuid=(v:unknown):v is string=>typeof v==="string"&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(v);
const statuses=new Set(["OPEN","PAUSED","CLOSED","REMOVED"]);
const messages:Record<string,string>={WORK_CANCELLATION_TARGETS_CHANGED:"명단이 변경됐어요. 최신 명단을 확인한 뒤 새 확인창에서 전체 취소해 주세요.",IDEMPOTENCY_KEY_CONFLICT:"요청 키의 내용이 달라요. 최신 명단에서 새 전체 취소 요청을 준비해 주세요.",RECRUITMENT_CANCELLED:"모집 취소된 날짜는 새로 전체 취소할 수 없어요.",SCHEDULE_NOT_CANCELLABLE:"현재 모집 상태에서는 새로 전체 취소할 수 없어요.",WORK_STATE_CONFLICT:"지원·근무 상태가 변경됐어요. 최신 명단을 다시 확인해 주세요.",WORK_ALREADY_STARTED:"시작한 확정 근무가 있어 전체 취소할 수 없어요.",WORK_ALREADY_FINISHED:"조기 종료·완료된 근무가 있어 전체 취소할 수 없어요.",REASON_DETAIL_TOO_LONG:"상세 설명은 공백 정리 후 최대 500자로 입력해 주세요.",WORK_SCHEDULE_NOT_FOUND:"해당 모집 날짜를 찾을 수 없어요.",JOB_POSTING_NOT_FOUND:"본인 공고를 찾을 수 없어요.",INVALID_REQUEST:"전체 취소 요청 정보를 확인할 수 없어요. 최신 명단을 다시 조회해 주세요."};
const unknown="전체 취소 결과가 아직 확정되지 않았어요. 같은 요청으로 결과를 다시 확인해 주세요.";
function invalid(sent=false):never{throw new FarmWorkCancelAllError(sent?unknown:"모집 명단 응답을 확인할 수 없어요. 다시 조회해 주세요.",null,null,sent);}
function parsePreview(v:unknown,postingId:number,scheduleId:number):CancelAllPreview{
 if(!obj(v)||v.jobPostingId!==postingId||v.workScheduleId!==scheduleId||!date(v.workDate)||!statuses.has(String(v.recruitmentStatus))||!hash(v.targetsVersion)||!count(v.confirmedCount)||!count(v.alreadyCancelledCount)||!count(v.pendingCount)||!Array.isArray(v.items))invalid();
 const items:CancelAllTarget[]=v.items.map(x=>{
   if(!obj(x)||!id(x.applicationId)||!id(x.workerId)||!id(x.applicationRound)||x.applicationRound>2147483647||!(x.assignmentId===null||id(x.assignmentId)))invalid();
   const assigned=x.assignmentId!==null;
   if(assigned?x.applicationStatus!=="SELECTED"||!["CONFIRMED","CANCELLED","EARLY_ENDED","COMPLETED"].includes(String(x.workStatus)):
     !["PENDING","NOT_SELECTED"].includes(String(x.applicationStatus))||x.workStatus!==x.applicationStatus)invalid();
   return Object.freeze({applicationId:x.applicationId,workerId:x.workerId,applicationRound:x.applicationRound,applicationStatus:String(x.applicationStatus),assignmentId:x.assignmentId as number|null,workStatus:String(x.workStatus)});
 });
 if(new Set(items.map(x=>x.applicationId)).size!==items.length||new Set(items.map(x=>x.workerId)).size!==items.length||
   new Set(items.filter(x=>x.assignmentId!==null).map(x=>x.assignmentId)).size!==items.filter(x=>x.assignmentId!==null).length||
   items.filter(x=>x.workStatus==="PENDING").length!==v.pendingCount||items.filter(x=>x.workStatus==="CONFIRMED").length!==v.confirmedCount||items.filter(x=>x.workStatus==="CANCELLED").length!==v.alreadyCancelledCount)invalid();
 return Object.freeze({jobPostingId:postingId,workScheduleId:scheduleId,workDate:v.workDate,recruitmentStatus:v.recruitmentStatus as CancelAllStatus,targetsVersion:v.targetsVersion.toLowerCase(),confirmedCount:v.confirmedCount,alreadyCancelledCount:v.alreadyCancelledCount,pendingCount:v.pendingCount,items:Object.freeze(items)});
}
// 서버의 Character.isWhitespace || Character.isSpaceChar와 같은 공백만 제거한다. FEFF는 유지한다.
export function normalizeCancelDetail(value:string|null):string|null{
 if(value===null)return null;
 const space="[\\u0009-\\u000d\\u001c-\\u0020\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]";
 return value.replace(new RegExp("^"+space+"+|"+space+"+$","gu"),"")||null;
}
function reason(input:CancelReasonInput):CancelReasonInput{
 if(!input||!["WEATHER","FARM_CIRCUMSTANCES","OTHER"].includes(input.reasonCode)||
   (input.reasonCode==="WEATHER"?!["RAIN","WIND","HEAT","OTHER"].includes(input.weatherReasonCode??""):input.weatherReasonCode!==null)||
   !(input.reasonDetail===null||typeof input.reasonDetail==="string"))throw new FarmWorkCancelAllError("취소 사유와 기상 세부 사유를 확인해 주세요.",400,"INVALID_REQUEST");
 const detail=normalizeCancelDetail(input.reasonDetail);
 if(detail!==null&&Array.from(detail).length>500)throw new FarmWorkCancelAllError("상세 설명은 앞뒤 공백 정리 후 최대 500자로 입력해 주세요.",400,"REASON_DETAIL_TOO_LONG");
 return Object.freeze({reasonCode:input.reasonCode,weatherReasonCode:input.weatherReasonCode,reasonDetail:detail});
}
export function prepareWorkCancelAll(preview:CancelAllPreview,input:CancelReasonInput):CancelAllRequest{
 const verified=parsePreview(preview,preview.jobPostingId,preview.workScheduleId);
 if(verified.recruitmentStatus==="REMOVED")throw new FarmWorkCancelAllError(messages.RECRUITMENT_CANCELLED,409,"RECRUITMENT_CANCELLED");
 if(verified.items.some(x=>["EARLY_ENDED","COMPLETED"].includes(x.workStatus)))throw new FarmWorkCancelAllError(messages.WORK_ALREADY_FINISHED,409,"WORK_ALREADY_FINISHED");
 const validated=reason(input),key=globalThis.crypto?.randomUUID?.();
 if(!uuid(key))throw new FarmWorkCancelAllError("취소 요청 키를 만들지 못했어요. 브라우저 보안 연결을 확인해 주세요.");
 return snapshot({...validated,jobPostingId:verified.jobPostingId,workScheduleId:verified.workScheduleId,workDate:verified.workDate,idempotencyKey:key,expectedTargetsVersion:verified.targetsVersion,
 confirmedCount:verified.confirmedCount,alreadyCancelledCount:verified.alreadyCancelledCount,pendingCount:verified.pendingCount,recruitmentStatus:verified.recruitmentStatus,
 assignmentIds:verified.items.filter(x=>x.workStatus==="CONFIRMED").map(x=>x.assignmentId as number).sort((a,b)=>a-b)});
}
function snapshot(r:CancelAllRequest):CancelAllRequest{
 if(!r||!id(r.jobPostingId)||!id(r.workScheduleId)||!date(r.workDate)||!uuid(r.idempotencyKey)||!hash(r.expectedTargetsVersion)||!count(r.confirmedCount)||!count(r.alreadyCancelledCount)||!count(r.pendingCount)||!["OPEN","PAUSED","CLOSED"].includes(r.recruitmentStatus)||!Array.isArray(r.assignmentIds)||!r.assignmentIds.every(id)||new Set(r.assignmentIds).size!==r.assignmentIds.length||r.assignmentIds.length!==r.confirmedCount)throw new FarmWorkCancelAllError("전체 취소 요청을 다시 준비해 주세요.",400,"INVALID_REQUEST");
 return Object.freeze({...reason(r),jobPostingId:r.jobPostingId,workScheduleId:r.workScheduleId,workDate:r.workDate,idempotencyKey:r.idempotencyKey,expectedTargetsVersion:r.expectedTargetsVersion,
 confirmedCount:r.confirmedCount,alreadyCancelledCount:r.alreadyCancelledCount,pendingCount:r.pendingCount,recruitmentStatus:r.recruitmentStatus,assignmentIds:Object.freeze([...r.assignmentIds].sort((a,b)=>a-b))});
}
function receipt(v:unknown,r:CancelAllRequest):CancelAllReceipt{
 if(!obj(v)||v.jobPostingId!==r.jobPostingId||v.workScheduleId!==r.workScheduleId||v.recruitmentStatus!=="CLOSED"||!count(v.newlyCancelledCount)||!count(v.alreadyCancelledCount)||!count(v.notSelectedCount)||v.newlyCancelledCount!==r.confirmedCount||v.alreadyCancelledCount!==r.alreadyCancelledCount||v.notSelectedCount!==r.pendingCount||!Array.isArray(v.items)||v.items.length!==r.assignmentIds.length)invalid(true);
 const changes=new Set<number>();
 const items:CancelledItem[]=v.items.map((item,index)=>{
   if(!obj(item)||item.assignmentId!==r.assignmentIds[index]||!id(item.changeId)||changes.has(item.changeId)||item.changeType!=="CANCELLED"||typeof item.sourceVersion!=="string"||!/^[1-9][0-9]{0,18}$/.test(item.sourceVersion)||BigInt(item.sourceVersion)>9223372036854775807n||!instant(item.effectiveAt)||!instant(item.recordedAt)||!instant(item.updatedAt)||item.effectiveAt!==item.recordedAt||item.recordedAt!==item.updatedAt)invalid(true);
   changes.add(item.changeId);
   return Object.freeze({assignmentId:item.assignmentId as number,changeId:item.changeId,changeType:"CANCELLED",sourceVersion:item.sourceVersion,effectiveAt:item.effectiveAt,recordedAt:item.recordedAt,updatedAt:item.updatedAt});
 });
 return Object.freeze({jobPostingId:r.jobPostingId,workScheduleId:r.workScheduleId,recruitmentStatus:"CLOSED",newlyCancelledCount:v.newlyCancelledCount,alreadyCancelledCount:v.alreadyCancelledCount,notSelectedCount:v.notSelectedCount,items:Object.freeze(items)});
}
export async function requireCancelAllEmployer(memberId:number,signal?:AbortSignal){
 const member=await getFarmMe(signal);
 if(!member||member.role!=="EMPLOYER"||member.id!==memberId)throw new FarmWorkCancelAllError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.",401,null,false,true);
}
async function execute<T>(memberId:number,postingId:number,scheduleId:number,read:(body:unknown)=>T,signal?:AbortSignal,r?:CancelAllRequest,onSent?:()=>void):Promise<T>{
 if(!id(memberId)||!id(postingId)||!id(scheduleId))throw new FarmWorkCancelAllError("공고·날짜와 고용주 로그인을 확인해 주세요.",400);
 const controller=new AbortController(),abort=()=>controller.abort();
 if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=globalThis.setTimeout(abort,20000);let sent=false,rejectedStatus:number|null=null;
 try{
   await requireCancelAllEmployer(memberId,controller.signal);
   if(controller.signal.aborted)throw new Error("aborted");
   let csrf:Record<string,string>={};
   if(r){
     csrf=await getFarmCsrfHeaders(controller.signal);
     const entries=Object.entries(csrf);
     if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase())||!entries[0][1].trim())throw new FarmWorkCancelAllError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
     await requireCancelAllEmployer(memberId,controller.signal);
   }
   if(controller.signal.aborted)throw new Error("aborted");
   const url="/api/farm/job-postings/"+postingId+"/schedules/"+scheduleId+"/work-cancellations"+(r?"":"/preview");
   const init:RequestInit={method:r?"POST":"GET",credentials:"same-origin",cache:"no-store",redirect:"error",signal:controller.signal,headers:r?{Accept:"application/json","Content-Type":"application/json","Idempotency-Key":r.idempotencyKey,...csrf}:{Accept:"application/json"}};
   if(r){init.body=JSON.stringify({expectedTargetsVersion:r.expectedTargetsVersion,reasonCode:r.reasonCode,weatherReasonCode:r.weatherReasonCode,reasonDetail:r.reasonDetail});sent=true;onSent?.();}
   const response=await fetch(url,init);
   if([400,401,403,404,409,415].includes(response.status))rejectedStatus=response.status;
   if(response.status===401||response.status===403)throw new FarmWorkCancelAllError("로그인 상태를 확인한 뒤 다시 진행해 주세요.",response.status,null,false,true,sent);
   let body:unknown=null;
   if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json"){
     try{body=await response.json();}catch{if(!rejectedStatus)invalid(sent);}
   }else if(!rejectedStatus)invalid(sent);
   if(rejectedStatus){
     const code=obj(body)&&typeof body.code==="string"?body.code:null;
     throw new FarmWorkCancelAllError(code&&messages[code]?messages[code]:"요청이 거절됐어요. 최신 명단을 확인한 뒤 다시 준비해 주세요.",rejectedStatus,code,false,false,sent);
   }
   if(response.status!==200)throw new FarmWorkCancelAllError(sent?unknown:"최신 모집 명단을 불러오지 못했어요.",response.status,null,sent,false,sent);
   await requireCancelAllEmployer(memberId,controller.signal);
   if(controller.signal.aborted)throw new Error("aborted");
   return read(body);
 }catch(e){
   if(e instanceof FarmWorkCancelAllError)throw new FarmWorkCancelAllError(e.message,e.status,e.code,e.outcomeUnknown||sent&&rejectedStatus===null,e.sessionChanged,sent);
   const changed=e instanceof FarmAuthError&&[401,403].includes(e.status??0);
   throw new FarmWorkCancelAllError(rejectedStatus?"요청이 거절됐어요. 최신 명단을 다시 확인해 주세요.":sent?unknown:"명단 조회 또는 전체 취소 전처리를 완료하지 못했어요. 다시 시도해 주세요.",rejectedStatus??(e instanceof FarmAuthError?e.status:null),null,sent&&!rejectedStatus,changed,sent);
 }finally{globalThis.clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export function getWorkCancelAllPreview(memberId:number,postingId:number,scheduleId:number,signal?:AbortSignal){return execute(memberId,postingId,scheduleId,body=>parsePreview(body,postingId,scheduleId),signal);}
export function cancelAllFarmWork(memberId:number,input:CancelAllRequest,signal?:AbortSignal,onSent?:()=>void){const r=snapshot(input);return execute(memberId,r.jobPostingId,r.workScheduleId,body=>receipt(body,r),signal,r,onSent);}
