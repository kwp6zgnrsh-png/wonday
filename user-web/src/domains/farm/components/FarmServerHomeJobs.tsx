import {useEffect,useMemo,useState} from "react";
import {flushSync} from "react-dom";
import {FarmAuthError} from "../api/farmAuthApi";
import {FarmJobApiError} from "../api/farmJobApi";
import {emptyPreferences,hasPreferences,preferencesSearch} from "../api/farmPreferencesApi";
import {getHomeCalendar,requireHomeWorker} from "../api/farmHomeApi";
import type {HomeCalendar} from "../api/farmHomeApi";
import {useFarmPreferences} from "../hooks/useFarmPreferences";
import {useFarmSearchOptions} from "../hooks/useFarmSearchOptions";
import {useFarmPostingList} from "../hooks/useFarmJobQuery";
import {FarmPostingQueryNotice,FarmPostingQueryPages} from "./FarmPostingQueryState";
import FarmFavoriteButton from "./FarmFavoriteButton";
import FarmIcon from "./FarmIcon";
import type {FarmPostingListQuery} from "../hooks/useFarmJobQuery";
import type {FarmJob} from "./FarmDiscovery";
import {normalizeServerSearch,emptyServerSearch} from "../model/farmServerSearch";
import {postingCard} from "../model/farmJobPresentation";
const categories=["전체 일자리","맞춤 일자리","지역별 일자리"] as const;
export default function FarmServerHomeJobs({memberId,onSettings,onOpen,onCheckSession,favoriteIds,onFavorite,onPostingIds,onRefreshFavorites,baseQuery}:{onRefreshFavorites?:()=>void;baseQuery:FarmPostingListQuery;memberId:number;onSettings:()=>void;onOpen:(job:FarmJob)=>void;onCheckSession:()=>void;favoriteIds:readonly number[];onFavorite:(job:FarmJob)=>void;onPostingIds:(ids:number[])=>void}){
 const [category,setCategory]=useState<typeof categories[number]>("전체 일자리"),[view,setView]=useState("목록형"),[province,setProvince]=useState(""),[district,setDistrict]=useState(""),[month,setMonth]=useState(()=>new Intl.DateTimeFormat("sv-SE",{timeZone:"Asia/Seoul"}).format(new Date()).slice(0,7)),[date,setDate]=useState("");
 const [visit,setVisit]=useState(0);
 const sessionOwner=useMemo(()=>({memberId,visit}),[memberId,visit]);
 const [session,setSession]=useState<{scope:typeof sessionOwner;ready:boolean;phase:"away"|"ready"|"error";error:FarmJobApiError|null}|null>(null);
 const [publicAccess,setPublicAccess]=useState<{memberId:number;allowed:boolean}|null>(null);
 useEffect(()=>{
  let active=true,away=document.visibilityState==="hidden";
  let controller:AbortController|null=null;
  const check=(preserve=false)=>{
   controller?.abort();const c=new AbortController();controller=c;
   void requireHomeWorker(memberId,c.signal).then(()=>{
    if(active&&!c.signal.aborted&&controller===c){setPublicAccess({memberId,allowed:true});setSession({scope:sessionOwner,ready:true,phase:"ready",error:null});}
   }).catch(e=>{
    if(!active||c.signal.aborted||controller!==c)return;
    const error=e instanceof FarmJobApiError?e:new FarmJobApiError("로그인 상태를 확인하지 못했어요.",e instanceof FarmAuthError?e.status:null,e instanceof FarmAuthError&&[401,403].includes(e.status??0));
    if(error.sessionChanged)setPublicAccess({memberId,allowed:false});
    setSession(previous=>({scope:sessionOwner,ready:preserve&&previous?.scope===sessionOwner&&previous.ready&&!error.sessionChanged,phase:"error",error}));
   });
  };
  const mask=()=>{away=true;controller?.abort();flushSync(()=>setSession({scope:sessionOwner,ready:false,phase:"away",error:null}));};
  const show=()=>{
   if(document.visibilityState==="hidden")return;
   if(away){away=false;setVisit(n=>n+1);}else check(true);
  };
  const visible=()=>{if(document.visibilityState==="hidden")mask();else show();};
  if(!away)check();
  window.addEventListener("blur",mask);window.addEventListener("focus",show);window.addEventListener("pagehide",mask);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visible);
  return()=>{active=false;controller?.abort();window.removeEventListener("blur",mask);window.removeEventListener("focus",show);window.removeEventListener("pagehide",mask);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visible);};
 },[memberId,visit,sessionOwner]);
 const ready=session?.scope===sessionOwner&&session.ready;
 const showPublic=publicAccess?.memberId===memberId&&publicAccess.allowed;
 const phase=session?.scope===sessionOwner?session.phase:document.visibilityState==="hidden"?"away":"checking";
 const prefs=useFarmPreferences(memberId,ready&&category==="맞춤 일자리"),options=useFarmSearchOptions(memberId,ready&&category==="지역별 일자리");
 const configured=category!=="맞춤 일자리"||prefs.ready&&!prefs.state.loading&&!prefs.state.readError&&!!prefs.state.current&&hasPreferences(prefs.state.current);
 const fields=category==="맞춤 일자리"?(prefs.state.current??emptyPreferences):category==="지역별 일자리"?{...emptyPreferences,regions:province?[district||province]:[]}:emptyPreferences;
 const fieldKey=JSON.stringify(fields),search=preferencesSearch(fields);
 const monthDays=()=>{const n=new Date(Number(month.slice(0,4)),Number(month.slice(5)),0).getDate();return Array.from({length:n},(_,i)=>month+"-"+String(i+1).padStart(2,"0"));};
 let searchError="",querySearch=emptyServerSearch;
 try{querySearch=normalizeServerSearch({...search,dates:view==="캘린더형"?(date?[date]:monthDays()):[]});}catch(e){searchError=e instanceof Error?e.message:"검색 조건을 확인해 주세요.";}
 const filteredQuery=useFarmPostingList((category==="맞춤 일자리"?ready:showPublic)&&configured&&!searchError&&!options.error?.sessionChanged&&!(category==="전체 일자리"&&view==="목록형")?memberId:null,querySearch);
 const query=category==="전체 일자리"&&view==="목록형"?baseQuery:filteredQuery;
 const readable=category==="맞춤 일자리"?!!ready:!!showPublic;
 const scope=useMemo(()=>({memberId,month,fieldKey,ready:readable&&configured&&view==="캘린더형"}),[memberId,month,fieldKey,readable,configured,view]);
 const [calendar,setCalendar]=useState<{scope:typeof scope;data:HomeCalendar|null;error:FarmJobApiError|null}|null>(null),[reload,setReload]=useState(0);
 useEffect(()=>{if(!scope.ready)return;const c=new AbortController();void getHomeCalendar(scope.memberId,scope.month,JSON.parse(scope.fieldKey),c.signal).then(data=>{if(!c.signal.aborted)setCalendar({scope,data,error:null});}).catch(e=>{if(!c.signal.aborted)setCalendar({scope,data:null,error:e instanceof FarmJobApiError?e:new FarmJobApiError("월별 모집 현황을 확인하지 못했어요.")});});return()=>c.abort();},[scope,reload,visit]);
 const current=calendar?.scope===scope?calendar:null,idsKey=JSON.stringify(query.items.map(p=>p.jobPostingId));
 useEffect(()=>{onPostingIds(JSON.parse(idsKey));},[idsKey,onPostingIds]);
 const provinces=[...new Map((options.data?.districts??[]).map(d=>[d.provinceCode,d.provinceName])).entries()];
 function shift(delta:number){const d=new Date(Number(month.slice(0,4)),Number(month.slice(5))-1+delta,1);const y=d.getFullYear();if(y<1||y>9999)return;setMonth(String(y).padStart(4,"0")+"-"+String(d.getMonth()+1).padStart(2,"0"));setDate("");}
 const sessionNotice=!ready&&<div className="farm-home-session-notice">{phase==="away"?<p role="status">창으로 돌아오면 로그인 상태를 자동 확인해요. 찜·지원 조작은 잠시 잠겨 있어요.</p>:phase==="checking"?<p role="status">로그인 상태를 확인하고 있어요. 찜·지원 조작은 잠시 잠겨 있어요.</p>:<div role="alert"><p>{session?.error?.message??"로그인 상태를 확인하지 못했어요."}</p><button type="button" className="secondary" onClick={session?.error?.sessionChanged?onCheckSession:()=>setVisit(n=>n+1)}>로그인 상태 확인</button></div>}</div>;
 if(!ready&&(!showPublic||category==="맞춤 일자리"))return <section className="farm-home-jobs">{sessionNotice}</section>;
 const blocked=options.error?.sessionChanged||current?.error?.sessionChanged||query.error?.sessionChanged;
 return <section className="farm-home-jobs" aria-label="홈의 모집 공고"><div className="farm-home-job-tabs" role="group" aria-label="홈 일자리 분류">{categories.map(value=><button key={value} type="button" disabled={!ready&&value==="맞춤 일자리"} aria-pressed={category===value} onClick={()=>{setCategory(value);setDate("");}}>{value}</button>)}</div>
  {sessionNotice}
  {ready&&session?.scope===sessionOwner&&session.error&&!session.error.sessionChanged&&<p role="status">{session.error.message}<button type="button" className="secondary" onClick={()=>setVisit(n=>n+1)}>로그인 상태 확인</button></p>}
  {blocked?<div role="alert"><p>로그인 계정과 역할을 확인해 주세요.</p><button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></div>:<>
  <div className="farm-home-job-controls"><div className="farm-home-list-toolbar"><button type="button" className="farm-home-refresh" aria-label="목록 새로고침" title="목록 새로고침" disabled={query.status==="loading"||query.loadingMore} onClick={()=>{query.refresh();setReload(n=>n+1);onRefreshFavorites?.();}}><FarmIcon name="refresh"/><span>새로고침</span></button><div className="farm-home-view-toggle" role="group" aria-label="일자리 보기 방식">{["목록형","캘린더형"].map(value=><button key={value} type="button" aria-pressed={view===value} onClick={()=>{setView(value);if(value==="목록형")setDate("");}}><FarmIcon name={value==="목록형"?"clipboard":"calendar"}/>{value}</button>)}</div><p className="farm-home-results" role="status">{view==="캘린더형"&&date?date+" · ":""}조회한 모집 공고 <strong>{query.status==="success"?query.items.length:"—"}건</strong></p></div></div>
  {category==="맞춤 일자리"&&<><button type="button" className="secondary" onClick={onSettings}>맞춤 조건 설정</button>{prefs.state.readError&&<div role="alert">{prefs.state.readError.message}<button type="button" onClick={()=>{void prefs.load();}}>관심 조건 다시 조회</button></div>}{!configured&&<p role="status">{prefs.state.current&&!hasPreferences(prefs.state.current)?"관심 조건을 먼저 저장해 주세요.":"저장한 관심 조건과 로그인 상태를 확인하고 있어요."}</p>}{prefs.sessionError&&<button type="button" onClick={prefs.sessionError.sessionChanged?onCheckSession:prefs.recheckSession}>관심 조건 로그인 상태 확인</button>}</>}
  {category==="지역별 일자리"&&<div className="form-grid"><label>시·도<select value={province} disabled={!options.data} onChange={e=>{setProvince(e.currentTarget.value);setDistrict("");setDate("");}}><option value="">전체 지역</option>{provinces.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label><label>시·군·구<select disabled={!province||!options.data} value={district} onChange={e=>{setDistrict(e.currentTarget.value);setDate("");}}><option value="">시·도 전체</option>{options.data?.districts.filter(d=>d.provinceCode===province).map(d=><option key={d.code} value={d.code}>{d.name}</option>)}</select></label>{options.loading&&<p role="status">지역 선택지를 불러오고 있어요.</p>}{options.error&&<p role="alert">{options.error.message}<button type="button" onClick={options.retry}>지역 다시 조회</button></p>}<p className="fine">지역 선택은 이 홈에서만 유지해요. 지역 코드가 없는 공고는 특정 지역 검색에서 제외돼요.</p></div>}
  {configured&&<>{view==="캘린더형"&&<div className="farm-home-calendar" aria-label="모집 중인 근무일 달력"><div className="farm-home-calendar-heading"><button type="button" aria-label="이전 달" onClick={()=>shift(-1)}>‹</button><h3>{month}</h3><button type="button" aria-label="다음 달" onClick={()=>shift(1)}>›</button></div>{!current&&<p role="status">월별 모집 현황을 불러오고 있어요.</p>}{current?.error&&<p role="alert">{current.error.message}<button type="button" onClick={()=>setReload(n=>n+1)}>월별 현황 다시 조회</button></p>}{current?.data&&<><p>이달 조건에 맞는 공고 {current.data.postingCount}건</p><div className="farm-home-calendar-grid">{["일","월","화","수","목","금","토"].map(d=><span key={d} className="farm-calendar-weekday">{d}</span>)}{Array.from({length:new Date(month+"-01T00:00:00Z").getUTCDay()},(_,i)=><span key={"blank:"+i}/>)}{current.data.days.map(day=><button type="button" key={day.workDate} aria-pressed={date===day.workDate} disabled={!day.postingCount} aria-label={day.workDate+" 모집 공고 "+day.postingCount+"건"} onClick={()=>setDate(day.workDate)}><span>{Number(day.workDate.slice(8))}</span><small>{day.postingCount}건</small></button>)}</div><button type="button" className="secondary" onClick={()=>setDate("")}>이달 전체 날짜</button></>}</div>}
   {searchError&&<p role="alert">{searchError} 날짜를 하나 선택하거나 맞춤 조건을 줄여 주세요.</p>}
   <FarmPostingQueryNotice query={query} onCheckSession={onCheckSession}/>
<div className="farm-home-job-rows">
  {query.items.map(p => {
    const job = { ...postingCard(p), matchingDates: view === "캘린더형" };
    return (
      <article key={p.jobPostingId} className="farm-home-job-item">
        <button
          type="button"
          className="farm-home-job-row"
          onClick={() => onOpen(job)}
        >
          <span className="farm-home-job-place">
            <FarmIcon name="pin" />{job.place}
          </span>
          <span className="farm-home-job-title">
            <strong>{job.title}</strong><FarmIcon name="arrow" />
          </span>
          <span className="farm-home-job-badges"><span>모집 중</span></span>
          <span className="farm-home-job-facts">
            <span>근무일</span>
            <span>
              {job.dates.slice(0, 3).map(d => d.slice(5).replace("-", ".")).join(" · ")}
              {job.dates.length > 3 ? " 외 " + (job.dates.length - 3) + "일" : ""}
            </span>
          </span>
          <span className="farm-home-job-facts">
            <span>작업품목</span>
            <span>{job.crop} · {job.type}</span>
          </span>
          <span className="farm-home-job-facts">
            <span>근무시간</span>
            <span>상세에서 확인 · 하루 {job.count}명</span>
          </span>
        </button>
        <div className="farm-job-list-actions">
          <span className="farm-home-job-wage">
            일급 <strong>{new Intl.NumberFormat("ko-KR").format(job.wage)}원</strong>
          </span>
          <FarmFavoriteButton
            interactionLocked={!ready}
            postingId={job.id}
            title={job.title}
            selected={favoriteIds.includes(job.id)}
            onClick={() => onFavorite(job)}
          />
        </div>
      </article>
    );
  })}
</div>
   {query.status==="success"&&!query.items.length&&<p className="farm-empty">조건에 맞는 모집 공고가 없어요.</p>}<FarmPostingQueryPages query={query} hideRefresh/>
  </>}
  </>}
 </section>;
}
