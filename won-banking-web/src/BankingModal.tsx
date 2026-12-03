import { useEffect, useEffectEvent, useRef } from 'react'
import type { ReactNode } from 'react'
export default function BankingModal({children,className,label,onClose,returnFocus}:{children:ReactNode;className:string;label:string;onClose:()=>void;returnFocus?:HTMLElement|null}){
 const ref=useRef<HTMLDivElement>(null)
 const close=useEffectEvent(onClose)
 useEffect(()=>{
  const dialog=ref.current!;const scope=dialog.getRootNode() as Document|ShadowRoot
  const previous=returnFocus ?? scope.activeElement as HTMLElement|null
  const nodes=()=>Array.from(dialog.querySelectorAll<HTMLElement>('button:not(:disabled),input:not(:disabled),select:not(:disabled),[tabindex="0"]')).filter(el=>!el.hidden)
  ;(dialog.querySelector<HTMLElement>('input')||nodes()[0]||dialog).focus()
  const key=(event:KeyboardEvent)=>{
   if(event.key==='Escape'){event.preventDefault();event.stopPropagation();close();return}
   if(event.key!=='Tab')return
   const items=nodes(),first=items[0],last=items.at(-1)
   if(!first){event.preventDefault();dialog.focus();return}
   if(event.shiftKey&&(scope.activeElement===first||scope.activeElement===dialog)){event.preventDefault();last?.focus()}
   else if(!event.shiftKey&&scope.activeElement===last){event.preventDefault();first.focus()}
  }
  dialog.addEventListener('keydown',key)
  return ()=>{dialog.removeEventListener('keydown',key);queueMicrotask(()=>{if(previous?.isConnected)previous.focus()})}
 },[returnFocus])
 return <div ref={ref} className={className} role="dialog" aria-modal="true" aria-label={label} tabIndex={-1} onClick={e=>e.stopPropagation()}>{children}</div>
}
