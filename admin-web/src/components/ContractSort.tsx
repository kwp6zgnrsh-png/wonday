import { useEffect, useRef, useState } from "react";
import Icon from "./Icon";
const options = [{value:"contract",label:"계약번호순"},{value:"name",label:"고객 이름순"},{value:"member",label:"회원번호순"}];
export default function ContractSort({value,onChange}: {value:string;onChange:(value:string)=>void}) {
  const [open,setOpen]=useState(false);
  const root=useRef<HTMLDivElement>(null);
  const trigger=useRef<HTMLButtonElement>(null);
  useEffect(() => { if(!open)return; const dismiss=(event:PointerEvent) => {if(!root.current?.contains(event.target as Node))setOpen(false);};document.addEventListener("pointerdown",dismiss);return()=>document.removeEventListener("pointerdown",dismiss); },[open]);
  return <div className="station-picker contract-sort-picker" ref={root} onKeyDown={event=>{if(event.key==="Escape"){setOpen(false);trigger.current?.focus();}if(event.key==="Tab")setOpen(false);}}>
    <button ref={trigger} className="station-picker-trigger" aria-label="고객 리스트 정렬" aria-expanded={open} onClick={()=>setOpen(!open)}><span>{options.find(option=>option.value===value)?.label}</span><Icon name="chevron" size={14}/></button>
    {open && <div className="station-picker-panel contract-sort-panel"><div className="station-picker-options">{options.map(option=><button key={option.value} aria-pressed={value===option.value} onClick={()=>{onChange(option.value);setOpen(false);trigger.current?.focus();}}>{option.label}{value===option.value && <Icon name="check" size={14}/>}</button>)}</div></div>}
  </div>;
}
