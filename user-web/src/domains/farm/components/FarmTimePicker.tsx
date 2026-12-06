import {useEffect,useRef} from "react";
import FarmIcon from "./FarmIcon";
const times=Array.from({length:48},(_,i)=>String(Math.floor(i/2)).padStart(2,"0")+":"+(i%2?"30":"00"));
export default function FarmTimePicker({label,value,onChange,placeholder="시간 선택",disabled=false}:{label:string;value:string;onChange:(value:string)=>void;placeholder?:string;disabled?:boolean}){
 const root=useRef<HTMLDetailsElement>(null);
 useEffect(()=>{
  const close=(event:PointerEvent)=>{if(root.current&&!root.current.contains(event.target as Node))root.current.open=false;};
  document.addEventListener("pointerdown",close);return()=>document.removeEventListener("pointerdown",close);
 },[]);
 return <div className="farm-time-field"><span>{label}</span><details ref={root} className="farm-time-picker">
  <summary aria-label={label+" 선택"} aria-disabled={disabled || undefined} tabIndex={disabled ? -1 : 0} onClick={event=>{if(disabled)event.preventDefault();}} onKeyDown={event=>{if(disabled)event.preventDefault();}}>{value||placeholder}<FarmIcon name="clock"/></summary>
  <div className="farm-time-options" role="group" aria-label={label+" 30분 단위"} onKeyDown={e=>{if(e.key==="Escape"&&root.current){root.current.open=false;root.current.querySelector('summary')?.focus();}}}>
   <button type="button" className="farm-time-clear" onClick={()=>{onChange("");if(root.current){root.current.open=false;root.current.querySelector('summary')?.focus();}}}>선택 해제</button>
   {times.map(time=><button type="button" key={time} aria-pressed={value===time} onClick={()=>{onChange(time);if(root.current){root.current.open=false;root.current.querySelector('summary')?.focus();}}}>{time}</button>)}
  </div>
 </details></div>;
}
