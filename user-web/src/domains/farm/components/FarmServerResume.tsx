import {confirmFarmDiscard,useFarmBackAction} from "../hooks/useFarmBackAction";
import {useEffect,useId,useLayoutEffect,useRef,useState} from "react";
import {emptyResume,validResume} from "../api/farmResumeApi";
import type {FarmResumeActions} from "../hooks/useFarmResume";
export default function FarmServerResume({actions,editing,onEdit,onClose}:{actions:FarmResumeActions;editing:boolean;onEdit:()=>void;onClose:()=>void}){
 const {state}=actions,root=useRef<HTMLElement|null>(null),restore=useRef<HTMLButtonElement|null>(null);
 const editButton=useRef<HTMLButtonElement|null>(null);
 const transition=useRef<{button:HTMLButtonElement;editing:boolean}|null>(null);
 const pendingCompletion=useRef<number|null>(null);
 const [confirmed,setConfirmed]=useState<string|null>(null);
 const [comparisonOpen,setComparisonOpen]=useState(false);
 const comparisonId=useId();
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
   if(actions.ready&&!root.current?.closest("[hidden]")&&document.visibilityState!=="hidden"&&pending.editing===editing&&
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
 function dismiss(){
  const dirty=!!state.draft&&JSON.stringify([draft.summary,draft.experience,draft.vehicleOwnership])!==JSON.stringify([state.current?.summary??"",state.current?.experience??"",state.current?.vehicleOwnership??null]);
  if(!locked&&!confirmFarmDiscard(dirty))return;
  if(!locked)actions.discardDraft();
  const button=document.activeElement instanceof HTMLButtonElement&&root.current?.contains(document.activeElement)?document.activeElement:null;
  submission.current++;restore.current=null;transition.current=button?{button,editing:false}:null;onClose();
 }
 useFarmBackAction(editing?dismiss:null);
 return <section ref={root} tabIndex={-1} className="farm-server-resume" aria-label="본인 이력서">
  {!actions.ready?<><p role="status">{actions.sessionError?.message??"로그인 상태를 확인하고 있어요."}</p><button type="button" className="secondary" onClick={actions.recheckSession}>이력서 로그인 상태 확인</button></>:<>
   {state.loading&&<p role="status">최신 이력서를 확인하고 있어요.</p>}
   {state.error&&<p role="alert">{state.error.message}{state.error.status?" · HTTP "+state.error.status:""}</p>}
   {state.readError&&<p role="alert">{state.readError.message}</p>}
   {state.notice&&<p role="status">{state.notice}</p>}
   <button type="button" className="farm-resume-toggle" aria-expanded={comparisonOpen} aria-controls={comparisonId} disabled={saving||state.loading} onClick={()=>{setComparisonOpen(!comparisonOpen);if(!comparisonOpen)void actions.load();}}>기존 이력서 확인하기<svg className="farm-resume-toggle-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
   {comparisonOpen&&!state.loading&&!state.readError&&state.current&&<section id={comparisonId} className="farm-resume-comparison" aria-label="저장된 이력서">
    <header><strong>저장된 이력서</strong><span>{state.current.registered?"버전 "+state.current.version:"미등록"}</span></header>
    {state.current.registered?<dl>
     <div><dt>자기소개</dt><dd>{state.current.summary||"아직 작성하지 않았어요."}</dd></div>
     <div><dt>농작업 경험</dt><dd>{state.current.experience||"아직 작성하지 않았어요."}</dd></div>
     <div><dt>차량 소유</dt><dd>{state.current.vehicleOwnership==="OWNED"?"있어요":state.current.vehicleOwnership==="NOT_OWNED"?"없어요":"선택하지 않았어요."}</dd></div>
    </dl>:<p className="farm-resume-comparison-empty">아직 저장한 이력서가 없어요.<br/>아래에서 나의 경험을 작성해 주세요.</p>}
   </section>}
   {!editing?<button ref={editButton} type="button" className="primary" onClick={event=>{
    submission.current++;restore.current=null;transition.current=document.activeElement===event.currentTarget?{button:event.currentTarget,editing:true}:null;onEdit();
   }} disabled={!state.current||saving}>이력서 수정</button>:<form className="farm-profile-form" aria-label="이력서·경력" onSubmit={event=>{
    event.preventDefault();if(locked||state.loading||state.needsComparison||state.readError||!state.current||confirmed!==signature)return;
    const button=document.activeElement instanceof HTMLButtonElement?document.activeElement:null;
    void saveAndClose(()=>actions.save(draft),button);
   }}>
    <fieldset disabled={locked||!state.current} className="farm-resume-fields" aria-label="이력서 입력">
     <label>자기소개<textarea name="summary" value={draft.summary} maxLength={800} onChange={e=>actions.remember({...draft,summary:e.currentTarget.value})}/></label>
     <label>농작업 경험<textarea name="experience" value={draft.experience} maxLength={800} onChange={e=>actions.remember({...draft,experience:e.currentTarget.value})}/></label>
     <fieldset className="farm-vehicle-ownership"><legend>차량 소유 여부</legend><div>{[["","미입력"],["OWNED","예"],["NOT_OWNED","아니오"]].map(([value,label])=><label key={value}>
      <input type="radio" name="vehicleOwnership" value={value} checked={(draft.vehicleOwnership??"")===value} onChange={()=>actions.remember({...draft,vehicleOwnership:value==="OWNED"?"OWNED":value==="NOT_OWNED"?"NOT_OWNED":null})}/>{label}</label>)}</div></fieldset>
    </fieldset>
    <label className="farm-resume-confirm"><input type="checkbox" checked={confirmed===signature} disabled={locked||state.loading||state.needsComparison||!!state.readError||!state.current} onChange={e=>setConfirmed(e.currentTarget.checked?signature:null)}/>최신 버전과 작성 내용을 확인했어요.</label>
    {state.needsComparison&&<p role="alert">최신 이력서 조회에 성공한 뒤 작성 내용과 다시 비교해 주세요.</p>}
    <button type="submit" className="primary" disabled={locked||state.loading||state.needsComparison||!!state.readError||!state.current||confirmed!==signature||!validResume(draft)}>{saving?"이력서 저장 확인 중…":"이력서 저장"}</button>
    <button type="button" className="secondary" onClick={event=>{
     void event;dismiss();
    }}>입력창 닫기</button>
   </form>}
   {state.unresolved&&<><p role="alert">저장 결과가 미확정이에요. 최초 내용으로 확인하거나 최신 기록과 비교해 주세요.</p><button type="button" className="secondary" disabled={saving||state.loading} onClick={e=>{void saveAndClose(()=>actions.retry(),document.activeElement===e.currentTarget?e.currentTarget:null);}}>같은 내용으로 저장 결과 확인</button></>}
  </>}
 </section>;
}
