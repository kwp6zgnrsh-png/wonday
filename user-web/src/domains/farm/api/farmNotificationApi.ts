import {FarmAuthError,getFarmMe,getFarmCsrfHeaders} from "./farmAuthApi";
import type {FarmRole} from "./farmAuthApi";
import {isWorkDate} from "./farmApplicationHistoryApi";
export type NotificationItem=Readonly<{notificationId:number;kind:string;applicationId:number;jobPostingId:number;workScheduleId:number;title:string;workerName:string|null;workDate:string;occurredAt:string;readAt:string|null}>;
export type NotificationPage=Readonly<{items:readonly NotificationItem[];nextCursor:string|null;hasMore:boolean}>;
export type NotificationRead=Readonly<{notificationId:number;readAt:string}>;
export class FarmNotificationError extends Error {
 readonly status:number|null;readonly sessionChanged:boolean;readonly outcomeUnknown:boolean;readonly code:string|null;
 constructor(message="알림을 조회하지 못했어요.",status:number|null=null,sessionChanged=false,outcomeUnknown=false,code:string|null=null){super(message);this.name="FarmNotificationError";this.status=status;this.sessionChanged=sessionChanged;this.outcomeUnknown=outcomeUnknown;this.code=code;}
}
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const id=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>0;
const instant=(v:unknown):v is string=>typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T.*(?:Z|[+-]\d{2}:\d{2})$/.test(v)&&Number.isFinite(Date.parse(v));
function invalid():never{throw new FarmNotificationError("알림 응답을 확인하지 못했어요. 다시 조회해 주세요.");}
export async function requireNotificationMember(member:number,role:FarmRole,signal?:AbortSignal){const me=await getFarmMe(signal);if(!me||me.id!==member||me.role!==role)throw new FarmNotificationError("로그인 계정 또는 역할이 변경됐어요.",401,true);return me;}
async function request(member:number,role:FarmRole,path:string,signal?:AbortSignal,write=false,onSent?:()=>void){
 if(!id(member)||!["WORKER","EMPLOYER"].includes(role))throw new FarmNotificationError("로그인을 확인해 주세요.",401,true);
 const c=new AbortController(),abort=()=>c.abort();if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});const timer=setTimeout(abort,20000);let sent=false,status:number|null=null;
 const active=()=>{if(c.signal.aborted)throw new Error("aborted");};
 try{
  active();await requireNotificationMember(member,role,c.signal);active();const headers:Record<string,string>={Accept:"application/json"};
  if(write){const csrf=await getFarmCsrfHeaders(c.signal);active();const entries=Object.entries(csrf);if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase())||!entries[0][1].trim()||/[\r\n]/.test(entries[0][1]))throw new FarmNotificationError("보안 확인 정보를 받지 못했어요.");Object.assign(headers,csrf);await requireNotificationMember(member,role,c.signal);active();sent=true;onSent?.();}
  const response=await fetch("/api/farm/me/notifications"+path,{method:write?"PUT":"GET",credentials:"same-origin",cache:"no-store",redirect:"error",headers,signal:c.signal});status=response.status;
  if(status===401)throw new FarmNotificationError("로그인 상태를 확인해 주세요.",401,true);
  let value:unknown=null;try{if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json")value=await response.json();}catch{/* 받은 HTTP 상태 보존 */}
  const code=obj(value)&&typeof value.code==="string"?value.code:null;
  if(status===403&&(!write||code==="NOTIFICATION_SESSION_CHANGED"))throw new FarmNotificationError("로그인 계정과 역할을 확인해 주세요.",403,true,false,code);
  await requireNotificationMember(member,role,c.signal);active();
  if(status!==200)throw new FarmNotificationError(code==="INVALID_CURSOR"?"처음부터 알림을 다시 조회해 주세요.":status===404?"본인의 알림을 찾을 수 없어요.":"알림 요청을 완료하지 못했어요.",status,false,write&&![400,404].includes(status),code);
  return value;
 }catch(e){const known=e instanceof FarmNotificationError?e:null;throw new FarmNotificationError(known?.message??"알림 요청 결과를 확인하지 못했어요.",status??known?.status??(e instanceof FarmAuthError?e.status:null),known?.sessionChanged??(e instanceof FarmAuthError&&[401,403].includes(e.status??0)),known?.outcomeUnknown??sent,known?.code??null);}
 finally{clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export async function getNotifications(member:number,role:FarmRole,status:"ALL"|"READ"|"UNREAD",limit:number,cursor:string|null,signal?:AbortSignal):Promise<NotificationPage>{
 if(!["ALL","READ","UNREAD"].includes(status)||!Number.isInteger(limit)||limit<1||limit>100||cursor!==null&&(!/^[A-Za-z0-9_-]{1,256}$/.test(cursor)))throw new FarmNotificationError("알림 조회 조건을 확인해 주세요.",400);
 const params=new URLSearchParams({status,limit:String(limit)});if(cursor!==null)params.set("cursor",cursor);const v=await request(member,role,"?"+params,signal);
 if(!obj(v)||!Array.isArray(v.items)||v.items.length>limit||typeof v.hasMore!=="boolean"||!(v.nextCursor===null||typeof v.nextCursor==="string"&&/^[A-Za-z0-9_-]{1,256}$/.test(v.nextCursor))||v.hasMore!==(v.nextCursor!==null)||v.nextCursor!==null&&v.nextCursor===cursor)invalid();
 const kinds=role==="EMPLOYER"?["APPLICATION_RECEIVED"]:["SELECTED","TERMS_CHANGED","NOT_SELECTED","WORK_CANCELLED","EARLY_ENDED","COMPLETED"];
 const items=v.items.map((n):NotificationItem=>{if(!obj(n)||!id(n.notificationId)||!kinds.includes(String(n.kind))||!id(n.applicationId)||!id(n.jobPostingId)||!id(n.workScheduleId)||typeof n.title!=="string"||!(n.workerName===null||typeof n.workerName==="string")||role==="WORKER"&&n.workerName!==null||!isWorkDate(n.workDate)||!instant(n.occurredAt)||!(n.readAt===null||instant(n.readAt))||status==="UNREAD"&&n.readAt!==null||status==="READ"&&n.readAt===null)invalid();return {notificationId:n.notificationId,kind:String(n.kind),applicationId:n.applicationId,jobPostingId:n.jobPostingId,workScheduleId:n.workScheduleId,title:n.title,workerName:n.workerName,workDate:n.workDate,occurredAt:n.occurredAt,readAt:n.readAt};});
 if(new Set(items.map(n=>n.notificationId)).size!==items.length||v.hasMore&&!items.length||items.some((n,i)=>i>0&&n.notificationId>=items[i-1].notificationId))invalid();return {items,nextCursor:v.nextCursor as string|null,hasMore:v.hasMore};
}
export async function getNotificationSummary(member:number,role:FarmRole,signal?:AbortSignal){const v=await request(member,role,"/summary",signal);if(!obj(v)||typeof v.unreadCount!=="number"||!Number.isSafeInteger(v.unreadCount)||v.unreadCount<0)invalid();return v.unreadCount;}
export async function markNotificationRead(member:number,role:FarmRole,notification:number,signal?:AbortSignal,onSent?:()=>void):Promise<NotificationRead>{if(!id(notification))throw new FarmNotificationError("알림을 확인해 주세요.",400);const v=await request(member,role,"/"+notification+"/read",signal,true,onSent);if(!obj(v)||v.notificationId!==notification||!instant(v.readAt))throw new FarmNotificationError("읽음 처리 결과가 미확정이에요.",200,false,true);return {notificationId:notification,readAt:v.readAt};}
