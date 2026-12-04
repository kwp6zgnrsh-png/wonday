import {FarmAuthError,getFarmMe,getFarmCsrfHeaders} from "./farmAuthApi";
import {isWorkDate} from "./farmApplicationHistoryApi";
export type ResumeFields=Readonly<{summary:string;experience:string;vehicleOwnership:"OWNED"|"NOT_OWNED"|null}>;
export type ResumeView=ResumeFields&Readonly<{registered:boolean;version:number;updatedAt:string|null}>;
export type ResumeRequest=ResumeFields&Readonly<{expectedVersion:number}>;
export class FarmResumeError extends Error {
 readonly status:number|null;readonly code:string|null;readonly sessionChanged:boolean;readonly outcomeUnknown:boolean;readonly requestSent:boolean;readonly definiteRejection:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,sessionChanged=false,outcomeUnknown=false,requestSent=false,definiteRejection=false){super(message);this.name="FarmResumeError";this.status=status;this.code=code;this.sessionChanged=sessionChanged;this.outcomeUnknown=outcomeUnknown;this.requestSent=requestSent;this.definiteRejection=definiteRejection;}
}
export const emptyResume:ResumeFields=Object.freeze({summary:"",experience:"",vehicleOwnership:null});
export const sameResume=(a:ResumeFields,b:ResumeFields)=>a.summary===b.summary&&a.experience===b.experience&&a.vehicleOwnership===b.vehicleOwnership;
export function validResume(v:ResumeFields){return typeof v?.summary==="string"&&v.summary.length<=800&&typeof v.experience==="string"&&v.experience.length<=800&&(v.vehicleOwnership===null||v.vehicleOwnership==="OWNED"||v.vehicleOwnership==="NOT_OWNED");}
const object=(v:unknown):v is Record<string,unknown>=>!!v&&typeof v==="object"&&!Array.isArray(v);
export async function requireResumeWorker(member:number,signal?:AbortSignal){
 const me=await getFarmMe(signal);if(!me||me.id!==member||me.role!=="WORKER")throw new FarmResumeError("로그인 계정이 변경됐거나 만료됐어요.",401,"WORKER_ROLE_REQUIRED",true);return me;
}
export function parseResume(v:unknown):ResumeView{
 if(!object(v)||!validResume(v as ResumeFields)||typeof v.registered!=="boolean"||!Number.isInteger(v.version)||Number(v.version)<0||Number(v.version)>2147483647||
  !(v.updatedAt===null||typeof v.updatedAt==="string"&&/^\d{4}-\d{2}-\d{2}T[0-2]\d:[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-]\d{2}:\d{2})$/.test(v.updatedAt)&&isWorkDate(v.updatedAt.slice(0,10))&&Number.isFinite(Date.parse(v.updatedAt)))||
  (v.registered?(Number(v.version)<1||v.updatedAt===null):(v.version!==0||v.updatedAt!==null||v.summary!==""||v.experience!==""||v.vehicleOwnership!==null)))throw new FarmResumeError("이력서 응답을 확인하지 못했어요.");
 return Object.freeze({registered:v.registered as boolean,summary:v.summary as string,experience:v.experience as string,vehicleOwnership:v.vehicleOwnership as ResumeFields["vehicleOwnership"],version:v.version as number,updatedAt:v.updatedAt as string|null});
}
async function request(member:number,signal?:AbortSignal,input?:ResumeRequest,onSent?:()=>void):Promise<ResumeView>{
 if(!Number.isSafeInteger(member)||member<=0)throw new FarmResumeError("로그인을 확인해 주세요.",401,null,true);
 const c=new AbortController(),abort=()=>c.abort();if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=setTimeout(abort,20000);let sent=false,status:number|null=null,code:string|null=null,definite=false,verified=false;
 const active=()=>{if(c.signal.aborted)throw new Error("aborted");};
 try{
  active();await requireResumeWorker(member,c.signal);active();const headers:Record<string,string>={Accept:"application/json"};
  if(input){
   const csrf=await getFarmCsrfHeaders(c.signal),fields=Object.entries(csrf);active();
   if(fields.length!==1||!["x-csrf-token","x-xsrf-token"].includes(fields[0][0].toLowerCase())||!fields[0][1].trim()||/[\r\n]/.test(fields[0][1]))throw new FarmResumeError("보안 확인 정보를 받지 못했어요.");
   Object.assign(headers,csrf,{"Content-Type":"application/json"});await requireResumeWorker(member,c.signal);active();sent=true;onSent?.();
  }
  const response=await fetch("/api/farm/me/resume",{method:input?"PUT":"GET",credentials:"same-origin",cache:"no-store",redirect:"error",headers,body:input?JSON.stringify(input):undefined,signal:c.signal});status=response.status;
  if(status===401){definite=!!input;throw new FarmResumeError("로그인 상태를 확인해 주세요.",401,null,true);}
  let v:unknown=null;try{if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json")v=await response.json();}catch{/* Preserve received HTTP status; a body is required for success. */}
  code=object(v)&&typeof v.code==="string"?v.code:null;
  definite=!!input&&(status===403||status===400&&code==="INVALID_RESUME"||status===409&&["RESUME_VERSION_CONFLICT","RESUME_WRITE_CONFLICT","RESUME_VERSION_EXHAUSTED"].includes(code??""));
  await requireResumeWorker(member,c.signal);active();verified=true;
  if(status!==200)throw new FarmResumeError(status===409?"최신 이력서와 작성 내용을 다시 비교해 주세요.":"이력서를 조회·저장하지 못했어요.",status,code,code==="WORKER_ROLE_REQUIRED");
  const parsed=parseResume(v);
  if(input&&(!parsed.registered||!sameResume(parsed,input)||![input.expectedVersion,input.expectedVersion+1].includes(parsed.version)))throw new FarmResumeError("저장 응답을 확인하지 못했어요.");
  return parsed;
 }catch(e){
  const known=e instanceof FarmResumeError?e:null,changed=known?.sessionChanged??(e instanceof FarmAuthError&&[401,403].includes(e.status??0));
  throw new FarmResumeError(known?.message??(sent?"이력서 저장 결과가 미확정이에요. 같은 내용으로 결과를 확인해 주세요.":"이력서를 확인하지 못했어요."),status??known?.status??(e instanceof FarmAuthError?e.status:null),code??known?.code??null,changed,sent&&(!definite||!verified&&status!==401&&status!==403),sent,definite&&(verified||status===401||status===403));
 }finally{clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export const getResume=(member:number,signal?:AbortSignal)=>request(member,signal);
export function putResume(member:number,input:ResumeRequest,signal?:AbortSignal,onSent?:()=>void){
 if(!validResume(input)||!Number.isInteger(input.expectedVersion)||input.expectedVersion<0||input.expectedVersion>2147483647)throw new FarmResumeError("자기소개·농작업 경험은 각각 800자 이내로 입력해 주세요.",400);
 return request(member,signal,Object.freeze({expectedVersion:input.expectedVersion,summary:input.summary,experience:input.experience,vehicleOwnership:input.vehicleOwnership}),onSent);
}
