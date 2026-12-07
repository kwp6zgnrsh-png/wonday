import {useDayCollection} from "../hooks/dayCollectionContext";
import {useEffect,useRef,useState} from 'react';
import Icon from '../components/Icon';
import {Badge} from '../components/ui';
import {AdminApiError} from '../api/adminApi';
import {getWeatherStations,weatherToday} from '../api/adminWeatherApi';
import type {PendingWeatherRetry} from '../api/adminWeatherApi';
import {validBatchDate} from '../api/adminWeatherBatchApi';
import type {WeatherBatchTarget} from '../api/adminWeatherBatchApi';
import {useWeatherBatch} from '../hooks/useWeatherBatch';
import {useWeatherHistory} from '../hooks/useWeatherHistory';
import {useAdminQuery} from '../hooks/useAdminQuery';
import type {WeatherEvent} from '../api/adminWeatherEvidenceApi';
import type {Page} from '../demo/types';
import WeatherEvidenceDetail from './WeatherEvidenceDetail';
import './weatherEvidence.css';

type Props={adminId:number;onDenied:(e:AdminApiError)=>void;selected:number|null;navigate:(page:Page,id?:number)=>void;requestKeys:Map<string,PendingWeatherRetry>};
type Tab='ALL'|'SUCCEEDED'|'FAILED'|'LIVE';
const labels:Record<string,string>={PENDING:'대기',WAITING:'확인 대기',RUNNING:'수집 중',SUCCEEDED:'수집 완료',FAILED:'수집 실패'};
const tone=(state:string)=>state==='SUCCEEDED'?'green':state==='FAILED'?'red':state==='RUNNING'?'blue':'neutral';
const titles={ALL:'전체 수집 작업',SUCCEEDED:'수집 완료',FAILED:'수집 실패',LIVE:'실시간 로그'};
const before=(date:string)=>new Date(Date.parse(date)-86400000).toISOString().slice(0,10);
const eventMessage=(e:WeatherEvent)=>e.state==='STARTED'?'수집 요청 시작':e.state==='FAILED'?`수집 실패 · ${e.errorCode??'사유 미확인'}`:`원본 저장 완료 · 관측자료 ${e.observationCount}건`;
function initialDate(){const p=new URLSearchParams(window.location.search);const date=p.get('weatherRunDate')??p.get('weatherDate')??weatherToday();return validBatchDate(date)&&date<=weatherToday()?date:weatherToday();}

function Log({events,running,truncated,onSelect,name}:{events:WeatherEvent[];running:boolean;truncated:boolean;onSelect:(id:number)=>void;name:(code:string)=>string}){
 const [follow,setFollow]=useState(true),stream=useRef<HTMLDivElement>(null);
 useEffect(()=>{if(follow&&stream.current)stream.current.scrollTop=stream.current.scrollHeight;},[events,follow]);
 return <section className="preview-live-surface" id="weather-batch-panel" role="tabpanel" aria-labelledby="weather-tab-LIVE"><header><div><h2>실시간 수집 로그 <span className={'preview-live '+(running?'is-live':'')}><i/>{running?'수집 중':'저장 이력'}</span></h2><p>서버에 기록된 수집 시작·완료·실패 이력을 확인합니다.</p></div><button className={'log-follow '+(follow?'active':'')} aria-pressed={follow} onClick={()=>setFollow(v=>!v)}><Icon name="arrow" size={14}/>{follow?'자동 스크롤 켜짐':'자동 스크롤 꺼짐'}</button></header>
 <div ref={stream} className="live-log-stream" role="log" aria-label="수집 진행 로그" aria-live="polite" onScroll={()=>{const el=stream.current;if(el&&el.scrollHeight-el.scrollTop-el.clientHeight>45)setFollow(false);}}>{events.map(e=><button key={e.id} className={'live-event level-'+(e.state==='FAILED'?'ERROR':e.state==='SUCCEEDED'?'SUCCESS':'INFO')} onClick={()=>onSelect(e.jobId)}><time>{new Intl.DateTimeFormat('ko-KR',{timeZone:'Asia/Seoul',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false}).format(new Date(e.at))}</time><span className="event-level">{e.state==='FAILED'?'ERROR':e.state==='SUCCEEDED'?'SUCCESS':'INFO'}</span><div><strong>{name(e.stationCode)}<span>{e.observationDate}</span></strong><p>{eventMessage(e)}</p></div><Icon name="chevron" size={13}/></button>)}{!events.length&&<div className="preview-work-empty"><Icon name="clock" size={28}/><h3>아직 기록된 수집 이력이 없어요.</h3><p>수집을 시작하면 서버에 저장된 내역이 표시됩니다.</p></div>}</div>
 <footer><span>{running?'수집 이력 자동 갱신 중':'서버에 저장된 이력입니다.'}</span><span>{events.length}개 기록{truncated?' · 최근 500회 시도만 표시':''}</span></footer></section>;
}
export default function WeatherBatchPage(props:Props){
 const day=useDayCollection()?.value;
 const [localDate,setLocalDate]=useState(initialDate);const date=day?.date??localDate;const setDate=day?.chooseDate??setLocalDate;
 return <WeatherRound key={date+':'+props.adminId} {...props} date={date} chooseDate={value=>{if(day?.busy||!validBatchDate(value)||value>weatherToday())return;const url=new URL(window.location.href);url.searchParams.set('weatherRunDate',value);for(const k of ['weatherDate','weatherStation','weatherState','weatherSearch'])url.searchParams.delete(k);window.history.replaceState(null,'',url);setDate(value);props.navigate('weather');}}/>;
}
function WeatherRound({date,chooseDate,...props}:Props&{date:string;chooseDate:(date:string)=>void}){
 const [tab,setTab]=useState<Tab>('ALL'),[search,setSearch]=useState('');
 const context=useDayCollection();
 const connect=context?.connect;useEffect(()=>connect?.(props.adminId,props.onDenied),[connect,props.adminId,props.onDenied]);
 const shared=context?.value;
 const localBatch=useWeatherBatch(date,props.adminId,props.onDenied,!!context);
 const batch=shared?.weather??localBatch,data=batch.data,running=data?.state==='RUNNING';
 const history=useWeatherHistory(date,props.adminId,!!running||batch.posting,props.onDenied);
 const catalog=useAdminQuery(getWeatherStations,props.onDenied),stations=catalog.status==='ready'?catalog.data:[];
 const name=(code:string)=>stations.find(s=>s.stationCode===code)?.name??code;
 const targets:WeatherBatchTarget[]=data?.targets.length?data.targets: data?.state==='NOT_STARTED'? [before(date),date].flatMap(day=>stations.filter(s=>s.stationCode!=='487915A001').map(s=>({stationCode:s.stationCode,observationDate:day,state:'PENDING',waitReason:null,errorCode:null,jobId:null,attemptId:null,collectionId:null}))):[];
 const visible=targets.filter(t=>(tab==='ALL'||tab==='LIVE'||t.state===tab)&&(!search.trim()||(name(t.stationCode)+' '+t.stationCode).includes(search.trim())));
 function changeTab(next:Tab){setTab(next);if(props.selected!==null)props.navigate('weather');}
 function select(id:number){if(tab==='LIVE')setTab('ALL');props.navigate('weather',id);}
 const selectedTarget=targets.find(t=>t.jobId===props.selected);
 const refresh=()=>{batch.reload();history.reload();};
 const start=()=>{changeTab('LIVE');batch.start(data?.state==='COMPLETED_WITH_FAILURES');};
 return <div className="review-selection-workspace operations-workspace weather-evidence-workspace"><div className="review-selection-left"><section className="panel review-selection-summary preview-summary"><div><span className="management-total-icon"><Icon name="folder" size={22}/></span><h2>기상자료 수집</h2><span className="preview-asof">18:00 기준</span></div>
 <div className="preview-date-row"><label><span>수집 기준일</span><input aria-label="수집 기준일" type="date" value={date} disabled={shared?.busy||batch.posting||!!running} max={weatherToday()} onChange={e=>chooseDate(e.target.value)}/></label></div><p className="preview-range">{before(date)} — {date}<br/>전날·당일 관측자료 · {data?.total??'—'}개 대상</p>
 <p className="operations-completion"><span>수집 완료율</span><strong>{data?data.successRate:'—'}<small>%</small></strong></p><div className="preview-progress" role="progressbar" aria-label="기상자료 수집 완료율" aria-valuemin={0} aria-valuemax={100} aria-valuenow={data?.successRate}><span style={{width:(data?.successRate??0)+'%'}}/></div><p className="preview-scope">{data?`${data.succeeded} / ${data.total}개 수집 완료`:'수집 상태 확인 중'}<span>{running?'수집 중 · 자동 갱신':data?.state==='SUCCEEDED'?'수집 완료':data?.state==='COMPLETED_WITH_FAILURES'?'일부 미완료':'수집 대기'}</span></p>
 <div className="preview-counts">{[['완료',data?.succeeded],['수집 중',data?.running],['대기',data?data.pending+data.waiting:undefined],['실패',data?.failed]].map(([title,value])=><div key={title}><span>{title}</span><b>{value??'—'}</b></div>)}</div>
 <button className="primary preview-collect" onClick={start} disabled={!data||batch.loading||batch.queued||batch.posting||!!batch.error||!!running}><Icon name="cloud" size={18}/>{batch.posting?'수집 등록 중…':running?'기상자료 수집 중…':data?.state==='COMPLETED_WITH_FAILURES'?'실패한 자료 재수집':data?.state==='SUCCEEDED'?'기상자료 다시 확인':'기상자료 수집'}</button>
 <button className="preview-recollect-all" disabled={!data||batch.loading||batch.queued||batch.posting||!!batch.error||!!running} onClick={()=>{changeTab('LIVE');batch.start(false,true);}}><Icon name="refresh" size={17}/>전체 자료 다시 수집</button><p className="preview-recollect-scope">선택한 기준일의 전날·당일 자료를<br/>전체 관측소에서 다시 가져옵니다.</p>
 {batch.error&&<p role="alert" className="weather-query-error">{batch.error} 기존 실행 결과는 새로고침해서 확인해 주세요.</p>}<p className="preview-footnote">{data?.targets.some(t=>t.sourceReused)&&<>기존 자료 {data.targets.filter(t=>t.sourceReused).length}개 재사용<br/></>}수집 요청의 성공 비율입니다.<br/>관측값의 결측 여부는 별도로 확인합니다.</p><button className="text-button" onClick={refresh} disabled={batch.posting}>수집 상태 새로고침 <Icon name="refresh" size={14}/></button><button className="text-button" onClick={()=>props.navigate('stations')}>관측소 기준정보 보기 <Icon name="arrow" size={14}/></button>{props.selected!==null&&<button className="text-button" onClick={()=>props.navigate('weather')}>전체 수집 내역 보기 <Icon name="arrow" size={14}/></button>}
 </section></div><div className="review-selection-right"><div className="customer-filters preview-batch-tabs" role="tablist" aria-label="수집 작업 보기">{(['ALL','SUCCEEDED','FAILED','LIVE'] as const).map(t=><button key={t} role="tab" id={'weather-tab-'+t} aria-controls="weather-batch-panel" aria-selected={tab===t} className={tab===t?'active':''} onClick={()=>changeTab(t)}>{titles[t]}{t!=='LIVE'&&<span>{t==='ALL'?data?.total??'—':t==='SUCCEEDED'?data?.succeeded??'—':data?.failed??'—'}</span>}</button>)}</div>
 {catalog.status==='error'&&<p role="alert">관측소 이름을 불러오지 못했어요. 코드를 표시합니다.</p>}
 {history.error&&<p role="alert" className="weather-query-error">수집 이력 조회 실패: {history.error} <button className="text-button" onClick={history.reload}>이력 다시 조회</button></p>}
 {tab==='LIVE'?<Log events={history.data?.events??[]} running={!!running} truncated={history.data?.truncated??false} onSelect={select} name={name}/>:props.selected!==null?<WeatherEvidenceDetail key={props.selected+':'+(selectedTarget?.attemptId??'direct')} jobId={props.selected} target={selectedTarget} scopeReady={!!data||!!batch.error} onDenied={props.onDenied} requestKeys={props.requestKeys} adminId={props.adminId} onChanged={refresh} onBack={()=>props.navigate('weather')} name={name}/>:<section className="preview-work-surface" id="weather-batch-panel" role="tabpanel" aria-labelledby={'weather-tab-'+tab}><header><div><h2>{titles[tab]}</h2><p>관측소별 상태를 확인하고 작업을 선택해 상세 자료를 열어보세요.</p></div><small>{visible.length}개 표시</small></header><div className="preview-work-tools"><label className="preview-work-search"><Icon name="search" size={17}/><input aria-label="작업 목록 관측소 검색" type="search" placeholder="관측소 이름 또는 코드 검색" value={search} onChange={e=>setSearch(e.target.value)}/>{search&&<button aria-label="검색어 지우기" onClick={()=>setSearch('')}>×</button>}</label></div><div className="preview-work-columns"><span>관측소 · 관측일</span><span>수집 상태</span></div><div className="preview-work-list">{visible.map(t=><button key={t.stationCode+':'+t.observationDate} onClick={()=>t.jobId&&select(t.jobId)} disabled={!t.jobId}><span className={'preview-work-icon '+t.state}><Icon name={t.state==='SUCCEEDED'?'check':t.state==='FAILED'?'info':'cloud'} size={18}/></span><div><strong>{name(t.stationCode)}</strong><small>{t.observationDate} · {t.stationCode}</small>{t.errorCode&&<small className="work-error">{t.errorCode}</small>}{t.waitReason&&<small>{t.waitReason}</small>}</div><Badge tone={tone(t.state)}>{labels[t.state]}</Badge><Icon name="chevron" size={15}/></button>)}{!visible.length&&<div className="preview-work-empty"><Icon name="folder" size={28}/><h3>{batch.loading?'수집 작업을 확인하고 있어요.':search?'검색 결과가 없어요.':tab==='FAILED'?'실패한 수집 작업이 없어요.':'표시할 수집 작업이 없어요.'}</h3></div>}</div></section>}
 </div></div>;
}
