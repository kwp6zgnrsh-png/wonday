import {useCallback,useEffect,useLayoutEffect,useMemo,useRef,useState} from "react";
import {flushSync} from "react-dom";
import type {FarmRole} from "../api/farmAuthApi";
import {FarmNotificationError,getNotifications,getNotificationSummary,markNotificationRead} from "../api/farmNotificationApi";
import type {NotificationPage,NotificationRead} from "../api/farmNotificationApi";
type Entry={page:NotificationPage|null;count:number|null;pending:readonly number[];success:Readonly<Record<number,NotificationRead>>};
const visiblePage=()=>document.visibilityState!=="hidden";
const empty=():Entry=>({page:null,count:null,pending:[],success:{}});
export function useFarmNotifications(member:number,role:FarmRole,enabled=true){
 const key=role+":"+member;
 const [filters,setFilters]=useState<{key:string;status:"ALL"|"READ"|"UNREAD";cursor:string|null}>({key,status:"ALL",cursor:null}),[attempt,setAttempt]=useState(0);
 const status=filters.key===key?filters.status:"ALL",cursor=filters.key===key?filters.cursor:null;
 const owner=useMemo(()=>({member,role}),[member,role]),live=useRef(owner),ledger=useRef<Record<string,Entry>>({});
 const scope=useMemo(()=>({owner,status,cursor,attempt,enabled}),[owner,status,cursor,attempt,enabled]);
 const [state,setState]=useState<{scope:typeof scope;owner:typeof owner;data:Entry;ready:boolean;loading:boolean;error:FarmNotificationError|null}|null>(null);
 const read=useRef<AbortController|null>(null),write=useRef<{owner:typeof owner;controller:AbortController;id:number;sent:boolean}|null>(null),epoch=useRef(0),verified=useRef(false),foreground=useRef(true),[busy,setBusy]=useState(false);
 const publish=useCallback((data:Entry)=>{ledger.current[key]=data;setState(previous=>previous?.owner===owner?{...previous,data}:previous);},[key,owner]);
 const cancel=useCallback(()=>{const t=write.current;if(!t)return;write.current=null;t.controller.abort();const k=t.owner.role+":"+t.owner.member,e=ledger.current[k]??empty();if(t.sent&&!e.success[t.id])ledger.current[k]={...e,pending:[...new Set([...e.pending,t.id])]};setBusy(false);},[]);
 useLayoutEffect(()=>{live.current=owner;return()=>{cancel();};},[owner,cancel,enabled]);
 useEffect(()=>{
  const c=new AbortController();read.current=c;let active=true;const ticket=++epoch.current;
  verified.current=false;
  // 숨김 중 읽음 성공으로 effect가 갱신되어도 복귀 리스너는 유지한다.
  if(enabled&&member>0&&foreground.current&&visiblePage())void Promise.all([getNotifications(member,role,status,20,cursor,c.signal),getNotificationSummary(member,role,c.signal)]).then(([page,count])=>{
   if(!active||c.signal.aborted||live.current!==owner||ticket!==epoch.current)return;
   verified.current=true;const old=ledger.current[key]??empty(),data={...old,page,count,pending:old.pending.filter(id=>!page.items.some(n=>n.notificationId===id&&n.readAt!==null))};ledger.current[key]=data;setState({scope,owner,data,ready:true,loading:false,error:null});
  }).catch(error=>{if(active&&!c.signal.aborted&&live.current===owner&&ticket===epoch.current){verified.current=false;if(error instanceof FarmNotificationError&&error.sessionChanged)cancel();setState({scope,owner,data:empty(),ready:false,loading:false,error:error instanceof FarmNotificationError?error:new FarmNotificationError()});}});
  const hide=(cancelWrite:boolean)=>{foreground.current=false;verified.current=false;c.abort();if(cancelWrite)cancel();flushSync(()=>setState({scope,owner,data:empty(),ready:false,loading:false,error:null}));};
  const blur=()=>hide(false),away=()=>hide(true),show=()=>{if(document.visibilityState!=="hidden"){foreground.current=true;setAttempt(n=>n+1);}},visibility=()=>{if(document.visibilityState==="hidden")away();else show();};
  window.addEventListener("blur",blur);window.addEventListener("focus",show);window.addEventListener("pagehide",away);window.addEventListener("pageshow",show);document.addEventListener("visibilitychange",visibility);
  return()=>{active=false;c.abort();if(read.current===c)read.current=null;window.removeEventListener("blur",blur);window.removeEventListener("focus",show);window.removeEventListener("pagehide",away);window.removeEventListener("pageshow",show);document.removeEventListener("visibilitychange",visibility);};
 },[member,role,status,cursor,attempt,owner,key,cancel,scope,enabled]);
 async function mark(id:number){
  if(!enabled||write.current||live.current!==owner||state?.owner!==owner||!state.ready||!verified.current||document.visibilityState==="hidden")return false;
  const t={owner,controller:new AbortController(),id,sent:false};write.current=t;setBusy(true);
  try{const result=await markNotificationRead(member,role,id,t.controller.signal,()=>{t.sent=true;});if(write.current!==t||t.controller.signal.aborted||live.current!==owner)return false;const e=ledger.current[key]??empty();publish({...e,pending:e.pending.filter(n=>n!==id),success:{...e.success,[id]:result},page:e.page?{...e.page,items:e.page.items.map(n=>n.notificationId===id?{...n,readAt:result.readAt}:n)}:null});const canOpen=verified.current&&visiblePage();epoch.current++;read.current?.abort();setAttempt(n=>n+1);return canOpen;
  }catch(error){if(write.current===t&&!t.controller.signal.aborted&&live.current===owner){const e=error instanceof FarmNotificationError?error:new FarmNotificationError("읽음 처리 결과를 확인하지 못했어요.",null,false,t.sent);const old=ledger.current[key]??empty();if((e.outcomeUnknown||old.pending.includes(id))&&!old.success[id])publish({...old,pending:[...new Set([...old.pending,id])]});setState(previous=>previous?.owner===owner?{...previous,ready:previous.ready&&verified.current&&!e.sessionChanged,error:e}:previous);}return false;
  }finally{if(write.current===t){write.current=null;setBusy(false);}}
 }
 const visible=enabled&&state?.owner===owner&&state.scope===scope?state:null;
 return {ready:visible?.ready??false,loading:enabled&&(visible?.loading??true),error:visible?.error??null,data:visible?.ready?visible.data:empty(),busy,status,mark,refresh:()=>setAttempt(n=>n+1),setStatus:(value:"ALL"|"READ"|"UNREAD")=>{setFilters({key,status:value,cursor:null});},first:()=>{setFilters({key,status,cursor:null});setAttempt(n=>n+1);},next:()=>{if(visible?.data.page?.hasMore)setFilters({key,status,cursor:visible.data.page.nextCursor});}};
}

export type FarmNotificationsActions=ReturnType<typeof useFarmNotifications>;
