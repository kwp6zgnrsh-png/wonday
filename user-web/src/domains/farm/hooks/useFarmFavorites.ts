import {useCallback,useEffect,useLayoutEffect,useMemo,useRef,useState} from "react";
import {FarmAuthError} from "../api/farmAuthApi";
import {changeFavorite,favoriteRequest,FarmFavoriteError,getFavoriteCount,getFavoritePage,getFavoriteStates,requireFavoriteWorker} from "../api/farmFavoriteApi";
import type {FavoriteItem,FavoriteRequest,FavoriteState} from "../api/farmFavoriteApi";
type Entry={request:FavoriteRequest;unresolved:boolean;phase:"submitting"|"success"|"rejected"|"uncertain";lastSuccess:FavoriteState|null;successKey:string|null;error:FarmFavoriteError|null};
type Task={key:string;entry:Entry;controller:AbortController;sent:boolean};
export function useFarmFavorites(memberId:number|null,postingIds:readonly number[],listEnabled:boolean,location:string){
 const owner=useMemo(()=>({memberId}),[memberId]),[generation,setGeneration]=useState(0);
 const revision=JSON.stringify([generation,location]);
 const [cache,setCache]=useState<Record<string,FavoriteState>>({}),cacheRef=useRef<Record<string,FavoriteState>>({});
 const [entries,setEntries]=useState<Record<string,Entry>>({}),ledger=useRef<Record<string,Entry>>({});
 const pending=useRef<Task|null>(null),live=useRef<typeof owner|null>(null),hidden=useRef(false),checking=useRef<AbortController|null>(null);
 const [view,setView]=useState<{owner:typeof owner;blocked:boolean;checking:boolean;away:boolean;error:FarmFavoriteError|null}|null>(null);
 const [summary,setSummary]=useState<{owner:typeof owner;revision:string;count:number|null;error:FarmFavoriteError|null}|null>(null);
 const [statusQuery,setStatusQuery]=useState<{owner:typeof owner;ids:string;revision:string;error:FarmFavoriteError|null}|null>(null);
 const [page,setPage]=useState<{owner:typeof owner;revision:string;items:FavoriteItem[];cursor:string|null;more:boolean;loadingMore:boolean;error:FarmFavoriteError|null}|null>(null);
 const moreTask=useRef<AbortController|null>(null),checkRef=useRef<(()=>void)|null>(null);
 const ready=memberId!==null&&(view?.owner!==owner||!view.blocked);
 const refresh=useCallback(()=>setGeneration(n=>n+1),[]);
 const publish=useCallback((key:string,e:Entry)=>{ledger.current={...ledger.current,[key]:e};setEntries(ledger.current);},[]);
 const absorb=useCallback((member:number,rows:readonly FavoriteState[])=>{
  const next={...cacheRef.current};for(const row of rows){const key=member+":"+row.jobPostingId;if(!next[key]||row.version>=next[key].version)next[key]=row;}
  cacheRef.current=next;setCache(next);
 },[]);
 const cancel=useCallback(()=>{
  const task=pending.current;if(!task)return;pending.current=null;task.controller.abort();
  const known=!!task.entry.lastSuccess&&task.entry.successKey===task.entry.request.requestKey;
  const unresolved=!known&&(task.entry.unresolved||task.sent);
  publish(task.key,{...task.entry,unresolved,phase:known?"success":unresolved?"uncertain":"rejected",
   error:new FarmFavoriteError(task.sent?"찜 처리됐을 수 있어요. 같은 요청으로 결과를 확인해 주세요.":"찜 요청 전처리가 중단됐어요.",null,null,unresolved,false,task.sent)});
 },[publish]);
 const block=useCallback((error:FarmFavoriteError)=>{
  hidden.current=true;checking.current?.abort();checking.current=null;cancel();setView({owner,blocked:true,checking:false,away:false,error});
 },[owner,cancel]);
 useLayoutEffect(()=>{live.current=owner;return()=>{if(live.current===owner)live.current=null;};},[owner]);
 useEffect(()=>{
  let active=true;hidden.current=document.visibilityState==="hidden";
  const mask=()=>{hidden.current=true;checking.current?.abort();checking.current=null;setView(v=>({owner,blocked:true,checking:false,away:true,error:v?.owner===owner&&v.error?.sessionChanged?v.error:null}));};
  const hide=()=>{hidden.current=true;checking.current?.abort();checking.current=null;cancel();moreTask.current?.abort();mask();};
  const show=()=>{
   if(owner.memberId===null||document.visibilityState==="hidden"||checking.current)return;
   const c=new AbortController();checking.current=c;
   // 실제 실패 뒤 명시적 재확인에서는 복구 버튼을 유지해 키보드 초점을 보존한다.
   setView(v=>({owner,blocked:true,checking:true,away:false,error:v?.owner===owner?v.error:null}));
   const timer=setTimeout(()=>c.abort(),20000);
   void requireFavoriteWorker(owner.memberId,c.signal).then(()=>{
    if(!active||live.current!==owner||c.signal.aborted||checking.current!==c)return;
    hidden.current=false;setView({owner,blocked:false,checking:false,away:false,error:null});refresh();
   }).catch(e=>{
    if(!active||live.current!==owner||checking.current!==c)return;
    const failure=e instanceof FarmFavoriteError?e:new FarmFavoriteError("로그인 상태를 확인하지 못했어요.",e instanceof FarmAuthError?e.status:null,null,false,e instanceof FarmAuthError&&[401,403].includes(e.status??0));
    hidden.current=true;if(failure.sessionChanged)cancel();
    setView(v=>({owner,blocked:true,checking:false,away:false,error:v?.owner===owner&&v.error?.sessionChanged?v.error:failure}));
   }).finally(()=>{clearTimeout(timer);if(checking.current===c)checking.current=null;});
  };
  checkRef.current=show;const visibility=()=>{if(document.visibilityState==="hidden")hide();else show();};
  window.addEventListener("blur",mask);window.addEventListener("focus",show);window.addEventListener("pagehide",hide);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visibility);
  return()=>{active=false;checking.current?.abort();checking.current=null;cancel();moreTask.current?.abort();if(checkRef.current===show)checkRef.current=null;
   window.removeEventListener("blur",mask);window.removeEventListener("focus",show);window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visibility);};
 },[owner,cancel,refresh]);
 // 실제 화면 이탈만 요청을 정리한다. 카드 조회·페이지 추가와는 구분한다.
 useEffect(()=>()=>cancel(),[location,cancel]);
 const prefix=memberId+":";
 const ids=[...new Set([...postingIds,...Object.entries(entries).filter(([k])=>k.startsWith(prefix)).map(([,e])=>e.request.jobPostingId)])].filter(n=>Number.isSafeInteger(n)&&n>0).sort((a,b)=>a-b).join(",");
 const fail=useCallback((e:unknown)=>e instanceof FarmFavoriteError?e:new FarmFavoriteError("찜 정보를 조회하지 못했어요."),[]);
 useEffect(()=>{
  if(!ready||memberId===null)return;const c=new AbortController();
  void getFavoriteCount(memberId,c.signal).then(count=>{if(!c.signal.aborted&&live.current===owner)setSummary({owner,revision,count,error:null});})
   .catch(e=>{if(!c.signal.aborted&&live.current===owner){const error=fail(e);setSummary({owner,revision,count:null,error});if(error.sessionChanged)block(error);}});
  return()=>c.abort();
 },[owner,memberId,ready,revision,block,fail]);
 useEffect(()=>{
  if(!ready||memberId===null)return;const c=new AbortController(),all=ids?ids.split(",").map(Number):[];
  const chunks:number[][]=[];for(let i=0;i<all.length;i+=100)chunks.push(all.slice(i,i+100));
  void Promise.all(chunks.map(chunk=>getFavoriteStates(memberId,chunk,c.signal))).then(rows=>{
   if(!c.signal.aborted&&live.current===owner){absorb(memberId,rows.flat());setStatusQuery({owner,revision,ids,error:null});}
  }).catch(e=>{if(!c.signal.aborted&&live.current===owner){const error=fail(e);setStatusQuery({owner,revision,ids,error});if(error.sessionChanged)block(error);}});
  return()=>c.abort();
 },[owner,memberId,ready,revision,ids,absorb,block,fail]);
 useEffect(()=>{
  if(!ready||memberId===null||!listEnabled)return;
  const c=new AbortController();moreTask.current?.abort();moreTask.current=null;
  void getFavoritePage(memberId,null,c.signal).then(data=>{
   if(!c.signal.aborted&&live.current===owner){absorb(memberId,data.items.map(i=>i.state));setPage({owner,revision,items:data.items,cursor:data.nextCursor,more:data.hasMore,loadingMore:false,error:null});}
  }).catch(e=>{if(!c.signal.aborted&&live.current===owner){const error=fail(e);setPage({owner,revision,items:[],cursor:null,more:false,loadingMore:false,error});if(error.sessionChanged)block(error);}});
  return()=>{c.abort();moreTask.current?.abort();moreTask.current=null;};
 },[owner,memberId,ready,revision,listEnabled,absorb,block,fail]);
 async function loadMore(){
  if(!ready||memberId===null||!page||page.owner!==owner||page.revision!==revision||!page.more||!page.cursor||page.loadingMore||moreTask.current)return;
  const c=new AbortController();moreTask.current=c;setPage({...page,loadingMore:true,error:null});
  try{
   const data=await getFavoritePage(memberId,page.cursor,c.signal);
   if(c.signal.aborted||live.current!==owner)return;
   absorb(memberId,data.items.map(i=>i.state));
   setPage(before=>before?.owner===owner&&before.revision===revision?{...before,items:[...new Map([...before.items,...data.items].map(i=>[i.state.jobPostingId,i])).values()],cursor:data.nextCursor,more:data.hasMore,loadingMore:false,error:null}:before);
  }catch(e){
   if(!c.signal.aborted&&live.current===owner){const error=fail(e);setPage(before=>before?.owner===owner?{...before,loadingMore:false,error}:before);if(error.sessionChanged)block(error);}
  }finally{if(moreTask.current===c)moreTask.current=null;}
 }
 async function send(postingId:number,desired:boolean,retry:boolean){
  if(!ready||memberId===null||hidden.current||document.visibilityState==="hidden"||pending.current)return null;
  const key=memberId+":"+postingId,before=ledger.current[key],state=cacheRef.current[key];
  if(retry?!before?.request||!before.unresolved&&(!before.lastSuccess||before.successKey!==before.request.requestKey):!state?.available||before?.unresolved)return null;
  const request=retry?before.request:favoriteRequest(state,desired);
  const entry:Entry={request,unresolved:before?.unresolved??false,lastSuccess:before?.lastSuccess??null,successKey:before?.successKey??null,phase:"submitting",error:null};
  const task:Task={key,entry,controller:new AbortController(),sent:false};pending.current=task;publish(key,entry);
  try{
   const result=await changeFavorite(memberId,request,task.controller.signal,()=>{task.sent=true;});
   if(pending.current!==task||task.controller.signal.aborted||live.current!==owner)return null;
   publish(key,{...entry,unresolved:false,phase:"success",lastSuccess:result,successKey:request.requestKey,error:null});absorb(memberId,[result]);refresh();return result;
  }catch(e){
   if(pending.current===task&&!task.controller.signal.aborted&&live.current===owner){
    const failure=e instanceof FarmFavoriteError?e:new FarmFavoriteError("찜 결과를 확인하지 못했어요.",null,null,task.sent);
    const resolved=failure.requestSent&&!failure.outcomeUnknown&&!failure.sessionChanged&&(failure.status===404&&failure.code==="JOB_POSTING_NOT_FOUND"||failure.status===409&&failure.code==="FAVORITE_VERSION_CONFLICT");
    const known=!!entry.lastSuccess&&entry.successKey===request.requestKey;
    const unresolved=!known&&!resolved&&(entry.unresolved||failure.outcomeUnknown);
    publish(key,{...entry,unresolved,phase:known?"success":unresolved?"uncertain":"rejected",error:failure});
    if(failure.sessionChanged){pending.current=null;block(failure);}
    else if(resolved)refresh();
   }
   return null;
  }finally{if(pending.current===task)pending.current=null;}
 }
 const states:Record<number,FavoriteState>=ready?Object.fromEntries(Object.entries(cache).filter(([k])=>k.startsWith(prefix)).map(([,v])=>[v.jobPostingId,v])):{};
 const visibleEntries:Record<number,Entry>=ready?Object.fromEntries(Object.entries(entries).filter(([k])=>k.startsWith(prefix)).map(([,v])=>[v.request.jobPostingId,v])):{};
 const currentPage=ready&&page?.owner===owner?page:null;
 // 페이지 커서는 유지하고, 최신 상태에서 해제된 행만 표시 목록에서 제외한다.
 const visibleItems=useMemo(()=>currentPage?.items.filter(item=>{
  const latest=cache[prefix+item.state.jobPostingId];
  return !latest||latest.version<item.state.version||latest.favorite;
 })??[],[currentPage,cache,prefix]);
 const summaryCurrent=ready&&summary?.owner===owner&&summary.revision===revision?summary:null;
 return {ready,states,entries:visibleEntries,busy:Object.entries(entries).some(([k,e])=>k.startsWith(prefix)&&e.phase==="submitting"),
  sessionError:view?.owner===owner?view.error:null,sessionChecking:view?.owner===owner&&view.checking,sessionAway:view?.owner===owner&&view.away,count:summaryCurrent?.count??null,countError:summaryCurrent?.error??null,
  statusLoading:ready&&(statusQuery?.owner!==owner||statusQuery.ids!==ids||statusQuery.revision!==revision),
  statusError:ready&&statusQuery?.owner===owner&&statusQuery.ids===ids&&statusQuery.revision===revision?statusQuery.error:null,
  items:visibleItems,pageError:currentPage?.error??null,pageLoading:ready&&listEnabled&&(!currentPage||currentPage.revision!==revision),
  hasMore:currentPage?.revision===revision&&(currentPage.more??false),loadingMore:currentPage?.loadingMore??false,loadMore,refresh,cancel,
  recheckSession:useCallback(()=>checkRef.current?.(),[]),
  toggle:(postingId:number,desired:boolean)=>send(postingId,desired,false),
  retry:(postingId:number)=>{const before=ledger.current[memberId+":"+postingId];return before?send(postingId,before.request.favorite,true):Promise.resolve(null);}
 };
}
export type FarmFavorites=ReturnType<typeof useFarmFavorites>;
