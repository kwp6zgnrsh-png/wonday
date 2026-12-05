import {AdminApiError,adminRequest} from './adminApi';
import type {WeatherCollection,WeatherJob} from './adminWeatherApi';
export type WeatherEvent={id:string;attemptId:number;jobId:number;stationCode:string;observationDate:string;state:'STARTED'|'SUCCEEDED'|'FAILED';at:string;errorCode:string|null;collectionId:number|null;observationCount:number|null};
export type WeatherHistory={date:string;events:WeatherEvent[];truncated:boolean};
export type Observation={observedAt:string;sourceObservedAt:string;temperatureC:number|null;humidityPct:number|null;windSpeedMs:number|null;rainfallMm:number|null;quality:Record<'temp'|'hum'|'wn'|'rn','OBSERVED'|'MISSING'|'INVALID'>};
export type ObservationData={collection:WeatherCollection;parserVersion:string;observations:Observation[]};
type Expected=Pick<WeatherJob,'stationCode'|'observationDate'>;
const object=(v:unknown):v is Record<string,unknown>=>v!==null&&typeof v==='object'&&!Array.isArray(v);
const id=(v:unknown):v is number=>Number.isSafeInteger(v)&&(v as number)>0;
const count=(v:unknown):v is number=>Number.isSafeInteger(v)&&(v as number)>=0;
const time=(v:unknown):v is string=>typeof v==='string'&&/^\d{4}-\d{2}-\d{2}T.+(?:Z|[+-]\d{2}:\d{2})$/.test(v)&&Number.isFinite(Date.parse(v));
const invalid=()=>new AdminApiError('저장된 기상자료 응답을 확인하지 못했어요. 다시 조회해 주세요.');
const messages={INVALID_WEATHER_OBSERVATION_SOURCE:'원본을 표로 읽지 못했어요. 원본 XML에서 자료를 확인해 주세요.',WEATHER_COLLECTION_NOT_FOUND:'저장된 기상 원본을 찾을 수 없어요.'};
function collection(v:unknown,collectionId:number,expected:Expected):WeatherCollection{
 if(!object(v)||v.id!==collectionId||v.stationCode!==expected.stationCode||v.observationDate!==expected.observationDate||!count(v.observationCount)||v.observationCount>144||!['EMPTY','RECEIVED'].includes(v.state as string)||!time(v.collectedAt)||typeof v.payloadSha256!=='string'||!/^[a-f0-9]{64}$/.test(v.payloadSha256)||(v.state==='EMPTY')!==(v.observationCount===0))throw invalid();
 return v as WeatherCollection;
}
export function getWeatherHistory(date:string,signal?:AbortSignal){
 return adminRequest('admin/weather/batches/history?date='+encodeURIComponent(date),value=>{
  if(!object(value)||value.date!==date||!Array.isArray(value.events)||value.events.length>1000||typeof value.truncated!=='boolean')throw invalid();
  const previous=new Date(Date.parse(date)-86400000).toISOString().slice(0,10),seen=new Set<string>();let last=-Infinity;
  for(const e of value.events){
   if(!object(e)||!id(e.attemptId)||!id(e.jobId)||!['STARTED','SUCCEEDED','FAILED'].includes(e.state as string)||e.id!==e.attemptId+':'+e.state||seen.has(e.id as string)||typeof e.stationCode!=='string'||!/^[A-Z0-9]{1,10}$/.test(e.stationCode)||![date,previous].includes(e.observationDate as string)||!time(e.at)||Date.parse(e.at)<last||!(e.errorCode===null||typeof e.errorCode==='string')||!(e.collectionId===null||id(e.collectionId))||!(e.observationCount===null||count(e.observationCount)&&e.observationCount<=144))throw invalid();
   if(e.state==='SUCCEEDED'&&(!id(e.collectionId)||!count(e.observationCount)))throw invalid();
   seen.add(e.id as string);last=Date.parse(e.at);
  }
  return value as WeatherHistory;
 },signal,messages);
}
export function getWeatherObservations(collectionId:number,expected:Expected,signal?:AbortSignal){
 if(!id(collectionId))throw invalid();
 return adminRequest(`admin/weather/collections/${collectionId}/observations`,value=>{
  if(!object(value)||typeof value.parserVersion!=='string'||!Array.isArray(value.observations))throw invalid();
  const metadata=collection(value.collection,collectionId,expected),seen=new Set<string>();let last=-Infinity;
  if(value.observations.length!==metadata.observationCount)throw invalid();
  for(const r of value.observations){
   if(!object(r)||!time(r.observedAt)||typeof r.sourceObservedAt!=='string'||!r.sourceObservedAt.startsWith(expected.observationDate+' ')||!object(r.quality)||seen.has(r.observedAt)||Date.parse(r.observedAt)<last)throw invalid();
   for(const [field,key] of [['temperatureC','temp'],['humidityPct','hum'],['windSpeedMs','wn'],['rainfallMm','rn']] as const){const n=r[field],q=r.quality[key];if(!['OBSERVED','MISSING','INVALID'].includes(q as string)||!(n===null||typeof n==='number'&&Number.isFinite(n))||(q==='OBSERVED')!==(n!==null)||n!==null&&typeof n==='number'&&(field!=='temperatureC'&&n<0||field==='humidityPct'&&n>100))throw invalid();}
   seen.add(r.observedAt);last=Date.parse(r.observedAt);
  }
  return {collection:metadata,parserVersion:value.parserVersion,observations:value.observations as Observation[]};
 },signal,messages);
}
export function getWeatherSource(collectionId:number,expected:Expected,signal?:AbortSignal){
 if(!id(collectionId))throw invalid();
 return adminRequest(`admin/weather/collections/${collectionId}`,value=>{
  if(!object(value)||!Array.isArray(value.pages)||value.pages.length<1||value.pages.length>20||value.pages.some(p=>typeof p!=='string'||p.length>2_000_000))throw invalid();
  return {collection:collection(value.collection,collectionId,expected),pages:value.pages as string[]};
 },signal,messages);
}
