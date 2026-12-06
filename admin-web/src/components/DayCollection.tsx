import {useCallback,useEffect,useRef,useState} from "react";
import type {ReactNode} from "react";
import {AdminApiError} from "../api/adminApi";
import {validBatchDate} from "../api/adminWeatherBatchApi";
import {weatherToday} from "../api/adminWeatherApi";
import type {CancellationBatch} from "../api/adminCancellationBatchApi";
import {canRunCancellationBatch} from "../api/adminCancellationBatchApi";
import {useWeatherBatch} from "../hooks/useWeatherBatch";
import {useCancellationBatch} from "../hooks/useCancellationBatch";
import WeatherBatchDatePicker from "./WeatherBatchDatePicker";
import Icon from "./Icon";
import {weatherScenarioDates} from "../lib/weatherScenarioDates";
import "./dayCollection.css";
import {DayCollectionContext as Context,useDayCollection} from "../hooks/dayCollectionContext";

type Denied=(error:AdminApiError)=>void;
function initialDate(){const p=new URLSearchParams(location.search),d=p.get("weatherDate")??p.get("weatherRunDate");return d&&validBatchDate(d)&&d<=weatherToday()?d:location.hash.startsWith("#weather")?weatherToday():weatherScenarioDates[0].date;}
function useController(adminId:number,onDenied:Denied,enabled=true){
 const [date,setDate]=useState(initialDate),[showNew,setShowNew]=useState(false),[runId,setRunId]=useState(0);
 const weather=useWeatherBatch(date,adminId,onDenied,!enabled),intake=useCancellationBatch(date,adminId,onDenied);
 const busy=weather.posting||weather.data?.state==="RUNNING"||intake.phase==="running";
 const locked=useRef(false);useEffect(()=>{locked.current=busy;},[busy]);
 const chooseDate=useCallback((value:string)=>{if(locked.current||!validBatchDate(value)||value>weatherToday())return;const u=new URL(location.href);u.searchParams.set("weatherRunDate",value);u.searchParams.delete("weatherDate");history.replaceState(history.state,"",u);setDate(value);setShowNew(false);setRunId(n=>n+1);},[]);
 useEffect(()=>{const change=()=>{const p=new URLSearchParams(location.search),next=p.get("weatherDate")??p.get("weatherRunDate");if(next&&next!==date)chooseDate(next);};window.addEventListener("hashchange",change);window.addEventListener("popstate",change);return()=>{window.removeEventListener("hashchange",change);window.removeEventListener("popstate",change);};},[date,chooseDate]);
 const startIntake=()=>{if(intake.phase==="running"||!canRunCancellationBatch(date))return;setShowNew(true);setRunId(n=>n+1);intake.run();};
 const run=()=>{if(locked.current||busy||!canRunCancellationBatch(date))return;locked.current=true;
   // Each branch has its own result. A weather failure never suppresses intake.
   if(weather.data&&!weather.loading&&!weather.error)weather.start(weather.data.state==="COMPLETED_WITH_FAILURES");
   startIntake();
 };
 return {adminId,date,chooseDate,weather,intake,busy,showNew,showAll:()=>setShowNew(false),startIntake,run,runId};
}
export type Controller=ReturnType<typeof useController>;
export function StandaloneDayCollection({adminId,onDenied,children}:{adminId:number;onDenied:Denied;children:ReactNode}){return <DayCollectionProvider initialAdminId={adminId}><Connect adminId={adminId} onDenied={onDenied}/>{children}</DayCollectionProvider>;}
function Connect({adminId,onDenied}:{adminId:number;onDenied:Denied}){const connect=useDayCollection()?.connect;useEffect(()=>connect?.(adminId,onDenied),[connect,adminId,onDenied]);return null;}
/** Ownership comes from existing page authentication. The engine stays mounted across routes. */
export function DayCollectionProvider({initialAdminId,children}:{enabled?:boolean;initialAdminId?:number;children:ReactNode}){
 const [owner,setOwner]=useState<number|null>(initialAdminId??null),[error,setError]=useState<AdminApiError>();
 const listeners=useRef(new Set<Denied>());
 const denied=useCallback((failure:AdminApiError)=>{setError(failure);setOwner(null);for(const listener of listeners.current)listener(failure);},[]);
 const connect=useCallback((id:number,listener:Denied)=>{listeners.current.add(listener);setOwner(id);setError(undefined);return()=>{listeners.current.delete(listener);};},[]);
 const value=useController(owner??0,denied,owner!==null);
 return <Context.Provider value={{value:owner!==null&&!error?value:undefined,error,connect,invalidate:denied}}>{children}</Context.Provider>;
}

export function DayCollectionControls(){const day=useDayCollection()?.value;if(!day)return null;return <div className="claims-intake-controls"><div className="claims-date-control" inert={day.busy||undefined}><span>근무일</span><WeatherBatchDatePicker value={day.date} onChange={day.chooseDate}/></div><button className="claims-intake-run" disabled={day.intake.phase==="running"||!canRunCancellationBatch(day.date)} onClick={day.startIntake}><Icon name={day.intake.phase==="running"?"refresh":"file"} size={17}/>{day.intake.phase==="running"?"취소 확인 중…":"취소 수집·접수"}</button></div>;}
export function DayIntakeFeedback(){const day=useDayCollection()?.value;if(!day)return null;const v=day.intake,r=v.result;if(v.phase==="idle")return null;const ids=r?.newClaimIds??[];const remaining=r?r.remainingEvents:0;
 return <div className="claims-intake-feedback" role={v.error?"alert":"status"}><div><Icon name={v.phase==="running"?"clock":v.error?"info":"check"} size={16}/><span>{v.error??(v.phase==="running"?"도농의 취소 기록을 확인하고 있어요.":ids.length?`새 보상 접수 ${ids.length}건이 들어왔어요.`:"새로 생성된 보상 접수가 없어요.")}{r?.state==="PARTIAL"&&` · 일부 미완료 · 미처리 ${remaining}건`}{day.showNew&&r&&" · 이번 실행 신규 접수만 표시"}<IntakeResultDetails result={r}/></span></div>{day.showNew&&v.phase!=="running"&&<button className="text-button" onClick={day.showAll}>전체 접수 보기 <Icon name="arrow" size={15}/></button>}</div>;
}

export function IntakeResultDetails({result:r}:{result:CancellationBatch|undefined}){if(!r||r.state!=="PARTIAL")return null;
 const issues=r.collection.remainingLinkIds.length+r.collection.failures.length;
 const now=issues>0||r.remainingEvents>r.retryWaitingEvents;
 const retry=r.nextRetryAt?new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",month:"2-digit",day:"2-digit",hour:"2-digit",minute:"2-digit",hour12:false}).format(new Date(r.nextRetryAt)):null;
 return <small className="intake-partial-details">{issues>0&&`미완료 연동 ${issues}건 · `}{r.failedEventIds.length>0&&`처리 실패 ${r.failedEventIds.length}건 · `}미처리 {r.remainingEvents}건{r.retryWaitingEvents>0&&` (재시도 대기 ${r.retryWaitingEvents}건)`}{now&&" · 지금 다시 실행해 남은 수집·접수를 진행할 수 있어요."}{retry&&` · 재시도 대기 건은 ${retry} 이후 다시 확인해 주세요.`}</small>;
}
