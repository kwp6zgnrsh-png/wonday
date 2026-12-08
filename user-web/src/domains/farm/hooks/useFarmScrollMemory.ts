import {useLayoutEffect,useRef} from "react";
// 화면 위치만 회원별 메모리에 보관하며 응답이나 개인정보는 저장하지 않는다.
export function useFarmScrollMemory(owner:string,view:string){
 const memory=useRef<{owner:string;positions:Map<string,number>}>({owner,positions:new Map()});
 useLayoutEffect(()=>{
  if(memory.current.owner!==owner)memory.current={owner,positions:new Map()};
  const positions=memory.current.positions,screen=document.querySelector<HTMLElement>(".farm-screen");
  if(!screen)return;
  const top=positions.get(view)??0;let restoring=true,frame=0;
  const Observer=screen.ownerDocument.defaultView?.MutationObserver;
  const observer=Observer?new Observer(()=>schedule()):null;
  function restore(){
   if(!restoring)return;
   screen!.scrollTo({top,behavior:"instant"});
   if(screen!.scrollHeight-screen!.clientHeight>=top){restoring=false;observer?.disconnect();}
  }
  function schedule(){if(restoring){cancelAnimationFrame(frame);frame=requestAnimationFrame(restore);}}
  const stop=()=>{restoring=false;observer?.disconnect();};
  const remember=()=>{if(!restoring)positions.set(view,screen.scrollTop);};
  observer?.observe(screen,{childList:true,subtree:true});
  screen.addEventListener("scroll",remember,{passive:true});
  for(const event of ["wheel","touchstart","pointerdown","keydown"])screen.addEventListener(event,stop,{passive:true});
  const first=requestAnimationFrame(schedule);
  return()=>{cancelAnimationFrame(first);cancelAnimationFrame(frame);observer?.disconnect();screen.removeEventListener("scroll",remember);
   for(const event of ["wheel","touchstart","pointerdown","keydown"])screen.removeEventListener(event,stop);
  };
 },[owner,view]);
}
