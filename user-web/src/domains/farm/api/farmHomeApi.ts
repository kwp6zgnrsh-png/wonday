import {FarmAuthError,getFarmMe} from "./farmAuthApi";
import {FarmJobApiError} from "./farmJobApi";
import {isWorkDate} from "./farmApplicationHistoryApi";
import {preferencesSearch} from "./farmPreferencesApi";
import type {PreferencesFields} from "./farmPreferencesApi";
import {serverSearchParams} from "../model/farmServerSearch";
export type HomeCalendar={month:string;asOf:string;postingCount:number;days:readonly {workDate:string;postingCount:number}[]};
export async function requireHomeWorker(member:number,signal?:AbortSignal){const me=await getFarmMe(signal);if(!me||me.id!==member||me.role!=="WORKER")throw new FarmJobApiError("로그인 계정이나 역할이 변경됐어요.",401,true);}
export async function getHomeCalendar(member:number,month:string,fields:PreferencesFields,signal?:AbortSignal):Promise<HomeCalendar>{
 if(!/^\d{4}-(?:0[1-9]|1[0-2])$/.test(month)||month.startsWith("0000"))throw new FarmJobApiError("조회할 연월을 확인해 주세요.",400);
 const params=serverSearchParams(preferencesSearch(fields));params.set("month",month);const c=new AbortController(),abort=()=>c.abort();if(signal?.aborted)abort();else signal?.addEventListener("abort",abort,{once:true});const timer=setTimeout(abort,20000);
 try{await requireHomeWorker(member,c.signal);if(c.signal.aborted)throw new Error("aborted");const response=await fetch("/api/farm/job-postings/calendar?"+params,{credentials:"same-origin",cache:"no-store",redirect:"error",signal:c.signal,headers:{Accept:"application/json"}});if(response.status!==200)throw new FarmJobApiError("월별 모집 현황을 조회하지 못했어요.",response.status,[401,403].includes(response.status));let v:unknown=null;if(response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase()==="application/json")v=await response.json();await requireHomeWorker(member,c.signal);if(c.signal.aborted)throw new Error("aborted");
  const o=v as HomeCalendar,count=(n:unknown):n is number=>typeof n==="number"&&Number.isSafeInteger(n)&&n>=0;
  const expected=new Date(Number(month.slice(0,4)),Number(month.slice(5)),0).getDate();
  if(!o||o.month!==month||typeof o.asOf!=="string"||!Number.isFinite(Date.parse(o.asOf))||!count(o.postingCount)||!Array.isArray(o.days)||o.days.length!==expected||o.days.some((d,i)=>!d||!isWorkDate(d.workDate)||d.workDate!==month+"-"+String(i+1).padStart(2,"0")||!count(d.postingCount)||d.postingCount>o.postingCount))throw new FarmJobApiError("월별 모집 현황 응답을 확인하지 못했어요.");return o;
 }catch(e){if(e instanceof FarmJobApiError)throw e;throw new FarmJobApiError("월별 모집 현황을 확인하지 못했어요.",e instanceof FarmAuthError?e.status:null,e instanceof FarmAuthError&&[401,403].includes(e.status??0));}finally{clearTimeout(timer);signal?.removeEventListener("abort",abort);}
}
