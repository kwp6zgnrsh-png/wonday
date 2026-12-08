import {useCallback,useState} from 'react';
import {AdminApiError} from '../api/adminApi';
import {getWeatherJob,getWeatherAttempts} from '../api/adminWeatherApi';
import type {PendingWeatherRetry} from '../api/adminWeatherApi';
import type {WeatherBatchTarget} from '../api/adminWeatherBatchApi';
import {getWeatherObservations,getWeatherSource} from '../api/adminWeatherEvidenceApi';
import {getWeatherNormalization,normalizationReasons,normalizationRetryable,retryWeatherNormalization} from '../api/adminWeatherNormalizationApi';
import {useAdminCursorQuery,useAdminQuery} from '../hooks/useAdminQuery';
import WeatherRetryAction from '../components/WeatherRetryAction';
import Icon from '../components/Icon';
import {claimTime} from '../lib/claimPresentation';

type Props={jobId:number;target?:WeatherBatchTarget;scopeReady:boolean;onDenied:(error:AdminApiError)=>void;requestKeys:Map<string,PendingWeatherRetry>;adminId:number;onChanged:()=>void;onBack:()=>void;name:(code:string)=>string};
export default function WeatherEvidenceDetail({jobId,target,scopeReady,onDenied,requestKeys,adminId,onChanged,onBack,name}:Props){
 const [tab,setTab]=useState<'data'|'log'|'raw'>('data'),[range,setRange]=useState('work'),[notice,setNotice]=useState('');
 const targetState=target?.state,targetCollection=target?.collectionId;
 const loadJob=useCallback((signal:AbortSignal)=>{void targetState;void targetCollection;return getWeatherJob(jobId,signal);},[jobId,targetState,targetCollection]);
 const query=useAdminQuery(loadJob,onDenied),job=query.status==='ready'?query.data:null;
 // A failed/waiting round must not display an older successful source from the same job as its current result.
 const collectionId=target?(target.collectionId??null):job?.lastCollectionId??null;
 const stationCode=job?.stationCode,observationDate=job?.observationDate;
 const read=useCallback((signal:AbortSignal)=>scopeReady&&stationCode&&observationDate&&collectionId?getWeatherObservations(collectionId,{stationCode,observationDate},signal):Promise.resolve(null),[scopeReady,stationCode,observationDate,collectionId]);
 const data=useAdminQuery(read,onDenied);
 const readSource=useCallback((signal:AbortSignal)=>tab==='raw'&&scopeReady&&stationCode&&observationDate&&collectionId?getWeatherSource(collectionId,{stationCode,observationDate},signal):Promise.resolve(null),[tab,scopeReady,stationCode,observationDate,collectionId]);
 const source=useAdminQuery(readSource,onDenied);
 // 저장 원본을 10분 관측값으로 정리한 결과. 위험지수 계산은 정리된 관측값만 쓰므로 원본 수집 성공과 따로 보여 준다.
 const readNormalization=useCallback((signal:AbortSignal)=>scopeReady&&collectionId?getWeatherNormalization(collectionId,signal):Promise.resolve(null),[scopeReady,collectionId]);
 const normalization=useAdminQuery(readNormalization,onDenied),[fixing,setFixing]=useState(false),[fixMessage,setFixMessage]=useState('');
 const fix=()=>{
  if(!collectionId||fixing)return;
  setFixing(true);setFixMessage('');
  void retryWeatherNormalization(collectionId,adminId).then(result=>{
   setFixMessage(result.state==='SUCCEEDED'?`관측값을 다시 정리했어요. ${result.rowCount}행을 저장했어요.`:result.state==='FAILED'?'다시 정리했지만 같은 사유로 실패했어요.':'정리를 다시 예약했어요. 잠시 뒤 상태를 확인해 주세요.');
   normalization.refresh();data.refresh();
  }).catch((error:unknown)=>{
   const failure=error instanceof AdminApiError?error:new AdminApiError('관측값을 다시 정리하지 못했어요. 다시 시도해 주세요.');
   if(failure.status===401||failure.status===403){onDenied(failure);return;}
   setFixMessage(failure.message);
  }).finally(()=>setFixing(false));
 };
 const readAttempts=useCallback((cursor:number|undefined,signal:AbortSignal)=>getWeatherAttempts(jobId,cursor,signal),[jobId]);
 const attempts=useAdminCursorQuery(readAttempts,onDenied);
 if(query.status==='loading'||!scopeReady)return <section className="preview-data-detail" role="status"><p className="data-empty">수집 상세를 확인하고 있어요.</p></section>;
 if(query.status==='error'||!job)return <section className="preview-data-detail"><p role="alert">{query.error?.message??'작업을 찾을 수 없어요.'}</p><button className="secondary" onClick={query.refresh}>상세 다시 조회</button></section>;
 const rows=data.status==='ready'?data.data?.observations??[]:[],shown=rows.filter(r=>range==='all'||r.sourceObservedAt.slice(11,16)>='08:00'&&r.sourceObservedAt.slice(11,16)<='17:00');
 const incomplete=rows.filter(r=>Object.values(r.quality).some(q=>q!=='OBSERVED')).length;
 const emptySource=data.status==='ready'&&!!data.data&&data.data.observations.length===0;
 const state=target?.state??job.state;
 const normalized=normalization.status==='ready'?normalization.data:null;
 return <section className="preview-data-detail" id="weather-batch-panel" aria-label={`수집 작업 ${job.id} 상세`}><header className="data-detail-heading"><div><span className="data-eyebrow">관측소별 수집 상세</span><h2>{name(job.stationCode)}<span>{job.stationCode}</span></h2></div><button className="text-button" onClick={onBack}>전체 내역 <Icon name="arrow" size={15}/></button></header><div className="data-meta"><div><span>관측일</span><strong>{job.observationDate}</strong></div><div><span>이번 회차 상태</span><strong>{state==='SUCCEEDED'?'원본 수집 완료':state==='FAILED'?'수집 실패':state==='RUNNING'?'수집 중':'확인 대기'}</strong></div><div><span>저장 관측 건수</span><strong>{data.status==='ready'&&data.data?`${data.data.collection.observationCount}건`:'—'}</strong></div><div><span>원본 수집 시각</span><strong className="data-collected">{data.status==='ready'&&data.data?claimTime(data.data.collection.collectedAt):'—'}</strong></div><div><span>관측값 정리</span><strong className={'data-normalization'+(normalized?.state==='FAILED'?' failed':'')}>{!collectionId?'—':normalization.status==='error'?'확인 실패':!normalized?'확인 중':normalized.state==='SUCCEEDED'?`정리 완료 · ${normalized.rowCount}행`:normalized.state==='FAILED'?'정리 실패':normalized.storageFailureCount>0?`정리 대기 · 재시도 ${normalized.storageFailureCount}회`:'정리 대기'}</strong></div></div>
 {notice&&<p className="weather-detail-notice" role="status">{notice}</p>}
 {attempts.status==='loading'&&<p className="weather-detail-notice" role="status">수집 이력을 확인하고 있어요.</p>}
 {attempts.status==='error'&&<div className="weather-detail-notice" role="alert"><p>{attempts.error.message}</p><button className="text-button" onClick={attempts.refresh}>수집 이력 다시 조회</button></div>}
 <div className="data-detail-tabs" role="tablist" aria-label="기상자료 상세 보기">{([['data','관측 데이터','grid'],['log','수집 이력','clock'],['raw','원본 XML','file']] as const).map(([id,label,icon])=><button key={id} role="tab" id={'evidence-tab-'+id} aria-selected={tab===id} aria-controls="weather-evidence-panel" onClick={()=>setTab(id)}><Icon name={icon} size={16}/>{label}</button>)}</div>
 <div className="data-detail-content" role="tabpanel" id="weather-evidence-panel" aria-labelledby={'evidence-tab-'+tab}>
 {tab==='data'&&normalized?.state==='FAILED'&&<div className="normalization-failure" role="alert"><div><strong>원본은 수집됐지만 관측값 정리에 실패했어요.</strong><p>{normalizationReasons[normalized.errorCode??'']??`정리 실패 사유: ${normalized.errorCode}`}</p><small>위험지수 계산은 정리된 관측값만 사용해요.</small></div>{normalizationRetryable(normalized.errorCode)&&<button className="secondary" disabled={fixing} aria-busy={fixing} onClick={fix}>{fixing?'정리하는 중':'관측값 다시 정리'}</button>}</div>}
 {tab==='data'&&fixMessage&&<p className="weather-detail-notice" role="status">{fixMessage}</p>}
 {tab==='data'&&(data.status==='error'?<div role="alert"><p>{data.error.message}</p><button className="secondary" onClick={data.refresh}>관측자료 다시 조회</button></div>:data.status==='loading'?<p role="status">관측자료를 읽고 있어요.</p>:!collectionId?<div className="data-empty"><Icon name="cloud" size={28}/><h3>이번 수집 요청의 저장 원본이 없어요.</h3><p>수집 상태와 이력을 확인해 주세요. 이전 성공 자료를 이번 결과로 표시하지 않습니다.</p></div>:emptySource?<div className="data-empty"><h3>수신한 관측자료가 0건입니다.</h3><p>원본 수신 성공과 기상값 확보 여부는 다릅니다.</p></div>:<><div className="data-table-toolbar"><div><strong>10분 단위 관측자료</strong><small>전체 {rows.length}건 중 {shown.length}건 표시</small></div><select aria-label="관측 데이터 시간 범위" value={range} onChange={e=>setRange(e.target.value)}><option value="work">08:00~17:00</option><option value="all">전체 시간</option></select></div><div className="data-quality"><span>원관측 · 보완 전</span><p>결측·잘못된 값이 있는 시각 <b>{incomplete}건</b></p></div><div className="observations-scroll"><table className="observations-table"><thead><tr><th>원본 관측 시각<small>한국시간</small></th><th>기온<small>℃</small></th><th>습도<small>%</small></th><th>풍속<small>m/s</small></th><th>일 누적 강수량<small>mm</small></th></tr></thead><tbody>{shown.map(r=><tr key={r.observedAt}><td>{r.sourceObservedAt.slice(11,16)}</td>{([['temperatureC','temp'],['humidityPct','hum'],['windSpeedMs','wn'],['rainfallMm','rn']] as const).map(([field,q])=><td key={field}>{r[field]===null?<span className="missing-value">{r.quality[q]==='INVALID'?'값 오류':'결측'}</span>:r[field].toFixed(2)}</td>)}</tr>)}</tbody></table></div><p className="data-caption">원본 rn은 일 누적 강수량이며 시간별 강수량으로 차분하지 않습니다. 24:00은 원본 표기를 유지합니다.</p></>)}
 {tab==='raw'&&(source.status==='error'?<div role="alert"><p>{source.error.message}</p><button className="secondary" onClick={source.refresh}>원본 다시 조회</button></div>:source.status==='loading'?<p role="status">원본을 확인하고 있어요.</p>:source.data?<><div className="data-table-toolbar"><div><strong>저장된 원본 XML</strong><small>{source.data.pages.length}페이지 · 원본 ID {source.data.collection.id}</small></div></div><div className="data-original-pages">{source.data.pages.map((xml,i)=><details key={i} open={i===0}><summary>원본 {i+1}페이지</summary><pre className="data-raw-json" tabIndex={0}>{xml}</pre></details>)}</div></>:<div className="data-empty"><h3>이번 요청의 원본이 없습니다.</h3></div>)}
 {tab==='log'&&<><div className="data-table-toolbar"><div><strong>저장된 수집 시도 이력</strong><small>관측소·관측일 전체 이력</small></div><button className="text-button" onClick={attempts.refresh}>이력 새로고침</button></div>{attempts.status==='error'?<p role="alert">{attempts.error.message}</p>:<div className="data-log-rows operations-job-history">{attempts.data?.items.map(a=><div key={a.id} className={'data-log-line level-'+(a.state==='FAILED'?'ERROR':'INFO')}><time>{claimTime(a.startedAt)}</time><span className="log-level">{a.attemptNumber}차</span><div><strong>{a.state==='SUCCEEDED'?'원본 저장 완료':a.state==='FAILED'?'수집 실패':'수집 중'}</strong><p>{a.systemRequest?'배치 수집':a.triggerType==='RETRY'?'수동 재시도':'수동 수집'} · {a.finishedAt?`종료 ${claimTime(a.finishedAt)}`:'종료 미확인'}{a.errorCode&&` · ${a.errorCode}`}</p></div></div>)}{attempts.data?.hasMore&&<button className="secondary" disabled={attempts.loadingMore} onClick={()=>{void attempts.more();}}>이전 이력 더 보기</button>}{attempts.moreError&&<p role="alert">{attempts.moreError.message}</p>}</div>}</>}
 {job.retryable&&!target&&<WeatherRetryAction job={job} adminId={adminId} requestKeys={requestKeys} onDenied={onDenied} onStarted={()=>setNotice('')} onSettled={message=>{setNotice(message);query.refresh();onChanged();}}/>}
 </div></section>;
}
