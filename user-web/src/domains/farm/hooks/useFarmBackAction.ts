import {useEffect,useLayoutEffect,useRef} from "react";
type Entry={handler:(()=>void)|null;priority:number};
const entries=new Set<Entry>();
function back(event:Event){
 if(event.defaultPrevented)return;
 let active:Entry|undefined;
 for(const entry of entries)if(entry.handler&&(!active||entry.priority>=active.priority))active=entry;
 if(active?.handler){event.preventDefault();active.handler();}
}
// 등록 시점과 무관하게 더 깊은 내부 화면이 먼저 뒤로가기를 처리한다.
export function useFarmBackAction(handler:(()=>void)|null,priority=0){
 const entry=useRef<Entry>({handler,priority});
 useLayoutEffect(()=>{entry.current.handler=handler;entry.current.priority=priority;});
 useEffect(()=>{const token=entry.current;if(!entries.size)window.addEventListener("farm:back",back);entries.add(token);
  return()=>{entries.delete(token);if(!entries.size)window.removeEventListener("farm:back",back);};
 },[]);
}
export function confirmFarmDiscard(dirty:boolean){return !dirty||window.confirm("저장하지 않은 변경 내용이 있어요. 변경 내용을 버리고 닫을까요?");}
