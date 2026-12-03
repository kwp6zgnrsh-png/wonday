import { useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { FarmApplicantError } from "../api/farmApplicantApi";

// 호출자는 useCallback으로 read를 고정한다. 회원·조회 조건·페이지·재시도마다 이전 자료를 숨긴다.
export function useApplicantResource<T>(read: (signal: AbortSignal) => Promise<T>, enabled = true) {
  const [attempt,setAttempt]=useState(0);
  const owner=useMemo(()=>({read,attempt,enabled}),[read,attempt,enabled]);
  const hidden=useRef(document.visibilityState==="hidden");
  const [state,setState]=useState<{owner:typeof owner;data:T|null;error:FarmApplicantError|null}|null>(null);
  useEffect(()=>{
    const controller=new AbortController();
    const hide=()=>{
      hidden.current=true;controller.abort();
      // 이벤트 처리 중 기존 이름·마스킹 번호·상세를 제거한다.
      flushSync(()=>setState(null));
    };
    const restore=()=>{if(hidden.current&&document.visibilityState!=="hidden"){hidden.current=false;setAttempt(n=>n+1);}};
    const visibility=()=>{if(document.visibilityState==="hidden")hide();else restore();};
    const pageshow=(e:PageTransitionEvent)=>{if(e.persisted)restore();};
    window.addEventListener("pagehide",hide);window.addEventListener("pageshow",pageshow);
    window.addEventListener("focus",restore);document.addEventListener("visibilitychange",visibility);
    // read에서 현재 세션을 요청 전후 확인한 뒤에만 새 자료를 표시한다.
    if(owner.enabled&&!hidden.current)void Promise.resolve().then(()=>owner.read(controller.signal)).then(data=>{if(!controller.signal.aborted)setState({owner,data,error:null});})
      .catch(error=>{if(!controller.signal.aborted)setState({owner,data:null,error:error instanceof FarmApplicantError?error:new FarmApplicantError()});});
    return()=>{controller.abort();window.removeEventListener("pagehide",hide);window.removeEventListener("pageshow",pageshow);window.removeEventListener("focus",restore);document.removeEventListener("visibilitychange",visibility);};
  },[owner]);
  const visible=state?.owner===owner?state:null;
  return{data:visible?.data??null,error:visible?.error??null,loading:enabled&&visible===null,generation:owner,refresh:()=>{if(!hidden.current)setAttempt(n=>n+1);}};
}
