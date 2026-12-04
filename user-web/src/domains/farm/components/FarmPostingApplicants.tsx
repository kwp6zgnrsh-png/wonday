import {useState} from "react";
import {postingApplicantFilters} from "../api/farmPostingApplicantsApi";
import type {PostingApplicantDate,PostingApplicantFilter} from "../api/farmPostingApplicantsApi";
import {useFarmPostingApplicants} from "../hooks/useFarmPostingApplicants";
import {ApplicantError} from "./FarmApplicants";
export type PostingApplicantView={status:PostingApplicantFilter;limit:number;cursor:string|null};
const labels:Record<PostingApplicantFilter,string>={ALL:"전체",PENDING:"지원 대기",CONFIRMED:"근무 확정",NOT_SELECTED:"미선정",WITHDRAWN:"지원 취소",CANCELLED:"근무·모집 취소",EARLY_ENDED:"조기 종료",COMPLETED:"완료",UNKNOWN:"확인 필요"};
export default function FarmPostingApplicants({memberId,postingId,title,onBack,onOpen,onCheckSession,viewState,onViewStateChange}:{viewState?:PostingApplicantView;onViewStateChange?:(value:PostingApplicantView)=>void;memberId:number;postingId:number;title:string;onBack:()=>void;onOpen:(date:PostingApplicantDate)=>void;onCheckSession:()=>void}){
 const [fallback,setFallback]=useState<PostingApplicantView>({status:"ALL",limit:20,cursor:null});
 const {status,limit,cursor}=viewState??fallback;
 const update=(patch:Partial<PostingApplicantView>)=>{const next={...(viewState??fallback),...patch};if(onViewStateChange)onViewStateChange(next);else setFallback(next);};
 const query=useFarmPostingApplicants(memberId,postingId,status,limit,cursor);
 const reset=()=>{if(cursor===null)query.refresh();else update({cursor:null});};
 return <section className="farm-server-applicants" aria-label="공고별 지원자별 보기"><button type="button" className="text-button" onClick={onBack}>← 날짜별 모집 현황으로</button><h3>{title} · 지원자별 보기</h3>
  <p className="fine">공고 안에서 같은 사람은 한 번만 표시해요. 현재 회차만 묶고 과거 회차는 제외해요. 상태가 일치하는 날짜가 하나라도 있는 사람을 보여주며 그 사람의 현재 날짜는 모두 표시해요.</p>
  <div className="farm-segmented farm-applicant-filters" role="group" aria-label="지원자별 상태 필터">{postingApplicantFilters.map(value=><button key={value} type="button" aria-pressed={status===value} onClick={()=>{update({status:value,cursor:null});}}>{labels[value]}</button>)}</div>
  <label>조회 인원<select value={limit} onChange={e=>{update({limit:Number(e.currentTarget.value),cursor:null});}}>{[20,50,100].map(n=><option key={n} value={n}>{n}명</option>)}</select></label><button type="button" className="secondary" onClick={reset}>처음부터 새로 조회</button>
  {query.loading&&<p role="status">공고의 지원자를 사람별로 불러오고 있어요.</p>}
  {query.error&&<ApplicantError error={query.error} onCheckSession={onCheckSession} onRetry={query.error.code==="INVALID_CURSOR"?reset:query.refresh}/>}
  {query.data&&<><p className="fine">이번 페이지 {query.data.items.length}명 · 전체 인원 집계가 아니에요.</p>{!query.data.items.length&&<p role="status" className="farm-empty">조건에 맞는 지원자가 없어요.</p>}
   {query.data.items.map(person=><article key={person.workerId} className="farm-posting-applicant"><h4>{person.name||"이름 미등록"}</h4><p>{person.maskedPhone??(person.phoneState==="NOT_REGISTERED"?"연락처 미등록":"연락처 형식 확인 필요")} · 현재 회차 {person.dates.length}건</p><ul>{person.dates.map(date=><li key={date.applicationId}><button type="button" className="secondary" onClick={()=>onOpen(date)}>{date.workDate.replaceAll("-",".")} · {labels[date.workStatus]} · {date.applicationRound}회차 · 상세 보기</button></li>)}</ul></article>)}
   {query.data.hasMore&&<button type="button" className="secondary" onClick={()=>update({cursor:query.data!.nextCursor})}>다음 페이지</button>}
  </>}
  <p className="fine">확정 후에는 약정 근무일을 표시해요. 연락처·선정·취소·완료는 해당 날짜의 상세에서 한 사람씩 확인하고 처리해요.</p>
 </section>;
}
