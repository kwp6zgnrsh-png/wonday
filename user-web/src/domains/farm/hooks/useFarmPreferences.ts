import {useCallback,useEffect,useLayoutEffect,useMemo,useRef,useState} from "react";
import {flushSync} from "react-dom";
import {FarmAuthError} from "../api/farmAuthApi";
import {FarmPreferencesError,getPreferences,putPreferences,requirePreferencesWorker,samePreferences,validPreferences,preferencesFields} from "../api/farmPreferencesApi";
import type {PreferencesFields,PreferencesRequest,PreferencesView} from "../api/farmPreferencesApi";
type Entry={readRevision:number;current:PreferencesView|null;lastSuccess:PreferencesView|null;successRequest:PreferencesRequest|null;request:PreferencesRequest|null;draft:PreferencesFields|null;loading:boolean;saving:boolean;unresolved:boolean;needsComparison:boolean;error:FarmPreferencesError|null;readError:FarmPreferencesError|null;notice:string|null};
const empty=():Entry=>({readRevision:0,current:null,lastSuccess:null,successRequest:null,request:null,draft:null,loading:false,saving:false,unresolved:false,needsComparison:false,error:null,readError:null,notice:null});
const sameRequest=(a:PreferencesRequest|null,b:PreferencesRequest|null)=>!!a&&!!b&&a.expectedVersion===b.expectedVersion&&samePreferences(a,b);
export function useFarmPreferences(memberId:number|null,enabled:boolean){
 const owner=useMemo(()=>({memberId,enabled}),[memberId,enabled]),live=useRef<typeof owner|null>(null),verified=useRef(false);
 const ledger=useRef<Record<string,Entry>>({}),[records,setRecords]=useState<Record<string,Entry>>({});
 const task=useRef<{owner:typeof owner;write:boolean;sent:boolean;controller:AbortController}|null>(null),checking=useRef<AbortController|null>(null);
 const [view,setView]=useState<{owner:typeof owner;blocked:boolean;error:FarmPreferencesError|null}|null>(null),[revision,setRevision]=useState(0);
 const recheck=useRef<(()=>void)|null>(null),queued=useRef(false);
 const publish=useCallback((id:string,e:Entry)=>{ledger.current={...ledger.current,[id]:e};setRecords(ledger.current);},[]);
 const cancel=useCallback(()=>{
  const t=task.current;if(!t)return;task.current=null;t.controller.abort();const id=String(t.owner.memberId),e=ledger.current[id]??empty();
  const known=sameRequest(e.request,e.successRequest);
  publish(id,{...e,loading:false,saving:false,unresolved:!known&&(e.unresolved||t.write&&t.sent),
   error:t.write?new FarmPreferencesError(t.sent?"관심 조건이 저장됐을 수 있어요. 같은 내용으로 결과를 확인해 주세요.":"저장 전 확인이 중단됐어요.",null,null,false,t.sent,t.sent):e.error});
 },[publish]);
 const block=useCallback((error:FarmPreferencesError)=>{verified.current=false;checking.current?.abort();checking.current=null;cancel();setView({owner,blocked:true,error});},[owner,cancel]);
 useLayoutEffect(()=>{live.current=owner;return()=>{if(live.current===owner)live.current=null;};},[owner]);
 useEffect(()=>{
  if(!enabled||memberId===null){verified.current=false;return;}
  let active=true,away=false;
  const mask=()=>{verified.current=false;setView(old=>({owner,blocked:true,error:old?.owner===owner?old.error:null}));};
  // 창 이탈은 세션 확인만 폐기한다. 이미 진행 중인 PUT의 수명은 유지한다.
  const blur=()=>{away=true;checking.current?.abort();checking.current=null;mask();};
  const hide=()=>{away=true;checking.current?.abort();checking.current=null;cancel();flushSync(mask);};
  const show=()=>{
   if(away||document.visibilityState==="hidden"||checking.current)return;
   const c=new AbortController();checking.current=c;mask();const timer=setTimeout(()=>c.abort(),20000);
   void requirePreferencesWorker(memberId,c.signal).then(()=>{
    if(!active||c.signal.aborted||checking.current!==c||live.current!==owner)return;
    verified.current=true;setView({owner,blocked:false,error:null});setRevision(n=>n+1);
   }).catch(error=>{
    if(!active||checking.current!==c||live.current!==owner)return;
    const failure=error instanceof FarmPreferencesError?error:new FarmPreferencesError("로그인 상태를 확인하지 못했어요.",error instanceof FarmAuthError?error.status:null,null,error instanceof FarmAuthError&&[401,403].includes(error.status??0));
    if(failure.sessionChanged)cancel();verified.current=false;
    setView(old=>({owner,blocked:true,error:old?.owner===owner&&old.error?.sessionChanged?old.error:failure}));
   }).finally(()=>{clearTimeout(timer);if(checking.current===c)checking.current=null;});
  };
  const resume=()=>{away=false;show();};
  // 명시적인 확인 버튼은 focus 이벤트가 없어도 새 검증을 시작한다.
  recheck.current=resume;show();const visible=()=>{if(document.visibilityState==="hidden")hide();else resume();};
  window.addEventListener("blur",blur);window.addEventListener("focus",resume);window.addEventListener("pagehide",hide);window.addEventListener("pageshow",resume);document.addEventListener("visibilitychange",visible);
  return()=>{active=false;verified.current=false;checking.current?.abort();checking.current=null;cancel();queued.current=false;
   if(recheck.current===resume)recheck.current=null;
   window.removeEventListener("blur",blur);window.removeEventListener("focus",resume);window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",resume);document.removeEventListener("visibilitychange",visible);
  };
 },[owner,memberId,enabled,cancel]);
 const load=useCallback(async()=>{
  if(!enabled||memberId===null||!verified.current||document.visibilityState==="hidden")return null;
  if(task.current){if(task.current.write)queued.current=true;return null;}
  const id=String(memberId),t={owner,write:false,sent:false,controller:new AbortController()};task.current=t;
  publish(id,{...(ledger.current[id]??empty()),loading:true,readError:null});
  try{
   const current=await getPreferences(memberId,t.controller.signal);
   if(task.current!==t||t.controller.signal.aborted||live.current!==owner)return null;
   const latest=ledger.current[id]??empty(),r=latest.request;
   const reflected=!!(latest.unresolved&&r&&current.registered&&current.version>r.expectedVersion&&samePreferences(current,r));
   const moved=!!(latest.unresolved&&r&&current.version>r.expectedVersion);
   publish(id,{...latest,readRevision:latest.readRevision+1,current,loading:false,readError:null,needsComparison:false,unresolved:latest.unresolved&&!reflected&&!moved,
    notice:reflected?"현재 작성 내용의 반영을 확인했어요. 최초 저장 요청의 성공 여부와는 별도예요.":moved?"다른 저장으로 버전이 바뀌었어요. 최초 작성 내용과 최신 기록을 비교한 뒤 새로 확인해 주세요.":latest.notice});
   return current;
  }catch(error){
   if(task.current===t&&!t.controller.signal.aborted&&live.current===owner){const failure=error instanceof FarmPreferencesError?error:new FarmPreferencesError("최신 관심 조건을 확인하지 못했어요.");publish(id,{...(ledger.current[id]??empty()),loading:false,readError:failure});if(failure.sessionChanged){task.current=null;block(failure);}}
   return null;
  }finally{if(task.current===t)task.current=null;}
 },[enabled,memberId,owner,publish,block]);
 const ready=enabled&&memberId!==null&&view?.owner===owner&&!view.blocked;
 useEffect(()=>{let active=true;if(ready)void Promise.resolve().then(()=>{if(active)void load();});return()=>{active=false;};},[ready,revision,load]);
 async function save(draft:PreferencesFields,retry=false){
  if(!enabled||memberId===null||!verified.current||document.visibilityState==="hidden"||task.current)return null;
  const id=String(memberId),before=ledger.current[id]??empty();
  if(!retry&&(!before.current||before.unresolved||before.needsComparison||!validPreferences(draft)))return null;
  if(retry&&(!before.request||!before.unresolved&&!sameRequest(before.request,before.successRequest)))return null;
  const request=retry?before.request!:Object.freeze({...preferencesFields(draft),expectedVersion:before.current!.version});
  const t={owner,write:true,sent:false,controller:new AbortController()};task.current=t;
  publish(id,{...before,request,draft:retry?before.draft:{...preferencesFields(draft)},saving:true,error:null});
  try{
   const result=await putPreferences(memberId,request,t.controller.signal,()=>{t.sent=true;});
   if(task.current!==t||t.controller.signal.aborted||live.current!==owner)return null;
   const latest=ledger.current[id]??before;
   publish(id,{...latest,current:result,lastSuccess:result,successRequest:request,unresolved:false,needsComparison:false,saving:false,error:null,readError:null,
    draft:latest.draft&&samePreferences(latest.draft,request)?null:latest.draft,notice:null});return result;
  }catch(error){
   if(task.current===t&&!t.controller.signal.aborted&&live.current===owner){
    const failure=error instanceof FarmPreferencesError?error:new FarmPreferencesError("저장 결과를 확인하지 못했어요.",null,null,false,t.sent,t.sent);
    const latest=ledger.current[id]??before,known=sameRequest(latest.successRequest,request);
    const comparisonRequired=failure.requestSent&&failure.definiteRejection&&!failure.sessionChanged&&(failure.status===403||failure.status===409);
    // 일반 403은 이번 전송의 거절만 확정한다. 선행 미확정 요청까지 해제하지 않는다.
    const resolved=comparisonRequired&&failure.status===409;
    publish(id,{...latest,saving:false,error:failure,unresolved:!known&&!resolved&&(latest.unresolved||failure.outcomeUnknown),needsComparison:latest.needsComparison||comparisonRequired||failure.sessionChanged});
    if(failure.sessionChanged){task.current=null;block(failure);}
   }return null;
  }finally{if(task.current===t)task.current=null;if(queued.current){queued.current=false;setRevision(n=>n+1);}}
 }
 function remember(draft:PreferencesFields){if(memberId===null||!verified.current)return;const id=String(memberId),e=ledger.current[id]??empty();if(!e.saving&&!e.unresolved)publish(id,{...e,draft:{...preferencesFields(draft)}});}
 function discardDraft(){
  if(memberId===null||!verified.current)return false;
  const id=String(memberId),e=ledger.current[id];if(e?.saving||e?.unresolved)return false;
  if(e)publish(id,{...e,draft:null});return true;
 }
 return {ready,state:ready?records[String(memberId)]??empty():empty(),sessionError:view?.owner===owner?view.error:null,load,save,remember,cancel,discardDraft,blockSession:block,
  recheckSession:useCallback(()=>recheck.current?.(),[]),retry:()=>{const e=ledger.current[String(memberId)];return e?.request?save(e.request,true):Promise.resolve(null);}};
}
export type FarmPreferencesActions=ReturnType<typeof useFarmPreferences>;
