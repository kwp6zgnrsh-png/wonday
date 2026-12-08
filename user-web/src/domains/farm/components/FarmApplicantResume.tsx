import {useCallback,useEffect,useState} from "react";
import {flushSync} from "react-dom";
import {getApplicantResume} from "../api/farmApplicantResumeApi";
import {useApplicantResource} from "../hooks/useFarmApplicants";
import type {FarmApplicantError} from "../api/farmApplicantApi";
export default function FarmApplicantResume({memberId,postingId,scheduleId,applicationId,workerId,onCheckSession,onSessionBlocked}:{memberId:number;postingId:number;scheduleId:number;applicationId:number;workerId:number;onCheckSession:()=>void;onSessionBlocked:(error:FarmApplicantError)=>void}){
 const read=useCallback((signal:AbortSignal)=>getApplicantResume(memberId,postingId,scheduleId,applicationId,workerId,signal),[memberId,postingId,scheduleId,applicationId,workerId]);
 const [opened,setOpened]=useState(false);
 // 이력서 본문만 닫고 부모 지원자 목록과 이미 전송한 변경 요청은 유지한다.
 useEffect(()=>{
  const hide=()=>flushSync(()=>setOpened(false));
  const visibility=()=>{if(document.visibilityState==="hidden")hide();};
  window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);document.addEventListener("visibilitychange",visibility);
  return()=>{window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);document.removeEventListener("visibilitychange",visibility);};
 },[]);
 const query=useApplicantResource(read,opened),resume=query.data;
 useEffect(()=>{if(query.error?.sessionChanged)onSessionBlocked(query.error);},[query.error,onSessionBlocked]);
 return <section className="farm-applicant-resume" aria-label="지원자 이력서"><h4>이력서·경력</h4>
  <button type="button" className="secondary" aria-expanded={opened} onClick={()=>setOpened(value=>!value)}>{opened?"이력서 닫기":"이력서 보기"}</button>
  {opened&&query.loading&&<p role="status">이력서를 확인하고 있어요.</p>}
  {opened&&query.error&&<><p role="alert">{query.error.message}</p><button type="button" className="secondary" onClick={query.error.sessionChanged?onCheckSession:query.refresh}>{query.error.sessionChanged?"로그인 상태 확인":"이력서 다시 조회"}</button></>}
  {opened&&resume&&(resume.registered?<><p className="fine">현재 등록된 이력서입니다. 지원 당시의 이력서 스냅샷은 아닙니다.</p><dl>
   <div><dt>자기소개</dt><dd>{resume.summary||"미입력"}</dd></div><div><dt>농작업 경력</dt><dd>{resume.experience||"미입력"}</dd></div>
   <div><dt>차량 보유 여부</dt><dd>{resume.vehicleOwnership==="OWNED"?"보유":resume.vehicleOwnership==="NOT_OWNED"?"미보유":"미입력"}</dd></div>
  </dl></>:<p>등록된 이력서가 없어요.</p>)}
 </section>;
}
