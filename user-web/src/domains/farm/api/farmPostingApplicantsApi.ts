import {FarmApplicantError,readApplicantResource} from "./farmApplicantApi";
import {isWorkDate} from "./farmApplicationHistoryApi";
export const postingApplicantFilters=["ALL","PENDING","CONFIRMED","NOT_SELECTED","WITHDRAWN","CANCELLED","EARLY_ENDED","COMPLETED","UNKNOWN"] as const;
export type PostingApplicantFilter=typeof postingApplicantFilters[number];
export type PostingApplicantDate={applicationId:number;workScheduleId:number;workDate:string;applicationRound:number;status:string;workStatus:PostingApplicantFilter;notSelectedReasonCode:string|null};
export type PostingApplicantPerson={workerId:number;name:string;maskedPhone:string|null;phoneState:string;dates:PostingApplicantDate[]};
export type PostingApplicantPage={jobPostingId:number;items:PostingApplicantPerson[];nextCursor:string|null;hasMore:boolean};
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const id=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>0;
function invalid():never{throw new FarmApplicantError("지원자별 보기 응답을 확인하지 못했어요. 다시 조회해 주세요.");}
export function getPostingApplicants(memberId:number,postingId:number,status:PostingApplicantFilter,limit:number,cursor:string|null,signal?:AbortSignal){
 if(!id(postingId)||!postingApplicantFilters.includes(status)||!Number.isInteger(limit)||limit<1||limit>100||cursor!==null&&(!/^[A-Za-z0-9_-]+$/.test(cursor)||cursor.length>256))throw new FarmApplicantError("공고·필터·조회 개수를 확인해 주세요.",400);
 const params=new URLSearchParams({status,limit:String(limit)});if(cursor!==null)params.set("cursor",cursor);
 return readApplicantResource(memberId,postingId+"/applicant-groups?"+params,signal,v=>{
  if(!obj(v)||v.jobPostingId!==postingId||!Array.isArray(v.items)||v.items.length>limit||typeof v.hasMore!=="boolean"||!(v.nextCursor===null||typeof v.nextCursor==="string"&&/^[A-Za-z0-9_-]{1,256}$/.test(v.nextCursor))||v.hasMore!==(v.nextCursor!==null)||v.nextCursor!==null&&v.nextCursor===cursor)invalid();
  const allApplications=new Set<number>();
  const items=v.items.map((x):PostingApplicantPerson=>{
   if(!obj(x)||!id(x.workerId)||typeof x.name!=="string"||!["AVAILABLE","NOT_REGISTERED","INVALID_FORMAT"].includes(String(x.phoneState))||!(x.phoneState==="AVAILABLE"?typeof x.maskedPhone==="string"&&/^\d{3}-\*{3,4}-\d{4}$/.test(x.maskedPhone):x.maskedPhone===null)||!Array.isArray(x.dates)||!x.dates.length)invalid();
   const dates=x.dates.map((d):PostingApplicantDate=>{
    if(!obj(d)||!id(d.applicationId)||!id(d.workScheduleId)||!isWorkDate(d.workDate)||!id(d.applicationRound)||!["PENDING","SELECTED","NOT_SELECTED","CANCELLED"].includes(String(d.status))||!postingApplicantFilters.includes(d.workStatus as PostingApplicantFilter)||d.workStatus==="ALL"||!(d.notSelectedReasonCode===null||typeof d.notSelectedReasonCode==="string"))invalid();
    if((d.workStatus==="WITHDRAWN")!==(d.status==="NOT_SELECTED"&&d.notSelectedReasonCode==="WORKER_WITHDRAWN"))invalid();
    if(allApplications.has(d.applicationId))invalid();allApplications.add(d.applicationId);
    return {applicationId:d.applicationId,workScheduleId:d.workScheduleId,workDate:d.workDate,applicationRound:d.applicationRound,status:String(d.status),workStatus:d.workStatus as PostingApplicantFilter,notSelectedReasonCode:d.notSelectedReasonCode};
   });
   if(new Set(dates.map(d=>d.workScheduleId)).size!==dates.length||status!=="ALL"&&!dates.some(d=>d.workStatus===status))invalid();
   return {workerId:x.workerId,name:x.name,maskedPhone:x.maskedPhone as string|null,phoneState:String(x.phoneState),dates};
  });
  if(new Set(items.map(p=>p.workerId)).size!==items.length||v.hasMore&&!items.length)invalid();
  return {jobPostingId:postingId,items,nextCursor:v.nextCursor as string|null,hasMore:v.hasMore} satisfies PostingApplicantPage;
 });
}
