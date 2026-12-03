import {FarmAuthError,getFarmCsrfHeaders,getFarmMe} from "./farmAuthApi";
import {isWorkDate} from "./farmApplicationHistoryApi";
export type FavoriteState=Readonly<{jobPostingId:number;available:boolean;favorite:boolean;version:number;favoritedAt:string|null;updatedAt:string|null}>;
export type FavoriteRequest=Readonly<{jobPostingId:number;favorite:boolean;expectedVersion:number;requestKey:string}>;
export type FavoritePosting={jobPostingId:number;title:string;workLocation:string;cropCode:string;cropName:string|null;workTypeCode:string|null;workTypeName:string|null;workGroupId:string|null;recruitmentStatus:"RECRUITING"|"PAUSED"|"ENDED"|"UNKNOWN";headcount:number;dailyWage:number;latitude:number|null;longitude:number|null;workDates:string[];recruitingWorkDates:string[]};
export type FavoriteItem={state:FavoriteState;posting:FavoritePosting};
export type FavoritePage={items:FavoriteItem[];nextCursor:string|null;hasMore:boolean};
export class FarmFavoriteError extends Error{
 readonly status:number|null;readonly code:string|null;readonly outcomeUnknown:boolean;readonly sessionChanged:boolean;readonly requestSent:boolean;
 constructor(message:string,status:number|null=null,code:string|null=null,outcomeUnknown=false,sessionChanged=false,requestSent=false){
  super(message);this.name="FarmFavoriteError";this.status=status;this.code=code;this.outcomeUnknown=outcomeUnknown;this.sessionChanged=sessionChanged;this.requestSent=requestSent;
 }
}
const obj=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==="object"&&!Array.isArray(v);
const count=(v:unknown):v is number=>typeof v==="number"&&Number.isSafeInteger(v)&&v>=0;
const id=(v:unknown):v is number=>count(v)&&v>0;
const nullable=(v:unknown):v is string|null=>v===null||typeof v==="string";
const instant=(v:unknown)=>v===null||typeof v==="string"&&/^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-]\d\d:\d\d)$/.test(v)&&isWorkDate(v.slice(0,10))&&Number.isFinite(Date.parse(v));
const invalid=()=>new FarmFavoriteError("찜 응답을 확인하지 못했어요. 다시 조회해 주세요.");
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export function favoriteRequest(state:FavoriteState,favorite:boolean):FavoriteRequest{
 if(!state.available||!id(state.jobPostingId)||!count(state.version)||typeof favorite!=="boolean")throw invalid();
 return Object.freeze({jobPostingId:state.jobPostingId,favorite,expectedVersion:state.version,requestKey:crypto.randomUUID()});
}
export function parseFavoriteState(v:unknown):FavoriteState{
 if(!obj(v)||!id(v.jobPostingId)||typeof v.available!=="boolean"||typeof v.favorite!=="boolean"||!count(v.version)||!instant(v.favoritedAt)||!instant(v.updatedAt)||
   v.favorite&&(!v.available||v.version===0||v.favoritedAt===null||v.updatedAt===null)||v.version===0&&(v.favoritedAt!==null||v.updatedAt!==null))throw invalid();
 return Object.freeze({jobPostingId:v.jobPostingId,available:v.available,favorite:v.favorite,version:v.version,favoritedAt:v.favoritedAt as string|null,updatedAt:v.updatedAt as string|null});
}
export async function requireFavoriteWorker(memberId:number,signal?:AbortSignal){
 const me=await getFarmMe(signal);
 if(!me||me.id!==memberId||me.role!=="WORKER")throw new FarmFavoriteError("로그인 계정이 변경됐거나 만료됐어요.",401,null,false,true);
 return me;
}
async function request(member:number,path:string,signal?:AbortSignal,write?:FavoriteRequest,onSent?:()=>void):Promise<unknown>{
 if(!id(member))throw invalid();
 const controller=new AbortController(),abort=()=>controller.abort();
 if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});
 const timer=globalThis.setTimeout(abort,20000);let sent=false,rejected=false,knownRejection=false,status:number|null=null,code:string|null=null;
 try{
  await requireFavoriteWorker(member,controller.signal);
  const headers:Record<string,string>={Accept:"application/json"};
  if(write){
   const csrf=await getFarmCsrfHeaders(controller.signal),entries=Object.entries(csrf);
   if(entries.length!==1||!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase()))throw invalid();
   Object.assign(headers,csrf,{"Content-Type":"application/json","Idempotency-Key":write.requestKey});
   await requireFavoriteWorker(member,controller.signal);
  }
  if(controller.signal.aborted)throw invalid();
  if(write){sent=true;onSent?.();}
  const response=await fetch("/api/farm/me/favorites"+path,{method:write?(write.favorite?"PUT":"DELETE"):"GET",credentials:"same-origin",cache:"no-store",redirect:"error",
   headers,body:write?JSON.stringify({expectedVersion:write.expectedVersion}):undefined,signal:controller.signal});
  status=response.status;
  if([401,403].includes(status)){rejected=!!write;throw new FarmFavoriteError("로그인 상태와 권한을 확인한 뒤 다시 진행해 주세요.",status,null,false,true,sent);}
  let body:unknown=null;
  if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json"){try{body=await response.json();}catch{/* 성공 증거가 없으면 저장 성공으로 처리하지 않는다. */}}
  code=obj(body)&&typeof body.code==="string"?body.code:null;
  knownRejection=[400,415].includes(status)||status===404&&code==="JOB_POSTING_NOT_FOUND"||status===409&&["FAVORITE_VERSION_CONFLICT","FAVORITE_VERSION_EXHAUSTED"].includes(code??"");
  await requireFavoriteWorker(member,controller.signal);
  if(controller.signal.aborted)throw invalid();
  if(status!==200)throw new FarmFavoriteError(code==="FAVORITE_VERSION_CONFLICT"?"다른 곳에서 찜 상태가 바뀌었어요. 최신 상태를 확인한 뒤 다시 선택해 주세요.":"찜 요청을 처리하지 못했어요. 다시 확인해 주세요.",status,code,!!write&&!knownRejection);
  return body;
 }catch(e){
  if(e instanceof FarmFavoriteError)throw new FarmFavoriteError(e.message,e.status??status,e.code??code,
   e.outcomeUnknown||sent&&!rejected&&(!knownRejection||e.sessionChanged),e.sessionChanged,sent);
  throw new FarmFavoriteError(sent?"찜 처리됐을 수 있어요. 같은 요청으로 결과를 확인해 주세요.":"찜 서버에 연결하지 못했어요.",
   e instanceof FarmAuthError?e.status:status,code,sent&&!rejected,e instanceof FarmAuthError&&[401,403].includes(e.status??0),sent);
 }finally{globalThis.clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
export async function changeFavorite(member:number,r:FavoriteRequest,signal?:AbortSignal,onSent?:()=>void){
 if(!r||!id(r.jobPostingId)||!count(r.expectedVersion)||typeof r.favorite!=="boolean"||!uuid.test(r.requestKey))throw invalid();
 const body=await request(member,"/"+r.jobPostingId,signal,r,onSent);
 try{
  const result=parseFavoriteState(body);
  if(result.jobPostingId!==r.jobPostingId||result.favorite!==r.favorite||!result.available||
    ![r.expectedVersion,r.expectedVersion+1].includes(result.version))throw invalid();
  return result;
 }catch{throw new FarmFavoriteError("찜 처리 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해 주세요.",200,null,true,false,true);}
}
export async function getFavoriteStates(member:number,ids:readonly number[],signal?:AbortSignal){
 if(!ids.length||ids.length>100||!ids.every(id))throw invalid();
 const unique=[...new Set(ids)],v=await request(member,"/status?postingIds="+unique.join(","),signal);
 if(!obj(v)||!Array.isArray(v.items))throw invalid();
 const states=v.items.map(parseFavoriteState);
 if(states.length!==unique.length||new Set(states.map(s=>s.jobPostingId)).size!==states.length||states.some(s=>!unique.includes(s.jobPostingId)))throw invalid();
 return states;
}
export async function getFavoriteCount(member:number,signal?:AbortSignal){
 const v=await request(member,"/summary",signal);if(!obj(v)||!count(v.totalCount))throw invalid();return v.totalCount;
}
export async function getFavoritePage(member:number,cursor:string|null,signal?:AbortSignal):Promise<FavoritePage>{
 if(cursor!==null&&(!cursor||cursor.length>200))throw invalid();
 const v=await request(member,"?limit=20"+(cursor?"&cursor="+encodeURIComponent(cursor):""),signal);
 if(!obj(v)||!Array.isArray(v.items)||typeof v.hasMore!=="boolean"||!nullable(v.nextCursor)||v.hasMore!==(typeof v.nextCursor==="string"&&!!v.nextCursor)||v.nextCursor===cursor&&cursor!==null)throw invalid();
 const items=v.items.map(raw=>{
  if(!obj(raw)||!obj(raw.posting))throw invalid();
  const state=parseFavoriteState(raw.state),p=raw.posting;
  if(!state.favorite||!state.available||p.jobPostingId!==state.jobPostingId||typeof p.title!=="string"||typeof p.workLocation!=="string"||typeof p.cropCode!=="string"||
   !["RECRUITING","PAUSED","ENDED","UNKNOWN"].includes(String(p.recruitmentStatus))||!["cropName","workTypeCode","workTypeName","workGroupId"].every(k=>nullable(p[k]))||!id(p.headcount)||!id(p.dailyWage)||
   !Array.isArray(p.workDates)||!p.workDates.every(isWorkDate)||!Array.isArray(p.recruitingWorkDates)||!p.recruitingWorkDates.every(d=>isWorkDate(d)&&p.workDates instanceof Array&&p.workDates.includes(d))||
   !(p.latitude===null&&p.longitude===null||typeof p.latitude==="number"&&Number.isFinite(p.latitude)&&Math.abs(p.latitude)<=90&&typeof p.longitude==="number"&&Number.isFinite(p.longitude)&&Math.abs(p.longitude)<=180))throw invalid();
  return {state,posting:p as unknown as FavoritePosting};
 });
 if(new Set(items.map(i=>i.state.jobPostingId)).size!==items.length||v.hasMore&&!items.length)throw invalid();
 return {items,nextCursor:v.nextCursor as string|null,hasMore:v.hasMore};
}
