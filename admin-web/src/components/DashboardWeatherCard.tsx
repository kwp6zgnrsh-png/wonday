import {useEffect} from "react";
import type {AdminApiError} from "../api/adminApi";
import {canRunCancellationBatch} from "../api/adminCancellationBatchApi";
import {StandaloneDayCollection,IntakeResultDetails} from "./DayCollection";
import {useDayCollection} from "../hooks/dayCollectionContext";
import WeatherBatchDatePicker from "./WeatherBatchDatePicker";
import Icon from "./Icon";
import "./dashboardWeather.css";
type Props={adminId:number;onDenied:(error:AdminApiError)=>void;onOpenJobs:()=>void};
export default function DashboardWeatherCard(props:Props){const context=useDayCollection();const connect=context?.connect;useEffect(()=>connect?.(props.adminId,props.onDenied),[connect,props.adminId,props.onDenied]);return context?<Card {...props}/>:<StandaloneDayCollection adminId={props.adminId} onDenied={props.onDenied}><Card {...props}/></StandaloneDayCollection>;}
function Card({onOpenJobs}:Props){const context=useDayCollection(),day=context?.value;if(!day)return <section className="overview-card weather-preview-card"><h2>선택일 수집 현황</h2><p role={context?.error?"alert":"status"}>{context?.error?.message??"수집 권한을 확인하고 있어요."}</p></section>;
 const q=day.weather,d=q.data,r=day.intake.result,issue=day.intake.error;
 const weatherState=q.posting?"등록 중":q.queued?"상태 확인 중":q.error?"확인 필요":d?.state==="RUNNING"?`수집 중 · ${d.succeeded}/${d.total}건`:d?.state==="SUCCEEDED"?"수집 완료":d?.state==="COMPLETED_WITH_FAILURES"?"일부 미완료":"수집 대기";
 const intakeState=day.intake.phase==="running"?"처리 중":issue?"결과 확인 필요":r?`${r.state==="PARTIAL"?"일부 미완료":"완료"} · 새 접수 ${r.newClaimIds.length}건`:"접수 대기";
 function jobs(){const u=new URL(location.href);u.searchParams.set("weatherRunDate",day!.date);history.replaceState(history.state,"",u);onOpenJobs();}
 return <section className="overview-card live-contract-summary weather-preview-card combined-collection-card" aria-label="선택일 수집 현황"><div className="overview-card-heading"><h2>선택일 수집 현황</h2><div inert={day.busy||undefined}><WeatherBatchDatePicker value={day.date} onChange={day.chooseDate}/></div></div>
 <div className="overview-number"><b>{d?d.successRate:"—"}</b><span>%</span><small>기상 수집률</small></div><div className="review-progress preview-weather-progress" role="progressbar" aria-label="기상자료 수집 완료율" aria-valuemin={0} aria-valuemax={100} aria-valuenow={d?.successRate}><span style={{width:(d?.successRate??0)+"%"}}/></div>
 <p className="preview-weather-caption"><span>{d?`${d.succeeded} / ${d.total}건 기상자료 수집 완료`:"수집 상태 확인 중"}</span><span>18:00 기준</span></p><dl className="live-status-counts preview-weather-counts">{[["성공",d?.succeeded],["실패",d?.failed],["대기",d?d.pending+d.waiting+d.running:undefined]].map(([title,n])=><div key={title}><dt>{title}</dt><dd>{n===undefined?"—":n+"건"}</dd></div>)}</dl>
 <div className="live-customer-total preview-collection-actions"><div className="preview-action-buttons"><button className="primary" id="collect-selected-day" disabled={day.busy||!canRunCancellationBatch(day.date)} onClick={day.run}><Icon name={day.busy?"refresh":"cloud"} size={16}/>{day.busy?"선택일 수집·접수 중…":"선택일 수집·접수"}</button></div><div className="combined-task-status" aria-live="polite"><span data-task="weather"><i className={d?.state==="RUNNING"?"running":d?.state==="SUCCEEDED"?"complete":""}/>기상자료 <b>{weatherState}</b></span><span data-task="intake"><i className={day.intake.phase==="running"?"running":r?"complete":""}/>취소·접수 <b>{intakeState}</b></span></div><button className="workspace-link" onClick={jobs}>작업 보기 <Icon name="arrow" size={16}/></button></div>
 {q.error&&<div className="weather-batch-error" role="alert"><p>{q.error} 취소·접수 결과는 별도로 확인해 주세요.</p><button className="text-button" disabled={q.loading||q.posting} onClick={q.reload}>수집 상태 다시 확인</button></div>}<IntakeResultDetails result={r}/>{issue&&<p className="weather-batch-error" role="alert">{issue}</p>}
 {!canRunCancellationBatch(day.date)&&<p className="weather-batch-note">선택한 근무일의 한국시간 18시 이후에 실행할 수 있어요.</p>}
 </section>;
}
