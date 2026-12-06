import {useEffect,useState} from 'react';
import {AdminApiError} from '../api/adminApi';
import {getWeatherHistory} from '../api/adminWeatherEvidenceApi';
import type {WeatherHistory} from '../api/adminWeatherEvidenceApi';
type State={date:string;adminId:number;data?:WeatherHistory;error?:string;loading:boolean};
export function useWeatherHistory(date:string,adminId:number,running:boolean,onDenied:(error:AdminApiError)=>void){
 const [view,setView]=useState<State>({date,adminId,loading:true}),[revision,setRevision]=useState(0);
 useEffect(()=>{
  const scope=new AbortController();let timer:ReturnType<typeof setTimeout>|undefined;
  const update=(patch:Partial<State>)=>{if(!scope.signal.aborted)setView(old=>({...((old.date===date&&old.adminId===adminId)?old:{date,adminId,loading:true}),...patch}));};
  async function load(){
   try{const data=await getWeatherHistory(date,scope.signal);update({data,error:undefined,loading:false});}
   catch(e){if(scope.signal.aborted)return;if(e instanceof AdminApiError&&(e.status===401||e.status===403)){onDenied(e);return;}update({error:e instanceof Error?e.message:'수집 이력을 확인하지 못했어요.',loading:false});}
   if(running&&!scope.signal.aborted)timer=setTimeout(()=>{void load();},1500);
  }
  void load();return()=>{scope.abort();clearTimeout(timer);};
 },[date,adminId,running,onDenied,revision]);
 return {...(view.date===date&&view.adminId===adminId?view:{date,adminId,loading:true}),reload:()=>setRevision(n=>n+1)};
}
