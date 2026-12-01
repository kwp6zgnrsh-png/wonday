import { useEffect, useMemo, useRef, useState } from "react";
import { FarmApplicantError } from "./farmApplicantApi";

// 호출자는 useCallback으로 read를 고정한다. 회원·조회 조건·페이지·재시도마다 이전 자료를 숨긴다.
export function useApplicantResource<T>(read: (signal: AbortSignal) => Promise<T>, enabled = true) {
  const [attempt,setAttempt]=useState(0);
  const owner=useMemo(()=>({read,attempt,enabled}),[read,attempt,enabled]);
  const hidden=useRef(false);
  const [state,setState]=useState<{owner:typeof owner;data:T|null;error:FarmApplicantError|null}|null>(null);
  useEffect(()=>{
    const controller=new AbortController();
    const hide=()=>{hidden.current=true;controller.abort();};
    const restore=(e:PageTransitionEvent)=>{if(e.persisted){hidden.current=false;controller.abort();setAttempt(n=>n+1);}};
    window.addEventListener("pagehide",hide);window.addEventListener("pageshow",restore);
    if(owner.enabled&&!hidden.current)void Promise.resolve().then(()=>owner.read(controller.signal)).then(data=>{if(!controller.signal.aborted)setState({owner,data,error:null});})
      .catch(error=>{if(!controller.signal.aborted)setState({owner,data:null,error:error instanceof FarmApplicantError?error:new FarmApplicantError()});});
    return()=>{controller.abort();window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",restore);};
  },[owner]);
  const visible=state?.owner===owner?state:null;
  return{data:visible?.data??null,error:visible?.error??null,loading:enabled&&visible===null,refresh:()=>{if(!hidden.current)setAttempt(n=>n+1);}};
}
