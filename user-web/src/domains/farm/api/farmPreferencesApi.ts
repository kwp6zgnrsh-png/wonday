import {FarmAuthError,getFarmMe,getFarmCsrfHeaders} from "./farmAuthApi";
import {emptyServerSearch,normalizeServerSearch} from "../model/farmServerSearch";
import type {FarmServerSearch} from "../model/farmServerSearch";
export type PreferencesFields=Readonly<{regions:readonly string[];cropCodes:readonly string[];workGroupIds:readonly string[]}>;
export type PreferencesView=PreferencesFields&Readonly<{registered:boolean;version:number;updatedAt:string|null}>;
export type PreferencesRequest=PreferencesFields&Readonly<{expectedVersion:number}>;
export class FarmPreferencesError extends Error {
 readonly status:number|null;readonly code:string|null;readonly sessionChanged:boolean;readonly outcomeUnknown:boolean;readonly requestSent:boolean;readonly definiteRejection:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,sessionChanged=false,outcomeUnknown=false,requestSent=false,definiteRejection=false){super(message);this.name="FarmPreferencesError";this.status=status;this.code=code;this.sessionChanged=sessionChanged;this.outcomeUnknown=outcomeUnknown;this.requestSent=requestSent;this.definiteRejection=definiteRejection;}
}
export const emptyPreferences:PreferencesFields=Object.freeze({regions:Object.freeze([]),cropCodes:Object.freeze([]),workGroupIds:Object.freeze([])});
export const preferencesFields=(v:PreferencesFields):PreferencesFields=>Object.freeze({regions:Object.freeze([...v.regions]),cropCodes:Object.freeze([...v.cropCodes]),workGroupIds:Object.freeze([...v.workGroupIds])});
export const preferencesSearch=(v:PreferencesFields):FarmServerSearch=>normalizeServerSearch({...emptyServerSearch,...v});
export function normalizePreferences(v:PreferencesFields):PreferencesFields {const n=preferencesSearch(v);return preferencesFields(n);}
export function validPreferences(v:PreferencesFields){try{normalizePreferences(v);return true;}catch{return false;}}
export const samePreferences=(a:PreferencesFields,b:PreferencesFields)=>validPreferences(a)&&validPreferences(b)&&JSON.stringify(normalizePreferences(a))===JSON.stringify(normalizePreferences(b));
export const hasPreferences=(v:PreferencesFields)=>v.regions.length+v.cropCodes.length+v.workGroupIds.length>0;
const object=(v:unknown):v is Record<string,unknown>=>!!v&&typeof v==="object"&&!Array.isArray(v);
export async function requirePreferencesWorker(member:number,signal?:AbortSignal){
 const me=await getFarmMe(signal);if(!me||me.id!==member||me.role!=="WORKER")throw new FarmPreferencesError("로그인 계정이 변경됐거나 만료됐어요.",401,"WORKER_ROLE_REQUIRED",true);return me;
}
export function parsePreferences(v:unknown):PreferencesView {
 if(!object(v)||!validPreferences(v as PreferencesFields)||typeof v.registered!=="boolean"||!Number.isInteger(v.version)||Number(v.version)<0||Number(v.version)>2147483647||
  !(v.updatedAt===null||typeof v.updatedAt==="string"&&/^\d{4}-\d{2}-\d{2}T/.test(v.updatedAt)&&Number.isFinite(Date.parse(v.updatedAt)))||
  (v.registered?(Number(v.version)<1||v.updatedAt===null):(v.version!==0||v.updatedAt!==null||hasPreferences(v as PreferencesFields))))throw new FarmPreferencesError("관심 조건 응답을 확인하지 못했어요.");
 return Object.freeze({...normalizePreferences(v as PreferencesFields),registered:v.registered,version:v.version as number,updatedAt:v.updatedAt as string|null});
}
async function request(member:number,signal?:AbortSignal,input?:PreferencesRequest,onSent?:()=>void):Promise<PreferencesView>{
 if(!Number.isSafeInteger(member)||member<=0)throw new FarmPreferencesError("로그인을 확인해 주세요.",401,null,true);
 const c=new AbortController(),abort=()=>c.abort();if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=setTimeout(abort,20000);let sent=false,status:number|null=null,code:string|null=null,definite=false,verified=false;
 const active=()=>{if(c.signal.aborted)throw new Error("aborted");};
 try{
  active();await requirePreferencesWorker(member,c.signal);active();const headers:Record<string,string>={Accept:"application/json"};
  if(input){
   const csrf=await getFarmCsrfHeaders(c.signal),fields=Object.entries(csrf);active();
   if(fields.length!==1||!["x-csrf-token","x-xsrf-token"].includes(fields[0][0].toLowerCase())||!fields[0][1].trim()||/[\r\n]/.test(fields[0][1]))throw new FarmPreferencesError("보안 확인 정보를 받지 못했어요.");
   Object.assign(headers,csrf,{"Content-Type":"application/json"});await requirePreferencesWorker(member,c.signal);active();sent=true;onSent?.();
  }
  const response=await fetch("/api/farm/me/job-preferences",{method:input?"PUT":"GET",credentials:"same-origin",cache:"no-store",redirect:"error",headers,body:input?JSON.stringify(input):undefined,signal:c.signal});status=response.status;
  if(status===401){definite=!!input;throw new FarmPreferencesError("로그인 상태를 확인해 주세요.",401,null,true);}
  let v:unknown=null;try{if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json")v=await response.json();}catch{/* Preserve received HTTP status; a body is required for success. */}
  code=object(v)&&typeof v.code==="string"?v.code:null;
  definite=!!input&&(status===403||status===400&&code==="INVALID_PREFERENCES"||status===409&&["PREFERENCES_VERSION_CONFLICT","PREFERENCES_WRITE_CONFLICT","PREFERENCES_VERSION_EXHAUSTED"].includes(code??""));
  await requirePreferencesWorker(member,c.signal);active();verified=true;
  if(status!==200)throw new FarmPreferencesError(status===409?"최신 관심 조건과 작성 내용을 다시 비교해 주세요.":"관심 조건을 조회·저장하지 못했어요.",status,code,code==="WORKER_ROLE_REQUIRED");
  const parsed=parsePreferences(v);
  if(input&&(!parsed.registered||!samePreferences(parsed,input)||![input.expectedVersion,input.expectedVersion+1].includes(parsed.version)))throw new FarmPreferencesError("저장 응답을 확인하지 못했어요.");
  return parsed;
 }catch(e){
  const known=e instanceof FarmPreferencesError?e:null,changed=known?.sessionChanged??(e instanceof FarmAuthError&&[401,403].includes(e.status??0));
  throw new FarmPreferencesError(known?.message??(sent?"관심 조건 저장 결과가 미확정이에요. 같은 내용으로 결과를 확인해 주세요.":"관심 조건을 확인하지 못했어요."),status??known?.status??(e instanceof FarmAuthError?e.status:null),code??known?.code??null,changed,sent&&(!definite||!verified&&status!==401&&status!==403),sent,definite&&(verified||status===401||status===403));
 }finally{clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export const getPreferences=(member:number,signal?:AbortSignal)=>request(member,signal);
export function putPreferences(member:number,input:PreferencesRequest,signal?:AbortSignal,onSent?:()=>void){
 if(!validPreferences(input)||!Number.isInteger(input.expectedVersion)||input.expectedVersion<0||input.expectedVersion>2147483647)throw new FarmPreferencesError("지역·품목·작업군과 조회 버전을 확인해 주세요.",400);
 return request(member,signal,Object.freeze({expectedVersion:input.expectedVersion,...normalizePreferences(input)}),onSent);
}
