import {confirmFarmDiscard,useFarmBackAction} from "../hooks/useFarmBackAction";
import FarmIcon from "./FarmIcon";
import {groupFarmCrops} from "../model/farmCropGroups";
import {useEffect,useId,useLayoutEffect,useRef,useState} from "react";
import {FarmPreferencesError,emptyPreferences,hasPreferences,validPreferences} from "../api/farmPreferencesApi";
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
 const [comparisonOpen,setComparisonOpen]=useState(false);
 const comparisonId=useId();
 const options=useFarmSearchOptions(memberId,actions.ready&&editing),{state}=actions;
 const [activeCropGroup,setActiveCropGroup]=useState(""),[selectedGroup,setSelectedGroup]=useState("");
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
  if(actions.ready&&!root.current?.closest("[hidden]")&&document.visibilityState!=="hidden"&&(document.activeElement===button||document.activeElement===document.body))
   (editing?form.current?.querySelector<HTMLElement>("select:not(:disabled),input:not(:disabled)")??root.current:editButton.current)?.focus({preventScroll:true});
 },[editing,actions.ready,actions.sessionError?.sessionChanged,hasCurrent,state.loading]);
 // 첫 진입은 세션·저장 조건·선택지가 모두 반영된 뒤 제목에 맞춘다.
 useLayoutEffect(()=>{
  if(!editing||!actions.ready||!hasCurrent||state.loading||options.loading)return;
  const frame=requestAnimationFrame(()=>{
   const section=root.current?.closest<HTMLElement>('[data-profile-editor="preferences"]');
   const screen=section?.closest<HTMLElement>(".farm-screen");
   if(!section||!screen)return;
   screen.scrollTo({top:screen.scrollTop+section.getBoundingClientRect().top-screen.getBoundingClientRect().top-12,behavior:"instant"});
  });
  return()=>cancelAnimationFrame(frame);
 },[editing,actions.ready,hasCurrent,state.loading,options.loading]);
 const draft=state.draft??state.current??emptyPreferences,signature=JSON.stringify([state.readRevision,state.current?.version,draft]);
 const locked=state.saving||state.unresolved,blocked=!actions.ready||options.error?.sessionChanged;
 function dismiss(){
  const fields=(value:PreferencesFields)=>JSON.stringify([value.regions,value.cropCodes,value.workGroupIds]);
  if(!locked&&!confirmFarmDiscard(!!state.draft&&fields(draft)!==fields(state.current??emptyPreferences)))return;
  if(!locked)actions.discardDraft();
  const button=document.activeElement instanceof HTMLButtonElement&&root.current?.contains(document.activeElement)?document.activeElement:null;
  epoch.current++;pendingFocus.current=button;onClose();
 }
 useFarmBackAction(editing?dismiss:null);
 const districts=options.data?.districts??[],provinces=[...new Map(districts.map(d=>[d.provinceCode,d.provinceName])).entries()];
 const regionName=(code:string)=>code.length===2?(provinces.find(([id])=>id===code)?.[1]??code)+" 전체":districts.find(d=>d.code===code)?.name??code;
 const cropGroups=groupFarmCrops(options.data?.crops??[]).filter(group=>group.label.includes(cropQuery)||group.items.some(c=>c.name.includes(cropQuery)));
 const cropGroup=cropGroups.find(group=>group.key===activeCropGroup)??cropGroups[0];
 const cropName=(code:string)=>options.data?.crops.find(c=>c.code===code)?.name??code;
 const groupName=(code:string)=>postingWorkGroups.find(([id])=>id===code)?.[1]??code;
 const values=(value:PreferencesFields)=><dl>
  <div><dt>지역</dt><dd>{value.regions.map(regionName).join(", ")||"미선택"}</dd></div>
  <div><dt>품목</dt><dd>{value.cropCodes.map(cropName).join(", ")||"미선택"}</dd></div>
  <div><dt>작업군</dt><dd>{value.workGroupIds.map(groupName).join(", ")||"미선택"}</dd></div>
 </dl>;
 function change(value:PreferencesFields){try{const normalized=normalizeServerSearch({...emptyServerSearch,...value});actions.remember({regions:normalized.regions,cropCodes:normalized.cropCodes,workGroupIds:normalized.workGroupIds});setError("");}catch(e){setError(e instanceof Error?e.message:"관심 조건을 확인해 주세요.");}}
 const arm=(button:HTMLButtonElement)=>{pendingFocus.current=document.activeElement===button?button:null;};
 async function save(retry=false){const ticket=epoch.current;const result=await (retry?actions.retry():actions.save(draft));if(result&&ticket===epoch.current&&latest.current.ready&&latest.current.editing)onSaved();}
 if(!editing)return <section ref={root} tabIndex={-1} className="farm-server-preferences" aria-label="서버 관심 조건"><p className="fine">지역·품목·작업군을 저장해 맞춤 일자리를 찾아요.</p>{actions.ready&&state.unresolved&&<p role="alert">관심 조건 저장 결과가 미확정이에요. 맞춤 설정에서 같은 내용으로 결과를 확인해 주세요.</p>}{actions.ready&&state.needsComparison&&<p role="alert">맞춤 설정에서 최신 조건과 초안을 다시 비교해 주세요.</p>}<button ref={editButton} type="button" className="primary" onClick={e=>{arm(e.currentTarget);onEdit();}}>맞춤 설정</button></section>;
 return <section ref={root} tabIndex={-1} className="farm-server-preferences" aria-label="서버 관심 조건">
  {blocked?<><p role="status">{actions.sessionError?.message??"관심 조건의 로그인 상태를 확인하고 있어요."}</p><button type="button" className="secondary" onClick={actions.sessionError?.sessionChanged?onCheckSession:actions.recheckSession}>관심 조건 로그인 상태 확인</button></>:<>
   {state.loading&&<p role="status">관심 조건을 불러오고 있어요.</p>}
   {state.error&&<p role="alert">{state.error.message}{state.error.status?" · HTTP "+state.error.status:""}</p>}
   {state.readError&&<p role="alert">{state.readError.message}</p>}
   {state.notice&&<p role="status">{state.notice}</p>}
   {state.lastSuccess&&<p role="status">저장 응답을 확인한 버전 {state.lastSuccess.version}</p>}
   <button type="button" className="farm-resume-toggle" aria-expanded={comparisonOpen} aria-controls={comparisonId} disabled={state.saving||state.loading} onClick={()=>{setComparisonOpen(!comparisonOpen);if(!comparisonOpen)void actions.load();}}>기존 맞춤 설정 확인하기<svg className="farm-resume-toggle-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
   {comparisonOpen&&!state.loading&&!state.readError&&<div id={comparisonId} className="farm-preferences-comparison">
    {state.current&&<section className="farm-resume-comparison" aria-label="최신 서버 관심 조건"><header><strong>저장된 관심 조건</strong><span>버전 {state.current.version}</span></header>{values(state.current)}</section>}
    <section className="farm-resume-comparison" aria-label="작성 초안"><header><strong>작성 중인 조건</strong></header>{values(draft)}</section>
   </div>}
   {!editing?<button ref={editButton} type="button" className="primary" disabled={state.saving} onClick={e=>{arm(e.currentTarget);onEdit();}}>맞춤 설정</button>:<form ref={form} aria-label="서버 관심 조건 편집" className="farm-profile-form" onSubmit={e=>{e.preventDefault();if(locked||state.loading||state.readError||state.needsComparison||confirmed!==signature||!validPreferences(draft)||!state.current)return;void save();}}>
    {options.loading&&<p role="status">지역·품목 선택지를 불러오고 있어요.</p>}
    {options.error&&<p role="alert">{options.error.message}<button type="button" className="secondary" onClick={options.retry}>선택지 다시 조회</button></p>}
    <fieldset disabled={locked||!state.current} className="farm-preference-fields" aria-label="관심 조건">
     <fieldset><legend>근무지역<button type="button" className="farm-preference-reset" disabled={!draft.regions.length} onClick={()=>{change({...draft,regions:[]});setProvince("");setDistrict("");}}>초기화</button></legend><div className="form-grid"><label>시·도<select disabled={!options.data} value={province} onChange={e=>{setProvince(e.currentTarget.value);setDistrict("");}}><option value="">시·도 선택</option>{provinces.map(([code,name])=><option key={code} value={code}>{name}</option>)}</select></label><label>시·군·구<select disabled={!options.data||!province} value={district} onChange={e=>setDistrict(e.currentTarget.value)}><option value="">시·도 전체</option>{districts.filter(d=>d.provinceCode===province).map(d=><option key={d.code} value={d.code}>{d.name}</option>)}</select></label></div>
      <div className="farm-active-filters farm-preference-region-tags">{draft.regions.map(code=><button type="button" key={code} title={regionName(code)+" 삭제"} aria-label={regionName(code)+" 삭제"} className="secondary" onClick={()=>change({...draft,regions:draft.regions.filter(c=>c!==code)})}>{regionName(code)} ×</button>)}</div>
      <button type="button" className="secondary" disabled={!options.data||!province} onClick={()=>{change({...draft,regions:[...draft.regions,district||province]});}}>지역 추가</button>
     </fieldset>
     <fieldset disabled={!options.data}><legend>품목<button type="button" className="farm-preference-reset" disabled={!draft.cropCodes.length} onClick={()=>{change({...draft,cropCodes:[]});setCropQuery("");}}>초기화</button></legend>
      <label>품목 찾기<input placeholder="감자, 사과 등 품목 검색" value={cropQuery} onChange={e=>{setCropQuery(e.currentTarget.value);setActiveCropGroup("");}}/></label>
      <div className="farm-crop-picker">
       <div className="farm-crop-families" role="group" aria-label="대표 품목">{cropGroups.map(group=><button type="button" key={group.key} aria-pressed={cropGroup?.key===group.key} onClick={()=>setActiveCropGroup(group.key)}>{group.label}<span>{group.items.filter(c=>draft.cropCodes.includes(c.code)).length||""}</span></button>)}</div>
       <div className="farm-crop-details">
        {cropGroup?<><div className="farm-crop-details-heading"><strong>{cropGroup.label}</strong></div>
        <div className="farm-crop-detail-options" role="group" aria-label={cropGroup.label+" 세부 품목"}>
         <label className="farm-crop-select-all"><input type="checkbox" checked={cropGroup.items.every(c=>draft.cropCodes.includes(c.code))} onChange={e=>{
          const familyCodes=new Set(cropGroup.items.map(c=>c.code));
          const codes=e.currentTarget.checked?[...new Set([...draft.cropCodes,...familyCodes])]:draft.cropCodes.filter(code=>!familyCodes.has(code));
          if(codes.length>100){setError("품목은 최대 100개까지 선택할 수 있어요.");return;}
          change({...draft,cropCodes:codes});
         }}/><span>전체 선택</span></label>
         {cropGroup.items.map(crop=><label key={crop.code}><input type="checkbox" checked={draft.cropCodes.includes(crop.code)} onChange={e=>change({...draft,cropCodes:e.currentTarget.checked?[...draft.cropCodes,crop.code]:draft.cropCodes.filter(code=>code!==crop.code)})}/><span>{crop.name}</span></label>)}</div></>:<p className="farm-crop-no-results">검색 결과가 없어요.</p>}
       </div>
      </div>
      <div className="farm-active-filters farm-preference-region-tags">{draft.cropCodes.map(code=><button type="button" key={code} className="secondary" title={cropName(code)+" 삭제"} aria-label={cropName(code)+" 삭제"} onClick={()=>change({...draft,cropCodes:draft.cropCodes.filter(c=>c!==code)})}>{cropName(code)} ×</button>)}</div>
     </fieldset>
     <fieldset><legend>작업군<button type="button" className="farm-preference-reset" disabled={!draft.workGroupIds.length} onClick={()=>{change({...draft,workGroupIds:[]});setSelectedGroup("");}}>초기화</button></legend>
      <label>작업군 선택<select value={selectedGroup} onChange={e=>setSelectedGroup(e.currentTarget.value)}><option value="">작업군 선택</option>{postingWorkGroups.map(([code,name])=><option key={code} value={code} disabled={draft.workGroupIds.includes(code)}>{name}{draft.workGroupIds.includes(code)?" · 선택됨":""}</option>)}</select></label>
      <div className="farm-active-filters farm-preference-region-tags">{draft.workGroupIds.map(code=><button type="button" key={code} className="secondary" title={groupName(code)+" 삭제"} aria-label={groupName(code)+" 삭제"} onClick={()=>change({...draft,workGroupIds:draft.workGroupIds.filter(c=>c!==code)})}>{groupName(code)} ×</button>)}</div>
      <button type="button" className="secondary" disabled={!selectedGroup||draft.workGroupIds.includes(selectedGroup)} onClick={()=>{change({...draft,workGroupIds:[...draft.workGroupIds,selectedGroup]});setSelectedGroup("");}}>작업군 추가</button>
     </fieldset>
    </fieldset>
    {error&&<p role="alert">{error}</p>}
    {state.needsComparison&&<p role="alert">최신 조회에 성공한 뒤 초안과 다시 비교해 주세요.</p>}
    <label className="farm-preferences-confirm"><input type="checkbox" checked={confirmed===signature} disabled={locked||state.loading||!!state.readError||state.needsComparison||!state.current} onChange={e=>setConfirmed(e.currentTarget.checked?signature:null)}/>최신 조건과 작성 내용을 확인했어요.</label>
    <button type="submit" className="primary" disabled={locked||state.loading||!!state.readError||state.needsComparison||!state.current||confirmed!==signature||!validPreferences(draft)}>관심 조건 저장</button>
    <button type="button" className="secondary" onClick={dismiss}>입력창 닫기</button>
   </form>}
   {state.unresolved&&<><p role="alert">저장 결과가 미확정이에요. 최초 내용으로 확인하거나 최신 기록과 비교해 주세요.</p><button type="button" className="secondary" disabled={state.saving||state.loading} onClick={()=>{void save(true);}}>같은 내용으로 저장 결과 확인</button></>}
  </>}
 </section>;
}
export function FarmMatchedJobs({actions,query,onSettings,onOpen,onCheckSession,favoriteIds,onToggleFavorite}:{actions:FarmPreferencesActions;query:FarmPostingListQuery;onSettings:()=>void;onOpen:(job:FarmJob)=>void;onCheckSession:()=>void;favoriteIds:readonly number[];onToggleFavorite:(job:FarmJob)=>void}){
 const {state}=actions;
 if(!actions.ready&&!actions.sessionError)return null;
 if(!actions.ready)return <div><p role="status">관심 조건의 로그인 상태를 확인한 뒤 맞춤 공고를 보여드려요.</p><button type="button" className="secondary" onClick={actions.sessionError?.sessionChanged?onCheckSession:actions.recheckSession}>관심 조건 로그인 상태 확인</button></div>;
 if(state.loading)return <p role="status">저장한 관심 조건을 확인하고 있어요.</p>;
 if(state.readError||!state.current)return <div role="alert"><p>{state.readError?.message??"관심 조건을 확인해 주세요."}</p><button type="button" className="secondary" onClick={()=>{void actions.load();}}>관심 조건 다시 조회</button></div>;
 return <section aria-label="서버 맞춤 일자리"><div className="farm-matched-toolbar"><h3 className="farm-matched-heading">맞춤 일자리<span className="farm-matched-count" role="status" aria-label="조회한 맞춤 공고 수">{hasPreferences(state.current)&&query.status === "success" ? `${query.items.length}${query.hasNext ? "+" : ""}건` : "—건"}</span></h3><button type="button" className="farm-matched-refresh" aria-label="맞춤 일자리 새로고침" title="새로고침" disabled={!hasPreferences(state.current)||query.status==="loading"||query.loadingMore} onClick={query.refresh}><FarmIcon name="refresh" /></button></div><button type="button" className="secondary" onClick={onSettings}>관심 조건 설정</button>
  {!hasPreferences(state.current)?<p className="farm-empty">지역·품목·작업군 중 관심 조건을 먼저 저장해 주세요.</p>:<>
   <FarmPostingQueryNotice query={query} onCheckSession={onCheckSession}/>
   {query.status==="success"&&!query.items.length&&<p className="farm-empty">저장한 조건에 맞는 모집 공고가 없어요.</p>}
   {query.items.map(posting=>{const job=postingCard(posting);return <FarmJobCard key={job.id} job={job} openDays={job.dates.length} onOpen={()=>onOpen(job)} favorite={favoriteIds.includes(job.id)} onFavoriteChange={()=>onToggleFavorite(job)}/>;})}
   <FarmPostingQueryPages query={query} hideRefresh/>
  </>}
 </section>;
}
