import {useCallback,useEffect,useMemo,useRef,useState} from "react";
import {flushSync} from "react-dom";
import {FarmApplicantError} from "../api/farmApplicantApi";
import {getPostingApplicants} from "../api/farmPostingApplicantsApi";
import type {PostingApplicantFilter,PostingApplicantPage} from "../api/farmPostingApplicantsApi";
export function useFarmPostingApplicants(memberId:number,postingId:number,status:PostingApplicantFilter,limit:number,cursor:string|null){
 const [attempt,setAttempt]=useState(0),hidden=useRef(document.visibilityState==="hidden");
 const owner=useMemo(()=>({memberId,postingId,status,limit,cursor,attempt}),[memberId,postingId,status,limit,cursor,attempt]);
 const [state,setState]=useState<{owner:typeof owner;data:PostingApplicantPage|null;error:FarmApplicantError|null}|null>(null);
 useEffect(()=>{
  const controller=new AbortController();let active=true;
  const hide=()=>{hidden.current=true;controller.abort();flushSync(()=>setState(null));};
  const restore=()=>{if(hidden.current&&document.visibilityState!=="hidden"){hidden.current=false;setAttempt(n=>n+1);}};
  const visibility=()=>{if(document.visibilityState==="hidden")hide();else restore();};
  const pageshow=(event:PageTransitionEvent)=>{if(event.persisted){hidden.current=true;restore();}};
  window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);window.addEventListener("focus",restore);window.addEventListener("pageshow",pageshow);document.addEventListener("visibilitychange",visibility);
  if(!hidden.current)void getPostingApplicants(memberId,postingId,status,limit,cursor,controller.signal).then(data=>{if(active&&!controller.signal.aborted)setState({owner,data,error:null});}).catch(error=>{if(active&&!controller.signal.aborted)setState({owner,data:null,error:error instanceof FarmApplicantError?error:new FarmApplicantError()});});
  return()=>{active=false;controller.abort();window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);window.removeEventListener("focus",restore);window.removeEventListener("pageshow",pageshow);document.removeEventListener("visibilitychange",visibility);};
 },[owner,memberId,postingId,status,limit,cursor]);
 const visible=state?.owner===owner?state:null;
 return {data:visible?.data??null,error:visible?.error??null,loading:!visible,refresh:useCallback(()=>{if(!hidden.current)setAttempt(n=>n+1);},[])};
}
