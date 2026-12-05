import {useEffect,useLayoutEffect,useRef} from "react";
import type {FarmFavorites} from "../hooks/useFarmFavorites";
export default function FarmFavoriteNotice({actions,titles={},hideChecking=false}:{actions:FarmFavorites;titles?:Record<number,string>;hideChecking?:boolean}){
 const root=useRef<HTMLElement|null>(null);
 const restore=useRef<{button:HTMLButtonElement;screen:HTMLElement|null;scope:Element|null;postingId:number}|null>(null);
 useEffect(()=>{
  const clear=()=>{restore.current=null;};
  const focus=(event:FocusEvent)=>{if(restore.current&&event.target!==restore.current.button)clear();};
  const visibility=()=>{if(document.visibilityState==="hidden")clear();};
  document.addEventListener("focusin",focus);document.addEventListener("visibilitychange",visibility);
  window.addEventListener("blur",clear);window.addEventListener("pagehide",clear);
  return()=>{clear();document.removeEventListener("focusin",focus);document.removeEventListener("visibilitychange",visibility);window.removeEventListener("blur",clear);window.removeEventListener("pagehide",clear);};
 },[]);
 useLayoutEffect(()=>{
  const pending=restore.current;if(!pending)return;
  if(!actions.ready||document.visibilityState==="hidden"||pending.screen&&!pending.screen.isConnected||pending.scope&&!pending.scope.isConnected||
    document.activeElement!==pending.button&&document.activeElement!==document.body){restore.current=null;return;}
  if(pending.button.isConnected)return;
  restore.current=null;
  const section=root.current?.querySelector<HTMLElement>('[data-favorite-notice="'+pending.postingId+'"]');
  const heading=pending.screen?.querySelector<HTMLElement>('[aria-label="서버 찜한 일자리"] h3')
   ??pending.screen?.querySelector<HTMLElement>("#farm-home-heading, #farm-list-title")
   ??pending.scope?.querySelector<HTMLElement>("#farm-profile-title")
   ??pending.screen?.querySelector<HTMLElement>("h2");
  const target=section?.querySelector<HTMLButtonElement>("button:not(:disabled)")??section??heading??pending.screen;
  if(target?.isConnected){if(!target.matches("button, a[href], input, select, textarea, [tabindex]"))target.setAttribute("tabindex","-1");target.focus();}
 });
 if(!actions.ready){
  if(actions.sessionAway)return hideChecking?null:<p className="farm-favorite-session-status" role="status">창으로 돌아오면 찜 상태를 자동 확인해요.</p>;
  if(!actions.sessionError)return hideChecking?null:<p className="farm-favorite-session-status" role="status">찜 상태를 확인하고 있어요.</p>;
  return <aside className="farm-query-notice" aria-label="찜 처리 안내"><div role={actions.sessionChecking?"status":"alert"}>{actions.sessionChecking?"찜 상태를 확인하고 있어요.":actions.sessionError.message}</div><button type="button" className="secondary" aria-disabled={actions.sessionChecking||undefined} onClick={()=>{if(!actions.sessionChecking)actions.recheckSession();}}>찜 로그인 상태 확인</button></aside>;
 }
 const error=actions.countError??actions.statusError;
 const entries=Object.values(actions.entries).filter(e=>e.unresolved||e.error||e.phase==="submitting");
 if(!error&&!entries.length)return null;
 return <aside ref={root} className="farm-query-notice" aria-label="찜 처리 안내">
  {error&&<div role="alert">{error.message}<button type="button" className="secondary" onClick={actions.refresh}>찜 상태 다시 조회</button></div>}
  {entries.map(e=><section key={e.request.jobPostingId} data-favorite-notice={e.request.jobPostingId} tabIndex={-1}>
   <p>{titles[e.request.jobPostingId] ?? "공고 번호 " + e.request.jobPostingId} · {e.request.favorite?"찜 등록":"찜 해제"}</p>
   {e.phase==="submitting"&&<div role="status">찜 처리 결과를 확인하고 있어요.</div>}
   {e.lastSuccess&&<p>이전에 확인한 결과: {e.lastSuccess.favorite?"찜 등록":"찜 해제"}</p>}
   {e.error&&<div role="alert">{e.error.message}</div>}
   {e.unresolved&&<><p>이번 요청의 결과가 미확정이에요. 새 변경은 잠겨 있어요.</p><button type="button" className="secondary" disabled={actions.busy} onClick={event=>{
    const button=event.currentTarget,scope=button.closest(".farm-ui");
    const screen=button.closest<HTMLElement>(".farm-screen");
    restore.current=document.activeElement===button?{button,screen,scope,postingId:e.request.jobPostingId}:null;
    void actions.retry(e.request.jobPostingId);
   }}>같은 요청으로 찜 결과 확인</button></>}
   {!e.unresolved&&e.error&&<button type="button" className="secondary" disabled={actions.busy} onClick={actions.refresh}>최신 찜 상태 확인</button>}
  </section>)}
 </aside>;
}
