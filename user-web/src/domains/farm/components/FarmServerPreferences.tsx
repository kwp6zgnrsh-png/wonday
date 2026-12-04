import {useEffect,useLayoutEffect,useRef,useState} from "react";
import {FarmPreferencesError,emptyPreferences,hasPreferences,samePreferences,validPreferences} from "../api/farmPreferencesApi";
import type {PreferencesFields} from "../api/farmPreferencesApi";
import type {FarmPreferencesActions} from "../hooks/useFarmPreferences";
import {useFarmSearchOptions} from "../hooks/useFarmSearchOptions";
import {postingWorkGroups} from "../model/farmJobCreateModel";
import {normalizeServerSearch,emptyServerSearch} from "../model/farmServerSearch";
import {FarmJobCard} from "./FarmDiscovery";
import type {FarmJob} from "./FarmDiscovery";
import {postingCard} from "../model/farmJobPresentation";
import type {FarmPostingListQuery} from "../hooks/useFarmJobQuery";
import {FarmPostingQueryNotice,FarmPostingQueryPages} from "./FarmPostingQueryState";
export function FarmPreferencesEditor({actions,memberId,editing,onEdit,onClose,onSaved,onCheckSession}:{actions:FarmPreferencesActions;memberId:number;editing:boolean;onEdit:()=>void;onClose:()=>void;onSaved:()=>void;onCheckSession:()=>void}){
 const options=useFarmSearchOptions(memberId,actions.ready&&editing),{state}=actions;
 const [province,setProvince]=useState(""),[district,setDistrict]=useState(""),[cropQuery,setCropQuery]=useState(""),[confirmed,setConfirmed]=useState<string|null>(null),[error,setError]=useState("");
 const root=useRef<HTMLElement>(null),form=useRef<HTMLFormElement>(null),editButton=useRef<HTMLButtonElement>(null),pendingFocus=useRef<HTMLButtonElement|null>(null),epoch=useRef(0);
 const blockSession=actions.blockSession,hasCurrent=state.current!==null;
 const latest=useRef({editing,ready:actions.ready});
 useLayoutEffect(()=>{latest.current={editing,ready:actions.ready};},[editing,actions.ready]);
 useEffect(()=>()=>{epoch.current++;pendingFocus.current=null;},[]);
 useEffect(()=>{
  const clear=()=>{pendingFocus.current=null;};
  const moved=(e:FocusEvent)=>{if(pendingFocus.current&&e.target!==pendingFocus.current)clear();};
  const visibility=()=>{if(document.visibilityState==="hidden")clear();};
  document.addEventListener("focusin",moved);document.addEventListener("visibilitychange",visibility);
  window.addEventListener("blur",clear);window.addEventListener("pagehide",clear);
  return()=>{document.removeEventListener("focusin",moved);document.removeEventListener("visibilitychange",visibility);window.removeEventListener("blur",clear);window.removeEventListener("pagehide",clear);};
 },[]);
 useLayoutEffect(()=>{
  if(options.error?.sessionChanged)blockSession(new FarmPreferencesError(options.error.message,options.error.status,null,true));
 },[options.error,blockSession]);
 useLayoutEffect(()=>{
  const button=pendingFocus.current;if(!button)return;
  if(actions.sessionError?.sessionChanged){pendingFocus.current=null;return;}
  if(!actions.ready||editing&&(!hasCurrent||state.loading||!form.current))return;
  pendingFocus.current=null;
  if(actions.ready&&document.visibilityState!=="hidden"&&(document.activeElement===button||document.activeElement===document.body))
   (editing?form.current?.querySelector<HTMLElement>("select:not(:disabled),input:not(:disabled)")??root.current:editButton.current)?.focus({preventScroll:true});
 },[editing,actions.ready,actions.sessionError?.sessionChanged,hasCurrent,state.loading]);
 useLayoutEffect(()=>{if(!editing||!actions.ready||!hasCurrent||!form.current)return;const screen=form.current.closest<HTMLElement>(".farm-screen");if(!screen)return;const a=form.current.getBoundingClientRect(),b=screen.getBoundingClientRect();screen.scrollTo({top:screen.scrollTop+a.top-b.top-12,behavior:"instant"});},[editing,actions.ready,hasCurrent]);
 const draft=state.draft??state.current??emptyPreferences,signature=JSON.stringify([state.readRevision,state.current?.version,draft]);
 const locked=state.saving||state.unresolved,blocked=!actions.ready||options.error?.sessionChanged;
 const districts=options.data?.districts??[],provinces=[...new Map(districts.map(d=>[d.provinceCode,d.provinceName])).entries()];
 const regionName=(code:string)=>code.length===2?(provinces.find(([id])=>id===code)?.[1]??code)+" 전체":districts.find(d=>d.code===code)?.name??code;
 const cropName=(code:string)=>options.data?.crops.find(c=>c.code===code)?.name??code;
 const groupName=(code:string)=>postingWorkGroups.find(([id])=>id===code)?.[1]??code;
 const values=(value:PreferencesFields)=><><p>지역: {value.regions.map(regionName).join(", ")||"미선택"}</p><p>품목: {value.cropCodes.map(cropName).join(", ")||"미선택"}</p><p>작업군: {value.workGroupIds.map(groupName).join(", ")||"미선택"}</p></>;
 function change(value:PreferencesFields){try{const normalized=normalizeServerSearch({...emptyServerSearch,...value});actions.remember({regions:normalized.regions,cropCodes:normalized.cropCodes,workGroupIds:normalized.workGroupIds});setError("");}catch(e){setError(e instanceof Error?e.message:"관심 조건을 확인해 주세요.");}}
 const arm=(button:HTMLButtonElement)=>{pendingFocus.current=document.activeElement===button?button:null;};
 async function save(retry=false){const ticket=epoch.current;const result=await (retry?actions.retry():actions.save(draft));if(result&&ticket===epoch.current&&latest.current.ready&&latest.current.editing)onSaved();}
 if(!editing)return <section ref={root} tabIndex={-1} className="farm-server-preferences" aria-label="서버 관심 조건"><p className="fine">지역·품목·작업군을 저장해 맞춤 일자리를 찾아요.</p>{actions.ready&&state.unresolved&&<p role="alert">관심 조건 저장 결과가 미확정이에요. 맞춤 설정에서 같은 내용으로 결과를 확인해 주세요.</p>}{actions.ready&&state.needsComparison&&<p role="alert">맞춤 설정에서 최신 조건과 초안을 다시 비교해 주세요.</p>}<button ref={editButton} type="button" className="primary" onClick={e=>{arm(e.currentTarget);onEdit();}}>맞춤 설정</button></section>;
 return <section ref={root} tabIndex={-1} className="farm-server-preferences" aria-label="서버 관심 조건">
  {blocked?<><p role="status">{actions.sessionError?.message??"관심 조건의 로그인 상태를 확인하고 있어요."}</p><button type="button" className="secondary" onClick={actions.sessionError?.sessionChanged?onCheckSession:actions.recheckSession}>관심 조건 로그인 상태 확인</button></>:<>
   <p className="fine">지역·품목·작업군만 저장해요. 날짜·시간·검색어는 상세검색에서 입력해요.</p>
   {state.loading&&<p role="status">관심 조건을 불러오고 있어요.</p>}
   {state.error&&<p role="alert">{state.error.message}{state.error.status?" · HTTP "+state.error.status:""}</p>}
   {state.readError&&<p role="alert">{state.readError.message}</p>}
   {state.notice&&<p role="status">{state.notice}</p>}
   {state.lastSuccess&&<p role="status">저장 응답을 확인한 버전 {state.lastSuccess.version}</p>}
   {state.current&&<div role="group" aria-label="최신 서버 관심 조건"><p>저장 조건: 지역 {state.current.regions.length}개 · 품목 {state.current.cropCodes.length}개 · 작업군 {state.current.workGroupIds.length}개 · 버전 {state.current.version}</p>{values(state.current)}</div>}
   <div role="group" aria-label="작성 초안"><p>작성 초안</p>{values(draft)}</div>
   <button type="button" className="secondary" disabled={state.saving||state.loading} onClick={()=>{void actions.load();}}>최신 관심 조건과 비교</button>
   {!editing?<button ref={editButton} type="button" className="primary" disabled={state.saving} onClick={e=>{arm(e.currentTarget);onEdit();}}>맞춤 설정</button>:<form ref={form} aria-label="서버 관심 조건 편집" className="farm-profile-form" onSubmit={e=>{e.preventDefault();if(locked||state.loading||state.readError||state.needsComparison||confirmed!==signature||!validPreferences(draft)||!state.current)return;void save();}}>
    {options.loading&&<p role="status">지역·품목 선택지를 불러오고 있어요.</p>}
    {options.error&&<p role="alert">{options.error.message}<button type="button" className="secondary" onClick={options.retry}>선택지 다시 조회</button></p>}
    <fieldset disabled={locked||!state.current} className="farm-preference-fields"><legend>관심 조건</legend>
     <fieldset disabled={!options.data}><legend>근무지역</legend><div className="form-grid"><label>시·도<select value={province} onChange={e=>{setProvince(e.currentTarget.value);setDistrict("");}}><option value="">시·도 선택</option>{provinces.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label><label>시·군·구<select disabled={!province} value={district} onChange={e=>setDistrict(e.currentTarget.value)}><option value="">시·도 전체</option>{districts.filter(d=>d.provinceCode===province).map(d=><option key={d.code} value={d.code}>{d.name}</option>)}</select></label></div>
      <button type="button" className="secondary" disabled={!province} onClick={()=>{change({...draft,regions:[...draft.regions,district||province]});}}>지역 추가</button>
     </fieldset>
     <div className="farm-active-filters">{draft.regions.map(code=><button type="button" key={code} className="secondary" onClick={()=>change({...draft,regions:draft.regions.filter(c=>c!==code)})}>{regionName(code)} ×</button>)}</div>
     <fieldset disabled={!options.data}><legend>품목</legend><label>품목 찾기<input value={cropQuery} onChange={e=>setCropQuery(e.currentTarget.value)}/></label><label>품목 (여러 개 선택)<select multiple size={4} value={[...draft.cropCodes]} onChange={e=>change({...draft,cropCodes:[...e.currentTarget.selectedOptions].map(o=>o.value)})}>{[...(options.data?.crops??[]),...draft.cropCodes.filter(c=>!options.data?.crops.some(o=>o.code===c)).map(code=>({code,name:code}))].filter(c=>c.name.includes(cropQuery)||draft.cropCodes.includes(c.code)).map(c=><option key={c.code} value={c.code}>{c.name}</option>)}</select></label></fieldset>
     <label>작업군 (여러 개 선택)<select multiple size={4} value={[...draft.workGroupIds]} onChange={e=>change({...draft,workGroupIds:[...e.currentTarget.selectedOptions].map(o=>o.value)})}>{postingWorkGroups.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label>
     <button type="button" className="secondary" onClick={()=>change(emptyPreferences)}>조건 모두 지우기</button>
    </fieldset>
    <p className="fine">같은 항목은 하나라도 일치하면 되고, 다른 항목은 모두 맞아야 해요. 시·도 전체를 선택하면 하위 지역 선택을 합쳐요.</p>
    {error&&<p role="alert">{error}</p>}
    {state.needsComparison&&<p role="alert">최신 조회에 성공한 뒤 초안과 다시 비교해 주세요.</p>}
    <label><input type="checkbox" checked={confirmed===signature} disabled={locked||state.loading||!!state.readError||state.needsComparison||!state.current} onChange={e=>setConfirmed(e.currentTarget.checked?signature:null)}/>최신 조건과 작성 내용을 확인했어요.</label>
    <button type="submit" className="primary" disabled={locked||state.loading||!!state.readError||state.needsComparison||!state.current||confirmed!==signature||!validPreferences(draft)}>관심 조건 저장</button>
    <button type="button" className="secondary" onClick={e=>{epoch.current++;arm(e.currentTarget);actions.cancel();onClose();}}>입력창 닫기</button>
   </form>}
   {state.unresolved&&<><p role="alert">저장 결과가 미확정이에요. 최초 내용으로 확인하거나 최신 기록과 비교해 주세요.</p><button type="button" className="secondary" disabled={state.saving||state.loading} onClick={()=>{void save(true);}}>같은 내용으로 저장 결과 확인</button></>}
   {!state.unresolved&&state.lastSuccess&&state.request&&state.successRequest&&samePreferences(state.request,state.successRequest)&&state.request.expectedVersion===state.successRequest.expectedVersion&&<button type="button" className="secondary" disabled={state.saving||state.loading} onClick={()=>{void save(true);}}>저장 결과 다시 확인</button>}
  </>}
 </section>;
}
export function FarmMatchedJobs({actions,query,onSettings,onOpen,onCheckSession,favoriteIds,onToggleFavorite}:{actions:FarmPreferencesActions;query:FarmPostingListQuery;onSettings:()=>void;onOpen:(job:FarmJob)=>void;onCheckSession:()=>void;favoriteIds:readonly number[];onToggleFavorite:(job:FarmJob)=>void}){
 const {state}=actions;
 if(!actions.ready)return <div><p role="status">관심 조건의 로그인 상태를 확인한 뒤 맞춤 공고를 보여드려요.</p><button type="button" className="secondary" onClick={actions.sessionError?.sessionChanged?onCheckSession:actions.recheckSession}>관심 조건 로그인 상태 확인</button></div>;
 if(state.loading)return <p role="status">저장한 관심 조건을 확인하고 있어요.</p>;
 if(state.readError||!state.current)return <div role="alert"><p>{state.readError?.message??"관심 조건을 확인해 주세요."}</p><button type="button" className="secondary" onClick={()=>{void actions.load();}}>관심 조건 다시 조회</button></div>;
 return <section aria-label="서버 맞춤 일자리"><h3>맞춤 일자리</h3><button type="button" className="secondary" onClick={onSettings}>관심 조건 설정</button>
  {!hasPreferences(state.current)?<p className="farm-empty">지역·품목·작업군 중 관심 조건을 먼저 저장해 주세요.</p>:<>
   <p className="fine">저장한 관심 조건에 맞는 모집 중 공고예요.</p><FarmPostingQueryNotice query={query} onCheckSession={onCheckSession}/>
   {query.status==="success"&&!query.items.length&&<p className="farm-empty">저장한 조건에 맞는 모집 공고가 없어요.</p>}
   {query.items.map(posting=>{const job=postingCard(posting);return <FarmJobCard key={job.id} job={job} openDays={job.dates.length} onOpen={()=>onOpen(job)} favorite={favoriteIds.includes(job.id)} onFavoriteChange={()=>onToggleFavorite(job)}/>;})}
   <FarmPostingQueryPages query={query}/>
  </>}
 </section>;
}
