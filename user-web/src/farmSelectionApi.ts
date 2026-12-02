import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";

export type SelectionRequest = Readonly<{postingId:number;scheduleId:number;applicationId:number;workerId:number;termsVersion:number}>;
export type SelectionReceipt = Readonly<{httpStatus:200|201;applicationId:number;workScheduleId:number;workerId:number;status:"SELECTED";assignmentId:number;agreedTermsVersion:number|null;confirmedAt:string|null;workStatus:"CONFIRMED"|"EARLY_ENDED"|"COMPLETED";completedAt:string|null;agreedWorkGroupId:string|null}>;
export class FarmSelectionError extends Error {
  readonly status:number|null;readonly code:string|null;readonly outcomeUnknown:boolean;readonly sessionChanged:boolean;readonly requestSent:boolean;readonly postRejected:boolean;
  constructor(message:string,status:number|null=null,code:string|null=null,outcomeUnknown=false,sessionChanged=false,requestSent=false,postRejected=false){super(message);this.name="FarmSelectionError";this.status=status;this.code=code;this.outcomeUnknown=outcomeUnknown;this.sessionChanged=sessionChanged;this.requestSent=requestSent;this.postRejected=postRejected;}
}
const id=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>0;
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const instant=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-](?:0\d|1[0-8]):[0-5]\d)$/.test(v)&&Number.isFinite(Date.parse(v))&&new Date(Date.parse(v.slice(0,10)+"T00:00:00Z")).toISOString().slice(0,10)===v.slice(0,10);
const unknown="선정 결과를 확인하지 못했어요. 같은 지원 건의 ‘선정 결과 다시 확인’을 눌러 주세요.";
const messages:Record<string,string>={
 TERMS_VERSION_CONFLICT:"근무 조건이 변경됐어요. 최신 조건을 확인한 뒤 다시 선정해 주세요.",
 CONDITION_RECONFIRMATION_REQUIRED:"근로자가 최신 조건을 재확인한 뒤 선정할 수 있어요.",
 APPLICATION_NOT_PENDING:"현재 회차의 지원 대기자만 새로 선정할 수 있어요.",
 SELECTION_NOT_ALLOWED:"마감되거나 모집 취소된 날짜는 새로 선정할 수 없어요.",
 WORK_ALREADY_STARTED:"근무 시작 전까지만 새로 선정할 수 있어요.",
 CAPACITY_FULL:"정원이 찼어요. 최신 명단과 확정 인원을 확인해 주세요.",
 ALREADY_CONFIRMED:"이미 유효한 확정 근무가 있어요. 최신 내역을 확인해 주세요.",
 WORK_ASSIGNMENT_CANCELLED:"취소된 확정 근무는 다시 선정할 수 없어요.",
 WORK_LOCATION_INCOMPLETE:"공고의 작업지 좌표를 먼저 보완해 주세요.",
 WORK_GROUP_INCOMPLETE:"공고의 작업군을 먼저 보완해 주세요.",
 WORK_TERMS_UNAVAILABLE:"공고의 날짜·시간·근무 조건을 먼저 확인해 주세요.",
 WORKER_UNAVAILABLE:"근로자 계정 상태를 확인해 주세요.",
 WORK_STATE_CONFLICT:"근무 상태가 달라졌어요. 최신 내역을 확인해 주세요.",
 APPLICATION_STATE_CONFLICT:"지원 상태가 달라졌어요. 최신 내역을 확인해 주세요.",
};
function receipt(v:unknown,r:SelectionRequest,httpStatus:200|201):SelectionReceipt{
 if(!obj(v)||v.applicationId!==r.applicationId||v.workScheduleId!==r.scheduleId||v.workerId!==r.workerId||v.status!=="SELECTED"||!id(v.assignmentId)||
   !(v.agreedTermsVersion===null||id(v.agreedTermsVersion))||!(v.confirmedAt===null||instant(v.confirmedAt))||
   !["CONFIRMED","EARLY_ENDED","COMPLETED"].includes(String(v.workStatus))||!(v.completedAt===null||instant(v.completedAt))||
   !(v.agreedWorkGroupId===null||typeof v.agreedWorkGroupId==="string"&&/^(OPEN_FIELD|FACILITY)_(HARVEST|TRANSPLANTING|PESTICIDE_SPRAYING)$/.test(v.agreedWorkGroupId))||
   (v.workStatus==="COMPLETED"?!instant(v.completedAt):v.completedAt!==null)||
   httpStatus===201&&(v.agreedWorkGroupId===null||v.agreedTermsVersion!==r.termsVersion||!instant(v.confirmedAt)||v.workStatus!=="CONFIRMED"))
   throw new FarmSelectionError(unknown,httpStatus,null,true);
 return Object.freeze({httpStatus,applicationId:r.applicationId,workScheduleId:r.scheduleId,workerId:r.workerId,status:"SELECTED",assignmentId:v.assignmentId,
   agreedTermsVersion:v.agreedTermsVersion as number|null,confirmedAt:v.confirmedAt as string|null,workStatus:v.workStatus as SelectionReceipt["workStatus"],
   completedAt:v.completedAt as string|null,agreedWorkGroupId:v.agreedWorkGroupId as string|null});
}
export async function selectFarmApplicant(memberId:number,r:SelectionRequest,signal?:AbortSignal,onSent?:()=>void):Promise<SelectionReceipt>{
 if(!id(memberId)||!r||![r.postingId,r.scheduleId,r.applicationId,r.workerId,r.termsVersion].every(id))throw new FarmSelectionError("선정할 지원자와 조건 버전을 다시 확인해 주세요.",400);
 const controller=new AbortController(),abort=()=>controller.abort();
 if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=globalThis.setTimeout(abort,20000);let sent=false;
 async function same(){
   const member=await getFarmMe(controller.signal);
   if(!member||member.id!==memberId||member.role!=="EMPLOYER")throw new FarmSelectionError("로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.",401,null,sent,true);
 }
 try{
   await same();
   const csrf=await getFarmCsrfHeaders(controller.signal),entries=Object.entries(csrf);
   if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase()))throw new FarmSelectionError("보안 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
   await same();if(controller.signal.aborted)throw new FarmSelectionError("선정 요청 전에 연결이 중단됐어요.");
   sent=true;onSent?.();
   const response=await fetch("/api/farm/job-postings/"+r.postingId+"/schedules/"+r.scheduleId+"/applications/"+r.applicationId+"/selection",{
     method:"POST",credentials:"same-origin",cache:"no-store",redirect:"error",signal:controller.signal,
     headers:{Accept:"application/json","Content-Type":"application/json",...csrf},body:JSON.stringify({termsVersion:r.termsVersion})});
   // 이 POST의 인증 거절은 헤더로 확정된다. 본문/후속 세션 조회 실패로 미확정으로 바꾸지 않는다.
   if(response.status===401||response.status===403)throw new FarmSelectionError("선정 요청이 인증·권한 검사에서 거절됐어요. 재인증 후 최신 조건을 다시 확인해 주세요.",response.status,null,false,true,sent,true);
   let body:unknown=null;
   if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json"){try{body=await response.json();}catch{/* 상세 오류가 없으면 결과 미확정으로 둔다. */}}
   await same();if(controller.signal.aborted)throw new FarmSelectionError(unknown,null,null,true);
   if(response.status===200||response.status===201)return receipt(body,r,response.status);
   const code=obj(body)&&typeof body.code==="string"?body.code:null;
   if([400,404,415].includes(response.status))throw new FarmSelectionError(response.status===404?"지원자·공고·일정을 찾을 수 없어요. 최신 명단을 확인해 주세요.":"요청을 처리하지 못했어요. 최신 상세를 확인해 주세요.",response.status,code);
   if(response.status===409&&code&&messages[code])throw new FarmSelectionError(messages[code],409,code);
   throw new FarmSelectionError(unknown,response.status,code,true);
 }catch(e){
   if(e instanceof FarmSelectionError)throw new FarmSelectionError(e.message,e.status,e.code,e.outcomeUnknown,e.sessionChanged,sent,e.postRejected);
   throw new FarmSelectionError(sent?unknown:"선정 요청을 보내지 못했어요. 연결 상태를 확인한 뒤 다시 시도해 주세요.",e instanceof FarmAuthError?e.status:null,null,sent,e instanceof FarmAuthError&&[401,403].includes(e.status??0),sent);
 }finally{globalThis.clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
