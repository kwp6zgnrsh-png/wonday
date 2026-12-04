import {useEffect,useLayoutEffect,useRef,useState} from "react";
import {emptyResume,validResume} from "../api/farmResumeApi";
import type {FarmResumeActions} from "../hooks/useFarmResume";
export default function FarmServerResume({actions,editing,onEdit,onClose}:{actions:FarmResumeActions;editing:boolean;onEdit:()=>void;onClose:()=>void}){
 const {state}=actions,root=useRef<HTMLElement|null>(null),restore=useRef<HTMLButtonElement|null>(null);
 const editButton=useRef<HTMLButtonElement|null>(null);
 const transition=useRef<{button:HTMLButtonElement;editing:boolean}|null>(null);
 const pendingCompletion=useRef<number|null>(null);
 const [confirmed,setConfirmed]=useState<string|null>(null);
 const cancel=actions.cancel;
 const alive=useRef(true),submission=useRef(0),latest=useRef({ready:actions.ready,editing});
 useLayoutEffect(()=>{latest.current={ready:actions.ready,editing};},[actions.ready,editing]);
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;};},[]);
 useEffect(()=>()=>cancel(),[cancel]);
 useEffect(()=>{
  const clear=()=>{restore.current=null;transition.current=null;};
  const moved=(event:FocusEvent)=>{
   if(restore.current&&event.target!==restore.current)restore.current=null;
   if(transition.current&&event.target!==transition.current.button)transition.current=null;
  };
  const visibility=()=>{if(document.visibilityState==="hidden")clear();};
  document.addEventListener("focusin",moved);document.addEventListener("visibilitychange",visibility);
  window.addEventListener("blur",clear);window.addEventListener("pagehide",clear);
  return()=>{clear();document.removeEventListener("focusin",moved);document.removeEventListener("visibilitychange",visibility);window.removeEventListener("blur",clear);window.removeEventListener("pagehide",clear);};
 },[]);
 useLayoutEffect(()=>{
  const pending=transition.current;
  if(pending){
   transition.current=null;
   if(actions.ready&&document.visibilityState!=="hidden"&&pending.editing===editing&&
    (document.activeElement===pending.button||document.activeElement===document.body)){
    const target=editing?root.current?.querySelector<HTMLTextAreaElement>("textarea:not(:disabled)"):editButton.current;
    (target??root.current)?.focus({preventScroll:true});
   }
  }
  const button=restore.current;if(!button)return;
  if(!actions.ready||document.visibilityState==="hidden"||document.activeElement!==button&&document.activeElement!==document.body){restore.current=null;return;}
  if(!button.isConnected&&pendingCompletion.current!==submission.current){restore.current=null;root.current?.focus();}
 });
 // 일반 저장과 열린 편집기의 재확인 성공은 같은 수명·포커스 보호를 적용한다.
 async function saveAndClose(operation:()=>Promise<unknown>,button:HTMLButtonElement|null){
  const ticket=++submission.current,wasEditing=latest.current.editing;
  restore.current=button;pendingCompletion.current=ticket;
  const result=await operation();
  if(pendingCompletion.current===ticket)pendingCompletion.current=null;
  if(!alive.current||ticket!==submission.current||!latest.current.ready||document.visibilityState==="hidden")return;
  if(!wasEditing){
   // 성공 상태가 먼저 반영돼 호출 버튼이 사라진 경우, 완료 대기로 미뤘던 복원을 끝낸다.
   // 외부 포커스 이동·숨김·세션 차단으로 취소된 예약은 다시 만들지 않는다.
   if(!latest.current.editing&&button&&restore.current===button&&!button.isConnected&&
    (document.activeElement===button||document.activeElement===document.body)){
    restore.current=null;root.current?.focus({preventScroll:true});
   }
   return;
  }
  if(!result||!latest.current.editing)return;
  const restoreSaveFocus=button&&restore.current===button&&(document.activeElement===button||document.activeElement===document.body);
  restore.current=null;transition.current=restoreSaveFocus?{button,editing:false}:null;onClose();
 }
 const draft=state.draft??state.current??emptyResume;
 const signature=JSON.stringify([state.readRevision,state.current?.version,state.current?.updatedAt,draft]);
 const saving=state.saving,locked=saving||state.unresolved;
 return <section ref={root} tabIndex={-1} className="farm-server-resume" aria-label="본인 이력서">
  {!actions.ready?<><p role="status">{actions.sessionError?.message??"로그인 상태를 확인하고 있어요."}</p><button type="button" className="secondary" onClick={actions.recheckSession}>이력서 로그인 상태 확인</button></>:<>
   <p className="fine">본인만 조회·수정해요. 고용주에게 공개하거나 지원서에 첨부하지 않아요. 기존 브라우저 자료는 자동으로 가져오지 않아요.</p>
   {state.loading&&<p role="status">최신 이력서를 확인하고 있어요.</p>}
   {state.error&&<p role="alert">{state.error.message}{state.error.status?" · HTTP "+state.error.status:""}</p>}
   {state.readError&&<p role="alert">{state.readError.message}</p>}
   {state.notice&&<p role="status">{state.notice}</p>}
   {state.lastSuccess&&<p role="status">이전에 저장 응답을 확인한 버전 {state.lastSuccess.version} · {state.lastSuccess.updatedAt}</p>}
   <button type="button" className="secondary" disabled={saving||state.loading} onClick={()=>{void actions.load();}}>최신 이력서와 비교</button>
   {state.current&&<div className="farm-resume-current"><p>최신 서버 기록 · 버전 {state.current.version}{state.current.registered?"":" · 아직 저장한 이력서가 없어요."}</p>
    <p>자기소개: {state.current.summary||"미입력"}</p><p>농작업 경험: {state.current.experience||"미입력"}</p>
    <p>차량 소유 여부: {state.current.vehicleOwnership==="OWNED"?"예":state.current.vehicleOwnership==="NOT_OWNED"?"아니오":"미입력"}</p></div>}
   {!editing?<button ref={editButton} type="button" className="primary" onClick={event=>{
    submission.current++;restore.current=null;transition.current=document.activeElement===event.currentTarget?{button:event.currentTarget,editing:true}:null;onEdit();
   }} disabled={!state.current||saving}>이력서 수정</button>:<form className="farm-profile-form" aria-label="이력서·경력" onSubmit={event=>{
    event.preventDefault();if(locked||state.loading||state.needsComparison||state.readError||!state.current||confirmed!==signature)return;
    const button=document.activeElement instanceof HTMLButtonElement?document.activeElement:null;
    void saveAndClose(()=>actions.save(draft),button);
   }}>
    <fieldset disabled={locked||!state.current} className="farm-resume-fields"><legend>작성할 이력서</legend>
     <label>자기소개<textarea name="summary" value={draft.summary} maxLength={800} onChange={e=>actions.remember({...draft,summary:e.currentTarget.value})}/></label>
     <label>농작업 경험<textarea name="experience" value={draft.experience} maxLength={800} onChange={e=>actions.remember({...draft,experience:e.currentTarget.value})}/></label>
     <fieldset className="farm-vehicle-ownership"><legend>차량 소유 여부</legend><div>{[["","미입력"],["OWNED","예"],["NOT_OWNED","아니오"]].map(([value,label])=><label key={value}>
      <input type="radio" name="vehicleOwnership" value={value} checked={(draft.vehicleOwnership??"")===value} onChange={()=>actions.remember({...draft,vehicleOwnership:value==="OWNED"?"OWNED":value==="NOT_OWNED"?"NOT_OWNED":null})}/>{label}</label>)}</div></fieldset>
    </fieldset>
    <p className="fine">빈 내용도 저장할 수 있어요. 자기소개·경험은 각각 800자까지 입력할 수 있어요.</p>
    <label><input type="checkbox" checked={confirmed===signature} disabled={locked||state.loading||state.needsComparison||!!state.readError||!state.current} onChange={e=>setConfirmed(e.currentTarget.checked?signature:null)}/>최신 버전과 작성 내용을 확인했어요.</label>
    {state.needsComparison&&<p role="alert">최신 이력서 조회에 성공한 뒤 작성 내용과 다시 비교해 주세요.</p>}
    <button type="submit" className="primary" disabled={locked||state.loading||state.needsComparison||!!state.readError||!state.current||confirmed!==signature||!validResume(draft)}>{saving?"이력서 저장 확인 중…":"이력서 저장"}</button>
    <button type="button" className="secondary" onClick={event=>{
     submission.current++;restore.current=null;transition.current=document.activeElement===event.currentTarget?{button:event.currentTarget,editing:false}:null;actions.cancel();onClose();
    }}>입력창 닫기</button>
   </form>}
   {state.unresolved&&<><p role="alert">저장 결과가 미확정이에요. 최초 내용으로 확인하거나 최신 기록과 비교해 주세요.</p><button type="button" className="secondary" disabled={saving||state.loading} onClick={e=>{void saveAndClose(()=>actions.retry(),document.activeElement===e.currentTarget?e.currentTarget:null);}}>같은 내용으로 저장 결과 확인</button></>}
   {!state.unresolved&&state.lastSuccess&&state.successRequest&&state.request===state.successRequest&&<button type="button" className="secondary" disabled={saving||state.loading} onClick={()=>{void actions.retry();}}>저장 결과 다시 확인</button>}
  </>}
 </section>;
}
