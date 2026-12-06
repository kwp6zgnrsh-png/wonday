import {adminRequest,AdminApiError} from './adminApi';
export type LogLevel='ALL'|'INFO'|'WARN'|'ERROR';
export type MonitorFilters={date:string;level:LogLevel;service:'ALL'|'insurance-api'|'python-worker';q:string;hour:number|null};
export type MonitorEntry={id:string;occurredAt:string;level:Exclude<LogLevel,'ALL'>;service:string;action:string;message:string;description:string;nextAction:string;
 targetType:'CLAIM'|'CONTRACT'|'WEATHER'|'LINK'|null;targetId:number|null;state:string;currentState:string|null;actor:string;
 code:string|null;requestId:string|null;httpStatus:number|null;durationMs:number|null;path:string|null;privateReason:string|null};
export type MonitorCounts={total:number;info:number;warn:number;error:number};
export type MonitorBucket={hour:number;total:number;warn:number;error:number};
export type MonitorPage={date:string;asOf:string;privateDetails:boolean;counts:MonitorCounts;buckets:MonitorBucket[];items:MonitorEntry[];hasMore:boolean;nextCursor:string|null};
const object=(v:unknown):v is Record<string,unknown>=>!!v&&typeof v==='object'&&!Array.isArray(v);
const number=(v:unknown):v is number=>typeof v==='number'&&Number.isSafeInteger(v)&&v>=0;
const string=(v:unknown):v is string=>typeof v==='string';
const nullableString=(v:unknown)=>v===null||string(v);
const nullableNumber=(v:unknown)=>v===null||number(v);
const time=(v:unknown):v is string=>string(v)&&/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d{1,6})?)?\+09:00$/.test(v)&&Number.isFinite(Date.parse(v));
const invalid=()=>new AdminApiError('활동 로그 응답을 확인하지 못했어요. 다시 조회해 주세요.');
export function koreaDate(){return new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());}
export function monitorQuery(f:MonitorFilters,cursor:string|null){
 if(!/^\d{4}-\d\d-\d\d$/.test(f.date)||!Number.isFinite(Date.parse(f.date))||new Date(f.date).toISOString().slice(0,10)!==f.date||
 !['ALL','INFO','WARN','ERROR'].includes(f.level)||!['ALL','insurance-api','python-worker'].includes(f.service)||f.q.length>80||
 f.hour!==null&&(!number(f.hour)||f.hour>23)||cursor!==null&&!/^[A-Za-z0-9_-]{1,160}$/.test(cursor))throw new AdminApiError('로그 조회 조건을 확인해 주세요.');
 const q=new URLSearchParams({date:f.date,level:f.level,service:f.service,q:f.q.trim(),limit:'50'});if(f.hour!==null)q.set('hour',String(f.hour));if(cursor)q.set('cursor',cursor);return q;
}
export function getActivityMonitor(f:MonitorFilters,cursor:string|null,signal:AbortSignal):Promise<MonitorPage>{
 return adminRequest('admin/activity-logs/monitor?'+monitorQuery(f,cursor),v=>{
  if(!object(v)||v.date!==f.date||!time(v.asOf)||typeof v.privateDetails!=='boolean'||!object(v.counts)||
   !['total','info','warn','error'].every(k=>number((v.counts as Record<string,unknown>)[k]))||
   !Array.isArray(v.buckets)||v.buckets.length!==24||!Array.isArray(v.items)||v.items.length>50||typeof v.hasMore!=='boolean'||
   (v.hasMore?!string(v.nextCursor)||!/^[A-Za-z0-9_-]{1,160}$/.test(v.nextCursor)||v.nextCursor===cursor||!v.items.length:v.nextCursor!==null))throw invalid();
  const counts=v.counts as MonitorCounts;if(counts.total!==counts.info+counts.warn+counts.error)throw invalid();
  const buckets=v.buckets.map((b,i)=>{if(!object(b)||b.hour!==i||!number(b.total)||!number(b.warn)||!number(b.error)||b.warn+b.error>b.total)throw invalid();return b as MonitorBucket;});
  if(buckets.reduce((n,b)=>n+b.total,0)!==counts.total||buckets.reduce((n,b)=>n+b.warn,0)!==counts.warn||buckets.reduce((n,b)=>n+b.error,0)!==counts.error)throw invalid();
  const seen=new Set<string>();const items=v.items.map(r=>{
   if(!object(r)||!string(r.id)||!/^[0-6]:[1-9][0-9]*$/.test(r.id)||seen.has(r.id)||!time(r.occurredAt)||r.occurredAt.slice(0,10)!==f.date||
    !['INFO','WARN','ERROR'].includes(String(r.level))||!['insurance-api','python-worker'].includes(String(r.service))||
    !string(r.action)||!string(r.message)||!string(r.description)||!string(r.nextAction)||!string(r.actor)||!string(r.state)||!nullableString(r.currentState)||
    !(r.targetType===null||['CLAIM','CONTRACT','WEATHER','LINK'].includes(String(r.targetType)))||!nullableNumber(r.targetId)||r.targetId===0||
    !['code','requestId','path','privateReason'].every(k=>nullableString(r[k]))||!nullableNumber(r.httpStatus)||!nullableNumber(r.durationMs)||
    f.level!=='ALL'&&r.level!==f.level||f.service!=='ALL'&&r.service!==f.service||f.hour!==null&&Number(r.occurredAt.slice(11,13))!==f.hour||
    Date.parse(r.occurredAt)>Date.parse(v.asOf as string)||!v.privateDetails&&['code','requestId','path','privateReason','httpStatus','durationMs'].some(k=>r[k]!==null))throw invalid();
   seen.add(r.id);return r as MonitorEntry;
  });
  return {date:v.date as string,asOf:v.asOf,privateDetails:v.privateDetails,counts,buckets,items,hasMore:v.hasMore,nextCursor:v.nextCursor as string|null};
 },signal);
}
