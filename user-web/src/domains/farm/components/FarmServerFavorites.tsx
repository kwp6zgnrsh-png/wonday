import {useLayoutEffect,useRef} from "react";
import type {FarmFavorites} from "../hooks/useFarmFavorites";
import type {FarmJob} from "./FarmDiscovery";
import {FarmJobCard} from "./FarmDiscovery";
import {workGroupName} from "../model/farmJobPresentation";
export default function FarmServerFavorites({actions,onOpen,onBrowse}:{actions:FarmFavorites;onOpen:(job:FarmJob)=>void;onBrowse:()=>void}){
 const root=useRef<HTMLElement|null>(null),heading=useRef<HTMLHeadingElement|null>(null),restore=useRef(false);
 useLayoutEffect(()=>{
  if(restore.current&&document.activeElement===document.body)heading.current?.focus();
  restore.current=false;const element=root.current;
  return()=>{restore.current=!!element?.contains(document.activeElement);};
 },[actions.items]);
 if(!actions.ready)return <p role="status">로그인 상태를 확인한 뒤 찜 목록을 조회해 주세요.</p>;
 return <section ref={root} aria-label="서버 찜한 일자리">
  <h3 ref={heading} tabIndex={-1}>찜한 일자리</h3>
  <button type="button" className="secondary" disabled={actions.pageLoading||actions.busy} onClick={actions.refresh}>찜 목록 새로 조회</button>
  {actions.pageLoading&&<div role="status">찜 목록을 불러오고 있어요.</div>}
  {actions.pageError&&<div role="alert">{actions.pageError.message}<button type="button" className="secondary" onClick={actions.refresh}>찜 목록 다시 조회</button></div>}
  {!actions.pageLoading&&!actions.pageError&&!actions.items.length&&<div className="farm-empty"><p>찜한 일자리가 없어요.</p><button type="button" className="secondary" onClick={onBrowse}>일자리 둘러보기</button></div>}
  {actions.items.map(({state,posting:p})=>{
   const job:FarmJob={serverPosting:true,recruitmentLabel:({RECRUITING:"모집 중",PAUSED:"모집 일시중단",ENDED:"모집 마감",UNKNOWN:"모집 상태 확인 필요"})[p.recruitmentStatus],id:p.jobPostingId,title:p.title,place:p.workLocation,crop:p.cropName??p.cropCode,type:p.workTypeName??(p.workGroupId?workGroupName(p.workGroupId):p.workTypeCode??"작업 정보 확인"),workGroupId:p.workGroupId,wage:p.dailyWage,count:p.headcount,dates:p.recruitingWorkDates,start:"상세에서 확인",end:"",rest:"상세에서 확인",description:"",
    workplacePin:p.latitude!==null&&p.longitude!==null?{latitude:p.latitude,longitude:p.longitude}:undefined};
   return <FarmJobCard key={p.jobPostingId} job={job} openDays={p.recruitingWorkDates.length} favorite={actions.states[p.jobPostingId]?.favorite??state.favorite}
    onOpen={()=>onOpen(job)} onFavoriteChange={()=>{void actions.toggle(p.jobPostingId,false);}}/>;
  })}
  {actions.hasMore&&<button type="button" className="secondary" disabled={actions.pageLoading||actions.loadingMore} onClick={()=>{void actions.loadMore();}}>{actions.loadingMore?"불러오는 중…":"다음 찜한 일자리 불러오기"}</button>}
 </section>;
}
