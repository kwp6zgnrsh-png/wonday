import {useEffect,useRef,useState} from 'react';
import {getAdminIdentity} from '../api/adminClaimApi';
import {AdminApiError} from '../api/adminApi';
import {getActivityMonitor} from '../api/activityMonitorApi';
import type {MonitorFilters,MonitorPage} from '../api/activityMonitorApi';
type State={key:string;data:MonitorPage|null;error:AdminApiError|null;fetching:boolean};
export function useActivityMonitor(filters:MonitorFilters,cursor:string|null,live:boolean){
 const key=JSON.stringify([filters,cursor]);const input=useRef({filters,cursor});
 useEffect(()=>{input.current={filters,cursor};},[filters,cursor]);
 const [state,setState]=useState<State>({key:'',data:null,error:null,fetching:false});
 const [revision,setRevision]=useState(0);const canPoll=useRef(live);
 useEffect(()=>{canPoll.current=live;},[live]);
 const wake=useRef<(()=>void)|null>(null);
 useEffect(()=>{
  const controller=new AbortController();let timer:ReturnType<typeof setTimeout>|undefined;let busy=false;
  const selected=input.current;
  async function read(automatic=false){
   if(busy||controller.signal.aborted)return;busy=true;
   setState(old=>old.key===key?{...old,fetching:true}:{key,data:null,error:null,fetching:true});
   let accessLoss:AdminApiError|null=null;
   try{
    // Uses the same automatic administrator session bootstrap as the other admin pages.
    await getAdminIdentity(controller.signal,error=>{
     if(controller.signal.aborted)return;
     accessLoss=error;
     setState({key,data:null,error,fetching:true});
    });
    const data=await getActivityMonitor(selected.filters,selected.cursor,controller.signal);
    if(!controller.signal.aborted){
     setState(old=>{
      // Reading/scrolling may defer ordinary updates, never a private-to-public downgrade.
      const mayRetain=old.data!==null&&!(old.data.privateDetails&&!data.privateDetails);
      return automatic&&!canPoll.current&&mayRetain?{...old,fetching:false}:{key,data,error:null,fetching:false};
     });
    }
   }catch(e){if(!controller.signal.aborted){const error=accessLoss??(e instanceof AdminApiError?e:new AdminApiError('활동 로그를 확인하지 못했어요.'));
    setState(old=>({key,data:error.status===401||error.status===403?null:old.key===key?old.data:null,error,fetching:false}));}}
   finally{busy=false;if(!controller.signal.aborted)timer=setTimeout(()=>{if(canPoll.current&&!document.hidden)void read(true);else schedule();},5000);}
  }
  function schedule(){if(!controller.signal.aborted)timer=setTimeout(()=>{if(canPoll.current&&!document.hidden)void read(true);else schedule();},5000);}
  wake.current=()=>{if(!busy){clearTimeout(timer);void read(true);}};
  void read();return()=>{controller.abort();clearTimeout(timer);wake.current=null;};
 },[key,revision]);
 useEffect(()=>{const visible=()=>{if(!document.hidden&&canPoll.current)wake.current?.();};document.addEventListener('visibilitychange',visible);return()=>document.removeEventListener('visibilitychange',visible);},[]);
 const value=state.key===key?state:{key,data:null,error:null,fetching:true};
 return {...value,refresh:()=>setRevision(v=>v+1)};
}
